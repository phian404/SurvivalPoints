package com.phian404.survivalpoints.client.gunmodel;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * Клип анимации оружия в формате bedrock: кость → канал ("rotation",
 * "position") → ключи «время в секундах → вектор». Значения хранятся как есть,
 * в градусах и пикселях; в радианы их переводит вызывающий.
 */
public final class BedrockGunAnimation {

    private BedrockGunAnimation() {
    }

    /** Один канал одной кости. */
    private static final class Track {
        private final float[] times;
        private final float[][] values;

        private Track(TreeMap<Float, float[]> keys) {
            this.times = new float[keys.size()];
            this.values = new float[keys.size()][];
            int index = 0;
            for (Map.Entry<Float, float[]> entry : keys.entrySet()) {
                times[index] = entry.getKey();
                values[index] = entry.getValue();
                index++;
            }
        }

        private float[] at(float time) {
            if (time <= times[0]) {
                return values[0];
            }
            int last = times.length - 1;
            if (time >= times[last]) {
                return values[last];
            }
            int low = 0;
            int high = last;
            while (high - low > 1) {
                int mid = (low + high) >>> 1;
                if (times[mid] <= time) {
                    low = mid;
                } else {
                    high = mid;
                }
            }
            float span = times[high] - times[low];
            float t = span <= 0.0F ? 0.0F : (time - times[low]) / span;
            float[] from = values[low];
            float[] to = values[high];
            return new float[]{
                    from[0] + (to[0] - from[0]) * t,
                    from[1] + (to[1] - from[1]) * t,
                    from[2] + (to[2] - from[2]) * t
            };
        }
    }

    /** Один клип: набор дорожек и его длина. */
    public static final class Clip {
        private final Map<String, Map<String, Track>> bones;
        private final float length;

        private Clip(Map<String, Map<String, Track>> bones, float length) {
            this.bones = bones;
            this.length = length;
        }

        public float length() {
            return length;
        }

        /**
         * Раскладывает клип по картам для отрисовки: повороты в радианах и
         * смещения в пикселях. Канал position у bedrock направлен вверх, поэтому
         * Y переворачивает отрисовка, а не сэмплер.
         */
        public void sample(float time, Map<String, float[]> rotations, Map<String, float[]> positions) {
            for (Map.Entry<String, Map<String, Track>> entry : bones.entrySet()) {
                Track rotation = entry.getValue().get("rotation");
                if (rotation != null) {
                    rotations.put(entry.getKey(), toRadians(rotation.at(time)));
                }
                Track position = entry.getValue().get("position");
                if (position != null) {
                    positions.put(entry.getKey(), position.at(time));
                }
            }
        }
    }

    private static float[] toRadians(float[] degrees) {
        return new float[]{(float) Math.toRadians(degrees[0]), (float) Math.toRadians(degrees[1]),
                (float) Math.toRadians(degrees[2])};
    }

    public static Clip parse(JsonObject clip) {
        Map<String, Map<String, Track>> bones = new LinkedHashMap<>();
        float length = clip.has("animation_length") ? clip.get("animation_length").getAsFloat() : 0.0F;
        if (clip.has("bones")) {
            for (Map.Entry<String, JsonElement> boneEntry : clip.getAsJsonObject("bones").entrySet()) {
                if (!boneEntry.getValue().isJsonObject()) {
                    continue;
                }
                JsonObject channels = boneEntry.getValue().getAsJsonObject();
                Map<String, Track> tracks = new LinkedHashMap<>();
                for (String channel : new String[]{"rotation", "position"}) {
                    JsonElement channelElement = channels.get(channel);
                    if (channelElement == null || !channelElement.isJsonObject()) {
                        continue;
                    }
                    TreeMap<Float, float[]> keys = new TreeMap<>();
                    for (Map.Entry<String, JsonElement> key : channelElement.getAsJsonObject().entrySet()) {
                        float[] value = readValue(key.getValue());
                        if (value == null) {
                            continue;
                        }
                        float time = Float.parseFloat(key.getKey());
                        keys.put(time, value);
                        length = Math.max(length, time);
                    }
                    if (!keys.isEmpty()) {
                        tracks.put(channel, new Track(keys));
                    }
                }
                if (!tracks.isEmpty()) {
                    bones.put(boneEntry.getKey(), tracks);
                }
            }
        }
        return new Clip(bones, length);
    }

    /** Ключ может быть вектором или объектом с "post"/"pre"/"vector". */
    private static float[] readValue(JsonElement element) {
        if (element.isJsonArray()) {
            return readArray(element.getAsJsonArray());
        }
        if (!element.isJsonObject()) {
            return null;
        }
        JsonObject object = element.getAsJsonObject();
        for (String key : new String[]{"post", "pre", "vector"}) {
            JsonElement inner = object.get(key);
            if (inner != null && inner.isJsonArray()) {
                return readArray(inner.getAsJsonArray());
            }
        }
        return null;
    }

    private static float[] readArray(JsonArray array) {
        if (array.size() < 3) {
            return null;
        }
        return new float[]{array.get(0).getAsFloat(), array.get(1).getAsFloat(), array.get(2).getAsFloat()};
    }
}
