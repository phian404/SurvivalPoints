package com.phian404.survivalpoints.client.gun;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.phian404.survivalpoints.client.gunmodel.BedrockGunAnimation;
import com.phian404.survivalpoints.client.gunmodel.BedrockGunGeometry;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.tacz.guns.api.entity.ReloadState;
import com.tacz.guns.api.item.IGun;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.ItemTransform;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Своя отрисовка оружия TaCZ на стражах: модель, текстура и клипы берутся из
 * пака оружия, поэтому новый ствол не требует правок в коде.
 * <p>
 * Штатный рендерер TaCZ умеет анимировать оружие только в руках игрока —
 * {@code AnimateGeoItemRenderer.initContext} принимает {@code Player}. NPC он
 * рисует статичной моделью, поэтому магазин при перезарядке не двигается.
 */
final class NpcGunModels {

    /**
     * Выключено: без правил видимости TaCZ (какие кости скрыты при текущих
     * модулях) и её display-трансформа модель рисуется целиком и под неверным
     * углом. Пока рисуем штатным путём TaCZ.
     */
    static final boolean ENABLED = false;

    /** Клипы, которые нам нужны; остальные из файла не разбираем. */
    private static final String[] WANTED_CLIPS = {
            "reload_tactical", "reload_empty", "reload_normal", "idle", "static_idle"
    };

    private record Model(BedrockGunGeometry geometry,
                         Map<String, BedrockGunAnimation.Clip> clips,
                         ResourceLocation texture) {
    }

    private static final Map<String, Optional<Model>> CACHE = new HashMap<>();

    private NpcGunModels() {
    }

    /**
     * Рисует оружие своей моделью. Возвращает false, если модели нет — тогда
     * вызывающий рисует штатным путём.
     */
    static boolean render(PoseStack poseStack, MultiBufferSource buffer, int light,
                          ItemStack stack, BaseGuardianEntity entity, float partialTick) {
        if (!ENABLED || !(stack.getItem() instanceof IGun gun)) {
            return false;
        }
        Model model = get(gun.getGunId(stack)).orElse(null);
        if (model == null) {
            return false;
        }
        ItemDisplayContext context = ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
        BakedModel baked = Minecraft.getInstance().getItemRenderer()
                .getModel(stack, entity.level(), entity, entity.getId());
        ItemTransform transform = baked.getTransforms().getTransform(context);

        poseStack.pushPose();
        if (transform != null) {
            transform.apply(false, poseStack);
        }
        // Так же, как display-JSON оружия: третий вид масштабируется на 0.6.
        poseStack.scale(0.6F, 0.6F, 0.6F);

        Map<String, float[]> rotations = new HashMap<>();
        Map<String, float[]> positions = new HashMap<>();
        BedrockGunAnimation.Clip clip = pickClip(model, entity, partialTick);
        if (clip != null) {
            clip.sample(clipTime(entity, partialTick), rotations, positions);
        }
        VertexConsumer consumer = buffer.getBuffer(RenderType.entityCutoutNoCull(model.texture()));
        model.geometry().render(poseStack, consumer, light, OverlayTexture.NO_OVERLAY, rotations, positions);
        poseStack.popPose();
        return true;
    }

    private static BedrockGunAnimation.Clip pickClip(Model model, BaseGuardianEntity entity, float partialTick) {
        float weight = NpcReloadAnimation.getPose(entity, partialTick).weight();
        if (weight > 0.01F) {
            String clip = reloadStateType(entity).isReloadingEmpty()
                    ? "reload_empty" : "reload_tactical";
            BedrockGunAnimation.Clip found = model.clips().get(clip);
            if (found != null) {
                return found;
            }
            found = model.clips().get("reload_normal");
            if (found != null) {
                return found;
            }
        }
        BedrockGunAnimation.Clip idle = model.clips().get("idle");
        return idle != null ? idle : model.clips().get("static_idle");
    }

    private static float clipTime(BaseGuardianEntity entity, float partialTick) {
        float weight = NpcReloadAnimation.getPose(entity, partialTick).weight();
        if (weight <= 0.01F) {
            return (entity.tickCount + partialTick) / 20.0F;
        }
        return NpcReloadAnimation.getPose(entity, partialTick).elapsedTicks() / 20.0F;
    }

    private static ReloadState.StateType reloadStateType(BaseGuardianEntity entity) {
        try {
            ReloadState state = com.tacz.guns.api.entity.IGunOperator.fromLivingEntity(entity).getSynReloadState();
            return state == null ? ReloadState.StateType.NOT_RELOADING : state.getStateType();
        } catch (LinkageError absentMod) {
            return ReloadState.StateType.NOT_RELOADING;
        }
    }

    private static Optional<Model> get(ResourceLocation gunId) {
        String key = gunId.toString();
        Optional<Model> cached = CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        Optional<Model> loaded = load(gunId);
        CACHE.put(key, loaded);
        return loaded;
    }

    private static Optional<Model> load(ResourceLocation gunId) {
        JsonObject display = readJson(new ResourceLocation(gunId.getNamespace(),
                "display/guns/" + gunId.getPath() + "_display.json"));
        if (display == null) {
            return Optional.empty();
        }
        String modelPath = stringOrNull(display, "model");
        String texturePath = stringOrNull(display, "texture");
        if (modelPath == null || texturePath == null) {
            return Optional.empty();
        }
        ResourceLocation modelLocation = new ResourceLocation(modelPath);
        JsonObject geo = readJson(new ResourceLocation(modelLocation.getNamespace(),
                "geo_models/" + modelLocation.getPath() + ".json"));
        if (geo == null) {
            return Optional.empty();
        }
        BedrockGunGeometry geometry;
        try {
            geometry = BedrockGunGeometry.parse(geo);
        } catch (RuntimeException broken) {
            return Optional.empty();
        }

        Map<String, BedrockGunAnimation.Clip> clips = new LinkedHashMap<>();
        String animationPath = stringOrNull(display, "animation");
        if (animationPath != null) {
            ResourceLocation animationLocation = new ResourceLocation(animationPath);
            JsonObject animations = readJson(new ResourceLocation(animationLocation.getNamespace(),
                    "animations/" + animationLocation.getPath() + ".animation.json"));
            if (animations != null && animations.has("animations")) {
                JsonObject all = animations.getAsJsonObject("animations");
                for (String name : WANTED_CLIPS) {
                    JsonElement clip = all.get(name);
                    if (clip != null && clip.isJsonObject()) {
                        clips.put(name, BedrockGunAnimation.parse(clip.getAsJsonObject()));
                    }
                }
            }
        }

        ResourceLocation textureLocation = new ResourceLocation(texturePath);
        ResourceLocation texture = new ResourceLocation(textureLocation.getNamespace(),
                "textures/" + textureLocation.getPath() + ".png");
        return Optional.of(new Model(geometry, clips, texture));
    }

    private static String stringOrNull(JsonObject object, String key) {
        JsonElement element = object.get(key);
        return element == null || !element.isJsonPrimitive() ? null : element.getAsString();
    }

    private static JsonObject readJson(ResourceLocation location) {
        try {
            Optional<Resource> resource = Minecraft.getInstance().getResourceManager().getResource(location);
            if (resource.isEmpty()) {
                return null;
            }
            try (InputStreamReader reader = new InputStreamReader(
                    resource.get().open(), StandardCharsets.UTF_8)) {
                return JsonParser.parseReader(reader).getAsJsonObject();
            }
        } catch (Exception unreadable) {
            return null;
        }
    }

    static void clear() {
        CACHE.clear();
    }
}
