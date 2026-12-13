package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.ArrayList;
import java.util.List;

/**
 * The terrain, plazas and roads share the same local heights and horizontal controls.
 */
record MountainShape(List<Terrace> terraces, List<Span> spans, List<Plaza> plazas, boolean naturalSlopes) {
    MountainShape(List<Terrace> terraces, List<Span> spans, List<Plaza> plazas) {
        this(terraces, spans, plazas, true);
    }

    static final int RIDGE_REACH = 30;
    static final int TERRACE_REACH = 14;
    private static final int BUILDING_BLEND = 11;
    static final int SHOULDER_WIDTH = 56;
    static final int SUMMIT_WIDTH = 62;
    static final int MAX_SHOULDER_RISE = 12;

    static BoundingBox area(int x0, int z0, int x1, int z1) {
        return new BoundingBox(x0, 0, z0, x1, 0, z1);
    }

    record Terrace(int x0, int z0, int x1, int z1, int deck) {
        double distance(int x, int z) {
            return Math.hypot(Math.max(0, Math.max(this.x0 - x, x - this.x1)), Math.max(0, Math.max(this.z0 - z, z - this.z1)));
        }

        boolean contains(int x, int z) {
            return x >= this.x0 && x <= this.x1 && z >= this.z0 && z <= this.z1;
        }

        BoundingBox area(int margin) {
            return MountainShape.area(this.x0 - margin, this.z0 - margin, this.x1 + margin, this.z1 + margin);
        }
    }

    enum Paving {
        NONE, SQUARE, LEGACY_ROUND, COURT, ARENA, JUNCTION, HERB_FIELD, OUTER_COURT;

        boolean lowInterest() {
            return this == COURT || this == ARENA;
        }

        boolean stoneCourt() {
            return this != NONE && this != HERB_FIELD;
        }
    }

    record Plaza(BlockPos center, int radius, int reach, Paving paving, int summitRise, int ridgeX, int ridgeZ,
                 int liftWidth, int summitTop) {
        Plaza(BlockPos center, int radius, int reach, Paving paving, int summitRise, int ridgeX, int ridgeZ, int liftWidth) {
            this(center, radius, reach, paving, summitRise, ridgeX, ridgeZ, liftWidth, 0);
        }

        Plaza(BlockPos center, int radius, int reach, Paving paving) {
            this(center, radius, reach, paving, 0, 0, 0, 0);
        }

        int reshape(int x, int z, int natural) {
            int raised = natural + this.lift(x, z);
            if (this.summitTop == 0 || Math.abs(x - this.center.getX()) >= this.liftWidth || Math.abs(z - this.center.getZ()) >= this.liftWidth)
                return raised;
            double distance = Math.sqrt(this.distanceSquared(x, z));
            int maxLift = this.liftWidth == SHOULDER_WIDTH ? MAX_SHOULDER_RISE : this.liftWidth == 28 ? 6 : 21;
            double edge = distance - this.summitTop;
            double bench = this.formalPeak() ? 4 * smooth(edge / 4) + 4 * smooth((edge - 9) / 4) : 0;
            double blend = this.formalPeak() ? smooth(1 - Math.max(0, edge - 13) / 14)
                    : smooth((1.75 * this.summitTop - distance) / this.summitTop);
            double shelf = Math.clamp(this.center.getY() - bench, natural - (this.formalPeak() ? 18 : 9), natural + maxLift);
            return (int) Math.round(raised + blend * (shelf - raised));
        }

        boolean formalPeak() {
            return this.liftWidth == SUMMIT_WIDTH || this.liftWidth == SHOULDER_WIDTH;
        }

        // The long axis follows the surveyed ridge between the two descending flanks.
        int lift(int x, int z) {
            if (this.summitRise == 0) return 0;
            int dx = x - this.center.getX(), dz = z - this.center.getZ();
            int longAxis = this.liftWidth == 0 ? 40 : this.liftWidth;
            if (Math.abs(dx) >= longAxis || Math.abs(dz) >= longAxis) return 0;
            double along = dx * this.ridgeX + dz * this.ridgeZ;
            double alongSquared = along * along / Math.max(1, this.ridgeX * this.ridgeX + this.ridgeZ * this.ridgeZ);
            double shortAxis = this.liftWidth == 0 ? 24 : longAxis * .68;
            double radial = (dx * dx + dz * dz - alongSquared) / (shortAxis * shortAxis) + alongSquared / (longAxis * longAxis);
            if (this.liftWidth != 0) radial *= .7 + .3 * Math.sqrt(Math.max(0, radial));
            return (int) Math.round(this.summitRise * smooth(1 - radial));
        }

        boolean paved(int dx, int dz) {
            return switch (this.paving) {
                case NONE -> false;
                case SQUARE, COURT, ARENA, JUNCTION, HERB_FIELD, OUTER_COURT ->
                        Math.max(Math.abs(dx), Math.abs(dz)) <= this.radius;
                case LEGACY_ROUND -> dx * dx + dz * dz <= this.radius * this.radius;
            };
        }

        int distanceSquared(int x, int z) {
            int dx = x - this.center.getX(), dz = z - this.center.getZ();
            return dx * dx + dz * dz;
        }

        BoundingBox area() {
            int extent = Math.max(this.radius + this.reach + 10, this.summitRise > 0 || this.summitTop > 0 ? this.liftWidth == 0 ? 40 : this.liftWidth : 0);
            return MountainShape.area(this.center.getX() - extent, this.center.getZ() - extent, this.center.getX() + extent, this.center.getZ() + extent);
        }
    }

