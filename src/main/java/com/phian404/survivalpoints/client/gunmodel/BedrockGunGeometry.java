package com.phian404.survivalpoints.client.gunmodel;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.core.Direction;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3i;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Геометрия оружия в формате bedrock (тот, что используют паки TaCZ).
 * <p>
 * Соглашения повторяют те, по которым TaCZ строит свою модель: позиция кости
 * считается от пивота родителя, у Y знак обратный (в bedrock он вверх, у модели
 * вниз), кубы лежат относительно пивота своей кости, углы в градусах и
 * применяются в порядке Z, Y, X.
 * <p>
 * После загрузки геометрия неизменна: грань хранит четыре готовые вершины в
 * пикселях и UV, поэтому отрисовка кадра сводится к обходу костей.
 */
public final class BedrockGunGeometry {

    /** Грань куба: 4 вершины в пикселях (xyz на вершину) и 4 UV. */
    public static final class Quad {
        private final float[] pos = new float[12];
        private final float[] uv = new float[8];
        private final float nx;
        private final float ny;
        private final float nz;

        private Quad(float[] corners, int i0, int i1, int i2, int i3,
                     float u1, float v1, float u2, float v2, Direction normal, boolean mirror) {
            int[] order = mirror ? new int[]{i3, i2, i1, i0} : new int[]{i0, i1, i2, i3};
            for (int i = 0; i < 4; i++) {
                int corner = order[i] * 3;
                pos[i * 3] = corners[corner];
                pos[i * 3 + 1] = corners[corner + 1];
                pos[i * 3 + 2] = corners[corner + 2];
            }
            uv[0] = u2;
            uv[1] = v1;
            uv[2] = u1;
            uv[3] = v1;
            uv[4] = u1;
            uv[5] = v2;
            uv[6] = u2;
            uv[7] = v2;
            Vector3f step = normal.step();
            float sign = mirror ? -1.0F : 1.0F;
            this.nx = step.x() * sign;
            this.ny = step.y();
            this.nz = step.z();
        }
    }

    /** Кость иерархии: поворот идёт вокруг её пивота, кубы — в её системе координат. */
    public static final class Bone {
        private final String name;
        private final List<Bone> children = new ArrayList<>();
        private final List<Quad> quads = new ArrayList<>();
        private final float posX;
        private final float posY;
        private final float posZ;
        private final float rotX;
        private final float rotY;
        private final float rotZ;

        private Bone(String name, Bone parent, float[] pivot, float[] rotation) {
            this.name = name;
            if (parent == null) {
                this.posX = pivot[0];
                this.posY = 24.0F - pivot[1];
                this.posZ = pivot[2];
            } else {
                this.posX = pivot[0] - parent.pivotX;
                this.posY = parent.pivotY - pivot[1];
                this.posZ = pivot[2] - parent.pivotZ;
            }
            this.rotX = rotation == null ? 0.0F : (float) Math.toRadians(rotation[0]);
            this.rotY = rotation == null ? 0.0F : (float) Math.toRadians(rotation[1]);
            this.rotZ = rotation == null ? 0.0F : (float) Math.toRadians(rotation[2]);
        }

        private float pivotX;
        private float pivotY;
        private float pivotZ;

        public String name() {
            return name;
        }
    }

    private final List<Bone> roots;
    private final Map<String, Bone> byName;
    private final float textureWidth;
    private final float textureHeight;

    private BedrockGunGeometry(List<Bone> roots, Map<String, Bone> byName, float textureWidth, float textureHeight) {
        this.roots = roots;
        this.byName = byName;
        this.textureWidth = textureWidth;
        this.textureHeight = textureHeight;
    }

    public Bone bone(String name) {
        return byName.get(name);
    }

