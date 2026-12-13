package com.iafenvoy.mxt.sect.world.dimension.geography;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.world.dimension.geography.RiverDrainage.Outlet;
import com.iafenvoy.mxt.sect.world.dimension.geography.RiverDrainage.Point;
import com.iafenvoy.mxt.sect.world.dimension.geography.RiverDrainage.Segment;
import com.iafenvoy.mxt.sect.world.dimension.geography.RiverDrainage.Station;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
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
 * The atlas, terrain and placed water all sample the same river network.
 */
final class CultivationWaters {
    private static final int STREAM_CELL = 128, STREAM_MARGIN = 124;
    private static final int POND_CELL = 1664, POND_MARGIN = 236;
    private static final double SPRING_BANK_END = 1.85;
    private static final int MOUTH_APPROACH = 144, MOUTH_REACH = 152;
    private static final double MOUTH_DEPTH = 12.5;
    private final CultivationRealmPlan.Continent land;
    private final long seed;
    final RiverDrainage.Network network;
    private final List<Pond> springs;
    private final Long2ObjectMap<List<Segment>> streamIndex = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectMap<List<Pond>> springIndex = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectMap<List<Outlet>> outletIndex = new Long2ObjectOpenHashMap<>();
    private final Cache<Long, Optional<Pond>> ponds = CacheBuilder.newBuilder().maximumSize(4096).build();

    CultivationWaters(CultivationRealmPlan.Continent land, long seed, RiverDrainage.Network network) {
        this.land = land;
        this.seed = seed;
        this.network = network;
        RiverDrainage.fitLevels(network, land);
        for (Segment segment : this.network.segments())
            index(this.streamIndex, segment, segment.low().point, segment.high().point, STREAM_MARGIN);
        for (Outlet outlet : this.network.outlets()) {
            if (outlet.level() != SEA) continue;
            Point p = outlet.shore();
            index(this.outletIndex, outlet, p, new Point(p.x() + outlet.dx() * MOUTH_REACH, p.z() + outlet.dz() * MOUTH_REACH), 96);
        }
        ArrayList<Pond> springs = new ArrayList<>();
        for (Station source : this.network.springs()) {
            Point p = source.point;
            double phase = land.phase + p.x() / 121;
            Pond spring = new Pond((int) Math.round(p.x()), (int) Math.round(p.z()), 11, 10,
                    Math.cos(phase), Math.sin(phase), phase, source.level, 2.4, Kind.SPRING);
            index(this.springIndex, spring, p, p, 96);
            springs.add(spring);
        }
        this.springs = List.copyOf(springs);
    }

    private static <T> void index(Long2ObjectMap<List<T>> buckets, T value, Point a, Point b, double margin) {
        int left = (int) Math.floor((Math.min(a.x(), b.x()) - margin) / STREAM_CELL);
        int right = (int) Math.floor((Math.max(a.x(), b.x()) + margin) / STREAM_CELL);
        int top = (int) Math.floor((Math.min(a.z(), b.z()) - margin) / STREAM_CELL);
        int bottom = (int) Math.floor((Math.max(a.z(), b.z()) + margin) / STREAM_CELL);
        for (int z = top; z <= bottom; z++)
            for (int x = left; x <= right; x++)
                buckets.computeIfAbsent(ChunkPos.pack(x, z), _ -> new ArrayList<>()).add(value);
    }

    private static double rim(double angle, double phase) {
        return 1 + .13 * Math.sin(3 * angle + phase) + .065 * Math.cos(5 * angle - phase);
    }

    double foothillWeight(int x, int z) {
        List<Pond> nearby = this.springIndex.get(ChunkPos.pack(Math.floorDiv(x, STREAM_CELL), Math.floorDiv(z, STREAM_CELL)));
        if (nearby == null) return 1;
        double distance = 96;
        for (Pond spring : nearby) distance = Math.min(distance, Math.hypot(x - spring.x(), z - spring.z()));
        return smooth((distance - 40) / 56);
    }

    @Nullable Profile riverProfile(int x, int z) {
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
        Profile channel = this.channel(x, z, cell);
        return spring == null ? channel : spring.meetRiver(springDistance, channel);
    }

    @Nullable Profile at(int x, int z, double coast) {
        Profile bank = this.riverProfile(x, z);
        if (bank != null && (bank.seal || bank.kind == Kind.SPRING)) return bank;
        if (coast >= 400) {
            Pond pond = this.pondAt(x, z);
            if (pond != null) {
                double distance = pond.distance(x, z);
                if (distance < 1.35) return pond.profile(distance);
            }
        }
        return bank;
    }

    double estuaryFloor(int x, int z, double shelfWeight, double shelf) {
        List<Outlet> nearby = this.outletIndex.get(ChunkPos.pack(Math.floorDiv(x, STREAM_CELL), Math.floorDiv(z, STREAM_CELL)));
        if (nearby == null) return shelf;
        double floor = shelf;
        for (Outlet mouth : nearby) {
            double dx = x - mouth.shore().x(), dz = z - mouth.shore().z();
            double along = dx * mouth.dx() + dz * mouth.dz();
            if (along < -18 || along >= MOUTH_REACH) continue;
            double across = Math.abs(dx * mouth.dz() - dz * mouth.dx());
            double width = mouth.width() + 36 * smooth(along / MOUTH_REACH);
            if (across >= width) continue;
            double alongWeight = smooth((along + 18) / 18) * (1 - smooth((along - 30) / (MOUTH_REACH - 30)));
            double depth = MOUTH_DEPTH - 3 * smooth(along / MOUTH_REACH);
            double bed = channelBed(across, width, depth, SEA);
            // Cut a widening fan only where the shelf is shallower than the river mouth.
            // When the shelf itself is deeper, it continues beneath the outlet.
            double acrossWeight = 1 - smooth((across - width * .45) / (width * .55));
            floor = Math.min(floor, shelf - Math.max(0, shelf - bed) * alongWeight * acrossWeight * shelfWeight);
        }
        return floor;
    }

