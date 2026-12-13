package com.iafenvoy.mxt.sect.gametest.road;

import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadSegment;
import com.iafenvoy.mxt.sect.world.dimension.PlanningWorkers;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoadCrossings;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoadNetwork;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoadNetwork.ForkSettings;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoads;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

public final class CountyNetworkGameTests {
    private static final double FRESHWATER = 6;

    public static void network(GameTestHelper helper) {
        SequencedMap<Long, BlockPos> triangle = new LinkedHashMap<>();
        triangle.put(1L, BlockPos.ZERO);
        triangle.put(2L, new BlockPos(2400, 0, -900));
        triangle.put(3L, new BlockPos(2400, 0, 900));
        ForkSettings forks = new ForkSettings(144, 896, 25, 24);
        Map<CountyRoads.Edge, CountyRoads.Link> plain = CountyRoadNetwork.plan(triangle, 3000, 4, forks, List.of(), p -> 1);
        helper.assertTrue(plain.equals(CountyRoadNetwork.plan(triangle.reversed(), 3000, 4, forks, List.of(), p -> 1)),
                "Reversing the survey changed the plan");
        List<CountyRoads.Edge> forkEdges = plain.keySet().stream().filter(e -> CountyRoads.isFork(e.first()) || CountyRoads.isFork(e.second())).toList();
        helper.assertTrue(forkEdges.size() == 3 && plain.size() >= 5,
                "The cheaper Y must share one stem and keep alternate roads to all three counties");
        CountyRoads.Link stem = plain.get(forkEdges.stream().filter(e -> e.first() == 1 || e.second() == 1).findFirst().orElseThrow());
        ForkSettings expensive = new ForkSettings(144, 384, 25, 4096);
        helper.assertTrue(CountyRoadNetwork.plan(triangle, 3000, 4, expensive, List.of(), p -> 1).size() == 3,
                "A prohibitive junction cost must select the direct triangle");

        Map<Long, BlockPos> line = Map.of(1L, new BlockPos(-480, 0, 0), 2L, new BlockPos(480, 0, 0));
        ToDoubleFunction<BlockPos> bay = p -> Math.abs(p.getX()) < 42 && Math.abs(p.getZ()) < 155 ? FRESHWATER : 1;
        Map<CountyRoads.Edge, CountyRoads.Link> around = CountyRoadNetwork.planTerrain(line, 1200, 4, forks, List.of(), p ->
                bay.applyAsDouble(p) == FRESHWATER ? new CountyRoadNetwork.Surface(FRESHWATER, 64, false, true)
                        : new CountyRoadNetwork.Surface(1, 65));
        helper.assertTrue(around.size() == 1 && around.values().stream().allMatch(link -> dry(link, bay)),
                "A dry route around the river head must beat the straight crossing");
        Map<CountyRoads.Edge, CountyRoads.Link> ocean = CountyRoadNetwork.planTerrain(line, 1200, 4, forks, List.of(), p -> bay.applyAsDouble(p) == FRESHWATER
                ? new CountyRoadNetwork.Surface(2, -40, true) : new CountyRoadNetwork.Surface(1, 65));
        helper.assertTrue(ocean.size() == 1 && ocean.values().iterator().next().segments().size() == 1,
                "A sea bay at 2x plains cost must keep the direct route despite its steep seabed");
        checkFerryCrossings(helper);
        checkSnapping(helper);
        ToDoubleFunction<BlockPos> mountains = p -> Math.abs(p.getX()) < 310 && Math.abs(p.getZ()) < 90 ? 1.5 : 1;
        Map<CountyRoads.Edge, CountyRoads.Link> foothills = CountyRoadNetwork.plan(line, 1200, 4, forks, List.of(), mountains);
        helper.assertTrue(foothills.values().iterator().next().segments().stream().anyMatch(leg -> Math.abs(leg.toZ()) >= 90),
                "A moderate dry detour must beat the long 1.5x mountain traverse");
        ToDoubleFunction<BlockPos> river = p -> Math.abs(p.getX()) < 42 ? FRESHWATER : 1;
        Map<CountyRoads.Edge, CountyRoads.Link> across = CountyRoadNetwork.planTerrain(line, 1200, 4, forks, List.of(), p ->
                river.applyAsDouble(p) == FRESHWATER ? new CountyRoadNetwork.Surface(FRESHWATER, 64, false, true)
                        : new CountyRoadNetwork.Surface(1, 65));
        helper.assertTrue(across.size() == 1 && !dry(across.values().iterator().next(), river),
                "Keep an unavoidable river crossing available to local bridge fitting");
        helper.assertTrue(CountyRoadNetwork.plan(line, 1200, 4, forks, List.of(),
                p -> Math.abs(p.getX()) < 42 ? Double.POSITIVE_INFINITY : 1).isEmpty(), "An impassable reservation must disconnect the endpoints");
        ToDoubleFunction<BlockPos> elevation = p -> 106 + Math.max(0, 76 - Math.abs(p.getZ()) * .48 - Math.abs(p.getX()) * .20);
        Map<CountyRoads.Edge, CountyRoads.Link> ridge = CountyRoadNetwork.planTerrain(line, 1200, 4, forks, List.of(),
                p -> new CountyRoadNetwork.Surface(1.5, elevation.applyAsDouble(p)));
        double peak = 0;
        for (AtlasRoadSegment leg : ridge.values().iterator().next().segments()) {
            int dx = leg.toX() - leg.fromX(), dz = leg.toZ() - leg.fromZ();
            int samples = Math.max(1, Math.max(Math.abs(dx), Math.abs(dz)));
            for (int i = 0; i <= samples; i++) {
                double t = i / (double) samples;
                BlockPos at = new BlockPos(leg.fromX() + (int) Math.round(dx * t), 0, leg.fromZ() + (int) Math.round(dz * t));
                peak = Math.max(peak, elevation.applyAsDouble(at));
            }
        }
        helper.assertTrue(peak < 145, "Within a single mountain biome the road must skirt the 182-block summit, peak=" + peak);
        ToDoubleFunction<BlockPos> ravine = p -> 80 + Math.min(65, Math.min(
                Math.max(0, (375 - Math.abs(p.getX())) * 1.6), Math.max(0, (Math.abs(p.getZ() - 48) - 8) * 3)));
        CountyRoads.Link throughPass = CountyRoadNetwork.planTerrain(line, 1200, 4, forks, List.of(),
                p -> new CountyRoadNetwork.Surface(1.5, ravine.applyAsDouble(p))).values().iterator().next();
        helper.assertTrue(throughPass.segments().stream().anyMatch(leg -> leg.toZ() == 48)
                        && throughPass.segments().stream().allMatch(leg -> Math.abs(leg.toZ()) <= 48),
                "A narrow valley between coarse grid lines must beat climbing the ridge: " + throughPass.segments());
        checkDepartureFork(helper);
        checkNarrowTriangles(helper);
        helper.succeed();
    }

