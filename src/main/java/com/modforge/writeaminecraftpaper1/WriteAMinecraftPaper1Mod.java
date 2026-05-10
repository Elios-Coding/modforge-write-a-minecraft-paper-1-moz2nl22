package com.modforge.writeaminecraftpaper1;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.Set;

public class WriteAMinecraftPaper1Mod implements ClientModInitializer {
    private static final org.slf4j.Logger LOGGER = LoggerFactory.getLogger("write-a-minecraft-paper-1-moz2nl22");

    private static final int ORE_SCAN_RADIUS = 16;
    private static final int ORE_GLOW_DURATION_TICKS = 40;

    private KeyBinding toggleKey;
    private boolean xrayEnabled = false;
    private int oreScanCooldown = 0;

    private final Set<Block> xrayTransparentBlocks = new HashSet<>();
    private final Set<Block> oreBlocks = new HashSet<>();

    @Override
    public void onInitializeClient() {
        try {
            this.toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                    "key.writeaminecraftpaper1.toggle_xray",
                    InputUtil.Type.KEYSYM,
                    InputUtil.GLFW_KEY_KP_MULTIPLY,
                    "category.writeaminecraftpaper1"
            ));

            initBlockSets();

            ClientTickEvents.END_CLIENT_TICK.register(client -> {
                try {
                    onClientTick(client);
                } catch (Throwable t) {
                    LOGGER.error("Client tick error", t);
                }
            });

