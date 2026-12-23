package com.iafenvoy.mxt.sect.world.dimension.geography;

import com.google.common.base.Suppliers;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmSettings;
import com.mojang.serialization.Codec;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.Supplier;
import java.util.stream.IntStream;

/**
 * Seeded geography in block coordinates. All queries, including overview maps, are independent of chunks.
 */
public final class CultivationRealmPlan {
    public static final int SPACING = CultivationRealmSettings.DEFAULT.continentSpacing();
    public static final int CONTINENT_SEARCH_RADIUS = 9;
    static final int MAINLAND_LIMIT = 24576; // At the reference size of 14 domains.
    static final int ISLAND_BELT = 4608;
    public static final int SEA = 63; // First air block over still water.
    public static final int INLAND_LAKE_LEVEL = SEA + 5; // First air block over a closed coastal basin.
    public static final int MIN_OCEAN_FLOOR = -44, OCEAN_BED_COVER = 6;
    public static final int LOWEST_PLANNED_WATER = MIN_OCEAN_FLOOR + 1;
    public static final int MAX_LAKE_LEVEL = 110, MAX_RIVER_LEVEL = 176, MAX_PLANNED_WATER_LEVEL = Math.max(MAX_LAKE_LEVEL, MAX_RIVER_LEVEL);
    public static final int WATER_AIR_CLEARANCE = 10;
    private static final int LAKE_BANK_WIDTH = 48, LAKE_BANK_EDGE = 8;
    private static final WaterColumn COASTAL_LAKE_BANK = new WaterColumn(INLAND_LAKE_LEVEL, INLAND_LAKE_LEVEL);
    private static final WaterColumn COASTAL_SEA_BANK = new WaterColumn(SEA, SEA);
    private final long seed;
    private final CultivationRealmSettings settings;
    private final ContinentPlates plates;
    private final Cache<Long, Continent> continents = CacheBuilder.newBuilder().maximumSize(12).build();
    private final Cache<Site, ContinentOutline> outlines = CacheBuilder.newBuilder().maximumSize(64).build();
    private final Cache<Long, Region> regions = CacheBuilder.newBuilder().maximumSize(12).build();
    private volatile @Nullable Region recentRegion;
    private volatile @Nullable Continent recent;
    private final CultivationRealmRelief oceanRelief;

    public CultivationRealmPlan(long seed) {
        this(seed, CultivationRealmSettings.DEFAULT);
    }

    public CultivationRealmPlan(long seed, CultivationRealmSettings settings) {
        this.seed = seed;
        this.settings = settings;
        this.plates = new ContinentPlates(seed, settings, this.drawOrigin(this.siteRandom(0, 0)));
        this.oceanRelief = new CultivationRealmRelief(seed);
    }

    public String atlasCacheSuffix() {
        return this.settings.atlasCacheSuffix();
    }

    public int sectClusterMaxSize() {
        return this.settings.sectClusterMaxSize();
    }

    /**
     * Independent caches for background surveys that must not hold chunk-generation locks.
     */
    public CultivationRealmPlan independentSurvey() {
        return new CultivationRealmPlan(this.seed, this.settings);
    }

    public @Nullable DomainCenter domainCenterAt(int x, int z) {
        Continent land = this.continentAt(x, z);
        if (land == null) return null;
        int dx = (int) (x - land.site.centerX), dz = (int) (z - land.site.centerZ);
        double coast = land.coast(dx, dz);
        if (coast < 0) return null;
        DomainGrid grid = land.domains.get();
        return grid.center(land.domainAt(dx, dz, coast).id());
    }

    /**
     * Same final grid as sample(), without heights or water profiles.
     */
    public int domainIndexAt(int x, int z) {
        Continent land = this.continentAt(x, z);
        if (land == null) return -1;
        int dx = (int) (x - land.site.centerX), dz = (int) (z - land.site.centerZ);
        double coast = land.coast(dx, dz);
        return coast < 0 ? -1 : land.domainAt(dx, dz, coast).id();
    }

    public record DomainLayout(List<Theme> themes, List<DomainCenter> centers) {
    }

    public DomainLayout domainLayout(Site site) {
        DomainGrid grid = this.continentForAtlas(site).domains.get();
        return new DomainLayout(grid.themes(), IntStream.range(0, site.domainCount())
                .mapToObj(grid::center).toList());
    }

    public @Nullable Theme themeAt(int x, int z) {
        Continent land = this.continentAt(x, z);
        if (land == null) return null;
        int dx = (int) (x - land.site.centerX), dz = (int) (z - land.site.centerZ);
        double coast = land.coast(dx, dz);
        return coast < 0 ? null : land.domainAt(dx, dz, coast).theme();
    }

    /**
     * Returns the accepted mainland proposed by this cell, or null when another candidate claimed its sea space.
     */
    public @Nullable Site site(int gx, int gz) {
        return this.plates.site(gx, gz);
    }

    public @Nullable Site siteInWorld(int gx, int gz) {
        return this.site(gx, gz);
    }

    public int placementCell(int coordinate) {
        return this.plates.cellAt(coordinate);
    }