    public static void parallelNetwork(GameTestHelper helper) {
        SequencedMap<Long, BlockPos> towns = new LinkedHashMap<>();
        for (int z = 0; z < 3; z++)
            for (int x = 0; x < 4; x++)
                towns.put(1L + x + z * 4, new BlockPos(-1400 + x * 770 + z * 37, 0, -900 + z * 641 + x * 83));
        Function<BlockPos, CountyRoadNetwork.Surface> terrain = p -> {
            double x = p.getX(), z = p.getZ();
            if (Math.abs(x - .27 * z) < 34) return new CountyRoadNetwork.Surface(FRESHWATER, 59, false, true);
            double relief = 12 * Math.sin(z / 110) + 24 * Math.cos(x / 220);
            return new CountyRoadNetwork.Surface(Math.abs(z) < 400 ? 1.5 : 1, 92 + relief);
        };
        Map<CountyRoads.Edge, CountyRoads.Link> expected = CountyRoadNetwork.planTerrain(towns, 1600, 4, ForkSettings.DEFAULT, List.of(), terrain);
        AtomicInteger samplers = new AtomicInteger();
        Map<CountyRoads.Edge, CountyRoads.Link> actual = CountyRoadNetwork.survey(towns.reversed(), 1600, 4, ForkSettings.DEFAULT, List.of(), () -> {
            samplers.incrementAndGet();
            Map<BlockPos, CountyRoadNetwork.Surface> local = new HashMap<>();
            return p -> local.computeIfAbsent(p, terrain);
        });
        helper.assertTrue(expected.size() >= towns.size() - 1, "The fixture should exercise a connected network");
        helper.assertTrue(expected.equals(actual), "Parallel survey changed the routes, endpoints or segments");
        helper.assertTrue(samplers.get() == PlanningWorkers.parallelism(), "The survey did not isolate samplers by lane");
        helper.succeed();
    }

