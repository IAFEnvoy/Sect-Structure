package com.iafenvoy.mxt.sect.screen.gui.atlas;

import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.awt.*;
import java.awt.geom.Area;
import java.awt.geom.PathIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * A union of projected structure bounds, with single-coverage fill and no interior seams.
 */
final class FootprintShape {
    private record Edge(int x0, int y0, int x1, int y1) {
    }

    private final Area area = new Area();
    private final List<Rectangle> fill = new ArrayList<>();
    private final List<Edge> outline = new ArrayList<>();

    FootprintShape(List<Rectangle> rectangles) {
        for (Rectangle rectangle : rectangles) this.area.add(new Area(rectangle));
        int startX = 0, startY = 0, x = 0, y = 0;
        TreeSet<Integer> rows = new TreeSet<>();
        double[] coordinates = new double[6];
        for (PathIterator path = this.area.getPathIterator(null); !path.isDone(); path.next()) {
            int type = path.currentSegment(coordinates);
            int nextX = type == PathIterator.SEG_CLOSE ? startX : (int) coordinates[0];
            int nextY = type == PathIterator.SEG_CLOSE ? startY : (int) coordinates[1];
            if (type == PathIterator.SEG_MOVETO) {
                startX = nextX;
                startY = nextY;
            } else if (x != nextX || y != nextY) {
                this.outline.add(new Edge(Math.min(x, nextX), Math.min(y, nextY), Math.max(x, nextX), Math.max(y, nextY)));
                rows.add(y);
                rows.add(nextY);
            }
            x = nextX;
            y = nextY;
        }
        Integer top = null;
        for (int bottom : rows) {
            if (top != null) {
                int y0 = top;
                int[] crossings = this.outline.stream().filter(edge -> edge.x0 == edge.x1 && edge.y0 <= y0 && edge.y1 >= bottom)
                        .mapToInt(Edge::x0).sorted().toArray();
                for (int i = 1; i < crossings.length; i += 2)
                    this.fill.add(new Rectangle(crossings[i - 1], top, crossings[i] - crossings[i - 1], bottom - top));
            }
            top = bottom;
        }
    }

    boolean contains(double x, double y) {
        return this.area.contains(x, y);
    }

    void draw(GuiGraphicsExtractor g, int fillColor, int outlineColor) {
        for (Rectangle rect : this.fill)
            g.fill(rect.x, rect.y, rect.x + rect.width, rect.y + rect.height, fillColor);
        Rectangle bounds = this.area.getBounds();
        if (bounds.width <= 3 || bounds.height <= 3) return;
        for (Edge edge : this.outline)
            g.fill(edge.x0, edge.y0, Math.max(edge.x0 + 1, edge.x1), Math.max(edge.y0 + 1, edge.y1), outlineColor);
    }
}
