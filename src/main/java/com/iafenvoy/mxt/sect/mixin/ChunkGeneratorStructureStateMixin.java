package com.iafenvoy.mxt.sect.mixin;

import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmBiomeSource;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoadStructure;
import com.iafenvoy.mxt.sect.world.structure.sect.SectLocate;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

@Mixin(ChunkGeneratorStructureState.class)
public abstract class ChunkGeneratorStructureStateMixin {
    @Shadow
    @Final
    @Mutable
    private List<Holder<StructureSet>> possibleStructureSets;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void sect$limitStartsToCultivation(RandomState randomState, BiomeSource biomeSource, long levelSeed, long concentricRingsSeed, List<Holder<StructureSet>> possibleStructureSets, CallbackInfo ci) {
        if (biomeSource instanceof CultivationRealmBiomeSource && randomState.sampler().continentalness() instanceof CultivationRealmTerrain)
            return;
        List<Holder<StructureSet>> allowed = new ArrayList<>(possibleStructureSets.size());
        for (Holder<StructureSet> holder : possibleStructureSets) {
            StructureSet set = holder.value();
            List<StructureSet.StructureSelectionEntry> entries = set.structures().stream()
                    .filter(entry -> !SectLocate.supports(entry.structure().value()) && !(entry.structure().value() instanceof CountyRoadStructure))
                    .toList();
            if (entries.size() == set.structures().size()) allowed.add(holder);
            else if (!entries.isEmpty()) allowed.add(Holder.direct(new StructureSet(entries, set.placement())));
        }
        this.possibleStructureSets = List.copyOf(allowed);
    }
}
