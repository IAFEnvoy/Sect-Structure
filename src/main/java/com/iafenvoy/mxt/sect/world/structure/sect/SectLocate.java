package com.iafenvoy.mxt.sect.world.structure.sect;

import com.iafenvoy.mxt.sect.world.structure.county.CityStructure;
import com.iafenvoy.mxt.sect.world.structure.sect.SectPlacementLinks.Link;
import com.mojang.datafixers.util.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import org.jspecify.annotations.Nullable;

import java.util.Comparator;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

public final class SectLocate {
    private SectLocate() {
    }

    public static boolean supports(Structure structure) {
        return structure instanceof SectJigsawStructure || structure instanceof LargeSectStructure || structure instanceof CityStructure;
    }

    public static @Nullable Pair<BlockPos, Holder<Structure>> findNearest(ServerLevel level, Map<RandomSpreadStructurePlacement, Set<Holder<Structure>>> placements, BlockPos origin, int maxRadius, StartCheck check) {
        Candidates candidates = new Candidates(level, origin, maxRadius);
        placements.forEach((placement, structures) -> candidates.addRing(placement, structures, 0));
        for (Start start; (start = candidates.next()) != null; ) {
            Pair<BlockPos, Holder<Structure>> found = check.at(start.structures(), start.placement(), start.chunk());
            if (found != null) return found;
        }
        return null;
    }

    @FunctionalInterface
    public interface StartCheck {
        @Nullable Pair<BlockPos, Holder<Structure>> at(Set<Holder<Structure>> structures, RandomSpreadStructurePlacement placement, ChunkPos chunk);
    }

    private sealed interface Target {
        double distance();
    }

    private record Ring(RandomSpreadStructurePlacement placement, Set<Holder<Structure>> structures,
                        @Nullable Link link,
                        int radius, double distance) implements Target {
        int spacing() {
            return this.link == null ? this.placement.spacing() : this.link.activeSpacing();
        }
    }

    private record DistrictRoot(SectPlacement placement, Set<Holder<Structure>> structures, ChunkPos chunk,
                                double distance) implements Target {
    }

    private record Start(RandomSpreadStructurePlacement placement, Set<Holder<Structure>> structures, ChunkPos chunk,
                         double distance) implements Target {
    }

    private static final class Candidates {
        private final PriorityQueue<Target> pending = new PriorityQueue<>(Comparator.comparingDouble(Target::distance));
        private final ServerLevel level;
        private final long seed;
        private final BlockPos origin;
        private final ChunkPos originChunk;
        private final int maxRadius;
        private final SectPlacementLinks links;

        private Candidates(ServerLevel level, BlockPos origin, int maxRadius) {
            this.level = level;
            this.seed = level.getChunkSource().getGeneratorState().getLevelSeed();
            this.origin = origin;
            this.originChunk = ChunkPos.containing(origin);
            this.maxRadius = maxRadius;
            this.links = SectPlacementLinks.get(level.registryAccess(), level.getChunkSource().randomState());
        }

        private void addRing(RandomSpreadStructurePlacement placement, Set<Holder<Structure>> structures, int radius) {
            Link link = placement instanceof SectPlacement sect ? this.links.forPlacement(sect) : null;
            if (placement instanceof SectPlacement && link == null) return;
            this.pending.add(new Ring(placement, structures, link, radius, 0));
        }

        private @Nullable Start next() {
            // A ring or root enters the queue at its lower bound, so a concrete start is checked only when no closer candidate remains hidden.
            for (Target target; (target = this.pending.poll()) != null; ) {
                switch (target) {
                    case Start start -> {
                        return start;
                    }
                    case Ring ring -> this.expand(ring);
                    case DistrictRoot district -> {
                        for (ChunkPos start : district.placement().districtStartsAt(this.level, this.seed, district.chunk())) {
                            this.pending.add(new Start(district.placement(), district.structures(), start,
                                    district.placement().getLocatePos(start).distSqr(this.origin)));
                        }
                    }
                }
            }
            return null;
        }

        private void expand(Ring ring) {
            int radius = ring.radius();
            int spacing = ring.spacing();
            int firstZ = this.originChunk.z() - radius * spacing;
            int lastZ = this.originChunk.z() + radius * spacing;
            for (int x = -radius; x <= radius; x++) {
                int chunkX = this.originChunk.x() + x * spacing;
                if (Math.abs(x) == radius)
                    for (int chunkZ = firstZ; chunkZ <= lastZ; chunkZ += spacing)
                        this.add(ring, chunkX, chunkZ);
                else {
                    this.add(ring, chunkX, firstZ);
                    this.add(ring, chunkX, lastZ);
                }
            }
            if (radius < this.maxRadius) {
                this.pending.add(new Ring(ring.placement(), ring.structures(), ring.link(), radius + 1, this.ringLowerBound(ring, radius + 1)));
            }
        }

        private void add(Ring ring, int x, int z) {
            ChunkPos chunk = ring.link() == null ? ring.placement().getPotentialStructureChunk(this.seed, x, z) : ring.link().rootInActiveCell(this.seed, x, z);
            BlockPos position = ring.placement().getLocatePos(chunk);
            if (ring.placement() instanceof SectPlacement sect && sect.isDistrict()) {
                int reach = ring.link() == null ? sect.districtReachBlocks() : ring.link().reach();
                double dx = Math.max(0, Math.abs((long) this.origin.getX() - position.getX()) - reach);
                double dz = Math.max(0, Math.abs((long) this.origin.getZ() - position.getZ()) - reach);
                this.pending.add(new DistrictRoot(sect, ring.structures(), chunk, dx * dx + dz * dz));
                return;
            }
            this.pending.add(new Start(ring.placement(), ring.structures(), chunk, position.distSqr(this.origin)));
        }

        private double ringLowerBound(Ring ring, int radius) {
            long width = 16L * ring.spacing();
            long x = Math.floorDiv(this.originChunk.x(), ring.spacing()) * width;
            long z = Math.floorDiv(this.originChunk.z(), ring.spacing()) * width;
            BlockPos offset = ring.placement().getLocatePos(new ChunkPos(0, 0));
            double fromX = (long) this.origin.getX() - offset.getX() - x;
            double fromZ = (long) this.origin.getZ() - offset.getZ() - z;
            long inner = (radius - 1L) * width;
            long outer = radius * width;
            int reach = ring.placement() instanceof SectPlacement sect && sect.isDistrict()
                    ? ring.link() == null ? sect.districtReachBlocks() : ring.link().reach() : 0;
            double nearest = Math.max(0, Math.min(Math.min(fromX + inner + 1, outer - fromX), Math.min(fromZ + inner + 1, outer - fromZ)) - reach);
            return nearest * nearest;
        }
    }

}
