package com.example.backrooms.client.bbmodel.model;

import com.example.backrooms.client.bbmodel.animation.BBAnimations.Channel;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Event;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.EventType;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Key;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Loop;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Vec;
import com.example.backrooms.client.bbmodel.model.BBModel.Bone;
import com.example.backrooms.client.bbmodel.model.BBModel.Quad;
import com.example.backrooms.client.bbmodel.model.BBModel.Vertex;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class BBModelParserRegression {
    public static void main(String[] args) throws IOException {
        realityAnchor();
        meshWinding();
        meshTriangulation();
        rotatedCubeAndDisplays();
        migratedAnimation();
    }

    private static void realityAnchor() throws IOException {
        var stream = BBModelParserRegression.class.getResourceAsStream("/assets/backrooms/bbmodels/reality_anchor.bbmodel");
        assert stream != null : "Missing the bundled Reality Anchor Blockbench project";
        BBModel model;
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            model = BBModelParser.parse(reader);
        }
        assert model.roots().size() == 1;
        Bone root = model.roots().get(0);
        assert root.name().equals("ra_1");
        List<Bone> bones = descendants(root);
        assert bones.size() == 15 : bones.size();
        Bone front = named(bones, "front_controls");
        near(front.pivot().z(), -7 / 16.0);
        Bone gauge = named(front.children(), "gauge_needle");
        near(gauge.pivot().x(), 3.04 / 16.0);
        near(gauge.pivot().y(), (8.165 - 7) / 16.0);
        near(gauge.pivot().z(), (-7.281 + 7) / 16.0);
        assert model.textures().size() == 2;
        assert model.textures().get(0).name().equals("ra1_albedo.png");
        assert !model.textures().get(0).emissive();
        assert model.textures().get(1).name().equals("ra1_blockbench_lights.png");
        assert model.textures().get(1).emissive();
        for (var texture : model.textures()) {
            assert texture.uvWidth() == 256 && texture.uvHeight() == 256;
            assert texture.source().startsWith("data:image/png;base64,");
            assert texture.path() == null;
        }
        List<Quad> quads = bones.stream().flatMap(bone -> bone.quads().stream()).toList();
        assert quads.size() == 3828 : quads.size();
        assert quads.stream().filter(quad -> quad.texture() == 0).count() == 3736;
        assert quads.stream().filter(quad -> quad.texture() == 1).count() == 92;
        Quad northFoot = named(bones, "base_static").quads().get(0);
        near(northFoot.normal().z(), -1);
        near(northFoot.a().x(), 0.5);
        near(northFoot.a().z(), -0.5);
        for (Quad quad : quads) {
            assert quad.c().equals(quad.d());
            winding(quad);
            for (Vertex vertex : List.of(quad.a(), quad.b(), quad.c(), quad.d())) {
                assert vertex.u() > 0 && vertex.u() < 1;
                assert vertex.v() > 0 && vertex.v() < 1;
            }
        }
        near(root.children().stream().filter(bone -> bone.name().equals("top_cap")).findFirst().orElseThrow().pivot().y(),
                26.69 / 16.0);
        assert model.clips().keySet().equals(Set.of("deploy", "retract", "idle_powered", "controls_test"));
        var deploy = model.clips().get("deploy");
        assert deploy.loop() == Loop.HOLD;
        near(deploy.length(), 39);
        var topCap = deploy.tracks().get("top_cap").get(Channel.POSITION);
        near(topCap.get(0).value().y(), -8.98 / 16.0);
        near(topCap.get(topCap.size() - 1).value().y(), 0);
        var retract = model.clips().get("retract");
        near(retract.tracks().get("switch_1").get(Channel.ROTATION).get(0).value().x(), Math.toRadians(39));
        near(deploy.tracks().get("gauge_needle").get(Channel.ROTATION).get(1).value().z(), Math.toRadians(-67));
        assert model.clips().get("idle_powered").loop() == Loop.LOOP;
        near(model.clips().get("idle_powered").length(), 48);
    }

    private static void meshWinding() {
        BBModel model = parse("""
                {
                  "resolution":{"width":64,"height":64},
                  "textures":[{"uuid":"tex","name":"plane.png","uv_width":32,"uv_height":16}],
                  "elements":[{"type":"mesh","uuid":"m","origin":[16,0,0],
                    "vertices":{"a":[0,0,0],"b":[16,8,0],"c":[16,12,16],"d":[0,4,16],"e":[8,4,0],"f":[4,3,4]},
                    "faces":{
                      "shuffled":{"texture":"tex","vertices":["a","b","d","c"],
                        "uv":{"d":[0,8],"b":[16,0],"c":[16,8],"a":[0,0]}},
                      "opposite":{"texture":0,"vertices":["a","d","b","c"]},
                      "other_diagonal":{"texture":0,"vertices":["a","c","b","d"]},
                      "collinear":{"texture":0,"vertices":["a","e","b","d"]},
                      "concave":{"texture":0,"vertices":["a","f","b","d"]},
                      "triangle":{"texture":0,"vertices":["a","b","d"]},
                      "line":{"texture":0,"vertices":["a","e","b"]},
                      "disabled":{"texture":0,"vertices":["a","b","c"],"enabled":false},
                      "untextured":{"texture":null,"vertices":["a","b","c"]}
                    }
                  }],
                  "outliner":["m"]
                }
                """);
        Bone root = model.roots().get(0);
        assert root.name().isEmpty();
        assert root.pivot().equals(new Vec(0, 0, 0));
        assert root.quads().size() == 11;
        Vec normal = root.quads().get(0).normal();
        assert normal.x() > 0 && normal.y() < 0 && normal.z() > 0 : normal;
        for (int i = 0; i < root.quads().size(); i++) {
            Quad quad = root.quads().get(i);
            assert quad.c().equals(quad.d());
            winding(quad);
            int sign = i == 2 || i == 3 ? -1 : 1;
            near(quad.normal().x(), sign * normal.x());
            near(quad.normal().y(), sign * normal.y());
            near(quad.normal().z(), sign * normal.z());
            if (i < 2) {
                for (Vertex vertex : List.of(quad.a(), quad.b(), quad.c())) {
                    assert vertex.x() == 1 || vertex.x() == 2;
                    near(vertex.u(), (vertex.x() - 1) / 2);
                    near(vertex.v(), vertex.z() / 2);
                }
            }
        }
    }

    private static void meshTriangulation() {
        BBModel model = parse("""
                {
                  "textures":[{"name":"mesh.png"}],
                  "elements":[
                    {"type":"mesh","vertices":{"a":[0,0,0],"b":[16,0,0],"c":[24,8,0],
                      "d":[16,16,0],"e":[0,16,0],"f":[-8,8,0]},
                      "faces":{
                        "ordered":{"texture":0,"vertices":["a","b","c","d","e","f"]},
                        "shuffled":{"texture":0,"vertices":["a","c","e","b","f","d"]},
                        "reversed":{"texture":0,"vertices":["a","f","e","d","c","b"]}
                      }},
                    {"type":"mesh","vertices":{"a":[0,0,0],"b":[16,0,0],"c":[16,16,0],"d":[0,16,16]},
                      "faces":{"folded":{"texture":0,"vertices":["a","b","c","d"]}}}
                  ]
                }
                """);
        List<Quad> triangles = model.roots().get(0).quads();
        assert triangles.size() == 14 : triangles.size();
        for (int i = 0; i < 12; i++) {
            near(triangles.get(i).normal().z(), i < 8 ? 1 : -1);
        }
        assert triangles.get(12).normal().equals(new Vec(0, 0, 1));
        Vec folded = triangles.get(13).normal();
        near(folded.x(), 1 / Math.sqrt(3));
        near(folded.y(), -1 / Math.sqrt(3));
        near(folded.z(), 1 / Math.sqrt(3));
        for (Quad triangle : triangles) {
            assert triangle.c().equals(triangle.d());
            winding(triangle);
        }
    }

    private static void rotatedCubeAndDisplays() {
        BBModel model = parse("""
                {
                  "meta":{"format_version":"5.0"},
                  "resolution":{"width":32,"height":64},
                  "textures":[{"name":"cube.png","relative_path":"./textures\\\\cube.png"}],
                  "groups":[{"uuid":"parent","name":"main","origin":[8,4,0],"rotation":[15,30,45]},
                            {"uuid":"child","name":"nested","origin":[8,20,-8]}],
                  "elements":[
                    {"type":"cube","uuid":"cube","from":[8,20,-8],"to":[24,36,8],
                     "origin":[8,20,-8],"inflate":1,"rotation":[0,90,0],
                     "faces":{"north":{"texture":0,"uv":[2,4,12,20],"rotation":90},
                              "up":{"texture":0,"enabled":false},"down":{"texture":false},
                              "south":{"texture":null},"east":{"texture":-1}}},
                    {"type":"cube","uuid":"hidden","visibility":false,"from":[0,0,0],"to":[16,16,16],
                     "faces":{"north":{"texture":0,"uv":[0,0,32,64]}}}
                  ],
                  "outliner":[{"uuid":"parent","children":[{"uuid":"child","children":["cube","hidden"]}]}],
                  "display":{"gui":{"translation":[8,-4,16],"rotation":[30,45,90],
                                    "scale":[0.5,0.75,1],"mirror":[true,false,false]},"ground":{}}
                }
                """);
        assert model.textures().get(0).path().equals("textures/cube.png");
        Bone main = model.roots().get(0);
        assert main.pivot().equals(new Vec(0.5f, 0.25f, 0));
        near(main.rotation().x(), Math.toRadians(15));
        near(main.rotation().y(), Math.toRadians(30));
        near(main.rotation().z(), Math.toRadians(45));
        Bone nested = main.children().get(0);
        assert nested.pivot().equals(new Vec(0, 1, -0.5f));
        assert nested.quads().size() == 1 : nested.quads().size();
        Quad north = nested.quads().get(0);
        assert !north.c().equals(north.d());
        near(north.normal().x(), -1);
        near(north.normal().z(), 0);
        near(north.a().x(), -1 / 16.0);
        near(north.a().y(), 17 / 16.0);
        near(north.a().z(), -17 / 16.0);
        near(north.a().u(), 2 / 32.0);
        near(north.a().v(), 20 / 64.0);
        near(north.b().u(), 12 / 32.0);
        near(north.b().v(), 20 / 64.0);
        winding(north);
        assert model.displays().get("gui").translation().equals(new Vec(0.5f, -0.25f, 1));
        assert model.displays().get("gui").scale().equals(new Vec(-0.5f, 0.75f, 1));
        near(model.displays().get("gui").rotation().z(), Math.PI / 2);
        assert model.displays().get("ground").scale().equals(new Vec(1, 1, 1));
    }

    private static void migratedAnimation() {
        String fixture = """
                {
                  "meta":{"format_version":"VERSION"},
                  "outliner":[{"uuid":"b","name":"leg","children":[]}],
                  "animations":[{"name":"walk","loop":"loop","length":2,"animators":{
                    "b":{"name":"stale","keyframes":[
                      {"channel":"position","time":1,"interpolation":"step","easing":"easeOutBack",
                       "data_points":[{"x":"4","y":"8","z":"-16"},{"x":"16","y":"0","z":"8"}]},
                      {"channel":"position","time":0,"interpolation":"linear","data_points":[{"x":"0"}]},
                      {"channel":"rotation","time":0.5,"data_points":[{"x":"90","y":"-45","z":"30"}]},
                      {"channel":"scale","time":0,"data_points":[{"x":0.5,"y":1.5}]},
                      {"channel":"visibility","time":1.5,"data_points":[{"x":false}]}
                    ]},
                    "effects":{"keyframes":[
                      {"channel":"sound","time":1.25,"data_points":[{"effect":"backrooms:switch"}]},
                      {"channel":"timeline","time":0.5,"data_points":[{"script":"blink"}]},
                      {"channel":"particle","time":1.75,"data_points":[{"effect":"minecraft:flame"}]}
                    ]}
                  }}]
                }
                """;
        for (String version : List.of("4.10", "5.0")) {
            var clip = parse(fixture.replace("VERSION", version)).clips().get("walk");
            boolean legacy = version.startsWith("4");
            float sign = legacy ? -1 : 1;
            assert clip.loop() == Loop.LOOP;
            near(clip.length(), 40);
            assert clip.tracks().keySet().equals(Set.of("leg"));
            var tracks = clip.tracks().get("leg");
            Key first = tracks.get(Channel.POSITION).get(0);
            near(first.tick(), 0);
            assert first.incoming().equals(first.value());
            Key next = tracks.get(Channel.POSITION).get(1);
            near(next.tick(), 20);
            assert next.incoming().equals(new Vec(0.25f * sign, 0.5f, -1));
            assert next.value().equals(new Vec(sign, 0, 0.5f));
            assert next.easing().equals("easeOutBack");
            Key rotation = tracks.get(Channel.ROTATION).get(0);
            near(rotation.value().x(), sign * Math.PI / 2);
            near(rotation.value().y(), -sign * Math.PI / 4);
            near(rotation.value().z(), Math.PI / 6);
            assert tracks.get(Channel.SCALE).get(0).value().equals(new Vec(0.5f, 1.5f, 1));
            near(tracks.get(Channel.VISIBILITY).get(0).value().x(), 0);
            assert clip.events().equals(List.of(new Event(10, EventType.INSTRUCTION, "blink"),
                    new Event(25, EventType.SOUND, "backrooms:switch"), new Event(35, EventType.PARTICLE, "minecraft:flame")));
        }
    }

    private static BBModel parse(String value) {
        return BBModelParser.parse(new StringReader(value));
    }

    private static List<Bone> descendants(Bone bone) {
        List<Bone> result = new ArrayList<>();
        result.add(bone);
        for (Bone child : bone.children()) result.addAll(descendants(child));
        return result;
    }

    private static Bone named(List<Bone> bones, String name) {
        return bones.stream().filter(bone -> bone.name().equals(name)).findFirst().orElseThrow();
    }

    private static void winding(Quad quad) {
        near(quad.normal().x() * quad.normal().x() + quad.normal().y() * quad.normal().y()
                + quad.normal().z() * quad.normal().z(), 1);
        assert crossDot(quad.a(), quad.b(), quad.c(), quad.normal()) > 0 : quad;
        if (!quad.c().equals(quad.d())) assert crossDot(quad.a(), quad.c(), quad.d(), quad.normal()) > 0 : quad;
    }

    private static double crossDot(Vertex a, Vertex b, Vertex c, Vec normal) {
        double x = b.x() - a.x(), y = b.y() - a.y(), z = b.z() - a.z();
        double u = c.x() - a.x(), v = c.y() - a.y(), w = c.z() - a.z();
        return (y * w - z * v) * normal.x() + (z * u - x * w) * normal.y() + (x * v - y * u) * normal.z();
    }

    private static void near(double actual, double expected) {
        assert Math.abs(actual - expected) < 1e-6 : "Expected " + expected + ", got " + actual;
    }
}
