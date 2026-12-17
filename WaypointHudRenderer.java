package com.elytrafinder.render;

import com.elytrafinder.config.ElytraConfig;
import com.elytrafinder.finder.EndCityFinder;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

public class WaypointHudRenderer {
    private static final ItemStack ELYTRA_ICON = new ItemStack(Items.ELYTRA);

    public static final Matrix4f LAST_MODEL_VIEW = new Matrix4f();
    public static final Matrix4f LAST_PROJECTION = new Matrix4f();

    public static void renderHud(GuiGraphics graphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) return;

        ElytraConfig cfg = ElytraConfig.get();
        if (!cfg.enabled || !cfg.showIcons) return;

        var waypoints = EndCityFinder.getWaypoints();
        if (waypoints.isEmpty()) return;

        Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 camPos = camera.getPosition();
        EndCityFinder.CityWaypoint nearest = EndCityFinder.getNearest(mc);

        int screenW = graphics.guiWidth();
        int screenH = graphics.guiHeight();

        for (EndCityFinder.CityWaypoint wp : waypoints) {
            double dx = wp.blockX() - camPos.x;
            double dy = wp.blockY() - camPos.y;
            double dz = wp.blockZ() - camPos.z;
            double dist = Math.sqrt(dx * dx + dz * dz);

            if (dist > cfg.maxDistance) continue;

            Vector4f pos = new Vector4f((float) dx, (float) dy, (float) dz, 1.0f);
            pos.mul(LAST_MODEL_VIEW);
            pos.mul(LAST_PROJECTION);

            if (pos.w <= 0.0f) continue;

            float ndcX = pos.x / pos.w;
            float ndcY = pos.y / pos.w;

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

            String label = Math.round(dist) + "m" + (isNearest ? " ★" : "");
            int textW = mc.font.width(label);

            graphics.fill(sx - textW / 2 - 4, sy + 9, sx + textW / 2 + 4, sy + 20, bgColor);
            graphics.renderItem(ELYTRA_ICON, sx - 8, sy - 8);
            graphics.drawString(mc.font, label, sx - textW / 2, sy + 11, textColor, true);
        }
    }
}
