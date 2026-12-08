package com.iafenvoy.mxt.sect.world.dimension.geography;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.world.level.ChunkPos;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;

import static com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan.SEA;
import static com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan.smooth;

/**
 * Terrain and surface water share these profiles. DomainGrid uses the coarse main river.
 */
final class CultivationWaters {
    private static final int STREAM_CELL = 128, STREAM_MARGIN = 42;
    private static final int POND_CELL = 1664, POND_MARGIN = 236;
    private static final double SPRING_BANK_END = 1.85;
    private static final int MOUTH_APPROACH = 144, MOUTH_TAPER_START = 224, MOUTH_REACH = 384;
    private static final double MOUTH_DEPTH = 12.5;
    static final int MAX_RIVER_LEVEL = SEA + 16;
    private final CultivationRealmPlan.Continent land;
    private final long seed;
    private final double head, outlet;
    private final int outletLevel, headLevel;
    private final boolean hasMainSpring;
    private final List<Tributary> streams;
    private final List<Pond> springs;
    private final Long2ObjectOpenHashMap<List<Segment>> streamIndex = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<List<Pond>> springIndex = new Long2ObjectOpenHashMap<>();
    private final Cache<Long, Optional<Pond>> ponds = CacheBuilder.newBuilder().maximumSize(4096).build();

    CultivationWaters(CultivationRealmPlan.Continent land, long seed) {
        this.land = land;
        this.seed = seed;
        this.head = this.findHead();
        this.outlet = this.findOutlet();
        Point mouth = land.riverPoint(this.outlet, land.channel(this.outlet));
        this.outletLevel = land.mainland.isLake((int) Math.round(mouth.x), (int) Math.round(mouth.z)) ? CultivationRealmPlan.INLAND_LAKE_LEVEL : SEA;
        Point source = land.riverPoint(this.head, land.channel(this.head));
        this.hasMainSpring = land.coast(source.x, source.z) >= 64;
        this.headLevel = this.hasMainSpring ? this.springLevel(source, 31, this.outletLevel, SEA + 12) : this.outletLevel;
        this.streams = this.placeStreams(new Random(seed));
        ArrayList<Pond> springs = new ArrayList<>();
        if (this.hasMainSpring) springs.add(spring(source, this.headLevel, 31, land.phase));
        for (Tributary stream : this.streams) {
            List<Point> points = stream.points();
            springs.add(spring(points.getLast(), stream.sourceLevel(), 13, land.phase + points.getLast().x / 121));
            for (int i = 1; i < points.size(); i++)
                this.index(new Segment(points.get(i - 1), points.get(i), i - 1, points.size() - 1,
                        stream.mouthLevel(), stream.sourceLevel()));
        }
        for (Pond spring : springs) {
            int reach = (int) Math.ceil(spring.reach());
            for (int z = Math.floorDiv(spring.z - reach, STREAM_CELL); z <= Math.floorDiv(spring.z + reach, STREAM_CELL); z++)
                for (int x = Math.floorDiv(spring.x - reach, STREAM_CELL); x <= Math.floorDiv(spring.x + reach, STREAM_CELL); x++)
                    this.springIndex.computeIfAbsent(ChunkPos.pack(x, z), _ -> new ArrayList<>()).add(spring);
        }
        this.springs = List.copyOf(springs);
    }

    record Point(double x, double z) {
    }

    record Tributary(List<Point> points, int mouthLevel, int sourceLevel) {
    }

    enum Kind {
        RIVER, SPRING, LAKE
    }

    record Profile(double bed, double blend, int level, Kind kind, boolean wet, boolean seal) {
        double floor(double ground) {
            double shaped = this.bed + (ground - this.bed) * this.blend;
            return this.seal && !this.wet ? Math.max(shaped, this.level - 1) : shaped;
        }

        boolean pool() {
            return this.kind != Kind.RIVER;
        }

        CultivationRealmPlan.WaterColumn blocks() {
            return new CultivationRealmPlan.WaterColumn(this.wet ? (int) Math.ceil(this.bed + .5) : this.level, this.level);
        }
    }

    private record Segment(Point from, Point to, int index, int count, int mouthLevel, int sourceLevel) {
        double projection(int x, int z) {
            double dx = this.to.x - this.from.x, dz = this.to.z - this.from.z;
            return Math.clamp(((x - this.from.x) * dx + (z - this.from.z) * dz) / (dx * dx + dz * dz), 0, 1);
        }

        double distanceSquared(int x, int z, double t) {
            double dx = this.to.x - this.from.x, dz = this.to.z - this.from.z;
            double ix = x - (this.from.x + t * dx), iz = z - (this.from.z + t * dz);
            return ix * ix + iz * iz;
        }

