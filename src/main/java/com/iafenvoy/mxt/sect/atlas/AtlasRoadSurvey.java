package com.iafenvoy.mxt.sect.atlas;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.worldgen.structure.CountyRoads.Edge;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class AtlasRoadSurvey extends SavedData {
    record Reading(long county, long destination, List<AtlasRoadSegment> segments, boolean exists) {
        private static final Codec<Reading> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("county").forGetter(Reading::county),
                Codec.LONG.fieldOf("destination").forGetter(Reading::destination),
                AtlasRoadSegment.CODEC.listOf().fieldOf("segments").forGetter(Reading::segments),
                Codec.BOOL.fieldOf("exists").forGetter(Reading::exists)
        ).apply(i, Reading::new));
    }

    private static final Codec<AtlasRoadSurvey> CODEC = Reading.CODEC.listOf().xmap(
            AtlasRoadSurvey::new, survey -> List.copyOf(survey.routes.values()));
    private final Map<Edge, Reading> routes = new LinkedHashMap<>();

    private AtlasRoadSurvey(List<Reading> routes) {
        routes.forEach(route -> this.routes.put(Edge.between(route.county(), route.destination()), route));
    }

    static SavedDataType<AtlasRoadSurvey> type(ContinentId id, String suffix) {
        return new SavedDataType<>(Sect.id("atlas/road_routes_v4_" + id.x() + "_" + id.z() + suffix),
                () -> new AtlasRoadSurvey(List.of()), CODEC);
    }

    boolean confirmed(Edge edge) {
        return this.routes.containsKey(edge);
    }

    boolean rejected(long county) {
        Reading reading = this.routes.get(Edge.between(county, county));
        return reading != null && !reading.exists();
    }

    Iterable<Reading> readings() {
        return this.routes.values();
    }

    boolean record(Reading reading) {
        if (reading.equals(this.routes.put(Edge.between(reading.county(), reading.destination()), reading)))
            return false;
        this.setDirty();
        return true;
    }
}
