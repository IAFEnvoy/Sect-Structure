package com.iafenvoy.mxt.sect.mixin.generation;

import com.iafenvoy.mxt.sect.Sect;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.Noises;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(Noises.class)
public abstract class NoisesMixin {
    @Unique
    private static final Identifier CULTIVATION_SEED_SALT = Sect.id("lingyu_seed");
    @Unique
    private static final Identifier SNOW_SCOUR_SALT = Sect.id("lingyu/snow_scour");

    // Keep published seed streams while the registry and datapacks use the new IDs.
    @ModifyArg(method = "instantiate", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/PositionalRandomFactory;fromHashOf(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/util/RandomSource;"))
    private static Identifier sect$keepCultivationNoiseSalt(Identifier id) {
        if (!id.getNamespace().equals(Sect.MOD_ID)) return id;
        return switch (id.getPath()) {
            case "cultivation_realm_seed" -> CULTIVATION_SEED_SALT;
            case "cultivation_realm/snow_scour" -> SNOW_SCOUR_SALT;
            default -> id;
        };
    }
}
