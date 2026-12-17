package com.elytrafinder.ui;

import com.elytrafinder.config.ElytraConfig;
import com.elytrafinder.finder.EndCityFinder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class ElytraMenuScreen extends Screen {
    private EditBox seedBox;
    private EditBox beamDistanceBox;
    private String statusMessage = "";

    public ElytraMenuScreen() {
        super(Component.literal("ElytraFinder Settings"));
    }

    @Override
    protected void init() {
        ElytraConfig cfg = ElytraConfig.get();
        int cx = this.width / 2;
        int y = 40;

        this.seedBox = new EditBox(this.font, cx - 100, y, 140, 20, Component.literal("World Seed"));
        Long currentSeed = cfg.getSeedForCurrentWorld();
        if (currentSeed != null) {
            this.seedBox.setValue(String.valueOf(currentSeed));
        }
        this.addRenderableWidget(this.seedBox);

        this.addRenderableWidget(Button.builder(Component.literal("Save Seed"), btn -> {
            String raw = seedBox.getValue().trim();
            if (raw.isEmpty()) return;
            long parsed;
            try {
                parsed = Long.parseLong(raw);
            } catch (NumberFormatException e) {
                parsed = raw.hashCode();
            }
            cfg.setSeedForCurrentWorld(parsed);
            EndCityFinder.forceRefresh();
            statusMessage = "Saved seed: " + parsed;
        }).bounds(cx + 45, y, 75, 20).build());

        y += 30;
        this.beamDistanceBox = new EditBox(
                this.font, cx - 100, y, 140, 20, Component.literal("Beam distance")
        );
        this.beamDistanceBox.setValue(String.valueOf(cfg.maxDistance));
        this.addRenderableWidget(this.beamDistanceBox);

        this.addRenderableWidget(Button.builder(Component.literal("Save"), btn -> {
            String raw = beamDistanceBox.getValue().trim();
            final int distance;
            try {
                distance = Integer.parseInt(raw);
            } catch (NumberFormatException e) {
                statusMessage = "Enter a whole-number distance from 1 to 10000.";
                return;
            }

            if (distance < 1 || distance > 10000) {
                statusMessage = "Distance must be between 1 and 10000 blocks.";
                return;
            }

            cfg.maxDistance = distance;
            cfg.save();
            statusMessage = "Beam distance set to " + distance + " blocks.";
        }).bounds(cx + 45, y, 75, 20).build());

        y += 30;
        this.addRenderableWidget(Button.builder(
                Component.literal("Mod: " + (cfg.enabled ? "ON" : "OFF")),
                btn -> {
                    cfg.enabled = !cfg.enabled;
                    cfg.save();
                    EndCityFinder.forceRefresh();
                    btn.setMessage(Component.literal("Mod: " + (cfg.enabled ? "ON" : "OFF")));
                }).bounds(cx - 100, y, 98, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.literal("Beams: " + (cfg.showBeams ? "ON" : "OFF")),
                btn -> {
                    cfg.showBeams = !cfg.showBeams;
                    cfg.save();
                    btn.setMessage(Component.literal("Beams: " + (cfg.showBeams ? "ON" : "OFF")));
                }).bounds(cx + 2, y, 98, 20).build());

        y += 24;
        this.addRenderableWidget(Button.builder(
                Component.literal("Icons: " + (cfg.showIcons ? "ON" : "OFF")),
                btn -> {
                    cfg.showIcons = !cfg.showIcons;
                    cfg.save();
                    btn.setMessage(Component.literal("Icons: " + (cfg.showIcons ? "ON" : "OFF")));
                }).bounds(cx - 100, y, 98, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.literal("Fade: " + (cfg.distanceFade ? "ON" : "OFF")),
                btn -> {
                    cfg.distanceFade = !cfg.distanceFade;
                    cfg.save();
                    btn.setMessage(Component.literal("Fade: " + (cfg.distanceFade ? "ON" : "OFF")));
                }).bounds(cx + 2, y, 98, 20).build());

        y += 28;
        this.addRenderableWidget(Button.builder(
                Component.literal("Mark Nearest City Checked"),
                btn -> {
                    EndCityFinder.CityWaypoint nearest = EndCityFinder.getNearest(Minecraft.getInstance());
                    if (nearest != null) {
                        cfg.markChecked(nearest.chunkX(), nearest.chunkZ());
                        EndCityFinder.forceRefresh();
                        statusMessage = "Marked (" + nearest.blockX() + ", " + nearest.blockZ() + ") as checked.";
                    } else {
                        statusMessage = "No active waypoints to check.";
                    }
                }).bounds(cx - 100, y, 200, 20).build());

        y += 24;
        this.addRenderableWidget(Button.builder(
                Component.literal("Reset Checked Cities (" + cfg.getCheckedForCurrentWorld().size() + ")"),
                btn -> {
                    cfg.clearCheckedForCurrentWorld();
                    EndCityFinder.forceRefresh();
                    btn.setMessage(Component.literal("Reset Checked Cities (0)"));
                    statusMessage = "Cleared all checked cities for this server.";
                }).bounds(cx - 100, y, 200, 20).build());

        y += 30;
        this.addRenderableWidget(Button.builder(
                Component.literal("Done"),
                btn -> this.onClose()
        ).bounds(cx - 50, y, 100, 20).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // Avoid the vanilla blurred background: some 1.21.11 screen renderers
        // already request a blur in this frame, and Minecraft only allows one.
        graphics.fill(0, 0, this.width, this.height, 0xC0101010);
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 18, 0xFFFFFFFF);
        graphics.drawString(this.font, "World Seed", this.width / 2 - 100, 28, 0xFFFFFFFF);
        graphics.drawString(this.font, "Beam Distance (blocks)", this.width / 2 - 100, 58, 0xFFFFFFFF);
        if (!statusMessage.isEmpty()) {
            graphics.drawCenteredString(this.font, statusMessage, this.width / 2, this.height - 24, 0xFF55FF55);
        }
    }
}
