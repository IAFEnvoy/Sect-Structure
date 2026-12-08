package com.iafenvoy.mxt.sect.world.dimension.geography;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmSettings;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan.Site;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

import java.util.*;

/**
 * Deterministic Poisson disk sampling by Matérn type-II thinning, with nearest-center Voronoi plates.
 */
final class ContinentPlates {
    private static final double POISSON_STOP = Math.exp(-1);
    private static final double MAX_PLATE_SCALE = 1.5;
    private final long seed;
    private final CultivationRealmSettings settings;
    private final Center origin;
    private final int cellSize, maxReach, minDistance, oceanGap, worldCell;
    private final Cache<Long, List<Candidate>> proposals = CacheBuilder.newBuilder().maximumSize(4096).build();
    private final Cache<Long, Optional<Center>> accepted = CacheBuilder.newBuilder().maximumSize(2048).build();
    private final Cache<Long, Site> sites = CacheBuilder.newBuilder().maximumSize(2048).build();

    ContinentPlates(long seed, CultivationRealmSettings settings, Center origin) {
        this.seed = seed;
        this.settings = settings;
        this.origin = origin;
        this.oceanGap = Math.max(1, settings.minOceanGap());
        this.maxReach = CultivationRealmPlan.reach(settings.landScale(settings.maxDomains())
                * (1 + settings.plateContinentInfluence() * (MAX_PLATE_SCALE - 1)));
        int minimumLandDistance = 2 * CultivationRealmPlan.reach(settings.landScale(settings.minDomains())) + this.oceanGap;
        // The coarse cells only index a uniform Poisson process. Their width bounds the rejection search.
        this.cellSize = Math.max(CultivationRealmSettings.MIN_CONTINENT_SPACING,
                Math.max(Math.ceilDiv(settings.continentSpacing(), 2), Math.ceilDiv(minimumLandDistance, 4)));
        // A cell's diagonal is shorter than the disk separation, so a cell ID identifies at most one accepted site.
        this.minDistance = Math.max(settings.continentSpacing(),
                Math.max(minimumLandDistance, (int) Math.ceil(Math.sqrt(2) * this.cellSize)));
        this.worldCell = this.cellAt(Level.MAX_LEVEL_SIZE);
    }

    int cellAt(int coordinate) {
        return (int) Math.floorDiv((long) coordinate + this.cellSize / 2, this.cellSize);
    }

    int cellsForReach() {
        return Math.ceilDiv(this.maxReach, this.cellSize);
    }

    long cellStart(int cell) {
        return (long) cell * this.cellSize - this.cellSize / 2;
    }

    int cellSize() {
        return this.cellSize;
    }

    @Nullable Site site(int gx, int gz) {
        Center center = this.centerInWorld(gx, gz);
        if (center == null) return null;
        return this.sites.asMap().computeIfAbsent(key(gx, gz), ignored -> this.sizeSite(center));
    }

    private @Nullable Center centerInWorld(int gx, int gz) {
        if (Math.abs((long) gx) > this.worldCell || Math.abs((long) gz) > this.worldCell) return null;
        if (gx == 0 && gz == 0) return this.origin;
        Center center = this.accepted.asMap().computeIfAbsent(key(gx, gz), ignored -> this.accept(gx, gz)).orElse(null);
        return center != null && Math.abs(center.x) < Level.MAX_LEVEL_SIZE
                && Math.abs(center.z) < Level.MAX_LEVEL_SIZE ? center : null;
    }

    private Optional<Center> accept(int gx, int gz) {
        int radius = Math.ceilDiv(this.minDistance, this.cellSize);
        for (Candidate candidate : this.proposals(gx, gz)) {
            boolean clear = true;
            search:
            for (int z = gz - radius; z <= gz + radius; z++) {
                for (int x = gx - radius; x <= gx + radius; x++) {
                    for (Candidate other : this.proposals(x, z)) {
                        if (other.precedes(candidate) && this.conflicts(candidate.center, other.center)) {
                            clear = false;
                            break search;
                        }
                    }
                }
            }
            if (clear) return Optional.of(candidate.center);
        }
        return Optional.empty();
    }

    private boolean conflicts(Center a, Center b) {
        return a.distanceSquared(b.x, b.z) < (long) this.minDistance * this.minDistance;
    }

    private List<Candidate> proposals(int gx, int gz) {
        if (gx == 0 && gz == 0) return List.of();
        long key = key(gx, gz);
        return this.proposals.asMap().computeIfAbsent(key, ignored -> {
            Random random = new Random(HashCommon.murmurHash3(this.seed ^ key ^ 0x84784cbc50fe8ce9L));
            int count = 0;
            // Independent Poisson(1) counts and uniform positions give a Poisson process across cell boundaries.
            for (double product = random.nextDouble(); product > POISSON_STOP; product *= random.nextDouble()) count++;
            if (count == 0) return List.of();
            ArrayList<Candidate> points = new ArrayList<>(count);
            long west = this.cellStart(gx), north = this.cellStart(gz);
            for (int i = 0; i < count; i++) {
                int domains = random.nextInt(this.settings.minDomains(), this.settings.maxDomains() + 1);
                Center point = new Center(gx, gz, west + random.nextInt(this.cellSize), north + random.nextInt(this.cellSize), domains);
                long priority = random.nextLong();
                if (!this.conflicts(point, this.origin)) points.add(new Candidate(point, priority, i));
            }
            return List.copyOf(points);
        });
    }