        int level(double progress) {
            return this.mouthLevel + (int) Math.floor((this.sourceLevel - this.mouthLevel) * smooth((progress - .08) / .89));
        }
    }

    record Pond(int x, int z, double major, double minor, double cos, double sin, double phase, int level,
                double depth, Kind kind) {
        double reach() {
            return this.major * (this.kind == Kind.SPRING ? 1.195 * SPRING_BANK_END : 1.62);
        }

        double distance(int blockX, int blockZ) {
            double dx = blockX - this.x, dz = blockZ - this.z;
            double reach = this.reach();
            if (Math.abs(dx) > reach || Math.abs(dz) > reach) return Double.POSITIVE_INFINITY;
            double u = (dx * this.cos + dz * this.sin) / this.major, v = (dz * this.cos - dx * this.sin) / this.minor;
            double angle = Math.atan2(v, u);
            return Math.hypot(u, v) / rim(angle, this.phase);
        }

        Profile profile(double distance) {
            double bed = this.level - 2.25 - this.depth;
            double shore = this.level + 1.5;
            if (distance <= 1)
                return new Profile(bed + (this.level - 1.5 - bed) * smooth((distance - .28) / .72), 0, this.level, this.kind, true, true);
            if (this.kind == Kind.SPRING)
                return new Profile(this.level - 1 + 2.5 * smooth((distance - 1) / .42),
                        smooth((distance - 1) / (SPRING_BANK_END - 1)), this.level, this.kind, false, distance < 1.18);
            if (distance < 1.18)
                return new Profile(this.level - .75 + 2.25 * smooth((distance - 1) / .18), 0, this.level, this.kind, false, true);
            return new Profile(shore, smooth((distance - 1.18) / .17), this.level, this.kind, false, false);
        }

        Profile meetRiver(double distance, @Nullable Profile river) {
            Profile spring = this.profile(distance);
            if (river == null) return spring;
            if (river.wet) {
                if (!spring.wet) return river;
                // Let the channel carry its depth through the rim, with the source pool cut into the same bed.
                double channelBed = spring.level + (river.bed - river.level);
                return new Profile(Math.min(spring.bed, channelBed), 0, spring.level, Kind.SPRING, true, true);
            }
            if (spring.wet) return spring;

            // Near the channel's edge, its low bank keeps the outlet open. Farther away the pool's rim takes over.
            double springWeight = (1 - spring.blend) * smooth((river.bed - river.level + 1) / 2.5);
            double riverWeight = (1 - springWeight) * (1 - river.blend);
            double shaped = springWeight + riverWeight;
            double bed = (springWeight * spring.bed + riverWeight * river.bed) / shaped;
            boolean seal = spring.seal || river.seal;
            int level = spring.seal && river.seal ? Math.max(spring.level, river.level) : spring.seal ? spring.level : river.level;
            return new Profile(bed, 1 - shaped, level, spring.seal ? Kind.SPRING : Kind.RIVER, false, seal);
        }
    }

    private static double rim(double angle, double phase) {
        return 1 + .13 * Math.sin(3 * angle + phase) + .065 * Math.cos(5 * angle - phase);
    }

    List<Tributary> streams() {
        return this.streams;
    }

    List<Point> mainStream() {
        int steps = Math.max(1, (int) Math.ceil((this.outlet - this.head) / 24));
        ArrayList<Point> points = new ArrayList<>(steps + 1);
        for (int i = 0; i <= steps; i++) {
            double u = this.head + (this.outlet - this.head) * i / steps;
            points.add(this.land.riverPoint(u, this.land.channel(u)));
        }
        return points;
    }

    private static Pond spring(Point point, int level, int radius, double phase) {
        return new Pond((int) Math.round(point.x), (int) Math.round(point.z), radius, radius * .94,
                Math.cos(phase), Math.sin(phase), phase, level, radius > 20 ? 4 : 2.8, Kind.SPRING);
    }

    private double findHead() {
        double original = this.land.riverHead();
        for (double u = original; u <= this.land.site.reach(); u += 64) {
            Point source = this.land.riverPoint(u, this.land.channel(u));
            if (this.land.coast(source.x, source.z) >= 64) return u;
        }
        return original;
    }

