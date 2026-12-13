package com.iafenvoy.mxt.sect.atlas.naming;

import com.iafenvoy.mxt.sect.api.SectInfo;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules.Name;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.*;

/**
 * Reserved names survive unloading, failed forecasts, and changes to a site's physical layout.
 */
public final class AtlasSectNames extends SavedData {
    private static final Codec<SectInfo.Id> ID = RecordCodecBuilder.create(i -> i.group(
            Identifier.CODEC.fieldOf("structure").forGetter(SectInfo.Id::structure),
            ChunkPos.CODEC.fieldOf("chunk").forGetter(SectInfo.Id::startChunk)
    ).apply(i, SectInfo.Id::new));
    //FIXME::Pair
    private static final Codec<AtlasSectNames> CODEC = Reservation.CODEC.listOf().xmap(AtlasSectNames::new, names -> names.reserved.entrySet().stream().map(e -> new Reservation(e.getKey(), e.getValue())).toList());
    private final Map<SectInfo.Id, Name> reserved = new HashMap<>();

    private AtlasSectNames() {
        this(List.of());
    }

    private AtlasSectNames(List<Reservation> names) {
        for (Reservation name : names) this.reserved.put(name.id, name.name);
    }

    public static SavedDataType<AtlasSectNames> type(ContinentId id, String seedSuffix) {
        return new SavedDataType<>(id.storageId("sect_names" + seedSuffix + "_v1"), AtlasSectNames::new, CODEC);
    }

    public void reserve(AtlasNameRules rules, long seed, Identifier dimension, Collection<SectInfo.Id> ids) {
        Map<SectInfo.Id, Name> additions = rules.newSectNames(seed, dimension, this.reserved, ids);
        if (additions.isEmpty()) return;
        this.reserved.putAll(additions);
        this.setDirty();
    }

    public Name get(SectInfo.Id id) {
        return Objects.requireNonNull(this.reserved.get(id));
    }

    private record Reservation(SectInfo.Id id, Name name) {
        private static final Codec<Reservation> CODEC = RecordCodecBuilder.create(i -> i.group(
                ID.fieldOf("id").forGetter(Reservation::id),
                Name.CODEC.fieldOf("name").forGetter(Reservation::name)
        ).apply(i, Reservation::new));
    }
}
