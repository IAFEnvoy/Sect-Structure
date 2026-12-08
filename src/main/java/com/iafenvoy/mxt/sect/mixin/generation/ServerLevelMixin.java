package com.iafenvoy.mxt.sect.mixin.generation;

import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.dimension.LevelStem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.OptionalLong;

@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin {
    // Supply the salt before construction of the biome manager, chunk cache and structure checks.
    @ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/dimension/LevelStem;seedOverride()Ljava/util/OptionalLong;"), require = 2)
    private static OptionalLong sect$seedWithSalt(OptionalLong override, @Local(argsOnly = true) MinecraftServer server,
                                                  @Local(argsOnly = true) LevelStem stem) {
        if (override.isPresent() || !(stem.generator() instanceof CultivationRealmChunkGenerator realm) || realm.salt() == 0)
            return override;
        return OptionalLong.of(realm.saltedSeed(server.getWorldGenSettings().options().seed()));
    }
}