    private static void checkNarrowTriangles(GameTestHelper helper) {
        BlockPos a = BlockPos.ZERO, c = new BlockPos(960, 0, 0);
        CountyRoads.Edge direct = CountyRoads.Edge.between(1, 3);
        for (BlockPos b : List.of(new BlockPos(480, 0, 255), new BlockPos(480, 0, -256),
                new BlockPos(480, 0, 256), new BlockPos(480, 0, 257), new BlockPos(1100, 0, 12))) {
            Map<BlockPos, Long> ids = Map.of(a, 1L, b, 2L, c, 3L);
            Map<CountyRoads.Edge, CountyRoads.Link> roads = CountyRoadCrossings.split(List.of(List.of(a, c), List.of(a, b), List.of(b, c)),
                    ids, Map.of(), (p, q) -> Math.sqrt(p.distSqr(q)));
            boolean bypass = b.getX() < c.getX() && Math.abs(b.getZ()) <= 256;
            helper.assertTrue(roads.containsKey(direct) != bypass, "Wrong direct road for intermediate node " + b);
            if (bypass) helper.assertTrue(roads.size() == 2, "Both roads through the middle node must survive");
        }
        BlockPos near = new BlockPos(480, 0, 40);
        Map<CountyRoads.Edge, CountyRoads.Link> missing = CountyRoadCrossings.split(List.of(List.of(a, c), List.of(a, near)),
                Map.of(a, 1L, near, 2L, c, 3L), Map.of(), (p, q) -> Math.sqrt(p.distSqr(q)));
        helper.assertTrue(missing.containsKey(direct), "A missing second leg must keep the direct road");
        Map<CountyRoads.Edge, CountyRoads.Link> away = CountyRoadCrossings.split(List.of(List.of(a, new BlockPos(480, 0, -440), c),
                        List.of(a, near), List.of(near, c)), Map.of(a, 1L, near, 2L, c, 3L), Map.of(),
                (p, q) -> Math.sqrt(p.distSqr(q)));
        helper.assertTrue(away.size() == 3 && away.containsKey(direct),
                "A road that bends away from B must survive even when its endpoint chord passes close to B");
        BlockPos far = new BlockPos(480, 0, 510);
        for (int gap : List.of(255, 256, 257)) {
            BlockPos bend = far.north(gap);
            Map<CountyRoads.Edge, CountyRoads.Link> viaBend = CountyRoadCrossings.split(List.of(List.of(c, bend, a), List.of(a, far), List.of(far, c)),
                    Map.of(a, 1L, far, 2L, c, 3L), Map.of(), (p, q) -> Math.sqrt(p.distSqr(q)));
            helper.assertTrue(viaBend.containsKey(direct) == (gap == 257),
                    "Use the distance to the actual bend when the endpoint chord is 510 blocks away, gap=" + gap);
        }
        Map<Long, BlockPos> counties = Map.of(1L, a, 2L, near, 3L, c);
        Map<CountyRoads.Edge, CountyRoads.Link> roadPlan = CountyRoadNetwork.plan(counties, 1200, 4, ForkSettings.DEFAULT, List.of(), p -> 1);
        helper.assertTrue(!roadPlan.containsKey(direct),
                "A bypass inside the 256-block corridor must stay removed after bridge repair");
    }

