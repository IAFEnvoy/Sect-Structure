package com.iafenvoy.mxt.sect.world.structure.county;

import com.iafenvoy.mxt.sect.world.structure.placement.SectClusters;
import com.iafenvoy.mxt.sect.world.structure.placement.SectClusters.Cluster;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.jspecify.annotations.Nullable;

import java.util.*;

/**
 * Spreads the county budget along the outer sides of the occupied interiors.
 */
final class CountyBelts {
    private static final int SECTORS = 8;
    private static final int INDEX_CELL = 1024;
    static final int BOUNDARY_CLEARANCE = 144;
    static final CountyBelts EMPTY = new CountyBelts(Map.of(), Map.of());

    record Site(long root, BlockPos center, Cluster cluster, int sector, double offset) {
    }

    private record Sector(BlockPos center, int bearing) {
    }

    private final Map<Long, BlockPos> counties;
    private final Map<Long, List<Site>> ringNeighbors;
    private final Map<Long, List<Map.Entry<Long, BlockPos>>> index = new HashMap<>();

    private CountyBelts(Map<Long, BlockPos> counties, Map<Long, List<Site>> ringNeighbors) {
        this.counties = counties;
        this.ringNeighbors = ringNeighbors;
        counties.entrySet().forEach(entry -> {
            BlockPos pos = entry.getValue();
            this.index.computeIfAbsent(ChunkPos.pack(cell(pos.getX()), cell(pos.getZ())), _ -> new ArrayList<>()).add(entry);
        });
    }

    static CountyBelts select(Map<Long, BlockPos> candidates, SectClusters clusters, int target) {
        Map<Cluster, List<Site>> belts = new LinkedHashMap<>();
        Map<Sector, Integer> filled = new HashMap<>();
        Map<Long, BlockPos> selected = new HashMap<>();
        PriorityQueue<Site> ordered = new PriorityQueue<>(Comparator.comparingDouble((Site site) -> {
            int count = filled.getOrDefault(new Sector(site.cluster.center(), site.sector), 0);
            return site.offset + count * 620;
        }).thenComparingLong(Site::root));
        // Each sector queues only its next best site, so filling one sector cannot crowd out its neighbours.
        Map<Sector, ArrayDeque<Site>> sectors = new HashMap<>();
        candidates.entrySet().stream().map(entry -> classify(entry.getKey(), entry.getValue(), clusters))
                .filter(Objects::nonNull).sorted(Comparator.comparingDouble(Site::offset).thenComparingLong(Site::root))
                .forEach(site -> sectors.computeIfAbsent(new Sector(site.cluster.center(), site.sector), _ -> new ArrayDeque<>()).add(site));
        sectors.values().forEach(sector -> ordered.add(sector.removeFirst()));
        while (selected.size() < target && !ordered.isEmpty()) {
            Site site = ordered.remove();
            selected.put(site.root, site.center);
            belts.computeIfAbsent(site.cluster, _ -> new ArrayList<>()).add(site);
            Sector key = new Sector(site.cluster.center(), site.sector);
            filled.merge(key, 1, Integer::sum);
            ArrayDeque<Site> remaining = sectors.get(key);
            if (!remaining.isEmpty()) ordered.add(remaining.removeFirst());
        }

        Map<Long, List<Site>> neighbors = new HashMap<>();
        belts.forEach((cluster, ring) -> {
            ring.sort(Comparator.comparingDouble((Site site) -> cluster.angle(site.center)).thenComparingLong(Site::root));
            for (int i = 0; i < ring.size(); i++) {
                Site current = ring.get(i);
                Site other = ring.get((i + 1) % ring.size());
                double arc = other.cluster.angle(other.center) - current.cluster.angle(current.center);
                if (arc < 0) arc += Math.TAU;
                if (arc > Math.PI * .68 || current == other) continue;
                neighbors.computeIfAbsent(current.root, _ -> new ArrayList<>(2)).add(other);
                neighbors.computeIfAbsent(other.root, _ -> new ArrayList<>(2)).add(current);
            }
        });
        neighbors.replaceAll((_, value) -> List.copyOf(value));
        return new CountyBelts(Map.copyOf(selected), Map.copyOf(neighbors));
    }

    private static @Nullable Site classify(long root, BlockPos pos, SectClusters clusters) {
        Cluster cluster = clusters.belt(pos, BOUNDARY_CLEARANCE);
        if (cluster == null) return null;
        double angle = cluster.angle(pos);
        int sector = Math.floorMod((int) Math.floor(angle * SECTORS / Math.TAU), SECTORS);
        double distance = Math.hypot(pos.getX() - cluster.center().getX(), pos.getZ() - cluster.center().getZ());
        return new Site(root, pos, cluster, sector, Math.abs(distance - cluster.beltRadius()));
    }

    Map<Long, BlockPos> counties() {
        return this.counties;
    }

    List<Site> ringNeighbors(long root) {
        return this.ringNeighbors.getOrDefault(root, List.of());
    }

    List<Map.Entry<Long, BlockPos>> nearby(BlockPos pos, int distance) {
        List<Map.Entry<Long, BlockPos>> result = new ArrayList<>();
        for (int z = cell(pos.getZ() - distance); z <= cell(pos.getZ() + distance); z++)
            for (int x = cell(pos.getX() - distance); x <= cell(pos.getX() + distance); x++)
                result.addAll(this.index.getOrDefault(ChunkPos.pack(x, z), List.of()));
        return result;
    }

    private static int cell(int block) {
        return Math.floorDiv(block, INDEX_CELL);
    }
}
