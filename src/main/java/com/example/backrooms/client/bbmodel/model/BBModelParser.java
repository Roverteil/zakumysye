package com.example.backrooms.client.bbmodel.model;

import com.example.backrooms.client.bbmodel.animation.BBAnimations.Channel;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Clip;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Event;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.EventType;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Key;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Loop;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Vec;
import com.example.backrooms.client.bbmodel.model.BBModel.Bone;
import com.example.backrooms.client.bbmodel.model.BBModel.Display;
import com.example.backrooms.client.bbmodel.model.BBModel.Quad;
import com.example.backrooms.client.bbmodel.model.BBModel.Texture;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.Reader;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class BBModelParser {
    static final Vec ZERO = new Vec(0, 0, 0);
    static final Vec ONE = new Vec(1, 1, 1);
    static final float PIXEL = 1f / 16;
    private static final double TICKS_PER_SECOND = 20;

    private BBModelParser() {}

    public static BBModel parse(Reader reader) {
        JsonElement document = JsonParser.parseReader(reader);
        if (!document.isJsonObject()) {
            throw new JsonParseException("Expected a Blockbench model object");
        }
        JsonObject model = document.getAsJsonObject();
        JsonObject meta = object(model.get("meta"));
        String version = text(meta.get("format_version"), text(meta.get("format"), ""));
        TextureTable textures = textures(model);
        List<JsonObject> localElements = new ArrayList<>();
        for (JsonElement element : array(model.has("elements") ? model.get("elements") : model.get("cubes"))) {
            if (element.isJsonObject()) localElements.add(element.getAsJsonObject());
        }
        Outliner outliner = new Outliner(byId(localElements), byId(array(model.get("groups"))),
                textures, flag(meta.get("box_uv"), false), olderThan(version, 3, 2));
        List<Bone> roots = new ArrayList<>();
        List<Quad> loose = new ArrayList<>();
        outliner.visit(array(model.get("outliner")), ZERO, true, roots, loose);
        for (JsonObject element : localElements) {
            outliner.addElement(element, ZERO, true, loose);
        }
        if (!loose.isEmpty()) roots.add(new Bone("", ZERO, ZERO, loose, List.of()));

        JsonElement display = model.has("display") ? model.get("display") : model.get("display_settings");
        return new BBModel(roots, clips(model, outliner.names, olderThan(version, 5, 0)),
                textures.textures(), displays(object(display)));
    }

    private static Map<String, JsonObject> byId(Iterable<? extends JsonElement> values) {
        Map<String, JsonObject> result = new LinkedHashMap<>();
        for (JsonElement value : values) {
            if (!value.isJsonObject()) continue;
            JsonObject entry = value.getAsJsonObject();
            String id = text(entry.get("uuid"), "");
            if (!id.isEmpty()) result.put(id, entry);
        }
        return result;
    }

    private static final class Outliner {
        final Map<String, String> names = new HashMap<>();
        private final Map<String, JsonObject> elements;
        private final Map<String, JsonObject> groups;
        private final TextureTable textures;
        private final boolean boxUv;
        private final boolean legacyGroupRoll;
        private final Set<String> visitedGroups = new HashSet<>();
        private final Set<String> visitedElements = new HashSet<>();

        private Outliner(Map<String, JsonObject> elements, Map<String, JsonObject> groups, TextureTable textures,
                         boolean boxUv, boolean legacyGroupRoll) {
            this.elements = elements;
            this.groups = groups;
            this.textures = textures;
            this.boxUv = boxUv;
            this.legacyGroupRoll = legacyGroupRoll;
        }

        void visit(JsonArray entries, Vec parent, boolean visible, List<Bone> bones, List<Quad> quads) {
            for (JsonElement entry : entries) {
                JsonObject node = object(entry);
                String id = text(node.get("uuid"), text(entry, ""));
                JsonObject metadata = groups.get(id);
                if (metadata != null || node.has("children")) {
                    if (!id.isEmpty() && !visitedGroups.add(id)) continue;
                    if (metadata == null) metadata = node;
                    String name = text(metadata.get("name"), text(node.get("name"), id));
                    if (!id.isEmpty()) names.put(id, name);
                    Vec origin = vector(metadata.get("origin"), ZERO);
                    Vec angles = vector(metadata.get("rotation"), ZERO);
                    if (legacyGroupRoll) angles = new Vec(angles.x(), angles.y(), -angles.z());
                    boolean show = visible && enabled(metadata) && enabled(node);
                    List<Bone> children = new ArrayList<>();
                    List<Quad> attached = new ArrayList<>();
                    visit(array(node.has("children") ? node.get("children") : metadata.get("children")),
                            origin, show, children, attached);
                    if (show) {
                        Vec pivot = new Vec((origin.x() - parent.x()) * PIXEL, (origin.y() - parent.y()) * PIXEL,
                                (origin.z() - parent.z()) * PIXEL);
                        bones.add(new Bone(name, pivot, radians(angles), attached, children));
                    }
                } else {
                    JsonObject element = elements.get(id);
                    if (element != null) addElement(element, parent, visible, quads);
                }
            }
        }

        void addElement(JsonObject element, Vec origin, boolean visible, List<Quad> quads) {
            String id = text(element.get("uuid"), "");
            if (!id.isEmpty() && !visitedElements.add(id)) return;
            if (visible && enabled(element)) BBGeometry.bake(element, origin, textures, boxUv, quads);
        }
    }

    private static boolean enabled(JsonObject element) {
        return flag(element.get("visibility"), true) && flag(element.get("export"), true);
    }

    private static TextureTable textures(JsonObject model) {
        JsonObject resolution = object(model.get("resolution"));
        int width = positiveInt(resolution.get("width"), 16);
        int height = positiveInt(resolution.get("height"), 16);
        List<Texture> textures = new ArrayList<>();
        Map<String, Integer> ids = new HashMap<>();
        for (JsonElement value : array(model.get("textures"))) {
            JsonObject texture = object(value);
            String name = text(texture.get("name"), "");
            String source = text(texture.get("source"), "");
            boolean embedded = source.startsWith("data:");
            String path = text(texture.get("relative_path"), text(texture.get("path"), embedded ? "" : source));
            int index = textures.size();
            for (String id : List.of(text(texture.get("uuid"), ""), text(texture.get("id"), ""), name)) {
                if (!id.isEmpty()) ids.putIfAbsent(id, index);
            }
            var emission = "emissive".equalsIgnoreCase(text(texture.get("render_mode"), ""))
                    ? BBModel.Emission.INVERTED_ALPHA
                    : flag(texture.get("emissive"), false) ? BBModel.Emission.MASK : BBModel.Emission.NONE;
            textures.add(new Texture(name, emission, embedded ? source : null, normalizedPath(path),
                    positiveInt(texture.get("uv_width"), width), positiveInt(texture.get("uv_height"), height)));
        }
        return new TextureTable(textures, ids);
    }

    private static String normalizedPath(String path) {
        path = path.strip().replace('\\', '/');
        while (path.startsWith("./")) path = path.substring(2);
        return path.isEmpty() ? null : path;
    }

    record TextureTable(List<Texture> textures, Map<String, Integer> ids) {
        int index(JsonElement value) {
            if (value == null || !value.isJsonPrimitive() || value.getAsJsonPrimitive().isBoolean()) return -1;
            if (value.getAsJsonPrimitive().isNumber()) {
                double index = number(value, -1);
                return index >= 0 && index < textures.size() && index == (int) index ? (int) index : -1;
            }
            String name = value.getAsString();
            if (name.startsWith("#")) name = name.substring(1);
            Integer named = ids.get(name);
            if (named != null) return named;
            int index = integer(name, -1);
            return index >= 0 && index < textures.size() ? index : -1;
        }
    }

    private static Map<String, Clip> clips(JsonObject model, Map<String, String> names, boolean legacyAnimation) {
        Map<String, Clip> clips = new LinkedHashMap<>();
        for (JsonElement value : array(model.get("animations"))) {
            JsonObject animation = object(value);
            String name = text(animation.get("name"), "");
            if (name.isEmpty()) continue;
            Loop loop = switch (text(animation.get("loop"), "")) {
                case "loop", "true" -> Loop.LOOP;
                case "hold" -> Loop.HOLD;
                default -> Loop.ONCE;
            };
            double length = ticks(animation.get("length"));
            double lastTick = 0;
            Map<String, Map<Channel, List<Key>>> tracks = new LinkedHashMap<>();
            List<Event> events = new ArrayList<>();
            for (var entry : object(animation.get("animators")).entrySet()) {
                JsonObject animator = object(entry.getValue());
                String bone = names.getOrDefault(entry.getKey(), text(animator.get("name"), entry.getKey()));
                for (JsonElement rawFrame : array(animator.get("keyframes"))) {
                    JsonObject frame = object(rawFrame);
                    double tick = ticks(frame.get("time"));
                    if (tick < 0 || !Double.isFinite(tick)) continue;
                    JsonArray points = array(frame.get("data_points"));
                    String channelName = text(frame.get("channel"), "");
                    EventType eventType = switch (channelName) {
                        case "sound" -> EventType.SOUND;
                        case "particle" -> EventType.PARTICLE;
                        case "timeline", "instruction" -> EventType.INSTRUCTION;
                        default -> null;
                    };
                    if (eventType != null) {
                        for (JsonElement point : points) {
                            JsonObject data = object(point);
                            String payload = eventType == EventType.INSTRUCTION
                                    ? text(data.get("script"), text(data.get("instruction"), ""))
                                    : text(data.get("effect"), text(data.get("file"), ""));
                            if (!payload.isEmpty()) events.add(new Event(tick, eventType, payload));
                        }
                        lastTick = Math.max(lastTick, tick);
                        continue;
                    }
                    Channel channel = switch (channelName) {
                        case "position" -> Channel.POSITION;
                        case "rotation" -> Channel.ROTATION;
                        case "scale" -> Channel.SCALE;
                        case "visibility" -> Channel.VISIBILITY;
                        default -> null;
                    };
                    if (channel == null || points.isEmpty() || bone.isEmpty()) continue;
                    Vec incoming = keyValue(points.get(0), channel, legacyAnimation);
                    Vec outgoing = points.size() > 1 ? keyValue(points.get(1), channel, legacyAnimation) : incoming;
                    String easing = text(frame.get("easing"), text(frame.get("interpolation"), "linear"));
                    tracks.computeIfAbsent(bone, unused -> new EnumMap<>(Channel.class))
                            .computeIfAbsent(channel, unused -> new ArrayList<>())
                            .add(new Key(tick, outgoing, incoming, easing));
                    lastTick = Math.max(lastTick, tick);
                }
            }
            clips.put(name, new Clip(name, Math.max(Double.isFinite(length) ? length : 0, lastTick), loop, tracks, events));
        }
        return clips;
    }

    private static double ticks(JsonElement seconds) {
        return number(seconds, 0) * TICKS_PER_SECOND;
    }

    private static Vec keyValue(JsonElement point, Channel channel, boolean legacy) {
        JsonObject key = object(point);
        if (channel == Channel.VISIBILITY) {
            JsonElement value = key.has("visibility") ? key.get("visibility") : key.has("x") ? key.get("x") : point;
            float visibility = scalar(value, 1);
            return new Vec(visibility, visibility, visibility);
        }
        Vec value = vector(point, channel == Channel.SCALE ? ONE : ZERO);
        // Blockbench 5 migrated animation signs; saved element transforms already use scene axes.
        return switch (channel) {
            case POSITION -> new Vec((legacy ? -value.x() : value.x()) * PIXEL, value.y() * PIXEL, value.z() * PIXEL);
            case ROTATION -> radians(legacy ? new Vec(-value.x(), -value.y(), value.z()) : value);
            default -> value;
        };
    }

    private static Map<String, Display> displays(JsonObject display) {
        Map<String, Display> result = new LinkedHashMap<>();
        for (var entry : display.entrySet()) {
            if (!entry.getValue().isJsonObject()) continue;
            JsonObject transform = entry.getValue().getAsJsonObject();
            Vec translation = vector(transform.get("translation"), ZERO);
            Vec rotation = radians(vector(transform.get("rotation"), ZERO));
            Vec scale = vector(transform.get("scale"), ONE);
            JsonArray mirror = array(transform.get("mirror"));
            Vec signedScale = new Vec(flag(at(mirror, 0), false) ? -Math.abs(scale.x()) : scale.x(),
                    flag(at(mirror, 1), false) ? -Math.abs(scale.y()) : scale.y(),
                    flag(at(mirror, 2), false) ? -Math.abs(scale.z()) : scale.z());
            result.put(entry.getKey(), new Display(new Vec(translation.x() * PIXEL, translation.y() * PIXEL,
                    translation.z() * PIXEL), rotation, signedScale));
        }
        return result;
    }

    static JsonArray array(JsonElement value) {
        return value != null && value.isJsonArray() ? value.getAsJsonArray() : new JsonArray();
    }

    static JsonObject object(JsonElement value) {
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : new JsonObject();
    }

    static JsonElement at(JsonArray array, int index) {
        return index < array.size() ? array.get(index) : null;
    }

    static String text(JsonElement value, String fallback) {
        if (value == null || !value.isJsonPrimitive()) return fallback;
        String text = value.getAsString();
        return text.isBlank() ? fallback : text;
    }

    static boolean flag(JsonElement value, boolean fallback) {
        if (value != null && value.isJsonPrimitive()) {
            return switch (value.getAsString()) {
                case "true", "1" -> true;
                case "false", "0" -> false;
                default -> fallback;
            };
        }
        return fallback;
    }

    static double number(JsonElement value, double fallback) {
        if (value == null || !value.isJsonPrimitive()) return fallback;
        if (value.getAsJsonPrimitive().isBoolean()) return value.getAsBoolean() ? 1 : 0;
        try {
            double result = value.getAsDouble();
            return Double.isFinite(result) ? result : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    static Vec vector(JsonElement value, Vec fallback) {
        if (value != null && value.isJsonArray()) {
            JsonArray array = value.getAsJsonArray();
            return new Vec(scalar(at(array, 0), fallback.x()), scalar(at(array, 1), fallback.y()),
                    scalar(at(array, 2), fallback.z()));
        }
        JsonObject object = object(value);
        return new Vec(scalar(object.get("x"), fallback.x()), scalar(object.get("y"), fallback.y()),
                scalar(object.get("z"), fallback.z()));
    }

    private static float scalar(JsonElement value, float fallback) {
        float result = (float) number(value, fallback);
        return Float.isFinite(result) ? result : fallback;
    }

    static Vec radians(Vec degrees) {
        return new Vec((float) Math.toRadians(degrees.x()), (float) Math.toRadians(degrees.y()),
                (float) Math.toRadians(degrees.z()));
    }

    private static int positiveInt(JsonElement value, int fallback) {
        double result = number(value, fallback);
        return result >= 1 && result <= Integer.MAX_VALUE ? (int) result : fallback;
    }

    private static int integer(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static boolean olderThan(String version, int major, int minor) {
        String[] parts = version.split("[.\\-]", 3);
        int actualMajor = integer(parts[0], -1);
        if (actualMajor < 0) return false;
        int actualMinor = parts.length > 1 ? integer(parts[1], 0) : 0;
        return actualMajor < major || actualMajor == major && actualMinor < minor;
    }
}