    enum RoadWidth {
        MAIN(2.8, 5), FOOTPATH(1.05, 3), SWITCHBACK(1.55, 4), GATE(2.8, 5);

        final double radius;
        final int gradingReach;

        RoadWidth(double radius, int gradingReach) {
            this.radius = radius;
            this.gradingReach = gradingReach;
        }
    }

    static final class Span {
        final BlockPos from, to;
        final int dx, dz;
        final double invLengthSquared;
        final RoadWidth width;

        Span(BlockPos from, BlockPos to) {
            this(from, to, RoadWidth.MAIN);
        }

        Span(BlockPos from, BlockPos to, RoadWidth width) {
            this.from = from;
            this.to = to;
            this.width = width;
            this.dx = to.getX() - from.getX();
            this.dz = to.getZ() - from.getZ();
            this.invLengthSquared = 1.0 / Math.max(1, this.dx * this.dx + this.dz * this.dz);
        }

        boolean footpath() {
            return this.width == RoadWidth.FOOTPATH;
        }

        double fraction(int x, int z) {
            return Math.clamp(((x - this.from.getX()) * this.dx + (z - this.from.getZ()) * this.dz) * this.invLengthSquared, 0, 1);
        }

        double distanceSquared(int x, int z, double t) {
            double u = x - this.from.getX() - this.dx * t, v = z - this.from.getZ() - this.dz * t;
            return u * u + v * v;
        }

        double deck(double t) {
            return this.from.getY() + (this.to.getY() - this.from.getY()) * t;
        }

        BoundingBox area(int radius) {
            return MountainShape.area(Math.min(this.from.getX(), this.to.getX()) - radius, Math.min(this.from.getZ(), this.to.getZ()) - radius,
                    Math.max(this.from.getX(), this.to.getX()) + radius, Math.max(this.from.getZ(), this.to.getZ()) + radius);
        }

        boolean near(int x, int z, int radius) {
            return x >= Math.min(this.from.getX(), this.to.getX()) - radius && x <= Math.max(this.from.getX(), this.to.getX()) + radius
                    && z >= Math.min(this.from.getZ(), this.to.getZ()) - radius && z <= Math.max(this.from.getZ(), this.to.getZ()) + radius;
        }
    }

    List<BoundingBox> areas() {
        List<BoundingBox> areas = new ArrayList<>();
        this.terraces.forEach(pad -> areas.add(pad.area(this.naturalSlopes ? BUILDING_BLEND : TERRACE_REACH)));
        this.spans.forEach(span -> areas.add(span.area(this.naturalSlopes ? 5 : RIDGE_REACH)));
        this.plazas.forEach(plaza -> areas.add(plaza.area()));
        return areas;
    }

    boolean shelteredRoad(int x, int z) {
        for (Plaza plaza : this.plazas)
            if ((plaza.summitTop() > 0 || plaza.paving() != Paving.NONE)
                    && plaza.distanceSquared(x, z) <= Math.pow(Math.max(plaza.radius() * Math.sqrt(2), plaza.summitTop()) + 5, 2))
                return true;
        for (Terrace pad : this.terraces)
            if (pad.distance(x, z) <= 8) return true;
        return false;
    }

    boolean courtFloor(BlockPos pos) {
        for (Plaza plaza : this.plazas)
            if (plaza.paving().stoneCourt() && pos.getY() == plaza.center().getY()
                    && plaza.paved(pos.getX() - plaza.center().getX(), pos.getZ() - plaza.center().getZ())) return true;
        return false;
    }

    boolean gateRoad(int x, int z) {
        for (Span span : this.spans)
            if (span.width == RoadWidth.GATE && span.near(x, z, 4) && span.distanceSquared(x, z, span.fraction(x, z)) <= 12)
                return true;
        return false;
    }

    MountainShape in(BoundingBox area) {
        return new MountainShape(this.terraces.stream().filter(pad -> intersects(area, pad.area(this.naturalSlopes ? BUILDING_BLEND : TERRACE_REACH))).toList(),
                this.spans.stream().filter(span -> intersects(area, span.area(this.naturalSlopes ? 5 : RIDGE_REACH))).toList(),
                this.plazas.stream().filter(plaza -> intersects(area, plaza.area())).toList(), this.naturalSlopes);
    }

    private static boolean intersects(BoundingBox a, BoundingBox b) {
        return a.intersects(b.minX(), b.minZ(), b.maxX(), b.maxZ());
    }

