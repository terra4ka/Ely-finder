package com.elytrafinder;

import com.elytrafinder.config.ElytraConfig;
import com.elytrafinder.finder.EndCityFinder;
import com.elytrafinder.render.BeamRenderer;
import com.elytrafinder.ui.ElytraMenuScreen;
import com.elytrafinder.license.LicenseManager;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

public class ElytraFinderClient implements ClientModInitializer {
    private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(
            Identifier.fromNamespaceAndPath("elytrafinder", "main")
    );

    private static KeyMapping openMenuKey;
    private static KeyMapping markCheckedKey;

    @Override
    public void onInitializeClient() {
        openMenuKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.elytrafinder.menu",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_K,
                CATEGORY
        ));

        markCheckedKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.elytrafinder.mark_checked",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_J,
                CATEGORY
        ));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            LicenseManager.tick();
            EndCityFinder.tick(mc);

            while (openMenuKey.consumeClick()) {
                mc.setScreen(new ElytraMenuScreen());
            }

            while (markCheckedKey.consumeClick()) {
                if (!LicenseManager.isLicensed()) continue;
                EndCityFinder.CityWaypoint nearest = EndCityFinder.getNearest(mc);
                if (nearest != null && mc.player != null) {
                    ElytraConfig.get().markChecked(nearest.chunkX(), nearest.chunkZ());
                    EndCityFinder.removeWaypoint(nearest.chunkX(), nearest.chunkZ());
                    mc.player.displayClientMessage(
                            Component.literal("§d[ElytraFinder] §aMarked city at " +
                                    nearest.blockX() + ", " + nearest.blockZ() + " as checked."),
                            true
                    );
                }
            }
        });

        WorldRenderEvents.END_MAIN.register(ctx -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null && mc.player != null) {
                BeamRenderer.renderBeams(
                        ctx.matrices(),
                        ctx.consumers(),
                        mc.gameRenderer.getMainCamera()
                );
            }
        });

        HudElementRegistry.attachElementAfter(
                VanillaHudElements.CROSSHAIR,
                Identifier.fromNamespaceAndPath("elytrafinder", "waypoints"),
                com.elytrafinder.render.WaypointHudRenderer::renderHud
        );
    }
}
