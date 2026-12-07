package com.iafenvoy.mxt.sect.mixin.structure;

import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSiting;
import com.iafenvoy.mxt.sect.world.structure.sect.SectLocate;
import com.iafenvoy.mxt.sect.world.structure.sect.SectRetreatPiece;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.longs.Long2BooleanMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.SharedConstants;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureCheck;
import net.minecraft.world.level.levelgen.structure.StructureCheckResult;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * Checks that Sect structure starts have a buildable layout and avoids loading chunks for eligible locate results.
 */
@Mixin(StructureCheck.class)
public abstract class StructureCheckMixin {
    @Shadow
    @Final
    private LevelHeightAccessor heightAccessor;
    @Shadow
    @Final
    private Map<Structure, Long2BooleanMap> featureChecks;
    @Shadow
    @Final
    private Long2ObjectMap<Object2IntMap<Structure>> loadedChunks;

    @Shadow
    @Final
    private RegistryAccess registryAccess;

    @ModifyReturnValue(method = "loadStructures", at = @At("RETURN"))
    private Object2IntMap<Structure> sect$ignoreLegacyRetreatTags(Object2IntMap<Structure> result, CompoundTag chunkTag) {
        if (result == null || result.isEmpty()) return result;
        Registry<Structure> registry = this.registryAccess.lookupOrThrow(Registries.STRUCTURE);
        chunkTag.getCompoundOrEmpty("structures").getCompoundOrEmpty("starts").forEach((key, tag) -> {
            Identifier id = Identifier.tryParse(key);
            if (id != null && tag.asCompound().filter(SectRetreatPiece::isLegacyStart).isPresent())
                result.removeInt(registry.getValue(id));
        });
        return result;
    }

    @WrapOperation(method = "onStructureLoad", at = @At(value = "INVOKE",
            target = "Ljava/util/Map;forEach(Ljava/util/function/BiConsumer;)V"))
    private void sect$ignoreLoadedRetreats(Map<Structure, StructureStart> starts,
                                           BiConsumer<Structure, StructureStart> visitor, Operation<Void> original) {
        BiConsumer<Structure, StructureStart> visibleStarts = (structure, start) -> {
            if (!SectRetreatPiece.isLegacyStart(start)) visitor.accept(structure, start);
        };
        original.call(starts, visibleStarts);
    }

    @WrapOperation(method = "canCreateStructure", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/structure/Structure;findValidGenerationPoint(Lnet/minecraft/world/level/levelgen/structure/Structure$GenerationContext;)Ljava/util/Optional;"))
    private Optional<Structure.GenerationStub> sect$verifyJigsawLayout(Structure structure, Structure.GenerationContext context, Operation<Optional<Structure.GenerationStub>> find) {
        if (!SectLocate.supports(structure))
            return CultivationSiting.permitsNaturalStructure(context) ? find.call(structure, context) : Optional.empty();
        // A prefetched result can satisfy the check before vanilla computes the layout again.
        Long2BooleanMap known = this.featureChecks.get(structure);
        return SectLocate.verify(structure, context, () -> find.call(structure, context), chunk -> this.loadedChunks.containsKey(chunk.pack()) || known != null && known.containsKey(chunk.pack()));
    }

    @ModifyExpressionValue(method = "checkStart", at = @At(value = "FIELD", opcode = Opcodes.GETSTATIC, target = "Lnet/minecraft/world/level/levelgen/structure/StructureCheckResult;CHUNK_LOAD_NEEDED:Lnet/minecraft/world/level/levelgen/structure/StructureCheckResult;"))
    private StructureCheckResult sect$locateVerifiedStart(StructureCheckResult result, ChunkPos pos, Structure structure, StructurePlacement placement, boolean requireUnreferenced) {
        if (result != StructureCheckResult.CHUNK_LOAD_NEEDED || !SectLocate.supports(structure) || requireUnreferenced || SharedConstants.DEBUG_DISABLE_STRUCTURES || !(this.heightAccessor instanceof ServerLevel level) || !level.structureManager().shouldGenerateStructures())
            return result;
        ChunkGeneratorStructureState state = level.getChunkSource().getGeneratorState();
        // A verified start can skip the load when the placement can only select this structure.
        if (placement.isStructureChunk(state, pos.x(), pos.z()) && state.possibleStructureSets().stream().anyMatch(set ->
                set.value().placement() == placement && set.value().structures().size() == 1 && set.value().structures().getFirst().structure().value() == structure))
            return StructureCheckResult.START_PRESENT;
        return result;
    }
}
