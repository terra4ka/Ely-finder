package com.elytrafinder.finder;

import com.elytrafinder.config.ElytraConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.WorldgenRandom;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class EndCityFinder {
    public record CityWaypoint(int chunkX, int chunkZ, int blockX, int blockY, int blockZ, boolean likelyShip) {}

    private static final int SPACING = 20;
    private static final int SEPARATION = 11;
    private static final int SALT = 10387313;

    private static final List<CityWaypoint> CACHED_WAYPOINTS = new ArrayList<>();
    private static int lastPlayerChunkX = Integer.MIN_VALUE;
    private static int lastPlayerChunkZ = Integer.MIN_VALUE;
    private static Long lastSeed = null;

    public static List<CityWaypoint> getWaypoints() {
        return CACHED_WAYPOINTS;
    }

    public static void forceRefresh() {
        lastPlayerChunkX = Integer.MIN_VALUE;
    }

    public static void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null) return;
        if (mc.level.dimension() != Level.END) {
            CACHED_WAYPOINTS.clear();
            return;
        }

        ElytraConfig cfg = ElytraConfig.get();
        if (!cfg.enabled) {
            CACHED_WAYPOINTS.clear();
            return;
        }

        Long seed = cfg.getSeedForCurrentWorld();
        if (seed == null) {
            CACHED_WAYPOINTS.clear();
            return;
        }

        int pChunkX = mc.player.chunkPosition().x;
        int pChunkZ = mc.player.chunkPosition().z;

        if (Math.abs(pChunkX - lastPlayerChunkX) < 4
                && Math.abs(pChunkZ - lastPlayerChunkZ) < 4
                && seed.equals(lastSeed)) {
            return;
        }

        lastPlayerChunkX = pChunkX;
        lastPlayerChunkZ = pChunkZ;
        lastSeed = seed;

        scan(seed, pChunkX, pChunkZ, cfg);
    }

    private static void scan(long seed, int centerChunkX, int centerChunkZ, ElytraConfig cfg) {
        CACHED_WAYPOINTS.clear();
        int radius = cfg.searchRadiusChunks;

        int minRegX = Math.floorDiv(centerChunkX - radius, SPACING);
        int maxRegX = Math.floorDiv(centerChunkX + radius, SPACING);
        int minRegZ = Math.floorDiv(centerChunkZ - radius, SPACING);
        int maxRegZ = Math.floorDiv(centerChunkZ + radius, SPACING);

        WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(0L));

        for (int rx = minRegX; rx <= maxRegX; rx++) {
            for (int rz = minRegZ; rz <= maxRegZ; rz++) {
                long regionSeed = (long) rx * 341873128712L
                        + (long) rz * 132897987541L
                        + seed
                        + SALT;
                random.setSeed(regionSeed);

                int range = SPACING - SEPARATION;
                int offsetX = (random.nextInt(range) + random.nextInt(range)) / 2;
                int offsetZ = (random.nextInt(range) + random.nextInt(range)) / 2;

                int chunkX = rx * SPACING + offsetX;
                int chunkZ = rz * SPACING + offsetZ;

                if ((long) chunkX * chunkX + (long) chunkZ * chunkZ <= 4096L) continue;
                if (cfg.isChecked(chunkX, chunkZ)) continue;

                boolean likelyShip = estimateHasShip(seed, chunkX, chunkZ);
                if (cfg.onlyShips && !likelyShip) continue;

                int blockX = (chunkX << 4) + 8;
                int blockZ = (chunkZ << 4) + 8;
                CACHED_WAYPOINTS.add(new CityWaypoint(chunkX, chunkZ, blockX, 75, blockZ, likelyShip));
            }
        }
    }

    private static boolean estimateHasShip(long worldSeed, int chunkX, int chunkZ) {
        WorldgenRandom rand = new WorldgenRandom(new LegacyRandomSource(0L));
        rand.setLargeFeatureSeed(worldSeed, chunkX, chunkZ);
        rand.nextInt(4);
        int floors = 1 + rand.nextInt(3);
        for (int i = 0; i < floors; i++) {
            if (rand.nextInt(3) == 0) {
                return true;
            }
        }
        return rand.nextInt(2) == 0;
    }

    public static CityWaypoint getNearest(Minecraft mc) {
        if (mc.player == null || CACHED_WAYPOINTS.isEmpty()) return null;
        double px = mc.player.getX();
        double pz = mc.player.getZ();
        return CACHED_WAYPOINTS.stream()
                .min(Comparator.comparingDouble(w -> {
                    double dx = w.blockX() - px;
                    double dz = w.blockZ() - pz;
                    return dx * dx + dz * dz;
                }))
                .orElse(null);
    }
}
