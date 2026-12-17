package com.elytrafinder;

import com.elytrafinder.config.ElytraConfig;
import com.elytrafinder.finder.EndCityFinder;
import com.elytrafinder.render.BeamRenderer;
import com.elytrafinder.render.WaypointHudRenderer;
import com.elytrafinder.ui.ElytraMenuScreen;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.glfw.GLFW;

public class ElytraFinderClient implements ClientModInitializer {
    private static KeyMapping openMenuKey;
    private static KeyMapping markCheckedKey;

    @Override
    public void onInitializeClient() {
        openMenuKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.elytrafinder.menu",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_K,
                "category.elytrafinder"
        ));

        markCheckedKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.elytrafinder.mark_checked",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_J,
                "category.elytrafinder"
        ));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            EndCityFinder.tick(mc);

            while (openMenuKey.consumeClick()) {
                mc.setScreen(new ElytraMenuScreen());
            }

            while (markCheckedKey.consumeClick()) {
                EndCityFinder.CityWaypoint nearest = EndCityFinder.getNearest(mc);
                if (nearest != null && mc.player != null) {
                    ElytraConfig.get().markChecked(nearest.chunkX(), nearest.chunkZ());
                    EndCityFinder.forceRefresh();
                    mc.player.displayClientMessage(
                            Component.literal("§d[ElytraFinder] §aMarked city at " +
                                    nearest.blockX() + ", " + nearest.blockZ() + " as checked."),
                            true
                    );
                }
            }
        });

        WorldRenderEvents.AFTER_TRANSLUCENT.register(ctx -> {
            WaypointHudRenderer.LAST_MODEL_VIEW.set(ctx.positionMatrix());
            WaypointHudRenderer.LAST_PROJECTION.set(ctx.projectionMatrix());
            BeamRenderer.renderBeams(ctx.matrixStack(), ctx.consumers(), ctx.camera());
        });

        HudElementRegistry.attachElementAfter(
                VanillaHudElements.CROSSHAIR,
                ResourceLocation.fromNamespaceAndPath("elytrafinder", "waypoints"),
                WaypointHudRenderer::renderHud
        );
    }
}
