package com.iafenvoy.mxt.sect.world.structure.county;

import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadSegment;
import com.iafenvoy.mxt.sect.world.road.CountyDock;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain.Ground;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

public final class CountyRoadFallbacks {
    private static final int LAND_SPAN = 96, MIN_STUB = 16, BRIDGE_APPROACH_REACH = 64, SHORT_RIVER_SPAN = 24;
    private static final int SHORE_APPROACH_REACH = 64, FERRY_PROBE_STEP = 4;
    private static final int SHORE_GAP = 32, SHORE_SPAN = 192;

    public record Section(BlockPos from, BlockPos to, List<AtlasRoadSegment> trace, List<SectStairway.Tread> treads,
                          List<CountyDock.Boat> boats, List<BlockPos> villageStreet) {
        public Section(BlockPos from, BlockPos to, List<AtlasRoadSegment> trace, List<SectStairway.Tread> treads) {
            this(from, to, trace, treads, List.of());
        }

        public Section(BlockPos from, BlockPos to, List<AtlasRoadSegment> trace, List<SectStairway.Tread> treads,
                       List<CountyDock.Boat> boats) {
            this(from, to, trace, treads, boats, List.of());
        }
    }

    private record Crossing(int start, int end, List<Section> sections) {
    }

    private record Landing(int anchor, Section dock, Optional<Section> approach) {
    }

    private enum Grade {
        SURFACE, SURFACE_SWITCHBACK, DETOUR, MOUNTAIN, ROUGH, DOCK_APPROACH
    }

    private CountyRoadFallbacks() {
    }

    public static List<Section> divide(List<BlockPos> controls, Ground terrain, Predicate<BlockPos> clear, int maxBridge) {
        return divide(controls, terrain, clear, maxBridge, 0);
    }

    static List<Section> divide(List<BlockPos> controls, Ground terrain, Predicate<BlockPos> clear, int maxBridge, long seed) {
        return divide(controls, terrain, clear, maxBridge, seed, false, false);
    }

    static List<Section> divide(List<BlockPos> controls, Ground terrain, Predicate<BlockPos> clear, int maxBridge,
                                long seed, boolean firstGate, boolean lastGate) {
        return anchored(survey(controls, terrain, terrain, clear, maxBridge, seed, firstGate, lastGate),
                controls.getFirst(), controls.getLast());
    }

    static List<Section> survey(List<BlockPos> controls, Ground terrain, Ground guide, Predicate<BlockPos> clear, int maxBridge, long seed) {
        return survey(controls, terrain, guide, clear, maxBridge, seed, false, false);
    }

    private static List<Section> survey(List<BlockPos> controls, Ground terrain, Ground guide, Predicate<BlockPos> clear,
                                        int maxBridge, long seed, boolean firstGate, boolean lastGate) {
        List<BlockPos> line = sample(controls);
        int size = line.size();
        if (size < 2) return List.of();
        int[] kinds = new int[size];
        for (int i = 0; i < size; i++) {
            BlockPos point = line.get(i);
            // Ferries need navigable water. The construction mask still applies to every bridge, pier and approach block.
            if (terrain.waterDepth(point.getX(), point.getZ()) > 0) kinds[i] = 1;
            else if (!clear.test(point)) kinds[i] = -1;
        }
        Map<Integer, Crossing> crossings = new HashMap<>();
        int previous = 0;
        for (int start = 0; start < size; ) {
            int end = start;
            while (end + 1 < size && kinds[end + 1] == kinds[start]) end++;
            if (kinds[start] == 1) {
                int lastWet = shoreRun(kinds, start, end);
                Crossing crossing = lastWet > end ? alongShore(line, kinds, start - 1, lastWet + 1, previous, terrain, clear, maxBridge) : null;
                if (crossing == null)
                    crossing = crossing(line, kinds, start - 1, end + 1, previous, terrain, clear, maxBridge, seed);
                if (crossing != null) {
                    crossings.put(crossing.start(), crossing);
                    previous = crossing.end();
                    end = Math.max(end, previous - 1);
                }
            }
            start = end + 1;
        }
        List<Section> sections = new ArrayList<>();
        for (int first = 0; first < size - 1; ) {
            Crossing crossing = crossings.get(first);
            if (crossing != null) {
                sections.addAll(crossing.sections());
                first = crossing.end();
            } else if (kinds[first] == 0) {
                int last = first;
                while (last + 1 < size && kinds[last + 1] == 0 && !crossings.containsKey(last)) last++;
                land(sections, line, first, last, terrain, guide, clear, maxBridge, firstGate, lastGate);
                first = crossings.containsKey(last) ? last : last + 1;
            } else first++;
        }
        return sections;
    }