    private double findOutlet() {
        double u = this.head;
        while (u < this.land.site.reach()) {
            double next = u + 48;
            Point point = this.land.riverPoint(next, this.land.channel(next));
            if (this.land.coast(point.x, point.z) < 0) {
                for (int i = 0; i < 8; i++) {
                    double mid = (u + next) * .5;
                    Point query = this.land.riverPoint(mid, this.land.channel(mid));
                    if (this.land.coast(query.x, query.z) < 0) next = mid;
                    else u = mid;
                }
                return next + 2;
            }
            u = next;
        }
        return u;
    }

    private int mainLevel(double u) {
        return this.outletLevel + (int) Math.round((this.headLevel - this.outletLevel) * (1 - smooth((u - this.head) / (this.outlet - this.head))));
    }

    private int springLevel(Point point, int radius, int downstream, int maximum) {
        int x = (int) Math.round(point.x), z = (int) Math.round(point.z);
        int reach = (int) Math.ceil(radius * 1.25);
        double rim = Math.min(Math.min(this.land.naturalFloor(x - reach, z), this.land.naturalFloor(x + reach, z)),
                Math.min(this.land.naturalFloor(x, z - reach), this.land.naturalFloor(x, z + reach)));
        return Math.clamp((int) Math.floor(rim) - 1, downstream, maximum);
    }

    private List<Tributary> placeStreams(Random random) {
        ArrayList<Tributary> result = new ArrayList<>();
        double spacing = Math.clamp(1050 * this.land.size, 580, 1500);
        double end = this.land.site.reach();
        int direction = random.nextBoolean() ? 1 : -1;
        for (double station = -3150 * this.land.size; station < end; station += spacing) {
            double u = station + random.nextDouble() * spacing * .48;
            double v = this.land.channel(u);
            Point mouth = this.land.riverPoint(u, v);
            direction = -direction;
            if (!this.validStreamPoint(mouth) || u <= this.head || u >= this.outlet) continue;
            double span = random.nextDouble(420, 1150);
            double bend = random.nextDouble(-95, 95), wiggle = random.nextDouble(16, 55);
            int side = random.nextDouble() < .22 ? -direction : direction;
            for (double length = span; length >= 320; length *= .72) {
                int steps = Math.ceilDiv((int) length, 22);
                ArrayList<Point> points = new ArrayList<>(steps + 1);
                points.add(mouth);
                for (int i = 1; i <= steps; i++) {
                    double t = i / (double) steps;
                    double upstream = u - length * (.44 * t + .20 * t * t) + bend * Math.sin(Math.PI * t);
                    double across = v + side * (length * (.35 * t + .51 * t * t) + wiggle * Math.sin(2 * Math.PI * t));
                    Point point = this.land.riverPoint(upstream, across);
                    if (!this.validStreamPoint(point)) break;
                    points.add(point);
                }
                if (points.size() == steps + 1 && Math.abs(this.land.river(points.getLast().x, points.getLast().z)) > 120) {
                    int mouthLevel = this.mainLevel(u);
                    int rise = 4 + (int) length / 300;
                    int level = this.springLevel(points.getLast(), 13, mouthLevel, Math.min(MAX_RIVER_LEVEL, mouthLevel + rise));
                    result.add(new Tributary(List.copyOf(points), mouthLevel, level));
                    break;
                }
            }
        }
        return List.copyOf(result);
    }

    private boolean validStreamPoint(Point point) {
        return this.land.coast(point.x, point.z) >= 90 && this.land.ridge(point.x, point.z) <= 32;
    }

    private void index(Segment segment) {
        int minX = Math.floorDiv((int) Math.floor(Math.min(segment.from.x, segment.to.x)) - STREAM_MARGIN, STREAM_CELL);
        int maxX = Math.floorDiv((int) Math.ceil(Math.max(segment.from.x, segment.to.x)) + STREAM_MARGIN, STREAM_CELL);
        int minZ = Math.floorDiv((int) Math.floor(Math.min(segment.from.z, segment.to.z)) - STREAM_MARGIN, STREAM_CELL);
        int maxZ = Math.floorDiv((int) Math.ceil(Math.max(segment.from.z, segment.to.z)) + STREAM_MARGIN, STREAM_CELL);
        for (int z = minZ; z <= maxZ; z++)
            for (int x = minX; x <= maxX; x++)
                this.streamIndex.computeIfAbsent(ChunkPos.pack(x, z), _ -> new ArrayList<>()).add(segment);
    }

