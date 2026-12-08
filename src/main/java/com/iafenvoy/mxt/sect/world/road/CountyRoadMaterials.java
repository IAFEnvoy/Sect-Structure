package com.iafenvoy.mxt.sect.world.road;

import com.iafenvoy.mxt.sect.registry.tag.SectMaterialSetTags.Use;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan.Theme;
import com.iafenvoy.mxt.sect.world.material.MaterialSet;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.*;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import org.jspecify.annotations.Nullable;

import java.util.Comparator;
import java.util.List;

public record CountyRoadMaterials(Identifier road, Identifier timber, List<Dock> docks) {
    public static final Codec<CountyRoadMaterials> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Identifier.CODEC.fieldOf("road").forGetter(CountyRoadMaterials::road),
            Identifier.CODEC.fieldOf("timber").forGetter(CountyRoadMaterials::timber),
            Dock.CODEC.listOf(0, 512).optionalFieldOf("docks", List.of()).forGetter(CountyRoadMaterials::docks)
    ).apply(instance, CountyRoadMaterials::new));

    public record Dock(BlockPos landing, Direction outward, int length, Identifier material) {
        private static final Codec<Direction> HORIZONTAL = Direction.CODEC.validate(direction -> direction.getAxis().isHorizontal()
                ? DataResult.success(direction) : DataResult.error(() -> "A dock must face horizontally"));
        private static final Codec<Dock> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                BlockPos.CODEC.fieldOf("landing").forGetter(Dock::landing),
                HORIZONTAL.fieldOf("outward").forGetter(Dock::outward),
                Codec.intRange(2, CountyDock.MAX_REACH).fieldOf("length").forGetter(Dock::length),
                Identifier.CODEC.fieldOf("material").forGetter(Dock::material)
        ).apply(instance, Dock::new));

        public static Dock between(BlockPos landing, BlockPos end, Identifier material) {
            int dx = end.getX() - landing.getX(), dz = end.getZ() - landing.getZ();
            Direction outward = dx == 0 ? Direction.fromAxisAndDirection(Direction.Axis.Z, sign(dz))
                    : Direction.fromAxisAndDirection(Direction.Axis.X, sign(dx));
            return new Dock(landing, outward, Math.abs(dx) + Math.abs(dz), material);
        }

        private static Direction.AxisDirection sign(int offset) {
            return offset < 0 ? Direction.AxisDirection.NEGATIVE : Direction.AxisDirection.POSITIVE;
        }

        boolean contains(int x, int z) {
            int dx = x - this.landing.getX(), dz = z - this.landing.getZ();
            int row = dx * this.outward.getStepX() + dz * this.outward.getStepZ();
            int lane = dx * this.outward.getStepZ() - dz * this.outward.getStepX();
            return row >= 1 && row <= this.length && Math.abs(lane) <= CountyDock.HALF_WIDTH;
        }
    }

    public static Identifier choose(RegistryAccess access, Use use, @Nullable Theme theme, long seed) {
        Registry<MaterialSet> registry = access.lookupOrThrow(MaterialSet.REGISTRY);
        List<Identifier> candidates = registry.get(use.tag(theme)).stream().flatMap(HolderSet.ListBacked::stream)
                .flatMap(holder -> holder.unwrapKey().stream()).map(ResourceKey::identifier)
                .sorted(Comparator.naturalOrder()).toList();
        return candidates.isEmpty() ? use.fallback()
                : candidates.get(Math.floorMod(HashCommon.murmurHash3(seed ^ use.ordinal()), candidates.size()));
    }

    public static CountyRoadMaterials forChunk(RegistryAccess access, CultivationRealmPlan geography, ChunkPos chunk, long seed) {
        int x = chunk.getMiddleBlockX(), z = chunk.getMiddleBlockZ();
        Theme theme = geography.themeAt(x, z);
        CultivationRealmPlan.DomainCenter domain = geography.domainCenterAt(x, z);
        long key = domain == null ? seed : seed ^ domain.x() ^ Long.rotateLeft(domain.z(), 32);
        return new CountyRoadMaterials(choose(access, Use.ROAD, theme, key), choose(access, Use.BRIDGE, theme, key), List.of());
    }

    static @Nullable MaterialSet resolve(RegistryAccess access, Identifier id) {
        return access.lookupOrThrow(MaterialSet.REGISTRY).get(id).map(Holder::value).orElse(null);
    }

    Identifier at(int x, int z, boolean dock, boolean elevated) {
        if (dock) {
            for (Dock pier : this.docks)
                if (pier.contains(x, z)) return pier.material();
            return Use.DOCK.fallback();
        }
        return elevated ? this.timber : this.road;
    }
}
