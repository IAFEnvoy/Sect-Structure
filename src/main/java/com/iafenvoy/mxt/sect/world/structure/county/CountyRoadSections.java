package com.iafenvoy.mxt.sect.world.structure.county;

import com.iafenvoy.mxt.sect.registry.tag.SectMaterialSetTags;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.road.CountyRoadMaterials;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.structure.CultivationSettlements;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Fixed dry joints let adjoining stretches fit independently from either end.
 */
final class CountyRoadSections {
    static final int GATE_REACH = 128;
    private static final int SPAN = 96, DETOUR = 64, JOINT_SEARCH = 24;
    private static final int VILLAGE_JOINT_CLEARANCE = 12;
    private static final int GATE_TURN_ROOM = 6, SLOPED_GATE_LEAD = 20;
    private static final int JUNCTION_APPROACH_LENGTH = 64, JUNCTION_APPROACH_WIDTH = 16;
    private static final int[] OFFSETS = {8, 16, 28, 44, 58};

    private CountyRoadSections() {
    }

    record Village(ChunkPos root, List<StructurePiece> pieces, BoundingBox bounds) {
    }

    record Section(List<BlockPos> guide, long county, long destination, @Nullable BlockPos firstApproach,
                   @Nullable BlockPos lastApproach, @Nullable Direction firstJoint, @Nullable Direction lastJoint,
                   BoundingBox search, List<Village> villages) {
        boolean affects(ChunkPos chunk) {
            return this.intersects(chunk.getMinBlockX(), chunk.getMinBlockZ(), chunk.getMaxBlockX(), chunk.getMaxBlockZ());
        }

        boolean intersects(int minX, int minZ, int maxX, int maxZ) {
            if (!this.search.intersects(minX, minZ, maxX, maxZ)) return false;
            if (this.firstApproach != null || this.lastApproach != null) return true;
            for (int i = 1; i < this.guide.size(); i++) {
                if (CountyRoads.intersects(this.guide.get(i - 1), this.guide.get(i), minX - DETOUR, minZ - DETOUR, maxX + DETOUR, maxZ + DETOUR))
                    return true;
            }
            return false;
        }

        double distanceTo(BlockPos point) {
            double nearest = Double.POSITIVE_INFINITY;
            for (int i = 1; i < this.guide.size(); i++) {
                BlockPos from = this.guide.get(i - 1), to = this.guide.get(i);
                double dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
                double x = point.getX() - from.getX(), z = point.getZ() - from.getZ();
                double length = dx * dx + dz * dz;
                if (length == 0) continue;
                double fraction = Math.clamp((x * dx + z * dz) / length, 0, 1);
                nearest = Math.min(nearest, Math.hypot(x - fraction * dx, z - fraction * dz));
            }
            return nearest;
        }
    }

    static List<Section> divide(CountyRoads.Link link, CultivationRealmPlan geography, Structure.GenerationContext context,
                                ChunkGeneratorStructureState state) {
        List<BlockPos> rough = link.points();
        boolean fromGate = !CountyRoads.isJunction(link.county()), toGate = !CountyRoads.isJunction(link.destination());
        List<BlockPos> pavement = rough.subList(fromGate ? 1 : 0, rough.size() - (toGate ? 1 : 0));
        // Round the whole road before choosing joints, so sections on either side of a bend follow one curve.
        List<BlockPos> curve = CountyRoadCurves.round(pavement, 48);
        List<BlockPos> guide = CountyRoadFallbacks.sample(curve);
        List<Village> villages = villagesAlong(curve, context, state);
        int end = guide.size() - 1;
        List<Integer> cuts = new ArrayList<>(List.of(0));
        for (int next = GATE_REACH; next <= end - GATE_REACH; ) {
            int cut = joint(guide, geography, next, end - GATE_REACH, villages);
            if (cut < 0) next += JOINT_SEARCH;
            else {
                cuts.add(cut);
                next = cut + SPAN;
            }
        }
        cuts.add(end);
        List<Section> result = new ArrayList<>();
        for (int i = 1; i < cuts.size(); i++) {
            int start = cuts.get(i - 1), finish = cuts.get(i);
            List<BlockPos> points = new ArrayList<>(List.of(guide.get(start).atY(0)));
            for (int j = start + 1; j < finish; j++)
                if (guide.get(j).getY() != 0)
                    points.add(guide.get(j).atY(0)); // sample marks the original curve vertices
            points.add(guide.get(finish).atY(0));
            int margin = i == 1 || i + 1 == cuts.size() ? GATE_REACH : DETOUR;
            BoundingBox bounds = BoundingBox.encapsulatingPositions(points).orElseThrow().inflatedBy(margin, 0, margin);
            result.add(new Section(List.copyOf(points), link.county(), link.destination(),
                    i == 1 && !CountyRoads.isJunction(link.county()) ? rough.getFirst() : null,
                    i + 1 == cuts.size() && !CountyRoads.isJunction(link.destination())
                            ? rough.getLast() : null, jointHeading(guide, start), jointHeading(guide, finish), bounds,
                    villages.stream().filter(village -> crosses(points, village.bounds(), 3)).toList()));
        }
        return List.copyOf(result);
    }

