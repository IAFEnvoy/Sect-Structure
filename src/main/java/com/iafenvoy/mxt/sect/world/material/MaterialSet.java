package com.iafenvoy.mxt.sect.world.material;

import com.iafenvoy.mxt.sect.Sect;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

public record MaterialSet(Block pillar, Block block, Block slab, Block stairs, Block fence,
                          List<Block> weatheredBlocks) {
    public static final ResourceKey<Registry<MaterialSet>> REGISTRY = ResourceKey.createRegistryKey(Sect.id("material_set"));
    private static final Codec<Block> BLOCK = BuiltInRegistries.BLOCK.byNameCodec();
    public static final Codec<MaterialSet> CODEC = RecordCodecBuilder.<MaterialSet>create(instance -> instance.group(
            BLOCK.fieldOf("pillar").forGetter(MaterialSet::pillar),
            BLOCK.fieldOf("block").forGetter(MaterialSet::block),
            BLOCK.fieldOf("slab").forGetter(MaterialSet::slab),
            BLOCK.fieldOf("stairs").forGetter(MaterialSet::stairs),
            BLOCK.optionalFieldOf("fence", Blocks.DARK_OAK_FENCE).forGetter(MaterialSet::fence),
            BLOCK.listOf(0, 16).optionalFieldOf("weathered_blocks", List.of()).forGetter(MaterialSet::weatheredBlocks)
    ).apply(instance, MaterialSet::new)).validate(MaterialSet::validate);

    private DataResult<MaterialSet> validate() {
        if (!(this.slab instanceof SlabBlock)) return DataResult.error(() -> "Material set slab must be a slab block");
        if (!(this.stairs instanceof StairBlock))
            return DataResult.error(() -> "Material set stairs must be a stair block");
        if (!(this.fence instanceof FenceBlock))
            return DataResult.error(() -> "Material set fence must be a fence block");
        if (!usable(this.pillar) || !usable(this.block) || this.weatheredBlocks.stream().anyMatch(block -> !usable(block)))
            return DataResult.error(() -> "Material set paving and pillars must be solid materials");
        return DataResult.success(this);
    }

    private static boolean usable(Block block) {
        BlockState state = block.defaultBlockState();
        return !state.isAir() && state.getFluidState().isEmpty() && state.blocksMotion();
    }
}
