package com.iafenvoy.mxt.sect.mixin;

import com.iafenvoy.mxt.sect.world.structure.SectJigsawStart;
import com.iafenvoy.mxt.sect.world.structure.county.CountyGateOrientation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.function.Consumer;

/**
 * Carries the selected center piece out of vanilla jigsaw placement so Sect can fit its layout around that anchor.
 */
@Mixin(JigsawPlacement.class)
public abstract class JigsawPlacementMixin {
    // The pool entry and vanilla rotation have both been drawn here. Apply the rotation before
    // vanilla transforms the named anchor, footprint and child sockets of that same template.
    @ModifyVariable(method = "addPieces*", name = "centerRotation", at = @At(value = "FIELD", target = "Lnet/minecraft/world/level/levelgen/structure/pools/EmptyPoolElement;INSTANCE:Lnet/minecraft/world/level/levelgen/structure/pools/EmptyPoolElement;", ordinal = 0, opcode = Opcodes.GETSTATIC))
    private static Rotation sect$orientCountyGates(Rotation centerRotation, @Local(name = "centerElement") StructurePoolElement base, @Local(argsOnly = true, name = "context") Structure.GenerationContext context) {
        return CountyGateOrientation.choose(context, centerRotation, base);
    }

    @ModifyArg(method = "addPieces*", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/structure/Structure$GenerationStub;<init>(Lnet/minecraft/core/BlockPos;Ljava/util/function/Consumer;)V"))
    private static Consumer<StructurePiecesBuilder> sect$exposeCenterPiece(Consumer<StructurePiecesBuilder> generator, @Local(name = "centerPiece") PoolElementStructurePiece centerPiece, @Local(argsOnly = true, name = "context") Structure.GenerationContext context) {
        return SectJigsawStart.captures(context) ? new SectJigsawStart(centerPiece, generator) : generator;
    }
}