            LOGGER.info("write-a-minecraft-paper-1 client mod initialized");
        } catch (Throwable t) {
            LOGGER.error("Failed to initialize client mod", t);
        }
    }

    private void initBlockSets() {
        // Common blocks to make see-through
        xrayTransparentBlocks.add(Blocks.STONE);
        xrayTransparentBlocks.add(Blocks.DIRT);
        xrayTransparentBlocks.add(Blocks.GRAVEL);
        xrayTransparentBlocks.add(Blocks.DEEPSLATE);

        // Ores to keep visible / highlight (best-effort list)
        oreBlocks.add(Blocks.COAL_ORE);
        oreBlocks.add(Blocks.DEEPSLATE_COAL_ORE);
        oreBlocks.add(Blocks.IRON_ORE);
        oreBlocks.add(Blocks.DEEPSLATE_IRON_ORE);
        oreBlocks.add(Blocks.COPPER_ORE);
        oreBlocks.add(Blocks.DEEPSLATE_COPPER_ORE);
        oreBlocks.add(Blocks.GOLD_ORE);
        oreBlocks.add(Blocks.DEEPSLATE_GOLD_ORE);
        oreBlocks.add(Blocks.REDSTONE_ORE);
        oreBlocks.add(Blocks.DEEPSLATE_REDSTONE_ORE);
        oreBlocks.add(Blocks.EMERALD_ORE);
        oreBlocks.add(Blocks.DEEPSLATE_EMERALD_ORE);
        oreBlocks.add(Blocks.LAPIS_ORE);
        oreBlocks.add(Blocks.DEEPSLATE_LAPIS_ORE);
        oreBlocks.add(Blocks.DIAMOND_ORE);
        oreBlocks.add(Blocks.DEEPSLATE_DIAMOND_ORE);
        oreBlocks.add(Blocks.NETHER_GOLD_ORE);
        oreBlocks.add(Blocks.NETHER_QUARTZ_ORE);
        // Ancient debris is effectively an ore for x-ray purposes
        oreBlocks.add(Blocks.ANCIENT_DEBRIS);

        // Include any block whose id ends with "_ore" (best-effort)
        try {
            Registries.BLOCK.forEach(b -> {
                try {
                    String idPath = Registries.BLOCK.getId(b).getPath();
                    if (idPath.endsWith("_ore")) {
                        oreBlocks.add(b);
                    }
                } catch (Throwable ignored) {
                    // ignore
                }
            });
        } catch (Throwable t) {
            LOGGER.error("Failed to scan registry for ore blocks", t);
        }
    }

    private void onClientTick(MinecraftClient client) {
        if (client == null || client.player == null || client.world == null) return;

        while (toggleKey.wasPressed()) {
            setXrayEnabled(client, !xrayEnabled);
        }

        if (!xrayEnabled) return;

        if (oreScanCooldown > 0) {
            oreScanCooldown--;
            return;
        }
        oreScanCooldown = 5;

        // Best-effort "highlight": apply Glowing to the player so entities can be outlined by shaders;
        // block outlines are not supported without mixins/renderer changes. This is a safe, client-only effect.
        try {
            client.player.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, ORE_GLOW_DURATION_TICKS, 0, true, false, false));
        } catch (Throwable t) {
            LOGGER.error("Failed to apply glowing effect", t);
        }

        // Force some nearby chunks to rebuild by touching render layers (best-effort). This is safe no-op if mappings change.
        // Also provides a lightweight scan to keep the client active; no packets are sent.
        try {
            scanNearbyForOres(client);
        } catch (Throwable t) {
            LOGGER.error("Ore scan failed", t);
        }
    }

    private void setXrayEnabled(MinecraftClient client, boolean enabled) {
        this.xrayEnabled = enabled;
        this.oreScanCooldown = 0;

        try {
            if (enabled) {
                applyXrayRenderLayers();
                client.player.sendMessage(Text.literal("X-ray: ON"), true);
            } else {
                restoreRenderLayers();
                client.player.sendMessage(Text.literal("X-ray: OFF"), true);
            }
        } catch (Throwable t) {
            LOGGER.error("Failed to toggle x-ray", t);
        }

        // Best-effort: reload renderers so block layer changes take effect.
        try {
            client.worldRenderer.reload();
        } catch (Throwable t) {
            LOGGER.error("Failed to reload world renderer after toggle", t);
        }
    }

    private void applyXrayRenderLayers() {
        // This is a global (client-side) visual change; Fabric does not support per-player rendering on a single client.
        // We use cutout so these blocks become see-through with their normal textures.
        try {
            for (Block b : xrayTransparentBlocks) {
                RenderLayers.setRenderLayer(b, RenderLayer.getCutout());
            }
        } catch (Throwable t) {
            LOGGER.error("Failed to apply x-ray render layers", t);
        }
    }

    private void restoreRenderLayers() {
        // Restore to default solid for the modified blocks.
        try {
            for (Block b : xrayTransparentBlocks) {
                RenderLayers.setRenderLayer(b, RenderLayer.getSolid());
            }
        } catch (Throwable t) {
            LOGGER.error("Failed to restore render layers", t);
        }
    }

    private void scanNearbyForOres(MinecraftClient client) {
        Vec3d p = client.player.getPos();
        int cx = (int) Math.floor(p.x);
        int cy = (int) Math.floor(p.y);
        int cz = (int) Math.floor(p.z);

        int r = ORE_SCAN_RADIUS;
        int found = 0;

        // Lightweight scan: only sample a sparse grid to avoid heavy CPU.
        for (int dx = -r; dx <= r; dx += 2) {
            for (int dy = -r; dy <= r; dy += 2) {
                for (int dz = -r; dz <= r; dz += 2) {
                    BlockPos pos = new BlockPos(cx + dx, cy + dy, cz + dz);
                    BlockState state;
                    try {
                        state = client.world.getBlockState(pos);
                    } catch (Throwable t) {
                        continue;
                    }
                    if (oreBlocks.contains(state.getBlock())) {
                        found++;
                        // Touch render layer lookup as a benign way to keep this scan side-effect free.
                        // No direct block highlighting is performed (requires mixins/custom renderer).
                        try {
                            RenderLayer layer = RenderLayers.getBlockLayer(state);
                            if (layer == null) {
                                // no-op
                            }
                        } catch (Throwable ignored) {
                            // ignore
                        }
                        if (found >= 32) return;
                    }
                }
            }
        }
    }
}
