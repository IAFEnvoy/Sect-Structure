package com.iafenvoy.mxt.sect.worldgen.road;

import com.iafenvoy.mxt.sect.registry.SectStructurePieceTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import org.jspecify.annotations.NonNull;

public final class SectRoadLamp extends StructurePiece {
    public static final int SPACING = 10;
    private final boolean wallOnly;
    private final boolean bridge;

    public SectRoadLamp(BlockPos deck) {
        this(deck, false);
    }

    public SectRoadLamp(BlockPos deck, boolean wallOnly) {
        this(deck, wallOnly, false);
    }

    public static SectRoadLamp onBridge(BlockPos deck) {
        return new SectRoadLamp(deck, false, true);
    }

    private SectRoadLamp(BlockPos deck, boolean wallOnly, boolean bridge) {
        super(SectStructurePieceTypes.ROAD_LAMP.get(), 0, BoundingBox.fromCorners(deck, deck.above(bridge ? 3 : 2)));
        this.wallOnly = wallOnly;
        this.bridge = bridge;
    }

    public SectRoadLamp(CompoundTag tag) {
        super(SectStructurePieceTypes.ROAD_LAMP.get(), tag);
        this.wallOnly = tag.getBooleanOr("wall_only", false);
        this.bridge = tag.getBooleanOr("bridge", false);
    }

    @Override
    protected void addAdditionalSaveData(@NonNull StructurePieceSerializationContext context, @NonNull CompoundTag tag) {
        tag.putBoolean("wall_only", this.wallOnly);
        if (this.bridge) tag.putBoolean("bridge", true);
    }

    @Override
    public void postProcess(@NonNull WorldGenLevel level, @NonNull StructureManager manager, @NonNull ChunkGenerator generator, @NonNull RandomSource random, BoundingBox chunkBounds, @NonNull ChunkPos chunk, @NonNull BlockPos pivot) {
        BlockPos deck = new BlockPos(this.boundingBox.minX(), this.boundingBox.minY(), this.boundingBox.minZ());
        if (chunkBounds.isInside(deck) && (!this.wallOnly || level.getBlockState(deck.above()).is(BlockTags.WALLS))) {
            if (this.bridge) SectRailings.placeBridgeLamp(level, deck);
            else SectRailings.placeLamp(level, deck);
        }
    }
}
