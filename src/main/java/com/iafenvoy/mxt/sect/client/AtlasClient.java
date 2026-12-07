package com.iafenvoy.mxt.sect.client;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.AtlasPackets;
import com.iafenvoy.mxt.sect.atlas.AtlasSheetStore;
import com.iafenvoy.mxt.sect.registry.SectDataComponents;
import com.iafenvoy.mxt.sect.registry.SectItems;
import com.iafenvoy.mxt.sect.worldgen.dimension.PlateCartography;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.jspecify.annotations.Nullable;

import java.io.IOException;

@EventBusSubscriber(modid = Sect.MOD_ID, value = Dist.CLIENT)
public final class AtlasClient {
    private record Opening(ItemStack stack, int slot) {
    }

    private static @Nullable Opening opening;

    @SubscribeEvent
    public static void useMap(PlayerInteractEvent.RightClickItem event) {
        if (event.getEntity() instanceof LocalPlayer player && event.getItemStack().is(SectItems.CONTINENT_MAP)
                && event.getItemStack().has(SectDataComponents.CONTINENT)) {
            int slot = event.getHand() == InteractionHand.MAIN_HAND ? player.getInventory().getSelectedSlot() : Inventory.SLOT_OFFHAND;
            opening = new Opening(event.getItemStack(), slot);
        }
    }

    @SubscribeEvent
    public static void clearOpening(ClientPlayerNetworkEvent.LoggingOut event) {
        opening = null;
    }

    @SubscribeEvent
    public static void register(RegisterClientPayloadHandlersEvent event) {
        event.register(AtlasPackets.PlateMap.TYPE, (chart, context) -> {
            if (chart.land().length == PlateCartography.SIZE * PlateCartography.SIZE && chart.reach() > 0)
                Minecraft.getInstance().setScreen(new PlateMapScreen(chart));
        });
        event.register(
                AtlasPackets.Sheet.TYPE,
                (p, c) -> {
                    Minecraft mc = Minecraft.getInstance();
                    Opening request = opening;
                    ItemStack stack = request == null ? null : request.stack();
                    int slot = -1;
                    if (stack != null && p.id().equals(stack.get(SectDataComponents.CONTINENT))) {
                        slot = request.slot();
                        opening = null;
                        if (mc.player != null) stack = namedStack(mc.player.getInventory(), slot, stack, p);
                    } else stack = null;
                    if (mc.screen instanceof ContinentMapScreen s && s.sheet.id().equals(p.id()))
                        return;
                    try {
                        mc.setScreen(new ContinentMapScreen(p, AtlasSheetStore.unpack(p.pixels()), stack, slot,
                                mc.getLanguageManager().getSelected()));
                    } catch (IOException e) {
                        Sect.LOGGER.error("Invalid continent map", e);
                        c.player().sendOverlayMessage(Component.translatable("atlas.sect.failed"));
                    }
                });
        event.register(
                AtlasPackets.Marks.TYPE,
                (p, c) -> {
                    if (Minecraft.getInstance().screen instanceof ContinentMapScreen s
                            && s.sheet.id().equals(p.id())) s.update(p.entries());
                });
        event.register(
                AtlasPackets.Roads.TYPE,
                (p, c) -> {
                    if (Minecraft.getInstance().screen instanceof ContinentMapScreen s
                            && s.sheet.id().equals(p.id())) s.addRoads(p.entries());
                });
        event.register(
                AtlasPackets.RoadPreviews.TYPE,
                (p, c) -> {
                    if (Minecraft.getInstance().screen instanceof ContinentMapScreen s
                            && s.sheet.id().equals(p.id())) s.updateRoadPreviews(p.routes());
                });
        event.register(
                AtlasPackets.Survey.TYPE,
                (p, c) -> {
                    if (Minecraft.getInstance().screen instanceof ContinentMapScreen s
                            && s.sheet.id().equals(p.id())) s.survey(p);
                });
    }

    // A map opened for the first time can receive its localized item name from the server.
    static ItemStack namedStack(Inventory inventory, int slot, ItemStack original, AtlasPackets.Sheet sheet) {
        ItemStack current = inventory.getItem(slot);
        Component name = sheet.name().chartItemName();
        if (current == original || !name.equals(current.get(DataComponents.ITEM_NAME))
                || name.equals(original.get(DataComponents.ITEM_NAME))) return original;
        ItemStack renamed = original.copy();
        renamed.set(DataComponents.ITEM_NAME, name);
        return ItemStack.matches(renamed, current) ? current : original;
    }
}
