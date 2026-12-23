package com.iafenvoy.mxt.sect.mixin;

import com.iafenvoy.mxt.sect.registry.tag.SectStructureTags;
import com.iafenvoy.mxt.sect.world.site.RuinSkin;
import com.iafenvoy.mxt.sect.world.structure.StructureProtection;
import com.iafenvoy.mxt.sect.world.structure.StructureSnow;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(StructureStart.class)
public abstract class StructureStartMixin implements RuinSkin.Start {
    @Unique
    private volatile RuinSkin sect$appearance = RuinSkin.NORMAL;

    @Override
    public void sect$skin(RuinSkin skin) {
        this.sect$appearance = skin;
    }

    @Inject(method = "createTag", at = @At("RETURN"))
    private void sect$saveSkin(StructurePieceSerializationContext context, ChunkPos pos, CallbackInfoReturnable<CompoundTag> result) {
        if (this.sect$appearance.profile().isPresent()) result.getReturnValue().put("sect:ruin",
                RuinSkin.CODEC.encodeStart(NbtOps.INSTANCE, this.sect$appearance).getOrThrow());
    }

    @Inject(method = "loadStaticStart", at = @At("RETURN"))
    private static void sect$loadSkin(StructurePieceSerializationContext context, CompoundTag tag, long seed,
                                      CallbackInfoReturnable<StructureStart> result) {
        StructureStart start = result.getReturnValue();
        if (start == null || !start.isValid() || !tag.contains("sect:ruin")) return;
        tag.getCompound("sect:ruin").flatMap(data -> RuinSkin.CODEC.parse(NbtOps.INSTANCE, data).result())
                .ifPresent(skin -> ((RuinSkin.Start) (Object) start).sect$skin(skin));
    }

    @WrapMethod(method = "placeInChunk")
    private void sect$prepareSnowFreeSurfaces(WorldGenLevel level, StructureManager structureManager, ChunkGenerator generator, RandomSource random, BoundingBox chunkBB, ChunkPos chunkPos, Operation<Void> original) {
        Structure structure = ((StructureStart) (Object) this).getStructure();
        Runnable placement = () -> original.call(level, structureManager, generator, random, chunkBB, chunkPos);
        if (level instanceof WorldGenRegion region && StructureProtection.applies(region) && level.registryAccess().lookupOrThrow(Registries.STRUCTURE).wrapAsHolder(structure).is(SectStructureTags.PREVENT_SNOW))
            StructureSnow.place(region, () -> this.sect$appearance.place(placement));
        else this.sect$appearance.place(placement);
    }
}
