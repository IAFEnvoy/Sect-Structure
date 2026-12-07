package com.iafenvoy.mxt.sect.atlas;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

public record AtlasName(String zh, String en) {
    private static final int LIMIT = 96;
    public static final Codec<AtlasName> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.string(1, LIMIT).fieldOf("zh_cn").forGetter(AtlasName::zh),
            Codec.string(1, LIMIT).fieldOf("en_us").forGetter(AtlasName::en)
    ).apply(i, AtlasName::new));
    public static final StreamCodec<ByteBuf, AtlasName> STREAM =
            StreamCodec.composite(
                    ByteBufCodecs.stringUtf8(LIMIT),
                    AtlasName::zh,
                    ByteBufCodecs.stringUtf8(LIMIT),
                    AtlasName::en,
                    AtlasName::new);

    // Three terms and a possible domain qualifier must fit inside the wire limit.
    private static final Codec<String> TERM =
            Codec.string(1, 24)
                    .validate(
                            value ->
                                    value.isBlank()
                                            || !value.equals(value.strip())
                                            || value.chars()
                                            .anyMatch(
                                                    ch ->
                                                            Character.isISOControl(
                                                                    ch)
                                                                    || ch == '§')
                                            ? DataResult.error(
                                            () ->
                                                    "Name terms must be non-blank plain"
                                                            + " text without outer spaces")
                                            : DataResult.success(value));
    public static final Codec<AtlasName> TERM_CODEC =
            RecordCodecBuilder.create(
                    i ->
                            i.group(
                                            TERM.fieldOf("zh_cn").forGetter(AtlasName::zh),
                                            TERM.fieldOf("en_us").forGetter(AtlasName::en))
                                    .apply(i, AtlasName::new));

    public String localized(String language) {
        return language.startsWith("zh_") ? this.zh : this.en;
    }

    public Component chartItemName() {
        return Component.translatableWithFallback("atlas.sect.named_chart_item", "Chart of %2$s", this.zh, this.en);
    }
}
