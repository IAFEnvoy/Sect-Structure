package com.iafenvoy.mxt.sect.worldgen;

import com.iafenvoy.mxt.sect.registry.SectWorldgen;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacementType;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.List;

public final class SectPlacement extends RandomSpreadStructurePlacement {
    private static final int SPACING = 80;
    private static final int SALT = 7393711;
    private static final int MAX_DISTRICT_SPACING = 9;
    private static final int MIN_DISTRICT_SPACING = 7;
    static final List<Integer> DISTRICT_SPACINGS = List.of(8, MIN_DISTRICT_SPACING, MAX_DISTRICT_SPACING);
    public static final int MAIN_DISTRICT_COUNT = 4;
    static final List<Integer> BRANCH_LENGTHS = List.of(MIN_DISTRICT_SPACING, 8, MAX_DISTRICT_SPACING);
    private static final int REACH = MAX_DISTRICT_SPACING * (MAIN_DISTRICT_COUNT - 1);
    private static final int MAIN_REACH = SectionPos.sectionToBlockCoord(REACH) + SectTerrain.LOCAL_RADIUS;
    private static final int BRANCH_REACH = SectionPos.sectionToBlockCoord(MAX_DISTRICT_SPACING) + SectTerrain.LOCAL_RADIUS;
    public static final MapCodec<SectPlacement> CODEC = Codec.BOOL.fieldOf("district")
            .xmap(SectPlacement::new, placement -> placement.district);
    private static final SectPlacement PRIMARY = new SectPlacement(false);

    private final boolean district;

    private SectPlacement(boolean district) {
        super(SPACING, 72, RandomSpreadType.LINEAR, SALT);
        this.district = district;
    }

    public boolean isDistrict() {
        return this.district;
    }

    public static List<ChunkPos> districtStarts(ServerLevel level, long seed, ChunkPos root) {
        ServerChunkCache chunks = level.getChunkSource();
        ChunkGenerator generator = chunks.getGenerator();
        Structure.GenerationContext context = new Structure.GenerationContext(level.registryAccess(), generator, generator.getBiomeSource(),
                chunks.randomState(), level.getStructureManager(), seed, root, level, biome -> true);
        return LargeSectStructure.survey(context, root)
                .map(plan -> plan.plazas().stream().skip(1).map(ChunkPos::containing).toList()).orElseGet(List::of);
    }

    @Override
    public @NonNull StructurePlacementType<?> type() {
        return SectWorldgen.PLACEMENT.get();
    }

    @Override
    protected boolean isPlacementChunk(ChunkGeneratorStructureState state, int x, int z) {
        return !candidateRoots(state.getLevelSeed(), new ChunkPos(x, z), this.district).isEmpty();
    }

    static List<ChunkPos> candidateRoots(long seed, ChunkPos position, boolean district) {
        if (!district) {
            return PRIMARY.getPotentialStructureChunk(seed, position.x(), position.z()).equals(position)
                    ? List.of(position) : List.of();
        }
        List<ChunkPos> candidates = new ArrayList<>(1);
        for (int gridX = Math.floorDiv(position.x() - REACH, SPACING); gridX <= Math.floorDiv(position.x() + REACH, SPACING); gridX++) {
            for (int gridZ = Math.floorDiv(position.z() - REACH, SPACING); gridZ <= Math.floorDiv(position.z() + REACH, SPACING); gridZ++) {
                ChunkPos root = PRIMARY.getPotentialStructureChunk(seed, gridX * SPACING, gridZ * SPACING);
                int dx = Math.abs(root.x() - position.x());
                int dz = Math.abs(root.z() - position.z());
                if (canReach(dx, dz)) {
                    candidates.add(root);
                }
            }
        }
        return candidates;
    }

    static List<ChunkPos> rootsNear(long seed, BoundingBox footprint) {
        int minX = Math.floorDiv(SectionPos.blockToSectionCoord(footprint.minX() - MAIN_REACH), SPACING);
        int maxX = Math.floorDiv(SectionPos.blockToSectionCoord(footprint.maxX() + MAIN_REACH), SPACING);
        int minZ = Math.floorDiv(SectionPos.blockToSectionCoord(footprint.minZ() - MAIN_REACH), SPACING);
        int maxZ = Math.floorDiv(SectionPos.blockToSectionCoord(footprint.maxZ() + MAIN_REACH), SPACING);
        List<ChunkPos> roots = new ArrayList<>(1);
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                ChunkPos root = PRIMARY.getPotentialStructureChunk(seed, x * SPACING, z * SPACING);
                int centerX = root.getMiddleBlockX();
                int centerZ = root.getMiddleBlockZ();
                if (footprint.intersects(centerX - MAIN_REACH, centerZ - BRANCH_REACH,
                        centerX + MAIN_REACH, centerZ + BRANCH_REACH)
                        || footprint.intersects(centerX - BRANCH_REACH, centerZ - MAIN_REACH,
                        centerX + BRANCH_REACH, centerZ + MAIN_REACH)) {
                    roots.add(root);
                }
            }
        }
        return roots;
    }

    private static boolean canReach(int dx, int dz) {
        if (dx == 0 || dz == 0) {
            int distance = dx + dz;
            return canReachStage(distance, MAIN_DISTRICT_COUNT - 1);
        }
        return isJunctionDistance(dx) && BRANCH_LENGTHS.contains(dz)
                || isJunctionDistance(dz) && BRANCH_LENGTHS.contains(dx);
    }

    private static boolean isJunctionDistance(int distance) {
        return canReachStage(distance, MAIN_DISTRICT_COUNT - 2);
    }

    private static boolean canReachStage(int distance, int lastStage) {
        for (int stage = 1; stage <= lastStage; stage++) {
            if (distance >= stage * MIN_DISTRICT_SPACING && distance <= stage * MAX_DISTRICT_SPACING) {
                return true;
            }
        }
        return false;
    }
}
