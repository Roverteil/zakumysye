package com.example.backrooms.client.bbmodel.model;

import com.example.backrooms.client.bbmodel.animation.BBAnimations.Vec;
import com.example.backrooms.client.bbmodel.model.BBModel.Quad;
import com.example.backrooms.client.bbmodel.model.BBModel.Texture;
import com.example.backrooms.client.bbmodel.model.BBModel.Vertex;
import com.example.backrooms.client.bbmodel.model.BBModelParser.TextureTable;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import static com.example.backrooms.client.bbmodel.model.BBModelParser.*;

final class BBGeometry {
    private BBGeometry() {}

    static void bake(JsonObject element, Vec parent, TextureTable textures, boolean boxUv, List<Quad> output) {
        String type = text(element.get("type"), element.has("vertices") ? "mesh" : "cube");
        switch (type) {
            case "mesh" -> mesh(element, parent, textures, output);
            case "cube" -> cube(element, parent, textures, flag(element.get("box_uv"), boxUv), output);
        }
    }

    private static void mesh(JsonObject element, Vec parent, TextureTable textures, List<Quad> output) {
        Point offset = Point.of(vector(element.get("origin"), ZERO)).subtract(Point.of(parent));
        Rotation rotation = new Rotation(vector(element.get("rotation"), ZERO));
        JsonObject vertices = object(element.get("vertices"));
        for (var entry : object(element.get("faces")).entrySet()) {
            JsonObject face = object(entry.getValue());
            int textureIndex = textureIndex(face, textures);
            if (textureIndex < 0) continue;
            JsonArray ids = array(face.get("vertices"));
            if (ids.size() < 3) continue;
            JsonObject uv = object(face.get("uv"));
            List<Corner> corners = new ArrayList<>(ids.size());
            for (JsonElement id : ids) {
                String key = text(id, "");
                JsonElement position = vertices.get(key);
                if (position == null || !position.isJsonArray() || position.getAsJsonArray().size() < 3) break;
                JsonArray texel = array(uv.get(key));
                corners.add(new Corner(Point.of(vector(position, ZERO)), number(at(texel, 0), 0),
                        number(at(texel, 1), 0)));
            }
            if (corners.size() != ids.size()) continue;
            Orientation orientation = orient(corners);
            if (orientation == null) continue;
            Texture texture = textures.textures().get(textureIndex);
            for (Triangle triangle : triangulate(corners, orientation)) {
                Vertex a = vertex(triangle.a(), rotation, offset, texture);
                Vertex b = vertex(triangle.b(), rotation, offset, texture);
                Vertex c = vertex(triangle.c(), rotation, offset, texture);
                Point normal = triangle(triangle.a(), triangle.b(), triangle.c()).unit();
                output.add(new Quad(textureIndex, rotation.apply(normal).vector(), a, b, c, c));
            }
        }
    }

    private static Orientation orient(List<Corner> corners) {
        Point strongest = null;
        double strongestLength = 0;
        Corner first = corners.get(0);
        for (int i = 1; i < corners.size() - 1; i++) {
            for (int j = i + 1; j < corners.size(); j++) {
                Point candidate = triangle(first, corners.get(i), corners.get(j));
                double length = candidate.lengthSquared();
                if (length > strongestLength) {
                    strongestLength = length;
                    strongest = candidate;
                }
            }
        }
        if (strongest == null) return null;

        double areaScale = Math.sqrt(strongestLength);
        Orientation orientation = new Orientation(strongest.scale(1 / areaScale), areaScale * 1.0e-8);
        if (corners.size() == 3) return orientation;
        double area = 0;
        for (int i = 1; i < corners.size() - 1; i++) {
            area += orientation.area(first, corners.get(i), corners.get(i + 1));
        }
        if (Math.abs(area) > orientation.tolerance() && !crossesBoundary(corners, orientation)) {
            return orientation.toward(area);
        }

        double side = firstReliableSide(corners, orientation);
        Corner start = first;
        if (corners.size() == 4) {
            Corner b = corners.get(1), c = corners.get(2), d = corners.get(3);
            double abc = orientation.area(first, b, c);
            if (Math.abs(abc) > orientation.tolerance()) {
                // Blockbench treats a diagonal in the saved prefix as the rendering diagonal.
                if (orientation.opposite(abc, orientation.area(b, c, d))) {
                    side = abc;
                    start = c;
                } else if (orientation.opposite(abc, orientation.area(first, b, d))) {
                    side = -abc;
                }
            }
        }
        orientation = orientation.toward(side);
        sortAroundCenter(corners, start, orientation.normal());
        return orientation;
    }