    @Nullable Profile at(int x, int z, double coast) {
        long cell = ChunkPos.pack(Math.floorDiv(x, STREAM_CELL), Math.floorDiv(z, STREAM_CELL));
        List<Pond> nearbySprings = this.springIndex.get(cell);
        Pond spring = null;
        double springDistance = SPRING_BANK_END;
        if (nearbySprings != null)
            for (Pond pond : nearbySprings) {
                double distance = pond.distance(x, z);
                if (distance < springDistance) {
                    spring = pond;
                    springDistance = distance;
                }
            }
        Profile main = this.mainChannel(x, z);
        if (main != null && main.wet) return spring == null ? main : spring.meetRiver(springDistance, main);
        Profile stream = this.tributary(x, z, cell);
        if (stream != null && stream.wet) return spring == null ? stream : spring.meetRiver(springDistance, stream);
        Profile bank = riverBank(main, stream);
        if (spring != null) return spring.meetRiver(springDistance, bank);
        if (bank != null && bank.seal) return bank;
        if (coast >= 400) {
            Pond pond = this.pondAt(x, z);
            if (pond != null) {
                double distance = pond.distance(x, z);
                if (distance < 1.35) return pond.profile(distance);
            }
        }
        return bank;
    }

    private static @Nullable Profile riverBank(@Nullable Profile main, @Nullable Profile stream) {
        if (main == null) return stream;
        if (stream == null) return main;
        if (main.seal || stream.seal) return main.seal && (!stream.seal || main.level >= stream.level) ? main : stream;
        return stream.blend < main.blend ? stream : main;
    }

    private @Nullable Profile mainChannel(int x, int z) {
        if (Math.abs(this.land.river(x, z)) > 232) return null;
        double u = this.land.riverStation(x, z);
        if (u < this.head && !this.hasMainSpring || u > this.outlet + 48) return null;
        double station = Math.clamp(u, this.head, this.outlet);
        double distance = Math.hypot(u - station, this.land.riverLateral(x, z) - this.land.channel(station));
        return channel(distance, this.mainWidth(station), this.mainDepth(station),
                this.land.localRelief.riverBankWidth(x, z), this.mainLevel(station));
    }

    private double mainWidth(double station) {
        return 21 + 6 * Math.sin(station / 450 + this.land.phase) + 3 * Math.cos(station / 135);
    }

    private double mainDepth(double station) {
        double depth = 6.5 + 1.6 * Math.sin(station / 300 - this.land.phase) + .9 * Math.cos(station / 82);
        if (this.outletLevel != SEA) return depth;
        return depth + (MOUTH_DEPTH - depth) * smooth(1 + (station - this.outlet) / MOUTH_APPROACH);
    }

    double estuaryFloor(int x, int z, double coast, double shelfWidth, double shelf) {
        if (this.outletLevel != SEA) return shelf;
        double station = this.land.riverStation(x, z);
        double downstream = station - this.outlet;
        if (downstream <= -MOUTH_APPROACH || downstream >= MOUTH_REACH) return shelf;
        double distance = Math.abs(this.land.riverLateral(x, z) - this.land.channel(station));
        // Keep the banks shallow beside the mouth before they descend to the offshore shelf.
        double shoal = SEA - 2.5 - 11 * smooth(-coast / shelfWidth);
        double apron = smooth((downstream + MOUTH_APPROACH) / MOUTH_APPROACH) * (1 - smooth((downstream - 112) / 144))
                * (1 - smooth((distance - 72) / 72)) * smooth((coast + shelfWidth) / 40);
        shelf += Math.max(0, shoal - shelf) * apron;
        double mouth = smooth(downstream / 160);
        double width = this.mainWidth(Math.min(station, this.outlet)) * (1 + .5 * mouth);
        if (distance >= width) return shelf;
        double depth = this.mainDepth(Math.min(station, this.outlet)) + mouth;
        double bed = channelBed(distance, width, depth, SEA);
        double blend = 1 - smooth((downstream - MOUTH_TAPER_START) / (MOUTH_REACH - MOUTH_TAPER_START));
        return shelf - Math.max(0, shelf - bed) * blend;
    }

    private @Nullable Profile tributary(int x, int z, long cell) {
        List<Segment> nearby = this.streamIndex.get(cell);
        if (nearby == null) return null;
        Profile best = null;
        double nearest = Double.POSITIVE_INFINITY;
        for (Segment segment : nearby) {
            double t = segment.projection(x, z);
            double square = segment.distanceSquared(x, z, t);
            if (square >= nearest || square >= STREAM_MARGIN * STREAM_MARGIN) continue;
            double progress = (segment.index + t) / segment.count;
            Profile profile = channel(Math.sqrt(square), 11 - 6.5 * progress, 4.7 - 2.5 * progress, 24,
                    segment.level(progress));
            if (profile != null) {
                best = profile;
                nearest = square;
            }
        }
        return best;
    }

