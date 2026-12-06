# Named sect API

Call `com.iafenvoy.mxt.sect.api.SectApi` on the server thread with the `sect:cultivation` level. The caller supplies a continent ID, or resolves it from block coordinates with `continentAt`. The method returns an empty optional in the open ocean.

Use `SectApi.plateAt(level, x, z)` to resolve the Voronoi plate of any position in a dimension using the cultivation generator. This includes deep-ocean coordinates. It returns the ID of the plate's continent without loading chunks.

```java
var realm = server.getLevel(ResourceKey.create(Registries.DIMENSION,
        Identifier.fromNamespaceAndPath("sect", "cultivation")));
if (realm != null) {
    SectApi.continentAt(realm, x, z).ifPresent(continent ->
            SectApi.sects(realm, continent).thenAccept(sites -> {
                for (var site : sites) {
                    if (site.status() != SectInfo.Status.GENERATED) continue;
                    String displayName = site.name().localized("zh_cn");
                    // Add displayName to the rumor text using your mod's own phrasing.
                }
            }));
}
```

The future supplies an immutable snapshot. The first request surveys the continent in the background, and completion runs on the server thread. Use a callback and handle exceptional completion if the request queue is full or the server stops. Unknown continents and other dimensions return an empty list. Queries do not load chunks.

Each `SectInfo` contains a tier, continent, world position, status and the same paired name as the chart. Read `name().zh()` or `name().en()` to generate text in either language. The directory assigns names unique in each language across all sect tiers on that continent and saves them by ID. Use only `GENERATED` entries for reports about confirmed sects, or include `PLANNED` entries for rumors about unexplored areas.

Use `id()` as the key for references within a save. It contains the registered structure ID and the primary start chunk. The ID and name are preserved when the map moves a marker to its generated position. When a regular layout fails during new chunk generation, its small retreat takes the same ID and name. Check `fallback()` and `size()` to describe the actual site, while `tier()` retains its original classification. Pre-existing chunks can predate the retreat rule. The chart drops an estimate when surveying such a chunk reveals no structure.