    /**
     * Finds the Voronoi owner of land or deep ocean without constructing terrain or loading chunks.
     */
    public @Nullable Site plateAt(int x, int z) {
        return this.plates.nearest(x, z, null);
    }

    public PlateCartography.Chart plateChart(int x, int z) {
        PlateCartography.Region region = this.plates.chart(x, z);
        List<ContinentOutline> continents = region.sites().stream().filter(site -> Math.abs(site.centerX() - x) <= region.reach() + site.reach() && Math.abs(site.centerZ() - z) <= region.reach() + site.reach()).map(this::outline).toList();
        return new PlateCartography.Chart(region.reach(), region.sites(), region.edges(), PlateCartography.drawLand(region, x, z, continents));
    }

    private static long key(int gx, int gz) {
        return ((long) gx << 32) | Integer.toUnsignedLong(gz);
    }

    private long siteSeed(int gx, int gz) {
        return HashCommon.murmurHash3(this.seed ^ HashCommon.murmurHash3(key(gx, gz)));
    }

    private Random siteRandom(int gx, int gz) {
        return new Random(this.siteSeed(gx, gz));
    }

    static int reach(double landScale) {
        return (int) Math.ceil(MAINLAND_LIMIT * landScale) + ISLAND_BELT;
    }

    private ContinentPlates.Center drawOrigin(Random random) {
        int count = random.nextInt(this.settings.minDomains(), this.settings.maxDomains() + 1);
        return new ContinentPlates.Center(0, 0, random.nextInt(-640, 641), random.nextInt(-640, 641), count);
    }

    private Region region(int gx, int gz) {
        Region last = this.recentRegion;
        if (last != null && last.x == gx && last.z == gz) return last;
        Region region = this.regions.asMap().computeIfAbsent(key(gx, gz), ignored -> {
            long west = this.plates.cellStart(gx), north = this.plates.cellStart(gz);
            int size = this.plates.cellSize(), radius = this.plates.cellsForReach();
            ArrayList<Site> sites = new ArrayList<>();
            for (int dz = -radius; dz <= radius; dz++)
                for (int dx = -radius; dx <= radius; dx++) {
                    Site site = this.siteInWorld(gx + dx, gz + dz);
                    if (site != null && site.contains(Math.clamp(site.centerX, west, west + size - 1), Math.clamp(site.centerZ, north, north + size - 1)))
                        sites.add(site);
                }
            return new Region(gx, gz, List.copyOf(sites));
        });
        this.recentRegion = region;
        return region;
    }

    public @Nullable WaterColumn waterColumnAt(int x, int z) {
        return this.waterColumnAt(x, z, false);
    }

    public @Nullable WaterColumn lakeColumnAt(int x, int z) {
        return this.waterColumnAt(x, z, true);
    }

    private @Nullable WaterColumn waterColumnAt(int x, int z, boolean lakesOnly) {
        Continent land = this.continentAt(x, z);
        if (land == null) return lakesOnly ? null : waterOver(this.oceanRelief.abyss(x, z), false);
        int dx = (int) (x - land.site.centerX), dz = (int) (z - land.site.centerZ);
        double coast = land.coast(dx, dz);
        if (coast >= 0) {
            CultivationWaters.Profile water = land.waters.get().at(dx, dz, coast);
            if (water != null && (!lakesOnly || water.pool()) && water.seal()) return water.blocks();
            if (coast >= LAKE_BANK_EDGE) return null;
            if (land.mainland.nearLake(dx, dz)) return COASTAL_LAKE_BANK;
            return lakesOnly ? null : COASTAL_SEA_BANK;
        }
        boolean lake = land.mainland.isLake(dx, dz);
        if (lakesOnly && !lake) return null;
        Column column = this.seaColumn(land, dx, dz, coast, lake);
        if (column.island()) {
            if (lake) return COASTAL_LAKE_BANK;
            return column.floor < SEA + 4 ? COASTAL_SEA_BANK : null;
        }
        return waterOver(column.floor, lake);
    }

    private static WaterColumn waterOver(double floor, boolean lake) {
        return new WaterColumn(Mth.ceil(floor + .5), lake ? INLAND_LAKE_LEVEL : SEA, !lake);
    }

    private @Nullable Continent continentAt(int x, int z) {
        Site site = this.siteAt(x, z);
        if (site == null) return null;
        Continent last = this.recent;
        if (last != null && last.site.equals(site)) return last;
        Continent land = this.continents.asMap().computeIfAbsent(key(site.gridX, site.gridZ), ignored -> this.newContinent(site));
        this.recent = land;
        return land;
    }

    /**
     * Fraction of ordinary 3D surface noise retained on river banks.
     */
    public double riverBankRelief(int x, int z) {
        Continent land = this.continentAt(x, z);
        if (land == null) return 1;
        int dx = (int) (x - land.site.centerX), dz = (int) (z - land.site.centerZ);
        double coast = land.coast(dx, dz);
        if (coast < 0) return 1;
        CultivationWaters.Profile profile = land.waters.get().riverProfile(dx, dz);
        return profile == null ? 1 : profile.blend() * profile.blend();
    }

