package com.iafenvoy.mxt.sect.screen.gui.atlas;

import com.iafenvoy.mxt.sect.atlas.model.AtlasMarker;
import com.iafenvoy.mxt.sect.world.dimension.geography.ContinentCartography;
import net.minecraft.client.gui.Font;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class MapLabelLayout {
    record Domain(int index, int x, int z, int area) {
    }

    static List<Domain> domains(byte[] pixels, int count) {
        // A two-pass distance transform finds a label anchor inside each domain, away from its
        // edge.
        int width = ContinentCartography.WIDTH;
        int[] distance = new int[width * width];
        int[] area = new int[count];
        int[] sumX = new int[count];
        int[] sumZ = new int[count];
        for (int z = 1; z < width - 1; z++)
            for (int x = 1; x < width - 1; x++) {
                int i = z * width + x, owner = pixels[i * 2];
                int domain = owner - ContinentCartography.FIRST_DOMAIN;
                if (domain < 0 || domain >= count) continue;
                distance[i] =
                        1
                                + Math.min(
                                pixels[(i - 1) * 2] == owner ? distance[i - 1] : 0,
                                pixels[(i - width) * 2] == owner ? distance[i - width] : 0);
                area[domain]++;
                sumX[domain] += x;
                sumZ[domain] += z;
            }
        int[] best = new int[count];
        double[] bestCenter = new double[count];
        for (int z = width - 2; z > 0; z--)
            for (int x = width - 2; x > 0; x--) {
                int i = z * width + x;
                if (distance[i] == 0) continue;
                int owner = pixels[i * 2], domain = owner - ContinentCartography.FIRST_DOMAIN;
                int right = pixels[(i + 1) * 2] == owner ? distance[i + 1] : 0;
                int down = pixels[(i + width) * 2] == owner ? distance[i + width] : 0;
                int depth = Math.min(distance[i], 1 + Math.min(right, down));
                distance[i] = depth;
                int previous = distance[best[domain]];
                if (depth < previous) continue;
                double dx = x - sumX[domain] / (double) area[domain];
                double dz = z - sumZ[domain] / (double) area[domain];
                double center = dx * dx + dz * dz;
                if (depth > previous || center < bestCenter[domain]) {
                    best[domain] = i;
                    bestCenter[domain] = center;
                }
            }
        ArrayList<Domain> result = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            if (area[i] > 0) result.add(new Domain(i, best[i] % width, best[i] / width, area[i]));
        }
        result.sort(Comparator.comparingInt(Domain::area).reversed());
        return List.copyOf(result);
    }

    record Label(String text, int x, int y, int width, int domain, @Nullable AtlasMarker marker) {
        boolean overlaps(int left, int top, int right, int bottom) {
            return this.x - 3 < right && this.x + this.width + 3 > left && this.y - 3 < bottom && this.y + 12 > top;
        }
    }

    private final Font font;
    private final int x, y, side;
    private final List<Label> labels = new ArrayList<>();
    private final List<Icon> icons = new ArrayList<>();

    private record Icon(int x, int y, int radius) {
        boolean overlaps(int left, int top, int right, int bottom) {
            return this.x - this.radius < right && this.x + this.radius > left && this.y - 5 < bottom && this.y + 5 > top;
        }
    }

    MapLabelLayout(Font font, int x, int y, int side) {
        this.font = font;
        this.x = x;
        this.y = y;
        this.side = side;
    }

    void domain(int index, String name, int centerX, int centerY) {
        int width = this.font.width(name);
        this.place(new Label(name, centerX - width / 2, centerY - 4, width, index, null));
    }

    void marker(AtlasMarker mark, String name, int centerX, int centerY) {
        int width = this.font.width(name);
        if (!this.place(new Label(name, centerX - width / 2, centerY + 6, width, -1, mark)))
            this.place(new Label(name, centerX - width / 2, centerY - 15, width, -1, mark));
    }

    void sideMarker(AtlasMarker mark, String name, int centerX, int centerY) {
        int width = this.font.width(name);
        if (!this.place(new Label(name, centerX + 8, centerY - 4, width, -1, mark)))
            this.place(new Label(name, centerX - 8 - width, centerY - 4, width, -1, mark));
    }

    void reserveIcon(int x, int y, int radius) {
        this.icons.add(new Icon(x, y, radius));
    }

    private boolean place(Label candidate) {
        int left = candidate.x, top = candidate.y;
        int right = left + candidate.width, bottom = top + 9;
        if (left < this.x + 3 || right > this.x + this.side - 3 || top < this.y + 3 || bottom > this.y + this.side - 3)
            return false;
        if (left < this.x + 20 && top < this.y + 24) return false;
        for (Icon icon : this.icons) if (icon.overlaps(left - 2, top - 1, right + 2, bottom)) return false;
        for (Label label : this.labels) if (label.overlaps(left, top, right, bottom)) return false;
        this.labels.add(candidate);
        return true;
    }

    List<Label> labels() {
        return List.copyOf(this.labels);
    }
}
