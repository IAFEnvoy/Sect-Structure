# Sect

Follow a lantern-lit stone path through a mountain gate and into a cultivation sect. **Sect** adds Chinese-inspired
compounds to Minecraft's Overworld, from quiet garden courtyards to sprawling settlements with bridges, temple halls,
and winding mountain stairs.

![](https://raw.githubusercontent.com/IAFEnvoy/Sect-Structure/refs/heads/master/img/1.webp)

## What you'll find

- **Four sizes of sect.** Small sects group a few buildings around a garden. Medium sects link courtyards with branching
  streets. Large and enormous sects connect several districts, with the biggest compounds stretching across dozens of
  chunks.
- **Architecture built into the landscape.** Grey tiled roofs, white walls, red pillars, and stone terraces frame the
  paths. Roads climb slopes, cross waterways on bridges, and wind up steep terrain on switchback stairs. Some routes
  loop back through neighboring districts.
- **Buildings to explore.** Look for training yards, libraries, alchemy halls, dormitories, and herb gardens. If you
  find a treasury, look for its loot chest.

## How to play

Start an Overworld with **Generate Structures** enabled. In an existing world, explore newly generated chunks. Look for
sects in biomes such as plains, meadows, and cherry groves. Larger ones can also appear in forests and mountain biomes.

If you have permission to use commands, try `/locate structure sect:large` for a large sect's entrance or
`/locate structure sect:enormous` for the biggest size. `/locate structure #sect:all` searches all Sect structures,
including outer districts.

### Charting the Cultivation Realm

Craft a **Continent Chart** with an empty map and an ink sac. Use the blank sheet on a continent or in its coastal
waters in `sect:cultivation` to draw the chart and bind it permanently. Use it again to open it. In open ocean,
the action bar reports that there is no continent to bind to. You can take a bound chart home and read it in
any dimension. The chart shows domain
borders, offshore islands, rivers and named sects across the continent. Light sect icons are estimates.
Exploring confirms their locations and adds surveyed biomes. If the terrain cannot fit the planned
buildings, a small retreat takes their place and keeps the sect's name.

Scroll to zoom around the cursor, drag to pan, and use **Fit** to see the continent again. The scale bar measures
blocks. Right-click the paper to name a pin, or right-click an existing pin to rename or remove it.
Everyone reading a chart of the same continent shares its pins.

Map labels start enabled. The full map shows enormous sects. From **Fit**, zoom in one step to reveal large and medium sect icons,
then another to reveal small sect icons. Hover over a realm or marker to highlight it.
The player marker points where you are facing. Zoom all the way out for bearings to nearby continents,
and hover over an arrow to see the destination and its distance. The legend toggles sect icons, map pins,
domain names, sect names and bearings separately. A grey entry means the layer is hidden.
After use, the chart's item name includes the continent's name.

Craft a **Continent Compass** with a compass and a gold ingot. Use it on a continent or in coastal
waters to bind it to that continent permanently. Craft a **Landfinder Compass** with a compass and
an amethyst shard. It points to the nearest continent at sea and to the closest other continent from
the mainland. Both compasses point toward the destination's center in the Cultivation Realm. Use either
compass to see the destination's name and distance.

To give someone a chart of the origin continent, use `/give @s sect:continent_map[sect:continent={x:0,z:0}]`.
The two numbers identify a continent's placement grid cell. A bound chart shows its grid coordinates in the tooltip.

In the Cultivation Realm, `/sect search continent <query>` searches continent names within nine placement cells
in each direction, and
`/sect search sect <query>` searches the current continent. Both accept Chinese and English name fragments.
Click a result's coordinates to fill in a teleport command.

Operators with the same permission as vanilla `/tp` can use `/sect tp <dimension> [<players>]` to enter any dimension using the Cultivation Realm
generator. For example, `/sect tp sect:cultivation` teleports the executor and `/sect tp sect:cultivation @a`
teleports all online players. The command looks for solid, dry ground near each player's current X/Z and searches
the nearest mainland when those coordinates are at sea.

Continent, realm and sect names are generated from the world seed. The chart displays them in Chinese or English.
The default dictionaries are separate files under `data/sect/atlas/names/`. To add sect vocabulary, put a JSON file
such as `data/your_pack/atlas/names/sects/extra.json` in a data pack and include the lists you want to extend.
Enable the pack before the dimension first uses the naming rules. The save keeps a snapshot to preserve existing names.

**Note: Since Ultramarine don't publish 26.1.2 version, this mod Jar-in-Jar own compiled version. This will be removed
once they release official version.**

## Gallery

![](https://raw.githubusercontent.com/IAFEnvoy/Sect-Structure/refs/heads/master/img/2.webp)

![](https://raw.githubusercontent.com/IAFEnvoy/Sect-Structure/refs/heads/master/img/3.webp)

![](https://raw.githubusercontent.com/IAFEnvoy/Sect-Structure/refs/heads/master/img/4.webp)
