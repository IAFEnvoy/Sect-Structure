package com.iafenvoy.mxt.sect.worldgen;

import com.iafenvoy.mxt.sect.registry.SectWorldgen;
import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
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
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;

public final class SectWallPiece extends StructurePiece {
    private static final Codec<List<BlockPos>> COLUMNS = BlockPos.CODEC.listOf();
    private static final int MAX_ROAD_HALF_WIDTH = 4;
    private final List<BlockPos> columns;

    private SectWallPiece(List<BlockPos> columns) {
        super(SectWorldgen.WALL.get(), 0, bounds(columns));
        this.columns = List.copyOf(columns);
    }

    public SectWallPiece(CompoundTag tag) {
        super(SectWorldgen.WALL.get(), tag);
        this.columns = tag.read("columns", COLUMNS).orElseThrow();
    }

    @Override
    protected void addAdditionalSaveData(@NonNull StructurePieceSerializationContext context, CompoundTag tag) {
        tag.store("columns", COLUMNS, this.columns);
    }

    @Override
    public void postProcess(@NonNull WorldGenLevel level, @NonNull StructureManager manager, @NonNull ChunkGenerator generator, @NonNull RandomSource random,
                            @NonNull BoundingBox chunkBounds, @NonNull ChunkPos chunk, @NonNull BlockPos pivot) {
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        for (BlockPos deck : this.columns) {
            if (chunkBounds.intersects(deck.getX(), deck.getZ(), deck.getX(), deck.getZ())) {
                BlockState paving = level.getBlockState(deck);
                if (paving.getOptionalValue(BlockStateProperties.SLAB_TYPE).orElse(null) == SlabType.BOTTOM) {
                    level.setBlock(deck, paving.setValue(BlockStateProperties.SLAB_TYPE, SlabType.DOUBLE), flags);
                }
                level.setBlock(deck.above(), Blocks.STONE_BRICKS.defaultBlockState(), flags);
                level.setBlock(deck.above(2), Blocks.CALCITE.defaultBlockState(), flags);
                level.setBlock(deck.above(3), Blocks.POLISHED_DEEPSLATE_SLAB.defaultBlockState(), flags);
            }
        }
    }

    static Optional<SectWallPiece> close(StructureTemplateManager manager, PoolElementStructurePiece piece,
                                         BlockPos opening, Direction facing) {
        BoundingBox bounds = piece.getBoundingBox();
        BlockPos outside = opening.relative(facing);
        if (bounds.intersects(outside.getX(), outside.getZ(), outside.getX(), outside.getZ())) {
            return Optional.empty();
        }

        Direction side = facing.getClockWise();
        List<BlockPos> columns = new ArrayList<>();
        SinglePoolElement element = (SinglePoolElement) piece.getElement();
        BlockPos origin = piece.getPosition();
        StructureTemplate template = manager.getOrCreate(element.getTemplateLocation());
        StructurePlaceSettings settings = new StructurePlaceSettings().setRotation(piece.getRotation());
        BlockPos wallRow = opening.above();
        if (element instanceof SectStreetElement street) {
            HashSet<BlockPos> posts = new HashSet<>();
            template.filterBlocks(origin, settings, Blocks.CHISELED_STONE_BRICKS).stream()
                    .filter(info -> info.pos().getY() == wallRow.getY())
                    .forEach(info -> posts.add(info.pos()));
            street.deckAt(origin, opening).ifPresent(columns::add);
            for (Direction across : List.of(side, side.getOpposite())) {
                for (int step = 1; step <= MAX_ROAD_HALF_WIDTH; step++) {
                    BlockPos column = opening.relative(across, step);
                    Optional<BlockPos> deck = street.deckAt(origin, column);
                    if (deck.isEmpty()) {
                        break;
                    }
                    if (!posts.contains(column.above())) {
                        columns.add(deck.get());
                    }
                }
            }
        } else {
            HashSet<BlockPos> jambs = new HashSet<>();
            for (Block block : List.of(Blocks.STONE_BRICKS, Blocks.MOSSY_STONE_BRICKS)) {
                template.filterBlocks(origin, settings, block).stream()
                        .filter(info -> info.pos().getY() == wallRow.getY())
                        .forEach(info -> jambs.add(info.pos()));
            }
            columns.add(opening);
            // Join the two wall ends already present in this rotated template.
            for (Direction across : List.of(side, side.getOpposite())) {
                BlockPos cursor = wallRow.relative(across);
                while (!jambs.contains(cursor)) {
                    if (!bounds.isInside(cursor)) {
                        return Optional.empty();
                    }
                    columns.add(cursor.below());
                    cursor = cursor.relative(across);
                }
            }
        }
        return columns.isEmpty() ? Optional.empty() : Optional.of(new SectWallPiece(columns));
    }

    private static BoundingBox bounds(List<BlockPos> columns) {
        BoundingBox deck = BoundingBox.encapsulatingPositions(columns).orElseThrow();
        return new BoundingBox(deck.minX(), deck.minY(), deck.minZ(), deck.maxX(), deck.maxY() + 3, deck.maxZ());
    }
}
