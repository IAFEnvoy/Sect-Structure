package com.iafenvoy.mxt.sect.worldgen;

import com.iafenvoy.mxt.sect.registry.SectWorldgen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import org.jspecify.annotations.NonNull;

import java.util.List;

public final class SectTerraceEdge extends StructurePiece {
    private static final int LEVEL_MARGIN = 2;
    private static final int WIDTH = LEVEL_MARGIN + SectTerraces.MAX_CUT;

    public SectTerraceEdge(BoundingBox terrace, int deck) {
        super(SectWorldgen.TERRACE_EDGE.get(), 0, new BoundingBox(terrace.minX() - WIDTH, deck, terrace.minZ() - WIDTH,
                terrace.maxX() + WIDTH, deck + SectTerrain.RETAINING_DEPTH, terrace.maxZ() + WIDTH));
    }

    public SectTerraceEdge(CompoundTag tag) {
        super(SectWorldgen.TERRACE_EDGE.get(), tag);
    }

    @Override
    protected void addAdditionalSaveData(@NonNull StructurePieceSerializationContext context, @NonNull CompoundTag tag) {
    }

    @Override
    public void postProcess(@NonNull WorldGenLevel level, @NonNull StructureManager manager, @NonNull ChunkGenerator generator,
                            @NonNull RandomSource random, @NonNull BoundingBox chunkBounds, @NonNull ChunkPos chunk, @NonNull BlockPos pivot) {
        int minX = Math.max(this.boundingBox.minX(), chunkBounds.minX());
        int maxX = Math.min(this.boundingBox.maxX(), chunkBounds.maxX());
        int minZ = Math.max(this.boundingBox.minZ(), chunkBounds.minZ());
        int maxZ = Math.min(this.boundingBox.maxZ(), chunkBounds.maxZ());
        Registry<Structure> structures = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        // Adjacent districts can decorate the same chunk in either order. Reserve their templates and roads before trimming.
        List<BoundingBox> occupied = manager.startsForStructure(chunk, structure -> structures.wrapAsHolder(structure).is(SectWorldgen.ALL_STRUCTURES))
                .stream().flatMap(start -> start.getPieces().stream())
                .filter(piece -> !(piece instanceof SectTerraceEdge)).map(StructurePiece::getBoundingBox)
                .filter(box -> box.intersects(minX, minZ, maxX, maxZ)).toList();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = minX; x <= maxX; x++) {
            int offsetX = Math.max(0, Math.max(this.boundingBox.minX() + WIDTH - x, x - (this.boundingBox.maxX() - WIDTH)));
            for (int z = minZ; z <= maxZ; z++) {
                int offsetZ = Math.max(0, Math.max(this.boundingBox.minZ() + WIDTH - z, z - (this.boundingBox.maxZ() - WIDTH)));
                int distance = offsetX + offsetZ;
                if (distance > WIDTH || occupied(occupied, x, z)) {
                    continue;
                }
                int height = this.boundingBox.minY() + Math.max(0, distance - LEVEL_MARGIN);
                trimColumn(level, pos, x, z, height, this.boundingBox.maxY());
            }
        }
    }

    private static boolean occupied(List<BoundingBox> boxes, int x, int z) {
        for (BoundingBox box : boxes) {
            if (box.intersects(x, z, x, z)) {
                return true;
            }
        }
        return false;
    }

    private static void trimColumn(WorldGenLevel level, BlockPos.MutableBlockPos pos, int x, int z, int height, int ceiling) {
        int surface = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        if (surface <= height || surface > ceiling) {
            return;
        }
        boolean grass = false;
        for (int y = surface; y > height; y--) {
            BlockState state = level.getBlockState(pos.set(x, y, z));
            // Vegetation from a neighboring chunk can reach this column before its terrain is graded.
            if (state.hasBlockEntity() || !state.getFluidState().isEmpty() || !(state.isAir()
                    || state.is(BlockTags.OVERWORLD_CARVER_REPLACEABLES) || state.is(BlockTags.REPLACEABLE_BY_TREES))) {
                return;
            }
            grass |= state.is(Blocks.GRASS_BLOCK);
        }
        for (int y = surface; y > height; y--) {
            level.setBlock(pos.set(x, y, z), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        if (grass && level.getBlockState(pos.set(x, height, z)).is(Blocks.DIRT)) {
            level.setBlock(pos, Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
    }
}
