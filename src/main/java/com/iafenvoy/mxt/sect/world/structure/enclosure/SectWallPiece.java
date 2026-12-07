package com.iafenvoy.mxt.sect.world.structure.enclosure;

import com.iafenvoy.mxt.sect.registry.structure.SectStructurePieceTypes;
import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import org.jspecify.annotations.NonNull;

import java.util.List;

public final class SectWallPiece extends StructurePiece {
    private static final Codec<List<BlockPos>> COLUMNS = BlockPos.CODEC.listOf();
    private static final Identifier FLOWER_WINDOW = Identifier.fromNamespaceAndPath("ultramarine", "stone_flower_window");
    private final List<BlockPos> columns;
    private final boolean trim;

    SectWallPiece(List<BlockPos> columns, boolean trim) {
        super(SectStructurePieceTypes.WALL.get(), 0, bounds(columns));
        this.columns = List.copyOf(columns);
        this.trim = trim;
    }

    public SectWallPiece(CompoundTag tag) {
        super(SectStructurePieceTypes.WALL.get(), tag);
        this.columns = tag.read("columns", COLUMNS).orElseThrow();
        this.trim = tag.getBooleanOr("trim", false);
    }

    @Override
    protected void addAdditionalSaveData(@NonNull StructurePieceSerializationContext context, CompoundTag tag) {
        tag.store("columns", COLUMNS, this.columns);
        if (this.trim) tag.putBoolean("trim", true);
    }

    @Override
    public void postProcess(@NonNull WorldGenLevel level, @NonNull StructureManager manager, @NonNull ChunkGenerator generator, @NonNull RandomSource random, @NonNull BoundingBox chunkBounds, @NonNull ChunkPos chunk, @NonNull BlockPos pivot) {
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        for (BlockPos deck : this.columns) {
            if (!chunkBounds.intersects(deck.getX(), deck.getZ(), deck.getX(), deck.getZ())) continue;
            if (this.trim) {
                if (wallColumn(level.getBlockState(deck.above()), level.getBlockState(deck.above(2)), level.getBlockState(deck.above(3))))
                    for (int height = 1; height <= 3; height++)
                        level.setBlock(deck.above(height), Blocks.AIR.defaultBlockState(), flags);
                continue;
            }
            BlockState paving = level.getBlockState(deck);
            if (paving.getOptionalValue(BlockStateProperties.SLAB_TYPE).orElse(null) == SlabType.BOTTOM)
                level.setBlock(deck, paving.setValue(BlockStateProperties.SLAB_TYPE, SlabType.DOUBLE), flags);
            level.setBlock(deck.above(), Blocks.STONE_BRICKS.defaultBlockState(), flags);
            level.setBlock(deck.above(2), Blocks.CALCITE.defaultBlockState(), flags);
            level.setBlock(deck.above(3), Blocks.POLISHED_DEEPSLATE_SLAB.defaultBlockState(), flags);
        }
    }

    static boolean wallColumn(BlockState base, BlockState body, BlockState cap) {
        return (base.is(Blocks.STONE_BRICKS) || base.is(Blocks.MOSSY_STONE_BRICKS))
                && cap.is(Blocks.POLISHED_DEEPSLATE_SLAB)
                && (body.is(Blocks.CALCITE) || FLOWER_WINDOW.equals(BuiltInRegistries.BLOCK.getKey(body.getBlock())));
    }

    private static BoundingBox bounds(List<BlockPos> columns) {
        BoundingBox deck = BoundingBox.encapsulatingPositions(columns).orElseThrow();
        return new BoundingBox(deck.minX(), deck.minY(), deck.minZ(), deck.maxX(), deck.maxY() + 3, deck.maxZ());
    }
}