    private static void land(List<Section> sections, List<BlockPos> line, int start, int end, Ground terrain, Ground guide,
                             Predicate<BlockPos> clear, int maxBridge, boolean firstGate, boolean lastGate) {
        for (int first = start; first < end; ) {
            int last = Math.min(end, first + LAND_SPAN);
            boolean fromGate = firstGate && first == 0, toGate = lastGate && last == line.size() - 1;
            List<BlockPos> waypoints = surveyed(line, first, last, start, end, terrain);
            Optional<Section> section = fitLand(waypoints, terrain, guide, clear, maxBridge, fromGate, toGate)
                    .or(() -> shoreRoad(waypoints.getFirst(), waypoints.getLast(), terrain, clear));
            if (section.isPresent()) sections.add(section.get());
            else if (last - first >= 2 * MIN_STUB) {
                int mid = (first + last) / 2;
                List<BlockPos> prefix = surveyed(line, first, mid, start, end, terrain);
                List<BlockPos> suffix = surveyed(line, mid, last, start, end, terrain);
                Optional<Section> before = fitLand(prefix, terrain, guide, clear, maxBridge, fromGate, false);
                Optional<Section> after = fitLand(suffix, terrain, guide, clear, maxBridge, false, toGate);
                if ((before.isEmpty() || after.isEmpty()) && maxBridge > 0) {
                    List<Section> repair = repairGap(line, first, last, start, end, mid, terrain, guide, clear, maxBridge, fromGate, toGate);
                    if (!repair.isEmpty()) {
                        sections.addAll(repair);
                        first = last;
                        continue;
                    }
                }
                before.ifPresent(sections::add);
                if (before.isPresent() != after.isPresent() && maxBridge > 0) {
                    BlockPos from = before.map(Section::to).orElseGet(waypoints::getFirst);
                    BlockPos to = after.map(Section::from).orElseGet(waypoints::getLast);
                    Section approach = before.orElseGet(after::orElseThrow);
                    SectStairway.fitCountyGapBridge(from, to, terrain, clear, maxBridge)
                            .filter(bridge -> bridgeFitsSeam(bridge, approach))
                            .map(bridge -> new Section(from, to, trace(List.of(from, to)), bridge.surface()))
                            .ifPresent(sections::add);
                }
                after.ifPresent(sections::add);
            }
            first = last;
        }
    }

    private static List<Section> repairGap(List<BlockPos> line, int first, int last, int landStart, int landEnd, int middle,
                                           Ground terrain, Ground guide, Predicate<BlockPos> clear, int maxBridge,
                                           boolean firstGate, boolean lastGate) {
        for (int center : new int[]{middle, (first + middle) / 2, (middle + last) / 2}) {
            for (int radius : new int[]{6, 12, 20, 32}) {
                int left = Math.max(first + 4, center - radius), right = Math.min(last - 4, center + radius);
                BlockPos from = landJoint(line, left, landStart, landEnd, terrain), to = landJoint(line, right, landStart, landEnd, terrain);
                Optional<SectStairway.Route> deck = SectStairway.fitCountyGapBridge(from, to, terrain, clear, maxBridge);
                if (deck.isEmpty()) continue;
                Optional<Section> before = fitLand(surveyed(line, first, left, landStart, landEnd, terrain), terrain, guide, clear,
                        maxBridge, firstGate, false).filter(road -> bridgeFitsSeam(deck.get(), road));
                if (before.isEmpty()) continue;
                Optional<Section> after = fitLand(surveyed(line, right, last, landStart, landEnd, terrain), terrain, guide, clear,
                        maxBridge, false, lastGate).filter(road -> bridgeFitsSeam(deck.get(), road));
                if (after.isPresent())
                    return List.of(before.get(), new Section(from, to, trace(List.of(from, to)), deck.get().surface()), after.get());
            }
        }
        return List.of();
    }

    private static Optional<Section> fitLand(List<BlockPos> points, Ground terrain, Ground guide, Predicate<BlockPos> clear,
                                             int maxBridge, boolean firstGate, boolean lastGate) {
        Optional<Section> road = fit(points, terrain, guide, clear, maxBridge, true);
        if (road.isPresent() || !firstGate && !lastGate) return road;
        return fitGate(points, terrain, clear, maxBridge, firstGate, lastGate);
    }

    static Optional<Section> fitGate(List<BlockPos> points, Ground terrain, Predicate<BlockPos> clear,
                                     int maxBridge, boolean firstGate, boolean lastGate) {
        List<BlockPos> controls = CountyRoadCurves.openCorners(points);
        if (!CountyRoadCurves.reasonable(controls)) return Optional.empty();
        List<BlockPos> curve = CountyRoadCurves.round(controls, 8);
        return SectStairway.fitCountyGateRoad(curve, terrain, clear, maxBridge, firstGate, lastGate)
                .map(road -> new Section(curve.getFirst(), curve.getLast(), trace(curve), road.surface()));
    }