    /**
     * Feather the stone into the surrounding terrain while keeping the fixed grades at doors and roads.
     */
    int height(int x, int z, int natural) {
        if (this.naturalSlopes) return this.localGrade(x, z, natural);
        double ground = natural, nearest = Double.MAX_VALUE, trail = natural;
        double padDistance = Double.MAX_VALUE, padHeight = natural;
        double plazaEdge = Double.MAX_VALUE, plazaHeight = natural;
        for (Plaza plaza : this.plazas) {
            int d = plaza.distanceSquared(x, z);
            int dx = x - plaza.center().getX(), dz = z - plaza.center().getZ();
            if (d <= plaza.radius() * plaza.radius() || plaza.paved(dx, dz)) return plaza.center().getY() - 1;
            int limit = plaza.radius() + plaza.reach() + 10;
            if (d >= limit * limit) continue;
            double edge = Math.sqrt(d) - plaza.radius();
            if (plaza.paving() == Paving.SQUARE)
                edge = Math.hypot(Math.max(0, Math.abs(dx) - plaza.radius()), Math.max(0, Math.abs(dz) - plaza.radius()));
            if (edge < plazaEdge) {
                plazaEdge = edge;
                plazaHeight = plaza.center().getY() - 1;
            }
            // Warp the outer slope in the direction of the local ridge.
            double reach = plaza.reach();
            if (reach >= 36 && edge > 8) {
                BlockPos center = plaza.center();
                double phase = Math.atan2(z - center.getZ(), x - center.getX()) - Math.atan2(center.getZ(), center.getX());
                reach += 7 * Math.sin(3 * phase + .4) + 3 * Math.sin(5 * phase);
            }
            double slope = edge / reach;
            if (plaza.reach() >= 60) slope *= .65 + .35 * slope;
            ground = Math.max(ground, natural + (plaza.center().getY() - 1 - natural) * smooth(1 - slope));
        }
        for (Terrace pad : this.terraces) {
            if (pad.contains(x, z)) return pad.deck() - 2;
            double distance = pad.distance(x, z);
            if (distance < padDistance) {
                padDistance = distance;
                padHeight = pad.deck() - 2;
            }
            ground = Math.max(ground, natural + (pad.deck() - 2 - natural) * smooth(1 - distance / TERRACE_REACH));
        }
        for (Span span : this.spans) {
            if (!span.near(x, z, RIDGE_REACH)) continue;
            double t = span.fraction(x, z), distance = span.distanceSquared(x, z, t);
            if (distance > RIDGE_REACH * RIDGE_REACH) continue;
            double deck = span.deck(t) - 1;
            ground = Math.max(ground, natural + (deck - natural) * smooth(1 - Math.sqrt(distance) / RIDGE_REACH));
            if (distance < nearest) {
                nearest = distance;
                trail = deck;
            }
        }
        ground += (padHeight - ground) * smooth((9 - padDistance) / 8);
        ground += (plazaHeight - ground) * smooth((7 - plazaEdge) / 7);
        ground += (trail - ground) * smooth((10 - Math.sqrt(nearest)) / 7);
        return (int) Math.round(ground);
    }

    private int localGrade(int x, int z, int natural) {
        natural = summitSurface(this.plazas, x, z, natural + 1) - 1;
        double weight = 0, target = natural;
        for (Terrace pad : this.terraces) {
            double distance = pad.distance(x, z);
            if (distance == 0) return pad.deck() - 2;
            double blend = smooth(1 - distance / BUILDING_BLEND);
            if (blend > weight) {
                weight = blend;
                target = Math.clamp(pad.deck() - 2, natural - 8, natural + 7);
            }
        }
        for (Plaza plaza : this.plazas) {
            if (plaza.paving() == Paving.NONE) continue;
            int dx = Math.abs(x - plaza.center().getX()), dz = Math.abs(z - plaza.center().getZ());
            double edge = Math.hypot(Math.max(0, dx - plaza.radius()), Math.max(0, dz - plaza.radius()));
            if (edge == 0) return plaza.center().getY() - 1;
            double blend = smooth(1 - edge / 4);
            if (blend > weight) {
                weight = blend;
                target = plaza.center().getY() - 1;
            }
        }
        double nearest = 25;
        for (Span span : this.spans) {
            int reach = span.width.gradingReach;
            if (!span.near(x, z, reach)) continue;
            double t = span.fraction(x, z), distance = span.distanceSquared(x, z, t);
            if (distance < Math.min(nearest, reach * reach)) {
                double deck = span.deck(t);
                // A deep gap stays open for a bridge deck and its independent supports.
                if (span.width != RoadWidth.GATE && (deck - natural > MountainSect.MAX_ROAD_FILL || natural - deck > 3))
                    continue;
                nearest = distance;
                double blend = smooth((reach - Math.sqrt(distance)) / 2);
                if (blend >= weight) {
                    weight = blend;
                    target = deck - 1;
                }
            }
        }
        return (int) Math.round(natural + weight * (target - natural));
    }

    static int summitSurface(List<Plaza> plazas, int x, int z, int natural) {
        int change = 0;
        for (Plaza plaza : plazas) {
            int delta = plaza.reshape(x, z, natural) - natural;
            if (Math.abs(delta) > Math.abs(change)) change = delta;
        }
        return natural + change;
    }

    private static double smooth(double t) {
        t = Math.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }
}
