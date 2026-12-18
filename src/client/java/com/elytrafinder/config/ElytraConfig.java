package com.elytrafinder.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class ElytraConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance()
            .getConfigDir().resolve("elytrafinder.json");

    public boolean enabled = true;
    public boolean showBeams = true;
    public boolean showIcons = true;
    public boolean distanceFade = true;
    public boolean onlyShips = true;
    public int maxDistance = 10000;
    public int searchRadiusBlocks = 10000;
    public float beamAlpha = 0.45f;
    public int waypointColor = 0xFFAA55FF;
    public String licenseKey = "";
    public long licenseLastSeenMillis = 0L;

    public Map<String, Long> serverSeeds = new HashMap<>();
    public Map<String, Set<String>> checkedCities = new HashMap<>();

    private static ElytraConfig instance;

    public static ElytraConfig get() {
        if (instance == null) {
            instance = load();
        }
        return instance;
    }

    public String getCurrentWorldKey() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getCurrentServer() != null) {
            return "mp:" + mc.getCurrentServer().ip.toLowerCase(Locale.ROOT);
        }
        if (mc.getSingleplayerServer() != null) {
            return "sp:" + mc.getSingleplayerServer().getWorldData().getLevelName();
        }
        return "default";
    }

    public Long getSeedForCurrentWorld() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getSingleplayerServer() != null) {
            return mc.getSingleplayerServer().getWorldData().worldGenOptions().seed();
        }
        return serverSeeds.get(getCurrentWorldKey());
    }

    public void setSeedForCurrentWorld(long seed) {
        serverSeeds.put(getCurrentWorldKey(), seed);
        save();
    }

    public Set<String> getCheckedForCurrentWorld() {
        return checkedCities.computeIfAbsent(getCurrentWorldKey(), k -> new HashSet<>());
    }

    public void markChecked(int chunkX, int chunkZ) {
        getCheckedForCurrentWorld().add(chunkX + "," + chunkZ);
        save();
    }

    public boolean isChecked(int chunkX, int chunkZ) {
        return getCheckedForCurrentWorld().contains(chunkX + "," + chunkZ);
    }

    public void clearCheckedForCurrentWorld() {
        getCheckedForCurrentWorld().clear();
        save();
    }

    public static ElytraConfig load() {
        if (Files.exists(CONFIG_PATH)) {
            try {
                String json = Files.readString(CONFIG_PATH);
                ElytraConfig cfg = GSON.fromJson(json, ElytraConfig.class);
                if (cfg != null) return cfg;
            } catch (IOException ignored) {}
        }
        ElytraConfig cfg = new ElytraConfig();
        cfg.save();
        return cfg;
    }

    public void save() {
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            Files.writeString(CONFIG_PATH, GSON.toJson(this));
        } catch (IOException ignored) {}
    }
}
