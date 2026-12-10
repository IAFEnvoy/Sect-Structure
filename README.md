# Sect

**Sect** adds the **Cultivation Realm**, a dimension of mountain ranges, river valleys, and continents separated by open
sea. Follow a road between walled towns, climb to a mountain sect, or chart a course to the next continent.

![A cultivation sect built into the landscape](https://raw.githubusercontent.com/IAFEnvoy/Sect-Structure/refs/heads/master/img/1.webp)

The mod JAR includes Ultramarine. Install it on both the client and the server for multiplayer.

## Enter the Cultivation Realm

Keep **Generate Structures** enabled. With command permissions, run:

```mcfunction
/sect tp sect:cultivation
```

The command looks for a safe landing near your current coordinates. If those coordinates are at sea, it looks for a
landing on the nearest mainland.

New sects, their outer districts, and county towns generate in the Cultivation Realm and other dimensions using the
`sect:cultivation_realm` generator. The Overworld keeps its usual structure generation. Buildings already generated in
existing saves stay in place.

## Explore the realm

- **Sects of four sizes.** Small sects center on a garden courtyard. Medium sects connect courtyards by branching
  streets. Large and enormous sects spread across multiple districts, with the largest spanning dozens of chunks. Look
  for training yards, libraries, alchemy halls, and treasure vaults among white walls, grey roofs, and red pillars.
- **County towns and roads.** Walled counties have gates, markets, and streets. Roads follow the terrain, with mountain
  switchbacks, timber bridges, and docks. Nearby villages can gain paths to the county network.
- **Continents and domains.** Mountain ranges and rivers help define domain borders. Explore temperate lowlands, snowy
  forests, desert badlands, forbidden lands, and offshore islands.

In the realm, use `/locate structure #sect:sect` to find a sect or outer district. Use `/locate structure sect:large` or
`/locate structure sect:enormous` to find the entrance of a larger sect. Use `/sect search sect <name>` to search the
current continent by name, or `/sect search continent <name>` to find nearby continents. Both search commands accept
fragments in any installed naming language.

## Maps and navigation

| Item                   | How to get it                               | What it does                                                                                                        |
|------------------------|---------------------------------------------|---------------------------------------------------------------------------------------------------------------------|
| **Continent Chart**    | Empty map + ink sac                         | Use it on a continent or in its coastal waters to bind it. Use the bound chart again to read it from any dimension. |
| **Continent Compass**  | Compass + gold ingot                        | Bind it on land or in coastal waters. It points toward that continent's center in the bound dimension.              |
| **Landfinder Compass** | Compass + amethyst shard                    | Points toward the nearest continent at sea, or the nearest other continent from the mainland.                       |
| **Plate Survey Map**   | Creative inventory, under Tools & Utilities | Use in Creative mode in the realm to see nearby continents, plate boundaries, and your position.                    |

The Continent Chart shows domain borders, rivers, islands, and named settlements. Pale markers and roads show
predictions. Exploring updates the chart with confirmed structures and surveyed routes. Dashed lines mark ferry
crossings. Drag to pan, scroll to zoom, use **Fit** to return to the overview, and right-click to place a pin. Players
reading the same continent in one save share surveys and pins.

![Continent Chart showing the full coastline and domain borders](https://raw.githubusercontent.com/IAFEnvoy/Sect-Structure/refs/heads/master/img/atlas-continent.webp)

![Plate Survey Map showing continents and plate boundaries](https://raw.githubusercontent.com/IAFEnvoy/Sect-Structure/refs/heads/master/img/atlas-plates.webp)

## Data packs and development

- Configure continent spacing, domains, biomes, and county road limits in the dimension
  generator. [Generator settings](https://docs.iafenvoy.com/docs/mod/sect/datapacks#geography-and-roads) · [How the realm generates](https://docs.iafenvoy.com/docs/mod/sect/world-generation)
- Customize road, bridge, and dock materials by
  climate. [County road materials](https://docs.iafenvoy.com/docs/mod/sect/datapacks#county-road-materials)
- Extend naming pools and translations with a data pack. Install new naming pools before the dimension saves its naming
  rules for the first time. [Naming data packs](https://docs.iafenvoy.com/docs/mod/sect/datapacks#naming-data-packs)
- Query named sects and their generation status from another
  mod. [Sect API](https://docs.iafenvoy.com/docs/mod/sect/api)