    private static void checkFerryCrossings(GameTestHelper helper) {
        BlockPos a = new BlockPos(-300, 0, 0), b = a.east(600), c = a.south(280), d = b.north(280);
        for (List<List<BlockPos>> paths : List.of(List.of(List.of(a, b), List.of(c, d)),
                List.of(List.of(a, BlockPos.ZERO, b), List.of(c, BlockPos.ZERO, d)))) {
            Map<CountyRoads.Edge, CountyRoads.Link> sailing = CountyRoadCrossings.split(paths, Map.of(a, 1L, b, 2L, c, 3L, d, 4L), Map.of(),
                    (p, q) -> Math.sqrt(p.distSqr(q)), p -> Math.abs(p.getX()) > 120);
            helper.assertTrue(sailing.keySet().equals(Set.of(CountyRoads.Edge.between(1, 2), CountyRoads.Edge.between(3, 4))),
                    "Intersecting ferry lanes must keep their original pairs of banks");
        }
    }

    private static void checkSnapping(GameTestHelper helper) {
        BlockPos gate = BlockPos.ZERO, west = gate.west(410), east = gate.east(410), south = gate.south(410);
        for (int gap : List.of(31, 32, 33)) {
            BlockPos end = gate.east(gap);
            long junction = 1L << 30;
            Map<CountyRoads.Edge, CountyRoads.Link> roads = CountyRoadCrossings.split(List.of(List.of(west, gate), List.of(end, south), List.of(end, east)),
                    Map.of(west, 1L, gate, 2L, south, 3L, east, 4L, end, junction), Map.of(), (p, q) -> Math.sqrt(p.distSqr(q)));
            long expected = gap <= 32 ? 2 : junction;
            helper.assertTrue(roads.containsKey(CountyRoads.Edge.between(expected, 3)) && roads.containsKey(CountyRoads.Edge.between(expected, 4))
                            && roads.containsKey(CountyRoads.Edge.between(1, 2)),
                    "Snap both arms to the fixed entrance through the inclusive radius, gap=" + gap);
        }
    }

    private static void checkDepartureFork(GameTestHelper helper) {
        // Two actual polylines from the reported county. One arrives at the crossing from a bend.
        BlockPos town = new BlockPos(-7696, 0, 7872);
        BlockPos b = new BlockPos(-7344, 0, 9040);
        BlockPos c = new BlockPos(-6816, 0, 9243);
        BlockPos bend = new BlockPos(-7680, 0, 8256);
        List<@NotNull @Unmodifiable List<BlockPos>> guides = List.of(List.of(town, b), List.of(c, bend, new BlockPos(-7680, 0, 7968), town));
        Map<BlockPos, Long> ids = Map.of(town, 1L, b, 2L, c, 3L);
        Map<CountyRoads.Edge, CountyRoads.Link> roads = CountyRoadCrossings.split(guides, ids, Map.of(), (p, q) -> Math.sqrt(p.distSqr(q)));
        helper.assertTrue(roads.size() == 3 && roads.keySet().stream().filter(e -> e.first() == 1 || e.second() == 1).count() == 1
                        && roads.keySet().stream().allMatch(e -> CountyRoads.isFork(e.first()) || CountyRoads.isFork(e.second())),
                "The two departures must reach one three-arm fork through a single trunk");
        BlockPos distinct = new BlockPos(-7680, 0, 8100);
        Map<CountyRoads.Edge, CountyRoads.Link> separate = CountyRoadCrossings.split(List.of(guides.getFirst(), List.of(distinct, bend, c)),
                Map.of(town, 1L, b, 2L, c, 3L, distinct, 4L), Map.of(), (p, q) -> Math.sqrt(p.distSqr(q)));
        helper.assertTrue(separate.size() == 4 && separate.keySet().stream().noneMatch(e ->
                CountyRoads.isFork(e.first()) || CountyRoads.isFork(e.second())), "Independent roads need all four approaches");
    }

    private static boolean dry(CountyRoads.Link link, ToDoubleFunction<BlockPos> terrain) {
        for (AtlasRoadSegment leg : link.segments()) {
            int dx = leg.toX() - leg.fromX(), dz = leg.toZ() - leg.fromZ();
            int steps = Math.max(1, Math.max(Math.abs(dx), Math.abs(dz)));
            for (int i = 0; i <= steps; i++) {
                double t = i / (double) steps;
                BlockPos p = new BlockPos(leg.fromX() + (int) Math.round(t * dx), 0, leg.fromZ() + (int) Math.round(t * dz));
                if (terrain.applyAsDouble(p) >= FRESHWATER) return false;
            }
        }
        return true;
    }
}
