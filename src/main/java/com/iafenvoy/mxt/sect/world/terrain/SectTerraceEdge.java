package com.iafenvoy.mxt.sect.world.terrain;

import com.iafenvoy.mxt.sect.registry.structure.SectStructurePieceTypes;
import com.iafenvoy.mxt.sect.registry.tag.SectStructureTags;
import com.iafenvoy.mxt.sect.world.structure.county.CityStructure;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoadStructure;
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
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class SectTerraceEdge extends StructurePiece {
    private static final int WIDTH = 8, MAX_CUT = 5, TOPSOIL_DEPTH = 5;
    private static final int COUNTY_WIDTH = 24, COUNTY_MAX_CUT = 12, COUNTY_MAX_FILL = 12;
    private static final int MAX_RELIEF = SectTerrain.RETAINING_DEPTH, MAX_GROUND_COVER = 4;
    private static final Comparator<SectTerraceEdge> EDGE_ORDER = Comparator
            .comparingInt((SectTerraceEdge edge) -> edge.boundingBox.maxY()).reversed()
            .thenComparingInt(edge -> edge.boundingBox.minX())
            .thenComparingInt(edge -> edge.boundingBox.minZ())
            .thenComparingInt(edge -> edge.boundingBox.maxX())
            .thenComparingInt(edge -> edge.boundingBox.maxZ());
    private final int width;

    public SectTerraceEdge(BoundingBox terrace, int deck) {
        this(terrace, deck, WIDTH);
    }

    public static SectTerraceEdge county(BoundingBox terrace, int deck) {
        return new SectTerraceEdge(terrace, deck, COUNTY_WIDTH);
    }

    private SectTerraceEdge(BoundingBox terrace, int deck, int width) {
        super(SectStructurePieceTypes.TERRACE_EDGE.get(), 0, new BoundingBox(terrace.minX() - width, deck - MAX_RELIEF,
                terrace.minZ() - width, terrace.maxX() + width, deck + MAX_RELIEF, terrace.maxZ() + width));
        this.width = width;
    }

    public SectTerraceEdge(CompoundTag tag) {
        super(SectStructurePieceTypes.TERRACE_EDGE.get(), tag);
        this.width = tag.getBooleanOr("county", false) ? COUNTY_WIDTH : WIDTH;
        if (this.boundingBox.getYSpan() == MAX_RELIEF + 1) {
            BoundingBox box = this.boundingBox;
            this.boundingBox = new BoundingBox(box.minX(), box.minY() - MAX_RELIEF, box.minZ(), box.maxX(), box.maxY(), box.maxZ());
        }
    }

    @Override
    protected void addAdditionalSaveData(@NonNull StructurePieceSerializationContext context, @NonNull CompoundTag tag) {
        if (this.width == COUNTY_WIDTH) tag.putBoolean("county", true);
    }

    @Override
    public void postProcess(@NonNull WorldGenLevel level, @NonNull StructureManager manager, @NonNull ChunkGenerator generator, @NonNull RandomSource random, @NonNull BoundingBox chunkBounds, @NonNull ChunkPos chunk, @NonNull BlockPos pivot) {
        int minX = Math.max(this.boundingBox.minX(), chunkBounds.minX());
        int maxX = Math.min(this.boundingBox.maxX(), chunkBounds.maxX());
        int minZ = Math.max(this.boundingBox.minZ(), chunkBounds.minZ());
        int maxZ = Math.min(this.boundingBox.maxZ(), chunkBounds.maxZ());
        Registry<Structure> structures = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        List<BoundingBox> occupied = new ArrayList<>();
        List<SectTerraceEdge> edges = new ArrayList<>();
        for (StructureStart start : manager.startsForStructure(chunk, structure -> structures.wrapAsHolder(structure).is(SectStructureTags.ALL_STRUCTURES)
                || structure instanceof CityStructure || structure instanceof CountyRoadStructure))
            for (StructurePiece piece : start.getPieces()) {
                BoundingBox box = piece.getBoundingBox();
                if (!box.intersects(minX, minZ, maxX, maxZ)) continue;
                if (piece instanceof SectTerraceEdge edge) edges.add(edge);
                else occupied.add(box);
            }
        if (!edges.contains(this)) edges.add(this);
        edges.sort(EDGE_ORDER);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = minX; x <= maxX; x++)
            for (int z = minZ; z <= maxZ; z++) {
                int distance = this.distanceSquared(x, z);
                if (distance >= this.width * this.width || occupied(occupied, x, z) || owner(edges, x, z) != this)
                    continue;
                this.gradeColumn(level, pos, x, z, Math.sqrt(distance));
            }
    }

    private int distanceSquared(int x, int z) {
        BoundingBox box = this.boundingBox;
        int dx = Math.max(0, Math.max(box.minX() + this.width - x, x - (box.maxX() - this.width)));
        int dz = Math.max(0, Math.max(box.minZ() + this.width - z, z - (box.maxZ() - this.width)));
        return dx * dx + dz * dz;
    }

    private static SectTerraceEdge owner(List<SectTerraceEdge> edges, int x, int z) {
        // A column belongs to one terrace for the entire chunk, even where two grading areas overlap.
        SectTerraceEdge nearest = edges.getFirst();
        int distance = Integer.MAX_VALUE;
        for (SectTerraceEdge edge : edges) {
            int next = edge.distanceSquared(x, z);
            if (next < distance && next < edge.width * edge.width) {
                nearest = edge;
                distance = next;
            }
        }
        return nearest;
    }

    private static boolean occupied(List<BoundingBox> boxes, int x, int z) {
        for (BoundingBox box : boxes)
            if (box.intersects(x, z, x, z))
                return true;
        return false;
    }

    private void gradeColumn(WorldGenLevel level, BlockPos.MutableBlockPos pos, int x, int z, double distance) {
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        int surface = top;
        int lowest = Math.max(Math.max(level.getMinY(), this.boundingBox.minY()), top - MAX_GROUND_COVER);
        // Ignore short vegetation when measuring the slope, and leave trees, water and structures in place.
        while (surface >= lowest && isGroundCover(level.getBlockState(pos.set(x, surface, z)))) surface--;
        if (surface < lowest || surface > this.boundingBox.maxY() || !isTerrain(level.getBlockState(pos))) return;

        int deck = this.boundingBox.maxY() - MAX_RELIEF;
        int relief = surface - deck;
        boolean county = this.width == COUNTY_WIDTH;
        if (county && relief < 0) {
            int fill = (int) Math.round(Math.min(-relief, COUNTY_MAX_FILL) * fade(1 - distance / this.width));
            if (fill == 0 || surface + fill > level.getMaxY()) return;
            for (int y = surface + 1; y <= surface + fill; y++)
                if (!isGroundCover(level.getBlockState(pos.set(x, y, z)))) return;
            for (int y = surface; y < surface + fill; y++)
                level.setBlock(pos.set(x, y, z), Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(pos.set(x, surface + fill, z), Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
            return;
        }
        if (relief <= 0) return;
        int maxCut = county ? COUNTY_MAX_CUT : MAX_CUT;
        double strength = fade(1 - distance / this.width);
        if (!county) strength *= fade((MAX_RELIEF - relief) / (double) maxCut);
        int cut = (int) Math.round(Math.min(relief, maxCut) * strength);
        if (cut == 0) return;
        int target = surface - cut;
        if (target < level.getMinY()) return;
        for (int y = surface - 1; y >= target; y--)
            if (!isTerrain(level.getBlockState(pos.set(x, y, z)))) return;

        for (int y = top; y > target; y--)
            level.setBlock(pos.set(x, y, z), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        // Replace the shallow rock layer so that the risers between the cut treads are also soil.
        for (int y = target - 1; y >= Math.max(level.getMinY(), target - TOPSOIL_DEPTH); y--) {
            BlockState under = level.getBlockState(pos.set(x, y, z));
            if (under.is(BlockTags.BASE_STONE_OVERWORLD) || under.is(Blocks.GRASS_BLOCK))
                level.setBlock(pos, Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
            else if (!under.is(BlockTags.DIRT)) break;
        }
        level.setBlock(pos.set(x, target, z), Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    private static double fade(double fraction) {
        double t = Math.clamp(fraction, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private static boolean isGroundCover(BlockState state) {
        return state.isAir() || state.getFluidState().isEmpty() && state.is(BlockTags.REPLACEABLE_BY_TREES) && !state.is(BlockTags.LEAVES);
    }

    private static boolean isTerrain(BlockState state) {
        return !state.hasBlockEntity() && state.getFluidState().isEmpty() && state.is(BlockTags.OVERWORLD_CARVER_REPLACEABLES);
    }
}
