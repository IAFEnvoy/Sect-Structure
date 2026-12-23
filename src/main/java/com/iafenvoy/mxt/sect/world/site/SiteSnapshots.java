package com.iafenvoy.mxt.sect.world.site;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.api.*;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.registry.SectResourceKeys;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainLandform;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainWorksPiece;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Publishers run on the server thread. Generation only sees the volatile immutable index.
 */
@EventBusSubscriber
public final class SiteSnapshots {
    private static final Map<ChunkGeneratorStructureState, SiteSnapshots> WORLDS = new ConcurrentHashMap<>();
    private static final Set<Identifier> PRIMARY = Set.of(SectInfo.Tier.SMALL.structure(), SectInfo.Tier.MEDIUM.structure(),
            SectInfo.Tier.LARGE.structure(), SectInfo.Tier.ENORMOUS.structure());
    private static final Identifier DEFAULT_PROFILE = Sect.id("abandoned");
    private static final Identifier LARGE_DISTRICT = Sect.id("large_district"), ENORMOUS_DISTRICT = Sect.id("enormous_district");
    private final MinecraftServer server;
    private final ResourceKey<Level> dimension;
    private final Registry<RuinProfile> profiles;
    private final CampusLocks.Decisions locks;
    private final Map<String, Map<SectSiteId, SectSiteAppearance>> publishers = new TreeMap<>();
    private volatile Map<SectSiteId, SectSiteAppearance> current = Map.of();

    SiteSnapshots(ServerLevel level) {
        this.server = level.getServer();
        this.dimension = level.dimension();
        this.profiles = level.registryAccess().lookupOrThrow(SectResourceKeys.RUIN_PROFILE);
        this.locks = level.getDataStorage().computeIfAbsent(CampusLocks.TYPE).decisions;
    }

    static void attach(ChunkGeneratorStructureState state, SiteSnapshots snapshots) {
        WORLDS.putIfAbsent(state, snapshots);
    }

