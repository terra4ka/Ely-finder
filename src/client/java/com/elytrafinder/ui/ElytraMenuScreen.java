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
    private int leftX;
    private int rightX;
    private int columnWidth;
    private int licenseStatusY;
    private String statusMessage = "";

    public ElytraMenuScreen() {
        super(Component.literal("ElytraFinder"));
    }

    @Override
    protected void init() {
        ElytraConfig cfg = ElytraConfig.get();
        columnWidth = Math.max(120, Math.min(190, (this.width - 36) / 2));
        int gap = 12;
        leftX = this.width / 2 - gap / 2 - columnWidth;
        rightX = this.width / 2 + gap / 2;

        int y = 54;
        int fieldWidth = Math.max(58, columnWidth - 62);
        int buttonX = leftX + fieldWidth + 4;
        int buttonWidth = columnWidth - fieldWidth - 4;

        seedBox = new EditBox(this.font, leftX, y, fieldWidth, 20, Component.literal("World seed"));
        Long currentSeed = cfg.getSeedForCurrentWorld();
        if (currentSeed != null) seedBox.setValue(String.valueOf(currentSeed));
        seedBox.setMaxLength(32);
        addRenderableWidget(seedBox);
        addRenderableWidget(Button.builder(Component.literal("Save"), btn -> {
            String raw = seedBox.getValue().trim();
            if (raw.isEmpty()) {
                statusMessage = "Enter a world seed first.";
                return;
            }
            try {
                long parsed = Long.parseLong(raw);
                cfg.setSeedForCurrentWorld(parsed);
                EndCityFinder.forceRefresh();
                statusMessage = "World seed saved.";
            } catch (NumberFormatException e) {
                statusMessage = "Seed must be a valid integer.";
            }
        }).bounds(buttonX, y, buttonWidth, 20).build());

        y += 48;
        beamDistanceBox = new EditBox(this.font, leftX, y, fieldWidth, 20, Component.literal("Beam distance"));
        beamDistanceBox.setValue(String.valueOf(cfg.maxDistance));
        addRenderableWidget(beamDistanceBox);
        addRenderableWidget(Button.builder(Component.literal("Save"), btn -> {
            Integer value = parseRange(beamDistanceBox.getValue(), 1, 100000);
            if (value == null) statusMessage = "Beam distance must be 1–100000.";
            else {
                cfg.maxDistance = value;
                cfg.save();
                statusMessage = "Waypoint render distance saved.";
            }
        }).bounds(buttonX, y, buttonWidth, 20).build());

        y += 48;
        searchRadiusBox = new EditBox(this.font, leftX, y, fieldWidth, 20, Component.literal("Search radius"));
        searchRadiusBox.setValue(String.valueOf(cfg.searchRadiusBlocks));
        addRenderableWidget(searchRadiusBox);
        addRenderableWidget(Button.builder(Component.literal("Save"), btn -> {
            Integer value = parseRange(searchRadiusBox.getValue(), 1, 100000);
            if (value == null) statusMessage = "Search radius must be 1–100000.";
            else {
                cfg.searchRadiusBlocks = value;
                cfg.save();
                EndCityFinder.forceRefresh();
                statusMessage = "Search radius saved; scan restarted.";
            }
        }).bounds(buttonX, y, buttonWidth, 20).build());

        y += 44;
        int half = (columnWidth - 4) / 2;
        addToggle("Mod", cfg.enabled, leftX, y, half, value -> {
            cfg.enabled = value;
            EndCityFinder.forceRefresh();
            statusMessage = "Mod " + onOff(value) + ".";
        });
        addToggle("Beams", cfg.showBeams, leftX + half + 4, y, half, value -> {
            cfg.showBeams = value;
            statusMessage = "Beams " + onOff(value) + ".";
        });

        y += 26;
        addToggle("Icons", cfg.showIcons, leftX, y, half, value -> {
            cfg.showIcons = value;
            statusMessage = "Waypoint icons " + onOff(value) + ".";
        });
        addToggle("Fade", cfg.distanceFade, leftX + half + 4, y, half, value -> {
            cfg.distanceFade = value;
            statusMessage = "Distance fade " + onOff(value) + ".";
        });

        y += 26;
        addRenderableWidget(Button.builder(
                Component.literal("Ships only: " + onOff(cfg.onlyShips)),
                btn -> {
                    cfg.onlyShips = !cfg.onlyShips;
                    cfg.save();
                    EndCityFinder.forceRefresh();
                    btn.setMessage(Component.literal("Ships only: " + onOff(cfg.onlyShips)));
                    statusMessage = cfg.onlyShips ? "Showing cities with Elytra ships." : "Showing all End Cities.";
                }).bounds(leftX, y, columnWidth, 20).build());

        y += 30;
        addRenderableWidget(Button.builder(Component.literal("Rescan from here"), btn -> {
            EndCityFinder.forceRefresh();
            statusMessage = "Scan restarted from your current position.";
        }).bounds(leftX, y, half, 20).build());

        addRenderableWidget(Button.builder(Component.literal("Mark nearest"), btn -> {
            if (!LicenseManager.isLicensed()) {
                statusMessage = "A valid online license is required.";
                return;
            }
            EndCityFinder.CityWaypoint nearest = EndCityFinder.getNearest(Minecraft.getInstance());
            if (nearest == null) {
                statusMessage = "No active waypoints to mark.";
                return;
            }
            cfg.markChecked(nearest.chunkX(), nearest.chunkZ());
            EndCityFinder.removeWaypoint(nearest.chunkX(), nearest.chunkZ());
            statusMessage = "Nearest waypoint marked as checked.";
        }).bounds(leftX + half + 4, y, half, 20).build());

        y += 26;
        addRenderableWidget(Button.builder(
                Component.literal("Reset checked (" + cfg.getCheckedForCurrentWorld().size() + ")"),
                btn -> {
                    cfg.clearCheckedForCurrentWorld();
                    EndCityFinder.forceRefresh();
                    btn.setMessage(Component.literal("Reset checked (0)"));
                    statusMessage = "Checked-city list cleared for this world.";
                }).bounds(leftX, y, columnWidth, 20).build());

        // Right column: live scan status and license controls.
        addRenderableWidget(Button.builder(Component.literal("Activate license"), btn -> {
            statusMessage = LicenseManager.activate(licenseBox.getValue().trim());
        }).bounds(rightX, 182, columnWidth, 20).build());

        licenseBox = new EditBox(this.font, rightX, 154, columnWidth, 20, Component.literal("License key"));
        licenseBox.setMaxLength(512);
        licenseBox.setValue(LicenseManager.getStoredKey());
        addRenderableWidget(licenseBox);

        licenseStatusY = 210;

        addRenderableWidget(Button.builder(Component.literal("Done"), btn -> onClose())
                .bounds(this.width / 2 - 50, this.height - 30, 100, 20).build());
    }

    private void addToggle(String name, boolean initial, int x, int y, int width,
                           java.util.function.Consumer<Boolean> action) {
        addRenderableWidget(Button.builder(
                Component.literal(name + ": " + onOff(initial)),
                btn -> {
                    boolean next = !btn.getMessage().getString().endsWith("ON");
                    action.accept(next);
                    ElytraConfig.get().save();
                    btn.setMessage(Component.literal(name + ": " + onOff(next)));
                }).bounds(x, y, width, 20).build());
    }

    private static String onOff(boolean value) {
        return value ? "ON" : "OFF";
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
        graphics.fill(0, 0, this.width, this.height, 0xE010121A);
        super.render(graphics, mouseX, mouseY, partialTick);

        graphics.drawCenteredString(this.font, this.title, this.width / 2, 14, 0xFFFFFFFF);
        graphics.drawString(this.font, "SCAN SETTINGS", leftX, 36, 0xFF83CFFF);
        graphics.drawString(this.font, "LICENSE & STATUS", rightX, 36, 0xFF83CFFF);

        graphics.drawString(this.font, "World seed", leftX, 42, 0xFFBBBBBB);
        graphics.drawString(this.font, "Beam distance", leftX, 90, 0xFFBBBBBB);
        graphics.drawString(this.font, "Search radius", leftX, 138, 0xFFBBBBBB);

        graphics.drawString(this.font, "Live scan", rightX, 58, 0xFFFFFFFF);
        graphics.drawString(this.font, EndCityFinder.getScanStatus(), rightX, 74, 0xFFCCCCCC);
        graphics.drawString(this.font, "License key", rightX, 140, 0xFFBBBBBB);
        graphics.drawString(this.font, LicenseManager.getStatus(), rightX, licenseStatusY, 0xFFCCCCCC);

        if (!statusMessage.isEmpty()) {
            int color = statusMessage.contains("error") || statusMessage.contains("required")
                    ? 0xFFFF7777 : 0xFF88E0A0;
            graphics.drawCenteredString(this.font, statusMessage, this.width / 2,
                    Math.max(18, this.height - 48), color);
        }
    }
}