    /**
     * Negative for planned water, zero at a protected bank and one beyond the shore.
     * Use the same channel profile as the terrain, without resampling the entire relief.
     */
    public double gradingWeight(int x, int z) {
        Continent land = this.continentAt(x, z);
        if (land == null) return -1;
        int dx = (int) (x - land.site.centerX), dz = (int) (z - land.site.centerZ);
        double coast = land.coast(dx, dz);
        if (coast < 0)
            return this.seaColumn(land, dx, dz, coast, land.mainland.isLake(dx, dz)).waterLevel() > 0 ? -1 : 1;
        CultivationWaters.Profile water = land.waters.get().at(dx, dz, coast);
        if (water == null) return 1;
        return water.wet() ? -1 : water.blend();
    }

    public Column sample(int x, int z) {
        Continent land = this.continentAt(x, z);
        if (land == null) return ocean(this.oceanRelief.abyss(x, z));
        return this.sample(land, (int) (x - land.site.centerX), (int) (z - land.site.centerZ));
    }

    private Column sample(Continent land, int dx, int dz) {
        double coast = land.coast(dx, dz);
        if (coast < 0) return this.seaColumn(land, dx, dz, coast, land.mainland.isLake(dx, dz));
        return land.column(dx, dz, coast);
    }

    /**
     * A single-task sampler. Shares certified inland tiles, never interpolates a column.
     */
    public ColumnSurvey columnSurvey(@Nullable Site site) {
        if (site == null) return this::sample;
        return new ColumnSurvey() {
            private static final int TILE = 64, HALF = TILE / 2;
            // Above this distance the land fade, lake-bank test, coastal biome,
            // domain warp and inland water eligibility are all saturated.
            private static final int INLAND = 480;
            private final Long2ByteOpenHashMap tiles = new Long2ByteOpenHashMap();
            private @Nullable Continent land;
            private double tileMargin;

            @Override
            public Column sample(int x, int z) {
                if (!site.contains(x, z)) return CultivationRealmPlan.this.sample(x, z);
                Continent continent = this.land;
                if (continent == null) {
                    continent = CultivationRealmPlan.this.continentAt(x, z);
                    if (continent == null || !continent.site.equals(site))
                        return CultivationRealmPlan.this.sample(x, z);
                    this.land = continent;
                    this.tileMargin = continent.mainland.errorWithin(Math.hypot(HALF, HALF));
                }
                int dx = (int) (x - site.centerX), dz = (int) (z - site.centerZ);
                int tx = Math.floorDiv(dx, TILE), tz = Math.floorDiv(dz, TILE);
                long key = ChunkPos.pack(tx, tz);
                byte inland = this.tiles.get(key);
                if (inland == 0) {
                    inland = (byte) (continent.coast(tx * TILE + HALF, tz * TILE + HALF) - this.tileMargin >= INLAND ? 1 : -1);
                    this.tiles.put(key, inland);
                }
                return inland > 0 ? continent.column(dx, dz, INLAND) : CultivationRealmPlan.this.sample(continent, dx, dz);
            }
        };
    }

    private Column seaColumn(Continent land, int dx, int dz, double coast, boolean lake) {
        double width = land.shallowSeaWidth(dx, dz);
        boolean mainlandShelf = coast >= -width;
        boolean coastal = mainlandShelf;
        int x = (int) (land.site.centerX + dx), z = (int) (land.site.centerZ + dz);
        double depth = lake ? 10 + 1.5 * Math.sin(dx / 190.0) * Math.cos(dz / 240.0) : 0;
        double radius = Math.hypot(dx, dz);
        double beyond = lake ? 0 : land.seas.get().distance(dx, dz, radius);
        double openFloor = lake ? 0 : this.openSeaFloor(x, z, radius, land.site.reach, beyond);
        double mainlandFloor = lake ? lakeBed(coast, depth) : this.shelf(x, z, coast, width, openFloor);
        // The same shelf profile feeds the terrain field and the source-water columns.
        if (mainlandShelf && !lake)
            mainlandFloor = land.waters.get().estuaryFloor(dx, dz, smooth((coast + width) / Math.min(width, 80)), mainlandFloor);
        double islandReach = land.islandShelfWidth + shelfSlope(land.islandShelfWidth);
        for (Island island : land.islands.get()) {
            double ix = dx - island.x, iz = dz - island.z;
            double limit = island.radius + islandReach;
            if (Math.abs(ix) > limit || Math.abs(iz) > limit) continue;
            double distance = island.coast(ix, iz);
            if (distance <= -islandReach) continue;
            if (distance >= 0) {
                double floor = (lake ? INLAND_LAKE_LEVEL - 1 : SEA - .5) + land.localRelief.island(dx, dz, distance);
                boolean frozenLake = lake && land.domainAt(dx, dz, coast).theme() == Theme.FROZEN;
                Zone zone = distance < 12 ? (frozenLake ? Zone.FROZEN_SHORE : Zone.TIDAL_SHORE)
                        : (frozenLake ? Zone.FROSTPINE_VALLEY : Zone.CLOUD_PINE_HIGHLANDS);
                return new Column(floor, zone, land.site, -1, null, true);
            }
            double islandFloor = lake ? lakeBed(distance, depth) : this.shelf(x, z, distance, land.islandShelfWidth, openFloor);
            if (lake) islandFloor += (mainlandFloor - islandFloor) * smooth(-distance / islandReach);
            mainlandFloor = Math.max(mainlandFloor, islandFloor);
            coastal |= distance >= -land.islandShelfWidth;
        }
        if (lake) {
            Theme theme = land.domainAt(dx, dz, coast).theme();
            Zone zone = freshwaterZone(theme, true);
            return new Column(mainlandFloor, zone, land.site, -1, null, false, INLAND_LAKE_LEVEL, 0);
        }
        if (coastal) {
            Zone zone = Zone.SHALLOW_SEA;
            if (mainlandShelf && land.coastalTheme(dx, dz) == Theme.FROZEN) zone = Zone.FROZEN_SEA;
            else if (mainlandShelf && -coast > width * .28 && mainlandFloor < 45) zone = Zone.DEEP_SHELF;
            return new Column(mainlandFloor, zone, land.site, -1, null, false);
        }
        return beyond < 0 ? new Column(mainlandFloor, Zone.FAR_SEA, land.site, -1, null, false) : ocean(mainlandFloor);
    }