    record Center(int gridX, int gridZ, long x, long z, int baseDomains) {
        long distanceSquared(long x, long z) {
            long dx = x - this.x, dz = z - this.z;
            return dx * dx + dz * dz;
        }
    }

    private record Candidate(Center center, long priority, int index) {
        boolean precedes(Candidate other) {
            int order = Long.compareUnsigned(this.priority, other.priority);
            if (order == 0) order = compareCells(this.center, other.center);
            return order < 0 || (order == 0 && this.index < other.index);
        }
    }

    private static int compareCells(Center a, Center b) {
        int x = Integer.compare(a.gridX, b.gridX);
        return x != 0 ? x : Integer.compare(a.gridZ, b.gridZ);
    }

    private static long key(int gx, int gz) {
        return ((long) gx << 32) | Integer.toUnsignedLong(gz);
    }

    @Nullable Site nearest(int x, int z, @Nullable Site excluded) {
        if (Math.abs((long) x) >= Level.MAX_LEVEL_SIZE || Math.abs((long) z) >= Level.MAX_LEVEL_SIZE) return null;
        int gx = this.cellAt(x), gz = this.cellAt(z);
        Center closest = null;
        long bestDistance = Long.MAX_VALUE;
        for (int radius = 0, last = this.lastRing(gx, gz); radius <= last; radius++) {
            for (Center center : this.centersInRing(gx, gz, radius)) {
                if (excluded != null && center.gridX == excluded.gridX() && center.gridZ == excluded.gridZ()) continue;
                long distance = center.distanceSquared(x, z);
                if (closest == null || distance < bestDistance || (distance == bestDistance && compareCells(center, closest) < 0)) {
                    closest = center;
                    bestDistance = distance;
                }
            }
            long outside = this.unsearchedDistance(gx, gz, x, z, radius);
            if (bestDistance < outside * outside) break;
        }
        return closest == null ? null : this.site(closest.gridX, closest.gridZ);
    }

    PlateCartography.Region chart(int x, int z) {
        int reach = PlateCartography.REACH_IN_PLATE_SPACINGS * this.minDistance;
        int limit = Level.MAX_LEVEL_SIZE;
        double left = Math.max(-limit, x - reach), right = Math.min(limit, x + reach);
        double top = Math.max(-limit, z - reach), bottom = Math.min(limit, z + reach);
        Site owner = this.nearest(x, z, null);
        if (owner == null) return new PlateCartography.Region(reach, List.of(), List.of());
        // For any point in the chart, a center beyond this radius is farther away than the player's owner.
        double radius = Math.hypot(owner.centerX() - x, owner.centerZ() - z) + 2 * Math.sqrt(2) * reach;
        int rings = Math.ceilDiv((int) Math.ceil(radius), this.cellSize);
        int gx = this.cellAt(x), gz = this.cellAt(z);
        ArrayList<Center> centers = new ArrayList<>();
        for (int ring = 0; ring <= rings; ring++)
            for (Center center : this.centersInRing(gx, gz, ring))
                if (center.distanceSquared(x, z) <= radius * radius) centers.add(center);

        ArrayList<Site> sites = new ArrayList<>();
        LinkedHashSet<PlateCartography.Edge> edges = new LinkedHashSet<>();
        for (Center center : centers) {
            List<Vertex> polygon = List.of(new Vertex(left - center.x, top - center.z), new Vertex(right - center.x, top - center.z),
                    new Vertex(right - center.x, bottom - center.z), new Vertex(left - center.x, bottom - center.z));
            for (Center other : centers) {
                if (other == center) continue;
                double dx = other.x - center.x, dz = other.z - center.z;
                polygon = clip(polygon, dx, dz, (dx * dx + dz * dz) * 0.5);
                if (polygon.isEmpty()) break;
            }
            if (polygon.isEmpty()) continue;
            sites.add(this.site(center.gridX, center.gridZ));
            Vertex previous = polygon.getLast();
            for (Vertex vertex : polygon) {
                int ax = (int) Math.round(center.x + previous.x), az = (int) Math.round(center.z + previous.z);
                int bx = (int) Math.round(center.x + vertex.x), bz = (int) Math.round(center.z + vertex.z);
                previous = vertex;
                if ((ax == bx && (ax == left || ax == right)) || (az == bz && (az == top || az == bottom))) continue;
                if (ax == bx && az == bz) continue;
                edges.add(ax < bx || ax == bx && az < bz ? new PlateCartography.Edge(ax, az, bx, bz)
                        : new PlateCartography.Edge(bx, bz, ax, az));
            }
        }
        return new PlateCartography.Region(reach, List.copyOf(sites), List.copyOf(edges));
    }

