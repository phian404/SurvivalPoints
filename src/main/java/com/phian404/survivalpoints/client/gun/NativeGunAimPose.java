package com.phian404.survivalpoints.client.gun;

import com.mojang.logging.LogUtils;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.Mth;
import net.minecraft.util.profiling.ProfilerFiller;
import org.slf4j.Logger;

import java.io.Reader;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/**
 * Native copy of the arm pose authored by each TaCZ gun pack in its
 * PlayerAnimator aim_upper clip. This reads the public resource format
 * directly and does not link against PlayerAnimator classes or runtime APIs.
 *
 * <p>Only the initial aim pose is used: arm pivots and rotations are copied,
 * while aim direction, body yaw, shooting and reload remain owned by the
 * existing native/TaCZ pipeline.
 */
public final class NativeGunAimPose
        extends SimplePreparableReloadListener<Map<ResourceLocation, NativeGunArmPose>> {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final NativeGunAimPose INSTANCE = new NativeGunAimPose();
    private static final FileToIdConverter FILES = new FileToIdConverter("player_animator", ".json");

    private volatile Map<ResourceLocation, NativeGunArmPose> poses = Map.of();

    // Renderer models are shared by multiple entities; blend progress must not live on the model.
    // Weak keys let despawned client entities be collected without a separate cleanup event.
    private static final Map<BaseGuardianEntity, BlendState> BLEND_STATES = new WeakHashMap<>();

    private NativeGunAimPose() {
    }

    public static NativeGunAimPose get() {
        return INSTANCE;
    }

    /**
     * Blends the current model pose towards the selected gun pack's aim_upper pose.
     *
     * @return blend weight in [0, 1], or -1 when this pack has no native aim pose.
     */
    public static float applyBlended(BaseGuardianEntity entity,
                              net.minecraft.client.model.HumanoidModel<?> model,
                              float headPitch, float partialTick, boolean aiming) {
        Optional<GunDisplayInstance> display = TimelessAPI.getGunDisplay(entity.getMainHandItem());
        if (display.isEmpty()) {
            return -1.0F;
        }

        ResourceLocation animationSet = display.get().getPlayerAnimator3rd();
        if (animationSet == null) {
            return -1.0F;
        }

        NativeGunArmPose pose = INSTANCE.poses.get(animationSet);
        if (pose == null) {
            return -1.0F;
        }

        float now = entity.tickCount + Mth.clamp(partialTick, 0.0F, 1.0F);
        BlendState state = BLEND_STATES.computeIfAbsent(entity, ignored -> new BlendState(now));
        float weight = state.update(aiming, now);

        blendPart(model.rightArm, pose.rightArm(), weight, headPitch);
        blendPart(model.leftArm, pose.leftArm(), weight, headPitch);
        blendHead(model.head, pose.head(), weight);

        if (!aiming && weight <= 0.0001F) {
            BLEND_STATES.remove(entity);
        }
        return weight;
    }

    private static void blendPart(ModelPart part, NativeGunArmPartPose pose, float weight, float headPitch) {
        float baseX = part.x;
        float baseY = part.y;
        float baseZ = part.z;
        float baseXRot = part.xRot;
        float baseYRot = part.yRot;
        float baseZRot = part.zRot;

        float targetX = baseX + (pose.x() == null ? 0.0F : pose.x());
        float targetY = baseY + (pose.y() == null ? 0.0F : pose.y());
        float targetZ = baseZ + (pose.z() == null ? 0.0F : pose.z());
        float targetXRot = (pose.xRot() == null ? baseXRot : pose.xRot()) + headPitch;
        float targetYRot = pose.yRot() == null ? baseYRot : pose.yRot();
        float targetZRot = pose.zRot() == null ? baseZRot : pose.zRot();

        part.x = Mth.lerp(weight, baseX, targetX);
        part.y = Mth.lerp(weight, baseY, targetY);
        part.z = Mth.lerp(weight, baseZ, targetZ);
        part.xRot = lerpAngle(baseXRot, targetXRot, weight);
        part.yRot = lerpAngle(baseYRot, targetYRot, weight);
        part.zRot = lerpAngle(baseZRot, targetZRot, weight);
    }

    private static void blendHead(ModelPart head, NativeGunArmPartPose pose, float weight) {
        if (pose == NativeGunArmPartPose.EMPTY) {
            return;
        }

        // Head yaw and target pitch remain owned by vanilla/guardian look control.
        // The gun-pack contributes only its authored aim tilt and roll.
        float basePitch = head.xRot;
        float targetPitch = basePitch + (pose.xRot() == null ? 0.0F : pose.xRot());
        float targetRoll = pose.zRot() == null ? head.zRot : pose.zRot();
        head.xRot = lerpAngle(basePitch, targetPitch, weight);
        head.zRot = lerpAngle(head.zRot, targetRoll, weight);
    }

    private static float lerpAngle(float from, float to, float weight) {
        float delta = Mth.wrapDegrees((to - from) * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD;
        return from + delta * weight;
    }

    private static final class BlendState {
        private float fromWeight;
        private float targetWeight;
        private float transitionStart;
        private float transitionDuration = 4.0F;
        private boolean aiming;

        private BlendState(float now) {
            transitionStart = now;
        }

        private float update(boolean nextAiming, float now) {
            if (nextAiming != aiming) {
                fromWeight = weightAt(now);
                targetWeight = nextAiming ? 1.0F : 0.0F;
                transitionStart = now;
                transitionDuration = nextAiming ? 5.0F : 4.0F;
                aiming = nextAiming;
            }
            return weightAt(now);
        }

        private float weightAt(float now) {
            float progress = Mth.clamp((now - transitionStart) / transitionDuration, 0.0F, 1.0F);
            float eased = progress * progress * (3.0F - 2.0F * progress);
            return Mth.lerp(eased, fromWeight, targetWeight);
        }
    }

    @Override
    protected Map<ResourceLocation, NativeGunArmPose> prepare(ResourceManager manager, ProfilerFiller profiler) {
        Map<ResourceLocation, NativeGunArmPose> prepared = new HashMap<>();

        for (Map.Entry<ResourceLocation, Resource> entry : FILES.listMatchingResources(manager).entrySet()) {
            ResourceLocation animationSet = FILES.fileToId(entry.getKey());
            try (Reader reader = entry.getValue().openAsReader()) {
                JsonElement parsed = JsonParser.parseReader(reader);
                if (!parsed.isJsonObject()) {
                    continue;
                }

                NativeGunArmPose pose = parseAimPose(parsed.getAsJsonObject());
                if (pose != null) {
                    prepared.put(animationSet, pose);
                }
            } catch (Exception exception) {
                LOGGER.warn("Could not read native TaCZ aim pose from {}", entry.getKey(), exception);
            }
        }

        return Map.copyOf(prepared);
    }

    @Override
    protected void apply(Map<ResourceLocation, NativeGunArmPose> prepared,
                         ResourceManager manager, ProfilerFiller profiler) {
        poses = prepared;
    }

    private static NativeGunArmPose parseAimPose(JsonObject root) {
        JsonObject animations = object(root, "animations");
        JsonObject aimUpper = object(animations, "aim_upper");
        JsonObject bones = object(aimUpper, "bones");
        if (bones == null) {
            return null;
        }

        NativeGunArmPartPose right = parsePart(firstPresent(bones, "right_arm", "rightArm"));
        NativeGunArmPartPose left = parsePart(firstPresent(bones, "left_arm", "leftArm"));
        NativeGunArmPartPose head = parsePart(firstPresent(bones, "head", "Head"));
        if (right == null && left == null && head == null) {
            return null;
        }
        return new NativeGunArmPose(
                right == null ? NativeGunArmPartPose.EMPTY : right,
                left == null ? NativeGunArmPartPose.EMPTY : left,
                head == null ? NativeGunArmPartPose.EMPTY : head);
    }

    private static NativeGunArmPartPose parsePart(JsonObject bone) {
        if (bone == null) {
            return null;
        }

        float[] position = firstPost(object(bone, "position"));
        float[] rotation = firstPost(object(bone, "rotation"));
        if (position == null && rotation == null) {
            return null;
        }

        // GeckoLib/Bedrock position vectors are converted by PlayerAnimator as
        // (x, -y, z) for limbs. Limb coordinates remain in model pixels.
        Float x = position == null ? null : position[0];
        Float y = position == null ? null : -position[1];
        Float z = position == null ? null : position[2];

        // PlayerAnimator's GeckoLib serializer treats rotation vectors as
        // degrees and converts them to radians before applying ModelPart pose.
        Float xRot = rotation == null ? null : rotation[0] * Mth.DEG_TO_RAD;
        Float yRot = rotation == null ? null : rotation[1] * Mth.DEG_TO_RAD;
        Float zRot = rotation == null ? null : rotation[2] * Mth.DEG_TO_RAD;
        return new NativeGunArmPartPose(x, y, z, xRot, yRot, zRot);
    }

    private static float[] firstPost(JsonObject channel) {
        if (channel == null || channel.entrySet().isEmpty()) {
            return null;
        }

        JsonElement firstValue = null;
        double firstTime = Double.POSITIVE_INFINITY;
        for (Map.Entry<String, JsonElement> entry : channel.entrySet()) {
            double time;
            try {
                time = Double.parseDouble(entry.getKey());
            } catch (NumberFormatException ignored) {
                continue;
            }
            if (time < firstTime) {
                firstTime = time;
                firstValue = entry.getValue();
            }
        }

        if (firstValue == null) {
            return null;
        }

        JsonElement vector = firstValue;
        if (firstValue.isJsonObject()) {
            JsonObject keyframe = firstValue.getAsJsonObject();
            vector = keyframe.has("post") ? keyframe.get("post")
                    : keyframe.has("vector") ? keyframe.get("vector")
                    : keyframe.get("pre");
        }
        if (vector == null || !vector.isJsonArray()) {
            return null;
        }

        JsonArray values = vector.getAsJsonArray();
        if (values.size() < 3) {
            return null;
        }
        return new float[]{
                values.get(0).getAsFloat(),
                values.get(1).getAsFloat(),
                values.get(2).getAsFloat()
        };
    }

    private static JsonObject firstPresent(JsonObject parent, String first, String second) {
        JsonObject result = object(parent, first);
        return result != null ? result : object(parent, second);
    }

    private static JsonObject object(JsonObject parent, String key) {
        if (parent == null || !parent.has(key) || !parent.get(key).isJsonObject()) {
            return null;
        }
        return parent.getAsJsonObject(key);
    }

}

record NativeGunArmPose(NativeGunArmPartPose rightArm, NativeGunArmPartPose leftArm,
                         NativeGunArmPartPose head) {
}

record NativeGunArmPartPose(Float x, Float y, Float z, Float xRot, Float yRot, Float zRot) {
    static final NativeGunArmPartPose EMPTY = new NativeGunArmPartPose(null, null, null, null, null, null);

    void apply(ModelPart part) {
            // Bedrock/GeckoLib limb positions are animation offsets from the baked pivot,
            // not absolute ModelPart coordinates. setupAnim resets the model before this
            // pose is applied, so add the offsets to preserve the shoulder's side placement.
            if (x != null) part.x += x;
            if (y != null) part.y += y;
            if (z != null) part.z += z;
            if (xRot != null) part.xRot = xRot;
            if (yRot != null) part.yRot = yRot;
            if (zRot != null) part.zRot = zRot;
        }
    }
