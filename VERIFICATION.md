# Verification record — MythicItems 1.3.0

Checked on 2026-10-05 with Java 25 and Paper 26.2 build 129. Only the isolated acceptance server was used; existing production worlds were not opened or changed.

## Automated tests

`gradlew.bat build nativeChecksJar` compiles and tests all three projects.

| Project | Tests | Failures | Skipped |
|---|---:|---:|---:|
| MythicItems | 189 | 0 | 0 |
| ConfigurableCrafts | 109 | 0 | 0 |
| ItemLock | 17 | 0 | 0 |
| Total | 315 | 0 | 0 |

The seven pocket-dimension tests cover invalid floors and obstructions, durable paired portal anchors, floor/headroom placement, bucket, liquid and piston protection, safe arrivals sized for the entity, occupied versus empty closure, legacy spyglass identity/model migration, and removal of old edible-amethyst components. Existing gameplay, terrain, grants, recovery, custody, configuration and curse tests also pass. MockBukkit uses distinct world keys for the persistence fixtures, and its missing block passability implementation is supplied by the arrival fixture.

## Native Paper acceptance

`nativechecks pockets` on the isolated loopback-only server verifies full-floor validation (lower slabs are rejected), the full two-second held-use creation gate, a white-concrete-only terrain generator with clear space above, live non-player dimension travel, origin arrival, a three-second portal cooldown, paired return travel, Resistance II and Regeneration II, empty-dimension closure, a four-block blink, and the forward boost.

`nativechecks pocketsreload`, after stopping and restarting the server, verifies that a saved open portal, a placed diamond block, and a named stored pig survive restart. This exposed and fixed Bukkit YAML location resolution occurring before the saved worlds were loaded. Portal anchors now store explicit world names and coordinates. World-change and entity-crossing saves are coalesced on the next tick to avoid redundant writes; opening, closing and shutdown flush state immediately.

World blocks/entities remain ordinary Minecraft world saves. Portal pairs, return routes and offline player occupancy are saved atomically in `plugins/MythicItems/pockets.yml`. Closing removes portal protection/particles without resetting the world.

## Resource pack and release

`tools/build_pack.py` verifies that the supplied Dimension’s Rend sprite pixels are preserved exactly and validates every custom model/texture reference. Spyglass models, textures and source sprite are removed.

`tools/package_release.py` creates the plugin/resource-pack release and editable source archives. `tools/verify_release.py` checks JAR contents, release hashes, the resource-pack SHA-1, sprite sources, and source archive contents.

## Limits

A graphical Minecraft client was not used for this revision. Particle appearance, sound mix and the in-client sprite have server-side/pixel validation, but no new graphical-client acceptance run.