    static boolean bridgeFitsSeam(SectStairway.Route bridge, Section approach) {
        Map<BlockPos, Integer> pavement = new HashMap<>();
        for (SectStairway.Tread tread : approach.treads())
            pavement.put(tread.position().atY(0), tread.position().getY());
        for (SectStairway.Tread tread : bridge.surface()) {
            BlockPos pos = tread.position();
            Integer y = pavement.get(pos.atY(0));
            if (y != null && (y != pos.getY() || tread.bridge())) return false;
        }
        return true;
    }

    private static Optional<Section> shoreRoad(BlockPos from, BlockPos to, Ground terrain, Predicate<BlockPos> clear) {
        double length = CountyRoadCurves.distance(from, to);
        if (length < MIN_STUB) return Optional.empty();
        Direction side = CountyRoads.heading(from, to).getClockWise();
        Predicate<BlockPos> dry = pos -> clear.test(pos) && terrain.waterDepth(pos.getX(), pos.getZ()) == 0;
        for (int offset : new int[]{-8, 8, -16, 16}) {
            if (Math.abs(offset) > length * .4) continue;
            List<BlockPos> controls = List.of(from, between(from, to, .33).relative(side, offset),
                    between(from, to, .67).relative(side, offset), to);
            if (!surveySwitchback(controls, dry)) continue;
            Optional<Section> section = fitDirect(controls, terrain, dry, 0, Grade.SURFACE_SWITCHBACK);
            if (section.isPresent()) return section;
        }
        return Optional.empty();
    }

    private static int shoreRun(int[] kinds, int start, int end) {
        int lastWet = end;
        for (int next = end + 1; next < kinds.length && next - start <= SHORE_SPAN; next++) {
            if (kinds[next] < 0 || next - lastWet > SHORE_GAP) break;
            if (kinds[next] == 1) lastWet = next;
        }
        return lastWet;
    }

    private static @Nullable Crossing alongShore(List<BlockPos> line, int[] kinds, int first, int last, int previous,
                                                 Ground terrain, Predicate<BlockPos> clear, int maxBridge) {
        if (first < previous || last >= line.size() || last - first > SHORE_SPAN || kinds[first] != 0 || kinds[last] != 0)
            return null;
        int start = first, end = last;
        while (start > Math.max(previous, first - SHORE_GAP) && kinds[start - 1] == 0) start--;
        while (end < Math.min(line.size() - 1, last + SHORE_GAP) && kinds[end + 1] == 0) end++;
        BlockPos from = landJoint(line, start, start, end, terrain), to = landJoint(line, end, start, end, terrain);
        List<BlockPos> path = CountyRoadDetours.alongShore(from, to, line.subList(first, last + 1), terrain, clear);
        if (path.isEmpty()) return null;
        Predicate<BlockPos> dry = pos -> clear.test(pos) && terrain.waterDepth(pos.getX(), pos.getZ()) == 0;
        Optional<Section> road = fitDirect(path, terrain, dry, maxBridge, Grade.SURFACE_SWITCHBACK)
                .or(() -> fitDirect(path, terrain, dry, maxBridge, Grade.DETOUR));
        return road.isEmpty() ? null : new Crossing(start, end, List.of(road.get()));
    }

