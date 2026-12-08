package com.iafenvoy.mxt.sect.atlas.storage;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadCoverage;
import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadSegment;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoads;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoads.Edge;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jspecify.annotations.Nullable;

import java.util.*;

public final class AtlasRoadSurvey extends SavedData {
    public record Reading(long county, long destination, List<AtlasRoadSegment> segments, boolean exists,
                          boolean placed, int roadVersion, List<Long> pavedChunks) {
        private static final Codec<Reading> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("county").forGetter(Reading::county),
                Codec.LONG.fieldOf("destination").forGetter(Reading::destination),
                AtlasRoadSegment.CODEC.listOf().fieldOf("segments").forGetter(Reading::segments),
                Codec.BOOL.fieldOf("exists").forGetter(Reading::exists),
                Codec.BOOL.optionalFieldOf("placed", false).forGetter(Reading::placed),
                Codec.INT.optionalFieldOf("road_version", 1).forGetter(Reading::roadVersion),
                Codec.LONG.listOf().optionalFieldOf("paved_chunks", List.of()).forGetter(Reading::pavedChunks)
        ).apply(i, Reading::new));

        public Reading(long county, long destination, List<AtlasRoadSegment> segments, boolean exists, boolean placed, int roadVersion) {
            this(county, destination, segments, exists, placed, roadVersion, List.of());
        }

        public boolean verified() {
            return this.county != this.destination && this.roadVersion == CountyRoads.PLAN_VERSION;
        }

        public List<AtlasRoadSegment> observedSegments() {
            if (this.roadVersion >= CountyRoads.LOCAL_PLAN_VERSION) return this.segments;
            ArrayList<AtlasRoadSegment> actual = new ArrayList<>(AtlasRoadCoverage.split(this.segments, this.pavedChunks).paved());
            for (AtlasRoadSegment part : this.segments) {
                if (part.ferry() && this.pavedChunks.contains(ChunkPos.pack(part.fromX() >> 4, part.fromZ() >> 4)))
                    actual.add(part);
            }
            return List.copyOf(actual);
        }
    }

    private static final Codec<AtlasRoadSurvey> CODEC = Reading.CODEC.listOf().xmap(
            AtlasRoadSurvey::new, survey -> List.copyOf(survey.routes.values()));
    private final Map<Edge, Reading> routes = new LinkedHashMap<>();

    private AtlasRoadSurvey() {
        this(List.of());
    }

    private AtlasRoadSurvey(List<Reading> routes) {
        routes.forEach(route -> this.routes.put(Edge.between(route.county(), route.destination()), route));
    }

    public static SavedDataType<AtlasRoadSurvey> type(ContinentId id, String suffix) {
        return new SavedDataType<>(Sect.id("atlas/road_routes_v4_" + id.x() + "_" + id.z() + suffix), AtlasRoadSurvey::new, CODEC);
    }

    public boolean placed(Edge edge) {
        Reading reading = this.routes.get(edge);
        return reading != null && reading.placed();
    }

    public boolean resolved(Edge edge) {
        Reading reading = this.routes.get(edge);
        return reading != null && (reading.placed() || reading.verified());
    }

    public boolean observedCounty(long county) {
        Reading reading = this.routes.get(Edge.between(county, county));
        return reading != null && reading.exists();
    }

    public boolean rejected(long county) {
        Reading reading = this.routes.get(Edge.between(county, county));
        return reading != null && !reading.exists();
    }

    public Iterable<Reading> readings() {
        return this.routes.values();
    }

    public boolean record(Reading reading) {
        if (reading.equals(this.routes.put(Edge.between(reading.county(), reading.destination()), reading)))
            return false;
        this.setDirty();
        return true;
    }

    public @Nullable Reading recordPaved(long county, long destination, List<AtlasRoadSegment> segments, long chunk, int version) {
        Edge edge = Edge.between(county, destination);
        Reading existing = this.routes.get(edge);
        if (existing != null && existing.placed() && (existing.roadVersion() > version
                || existing.roadVersion() == version && existing.segments().equals(segments) && existing.pavedChunks().contains(chunk)))
            return null;
        LinkedHashSet<Long> chunks = new LinkedHashSet<>();
        if (existing != null && existing.placed() && existing.segments().equals(segments))
            chunks.addAll(existing.pavedChunks());
        chunks.add(chunk);
        Reading reading = new Reading(county, destination, segments, true, true, version, List.copyOf(chunks));
        this.record(reading);
        return reading;
    }

    public @Nullable Reading recordSection(long county, long destination, List<AtlasRoadSegment> segments, long chunk) {
        return this.recordSection(county, destination, segments, chunk, CountyRoads.PLAN_VERSION);
    }

    public @Nullable Reading recordSection(long county, long destination, List<AtlasRoadSegment> segments, long chunk, int version) {
        Edge edge = Edge.between(county, destination);
        Reading existing = this.routes.get(edge);
        if (existing != null && existing.placed()) version = Math.max(version, existing.roadVersion());
        if (existing != null && existing.roadVersion() == version && existing.pavedChunks().contains(chunk) && new HashSet<>(existing.segments()).containsAll(segments))
            return null;
        LinkedHashSet<Long> chunks = new LinkedHashSet<>();
        LinkedHashSet<AtlasRoadSegment> actual = new LinkedHashSet<>();
        if (existing != null && existing.placed()) {
            chunks.addAll(existing.pavedChunks());
            if (existing.roadVersion() >= version) actual.addAll(existing.segments());
            else {
                actual.addAll(existing.observedSegments());
            }
        }
        chunks.add(chunk);
        actual.addAll(segments);
        Reading reading = new Reading(county, destination, List.copyOf(actual), true, true, version, List.copyOf(chunks));
        this.record(reading);
        return reading;
    }
}
