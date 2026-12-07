package com.iafenvoy.mxt.sect.item;

import com.iafenvoy.mxt.sect.atlas.AtlasService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.NonNull;

public final class PlateMapItem extends Item {
    public PlateMapItem(Properties properties) {
        super(properties);
    }

    @Override
    public @NonNull InteractionResult use(@NonNull Level level, @NonNull Player player, @NonNull InteractionHand hand) {
        if (player instanceof ServerPlayer serverPlayer) AtlasService.openPlateMap(serverPlayer);
        return InteractionResult.SUCCESS;
    }
}
