package com.iafenvoy.mxt.sect.mixin;

import com.iafenvoy.mxt.sect.worldgen.SectLocate;
import com.iafenvoy.mxt.sect.worldgen.SectPlacement;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.datafixers.util.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Comparator;
import java.util.List;
import java.util.Set;

@Mixin(ChunkGenerator.class)
public abstract class ChunkGeneratorMixin {
    @WrapOperation(method = "findNearestMapStructure", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/ChunkGenerator;getNearestGeneratedStructure("
                    + "Ljava/util/Set;Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/world/level/StructureManager;IIIZJ"
                    + "Lnet/minecraft/world/level/levelgen/structure/placement/RandomSpreadStructurePlacement;)Lcom/mojang/datafixers/util/Pair;"))
    private @Nullable Pair<BlockPos, Holder<Structure>> sect$prefetchCandidates(Set<Holder<Structure>> structures,
                                                                                LevelReader level, StructureManager manager, int originX, int originZ, int radius, boolean createReference,
                                                                                long seed, RandomSpreadStructurePlacement placement, Operation<Pair<BlockPos, Holder<Structure>>> scan) {
        if (!createReference && radius > 0 && level instanceof ServerLevel && structures.size() == 1) {
            Structure structure = structures.iterator().next().value();
            if (SectLocate.supports(structure)) {
                return SectLocate.scan(structure, placement, seed, originX, originZ, radius,
                        () -> scan.call(structures, level, manager, originX, originZ, radius, false, seed, placement));
            }
        }
        return scan.call(structures, level, manager, originX, originZ, radius, createReference, seed, placement);
    }

    @WrapOperation(method = "getNearestGeneratedStructure(Ljava/util/Set;Lnet/minecraft/world/level/LevelReader;"
            + "Lnet/minecraft/world/level/StructureManager;IIIZJLnet/minecraft/world/level/levelgen/structure/placement/RandomSpreadStructurePlacement;)"
            + "Lcom/mojang/datafixers/util/Pair;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/ChunkGenerator;getStructureGeneratingAt("
                    + "Ljava/util/Set;Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/world/level/StructureManager;"
                    + "ZLnet/minecraft/world/level/levelgen/structure/placement/StructurePlacement;"
                    + "Lnet/minecraft/world/level/ChunkPos;)Lcom/mojang/datafixers/util/Pair;"))
    private static @Nullable Pair<BlockPos, Holder<Structure>> sect$locateOuterDistrict(Set<Holder<Structure>> structures,
                                                                                        LevelReader level, StructureManager manager, boolean createReference, StructurePlacement placement, ChunkPos root,
                                                                                        Operation<Pair<BlockPos, Holder<Structure>>> check, @Local(argsOnly = true, ordinal = 0) int originX,
                                                                                        @Local(argsOnly = true, ordinal = 1) int originZ, @Local(argsOnly = true) long seed) {
        if (!(placement instanceof SectPlacement sect) || !sect.isDistrict() || !(level instanceof ServerLevel server)) {
            return check.call(structures, level, manager, createReference, placement, root);
        }
        BlockPos origin = new ChunkPos(originX, originZ).getMiddleBlockPosition(0);
        List<ChunkPos> starts = SectPlacement.districtStarts(server, seed, root).stream()
                .sorted(Comparator.comparingDouble(position -> placement.getLocatePos(position).distSqr(origin))).toList();
        for (ChunkPos start : starts) {
            Pair<BlockPos, Holder<Structure>> found = check.call(structures, level, manager, createReference, placement, start);
            if (found != null) {
                return found;
            }
        }
        return null;
    }
}
