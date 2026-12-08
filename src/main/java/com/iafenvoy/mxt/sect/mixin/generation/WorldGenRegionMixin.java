package com.iafenvoy.mxt.sect.mixin.generation;

import com.iafenvoy.mxt.sect.world.structure.StructureSnow;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(WorldGenRegion.class)
public abstract class WorldGenRegionMixin {
    @WrapOperation(method = "setBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/ChunkAccess;setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Lnet/minecraft/world/level/block/state/BlockState;"))
    private @Nullable BlockState sect$trackStructureBlock(ChunkAccess chunk, BlockPos pos, BlockState state, int flags, Operation<BlockState> original) {
        BlockState previous = original.call(chunk, pos, state, flags);
        StructureSnow.blockPlaced((WorldGenRegion) (Object) this, chunk.getPos(), pos, state, previous);
        return previous;
    }
}
