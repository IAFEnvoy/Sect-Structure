package com.iafenvoy.mxt.sect.atlas.naming;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.api.SectInfo;
import com.iafenvoy.mxt.sect.atlas.AtlasName;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.*;

/**
 * Reserved names survive unloading, failed legacy estimates, and changes to a site's physical layout.
 */
public final class AtlasSectNames extends SavedData {
    private static final Codec<SectInfo.Id> ID = RecordCodecBuilder.create(i -> i.group(
            Identifier.CODEC.fieldOf("structure").forGetter(SectInfo.Id::structure),
            ChunkPos.CODEC.fieldOf("chunk").forGetter(SectInfo.Id::startChunk)
    ).apply(i, SectInfo.Id::new));

    private record Reservation(SectInfo.Id id, AtlasName name) {
        private static final Codec<Reservation> CODEC = RecordCodecBuilder.create(i -> i.group(
                ID.fieldOf("id").forGetter(Reservation::id),
                AtlasName.CODEC.fieldOf("name").forGetter(Reservation::name)
        ).apply(i, Reservation::new));
    }

    private static final Codec<AtlasSectNames> CODEC = Reservation.CODEC.listOf()
            .xmap(AtlasSectNames::new, names -> names.reserved.entrySet().stream().map(e -> new Reservation(e.getKey(), e.getValue())).toList());
    private final Map<SectInfo.Id, AtlasName> reserved = new HashMap<>();

    private AtlasSectNames() {
        this(List.of());
    }

    private AtlasSectNames(List<Reservation> names) {
        for (Reservation name : names) this.reserved.put(name.id, name.name);
    }

    public static SavedDataType<AtlasSectNames> type(ContinentId id, String seedSuffix) {
        return new SavedDataType<>(Sect.id("atlas/sect_names_" + id.x() + "_" + id.z() + id.storageSuffix() + seedSuffix), AtlasSectNames::new, CODEC);
    }

    public void reserve(AtlasNameRules rules, long seed, Identifier dimension, Collection<SectInfo.Id> ids) {
        Map<SectInfo.Id, AtlasName> additions = rules.newSectNames(seed, dimension, this.reserved, ids);
        if (additions.isEmpty()) return;
        this.reserved.putAll(additions);
        this.setDirty();
    }

    public AtlasName get(SectInfo.Id id) {
        return Objects.requireNonNull(this.reserved.get(id));
    }
}
