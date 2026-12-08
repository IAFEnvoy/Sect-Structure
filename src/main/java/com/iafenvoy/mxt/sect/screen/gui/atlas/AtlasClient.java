package com.iafenvoy.mxt.sect.screen.gui.atlas;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.model.AtlasMarker;
import com.iafenvoy.mxt.sect.atlas.model.AtlasRoad;
import com.iafenvoy.mxt.sect.atlas.storage.AtlasSheetStore;
import com.iafenvoy.mxt.sect.network.payload.AtlasRoadPreviewsS2CPayload.RoadPreview;
import com.iafenvoy.mxt.sect.network.payload.AtlasSheetS2CPayload;
import com.iafenvoy.mxt.sect.network.payload.PlateMapS2CPayload;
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
import java.util.List;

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

    public static void openPlateMap(PlateMapS2CPayload chart) {
        Minecraft.getInstance().setScreen(new PlateMapScreen(chart));
    }

    public static void openSheet(AtlasSheetS2CPayload sheet) throws IOException {
        Minecraft mc = Minecraft.getInstance();
        Opening request = opening;
        ItemStack stack = request == null ? null : request.stack();
        int slot = -1;
        if (stack != null && sheet.id().equals(stack.get(SectDataComponents.CONTINENT))) {
            slot = request.slot();
            opening = null;
            if (mc.player != null) stack = namedStack(mc.player.getInventory(), slot, stack, sheet);
        } else stack = null;
        if (map(sheet.id()) != null) return;
        mc.setScreen(new ContinentMapScreen(sheet, AtlasSheetStore.unpack(sheet.pixels()), stack, slot,
                mc.getLanguageManager().getSelected()));
    }

    public static void updateMarks(ContinentId id, List<AtlasMarker> entries) {
        ContinentMapScreen map = map(id);
        if (map != null) map.update(entries);
    }

    public static void updateSurvey(ContinentId id, int tile, byte[] samples) {
        ContinentMapScreen map = map(id);
        if (map != null) map.survey(tile, samples);
    }

    public static void updateRoads(ContinentId id, List<AtlasRoad> entries) {
        ContinentMapScreen map = map(id);
        if (map != null) map.addRoads(entries);
    }

    public static void updateRoadPreviews(ContinentId id, List<RoadPreview> routes) {
        ContinentMapScreen map = map(id);
        if (map != null) map.updateRoadPreviews(routes);
    }

    public static void updateRoadChunks(ContinentId id, List<Long> chunks) {
        ContinentMapScreen map = map(id);
        if (map != null) map.updateRoadChunks(chunks);
    }

    public static void setLoading(ContinentId id, boolean loading) {
        ContinentMapScreen map = map(id);
        if (map != null) map.setLoading(loading);
    }

    private static @Nullable ContinentMapScreen map(ContinentId id) {
        Screen screen = Minecraft.getInstance().screen;
        if (screen instanceof AtlasSettingsScreen settings) screen = settings.map();
        return screen instanceof ContinentMapScreen map && id.equals(map.sheet.id()) ? map : null;
    }

    // A map opened for the first time can receive its localized item name from the server.
    static ItemStack namedStack(Inventory inventory, int slot, ItemStack original, AtlasSheetS2CPayload sheet) {
        ItemStack current = inventory.getItem(slot);
        Component name = sheet.name().chartItemName();
        if (current == original || !name.equals(current.get(DataComponents.ITEM_NAME))
                || name.equals(original.get(DataComponents.ITEM_NAME))) return original;
        ItemStack renamed = original.copy();
        renamed.set(DataComponents.ITEM_NAME, name);
        return ItemStack.matches(renamed, current) ? current : original;
    }
}
