package com.iafenvoy.mxt.sect.registry;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.item.ContinentCompassItem;
import com.iafenvoy.mxt.sect.item.ContinentMapItem;
import com.iafenvoy.mxt.sect.item.PlateMapItem;
import com.iafenvoy.mxt.sect.item.SectMapItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@EventBusSubscriber
public final class SectItems {
    public static final DeferredRegister.Items REGISTRY = DeferredRegister.createItems(Sect.MOD_ID);

    public static final DeferredItem<ContinentMapItem> CONTINENT_MAP = REGISTRY.registerItem("continent_map", ContinentMapItem::new, properties -> properties.stacksTo(1));
    public static final DeferredItem<PlateMapItem> PLATE_MAP = REGISTRY.registerItem("plate_map", PlateMapItem::new, properties -> properties.stacksTo(1));
    public static final DeferredItem<SectMapItem> SECT_MAP = REGISTRY.registerItem("sect_map", SectMapItem::new, properties -> properties.stacksTo(1));
    public static final DeferredItem<ContinentCompassItem> CONTINENT_COMPASS = REGISTRY.registerItem("continent_compass", properties -> new ContinentCompassItem(properties, false), properties -> properties.stacksTo(1));
    public static final DeferredItem<ContinentCompassItem> EXPLORER_COMPASS = REGISTRY.registerItem("explorer_compass", properties -> new ContinentCompassItem(properties, true), properties -> properties.stacksTo(1));

    @SubscribeEvent
    public static void appendItems(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(CreativeModeTabs.TOOLS_AND_UTILITIES)) {
            event.accept(CONTINENT_MAP.get());
            event.accept(PLATE_MAP.get());
            event.accept(SECT_MAP.get());
            event.accept(CONTINENT_COMPASS.get());
            event.accept(EXPLORER_COMPASS.get());
        }
    }
}
