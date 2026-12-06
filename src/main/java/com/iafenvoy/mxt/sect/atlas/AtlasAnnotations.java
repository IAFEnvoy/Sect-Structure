package com.iafenvoy.mxt.sect.atlas;

import com.iafenvoy.mxt.sect.Sect;
import com.mojang.serialization.Codec;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class AtlasAnnotations extends SavedData {
    private record Key(int x, int z, int kind) {
    }

    private final Map<Key, AtlasMarker> marks = new LinkedHashMap<>();
    private int pinCount;
    private static final Codec<AtlasAnnotations> CODEC =
            AtlasMarker.CODEC
                    .listOf()
                    .xmap(AtlasAnnotations::new, a -> List.copyOf(a.marks.values()));

    private AtlasAnnotations(List<AtlasMarker> list) {
        for (AtlasMarker m : list)
            if (this.marks.put(new Key(m.x(), m.z(), m.kind()), m) == null
                    && m.kind() == AtlasMarker.PIN) this.pinCount++;
    }

    static SavedDataType<AtlasAnnotations> type(ContinentId id, String seedSuffix) {
        return new SavedDataType<>(
                Sect.id("atlas/marks_" + id.x() + "_" + id.z() + id.storageSuffix() + seedSuffix),
                () -> new AtlasAnnotations(List.of()),
                CODEC);
    }

    boolean update(AtlasMarker m) {
        Key key = new Key(m.x(), m.z(), m.kind());
        if (m.kind() == AtlasMarker.PIN && m.label().isEmpty()) {
            if (this.marks.remove(key) == null) return false;
            this.pinCount--;
        } else {
            if (m.kind() == AtlasMarker.PIN && !this.marks.containsKey(key) && this.pinCount >= 128)
                return false;
            AtlasMarker before = this.marks.put(key, m);
            if (m.equals(before)) return false;
            if (before == null && m.kind() == AtlasMarker.PIN) this.pinCount++;
        }
        this.setDirty();
        return true;
    }

    Collection<AtlasMarker> all() {
        return this.marks.values();
    }
}
