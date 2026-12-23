package com.iafenvoy.mxt.sect.item;

import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.ContinentMapService;
import com.iafenvoy.mxt.sect.registry.SectDataComponents;
import com.iafenvoy.saturn.data.naming.LocalizedName;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.NonNull;

import java.util.function.Consumer;

public final class ContinentMapItem extends Item {
    public ContinentMapItem(Properties properties) {
        super(properties);
    }

    @Override
    public @NonNull Component getName(@NonNull ItemStack stack) {
        LocalizedName name = stack.get(SectDataComponents.ATLAS_NAME);
        return name == null ? super.getName(stack) : Component.translatable("atlas.sect.named_chart", name.displayName());
    }

    @SuppressWarnings("deprecation")
    @Override
    public void appendHoverText(ItemStack stack, @NonNull TooltipContext context, @NonNull TooltipDisplay display, @NonNull Consumer<Component> lines, @NonNull TooltipFlag flags) {
        ContinentId id = stack.get(SectDataComponents.CONTINENT);
        if (id != null && display.shows(SectDataComponents.CONTINENT.get()))
            lines.accept(Component.translatable("atlas.sect.bound", id.x(), id.z(), id.dimension().identifier().toString()));
    }

    @Override
    public @NonNull InteractionResult use(@NonNull Level level, @NonNull Player player, @NonNull InteractionHand hand) {
        if (player instanceof ServerPlayer serverPlayer)
            ContinentMapService.use(serverPlayer, player.getItemInHand(hand));
        return InteractionResult.SUCCESS;
    }
}