    private Site sizeSite(Center center) {
        long limit = Level.MAX_LEVEL_SIZE;
        List<Vertex> polygon = List.of(new Vertex(-limit - center.x, -limit - center.z), new Vertex(limit - center.x, -limit - center.z),
                new Vertex(limit - center.x, limit - center.z), new Vertex(-limit - center.x, limit - center.z));
        double nearestSquared = Double.POSITIVE_INFINITY;
        for (int radius = 1, last = this.lastRing(center.gridX, center.gridZ); radius <= last; radius++) {
            for (Center other : this.centersInRing(center.gridX, center.gridZ, radius)) {
                double dx = other.x - center.x, dz = other.z - center.z;
                double distanceSquared = dx * dx + dz * dz;
                nearestSquared = Math.min(nearestSquared, distanceSquared);
                polygon = clip(polygon, dx, dz, distanceSquared * 0.5);
            }
            double boundSquared = 0;
            for (Vertex p : polygon) boundSquared = Math.max(boundSquared, p.x * p.x + p.z * p.z);
            // A center farther than twice the farthest vertex cannot move any plate edge.
            double outside = this.unsearchedDistance(center.gridX, center.gridZ, center.x, center.z, radius);
            if (outside * outside > Math.max(nearestSquared, 4 * boundSquared)) break;
        }

        double twiceArea = 0;
        Vertex previous = polygon.getLast();
        for (Vertex p : polygon) {
            twiceArea += previous.x * p.z - previous.z * p.x;
            previous = p;
        }
        // Compare the length scale of this plate to the mean area of a saturated Matérn II process.
        double plateScale = Math.clamp(Math.sqrt(twiceArea / (2 * Math.PI)) / this.minDistance, 0.5, MAX_PLATE_SCALE);
        double relativeSize = plateScale - 1;
        int domainRange = this.settings.maxDomains() - this.settings.minDomains();
        int domains = Math.clamp(center.baseDomains + (int) Math.round(domainRange * relativeSize * this.settings.plateDomainInfluence()),
                this.settings.minDomains(), this.settings.maxDomains());
        double plateMultiplier = 1 + relativeSize * this.settings.plateContinentInfluence();
        int maxReach = (int) Math.floor((Math.sqrt(nearestSquared) - this.oceanGap) / 2);
        double availableScale = (maxReach - CultivationRealmPlan.ISLAND_BELT) / (double) CultivationRealmPlan.MAINLAND_LIMIT;
        double fit = Math.min(1, availableScale / (this.settings.landScale(domains) * plateMultiplier));
        // Reduce the count where the nearest plate edge squeezes the mainland, preserving more area per domain.
        int excess = domains - Math.max(this.settings.minDomains(), (int) Math.floor(domains * fit * fit));
        domains -= (int) Math.round(excess * this.settings.plateDomainInfluence());
        double landScale = Math.min(availableScale, this.settings.landScale(domains) * plateMultiplier);
        int reach = Math.min(maxReach, CultivationRealmPlan.reach(landScale));
        return new Site(center.gridX, center.gridZ, center.x, center.z, domains, reach, landScale);
    }

    private record Vertex(double x, double z) {
    }

    private static List<Vertex> clip(List<Vertex> polygon, double dx, double dz, double bisector) {
        ArrayList<Vertex> clipped = new ArrayList<>(polygon.size() + 1);
        Vertex previous = polygon.getLast();
        double before = previous.x * dx + previous.z * dz - bisector;
        for (Vertex p : polygon) {
            double after = p.x * dx + p.z * dz - bisector;
            if ((before > 0) != (after > 0)) {
                double t = before / (before - after);
                clipped.add(new Vertex(previous.x + t * (p.x - previous.x), previous.z + t * (p.z - previous.z)));
            }
            if (after <= 0) clipped.add(p);
            previous = p;
            before = after;
        }
        return clipped;
    }

    private int lastRing(int gx, int gz) {
        return this.worldCell + Math.max(Math.abs(gx), Math.abs(gz));
    }

    private long unsearchedDistance(int gx, int gz, long x, long z, int radius) {
        return Math.min(Math.min(x - this.cellStart(gx - radius) + 1, this.cellStart(gx + radius + 1) - x),
                Math.min(z - this.cellStart(gz - radius) + 1, this.cellStart(gz + radius + 1) - z));
    }

    private List<Center> centersInRing(int gx, int gz, int radius) {
        ArrayList<Center> centers = new ArrayList<>();
        int west = Math.max(-this.worldCell, gx - radius), east = Math.min(this.worldCell, gx + radius);
        int north = Math.max(-this.worldCell, gz - radius), south = Math.min(this.worldCell, gz + radius);
        for (int row = north; row <= south; row++) {
            boolean edge = row == gz - radius || row == gz + radius;
            int stride = edge ? 1 : Math.max(1, east - west);
            for (int col = west; col <= east; col += stride) {
                if (!edge && col != gx - radius && col != gx + radius) continue;
                Center center = this.centerInWorld(col, row);
                if (center != null) centers.add(center);
            }
        }
        return centers;
    }
}
