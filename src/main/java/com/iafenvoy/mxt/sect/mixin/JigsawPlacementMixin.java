package com.iafenvoy.mxt.sect.mixin;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.worldgen.structure.SectJigsawStart;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Consumer;

@Mixin(JigsawPlacement.class)
public abstract class JigsawPlacementMixin {
    @WrapOperation(method = "addPieces", at = @At(value = "NEW",
            target = "(Lnet/minecraft/core/BlockPos;Ljava/util/function/Consumer;)Lnet/minecraft/world/level/levelgen/structure/Structure$GenerationStub;"))
    private static Structure.GenerationStub sect$exposeCenterPiece(BlockPos position, Consumer<StructurePiecesBuilder> generator,
                                                                   Operation<Structure.GenerationStub> create, @Local PoolElementStructurePiece centerPiece,
                                                                   @Local(argsOnly = true) Holder<StructureTemplatePool> startPool) {
        if (startPool.unwrapKey().filter(key -> Sect.MOD_ID.equals(key.identifier().getNamespace())).isPresent()) {
            generator = new SectJigsawStart(centerPiece, generator);
        }
        return create.call(position, generator);
    }
}
