package com.iafenvoy.mxt.sect.world.structure.county;

import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmBiomeSource;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.WorldgenPriority;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.structure.PlanningCache;
import com.iafenvoy.mxt.sect.world.structure.SectStructureSpacing;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSiting;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSpreadPlacement;
import com.iafenvoy.mxt.sect.world.structure.placement.SectClusters;
import com.iafenvoy.mxt.sect.world.structure.sect.SectForecast;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.BuiltinStructureSets;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.function.Predicate;

/**
 * Terrain samples and placement reservations shared by natural starts and the atlas.
 */
public final class CountySiting {
    static final int MAX_CUT = 24, MAX_FILL = 20;
    // The 113-block wall, the template approach and the graded approach.
    private static final int WALL_RADIUS = 56;
    private static final int RADIUS = WALL_RADIUS + CityStructure.TEMPLATE_APPROACH_LENGTH + CityStructure.OUTER_APPROACH_LENGTH;
    private static final int REFERENCE_RADIUS = 8 * 16;
    private static final int MAX_CELLS_PER_AXIS = 400;
    private static final List<ChunkPos> OFFSETS = List.of(
            new ChunkPos(0, 0), new ChunkPos(-2, 0), new ChunkPos(2, 0),
            new ChunkPos(0, -2), new ChunkPos(0, 2), new ChunkPos(-2, -2),
            new ChunkPos(2, -2), new ChunkPos(-2, 2), new ChunkPos(2, 2));

    private final ChunkGeneratorStructureState state;
    private final CultivationRealmBiomeSource biomes;
    private final CultivationRealmPlan geography;
    private final Predicate<BoundingBox> clearOfDistricts;
    private final SectForecast sects;
    private final List<RandomSpreadStructurePlacement> vanilla;
    private final PlanningCache<Key, Optional<BlockPos>> sites = new PlanningCache<>(4096);
    private final PlanningCache<SurveyKey, CountyBelts> surveys = new PlanningCache<>(12);

    public CountySiting(ChunkGeneratorStructureState state, CultivationRealmBiomeSource biomes, SectForecast sects) {
        this(state, biomes, sects, CultivationRealmTerrain.plan(state.randomState().sampler()));
    }

    CountySiting(ChunkGeneratorStructureState state, CultivationRealmBiomeSource biomes, SectForecast sects, CultivationRealmPlan geography) {
        this.state = state;
        this.biomes = biomes;
        this.geography = geography;
        this.clearOfDistricts = SectForecast.districtClearance(state, biomes, geography);
        this.sects = sects;
        this.vanilla = state.possibleStructureSets().stream()
                .filter(set -> set.is(BuiltinStructureSets.VILLAGES) || set.is(BuiltinStructureSets.PILLAGER_OUTPOSTS))
                .map(Holder::value).map(StructureSet::placement).filter(RandomSpreadStructurePlacement.class::isInstance)
                .map(RandomSpreadStructurePlacement.class::cast).toList();
    }

    CultivationRealmPlan geography() {
        return this.geography;
    }

    SectClusters clusters(CultivationRealmPlan.Site site) {
        return this.sects.clusters(this.geography, site);
    }

    private Optional<BlockPos> at(Structure county, ChunkPos root) {
        return this.sites.computeIfAbsent(new Key(county, root), ignored -> this.select(county, root));
    }

    // Survey the raw grid, never the public placement query which itself consults this survey.
    private static boolean isCandidate(StructurePlacement placement, ChunkGeneratorStructureState state, ChunkPos root) {
        return placement instanceof CultivationSpreadPlacement spread
                ? spread.isCandidate(state, root.x(), root.z())
                : placement.isStructureChunk(state, root.x(), root.z());
    }

    public Optional<BlockPos> plannedAt(Holder<Structure> county, ChunkPos root) {
        for (StructurePlacement placement : this.state.getPlacementsForStructure(county)) {
            if (!isCandidate(placement, this.state, root)) continue;
            if (!(placement instanceof RandomSpreadStructurePlacement spread)) return this.at(county.value(), root);
            CultivationRealmPlan.Site site = this.geography.siteAt(root.getMiddleBlockX(), root.getMiddleBlockZ());
            if (site == null) return Optional.empty();
            SurveyKey key = new SurveyKey(county.value(), spread, site);
            CountyBelts planned = this.surveys.getIfPresent(key);
            // Avoid scanning a whole continent when the first root checked cannot host a county.
            if (planned == null && this.at(county.value(), root).isPresent()) planned = this.survey(key);
            BlockPos position = planned == null ? null : planned.counties().get(root.pack());
            if (position != null) return Optional.of(position);
        }
        return Optional.empty();
    }

