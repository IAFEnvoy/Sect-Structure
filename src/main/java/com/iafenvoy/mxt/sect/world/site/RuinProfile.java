package com.iafenvoy.mxt.sect.world.site;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.jspecify.annotations.NonNull;

/**
 * Store the numeric parameters, not a potentially changed registry reference, in the start.
 */
public record RuinProfile(double weathering, double moss, double collapse, boolean extinguish, Timber timber) {
    // Restrict replacements to solid planks: a data pack cannot turn a beam into a fluid or container.
    public enum Timber implements StringRepresentable {
        SPRUCE("minecraft:spruce_planks", Blocks.SPRUCE_PLANKS),
        OAK("minecraft:oak_planks", Blocks.OAK_PLANKS),
        DARK_OAK("minecraft:dark_oak_planks", Blocks.DARK_OAK_PLANKS);

        private final String id;
        final Block block;

        Timber(String id, Block block) {
            this.id = id;
            this.block = block;
        }

        @Override
        public @NonNull String getSerializedName() {
            return this.id;
        }
    }

    private static final Codec<Double> CHANCE = Codec.doubleRange(0, 1);
    public static final Codec<RuinProfile> CODEC = RecordCodecBuilder.create(i -> i.group(
            CHANCE.fieldOf("weathering").forGetter(RuinProfile::weathering),
            CHANCE.fieldOf("moss").forGetter(RuinProfile::moss),
            CHANCE.fieldOf("collapse").forGetter(RuinProfile::collapse),
            Codec.BOOL.fieldOf("extinguish").forGetter(RuinProfile::extinguish),
            StringRepresentable.fromValues(Timber::values).optionalFieldOf("timber", Timber.SPRUCE).forGetter(RuinProfile::timber)
    ).apply(i, RuinProfile::new));
}
