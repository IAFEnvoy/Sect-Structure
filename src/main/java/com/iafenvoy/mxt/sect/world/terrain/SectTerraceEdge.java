package com.iafenvoy.mxt.sect.world.terrain;

import com.iafenvoy.mxt.sect.registry.SectStructurePieceTypes;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.structure.StructureSnow;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class SectTerraceEdge extends StructurePiece implements Comparable<SectTerraceEdge> {
    private static final int WIDTH = 8, MAX_CUT = 5, TOPSOIL_DEPTH = 5;
    private static final int BUILDING_WIDTH = 14, BUILDING_MAX_CUT = 9, BUILDING_MAX_FILL = 8;
    private static final int COUNTY_WIDTH = 24, COUNTY_MAX_CUT = 12, COUNTY_MAX_FILL = 12;
    private static final int COUNTY_SLOPE_WIDTH = 64;
    private static final int MAX_RELIEF = SectTerrain.RETAINING_DEPTH, MAX_GROUND_COVER = 4;
    private final int width;
    private final @Nullable BoundingBox countyFootprint;

    public SectTerraceEdge(BoundingBox terrace, int deck) {
        this(terrace, deck, WIDTH);
    }

    public static SectTerraceEdge county(BoundingBox terrace, int deck, ChunkPos root) {
        // Structure references only reach eight chunks from the start.
        return new SectTerraceEdge(terrace, deck,
                Math.max(terrace.minX() - COUNTY_SLOPE_WIDTH, root.getMinBlockX() - 128),
                Math.max(terrace.minZ() - COUNTY_SLOPE_WIDTH, root.getMinBlockZ() - 128),
                Math.min(terrace.maxX() + COUNTY_SLOPE_WIDTH, root.getMaxBlockX() + 128),
                Math.min(terrace.maxZ() + COUNTY_SLOPE_WIDTH, root.getMaxBlockZ() + 128));
    }

    private SectTerraceEdge(BoundingBox terrace, int deck, int minX, int minZ, int maxX, int maxZ) {
        super(SectStructurePieceTypes.TERRACE_EDGE.get(), 0,
                new BoundingBox(minX, deck - MAX_RELIEF, minZ, maxX, deck + SectTerrain.COUNTY_CUT_HEIGHT, maxZ));
        this.width = COUNTY_SLOPE_WIDTH;
        this.countyFootprint = new BoundingBox(terrace.minX(), deck, terrace.minZ(), terrace.maxX(), deck, terrace.maxZ());
    }

    public static SectTerraceEdge building(BoundingBox terrace, int deck) {
        return new SectTerraceEdge(terrace, deck, BUILDING_WIDTH);
    }

    private SectTerraceEdge(BoundingBox terrace, int deck, int width) {
        super(SectStructurePieceTypes.TERRACE_EDGE.get(), 0, new BoundingBox(terrace.minX() - width, deck - MAX_RELIEF, terrace.minZ() - width, terrace.maxX() + width, deck + MAX_RELIEF, terrace.maxZ() + width));
        this.width = width;
        this.countyFootprint = null;
    }

    public SectTerraceEdge(CompoundTag tag) {
        super(SectStructurePieceTypes.TERRACE_EDGE.get(), tag);
        this.countyFootprint = tag.read("county_footprint", BoundingBox.CODEC).orElse(null);
        this.width = this.countyFootprint != null ? COUNTY_SLOPE_WIDTH
                : tag.getBooleanOr("building", false) ? BUILDING_WIDTH : tag.getBooleanOr("county", false) ? COUNTY_WIDTH : WIDTH;
    }

    @Override
    public int compareTo(SectTerraceEdge other) {
        BoundingBox box = this.boundingBox, otherBox = other.boundingBox;
        int order = Integer.compare(otherBox.maxY(), box.maxY());
        if (order != 0) return order;
        order = Integer.compare(box.minX(), otherBox.minX());
        if (order != 0) return order;
        order = Integer.compare(box.minZ(), otherBox.minZ());
        if (order != 0) return order;
        order = Integer.compare(box.maxX(), otherBox.maxX());
        return order != 0 ? order : Integer.compare(box.maxZ(), otherBox.maxZ());
    }

    @Override
    protected void addAdditionalSaveData(@NonNull StructurePieceSerializationContext context, @NonNull CompoundTag tag) {
        if (this.width == COUNTY_WIDTH) tag.putBoolean("county", true);
        if (this.width == BUILDING_WIDTH) tag.putBoolean("building", true);
        if (this.countyFootprint != null) tag.store("county_footprint", BoundingBox.CODEC, this.countyFootprint);
    }

    @Override
    public void move(int dx, int dy, int dz) {
        super.move(dx, dy, dz);
        if (this.countyFootprint != null) this.countyFootprint.move(dx, dy, dz);
    }

    @Override
    public void postProcess(@NonNull WorldGenLevel level, @NonNull StructureManager manager, @NonNull ChunkGenerator generator, @NonNull RandomSource random, @NonNull BoundingBox chunkBounds, @NonNull ChunkPos chunk, @NonNull BlockPos pivot) {
        StructureSnow.gradeNaturalTerrain(level, () -> this.grade(level, manager, chunkBounds, chunk));
    }

    private void grade(WorldGenLevel level, StructureManager manager, BoundingBox chunkBounds, ChunkPos chunk) {
        int minX = Math.max(this.boundingBox.minX(), chunkBounds.minX());
        int maxX = Math.min(this.boundingBox.maxX(), chunkBounds.maxX());
        int minZ = Math.max(this.boundingBox.minZ(), chunkBounds.minZ());
        int maxZ = Math.min(this.boundingBox.maxZ(), chunkBounds.maxZ());
        List<BoundingBox> occupied = new ArrayList<>();
        List<SectTerraceEdge> edges = new ArrayList<>();
        for (StructureStart start : manager.startsForStructure(chunk, _ -> true))
            for (StructurePiece piece : start.getPieces()) {
                BoundingBox box = piece.getBoundingBox();
                if (!box.intersects(minX, minZ, maxX, maxZ)) continue;
                if (piece instanceof SectTerraceEdge edge) edges.add(edge);
                else occupied.add(box);
            }
        if (!edges.contains(this)) edges.add(this);
        Collections.sort(edges);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = minX; x <= maxX; x++)
            for (int z = minZ; z <= maxZ; z++) {
                int distance = this.distanceSquared(x, z);
                double blend = this.blendDistance(x, z, distance);
                if (blend >= 1 || occupied(occupied, x, z) || owner(edges, x, z) != this)
                    continue;
                this.gradeColumn(level, pos, x, z, blend);
            }
    }

    private int distanceSquared(int x, int z) {
        BoundingBox box = this.boundingBox;
        if (this.countyFootprint != null) {
            BoundingBox terrace = this.countyFootprint;
            int dx = Math.max(0, Math.max(terrace.minX() - x, x - terrace.maxX()));
            int dz = Math.max(0, Math.max(terrace.minZ() - z, z - terrace.maxZ()));
            return dx * dx + dz * dz;
        }
        int dx = Math.max(0, Math.max(box.minX() + this.width - x, x - (box.maxX() - this.width)));
        int dz = Math.max(0, Math.max(box.minZ() + this.width - z, z - (box.maxZ() - this.width)));
        return dx * dx + dz * dz;
    }

    private double blendDistance(int x, int z, int squared) {
        BoundingBox terrace = this.countyFootprint;
        if (terrace == null) return Math.sqrt(squared) / this.width;
        BoundingBox bounds = this.boundingBox;
        double dx = x < terrace.minX() ? (terrace.minX() - x) / (double) (terrace.minX() - bounds.minX())
                : x > terrace.maxX() ? (x - terrace.maxX()) / (double) (bounds.maxX() - terrace.maxX()) : 0;
        double dz = z < terrace.minZ() ? (terrace.minZ() - z) / (double) (terrace.minZ() - bounds.minZ())
                : z > terrace.maxZ() ? (z - terrace.maxZ()) / (double) (bounds.maxZ() - terrace.maxZ()) : 0;
        return Math.hypot(dx, dz);
    }

    private static SectTerraceEdge owner(List<SectTerraceEdge> edges, int x, int z) {
        // A column belongs to one terrace for the entire chunk, even where two grading areas overlap.
        SectTerraceEdge nearest = edges.getFirst();
        int distance = Integer.MAX_VALUE;
        for (SectTerraceEdge edge : edges) {
            int next = edge.distanceSquared(x, z);
            if (next < distance && edge.blendDistance(x, z, next) < 1) {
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

    private void gradeColumn(WorldGenLevel level, BlockPos.MutableBlockPos pos, int x, int z, double blend) {
        boolean slope = this.countyFootprint != null;
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        int surface = slope ? level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z) - 1 : top;
        int lowest = Math.max(Math.max(level.getMinY(), this.boundingBox.minY()), top - MAX_GROUND_COVER);
        if (slope) {
            for (int y = top; y > surface; y--)
                if (!isGroundCover(level.getBlockState(pos.set(x, y, z)))) return;
        } else {
            while (surface >= lowest && isGroundCover(level.getBlockState(pos.set(x, surface, z)))) surface--;
        }
        if (surface < (slope ? this.boundingBox.minY() : lowest) || surface > this.boundingBox.maxY()
                || !SectTerrain.isNaturalTerrain(level.getBlockState(pos.set(x, surface, z)))) return;

        int deck = slope ? this.countyFootprint.minY() : this.boundingBox.maxY() - MAX_RELIEF;
        int relief = surface - deck;
        boolean county = slope || this.width == COUNTY_WIDTH;
        boolean building = this.width == BUILDING_WIDTH;
        double strength = fade(1 - blend);
        BlockState cover = level.getBlockState(pos);
        if ((county || building) && relief < 0) {
            int maxFill = county ? COUNTY_MAX_FILL : BUILDING_MAX_FILL;
            double fillStrength = slope ? fade(1 - blend * COUNTY_SLOPE_WIDTH / COUNTY_WIDTH) : strength;
            int fill = (int) Math.round(Math.min(-relief, maxFill) * fillStrength);
            if (fill == 0 || surface + fill > level.getMaxY()) return;
            for (int y = surface + 1; y <= surface + fill; y++)
                if (!isGroundCover(level.getBlockState(pos.set(x, y, z)))) return;
            BlockState subsoil = subsoil(cover);
            for (int y = surface; y < surface + fill; y++)
                level.setBlock(pos.set(x, y, z), subsoil, Block.UPDATE_CLIENTS);
            level.setBlock(pos.set(x, surface + fill, z), cover, Block.UPDATE_CLIENTS);
            return;
        }
        if (relief <= 0) return;
        int maxCut = slope ? SectTerrain.COUNTY_CUT_HEIGHT : county ? COUNTY_MAX_CUT : building ? BUILDING_MAX_CUT : MAX_CUT;
        if (!county && !building) strength *= fade((MAX_RELIEF - relief) / (double) maxCut);
        int cut = (int) Math.round(Math.min(relief, maxCut) * strength);
        if (cut == 0) return;
        int target = surface - cut;
        if (target < level.getMinY()) return;
        for (int y = surface - 1; y >= target; y--) {
            BlockState block = level.getBlockState(pos.set(x, y, z));
            if (!SectTerrain.isNaturalTerrain(block) && !(slope && isGroundCover(block))) return;
        }

        int bed = target;
        boolean supported = true;
        if (slope && isGroundCover(level.getBlockState(pos.set(x, bed, z)))) {
            int limit = Math.max(level.getMinY(), target - 2 * TOPSOIL_DEPTH);
            while (bed > limit && isGroundCover(level.getBlockState(pos.set(x, bed, z)))) bed--;
            supported = SectTerrain.isNaturalTerrain(level.getBlockState(pos.set(x, bed, z)));
        }
        for (int y = top; y > target; y--)
            level.setBlock(pos.set(x, y, z), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        if (!supported) return;
        if (!county && !building) cover = Blocks.GRASS_BLOCK.defaultBlockState();
        BlockState subsoil = subsoil(cover);
        for (int y = bed + 1; y < target; y++)
            level.setBlock(pos.set(x, y, z), subsoil, Block.UPDATE_CLIENTS);
        // Rebuild the shallow layer with material suited to the original terrain surface.
        for (int y = target - 1; y >= Math.max(level.getMinY(), target - TOPSOIL_DEPTH); y--) {
            BlockState under = level.getBlockState(pos.set(x, y, z));
            if (under.is(BlockTags.BASE_STONE_OVERWORLD) || under.is(Blocks.GRASS_BLOCK))
                level.setBlock(pos, subsoil, Block.UPDATE_CLIENTS);
            else if (!under.is(BlockTags.DIRT)) break;
        }
        level.setBlock(pos.set(x, target, z), cover, Block.UPDATE_CLIENTS);
    }

    private static BlockState subsoil(BlockState cover) {
        if (cover.is(Blocks.RED_SAND)) return Blocks.RED_SANDSTONE.defaultBlockState();
        if (cover.is(BlockTags.SAND)) return Blocks.SANDSTONE.defaultBlockState();
        if (cover.is(Blocks.GRAVEL) || cover.is(Blocks.SNOW_BLOCK)) return Blocks.STONE.defaultBlockState();
        return cover.is(Blocks.GRASS_BLOCK) || cover.is(BlockTags.DIRT) ? Blocks.DIRT.defaultBlockState() : cover;
    }

    private static double fade(double fraction) {
        return CultivationRealmPlan.smooth(fraction);
    }

    private static boolean isGroundCover(BlockState state) {
        return state.isAir() || state.getFluidState().isEmpty()
                && (state.is(Blocks.GLOW_LICHEN) || state.is(BlockTags.REPLACEABLE_BY_TREES) && !state.is(BlockTags.LEAVES));
    }

}
