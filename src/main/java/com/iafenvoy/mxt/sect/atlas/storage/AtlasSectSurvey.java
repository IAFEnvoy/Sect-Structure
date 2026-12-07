package com.iafenvoy.mxt.sect.atlas.storage;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.api.SectInfo.Tier;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.model.AtlasFootprint;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.*;

/**
 * An empty reading is a surveyed root where no primary sect generated.
 */
public final class AtlasSectSurvey extends SavedData {
    public record Start(Tier tier, BlockPos position, boolean fallback, boolean district, Optional<AtlasFootprint> footprint,
                 Optional<Long> campusRoot) {
        private static final Codec<Tier> TIER = Codec.STRING.comapFlatMap(name -> {
            for (Tier tier : Tier.values())
                if (tier.name().toLowerCase(Locale.ROOT).equals(name)) return DataResult.success(tier);
            return DataResult.error(() -> "Unknown sect tier " + name);
        }, tier -> tier.name().toLowerCase(Locale.ROOT));
        private static final Codec<Start> CODEC = RecordCodecBuilder.create(i -> i.group(
                TIER.fieldOf("tier").forGetter(Start::tier),
                BlockPos.CODEC.fieldOf("position").forGetter(Start::position),
                Codec.BOOL.optionalFieldOf("fallback", false).forGetter(Start::fallback),
                Codec.BOOL.optionalFieldOf("district", false).forGetter(Start::district),
                AtlasFootprint.CODEC.optionalFieldOf("footprint").forGetter(Start::footprint),
                Codec.LONG.optionalFieldOf("campus_root").forGetter(Start::campusRoot)
        ).apply(i, Start::new));
    }

    private record Reading(long root, List<Start> starts) {
        private static final Codec<Reading> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("root").forGetter(Reading::root),
                Start.CODEC.listOf(0, Tier.values().length + 2).fieldOf("starts").forGetter(Reading::starts)
        ).apply(i, Reading::new));
    }

    private static final Codec<AtlasSectSurvey> CODEC = Reading.CODEC.listOf().xmap(
            AtlasSectSurvey::new, survey -> survey.readings.entrySet().stream()
                    .map(e -> new Reading(e.getKey(), e.getValue())).toList());
    private final Map<Long, List<Start>> readings = new HashMap<>();

    private AtlasSectSurvey(List<Reading> entries) {
        for (Reading entry : entries) this.readings.put(entry.root, entry.starts);
    }

    public static SavedDataType<AtlasSectSurvey> type(ContinentId id, String suffix) {
        return new SavedDataType<>(Sect.id("atlas/sects_" + id.x() + "_" + id.z() + suffix),
                () -> new AtlasSectSurvey(List.of()), CODEC);
    }

    public boolean record(long root, List<Start> starts) {
        if (starts.equals(this.readings.put(root, List.copyOf(starts)))) return false;
        this.setDirty();
        return true;
    }

    public Map<Long, List<Start>> readings() {
        return this.readings;
    }
}
