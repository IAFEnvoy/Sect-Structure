package com.iafenvoy.mxt.sect.atlas;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Pattern;

public record AtlasName(Map<String, String> translations) {
    public static final String DEFAULT_LANGUAGE = "en_us";
    public static final int MAX_LANGUAGES = 128;
    public static final int MAX_LENGTH = 160;
    private static final Pattern LOCALE = Pattern.compile("[a-z0-9]+(?:_[a-z0-9]+)*");
    public static final Codec<String> LANGUAGE = Codec.string(2, 16).validate(code -> LOCALE.matcher(code).matches() ? DataResult.success(code) : DataResult.error(() -> "Invalid atlas language " + code));
    public static final Codec<AtlasName> CODEC = Codec.unboundedMap(LANGUAGE, Codec.string(1, MAX_LENGTH))
            .validate(names -> names.containsKey(DEFAULT_LANGUAGE) && names.size() <= MAX_LANGUAGES ? DataResult.success(names) : DataResult.error(() -> "Atlas name needs en_us and at most " + MAX_LANGUAGES + " languages"))
            .xmap(AtlasName::new, AtlasName::translations);
    private static final StreamCodec<ByteBuf, Map<String, String>> TRANSLATIONS_STREAM = ByteBufCodecs.map(HashMap::new, ByteBufCodecs.stringUtf8(16), ByteBufCodecs.stringUtf8(MAX_LENGTH), MAX_LANGUAGES);
    public static final StreamCodec<ByteBuf, AtlasName> STREAM = TRANSLATIONS_STREAM.map(AtlasName::new, AtlasName::translations);
    private static Supplier<String> displayLanguage = () -> DEFAULT_LANGUAGE;

    public AtlasName {
        translations = Map.copyOf(translations);
    }

    public static void setDisplayLanguage(Supplier<String> language) {
        displayLanguage = language;
    }

    public String localized(String language) {
        String code = language.toLowerCase(Locale.ROOT).replace('-', '_');
        String name = this.translations.get(code);
        if (name != null) return name;
        int separator = code.indexOf('_');
        if (separator >= 0) {
            name = this.translations.get(code.substring(0, separator));
            if (name != null) return name;
            if (code.startsWith("zh_") && this.translations.containsKey("zh_cn")) return this.translations.get("zh_cn");
        }
        return this.translations.get(DEFAULT_LANGUAGE);
    }

    public Component displayName() {
        return Component.literal(this.localized(displayLanguage.get()));
    }
}