    /** Читает первый блок {@code minecraft:geometry} либо legacy-формат с "bones". */
    public static BedrockGunGeometry parse(JsonObject root) {
        JsonObject geometry;
        float texW;
        float texH;
        if (root.has("minecraft:geometry")) {
            geometry = root.getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
            JsonObject description = geometry.getAsJsonObject("description");
            texW = description.has("texture_width") ? description.get("texture_width").getAsFloat() : 64.0F;
            texH = description.has("texture_height") ? description.get("texture_height").getAsFloat() : 64.0F;
        } else if (root.has("geometry")) {
            JsonObject first = root.getAsJsonObject("geometry");
            String key = first.keySet().iterator().next();
            geometry = first.getAsJsonObject(key);
            texW = geometry.has("texturewidth") ? geometry.get("texturewidth").getAsFloat() : 64.0F;
            texH = geometry.has("textureheight") ? geometry.get("textureheight").getAsFloat() : 64.0F;
        } else {
            throw new IllegalArgumentException("нет блока geometry");
        }
        return build(geometry.getAsJsonArray("bones"), texW, texH);
    }

    private static BedrockGunGeometry build(JsonArray bonesJson, float texW, float texH) {
        Map<String, JsonObject> rawByName = new LinkedHashMap<>();
        for (JsonElement element : bonesJson) {
            JsonObject bone = element.getAsJsonObject();
            rawByName.put(bone.get("name").getAsString(), bone);
        }
        Map<String, Bone> built = new LinkedHashMap<>();
        List<Bone> roots = new ArrayList<>();
        for (String name : rawByName.keySet()) {
            Bone bone = buildBone(name, rawByName, built, roots);
            if (bone != null) {
                addCubes(bone, rawByName.get(name));
            }
        }
        return new BedrockGunGeometry(roots, built, texW, texH);
    }

    private static Bone buildBone(String name, Map<String, JsonObject> rawByName,
                                  Map<String, Bone> built, List<Bone> roots) {
        Bone existing = built.get(name);
        if (existing != null) {
            return existing;
        }
        JsonObject raw = rawByName.get(name);
        if (raw == null) {
            return null;
        }
        Bone parent = null;
        if (raw.has("parent")) {
            parent = buildBone(raw.get("parent").getAsString(), rawByName, built, roots);
        }
        float[] pivot = readVec(raw, "pivot", new float[]{0.0F, 0.0F, 0.0F});
        float[] rotation = raw.has("rotation") ? readVec(raw, "rotation", null) : null;
        Bone bone = new Bone(name, parent, pivot, rotation);
        bone.pivotX = pivot[0];
        bone.pivotY = pivot[1];
        bone.pivotZ = pivot[2];
        built.put(name, bone);
        if (parent == null) {
            roots.add(bone);
        } else {
            parent.children.add(bone);
        }
        return bone;
    }

    private static void addCubes(Bone bone, JsonObject raw) {
        if (!raw.has("cubes")) {
            return;
        }
        for (JsonElement element : raw.getAsJsonArray("cubes")) {
            JsonObject cube = element.getAsJsonObject();
            float[] origin = readVec(cube, "origin", new float[]{0.0F, 0.0F, 0.0F});
            float[] size = readVec(cube, "size", new float[]{0.0F, 0.0F, 0.0F});
            float inflate = cube.has("inflate") ? cube.get("inflate").getAsFloat() : 0.0F;
            float[] cubePivot = cube.has("pivot") ? readVec(cube, "pivot", null) : null;
            float[] cubeRotation = cube.has("rotation") ? readVec(cube, "rotation", null) : null;
            boolean mirror = cube.has("mirror") && cube.get("mirror").getAsBoolean();

            float baseX;
            float baseY;
            float baseZ;
            Matrix4f transform = null;
            if (cubeRotation == null || cubePivot == null) {
                baseX = origin[0] - bone.pivotX;
                baseY = bone.pivotY - origin[1] - size[1];
                baseZ = origin[2] - bone.pivotZ;
            } else {
                baseX = origin[0] - cubePivot[0];
                baseY = cubePivot[1] - origin[1] - size[1];
                baseZ = origin[2] - cubePivot[2];
                transform = new Matrix4f()
                        .translation(cubePivot[0] - bone.pivotX,
                                bone.pivotY - cubePivot[1],
                                cubePivot[2] - bone.pivotZ)
                        .rotateZ((float) Math.toRadians(cubeRotation[2]))
                        .rotateY((float) Math.toRadians(cubeRotation[1]))
                        .rotateX((float) Math.toRadians(cubeRotation[0]));
            }
            addCube(bone, cube, baseX, baseY, baseZ, size, inflate, mirror, transform);
        }
    }

