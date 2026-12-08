package com.iafenvoy.mxt.sect.world.dimension.geography;

import com.google.common.base.Suppliers;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmSettings;
import com.mojang.serialization.Codec;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.Supplier;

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
    public static final int LOWEST_PLANNED_WATER = SEA - 15;
    public static final int MAX_LAKE_LEVEL = 110;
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
    private final double seaPhase;

    public CultivationRealmPlan(long seed) {
        this(seed, CultivationRealmSettings.DEFAULT);
    }

    public CultivationRealmPlan(long seed, CultivationRealmSettings settings) {
        this.seed = seed;
        this.settings = settings;
        this.plates = new ContinentPlates(seed, settings, this.drawOrigin(this.siteRandom(0, 0)));
        this.seaPhase = new Random(seed).nextDouble() * Math.TAU;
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

    public @Nullable DomainCenter domainCenterAt(int x, int z) {
        Continent land = this.continentAt(x, z);
        if (land == null) return null;
        int dx = (int) (x - land.site.centerX), dz = (int) (z - land.site.centerZ);
        double coast = land.coast(dx, dz);
        if (coast < 0) return null;
        DomainGrid grid = land.domains.get();
        return grid.center(land.domainAt(dx, dz, coast, Math.abs(land.river(dx, dz))).id());
    }

    public @Nullable Theme themeAt(int x, int z) {
        Continent land = this.continentAt(x, z);
        if (land == null) return null;
        int dx = (int) (x - land.site.centerX), dz = (int) (z - land.site.centerZ);
        double coast = land.coast(dx, dz);
        return coast < 0 ? null : land.domainAt(dx, dz, coast, Math.abs(land.river(dx, dz))).theme();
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
        List<ContinentOutline> continents = region.sites().stream().filter(site ->
                Math.abs(site.centerX() - x) <= region.reach() + site.reach()
                        && Math.abs(site.centerZ() - z) <= region.reach() + site.reach()).map(this::outline).toList();
        return new PlateCartography.Chart(region.reach(), region.sites(), region.edges(),
                PlateCartography.drawLand(region, x, z, continents));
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
                    if (site != null && site.contains(Math.clamp(site.centerX, west, west + size - 1),
                            Math.clamp(site.centerZ, north, north + size - 1))) sites.add(site);
                }
            return new Region(gx, gz, List.copyOf(sites));
        });
        this.recentRegion = region;
        return region;
    }

    public enum Zone implements StringRepresentable {
        // Atlas surveys store indices into this palette. Append new zones to keep existing indices stable.
        BAMBOO_VALLEY(Biomes.BAMBOO_JUNGLE), CLOUD_PINE_HIGHLANDS(Biomes.WINDSWEPT_FOREST),
        FROSTSTONE_PEAKS(Biomes.FROZEN_PEAKS), GREEN_RIVER(Biomes.RIVER), TIDAL_SHORE(Biomes.BEACH),
        FORBIDDEN_LAND(Biomes.BASALT_DELTAS), SHALLOW_SEA(Biomes.OCEAN), ENDLESS_SEA(Biomes.DEEP_OCEAN),
        FROSTPINE_VALLEY(Biomes.SNOWY_TAIGA), FROZEN_RIVER(Biomes.FROZEN_RIVER),
        OCHRE_DUNES(Biomes.DESERT), SUNBAKED_MESA(Biomes.BADLANDS),
        FORBIDDEN_CRIMSON_FOREST(Biomes.CRIMSON_FOREST), FORBIDDEN_WARPED_FOREST(Biomes.WARPED_FOREST),
        FORBIDDEN_SOUL_SAND_VALLEY(Biomes.SOUL_SAND_VALLEY), FORBIDDEN_NETHER_WASTES(Biomes.NETHER_WASTES),
        TEMPERATE_LOWLANDS(Biomes.PLAINS), TEMPERATE_FOREST(Biomes.FOREST);

        static final List<Zone> FORBIDDEN_ZONES = List.of(FORBIDDEN_LAND, FORBIDDEN_CRIMSON_FOREST,
                FORBIDDEN_WARPED_FOREST, FORBIDDEN_SOUL_SAND_VALLEY, FORBIDDEN_NETHER_WASTES);
        public static final Codec<Zone> CODEC = Codec.withAlternative(StringRepresentable.fromEnum(Zone::values),
                Codec.stringResolver(zone -> "blazing_forbidden_land", name ->
                        name.equals("blazing_forbidden_land") ? FORBIDDEN_LAND : null));
        private final String serializedName = this.name().toLowerCase(Locale.ROOT);
        private final ResourceKey<Biome> defaultBiome;

        Zone(ResourceKey<Biome> defaultBiome) {
            this.defaultBiome = defaultBiome;
        }

        public ResourceKey<Biome> defaultBiome() {
            return this.defaultBiome;
        }

        public boolean isForbidden() {
            return FORBIDDEN_ZONES.contains(this);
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
                         boolean island, int lakeLevel, int riverLevel) {
        public Column(double floor, Zone zone, @Nullable Site continent, int domain, @Nullable Theme theme, boolean island) {
            this(floor, zone, continent, domain, theme, island, 0, 0);
        }

        public boolean inlandLake() {
            return this.lakeLevel > 0;
        }

        public int waterLevel() {
            if (this.lakeLevel > 0) return this.lakeLevel;
            if (this.riverLevel > 0) return this.riverLevel;
            return this.zone == Zone.SHALLOW_SEA || this.zone == Zone.ENDLESS_SEA ? SEA : 0;
        }
    }

    /**
     * A dry shoreline column has bottom equal to level and supports adjacent water at level - 1.
     */
    public record WaterColumn(int bottom, int level) {
        public boolean wet() {
            return this.bottom < this.level;
        }
    }

    public @Nullable WaterColumn waterColumnAt(int x, int z) {
        return this.waterColumnAt(x, z, false);
    }

    public @Nullable WaterColumn lakeColumnAt(int x, int z) {
        return this.waterColumnAt(x, z, true);
    }

    private @Nullable WaterColumn waterColumnAt(int x, int z, boolean lakesOnly) {
        Continent land = this.continentAt(x, z);
        if (land == null) return null;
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
        Column column = seaColumn(land, dx, dz, coast, lake, 17);
        if (column.island()) {
            if (lake) return COASTAL_LAKE_BANK;
            return column.floor < SEA + 4 ? COASTAL_SEA_BANK : null;
        }
        if (!lake && column.zone != Zone.SHALLOW_SEA) return null;
        return new WaterColumn(Mth.ceil(column.floor + .5), lake ? INLAND_LAKE_LEVEL : SEA);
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

    public Column sample(int x, int z) {
        Continent land = this.continentAt(x, z);
        double seabed = 17 + 4 * Math.sin(x / 211.0 + this.seaPhase) * Math.cos(z / 189.0 - this.seaPhase);
        if (land == null) return ocean(seabed);
        int dx = (int) (x - land.site.centerX), dz = (int) (z - land.site.centerZ);
        double coast = land.coast(dx, dz);
        if (coast < 0) return seaColumn(land, dx, dz, coast, land.mainland.isLake(dx, dz), seabed);
        double lakeBank = coast < LAKE_BANK_WIDTH && land.mainland.nearLake(dx, dz)
                ? 1 - smooth((coast - LAKE_BANK_EDGE) / (LAKE_BANK_WIDTH - LAKE_BANK_EDGE)) : 0;
        return land.column(dx, dz, coast, lakeBank);
    }

    private static Column seaColumn(Continent land, int dx, int dz, double coast, boolean lake, double seabed) {
        double width = land.shallowSeaWidth(dx, dz);
        boolean shallow = lake || coast >= -width;
        double depth = lake ? 10 + 1.5 * Math.sin(dx / 190.0) * Math.cos(dz / 240.0) : 0;
        double mainlandFloor = lake ? lakeBed(coast, depth) : shelf(coast, width, seabed);
        for (Island island : land.islands.get()) {
            double ix = dx - island.x, iz = dz - island.z;
            double limit = island.radius + 2 * land.islandShelfWidth;
            if (Math.abs(ix) > limit || Math.abs(iz) > limit) continue;
            double distance = island.coast(ix, iz);
            if (distance <= -2 * land.islandShelfWidth) continue;
            double floor = distance < 0
                    ? Math.max(mainlandFloor, lake ? lakeBed(distance, depth) : shelf(distance, land.islandShelfWidth, seabed))
                    : (lake ? INLAND_LAKE_LEVEL - 1 : SEA - .5) + land.localRelief.island(dx, dz, distance);
            Zone zone = distance < -land.islandShelfWidth && !shallow ? Zone.ENDLESS_SEA : distance < 0 ? Zone.SHALLOW_SEA
                    : distance < 12 ? Zone.TIDAL_SHORE : Zone.CLOUD_PINE_HIGHLANDS;
            return new Column(floor, zone, land.site, -1, null, distance >= 0, lake && distance < 0 ? INLAND_LAKE_LEVEL : 0, 0);
        }
        return shallow ? new Column(mainlandFloor, Zone.SHALLOW_SEA, land.site, -1, null, false, lake ? INLAND_LAKE_LEVEL : 0, 0) : ocean(mainlandFloor);
    }

    private static double lakeBed(double coast, double depth) {
        return INLAND_LAKE_LEVEL - 1.5 - depth * smooth(-coast / 104);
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

    /**
     * Finds the closest mainland center, optionally excluding the current one.
     */
    public @Nullable Site nearestSite(int x, int z, @Nullable Site excluded) {
        return this.plates.nearest(x, z, excluded);
    }

    public byte[] drawAtlas(Site site) {
        return ContinentCartography.draw(this.continentForAtlas(site));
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
        return this.outlines.asMap().computeIfAbsent(site,
                key -> new ContinentOutline(key, this.continentRandom(key), this.settings));
    }

    private Continent newContinent(Site site) {
        return new Continent(site, this.continentRandom(site), this.settings);
    }

    private static Column ocean(double floor) {
        return new Column(floor, Zone.ENDLESS_SEA, null, -1, null, false);
    }

    private static double shelf(double coast, double width, double seabed) {
        double depth = -coast / width;
        return depth < 1 ? SEA - 2.5 - 11 * smooth(depth) : SEA - 13.5 + (seabed - SEA + 13.5) * smooth(depth - 1);
    }

    public static double smooth(double value) {
        double t = Math.clamp(value, 0, 1);
        return t * t * (3 - 2 * t);
    }

    // The tips of the curved spine lie a diameter apart. The circular envelope bounds the full shore.
    record Island(int x, int z, double radius, double cos, double sin,
                  double width, double bend, double twist, double waist) {
        double coast(double dx, double dz) {
            double u = dx * this.cos + dz * this.sin, v = dz * this.cos - dx * this.sin;
            double t = Math.clamp(u / this.radius, -1, 1);
            double spine = this.radius * (1 - t * t) * (this.bend + this.twist * t);
            double thickness = this.width * (1 - this.waist * Math.exp(-9 * t * t));
            return Math.min(this.radius - Math.hypot(u, v),
                    thickness * (this.radius - Math.hypot(u, (v - spine) / thickness)));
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
        private final double angleX, angleZ;
        final CultivationRealmRelief localRelief;
        final Supplier<DomainGrid> domains;
        final Supplier<CultivationWaters> waters;

        Continent(Site site, Random random, CultivationRealmSettings settings) {
            super(site, random, settings);
            this.angleX = Math.cos(this.angle);
            this.angleZ = Math.sin(this.angle);
            long domainSeed = random.nextLong();
            this.localRelief = new CultivationRealmRelief(random.nextLong());
            this.domains = Suppliers.memoize(() -> new DomainGrid(this, new Random(domainSeed)));
            long waterSeed = random.nextLong();
            this.waters = Suppliers.memoize(() -> new CultivationWaters(this, waterSeed));
        }

        double river(double x, double z) {
            double u = this.riverStation(x, z), v = this.riverLateral(x, z);
            double channel = Math.max(this.riverHead(), u);
            double lateral = v - this.macroChannel(channel);
            return u < channel ? Math.copySign(Math.hypot(channel - u, lateral), lateral) : lateral;
        }

        private double macroChannel(double u) {
            return this.size * (1450 + 930 * Math.sin(u / (2450 * this.size) + this.phase) + 320 * Math.sin(u / (780 * this.size)));
        }

        double channel(double u) {
            return this.macroChannel(u) + 31 * Math.sin(u / 185 + this.phase) + 9 * Math.sin(u / 67 - this.phase);
        }

        CultivationWaters.Point riverPoint(double u, double v) {
            return new CultivationWaters.Point(u * this.angleX - v * this.angleZ, u * this.angleZ + v * this.angleX);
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
            double u = x * this.angleX + z * this.angleZ, v = z * this.angleX - x * this.angleZ;
            double distance = Math.abs(u / this.size - 1550 * Math.sin(v / (2700 * this.size) + this.phase) - 400 * Math.sin(v / (810 * this.size)));
            double crest = 76 + 64 * smooth(Math.abs(Math.sin(v / 520 + this.phase)));
            return crest * smooth(1 - distance / 1160);
        }

        DomainGrid.Sample domainAt(int dx, int dz, double coast, double river) {
            // Small bends soften the coarse borders while keeping river crossings on their banks.
            double warp = 90 * smooth(river / 240) * smooth(coast / 480);
            int gx = dx + (int) (warp * Math.sin(dz / 437.0 + this.phase));
            int gz = dz + (int) (warp * Math.sin(dx / 383.0 - this.phase));
            return this.domains.get().sample(gx, gz);
        }

        double naturalFloor(int dx, int dz) {
            double coast = this.coast(dx, dz);
            return this.naturalFloor(dx, dz, coast, this.domainAt(dx, dz, coast, Math.abs(this.river(dx, dz))));
        }

        private double naturalFloor(int dx, int dz, double coast, DomainGrid.Sample domain) {
            double upland = this.localRelief.land(dx, dz, this.ridge(dx, dz), domain.relief(), domain.desertWeight());
            return (SEA - 0.5) + smooth(coast / 115) * upland;
        }

        Column column(int dx, int dz, double coast, double lakeBank) {
            DomainGrid.Sample domain = this.domainAt(dx, dz, coast, Math.abs(this.river(dx, dz)));
            double relief = this.naturalFloor(dx, dz, coast, domain);
            relief += Math.max(0, INLAND_LAKE_LEVEL - 1 - relief) * lakeBank;
            CultivationWaters.Profile water = this.waters.get().at(dx, dz, coast);
            double floor = water == null ? relief : water.floor(relief);
            boolean wet = water != null && water.wet();
            int lakeLevel = wet && water.pool() ? water.level() : 0;
            int riverLevel = wet && !water.pool() ? water.level() : 0;
            Zone zone;
            if (wet && water.kind() == CultivationWaters.Kind.LAKE) zone = Zone.SHALLOW_SEA;
            else if (wet)
                zone = domain.theme() == Theme.FROZEN ? Zone.FROZEN_RIVER : Zone.GREEN_RIVER;
            else if (coast < 10) zone = Zone.TIDAL_SHORE;
            else if (domain.theme() == Theme.FORBIDDEN) zone = this.domains.get().forbiddenZone(domain.id());
            else {
                double climateHeight = floor + this.localRelief.climateEdge(dx, dz);
                if (domain.theme() == Theme.DESERT) zone = climateHeight > 112 ? Zone.SUNBAKED_MESA : Zone.OCHRE_DUNES;
                else if (domain.theme() == Theme.FROZEN)
                    zone = climateHeight > 135 ? Zone.FROSTSTONE_PEAKS : Zone.FROSTPINE_VALLEY;
                else if (climateHeight > 160) zone = Zone.FROSTSTONE_PEAKS;
                else if (climateHeight > 90) zone = Zone.CLOUD_PINE_HIGHLANDS;
                else if (this.localRelief.bambooPatch(dx, dz)) zone = Zone.BAMBOO_VALLEY;
                else zone = this.localRelief.forestPatch(dx, dz) ? Zone.TEMPERATE_FOREST : Zone.TEMPERATE_LOWLANDS;
            }
            return new Column(floor, zone, this.site, domain.id(), domain.theme(), false, lakeLevel, riverLevel);
        }
    }
}
