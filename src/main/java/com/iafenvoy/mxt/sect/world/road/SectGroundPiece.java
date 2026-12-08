package com.iafenvoy.mxt.sect.world.road;

import com.iafenvoy.mxt.sect.registry.structure.SectStructurePieceTypes;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import org.jspecify.annotations.NonNull;

import java.util.OptionalLong;

public final class SectGroundPiece extends StructurePiece {
    public static final int FOUNDATION_DEPTH = 2 * SectTerrain.RETAINING_DEPTH, PIER_SPACING = 7;
    private final int bottom, deck;
    private final boolean bridge, alongX;
    private OptionalLong districtRoot = OptionalLong.empty();

    public SectGroundPiece(BoundingBox template, boolean bridge, Direction.Axis axis) {
        this(template, bridge, axis, SectTerrain.RETAINING_DEPTH);
    }

    public static SectGroundPiece road(BoundingBox template, boolean bridge, Direction.Axis axis) {
        return new SectGroundPiece(template, bridge, axis, LargeSectStructure.DECK_HEIGHT + SectTerrain.MAX_ROAD_CUT);
    }

    public static SectGroundPiece county(BoundingBox template, int cut) {
        return new SectGroundPiece(template, false, Direction.Axis.Z, LargeSectStructure.DECK_HEIGHT + cut + 3);
    }

    private SectGroundPiece(BoundingBox template, boolean bridge, Direction.Axis axis, int clearanceFromBase) {
        super(SectStructurePieceTypes.GROUND.get(), 0, new BoundingBox(template.minX(), template.minY() - FOUNDATION_DEPTH, template.minZ(), template.maxX(), Math.max(template.maxY(), template.minY() + clearanceFromBase), template.maxZ()));
        this.bottom = template.minY();
        this.deck = template.minY() + LargeSectStructure.DECK_HEIGHT;
        this.bridge = bridge;
        this.alongX = axis == Direction.Axis.X;
    }

    public SectGroundPiece(CompoundTag tag) {
        super(SectStructurePieceTypes.GROUND.get(), tag);
        this.bottom = tag.getIntOr("bottom", this.boundingBox.minY() + SectTerrain.RETAINING_DEPTH);
        this.deck = tag.getIntOr("deck", this.bottom + 1);
        this.bridge = tag.getBooleanOr("bridge", false);
        this.alongX = tag.getBooleanOr("along_x", this.boundingBox.getXSpan() > this.boundingBox.getZSpan());
        this.districtRoot = tag.getLong("district_root").map(OptionalLong::of).orElseGet(OptionalLong::empty);
    }

    public OptionalLong districtRoot() {
        return this.districtRoot;
    }

    public void setDistrictRoot(long root) {
        this.districtRoot = OptionalLong.of(root);
    }

    int deckY() {
        return this.deck;
    }

    @Override
    protected void addAdditionalSaveData(@NonNull StructurePieceSerializationContext context, CompoundTag tag) {
        tag.putInt("bottom", this.bottom);
        tag.putInt("deck", this.deck);
        tag.putBoolean("bridge", this.bridge);
        tag.putBoolean("along_x", this.alongX);
        this.districtRoot.ifPresent(root -> tag.putLong("district_root", root));
    }

    @Override
    public void postProcess(@NonNull WorldGenLevel level, @NonNull StructureManager manager, @NonNull ChunkGenerator generator, @NonNull RandomSource random, BoundingBox chunkBounds, @NonNull ChunkPos chunk, @NonNull BlockPos pivot) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = Math.max(this.boundingBox.minX(), chunkBounds.minX()); x <= Math.min(this.boundingBox.maxX(), chunkBounds.maxX()); x++)
            for (int z = Math.max(this.boundingBox.minZ(), chunkBounds.minZ()); z <= Math.min(this.boundingBox.maxZ(), chunkBounds.maxZ()); z++) {
                boolean support = !this.bridge || isPier(this.boundingBox, this.alongX ? Direction.Axis.X : Direction.Axis.Z, x, z);
                prepareColumn(level, pos, x, z, this.bottom, this.deck, this.boundingBox.maxY(), support);
            }
    }

    static int pavingUpdates(WorldGenLevel level) {
        return level instanceof ServerLevel
                ? Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE : Block.UPDATE_CLIENTS;
    }

    static void prepareColumn(WorldGenLevel level, BlockPos.MutableBlockPos pos, int x, int z, int bottom, int deck, int top, boolean support) {
        if (support) fillDown(level, pos, x, z, bottom, Blocks.STONE_BRICKS, Blocks.STONE_BRICKS);
        for (int y = Math.max(deck + 1, level.getMinY()); y <= Math.min(top, level.getMaxY()); y++)
            if (!level.isEmptyBlock(pos.set(x, y, z)))
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), pavingUpdates(level));
    }

    static void placePier(WorldGenLevel level, BlockPos.MutableBlockPos pos, int x, int z, int deck, Block shaft) {
        Block cap = shaft == Blocks.STONE_BRICKS ? Blocks.CHISELED_STONE_BRICKS : shaft;
        fillDown(level, pos, x, z, deck, cap, shaft);
    }

    private static void fillDown(WorldGenLevel level, BlockPos.MutableBlockPos pos, int x, int z, int bottom, Block cap, Block shaft) {
        for (int y = Math.min(bottom - 1, level.getMaxY()); y >= Math.max(level.getMinY(), bottom - FOUNDATION_DEPTH); y--) {
            BlockState state = level.getBlockState(pos.set(x, y, z));
            Block material = y == bottom - 1 ? cap : shaft;
            if (state.is(material)) continue;
            if (state.isFaceSturdy(level, pos, Direction.UP) && state.getFluidState().isEmpty() && !state.is(BlockTags.LEAVES) && !state.is(BlockTags.LOGS))
                break;
            level.setBlock(pos, material.defaultBlockState(), pavingUpdates(level));
        }
    }

    static boolean isPierRow(Direction.Axis axis, int x, int z) {
        return Math.floorMod(axis == Direction.Axis.X ? x : z, PIER_SPACING) == 0;
    }

    static boolean isPier(BoundingBox bounds, Direction.Axis axis, int x, int z) {
        boolean alongX = axis == Direction.Axis.X;
        int transverse = alongX ? z : x;
        int edge = alongX ? bounds.minZ() : bounds.minX();
        int farEdge = alongX ? bounds.maxZ() : bounds.maxX();
        return isPierRow(axis, x, z) && (transverse == edge || transverse == farEdge);
    }
}