    private static void addCube(Bone bone, JsonObject cube, float x, float y, float z,
                                float[] size, float inflate, boolean mirror, Matrix4f transform) {
        float minX = x - inflate;
        float minY = y - inflate;
        float minZ = z - inflate;
        float maxX = x + size[0] + inflate;
        float maxY = y + size[1] + inflate;
        float maxZ = z + size[2] + inflate;

        float[][] corners = {
                {minX, minY, minZ}, {maxX, minY, minZ}, {maxX, maxY, minZ}, {minX, maxY, minZ},
                {minX, minY, maxZ}, {maxX, minY, maxZ}, {maxX, maxY, maxZ}, {minX, maxY, maxZ}
        };
        float[] flat = new float[24];
        for (int i = 0; i < 8; i++) {
            Vector3f point = new Vector3f(corners[i][0], corners[i][1], corners[i][2]);
            if (transform != null) {
                transform.transformPosition(point);
            }
            flat[i * 3] = point.x();
            flat[i * 3 + 1] = point.y();
            flat[i * 3 + 2] = point.z();
        }

        float[][] rects = faceRects(cube, size);
        if (rects == null) {
            return;
        }
        bone.quads.add(new Quad(flat, 5, 4, 0, 1, rects[0][0], rects[0][1], rects[0][2], rects[0][3], Direction.DOWN, mirror));
        bone.quads.add(new Quad(flat, 2, 3, 7, 6, rects[1][0], rects[1][1], rects[1][2], rects[1][3], Direction.UP, mirror));
        bone.quads.add(new Quad(flat, 0, 4, 7, 3, rects[2][0], rects[2][1], rects[2][2], rects[2][3], Direction.WEST, mirror));
        bone.quads.add(new Quad(flat, 1, 0, 3, 2, rects[3][0], rects[3][1], rects[3][2], rects[3][3], Direction.NORTH, mirror));
        bone.quads.add(new Quad(flat, 5, 1, 2, 6, rects[4][0], rects[4][1], rects[4][2], rects[4][3], Direction.EAST, mirror));
        bone.quads.add(new Quad(flat, 4, 5, 6, 7, rects[5][0], rects[5][1], rects[5][2], rects[5][3], Direction.SOUTH, mirror));
    }

    /** UV шести граней: down, up, west, north, east, south. */
    private static float[][] faceRects(JsonObject cube, float[] size) {
        JsonElement uv = cube.get("uv");
        if (uv == null) {
            return null;
        }
        if (uv.isJsonObject()) {
            JsonObject faces = uv.getAsJsonObject();
            String[] keys = {"down", "up", "west", "north", "east", "south"};
            float[][] rects = new float[6][4];
            boolean any = false;
            for (int i = 0; i < keys.length; i++) {
                JsonElement faceElement = faces.get(keys[i]);
                if (faceElement == null || !faceElement.isJsonObject()) {
                    // Грани без uv в bedrock не рисуются.
                    rects[i] = new float[]{0.0F, 0.0F, 0.0F, 0.0F};
                    continue;
                }
                JsonObject face = faceElement.getAsJsonObject();
                JsonArray base = face.getAsJsonArray("uv");
                JsonArray delta = face.has("uv_size")
                        ? face.getAsJsonArray("uv_size")
                        : face.getAsJsonArray("uvSize");
                float u1 = base.get(0).getAsFloat();
                float v1 = base.get(1).getAsFloat();
                rects[i] = new float[]{u1, v1, u1 + delta.get(0).getAsFloat(), v1 + delta.get(1).getAsFloat()};
                any = true;
            }
            return any ? rects : null;
        }
        if (!uv.isJsonArray()) {
            return null;
        }
        JsonArray array = uv.getAsJsonArray();
        float u = array.get(0).getAsFloat();
        float v = array.get(1).getAsFloat();
        float dx = size[0];
        float dy = size[1];
        float dz = size[2];
        float p1 = u + dz;
        float p2 = p1 + dx;
        float p3 = p2 + dx;
        float p4 = p1 + dz;
        float p5 = p4 + dx;
        float p6 = v + dz;
        float p7 = p6 + dy;
        float p8 = v;
        float p9 = u;
        return new float[][]{
                {p1, p8, p2, p6},
                {p2, p6, p3, p8},
                {p9, p6, p1, p7},
                {p1, p6, p2, p7},
                {p2, p6, p4, p7},
                {p4, p6, p5, p7}
        };
    }

