package com.iafenvoy.mxt.sect.world.structure.county;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmBiomeSource;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.structure.SectStructureSpacing;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSiting;
import com.iafenvoy.mxt.sect.world.structure.sect.SectForecast;
import com.iafenvoy.mxt.sect.world.structure.sect.SectJigsawStructure;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.BuiltinStructureSets;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Optional;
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
    private static final List<ChunkPos> OFFSETS = List.of(new ChunkPos(0, 0), new ChunkPos(-2, 0), new ChunkPos(2, 0),
            new ChunkPos(0, -2), new ChunkPos(0, 2), new ChunkPos(-2, -2), new ChunkPos(2, -2),
            new ChunkPos(-2, 2), new ChunkPos(2, 2));

    private record Grid(RandomSpreadStructurePlacement placement, List<Structure> structures, boolean sect) {
    }

    private record Key(Structure county, ChunkPos root) {
    }

    private final ChunkGeneratorStructureState state;
    private final CultivationRealmBiomeSource biomes;
    private final CultivationRealmPlan geography;
    private final Predicate<BoundingBox> clearOfDistricts;
    private final List<Grid> grids;
    private final Cache<Key, Optional<BlockPos>> sites = CacheBuilder.newBuilder().maximumSize(4096).build();

    public CountySiting(RegistryAccess registries, ChunkGeneratorStructureState state, CultivationRealmBiomeSource biomes) {
        this(registries, state, biomes, CultivationRealmTerrain.plan(state.randomState().sampler()));
    }

    CountySiting(RegistryAccess registries, ChunkGeneratorStructureState state, CultivationRealmBiomeSource biomes,
                 CultivationRealmPlan geography) {
        this.state = state;
        this.biomes = biomes;
        this.geography = geography;
        this.clearOfDistricts = SectForecast.districtClearance(registries, state, biomes, geography);
        this.grids = state.possibleStructureSets().stream()
                .filter(set -> set.value().placement() instanceof RandomSpreadStructurePlacement)
                .map(CountySiting::grid).filter(grid -> !grid.structures().isEmpty()).toList();
    }

    private static Grid grid(Holder<StructureSet> set) {
        boolean vanilla = set.is(BuiltinStructureSets.VILLAGES) || set.is(BuiltinStructureSets.PILLAGER_OUTPOSTS);
        return new Grid((RandomSpreadStructurePlacement) set.value().placement(), set.value().structures().stream()
                .map(entry -> entry.structure().value()).filter(structure -> vanilla || structure instanceof SectJigsawStructure)
                .toList(), !vanilla);
    }

    public Optional<BlockPos> at(Structure county, ChunkPos root) {
        return this.sites.asMap().computeIfAbsent(new Key(county, root), ignored -> this.select(county, root));
    }

    private Optional<BlockPos> select(Structure county, ChunkPos root) {
        CultivationRealmPlan.Site continent = this.geography.siteAt(root.getMiddleBlockX(), root.getMiddleBlockZ());
        if (continent == null) return Optional.empty();
        for (ChunkPos offset : OFFSETS) {
            int x = root.getMinBlockX() + offset.x() * 16, z = root.getMinBlockZ() + offset.z() * 16;
            if (Math.abs(x) >= Level.MAX_LEVEL_SIZE - RADIUS || Math.abs(z) >= Level.MAX_LEVEL_SIZE - RADIUS) continue;
            CultivationRealmPlan.Column center = this.geography.sample(x, z);
            if (!continent.equals(center.continent()) || !dry(center)
                    || !county.biomes().contains(this.biomes.biomeForZone(center.zone()))) continue;
            BlockPos platform = this.platform(x, z, center.floor());
            if (platform != null && this.clear(platform))
                return CultivationSiting.permitsNaturalStructure(this.state.getLevelSeed(), root, center.theme())
                        ? Optional.of(platform) : Optional.empty();
        }
        return Optional.empty();
    }

    private @Nullable BlockPos platform(int x, int z, double center) {
        int low = Math.max(CultivationRealmPlan.SEA + 1, (int) Math.floor(center) - MAX_CUT);
        int high = (int) Math.floor(center) + MAX_FILL;
        int shallow = 0;
        int stride = WALL_RADIUS / 2;
        for (int dx = -WALL_RADIUS; dx <= WALL_RADIUS; dx += stride) {
            for (int dz = -WALL_RADIUS; dz <= WALL_RADIUS; dz += stride) {
                if (dx == 0 && dz == 0) continue;
                CultivationRealmPlan.Column column = this.geography.sample(x + dx, z + dz);
                int floor = (int) Math.floor(column.floor());
                if (!dry(column)) {
                    if (!column.inlandLake() || floor < CultivationRealmPlan.INLAND_LAKE_LEVEL - 3 || ++shallow > 2)
                        return null;
                    low = Math.max(low, CultivationRealmPlan.INLAND_LAKE_LEVEL + 1);
                }
                low = Math.max(low, floor - MAX_CUT);
                high = Math.min(high, floor + MAX_FILL);
                if (low > high) return null;
            }
        }
        // Either pair of gates may face the road, depending on the selected template rotation.
        int y = Math.clamp((int) Math.ceil(center), low, high);
        for (int side : new int[]{-RADIUS, RADIUS}) {
            if (!landing(this.geography.sample(x + side, z), y) || !landing(this.geography.sample(x, z + side), y))
                return null;
        }
        return new BlockPos(x, y, z);
    }

    private static boolean landing(CultivationRealmPlan.Column column, int deck) {
        return dry(column) && Math.abs(column.floor() - deck) <= CityStructure.OUTER_APPROACH_LENGTH + 8;
    }

    static boolean dry(CultivationRealmPlan.Column column) {
        return column.floor() >= CultivationRealmPlan.SEA
                && (!column.inlandLake() || column.floor() >= CultivationRealmPlan.INLAND_LAKE_LEVEL);
    }

    private boolean clear(BlockPos center) {
        BoundingBox city = BoundingBox.fromCorners(center, center).inflatedBy(RADIUS, 0, RADIUS);
        BoundingBox reserved = city.inflatedBy(SectStructureSpacing.COUNTY_SECT_BUFFER, 0, SectStructureSpacing.COUNTY_SECT_BUFFER);
        long seed = this.state.getLevelSeed();
        for (Grid grid : this.grids) {
            BoundingBox search = (grid.sect() ? reserved : city).inflatedBy(REFERENCE_RADIUS, 0, REFERENCE_RADIUS);
            RandomSpreadStructurePlacement placement = grid.placement();
            int cell = placement.spacing() * 16;
            for (int x = Math.floorDiv(search.minX(), cell); x <= Math.floorDiv(search.maxX(), cell); x++) {
                for (int z = Math.floorDiv(search.minZ(), cell); z <= Math.floorDiv(search.maxZ(), cell); z++) {
                    ChunkPos root = placement.getPotentialStructureChunk(seed, x * placement.spacing(), z * placement.spacing());
                    if (!search.intersects(root.getMinBlockX(), root.getMinBlockZ(), root.getMaxBlockX(), root.getMaxBlockZ())
                            || !placement.isStructureChunk(this.state, root.x(), root.z())) continue;
                    // A local sect or a complete small-sect fallback is confined to the root's reference area.
                    if (grid.sect() ? grid.structures().stream().anyMatch(structure ->
                            ((SectJigsawStructure) structure).siting().allows(seed, root, this.geography))
                            : CultivationSiting.permitsNaturalStructure(seed, root, this.geography))
                        return false;
                }
            }
        }
        return this.clearOfDistricts.test(reserved);
    }
}