    private static List<Village> villagesAlong(List<BlockPos> curve, Structure.GenerationContext context, ChunkGeneratorStructureState state) {
        int reach = CountyVillagePaths.VILLAGE_REACH + VILLAGE_JOINT_CLEARANCE;
        BoundingBox area = BoundingBox.encapsulatingPositions(curve).orElseThrow().inflatedBy(reach, 0, reach);
        CultivationRealmChunkGenerator realm = (CultivationRealmChunkGenerator) context.chunkGenerator();
        CultivationSettlements settlements = realm.settlements(context.registryAccess(), state);
        List<Village> villages = new ArrayList<>();
        for (ChunkPos root : CountyRoads.villageRoots(context.registryAccess(), state, area)) {
            BlockPos center = root.getMiddleBlockPosition(0);
            if (!crosses(curve, BoundingBox.fromCorners(center, center), reach)) continue;
            settlements.village(root, context.heightAccessor(), context.structureTemplateManager()).ifPresent(village -> {
                BoundingBox bounds = village.pieces().calculateBoundingBox();
                if (crosses(curve, bounds, VILLAGE_JOINT_CLEARANCE))
                    villages.add(new Village(root, village.pieces().pieces(), bounds));
            });
        }
        return List.copyOf(villages);
    }

    private static boolean crosses(List<BlockPos> line, BoundingBox box, int margin) {
        for (int i = 1; i < line.size(); i++)
            if (CountyRoads.intersects(line.get(i - 1), line.get(i), box.minX() - margin, box.minZ() - margin,
                    box.maxX() + margin, box.maxZ() + margin)) return true;
        return false;
    }

    private static boolean inside(BlockPos pos, BoundingBox box, int margin) {
        return box.intersects(pos.getX() - margin, pos.getZ() - margin, pos.getX() + margin, pos.getZ() + margin);
    }

    static @Nullable Direction jointHeading(List<BlockPos> line, int index) {
        if (index == 0 || index == line.size() - 1) return null;
        return CountyRoads.heading(line.get(Math.max(0, index - 3)), line.get(Math.min(line.size() - 1, index + 3)));
    }

    private static int joint(List<BlockPos> line, CultivationRealmPlan geography, int target, int end, List<Village> villages) {
        for (int offset = 0; offset < JOINT_SEARCH && target + offset <= end; offset++) {
            int index = target + offset;
            BlockPos point = line.get(index);
            if (villages.stream().anyMatch(village -> inside(point, village.bounds(), VILLAGE_JOINT_CLEARANCE)))
                continue;
            double floor = height(geography, point);
            double before = Math.max(height(geography, line.get(index - 24)), height(geography, line.get(index - 48)));
            double after = Math.max(height(geography, line.get(index + 24)), height(geography, line.get(index + 48)));
            if (floor + 8 <= Math.min(before, after)) continue;
            before = Math.max(height(geography, line.get(index - 8)), height(geography, line.get(index - 16)));
            after = Math.max(height(geography, line.get(index + 8)), height(geography, line.get(index + 16)));
            if (floor + 5 <= Math.min(before, after)) continue;
            Direction across = CountyRoads.heading(line.get(index - 3), line.get(index + 3)).getClockWise();
            boolean dry = true;
            for (int along : new int[]{-6, 0, 6}) {
                for (int lane : new int[]{-3, 0, 3}) {
                    BlockPos test = line.get(index + along).relative(across, lane);
                    if (geography.sample(test.getX(), test.getZ()).waterLevel() != 0) {
                        dry = false;
                        break;
                    }
                }
                if (!dry) break;
            }
            if (dry) return index;
        }
        return -1;
    }

