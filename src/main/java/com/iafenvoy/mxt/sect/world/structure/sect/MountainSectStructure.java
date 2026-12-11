package com.iafenvoy.mxt.sect.world.structure.sect;

import com.iafenvoy.mxt.sect.registry.SectStructureTypes;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSiting;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainSect;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapDecoder;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.level.levelgen.structure.StructureType;
import org.jspecify.annotations.NonNull;

import java.util.List;
import java.util.stream.Stream;

public final class MountainSectStructure extends LargeSectStructure {
    private static final Codec<Integer> MAX_PEAKS = Codec.intRange(1, MountainSect.MAX_PEAKS);
    private record LayoutSettings(double scale, int reach, int hallsPerPeak, int maxPeaks) {}

    private static final MapCodec<LayoutSettings> DIRECT_LAYOUT = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.doubleRange(0.25, 4.0).fieldOf("scale").forGetter(LayoutSettings::scale),
            Codec.intRange(16, 4096).fieldOf("reach").forGetter(LayoutSettings::reach),
            Codec.intRange(1, 32).fieldOf("halls_per_peak").forGetter(LayoutSettings::hallsPerPeak),
            MAX_PEAKS.optionalFieldOf("max_peaks", 4).forGetter(LayoutSettings::maxPeaks)
    ).apply(i, LayoutSettings::new));

    // Read existing data packs and emit only the explicit layout parameters.
    private static final MapDecoder<LayoutSettings> LEGACY_LAYOUT = Codec.mapPair(
            Codec.STRING.fieldOf("size"), MAX_PEAKS.optionalFieldOf("max_peaks")
    ).flatMap(fields -> switch (fields.getFirst()) {
        case "large" -> DataResult.success(new LayoutSettings(1.0, 576, 8, fields.getSecond().orElse(4)));
        case "enormous" -> DataResult.success(new LayoutSettings(1.7, 1024, 10, fields.getSecond().orElse(6)));
        default -> DataResult.error(() -> "Unknown legacy mountain sect size: " + fields.getFirst());
    });

    private static final MapCodec<LayoutSettings> LAYOUT = MapCodec.of(DIRECT_LAYOUT, new MapDecoder.Implementation<>() {
        @Override
        public <T> DataResult<LayoutSettings> decode(DynamicOps<T> ops, MapLike<T> input) {
            if (input.get("size") != null && input.get("scale") == null && input.get("reach") == null && input.get("halls_per_peak") == null)
                return LEGACY_LAYOUT.decode(ops, input);
            return DIRECT_LAYOUT.decode(ops, input);
        }

        @Override
        public <T> Stream<T> keys(DynamicOps<T> ops) {
            return Stream.concat(DIRECT_LAYOUT.keys(ops), Stream.of(ops.createString("size")));
        }
    });

    public static final MapCodec<MountainSectStructure> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            settingsCodec(i),
            Codec.BOOL.fieldOf("district").forGetter(structure -> !structure.isPrimary()),
            CultivationSiting.FIELD.forGetter(MountainSectStructure::siting),
            LAYOUT.forGetter(structure -> structure.layout),
            MountainSect.PEAKS.optionalFieldOf("mountain_peaks", List.of(MountainSect.Peak.values())).forGetter(MountainSectStructure::peaks),
            Codec.doubleRange(0.85, 1.5).optionalFieldOf("campus_scale", 1.0).forGetter(MountainSectStructure::campusScale)
    ).apply(i, MountainSectStructure::new));

    private final LayoutSettings layout;
    private final List<MountainSect.Peak> peaks;
    private final double campusScale;

    private MountainSectStructure(StructureSettings settings, boolean district, CultivationSiting siting,
                                  LayoutSettings layout, List<MountainSect.Peak> peaks, double campusScale) {
        super(settings, district, siting);
        this.layout = layout;
        this.peaks = List.copyOf(peaks);
        this.campusScale = campusScale;
    }

    double scale() {
        return this.layout.scale();
    }

    int reach() {
        return this.layout.reach();
    }

    int hallsPerPeak() {
        return this.layout.hallsPerPeak();
    }

    List<MountainSect.Peak> peaks() {
        return peaks;
    }

    public int maxPeaks() {
        return this.layout.maxPeaks();
    }

    double campusScale() {
        return this.campusScale;
    }

    public int campusReach() {
        return (int) Math.ceil(this.reach() * Math.max(1, this.campusScale));
    }

    @Override
    public @NonNull StructureType<?> type() {
        return SectStructureTypes.MOUNTAIN.get();
    }
}
