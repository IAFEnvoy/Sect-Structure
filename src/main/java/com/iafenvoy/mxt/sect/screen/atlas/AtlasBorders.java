package com.iafenvoy.mxt.sect.screen.atlas;

import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.ListMultimap;
import com.google.common.collect.Multimaps;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.joml.Matrix3x2fStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.iafenvoy.mxt.sect.world.dimension.geography.ContinentCartography.FIRST_DOMAIN;
import static com.iafenvoy.mxt.sect.world.dimension.geography.ContinentCartography.WIDTH;

final class AtlasBorders {
    static final int INK = 0xff9a7454;
    private static final int HIGHLIGHT = 0xffa85029;
    private final List<Edge> edges;

    AtlasBorders(byte[] atlas) {
        List<Edge> edges = new ArrayList<>();
        int[] owners = new int[4], cuts = new int[4];
        for (int z = 0; z < WIDTH - 1; z++) {
            for (int x = 0; x < WIDTH - 1; x++) {
                owners[0] = owner(atlas, x, z);
                owners[1] = owner(atlas, x + 1, z);
                owners[2] = owner(atlas, x + 1, z + 1);
                owners[3] = owner(atlas, x, z + 1);
                if (owners[0] == owners[1] && owners[0] == owners[2] && owners[0] == owners[3]) continue;
                int count = 0;
                for (int side = 0; side < 4; side++)
                    if (owners[side] != owners[(side + 1) % 4]) cuts[count++] = side;
                if (count == 2) {
                    add(edges, side(x, z, cuts[0]), side(x, z, cuts[1]), owners, cuts[0]);
                } else if (count == 4 && owners[0] == owners[2] && owners[1] == owners[3]) {
                    // Resolve a diagonal tie in a fixed direction so the borders never cross.
                    add(edges, side(x, z, 0), side(x, z, 1), owners, 0);
                    add(edges, side(x, z, 2), side(x, z, 3), owners, 2);
                } else if (count >= 3) {
                    Point junction = new Point(x + 1, z + 1);
                    for (int i = 0; i < count; i++) add(edges, side(x, z, cuts[i]), junction, owners, cuts[i]);
                }
            }
        }
        this.edges = smooth(edges);
    }

    private static int owner(byte[] atlas, int x, int z) {
        int owner = Byte.toUnsignedInt(atlas[2 * (z * WIDTH + x)]);
        return owner >= FIRST_DOMAIN ? owner : 0;
    }

    // Atlas pixels are samples at cell centers. The boundary crosses halfway between them.
    private static Point side(int x, int z, int side) {
        return switch (side) {
            case 0 -> new Point(x + 1, z + .5f);
            case 1 -> new Point(x + 1.5f, z + 1);
            case 2 -> new Point(x + 1, z + 1.5f);
            default -> new Point(x + .5f, z + 1);
        };
    }

    private static void add(List<Edge> edges, Point from, Point to, int[] owners, int side) {
        int first = owners[side], second = owners[(side + 1) % 4];
        if (first != 0 && second != 0) edges.add(new Edge(from, to, first, second));
    }

    private static List<Edge> smooth(List<Edge> edges) {
        ListMultimap<Point, Point> neighbors = ArrayListMultimap.create(edges.size(), 2);
        for (Edge edge : edges) {
            neighbors.put(edge.from(), edge.to());
            neighbors.put(edge.to(), edge.from());
        }
        Map<Point, Point> bends = new HashMap<>();
        Multimaps.asMap(neighbors).forEach((point, adjacent) -> {
            if (adjacent.size() == 2) {
                Point previous = adjacent.getFirst(), next = adjacent.getLast();
                bends.put(point, new Point((previous.x() + 2 * point.x() + next.x()) * .25f, (previous.z() + 2 * point.z() + next.z()) * .25f));
            }
        });
        return edges.stream().map(edge -> new Edge(bends.getOrDefault(edge.from(), edge.from()), bends.getOrDefault(edge.to(), edge.to()), edge.first(), edge.second())).toList();
    }

    void draw(GuiGraphicsExtractor graphics, int left, int top, int size, double u, double v, double zoom, int owner) {
        float scale = (float) (zoom * size / WIDTH);
        float x0 = (float) (left + (.5 - u * zoom) * size), z0 = (float) (top + (.5 - v * zoom) * size);
        this.draw(graphics, left, top, size, x0, z0, scale, owner, false);
        if (owner >= FIRST_DOMAIN) this.draw(graphics, left, top, size, x0, z0, scale, owner, true);
    }

    private void draw(GuiGraphicsExtractor graphics, int left, int top, int size, float x0, float z0, float scale, int owner, boolean active) {
        float width = active ? 1.5f : 1.0f;
        float radius = width * .5f;
        int color = active ? HIGHLIGHT : INK;
        Matrix3x2fStack pose = graphics.pose();
        for (Edge edge : this.edges) {
            if (edge.touches(owner) != active) continue;
            float x = x0 + edge.from().x() * scale, endX = x0 + edge.to().x() * scale;
            float z = z0 + edge.from().z() * scale, endZ = z0 + edge.to().z() * scale;
            if (Math.max(x, endX) + radius < left || Math.min(x, endX) - radius > left + size || Math.max(z, endZ) + radius < top || Math.min(z, endZ) - radius > top + size)
                continue;
            float dx = endX - x, dz = endZ - z;
            pose.pushMatrix();
            pose.translate(x, z).rotate((float) Math.atan2(dz, dx)).translate(-radius, -radius);
            pose.scale((float) Math.hypot(dx, dz) + width, width);
            graphics.fill(0, 0, 1, 1, color);
            pose.popMatrix();
        }
    }

    private record Point(float x, float z) {
    }

    private record Edge(Point from, Point to, int first, int second) {
        boolean touches(int owner) {
            return this.first == owner || this.second == owner;
        }
    }
}