    public Map<Long, BlockPos> survey(Holder<Structure> county, CultivationRealmPlan.Site site) {
        Map<Long, BlockPos> result = new HashMap<>();
        for (StructurePlacement placement : this.state.getPlacementsForStructure(county))
            if (placement instanceof RandomSpreadStructurePlacement spread)
                result.putAll(this.survey(new SurveyKey(county.value(), spread, site)).counties());
        return Map.copyOf(result);
    }

    List<Map.Entry<Long, BlockPos>> nearby(Holder<Structure> county, CultivationRealmPlan.Site site, BlockPos center, int distance) {
        return this.state.getPlacementsForStructure(county).stream()
                .filter(RandomSpreadStructurePlacement.class::isInstance).map(RandomSpreadStructurePlacement.class::cast)
                .flatMap(placement -> this.survey(new SurveyKey(county.value(), placement, site)).nearby(center, distance).stream())
                .distinct().toList();
    }

    private CountyBelts survey(SurveyKey plan) {
        return this.surveys.computeIfAbsent(plan, key -> {
            CultivationRealmPlan.Site site = key.site();
            RandomSpreadStructurePlacement placement = key.placement();
            SectClusters clusters = this.clusters(site);
            int target = Integer.MAX_VALUE;
            if (placement instanceof CultivationSpreadPlacement spread) {
                target = (int) Math.round(clusters.roots().size() * spread.countyToSectRatio());
                if (target == 0) return CountyBelts.EMPTY;
            }
            int centerX = (int) site.centerX() >> 4, centerZ = (int) site.centerZ() >> 4;
            int radius = Math.ceilDiv(site.reach(), 16), spacing = placement.spacing();
            int cellStride = Math.max(1, Math.ceilDiv(2 * radius, spacing * MAX_CELLS_PER_AXIS));
            int minX = Math.floorDiv(centerX - radius, spacing), minZ = Math.floorDiv(centerZ - radius, spacing);
            int maxX = Math.floorDiv(centerX + radius, spacing), maxZ = Math.floorDiv(centerZ + radius, spacing);
            Map<Long, BlockPos> found = new HashMap<>();
            long seed = this.state.getLevelSeed();
            for (int z = minZ; z <= maxZ; z += cellStride) {
                if (Thread.currentThread().isInterrupted()) throw new CancellationException();
                WorldgenPriority.checkpoint();
                for (int x = minX; x <= maxX; x += cellStride) {
                    int gridX = x, gridZ = z;
                    if (cellStride > 1) {
                        long order = HashCommon.murmurHash3(seed ^ ChunkPos.pack(x, z));
                        gridX += Math.floorMod((int) order, Math.min(cellStride, maxX - x + 1));
                        gridZ += Math.floorMod((int) (order >>> 32), Math.min(cellStride, maxZ - z + 1));
                    }
                    ChunkPos root = placement.getPotentialStructureChunk(seed, gridX * spacing, gridZ * spacing);
                    if (!isCandidate(placement, this.state, root) || !site.equals(this.geography.siteAt(root.getMiddleBlockX(), root.getMiddleBlockZ())))
                        continue;
                    this.at(key.county(), root).ifPresent(position -> found.put(root.pack(), position));
                }
            }
            return CountyBelts.select(found, clusters, target, this.geography, seed);
        });
    }

    private Optional<BlockPos> select(Structure county, ChunkPos root) {
        CultivationRealmPlan.Site continent = this.geography.siteAt(root.getMiddleBlockX(), root.getMiddleBlockZ());
        if (continent == null || this.geography.mainlandAt(root.getMiddleBlockX(), root.getMiddleBlockZ()) == null)
            return Optional.empty();
        SectClusters clusters = this.clusters(continent);
        for (ChunkPos offset : OFFSETS) {
            int x = root.getMinBlockX() + offset.x() * 16, z = root.getMinBlockZ() + offset.z() * 16;
            if (Math.abs(x) >= Level.MAX_LEVEL_SIZE - RADIUS || Math.abs(z) >= Level.MAX_LEVEL_SIZE - RADIUS) continue;
            if (clusters.belt(new BlockPos(x, 0, z), CountyBelts.BOUNDARY_CLEARANCE) == null) continue;
            CultivationRealmPlan.Column center = this.geography.sample(x, z);
            if (!continent.equals(center.continent()) || !dry(center) || !county.biomes().contains(this.biomes.biomeForZone(center.zone())))
                continue;
            BlockPos platform = this.platform(x, z, center);
            if (platform != null && this.clear(platform))
                return CultivationSiting.permitsNaturalStructure(this.state.getLevelSeed(), root, center.theme()) ? Optional.of(platform) : Optional.empty();
        }
        return Optional.empty();
    }

