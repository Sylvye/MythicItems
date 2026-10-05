# Verification record — MythicItems 1.2.2

Checked on 2026-10-05 with Java 25 and Paper 26.2 build 129. Existing server worlds were not opened or changed.

## Automated tests

`bash gradlew build` (macOS/Linux) or `gradlew.bat build` (Windows) compiles/tests all three sibling projects.

| Project | Tests | Failures | Skipped |
|---|---:|---:|---:|
| MythicItems | 117 | 0 | 0 |
| ConfigurableCrafts | 104 | 0 | 0 |
| ItemLock | 17 | 0 | 0 |
| Total | 238 | 0 | 0 |

Eleven garden checks cover seeded outward bands, shuffled column order, scattered unique feature positions, area-scaled tree density, zero density, configuration validation/persistence, loaded-area accounting, feature commit sequencing, hanging moss preserving logs, stale-write rejection, chunks unloading after staging, whole-tree boundary rejection, protection cancellation, queue purge, and preservation of log axes and leaf properties. Test classes run in separate JVM workers so large MockBukkit terrain fixtures do not accumulate across classes.

Thirty-one additional checks cover both hearts preserving main-hand food, shields, placement, block access, and entity interactions; ItemLock rejection of ordinary/glow frame, armor stand, Allay, and shelf deposits; explicit item denial; same-identity charge decay/resumption and mode matching; Guardian stop/switch event ordering and deferred release; active-beam cancellation; zero/default/custom knockback without changing Sculk; stale damage rejection; native-only moss with expanded feature coverage; moss commits preceding tree generation; successful-only Dial feedback; charge cleanup on death, logout, and lost custody; and one-time defaults migration plus speed/radius validation and persistence.

Revision checks prove sculk applies only native feature output, removal recovery resets both saved craft history and ConfigurableCrafts' permanent counter, old ground copies cannot return after a new identity is created, and completion accepts item types only. The removed online-delivery syntax is rejected without changing inventory.

Six new checks cover stacking Creaking health loss, the precise 60-second inactivity deadline and reset on each hit, reload/offline-expiry restoration, the one-HP capacity floor, preservation of unrelated health modifiers, ordinary damage not delaying recovery, and rejection of natural Creaking, cancelled, or zero-damage hits. Successful summoned hits apply no poison; restoring capacity does not heal existing damage.

Seven sculk checks cover sparse soul particles within the selected radius, the outward sonic wave's progression and termination, radius calculation from the original bank with remaining-XP clamping, passive/hostile damage with owner/pet/team/radius exclusions, rejection of imaginary vein support, placement after support commits, and cleanup of previously floating veins. MockBukkit's existing `MultipleFacingDataMock` supplies the missing sculk-vein interface for these fixtures; native checks validate real Minecraft block shapes separately.

Retained checks cover rapid clicks, two concurrent editors, unchanged recipe registration during preview updates, custom-setting migration, charge preservation during editing, guardian-only damage interruption, two-second decay/resumption, original-bank retention and spend clamping, Darkness rejection, child right-click routing, primary-overworld daily recharge and restart persistence, offline infection counts/lineage migration, Health Boost and logout cleanup, removal invalidation/reset/cascade, creative ground-copy rejection, confirmed drops, failed pickup delivery, and ItemLock recovery validation immediately before spawning.

Existing checks retain global craft competition, permanent limits across restart/recipe recreation, shift-click consumption, cancelled craft gates, full inventories, ingredient remainders, discovery behavior, XP accounting/overflow, forced offhand/clearing/swaps, both cure outcomes, lethal Smite cure precedence, instant-potion swaps, poison/regeneration suppression, summon ownership and curse exclusions. ItemLock material/exact matching and presentation-independent protection tests remain.

These are unit and MockBukkit integration tests. They do not establish graphical rendering or full vanilla multiplayer input behavior.

## Native Paper acceptance checks

All three production plugins load together and shut down cleanly in the isolated `mythic-test` server at `127.0.0.1:25576`. A separate test-only helper uses real server player/entity objects and captures outgoing packets. It is excluded from release JARs and restricted to this isolated server.

Passed checks:

- Native Guardian charging decays by half after 20 switched ticks, resumes the same charge, and requires the remaining 45 charging ticks to fire. Switching once the beam starts cancels it. Real targets receive zero, 0.15, or custom knockback with proportional lift and no extra vanilla damage impulse.
- Actual main-hand use packets start food consumption and shield blocking for both bound heart types without starting a heart charge. Specialized ItemLock deposit routes are also covered by the integration tests above.
- Blue skulls maintain configured air speed over twelve native ticks at 0.1, 1.4, and 5 blocks/tick; displacement matches speed. Bundled spawn packets include the custom acceleration for client prediction. Native explosions destroy terrain when enabled, preserve it when disabled, and respect cancellation by another listener.
- A full radius-48 native garden produces 3,802 pale oak log blocks and 1,488 moss blocks beyond 32 blocks at default density 16, preserves chest/bedrock fixtures, and loads no additional chunks. Each outward band commits moss before trees, and each feature completes before staging the next. The queue completes through the bounded terrain tick worker.
- Across 24 native vegetation seeds, all four basal trunk columns retain their first three blocks (logs or a native Creaking Heart), with intact canopies. Staging leaves actual terrain untouched. A vegetation attempt at an actual loaded-area edge returns no clipped tree and loads no adjacent chunk. Staged state/fluid predicates and height queries use staged blocks; decorative moss cannot overwrite logs.
- Dial charging and activation produce particle packets; successful activation emits exactly one Creaking and one beacon sound packet. Rejected repeat use emits no activation sound.

