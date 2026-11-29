package com.phian404.survivalpoints.client;

import dev.kosmx.playerAnim.core.data.KeyframeAnimation;
import dev.kosmx.playerAnim.core.data.gson.AnimationSerializing;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationRegistry;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

import java.io.Reader;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Reads the same player_animator JSON resource convention used by TaCZ.
 * TaCZ keeps its own parsed animation cache package-private, so NPC rendering
 * loads the public gun-pack resources into a small client-side cache.
 */
public final class NpcReloadAnimationAssets
        extends SimplePreparableReloadListener<Map<ResourceLocation, Map<String, KeyframeAnimation>>> {
    private static final NpcReloadAnimationAssets INSTANCE = new NpcReloadAnimationAssets();

    private final FileToIdConverter files = new FileToIdConverter("player_animator", ".json");
    private final Map<ResourceLocation, Map<String, KeyframeAnimation>> animations = new HashMap<>();

    private NpcReloadAnimationAssets() {
    }

    public static NpcReloadAnimationAssets get() {
        return INSTANCE;
    }

    public synchronized Optional<KeyframeAnimation> find(ResourceLocation animationSet, String name) {
        Map<String, KeyframeAnimation> group = animations.get(animationSet);
        return group == null ? Optional.empty() : Optional.ofNullable(group.get(name));
    }

    @Override
    protected Map<ResourceLocation, Map<String, KeyframeAnimation>> prepare(
            ResourceManager manager, ProfilerFiller profiler) {
        Map<ResourceLocation, Map<String, KeyframeAnimation>> prepared = new HashMap<>();

        for (Map.Entry<ResourceLocation, Resource> entry : files.listMatchingResources(manager).entrySet()) {
            ResourceLocation animationSet = files.fileToId(entry.getKey());
            try (Reader reader = entry.getValue().openAsReader()) {
                for (KeyframeAnimation animation : AnimationSerializing.deserializeAnimation(reader)) {
                    Object rawName = animation.extraData.get("name");
                    if (rawName instanceof String name) {
                        String normalized = PlayerAnimationRegistry.serializeTextToString(name)
                                .toLowerCase(Locale.ROOT);
                        prepared.computeIfAbsent(animationSet, ignored -> new HashMap<>())
                                .put(normalized, animation);
                    }
                }
            } catch (Exception exception) {
                // A broken animation file must not prevent the rest of the client resources loading.
                com.mojang.logging.LogUtils.getLogger().warn(
                        "Could not read TaCZ PlayerAnimator resource {}", entry.getKey(), exception);
            }
        }

        return prepared;
    }

    @Override
    protected synchronized void apply(Map<ResourceLocation, Map<String, KeyframeAnimation>> prepared,
                                      ResourceManager manager, ProfilerFiller profiler) {
        animations.clear();
        animations.putAll(prepared);
        NpcReloadPlayerAnimator.clearAll();
    }
}