    private static double lakeBed(double coast, double depth) {
        return INLAND_LAKE_LEVEL - 1.5 - depth * smooth(-coast / 104);
    }

    private static Zone freshwaterZone(Theme theme, boolean lake) {
        if (theme == Theme.FROZEN) return Zone.FROZEN_RIVER;
        return lake ? Zone.INLAND_LAKE : Zone.GREEN_RIVER;
    }

    /**
     * Finds the terrain envelope inside its Voronoi plate. Land and shelf disks fit entirely inside their plates.
     */
    public @Nullable Site siteAt(int x, int z) {
        int gx = this.placementCell(x), gz = this.placementCell(z);
        for (Site site : this.region(gx, gz).sites) if (site.contains(x, z)) return site;
        return null;
    }

    /**
     * Classifies mainland without sampling the height field or assigning domains.
     */
    public @Nullable Site mainlandAt(int x, int z) {
        Site site = this.siteAt(x, z);
        return site != null && this.outline(site).coast(x - site.centerX, z - site.centerZ) >= 0 ? site : null;
    }

    public boolean isEndlessSea(int x, int z) {
        Site site = this.siteAt(x, z);
        return site == null || this.outline(site).seas.get().outside((int) (x - site.centerX), (int) (z - site.centerZ))
                && this.sample(x, z).zone() == Zone.ENDLESS_SEA;
    }

    public @Nullable Site chartableAt(int x, int z) {
        Site site = this.siteAt(x, z);
        if (site == null) return null;
        ContinentOutline outline = this.outline(site);
        int dx = (int) (x - site.centerX), dz = (int) (z - site.centerZ);
        if (outline.coast(dx, dz) >= -outline.shallowSeaWidth(dx, dz)) return site;
        for (Island island : outline.islands.get()) {
            double ix = dx - island.x, iz = dz - island.z;
            double limit = island.radius + outline.islandShelfWidth;
            if (Math.abs(ix) <= limit && Math.abs(iz) <= limit && island.coast(ix, iz) >= -outline.islandShelfWidth)
                return site;
        }
        return outline.mainland.isLake(dx, dz) ? site : null;
    }

    /**
     * Lists mainland centers in the command's square search area.
     */
    public List<Site> nearbySites(int x, int z) {
        int gx = this.placementCell(x), gz = this.placementCell(z);
        ArrayList<Site> sites = new ArrayList<>();
        for (int dz = -CONTINENT_SEARCH_RADIUS; dz <= CONTINENT_SEARCH_RADIUS; dz++)
            for (int dx = -CONTINENT_SEARCH_RADIUS; dx <= CONTINENT_SEARCH_RADIUS; dx++) {
                Site site = this.siteInWorld(gx + dx, gz + dz);
                if (site != null) sites.add(site);
            }
        return List.copyOf(sites);
    }

    public List<Site> sitesIntersecting(int x, int z, int distance) {
        int padding = this.plates.cellsForReach();
        int left = this.placementCell(x - distance) - padding, right = this.placementCell(x + distance) + padding;
        int top = this.placementCell(z - distance) - padding, bottom = this.placementCell(z + distance) + padding;
        ArrayList<Site> result = new ArrayList<>();
        for (int gz = top; gz <= bottom; gz++)
            for (int gx = left; gx <= right; gx++) {
                Site site = this.siteInWorld(gx, gz);
                if (site != null && Math.abs(site.centerX() - x) <= (long) site.reach() + distance && Math.abs(site.centerZ() - z) <= (long) site.reach() + distance)
                    result.add(site);
            }
        return result;
    }

    /**
     * Finds the closest mainland center, optionally excluding the current one.
     */
    public @Nullable Site nearestSite(int x, int z, @Nullable Site excluded) {
        return this.plates.nearest(x, z, excluded);
    }

