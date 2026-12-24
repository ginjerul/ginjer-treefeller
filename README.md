# GinjerTreefeller

Break the trunk of a tree with an axe and the whole tree comes down: wood, branches, roots and the leaves nothing holds any more.
It is a separate Paper plugin (26.2, Java 25; the branch `main` is for 1.21.11). It works on its own, and it knows the custom trees of GinjerWorldgen's maps block by block.

## Install

Put `GinjerTreefeller.jar` (from the `dev-latest-26.2` release) into `plugins/` and restart. Settings are in `plugins/GinjerTreefeller/config.yml`.

| Command | Who | What |
|---|---|---|
| `/treefeller` (`/tf`) | `treefeller.use` (everyone) | turn it on or off for yourself; `on` and `off` too |
| `/treefeller reload` | `treefeller.admin` (operators) | read the config again |

Sneak to cut a single block. A cut near the ground takes the whole tree, a cut higher up (more than `whole-tree-below` blocks above the lowest wood) only what is above it.

## Replanting

Where a whole tree came down, a sapling is planted (`replant: false` in the config turns that off). It grows the normal way, bone meal works too.

- **Trees of the game** get their own sapling, four of them for a trunk of 2 x 2.
- **Trees of a map** (GinjerWorldgen, or a `TreeSource`) are remembered in the chunk, up to 4 KB each. When the sapling grows, the very same tree comes back, not a vanilla one.
  If something was built in its way, it stays a sapling.

The player plants it, so an area where they may not build gets none. Mangroves and trees that stood in water get none either. A cut high up, or a tree that stopped falling halfway, plants nothing.

## What counts as a tree

1. **A plugin knows it.** GinjerWorldgen (with `WorldTrees`) can tell which blocks a tree of its map was planted with. Exactly those fall, also when the tree has two kinds of wood, no leaves, or crowns that grow into each other.
2. **Otherwise it is worked out from the blocks:** wood of one kind that hangs together, standing on the ground, with at least `min-leaves` leaves that grew. When trees touch, each trunk keeps the wood nearest to it. This covers the game's own trees and the trees of the resource island, the galleon sea and the Imperial Age map.

It does **not** fell:
- logs a player placed (remembered in the chunk), or a tree when one of those is broken
- wood without leaves that grew, such as log cabins built before the plugin was installed
- a tree with something built onto it (planks, glass, bricks ...)
- anything over `max-wood`

Leaves that another tree still holds stay, and so do leaves a player placed.

## Safety

- Every log is broken **by the player** (`Player.breakBlock`), so Nodes territories, WorldGuard regions, CoreProtect, skills, quests and tool wear work as for any block. After three refused blocks the tree stops falling.
- Work is spread out: `wood-per-tick` and `leaves-per-tick` for a tree, `total-per-tick` for all of them. Chunks are never loaded for it.
- It stops when the player leaves, dies, changes the world, goes more than 64 blocks away, puts the axe away, or when the axe is about to break. What was cut so far lands at the foot of the tree.

## For other plugins

A plugin with trees of its own can register a `ginjer.treefeller.TreeSource`:

```kotlin
server.servicesManager.register(TreeSource::class.java, MyTrees(), this, ServicePriority.Normal)
```

`treeAt(world, x, y, z)` gives the tree a log belongs to, or null. `grewHere` says that leaves the game counts as placed came with the map.

## Limits

- Logs placed **before** the plugin was installed are not remembered. The rules above still keep houses safe, but a pillar of logs inside a natural tree of the same wood falls with it.
- Trees without leaves, and on worlds that are no GinjerWorldgen map also trees with two kinds of wood or with leaves the game counts as placed, only fall whole when a `TreeSource` knows them. So the bare dead trees of the resource island, the galleon sea and the Imperial Age map are cut block by block.
- Trees that are worked out from their blocks and stand 5 blocks or less apart, with roots grown into each other, now and then come down together
  (2 of 42 pairs in the tests; from 6 blocks on every one of them stays apart). Never on the Age of Discovery map, which knows its trees.
- Mangrove roots, vines, bee nests and giant mushrooms are not taken along.
- If the server stops while a tree is falling, the rest stays up; one more cut brings it down.

## Build and test

```bash
./gradlew test shadowJar
```

`src/test/resources/trees.bin.gz` holds every shape of every custom tree (23 species of the Age of Discovery map, 23 of the Imperial Age map, 8 of the islands). `tools/export_trees.py` of ginjer-worldgen writes it.
`src/stubs` has only the signatures of GinjerWorldgen's `WorldTrees`, to compile against; they are not packed.
