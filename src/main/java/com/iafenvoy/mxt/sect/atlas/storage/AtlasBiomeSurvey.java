package com.iafenvoy.mxt.sect.atlas.storage;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.network.payload.AtlasSurveyS2CPayload;
import com.iafenvoy.mxt.sect.world.dimension.geography.ContinentCartography;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan.Site;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.QuartPos;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Each overview pixel has a fixed survey station. Its biome is read from the actual chunk palette
 * on load.
 */
public final class AtlasBiomeSurvey extends SavedData {
    static final int SIDE = 32, TILES = ContinentCartography.WIDTH / SIDE;

    private record Tile(int index, byte[] samples) {
    }

    private static final Codec<byte[]> SAMPLES =
            Codec.BYTE_BUFFER.comapFlatMap(
                    b -> {
                        if (b.remaining() != SIDE * SIDE)
                            return DataResult.error(() -> "Invalid atlas survey tile");
                        byte[] bytes = new byte[b.remaining()];
                        b.duplicate().get(bytes);
                        return DataResult.success(bytes);
                    },
                    ByteBuffer::wrap);
    private static final Codec<Tile> TILE =
            RecordCodecBuilder.create(
                    i ->
                            i.group(
                                            Codec.intRange(0, TILES * TILES - 1)
                                                    .fieldOf("index")
                                                    .forGetter(Tile::index),
                                            SAMPLES.fieldOf("samples").forGetter(Tile::samples))
                                    .apply(i, Tile::new));
    private static final Codec<AtlasBiomeSurvey> CODEC =
            TILE.listOf()
                    .xmap(
                            AtlasBiomeSurvey::new,
                            survey ->
                                    survey.tiles.entrySet().stream()
                                            .map(e -> new Tile(e.getKey(), e.getValue()))
                                            .toList());
    private final Map<Integer, byte[]> tiles = new HashMap<>();

    private AtlasBiomeSurvey(List<Tile> entries) {
        for (Tile tile : entries) this.tiles.put(tile.index, tile.samples);
    }

    public static SavedDataType<AtlasBiomeSurvey> type(ContinentId id, String settingsSuffix) {
        return new SavedDataType<>(
                Sect.id("atlas/survey_" + id.x() + "_" + id.z() + settingsSuffix),
                () -> new AtlasBiomeSurvey(List.of()),
                CODEC);
    }

    public record Reading(int x, int z, byte biome) {
    }

    public static Reading read(LevelChunk chunk, Site site, List<Identifier> biomeIds) {
        int x = station(chunk.getPos().getMiddleBlockX(), site.centerX(), site.reach());
        int z = station(chunk.getPos().getMiddleBlockZ(), site.centerZ(), site.reach());
        if (x < 0 || x >= ContinentCartography.WIDTH || z < 0 || z >= ContinentCartography.WIDTH)
            return null;
        int bx = (int) site.centerX() + ContinentCartography.offset(x, site.reach());
        int bz = (int) site.centerZ() + ContinentCartography.offset(z, site.reach());
        if ((bx >> 4) != chunk.getPos().x() || (bz >> 4) != chunk.getPos().z()) return null;
        int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, bx & 15, bz & 15);
        Optional<ResourceKey<Biome>> key =
                chunk.getNoiseBiome(
                                QuartPos.fromBlock(bx),
                                QuartPos.fromBlock(y),
                                QuartPos.fromBlock(bz))
                        .unwrapKey();
        if (key.isEmpty()) return null;
        int biome = biomeIds.indexOf(key.get().identifier());
        return biome < 0 ? null : new Reading(x, z, (byte) (biome + 1));
    }

    private static int station(int coord, long center, int reach) {
        return (int)
                Math.floor((coord - center + reach) * ContinentCartography.WIDTH / (2.0 * reach));
    }

    public AtlasSurveyS2CPayload record(ContinentId id, Reading r) {
        int tile = (r.z / SIDE) * TILES + r.x / SIDE, pos = (r.z % SIDE) * SIDE + r.x % SIDE;
        byte[] samples = this.tiles.computeIfAbsent(tile, ignored -> new byte[SIDE * SIDE]);
        if (samples[pos] == r.biome) return null;
        samples[pos] = r.biome;
        this.setDirty();
        // Packet data must not change while the network thread is encoding it.
        return new AtlasSurveyS2CPayload(id, tile, samples.clone());
    }

    public void send(ContinentId id, Consumer<AtlasSurveyS2CPayload> recipient) {
        this.tiles.forEach(
                (index, samples) ->
                        recipient.accept(new AtlasSurveyS2CPayload(id, index, samples.clone())));
    }
}
