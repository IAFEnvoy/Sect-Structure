package com.iafenvoy.mxt.sect.world.site;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.api.SectSiteId;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Only independently generated district starts need a shared, persistent decision.
 */
final class CampusLocks extends SavedData {
    private record Entry(SectSiteId id, RuinSkin skin) {
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                SectSiteId.CODEC.fieldOf("id").forGetter(Entry::id),
                RuinSkin.CODEC.fieldOf("skin").forGetter(Entry::skin)
        ).apply(i, Entry::new));
    }

    static final Codec<CampusLocks> CODEC = Entry.CODEC.listOf().xmap(CampusLocks::new, CampusLocks::snapshot);
    static final SavedDataType<CampusLocks> TYPE = new SavedDataType<>(Sect.id("campus_appearances"),
            () -> new CampusLocks(List.of()), CODEC);

    // The only object shared with workers. Never expose SavedDataStorage or its dirty flag to them.
    static final class Decisions {
        private final ConcurrentHashMap<SectSiteId, RuinSkin> values = new ConcurrentHashMap<>();
        private final AtomicLong revision = new AtomicLong();

        RuinSkin lock(SectSiteId site, Supplier<RuinSkin> select) {
            RuinSkin prior = this.values.get(site);
            if (prior != null) return prior;
            RuinSkin candidate = select.get();
            prior = this.values.putIfAbsent(site, candidate);
            if (prior != null) return prior;
            this.revision.incrementAndGet();
            return candidate;
        }
    }

    final Decisions decisions = new Decisions();
    private long encodedRevision;

    private CampusLocks(List<Entry> entries) {
        entries.forEach(entry -> this.decisions.values.put(entry.id, entry.skin));
    }

    private List<Entry> snapshot() {
        // Inserts racing encoding must still be dirty after vanilla clears its own flag.
        this.encodedRevision = this.decisions.revision.get();
        return this.decisions.values.entrySet().stream().map(e -> new Entry(e.getKey(), e.getValue())).toList();
    }

    @Override
    public boolean isDirty() {
        return super.isDirty() || this.encodedRevision != this.decisions.revision.get();
    }
}