    private static @Nullable Profile channel(double distance, double width, double depth, double bank, int level) {
        double shore = distance - width;
        if (shore >= bank) return null;
        if (shore <= 0)
            return new Profile(channelBed(distance, width, depth, level), 0, level, Kind.RIVER, true, true);
        return new Profile(level - 1 + 4 * smooth(shore / 18), smooth(shore / bank), level, Kind.RIVER, false, shore < 5);
    }

    private static double channelBed(double distance, double width, double depth, int level) {
        return level - 1.5 - (depth - 1.5) * (1 - smooth(distance / width));
    }

    private boolean streamNear(int x, int z, double radius) {
        int minX = Math.floorDiv(x - (int) Math.ceil(radius), STREAM_CELL);
        int maxX = Math.floorDiv(x + (int) Math.ceil(radius), STREAM_CELL);
        int minZ = Math.floorDiv(z - (int) Math.ceil(radius), STREAM_CELL);
        int maxZ = Math.floorDiv(z + (int) Math.ceil(radius), STREAM_CELL);
        for (int cellZ = minZ; cellZ <= maxZ; cellZ++)
            for (int cellX = minX; cellX <= maxX; cellX++) {
                List<Segment> nearby = this.streamIndex.get(ChunkPos.pack(cellX, cellZ));
                if (nearby != null)
                    for (Segment segment : nearby)
                        if (segment.distanceSquared(x, z, segment.projection(x, z)) <= radius * radius) return true;
            }
        return false;
    }

    @Nullable Pond pondAt(int x, int z) {
        int cellX = Math.floorDiv(x, POND_CELL), cellZ = Math.floorDiv(z, POND_CELL);
        if (Math.floorMod(x, POND_CELL) < POND_MARGIN || Math.floorMod(x, POND_CELL) >= POND_CELL - POND_MARGIN
                || Math.floorMod(z, POND_CELL) < POND_MARGIN || Math.floorMod(z, POND_CELL) >= POND_CELL - POND_MARGIN)
            return null;
        return this.pond(cellX, cellZ);
    }

    List<Pond> chartPonds() {
        int extent = Math.ceilDiv(this.land.site.reach(), POND_CELL);
        List<Pond> result = new ArrayList<>(this.springs);
        for (int z = -extent; z < extent; z++)
            for (int x = -extent; x < extent; x++) {
                Pond pond = this.pond(x, z);
                if (pond != null) result.add(pond);
            }
        return result;
    }

    private @Nullable Pond pond(int x, int z) {
        return this.ponds.asMap().computeIfAbsent(ChunkPos.pack(x, z), key -> Optional.ofNullable(this.placePond(x, z, new Random(HashCommon.murmurHash3(key ^ this.seed ^ 0x706F6E6473L))))).orElse(null);
    }

    private @Nullable Pond placePond(int cellX, int cellZ, Random random) {
        if (random.nextDouble() >= .48) return null;
        int x = cellX * POND_CELL + random.nextInt(2 * POND_MARGIN, POND_CELL - 2 * POND_MARGIN);
        int z = cellZ * POND_CELL + random.nextInt(2 * POND_MARGIN, POND_CELL - 2 * POND_MARGIN);
        double major = random.nextDouble(48, 140), minor = major * random.nextDouble(.53, .90);
        double rimRadius = 1.62 * major;
        if (this.land.coast(x, z) < 400 + major || Math.abs(this.land.river(x, z)) < 255 + rimRadius || this.land.ridge(x, z) > 25 || this.streamNear(x, z, rimRadius + STREAM_MARGIN))
            return null;
        double angle = random.nextDouble() * Math.TAU, phase = random.nextDouble() * Math.TAU;
        double cos = Math.cos(angle), sin = Math.sin(angle);
        double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < 16; i++) {
            double a = Math.TAU * i / 16;
            double bank = 1.12 * rim(a, phase);
            double u = major * bank * Math.cos(a), v = minor * bank * Math.sin(a);
            int bx = x + (int) Math.round(u * cos - v * sin), bz = z + (int) Math.round(u * sin + v * cos);
            double floor = this.land.naturalFloor(bx, bz);
            low = Math.min(low, floor);
            high = Math.max(high, floor);
        }
        int level = (int) Math.floor(low) - 2;
        double center = this.land.naturalFloor(x, z);
        if (level <= SEA + 3 || level > CultivationRealmPlan.MAX_LAKE_LEVEL || high - low > 13 || Math.abs(center - low) > 11)
            return null;
        return new Pond(x, z, major, minor, cos, sin, phase, level, random.nextDouble(3.5, 7), Kind.LAKE);
    }
}