    public byte[] drawAtlas(Site site) {
        return ContinentCartography.draw(this.continentForAtlas(site), ContinentCartography.WIDTH);
    }

    public List<Theme> atlasThemes(Site site) {
        return this.continentForAtlas(site).domains.get().themes();
    }

    private Continent continentForAtlas(Site site) {
        if (!site.equals(this.site(site.gridX, site.gridZ))) throw new IllegalArgumentException("Unknown continent");
        // A background survey must never hold the memoization locks used by chunk generation.
        return this.newContinent(site);
    }

    private Random continentRandom(Site site) {
        Random random = this.siteRandom(site.gridX, site.gridZ);
        if (site.gridX == 0 && site.gridZ == 0) this.drawOrigin(random);
        return random;
    }

    private ContinentOutline outline(Site site) {
        return this.outlines.asMap().computeIfAbsent(site, key -> new ContinentOutline(key, this.continentRandom(key), this.settings));
    }

    private Continent newContinent(Site site) {
        return new Continent(site, this.continentRandom(site), this.settings);
    }

    private static Column ocean(double floor) {
        return new Column(floor, Zone.ENDLESS_SEA, null, -1, null, false);
    }

    private double shelf(int x, int z, double coast, double width, double openFloor) {
        double distance = -coast;
        double slope = shelfSlope(width);
        if (distance >= width + slope) return openFloor;
        double shelf = this.oceanRelief.shelf(x, z);
        if (distance <= width) {
            double shore = SEA - 2.5;
            return shore + (shelf - shore) * smooth(distance / Math.min(width, 105));
        }
        return shelf + (openFloor - shelf) * smooth((distance - width) / slope);
    }

    private static double shelfSlope(double width) {
        return Math.clamp(width * .6, 110, 640);
    }

    private double openSeaFloor(int x, int z, double radius, int reach, double beyond) {
        double outsideSlope = Math.min(320, reach - radius + beyond);
        if (beyond >= outsideSlope) return this.oceanRelief.abyss(x, z);
        double floor = this.oceanRelief.openSea(x, z);
        if (beyond <= -320) return floor;
        return floor + (this.oceanRelief.abyss(x, z) - floor) * smooth((beyond + 320) / (320 + outsideSlope));
    }

    public static double smooth(double value) {
        double t = Math.clamp(value, 0, 1);
        return t * t * (3 - 2 * t);
    }

    public record Site(int gridX, int gridZ, long centerX, long centerZ, int domainCount, int reach, double landScale) {
        private boolean contains(long x, long z) {
            long dx = x - this.centerX, dz = z - this.centerZ;
            return dx * dx + dz * dz <= (long) this.reach * this.reach;
        }
    }

    private record Region(int x, int z, List<Site> sites) {
    }

    /**
     * Radius of a circle with the same dry-land area as this domain. Coordinates are in blocks.
     */
    public record DomainCenter(long x, long z, double radius) {
        public double relativeDistance(int blockX, int blockZ) {
            return Math.hypot(blockX - this.x, blockZ - this.z) / this.radius;
        }
    }

    public enum Zone implements StringRepresentable {
        // Atlas surveys store indices into this palette. Append new zones to keep existing indices stable.
        BAMBOO_VALLEY(Biomes.BAMBOO_JUNGLE), CLOUD_PINE_HIGHLANDS(Biomes.WINDSWEPT_FOREST),
        FROSTSTONE_PEAKS(Biomes.FROZEN_PEAKS), GREEN_RIVER(Biomes.RIVER), TIDAL_SHORE(Biomes.BEACH),
        FORBIDDEN_LAND(Biomes.BASALT_DELTAS), SHALLOW_SEA(Biomes.WARM_OCEAN), ENDLESS_SEA(seaBiome("endless_sea")),
        FROSTPINE_VALLEY(Biomes.SNOWY_TAIGA), FROZEN_RIVER(Biomes.FROZEN_RIVER),
        OCHRE_DUNES(Biomes.DESERT), SUNBAKED_MESA(Biomes.BADLANDS),
        FORBIDDEN_CRIMSON_FOREST(Biomes.CRIMSON_FOREST), FORBIDDEN_WARPED_FOREST(Biomes.WARPED_FOREST),
        FORBIDDEN_SOUL_SAND_VALLEY(Biomes.SOUL_SAND_VALLEY), FORBIDDEN_NETHER_WASTES(Biomes.NETHER_WASTES),
        TEMPERATE_LOWLANDS(Biomes.PLAINS), TEMPERATE_FOREST(Biomes.FOREST), INLAND_LAKE(Biomes.RIVER), FAR_SEA(seaBiome("far_sea")),
        DEEP_SHELF(Biomes.DEEP_OCEAN), FROZEN_SEA(Biomes.FROZEN_OCEAN), FROZEN_SHORE(Biomes.SNOWY_BEACH);
        public static final Codec<Zone> CODEC = StringRepresentable.fromValues(Zone::values);
        static final List<Zone> FORBIDDEN_ZONES = List.of(FORBIDDEN_LAND, FORBIDDEN_CRIMSON_FOREST, FORBIDDEN_WARPED_FOREST, FORBIDDEN_SOUL_SAND_VALLEY, FORBIDDEN_NETHER_WASTES);
        private final String serializedName = this.name().toLowerCase(Locale.ROOT);
        private final ResourceKey<Biome> defaultBiome;