- All three installed configured features produce staged changes: `minecraft:sculk_patch_deep_dark`, `minecraft:pale_moss_patch`, and `minecraft:pale_garden_vegetation`. Vegetation output includes pale oak logs, and the full Dial pipeline creates new trees after converting the surface. Staging leaves actual blocks untouched, preserves chest/bedrock fixtures, and does not load chunks. Feature-only batched sculk conversion produces decorations; generated shriekers cannot summon Wardens.
- Generated sculk veins retain only faces supported by actual Minecraft collision/support shapes. An existing floating vein fixture is removed; valid native veins remain. Cleanup does not load distant chunks.
- Charging emits `minecraft:sculk_soul` packets within the blast radius; release emits the outward `minecraft:sonic_boom` wave. The blast damages a passive cow and hostile zombie, spares its owner, and does not hit an entity beyond the displayed radius.
- Held duplicate item entities are rejected. Native cancelled drops retain inventory/custody; successful drops commit after the entity exists. Dropped items glow and send color-team packets while the player's existing scoreboard team remains intact.
- `/mythics recover <item>` removes held online copies. Real compressed offline player-data fixtures are cleaned in both `.dat` and `.dat_old`: inventory, ender chest, bundle, and shulker contents lose only the selected mythic. XP and unrelated metadata/items are preserved. Online bundle/shulker copies and a loaded chest copy are also removed.
- Guardian helpers send two entity-add packets, remain absent from the physical world, and send removal packets on cleanup. The charged attack hits a wild cow, mines an oak-plank fixture, and stops on damage.
- Maximum charge fires fifteen distinct simultaneous blue-skull cone directions. The damage handler applies 25 direct damage. The two-second undead charge fires automatically.
- Infection adds a maximum-health heart; cure removes it. Summoned undead have helmets with zero drop chance. Eight creakings are invulnerable and spawn apart. Native gaze memory excludes the active holder while preserving another observer.
- Summoned Creaking hits stack native maximum-health reductions (20 → 19 → 18) without poison. Expiring the saved deadline restores maximum health to 20 through the normal ability tick.
- Cursed damage packets are replaced by zombie-hurt sound plus hurt-animation feedback; the ordinary player damage trigger is absent. Death triggers are replaced by zombie-death packets.
- Totem revival applies Health Boost V, maximum health 40, and no new absorption effect; removal recovery cleans it up.

These checks exercise the actual adapter, native feature placement, saved player data, entity behavior, and packet paths. Capturing replacement sound/render packets is distinct from hearing or viewing them in a graphical client. Native acceptance logs are retained in `test-server/revision-1.2.2-native-check.log`; the extended outward-generation and tree-integrity run is in `test-server/pale-garden-native-check.log`.

Reproduce with `bash gradlew nativeChecksJar` or `gradlew.bat nativeChecksJar`, installing its test-only JAR alongside the production JARs in the isolated server, then running `nativechecks selftest` with no connected players. `tools/run_test_server.py` uses `JAVA_HOME` (or Java from PATH) and an isolated `test-server/paper-26.2-129.jar`; its console command queue is `test-server/commands.txt`. This helper creates fixture terrain and deliberately removes test artifacts; it must never be installed on the live server.

## Resource pack

`tools/build_pack.py` verifies supplied pixels after cropping/transposition and checks every custom model/texture reference. The pack contains 64 time-selected Dial frames, four Totem charge states, static item textures, and the parent animation at two ticks per frame. The replacement child sprite is unchanged, including its 18 × 18 dimensions. Checked-in `sprites/` files are authoritative. Metadata remains format 88.0; the SHA-1 describes the standalone ZIP.

## Graphical-client checks still unverified

A graphical Minecraft 26.2 client was unavailable. The available headless client library does not support the 26.2 protocol. These checks remain separate from the passed automated/native checks:

- Pack loading/rendering, glint, animation, all clock/totem states, replacement child texture, native zoom, beam appearance, visible colored outlines, and audible sound replacement without overlapping player sounds.
- Pale Garden outward animation, canopy appearance, and perceived forest density at default/custom settings.
- Charge-particle density and sonic-wave appearance as seen in a graphical client; emission, positions, and particle types are checked automatically and on Paper.
- Real mouse/key release and switching, multiplayer charge/cooldown presentation, rapid menu interaction over the network, repeated skull hits, summon navigation/gaze behavior, and dawn cleanup during actual sleep.
- End-to-end crafting/pickup/death/respawn and creative inventory actions, chunk-boundary recovery and old-copy removal after removal/recraft, potion delivery routes, protection-plugin compatibility, and terrain appearance around varied terrain/structures.

The release manifest records hashes and test counts from the actual reports. Automated/native results support the implementation; the remaining client checks are not claimed as completed.
