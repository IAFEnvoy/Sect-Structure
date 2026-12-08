package com.iafenvoy.mxt.sect.mixin.structure;

import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmBiomeSource;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.structure.CultivationSettlements;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSiting;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSpreadPlacement;
import com.iafenvoy.mxt.sect.world.structure.sect.SectLocate;
import com.iafenvoy.mxt.sect.world.structure.sect.SectPlacement;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.datafixers.util.Pair;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.*;
import java.util.function.Function;

/**
 * Routes supported structure searches through Sect's placement rules, including linked outer districts.
 */
@Mixin(ChunkGenerator.class)
public abstract class ChunkGeneratorMixin {
    @ModifyExpressionValue(method = "createStructures", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/ChunkGeneratorStructureState;possibleStructureSets()Ljava/util/List;"))
    private List<Holder<StructureSet>> sect$filterCultivationStructureSets(List<Holder<StructureSet>> sets,
                                                                           @Local(argsOnly = true) ChunkGeneratorStructureState state, @Local(argsOnly = true) ChunkAccess chunk) {
        if (!((Object) this instanceof CultivationRealmChunkGenerator)) return sets;
        if (!CultivationSiting.permitsNaturalStructure(state.getLevelSeed(), chunk.getPos(),
                CultivationRealmTerrain.plan(state.randomState().sampler()))) return List.of();
        return sets.stream().filter(set -> !CultivationSettlements.managed(set)).toList();
    }

    // Use the same generation settings for feature ordering, decoration and vanilla biome filters.
    @ModifyVariable(method = "<init>(Lnet/minecraft/world/level/biome/BiomeSource;Ljava/util/function/Function;)V",
            at = @At("HEAD"), argsOnly = true)
    private static Function<Holder<Biome>, BiomeGenerationSettings> sect$cultivationFeatures(
            Function<Holder<Biome>, BiomeGenerationSettings> settings, BiomeSource source) {
        return source instanceof CultivationRealmBiomeSource cultivation ? cultivation.withCultivationFeatures(settings) : settings;
    }

    @Shadow
    private static @Nullable Pair<BlockPos, Holder<Structure>> getStructureGeneratingAt(Set<Holder<Structure>> structures, LevelReader level, StructureManager structureManager, boolean createReference, StructurePlacement config, ChunkPos chunkTarget) {
        throw new AssertionError();
    }

    @Inject(method = "findNearestMapStructure", at = @At("HEAD"), cancellable = true)
    private void sect$locateNearest(ServerLevel level, HolderSet<Structure> wantedStructures, BlockPos pos, int maxSearchRadius, boolean createReference, CallbackInfoReturnable<Pair<BlockPos, Holder<Structure>>> callback) {
        if (createReference || maxSearchRadius < 0 || SharedConstants.DEBUG_DISABLE_FEATURES || wantedStructures.size() == 0 || wantedStructures.stream().anyMatch(holder -> !SectLocate.supports(holder.value())))
            return;

        ChunkGeneratorStructureState state = level.getChunkSource().getGeneratorState();
        Map<RandomSpreadStructurePlacement, Set<Holder<Structure>>> placements = new LinkedHashMap<>();
        for (Holder<Structure> holder : wantedStructures)
            for (StructurePlacement placement : state.getPlacementsForStructure(holder)) {
                if (!(placement instanceof RandomSpreadStructurePlacement spread)
                        || !(spread instanceof SectPlacement || spread instanceof CultivationSpreadPlacement)
                        && spread.getClass() != RandomSpreadStructurePlacement.class)
                    return;
                if (spread instanceof CultivationSpreadPlacement && !CultivationSpreadPlacement.isCultivation(state))
                    continue;
                placements.computeIfAbsent(spread, ignored -> new LinkedHashSet<>()).add(holder);
            }

        StructureManager manager = level.structureManager();
        callback.setReturnValue(SectLocate.findNearest(level, placements, pos, maxSearchRadius, (structures, placement, chunk) -> getStructureGeneratingAt(structures, level, manager, false, placement, chunk)));
    }

    @Inject(method = "getNearestGeneratedStructure(Ljava/util/Set;Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/world/level/StructureManager;IIIZJLnet/minecraft/world/level/levelgen/structure/placement/RandomSpreadStructurePlacement;)Lcom/mojang/datafixers/util/Pair;", at = @At("HEAD"), cancellable = true)
    private static void sect$locateLinkedPlacement(Set<Holder<Structure>> structures, LevelReader level, StructureManager structureManager, int chunkOriginX, int chunkOriginZ, int radius, boolean createReference, long seed, RandomSpreadStructurePlacement config, CallbackInfoReturnable<Pair<BlockPos, Holder<Structure>>> callback) {
        if (!(level instanceof ServerLevel server)) return;
        if (config instanceof CultivationSpreadPlacement && !CultivationSpreadPlacement.isCultivation(server.getChunkSource().getGeneratorState())) {
            callback.setReturnValue(null);
            return;
        }
        if (!(config instanceof SectPlacement sect)) return;
        // Vanilla still uses this ring search for mixed targets and searches that record references.
        callback.setReturnValue(SectLocate.findInRing(server, sect, structures, new ChunkPos(chunkOriginX, chunkOriginZ), radius, (targets, rule, chunk) -> getStructureGeneratingAt(targets, level, structureManager, createReference, rule, chunk)));
    }
}