        Zone(ResourceKey<Biome> defaultBiome) {
            this.defaultBiome = defaultBiome;
        }

        private static ResourceKey<Biome> seaBiome(String name) {
            return ResourceKey.create(Registries.BIOME, Sect.id(name));
        }

        public ResourceKey<Biome> defaultBiome() {
            return this.defaultBiome;
        }

        public boolean isForbidden() {
            return FORBIDDEN_ZONES.contains(this);
        }

        public boolean isHighland() {
            return this == CLOUD_PINE_HIGHLANDS || this == FROSTSTONE_PEAKS || this == SUNBAKED_MESA;
        }

        public boolean isOcean() {
            return this.isCoastalSea() || this == FAR_SEA || this == ENDLESS_SEA;
        }

        public boolean isCoastalSea() {
            return this == SHALLOW_SEA || this == DEEP_SHELF || this == FROZEN_SEA;
        }

        @Override
        public @NonNull String getSerializedName() {
            return this.serializedName;
        }
    }

    public enum Theme {
        TEMPERATE(1), FROZEN(1), DESERT(1), FORBIDDEN(4.5);

        final double travelCost;

        Theme(double travelCost) {
            this.travelCost = travelCost;
        }
    }

    /**
     * Solid surface Y. Islands have a continent of origin but no mainland domain.
     */
    public record Column(double floor, Zone zone, @Nullable Site continent, int domain, @Nullable Theme theme,
                         boolean island, int lakeLevel, int riverLevel, double mountainRelief) {
        public Column(double floor, Zone zone, @Nullable Site continent, int domain, @Nullable Theme theme, boolean island) {
            this(floor, zone, continent, domain, theme, island, 0, 0, 0);
        }

        public Column(double floor, Zone zone, @Nullable Site continent, int domain, @Nullable Theme theme,
                      boolean island, int lakeLevel, int riverLevel) {
            this(floor, zone, continent, domain, theme, island, lakeLevel, riverLevel, 0);
        }

        public boolean inlandLake() {
            return this.lakeLevel > 0;
        }

        public boolean ocean() {
            return this.zone.isOcean();
        }

        public int waterLevel() {
            if (this.lakeLevel > 0) return this.lakeLevel;
            if (this.riverLevel > 0) return this.riverLevel;
            return this.ocean() ? SEA : 0;
        }
    }

    /**
     * A dry shoreline column has bottom equal to level. Waterfall walls protect the rock
     * between wallFrom and the water bed or the dry crest.
     */
    public record WaterColumn(int bottom, int level, boolean ocean, int fallingFrom, int wallFrom) {
        public WaterColumn(int bottom, int level) {
            this(bottom, level, false, 0, 0);
        }

        public WaterColumn(int bottom, int level, boolean ocean) {
            this(bottom, level, ocean, 0, 0);
        }

        public boolean wet() {
            return this.bottom < this.level;
        }
    }

    @FunctionalInterface
    public interface ColumnSurvey {
        Column sample(int x, int z);
    }

    // The tips of the curved spine lie a diameter apart. The circular envelope bounds the full shore.
    record Island(int x, int z, double radius, double cos, double sin, double width, double bend, double twist,
                  double waist) {
        double coast(double dx, double dz) {
            double u = dx * this.cos + dz * this.sin, v = dz * this.cos - dx * this.sin;
            double t = Math.clamp(u / this.radius, -1, 1);
            double spine = this.radius * (1 - t * t) * (this.bend + this.twist * t);
            double thickness = this.width * (1 - this.waist * Math.exp(-9 * t * t));
            return Math.min(this.radius - Math.hypot(u, v), thickness * (this.radius - Math.hypot(u, (v - spine) / thickness)));
        }
    }

    static class ContinentOutline {
        final Site site;
        final double size, phase, angle;
        final int islandShelfWidth;
        private final int shelfWidth;
        private final double shelfVariation;
        final MainlandShape mainland;
        final Supplier<List<Island>> islands;
        final Supplier<SeaEnvelope> seas;

        ContinentOutline(Site site, Random random, CultivationRealmSettings settings) {
            this.site = site;
            this.size = site.landScale;
            this.shelfWidth = settings.shallowSeaWidth();
            this.shelfVariation = Math.min(90, this.shelfWidth * 90.0 / 285);
            this.islandShelfWidth = settings.islandShallowSeaWidth();
            this.phase = random.nextDouble() * Math.TAU;
            this.angle = random.nextDouble() * Math.TAU;
            this.mainland = new MainlandShape(random, this.size);
            long islandSeed = random.nextLong();
            this.islands = Suppliers.memoize(() -> this.placeIslands(new Random(islandSeed)));
            this.seas = Suppliers.memoize(() -> new SeaEnvelope(this.mainland, this.islands.get(),
                    Math.max(1200, this.shelfWidth + 640), this.islandShelfWidth, site.reach));
        }