    private static @Nullable Crossing crossing(List<BlockPos> line, int[] kinds, int first, int last,
                                               int previous, Ground terrain, Predicate<BlockPos> clear, int maxBridge, long seed) {
        boolean fromLand = first >= 0 && first >= previous && kinds[first] == 0;
        boolean toLand = last < line.size() && kinds[last] == 0;
        if (!fromLand && !toLand) return null;
        List<BlockPos> wetGuide = line.subList(first + 1, last);
        BlockPos from = fromLand ? ground(line.get(first), terrain) : wetGuide.getFirst();
        BlockPos to = toLand ? ground(line.get(last), terrain) : wetGuide.getLast();
        if (fromLand && toLand && maxBridge > 0 && CountyRoadCurves.distance(from, to) <= maxBridge + 1
                && wetGuide.stream().allMatch(point -> terrain.allowsCountyBridge(point.getX(), point.getZ()))) {
            boolean shortRiver = wetGuide.size() <= Math.min(SHORT_RIVER_SPAN, maxBridge);
            int previousWest = -1, previousEast = -1;
            for (int reach : shortRiver ? new int[]{BRIDGE_APPROACH_REACH, 36, 20, 12} : new int[]{BRIDGE_APPROACH_REACH, 20}) {
                int west = first, east = last;
                while (west > Math.max(previous, first - reach) && kinds[west - 1] == 0) west--;
                while (east < Math.min(line.size() - 1, last + reach) && kinds[east + 1] == 0) east++;
                if (west == previousWest && east == previousEast) continue;
                previousWest = west;
                previousEast = east;
                List<BlockPos> approach = surveyed(line, west, east, west, east, terrain);
                List<BlockPos> crossing = Stream.of(approach.getFirst(), from.atY(0), to.atY(0), approach.getLast())
                        .filter(point -> (point == approach.getFirst() || !point.atY(0).equals(approach.getFirst().atY(0)))
                                && (point == approach.getLast() || !point.atY(0).equals(approach.getLast().atY(0)))).toList();
                Optional<Section> bridge = fit(crossing, terrain, clear, maxBridge).filter(CountyRoadFallbacks::hasBridge);
                if (shortRiver) {
                    bridge = bridge.or(() -> fitDirect(approach, terrain, clear, maxBridge, Grade.DETOUR)
                                    .filter(CountyRoadFallbacks::hasBridge))
                            .or(() -> fitDirect(List.of(approach.getFirst(), approach.getLast()), terrain, clear, maxBridge, Grade.DETOUR)
                                    .filter(CountyRoadFallbacks::hasBridge));
                }
                if (bridge.isPresent()) return new Crossing(west, east, List.of(bridge.get()));
            }
            // Keep separate approaches when a short river has no safe bridge alignment.
            if (shortRiver) return alongShore(line, kinds, first, last, previous, terrain, clear, maxBridge);
        }
        Crossing shore = alongShore(line, kinds, first, last, previous, terrain, clear, maxBridge);
        if (shore != null) return shore;
        int reach = Math.min(CountyDock.MAX_REACH, fromLand && toLand ? (wetGuide.size() - 1) / 2 : wetGuide.size());
        if (reach < 2) return null;
        Optional<Section> nearDock = fromLand ? dock(from, wetGuide.getFirst(), reach, terrain, clear, seed) : Optional.empty();
        Optional<Section> farDock = toLand ? dock(to, wetGuide.getLast(), reach, terrain, clear, seed) : Optional.empty();
        Predicate<BlockPos> dry = pos -> clear.test(pos) && terrain.waterDepth(pos.getX(), pos.getZ()) == 0;
        Optional<Landing> nearAccess = nearDock.flatMap(dock -> attachDock(line, kinds, first, -1, previous, dock, CountyRoads.heading(from, wetGuide.getFirst()), terrain, dry));
        Optional<Landing> farAccess = farDock.flatMap(dock -> attachDock(line, kinds, last, 1, previous, dock, CountyRoads.heading(to, wetGuide.getLast()), terrain, dry));
        if (nearAccess.isPresent() && farAccess.isPresent()) {
            Crossing crossing = ferryCrossing(nearAccess.get(), farAccess.get(), wetGuide, terrain);
            if (crossing != null) return crossing;
        }
        List<Landing> near = fromLand ? landings(line, kinds, first, -1, previous, wetGuide.getFirst(), nearAccess, reach, terrain, clear, dry, seed)
                : List.of();
        List<Landing> far = toLand ? landings(line, kinds, last, 1, previous, wetGuide.getLast(), farAccess, reach, terrain, clear, dry, seed)
                : List.of();
        for (Landing a : near) {
            for (Landing b : far) {
                Crossing crossing = ferryCrossing(a, b, wetGuide, terrain);
                if (crossing != null) return crossing;
            }
        }
        if (near.isEmpty() && far.isEmpty()) return null;
        // An accessible dock still serves its coast when the far shore cannot be reached.
        ArrayList<Section> sections = new ArrayList<>();
        int start = first + 1, end = last;
        if (!near.isEmpty()) {
            Landing landing = near.getFirst();
            landing.approach().ifPresent(sections::add);
            sections.add(landing.dock());
            start = landing.anchor();
        }
        if (!far.isEmpty()) {
            Landing landing = far.getFirst();
            sections.add(reverse(landing.dock()));
            landing.approach().map(CountyRoadFallbacks::reverse).ifPresent(sections::add);
            end = landing.anchor();
        }
        return new Crossing(start, end, sections);
    }

    private static boolean hasBridge(Section section) {
        return section.treads().stream().anyMatch(SectStairway.Tread::bridge);
    }

