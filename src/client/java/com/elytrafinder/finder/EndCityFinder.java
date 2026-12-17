package com.elytrafinder.finder;

import com.elytrafinder.config.ElytraConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.TheEndBiomeSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

public class EndCityFinder {
    public record CityWaypoint(int chunkX, int chunkZ, int blockX, int blockY, int blockZ) {}

    private static final int SPACING = 20;
    private static final int SEPARATION = 11;
    private static final int SALT = 10387313;

    private static final ResourceKey<Structure> END_CITY_KEY = ResourceKey.create(
            Registries.STRUCTURE,
            Identifier.fromNamespaceAndPath("minecraft", "end_city")
    );

    private static final List<CityWaypoint> CACHED_WAYPOINTS = new ArrayList<>();
    private static int lastPlayerChunkX = Integer.MIN_VALUE;
    private static int lastPlayerChunkZ = Integer.MIN_VALUE;
    private static Long lastSeed = null;
    private static EndCityWorldgen cachedWorldgen;

    private record EndCityWorldgen(
            long seed,
            RegistryAccess registries,
            TheEndBiomeSource biomeSource,
            NoiseBasedChunkGenerator generator,
            RandomState randomState,
            Structure structure
    ) {}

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

        scan(mc, seed, pChunkX, pChunkZ, cfg);
    }

    private static void scan(Minecraft mc, long seed, int centerChunkX, int centerChunkZ, ElytraConfig cfg) {
        CACHED_WAYPOINTS.clear();

        EndCityWorldgen worldgen = getWorldgen(mc, seed);
        if (worldgen == null) return;

        int radius = cfg.searchRadiusChunks;

        int minRegX = Math.floorDiv(centerChunkX - radius, SPACING);
        int maxRegX = Math.floorDiv(centerChunkX + radius, SPACING);
        int minRegZ = Math.floorDiv(centerChunkZ - radius, SPACING);
        int maxRegZ = Math.floorDiv(centerChunkZ + radius, SPACING);

        net.minecraft.world.level.levelgen.WorldgenRandom random =
                new net.minecraft.world.level.levelgen.WorldgenRandom(
                        new net.minecraft.world.level.levelgen.LegacyRandomSource(0L)
                );

        for (int rx = minRegX; rx <= maxRegX; rx++) {
            for (int rz = minRegZ; rz <= maxRegZ; rz++) {
                // Vanilla random-spread placement for minecraft:end_cities.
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

                Optional<Structure.GenerationStub> generated = findValidCityStart(
                        mc, worldgen, seed, chunkX, chunkZ
                );
                if (generated.isEmpty()) continue;

                net.minecraft.core.BlockPos start = generated.get().position();
                int blockX = start.getX();
                int blockY = start.getY();
                int blockZ = start.getZ();

                CACHED_WAYPOINTS.add(new CityWaypoint(chunkX, chunkZ, blockX, blockY, blockZ));
            }
        }
    }

    private static Optional<Structure.GenerationStub> findValidCityStart(
            Minecraft mc, EndCityWorldgen worldgen, long seed, int chunkX, int chunkZ
    ) {
        ChunkPos chunkPos = new ChunkPos(chunkX, chunkZ);

        // The stub is only queried for its validity and position. Its deferred piece
        // builder is not executed here, so the client does not need structure templates.
        Structure.GenerationContext context = new Structure.GenerationContext(
                worldgen.registries(),
                worldgen.generator(),
                worldgen.biomeSource(),
                worldgen.randomState(),
                null,
                seed,
                chunkPos,
                mc.level,
                worldgen.structure().biomes()::contains
        );

        return worldgen.structure().findValidGenerationPoint(context);
    }

    private static EndCityWorldgen getWorldgen(Minecraft mc, long seed) {
        RegistryAccess registries = mc.level.registryAccess();
        if (cachedWorldgen != null
                && cachedWorldgen.seed() == seed
                && cachedWorldgen.registries() == registries) {
            return cachedWorldgen;
        }

        try {
            TheEndBiomeSource biomeSource = TheEndBiomeSource.create(
                    registries.lookupOrThrow(Registries.BIOME)
            );

            Holder<NoiseGeneratorSettings> settings = registries
                    .lookupOrThrow(Registries.NOISE_SETTINGS)
                    .getHolderOrThrow(NoiseGeneratorSettings.END);

            RandomState randomState = RandomState.create(
                    settings.value(),
                    registries.lookupOrThrow(Registries.NOISE),
                    seed
            );

            NoiseBasedChunkGenerator generator = new NoiseBasedChunkGenerator(biomeSource, settings);
            Structure structure = registries
                    .lookupOrThrow(Registries.STRUCTURE)
                    .getHolderOrThrow(END_CITY_KEY)
                    .value();

            cachedWorldgen = new EndCityWorldgen(
                    seed, registries, biomeSource, generator, randomState, structure
            );
            return cachedWorldgen;
        } catch (RuntimeException exception) {
            cachedWorldgen = null;
            return null;
        }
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
