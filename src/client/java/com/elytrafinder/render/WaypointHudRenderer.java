package com.elytrafinder.render;

import com.elytrafinder.config.ElytraConfig;
import com.elytrafinder.finder.EndCityFinder;
import com.elytrafinder.license.LicenseManager;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;

public class WaypointHudRenderer {
    private static final ItemStack CITY_ICON = new ItemStack(Items.PURPUR_BLOCK);

    public static void renderHud(GuiGraphics graphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui) return;

        if (!LicenseManager.isLicensed()) {
            graphics.drawString(mc.font, LicenseManager.getStatus(), 8, 8, 0xFFFF7777, true);
            return;
        }

        ElytraConfig cfg = ElytraConfig.get();

        // Keep scan state visible even before the first waypoint is discovered.
        graphics.drawString(
                mc.font,
                EndCityFinder.getScanStatus(),
                8,
                8,
                0xFFFFFFFF,
                true
        );

        if (!cfg.enabled || !cfg.showIcons) return;

        var waypoints = EndCityFinder.getWaypoints();
        if (waypoints.isEmpty()) return;

        Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 camPos = camera.position();
        Vector3fc forward = camera.forwardVector();
        EndCityFinder.CityWaypoint nearest = EndCityFinder.getNearest(mc);

        int screenW = graphics.guiWidth();
        int screenH = graphics.guiHeight();

        for (EndCityFinder.CityWaypoint wp : waypoints) {
            double dx = wp.blockX() - camPos.x;
            double dy = wp.blockY() - camPos.y;
            double dz = wp.blockZ() - camPos.z;
            double distanceSquared = dx * dx + dy * dy + dz * dz;
            if (distanceSquared > (double) cfg.maxDistance * cfg.maxDistance) continue;
            double dist = Math.sqrt(distanceSquared);

            double forwardDepth = dx * forward.x() + dy * forward.y() + dz * forward.z();
            if (forwardDepth <= 0.0) continue;

            Vec3 projected = mc.gameRenderer.projectPointToScreen(
                    new Vec3(wp.blockX(), wp.blockY(), wp.blockZ())
            );
            float ndcX = (float) projected.x;
            float ndcY = (float) projected.y;

            int sx = Math.round((ndcX * 0.5f + 0.5f) * screenW);
            int sy = Math.round((1.0f - (ndcY * 0.5f + 0.5f)) * screenH);

            if (sx < -20 || sx > screenW + 20 || sy < -20 || sy > screenH + 20) continue;

            float alpha = 1.0f;
            if (cfg.distanceFade) {
                alpha = Math.max(0.25f, 1.0f - (float) (dist / cfg.maxDistance));
            }

            boolean isNearest = wp.equals(nearest);
            int aByte = Math.round(alpha * 255.0f) & 0xFF;
            int rgb = isNearest ? 0x00FFFF : (cfg.waypointColor & 0x00FFFFFF);
            int textColor = (aByte << 24) | rgb;
            int bgColor = (Math.round(alpha * 140.0f) << 24);

            String label = "End City " + Math.round(dist) + "m" + (isNearest ? " ★" : "");
            int textW = mc.font.width(label);

            graphics.fill(sx - textW / 2 - 4, sy + 9, sx + textW / 2 + 4, sy + 20, bgColor);
            graphics.renderItem(CITY_ICON, sx - 8, sy - 8);
            graphics.drawString(mc.font, label, sx - textW / 2, sy + 11, textColor, true);
        }
    }
}
