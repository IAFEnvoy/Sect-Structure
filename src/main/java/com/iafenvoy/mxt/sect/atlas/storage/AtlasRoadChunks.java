package com.iafenvoy.mxt.sect.atlas.storage;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.network.payload.AtlasRoadChunksS2CPayload;
import com.mojang.serialization.Codec;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.LongStream;

/**
 * Records full chunks, including those with no road structure to report.
 */
public final class AtlasRoadChunks extends SavedData {
    private static final Codec<AtlasRoadChunks> CODEC = Codec.LONG_STREAM.xmap(packed -> new AtlasRoadChunks(packed.toArray()), survey -> LongStream.of(survey.chunks.toLongArray()));
    private final LongOpenHashSet chunks;

    private AtlasRoadChunks(long... chunks) {
        this.chunks = new LongOpenHashSet(chunks);
    }

    public static SavedDataType<AtlasRoadChunks> type(ContinentId id, String suffix) {
        return new SavedDataType<>(Sect.id("atlas/road_chunks_" + id.x() + "_" + id.z() + suffix), AtlasRoadChunks::new, CODEC);
    }

    public boolean record(long chunk) {
        if (!this.chunks.add(chunk)) return false;
        this.setDirty();
        return true;
    }

    public void send(ContinentId id, Consumer<AtlasRoadChunksS2CPayload> recipient) {
        int limit = AtlasRoadChunksS2CPayload.MAX_CHUNKS;
        List<Long> batch = new ArrayList<>(Math.min(limit, this.chunks.size()));
        for (LongIterator iterator = this.chunks.iterator(); iterator.hasNext(); ) {
            batch.add(iterator.nextLong());
            if (batch.size() == limit) {
                recipient.accept(new AtlasRoadChunksS2CPayload(id, List.copyOf(batch)));
                batch.clear();
            }
        }
        if (!batch.isEmpty()) recipient.accept(new AtlasRoadChunksS2CPayload(id, List.copyOf(batch)));
    }
}
