package com.example.backrooms.client.bbmodel.render;

import com.example.backrooms.client.bbmodel.animation.BBAnimations.Vec;
import com.example.backrooms.client.bbmodel.model.BBModel.Bone;
import com.example.backrooms.client.bbmodel.model.BBModel.Quad;
import com.example.backrooms.client.bbmodel.model.BBModel.Vertex;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

record BBGeometry(List<BBGeometry.BakedBone> roots, BBGeometry.Bounds bounds, Map<String, List<Bone>> bonePaths) {
    static BBGeometry bake(List<Bone> roots, int[] companions, int missingMaterial) {
        BoundsBuilder bounds = new BoundsBuilder();
        Map<String, List<Bone>> paths = new LinkedHashMap<>();
        List<BakedBone> baked = bakeBones(roots, companions, missingMaterial, new Matrix4f(), bounds, paths, new ArrayList<>());
        return new BBGeometry(baked, bounds.build(), Map.copyOf(paths));
    }

    private static List<BakedBone> bakeBones(List<Bone> bones, int[] companions, int missingMaterial,
                                              Matrix4f parent, BoundsBuilder bounds,
                                              Map<String, List<Bone>> paths, List<Bone> path) {
        List<BakedBone> baked = new ArrayList<>(bones.size());
        for (Bone bone : bones) {
            Vec p = bone.pivot();
            Vec r = bone.rotation();
            Matrix4f rest = new Matrix4f(parent).translate(p.x(), p.y(), p.z()).rotateZYX(r.z(), r.y(), r.x());
            Map<Integer, List<Quad>> base = new LinkedHashMap<>();
            Map<Integer, List<Quad>> emissive = new LinkedHashMap<>();
            for (Quad quad : bone.quads()) {
                int texture = quad.texture();
                boolean validTexture = texture >= 0 && texture < companions.length;
                add(base, validTexture ? texture : missingMaterial, quad);
                if (validTexture && companions[texture] >= 0) {
                    add(emissive, companions[texture], quad);
                }
                bounds.include(rest, quad.a());
                bounds.include(rest, quad.b());
                bounds.include(rest, quad.c());
                bounds.include(rest, quad.d());
            }
            path.add(bone);
            paths.putIfAbsent(bone.name(), List.copyOf(path));
            List<BakedBone> children = bakeBones(bone.children(), companions, missingMaterial, rest, bounds, paths, path);
            path.remove(path.size() - 1);
            boolean glows = !emissive.isEmpty() || children.stream().anyMatch(BakedBone::glows);
            baked.add(new BakedBone(bone, surfaces(base), surfaces(emissive), children, glows));
        }
        return List.copyOf(baked);
    }

    private static void add(Map<Integer, List<Quad>> groups, int texture, Quad quad) {
        groups.computeIfAbsent(texture, ignored -> new ArrayList<>()).add(quad);
    }

    private static List<Surface> surfaces(Map<Integer, List<Quad>> groups) {
        return groups.entrySet().stream()
                .map(entry -> new Surface(entry.getKey(), List.copyOf(entry.getValue())))
                .toList();
    }

    record BakedBone(Bone source, List<Surface> base, List<Surface> emissive,
                     List<BakedBone> children, boolean glows) {}

    record Surface(int texture, List<Quad> quads) {}

    record Bounds(float centerX, float centerY, float centerZ, float longestSide) {}

    private static final class BoundsBuilder {
        private final Vector3f min = new Vector3f(Float.POSITIVE_INFINITY);
        private final Vector3f max = new Vector3f(Float.NEGATIVE_INFINITY);
        private final Vector3f position = new Vector3f();

        void include(Matrix4f rest, Vertex v) {
            rest.transformPosition(position.set(v.x(), v.y(), v.z()));
            min.min(position);
            max.max(position);
        }

        Bounds build() {
            if (!Float.isFinite(min.x)) {
                return new Bounds(0, 0, 0, 0);
            }
            return new Bounds((min.x + max.x) * 0.5F, (min.y + max.y) * 0.5F, (min.z + max.z) * 0.5F,
                    Math.max(max.x - min.x, Math.max(max.y - min.y, max.z - min.z)));
        }
    }
}
