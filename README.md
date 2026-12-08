# Sect

Follow a lantern-lit stone path through a mountain gate and into a cultivation sect. **Sect** adds Chinese-inspired
compounds to Minecraft's Overworld and a separate **Cultivation Realm** with continents, county towns, and roads you
can follow from one settlement to the next.

![A cultivation sect built into the landscape](img/1.webp)

**Minecraft 26.1.2 · NeoForge 26.1.2.129 or later.** The mod JAR includes a bundled build of Ultramarine.

## What you'll find

- **Four sizes of sect.** Small sects group a few buildings around a garden. Medium sects link courtyards with branching
  streets. Large and enormous sects connect several districts, with the biggest compounds stretching across dozens of
  chunks.
- **Architecture built into the landscape.** Grey tiled roofs, white walls, red pillars, and stone terraces frame the
  paths. Roads climb slopes, cross waterways on bridges, and wind up steep terrain on switchback stairs. Some routes
  loop back through neighboring districts.
- **Buildings to explore.** Look for training yards, libraries, alchemy halls, dormitories, and herb gardens. If you
  find a treasury, look for its loot chest.
- **A realm shaped by mountains and water.** The Cultivation Realm divides its continents into domains along
  mountain ranges and rivers. Explore temperate lowlands, snowy forests, desert badlands, and forbidden lands.
- **County towns and local roads.** Walled towns have gates, streets, and markets. Main roads connect counties,
  and nearby vanilla villages can gain paths to them. Roads adapt to the terrain with switchbacks, cliffside
  walkways, bridges over rivers and dry ravines, and docks for water crossings.

## How to play

Start an Overworld with **Generate Structures** enabled. In an existing world, explore newly generated chunks. Look for
sects in biomes such as plains, meadows, and cherry groves. Larger ones can also appear in forests and mountain biomes.

If you have permission to use commands, try `/locate structure sect:large` for a large sect's entrance or
`/locate structure sect:enormous` for the biggest size. `/locate structure #sect:all` searches all Sect structures,
including outer districts.

To enter the **Cultivation Realm**, use `/sect tp sect:cultivation`. This command requires the same permission as
vanilla `/tp` and accepts a player name or selector, as in `/sect tp sect:cultivation @a`. It looks for safe ground
near each player's current X/Z and searches for the nearest mainland when those coordinates are at sea. For a
custom dimension using the `sect:cultivation_realm` generator, pass that dimension's ID instead.

## Maps and navigation

| Item | How to get it | What it does |
| --- | --- | --- |
| **Continent Chart** | Empty map + ink sac | Use a blank chart on a continent or in its coastal waters to bind it, then use it again to open it. Read the bound chart from any dimension. |
| **Continent Compass** | Compass + gold ingot | Bind it to a continent from land or coastal waters. Its needle points to that continent's center in the bound dimension. |
| **Landfinder Compass** | Compass + amethyst shard | Points to the nearest continent at sea and to the nearest other continent from the mainland. |
| **Plate Survey Map** | Creative inventory, under Tools & Utilities | Use in Creative mode in a Cultivation Realm dimension to see nearby continents, plate boundaries, and your position. |

The Continent Chart shows domain borders, offshore islands, rivers, named sects and towns, surveyed villages, and main
roads. Pale markers and lines show predictions. An asterisk identifies an estimated structure in its tooltip.
As chunks load, the chart adds surveyed terrain and structure footprints, and dark road lines replace the corresponding
predictions. Ferry crossings appear as dashed lines. Players reading the same continent in the same save share its
survey and pins.

Scroll to zoom around the cursor, drag to pan, and use **Fit** to see the whole continent again. Right-click the map to
add or edit a pin. Hover over a structure to read its details or over a domain to highlight its borders and read its
name in the sidebar. The legend toggles layers such as towns, villages, and roads independently. Use the gear button
to adjust zoom thresholds for map details. Those settings apply across charts on your client. Each chart remembers its
position and zoom for the current session.

![Continent Chart showing a county town, a named village, and a surveyed road](img/atlas-continent.webp)

![Creative Plate Survey Map showing nearby continents and their plate boundaries](img/atlas-plates.webp)

In a Cultivation Realm dimension, `/sect search continent <query>` searches nearby continents and
`/sect search sect <query>` searches the current continent. Both accept Chinese and English name fragments. Click a
result's coordinates to fill in a teleport command. To obtain a chart already bound to the origin continent, use
`/give @s sect:continent_map[sect:continent={x:0,z:0,dimension:"sect:cultivation"}]`.

## Data packs and development

- Adjust continent spacing, domain size, biomes, and road limits in a dimension's generator settings. The bundled
  Cultivation Realm tries connections between counties up to 4,096 blocks apart and allows bridges up to 128 blocks
  long. Generation settings apply to new chunks. [Cultivation Realm settings](research/cultivation-realm-worldgen.md#数据包生成参数)
- County placement targets 2.5 towns per sect. Data packs can adjust the ratio and supply different material sets for
  roads, bridges, and docks in each climate. [County placement settings](src/main/resources/data/sect/worldgen/structure_set/county.json) · [Road and material settings](docs/sect-city-road-design.md#材料风格数据包)
- Continents, domains, sects, counties, and villages have seed-based Chinese and English names. Each save keeps a
  naming snapshot. Enable your naming pack before the dimension first uses its naming rules. [Naming data packs](research/cultivation-realm-worldgen.md#舆图命名)

Use JDK 25 and the Gradle Wrapper. Run `./gradlew build` to package the mod, `./gradlew runClient` to launch the
development client, or `./gradlew runGameTestServer` to run the GameTests. On Windows, use `gradlew.bat`.

## Gallery

![Sect architecture and grounds](img/2.webp)

![Sect buildings and paths](img/3.webp)

![Another view of the sect grounds](img/4.webp)
