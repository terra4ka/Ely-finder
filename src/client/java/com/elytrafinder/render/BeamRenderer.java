package com.elytrafinder.render;

import com.elytrafinder.config.ElytraConfig;
import com.elytrafinder.finder.EndCityFinder;
import com.elytrafinder.license.LicenseManager;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

public class BeamRenderer {

    public static void renderBeams(PoseStack poseStack, MultiBufferSource buffers, Camera camera) {
        if (!LicenseManager.isLicensed()) return;
        ElytraConfig cfg = ElytraConfig.get();
        if (!cfg.enabled || !cfg.showBeams) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || EndCityFinder.getWaypoints().isEmpty()) return;

        Vec3 camPos = camera.position();
        EndCityFinder.CityWaypoint nearest = EndCityFinder.getNearest(mc);

        VertexConsumer consumer = buffers.getBuffer(RenderTypes.debugQuads());

        double maxDistanceSquared = (double) cfg.maxDistance * cfg.maxDistance;
        for (EndCityFinder.CityWaypoint wp : EndCityFinder.getWaypoints()) {
            double dx = wp.blockX() - camPos.x;
            double dz = wp.blockZ() - camPos.z;
            double distanceSquared = dx * dx + dz * dz;
            if (distanceSquared > maxDistanceSquared) continue;
            double dist = Math.sqrt(distanceSquared);

            float alpha = cfg.beamAlpha;
            if (cfg.distanceFade) {
                float fade = 1.0f - (float) (dist / cfg.maxDistance);
                alpha *= Math.max(0.12f, fade);
            }

            int color = (wp.equals(nearest)) ? 0xFF00FFFF : cfg.waypointColor;
            float r = ((color >> 16) & 0xFF) / 255.0f;
            float g = ((color >> 8) & 0xFF) / 255.0f;
            float b = (color & 0xFF) / 255.0f;

            float halfWidth = (float) Math.max(0.45, Math.min(3.5, dist * 0.004));

            poseStack.pushPose();
            poseStack.translate(dx, -camPos.y, dz);
            drawVerticalBeam(poseStack.last().pose(), consumer, halfWidth, 0, 256, r, g, b, alpha);
            poseStack.popPose();
        }
    }

    private static void drawVerticalBeam(Matrix4f mat, VertexConsumer vc,
                                         float w, float minY, float maxY,
                                         float r, float g, float b, float a) {
        quad(mat, vc, -w, minY, -w,  w, minY, -w,  w, maxY, -w, -w, maxY, -w, r, g, b, a);
        quad(mat, vc,  w, minY,  w, -w, minY,  w, -w, maxY,  w,  w, maxY,  w, r, g, b, a);
        quad(mat, vc, -w, minY,  w, -w, minY, -w, -w, maxY, -w, -w, maxY,  w, r, g, b, a);
        quad(mat, vc,  w, minY, -w,  w, minY,  w,  w, maxY,  w,  w, maxY, -w, r, g, b, a);
    }

    private static void quad(Matrix4f mat, VertexConsumer vc,
                             float x1, float y1, float z1,
                             float x2, float y2, float z2,
                             float x3, float y3, float z3,
                             float x4, float y4, float z4,
                             float r, float g, float b, float a) {
        vc.addVertex(mat, x1, y1, z1).setColor(r, g, b, a);
        vc.addVertex(mat, x2, y2, z2).setColor(r, g, b, a);
        vc.addVertex(mat, x3, y3, z3).setColor(r, g, b, a);
        vc.addVertex(mat, x4, y4, z4).setColor(r, g, b, a);
    }
}
