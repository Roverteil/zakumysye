package com.example.backrooms.config;

import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JDK 17 only; no JUnit, game bootstrap or runtime libraries.
 * JavaExec main class: com.example.backrooms.config.ConfigRegressionMain
 * Optional argument: project root (default: working directory).
 * Compiles the real config sources with minimal platform adapters in a disposable directory.
 */
public final class ConfigRegressionMain {
    private ConfigRegressionMain() { }

    public static void main(String[] args) throws Exception {
        Path project = (args.length == 0 ? Path.of("") : Path.of(args[0])).toAbsolutePath().normalize();
        Path config = project.resolve("src/main/java/com/example/backrooms/config");
        Path cases = project.resolve("src/test/java/com/example/backrooms/config/ConfigRegressionCases.java");
        Path resources = project.resolve("src/main/resources");
        if (!Files.isDirectory(config) || !Files.isRegularFile(cases) || !Files.isDirectory(resources)) {
            throw new IllegalArgumentException("Pass the Backrooms project root: " + project);
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("A JDK (not a JRE) is required");
        }
        Path scratch = Files.createTempDirectory("backrooms-config-regression-");
        try {
            Path classes = Files.createDirectory(scratch.resolve("classes"));
            DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
            try (StandardJavaFileManager manager = compiler.getStandardFileManager(
                    diagnostics, null, StandardCharsets.UTF_8)) {
                List<Path> paths;
                try (var stream = Files.list(config)) {
                    // Registry-backed loot is tested with the real mapped game classes.
                    paths = new ArrayList<>(stream.filter(p -> p.toString().endsWith(".java"))
                            .filter(p -> !p.getFileName().toString().equals("YellowSlimeSettings.java")).sorted().toList());
                }
                paths.add(cases);
                List<JavaFileObject> units = new ArrayList<>();
                manager.getJavaFileObjectsFromPaths(paths).forEach(units::add);
                adapters().forEach((name, text) -> units.add(new Source(name, text)));
                boolean success = compiler.getTask(null, manager, diagnostics,
                        List.of("--release", "17", "-encoding", "UTF-8", "-proc:none", "-Xlint:all",
                                "-classpath", classes.toString(), "-d", classes.toString()), null, units).call();
                if (!success || !diagnostics.getDiagnostics().isEmpty()) {
                    diagnostics.getDiagnostics().forEach(System.err::println);
                    throw new AssertionError("Isolated config compilation must succeed without diagnostics");
                }
            }
            URL[] urls = {classes.toUri().toURL(), resources.toUri().toURL()};
            // Two fresh runs catch accidental dependence on previously initialised statics.
            for (int run = 1; run <= 2; run++) {
                try (URLClassLoader loader = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
                    try {
                        Class.forName("com.example.backrooms.config.ConfigRegressionCases", true, loader)
                                .getMethod("run", Path.class, Path.class).invoke(null, project, scratch);
                    } catch (InvocationTargetException e) {
                        throw new AssertionError("Regression run " + run + " failed", e.getCause());
                    }
                }
            }
            System.out.println("ConfigRegressionMain: PASS (Java 17 sources, two isolated runs)");
        } finally {
            deleteTree(scratch);
        }
    }

    private static void deleteTree(Path root) throws IOException {
        try (var paths = Files.walk(root)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        }
    }

    private static Map<String, String> adapters() {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("net.minecraft.resources.ResourceKey", """
                package net.minecraft.resources;
                public final class ResourceKey<T> { }
                """);
        sources.put("net.minecraft.world.level.Level", """
                package net.minecraft.world.level;
                public final class Level { }
                """);
        sources.put("com.example.backrooms.world.gen.LevelStyles", """
                package com.example.backrooms.world.gen;
                public final class LevelStyles {
                    public static final String LEVEL0 = "backrooms:level0", ICY_ROOMS = "backrooms:icy_rooms";
                }
                """);
        sources.put("com.example.backrooms.world.ModDimensions", """
                package com.example.backrooms.world;
                import net.minecraft.resources.ResourceKey;
                import net.minecraft.world.level.Level;
                public final class ModDimensions {
                    public static final ResourceKey<Level> LEVEL0 = new ResourceKey<>(), ICY = new ResourceKey<>();
                    public static final java.util.Map<String, ResourceKey<Level>> ALIASES = java.util.Map.of(
                            "level0", LEVEL0, "level0_icyrooms", ICY);
                    public static String styleFor(ResourceKey<Level> key) {
                        return key == LEVEL0 ? "backrooms:level0" : key == ICY ? "backrooms:icy_rooms" : null;
                    }
                }
                """);
        sources.put("com.example.backrooms.world.gen.PrefabRooms", """
                package com.example.backrooms.world.gen;
                public final class PrefabRooms {
                    public static java.util.Optional<Object> byShortId(String id) {
                        return java.util.Optional.of(id);
                    }
                }
                """);
        sources.put("net.minecraftforge.fml.loading.FMLPaths", """
                package net.minecraftforge.fml.loading;
                public final class FMLPaths {
                    public static final FMLPaths CONFIGDIR = new FMLPaths();
                    public static java.nio.file.Path directory;
                    public java.nio.file.Path get() {
                        if (directory == null) throw new AssertionError("Test must select a scratch config dir");
                        return directory;
                    }
                }
                """);
        sources.put("org.slf4j.Logger", """
                package org.slf4j;
                public interface Logger {
                    java.util.List<String> EVENTS = new java.util.ArrayList<>();
                    default void warn(String format, Object... args) { record(format, args); }
                    default void info(String format, Object... args) { record(format, args); }
                    private static void record(String format, Object[] args) {
                        for (Object arg : args) {
                            int at = format.indexOf("{}");
                            if (at < 0) break;
                            format = format.substring(0, at) + arg + format.substring(at + 2);
                        }
                        EVENTS.add(format);
                    }
                }
                """);
        sources.put("com.mojang.logging.LogUtils", """
                package com.mojang.logging;
                public final class LogUtils {
                    public static org.slf4j.Logger getLogger() { return new org.slf4j.Logger() { }; }
                }
                """);
        return sources;
    }

    private static final class Source extends SimpleJavaFileObject {
        private final String text;

        Source(String name, String text) {
            super(URI.create("string:///" + name.replace('.', '/') + Kind.SOURCE.extension), Kind.SOURCE);
            this.text = text;
        }

        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return text;
        }
    }
}
