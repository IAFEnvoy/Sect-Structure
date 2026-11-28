package com.iafenvoy.mxt.sect.worldgen;

import com.iafenvoy.mxt.sect.registry.SectWorldgen;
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
    private final boolean wallOnly;

    SectRoadLamp(BlockPos deck) {
        this(deck, false);
    }

    SectRoadLamp(BlockPos deck, boolean wallOnly) {
        super(SectWorldgen.ROAD_LAMP.get(), 0, BoundingBox.fromCorners(deck, deck.above(2)));
        this.wallOnly = wallOnly;
    }

    public SectRoadLamp(CompoundTag tag) {
        super(SectWorldgen.ROAD_LAMP.get(), tag);
        this.wallOnly = tag.getBooleanOr("wall_only", false);
    }

    @Override
    protected void addAdditionalSaveData(@NonNull StructurePieceSerializationContext context, @NonNull CompoundTag tag) {
        tag.putBoolean("wall_only", this.wallOnly);
    }

    @Override
    public void postProcess(@NonNull WorldGenLevel level, @NonNull StructureManager manager, @NonNull ChunkGenerator generator, @NonNull RandomSource random,
                            BoundingBox chunkBounds, @NonNull ChunkPos chunk, @NonNull BlockPos pivot) {
        BlockPos deck = new BlockPos(this.boundingBox.minX(), this.boundingBox.minY(), this.boundingBox.minZ());
        if (chunkBounds.isInside(deck) && (!this.wallOnly || level.getBlockState(deck.above()).is(BlockTags.WALLS))) {
            SectRailings.placeLamp(level, deck);
        }
    }
}
