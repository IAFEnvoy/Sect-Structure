package com.iafenvoy.mxt.sect.registry;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentCompassItem;
import com.iafenvoy.mxt.sect.atlas.ContinentMapItem;
import com.iafenvoy.mxt.sect.atlas.PlateMapItem;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class SectItems {
    public static final DeferredRegister.Items REGISTRY = DeferredRegister.createItems(Sect.MOD_ID);

    public static final DeferredItem<ContinentMapItem> CONTINENT_MAP = REGISTRY.registerItem("continent_map", ContinentMapItem::new, properties -> properties.stacksTo(1));
    public static final DeferredItem<PlateMapItem> PLATE_MAP = REGISTRY.registerItem("plate_map", PlateMapItem::new, properties -> properties.stacksTo(1));
    public static final DeferredItem<ContinentCompassItem> CONTINENT_COMPASS = REGISTRY.registerItem("continent_compass", properties -> new ContinentCompassItem(properties, false), properties -> properties.stacksTo(1));
    public static final DeferredItem<ContinentCompassItem> EXPLORER_COMPASS = REGISTRY.registerItem("explorer_compass", properties -> new ContinentCompassItem(properties, true), properties -> properties.stacksTo(1));
}