    private static double height(CultivationRealmPlan geography, BlockPos point) {
        return geography.sample(point.getX(), point.getZ()).floor();
    }

    static List<CountyRoadFallbacks.Section> fit(Section section, Structure.GenerationContext context, ChunkGeneratorStructureState state, CultivationRealmPlan geography, CultivationRealmPlan.Site site, Holder<Structure> county) {
        SectTerrain.Ground terrain = SectTerrain.ground(context);
        SectTerrain.Ground survey = CountyRoadContours.surveyGround(geography);
        List<BlockPos> guide = section.guide();
        CountyRoads.End first = section.firstApproach() == null ? null : CountyRoads.localGate(context, state, section.county(), section.firstApproach());
        CountyRoads.End last = section.lastApproach() == null ? null : CountyRoads.localGate(context, state, section.destination(), section.lastApproach());
        if (section.firstApproach() != null && first == null || section.lastApproach() != null && last == null)
            return List.of();
        BlockPos start = first == null ? jointHeight(guide.getFirst(), section.firstJoint(), terrain) : first.position();
        BlockPos end = last == null ? jointHeight(guide.getLast(), section.lastJoint(), terrain) : last.position();
        List<BlockPos> path = align(guide, start, end, first, last);
        if (path.size() < 2) return List.of();
        List<BoundingBox> obstacles = CountyRoads.localReservations(context, state, site, section.search(), county, null);
        Predicate<BlockPos> clear = CountyRoads.obstacleMask(obstacles).and(pos -> section.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()));
        int maxBridge = ((CultivationRealmChunkGenerator) context.chunkGenerator()).countyBridgeMaxLength();
        for (BlockPos point : CountyRoadFallbacks.sample(path))
            if (geography.sample(point.getX(), point.getZ()).ocean() && terrain.waterDepth(point.getX(), point.getZ()) > 0)
                return CountyRoadFallbacks.divide(path, terrain, clear, maxBridge, context.seed(), first != null, last != null);
        Optional<CountyRoadFallbacks.Section> direct = road(path, terrain, clear, maxBridge);
        int baseline = Math.max(path.getFirst().getY(), path.getLast().getY());
        List<BlockPos> shortcut = softened(path);
        boolean muchShorter = CountyRoadCurves.length(path) > CountyRoadCurves.length(shortcut) * 1.25 + 24;
        Optional<CountyRoadFallbacks.Section> shorter = !shortcut.equals(path) && (muchShorter || direct.isEmpty())
                ? road(shortcut, terrain, clear, maxBridge) : Optional.empty();
        if (shorter.isPresent() && low(shorter.get(), baseline)
                && (muchShorter || shorter.get().treads().stream().anyMatch(SectStairway.Tread::bridge)))
            return List.of(shorter.get());
        if (direct.isPresent() && low(direct.get(), baseline)) return List.of(direct.get());
        if (direct.isEmpty()) {
            List<CountyRoadFallbacks.Section> gate = gateBridge(path, first, last, terrain, clear, maxBridge);
            if (!gate.isEmpty()) return gate;
            List<CountyRoadFallbacks.Section> through = throughVillage(section, context, state, site, county, terrain, path, first, last, maxBridge);
            if (!through.isEmpty()) return through;
            if (first != null || last != null) {
                Optional<CountyRoadFallbacks.Section> paved = CountyRoadFallbacks.fitGate(path, terrain, clear, maxBridge, first != null, last != null);
                if (paved.isPresent() && low(paved.get(), baseline)) return List.of(paved.get());
            }
        }