    private @Nullable BlockPos platform(int x, int z, CultivationRealmPlan.Column site) {
        double center = site.floor();
        double mountain = CultivationSiting.mountainWeight(site);
        int maxFootprintRelief = MAX_CUT + MAX_FILL - (int) Math.round(20 * mountain);
        int lowest = (int) Math.floor(center), highest = lowest;
        int low = Math.max(CultivationRealmPlan.SEA + 1, (int) Math.floor(center) - MAX_CUT);
        int high = (int) Math.floor(center) + MAX_FILL;
        int shallow = 0;
        int stride = WALL_RADIUS / 2;
        for (int dx = -WALL_RADIUS; dx <= WALL_RADIUS; dx += stride) {
            for (int dz = -WALL_RADIUS; dz <= WALL_RADIUS; dz += stride) {
                if (dx == 0 && dz == 0) continue;
                CultivationRealmPlan.Column column = this.geography.sample(x + dx, z + dz);
                int floor = (int) Math.floor(column.floor());
                lowest = Math.min(lowest, floor);
                highest = Math.max(highest, floor);
                if (highest - lowest > maxFootprintRelief) return null;
                if (!dry(column)) {
                    if (!column.inlandLake() || floor < column.lakeLevel() - 3 || ++shallow > 2)
                        return null;
                    low = Math.max(low, column.lakeLevel() + 1);
                }
                low = Math.max(low, floor - MAX_CUT);
                high = Math.min(high, floor + MAX_FILL);
                if (low > high) return null;
            }
        }
        // Either pair of gates may face the road, depending on the selected template rotation.
        int y = Math.clamp((int) Math.ceil(center), low, high);
        for (int side : new int[]{-RADIUS, RADIUS})
            if (!landing(this.geography.sample(x + side, z), y) || !landing(this.geography.sample(x, z + side), y))
                return null;
        return new BlockPos(x, y, z);
    }

    private static boolean landing(CultivationRealmPlan.Column column, int deck) {
        return dry(column) && Math.abs(column.floor() - deck) <= CityStructure.OUTER_APPROACH_LENGTH + 8;
    }

    static boolean dry(CultivationRealmPlan.Column column) {
        return column.waterLevel() == 0;
    }

    private boolean clear(BlockPos center) {
        BoundingBox city = BoundingBox.fromCorners(center, center).inflatedBy(RADIUS, 0, RADIUS);
        BoundingBox reserved = city.inflatedBy(SectStructureSpacing.COUNTY_SECT_BUFFER, 0, SectStructureSpacing.COUNTY_SECT_BUFFER);
        long seed = this.state.getLevelSeed();
        BoundingBox search = city.inflatedBy(REFERENCE_RADIUS, 0, REFERENCE_RADIUS);
        for (RandomSpreadStructurePlacement placement : this.vanilla) {
            int cell = placement.spacing() * 16;
            for (int x = Math.floorDiv(search.minX(), cell); x <= Math.floorDiv(search.maxX(), cell); x++) {
                for (int z = Math.floorDiv(search.minZ(), cell); z <= Math.floorDiv(search.maxZ(), cell); z++) {
                    ChunkPos root = placement.getPotentialStructureChunk(seed, x * placement.spacing(), z * placement.spacing());
                    if (!search.intersects(root.getMinBlockX(), root.getMinBlockZ(), root.getMaxBlockX(), root.getMaxBlockZ()) || !placement.isStructureChunk(this.state, root.x(), root.z()))
                        continue;
                    if (CultivationSiting.permitsNaturalStructure(seed, root, this.geography)) return false;
                }
            }
        }
        return this.clearOfDistricts.test(reserved);
    }

    private record Key(Structure county, ChunkPos root) {
    }

    private record SurveyKey(Structure county, RandomSpreadStructurePlacement placement,
                             CultivationRealmPlan.Site site) {
    }
}
