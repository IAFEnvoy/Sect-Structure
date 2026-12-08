package com.iafenvoy.mxt.sect.world.structure.sect;

import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.structure.CultivationSettlements;
import com.iafenvoy.mxt.sect.world.structure.county.CityStructure;
import com.iafenvoy.mxt.sect.world.structure.sect.SectPlacementLinks.Link;
import com.mojang.datafixers.util.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Util;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class SectLocate {
    private static final int LOOKAHEAD = Math.clamp(Runtime.getRuntime().availableProcessors(), 2, 16);
    private static final ScopedValue<Search> ACTIVE = ScopedValue.newInstance();

    private SectLocate() {
    }

    public static boolean supports(Structure structure) {
        return structure instanceof SectJigsawStructure || structure instanceof LargeSectStructure || structure instanceof CityStructure;
    }

    public static @Nullable Pair<BlockPos, Holder<Structure>> findNearest(ServerLevel level, Map<RandomSpreadStructurePlacement, Set<Holder<Structure>>> placements, BlockPos origin, int maxRadius, StartCheck check) {
        Candidates candidates = new Candidates(level, origin, maxRadius);
        placements.forEach((placement, structures) -> candidates.addRing(placement, structures, 0));
        if (placements.size() == 1) {
            Map.Entry<RandomSpreadStructurePlacement, Set<Holder<Structure>>> entry = placements.entrySet().iterator().next();
            if (entry.getValue().size() == 1 && !isDistrict(entry.getKey())) {
                Search search = new Search(entry.getValue().iterator().next().value(), candidates);
                try {
                    return ScopedValue.where(ACTIVE, search).call(() -> {
                        for (Start start; (start = search.next()) != null; ) {
                            try {
                                Pair<BlockPos, Holder<Structure>> found = check.at(start.structures(), start.placement(), start.chunk());
                                if (found != null) return found;
                            } finally {
                                CompletableFuture<?> skipped = search.checks.remove(start.chunk());
                                if (skipped != null) skipped.cancel(false);
                            }
                        }
                        return null;
                    });
                } finally {
                    search.checks.values().forEach(future -> future.cancel(false));
                }
            }
        }
        return find(candidates, check);
    }

    public static @Nullable Pair<BlockPos, Holder<Structure>> findInRing(ServerLevel level, SectPlacement placement, Set<Holder<Structure>> structures, ChunkPos origin, int radius, StartCheck check) {
        Candidates candidates = new Candidates(level, origin.getMiddleBlockPosition(0), radius);
        candidates.addRing(placement, structures, radius);
        return find(candidates, check);
    }

    private static @Nullable Pair<BlockPos, Holder<Structure>> find(Candidates candidates, StartCheck check) {
        for (Start start; (start = candidates.next()) != null; ) {
            Pair<BlockPos, Holder<Structure>> found = check.at(start.structures(), start.placement(), start.chunk());
            if (found != null) return found;
        }
        return null;
    }

    private static boolean isDistrict(RandomSpreadStructurePlacement placement) {
        return placement instanceof SectPlacement sect && sect.isDistrict();
    }

    public static Optional<Structure.GenerationStub> verify(Structure structure, Structure.GenerationContext context, Supplier<Optional<Structure.GenerationStub>> find, Predicate<ChunkPos> alreadyChecked) {
        if (!supports(structure)) return find.get();
        if (ACTIVE.isBound()) {
            Search search = ACTIVE.get();
            if (search.structure == structure && context.chunkPos().equals(search.current)) {
                return search.check(context, find, alreadyChecked);
            }
        }
        return verifyStart(structure, context, find);
    }

    private static Optional<Structure.GenerationStub> verifyStart(Structure structure, Structure.GenerationContext context,
                                                                  Supplier<Optional<Structure.GenerationStub>> find) {
        if ((structure instanceof CityStructure || structure instanceof SectJigsawStructure) && context.chunkGenerator() instanceof CultivationRealmChunkGenerator realm
                && context.heightAccessor() instanceof ServerLevel level) {
            CultivationSettlements plan = realm.settlements(context.registryAccess(), level.getChunkSource().getGeneratorState());
            Optional<CultivationSettlements.Choice> choice = structure instanceof CityStructure ? plan.county(context.chunkPos(), context.heightAccessor(), context.structureTemplateManager())
                    : plan.sect(structure, context.chunkPos(), context.heightAccessor(), context.structureTemplateManager());
            return choice.map(start -> new Structure.GenerationStub(start.position(), pieces -> start.pieces().pieces().forEach(pieces::addPiece)));
        }
        return fitted(find.get());
    }

    private static Optional<Structure.GenerationStub> fitted(Optional<Structure.GenerationStub> candidate) {
        return candidate.filter(start -> !start.getPiecesBuilder().isEmpty());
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
                int reach = sect.districtReachBlocks();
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
            int reach = ring.placement() instanceof SectPlacement sect && sect.isDistrict() ? sect.districtReachBlocks() : 0;
            double nearest = Math.max(0, Math.min(Math.min(fromX + inner + 1, outer - fromX), Math.min(fromZ + inner + 1, outer - fromZ)) - reach);
            return nearest * nearest;
        }
    }

    private static final class Search {
        private final Structure structure;
        private final Candidates candidates;
        private final ArrayDeque<Start> upcoming = new ArrayDeque<>();
        private final Map<ChunkPos, CompletableFuture<Optional<Structure.GenerationStub>>> checks = new HashMap<>();
        private @Nullable ChunkPos current;

        private Search(Structure structure, Candidates candidates) {
            this.structure = structure;
            this.candidates = candidates;
        }

        private @Nullable Start next() {
            Start start = this.upcoming.isEmpty() ? this.candidates.next() : this.upcoming.removeFirst();
            this.current = start == null ? null : start.chunk();
            return start;
        }

        private Optional<Structure.GenerationStub> check(Structure.GenerationContext context, Supplier<Optional<Structure.GenerationStub>> find, Predicate<ChunkPos> alreadyChecked) {
            while (this.upcoming.size() < LOOKAHEAD) {
                Start start = this.candidates.next();
                if (start == null) break;
                this.upcoming.addLast(start);
                ChunkPos chunk = start.chunk();
                if (alreadyChecked.test(chunk)) continue;
                this.checks.put(chunk, CompletableFuture.supplyAsync(() -> {
                    Structure.GenerationContext candidate = new Structure.GenerationContext(context.registryAccess(), context.chunkGenerator(),
                            context.biomeSource(), context.randomState(), context.structureTemplateManager(), context.seed(),
                            chunk, context.heightAccessor(), context.validBiome());
                    return verifyStart(this.structure, candidate, () -> this.structure.findValidGenerationPoint(candidate));
                }, Util.backgroundExecutor().forName("sect_locate")));
            }
            CompletableFuture<Optional<Structure.GenerationStub>> ready = this.checks.remove(context.chunkPos());
            return ready == null ? verifyStart(this.structure, context, find) : ready.join();
        }
    }
}