    private static @Nullable Crossing ferryCrossing(Landing a, Landing b, List<BlockPos> wetGuide, Ground terrain) {
        List<AtlasRoadSegment> ferry = ferry(a.dock(), b.dock(), wetGuide, terrain);
        if (ferry.isEmpty()) return null;
        ArrayList<Section> sections = new ArrayList<>();
        a.approach().ifPresent(sections::add);
        sections.add(a.dock());
        sections.add(new Section(a.dock().to(), b.dock().to(), ferry, List.of()));
        sections.add(reverse(b.dock()));
        b.approach().map(CountyRoadFallbacks::reverse).ifPresent(sections::add);
        return new Crossing(a.anchor(), b.anchor(), sections);
    }

    private static List<Landing> landings(List<BlockPos> line, int[] kinds, int bankIndex, int step, int minimum, BlockPos water,
                                          Optional<Landing> access, int reach, Ground terrain,
                                          Predicate<BlockPos> clear, Predicate<BlockPos> dry, long seed) {
        ArrayList<Landing> landings = new ArrayList<>();
        BlockPos bank = ground(line.get(bankIndex), terrain);
        Direction inward = CountyRoads.heading(bank, water);
        Direction shore = inward.getClockWise();
        access.ifPresent(landings::add);
        for (int offset : new int[]{-6, 6, -12, 12, -24, 24, -40, 40}) {
            if (landings.size() >= 5) break;
            BlockPos row = bank.relative(shore, offset);
            for (int shift : new int[]{0, -3, 3, -6, 6}) {
                BlockPos point = row.relative(inward, shift);
                if (!dry.test(point)) continue;
                BlockPos landing = ground(point, terrain);
                Optional<Section> dock = dock(landing, water, reach, terrain, clear, seed);
                if (dock.isEmpty()) continue;
                Optional<Landing> attached = attachDock(line, kinds, bankIndex, step, minimum, dock.get(), inward, terrain, dry);
                if (attached.isPresent()) {
                    landings.add(attached.get());
                    break;
                }
            }
        }
        return landings;
    }

    private static Optional<Landing> attachDock(List<BlockPos> line, int[] kinds, int bank, int step, int minimum,
                                                Section dock, Direction inward, Ground terrain, Predicate<BlockPos> dry) {
        int inland = bank;
        while (Math.abs(inland - bank) < SHORE_APPROACH_REACH && inland + step >= minimum && inland + step < line.size()
                && kinds[inland + step] == 0) inland += step;
        int available = Math.abs(inland - bank);
        int previous = -1;
        for (int reach : new int[]{Math.min(24, available), Math.min(10, available), available, 0}) {
            if (reach == previous) continue;
            previous = reach;
            int index = bank + reach * step;
            BlockPos from = index == 0 || index == line.size() - 1 ? line.get(index) : ground(line.get(index), terrain);
            BlockPos landing = dock.from();
            if (from.equals(landing)) return Optional.of(new Landing(index, dock, Optional.empty()));
            BlockPos approach = landing.relative(inward.getOpposite(), 5);
            for (List<BlockPos> path : List.of(List.of(from, landing), List.of(from, approach, landing))) {
                Optional<Section> route = fitDirect(path, terrain, dry, 0, Grade.SURFACE_SWITCHBACK)
                        .or(() -> fitDirect(path, terrain, dry, 0, Grade.DOCK_APPROACH));
                if (route.isPresent()) return Optional.of(new Landing(index, dock, route));
            }
        }
        return Optional.empty();
    }

    private static List<AtlasRoadSegment> ferry(Section near, Section far, List<BlockPos> wetGuide, Ground terrain) {
        BlockPos from = near.to(), to = far.to();
        if (CountyRoadCurves.distance(from, to) < 2) return List.of();
        if (overWater(from, to, terrain)) return List.of(ferrySegment(from, to));
        ArrayList<AtlasRoadSegment> route = new ArrayList<>();
        BlockPos previous = from;
        // Keep the channel's turns when a straight ferry would cut over a headland.
        int first = (int) CountyRoadCurves.distance(near.from(), from) + 1;
        int limit = wetGuide.size() - (int) CountyRoadCurves.distance(far.from(), to) - 1;
        for (int i = first; i < limit; i++) {
            BlockPos point = wetGuide.get(i);
            if (point.getY() == 0 && (i - first) % 24 != 0) continue;
            if (point.atY(0).equals(previous.atY(0))) continue;
            if (!overWater(previous, point, terrain)) return List.of();
            route.add(ferrySegment(previous, point));
            previous = point;
        }
        if (!overWater(previous, to, terrain)) return List.of();
        if (!previous.atY(0).equals(to.atY(0))) route.add(ferrySegment(previous, to));
        return route;
    }