    private static boolean crossesBoundary(List<Corner> corners, Orientation orientation) {
        int size = corners.size();
        for (int i = 0; i < size - 2; i++) {
            Corner a = corners.get(i), b = corners.get(i + 1);
            for (int j = i + 2; j < size; j++) {
                if (i == 0 && j == size - 1) continue;
                Corner c = corners.get(j), d = corners.get((j + 1) % size);
                if (orientation.opposite(orientation.area(a, b, c), orientation.area(a, b, d))
                        && orientation.opposite(orientation.area(c, d, a), orientation.area(c, d, b))) return true;
            }
        }
        return false;
    }

    private static double firstReliableSide(List<Corner> corners, Orientation orientation) {
        Corner first = corners.get(0);
        for (int i = 1; i < corners.size() - 1; i++) {
            for (int j = i + 1; j < corners.size(); j++) {
                double area = orientation.area(first, corners.get(i), corners.get(j));
                if (Math.abs(area) > orientation.tolerance()) return area;
            }
        }
        return 1;
    }

    private static List<Triangle> triangulate(List<Corner> corners, Orientation orientation) {
        int size = corners.size();
        List<Triangle> triangles = new ArrayList<>(size - 2);
        for (int start = 0; start < size; start++) {
            triangles.clear();
            Corner a = corners.get(start);
            for (int i = 1; i < size - 1; i++) {
                Corner b = corners.get((start + i) % size), c = corners.get((start + i + 1) % size);
                if (orientation.area(a, b, c) <= orientation.tolerance()) break;
                triangles.add(new Triangle(a, b, c));
            }
            if (triangles.size() == size - 2) return triangles;
        }

        // A fan may fail for concave outlines or when every anchor has collinear neighbors.
        triangles.clear();
        List<Corner> outline = new ArrayList<>(corners);
        while (outline.size() >= 3) {
            int ear = -1;
            for (int i = 0; i < outline.size(); i++) {
                Corner a = outline.get((i + outline.size() - 1) % outline.size());
                Corner b = outline.get(i);
                Corner c = outline.get((i + 1) % outline.size());
                if (orientation.area(a, b, c) <= orientation.tolerance()) continue;
                boolean occupied = false;
                for (Corner point : outline) {
                    if (point == a || point == b || point == c) continue;
                    double margin = -orientation.tolerance();
                    if (orientation.area(a, b, point) >= margin && orientation.area(b, c, point) >= margin
                            && orientation.area(c, a, point) >= margin) {
                        occupied = true;
                        break;
                    }
                }
                if (occupied) continue;
                triangles.add(new Triangle(a, b, c));
                ear = i;
                break;
            }
            if (ear < 0) return List.of();
            outline.remove(ear);
        }
        return triangles;
    }

    private static void sortAroundCenter(List<Corner> corners, Corner start, Point normal) {
        Point center = Point.ZERO;
        for (Corner corner : corners) center = center.add(corner.position());
        Point centroid = center.scale(1.0 / corners.size());
        Point reference = corners.stream().map(corner -> corner.position().subtract(centroid))
                .max(Comparator.comparingDouble(delta -> normal.cross(delta).lengthSquared())).orElseThrow();
        Point tangent = normal.cross(reference).unit();
        Point bitangent = normal.cross(tangent);
        corners.sort(Comparator.comparingDouble(corner -> {
            Point radial = corner.position().subtract(centroid);
            return Math.atan2(radial.dot(bitangent), radial.dot(tangent));
        }));
        Collections.rotate(corners, -corners.indexOf(start));
    }

    private static Point triangle(Corner a, Corner b, Corner c) {
        return b.position().subtract(a.position()).cross(c.position().subtract(a.position()));
    }

