package com.iafenvoy.mxt.sect.mixin;

import com.iafenvoy.mxt.sect.registry.tag.SectStructureTags;
import com.iafenvoy.mxt.sect.world.structure.StructureProtection;
import com.iafenvoy.mxt.sect.world.structure.StructureSnow;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(StructureStart.class)
public abstract class StructureStartMixin {
    @WrapMethod(method = "placeInChunk")
    private void sect$prepareSnowFreeSurfaces(WorldGenLevel level, StructureManager structureManager, ChunkGenerator generator, RandomSource random, BoundingBox chunkBB, ChunkPos chunkPos, Operation<Void> original) {
        Structure structure = ((StructureStart) (Object) this).getStructure();
        if (level instanceof WorldGenRegion region && StructureProtection.applies(region)
                && level.registryAccess().lookupOrThrow(Registries.STRUCTURE).wrapAsHolder(structure).is(SectStructureTags.PREVENT_SNOW))
            StructureSnow.place(region, () -> original.call(level, structureManager, generator, random, chunkBB, chunkPos));
        else original.call(level, structureManager, generator, random, chunkBB, chunkPos);
    }
}
