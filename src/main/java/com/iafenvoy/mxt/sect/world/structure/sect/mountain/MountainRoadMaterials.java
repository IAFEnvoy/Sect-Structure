package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.registry.SectResourceKeys;
import com.iafenvoy.mxt.sect.world.MaterialSet;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.RegistryFixedCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The primary structure's material set references, shared by all its districts.
 */
public record MountainRoadMaterials(Holder<MaterialSet> road, Holder<MaterialSet> bridge) {
    private static final Codec<Holder<MaterialSet>> MATERIAL = RegistryFixedCodec.create(SectResourceKeys.MATERIAL_SET);
    public static final Codec<MountainRoadMaterials> CODEC = RecordCodecBuilder.create(i -> i.group(
            MATERIAL.fieldOf("road").forGetter(MountainRoadMaterials::road),
            MATERIAL.fieldOf("bridge").forGetter(MountainRoadMaterials::bridge)
    ).apply(i, MountainRoadMaterials::new));

    public static MountainRoadMaterials defaults(RegistryAccess access) {
        Registry<MaterialSet> registry = access.lookupOrThrow(SectResourceKeys.MATERIAL_SET);
        return new MountainRoadMaterials(registry.getOrThrow(ResourceKey.create(SectResourceKeys.MATERIAL_SET, Sect.id("weathered_stone"))), registry.getOrThrow(ResourceKey.create(SectResourceKeys.MATERIAL_SET, Sect.id("spruce"))));
    }

    BlockState trail() {
        MaterialSet set = this.road.value();
        // A weathered tread must have a full-height top to meet a half-block step.
        for (Block block : set.weatheredBlocks().reversed()) {
            BlockState state = block.defaultBlockState();
            if (state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) return state;
        }
        return set.block().defaultBlockState();
    }
}