        private List<Island> placeIslands(Random random) {
            ArrayList<Island> result = new ArrayList<>();
            for (int i = 0; i < 24; i++) {
                double direction = this.phase + Math.TAU * (i + random.nextDouble() * 0.65) / 24;
                double cx = Math.cos(direction), cz = Math.sin(direction);
                double radius = random.nextInt(32, 1025) * 0.5;
                double shoreline = this.mainland.outerShore(cx, cz);
                double gap = i % 3 == 0 ? random.nextInt(1400, 3000) : random.nextInt(280, 660);
                double angle = random.nextDouble() * Math.TAU;
                for (double distance = shoreline + radius + gap;
                     distance <= shoreline + ISLAND_BELT - radius - 2 * this.islandShelfWidth; distance += 256) {
                    int ix = (int) Math.round(distance * cx), iz = (int) Math.round(distance * cz);
                    if (!this.mainland.openWater(ix, iz, radius + 64)) continue;
                    if (result.stream().anyMatch(other ->
                            Math.hypot(ix - other.x, iz - other.z) < radius + other.radius + 4 * this.islandShelfWidth))
                        continue;
                    result.add(new Island(ix, iz, radius, Math.cos(angle), Math.sin(angle),
                            random.nextDouble(0.23, 0.88), random.nextDouble(-0.56, 0.56),
                            random.nextDouble(-0.8, 0.8), random.nextDouble(0, 0.64)));
                    break;
                }
            }
            return List.copyOf(result);
        }

        double coast(double x, double z) {
            return this.mainland.coast(x, z);
        }

        double shallowSeaWidth(int dx, int dz) {
            return this.shelfWidth + this.shelfVariation * Math.sin(dx / 420.0 + this.phase) * Math.cos(dz / 510.0);
        }

        double maxShallowSeaWidth() {
            return this.shelfWidth + this.shelfVariation;
        }
    }

    static final class Continent extends ContinentOutline {
        private static final int COASTAL_CLIMATE_STEP = 16;
        private final double angleX, angleZ;
        private final Cache<Long, Theme> coastalThemes = CacheBuilder.newBuilder().maximumSize(16_384).build();
        final CultivationRealmRelief localRelief;
        final ContinentMountains mountains;
        final Supplier<DomainGrid> domains;
        final Supplier<CultivationWaters> waters;

        Continent(Site site, Random random, CultivationRealmSettings settings) {
            super(site, random, settings);
            this.angleX = Math.cos(this.angle);
            this.angleZ = Math.sin(this.angle);
            long domainSeed = random.nextLong();
            this.localRelief = new CultivationRealmRelief(random.nextLong());
            long waterSeed = random.nextLong();
            this.mountains = new ContinentMountains(this, new Random(random.nextLong()));
            // Derive channel geometry from the preliminary relief, grow the final domains across
            // those channels, then fit all water levels against their final terrain.
            Supplier<DomainGrid> initial = Suppliers.memoize(() -> new DomainGrid(this, new Random(domainSeed)));
            Supplier<RiverDrainage.Network> drainage = Suppliers.memoize(() -> new RiverDrainage(this, initial.get()).plan());
            this.domains = Suppliers.memoize(() -> new DomainGrid(this, initial.get(), drainage.get()));
            this.waters = Suppliers.memoize(() -> new CultivationWaters(this, waterSeed, drainage.get()));
        }

        double lowlandCorridor(double x, double z) {
            double u = this.riverStation(x, z), v = this.riverLateral(x, z);
            double channel = Math.max(this.riverHead(), u);
            double lateral = v - this.macroChannel(channel);
            return u < channel ? Math.copySign(Math.hypot(channel - u, lateral), lateral) : lateral;
        }

        private double macroChannel(double u) {
            return this.size * (1450 + 930 * Math.sin(u / (2450 * this.size) + this.phase) + 320 * Math.sin(u / (780 * this.size)));
        }

        double riverHead() {
            return -4100 * this.size;
        }

        double riverStation(double dx, double dz) {
            return dx * this.angleX + dz * this.angleZ;
        }

        double riverLateral(double dx, double dz) {
            return dz * this.angleX - dx * this.angleZ;
        }

        double ridge(double x, double z) {
            return this.mountains.height(x, z);
        }

        Theme coastalTheme(int x, int z) {
            int col = Math.floorDiv(x, COASTAL_CLIMATE_STEP), row = Math.floorDiv(z, COASTAL_CLIMATE_STEP);
            long key = ChunkPos.pack(col, row);
            return this.coastalThemes.asMap().computeIfAbsent(key, _ -> this.shoreTheme(col * COASTAL_CLIMATE_STEP + COASTAL_CLIMATE_STEP / 2, row * COASTAL_CLIMATE_STEP + COASTAL_CLIMATE_STEP / 2));
        }

