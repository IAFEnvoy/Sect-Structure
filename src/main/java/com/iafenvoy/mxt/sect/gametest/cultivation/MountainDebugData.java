package com.iafenvoy.mxt.sect.gametest.cultivation;

import com.google.gson.Gson;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.GZIPOutputStream;

/**
 * World coordinates for replaying the debug views. Export only after the timed work has finished.
 */
final class MountainDebugData {
    private MountainDebugData() {
    }

    private static int[] pos(BlockPos p) {
        return new int[]{p.getX(), p.getY(), p.getZ()};
    }

    private static int[] box(BoundingBox b) {
        return new int[]{b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()};
    }

    private static int[] chunk(ChunkPos p) {
        return new int[]{p.x(), p.z()};
    }

    private static void write(Path dir, String name, long seed, Object data) {
        try {
            Files.createDirectories(dir);
            try (BufferedWriter out = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(
                    Files.newOutputStream(dir.resolve(name + ".json.gz"))), StandardCharsets.UTF_8))) {
                new Gson().toJson(Map.of("version", 1, "seed", Long.toString(seed), "blocksPerPixel", 2, "data", data), out);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void terrain(Path dir, String name, long seed, TerrainView view) {
        int w = view.sizeX(), h = view.sizeZ();
        int[][] height = new int[h][w], water = new int[h][w];
        ArrayList<int[]> clearable = new ArrayList<>();
        for (int z = 0; z < h; z++)
            for (int x = 0; x < w; x++) {
                height[z][x] = view.height(x, z);
                water[z][x] = view.water(x, z);
                if (view.clearable(x, z)) clearable.add(new int[]{view.x(x), view.z(z), view.clearance(x, z)});
            }
        write(dir, name, seed, Map.of("origin", new int[]{view.originX(), view.originZ()}, "cell", TerrainView.CELL,
                "height", height, "water", water, "clearable", clearable));
    }

    static void surfaceRoad(Path dir, String name, long seed, Map<BlockPos, Integer> terrain, List<BlockPos> guide, Set<BlockPos> paved) {
        List<int[]> surface = terrain.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(entry -> pos(entry.getKey().atY(entry.getValue()))).toList();
        write(dir, name, seed, Map.of("surface", surface, "guide", guide.stream().map(MountainDebugData::pos).toList(),
                "paved", paved.stream().sorted().map(MountainDebugData::pos).toList()));
    }

    private static Object node(MountainTopology.Node n) {
        return Map.of("id", n.id(), "type", n.type(), "pos", pos(n.pos()), "radius", n.radius());
    }

    private static Object edge(MountainTopology.Edge e) {
        return Map.of("from", e.a().id(), "to", e.b().id(), "grade", e.grade(), "cost", e.guide().cost(),
                "guide", e.guide().points().stream().map(MountainDebugData::pos).toList());
    }

    private static Object route(MountainRoutes.Route r) {
        return Map.of("from", r.edge().a().id(), "to", r.edge().b().id(), "grade", r.edge().grade(),
                "width", r.edge().grade().width, "cost", r.cost(), "path", r.path().stream().map(p ->
                        List.of(p.pos().getX(), p.pos().getY(), p.pos().getZ(), p.layer().name())).toList());
    }

    private static Object site(MountainEarthworks.Site s) {
        LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        result.put("node", s.node().id());
        result.put("kind", s.kind() == null ? "CAMPUS" : s.kind().name());
        result.put("writes", s.volume());
        result.put("approach", s.localApproach().stream().map(MountainDebugData::pos).toList());
        MountainEarthworks.Building b = s.building();
        if (b != null)
            result.put("building", Map.of("id", b.id().toString(), "origin", pos(b.origin()), "bounds", box(b.bounds()),
                    "rotation", b.rotation(), "door", pos(b.door()), "landing", pos(b.landing()), "outward", b.outward()));
        return result;
    }

    private static void addRuns(Map<String, List<int[]>> columns, List<MountainWorks.Run> runs) {
        for (MountainWorks.Run r : runs)
            columns.computeIfAbsent(r.material().name(), _ -> new ArrayList<>())
                    .add(new int[]{r.x(), r.z(), r.low(), r.high()});
    }

    static void phases(Path dir, long seed, TerrainView view, MountainPeaks.Selection peaks,
                       MountainEarthworks.Plan earth, MountainRoadworks.Plan roads) {
        terrain(dir, "fixture-grid", seed, view);
        MountainRoutes.Plan network = earth.network();
        MountainFacilities.Plan poi = network.facilities();
        MountainTopology.Network topology = poi.topology();
        LinkedHashMap<String, Object> data = new LinkedHashMap<>();
        data.put("origin", new int[]{view.originX(), view.originZ()});
        data.put("peaks", peaks.candidates().stream().map(p -> Map.of("pos", pos(p.pos()), "ground", p.ground(),
                "radius", p.radius(), "relief", p.relief(), "shapeCost", p.shapeCost(),
                "mountain", p.mountain(), "selected", peaks.peaks().contains(p), "main", peaks.main().equals(p),
                "connectionCost", peaks.connectionCost().getOrDefault(p, -1.0))).toList());
        data.put("nodes", topology.nodes().stream().map(MountainDebugData::node).toList());
        data.put("gate", topology.gate().id());
        data.put("hall", topology.hall().id());
        data.put("edges", topology.edges().stream().map(MountainDebugData::edge).toList());
        data.put("shelves", poi.eligibleShelves().stream().map(MountainDebugData::pos).toList());
        data.put("facilities", poi.facilities().stream().map(f -> Map.of("node", node(f.node()), "kind", f.kind(),
                "host", edge(f.host()), "junction", node(f.junction()), "entrance", f.entrance(), "hilltop", f.hilltop(),
                "infill", poi.infill().contains(f.node()), "shapeCost", f.shapeCost())).toList());
        data.put("routes", network.routes().stream().map(MountainDebugData::route).toList());
        data.put("unbuilt", network.unbuilt().stream().map(MountainDebugData::edge).toList());
        data.put("crossings", network.crossings().stream().map(c -> Map.of("upper", pos(c.upper()), "lower", pos(c.lower()),
                "upperLayer", c.upperLayer(), "lowerLayer", c.lowerLayer())).toList());
        data.put("sites", earth.sites().stream().map(MountainDebugData::site).toList());
        data.put("omitted", earth.omitted().stream().map(MountainTopology.Node::id).toList());
        data.put("builtRoutes", roads.routes().stream().map(MountainDebugData::route).toList());
        data.put("unserved", roads.unserved().stream().map(MountainTopology.Node::id).sorted().toList());
        data.put("budgets", Map.of("peaks", List.of(earth.peaksUsed(), peaks.peakBudget()),
                "facilities", List.of(earth.facilitiesUsed(), peaks.facilityBudget()),
                "roads", List.of(earth.roadsReserved() + roads.volume(), peaks.roadBudget())));
        write(dir, "fixture-phases", seed, data);
        TreeMap<String, List<int[]>> columns = new TreeMap<>();
        for (MountainEarthworks.Site s : earth.sites()) addRuns(columns, s.runs());
        addRuns(columns, earth.humps());
        addRuns(columns, earth.retaining());
        write(dir, "fixture-earthworks", seed, columns);
        columns.clear();
        addRuns(columns, roads.runs());
        write(dir, "fixture-roadworks", seed, columns);
    }

    static void campus(Path dir, String id, long seed, ChunkPos root, BoundingBox bounds,
                       List<StructureStart> starts, StructurePieceSerializationContext serialization) {
        ArrayList<Object> buildings = new ArrayList<>();
        TreeMap<String, List<int[]>> columns = new TreeMap<>();
        ArrayList<Object> trees = new ArrayList<>();
        for (StructureStart start : starts)
            for (StructurePiece piece : start.getPieces()) {
                if (piece instanceof MountainHall hall) {
                    CompoundTag tag = hall.createTag(serialization);
                    buildings.add(Map.of("id", tag.getStringOr("Template", "?"), "rotation", tag.getStringOr("Rot", "?"),
                            "bounds", box(hall.getBoundingBox()), "gate", hall.isGate(), "district", chunk(start.getChunkPos())));
                } else if (piece instanceof MountainWorksPiece works) {
                    addRuns(columns, works.runs());
                    if (!works.runs().isEmpty() && works.runs().getFirst().material() == MountainWorks.Material.LANDSCAPE) {
                        MountainWorks.Run stem = works.runs().getFirst();
                        trees.add(Map.of("pos", new int[]{stem.x(), stem.low(), stem.z()}, "state", stem.state().toString()));
                    }
                }
            }
        write(dir, "campus-" + id, seed, Map.of("root", chunk(root), "bounds", box(bounds), "buildings", buildings,
                "trees", trees, "columns", columns, "districts", starts.stream().map(s -> Map.of(
                        "chunk", chunk(s.getChunkPos()), "bounds", box(s.getBoundingBox()))).toList()));
    }
}
