package com.elytrafinder.finder;

import com.elytrafinder.config.ElytraConfig;
import com.elytrafinder.license.LicenseManager;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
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
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.TheEndBiomeSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.TemplateStructurePiece;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.LevelResource;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;

import java.util.ArrayList;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.io.InputStream;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class EndCityFinder {
    public record CityWaypoint(int chunkX, int chunkZ, int blockX, int blockY, int blockZ) {}

    private static final int MAX_SEARCH_BLOCKS = 100_000;
    private static final int MAX_CANDIDATES_PER_TICK = 64;
    private static final long TICK_BUDGET_NANOS = 2_500_000L;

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
    private static boolean templatesExtracted;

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
    private static int lastLoadedScanChunkX = Integer.MIN_VALUE;
    private static int lastLoadedScanChunkZ = Integer.MIN_VALUE;
    private static int lastLoadedScanRenderDistance = -1;
    private static int lastLoadedScanRadius = -1;
    private static boolean lastLoadedScanShipsOnly;
    private static CityWaypoint cachedNearest;
    private static int cachedNearestBlockX = Integer.MIN_VALUE;
    private static int cachedNearestBlockZ = Integer.MIN_VALUE;
    private static boolean nearestDirty = true;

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
        if (!LicenseManager.isLicensed()) return LicenseManager.getStatus();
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

        if (!LicenseManager.isLicensed()) {
            CACHED_WAYPOINTS.clear();
            resetScan();
            return;
        }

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
        if (structure != null && ++loadedChunkScanTicker >= 20) {
            int chunkX = mc.player.chunkPosition().x;
            int chunkZ = mc.player.chunkPosition().z;
            int renderDistance = mc.options.renderDistance().get();
            if (chunkX != lastLoadedScanChunkX || chunkZ != lastLoadedScanChunkZ
                    || renderDistance != lastLoadedScanRenderDistance
                    || cfg.searchRadiusBlocks != lastLoadedScanRadius
                    || cfg.onlyShips != lastLoadedScanShipsOnly
                    || loadedChunkScanTicker >= 100) {
                addLoadedCityStarts(mc, structure, cfg.searchRadiusBlocks);
                lastLoadedScanChunkX = chunkX;
                lastLoadedScanChunkZ = chunkZ;
                lastLoadedScanRenderDistance = renderDistance;
                lastLoadedScanRadius = cfg.searchRadiusBlocks;
                lastLoadedScanShipsOnly = cfg.onlyShips;
                loadedChunkScanTicker = 0;
            }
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
        int chunkRadiusSquared = chunkRadius * chunkRadius;
        for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
            for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
                if (dx * dx + dz * dz > chunkRadiusSquared) continue;
                LevelChunk chunk = mc.level.getChunkSource().getChunkNow(centerChunkX + dx, centerChunkZ + dz);
                if (chunk == null) continue;

                // A structure start is stored in its origin chunk. Neighboring chunks
                // store references to that origin, so inspect both to detect a city even
                // when the player is standing far from the origin chunk.
                addLoadedStart(mc, chunk.getStartForStructure(structure), playerPos, radiusSquared, ElytraConfig.get().onlyShips);

                for (long reference : chunk.getReferencesForStructure(structure)) {
                    int startChunkX = ChunkPos.getX(reference);
                    int startChunkZ = ChunkPos.getZ(reference);
                    LevelChunk startChunk = mc.level.getChunkSource().getChunkNow(startChunkX, startChunkZ);
                    if (startChunk == null) continue;

                    addLoadedStart(
                            mc, startChunk.getStartForStructure(structure), playerPos, radiusSquared,
                            ElytraConfig.get().onlyShips
                    );
                }
            }
        }
    }

    private static void addLoadedStart(
            Minecraft mc, StructureStart start, BlockPos playerPos, long radiusSquared, boolean shipsOnly
    ) {
        if (start == null || !start.isValid()) return;
        if (shipsOnly && !hasElytraMarker(start)) return;

        BoundingBox box = start.getBoundingBox();
        BlockPos center = box.getCenter();
        long xDistance = (long) center.getX() - playerPos.getX();
        long zDistance = (long) center.getZ() - playerPos.getZ();
        if (xDistance * xDistance + zDistance * zDistance > radiusSquared) return;

        ChunkPos startChunk = start.getChunkPos();
        if (ElytraConfig.get().isChecked(startChunk.x, startChunk.z)) return;
        addWaypoint(startChunk.x, startChunk.z, center.getX(), center.getY(), center.getZ());
    }

    private static void startScan(
            Minecraft mc, long seed, int radiusBlocks, int playerChunkX, int playerChunkZ
    ) {
        CACHED_WAYPOINTS.clear();
        KNOWN_START_CHUNKS.clear();
        nearestDirty = true;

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
            long offset = nextRegionOffset();
            if (offset == Long.MIN_VALUE) {
                scanComplete = true;
                break;
            }
            int offsetX = (int) (offset >> 32);
            int offsetZ = (int) offset;

            processed++;
            scannedRegions++;

            int spacing = cachedWorldgen.placement().spacing();
            int regionX = Math.floorDiv(scanCenterChunkX, spacing) + offsetX;
            int regionZ = Math.floorDiv(scanCenterChunkZ, spacing) + offsetZ;

            // Vanilla's getPotentialStructureChunk() takes source CHUNK
            // coordinates and internally floor-divides by spacing. Multiply
            // each region coordinate by spacing so every ring offset checks
            // a distinct placement region.
            ChunkPos candidate = cachedWorldgen.placement()
                    .getPotentialStructureChunk(scanSeed, regionX * spacing, regionZ * spacing);

            int candidateBlockX = candidate.getMiddleBlockX();
            int candidateBlockZ = candidate.getMiddleBlockZ();
            long dx = (long) candidateBlockX - scanCenterBlockX;
            long dz = (long) candidateBlockZ - scanCenterBlockZ;
            if (dx * dx + dz * dz > radiusSquared) continue;
            if (cfg.isChecked(candidate.x, candidate.z)) continue;

            try {
                BlockPos startPos = findValidCityStart(cachedWorldgen, candidate);
                if (startPos == null) continue;

                if (cfg.onlyShips && !hasGeneratedElytraShip(cachedWorldgen, candidate)) {
                    continue;
                }

                addWaypoint(candidate.x, candidate.z,
                        startPos.getX(), startPos.getY(), startPos.getZ());
            } catch (RuntimeException exception) {
                String detail = exception.getMessage() == null ? "" : " (" + exception.getMessage() + ")";
                StackTraceElement[] trace = exception.getStackTrace();
                String origin = trace.length == 0 ? "" :
                        " at " + trace[0].getClassName() + "." + trace[0].getMethodName();
                scanError = "Candidate check failed: " + exception.getClass().getSimpleName()
                        + detail + origin;
            }
        }
    }

    /**
     * Walks square rings around the player's current region, so nearby candidates
     * are evaluated first. The work is time-sliced across client ticks.
     */
    private static long nextRegionOffset() {
        while (scanRing <= scanRegionRadius) {
            if (scanRing == 0) {
                scanRing++;
                return 0L;
            }

            int perimeter = scanRing * 8;
            if (scanRingIndex < perimeter) {
                int r = scanRing;
                int k = scanRingIndex++;
                if (k < 2 * r) return packOffset(-r + k, -r);
                k -= 2 * r;
                if (k < 2 * r) return packOffset(r, -r + k);
                k -= 2 * r;
                if (k < 2 * r) return packOffset(r - k, r);
                k -= 2 * r;
                return packOffset(-r, r - k);
            }

            scanRing++;
            scanRingIndex = 0;
        }

        return Long.MIN_VALUE;
    }

    private static long packOffset(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    /**
     * Generate the real End City piece layout and require the "Elytra" data
     * marker used by vanilla's EndCityPieces.EndCityPiece.handleDataMarker().
     * That marker exists in the ship template containing the Elytra item frame.
     */
    private static boolean hasGeneratedElytraShip(EndCityWorldgen worldgen, ChunkPos chunkPos) {
        StructureStart start = worldgen.structure().generate(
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
                biome -> biome.unwrapKey()
                        .map(key -> key.equals(Biomes.END_HIGHLANDS)
                                || key.equals(Biomes.END_MIDLANDS))
                        .orElse(false)
        );
        return start != null && start.isValid() && hasElytraMarker(start);
    }

    private static boolean hasElytraMarker(StructureStart start) {
        for (StructurePiece piece : start.getPieces()) {
            if (!(piece instanceof TemplateStructurePiece templatePiece)) continue;

            var markers = templatePiece.template().filterBlocks(
                    templatePiece.templatePosition(),
                    templatePiece.placeSettings(),
                    Blocks.STRUCTURE_BLOCK
            );
            for (var marker : markers) {
                if (marker.nbt() == null) continue;
                String metadata = marker.nbt().getStringOr("metadata", "");
                if (metadata.startsWith("Elytra")) return true;
            }
        }
        return false;
    }

    /**
     * Reproduces Minecraft 1.21.11 EndCityStructure.findGenerationPoint()
     * and Structure.findValidGenerationPoint() directly. This avoids client
     * registry tag binding and structure-template dependencies.
     */
    private static BlockPos findValidCityStart(EndCityWorldgen worldgen, ChunkPos chunkPos) {
        // Same random initialization as Structure.GenerationContext.makeRandom().
        WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(0L));
        random.setLargeFeatureSeed(worldgen.seed(), chunkPos.x, chunkPos.z);
        Rotation rotation = Rotation.getRandom(random);

        // Exact orientation offsets from Structure.getLowestYIn5by5BoxOffset7Blocks().
        int offsetX = 5;
        int offsetZ = 5;
        if (rotation == Rotation.CLOCKWISE_90) {
            offsetX = -5;
        } else if (rotation == Rotation.CLOCKWISE_180) {
            offsetX = -5;
            offsetZ = -5;
        } else if (rotation == Rotation.COUNTERCLOCKWISE_90) {
            offsetZ = -5;
        }

        int blockX = chunkPos.getBlockX(7);
        int blockZ = chunkPos.getBlockZ(7);

        // Same four-corner WORLD_SURFACE_WG minimum used by Structure.getLowestY().
        int h1 = worldgen.generator().getFirstOccupiedHeight(
                blockX, blockZ, Heightmap.Types.WORLD_SURFACE_WG,
                worldgen.heightAccessor(), worldgen.randomState());
        int h2 = worldgen.generator().getFirstOccupiedHeight(
                blockX, blockZ + offsetZ, Heightmap.Types.WORLD_SURFACE_WG,
                worldgen.heightAccessor(), worldgen.randomState());
        int h3 = worldgen.generator().getFirstOccupiedHeight(
                blockX + offsetX, blockZ, Heightmap.Types.WORLD_SURFACE_WG,
                worldgen.heightAccessor(), worldgen.randomState());
        int h4 = worldgen.generator().getFirstOccupiedHeight(
                blockX + offsetX, blockZ + offsetZ, Heightmap.Types.WORLD_SURFACE_WG,
                worldgen.heightAccessor(), worldgen.randomState());
        int lowestY = Math.min(Math.min(h1, h2), Math.min(h3, h4));

        // EndCityStructure.findGenerationPoint() rejects start positions below Y=60.
        if (lowestY < 60) return null;

        BlockPos startPos = new BlockPos(blockX, lowestY, blockZ);
        Holder<Biome> biome = worldgen.biomeSource().getNoiseBiome(
                QuartPos.fromBlock(startPos.getX()),
                QuartPos.fromBlock(startPos.getY()),
                QuartPos.fromBlock(startPos.getZ()),
                worldgen.randomState().sampler());

        // The vanilla has_structure/end_city biome tag is exactly these two keys.
        boolean validBiome = biome.unwrapKey()
                .map(key -> key.equals(Biomes.END_HIGHLANDS)
                        || key.equals(Biomes.END_MIDLANDS))
                .orElse(false);
        return validBiome ? startPos : null;
    }

    private static void ensureBundledEndCityTemplates() throws Exception {
        if (templatesExtracted) return;

        Path generatedDir = templateStorageAccess.getLevelPath(LevelResource.GENERATED_DIR)
                .resolve("minecraft")
                .resolve("structures")
                .resolve("end_city");
        Files.createDirectories(generatedDir);

        // These are the unmodified 1.21.11 vanilla End City structure templates.
        // Install them in StructureTemplateManager's generated-template directory
        // because the multiplayer client does not receive server data-pack files.
        for (int part = 1; part <= 3; part++) {
            String resource = "/elytrafinder/end_city_templates_" + part + ".txt";
            try (InputStream input = EndCityFinder.class.getResourceAsStream(resource)) {
                if (input == null) {
                    throw new java.io.IOException("Missing bundled template data: " + resource);
                }
                String content = new String(input.readAllBytes(), StandardCharsets.US_ASCII);
                for (String line : content.split("\\R")) {
                    if (line.isBlank()) continue;
                    int separator = line.indexOf('|');
                    if (separator <= 0 || separator == line.length() - 1) {
                        throw new java.io.IOException("Invalid bundled template entry in " + resource);
                    }
                    String fileName = line.substring(0, separator);
                    byte[] nbt = Base64.getDecoder().decode(line.substring(separator + 1));
                    Files.write(generatedDir.resolve(fileName), nbt);
                }
            }
        }
        templatesExtracted = true;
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

            // Use the active world's biome registry for the End biome holders.
            // In particular, it carries the biome tag bindings used by the
            // End City's HAS_END_CITY biome predicate. VanillaRegistries' data
            // bootstrap supplies raw holders without the loaded world tag bindings.
            TheEndBiomeSource biomeSource = TheEndBiomeSource.create(
                    registries.lookupOrThrow(Registries.BIOME)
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

            StructureSet structureSet = vanillaWorldgen
                    .lookupOrThrow(Registries.STRUCTURE_SET)
                    .getOrThrow(END_CITIES_SET_KEY)
                    .value();

            if (!(structureSet.placement() instanceof RandomSpreadStructurePlacement placement)) {
                return null;
            }

            // Structure.generate() needs vanilla End City NBT templates only
            // when "Ships only" is enabled. Keep the storage access alive because
            // StructureTemplateManager retains its generated-structure directory.
            if (templateStorageAccess == null) {
                Path cacheDirectory = FabricLoader.getInstance().getConfigDir()
                        .resolve("elytrafinder-template-cache");
                Files.createDirectories(cacheDirectory);
                templateStorageAccess = LevelStorageSource.createDefault(cacheDirectory)
                        .createAccess("templates");
            }
            ensureBundledEndCityTemplates();
            StructureTemplateManager templateManager = new StructureTemplateManager(
                    mc.getResourceManager(),
                    templateStorageAccess,
                    DataFixers.getDataFixer(),
                    registries.lookupOrThrow(Registries.BLOCK)
            );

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

    /**
     * Hide a checked city immediately without restarting or rewinding the scan.
     * Keep its chunk key in KNOWN_START_CHUNKS so loaded-chunk discovery cannot
     * put the same waypoint straight back into the HUD.
     */
    public static void removeWaypoint(int chunkX, int chunkZ) {
        long key = ChunkPos.asLong(chunkX, chunkZ);
        CACHED_WAYPOINTS.removeIf(wp -> wp.chunkX() == chunkX && wp.chunkZ() == chunkZ);
        KNOWN_START_CHUNKS.add(key);
        nearestDirty = true;
    }

    private static void addWaypoint(int chunkX, int chunkZ, int blockX, int blockY, int blockZ) {
        long key = ChunkPos.asLong(chunkX, chunkZ);
        if (!KNOWN_START_CHUNKS.add(key)) return;
        CACHED_WAYPOINTS.add(new CityWaypoint(chunkX, chunkZ, blockX, blockY, blockZ));
        nearestDirty = true;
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
        nearestDirty = true;
        lastLoadedScanChunkX = Integer.MIN_VALUE;
        lastLoadedScanChunkZ = Integer.MIN_VALUE;
        loadedChunkScanTicker = 0;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    public static CityWaypoint getNearest(Minecraft mc) {
        if (mc.player == null || CACHED_WAYPOINTS.isEmpty()) return null;
        // Rendering calls this from both the world and HUD passes. Recompute at
        // most once per player block rather than once per tiny position change.
        int playerBlockX = mc.player.blockPosition().getX();
        int playerBlockZ = mc.player.blockPosition().getZ();
        if (!nearestDirty && cachedNearest != null
                && playerBlockX == cachedNearestBlockX
                && playerBlockZ == cachedNearestBlockZ) {
            return cachedNearest;
        }
        double px = mc.player.getX();
        double pz = mc.player.getZ();
        CityWaypoint nearest = null;
        double bestDistanceSquared = Double.MAX_VALUE;
        for (CityWaypoint waypoint : CACHED_WAYPOINTS) {
            double dx = waypoint.blockX() - px;
            double dz = waypoint.blockZ() - pz;
            double distanceSquared = dx * dx + dz * dz;
            if (distanceSquared < bestDistanceSquared) {
                bestDistanceSquared = distanceSquared;
                nearest = waypoint;
            }
        }
        cachedNearest = nearest;
        cachedNearestBlockX = playerBlockX;
        cachedNearestBlockZ = playerBlockZ;
        nearestDirty = false;
        return nearest;
    }
}
