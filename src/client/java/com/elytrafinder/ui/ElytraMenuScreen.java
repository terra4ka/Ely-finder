package com.elytrafinder.ui;

import com.elytrafinder.config.ElytraConfig;
import com.elytrafinder.finder.EndCityFinder;
import com.elytrafinder.license.LicenseManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class ElytraMenuScreen extends Screen {
    private EditBox seedBox;
    private EditBox beamDistanceBox;
    private EditBox searchRadiusBox;
    private EditBox licenseBox;
    private int licenseRowY;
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
                statusMessage = "Seed must be a valid integer.";
                return;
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
            Integer distance = parseRange(beamDistanceBox.getValue(), 1, 100000);
            if (distance == null) {
                statusMessage = "Beam distance must be 1–100000 blocks.";
                return;
            }
            cfg.maxDistance = distance;
            cfg.save();
            statusMessage = "Beam distance set to " + distance + " blocks.";
        }).bounds(cx + 45, y, 75, 20).build());

        y += 30;
        this.searchRadiusBox = new EditBox(
                this.font, cx - 100, y, 140, 20, Component.literal("Search radius")
        );
        this.searchRadiusBox.setValue(String.valueOf(cfg.searchRadiusBlocks));
        this.addRenderableWidget(this.searchRadiusBox);

        this.addRenderableWidget(Button.builder(Component.literal("Save"), btn -> {
            Integer radius = parseRange(searchRadiusBox.getValue(), 1, 100000);
            if (radius == null) {
                statusMessage = "Search radius must be 1–100000 blocks.";
                return;
            }
            cfg.searchRadiusBlocks = radius;
            cfg.save();
            EndCityFinder.forceRefresh();
            statusMessage = "Search radius set to " + radius + " blocks.";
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
                Component.literal("Ships Only: " + (cfg.onlyShips ? "ON" : "OFF")),
                btn -> {
                    cfg.onlyShips = !cfg.onlyShips;
                    cfg.save();
                    EndCityFinder.forceRefresh();
                    btn.setMessage(Component.literal("Ships Only: " + (cfg.onlyShips ? "ON" : "OFF")));
                    statusMessage = cfg.onlyShips
                            ? "Showing only cities containing an Elytra ship."
                            : "Showing all valid End Cities.";
                }).bounds(cx - 100, y, 200, 20).build());

        y += 28;
        this.addRenderableWidget(Button.builder(
                Component.literal("Rescan Now"),
                btn -> {
                    EndCityFinder.forceRefresh();
                    statusMessage = "Scan restarted from your current position.";
                }).bounds(cx - 100, y, 98, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.literal("Mark Nearest"),
                btn -> {
                    EndCityFinder.CityWaypoint nearest = EndCityFinder.getNearest(Minecraft.getInstance());
                    if (nearest != null) {
                        cfg.markChecked(nearest.chunkX(), nearest.chunkZ());
                        EndCityFinder.removeWaypoint(nearest.chunkX(), nearest.chunkZ());
                        statusMessage = "Marked (" + nearest.blockX() + ", " + nearest.blockZ()
                                + ") as checked. Scan progress preserved.";
                    } else {
                        statusMessage = "No active waypoints to check.";
                    }
                }).bounds(cx + 2, y, 98, 20).build());

        y += 24;
        this.addRenderableWidget(Button.builder(
                Component.literal("Reset Checked Cities (" + cfg.getCheckedForCurrentWorld().size() + ")"),
                btn -> {
                    cfg.clearCheckedForCurrentWorld();
                    EndCityFinder.forceRefresh();
                    btn.setMessage(Component.literal("Reset Checked Cities (0)"));
                    statusMessage = "Cleared all checked cities for this server.";
                }).bounds(cx - 100, y, 200, 20).build());

        y += 28;
        this.licenseRowY = y;
        this.licenseBox = new EditBox(
                this.font, cx - 100, y, 165, 20, Component.literal("License Key")
        );
        this.licenseBox.setMaxLength(512);
        this.licenseBox.setValue(LicenseManager.getStoredKey());
        this.addRenderableWidget(this.licenseBox);

        this.addRenderableWidget(Button.builder(
                Component.literal("Activate"),
                btn -> {
                    statusMessage = LicenseManager.activate(licenseBox.getValue());
                }).bounds(cx + 70, y, 70, 20).build());

        y += 48;
        this.addRenderableWidget(Button.builder(
                Component.literal("Done"),
                btn -> this.onClose()
        ).bounds(cx - 50, y, 100, 20).build());
    }

    private static Integer parseRange(String raw, int min, int max) {
        try {
            int value = Integer.parseInt(raw.trim());
            return value >= min && value <= max ? value : null;
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, this.width, this.height, 0xC0101010);
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 18, 0xFFFFFFFF);
        graphics.drawString(this.font, "World Seed", this.width / 2 - 100, 28, 0xFFFFFFFF);
        graphics.drawString(this.font, "Beam Distance (blocks)", this.width / 2 - 100, 58, 0xFFFFFFFF);
        graphics.drawString(this.font, "Search Radius (blocks)", this.width / 2 - 100, 88, 0xFFFFFFFF);
        graphics.drawString(this.font, "License Key", this.width / 2 - 100, licenseRowY - 12, 0xFFFFFFFF);
        graphics.drawString(this.font, LicenseManager.getStatus(),
                this.width / 2 - 100, licenseRowY + 24, 0xFFCCCCCC);
        if (!statusMessage.isEmpty()) {
            graphics.drawCenteredString(this.font, statusMessage, this.width / 2, this.height - 24,
                    statusMessage.startsWith("License active") ? 0xFF55FF55 : 0xFFFF7777);
        }
    }
}