    private static float[] readVec(JsonObject object, String key, float[] fallback) {
        JsonElement element = object.get(key);
        if (element == null || !element.isJsonArray()) {
            return fallback;
        }
        JsonArray array = element.getAsJsonArray();
        return new float[]{array.get(0).getAsFloat(), array.get(1).getAsFloat(), array.get(2).getAsFloat()};
    }

    /**
     * Рисует все корневые кости. {@code rotations} — кость → [x, y, z] в радианах,
     * {@code positions} — кость → смещение в пикселях; обе карты могут быть пустыми.
     */
    public void render(PoseStack poseStack, VertexConsumer consumer, int light, int overlay,
                       Map<String, float[]> rotations, Map<String, float[]> positions) {
        for (Bone root : roots) {
            renderBone(root, poseStack, consumer, light, overlay, rotations, positions);
        }
    }

    private void renderBone(Bone bone, PoseStack poseStack, VertexConsumer consumer, int light, int overlay,
                            Map<String, float[]> rotations, Map<String, float[]> positions) {
        poseStack.pushPose();
        poseStack.translate(bone.posX / 16.0F, bone.posY / 16.0F, bone.posZ / 16.0F);
        float[] extra = positions.get(bone.name);
        if (extra != null) {
            poseStack.translate(extra[0] / 16.0F, -extra[1] / 16.0F, extra[2] / 16.0F);
        }
        float[] animated = rotations.get(bone.name);
        float rx = bone.rotX + (animated == null ? 0.0F : animated[0]);
        float ry = bone.rotY + (animated == null ? 0.0F : animated[1]);
        float rz = bone.rotZ + (animated == null ? 0.0F : animated[2]);
        if (rz != 0.0F) {
            poseStack.mulPose(Axis.ZP.rotation(rz));
        }
        if (ry != 0.0F) {
            poseStack.mulPose(Axis.YP.rotation(ry));
        }
        if (rx != 0.0F) {
            poseStack.mulPose(Axis.XP.rotation(rx));
        }
        for (Quad quad : bone.quads) {
            emit(quad, poseStack, consumer, light, overlay);
        }
        for (Bone child : bone.children) {
            renderBone(child, poseStack, consumer, light, overlay, rotations, positions);
        }
        poseStack.popPose();
    }

    private void emit(Quad quad, PoseStack poseStack, VertexConsumer consumer, int light, int overlay) {
        PoseStack.Pose pose = poseStack.last();
        Matrix4f matrix = pose.pose();
        Matrix3f normalMatrix = pose.normal();
        Vector3f normal = new Vector3f(quad.nx, quad.ny, quad.nz).mul(normalMatrix);
        for (int i = 0; i < 4; i++) {
            Vector4f point = new Vector4f(
                    quad.pos[i * 3] / 16.0F,
                    quad.pos[i * 3 + 1] / 16.0F,
                    quad.pos[i * 3 + 2] / 16.0F, 1.0F);
            point.mul(matrix);
            consumer.vertex(point.x(), point.y(), point.z(),
                            1.0F, 1.0F, 1.0F, 1.0F,
                            quad.uv[i * 2] / textureWidth, quad.uv[i * 2 + 1] / textureHeight,
                            overlay, light,
                            normal.x(), normal.y(), normal.z());
        }
    }
}
