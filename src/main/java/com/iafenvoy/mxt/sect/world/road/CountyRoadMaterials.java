package com.iafenvoy.mxt.sect.world.road;

import com.iafenvoy.mxt.sect.registry.tag.SectMaterialSetTags;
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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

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
            Direction outward = dx == 0 ? Direction.fromAxisAndDirection(Direction.Axis.Z, sign(dz)) : Direction.fromAxisAndDirection(Direction.Axis.X, sign(dx));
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

    public static Identifier choose(RegistryAccess access, SectMaterialSetTags use, @Nullable Theme theme, long seed) {
        Registry<MaterialSet> registry = access.lookupOrThrow(MaterialSet.REGISTRY);
        List<Identifier> candidates = registry.get(use.tag(theme)).stream().flatMap(HolderSet.ListBacked::stream)
                .flatMap(holder -> holder.unwrapKey().stream()).map(ResourceKey::identifier)
                .sorted(Comparator.naturalOrder()).toList();
        return candidates.isEmpty() ? use.fallback() : candidates.get(Math.floorMod(HashCommon.murmurHash3(seed ^ use.ordinal()), candidates.size()));
    }

    public static CountyRoadMaterials forPaving(RegistryAccess access, CultivationRealmPlan geography, ChunkPos chunk,
                                                List<SectStairway.Tread> treads, long seed) {
        Selection site = select(geography, chunk.getMiddleBlockPosition(0), treads, seed);
        return new CountyRoadMaterials(choose(access, SectMaterialSetTags.ROAD, site.theme(), site.seed()),
                choose(access, SectMaterialSetTags.BRIDGE, site.theme(), site.seed()), List.of());
    }

    public static Identifier forBridge(RegistryAccess access, CultivationRealmPlan geography, List<SectStairway.Tread> treads, long seed) {
        Selection site = select(geography, treads.getFirst().position().atY(0), treads, seed);
        return choose(access, SectMaterialSetTags.BRIDGE, site.theme(), site.seed());
    }

    private static Selection select(CultivationRealmPlan geography, BlockPos center, List<SectStairway.Tread> treads, long seed) {
        Set<BlockPos> shoulder = new HashSet<>();
        for (SectStairway.Tread tread : treads) {
            if (tread.dock()) continue;
            BlockPos road = tread.position().atY(0);
            shoulder.add(road);
            for (Direction side : Direction.Plane.HORIZONTAL) shoulder.add(road.relative(side));
        }
        BlockPos sample = center;
        Theme theme = shoulder.isEmpty() ? geography.themeAt(center.getX(), center.getZ()) : null;
        int priority = -1;
        double distance = Double.POSITIVE_INFINITY;
        for (BlockPos point : shoulder) {
            double offset = center.distSqr(point);
            boolean nearer = offset < distance || offset == distance && point.compareTo(sample) < 0;
            if (priority == 2 && !nearer) continue;
            Theme candidate = geography.themeAt(point.getX(), point.getZ());
            int rank = switch (candidate) {
                case TEMPERATE -> 2;
                case FROZEN, DESERT -> 1;
                case FORBIDDEN -> 0;
                case null -> 0;
            };
            if (rank < priority || rank == priority && !nearer) continue;
            priority = rank;
            sample = point;
            theme = candidate;
            distance = offset;
        }
        CultivationRealmPlan.DomainCenter domain = geography.domainCenterAt(sample.getX(), sample.getZ());
        long key = domain == null ? seed : seed ^ domain.x() ^ Long.rotateLeft(domain.z(), 32);
        return new Selection(theme, key);
    }

    private record Selection(@Nullable Theme theme, long seed) {
    }

    static @Nullable MaterialSet resolve(RegistryAccess access, Identifier id) {
        return access.lookupOrThrow(MaterialSet.REGISTRY).get(id).map(Holder::value).orElse(null);
    }

    Identifier at(int x, int z, boolean dock, boolean elevated) {
        if (dock) {
            for (Dock pier : this.docks)
                if (pier.contains(x, z)) return pier.material();
            return SectMaterialSetTags.DOCK.fallback();
        }
        return elevated ? this.timber : this.road;
    }
}
