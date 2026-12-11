package com.iafenvoy.mxt.sect.atlas.storage;

import com.iafenvoy.mxt.sect.api.SectInfo.Tier;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.model.AtlasFootprint;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * An empty reading is a surveyed root where no primary sect generated.
 */
public final class AtlasSectSurvey extends SavedData {
    public record Start(Tier tier, BlockPos position, boolean district,
                        Optional<AtlasFootprint> footprint, Optional<Long> campusRoot, boolean mountain) {
        public Start(Tier tier, BlockPos position, boolean district, Optional<AtlasFootprint> footprint, Optional<Long> campusRoot) {
            this(tier, position, district, footprint, campusRoot, false);
        }

        private static final Codec<Start> CODEC = RecordCodecBuilder.create(i -> i.group(
                Tier.CODEC.fieldOf("tier").forGetter(Start::tier),
                BlockPos.CODEC.fieldOf("position").forGetter(Start::position),
                Codec.BOOL.optionalFieldOf("district", false).forGetter(Start::district),
                AtlasFootprint.CODEC.optionalFieldOf("footprint").forGetter(Start::footprint),
                Codec.LONG.optionalFieldOf("campus_root").forGetter(Start::campusRoot),
                Codec.BOOL.optionalFieldOf("mountain", false).forGetter(Start::mountain)
        ).apply(i, Start::new));
    }

    private record Reading(long root, List<Start> starts) {
        private static final Codec<Reading> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("root").forGetter(Reading::root),
                Start.CODEC.listOf(0, Tier.values().length + 2).fieldOf("starts").forGetter(Reading::starts)
        ).apply(i, Reading::new));
    }

    private static final Codec<AtlasSectSurvey> CODEC = Reading.CODEC.listOf().xmap(AtlasSectSurvey::new, survey -> survey.readings.entrySet().stream().map(e -> new Reading(e.getKey(), e.getValue())).toList());
    private final Long2ObjectMap<List<Start>> readings = new Long2ObjectOpenHashMap<>();

    private AtlasSectSurvey() {
        this(List.of());
    }

    private AtlasSectSurvey(List<Reading> entries) {
        for (Reading entry : entries) this.readings.put(entry.root, entry.starts);
    }

    public static SavedDataType<AtlasSectSurvey> type(ContinentId id, String suffix) {
        return new SavedDataType<>(id.storageId("sects" + suffix + "_v1"), AtlasSectSurvey::new, CODEC);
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