    static void detach(ChunkGeneratorStructureState state) {
        WORLDS.remove(state);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void load(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && CultivationRealmChunkGenerator.supports(level))
            attach(level.getChunkSource().getGeneratorState(), new SiteSnapshots(level));
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) detach(level.getChunkSource().getGeneratorState());
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        WORLDS.values().removeIf(world -> world.server == event.getServer());
    }

    public static void rebind(ServerLevel level) {
        if (SectApi.supports(level)) WORLDS.put(level.getChunkSource().getGeneratorState(), new SiteSnapshots(level));
    }

    public static void clear(ServerLevel level) {
        SiteSnapshots world = WORLDS.get(level.getChunkSource().getGeneratorState());
        if (world == null) return;
        world.publishers.clear();
        world.current = Map.of();
    }

    public static void publish(ServerLevel level, Identifier publisher, Map<SectSiteId, SectSiteAppearance> entries) {
        SiteSnapshots world = WORLDS.get(level.getChunkSource().getGeneratorState());
        if (world == null) {
            if (entries.isEmpty()) return;
            if (!SectApi.supports(level)) throw new IllegalArgumentException("Not an active Sect level");
            rebind(level);
            world = WORLDS.get(level.getChunkSource().getGeneratorState());
        }
        Map<SectSiteId, SectSiteAppearance> copy = Map.copyOf(entries);
        for (SectSiteId id : copy.keySet()) {
            if (!level.dimension().equals(id.continent().dimension()) || !id.continent().withinWorldGrid()
                    || !PRIMARY.contains(id.start().structure()))
                throw new IllegalArgumentException("Invalid primary site: " + id);
        }
        if (copy.isEmpty()) world.publishers.remove(publisher.toString());
        else world.publishers.put(publisher.toString(), copy);
        Map<SectSiteId, SectSiteAppearance> merged = new HashMap<>();
        world.publishers.values().forEach(source -> source.forEach(merged::putIfAbsent));
        world.current = Map.copyOf(merged);
    }

    public static void update(ServerLevel level, Identifier publisher, SectSiteId id, SectSiteAppearance value) {
        SiteSnapshots world = WORLDS.get(level.getChunkSource().getGeneratorState());
        Map<SectSiteId, SectSiteAppearance> entries = new HashMap<>();
        if (world != null) entries.putAll(world.publishers.getOrDefault(publisher.toString(), Map.of()));
        entries.put(id, value);
        publish(level, publisher, entries);
    }

    public static SectSiteAppearance current(ServerLevel level, SectSiteId id) {
        SiteSnapshots world = WORLDS.get(level.getChunkSource().getGeneratorState());
        if (world == null) return SectSiteAppearance.DEFAULT;
        Map<SectSiteId, SectSiteAppearance> entries = world.current;
        SectSiteAppearance direct = entries.get(id);
        if (direct != null) return direct;
        // The chart records the physical SMALL marker after a downgrade. Only accept an unambiguous alias.
        if (entries.isEmpty() || !id.start().structure().equals(SectInfo.Tier.SMALL.structure()))
            return SectSiteAppearance.DEFAULT;
        SectSiteAppearance alias = null;
        for (SectInfo.Tier tier : SectInfo.Tier.values()) {
            SectSiteAppearance value = entries.get(new SectSiteId(id.continent(), new SectInfo.Id(tier.structure(), id.start().startChunk())));
            if (value == null) continue;
            if (alias != null) return SectSiteAppearance.DEFAULT;
            alias = value;
        }
        return alias == null ? SectSiteAppearance.DEFAULT : alias;
    }

    /**
     * Called only when committing a real start, never by forecast, fitting or structure checks.
     */
    public static void bind(ChunkGeneratorStructureState state, StructureStart start, Identifier structure, Optional<Identifier> original) {
        SiteSnapshots world = WORLDS.get(state);
        if (world == null || structure == null) return;
        boolean district = structure.equals(LARGE_DISTRICT) || structure.equals(ENORMOUS_DISTRICT);
        Identifier primary = district ? (structure.equals(LARGE_DISTRICT) ? SectInfo.Tier.LARGE : SectInfo.Tier.ENORMOUS).structure() : structure;
        boolean campus = primary.equals(SectInfo.Tier.LARGE.structure()) || primary.equals(SectInfo.Tier.ENORMOUS.structure());
        Map<SectSiteId, SectSiteAppearance> index = world.current;
        if (!campus && (index.isEmpty() || !PRIMARY.contains(primary))) return;
        ChunkPos root = start.getChunkPos();
        if (district) {
            StructurePiece first = start.getPieces().getFirst();
            OptionalLong owner = switch (first) {
                case MountainWorksPiece works -> works.campusRoot();
                case MountainLandform land -> land.campusRoot();
                default -> OptionalLong.empty();
            };
            if (owner.isEmpty()) return;
            root = ChunkPos.unpack(owner.getAsLong());
        }
        CultivationRealmPlan.Site site = CultivationRealmTerrain.plan(state.randomState().sampler()).siteAt(root.getMiddleBlockX(), root.getMiddleBlockZ());
        if (site == null) return;
        SectSiteId id = new SectSiteId(ContinentId.of(site, world.dimension), new SectInfo.Id(original.orElse(primary), root));
        SectSiteAppearance value = index.getOrDefault(id, SectSiteAppearance.DEFAULT);
        if (original.isPresent() && !index.containsKey(id)) {
            SectSiteId physical = new SectSiteId(id.continent(), new SectInfo.Id(primary, root));
            value = index.getOrDefault(physical, SectSiteAppearance.DEFAULT);
        }
        SectSiteAppearance selected = value;
        RuinSkin skin = campus ? world.locks.lock(id, () -> world.resolve(state.getLevelSeed(), selected, id))
                : world.resolve(state.getLevelSeed(), selected, id);
        ((RuinSkin.Start) (Object) start).sect$skin(skin);
    }

    private RuinSkin resolve(long seed, SectSiteAppearance value, SectSiteId site) {
        if (value.state() != SectSiteState.ABANDONED) return RuinSkin.NORMAL;
        RuinProfile profile = this.profiles.getValue(value.appearanceProfile().orElse(DEFAULT_PROFILE));
        if (profile == null) return RuinSkin.NORMAL;
        long identity = site.start().startChunk().pack() ^ ((long) site.start().structure().toString().hashCode() << 32)
                ^ this.dimension.identifier().toString().hashCode();
        long salt = HashCommon.murmurHash3(HashCommon.murmurHash3(seed ^ identity) ^ value.decorationSeed());
        return new RuinSkin(salt, Optional.of(profile));
    }
}