    private static boolean overWater(BlockPos from, BlockPos to, Ground terrain) {
        int checks = Math.max(1, (int) Math.ceil(CountyRoadCurves.distance(from, to) / FERRY_PROBE_STEP));
        for (int i = 1; i < checks; i++) {
            BlockPos point = between(from, to, i / (double) checks);
            if (terrain.waterDepth(point.getX(), point.getZ()) == 0) return false;
        }
        return true;
    }

    private static AtlasRoadSegment ferrySegment(BlockPos from, BlockPos to) {
        return new AtlasRoadSegment(from.getX(), from.getZ(), to.getX(), to.getZ(), true);
    }

    static Section reverse(Section section) {
        return new Section(section.to(), section.from(), section.trace().reversed().stream()
                .map(leg -> new AtlasRoadSegment(leg.toX(), leg.toZ(), leg.fromX(), leg.fromZ(), leg.ferry())).toList(),
                section.treads(), section.boats(), section.villageStreet().reversed());
    }

    private static Optional<Section> dock(BlockPos bank, BlockPos across, int reach, Ground terrain, Predicate<BlockPos> clear, long seed) {
        Direction preferred = CountyRoads.heading(bank, across);
        for (Direction direction : List.of(preferred, preferred.getClockWise(), preferred.getCounterClockWise(), preferred.getOpposite())) {
            Optional<CountyDock.Layout> layout = CountyDock.fit(bank, direction, reach, terrain, clear, seed);
            if (layout.isPresent()) return layout.map(pier -> new Section(pier.landing(), pier.end(),
                    List.of(AtlasRoadSegment.between(pier.landing(), pier.end())), pier.treads(), pier.boats()));
        }
        return Optional.empty();
    }

    static Optional<Section> fit(List<BlockPos> points, Ground terrain, Predicate<BlockPos> clear, int maxBridge) {
        return fit(points, terrain, terrain, clear, maxBridge, false);
    }

    private static Optional<Section> fit(List<BlockPos> points, Ground terrain, Ground guide, Predicate<BlockPos> clear, int maxBridge,
                                         boolean land) {
        Optional<Section> direct = fitDirect(points, terrain, clear, maxBridge, Grade.SURFACE);
        if (direct.filter(CountyRoadFallbacks::hasBridge).isPresent()) return direct;
        CountyRoadContours.Survey survey = CountyRoadContours.follow(points, guide, clear, direct.isEmpty());
        boolean adjusted = survey.controls() != points;
        if (adjusted) {
            Optional<Section> hillside = fitDirect(survey.controls(), terrain, clear, maxBridge, Grade.SURFACE_SWITCHBACK);
            if (hillside.isPresent()) return hillside;
        }
        if (land && (survey.needsDetour() || direct.isEmpty())) {
            Optional<Section> hillside = switchback(points.getFirst(), points.getLast(), terrain, clear, true);
            if (hillside.isPresent()) return hillside;
        }
        if (direct.isPresent()) return direct;
        Optional<Section> hillside = adjusted ? fitDirect(survey.controls(), terrain, clear, maxBridge, Grade.MOUNTAIN) : Optional.empty();
        if (excavation(hillside, terrain) == 0) return hillside;
        Optional<Section> fallback = fitDirect(points, terrain, clear, maxBridge, Grade.DETOUR);
        if (excavation(fallback, terrain) < excavation(hillside, terrain)) hillside = fallback;
        if (land && (survey.needsDetour() || hillside.isEmpty())) {
            Optional<Section> folded = switchback(points.getFirst(), points.getLast(), terrain, clear);
            if (excavation(folded, terrain) < excavation(hillside, terrain)) hillside = folded;
        }
        if (land && excavation(hillside, terrain) > 0) {
            Optional<Section> steps = fitDirect(points, terrain, clear, 0, Grade.ROUGH);
            if (excavation(steps, terrain) < excavation(hillside, terrain)) return steps;
        }
        return hillside;
    }

    private static long excavation(Optional<Section> section, Ground terrain) {
        return section.map(road -> CountyRoadContours.excavation(road.treads(), terrain)).orElse(Long.MAX_VALUE);
    }

    private static Optional<Section> fitDirect(List<BlockPos> points, Ground terrain, Predicate<BlockPos> clear, int maxBridge,
                                               Grade grade) {
        if (points.size() < 2 || points.getFirst().atY(0).equals(points.getLast().atY(0))) return Optional.empty();
        List<BlockPos> controls = CountyRoadCurves.openCorners(points);
        if (controls.isEmpty()) return Optional.empty();
        List<BlockPos> first = CountyRoadCurves.round(controls);
        Optional<Section> fit = fitCurve(first, terrain, clear, maxBridge, grade);
        if (fit.isPresent()) return fit;
        List<BlockPos> tight = CountyRoadCurves.round(controls, 4);
        return tight.equals(first) ? Optional.empty() : fitCurve(tight, terrain, clear, maxBridge, grade);
    }