        private Theme shoreTheme(double x, double z) {
            double coast = this.coast(x, z);
            // Walk up the signed coastline field to read the landward climate, including in bays
            // where the shore can face away from the center of the continent.
            for (int i = 0; i < 7 && coast < 2; i++) {
                double span = Math.clamp(-coast * .18, 8, 96);
                double gx = (this.coast(x + span, z) - this.coast(x - span, z)) / (2 * span);
                double gz = (this.coast(x, z + span) - this.coast(x, z - span)) / (2 * span);
                double steepness = Math.hypot(gx, gz);
                if (steepness < .03) break;
                double advance = Math.clamp((4 - coast) / steepness, 4, 768) / steepness;
                x += gx * advance;
                z += gz * advance;
                coast = this.coast(x, z);
            }
            return this.domainAt(Mth.floor(x), Mth.floor(z), coast).theme();
        }

        DomainGrid.Sample domainAt(int dx, int dz, double coast) {
            return this.domainAt(this.domains.get(), dx, dz, coast);
        }

        DomainGrid.Sample domainAt(DomainGrid grid, int dx, int dz, double coast) {
            double river = Math.min(Math.abs(this.lowlandCorridor(dx, dz)), grid.distanceToChannel(dx, dz));
            // Small bends soften the coarse borders while keeping river crossings on their banks.
            double warp = 90 * smooth(river / 240) * smooth(coast / 480);
            int gx = dx + (int) (warp * Math.sin(dz / 437.0 + this.phase));
            int gz = dz + (int) (warp * Math.sin(dx / 383.0 - this.phase));
            return grid.sample(gx, gz, dx, dz);
        }

        double naturalFloor(int dx, int dz) {
            double coast = this.coast(dx, dz);
            return this.naturalFloor(dx, dz, coast, this.domainAt(dx, dz, coast));
        }

        double naturalFloor(int dx, int dz, double coast, DomainGrid.Sample domain) {
            return this.floor(dx, dz, coast, domain, this.mountains.height(dx, dz), false);
        }

        // Watersheds use the continental divides. Local foothills and cuts are resolved against
        // that drainage profile so tributaries and spring elevations stay continuous at their banks.
        private double floor(int dx, int dz, double coast, DomainGrid.Sample domain, double ridge, boolean foothills) {
            double upland = this.localRelief.land(dx, dz, ridge, domain.relief(), domain.desertWeight(), foothills);
            double floor = (SEA - .5) + smooth(coast / 115) * upland;
            if (coast < LAKE_BANK_WIDTH && this.mainland.nearLake(dx, dz)) {
                double bank = 1 - smooth((coast - LAKE_BANK_EDGE) / (LAKE_BANK_WIDTH - LAKE_BANK_EDGE));
                floor += Math.max(0, INLAND_LAKE_LEVEL - 1 - floor) * bank;
            }
            return floor;
        }

        Column column(int dx, int dz, double coast) {
            DomainGrid.Sample domain = this.domainAt(dx, dz, coast);
            CultivationWaters waters = this.waters.get();
            double weight = waters.foothillWeight(dx, dz);
            double ridge = this.mountains.height(dx, dz, weight != 0);
            double relief = this.floor(dx, dz, coast, domain, ridge, weight != 0);
            if (weight > 0 && weight < 1) {
                double bank = this.naturalFloor(dx, dz, coast, domain);
                relief = bank + weight * (relief - bank);
            }
            CultivationWaters.Profile water = waters.at(dx, dz, coast);
            double floor = water == null ? relief : water.floor(relief);
            boolean wet = water != null && water.wet();
            int lakeLevel = wet && water.pool() ? water.level() : 0;
            int riverLevel = wet && !water.pool() ? water.level() : 0;
            Zone zone;
            if (wet) zone = freshwaterZone(domain.theme(), water.pool());
            else if (coast < 10) zone = domain.theme() == Theme.FROZEN && this.mainland.nearLake(dx, dz)
                    ? Zone.FROZEN_SHORE : Zone.TIDAL_SHORE;
            else if (domain.theme() == Theme.FORBIDDEN) zone = this.domains.get().forbiddenZone(domain.id());
            else {
                double climateHeight = floor + this.localRelief.climateEdge(dx, dz);
                if (domain.theme() == Theme.DESERT) zone = climateHeight > 112 ? Zone.SUNBAKED_MESA : Zone.OCHRE_DUNES;
                else {
                    // Terrain and vegetation blend across the cold frontier while domain ownership stays fixed.
                    double frost = this.localRelief.frostEdge(dx, dz, climateHeight, domain.frostWeight());
                    double snowline = 160 - 25 * smooth((frost - .20) / .60);
                    if (climateHeight > snowline) zone = Zone.FROSTSTONE_PEAKS;
                    else if (frost > .53) zone = Zone.FROSTPINE_VALLEY;
                    else if (climateHeight > 90) zone = Zone.CLOUD_PINE_HIGHLANDS;
                    else if (this.localRelief.bambooPatch(dx, dz)) zone = Zone.BAMBOO_VALLEY;
                    else zone = this.localRelief.forestPatch(dx, dz) ? Zone.TEMPERATE_FOREST : Zone.TEMPERATE_LOWLANDS;
                }
            }
            return new Column(floor, zone, this.site, domain.id(), domain.theme(), false, lakeLevel, riverLevel, ridge);
        }
    }
}