    private @Nullable Profile channel(int x, int z, long cell) {
        List<Segment> nearby = this.streamIndex.get(cell);
        if (nearby == null) return null;
        Segment best = null;
        double nearest = Double.POSITIVE_INFINITY, at = 0, width = 0, distance = 0;
        for (Segment segment : nearby) {
            double t = segment.projection(x, z);
            double d = segment.distance(x, z, t);
            double w = segment.low().width + t * (segment.high().width - segment.low().width);
            double relative = d / w;
            if (relative < nearest && d < w + 96) {
                best = segment;
                nearest = relative;
                at = t;
                width = w;
                distance = d;
            }
        }
        if (best == null) return null;
        int low = best.low().level, high = best.high().level;
        double shore = distance - width;
        boolean waterfall = best.waterfall();
        double axial = (at - .5) * best.length();
        // The central lip cuts back into the slope. The outside of the lip stays forward
        // and keeps rock on both sides while the apron stays open downstream.
        double fall = waterfall ? axial - Math.min(2.75, best.length() * .18) * (1 - smooth(distance / width)) : 0;
        int level = waterfall ? (fall < 0 ? low : high) : (int) Math.round(low + at * (high - low));
        if (waterfall && shore >= -1.15 && shore < 5 && Math.abs(fall) < 5.5 && Math.abs(axial) < best.length() * .45) {
            double shoulder = (1 - smooth((Math.abs(fall) - 2.8) / 2.7)) * (1 - smooth(shore / 5));
            int wall = low + Math.round((float) ((high - low) * shoulder));
            if (wall >= low + 2) {
                double ground = this.land.naturalFloor(x, z);
                return new Profile(Math.max(ground, wall - 1), 0, wall, Kind.WATERFALL_WALL,
                        false, true, 0, low - 3);
            }
        }
        if (shore <= 0) {
            double depth = 2.4 + .085 * width;
            depth += (MOUTH_DEPTH - depth) * (1 - smooth((best.distanceFromSea() + at * best.length()) / MOUTH_APPROACH));
            double bed = channelBed(distance, width, depth, level);
            if (waterfall && fall < 0 && fall >= -3 && shore < -1.15)
                return new Profile(bed, 0, high, Kind.RIVER, true, true, low, 0);
            if (waterfall && fall >= 0 && fall < 4 && Math.abs(axial) < best.length() * .45)
                return new Profile(bed, 0, high, Kind.RIVER, true, true, 0, low - 3);
            return new Profile(bed, 0, level, Kind.RIVER, true, true);
        }
        double bank = 28 + 68 * smooth((this.land.naturalFloor(x, z) - level - 8) / 40);
        if (shore >= bank) return null;
        return new Profile(level - 1 + 3 * smooth(shore / 16), smooth(shore / bank), level, Kind.RIVER, false, shore < 4);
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
                        if (segment.distance(x, z, segment.projection(x, z)) <= radius) return true;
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
        if (this.land.coast(x, z) < 400 + major || this.land.ridge(x, z) > 25 || this.streamNear(x, z, rimRadius + 32))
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

    enum Kind {
        RIVER, SPRING, LAKE, WATERFALL_WALL
    }

    record Profile(double bed, double blend, int level, Kind kind, boolean wet, boolean seal, int fallingFrom,
                   int wallFrom) {
        Profile(double bed, double blend, int level, Kind kind, boolean wet, boolean seal) {
            this(bed, blend, level, kind, wet, seal, 0, 0);
        }

        double floor(double ground) {
            double shaped = this.bed + (ground - this.bed) * this.blend;
            if (this.kind == Kind.RIVER) shaped = Math.min(ground, shaped);
            return this.seal && !this.wet ? Math.max(shaped, this.level - 1) : shaped;
        }

        boolean pool() {
            return this.kind == Kind.SPRING || this.kind == Kind.LAKE;
        }

        CultivationRealmPlan.WaterColumn blocks() {
            return new CultivationRealmPlan.WaterColumn(this.wet ? (int) Math.ceil(this.bed + .5) : this.level,
                    this.level, false, this.fallingFrom, this.wallFrom);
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
            if (river.fallingFrom != 0 || river.wallFrom != 0) return river;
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
            if (shaped == 0) return river;
            double bed = (springWeight * spring.bed + riverWeight * river.bed) / shaped;
            boolean seal = spring.seal || river.seal;
            int level = spring.seal && river.seal ? Math.max(spring.level, river.level) : spring.seal ? spring.level : river.level;
            return new Profile(bed, 1 - shaped, level, spring.seal ? Kind.SPRING : Kind.RIVER, false, seal);
        }
    }
}
