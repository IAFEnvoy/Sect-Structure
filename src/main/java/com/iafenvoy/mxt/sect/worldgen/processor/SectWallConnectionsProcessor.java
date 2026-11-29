package com.iafenvoy.mxt.sect.worldgen.processor;

import com.iafenvoy.mxt.sect.registry.SectStructureProcessorTypes;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import org.jspecify.annotations.NonNull;

import java.util.List;

public final class SectWallConnectionsProcessor extends StructureProcessor {
    public static final SectWallConnectionsProcessor INSTANCE = new SectWallConnectionsProcessor();
    public static final MapCodec<SectWallConnectionsProcessor> CODEC = MapCodec.unit(INSTANCE);

    private SectWallConnectionsProcessor() {
    }

    @Override
    public @NonNull List<StructureBlockInfo> finalizeProcessing(@NonNull ServerLevelAccessor level, @NonNull BlockPos origin, @NonNull BlockPos reference, @NonNull List<StructureBlockInfo> original, @NonNull List<StructureBlockInfo> processed, @NonNull StructurePlaceSettings settings) {
        if (!(level instanceof WorldGenRegion region)) return processed;
        ChunkPos center = region.getCenter();
        ChunkAccess chunk = region.getChunk(center.x(), center.z());
        BoundingBox bounds = settings.getBoundingBox();
        // Entrances and neighboring pieces may change these connections before the chunk starts ticking.
        for (StructureBlockInfo block : processed) {
            BlockPos pos = block.pos();
            if ((block.state().getBlock() instanceof WallBlock || block.state().getBlock() instanceof FenceBlock)
                    && center.contains(pos) && (bounds == null || bounds.isInside(pos)))
                chunk.markPosForPostprocessing(pos);
        }
        return processed;
    }

    @Override
    protected @NonNull StructureProcessorType<?> getType() {
        return SectStructureProcessorTypes.WALL_CONNECTIONS.get();
    }
}