    private static Optional<Section> fitCurve(List<BlockPos> curve, Ground terrain, Predicate<BlockPos> clear, int maxBridge, Grade grade) {
        Optional<SectStairway.Route> fitted = switch (grade) {
            case SURFACE -> SectStairway.fitCountySurfaceRoad(curve, terrain, clear, maxBridge, false);
            case SURFACE_SWITCHBACK -> SectStairway.fitCountySurfaceRoad(curve, terrain, clear, maxBridge, true);
            case DETOUR -> SectStairway.fitCountyDetour(curve, terrain, clear, maxBridge);
            case MOUNTAIN -> SectStairway.fitCountyMountainRoad(curve, terrain, clear, maxBridge);
            case ROUGH -> SectStairway.fitCountyRoughRoad(curve, terrain, clear, false);
            case DOCK_APPROACH -> SectStairway.fitCountyRoughRoad(curve, terrain, clear, true);
        };
        return fitted.map(road -> new Section(curve.getFirst(), curve.getLast(), trace(curve), road.surface()));
    }

    public static Optional<Section> switchback(BlockPos from, BlockPos to, Ground terrain, Predicate<BlockPos> clear) {
        return switchback(from, to, terrain, clear, false);
    }

    private static Optional<Section> switchback(BlockPos from, BlockPos to, Ground terrain, Predicate<BlockPos> clear, boolean surface) {
        Predicate<BlockPos> dry = point -> clear.test(point) && terrain.waterDepth(point.getX(), point.getZ()) == 0;
        return switchback(from, to, dry, points -> fitSwitchback(points, terrain, dry, surface));
    }

    public static Optional<SectStairway.Route> mountainSectSwitchback(BlockPos from, BlockPos to, Ground terrain,
                                                                      Predicate<BlockPos> clear) {
        Predicate<BlockPos> dry = point -> clear.test(point) && terrain.waterDepth(point.getX(), point.getZ()) == 0;
        return switchback(from, to, dry, points -> {
            List<BlockPos> controls = CountyRoadCurves.openCorners(points);
            return controls.isEmpty() ? Optional.empty() : SectStairway.fitMountainSectSwitchback(CountyRoadCurves.round(controls), terrain, dry);
        });
    }

    private static <T> Optional<T> switchback(BlockPos from, BlockPos to, Predicate<BlockPos> dry,
                                              Function<List<BlockPos>, Optional<T>> fit) {
        if (CountyRoadCurves.distance(from, to) < 12) return Optional.empty();
        Direction forward = CountyRoads.heading(from, to), side = forward.getClockWise();
        int axial = (to.getX() - from.getX()) * forward.getStepX() + (to.getZ() - from.getZ()) * forward.getStepZ();
        for (int width : new int[]{16, -16, 28, -28}) {
            if (axial >= 32) {
                BlockPos lower = from.relative(forward, axial / 4);
                BlockPos upper = to.relative(forward.getOpposite(), axial / 4);
                int lateral = (upper.getX() - lower.getX()) * side.getStepX() + (upper.getZ() - lower.getZ()) * side.getStepZ();
                BlockPos middle = from.relative(forward, axial / 2);
                List<BlockPos> traverses = List.of(from, lower, lower.relative(side, width), middle.relative(side, width), middle.relative(side, lateral - width), upper.relative(side, -width), upper, to);
                if (Math.abs(lateral - 2 * width) >= 8 && surveySwitchback(traverses, dry)) {
                    Optional<T> fitted = fit.apply(traverses);
                    if (fitted.isPresent()) return fitted;
                }
            }
            for (int folds : new int[]{2, 4}) {
                ArrayList<BlockPos> points = new ArrayList<>();
                points.add(from);
                for (int i = 1; i <= folds; i++) {
                    double t = i / (double) (folds + 1);
                    BlockPos middle = between(from, to, t);
                    points.add(middle.relative(side, i % 2 == 1 ? width : -width));
                }
                points.add(to);
                if (!surveySwitchback(points, dry)) continue;
                Optional<T> switchback = fit.apply(points);
                if (switchback.isPresent()) return switchback;
            }
        }
        return Optional.empty();
    }

    private static Optional<Section> fitSwitchback(List<BlockPos> points, Ground terrain, Predicate<BlockPos> dry, boolean surface) {
        List<BlockPos> controls = CountyRoadCurves.openCorners(points);
        if (controls.isEmpty()) return Optional.empty();
        List<BlockPos> curve = CountyRoadCurves.round(controls);
        Optional<SectStairway.Route> fitted = surface ? SectStairway.fitCountySurfaceRoad(curve, terrain, dry, 0, true)
                : SectStairway.fitCountySwitchback(curve, terrain, dry);
        return fitted.map(road ->
                new Section(points.getFirst(), points.getLast(), trace(curve), road.surface()));
    }