        // Keep each arm in its own approach near a shared junction before trying wider hillside detours.
        BlockPos firstFork = first == null && section.firstJoint() == null ? start.atY(0) : null;
        BlockPos lastFork = last == null && section.lastJoint() == null ? end.atY(0) : null;
        if (firstFork != null || lastFork != null) {
            Predicate<BlockPos> approach = clear.and(point -> !nearJunction(point, firstFork) && !nearJunction(point, lastFork)
                    || section.distanceTo(point) <= JUNCTION_APPROACH_WIDTH);
            Optional<CountyRoadFallbacks.Section> fitted = bypass(path, first, last, terrain, survey, approach, baseline)
                    .or(() -> adjust(path, terrain, survey, approach, direct.isEmpty()));
            if (fitted.isPresent()) return List.of(fitted.get());
            if (direct.isPresent()) return List.of(direct.get());
            fitted = road(path, terrain, approach, maxBridge)
                    .or(() -> CountyRoadFallbacks.fit(path, terrain, approach, maxBridge));
            if (fitted.isPresent()) return List.of(fitted.get());
        }

        Optional<CountyRoadFallbacks.Section> fitted = bypass(path, first, last, terrain, survey, clear, baseline)
                .or(() -> adjust(path, terrain, survey, clear, direct.isEmpty()))
                .or(() -> direct);
        if (fitted.isPresent()) return List.of(fitted.get());
        List<BlockPos> dry = CountyRoadDetours.findDry(path.getFirst(), first == null
                ? CountyRoads.heading(path.getFirst(), path.get(1)) : first.outward(), path.getLast(), last == null
                ? CountyRoads.heading(path.getLast(), path.get(path.size() - 2)) : last.outward(), geography, clear);
        if (!dry.isEmpty()) {
            Optional<CountyRoadFallbacks.Section> detour = road(align(dry, start, end, first, last), terrain, clear, 0);
            if (detour.isPresent()) return List.of(detour.get());
        }
        if (shorter.isPresent()) return List.of(shorter.get());
        if (first != null || last != null) {
            Optional<CountyRoadFallbacks.Section> gate = CountyRoadFallbacks.fitGate(path, terrain, clear, maxBridge, first != null, last != null);
            if (gate.isPresent()) return List.of(gate.get());
            // A straight climb can gain enough height before the first curve needs a level tread.
            List<BlockPos> extended = align(guide, start, end, first, last,
                    longLead(first, end), longLead(last, start));
            if (!extended.equals(path)) {
                gate = CountyRoadFallbacks.fitGate(extended, terrain, clear, maxBridge, first != null, last != null);
                if (gate.isPresent()) return List.of(gate.get());
            }
        }
        return CountyRoadFallbacks.divide(path, terrain, clear, maxBridge, context.seed(), first != null, last != null);
    }

    private static boolean nearJunction(BlockPos point, @Nullable BlockPos junction) {
        return junction != null && point.atY(0).distSqr(junction) <= JUNCTION_APPROACH_LENGTH * JUNCTION_APPROACH_LENGTH;
    }

    private static Optional<CountyRoadFallbacks.Section> bypass(List<BlockPos> path, CountyRoads.@Nullable End first,
                                                                CountyRoads.@Nullable End last, SectTerrain.Ground terrain,
                                                                SectTerrain.Ground survey, Predicate<BlockPos> clear, int baseline) {
        Direction left = CountyRoads.heading(path.getFirst(), path.getLast()).getClockWise();
        List<BlockPos> bypass = new ArrayList<>();
        for (int offset : OFFSETS) {
            for (Direction side : List.of(left, left.getOpposite())) {
                bypass.clear();
                bypass.add(path.getFirst());
                if (first != null) bypass.add(first.landing().atY(0));
                BlockPos a = first == null ? path.getFirst() : first.landing();
                BlockPos b = last == null ? path.getLast() : last.landing();
                bypass.add(between(a, b, .30).relative(side, offset));
                bypass.add(between(a, b, .70).relative(side, offset));
                if (last != null) bypass.add(last.landing().atY(0));
                bypass.add(path.getLast());
                if (!quickClear(bypass, survey, clear)) continue;
                Optional<CountyRoadFallbacks.Section> fitted = road(bypass, terrain, clear, 0);
                if (fitted.isPresent() && low(fitted.get(), baseline)) return fitted;
            }
        }
        return Optional.empty();
    }

    private static Optional<CountyRoadFallbacks.Section> adjust(List<BlockPos> path, SectTerrain.Ground terrain,
                                                                SectTerrain.Ground survey, Predicate<BlockPos> clear,
                                                                boolean blocked) {
        List<BlockPos> adjusted = CountyRoadContours.follow(path, survey, clear, blocked).controls();
        return adjusted == path ? Optional.empty() : road(adjusted, terrain, clear, 0);
    }

    private static List<CountyRoadFallbacks.Section> gateBridge(List<BlockPos> path, CountyRoads.@Nullable End first,
                                                                CountyRoads.@Nullable End last, SectTerrain.Ground terrain,
                                                                Predicate<BlockPos> clear, int maxBridge) {
        List<CountyRoadFallbacks.Section> forward = bridgeFromGate(path, first, terrain, clear, maxBridge);
        if (!forward.isEmpty()) return forward;
        return bridgeFromGate(path.reversed(), last, terrain, clear, maxBridge).reversed().stream()
                .map(CountyRoadFallbacks::reverse).toList();
    }

    private static List<CountyRoadFallbacks.Section> bridgeFromGate(List<BlockPos> path, CountyRoads.@Nullable End gate,
                                                                    SectTerrain.Ground terrain, Predicate<BlockPos> clear, int maxBridge) {
        if (gate == null || maxBridge < 4) return List.of();
        BlockPos start = path.getFirst(), finish = path.getLast();
        int ground = terrain.at(start.getX(), start.getZ());
        if (start.getY() < ground + 4) return List.of();
        List<BlockPos> line = CountyRoadFallbacks.sample(path);
        Direction across = gate.outward().getClockWise();
        for (int i = 4; i < line.size() && i <= maxBridge; i++) {
            BlockPos point = line.get(i);
            if (CountyRoads.heading(start, point) != gate.outward() || !gate.faces(point)) continue;
            int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
            for (int lane = -SectStairway.COUNTY_ROAD_HALF_WIDTH; lane <= SectStairway.COUNTY_ROAD_HALF_WIDTH; lane++) {
                BlockPos bank = point.relative(across, lane);
                int height = terrain.solidAt(bank.getX(), bank.getZ());
                low = Math.min(low, height);
                high = Math.max(high, height);
            }
            BlockPos end = i == line.size() - 1 ? finish : point.atY(Math.min(low + 4, Math.max(high - 2, start.getY())));
            if (high - 2 > low + 4) continue;
            Optional<SectStairway.Route> deck = SectStairway.fitCountyGapBridge(start, end, terrain, clear, maxBridge, true);
            if (deck.isEmpty()) continue;
            CountyRoadFallbacks.Section bridge = new CountyRoadFallbacks.Section(start, end, CountyRoadFallbacks.trace(List.of(start, end)), deck.get().surface());
            if (end.equals(finish)) return List.of(bridge);
            List<BlockPos> tail = new ArrayList<>(List.of(end));
            for (int j = i + 1; j < line.size() - 1; j++)
                if (line.get(j).getY() != 0) tail.add(line.get(j).atY(0));
            tail.add(finish);
            Optional<CountyRoadFallbacks.Section> road = road(tail, terrain, clear, maxBridge)
                    .or(() -> CountyRoadFallbacks.fit(tail, terrain, clear, maxBridge));
            if (road.isPresent() && CountyRoadFallbacks.bridgeFitsSeam(deck.get(), road.get()))
                return List.of(bridge, road.get());
            List<CountyRoadFallbacks.Section> rest = CountyRoadFallbacks.divide(tail, terrain, clear, maxBridge);
            if (CountyRoadFallbacks.connects(rest, end, finish)
                    && rest.stream().allMatch(part -> CountyRoadFallbacks.bridgeFitsSeam(deck.get(), part))) {
                List<CountyRoadFallbacks.Section> result = new ArrayList<>(List.of(bridge));
                result.addAll(rest);
                return List.copyOf(result);
            }
        }
        return List.of();
    }

    private static List<CountyRoadFallbacks.Section> throughVillage(Section section, Structure.GenerationContext context,
                                                                    ChunkGeneratorStructureState state, CultivationRealmPlan.Site site,
                                                                    Holder<Structure> county, SectTerrain.Ground terrain,
                                                                    List<BlockPos> path, CountyRoads.@Nullable End first,
                                                                    CountyRoads.@Nullable End last, int maxBridge) {
        BlockPos start = path.getFirst(), end = path.getLast();
        for (Village village : section.villages()) {
            if (inside(start, village.bounds(), 0) || inside(end, village.bounds(), 0) || !crosses(path, village.bounds(), 0))
                continue;
            List<BoundingBox> obstacles = CountyRoads.localReservations(context, state, site, section.search(), county, village.root());
            village.pieces().forEach(piece -> obstacles.add(piece.getBoundingBox()));
            Predicate<BlockPos> clear = CountyRoads.obstacleMask(obstacles)
                    .and(pos -> section.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()));
            for (CountyVillagePaths.Through passage : CountyVillagePaths.through(context, village.pieces(), start, end, terrain, clear)) {
                Optional<CountyRoadFallbacks.Section> approach = villageApproach(start, first, passage.from(), passage.fromOutward(), terrain, clear, maxBridge, false);
                if (approach.isEmpty()) continue;
                Optional<CountyRoadFallbacks.Section> departure = villageApproach(end, last, passage.to(), passage.toOutward(), terrain, clear, maxBridge, true);
                if (departure.isPresent())
                    return List.of(approach.get(), new CountyRoadFallbacks.Section(passage.from(), passage.to(),
                            CountyRoadFallbacks.trace(passage.street()), List.of(), List.of(),
                            passage.street().subList(1, passage.street().size() - 1)), departure.get());
            }
        }
        return List.of();
    }

    private static Optional<CountyRoadFallbacks.Section> villageApproach(BlockPos anchor, CountyRoads.@Nullable End gate,
                                                                         BlockPos mouth, Direction outward, SectTerrain.Ground terrain,
                                                                         Predicate<BlockPos> clear, int maxBridge, boolean reverse) {
        if (!CountyRoadDetours.onOutwardSide(mouth, outward, anchor) || gate != null && !gate.faces(mouth))
            return Optional.empty();
        List<BlockPos> points = new ArrayList<>(List.of(anchor));
        if (gate != null) points.add(gate.landing().atY(0));
        if (CountyRoadCurves.distance(anchor, mouth) >= 12) points.add(mouth.relative(outward, 6).atY(0));
        points.add(mouth);
        List<BlockPos> controls = reverse ? points.reversed() : points;
        return road(controls, terrain, clear, maxBridge).or(() -> {
            List<BlockPos> curve = CountyRoadCurves.round(CountyRoadCurves.openCorners(controls), 4);
            if (curve.size() < 2) return Optional.empty();
            return SectStairway.fitCountyVillageJunction(curve, terrain, clear)
                    .map(road -> new CountyRoadFallbacks.Section(curve.getFirst(), curve.getLast(),
                            CountyRoadFallbacks.trace(curve), road.surface()));
        });
    }

    private static List<BlockPos> align(List<BlockPos> guide, BlockPos start, BlockPos end, CountyRoads.@Nullable End first, CountyRoads.@Nullable End last) {
        return align(guide, start, end, first, last, first == null ? start : first.landing(), last == null ? end : last.landing());
    }

    private static BlockPos longLead(CountyRoads.@Nullable End gate, BlockPos opposite) {
        if (gate == null) return opposite;
        BlockPos lead = gate.position().relative(gate.outward(), SLOPED_GATE_LEAD);
        return CountyRoadDetours.onOutwardSide(lead.relative(gate.outward(), GATE_TURN_ROOM), gate.outward(), opposite)
                ? lead : gate.landing();
    }

    private static List<BlockPos> align(List<BlockPos> guide, BlockPos start, BlockPos end, CountyRoads.@Nullable End first,
                                        CountyRoads.@Nullable End last, BlockPos departure, BlockPos arrival) {
        List<BlockPos> result = new ArrayList<>();
        result.add(start);
        if (first != null) result.add(departure.atY(0));
        for (int i = 1; i < guide.size() - 1; i++) {
            BlockPos point = guide.get(i);
            // The rounded forecast can have one-block legs next to a gate's new straight lead.
            if (!beyondGate(first, departure, point) || !beyondGate(last, arrival, point)) continue;
            if (!result.getLast().atY(0).equals(point.atY(0))) result.add(point);
        }
        if (last != null && !result.getLast().atY(0).equals(arrival.atY(0))) result.add(arrival.atY(0));
        if (!result.getLast().atY(0).equals(end.atY(0))) result.add(end);
        return result;
    }

    private static boolean beyondGate(CountyRoads.@Nullable End gate, BlockPos lead, BlockPos point) {
        return gate == null || CountyRoadDetours.onOutwardSide(lead, gate.outward(), point)
                && CountyRoadCurves.distance(lead, point) >= GATE_TURN_ROOM;
    }

    private static List<BlockPos> softened(List<BlockPos> path) {
        return path.size() <= 4 ? path : List.of(path.getFirst(), path.get(1), path.get(path.size() - 2), path.getLast());
    }

    private static boolean quickClear(List<BlockPos> line, SectTerrain.Ground terrain, Predicate<BlockPos> clear) {
        for (int i = 1; i < line.size(); i++) {
            BlockPos from = line.get(i - 1), to = line.get(i);
            int steps = Math.max(1, (int) Math.ceil(CountyRoadCurves.distance(from, to) / 8));
            for (int step = 0; step < steps; step++) {
                BlockPos point = between(from, to, (double) step / steps);
                if (!clear.test(point) || terrain.waterDepth(point.getX(), point.getZ()) > 0) return false;
            }
        }
        return true;
    }

    private static Optional<CountyRoadFallbacks.Section> road(List<BlockPos> path, SectTerrain.Ground terrain, Predicate<BlockPos> clear, int maxBridge) {
        List<BlockPos> controls = CountyRoadCurves.openCorners(path);
        if (!CountyRoadCurves.reasonable(controls)) return Optional.empty();
        List<BlockPos> curve = CountyRoadCurves.round(controls, 8);
        return SectStairway.fitCountySurfaceRoad(curve, terrain, clear, maxBridge, false).map(route -> new CountyRoadFallbacks.Section(curve.getFirst(), curve.getLast(), CountyRoadFallbacks.trace(curve), route.surface()));
    }

    private static boolean low(CountyRoadFallbacks.Section section, int baseline) {
        return section.treads().stream().noneMatch(tread -> !tread.bridge() && tread.position().getY() > baseline + 8);
    }

    static List<CountyRoadMaterials.Dock> docks(List<CountyRoadFallbacks.Section> sections, Structure.GenerationContext context, CultivationRealmPlan geography) {
        List<CountyRoadMaterials.Dock> docks = new ArrayList<>();
        for (CountyRoadFallbacks.Section section : sections) {
            if (section.boats().isEmpty()) continue;
            BlockPos endTread = section.treads().getLast().position().atY(0);
            boolean forward = endTread.distSqr(section.to().atY(0)) < endTread.distSqr(section.from().atY(0));
            BlockPos landing = forward ? section.from() : section.to(), end = forward ? section.to() : section.from();
            CultivationRealmPlan.Theme theme = geography.themeAt(landing.getX(), landing.getZ());
            Identifier style = CountyRoadMaterials.choose(context.registryAccess(), SectMaterialSetTags.DOCK, theme, context.seed() ^ landing.asLong());
            docks.add(CountyRoadMaterials.Dock.between(landing, end, style));
        }
        return List.copyOf(docks);
    }

    static BlockPos jointHeight(BlockPos point, @Nullable Direction heading, SectTerrain.Ground terrain) {
        int ground = terrain.at(point.getX(), point.getZ());
        return point.atY(heading == null ? ground : SectStairway.surveyedCliffDeck(point, heading, terrain, _ -> true).orElse(ground));
    }

    private static BlockPos between(BlockPos from, BlockPos to, double fraction) {
        return new BlockPos(from.getX() + (int) Math.round((to.getX() - from.getX()) * fraction), 0,
                from.getZ() + (int) Math.round((to.getZ() - from.getZ()) * fraction));
    }
}
