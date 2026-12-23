package com.iafenvoy.mxt.sect.api;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.saturn.data.naming.LocalizedName;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.ChunkPos;
import org.jspecify.annotations.NonNull;

import java.util.Locale;

/**
 * A named primary sect on a continent. Its ID survives corrections to the surveyed position.
 */
public record SectInfo(Id id, ContinentId continent, Tier tier, BlockPos position, LocalizedName name, Status status,
                       boolean fallback) {
    public SectInfo {
        position = position.immutable();
    }

    /**
     * Current physical size, or the planned tier before generation.
     */
    public Tier size() {
        return this.fallback ? Tier.SMALL : this.tier;
    }

    /**
     * Persist alongside ContinentId; a start chunk alone is not dimension-qualified.
     */
    public record Id(Identifier structure, ChunkPos startChunk) implements Comparable<Id> {
        public static final Codec<Id> CODEC = RecordCodecBuilder.create(i -> i.group(
                Identifier.CODEC.fieldOf("structure").forGetter(Id::structure),
                ChunkPos.CODEC.fieldOf("chunk").forGetter(Id::startChunk)
        ).apply(i, Id::new));

        @Override
        public int compareTo(Id other) {
            int order = this.structure.compareTo(other.structure);
            if (order != 0) return order;
            order = Integer.compare(this.startChunk.x(), other.startChunk.x());
            return order != 0 ? order : Integer.compare(this.startChunk.z(), other.startChunk.z());
        }
    }

    public enum Status {PLANNED, GENERATED}

    public enum Tier implements StringRepresentable {
        SMALL("small"), MEDIUM("medium"), LARGE("large"), ENORMOUS("enormous");
        public static final Codec<Tier> CODEC = StringRepresentable.fromValues(Tier::values);

        private final Identifier structure;

        Tier(String path) {
            this.structure = Sect.id(path);
        }

        public Identifier structure() {
            return this.structure;
        }

        @Override
        public @NonNull String getSerializedName() {
            return this.name().toLowerCase(Locale.ROOT);
        }
    }
}
