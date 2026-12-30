package com.iafenvoy.mxt.sect.world.structure.placement;

import com.iafenvoy.mxt.sect.registry.SectStructurePlacementTypes;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.RealmStructureState;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacementType;
import org.jspecify.annotations.NonNull;

import java.util.Optional;

public final class CultivationSpreadPlacement extends RandomSpreadStructurePlacement {
    private static final double REFERENCE_COUNTY_TO_SECT_RATIO = 1.75;
    private static final double DEFAULT_COUNTY_TO_SECT_RATIO = 2.5;

    public static final MapCodec<CultivationSpreadPlacement> CODEC = RecordCodecBuilder.<CultivationSpreadPlacement>mapCodec(i ->
            placementCodec(i).and(Grid.CODEC.forGetter(p -> p.grid)).apply(i, CultivationSpreadPlacement::new)
    ).validate(placement -> placement.grid.spacing > placement.grid.separation ? DataResult.success(placement) : DataResult.error(() -> "Cultivation spread spacing must be greater than separation"));

    private final Grid grid;

    private CultivationSpreadPlacement(Vec3i locateOffset, FrequencyReductionMethod reduction, float frequency, int salt, Optional<ExclusionZone> exclusion, Grid grid) {
        super(locateOffset, reduction, frequency, salt, exclusion, scaledSpacing(grid.spacing, grid.separation, grid.ratio), grid.separation, grid.spread);
        this.grid = grid;
    }

    private static int scaledSpacing(int spacing, int separation, double ratio) {
        if (ratio == 0) return spacing;
        return (int) Math.clamp(Math.round(spacing * Math.sqrt(REFERENCE_COUNTY_TO_SECT_RATIO / ratio)), (long) separation + 1, 4096L);
    }

    public double countyToSectRatio() {
        return this.grid.ratio;
    }

    public static boolean isCultivation(ChunkGeneratorStructureState state) {
        return state.randomState().sampler().continentalness() instanceof CultivationRealmTerrain;
    }

    public boolean isCandidate(ChunkGeneratorStructureState state, int x, int z) {
        return super.isStructureChunk(state, x, z);
    }

    @Override
    public boolean isStructureChunk(@NonNull ChunkGeneratorStructureState state, int x, int z) {
        return this.isCandidate(state, x, z) && (!(state instanceof RealmStructureState realm) || realm.plannedCounty(this, x, z));
    }

    @Override
    protected boolean isPlacementChunk(@NonNull ChunkGeneratorStructureState state, int x, int z) {
        return isCultivation(state) && super.isPlacementChunk(state, x, z);
    }

    @Override
    public boolean applyAdditionalChunkRestrictions(int x, int z, long seed) {
        return this.grid.ratio > 0 && this.proposes(x, z, seed) && this.clearOfHigherPriority(x, z, seed);
    }

    private boolean proposes(int x, int z, long seed) {
        if (this.grid.clusterChance < 1) {
            int region = this.spacing() * this.grid.clusterCells;
            long group = ChunkPos.pack(Math.floorDiv(x, region), Math.floorDiv(z, region));
            long hash = this.priority(group, seed ^ 0x44d594a862f67117L);
            if ((hash >>> 11) * 0x1.0p-53 >= this.grid.clusterChance) return false;
        }
        return super.applyAdditionalChunkRestrictions(x, z, seed);
    }

    private boolean clearOfHigherPriority(int x, int z, long seed) {
        int spacing = this.spacing();
        // Matérn II thinning over one jittered proposal per cell. Bounding the radius to the
        // effective cell width keeps each check local, including when a data pack raises the ratio.
        int radius = Math.min(this.grid.poissonDistance, spacing);
        if (radius == 0) return true;
        int centerX = Math.floorDiv(x, spacing), centerZ = Math.floorDiv(z, spacing);
        long point = ChunkPos.pack(x, z);
        long priority = this.priority(point, seed);
        for (int cellZ = Math.floorDiv(z - radius + 1, spacing); cellZ <= Math.floorDiv(z + radius - 1, spacing); cellZ++) {
            for (int cellX = Math.floorDiv(x - radius + 1, spacing); cellX <= Math.floorDiv(x + radius - 1, spacing); cellX++) {
                if (cellX == centerX && cellZ == centerZ) continue;
                ChunkPos neighbor = this.getPotentialStructureChunk(seed, cellX * spacing, cellZ * spacing);
                long dx = (long) neighbor.x() - x, dz = (long) neighbor.z() - z;
                if (dx * dx + dz * dz >= (long) radius * radius) continue;
                long other = neighbor.pack();
                int order = Long.compareUnsigned(this.priority(other, seed), priority);
                if ((order < 0 || order == 0 && other < point)
                        && this.proposes(neighbor.x(), neighbor.z(), seed)) return false;
            }
        }
        return true;
    }

    private long priority(long point, long seed) {
        return HashCommon.murmurHash3(point ^ seed ^ this.salt());
    }

    @Override
    public @NonNull StructurePlacementType<?> type() {
        return SectStructurePlacementTypes.CULTIVATION_SPREAD.get();
    }

    private record Grid(int spacing, int separation, RandomSpreadType spread, double ratio, int poissonDistance,
                        int clusterCells, double clusterChance) {
        private static final MapCodec<Grid> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.intRange(1, 4096).fieldOf("spacing").forGetter(Grid::spacing),
                Codec.intRange(0, 4095).fieldOf("separation").forGetter(Grid::separation),
                RandomSpreadType.CODEC.optionalFieldOf("spread_type", RandomSpreadType.LINEAR).forGetter(Grid::spread),
                Codec.doubleRange(0, 16).optionalFieldOf("county_to_sect_ratio", DEFAULT_COUNTY_TO_SECT_RATIO).forGetter(Grid::ratio),
                Codec.intRange(0, 4096).optionalFieldOf("poisson_min_distance", 0).forGetter(Grid::poissonDistance),
                Codec.intRange(1, 8).optionalFieldOf("cluster_cells", 1).forGetter(Grid::clusterCells),
                Codec.doubleRange(0, 1).optionalFieldOf("cluster_chance", 1.0).forGetter(Grid::clusterChance)
        ).apply(i, Grid::new));
    }
}
