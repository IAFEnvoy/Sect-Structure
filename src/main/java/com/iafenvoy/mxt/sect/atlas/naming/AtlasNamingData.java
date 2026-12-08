package com.iafenvoy.mxt.sect.atlas.naming;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.gson.JsonParser;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.AtlasName;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules.Pool;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules.Title;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.*;
import java.util.function.Function;

/**
 * Merged data-pack vocabulary is copied to the dimension save when naming is enabled.
 */
public final class AtlasNamingData extends SavedData {
    private static final String ROOT = "atlas/names/";
    private static final SavedDataType<AtlasNamingData> TYPE = new SavedDataType<>(Sect.id("atlas/name_rules"), level -> new AtlasNamingData(read(level.getServer().getResourceManager())), ignored -> AtlasNameRules.CODEC.xmap(AtlasNamingData::fromSave, d -> d.rules));
    private AtlasNameRules rules;
    private final Cache<ContinentId, AtlasName> continents = CacheBuilder.newBuilder().maximumSize(2048).build();

    private AtlasNamingData(AtlasNameRules rules) {
        this.rules = rules;
    }

    private static AtlasNamingData fromSave(AtlasNameRules rules) {
        AtlasNameRules corrected = rules.withGeographicSuffixes();
        AtlasNamingData data = new AtlasNamingData(corrected);
        if (corrected != rules) data.setDirty();
        return data;
    }

    public static AtlasNamingData get(ServerLevel level) {
        AtlasNamingData data = level.getDataStorage().computeIfAbsent(TYPE);
        AtlasNameRules rules = data.rules;
        if (rules.counties().isEmpty() || rules.villages().isEmpty()) {
            ResourceManager resources = level.getServer().getResourceManager();
            Pool counties = rules.counties().orElseGet(() -> readPool(resources, "counties"));
            Pool villages = rules.villages().orElseGet(() -> readPool(resources, "villages"));
            data.rules = new AtlasNameRules(rules.version(), rules.continent(), rules.domains(), rules.sects(), Optional.of(counties), Optional.of(villages));
            data.setDirty();
        }
        return data;
    }

    public AtlasNameRules rules() {
        return this.rules;
    }

    public AtlasName continent(long seed, Identifier dimension, ContinentId id, CultivationRealmPlan plan) {
        return this.continents.asMap().computeIfAbsent(id, key -> this.rules.continent(seed, dimension, key, plan));
    }

    public static AtlasNameRules read(ResourceManager resources) {
        Pool continent = readPool(resources, "continent");
        AtlasNameRules.Domains domains = new AtlasNameRules.Domains(readPool(resources, "domains/temperate"),
                readPool(resources, "domains/frozen"), readPool(resources, "domains/desert"),
                readPool(resources, "domains/forbidden"));
        return new AtlasNameRules(AtlasNameRules.VERSION, continent, domains, readPool(resources, "sects"),
                Optional.of(readPool(resources, "counties")), Optional.of(readPool(resources, "villages")))
                .withGeographicSuffixes();
    }

    private static Pool readPool(ResourceManager resources, String name) {
        Identifier baseId = Sect.id(ROOT + name + ".json");
        for (Resource resource : resources.getResourceStack(baseId).reversed()) {
            Pool base;
            try {
                base = decode(resource, Pool.CODEC);
            } catch (IOException | RuntimeException e) {
                Sect.LOGGER.error("Invalid {} in pack {}", baseId, resource.sourcePackId(), e);
                continue;
            }
            Map<Identifier, Resource> additions = resources.listResources(ROOT + name, id -> id.getPath().endsWith(".json"));
            for (Map.Entry<Identifier, Resource> entry : additions.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
                Resource addition = entry.getValue();
                try {
                    base = decode(addition, Addition.CODEC).appendTo(base);
                } catch (IOException | RuntimeException e) {
                    Sect.LOGGER.error("Invalid {} in pack {}", entry.getKey(), addition.sourcePackId(), e);
                }
            }
            return base;
        }
        throw new IllegalStateException("No valid naming pool at " + baseId);
    }

    private static <T> T decode(Resource resource, Codec<T> codec) throws IOException {
        try (BufferedReader reader = resource.openAsReader()) {
            return codec.parse(JsonOps.INSTANCE, JsonParser.parseReader(reader)).getOrThrow();
        }
    }

    private record Addition(List<AtlasName> prefixes, List<AtlasName> roots, List<Title> suffixes) {
        private static final Codec<Addition> CODEC = RecordCodecBuilder.create(i -> i.group(
                AtlasName.TERM_CODEC.listOf(0, Pool.MAX_TERMS).optionalFieldOf("prefixes", List.of()).forGetter(Addition::prefixes),
                AtlasName.TERM_CODEC.listOf(0, Pool.MAX_TERMS).optionalFieldOf("roots", List.of()).forGetter(Addition::roots),
                Title.CODEC.listOf(0, Pool.MAX_SUFFIXES).optionalFieldOf("suffixes", List.of()).forGetter(Addition::suffixes)
        ).apply(i, Addition::new));

        private Pool appendTo(Pool pool) {
            return new Pool(append(pool.prefixes(), this.prefixes, Function.identity(), Pool.MAX_TERMS),
                    append(pool.roots(), this.roots, Function.identity(), Pool.MAX_TERMS),
                    append(pool.suffixes(), this.suffixes, Title::name, Pool.MAX_SUFFIXES));
        }

        private static <T> List<T> append(List<T> base, List<T> additions, Function<T, ?> key, int limit) {
            if (additions.isEmpty()) return base;
            ArrayList<T> merged = new ArrayList<>(base);
            HashSet<Object> seen = new HashSet<>();
            for (T term : base) seen.add(key.apply(term));
            for (T term : additions) if (seen.add(key.apply(term))) merged.add(term);
            if (merged.size() > limit) throw new IllegalArgumentException("Naming list exceeds " + limit + " entries");
            return merged;
        }
    }
}
