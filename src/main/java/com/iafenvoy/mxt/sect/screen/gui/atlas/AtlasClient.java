package com.iafenvoy.mxt.sect.screen.gui.atlas;

import com.iafenvoy.mxt.sect.atlas.AtlasName;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.model.AtlasSheet;
import com.iafenvoy.mxt.sect.atlas.storage.AtlasSheetStore;
import com.iafenvoy.mxt.sect.registry.SectDataComponents;
import com.iafenvoy.mxt.sect.registry.SectItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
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
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.jspecify.annotations.Nullable;

import java.io.IOException;

@EventBusSubscriber(Dist.CLIENT)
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

    public static void openSheet(AtlasSheet sheet, byte[] packedPixels) throws IOException {
        Minecraft mc = Minecraft.getInstance();
        Opening request = opening;
        ItemStack stack = request == null ? null : request.stack();
        int slot = -1;
        if (stack != null && sheet.id().equals(stack.get(SectDataComponents.CONTINENT))) {
            slot = request.slot();
            opening = null;
            if (mc.player != null) stack = namedStack(mc.player.getInventory(), slot, stack, sheet.name());
        } else stack = null;
        if (map(sheet.id()) != null) return;
        mc.setScreen(new ContinentMapScreen(sheet, AtlasSheetStore.unpack(packedPixels), stack, slot, mc.getLanguageManager().getSelected()));
    }

    private static @Nullable ContinentMapScreen map(ContinentId id) {
        Screen screen = Minecraft.getInstance().screen;
        if (screen instanceof AtlasSettingsScreen settings) screen = settings.map();
        return screen instanceof ContinentMapScreen map && id.equals(map.continentId()) ? map : null;
    }

    // A map opened for the first time can receive its localized item name from the server.
    static ItemStack namedStack(Inventory inventory, int slot, ItemStack original, AtlasName atlasName) {
        ItemStack current = inventory.getItem(slot);
        Component name = atlasName.chartItemName();
        if (current == original || !name.equals(current.get(DataComponents.ITEM_NAME)) || name.equals(original.get(DataComponents.ITEM_NAME)))
            return original;
        ItemStack renamed = original.copy();
        renamed.set(DataComponents.ITEM_NAME, name);
        return ItemStack.matches(renamed, current) ? current : original;
    }
}
