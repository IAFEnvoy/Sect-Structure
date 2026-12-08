package com.iafenvoy.mxt.sect.world.structure;

import com.iafenvoy.mxt.sect.Sect;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Layout checks for candidate chunks that do not yet have saved structure starts.
 */
public final class SettlementLocateResults extends SavedData {
    private record Check(long root, Set<Identifier> starts) {
        private static final Codec<Check> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("root").forGetter(Check::root),
                Identifier.CODEC.listOf().xmap(Set::copyOf, List::copyOf).fieldOf("starts").forGetter(Check::starts)
        ).apply(i, Check::new));
    }

    private static final Codec<SettlementLocateResults> CODEC = Check.CODEC.listOf().xmap(SettlementLocateResults::new,
            data -> data.checks.entrySet().stream().map(entry -> new Check(entry.getKey(), entry.getValue())).toList());
    private final Map<Long, Set<Identifier>> checks = new HashMap<>();

    private SettlementLocateResults(List<Check> checks) {
        checks.forEach(check -> this.checks.put(check.root(), check.starts()));
    }

    public static SavedDataType<SettlementLocateResults> type(int continentX, int continentZ, String suffix) {
        return new SavedDataType<>(Sect.id("atlas/locate_v1_" + continentX + "_" + continentZ + suffix),
                () -> new SettlementLocateResults(List.of()), CODEC);
    }

    @Nullable Set<Identifier> get(ChunkPos root) {
        return this.checks.get(root.pack());
    }

    void record(ChunkPos root, Set<Identifier> starts) {
        if (starts.equals(this.checks.put(root.pack(), starts))) return;
        this.setDirty();
    }
}
