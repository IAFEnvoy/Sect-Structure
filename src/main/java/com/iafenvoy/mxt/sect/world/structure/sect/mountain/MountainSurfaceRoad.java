package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.registry.SectStructurePieceTypes;
import com.iafenvoy.mxt.sect.registry.tag.SectBlockTags;
import com.iafenvoy.mxt.sect.world.MaterialSet;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import org.jetbrains.annotations.NotNull;
import org.jspecify.annotations.NonNull;

import java.util.*;
import java.util.function.ToIntFunction;

/**
 * Chunk-local surface routing after the buildings, platforms and engineered crossings have been placed.
 */
public final class MountainSurfaceRoad extends StructurePiece {
    private static final int SEAM_DRIFT = 7, MAX_DECK_RISE = 32;
    private static final int HEADROOM = MountainRoadworks.HEADROOM;
    private static final Direction[] SIDES = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    private final ChunkPos chunk;
    private final List<Guide> guides;
    private final int budget;
    @NotNull
    private final BlockState pavement, trail, slab, stairs, deck, deckSlab, deckStairs, fence, pillar;

    public MountainSurfaceRoad(ChunkPos chunk, BoundingBox bounds, List<Guide> guides, int budget, MountainRoadMaterials materials) {
        super(SectStructurePieceTypes.MOUNTAIN_SURFACE_ROAD.get(), 0, bounds);
        MaterialSet road = materials.road().value();
        this.chunk = chunk;
        this.guides = List.copyOf(guides);
        this.budget = budget;
        this.pavement = road.block().defaultBlockState();
        this.trail = materials.trail();
        this.slab = road.slab().defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, SlabType.BOTTOM);
        this.stairs = road.stairs().defaultBlockState();
        MaterialSet bridge = materials.bridge().value();
        this.deck = bridge.block().defaultBlockState();
        this.deckSlab = bridge.slab().defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, SlabType.BOTTOM);
        this.deckStairs = bridge.stairs().defaultBlockState();
        this.fence = bridge.fence().defaultBlockState();
        this.pillar = bridge.pillar().defaultBlockState();
    }

    public MountainSurfaceRoad(CompoundTag tag) {
        super(SectStructurePieceTypes.MOUNTAIN_SURFACE_ROAD.get(), tag);
        this.chunk = ChunkPos.unpack(tag.getLong("chunk").orElseThrow());
        this.guides = List.copyOf(tag.getList("guides").orElseThrow().compoundStream().map(Guide::load).toList());
        this.budget = tag.getInt("budget").orElseThrow();
        this.pavement = tag.read("pavement", BlockState.CODEC).orElseThrow();
        this.trail = tag.read("trail", BlockState.CODEC).orElseThrow();
        this.slab = tag.read("slab", BlockState.CODEC).orElseThrow();
        this.stairs = tag.read("stairs", BlockState.CODEC).orElseThrow();
        this.deck = tag.read("deck", BlockState.CODEC).orElse(Blocks.SPRUCE_PLANKS.defaultBlockState());
        this.deckSlab = tag.read("deck_slab", BlockState.CODEC).orElse(Blocks.SPRUCE_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, SlabType.BOTTOM));
        this.deckStairs = tag.read("deck_stairs", BlockState.CODEC).orElse(Blocks.SPRUCE_STAIRS.defaultBlockState());
        this.fence = tag.read("fence", BlockState.CODEC).orElse(Blocks.SPRUCE_FENCE.defaultBlockState());
        this.pillar = tag.read("pillar", BlockState.CODEC).orElse(Blocks.SPRUCE_LOG.defaultBlockState());
    }

    @Override
    protected void addAdditionalSaveData(@NonNull StructurePieceSerializationContext context, @NonNull CompoundTag tag) {
        tag.putLong("chunk", this.chunk.pack());
        ListTag list = new ListTag();
        this.guides.forEach(guide -> list.add(guide.save()));
        tag.put("guides", list);
        tag.putInt("budget", this.budget);
        tag.store("pavement", BlockState.CODEC, this.pavement);
        tag.store("trail", BlockState.CODEC, this.trail);
        tag.store("slab", BlockState.CODEC, this.slab);
        tag.store("stairs", BlockState.CODEC, this.stairs);
        tag.store("deck", BlockState.CODEC, this.deck);
        tag.store("deck_slab", BlockState.CODEC, this.deckSlab);
        tag.store("deck_stairs", BlockState.CODEC, this.deckStairs);
        tag.store("fence", BlockState.CODEC, this.fence);
        tag.store("pillar", BlockState.CODEC, this.pillar);
    }

    @Override
    public void postProcess(@NonNull WorldGenLevel level, @NonNull StructureManager manager, @NonNull ChunkGenerator generator, @NonNull RandomSource random, @NonNull BoundingBox bounds, @NonNull ChunkPos chunk, @NonNull BlockPos pivot) {
        // The generator or LargeSectStructure.afterPlace owns the final pass.
    }

    public List<Guide> guides() {
        return this.guides;
    }

    public static void finish(WorldGenLevel level, BoundingBox bounds, ChunkPos chunk, PiecesContainer pieces) {
        finish(level, bounds, chunk, pieces.pieces());
    }

    public static void finish(WorldGenLevel level, ChunkAccess chunk, StructureManager structures) {
        if (chunk.getAllReferences().keySet().stream().noneMatch(LargeSectStructure.class::isInstance)) return;
        ChunkPos pos = chunk.getPos();
        List<StructurePiece> pieces = structures.startsForStructure(pos, LargeSectStructure.class::isInstance).stream()
                .sorted(Comparator.comparingLong(start -> start.getChunkPos().pack()))
                .map(StructureStart::getPieces).flatMap(List::stream).toList();
        BoundingBox bounds = new BoundingBox(pos.getMinBlockX(), chunk.getMinY(), pos.getMinBlockZ(), pos.getMaxBlockX(), chunk.getMaxY(), pos.getMaxBlockZ());
        finish(level, bounds, pos, pieces);
        MountainTerraceRailings.finish(level, bounds, pieces);
    }

    private static void finish(WorldGenLevel level, BoundingBox bounds, ChunkPos chunk, List<StructurePiece> pieces) {
        List<MountainSurfaceRoad> nearby = pieces.stream().filter(MountainSurfaceRoad.class::isInstance)
                .map(MountainSurfaceRoad.class::cast)
                .filter(road -> Math.abs(road.chunk.x() - chunk.x()) <= 1 && Math.abs(road.chunk.z() - chunk.z()) <= 1).toList();
        List<MountainSurfaceRoad> roads = nearby.stream().filter(road -> road.chunk.equals(chunk)).toList();
        if (roads.isEmpty()) return;
        List<BoundingBox> buildings = new ArrayList<>();
        LongSet roadClearance = new LongOpenHashSet();
        LongSet fixedPaving = new LongOpenHashSet();
        for (StructurePiece piece : pieces) {
            if (!piece.getBoundingBox().intersects(bounds)) continue;
            if (piece instanceof MountainHall) buildings.add(piece.getBoundingBox());
            if (piece instanceof MountainWorksPiece works && works.road())
                for (MountainWorks.Run run : works.runsIn(chunk))
                    switch (run.material()) {
                        case PAVING, PATH, PLAZA, DECK, WALKWAY, STAIRS_NORTH, STAIRS_SOUTH, STAIRS_WEST,
                             STAIRS_EAST -> {
                            BlockPos tread = new BlockPos(run.x(), run.high(), run.z());
                            for (int dy = 0; dy <= HEADROOM; dy++) roadClearance.add(tread.above(dy).asLong());
                            if (run.material() == MountainWorks.Material.PAVING || run.material() == MountainWorks.Material.PATH)
                                fixedPaving.add(tread.asLong());
                        }
                    }
        }
        for (MountainSurfaceRoad road : roads) road.pave(level, bounds, buildings, roadClearance, fixedPaving, nearby);
    }

    private Joint bridgeJoints(List<MountainSurfaceRoad> nearby) {
        Map<BridgeKey, BridgeGuide> spans = new LinkedHashMap<>();
        List<RoadSocket> sockets = new ArrayList<>();
        for (MountainSurfaceRoad road : nearby)
            for (Guide guide : road.guides) {
                if (guide.span() == null) {
                    sockets.add(new RoadSocket(guide.points().getFirst(), guide.routeA(), guide.routeB()));
                    sockets.add(new RoadSocket(guide.points().getLast(), guide.routeA(), guide.routeB()));
                } else
                    spans.merge(new BridgeKey(guide.span(), guide.routeA(), guide.routeB()), new BridgeGuide(guide.grade(), guide.routeA(), guide.routeB()), (a, b) -> a.grade().width >= b.grade().width ? a : b);
            }
        List<Bank> banks = new ArrayList<>();
        spans.forEach((key, guide) -> {
            Span span = key.span();
            for (BlockPos pos : List.of(span.a(), span.b()))
                if (pos.getX() >= this.chunk.getMinBlockX() - 4 && pos.getX() <= this.chunk.getMaxBlockX() + 4
                        && pos.getZ() >= this.chunk.getMinBlockZ() - 4 && pos.getZ() <= this.chunk.getMaxBlockZ() + 4)
                    banks.add(new Bank(span, pos, guide.grade(), guide.routeA(), guide.routeB()));
        });
        Map<BlockPos, Tread> floors = new LinkedHashMap<>();
        Set<BlockPos> approaches = new HashSet<>();
        for (int i = 0; i < banks.size(); i++) {
            Bank a = banks.get(i);
            for (int j = i + 1; j < banks.size(); j++) {
                Bank b = banks.get(j);
                // Nearby bridge endpoints can belong to different roads passing at different levels.
                // Only give them a shared landing when the network edges actually meet.
                if (a.span().equals(b.span()) || a.inward() == b.inward() || a.pos().getY() != b.pos().getY()
                        || Math.abs(a.pos().getX() - b.pos().getX()) > 1 || Math.abs(a.pos().getZ() - b.pos().getZ()) > 1)
                    continue;
                if (!related(a.routeA(), a.routeB(), b.routeA(), b.routeB())) {
                    Sect.LOGGER.warn("[MountainSurfaceRoad] rejected unrelated bridge joint chunk={} routeNodes={}/{} and {}/{}", this.chunk, a.routeA(), a.routeB(), b.routeA(), b.routeB());
                    continue;
                }
                a.addFloor(floors);
                b.addFloor(floors);
                approaches.add(a.pos());
                approaches.add(b.pos());
            }
        }
        // A bridge bank also needs a flat socket where its own route continues as a
        // terrain-following guide. Match by route topology as well as by position so
        // a nearby, unrelated road cannot pull this bridge into the wrong junction.
        for (Bank bank : banks)
            for (RoadSocket socket : sockets)
                if (related(bank.routeA(), bank.routeB(), socket.routeA(), socket.routeB())
                        && Math.abs(bank.pos().getY() - socket.pos().getY()) <= 1
                        && Math.abs(bank.pos().getX() - socket.pos().getX()) <= 1
                        && Math.abs(bank.pos().getZ() - socket.pos().getZ()) <= 1) {
                    bank.addFloor(floors);
                    approaches.add(socket.pos());
                }
        if (floors.isEmpty()) return Joint.EMPTY;
        Set<BlockPos> travel = new HashSet<>();
        Set<BlockPos> sloped = new HashSet<>();
        spans.forEach((key, guide) -> {
            Span span = key.span();
            MountainTopology.Grade grade = guide.grade();
            Direction side = span.side();
            int radius = span.halfWidth(grade);
            for (BlockPos p : span.points()) {
                if (p.getX() < this.chunk.getMinBlockX() - 8 || p.getX() > this.chunk.getMaxBlockX() + 8
                        || p.getZ() < this.chunk.getMinBlockZ() - 8 || p.getZ() > this.chunk.getMaxBlockZ() + 8)
                    continue;
                for (int offset = -radius; offset <= radius; offset++) {
                    BlockPos tread = p.relative(side, offset);
                    travel.add(tread);
                    if (span.tread(p).half()) sloped.add(tread);
                }
            }
        });
        floors.keySet().removeIf(pos -> sloped.contains(pos) || travel.contains(pos.above()) || travel.contains(pos.below()));
        travel.addAll(approaches);
        travel.addAll(floors.keySet());
        Set<BlockPos> rails = new LinkedHashSet<>();
        for (BlockPos pos : floors.keySet())
            for (Direction side : SIDES) {
                BlockPos edge = pos.relative(side);
                if (!travel.contains(edge) && !travel.contains(edge.above()) && !travel.contains(edge.below()))
                    rails.add(edge.above());
            }
        return new Joint(floors, rails);
    }

    private static boolean related(int firstA, int firstB, int secondA, int secondB) {
        // Hand-built test fixtures and already serialized pieces have no topology key.
        // Keep their geometric behavior; all newly planned roads carry both endpoint IDs.
        if (firstA < 0 || firstB < 0 || secondA < 0 || secondB < 0) return true;
        return firstA == secondA || firstA == secondB || firstB == secondA || firstB == secondB;
    }

    private void pave(WorldGenLevel level, BoundingBox bounds, List<BoundingBox> buildings, LongSet roadClearance, LongSet fixedPaving, List<MountainSurfaceRoad> nearby) {
        PavingState work = new PavingState(level, bounds, buildings, roadClearance, nearby);
        this.joinApproaches(work);
        this.placeSpans(work);
        this.joinAprons(work, fixedPaving);
        this.routeGuides(work, bounds);
        this.writePaving(work, level);
    }

    private final class PavingState {
        final Surface surface;
        final Joint joint;
        final List<Guide> local, ordered;
        final Map<BlockPos, Tread> treads;
        final Set<LandingRim> openings, landings;
        final Set<BlockPos> supports, spanRails, spanTreads, spanCenters, jointRails;
        final Set<Guide> joined;
        final Map<Guide, RoadTrace> traces;
        int left, railAllowance;

        PavingState(WorldGenLevel level, BoundingBox bounds, List<BoundingBox> buildings, LongSet roadClearance, List<MountainSurfaceRoad> nearby) {
            this.surface = new Surface(level, bounds, buildings, roadClearance);
            this.joint = MountainSurfaceRoad.this.bridgeJoints(nearby);
            // Old saves may contain an unclassified bank-to-bank guide. Only inspect local terrain.
            this.local = MountainSurfaceRoad.this.guides.stream().map(g -> {
                if (g.span() != null || g.fixedStart() || g.fixedEnd()) return g;
                List<BlockPos> line = g.points().stream().filter(this.surface::inside).toList();
                if (line.size() < 5) return g;
                Span span = Span.plan(line, point -> this.surface.inside(point) ? this.surface.top(point).getY() : Integer.MAX_VALUE);
                return span == null ? g : new Guide(line, g.grade(), false, false, span, g.routeA(), g.routeB());
            }).toList();
            this.treads = new LinkedHashMap<>();
            this.openings = new HashSet<>();
            this.landings = new LinkedHashSet<>();
            this.supports = new LinkedHashSet<>();
            this.spanRails = this.surface.spanRails;
            this.spanTreads = new HashSet<>();
            this.left = MountainSurfaceRoad.this.budget;
            this.spanCenters = new HashSet<>();
            this.joined = new HashSet<>();
            this.traces = new IdentityHashMap<>();
            this.ordered = this.local.stream().sorted(Comparator.comparing(Guide::grade)).toList();
            this.jointRails = new LinkedHashSet<>();
            for (Guide guide : this.local) {
                if (guide.span() != null)
                    for (BlockPos point : guide.span().points())
                        if (this.surface.inside(point)) this.spanCenters.add(point);
                this.traces.put(guide, new RoadTrace(guide, MountainSurfaceRoad.this.budget));
            }
        }
    }

    private void joinApproaches(PavingState work) {
        if (!work.spanCenters.isEmpty())
            for (Guide guide : work.local) {
                if (guide.span() != null || !guide.fixedStart() || !guide.fixedEnd()) continue;
                Map<BlockPos, Tread> approach = this.stairLanding(work.surface, guide.points(), work.spanCenters, work.treads);
                int cost = work.surface.cost(approach, work.treads);
                if (cost > 0 && cost <= work.left) {
                    work.treads.putAll(approach);
                    work.left -= cost;
                    work.joined.add(guide);
                    RoadTrace trace = work.traces.get(guide);
                    trace.mode = "bridge-approach";
                    trace.reason = "joined-to-span";
                    trace.route = List.copyOf(approach.keySet());
                    trace.cost = cost;
                    trace.remainingBudget = work.left;
                    trace.treads = approach.size();
                }
            }
    }

    private void placeSpans(PavingState work) {
        for (Guide guide : work.ordered) {
            Span span = guide.span();
            if (span == null) continue;
            Set<BlockPos> rails = span.rails(guide.grade());
            List<BlockPos> line = span.points();
            Direction side = span.side();
            int budgetBeforeSpan = work.left;
            for (BlockPos column : line)
                work.left = this.placeSpanTread(work.surface, guide.grade(), span.tread(column), 0, side, work.treads, work.spanTreads, rails, work.left);
            int reserve = railReserve(work.surface, rails, work.left);
            work.left -= reserve;
            work.railAllowance += reserve;
            work.left = this.finishSpan(work.surface, span, guide.grade(), line, rails, work.treads, work.spanTreads, work.supports, work.left);
            RoadTrace trace = work.traces.get(guide);
            trace.mode = "straight-span";
            trace.reason = "fixed-span-piece";
            trace.route = line;
            trace.cost = budgetBeforeSpan - work.left;
            trace.remainingBudget = work.left;
            trace.treads = (int) line.stream().filter(work.treads::containsKey).count();
        }
    }

    private void joinAprons(PavingState work, LongSet fixedPaving) {
        Map<BlockPos, Tread> apron = new LinkedHashMap<>();
        work.joint.floors().forEach((pos, tread) -> {
            if (work.treads.containsKey(pos) || conflicts(work.treads, pos)) return;
            if (work.surface.spanSpace(pos) || fixedPaving.contains(pos.asLong()) && work.surface.canResurface(pos))
                apron.put(pos, tread);
        });
        int apronCost = work.surface.cost(apron, work.treads);
        if (apronCost <= work.left) {
            work.treads.putAll(apron);
            work.left -= apronCost;
            work.spanTreads.addAll(apron.keySet());
            work.jointRails.addAll(work.joint.rails());
            work.spanRails.removeIf(rail -> work.joint.floors().containsKey(rail.below()) && (!work.surface.inside(rail.below()) || work.treads.containsKey(rail.below()) || work.surface.fixedTread(rail.below())));
        }
    }

    private void routeGuides(PavingState work, BoundingBox bounds) {
        for (Guide guide : work.ordered) {
            if (guide.span() != null || work.joined.contains(guide)) continue;
            List<BlockPos> points = guide.points();
            Landing start = this.landing(work.surface, points.getFirst(), points.get(1), guide.fixedStart(), work.treads);
            Landing end = this.landing(work.surface, points.getLast(), points.get(points.size() - 2), guide.fixedEnd(), work.treads);
            RoadTrace trace = work.traces.get(guide);
            trace.start = start == null ? null : start.inside();
            trace.end = end == null ? null : end.inside();
            if (start == null || end == null) {
                trace.mode = "skipped";
                trace.reason = "missing-landing";
                trace.remainingBudget = work.left;
                Sect.LOGGER.warn("[MountainSurfaceRoad] route skipped chunk={} reason=missing-landing grade={} points={} fixedStart={} fixedEnd={} start={} end={}", this.chunk, guide.grade(), points.size(), guide.fixedStart(), guide.fixedEnd(), start, end);
                continue;
            }
            // Bridges are classified once from the complete rough route in deferGroundRoads,
            // then stored as Span slices on every owning chunk. A local terrain re-check here
            // used to let each chunk invent a different bridge between its own seam landings;
            // those partial decisions produced bent, disconnected, or misjoined crossings.
            boolean cliff = this.cliff(work.surface, guide, start, end);
            boolean stairs = guide.grade().width >= 4 && !cliff;
            Walking from = work.surface.socket(start.inside(), work.treads), to = work.surface.socket(end.inside(), work.treads);
            boolean needsLength = horizontalDistance(from.pos(), to.pos()) < Math.abs(from.height() - to.height());
            trace.cliff = cliff;
            trace.stairs = stairs;
            trace.needsLength = needsLength;
            trace.remainingBudget = work.left;
            if (cliff || !stairs && needsLength) {
                Fold fold = this.switchbacks(work.surface, start, end, guide.grade(), work.treads, work.left);
                if (fold != null) {
                    fold.treads().forEach((pos, tread) -> work.treads.merge(pos, tread, Tread::merge));
                    recordLandings(fold.path(), start, end, work.openings, work.landings);
                    addSupports(work.supports, fold.path());
                    work.left -= fold.cost();
                    trace.mode = "switchback";
                    trace.reason = "cliff-or-insufficient-run";
                    trace.route = fold.path().stream().map(Walking::pos).toList();
                    trace.cost = fold.cost();
                    trace.remainingBudget = work.left;
                    trace.treads = fold.treads().size();
                    continue;
                }
                Sect.LOGGER.warn("[MountainSurfaceRoad] switchback unavailable chunk={} grade={} cliff={} needsLength={} from={} to={} bounds={}", this.chunk, guide.grade(), cliff, needsLength, start.inside(), end.inside(), bounds);
                trace.reason = "switchback-unavailable";
            }
            // Prefer a continuous grade before following a local dip in the terrain.
            List<Profile> profiles = stairs ? Profile.WIDE : Profile.NARROW;
            boolean placed = false;
            StringBuilder profilesTried = new StringBuilder();
            search:
            for (boolean monotone : new boolean[]{true, false}) {
                for (Profile profile : profiles) {
                    if (!profilesTried.isEmpty()) profilesTried.append(',');
                    profilesTried.append(profile).append(monotone ? ":monotone" : ":free");
                    boolean platformTurns = monotone && (profile == Profile.DECK || profile == Profile.RAMP && needsLength);
                    Route route = this.route(work.surface, guide, start, end, work.treads, profile, work.left, platformTurns, monotone);
                    if (route.path().isEmpty()) continue;
                    Map<BlockPos, Tread> segment = this.footprint(work.surface, guide, start, end, route, work.treads, profile, true);
                    int cost = work.surface.cost(segment, work.treads);
                    if (cost > work.left) {
                        segment = this.footprint(work.surface, guide, start, end, route, work.treads, profile, false);
                        cost = work.surface.cost(segment, work.treads);
                    }
                    if (cost > work.left) {
                        trace.reason = "budget-exceeded";
                        trace.profile = profile.name();
                        trace.route = route.path().stream().map(Walking::pos).toList();
                        trace.cost = cost;
                        continue;
                    }
                    segment.forEach((pos, tread) -> work.treads.merge(pos, tread, Tread::merge));
                    recordLandings(route.path(), start, end, work.openings, work.landings);
                    addSupports(work.supports, route.path());
                    work.left -= cost;
                    placed = true;
                    trace.mode = "surface-route";
                    trace.reason = "switchback-unavailable".equals(trace.reason) ? "switchback-fallback" : "astar-route";
                    trace.profile = profile.name();
                    trace.profilesTried = profilesTried.toString();
                    trace.route = route.path().stream().map(Walking::pos).toList();
                    trace.cost = cost;
                    trace.remainingBudget = work.left;
                    trace.treads = segment.size();
                    break search;
                }
            }
            if (!placed) {
                trace.mode = "skipped";
                if ("switchback-unavailable".equals(trace.reason))
                    trace.reason = "switchback-and-surface-route-unavailable";
                else if (!"budget-exceeded".equals(trace.reason))
                    trace.reason = "no-feasible-surface-path";
                trace.profilesTried = profilesTried.toString();
                trace.remainingBudget = work.left;
                Sect.LOGGER.error("[MountainSurfaceRoad] route skipped chunk={} reason=no-feasible-surface-path grade={} cliff={} needsLength={} from={} to={} profiles={} remaining={}", this.chunk, guide.grade(), cliff, needsLength, start.inside(), end.inside(), profiles, work.left);
            }
        }
    }

    private void writePaving(PavingState work, WorldGenLevel level) {
        Map<BlockPos, BlockState> details = this.deckDetails(work.surface, work.treads, work.openings, work.landings, work.supports, work.spanTreads, work.jointRails, work.left + work.railAllowance);
        this.recordDiagnostics(level, work.surface, work.traces);
        for (Map.Entry<BlockPos, Tread> cell : work.treads.entrySet()) {
            BlockPos pos = cell.getKey();
            for (int dy = 1; dy <= HEADROOM; dy++) {
                BlockPos above = pos.above(dy);
                if (!level.isEmptyBlock(above) && work.surface.cover(above))
                    level.setBlock(above, Blocks.AIR.defaultBlockState(), 2);
            }
            level.setBlock(pos, cell.getValue().state(this), 2);
        }
        details.forEach((pos, state) -> {
            if (level.setBlock(pos, state, 2) && state.is(this.fence.getBlock()) && level instanceof WorldGenRegion region)
                region.getChunk(pos).markPosForPostprocessing(pos);
        });
    }

    private void recordDiagnostics(WorldGenLevel level, Surface surface, Map<Guide, RoadTrace> traces) {
        String dimension = level.getLevel().dimension().identifier().toString();
        for (RoadTrace trace : traces.values()) {
            List<BlockPos> route = trace.route.isEmpty() ? trace.guide.points() : trace.route;
            List<BlockPos> inChunk = route.stream().filter(surface::inside).toList();
            int minGround = Integer.MAX_VALUE, maxGround = Integer.MIN_VALUE;
            int minOffset = Integer.MAX_VALUE, maxOffset = Integer.MIN_VALUE;
            StringBuilder samples = new StringBuilder();
            for (BlockPos pos : MountainRoadDiagnostics.sample(inChunk, 8)) {
                int groundY = surface.top(pos).getY();
                int offset = groundY - pos.getY();
                minGround = Math.min(minGround, groundY);
                maxGround = Math.max(maxGround, groundY);
                minOffset = Math.min(minOffset, offset);
                maxOffset = Math.max(maxOffset, offset);
                if (!samples.isEmpty()) samples.append(';');
                samples.append(pos.getX()).append(',').append(pos.getZ())
                        .append(":roadY=").append(pos.getY())
                        .append(",groundY=").append(groundY)
                        .append(",ground-road=").append(offset);
            }
            String terrain = inChunk.isEmpty() ? "no route samples inside this chunk" : "groundY=" + minGround + ".." + maxGround + " ground-roadY=" + minOffset + ".." + maxOffset + " samples[" + samples + ']';
            String summary = traceSummary(trace);
            String path = "points=" + route.size() + " [" + formatPositions(route, 12) + ']';
            MountainRoadDiagnostics.record(dimension, this.chunk, route, summary, path, terrain);
        }
    }

    private static String traceSummary(RoadTrace trace) {
        BlockPos plannedStart = trace.guide.points().getFirst();
        BlockPos plannedEnd = trace.guide.points().getLast();
        return "mode=" + trace.mode + " reason=" + trace.reason
                + " grade=" + trace.guide.grade() + " width=" + trace.guide.grade().width
                + " routeNodes=" + trace.guide.routeA() + '/' + trace.guide.routeB()
                + (trace.guide.span() == null ? "" : " bridgeSpan=" + trace.guide.span().a() + "->" + trace.guide.span().b())
                + " fixed=" + trace.guide.fixedStart() + '/' + trace.guide.fixedEnd()
                + " planned=" + plannedStart + "->" + plannedEnd
                + " resolved=" + trace.start + "->" + trace.end
                + " cliff=" + trace.cliff + " stairs=" + trace.stairs + " needsLength=" + trace.needsLength
                + " profile=" + trace.profile + " tried=" + trace.profilesTried
                + " budget=" + trace.initialBudget + " cost=" + trace.cost
                + " remaining=" + trace.remainingBudget + " treads=" + trace.treads;
    }

    private static String formatPositions(List<BlockPos> points, int limit) {
        StringBuilder result = new StringBuilder();
        for (BlockPos pos : MountainRoadDiagnostics.sample(points, limit)) {
            if (!result.isEmpty()) result.append(';');
            result.append(pos.getX()).append(',').append(pos.getY()).append(',').append(pos.getZ());
        }
        return result.toString();
    }

    private Map<BlockPos, Tread> stairLanding(Surface surface, List<BlockPos> points, Set<BlockPos> spanCenters, Map<BlockPos, Tread> paved) {
        if (points.size() < 3 || points.size() > 6) return Map.of();
        if (!spanCenters.contains(points.getLast())) points = points.reversed();
        BlockPos stair = points.getFirst(), landing = points.getLast();
        Direction uphill = heading(stair, points.get(1));
        if (!spanCenters.contains(landing) || uphill == null || !surface.inside(stair)) return Map.of();
        BlockState existing = surface.level.getBlockState(stair);
        if (!(existing.getBlock() instanceof StairBlock) || !surface.fixedTread(stair) || existing.getValue(BlockStateProperties.HORIZONTAL_FACING) != uphill)
            return Map.of();
        for (int i = 1; i < points.size(); i++) {
            BlockPos previous = points.get(i - 1), next = points.get(i);
            if (heading(previous, next) != uphill || next.getY() < previous.getY() || next.getY() > previous.getY() + 1)
                return Map.of();
        }
        // Continue only an existing straight stone flight at a bridge landing. Ordinary
        // trails keep their half-step grades; this very short joint must meet the stair nose.
        Map<BlockPos, Tread> result = new LinkedHashMap<>();
        for (BlockPos offset : List.of(BlockPos.ZERO, BlockPos.ZERO.relative(uphill.getClockWise()), BlockPos.ZERO.relative(uphill.getCounterClockWise()))) {
            BlockPos foot = stair.offset(offset), target = landing.offset(offset);
            if (!surface.inside(foot) || !spanCenters.contains(target) || !surface.level.getBlockState(foot).equals(existing))
                continue;
            Map<BlockPos, Tread> lane = new LinkedHashMap<>();
            for (int i = 1; i + 1 < points.size(); i++) {
                BlockPos tread = points.get(i).offset(offset);
                if (spanCenters.contains(tread) || conflicts(paved, tread) || paved.containsKey(tread) || !surface.spanSpace(tread))
                    break;
                Direction downhill = tread.getY() > points.get(i - 1).getY() ? uphill.getOpposite() : null;
                lane.put(tread, new Tread(MountainTopology.Grade.BRANCH, downhill, false, false));
            }
            if (lane.size() == points.size() - 2) result.putAll(lane);
        }
        return result;
    }

    private static int railReserve(Surface surface, Set<BlockPos> rails, int budget) {
        int posts = (int) rails.stream().filter(p -> surface.inside(p.below()) && !surface.spanRails.contains(p)).count();
        return Math.min(budget, 2 * posts);
    }

    private int finishSpan(Surface surface, Span span, MountainTopology.Grade grade, List<BlockPos> line, Set<BlockPos> rails, Map<BlockPos, Tread> treads, Set<BlockPos> spanTreads, Set<BlockPos> supports, int budget) {
        Direction side = span.side();
        for (int offset = 1; offset <= span.halfWidth(grade); offset++)
            for (BlockPos column : line) {
                Walking walk = span.tread(column);
                budget = this.placeSpanTread(surface, grade, walk, offset, side, treads, spanTreads, rails, budget);
                budget = this.placeSpanTread(surface, grade, walk, offset, side.getOpposite(), treads, spanTreads, rails, budget);
            }
        surface.spanRails.addAll(rails);
        for (int i = MountainRoadworks.PIER_SPACING / 2; i < line.size() - 1; i += MountainRoadworks.PIER_SPACING)
            if (spanTreads.contains(line.get(i))) supports.add(line.get(i));
        return budget;
    }

    private int placeSpanTread(Surface surface, MountainTopology.Grade grade, Walking walk, int offset, Direction side, Map<BlockPos, Tread> treads, Set<BlockPos> spanTreads, Set<BlockPos> rails, int budget) {
        BlockPos pos = walk.pos().relative(side, offset);
        if (!surface.inside(pos) || treads.containsKey(pos) || conflicts(treads, pos)) return budget;
        if (offset > 0)
            for (int dy = 1 - HEADROOM; dy <= 1 + HEADROOM; dy++)
                if (rails.contains(pos.above(dy))) return budget;
        if (!surface.spanSpace(pos)) return budget;
        int cost = 1 + surface.clearanceWrites(pos);
        if (cost > budget) return budget;
        treads.put(pos, new Tread(grade, null, true, walk.half()));
        spanTreads.add(pos);
        return budget - cost;
    }

    private Landing landing(Surface surface, BlockPos endpoint, BlockPos neighbor, boolean fixed, Map<BlockPos, Tread> paved) {
        if (this.chunk.equals(ChunkPos.containing(endpoint)))
            return fixed && (paved.containsKey(endpoint) || surface.fixedTread(endpoint)) ? new Landing(endpoint, null) : null;

        Direction across = heading(neighbor, endpoint);
        if (across == null) return null;
        Direction along = across.getAxis() == Direction.Axis.X ? Direction.SOUTH : Direction.EAST;
        if (fixed) {
            BlockPos inside = neighbor.atY(endpoint.getY());
            for (BlockPos candidate : List.of(inside, inside.below(), inside.above()))
                if (surface.writable(candidate, true) || surface.fixedTread(candidate))
                    return new Landing(candidate, endpoint);
            return null;
        }

        // At a chunk corner a single tread can serve two seams. Lock all four corner
        // columns to one elevation so the intermediate chunk can complete the turn.
        Direction corner = this.cornerAlong(neighbor, along);
        if (corner != null) {
            BlockPos a = surface.seamTop(neighbor), b = surface.seamTop(endpoint);
            BlockPos c = surface.seamTop(neighbor.relative(corner)), d = surface.seamTop(endpoint.relative(corner));
            if (a != null && b != null && c != null && d != null) {
                int elevation = Math.max(Math.max(a.getY(), b.getY()), Math.max(c.getY(), d.getY()));
                BlockPos inside = a.atY(elevation);
                if (surface.bridgeSpace(inside) || surface.fixedTread(inside))
                    return new Landing(inside, b.atY(elevation));
            }
            return null;
        }

        // Both chunks rank the same pairs, using only their frozen terrain heights.
        Landing best = null;
        int bestScore = Integer.MAX_VALUE;
        for (int delta = -SEAM_DRIFT; delta <= SEAM_DRIFT; delta++) {
            BlockPos a = neighbor.relative(along, delta), b = endpoint.relative(along, delta);
            if (!this.chunk.equals(ChunkPos.containing(a)) || !ChunkPos.containing(b).equals(ChunkPos.containing(endpoint)))
                continue;
            BlockPos inside = surface.seamTop(a), outside = surface.seamTop(b);
            if (inside == null || outside == null) continue;
            int rise = Math.abs(inside.getY() - outside.getY());
            if (rise > MAX_DECK_RISE) continue;
            // Favor a bank near the grade of the adjoining guides. A short lateral shift
            // costs less approach length than recovering the same height on a narrow ramp.
            int gradeError = Math.abs(inside.getY() - neighbor.getY()) + Math.abs(outside.getY() - endpoint.getY());
            int score = Math.abs(delta) * 6 + gradeError * 4 + (rise > 1 ? 32 + 3 * rise : 0);
            if (score >= bestScore) continue;
            if (rise > 0) {
                int deckY = Math.max(inside.getY(), outside.getY());
                inside = inside.atY(deckY);
                outside = outside.atY(deckY);
            }
            best = new Landing(inside, outside);
            bestScore = score;
        }
        return best != null && (surface.writable(best.inside(), true) || surface.fixedTread(best.inside())) ? best : null;
    }

    private boolean cliff(Surface surface, Guide guide, Landing start, Landing end) {
        BlockPos previous = start.inside();
        for (int i = 1; i < guide.points().size(); i++) {
            BlockPos column = guide.points().get(i);
            BlockPos here = i == guide.points().size() - 1 ? end.inside() : surface.top(column);
            if (Math.abs(here.getY() - previous.getY()) >= 3 * Math.max(1, horizontalDistance(previous, here)))
                return true;
            previous = here;
        }
        return false;
    }

    private Route route(Surface surface, Guide guide, Landing first, Landing last, Map<BlockPos, Tread> paved, Profile profile, int allowance, boolean platformTurns, boolean monotone) {
        Walking start = surface.socket(first.inside(), paved), end = surface.socket(last.inside(), paved);
        if (!surface.inside(start.pos()) || !surface.inside(end.pos()) || !matches(paved, start, profile) || !matches(paved, end, profile)
                || !paved.containsKey(start.pos()) && !surface.shoulder(start.pos(), profile)
                || !paved.containsKey(end.pos()) && !surface.shoulder(end.pos(), profile)) return Route.EMPTY;
        if (profile.gentle && (first.seamRise() > 1 || last.seamRise() > 1)) return Route.EMPTY;
        if (distance(start, end, profile) > allowance + paved.size() + 1) return Route.EMPTY;
        Long2ObjectOpenHashMap<Step> best = new Long2ObjectOpenHashMap<>();
        PriorityQueue<Step> open = new PriorityQueue<>(Comparator.comparingInt(Step::estimate).thenComparingLong(Step::key));
        int gradeDirection = Integer.compare(end.height(), start.height());
        Step origin = new Step(start, null, null, null, 0, 0, 0, null);
        open.add(origin);
        best.put(origin.key(), origin);
        int expanded = 0;
        while (!open.isEmpty() && expanded < 8500) {
            Step step = open.remove();
            if (step != best.get(step.key())) continue;
            expanded++;
            if (step.walk().equals(end)) {
                List<Walking> path = new ArrayList<>();
                List<TurnPlatform> platforms = new ArrayList<>();
                for (Step at = step; at != null; at = at.previous()) {
                    path.add(at.walk());
                    if (at.platform() != null) platforms.add(at.platform());
                }
                return new Route(path.reversed(), platforms.reversed());
            }
            for (Direction side : SIDES) {
                if (step.direction() == side.getOpposite()) continue;
                BlockPos column = step.walk().pos().relative(side);
                if (!this.boundingBox.isInside(column) || sameColumn(column, start.pos())) continue;
                boolean arrives = sameColumn(column, end.pos());
                TurnPlatform platform = null;
                if (platformTurns && step.direction() != null && side != step.direction()) {
                    platform = turnPlatform(surface, paved, step, side, end.pos());
                    if (platform == null) continue;
                }
                for (int dy = -1; dy <= 1; dy++) {
                    if (platform != null && dy != 0) continue;
                    Walking next = profile.gentle ? Walking.atHalfY(column, step.walk().height() + dy) : arrives && column.getY() + dy == end.pos().getY() ? end : new Walking(column.above(dy), false);
                    BlockPos pos = next.pos();
                    if (monotone && !onGrade(start, end, step.walk(), next, gradeDirection)) continue;
                    if (!matches(paved, next, profile)) continue;
                    if (arrives ? !next.equals(end) : !surface.writable(pos, profile.deck) && !paved.containsKey(pos))
                        continue;
                    if ((profile.deck || profile.gentle) && step.conflicts(pos)) continue;
                    int blocks = step.blocks() + (paved.containsKey(pos) || !surface.writable(pos, profile.deck) ? 0 : 1);
                    if (platform != null)
                        blocks += platform.treads().stream().mapToInt(treadPos -> surface.treadCost(treadPos, paved)).sum();
                    if (blocks > allowance) continue;
                    int cut = surface.groundCut(pos);
                    if (profile.gentle && (next.height() < Math.min(start.height(), end.height()) - 3 || next.height() > Math.max(start.height(), end.height()) + 3))
                        continue;
                    int width = surface.writable(pos.relative(side.getClockWise()), profile.deck) || surface.writable(pos.relative(side.getCounterClockWise()), profile.deck) ? 0 : 19;
                    int bend = profile.gentle && step.direction() != null && step.direction() != side ? 12 : 0;
                    int drift = guide.distance(pos);
                    int cost = step.cost() + 10 + (profile.gentle ? 8 : 14) * Math.abs(dy) + (cut < 0 ? 22 - 2 * cut : 10 * cut) + width + bend + (profile.gentle ? Math.min(7, drift) : drift);
                    int remaining = distance(next, end, profile);
                    int estimate = profile.deck ? 48 * remaining + 12 * Math.abs(next.height() - end.height()) : profile.gentle ? 15 * remaining + 10 * Math.abs(next.height() - end.height()) : 14 * remaining;
                    Direction approach = !platformTurns || step.direction() == null ? null : side == step.direction() ? step.approach() : step.direction();
                    Step added = new Step(next, side, approach, platform, blocks, cost, cost + estimate, step);
                    long key = added.key();
                    Step known = best.get(key);
                    if (known != null && known.cost() <= cost) continue;
                    best.put(key, added);
                    open.add(added);
                }
            }
        }
        return Route.EMPTY;
    }

    private static boolean onGrade(Walking start, Walking end, Walking previous, Walking next, int direction) {
        if (direction == 0) return next.height() == start.height();
        return direction * (next.height() - previous.height()) >= 0 && direction * (end.height() - next.height()) >= 0;
    }

    private static TurnPlatform turnPlatform(Surface surface, Map<BlockPos, Tread> paved, Step step, Direction exit, BlockPos end) {
        Walking corner = step.walk();
        Direction outward = step.direction();
        for (int rows : new int[]{2, 1}) {
            for (Direction side : new Direction[]{outward, outward.getOpposite()}) {
                List<BlockPos> cells = new ArrayList<>(rows * 3);
                boolean fits = true;
                for (int row = 0; row < rows && fits; row++)
                    for (int column = 0; column < 3; column++) {
                        BlockPos cell = corner.pos().relative(side, row).relative(exit, column);
                        if (sameColumn(cell, end) && !cell.equals(corner.pos().relative(exit))
                                || !landingSpace(surface, paved, cell, corner.half())
                                || !cell.equals(corner.pos()) && step.conflicts(cell)) {
                            fits = false;
                            break;
                        }
                        cells.add(cell);
                    }
                if (fits) return new TurnPlatform(List.copyOf(cells), corner.half());
            }
        }
        return null;
    }

    private static boolean landingSpace(Surface surface, Map<BlockPos, Tread> paved, BlockPos pos, boolean half) {
        return matches(paved, new Walking(pos, half), Profile.RAMP) && (paved.containsKey(pos) || surface.writable(pos, true));
    }

    private static void addSupports(Set<BlockPos> supports, List<Walking> path) {
        int spacing = MountainRoadworks.PIER_SPACING;
        for (int i = Math.min(spacing / 2, path.size() / 2); i < path.size(); i += spacing)
            supports.add(path.get(i).pos());
    }

    // Lower the route along the face. The links between traverses are level landings.
    private Fold switchbacks(Surface surface, Landing first, Landing last, MountainTopology.Grade grade, Map<BlockPos, Tread> paved, int allowance) {
        Walking start = surface.socket(first.inside(), paved), end = surface.socket(last.inside(), paved);
        Walking high = start.height() < end.height() ? end : start;
        Walking low = high == start ? end : start;
        int drop = high.height() - low.height();
        if (drop < 4 || first.seamRise() > 1 || last.seamRise() > 1 || !surface.inside(high.pos()) || !surface.inside(low.pos()) || !matches(paved, high, Profile.RAMP) || !matches(paved, low, Profile.RAMP)) {
            Sect.LOGGER.warn("[MountainSurfaceRoad] switchback rejected chunk={} reason=invalid-endpoints high={} low={} dropHalf={} seamRise={}/{}", this.chunk, high.pos(), low.pos(), drop, first.seamRise(), last.seamRise());
            return null;
        }
        int dx = low.pos().getX() - high.pos().getX(), dz = low.pos().getZ() - high.pos().getZ();
        Fold best = null;
        int bestScore = Integer.MAX_VALUE;
        int geometries = 0, paths = 0, completeLandings = 0, withinBudget = 0;
        for (Direction down : SIDES) {
            int depth = dx * down.getStepX() + dz * down.getStepZ();
            // Avoid treating the main direction of the hillside as the traverse direction.
            if (depth < 2 || 2 * depth < Math.max(Math.abs(dx), Math.abs(dz))) continue;
            Direction across = down.getClockWise();
            int lateral = dx * across.getStepX() + dz * across.getStepZ();
            int left = 0, right = 0;
            while (this.boundingBox.isInside(high.pos().relative(across, left - 1))) left--;
            while (this.boundingBox.isInside(high.pos().relative(across, right + 1))) right++;
            for (int turns = 1; turns <= Math.min(drop / 2 - 1, depth / 2); turns++) {
                for (int negative = left; negative <= Math.min(0, lateral); negative++)
                    for (int positive = Math.max(0, lateral); positive <= right; positive++) {
                        if (positive - negative < 4) continue;
                        for (int side : new int[]{negative, positive}) {
                            int opposite = side == negative ? positive : negative;
                            if (turns == 1 && opposite != (side == negative ? Math.max(0, lateral) : Math.min(0, lateral)))
                                continue;
                            int penultimate = turns % 2 == 1 ? side : opposite;
                            int firstRun = Math.abs(side), lastRun = Math.abs(lateral - penultimate);
                            int traverse = firstRun + (turns - 1) * (positive - negative) + lastRun;
                            int rampLength = Math.max(0, firstRun - 4) + Math.max(0, lastRun - 4) + (turns - 1) * Math.max(0, positive - negative - 4);
                            if (firstRun < 2 || lastRun < 2 || rampLength < drop || traverse + depth > allowance + paved.size() + 1)
                                continue;
                            geometries++;
                            int score = 4 * (traverse + depth) + 10 * (traverse - drop) + 5 * Math.abs(dx * across.getStepX() + dz * across.getStepZ());
                            // A long drop should have several distinct traverses even when one very long run fits.
                            if (drop >= 12 && turns == 1 && depth >= 4) score += 36;
                            if (score >= bestScore) continue;
                            for (int exit = 0; exit <= Math.min(2, depth - 2 * turns); exit++) {
                                List<Walking> path = traverses(surface, high, low, down, across, depth, lateral, side, opposite, turns, traverse, exit, paved);
                                if (path.isEmpty()) continue;
                                paths++;
                                int candidateScore = score + 6 * exit;
                                for (Walking step : path) candidateScore += Math.abs(surface.groundCut(step.pos()));
                                if (candidateScore >= bestScore) continue;
                                Map<BlockPos, Tread> treads = foldTreads(surface, path, down, grade, paved);
                                if (treads.isEmpty()) continue;
                                completeLandings++;
                                int cost = surface.cost(treads, paved);
                                if (cost > allowance) continue;
                                withinBudget++;
                                bestScore = candidateScore;
                                best = new Fold(path, treads, cost);
                            }
                        }
                    }
            }
        }
        if (best == null)
            Sect.LOGGER.warn("[MountainSurfaceRoad] switchback rejected chunk={} high={} low={} dropHalf={} dx={} dz={} bounds={} candidates={}/{}/{}/{} budget={}",
                    this.chunk, high.pos(), low.pos(), drop, dx, dz, this.boundingBox, geometries, paths, completeLandings, withinBudget, allowance);
        return best;
    }

    private static List<Walking> traverses(Surface surface, Walking high, Walking low, Direction down, Direction across, int depth, int lateral, int firstSide, int opposite, int turns, int traverse, int exit, Map<BlockPos, Tread> paved) {
        List<Walking> path = new ArrayList<>(traverse + depth + 1);
        path.add(high);
        int drop = high.height() - low.height();
        int row = 0, offset = 0, rampProgress = 0, elevation = high.height();
        int rampLength = Math.max(0, Math.abs(firstSide) - 4) + Math.max(0, Math.abs(lateral - (turns % 2 == 1 ? firstSide : opposite)) - 4) + (turns - 1) * Math.max(0, Math.abs(opposite - firstSide) - 4);
        if (rampLength < drop) return List.of();
        // Leave the top edge at its existing height before lowering the first traverse.
        while (row < exit) {
            Walking step = Walking.atHalfY(high.pos().relative(down, ++row), elevation);
            if (!usableTraverse(surface, paved, step)) return List.of();
            path.add(step);
        }
        for (int run = 0; run <= turns; run++) {
            int target = run == turns ? lateral : run % 2 == 0 ? firstSide : opposite;
            int runLength = Math.abs(target - offset), runStep = 0;
            while (offset != target) {
                offset += Integer.signum(target - offset);
                runStep++;
                if (runStep >= 3 && runStep <= runLength - 2) {
                    rampProgress++;
                    elevation = high.height() - (rampProgress * drop + rampLength / 2) / rampLength;
                }
                BlockPos column = high.pos().relative(down, row).relative(across, offset);
                Walking step = Walking.atHalfY(column, elevation);
                if (!usableTraverse(surface, paved, step)) return List.of();
                path.add(step);
            }
            if (run == turns) break;
            int nextRow = exit + (run + 1) * (depth - exit) / turns;
            while (row < nextRow) {
                BlockPos column = high.pos().relative(down, ++row).relative(across, offset);
                Walking step = Walking.atHalfY(column, elevation);
                if (!usableTraverse(surface, paved, step)) return List.of();
                path.add(step);
            }
        }
        return path.getLast().equals(low) ? path : List.of();
    }

    private static Map<BlockPos, Tread> foldTreads(Surface surface, List<Walking> path, Direction down, MountainTopology.Grade grade, Map<BlockPos, Tread> paved) {
        Map<BlockPos, Tread> treads = new LinkedHashMap<>();
        Set<BlockPos> centers = new HashSet<>();
        path.forEach(walk -> centers.add(walk.pos()));
        Direction outward = null;
        for (int i = 0; i < path.size(); i++) {
            Walking walk = path.get(i);
            BlockPos pos = walk.pos();
            Tread wood = new Tread(grade, null, true, walk.half());
            if (surface.writable(pos, true)) treads.putIfAbsent(pos, wood);
            else if (!paved.containsKey(pos) && !surface.fixedTread(pos)) return Map.of();
            Direction incoming = i == 0 ? null : heading(path.get(i - 1).pos(), pos);
            Direction outgoing = i + 1 == path.size() ? null : heading(pos, path.get(i + 1).pos());
            if (incoming != null && outgoing != null && incoming.getAxis() != outgoing.getAxis()) {
                // Each right-angle corner is a real 3x3, level landing. The two flat
                // tread steps at either end of a traverse let this pad meet the ramp
                // without a half-height seam or a diagonal gap.
                Tread landing = new Tread(grade, null, true, walk.half());
                for (int back = 0; back < 3; back++)
                    for (int forward = 0; forward < 3; forward++) {
                        BlockPos cell = pos.relative(incoming.getOpposite(), back).relative(outgoing, forward);
                        if (!addShoulder(surface, paved, treads, centers, cell, landing, true)) return Map.of();
                    }
                if (outgoing == down) outward = incoming;
                continue;
            }
            if (outward != null && (incoming == down || outgoing == down)) {
                // The whole U-turn has one tread height. Its outer edge can overhang the slope.
                BlockPos rim = pos.relative(outward);
                if (!addShoulder(surface, paved, treads, centers, rim, wood, true)) return Map.of();
                // Keep a row beyond the walking platform for the rail. At a chunk edge,
                // prefer a slightly shorter traverse over leaving its turn unguarded.
                BlockPos railFoot = rim.relative(outward);
                if (!surface.inside(railFoot)) return Map.of();
                if (surface.inside(railFoot.relative(outward)))
                    addShoulder(surface, paved, treads, centers, railFoot, wood, true);
            } else if (i > 0 && i < path.size() - 1) {
                // Keep the second lane on the same side of each traverse. At a wall, try the other side.
                if (!addShoulder(surface, paved, treads, centers, pos.relative(down), wood, true) && !addShoulder(surface, paved, treads, centers, pos.relative(down.getOpposite()), wood, true))
                    return Map.of();
            }
        }
        return treads;
    }

    private static boolean usableTraverse(Surface surface, Map<BlockPos, Tread> paved, Walking step) {
        return matches(paved, step, Profile.RAMP) && (paved.containsKey(step.pos()) || surface.writable(step.pos(), true));
    }

    private static int distance(Walking from, Walking to, Profile profile) {
        return Math.max(horizontalDistance(from.pos(), to.pos()), profile.gentle ? Math.abs(from.height() - to.height()) : Math.abs(from.pos().getY() - to.pos().getY()));
    }

    private static boolean matches(Map<BlockPos, Tread> paved, Walking walk, Profile profile) {
        if (conflicts(paved, walk.pos())) return false;
        Tread existing = paved.get(walk.pos());
        return !profile.gentle || existing == null || existing.downhill() == null && existing.half() == walk.half();
    }

    private Map<BlockPos, Tread> footprint(Surface surface, Guide guide, Landing start, Landing end, Route route, Map<BlockPos, Tread> paved, Profile profile, boolean widenBends) {
        List<Walking> path = route.path();
        MountainTopology.Grade grade = guide.grade();
        Map<BlockPos, Tread> segment = new LinkedHashMap<>();
        Set<BlockPos> centers = new HashSet<>();
        path.forEach(walk -> centers.add(walk.pos()));
        for (TurnPlatform platform : route.platforms()) {
            Tread tread = new Tread(grade, null, true, platform.half());
            for (BlockPos pos : platform.treads()) segment.put(pos, tread);
        }
        for (int i = 0; i < path.size(); i++) {
            Walking walk = path.get(i);
            BlockPos pos = walk.pos();
            BlockPos prev = i == 0 ? start.outside() : path.get(i - 1).pos();
            BlockPos next = i + 1 == path.size() ? end.outside() : path.get(i + 1).pos();
            boolean deck = surface.elevated(pos);
            if (!surface.writable(pos, profile.deck) && !paved.containsKey(pos)) continue; // Existing fixed socket.
            BlockPos lower = prev != null && prev.getY() < pos.getY() ? prev : next != null && next.getY() < pos.getY() ? next : null;
            Tread tread = new Tread(grade, profile.gentle || lower == null ? null : heading(pos, lower), deck, profile.gentle && walk.half());
            segment.merge(pos, tread, Tread::merge);
            Direction incoming = prev == null ? null : heading(prev, pos);
            Direction outgoing = next == null ? null : heading(pos, next);
            Direction direction = outgoing == null ? incoming : outgoing;
            if (direction == null) continue;
            Direction side = direction.getClockWise();
            if (incoming != null && outgoing != null && incoming.getAxis() != outgoing.getAxis()) {
                BlockPos inside = pos.relative(incoming.getOpposite()).relative(outgoing);
                if (widenBends && (profile.gentle || deck))
                    addShoulder(surface, paved, segment, centers, inside, tread, profile.deck);
                // Extend toward the outside of the bend. Keep the original two travel lanes clear.
                Tread landing = new Tread(grade, null, true, tread.half());
                Direction outward = outgoing.getOpposite();
                int extension = path.size() == 1 || i >= 2 && i + 2 < path.size() && heading(path.get(i - 2).pos(), prev) == incoming && heading(next, path.get(i + 2).pos()) == outgoing ? 2 : 1;
                for (int forward = 0; deck && widenBends && forward <= extension; forward++)
                    for (int lateral = 0; lateral <= extension; lateral++) {
                        if (forward == 0 && lateral == 0) continue;
                        BlockPos wing = pos.relative(incoming, forward).relative(outward, lateral);
                        // A corner cell can only be added when it has a horizontal link to the platform.
                        if ((forward == 0 || segment.containsKey(wing.relative(incoming.getOpposite()))) && (lateral == 0 || segment.containsKey(wing.relative(outward.getOpposite()))))
                            addShoulder(surface, paved, segment, centers, wing, landing, true);
                    }
                if (deck) side = outward;
            }
            int wings = widenBends ? Math.max(1, grade.width / 2) : 1;
            int added = 0;
            for (Direction wing : new Direction[]{side, side.getOpposite()})
                for (int distance = 1; distance <= wings; distance++) {
                    BlockPos shoulder = pos.relative(wing, distance);
                    if ((grade == MountainTopology.Grade.TRAIL || !widenBends) && added > 0) break;
                    if (!addShoulder(surface, paved, segment, centers, shoulder, tread, profile.deck)) break;
                    added++;
                }
        }
        return segment;
    }

    private static boolean addShoulder(Surface surface, Map<BlockPos, Tread> paved, Map<BlockPos, Tread> segment, Set<BlockPos> centers, BlockPos pos, Tread tread, boolean allowDeck) {
        if (conflicts(paved, pos) || conflicts(segment, pos) || !surface.inside(pos)) return false;
        if (paved.containsKey(pos)) return paved.get(pos).half() == tread.half();
        if (!surface.writable(pos, allowDeck))
            return surface.fixedTread(pos) && surface.socket(pos).half() == tread.half();
        for (int dy = -HEADROOM; dy <= HEADROOM; dy++) if (dy != 0 && centers.contains(pos.above(dy))) return false;
        if (!centers.contains(pos)) {
            boolean deck = tread.deck() || surface.elevated(pos);
            segment.putIfAbsent(pos, new Tread(tread.grade(), tread.downhill(), deck, tread.half()));
        }
        return true;
    }

    private static void addOpening(Set<LandingRim> openings, Landing landing) {
        Direction direction = landing.outside() == null ? null : heading(landing.inside(), landing.outside());
        if (direction != null) openings.add(new LandingRim(landing.inside(), direction));
    }

    private static boolean isOpening(Set<LandingRim> openings, BlockPos pos, Direction direction) {
        Direction lateral = direction.getClockWise();
        return openings.contains(new LandingRim(pos, direction))
                || openings.contains(new LandingRim(pos.relative(lateral), direction))
                || openings.contains(new LandingRim(pos.relative(lateral.getOpposite()), direction));
    }

    private static void recordLandings(List<Walking> path, Landing start, Landing end, Set<LandingRim> openings, Set<LandingRim> landings) {
        addOpening(openings, start);
        addOpening(openings, end);
        for (int i = 0; i < path.size(); i++) {
            BlockPos pos = path.get(i).pos();
            Direction before = i == 0 ? null : heading(path.get(i - 1).pos(), pos);
            Direction after = i + 1 == path.size() ? null : heading(pos, path.get(i + 1).pos());
            if (i == 0 || i + 1 == path.size()) {
                Landing landing = i == 0 ? start : end;
                Direction approach = landing.outside() == null ? null : heading(pos, landing.outside());
                if (approach == null) approach = before == null ? after : before;
                if (approach == null) continue;
                landings.add(new LandingRim(pos, approach.getClockWise()));
                landings.add(new LandingRim(pos, approach.getCounterClockWise()));
            } else if (before != null && after != null && before.getAxis() != after.getAxis()) {
                landings.add(new LandingRim(pos, before));
                landings.add(new LandingRim(pos, after.getOpposite()));
            }
        }
    }

    private int guardLanding(Surface surface, LandingRim landing, Map<BlockPos, Tread> treads, Map<BlockPos, BlockState> details, Set<BlockPos> rails, Set<LandingRim> openings, int budget) {
        Tread tread = treads.get(landing.pos());
        if (tread == null || tread.downhill() != null) return 0;
        BlockPos rim = landing.pos().relative(landing.out());
        // Follow the level width of the landing to its outer edge.
        for (int i = 0; i < 3; i++) {
            Tread sameLevel = treads.get(rim);
            if (sameLevel == null || sameLevel.half() != tread.half() || sameLevel.downhill() != null) break;
            rim = rim.relative(landing.out());
        }
        if (budget < 2 || !railSpace(surface, rim, treads, details, rails, 2)) return 0;
        Tread inner = treads.get(rim.relative(landing.out().getOpposite()));
        if (inner == null || inner.half() != tread.half() || inner.downhill() != null) return 0;
        // Expand the level rim with a two-cell bay if its floor and guard line fit.
        // The guard takes the next row so the new width stays walkable.
        if (budget >= 6) {
            BlockPos outer = rim.relative(landing.out());
            for (Direction side : new Direction[]{landing.out().getClockWise(), landing.out().getCounterClockWise()}) {
                BlockPos sideRim = rim.relative(side);
                BlockPos sideInner = sideRim.relative(landing.out().getOpposite());
                Tread neighbor = treads.get(sideInner);
                if (neighbor == null || neighbor.half() != tread.half() || neighbor.downhill() != null
                        || isOpening(openings, sideInner, landing.out())
                        || !railSpace(surface, sideRim, treads, details, rails, 2)
                        || !railSpace(surface, outer, treads, details, rails, 2)
                        || !railSpace(surface, outer.relative(side), treads, details, rails, 2)) continue;
                Tread board = new Tread(tread.grade(), null, true, tread.half());
                treads.put(rim, board);
                treads.put(sideRim, board);
                rails.add(outer.above());
                rails.add(outer.relative(side).above());
                return 6;
            }
        }
        rails.add(rim.above());
        return 2;
    }

    private Map<BlockPos, BlockState> deckDetails(Surface surface, Map<BlockPos, Tread> treads, Set<LandingRim> openings, Set<LandingRim> landings, Set<BlockPos> supports, Set<BlockPos> spanTreads, Set<BlockPos> jointRails, int budget) {
        Map<BlockPos, BlockState> details = new LinkedHashMap<>();
        Set<BlockPos> spanRails = new LinkedHashSet<>(surface.spanRails);
        for (BlockPos rail : jointRails)
            if (!surface.inside(rail.below()) || surface.groundCut(rail.below()) <= -2 && Arrays.stream(SIDES).anyMatch(side -> spanTreads.contains(rail.below().relative(side))))
                spanRails.add(rail);
        // Rasterize both parapets from the complete line, not from the local deck outline.
        // Even a one-cell turn at a chunk corner has its rail and footing on both sides.
        for (BlockPos rail : spanRails) {
            BlockPos edge = rail.below();
            if (budget < 2 || !surface.inside(edge) || treads.containsKey(edge) || conflicts(treads, edge)
                    || surface.protectedSpace(edge) || surface.protectedSpace(rail)
                    || !surface.cover(rail)) continue;
            BlockState footing = surface.level.getBlockState(edge);
            if (!surface.cover(edge) && !SectTerrain.isNaturalTerrain(footing)) continue;
            details.put(edge, this.deck);
            details.put(rail, this.railState(rail, spanRails));
            budget -= 2;
        }
        Set<BlockPos> rails = new LinkedHashSet<>();
        for (LandingRim landing : landings) {
            if (isOpening(openings, landing.pos(), landing.out()) || spanTreads.contains(landing.pos())) continue;
            budget -= this.guardLanding(surface, landing, treads, details, rails, openings, budget);
        }
        // Support suspended slabs before spending the remaining allowance on ordinary rails and piers.
        for (Map.Entry<BlockPos, Tread> cell : treads.entrySet()) {
            if (budget == 0) break;
            if (!cell.getValue().deck() || !cell.getValue().half()) continue;
            BlockPos beam = cell.getKey().below();
            if (!surface.bounds.isInside(beam) || !surface.level.isEmptyBlock(beam) || surface.protectedSpace(beam))
                continue;
            if (treads.containsKey(beam.below(HEADROOM))) continue;
            details.put(beam, this.deck);
            budget--;
        }
        for (Map.Entry<BlockPos, Tread> cell : treads.entrySet()) {
            BlockPos pos = cell.getKey();
            if (spanTreads.contains(pos)) continue;
            for (Direction side : SIDES) {
                BlockPos edge = pos.relative(side);
                if (budget < 2 || isOpening(openings, pos, side) || !railSpace(surface, edge, treads, details, rails))
                    continue;
                // Leave the approach to any adjoining walkable tread open.
                boolean crossing = false;
                for (Direction neighbor : new Direction[]{side, side.getOpposite()})
                    for (int dy : new int[]{-1, 1})
                        crossing |= treads.containsKey(edge.relative(neighbor).above(dy));
                if (crossing) continue;
                if (rails.add(edge.above())) budget -= 2;
            }
        }
        // A diagonal outside corner needs one extra post to make a face-connected bend.
        for (BlockPos rail : List.copyOf(rails)) {
            for (Direction side : SIDES) {
                if (budget < 2) break;
                BlockPos bend = rail.relative(side);
                Direction turn = side.getClockWise();
                if (!rails.contains(bend.relative(turn)) || rails.contains(rail.relative(turn)) || !treads.containsKey(rail.relative(turn).below()))
                    continue;
                if (railSpace(surface, bend.below(), treads, details, rails) && rails.add(bend)) budget -= 2;
            }
        }
        for (BlockPos rail : rails) {
            BlockState state = this.fence;
            for (Direction side : SIDES) {
                BlockPos next = rail.relative(side);
                if (rails.contains(next) || rails.contains(next.above()) || spanRails.contains(next))
                    state = state.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(side), true);
            }
            details.put(rail.below(), this.deck);
            details.put(rail, state);
        }
        for (BlockPos pos : supports) {
            Tread tread = treads.get(pos);
            if (tread == null || !tread.deck()) continue;
            int depth = -surface.groundCut(pos) - 1;
            if (depth < 1 || depth > MountainRoadworks.MAX_PIER_DEPTH || depth > budget) continue;
            BlockPos foot = pos.below(depth + 1);
            if (!surface.bounds.isInside(foot) || surface.protectedSpace(foot)
                    || !SectTerrain.isNaturalTerrain(surface.level.getBlockState(foot))
                    || !surface.level.getBlockState(foot).isFaceSturdy(surface.level, foot, Direction.UP)) continue;
            boolean clear = true;
            for (int dy = 1; dy <= depth; dy++) {
                BlockPos support = pos.below(dy);
                clear = surface.bounds.isInside(support) && !surface.protectedSpace(support) && surface.level.isEmptyBlock(support);
                if (details.containsKey(support) && !(dy == 1 && tread.half())) clear = false;
                for (int below = 0; below <= HEADROOM && clear; below++)
                    clear = !treads.containsKey(support.below(below));
                if (!clear) break;
            }
            if (!clear) continue;
            for (int dy = 1; dy <= depth; dy++)
                if (details.put(pos.below(dy), this.pillar) == null) budget--;
        }
        return details;
    }

    private static boolean railSpace(Surface surface, BlockPos edge, Map<BlockPos, Tread> treads, Map<BlockPos, BlockState> details, Set<BlockPos> rails) {
        return railSpace(surface, edge, treads, details, rails, 3);
    }

    private static boolean railSpace(Surface surface, BlockPos edge, Map<BlockPos, Tread> treads, Map<BlockPos, BlockState> details, Set<BlockPos> rails, int drop) {
        return surface.inside(edge) && surface.groundCut(edge) <= -drop && surface.bridgeSpace(edge)
                && surface.level.isEmptyBlock(edge) && surface.level.isEmptyBlock(edge.above())
                && !treads.containsKey(edge) && !conflicts(treads, edge) && !treads.containsKey(edge.above(HEADROOM + 1))
                && !details.containsKey(edge) && !details.containsKey(edge.above())
                && !rails.contains(edge) && !rails.contains(edge.above(2));
    }

    private BlockState railState(BlockPos rail, Set<BlockPos> rails) {
        BlockState state = this.fence;
        for (Direction side : SIDES) {
            BlockPos next = rail.relative(side);
            if (rails.contains(next) || rails.contains(next.above()))
                state = state.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(side), true);
        }
        return state;
    }

    private static boolean conflicts(Map<BlockPos, Tread> treads, BlockPos pos) {
        for (int dy = 1; dy <= HEADROOM; dy++)
            if (treads.containsKey(pos.above(dy)) || treads.containsKey(pos.below(dy))) return true;
        return false;
    }

    private boolean pavement(BlockState state) {
        return state.is(this.pavement.getBlock()) || state.is(this.trail.getBlock())
                || state.is(this.slab.getBlock()) || state.is(this.stairs.getBlock()) || state.is(this.deck.getBlock())
                || state.is(this.deckSlab.getBlock()) || state.is(this.deckStairs.getBlock());
    }

    private static boolean sameColumn(BlockPos a, BlockPos b) {
        return a.getX() == b.getX() && a.getZ() == b.getZ();
    }

    private static int horizontalDistance(BlockPos a, BlockPos b) {
        return Math.abs(a.getX() - b.getX()) + Math.abs(a.getZ() - b.getZ());
    }

    private Direction cornerAlong(BlockPos seam, Direction along) {
        if (!this.chunk.equals(ChunkPos.containing(seam.relative(along)))) return along;
        Direction back = along.getOpposite();
        return this.chunk.equals(ChunkPos.containing(seam.relative(back))) ? null : back;
    }

    private static Direction heading(BlockPos a, BlockPos b) {
        for (Direction direction : SIDES) if (sameColumn(a.relative(direction), b)) return direction;
        return null;
    }

    public record Span(BlockPos a, BlockPos b) {
        public static Span plan(List<BlockPos> line, ToIntFunction<BlockPos> height) {
            Span span = new Span(line.getFirst(), line.getLast());
            int length = horizontalDistance(span.a, span.b);
            if (length < 4 || length > 204 || 2 * Math.abs(span.a.getY() - span.b.getY()) > length) return null;
            int gap = 0, longest = 0;
            for (int i = 1; i < length; i++) {
                BlockPos p = MountainValleyBridges.linePoint(span.a, span.b, i, length);
                int floor = height.applyAsInt(p);
                if (floor > p.getY()) return null;
                gap = floor <= p.getY() - 3 ? gap + 1 : 0;
                longest = Math.max(longest, gap);
            }
            return longest >= 3 ? span : null;
        }

        public List<BlockPos> points() {
            int length = horizontalDistance(this.a, this.b);
            List<BlockPos> points = new ArrayList<>(length + 1);
            for (int i = 0; i <= length; i++) {
                BlockPos p = MountainValleyBridges.linePoint(this.a, this.b, i, length);
                points.add(this.tread(p).pos());
            }
            return points;
        }

        private Walking tread(BlockPos p) {
            int length = horizontalDistance(this.a, this.b), i = horizontalDistance(this.a, p);
            int height = 2 * (this.a.getY() + 1) + Math.floorDiv(2 * (this.b.getY() - this.a.getY()) * i + length / 2, length);
            return Walking.atHalfY(p, height);
        }

        private Direction side() {
            return Math.abs(this.b.getX() - this.a.getX()) >= Math.abs(this.b.getZ() - this.a.getZ()) ? Direction.SOUTH : Direction.EAST;
        }

        /**
         * The deck is rasterized as rows parallel to the dominant axis. On a diagonal,
         * those rows project to a narrower road than the nominal grade width. Expand the
         * raster width by the same projection factor used by the ordinary road planner.
         */
        public int halfWidth(MountainTopology.Grade grade) {
            int dx = Math.abs(this.b.getX() - this.a.getX());
            int dz = Math.abs(this.b.getZ() - this.a.getZ());
            int dominant = Math.max(dx, dz);
            if (dominant == 0) return grade.width / 2;
            int nominalColumns = 2 * (grade.width / 2) + 1;
            double projectedColumns = nominalColumns * Math.hypot(dx, dz) / dominant;
            return Math.max(grade.width / 2, (int) Math.round((projectedColumns - 1) / 2));
        }

        Set<BlockPos> rails(MountainTopology.Grade grade) {
            Set<BlockPos> rails = new LinkedHashSet<>();
            Direction side = this.side();
            int offset = this.halfWidth(grade) + 1;
            List<BlockPos> line = this.points();
            for (int sign : new int[]{-1, 1}) {
                Map<Integer, BlockPos> boundary = new LinkedHashMap<>();
                for (BlockPos p : line) {
                    int row = side == Direction.SOUTH ? p.getX() : p.getZ();
                    boundary.merge(row, p, (u, v) -> sign * (side == Direction.SOUTH ? v.getZ() - u.getZ() : v.getX() - u.getX()) > 0 ? v : u);
                }
                BlockPos previous = null;
                for (BlockPos edge : boundary.values()) {
                    if (edge.equals(this.a) || edge.equals(this.b)) continue;
                    BlockPos rail = edge.relative(side, sign * offset).above();
                    if (previous != null && horizontalDistance(previous, rail) == 2) {
                        BlockPos outside = previous.relative(side, sign);
                        rails.add(horizontalDistance(outside, rail) == 1 ? outside : rail.relative(side, sign));
                    }
                    rails.add(rail);
                    previous = rail;
                }
            }
            return rails;
        }

        public Map<ChunkPos, Guide> slices(MountainTopology.Grade grade) {
            return this.slices(grade, -1, -1);
        }

        public Map<ChunkPos, Guide> slices(MountainTopology.Grade grade, int routeA, int routeB) {
            // Assign a slice to every chunk touched by the actual deck cross-section,
            // guard rails, or the square landing pads. Centerline-only clipping can
            // omit a chunk on the outside of a diagonal bridge and leave a width-sized cut.
            Map<ChunkPos, List<BlockPos>> slices = new LinkedHashMap<>();
            int halfWidth = this.halfWidth(grade);
            int railOffset = halfWidth + 1;
            Direction side = this.side();
            List<BlockPos> line = this.points();
            for (int i = 0; i < line.size(); i++) {
                BlockPos point = line.get(i);
                Walking tread = this.tread(point);
                Set<ChunkPos> touched = new LinkedHashSet<>();
                for (int offset = -halfWidth; offset <= halfWidth; offset++)
                    touched.add(ChunkPos.containing(tread.pos().relative(side, offset)));
                if (i > 0 && i + 1 < line.size()) {
                    touched.add(ChunkPos.containing(tread.pos().relative(side, railOffset)));
                    touched.add(ChunkPos.containing(tread.pos().relative(side.getOpposite(), railOffset)));
                }
                for (ChunkPos chunk : touched)
                    slices.computeIfAbsent(chunk, _ -> new ArrayList<>()).add(point);
            }
            for (BlockPos rail : this.rails(grade))
                slices.computeIfAbsent(ChunkPos.containing(rail), _ -> new ArrayList<>()).add(rail.below());
            // Bank.addFloor lays a square platform, unlike the span's oriented deck.
            for (BlockPos bank : List.of(this.a, this.b))
                for (int dx = -halfWidth; dx <= halfWidth; dx++)
                    for (int dz = -halfWidth; dz <= halfWidth; dz++)
                        slices.computeIfAbsent(ChunkPos.containing(bank.offset(dx, 0, dz)), _ -> new ArrayList<>()).add(bank);
            Map<ChunkPos, Guide> result = new LinkedHashMap<>();
            slices.forEach((chunk, points) -> result.put(chunk, new Guide(points, grade, false, false, this, routeA, routeB)));
            return result;
        }
    }

    public record Guide(List<BlockPos> points, MountainTopology.Grade grade, boolean fixedStart, boolean fixedEnd,
                        Span span, int routeA, int routeB) {
        public Guide(List<BlockPos> points, MountainTopology.Grade grade, boolean fixedStart, boolean fixedEnd) {
            this(points, grade, fixedStart, fixedEnd, null, -1, -1);
        }

        public Guide(List<BlockPos> points, MountainTopology.Grade grade, boolean fixedStart, boolean fixedEnd, Span span) {
            this(points, grade, fixedStart, fixedEnd, span, -1, -1);
        }

        public Guide {
            points = List.copyOf(points);
            if (points.size() < (span == null ? 2 : 1))
                throw new IllegalArgumentException("A surface road needs sockets");
        }

        int distance(BlockPos pos) {
            int nearest = Integer.MAX_VALUE;
            for (BlockPos p : this.points) nearest = Math.min(nearest, horizontalDistance(pos, p));
            return nearest;
        }

        CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putLongArray("points", this.points.stream().mapToLong(BlockPos::asLong).toArray());
            tag.putString("grade", this.grade.name());
            tag.putBoolean("start", this.fixedStart);
            tag.putBoolean("end", this.fixedEnd);
            tag.putInt("route_a", this.routeA);
            tag.putInt("route_b", this.routeB);
            if (this.span != null) tag.putLongArray("span", new long[]{this.span.a().asLong(), this.span.b().asLong()});
            return tag;
        }

        static Guide load(CompoundTag tag) {
            Span span = tag.getLongArray("span").map(v -> new Span(BlockPos.of(v[0]), BlockPos.of(v[1]))).orElse(null);
            return new Guide(Arrays.stream(tag.getLongArray("points").orElseThrow()).mapToObj(BlockPos::of).toList(),
                    MountainTopology.Grade.valueOf(tag.getString("grade").orElseThrow()),
                    tag.getBooleanOr("start", false), tag.getBooleanOr("end", false), span,
                    tag.getIntOr("route_a", -1), tag.getIntOr("route_b", -1));
        }
    }

    private enum Profile {
        CONTOUR(true, false), RAMP(true, true), GROUND(false, false), DECK(false, true);

        private static final List<Profile> NARROW = List.of(CONTOUR, RAMP), WIDE = List.of(GROUND, DECK);
        final boolean gentle, deck;

        Profile(boolean gentle, boolean deck) {
            this.gentle = gentle;
            this.deck = deck;
        }

    }

    private static final class RoadTrace {
        private final Guide guide;
        private final int initialBudget;
        private String mode = "unprocessed";
        private String reason = "not-processed";
        private String profile = "none";
        private String profilesTried = "none";
        private Boolean cliff, stairs, needsLength;
        private BlockPos start, end;
        private List<BlockPos> route = List.of();
        private int cost = -1, remainingBudget, treads;

        private RoadTrace(Guide guide, int initialBudget) {
            this.guide = guide;
            this.initialBudget = initialBudget;
            this.remainingBudget = initialBudget;
        }
    }

    private record LandingRim(BlockPos pos, Direction out) {
    }

    private record Landing(BlockPos inside, BlockPos outside) {
        int seamRise() {
            return this.outside == null ? 0 : 2 * Math.abs(this.inside.getY() - this.outside.getY());
        }
    }

    private record BridgeKey(Span span, int routeA, int routeB) {
    }

    private record BridgeGuide(MountainTopology.Grade grade, int routeA, int routeB) {
    }

    private record RoadSocket(BlockPos pos, int routeA, int routeB) {
    }

    private record Bank(Span span, BlockPos pos, MountainTopology.Grade grade, int routeA, int routeB) {
        Direction inward() {
            BlockPos other = this.pos.equals(this.span.a()) ? this.span.b() : this.span.a();
            Direction side = this.span.side();
            Direction along = side.getClockWise();
            return (other.getX() - this.pos.getX()) * along.getStepX() + (other.getZ() - this.pos.getZ()) * along.getStepZ() > 0 ? along : along.getOpposite();
        }

        void addFloor(Map<BlockPos, Tread> floors) {
            int radius = this.grade.width / 2;
            Tread tread = new Tread(this.grade, null, true, false);
            for (int dx = -radius; dx <= radius; dx++)
                for (int dz = -radius; dz <= radius; dz++) floors.putIfAbsent(this.pos.offset(dx, 0, dz), tread);
        }
    }

    private record Joint(Map<BlockPos, Tread> floors, Set<BlockPos> rails) {
        static final Joint EMPTY = new Joint(Map.of(), Set.of());
    }

    private record Fold(List<Walking> path, Map<BlockPos, Tread> treads, int cost) {
    }

    private record Walking(BlockPos pos, boolean half) {
        static Walking atHalfY(BlockPos column, int height) {
            return new Walking(column.atY(Math.floorDiv(height - 1, 2)), (height & 1) != 0);
        }

        int height() {
            return 2 * this.pos.getY() + (this.half ? 1 : 2);
        }
    }

    private record TurnPlatform(List<BlockPos> treads, boolean half) {
    }

    private record Route(List<Walking> path, List<TurnPlatform> platforms) {
        static final Route EMPTY = new Route(List.of(), List.of());
    }

    private record Step(Walking walk, Direction direction, Direction approach, TurnPlatform platform,
                        int blocks, int cost, int estimate, Step previous) {
        long key() {
            int heading = this.direction == null ? 0 : this.direction.get2DDataValue() + 1;
            // Remember the preceding traverse across the whole connector, including multi-block offsets.
            int prior = this.approach == null ? 0 : this.approach.get2DDataValue() + 1;
            BlockPos pos = this.walk.pos();
            return (long) pos.getY() << 15 | (long) prior << 12 | (pos.getZ() & 15) << 8 | (pos.getX() & 15) << 4 | (this.walk.half() ? 8 : 0) | heading;
        }

        boolean conflicts(BlockPos next) {
            for (Step step = this; step != null; step = step.previous) {
                if (overlap(step.walk.pos(), next)) return true;
                if (step.platform != null && step.platform.treads().stream().anyMatch(pos -> overlap(pos, next)))
                    return true;
            }
            return false;
        }

        private static boolean overlap(BlockPos first, BlockPos second) {
            return sameColumn(first, second) && Math.abs(first.getY() - second.getY()) <= HEADROOM;
        }
    }

    private record Tread(MountainTopology.Grade grade, Direction downhill, boolean deck, boolean half) {
        Tread merge(Tread other) {
            return this; // The earlier, higher-priority lane owns the finished height.
        }

        BlockState state(MountainSurfaceRoad road) {
            if (this.half) return this.deck ? road.deckSlab : road.slab;
            if (this.downhill == null) {
                if (this.deck) return road.deck;
                return this.grade == MountainTopology.Grade.TRAIL ? road.trail : road.pavement;
            }
            return (this.deck ? road.deckStairs : road.stairs).setValue(BlockStateProperties.HORIZONTAL_FACING, this.downhill.getOpposite());
        }
    }

    private final class Surface {
        private final WorldGenLevel level;
        private final BoundingBox bounds;
        private final List<BoundingBox> buildings;
        private final LongSet roadClearance;
        private final Long2ObjectOpenHashMap<BlockPos> tops = new Long2ObjectOpenHashMap<>();
        private final Long2ObjectOpenHashMap<Boolean> deckSpace = new Long2ObjectOpenHashMap<>();
        private final Set<BlockPos> spanRails = new LinkedHashSet<>();

        Surface(WorldGenLevel level, BoundingBox bounds, List<BoundingBox> buildings, LongSet roadClearance) {
            this.level = level;
            this.bounds = bounds;
            this.buildings = buildings;
            this.roadClearance = roadClearance;
        }

        boolean inside(BlockPos pos) {
            return MountainSurfaceRoad.this.boundingBox.isInside(pos) && this.bounds.isInside(pos)
                    && this.bounds.isInside(pos.above(HEADROOM));
        }

        boolean shoulder(BlockPos pos, Profile profile) {
            return this.writable(pos, profile.deck) || this.fixedTread(pos);
        }

        int cost(Map<BlockPos, Tread> segment, Map<BlockPos, Tread> paved) {
            int cost = 0;
            for (BlockPos pos : segment.keySet())
                cost += this.treadCost(pos, paved);
            return cost;
        }

        private int treadCost(BlockPos pos, Map<BlockPos, Tread> paved) {
            return paved.containsKey(pos) ? 0 : 1 + this.clearanceWrites(pos);
        }

        private int clearanceWrites(BlockPos pos) {
            int count = 0;
            for (int i = 1; i <= HEADROOM; i++) if (!this.level.isEmptyBlock(pos.above(i))) count++;
            return count;
        }

        BlockPos seamTop(BlockPos column) {
            if (!(this.level instanceof WorldGenRegion region)) {
                ChunkPos pos = ChunkPos.containing(column);
                if (!(this.level instanceof ServerLevel server) || server.getChunkSource().getChunkNow(pos.x(), pos.z()) == null)
                    return null;
                return this.top(column);
            }
            ChunkPos pos = ChunkPos.containing(column);
            ChunkAccess access = region.getChunk(pos.x(), pos.z(), ChunkStatus.CARVERS, false);
            if (access == null) return null;
            // The protochunk worldgen heightmaps stay frozen during decoration on both sides of the seam.
            return column.atY(access.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, column.getX() & 15, column.getZ() & 15));
        }

        BlockPos top(BlockPos column) {
            long key = ChunkPos.pack(column.getX(), column.getZ());
            return this.tops.computeIfAbsent(key, ignored -> column.atY(
                    this.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ()) - 1));
        }

        int groundCut(BlockPos pos) {
            return this.top(pos).getY() - pos.getY();
        }

        boolean elevated(BlockPos pos) {
            return this.groundCut(pos) < 0;
        }

        boolean protectedSpace(BlockPos pos) {
            if (this.roadClearance.contains(pos.asLong())) return true;
            for (BoundingBox building : this.buildings)
                if (building.isInside(pos)) return true;
            return false;
        }

        boolean bridgeSpace(BlockPos pos) {
            if (!this.inside(pos)) return false;
            return this.elevated(pos) ? this.deckSpace.computeIfAbsent(pos.asLong(), ignored -> this.canDeck(pos)) : this.writable(pos, false);
        }

        boolean spanSpace(BlockPos pos) {
            return this.inside(pos) && (this.canDeck(pos) || this.writable(pos, false));
        }

        boolean canResurface(BlockPos pos) {
            if (!this.inside(pos)) return false;
            BlockState state = this.level.getBlockState(pos);
            if ((!state.is(MountainSurfaceRoad.this.pavement.getBlock()) && !state.is(MountainSurfaceRoad.this.trail.getBlock())) || !state.isFaceSturdy(this.level, pos, Direction.UP) || !this.fixedTread(pos))
                return false;
            for (BoundingBox building : this.buildings)
                for (int dy = 0; dy <= HEADROOM; dy++) if (building.isInside(pos.above(dy))) return false;
            return true;
        }

        boolean writable(BlockPos pos, boolean allowDeck) {
            if (!this.inside(pos) || this.spanRails.contains(pos) || this.spanRails.contains(pos.above())) return false;
            int cut = this.groundCut(pos);
            if (cut < 0) return allowDeck && cut >= -MAX_DECK_RISE
                    && this.deckSpace.computeIfAbsent(pos.asLong(), ignored -> this.canDeck(pos));
            // Resurface the exposed tread or place a deck above it. Buried treads and
            // solid blocks in the headroom are obstacles for every routing profile.
            if (cut != 0) return false;
            return SectTerrain.isNaturalTerrain(this.level.getBlockState(pos)) && this.level.getBlockState(pos.below()).isFaceSturdy(this.level, pos.below(), Direction.UP) && this.passable(pos, false);
        }

        Walking socket(BlockPos pos) {
            BlockState state = this.level.getBlockState(pos);
            return new Walking(pos, state.hasProperty(BlockStateProperties.SLAB_TYPE) && state.getValue(BlockStateProperties.SLAB_TYPE) == SlabType.BOTTOM);
        }

        Walking socket(BlockPos pos, Map<BlockPos, Tread> paved) {
            Tread tread = paved.get(pos);
            return tread == null ? this.socket(pos) : new Walking(pos, tread.half());
        }

        boolean fixedTread(BlockPos pos) {
            BlockState state = this.level.getBlockState(pos);
            return (MountainSurfaceRoad.this.pavement(state) || SectTerrain.isNaturalTerrain(state)) && this.passable(pos, true);
        }

        private boolean canDeck(BlockPos pos) {
            for (int i = 0; i <= HEADROOM; i++) {
                BlockPos at = pos.above(i);
                if (this.protectedSpace(at) || !this.cover(at)) return false;
            }
            return true;
        }

        private boolean passable(BlockPos pos, boolean fixed) {
            if (this.level.isOutsideBuildHeight(pos.below()) || this.level.isOutsideBuildHeight(pos.above(HEADROOM)))
                return false;
            BlockState floor = this.level.getBlockState(pos);
            if (!floor.getFluidState().isEmpty() || floor.getCollisionShape(this.level, pos).isEmpty()) return false;
            for (int i = 1; i <= HEADROOM; i++) {
                BlockPos at = pos.above(i);
                if (!this.cover(at) || !fixed && this.protectedSpace(at))
                    return false;
            }
            return fixed || !this.protectedSpace(pos);
        }

        private boolean cover(BlockPos pos) {
            BlockState state = this.level.getBlockState(pos);
            return state.getFluidState().isEmpty() && (state.isAir() || state.is(Blocks.SNOW) || state.is(SectBlockTags.GROUND_COVER));
        }
    }
}
