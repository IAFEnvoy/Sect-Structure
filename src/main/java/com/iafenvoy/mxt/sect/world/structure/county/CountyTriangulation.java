package com.iafenvoy.mxt.sect.world.structure.county;

import net.minecraft.core.BlockPos;

import java.util.*;

import static com.iafenvoy.mxt.sect.world.structure.county.CountyRoads.Edge;

/**
 * Incremental Bowyer-Watson triangulation in the horizontal plane.
 */
final class CountyTriangulation {
    private record Vertex(long id, double x, double z) implements Comparable<Vertex> {
        @Override
        public int compareTo(Vertex other) {
            int order = Double.compare(this.x, other.x);
            if (order != 0) return order;
            order = Double.compare(this.z, other.z);
            return order != 0 ? order : Long.compare(this.id, other.id);
        }
    }

    private record Side(Vertex a, Vertex b) {
        Side ordered() {
            return this.a.id < this.b.id ? this : new Side(this.b, this.a);
        }
    }

    private record Triangle(Vertex a, Vertex b, Vertex c) {
        boolean encloses(Vertex p) {
            // The vertices are counterclockwise. Translating to p keeps distant world coordinates out of the determinant.
            double ax = this.a.x - p.x, az = this.a.z - p.z, bx = this.b.x - p.x, bz = this.b.z - p.z, cx = this.c.x - p.x, cz = this.c.z - p.z;
            return (ax * ax + az * az) * (bx * cz - bz * cx)
                    + (bx * bx + bz * bz) * (cx * az - cz * ax)
                    + (cx * cx + cz * cz) * (ax * bz - az * bx) >= 0;
        }

        List<Side> sides() {
            return List.of(new Side(this.a, this.b), new Side(this.b, this.c), new Side(this.c, this.a));
        }
    }

    static Set<Edge> edges(Map<Long, BlockPos> points) {
        List<Vertex> vertices = points.entrySet().stream().map(e -> new Vertex(e.getKey(), e.getValue().getX(), e.getValue().getZ())).sorted().toList();
        Set<Edge> edges = new HashSet<>();
        if (vertices.size() < 2) return edges;
        Vertex first = vertices.getFirst(), last = vertices.getLast();
        if (vertices.stream().allMatch(p -> turn(first, last, p) == 0)) {
            for (int i = 1; i < vertices.size(); i++)
                edges.add(Edge.between(vertices.get(i - 1).id, vertices.get(i).id));
            return edges;
        }
        double minZ = vertices.stream().mapToDouble(Vertex::z).min().orElseThrow();
        double maxZ = vertices.stream().mapToDouble(Vertex::z).max().orElseThrow();
        double x = (first.x + last.x) / 2, z = (minZ + maxZ) / 2;
        double radius = 64 * Math.max(last.x - first.x, maxZ - minZ);
        // These temporary IDs lie outside both the county and junction coordinate ranges.
        Vertex a = new Vertex(Long.MIN_VALUE, x - radius, z - radius);
        Vertex b = new Vertex(Long.MIN_VALUE + 1, x + radius, z - radius);
        Vertex c = new Vertex(Long.MIN_VALUE + 2, x, z + radius);
        List<Triangle> mesh = new ArrayList<>(List.of(new Triangle(a, b, c)));
        for (Vertex p : vertices) {
            Map<Side, Integer> boundary = new LinkedHashMap<>();
            mesh.removeIf(t -> {
                if (!t.encloses(p)) return false;
                for (Side side : t.sides()) boundary.merge(side.ordered(), 1, Integer::sum);
                return true;
            });
            boundary.forEach((side, count) -> {
                if (count != 1) return;
                double turn = turn(side.a, side.b, p);
                if (turn > 0) mesh.add(new Triangle(side.a, side.b, p));
                if (turn < 0) mesh.add(new Triangle(side.b, side.a, p));
            });
        }
        for (Triangle t : mesh)
            for (Side side : t.sides())
                if (points.containsKey(side.a.id) && points.containsKey(side.b.id))
                    edges.add(Edge.between(side.a.id, side.b.id));
        return edges;
    }

    private static double turn(Vertex a, Vertex b, Vertex c) {
        return (b.x - a.x) * (c.z - a.z) - (b.z - a.z) * (c.x - a.x);
    }
}
