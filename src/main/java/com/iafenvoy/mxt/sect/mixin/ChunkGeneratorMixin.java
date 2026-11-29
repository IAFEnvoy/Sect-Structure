package com.iafenvoy.mxt.sect.mixin;

import com.iafenvoy.mxt.sect.worldgen.structure.SectLocate;
import com.iafenvoy.mxt.sect.worldgen.structure.SectPlacement;
import com.mojang.datafixers.util.Pair;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

@Mixin(ChunkGenerator.class)
public abstract class ChunkGeneratorMixin {
    @Shadow
    private static @Nullable Pair<BlockPos, Holder<Structure>> getStructureGeneratingAt(Set<Holder<Structure>> structures,
                                                                                        LevelReader level, StructureManager manager, boolean createReference, StructurePlacement placement, ChunkPos chunk) {
        throw new AssertionError();
    }

    @Inject(method = "findNearestMapStructure", at = @At("HEAD"), cancellable = true)
    private void sect$locateNearest(ServerLevel level, HolderSet<Structure> wanted, BlockPos origin, int maxRadius,
                                    boolean createReference, CallbackInfoReturnable<Pair<BlockPos, Holder<Structure>>> callback) {
        if (createReference || maxRadius < 0 || SharedConstants.DEBUG_DISABLE_FEATURES
                || wanted.size() == 0 || wanted.stream().anyMatch(holder -> !SectLocate.supports(holder.value())))
            return;

        ChunkGeneratorStructureState state = level.getChunkSource().getGeneratorState();
        Map<RandomSpreadStructurePlacement, Set<Holder<Structure>>> placements = new LinkedHashMap<>();
        for (Holder<Structure> holder : wanted) {
            for (StructurePlacement placement : state.getPlacementsForStructure(holder)) {
                if (!(placement instanceof RandomSpreadStructurePlacement spread)
                        || !(spread instanceof SectPlacement) && spread.getClass() != RandomSpreadStructurePlacement.class)
                    return;
                placements.computeIfAbsent(spread, ignored -> new LinkedHashSet<>()).add(holder);
            }
        }

        StructureManager manager = level.structureManager();
        callback.setReturnValue(SectLocate.findNearest(level, placements, origin, maxRadius,
                (structures, placement, chunk) -> getStructureGeneratingAt(structures, level, manager, false, placement, chunk)));
    }

    @Inject(method = "getNearestGeneratedStructure(Ljava/util/Set;Lnet/minecraft/world/level/LevelReader;"
            + "Lnet/minecraft/world/level/StructureManager;IIIZJLnet/minecraft/world/level/levelgen/structure/placement/RandomSpreadStructurePlacement;)"
            + "Lcom/mojang/datafixers/util/Pair;", at = @At("HEAD"), cancellable = true)
    private static void sect$locateLinkedPlacement(Set<Holder<Structure>> structures, LevelReader level, StructureManager manager,
                                                   int originX, int originZ, int radius, boolean createReference, long seed, RandomSpreadStructurePlacement placement,
                                                   CallbackInfoReturnable<Pair<BlockPos, Holder<Structure>>> callback) {
        if (!(placement instanceof SectPlacement sect) || !(level instanceof ServerLevel server)) return;
        callback.setReturnValue(SectLocate.findInRing(server, sect, structures, new ChunkPos(originX, originZ), radius,
                (targets, rule, chunk) -> getStructureGeneratingAt(targets, level, manager, createReference, rule, chunk)));
    }
}
