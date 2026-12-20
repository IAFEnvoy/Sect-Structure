package com.iafenvoy.mxt.sect.atlas.naming;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.AtlasName;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules.Name;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public record AtlasTranslations(Map<String, Words> languages) {
    private static final Cache<ResourceManager, AtlasTranslations> CACHE = CacheBuilder.newBuilder().weakKeys().build();
    private static final String DIRECTORY = "atlas_lang";
    private static final String DEFAULT_FORMAT = "{prefix} {root} {suffix}";
    private static final String DEFAULT_QUALIFIED = "{prefix} {root} {suffix} ({qualifier})";
    private static final int MAX_TERM_LENGTH = 24;
    private static final Words EMPTY = new Words(Map.of(), Optional.empty(), Optional.empty());

    public AtlasTranslations {
        if (!languages.containsKey(AtlasName.DEFAULT_LANGUAGE) || languages.size() > AtlasName.MAX_LANGUAGES)
            throw new IllegalArgumentException("Atlas vocabulary requires en_us and at most " + AtlasName.MAX_LANGUAGES + " languages");
    }

    static AtlasTranslations read(ResourceManager resources) {
        return CACHE.asMap().computeIfAbsent(resources, AtlasTranslations::load);
    }

    public static String signText(ResourceManager resources, Name name) {
        return read(resources).render(name, "zh_cn");
    }

    private static AtlasTranslations load(ResourceManager resources) {
        Map<String, Words> languages = new HashMap<>();
        Map<Identifier, List<Resource>> files = resources.listResourceStacks(DIRECTORY, id -> id.getPath().endsWith(".json"));
        for (Map.Entry<Identifier, List<Resource>> entry : files.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            Identifier id = entry.getKey();
            String path = id.getPath();
            String file = path.substring(path.lastIndexOf('/') + 1);
            String code = file.substring(0, file.length() - ".json".length());
            for (Resource resource : entry.getValue()) {
                try (BufferedReader reader = resource.openAsReader()) {
                    AtlasName.LANGUAGE.parse(JsonOps.INSTANCE, new JsonPrimitive(code)).getOrThrow();
                    Words words = Words.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseReader(reader)).getOrThrow();
                    languages.merge(code, words, Words::overlay);
                } catch (IOException | RuntimeException e) {
                    Sect.LOGGER.error("Invalid atlas translation {} in pack {}", id, resource.sourcePackId(), e);
                }
            }
        }
        return new AtlasTranslations(languages);
    }

    AtlasName render(Name name) {
        return this.render(name, Optional.empty());
    }

    AtlasName render(Name name, Optional<Identifier> modifier) {
        Map<String, String> localized = new HashMap<>();
        this.languages.forEach((locale, words) -> {
            if (locale.equals(AtlasName.DEFAULT_LANGUAGE) || words.complete(name)
                    && (modifier.isEmpty() || words.terms.containsKey(modifier.get())))
                localized.put(locale, words.render(name, modifier));
        });
        return new AtlasName(localized);
    }

    String render(Name name, String locale) {
        Words words = this.languages.getOrDefault(locale, EMPTY);
        return (words.complete(name) ? words : this.languages.get(AtlasName.DEFAULT_LANGUAGE)).render(name);
    }

    private static DataResult<String> validateFormat(String text, boolean qualified) {
        String remainder = text;
        String[] fields = qualified ? new String[]{"{prefix}", "{root}", "{suffix}", "{qualifier}"}
                : new String[]{"{prefix}", "{root}", "{suffix}"};
        for (String field : fields) {
            int index = remainder.indexOf(field);
            if (index < 0 || index != remainder.lastIndexOf(field))
                return DataResult.error(() -> "Expected exactly one " + field);
            remainder = remainder.replace(field, "");
        }
        return plain(text) && remainder.indexOf('{') < 0 && remainder.indexOf('}') < 0 ? DataResult.success(text) : DataResult.error(() -> "Invalid atlas name format");
    }

    private static boolean plain(String text) {
        return text.chars().noneMatch(ch -> Character.isISOControl(ch) || ch == '§');
    }

    public record Words(Map<Identifier, String> terms, Optional<String> format, Optional<String> qualifiedFormat) {
        private static final Codec<String> TERM = Codec.string(1, MAX_TERM_LENGTH).validate(text ->
                !text.isBlank() && text.equals(text.strip()) && plain(text) && text.indexOf('{') < 0 && text.indexOf('}') < 0
                        ? DataResult.success(text) : DataResult.error(() -> "Atlas terms must be plain text without braces or outer spaces"));
        private static final Codec<Words> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.unboundedMap(Identifier.CODEC, TERM).optionalFieldOf("terms", Map.of()).forGetter(Words::terms),
                Codec.string(1, 70).validate(text -> validateFormat(text, false)).optionalFieldOf("format").forGetter(Words::format),
                Codec.string(1, 70).validate(text -> validateFormat(text, true)).optionalFieldOf("qualified_format").forGetter(Words::qualifiedFormat)
        ).apply(i, Words::new));

        private Words overlay(Words newer) {
            Map<Identifier, String> combined = new HashMap<>(this.terms);
            combined.putAll(newer.terms);
            return new Words(combined, newer.format.or(() -> this.format), newer.qualifiedFormat.or(() -> this.qualifiedFormat));
        }

        private boolean complete(Name name) {
            return this.terms.containsKey(name.prefix()) && this.terms.containsKey(name.root()) && this.terms.containsKey(name.suffix());
        }

        private String render(Name name) {
            return this.render(name, Optional.empty());
        }

        private String render(Name name, Optional<Identifier> modifier) {
            String prefix = this.term(name.prefix());
            if (modifier.isPresent()) {
                String join = this.format.orElse(DEFAULT_FORMAT).contains("{prefix}{root}") ? "" : " ";
                prefix = this.term(modifier.get()) + join + prefix;
            }
            return (name.qualifier().isEmpty() ? this.format.orElse(DEFAULT_FORMAT) : this.qualifiedFormat.orElse(DEFAULT_QUALIFIED))
                    .replace("{prefix}", prefix)
                    .replace("{root}", this.term(name.root()))
                    .replace("{suffix}", this.term(name.suffix()))
                    .replace("{qualifier}", name.qualifier());
        }

        private String term(Identifier id) {
            String text = this.terms.get(id);
            if (text != null) return text;
            String path = id.getPath();
            String last = path.substring(path.lastIndexOf('/') + 1).replace('_', ' ');
            return last.isBlank() ? id.toString().substring(0, Math.min(id.toString().length(), MAX_TERM_LENGTH)) : last.substring(0, Math.min(last.length(), MAX_TERM_LENGTH));
        }
    }
}
