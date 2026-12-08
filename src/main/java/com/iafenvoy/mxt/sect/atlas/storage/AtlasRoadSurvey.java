package com.iafenvoy.mxt.sect.atlas.storage;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadSegment;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoads.Edge;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jspecify.annotations.Nullable;

import java.util.*;

public final class AtlasRoadSurvey extends SavedData {
    private static final int SECTION_FORMAT = 31;

    public record Reading(long county, long destination, List<AtlasRoadSegment> segments, boolean exists,
                          boolean placed, int roadVersion, List<Long> pavedChunks) {
        private static final Codec<Reading> CODEC = RecordCodecBuilder.<Reading>create(i -> i.group(
                Codec.LONG.fieldOf("county").forGetter(Reading::county),
                Codec.LONG.fieldOf("destination").forGetter(Reading::destination),
                AtlasRoadSegment.CODEC.listOf().fieldOf("segments").forGetter(Reading::segments),
                Codec.BOOL.fieldOf("exists").forGetter(Reading::exists),
                Codec.BOOL.optionalFieldOf("placed", false).forGetter(Reading::placed),
                Codec.INT.fieldOf("road_version").forGetter(Reading::roadVersion),
                Codec.LONG.listOf().optionalFieldOf("paved_chunks", List.of()).forGetter(Reading::pavedChunks)
        ).apply(i, Reading::new)).validate(reading -> {
            int version = reading.county == reading.destination ? 0 : SECTION_FORMAT;
            return reading.roadVersion == version ? DataResult.success(reading)
                    : DataResult.error(() -> "Invalid county road survey version " + reading.roadVersion);
        });

    }

    private static final Codec<AtlasRoadSurvey> CODEC = Reading.CODEC.listOf().xmap(AtlasRoadSurvey::new, survey -> List.copyOf(survey.routes.values()));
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

    public boolean recordCounty(long county, boolean exists) {
        return this.record(new Reading(county, county, List.of(), exists, false, 0, List.of()));
    }

    private boolean record(Reading reading) {
        if (reading.equals(this.routes.put(Edge.between(reading.county(), reading.destination()), reading)))
            return false;
        this.setDirty();
        return true;
    }

    public @Nullable Reading recordSection(long county, long destination, List<AtlasRoadSegment> segments, long chunk) {
        Edge edge = Edge.between(county, destination);
        Reading existing = this.routes.get(edge);
        if (existing != null && existing.pavedChunks().contains(chunk) && new HashSet<>(existing.segments()).containsAll(segments))
            return null;
        LinkedHashSet<Long> chunks = new LinkedHashSet<>();
        LinkedHashSet<AtlasRoadSegment> actual = new LinkedHashSet<>();
        if (existing != null && existing.placed()) {
            chunks.addAll(existing.pavedChunks());
            actual.addAll(existing.segments());
        }
        chunks.add(chunk);
        actual.addAll(segments);
        Reading reading = new Reading(county, destination, List.copyOf(actual), true, true, SECTION_FORMAT, List.copyOf(chunks));
        this.record(reading);
        return reading;
    }
}
