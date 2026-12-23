package com.iafenvoy.mxt.sect.world.road;

import com.iafenvoy.mxt.sect.registry.SectStructurePieceTypes;
import com.voxelutopia.ultramarine.data.registry.BlockRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import org.jspecify.annotations.NonNull;

public final class SectRoadLamp extends StructurePiece {
    public static final int SPACING = 8;
    private final boolean wallOnly, bridge, shoulder;

    public static BlockState stoneLamp() {
        return BlockRegistry.STONE_LAMP.get().defaultBlockState().setValue(BlockStateProperties.LIT, true);
    }

    public SectRoadLamp(BlockPos deck) {
        this(deck, false);
    }

    public SectRoadLamp(BlockPos deck, boolean wallOnly) {
        this(deck, wallOnly, false, false);
    }

    public static SectRoadLamp onBridge(BlockPos deck) {
        return new SectRoadLamp(deck, false, true, false);
    }

    public static SectRoadLamp onShoulder(BlockPos ground) {
        return new SectRoadLamp(ground, false, false, true);
    }

    boolean onShoulder() {
        return this.shoulder;
    }

    private SectRoadLamp(BlockPos deck, boolean wallOnly, boolean bridge, boolean shoulder) {
        super(SectStructurePieceTypes.ROAD_LAMP.get(), 0, BoundingBox.fromCorners(shoulder ? deck.below(2) : deck,
                deck.above(shoulder ? 4 : bridge ? 3 : 2)));
        this.wallOnly = wallOnly;
        this.bridge = bridge;
        this.shoulder = shoulder;
    }

    public SectRoadLamp(CompoundTag tag) {
        super(SectStructurePieceTypes.ROAD_LAMP.get(), tag);
        this.wallOnly = tag.getBoolean("wall_only").orElseThrow();
        this.bridge = tag.getBooleanOr("bridge", false);
        this.shoulder = tag.getBooleanOr("shoulder", false);
    }

    @Override
    protected void addAdditionalSaveData(@NonNull StructurePieceSerializationContext context, @NonNull CompoundTag tag) {
        tag.putBoolean("wall_only", this.wallOnly);
        if (this.bridge) tag.putBoolean("bridge", true);
        if (this.shoulder) tag.putBoolean("shoulder", true);
    }

    @Override
    public void postProcess(@NonNull WorldGenLevel level, @NonNull StructureManager manager, @NonNull ChunkGenerator generator, @NonNull RandomSource random, @NonNull BoundingBox chunkBounds, @NonNull ChunkPos chunk, @NonNull BlockPos pivot) {
        BlockPos deck = new BlockPos(this.boundingBox.minX(), this.boundingBox.minY(), this.boundingBox.minZ());
        if (this.shoulder) {
            if (chunkBounds.isInside(deck.above(2))) placeShoulderLamp(level, deck);
            return;
        }
        if (chunkBounds.isInside(deck) && (!this.wallOnly || level.getBlockState(deck.above()).is(BlockTags.WALLS))) {
            if (this.bridge) SectRailings.placeBridgeLamp(level, deck);
            else SectRailings.placeLamp(level, deck);
        }
    }

    private static void placeShoulderLamp(WorldGenLevel level, BlockPos bottom) {
        for (int y = 4; y >= 0; y--) {
            BlockPos ground = bottom.above(y);
            if (!level.getBlockState(ground).isFaceSturdy(level, ground, Direction.UP)) continue;
            BlockState base = level.getBlockState(ground.above());
            BlockState light = level.getBlockState(ground.above(2));
            if (!base.canBeReplaced() || !light.canBeReplaced() || !base.getFluidState().isEmpty() || !light.getFluidState().isEmpty())
                return;
            level.setBlock(ground.above(), Blocks.CHISELED_STONE_BRICKS.defaultBlockState(), SectGroundPiece.pavingUpdates(level));
            level.setBlock(ground.above(2), stoneLamp(), SectGroundPiece.pavingUpdates(level));
            return;
        }
    }
}