    private static void cube(JsonObject element, Vec parent, TextureTable textures, boolean boxUv, List<Quad> output) {
        if (!element.has("from") || !element.has("to")) return;
        Point from = Point.of(vector(element.get("from"), ZERO));
        Point to = Point.of(vector(element.get("to"), ZERO));
        JsonElement rotationValue = element.get("rotation");
        JsonObject axisRotation = object(rotationValue);
        Vec origin = vector(element.get("origin"), vector(axisRotation.get("origin"), ZERO));
        Point offset = Point.of(origin).subtract(Point.of(parent));
        Point center = from.add(to).scale(0.5).subtract(Point.of(origin));
        Point size = to.subtract(from);
        double inflate = number(element.get("inflate"), 0);
        Point extent = size.scale(0.5).add(new Point(inflate, inflate, inflate))
                .multiply(Point.of(vector(element.get("stretch"), ONE)));
        Rotation rotation = new Rotation(axisRotation.has("axis") ? axisAngles(axisRotation) : vector(rotationValue, ZERO));
        boolean mirror = flag(element.get("mirror_uv"), false);
        JsonArray uvOffset = array(element.get("uv_offset"));
        JsonObject faces = object(element.get("faces"));
        for (CubeSide side : CubeSide.values()) {
            JsonObject face = object(faces.get(side.key));
            int textureIndex = textureIndex(face, textures);
            if (textureIndex < 0) continue;
            Point middle = center.add(extent.multiply(side.normal));
            Point right = extent.multiply(side.right);
            Point top = extent.multiply(side.top);
            if (right.lengthSquared() == 0 || top.lengthSquared() == 0) continue;
            Point leftTop = middle.subtract(right).add(top);
            Point leftBottom = middle.subtract(right).subtract(top);
            Point rightBottom = middle.add(right).subtract(top);
            Point rightTop = middle.add(right).add(top);
            double[] uv;
            if (boxUv) {
                uv = boxUv(side, size, mirror, number(at(uvOffset, 0), 0), number(at(uvOffset, 1), 0));
            } else {
                JsonArray coordinates = array(face.get("uv"));
                uv = new double[]{number(at(coordinates, 0), 0), number(at(coordinates, 1), 0),
                        number(at(coordinates, 2), 0), number(at(coordinates, 3), 0)};
            }
            double[] u = {uv[0], uv[0], uv[2], uv[2]};
            double[] v = {uv[1], uv[3], uv[3], uv[1]};
            int turn = Math.floorMod((int) Math.round(number(face.get("rotation"), 0) / 90), 4);
            Point[] positions = {leftTop, leftBottom, rightBottom, rightTop};
            List<Corner> corners = new ArrayList<>(4);
            for (int i = 0; i < 4; i++) {
                int j = (i + turn) % 4;
                corners.add(new Corner(positions[i], u[j], v[j]));
            }
            Point normal = triangle(corners.get(0), corners.get(1), corners.get(2)).unit();
            output.add(quad(corners, rotation, offset, normal, textureIndex, textures.textures().get(textureIndex)));
        }
    }

    private static Vec axisAngles(JsonObject rotation) {
        float angle = (float) number(rotation.get("angle"), 0);
        return switch (text(rotation.get("axis"), "")) {
            case "x" -> new Vec(angle, 0, 0);
            case "y" -> new Vec(0, angle, 0);
            case "z" -> new Vec(0, 0, angle);
            default -> ZERO;
        };
    }

    private static double[] boxUv(CubeSide side, Point size, boolean mirror, double u, double v) {
        double x = size.x(), y = size.y(), z = size.z();
        CubeSide unfolded = mirror ? switch (side) {
            case WEST -> CubeSide.EAST;
            case EAST -> CubeSide.WEST;
            default -> side;
        } : side;
        double[] rect = switch (unfolded) {
            case EAST -> new double[]{0, z, z, z + y};
            case WEST -> new double[]{z + x, z, 2 * z + x, z + y};
            case UP -> new double[]{z + x, z, z, 0};
            case DOWN -> new double[]{z + 2 * x, 0, z + x, z};
            case SOUTH -> new double[]{2 * z + x, z, 2 * z + 2 * x, z + y};
            case NORTH -> new double[]{z, z, z + x, z + y};
        };
        return new double[]{u + rect[mirror ? 2 : 0], v + rect[1], u + rect[mirror ? 0 : 2], v + rect[3]};
    }

    private static int textureIndex(JsonObject face, TextureTable textures) {
        return flag(face.get("enabled"), true) ? textures.index(face.get("texture")) : -1;
    }

