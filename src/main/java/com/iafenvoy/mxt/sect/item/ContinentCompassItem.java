package com.iafenvoy.mxt.sect.item;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.atlas.AtlasName;
import com.iafenvoy.mxt.sect.atlas.AtlasService;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNamingData;
import com.iafenvoy.mxt.sect.registry.SectDataComponents;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan.Site;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.LodestoneTracker;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Uses vanilla's compass dial with a geographic target that needs no lodestone or loaded chunk.
 */
public final class ContinentCompassItem extends Item {
    private static final int UPDATE_INTERVAL = 20;

    private record Reading(CultivationRealmPlan plan, int x, int z, @Nullable Site target) {
    }

    private static final Cache<ServerPlayer, Reading> NEAREST = CacheBuilder.newBuilder().weakKeys().build();

    private final boolean automatic;

    public ContinentCompassItem(Properties properties, boolean automatic) {
        super(properties);
        this.automatic = automatic;
    }

    @Override
    public @NonNull InteractionResult use(@NonNull Level level, @NonNull Player player, @NonNull InteractionHand hand) {
        if (player instanceof ServerPlayer serverPlayer) this.use(serverPlayer, player.getItemInHand(hand));
        return InteractionResult.SUCCESS;
    }

    private void use(ServerPlayer player, ItemStack stack) {
        ServerLevel level = player.level();
        ContinentId id = this.automatic ? null : stack.get(SectDataComponents.CONTINENT);
        if (id != null && !id.dimension().equals(level.dimension())) {
            player.sendOverlayMessage(text("bound_dimension", id.dimension().identifier().toString()));
            return;
        }
        if (!AtlasService.supported(level)) {
            player.sendOverlayMessage(text("wrong_dimension"));
            return;
        }
        CultivationRealmPlan plan = AtlasService.plan(level);
        boolean binding = !this.automatic && id == null;
        int x = player.getBlockX(), z = player.getBlockZ();
        Site site = this.automatic ? nearest(player, plan, x, z)
                : binding ? AtlasService.nearbyContinent(x, z, plan) : boundSite(plan, id);
        if (site == null) {
            setTarget(stack, level.dimension(), null);
            player.sendOverlayMessage(text(this.automatic ? "no_neighbor" : binding ? "no_continent" : "missing"));
            return;
        }
        setTarget(stack, level.dimension(), site);
        AtlasName name = continentName(level, site, plan);
        if (!this.automatic) nameCompass(stack, name);
        if (binding) {
            stack.set(SectDataComponents.CONTINENT, ContinentId.of(site, level.dimension()));
            level.playSound(null, player.blockPosition(), SoundEvents.LODESTONE_COMPASS_LOCK, SoundSource.PLAYERS, 1, 1);
            player.sendOverlayMessage(text("bound", name.zh(), name.en()));
        } else {
            long distance = Math.round(Math.hypot(player.getX() - (site.centerX() + .5), player.getZ() - (site.centerZ() + .5)));
            player.sendOverlayMessage(text("target", name.zh(), name.en(), distance));
        }
    }

    @Override
    public void inventoryTick(@NonNull ItemStack stack, @NonNull ServerLevel level, @NonNull Entity owner, @Nullable EquipmentSlot slot) {
        if (!(owner instanceof ServerPlayer player)) return;
        if (this.automatic) {
            if (!AtlasService.supported(level)) setTarget(stack, level.dimension(), null);
            else if ((level.getGameTime() + player.getId()) % UPDATE_INTERVAL == 0)
                setTarget(stack, level.dimension(), nearest(player, AtlasService.plan(level), player.getBlockX(), player.getBlockZ()));
            return;
        }
        if ((level.getGameTime() + player.getId()) % UPDATE_INTERVAL != 0) return;
        ContinentId id = stack.get(SectDataComponents.CONTINENT);
        ServerLevel targetLevel = id == null ? level : level.getServer().getLevel(id.dimension());
        if (!AtlasService.supported(targetLevel)) {
            setTarget(stack, level.dimension(), null);
            return;
        }
        CultivationRealmPlan plan = AtlasService.plan(targetLevel);
        Site site = boundSite(plan, id);
        setTarget(stack, targetLevel.dimension(), site);
        if (site != null) nameCompass(stack, continentName(targetLevel, site, plan));
    }

    private static @Nullable Site boundSite(CultivationRealmPlan plan, @Nullable ContinentId id) {
        if (id == null || !id.withinWorldGrid()) return null;
        return plan.siteInWorld(id.x(), id.z());
    }

    private static @Nullable Site nearest(ServerPlayer player, CultivationRealmPlan plan, int x, int z) {
        Reading cached = NEAREST.getIfPresent(player);
        if (cached != null && cached.plan == plan && cached.x == x && cached.z == z) return cached.target;
        Site target = plan.nearestSite(x, z, plan.mainlandAt(x, z));
        NEAREST.put(player, new Reading(plan, x, z, target));
        return target;
    }

    private static void setTarget(ItemStack stack, ResourceKey<Level> dimension, @Nullable Site site) {
        LodestoneTracker current = stack.get(DataComponents.LODESTONE_TRACKER);
        if (site == null) {
            if (current != null) stack.remove(DataComponents.LODESTONE_TRACKER);
            return;
        }
        BlockPos position = new BlockPos((int) site.centerX(), CultivationRealmPlan.SEA, (int) site.centerZ());
        GlobalPos target = GlobalPos.of(dimension, position);
        if (current == null || current.tracked() || current.target().filter(target::equals).isEmpty())
            stack.set(DataComponents.LODESTONE_TRACKER, new LodestoneTracker(Optional.of(target), false));
    }

    private static AtlasName continentName(ServerLevel level, Site site, CultivationRealmPlan plan) {
        return AtlasNamingData.get(level).continent(level.getSeed(), level.dimension().identifier(), ContinentId.of(site, level.dimension()), plan);
    }

    private static void nameCompass(ItemStack stack, AtlasName name) {
        Component label = text("named", name.zh(), name.en());
        if (!Objects.equals(stack.get(DataComponents.ITEM_NAME), label)) stack.set(DataComponents.ITEM_NAME, label);
    }

    @Override
    public void appendHoverText(@NonNull ItemStack stack, @NonNull TooltipContext context, @NonNull TooltipDisplay display, @NonNull Consumer<Component> lines, @NonNull TooltipFlag flags) {
        if (this.automatic) lines.accept(text("auto_hint"));
        else if (!stack.has(SectDataComponents.CONTINENT)) lines.accept(text("bind_hint"));
        else if (display.shows(SectDataComponents.CONTINENT.get())) {
            ContinentId id = stack.get(SectDataComponents.CONTINENT);
            lines.accept(Component.translatable("atlas.sect.bound", id.x(), id.z(), id.dimension().identifier().toString()));
        }
    }

    private static Component text(String key, Object... arguments) {
        return Component.translatable("compass.sect." + key, arguments);
    }
}
