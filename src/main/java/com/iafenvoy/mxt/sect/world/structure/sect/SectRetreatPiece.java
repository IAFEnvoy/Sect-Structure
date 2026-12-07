package com.iafenvoy.mxt.sect.world.structure.sect;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.registry.structure.SectStructurePieceTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.TemplateStructurePiece;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.jspecify.annotations.NonNull;

/**
 * Loads single-building retreats saved by earlier versions.
 */
public final class SectRetreatPiece extends TemplateStructurePiece {
    static final int RADIUS = 3;
    private static final int FOUNDATION_DEPTH = 32;
    private static final String PIECE_ID = Sect.id("retreat").toString();

    public SectRetreatPiece(StructureTemplateManager templates, CompoundTag tag) {
        super(SectStructurePieceTypes.RETREAT.get(), tag, templates, ignored -> new StructurePlaceSettings());
    }

    public static boolean isLegacyStart(StructureStart start) {
        return start.getPieces().size() == 1 && start.getPieces().getFirst() instanceof SectRetreatPiece;
    }

    public static boolean isLegacyStart(CompoundTag start) {
        ListTag children = start.getListOrEmpty("Children");
        return children.size() == 1 && children.getCompoundOrEmpty(0).getStringOr("id", "").equals(PIECE_ID);
    }

    @Override
    public @NonNull BlockPos getLocatorPosition() {
        return this.templatePosition.offset(RADIUS, 1, RADIUS);
    }

    @Override
    public void postProcess(WorldGenLevel level, @NonNull StructureManager structures, @NonNull ChunkGenerator generator, @NonNull RandomSource random,
                            @NonNull BoundingBox chunkBounds, @NonNull ChunkPos chunk, @NonNull BlockPos pivot) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockState stone = Blocks.STONE_BRICKS.defaultBlockState();
        int bottom = Math.max(level.getMinY() + 1, this.templatePosition.getY() - FOUNDATION_DEPTH);
        for (int z = this.boundingBox.minZ(); z <= this.boundingBox.maxZ(); z++)
            for (int x = this.boundingBox.minX(); x <= this.boundingBox.maxX(); x++) {
                if (!chunkBounds.isInside(pos.set(x, this.templatePosition.getY(), z))) continue;
                for (int y = this.templatePosition.getY() - 1; y >= bottom; y--) {
                    BlockState state = level.getBlockState(pos.set(x, y, z));
                    if (state.blocksMotion() && state.getFluidState().isEmpty() && !state.is(BlockTags.LEAVES) && !state.is(BlockTags.LOGS))
                        break;
                    level.setBlock(pos, stone, 2);
                }
            }
        super.postProcess(level, structures, generator, random, chunkBounds, chunk, pivot);
    }

    @Override
    protected void handleDataMarker(@NonNull String marker, @NonNull BlockPos pos, @NonNull ServerLevelAccessor level, @NonNull RandomSource random, @NonNull BoundingBox bounds) {
    }
}