    private static Quad quad(List<Corner> corners, Rotation rotation, Point offset, Point normal,
                             int textureIndex, Texture texture) {
        Vertex a = vertex(corners.get(0), rotation, offset, texture);
        Vertex b = vertex(corners.get(1), rotation, offset, texture);
        Vertex c = vertex(corners.get(2), rotation, offset, texture);
        Vertex d = corners.size() == 3 ? c : vertex(corners.get(3), rotation, offset, texture);
        return new Quad(textureIndex, rotation.apply(normal).vector(), a, b, c, d);
    }

    private static Vertex vertex(Corner corner, Rotation rotation, Point offset, Texture texture) {
        Point block = rotation.apply(corner.position()).add(offset).scale(PIXEL);
        return new Vertex((float) block.x(), (float) block.y(), (float) block.z(),
                (float) (corner.u() / texture.uvWidth()), (float) (corner.v() / texture.uvHeight()));
    }

    private enum CubeSide {
        NORTH("north", new Point(0, 0, -1), new Point(-1, 0, 0), new Point(0, 1, 0)),
        SOUTH("south", new Point(0, 0, 1), new Point(1, 0, 0), new Point(0, 1, 0)),
        WEST("west", new Point(-1, 0, 0), new Point(0, 0, 1), new Point(0, 1, 0)),
        EAST("east", new Point(1, 0, 0), new Point(0, 0, -1), new Point(0, 1, 0)),
        DOWN("down", new Point(0, -1, 0), new Point(1, 0, 0), new Point(0, 0, 1)),
        UP("up", new Point(0, 1, 0), new Point(1, 0, 0), new Point(0, 0, -1));

        final String key;
        final Point normal;
        final Point right;
        final Point top;

        CubeSide(String key, Point normal, Point right, Point top) {
            this.key = key;
            this.normal = normal;
            this.right = right;
            this.top = top;
        }
    }

    private record Corner(Point position, double u, double v) {}

    private record Triangle(Corner a, Corner b, Corner c) {}

    private record Orientation(Point normal, double tolerance) {
        double area(Corner a, Corner b, Corner c) {
            return triangle(a, b, c).dot(normal);
        }

        boolean opposite(double a, double b) {
            return a > tolerance && b < -tolerance || a < -tolerance && b > tolerance;
        }

        Orientation toward(double area) {
            return area < 0 ? new Orientation(normal.scale(-1), tolerance) : this;
        }
    }

    private record Rotation(double sinX, double cosX, double sinY, double cosY, double sinZ, double cosZ) {
        Rotation(Vec angles) {
            this(Math.sin(Math.toRadians(angles.x())), Math.cos(Math.toRadians(angles.x())),
                    Math.sin(Math.toRadians(angles.y())), Math.cos(Math.toRadians(angles.y())),
                    Math.sin(Math.toRadians(angles.z())), Math.cos(Math.toRadians(angles.z())));
        }

        Point apply(Point point) {
            double y = point.y() * cosX - point.z() * sinX;
            double z = point.y() * sinX + point.z() * cosX;
            double x = point.x() * cosY + z * sinY;
            return new Point(x * cosZ - y * sinZ, x * sinZ + y * cosZ, z * cosY - point.x() * sinY);
        }
    }

    private record Point(double x, double y, double z) {
        static final Point ZERO = new Point(0, 0, 0);

        static Point of(Vec vec) {
            return new Point(vec.x(), vec.y(), vec.z());
        }

        Vec vector() {
            return new Vec((float) x, (float) y, (float) z);
        }

        Point add(Point other) {
            return new Point(x + other.x, y + other.y, z + other.z);
        }

        Point subtract(Point other) {
            return new Point(x - other.x, y - other.y, z - other.z);
        }

        Point multiply(Point other) {
            return new Point(x * other.x, y * other.y, z * other.z);
        }

        Point scale(double factor) {
            return new Point(x * factor, y * factor, z * factor);
        }

        Point cross(Point other) {
            return new Point(y * other.z - z * other.y, z * other.x - x * other.z, x * other.y - y * other.x);
        }

        double dot(Point other) {
            return x * other.x + y * other.y + z * other.z;
        }

        double lengthSquared() {
            return dot(this);
        }

        Point unit() {
            return scale(1 / Math.sqrt(lengthSquared()));
        }
    }
}
