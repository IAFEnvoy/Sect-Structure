package com.iafenvoy.mxt.sect.world.site;

import com.iafenvoy.mxt.sect.Sect;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public record RuinSkin(long seed, Optional<RuinProfile> profile) {
    public static final RuinSkin NORMAL = new RuinSkin(0, Optional.empty());
    public static final Codec<RuinSkin> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.LONG.fieldOf("seed").forGetter(RuinSkin::seed),
            RuinProfile.CODEC.optionalFieldOf("profile").forGetter(RuinSkin::profile)
    ).apply(i, RuinSkin::new));
    private static final ScopedValue<RuinSkin> ACTIVE = ScopedValue.newInstance();
    private static final TagKey<Block> PROTECTED = TagKey.create(Registries.BLOCK, Sect.id("ruin_protected"));
    private static final TagKey<Block> EAVES = TagKey.create(Registries.BLOCK, Sect.id("ruin_eaves"));

    public interface Start {
        void sect$skin(RuinSkin skin);
    }

    public static boolean omitLight(BlockState state) {
        return ACTIVE.isBound() && ACTIVE.get().profile.map(RuinProfile::extinguish).orElse(false) && !state.is(PROTECTED);
    }

    public void place(Runnable placement) {
        if (this.profile.isEmpty() && !ACTIVE.isBound()) placement.run();
        else ScopedValue.where(ACTIVE, this).run(placement);
    }

    // Work only on the result of the template processors. Never mutate the shared template or its NBT.
    public static List<StructureBlockInfo> decorate(List<StructureBlockInfo> blocks) {
        if (!ACTIVE.isBound() || ACTIVE.get().profile.isEmpty()) return blocks;
        RuinSkin skin = ACTIVE.get();
        RuinProfile profile = skin.profile.orElseThrow();
        List<StructureBlockInfo> result = new ArrayList<>(blocks.size());
        for (StructureBlockInfo info : blocks) {
            BlockState state = info.state();
            BlockState next = info.nbt() == null ? skin.age(info.pos(), state, profile) : state;
            result.add(next == state ? info : new StructureBlockInfo(info.pos(), next, null));
        }
        return result;
    }

    private BlockState age(BlockPos pos, BlockState state, RuinProfile p) {
        if (state.isAir() || state.hasBlockEntity() || !state.getFluidState().isEmpty() || state.is(PROTECTED))
            return state;
        if (p.extinguish()) {
            if (state.is(Blocks.LANTERN) || state.is(Blocks.SOUL_LANTERN) || state.is(Blocks.TORCH)
                    || state.is(Blocks.WALL_TORCH)) return Blocks.AIR.defaultBlockState();
            if (state.is(Blocks.OCHRE_FROGLIGHT)) return Blocks.POLISHED_ANDESITE.defaultBlockState();
            if (state.hasProperty(BlockStateProperties.LIT)) return state.setValue(BlockStateProperties.LIT, false);
        }
        // Shared three-block cells produce contiguous chips along ornamental eaves only.
        long patch = BlockPos.asLong(Math.floorDiv(pos.getX(), 3), Math.floorDiv(pos.getY(), 4), Math.floorDiv(pos.getZ(), 3));
        if (state.is(EAVES) && this.roll(patch) < p.collapse()) return Blocks.AIR.defaultBlockState();
        if (this.roll(pos.asLong() ^ 0x6597adf3L) >= p.weathering()) return state;
        boolean moss = this.roll(patch ^ 0x528d723bL) < p.moss();
        if (state.is(Blocks.STONE_BRICKS))
            return (moss ? Blocks.MOSSY_STONE_BRICKS : Blocks.CRACKED_STONE_BRICKS).defaultBlockState();
        if (state.is(Blocks.POLISHED_ANDESITE))
            return (moss ? Blocks.MOSSY_COBBLESTONE : Blocks.ANDESITE).defaultBlockState();
        if (state.is(Blocks.DARK_OAK_PLANKS)) return p.timber().block.defaultBlockState();
        if (state.is(Blocks.STONE_BRICK_STAIRS) && moss) return Blocks.MOSSY_STONE_BRICK_STAIRS.withPropertiesOf(state);
        return state;
    }

    private double roll(long key) {
        return (HashCommon.murmurHash3(this.seed ^ key) >>> 11) * 0x1.0p-53;
    }
}
