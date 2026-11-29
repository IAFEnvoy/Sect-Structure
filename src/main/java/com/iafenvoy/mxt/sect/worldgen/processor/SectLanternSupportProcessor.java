package com.iafenvoy.mxt.sect.worldgen.processor;

import com.iafenvoy.mxt.sect.registry.SectStructureProcessorTypes;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import org.jspecify.annotations.NonNull;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class SectLanternSupportProcessor extends StructureProcessor {
    public static final SectLanternSupportProcessor INSTANCE = new SectLanternSupportProcessor();
    public static final MapCodec<SectLanternSupportProcessor> CODEC = MapCodec.unit(INSTANCE);

    private SectLanternSupportProcessor() {
    }

    @Override
    public @NonNull List<StructureBlockInfo> finalizeProcessing(@NonNull ServerLevelAccessor level, @NonNull BlockPos origin,
                                                                @NonNull BlockPos reference, @NonNull List<StructureBlockInfo> original, @NonNull List<StructureBlockInfo> processed,
                                                                @NonNull StructurePlaceSettings settings) {
        Set<BlockPos> supports = new HashSet<>();
        for (StructureBlockInfo block : processed) {
            if (block.state().getBlock() instanceof LanternBlock && !block.state().getValue(BlockStateProperties.HANGING)) {
                supports.add(block.pos().below());
            }
        }
        if (supports.isEmpty()) return processed;

        // A standing lantern may sit on a full-block pedestal placed on the paving.
        Set<BlockPos> bases = new HashSet<>();
        for (StructureBlockInfo block : processed) {
            if (supports.contains(block.pos()) && !block.state().hasProperty(BlockStateProperties.SLAB_TYPE)
                    && block.state().isCollisionShapeFullBlock(level, block.pos())) {
                bases.add(block.pos().below());
            }
        }
        supports.addAll(bases);
        for (int i = 0; i < processed.size(); i++) {
            StructureBlockInfo block = processed.get(i);
            if (supports.contains(block.pos())) {
                BlockState full = fullSlab(block.state());
                if (full != block.state()) {
                    processed.set(i, new StructureBlockInfo(block.pos(), full, block.nbt()));
                }
            }
        }
        return processed;
    }

    public static BlockState fullSlab(BlockState state) {
        SlabType slab = state.getOptionalValue(BlockStateProperties.SLAB_TYPE).orElse(null);
        if (slab == null || slab == SlabType.DOUBLE) return state;
        BlockState full = state.setValue(BlockStateProperties.SLAB_TYPE, SlabType.DOUBLE);
        return full.hasProperty(BlockStateProperties.WATERLOGGED) ? full.setValue(BlockStateProperties.WATERLOGGED, false) : full;
    }

    @Override
    protected @NonNull StructureProcessorType<?> getType() {
        return SectStructureProcessorTypes.LANTERN_SUPPORT.get();
    }
}
