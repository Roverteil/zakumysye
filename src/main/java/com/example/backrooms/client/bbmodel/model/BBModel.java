package com.example.backrooms.client.bbmodel.model;

import com.example.backrooms.client.bbmodel.animation.BBAnimations.Clip;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Vec;

import java.util.List;
import java.util.Map;

public record BBModel(List<Bone> roots, Map<String, Clip> clips, List<Texture> textures,
                      Map<String, Display> displays) {
    public BBModel {
        roots = List.copyOf(roots);
        clips = Map.copyOf(clips);
        textures = List.copyOf(textures);
        displays = Map.copyOf(displays);
    }

    public record Bone(String name, Vec pivot, Vec rotation, List<Quad> quads, List<Bone> children) {
        public Bone {
            quads = List.copyOf(quads);
            children = List.copyOf(children);
        }
    }

    public record Quad(int texture, Vec normal, Vertex a, Vertex b, Vertex c, Vertex d) {}

    public record Vertex(float x, float y, float z, float u, float v) {}

    public enum Emission { NONE, MASK, INVERTED_ALPHA }

    public record Texture(String name, Emission emission, String source, String path, int uvWidth, int uvHeight) {
        public boolean emissive() {
            return emission != Emission.NONE;
        }
    }

    public record Display(Vec translation, Vec rotation, Vec scale) {}
}
