package com.iafenvoy.mxt.sect.world.road;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadSegment;
import com.iafenvoy.mxt.sect.world.material.MaterialSet;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Comparator;
import java.util.List;

/**
 * Palette templates for the horizontal surface and the matching half-height treads.
 */
public record CountyRoadPalette(List<Block> paving, List<Block> steps) {
    public static final ResourceKey<Registry<CountyRoadPalette>> REGISTRY = ResourceKey.createRegistryKey(Sect.id("county_road_palette"));
    private static final ResourceKey<CountyRoadPalette> WEATHERED = ResourceKey.create(REGISTRY, Sect.id("weathered_stone"));
    public static final Codec<CountyRoadPalette> CODEC = RecordCodecBuilder.<CountyRoadPalette>create(i -> i.group(
            BuiltInRegistries.BLOCK.byNameCodec().listOf(4, 4).fieldOf("paving").forGetter(CountyRoadPalette::paving),
            BuiltInRegistries.BLOCK.byNameCodec().listOf(3, 3).fieldOf("steps").forGetter(CountyRoadPalette::steps)
    ).apply(i, CountyRoadPalette::new)).validate(palette -> palette.steps().stream().allMatch(SlabBlock.class::isInstance)
            ? DataResult.success(palette) : DataResult.error(() -> "County road steps must be slabs"));

    private static final CountyRoadPalette DEFAULT = new CountyRoadPalette(
            List.of(Blocks.STONE_BRICKS, Blocks.CRACKED_STONE_BRICKS, Blocks.COBBLESTONE, Blocks.DIRT_PATH),
            List.of(Blocks.STONE_BRICK_SLAB, Blocks.COBBLESTONE_SLAB, Blocks.ANDESITE_SLAB));

    record Styles(CountyRoadPalette gate, List<CountyRoadPalette> styles) {
    }

    static Styles styles(RegistryAccess registries) {
        Registry<CountyRoadPalette> registry = registries.lookupOrThrow(REGISTRY);
        List<CountyRoadPalette> styles = registry.listElements().sorted(Comparator.comparing(holder -> holder.key().identifier()))
                .map(Holder::value).toList();
        return new Styles(registry.get(WEATHERED).map(Holder::value).orElse(DEFAULT),
                styles.isEmpty() ? List.of(DEFAULT) : styles);
    }

    static BlockState surface(Styles styles, long seed, SectStairway.CountyRoute road, BlockPos pos, boolean step) {
        int x = pos.getX(), z = pos.getZ();
        boolean gate = !road.segments().isEmpty() && nearRouteEnd(road.segments(), x, z);
        long key = HashCommon.murmurHash3(seed ^ road.county() ^ Long.rotateLeft(road.destination(), 19));
        double patch = field(key, x, z, 27), wear = field(seed, x, z, 6);
        CountyRoadPalette palette = gate ? styles.gate : styles.styles.get(Math.min(styles.styles.size() - 1, (int) (patch * styles.styles.size())));
        double detail = .8 * wear + .2 * noise(seed ^ 0x51a2fa78ed9c66ebL, x, z);
        if (step) return palette.steps.get(detail < .33 ? 0 : detail < .67 ? 1 : 2).defaultBlockState();
        return palette.paving.get(detail < .26 ? 0 : detail < .50 ? 1 : detail < .74 ? 2 : 3).defaultBlockState();
    }

    private static boolean nearRouteEnd(List<AtlasRoadSegment> segments, int x, int z) {
        AtlasRoadSegment first = segments.getFirst(), last = segments.getLast();
        return Math.max(Math.abs(x - first.fromX()), Math.abs(z - first.fromZ())) < 8
                || Math.max(Math.abs(x - last.toX()), Math.abs(z - last.toZ())) < 8;
    }

    static BlockState surface(MaterialSet material, long seed, BlockPos pos) {
        List<Block> weathered = material.weatheredBlocks();
        if (weathered.isEmpty()) return material.block().defaultBlockState();
        int x = pos.getX(), z = pos.getZ();
        double wear = .8 * field(seed, x, z, 6) + .2 * noise(seed ^ 0x51a2fa78ed9c66ebL, x, z);
        if (wear < .54) return material.block().defaultBlockState();
        int choice = Math.min(weathered.size() - 1, (int) ((wear - .54) / .46 * weathered.size()));
        return weathered.get(choice).defaultBlockState();
    }

    private static double field(long seed, int x, int z, int size) {
        int gx = Math.floorDiv(x, size), gz = Math.floorDiv(z, size);
        double a = (double) Math.floorMod(x, size) / size, b = (double) Math.floorMod(z, size) / size;
        double leftTop = noise(seed, gx, gz), leftBottom = noise(seed, gx, gz + 1);
        double top = Math.fma(a, noise(seed, gx + 1, gz) - leftTop, leftTop);
        double bottom = Math.fma(a, noise(seed, gx + 1, gz + 1) - leftBottom, leftBottom);
        return Math.fma(b, bottom - top, top);
    }

    private static double noise(long seed, int x, int z) {
        long hash = HashCommon.murmurHash3(seed ^ ((long) x << 32) ^ Integer.toUnsignedLong(z));
        return (hash >>> 11) * 0x1.0p-53;
    }
}
