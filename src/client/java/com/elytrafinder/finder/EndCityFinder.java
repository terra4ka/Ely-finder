package com.elytrafinder.finder;

import com.elytrafinder.config.ElytraConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.TheEndBiomeSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class EndCityFinder {
    public record CityWaypoint(int chunkX, int chunkZ, int blockX, int blockY, int blockZ) {}

    private static final int MAX_SEARCH_BLOCKS = 100_000;
    private static final int MAX_CANDIDATES_PER_TICK = 128;
    private static final long TICK_BUDGET_NANOS = 4_000_000L;

    private static final ResourceKey<Structure> END_CITY_KEY = ResourceKey.create(
            Registries.STRUCTURE,
            Identifier.fromNamespaceAndPath("minecraft", "end_city")
    );
    private static final ResourceKey<StructureSet> END_CITIES_SET_KEY = ResourceKey.create(
            Registries.STRUCTURE_SET,
            Identifier.fromNamespaceAndPath("minecraft", "end_cities")
    );

    private static final List<CityWaypoint> CACHED_WAYPOINTS = new ArrayList<>();
    private static final Set<Long> KNOWN_START_CHUNKS = new HashSet<>();

    private static EndCityWorldgen cachedWorldgen;
    private static RegistryAccess cachedRegistryAccess;
    private static LevelStorageSource.LevelStorageAccess templateStorageAccess;

    private static boolean scanInitialized;
    private static long scanSeed;
    private static int scanRadiusBlocks;
    private static int scanCenterChunkX;
    private static int scanCenterChunkZ;
    private static int scanCenterBlockX;
    private static int scanCenterBlockZ;
    private static int scanRegionRadius;
    private static int scanRing;
    private static int scanRingIndex;
    private static int scannedRegions;
    private static boolean scanComplete;
    private static int scanTotalRegions;
    private static String scanError = "";
    private static int loadedChunkScanTicker;

    private record EndCityWorldgen(
            long seed,
            RegistryAccess registries,
            TheEndBiomeSource biomeSource,
            NoiseBasedChunkGenerator generator,
            RandomState randomState,
            Holder<Structure> structureHolder,
            Structure structure,
            RandomSpreadStructurePlacement placement,
            StructureTemplateManager templateManager,
            LevelHeightAccessor heightAccessor
    ) {}

    private EndCityFinder() {}

    public static List<CityWaypoint> getWaypoints() {
        return CACHED_WAYPOINTS;
    }

    public static String getScanStatus() {
        ElytraConfig cfg = ElytraConfig.get();
        if (!scanError.isEmpty()) return "Scan error: " + scanError;
        if (!cfg.enabled) return "ElytraFinder disabled";
        if (scanInitialized && scanComplete) {
            return "Scan complete | " + CACHED_WAYPOINTS.size() + " cities";
        }
        if (scanInitialized) {
            int percent = scanTotalRegions <= 0 ? 0
                    : Math.min(100, (int) ((long) scannedRegions * 100L / scanTotalRegions));
            return "Scanning End Cities: " + percent + "% | " + CACHED_WAYPOINTS.size()
                    + " found | " + scannedRegions + "/" + scanTotalRegions + " regions";
        }
        if (Minecraft.getInstance().level != null
                && Minecraft.getInstance().level.dimension() == Level.END
                && cfg.getSeedForCurrentWorld() == null) {
            return "Enter the world seed in K menu for long-range scanning";
        }
        return "Waiting for End scan";
    }

    public static void forceRefresh() {
        resetScan();
    }

    public static void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null) return;

        if (mc.level.dimension() != Level.END) {
            CACHED_WAYPOINTS.clear();
            resetScan();
            return;
        }

        ElytraConfig cfg = ElytraConfig.get();
        if (!cfg.enabled) {
            CACHED_WAYPOINTS.clear();
            resetScan();
            return;
        }

        Structure structure = getEndCityStructure(mc.level.registryAccess());
        if (structure != null && ++loadedChunkScanTicker >= 10) {
            loadedChunkScanTicker = 0;
            addLoadedCityStarts(mc, structure, cfg.searchRadiusBlocks);
        }

        Long seed = cfg.getSeedForCurrentWorld();
        if (seed == null) {
            // A live structure can still be found without knowing a multiplayer seed.
            return;
        }

        int radiusBlocks = clamp(cfg.searchRadiusBlocks, 1, MAX_SEARCH_BLOCKS);
        int playerChunkX = mc.player.chunkPosition().x;
        int playerChunkZ = mc.player.chunkPosition().z;

        boolean worldChanged = !scanInitialized
                || scanSeed != seed
                || scanRadiusBlocks != radiusBlocks;
        boolean movedFar = scanInitialized && (
                Math.abs(playerChunkX - scanCenterChunkX) > Math.max(32, radiusBlocks / 64)
                || Math.abs(playerChunkZ - scanCenterChunkZ) > Math.max(32, radiusBlocks / 64)
        );

        if (worldChanged || movedFar) {
            startScan(mc, seed, radiusBlocks, playerChunkX, playerChunkZ);
        }

        if (cachedWorldgen != null && !scanComplete) {
            processScanBatch(mc, cfg);
        }
    }

    private static Structure getEndCityStructure(RegistryAccess registries) {
        try {
            return registries.lookupOrThrow(Registries.STRUCTURE)
                    .getOrThrow(END_CITY_KEY)
                    .value();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static void addLoadedCityStarts(Minecraft mc, Structure structure, int radiusBlocks) {
        int centerChunkX = mc.player.chunkPosition().x;
        int centerChunkZ = mc.player.chunkPosition().z;
        int chunkRadius = Math.min(32, (mc.options.renderDistance().get() + 2));

        long radiusSquared = (long) radiusBlocks * radiusBlocks;
        BlockPos playerPos = mc.player.blockPosition();

        // ClientLevel has no server-side StructureManager. Instead, inspect only chunks
        // already present in the client cache; getChunkNow never requests or generates a chunk.
        for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
            for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
                LevelChunk chunk = mc.level.getChunkSource().getChunkNow(centerChunkX + dx, centerChunkZ + dz);
                if (chunk == null) continue;

                // A structure start is stored in its origin chunk. Neighboring chunks
                // store references to that origin, so inspect both to detect a city even
                // when the player is standing far from the origin chunk.
                addLoadedStart(mc, chunk.getStartForStructure(structure), playerPos, radiusSquared);

                for (long reference : chunk.getReferencesForStructure(structure)) {
                    int startChunkX = ChunkPos.getX(reference);
                    int startChunkZ = ChunkPos.getZ(reference);
                    LevelChunk startChunk = mc.level.getChunkSource().getChunkNow(startChunkX, startChunkZ);
                    if (startChunk == null) continue;

                    addLoadedStart(
                            mc, startChunk.getStartForStructure(structure), playerPos, radiusSquared
                    );
                }
            }
        }
    }

    private static void addLoadedStart(
            Minecraft mc, StructureStart start, BlockPos playerPos, long radiusSquared
    ) {
        if (start == null || !start.isValid()) return;

        BoundingBox box = start.getBoundingBox();
        BlockPos center = box.getCenter();
        long xDistance = (long) center.getX() - playerPos.getX();
        long zDistance = (long) center.getZ() - playerPos.getZ();
        if (xDistance * xDistance + zDistance * zDistance > radiusSquared) return;

        ChunkPos startChunk = start.getChunkPos();
        addWaypoint(startChunk.x, startChunk.z, center.getX(), center.getY(), center.getZ());
    }

    private static void startScan(
            Minecraft mc, long seed, int radiusBlocks, int playerChunkX, int playerChunkZ
    ) {
        CACHED_WAYPOINTS.clear();
        KNOWN_START_CHUNKS.clear();

        scanSeed = seed;
        scanRadiusBlocks = radiusBlocks;
        scanCenterChunkX = playerChunkX;
        scanCenterChunkZ = playerChunkZ;
        scanCenterBlockX = mc.player.blockPosition().getX();
        scanCenterBlockZ = mc.player.blockPosition().getZ();
        scanRing = 0;
        scanRingIndex = 0;
        scannedRegions = 0;
        scanComplete = false;
        scanError = "";
        scanInitialized = true;

        cachedWorldgen = getWorldgen(mc, seed);
        if (cachedWorldgen == null) {
            if (scanError.isEmpty()) scanError = "Could not initialize End world generation";
            scanComplete = true;
            return;
        }

        int radiusChunks = (radiusBlocks + 15) / 16;
        scanRegionRadius = (radiusChunks + cachedWorldgen.placement().spacing() - 1)
                / cachedWorldgen.placement().spacing() + 2;
        scanTotalRegions = (scanRegionRadius * 2 + 1) * (scanRegionRadius * 2 + 1);
    }

    private static void processScanBatch(Minecraft mc, ElytraConfig cfg) {
        long stopAt = System.nanoTime() + TICK_BUDGET_NANOS;
        int processed = 0;
        long radiusSquared = (long) scanRadiusBlocks * scanRadiusBlocks;

        while (!scanComplete
                && processed < MAX_CANDIDATES_PER_TICK
                && System.nanoTime() < stopAt) {
            int[] offset = nextRegionOffset();
            if (offset == null) {
                scanComplete = true;
                break;
            }

            processed++;
            scannedRegions++;

            int spacing = cachedWorldgen.placement().spacing();
            int regionX = Math.floorDiv(scanCenterChunkX, spacing) + offset[0];
            int regionZ = Math.floorDiv(scanCenterChunkZ, spacing) + offset[1];

            // Vanilla expects REGION coordinates here, not chunk coordinates.
            // Multiplying by spacing before this call shifts the candidate into a
            // completely different region and produces incorrect waypoints.
            ChunkPos candidate = cachedWorldgen.placement()
                    .getPotentialStructureChunk(scanSeed, regionX, regionZ);

            int candidateBlockX = candidate.getMiddleBlockX();
            int candidateBlockZ = candidate.getMiddleBlockZ();
            long dx = (long) candidateBlockX - scanCenterBlockX;
            long dz = (long) candidateBlockZ - scanCenterBlockZ;
            if (dx * dx + dz * dz > radiusSquared) continue;
            if (cfg.isChecked(candidate.x, candidate.z)) continue;

            try {
                StructureStart start = findValidCityStart(cachedWorldgen, candidate);
                if (start == null || !start.isValid()) continue;

                BoundingBox box = start.getBoundingBox();
                BlockPos center = box.getCenter();
                addWaypoint(candidate.x, candidate.z, center.getX(), center.getY(), center.getZ());
            } catch (RuntimeException exception) {
                scanError = "Candidate check failed: " + exception.getClass().getSimpleName();
            }
        }
    }

    /**
     * Walks square rings around the player's current region, so nearby candidates
     * are evaluated first. The work is time-sliced across client ticks.
     */
    private static int[] nextRegionOffset() {
        while (scanRing <= scanRegionRadius) {
            if (scanRing == 0) {
                scanRing++;
                return new int[]{0, 0};
            }

            int perimeter = scanRing * 8;
            if (scanRingIndex < perimeter) {
                int r = scanRing;
                int k = scanRingIndex++;
                if (k < 2 * r) return new int[]{-r + k, -r};
                k -= 2 * r;
                if (k < 2 * r) return new int[]{r, -r + k};
                k -= 2 * r;
                if (k < 2 * r) return new int[]{r - k, r};
                k -= 2 * r;
                return new int[]{-r, r - k};
            }

            scanRing++;
            scanRingIndex = 0;
        }

        return null;
    }

    /**
     * Use vanilla's full structure generation path. This validates the End City
     * terrain rules and assembles its real template pieces instead of treating
     * every biome/height-eligible candidate as a city.
     */
    private static StructureStart findValidCityStart(EndCityWorldgen worldgen, ChunkPos chunkPos) {
        return worldgen.structure().generate(
                worldgen.structureHolder(),
                Level.END,
                worldgen.registries(),
                worldgen.generator(),
                worldgen.biomeSource(),
                worldgen.randomState(),
                worldgen.templateManager(),
                worldgen.seed(),
                chunkPos,
                0,
                worldgen.heightAccessor(),
                biome -> worldgen.structure().biomes().contains(biome)
        );
    }

    private static EndCityWorldgen getWorldgen(Minecraft mc, long seed) {
        RegistryAccess registries = mc.level.registryAccess();
        if (cachedWorldgen != null
                && cachedWorldgen.seed() == seed
                && cachedRegistryAccess == registries) {
            return cachedWorldgen;
        }

        try {
            // ClientLevel does not expose the complete worldgen registries.
            // Use Minecraft's built-in vanilla registry lookup for the End's
            // biome, noise settings, and noise parameters.
            HolderLookup.Provider vanillaWorldgen = VanillaRegistries.createLookup();

            TheEndBiomeSource biomeSource = TheEndBiomeSource.create(
                    vanillaWorldgen.lookupOrThrow(Registries.BIOME)
            );

            Holder<NoiseGeneratorSettings> settings = vanillaWorldgen
                    .lookupOrThrow(Registries.NOISE_SETTINGS)
                    .getOrThrow(NoiseGeneratorSettings.END);

            RandomState randomState = RandomState.create(
                    settings.value(),
                    vanillaWorldgen.lookupOrThrow(Registries.NOISE),
                    seed
            );

            NoiseBasedChunkGenerator generator = new NoiseBasedChunkGenerator(biomeSource, settings);

            // Structure definitions are vanilla worldgen data and are not
            // guaranteed to be present in ClientLevel.registryAccess().
            // Read the End City definition from the same vanilla bootstrap
            // that supplied the biome and noise registries above.
            Holder<Structure> structureHolder = vanillaWorldgen
                    .lookupOrThrow(Registries.STRUCTURE)
                    .getOrThrow(END_CITY_KEY);
            Structure structure = structureHolder.value();

            // Keep this session open: StructureTemplateManager uses it when
            // resolving generated structure templates after construction.
            if (templateStorageAccess == null) {
                Path cacheDirectory = FabricLoader.getInstance().getConfigDir()
                        .resolve("elytrafinder-template-cache");
                Files.createDirectories(cacheDirectory);
                templateStorageAccess = LevelStorageSource.createDefault(cacheDirectory)
                        .createAccess("templates");
            }

            StructureTemplateManager templateManager = new StructureTemplateManager(
                    mc.getResourceManager(),
                    templateStorageAccess,
                    DataFixers.getDataFixer(),
                    registries.lookupOrThrow(Registries.BLOCK)
            );

            StructureSet structureSet = vanillaWorldgen
                    .lookupOrThrow(Registries.STRUCTURE_SET)
                    .getOrThrow(END_CITIES_SET_KEY)
                    .value();

            if (!(structureSet.placement() instanceof RandomSpreadStructurePlacement placement)) {
                return null;
            }

            LevelHeightAccessor heightAccessor = LevelHeightAccessor.create(
                    mc.level.getMinY(), mc.level.getHeight()
            );

            cachedRegistryAccess = registries;
            cachedWorldgen = new EndCityWorldgen(
                    seed, registries, biomeSource, generator, randomState,
                    structureHolder, structure, placement, templateManager, heightAccessor
            );
            return cachedWorldgen;
        } catch (Exception exception) {
            scanError = "Worldgen setup failed: " + exception.getClass().getSimpleName()
                    + (exception.getMessage() == null ? "" : " (" + exception.getMessage() + ")");
            cachedWorldgen = null;
            cachedRegistryAccess = null;
            return null;
        }
    }

    private static void addWaypoint(int chunkX, int chunkZ, int blockX, int blockY, int blockZ) {
        long key = ChunkPos.asLong(chunkX, chunkZ);
        if (!KNOWN_START_CHUNKS.add(key)) return;
        CACHED_WAYPOINTS.add(new CityWaypoint(chunkX, chunkZ, blockX, blockY, blockZ));
    }

    private static void resetScan() {
        scanInitialized = false;
        scanComplete = false;
        scanError = "";
        scanTotalRegions = 0;
        scanRing = 0;
        scanRingIndex = 0;
        scannedRegions = 0;
        CACHED_WAYPOINTS.clear();
        KNOWN_START_CHUNKS.clear();
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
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