    private static boolean surveySwitchback(List<BlockPos> points, Predicate<BlockPos> dry) {
        for (int i = 1; i < points.size(); i++) {
            BlockPos from = points.get(i - 1);
            BlockPos to = points.get(i);
            int intervals = (int) Math.ceil(CountyRoadCurves.distance(from, to) / 8);
            for (int step = 1; step < intervals; step++)
                if (!dry.test(between(from, to, step / (double) intervals))) return false;
        }
        return true;
    }

    static List<Section> anchored(List<Section> sections, BlockPos from, BlockPos to) {
        HashSet<BlockPos> docks = new HashSet<>();
        for (Section section : sections) {
            if (!isDock(section)) continue;
            BlockPos water = section.treads().stream().anyMatch(tread -> tread.position().equals(section.to())) ? section.to() : section.from();
            docks.add(water);
        }
        List<Section> allowed = sections.stream().filter(section -> section.trace().stream().noneMatch(AtlasRoadSegment::ferry) || docks.contains(section.from()) && docks.contains(section.to())).toList();
        Set<BlockPos> connected = reachable(allowed, List.of(from, to));
        return allowed.stream().filter(section -> connected.contains(section.from())).toList();
    }

    private static boolean isDock(Section section) {
        return !section.treads().isEmpty() && section.treads().getFirst().dock();
    }

    static boolean connects(List<Section> sections, BlockPos from, BlockPos to) {
        return reachable(sections, List.of(from)).contains(to);
    }

    private static Set<BlockPos> reachable(List<Section> sections, List<BlockPos> starts) {
        HashMap<BlockPos, List<BlockPos>> links = new HashMap<>();
        for (Section section : sections) {
            links.computeIfAbsent(section.from(), _ -> new ArrayList<>()).add(section.to());
            links.computeIfAbsent(section.to(), _ -> new ArrayList<>()).add(section.from());
        }
        HashSet<BlockPos> connected = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>(starts);
        while (!queue.isEmpty()) {
            BlockPos point = queue.remove();
            if (connected.add(point)) queue.addAll(links.getOrDefault(point, List.of()));
        }
        return connected;
    }

    static List<AtlasRoadSegment> trace(List<BlockPos> points) {
        List<AtlasRoadSegment> segments = new ArrayList<>();
        BlockPos from = points.getFirst();
        for (int i = 1; i < points.size(); i++) {
            BlockPos next = points.get(i);
            if (!from.atY(0).equals(next.atY(0))) segments.add(AtlasRoadSegment.between(from, next));
            from = next;
        }
        return segments;
    }

    private static List<BlockPos> surveyed(List<BlockPos> line, int first, int last, int landStart, int landEnd, Ground terrain) {
        ArrayList<BlockPos> points = new ArrayList<>();
        points.add(landJoint(line, first, landStart, landEnd, terrain));
        for (int i = first + 1; i < last; i++)
            if (line.get(i).getY() != 0) points.add(line.get(i).atY(0));
        points.add(landJoint(line, last, landStart, landEnd, terrain));
        return points;
    }

    private static BlockPos landJoint(List<BlockPos> line, int index, int landStart, int landEnd, Ground terrain) {
        BlockPos point = line.get(index);
        if (index == 0 || index == line.size() - 1) return point;
        if (index == landStart || index == landEnd) return ground(point, terrain);
        return CountyRoadSections.jointHeight(point, CountyRoadSections.jointHeading(line, index), terrain);
    }

    static List<BlockPos> sample(List<BlockPos> controls) {
        List<BlockPos> result = new ArrayList<>();
        for (int i = 1; i < controls.size(); i++) {
            BlockPos from = controls.get(i - 1), to = controls.get(i);
            int rows = Math.max(Math.abs(from.getX() - to.getX()), Math.abs(from.getZ() - to.getZ()));
            if (rows == 0) continue;
            result.add(i == 1 ? from : from.atY(1));
            for (int row = 1; row < rows; row++) result.add(between(from, to, row / (double) rows));
        }
        result.add(controls.getLast());
        return result;
    }

    private static BlockPos between(BlockPos from, BlockPos to, double t) {
        return new BlockPos(from.getX() + (int) Math.round((to.getX() - from.getX()) * t), 0, from.getZ() + (int) Math.round((to.getZ() - from.getZ()) * t));
    }

    private static BlockPos ground(BlockPos point, Ground terrain) {
        return point.atY(terrain.at(point.getX(), point.getZ()));
    }
}
