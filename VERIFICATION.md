# Verification record — MythicItems 1.4.11

Latest verification: 2026-10-16 with Java 25 and Paper 26.2 build 129. Native checks ran on the isolated loopback acceptance server; production worlds were not used.

## Rend dimension lifecycle — 2026-10-16

`clean build :nativeChecksJar` passed: 498 MythicItems, 128 ConfigurableCrafts, and 38 ItemLock tests (664 total; zero failures, errors, or skips). Coverage includes active-world migration and recreation, removal of obsolete references, legacy and Paper 26.2 dimension storage cleanup, repeated resets, inactive-player evacuation, cancelled evacuation, unload/save/creation failures, rollback anchor rebinding, deletion failure reporting, traversal rejection, and symlink safety.

On a fresh isolated loopback Paper server, `nativechecks pockets`, `pocketsreload`, `pocketsreset`, and `pocketsresetreload` passed across three server starts. Active terrain, entities, and portals survived restart. Legacy folders were removed without loading them; missing retired worlds were not created. Reset evacuated players with inventory intact, unloaded the old dimension, deleted its actual storage, and left exactly one pocket folder and one loaded pocket after restart. Previous server saves were not used. Logs: `.gradle/rend-verification/clean-build.log` and `.gradle/rend-verification/rend-native-{initial,reset,restart}.log`. All isolated server processes stopped cleanly.

## Mythic custody and gameplay patches — 2026-10-11

Clean three-project build passed: 483 MythicItems, 128 ConfigurableCrafts, and 38 ItemLock tests (649 total; zero failures, errors, or skips). The 33 new custody-patch scenarios cover multiple carried identities without ejection, acquisition order across inventory changes/cursor/restart and simultaneous pickups, promotion/reacquisition, ordinary crafting/grants, dormant resources/passives/revival, Legendary coexistence, second-heart acquisition rejection, parent-cure cleanup including offline/opposing children and stale login copies, main-hand use priority and charge continuation, rage cleanup with foreign potion preservation, first-landing immunity and lifecycle cleanup, and Seraph craft/curing-death sound pitches.

`nativechecks custodypatch`, `nativechecks angels`, and `nativechecks hearts` passed on the isolated Paper server. Native item-use classification covered pearls, wind charges, bows, crossbows, shields, food, potions, fishing rods, horns, flint and steel, and blocks; a sword still allowed offhand charging. Real fall damage was cancelled after dash tracking ended, while the next fall dealt damage. Craft sound packets carried challenge-complete at pitch 1.5; an actual curing death emitted exactly one trident-thunder packet at pitch 0. Existing angel combat, health, sharing, Judgment, revival, curse exhaustion, respawn, and cleanup checks passed. Server shutdown completed normally. Log: `test-server/custody-patch-native-check.log`.

Release version is 1.4.10. Existing identities, resources, cooldowns, and craft allowances remain intact; additive acquisition-order fields initialize old custody without a timer migration. Sculk abilities and editable resource-pack assets are unchanged. Sound verification uses native packets; no graphical-client or listening inspection was performed.

## Gameplay timers use server ticks — 2026-10-07

Java 25 / Paper 26.2 build 129: `:test` passed 336 tests with zero failures, errors, or skips. `:jar :nativeChecksJar` built successfully. All ability cooldowns, portal creation cooldowns, blink recharge, summon expiry, Creaking health recovery, and native feedback windows now use server ticks. Existing charging and effect durations share the same gated scheduler. Displays retain seconds (`s`), with 20 ticks per configured second. Tick-rate changes accelerate gameplay timers; `/tick freeze` pauses them. Day/night abilities still follow world time.

State schema 4 persists the gameplay clock and imports millisecond cooldown/recharge deadlines once. Saved timers retain remaining tick time across restarts without counting server downtime. Legacy entity expiry/recovery deadlines migrate against the persisted cutover snapshot, including entities loaded later. Summon and skull purge markers use persisted sequences. Tests cover freeze, exact recharge boundaries, catch-up, migration, restart persistence, and legacy summon expiry.

`nativechecks gametimers` passed asynchronously through the actual plugin scheduler: freeze pauses the clock; at tick rate 10000, hold charging activates after the configured ticks, cooldown blocks until its deadline, blink charges return, summons expire, and lost Creaking health capacity recovers. Fake clients acknowledge world loading and supply repeated held-use input. `nativechecks totemclock` passed three consecutive natural dawns with charge spending and immediate display/model refresh. `nativechecks revivalanimations` and `nativechecks pockets` passed their existing damage, packet, portal, recharge, and cooldown checks. The blink obstruction fixture now uses an actual solid obstruction. No graphical-client inspection was performed.

Logs: `test-server/game-tick-native-check.log` and `test-server/game-tick-pockets-native-check.log`. Original tick rate and freeze state were restored; the isolated server stopped cleanly.

## Hexed Totem dawn recharge and bossbars — 2026-10-07

Java 25 / Paper 26.2 build 129: `:test` passed 332 tests with zero failures, errors, or skips. `:jar :nativeChecksJar` built successfully. Dawn and ability cooldown bars use the existing seconds format; the dawn bar follows primary-overworld time using the same 20-ticks-per-second conversion as Pale Dial. Recharge runs before display updates and refreshes Totem models and lore immediately when charges change.

State schema 3 persists the observed world day separately from cumulative dawn progress. Tests cover consecutive dawns with charge spending, repeat polling, rollback followed by the next dawn, skipped/offline days and restart, legacy future-clock rebasing and forward catch-up, missing/malformed saved worlds, and simultaneous seconds-based bars. Existing inventory/mainhand/offhand visibility, cursor exclusion, and hiding at capacity checks pass.

`nativechecks totemclock` passed asynchronously through the real plugin scheduler at tick rate 10000. Three consecutive natural dawns restored one charge each, with revival consuming the charge between dawns. Each dawn immediately updated the actual item model and charge lore and reset the visible countdown; ability cooldown and dawn bars coexisted with seconds labels. The fixture did not call recharge directly or manually advance days. The original tick rate (20), daylight-cycle setting, recharge settings, and world time were restored. No graphical-client inspection was performed.

Log: `test-server/totem-clock-native-check.log`. The isolated server stopped cleanly.

## Item gameplay updates — 2026-10-07

Java 25 / Paper 26.2 build 129: `:test` passed 328 tests with zero failures, errors, or skips; `:jar :nativeChecksJar` built successfully. Added coverage checks Hexed Totem charge completion, cooldown without revival costs, marked-fang Slowness IV for 60 ticks, cancelled/unrelated hits, caster/summon/PvP protection, item-switch persistence, disable cleanup, and item refresh/identity. Two old lore fixtures now assert the existing Sonorous Detonation title.

`nativechecks wrath` passed on the isolated loopback server: native hold-use activates after 60 ticks; 40 fangs spawn over 200 ticks on valid ground within eight blocks; actual native fang damage applies the slow and retains caster ownership. Formation checks verify owner/ally spacing, distinct stable slots after re-adoption, rebuilding after removal, no formation teleport, and one melee target while other summons maintain approach slots. Creaking brain targets are updated through the native adapter because ordinary Bukkit targeting does not replace their attack memory. Final fangs may complete their natural strike after the spawning window; lifecycle cleanup removes them. No graphical-client verification was performed.

Log: `test-server/item-gameplay-native-check.log`. The isolated server stopped cleanly.

## Blink collision and recovery countdowns — 2026-10-07

`bash gradlew :test` passed all 322 tests with zero failures, errors, or skips. The plugin JAR and native-check JAR build successfully. Coverage includes continuous diagonal collision checks, thin and partial shapes, world height/border limits, two-minute capacity recovery for both hearts, saved progress from the previous interval, recovery bar lifecycle, and inventory/hand totem countdowns across paused time, sleep, dimension changes, and clock rollback. Stored totems cannot revive; the older charge-lore fixture now verifies offhand revival.

`nativechecks blinkpaths`, `nativechecks renddash`, and `nativechecks hearts` passed on Java 25 and Paper 26.2 build 129. Real collision shapes permit water, cobwebs, grasses, seagrass, waterlogged open trapdoors, and movement above slabs. Upward blink succeeds while touching the walls of a narrow hole. Solid walls, thin trapdoors, ceilings, and world borders shorten movement safely; shortened blinks spend one charge, while travel below 0.25 blocks and cancelled teleports spend none. Dash checks verify configured true damage and blindness, trail samples, protected damage, and PvP exclusions. Heart checks verify capacity-only recovery at the new interval. The dash fixture now derives its expectations from configured range, damage, and blindness instead of older defaults.

Log: `test-server/blink-recovery-native-check.log`. The isolated server was stopped cleanly. Bossbars are verified through their server state; no new graphical-client inspection was performed.

## Artifact revival animations — 2026-10-07

Both hearts send a client-only bundle containing the artifact display, native activation event, and immediate restoration of the held item. Hexed Totems replace their existing activation event with the same bundle using the remaining-charge model. Server inventory and item components remain unchanged. Exhausted or cancelled heart revivals do not animate.

`JAVA_HOME=<Java 25> bash gradlew :test :jar :nativeChecksJar` passed with 298 tests, zero failures, and zero skips. `nativechecks revivalanimations` passed actual lethal damage for all three artifacts: correct models, one activation each, unchanged held swords and components, remaining-charge accounting, no nested bundles, and no inventory spoof sent to observers. `nativechecks hearts` passed the existing revival, exhaustion, respawn, particle, sound, and recovery checks. `nativechecks selftest` passed all server checks. Log: `test-server/revival-animation-native-check.log`.

Vanilla client bytecode confirms that activation captures the held item with a death-protection component before inventory restoration. The animation also produces vanilla totem particles and sound locally; heart burst effects remain unchanged. Verification covers packet contents and client handling, without a graphical client inspection.

## Blazing targeting and legion equipment — 2026-10-07

`JAVA_HOME=<Java 25> bash gradlew :test :jar :nativeChecksJar` passed: 297 tests, zero failures, zero skips. Six new regression cases cover passive/hostile skull hits, legion melee/projectiles and target selection, unchanged Dial targeting, protected targets, independent enchanted armor snapshots, empty slots, native weapons, retired armor settings, and both hearts’ mob bursts with undead/pet/radius exclusions.

`nativechecks blazingtargets` passed on Paper 26.2 build 129: all six legion species copy body armor and wear gold helmets, preserve native bows/swords, copy neither caster hand, cannot pick up equipment, and have zero equipment drop chances. Legion AI selects a passive cow; real attributed skull, melee, and arrow damage reaches it. Changing caster or sibling armor does not alter other snapshots.

`nativechecks hearts` verifies that both hearts repel passive mobs while sparing undead mobs and cursed players. Only the Blazing holder emits the Wither death sound; the Withered holder retains one zombie death cue without duplicate player/totem feedback. Existing resurrection, recovery, and infection-bonus checks remain covered. `nativechecks selftest` also passed all existing server checks. Current native log: `test-server/blazing-targets-native-check.log`.

## Heart curse revival — 2026-10-07

Java 25 and Paper 26.2 build 129 verification passed. `bash gradlew :clean :test :jar :nativeChecksJar` passed after removing stale duplicate generated classes; the final `bash gradlew :test` run passed with 291 tests, zero failures, and zero skips.

Fifteen heart regression cases cover both heart types, repeated revival and exhaustion, cancelled/nonlethal damage, duplicate processing, totems in both hands, action-bar cadence, crafting sounds, exact recovery timing without healing, partial progress across revival, offline/dead pauses, saved deficit/progress, infection bonus changes, respawn restoration, foreign health modifiers, burst eligibility, and Smite/Weakness curing only after exhaustion. State-store coverage also verifies older saves default to no deficit and saved loss/progress survives reload.

`nativechecks hearts` passed actual lethal-damage and respawn checks for both curses: intact held totems; full healing at the reduced maximum; Resistance II for 100 ticks; soul, soul-fire-flame and explosion-emitter packets; Wither skeleton death sound without vanilla totem activation; 1.5 horizontal/0.4 upward burst velocity; Wither II for 600 ticks; undead exclusion; capacity-only recovery; infection bonus providing an additional revival; terminal Wither death sounds without zombie/player death duplication; and restored infection bonuses and full health after real respawn. Fake clients acknowledge world loading before receiving damage. `nativechecks selftest` also passed all existing server checks. Log: `test-server/hearts-native-check.log`.

## Automated tests

`gradlew.bat build nativeChecksJar` builds all three projects and runs their regression suites.

| Project | Tests | Failures | Skipped |
|---|---:|---:|---:|
| MythicItems | 265 | 0 | 0 |
| ConfigurableCrafts | 111 | 0 | 0 |
| ItemLock | 38 | 0 | 0 |
| Total | 414 | 0 | 0 |

Rend coverage includes bossbar fading, release/resume, sneak changes, damage, dropped custody, recovery, death, logout, invalid identities, disabled abilities and shutdown. Config tests validate every Rend setting, exact persisted values and resets. Artifact state tests exercise sequential 20-second recharge, holder changes, reload, offline elapsed time and no banking at full capacity.

Pocket tests cover invalid placement, protection against obstruction, entity-sized arrivals, occupied closure, portal replacement, invalid replacement preservation, online occupancy prevents closure while offline occupancy permits it, saved fallback exits and personal/world spawn selection, inventory storage, recovery/regrant, stale closure targets, restart persistence, newest legacy portal selection, retired portals, archived blocks, consolidated offline occupancy and preservation of stronger unrelated effects. MockBukkit's missing block passability implementation is supplied by the arrival fixture; native checks verify the actual Paper behavior.

Five new Guardian checks cover configurable wider-ray hits, spherical splash against entity bodies, outside/diagonal exclusions, single damage for beam/splash overlap, pet/team/PvP protections, wall occlusion, disabling splash, and water/steam particle positions within the radius. Existing setting slots keep their order. The splash fixture supplies nearby candidates because MockBukkit only searches entity positions; the native check verifies Paper's actual body-intersection query.

Four reset tests cover admin/console access and completion, invalid syntax, safe evacuation with inventories intact, cancellation preserving the existing world/pair, repeated reset and reload, offline return and retired-world respawn handling. They verify retired portal protection is removed, charge progress and portal cooldowns clear, the replacement accepts a new pair, and artifact identity/blink recharge plus unrelated stronger effects remain unchanged. Their MockBukkit fixture supplies missing passability, respawn-validation and chunk-generation behavior; all four execute without skips.

## Native Paper acceptance

`nativechecks tomus` verifies fifteen full beam pulses in five seconds despite an active hurt cooldown on every tick; armor, Resistance, absorption, shield blocking and cancelled damage remain effective. Both visual entities join a client-only collision-disabled team before spawn, and the team is removed when the beam ends. For pressure levels 1–5, outgoing particles contain the native `minecraft:geyser` payload with the correct `water_blocks`, and real native airborne movement reaches one block above the plume top within 0.15 blocks. Checks also verify one direct geyser damage hit per pressure, protected-target launch without damage, cancelled geyser damage preventing launch, and caster launch preserving horizontal velocity without attack damage. `nativechecks guardiansplash` passes with the updated damage bridge. Log: `test-server/tomus-native-check.log`.

Fifteen Tomus regression cases cover pressure boundaries, holding at maximum, fractional pulse cadence, release-time entity/block targeting, range, independent cooldowns, entity interaction input, immediate attack-mode switching, interruptions, disabled abilities, invalid targets, terrain and ceiling filtering, seeded irregular falloff, strongest-column overlap, protected entity/caster/item launch, cancellation, launch velocity and settings migration. Existing custom pulse intervals remain; only the old default of 0.5 seconds migrates to one-third second. Landing damage is unchanged.

The Tomus run used Java 25 and the same isolated Paper baseline on macOS. Its fake player fixture explicitly acknowledges client world loading and completes shield use before damage checks. A graphical Minecraft movement check could not run because the UI tool could not select the running game window; packet-level collision checks passed.

`nativechecks pocketsreset` executes `/mythics resetdimension` through its registered command handler. A cancelled evacuation keeps the original pair and canonical world; a subsequent reset evacuates an online occupant, preserves inventory, retires the pair, clears portal cooldowns and Rend charge progress, and retains the artifact and blink recharge. The replacement has fresh concrete over bedrock, the configured border, noon, clear weather and disabled natural spawning/daylight cycle. The previous build and stored pig remain intact. After a clean stop/restart, `nativechecks pocketsresetreload` verifies the new authoritative world, absent pair, archived construction/entity, returning-player evacuation with inventory and safe respawn handling. Log: `test-server/revision-1.3.7-native-check.log`.

The first native reset fixture incorrectly used Paper’s queued console dispatcher and asserted before the queued commands ran. The corrected fixture calls the registered plugin command synchronously; reset and restart checks pass. The initial run also logged one unrelated transient Windows file-lock error while saving artifact state; it did not recur in the reset/restart acceptance runs.

`nativechecks guardiansplash` aims the real charged beam into a stone floor. It verifies an off-center cow is hit, a nearby cow receives splash damage, overlap takes exactly one hit, outside/diagonal/walled targets remain untouched, and outgoing packets include water splash and white smoke. Its checks also passed in this revision; the log is `test-server/revision-1.3.7-native-check.log`.

`nativechecks renddash` checks a straight line of both end-rod and totem particles; one hit per intersected entity; the fangs attack sound; and exact 2 HP damage through full enchanted netherite armour, Resistance V, absorption and an active hurt cooldown. Absorption remains intact. Crossed players receive 60 ticks of Blindness I; missed players and contacted non-player mobs take no damage. Cancelled teleports cause no particles, damage or blindness. Cancelled damage and disabled PvP prevent harmful effects.

`nativechecks pockets` verifies rotating end-rod/totem charging particles around the player and Blink bossbar naming; replacement at a new target retires the old entrance, retains the shared world and guest inventory, and rejects stale closure attempts. Online occupants prevent closing the pair; offline occupants allow closure. A returning player uses the unlinked exit to reach a personal spawn with inventory intact; cancellation leaves the player inside without consuming the transit cooldown. Player launch packets apply immediately and again after client world loading. A mounted player and an item receive upward and forward velocity alongside their vehicle. It also verifies the shared two-second creation charge, full-floor validation, one portal pair, origin arrival, live entity transit, cooldown and paired return. It checks 0.6 upward and 0.35 horizontal velocity; Resistance II; and exactly four HP healed over 100 native potion-effect ticks by Regeneration II, including renewal near expiry. Owned exit effects remain until the five-second deadline and then end.

The blink checks prove blocked paths and cancelled teleports consume nothing; successful six-block blinks apply a 1.6 boost and spend one charge; capacity is three; an empty pool cannot teleport; and twenty seconds restores one charge. Recovery and replacement grants preserve the world and portal pair.

World checks verify fixed noon, clear weather, disabled natural spawning/daylight/weather cycles, the centered 1,000-block border, bedrock at minimum height and repair of an existing loaded chunk. Natural, patrol and raid spawns are rejected. Spawn eggs, breeding, spawners and custom/mythic summons are accepted.

Previously verified in 1.3.6, `nativechecks pocketsreload`, after a clean stop/restart, verifies the saved pair, a diamond-block construction and a named stored pig. Newly generated chunks retain white concrete over bedrock. A player returning from an archived dimension moves into the canonical world with inventory intact.

Previously verified in 1.3.6, `nativechecks pocketsclose` then a further stop/restart and `nativechecks pocketsclosedreload` verify that a closed pair stays absent, its interior exit survives, and a returning guest waits to use that exit before reaching a personal spawn with inventory and launch velocity intact. This fixture restores its temporary entrance/spawn terrain after broad tests modify it and explicitly loads the exit chunk before adding the simulated returning player.

`nativechecks selftest` also passes all existing server acceptance checks for grants/recovery, inventory transfers, offline removal, Guardian beams, Sculk, Blazing/Withered Hearts, Dial summons and Totem revival. The Dial fixture advances beyond its recorded used night before testing a second activation.

Creation/replacement uses a shared ten-second cooldown, starts only on success, appears in a bossbar, and survives recovery, reload and closure. Failed placement consumes nothing. Legacy closed worlds acquire a fallback exit when a player returns.

World blocks and entities remain ordinary Minecraft saves. `pockets.yml` stores one canonical world, at most one active pair, archived world references and online/offline player occupancy, the interior exit anchor, the creation cooldown deadline and reset-world references used to evacuate returning players. Legacy worlds retain their blocks/entities without an automatic merge. Opening/closing and shutdown flush state immediately; transit and occupancy writes are coalesced.

## Gameplay and presentation revision

The full build passes 414 tests with no failures, errors, or skips. New coverage checks exact 100→10 sculk level spending, fractional banks and custom damage, persisted settings/default migration, stored inventory passives, cursor/custody exclusions, actual-damage Rend opening cancellation, operator-only configuration and revoked access, obfuscated viewer previews without modifying crafted outputs, Dial glint refresh, and full-inventory Blazing crafting with an exactly-once metadata-preserving offhand drop.

`nativechecks pockets` passes on Paper 26.2 build 129. It checks upward/forward launches in both directions, delayed world load and teleport confirmation in both orderings, exclusion of Paper’s loading timeout as a real acknowledgement, exactly-once delivery of velocity, mounted passengers, Nether portal creation/travel cancellation, ten-second opening, inventory-held pocket boons, closure, cooldowns and blink behavior. The fixture explicitly moves its entry-test guest back outside before testing empty-pocket closure.

`nativechecks tomus`, `nativechecks guardiansplash`, and `nativechecks selftest` also pass, including the full existing server acceptance suite. Log: `test-server/gameplay-native-check.log`. The test server was stopped cleanly afterward. A graphical Minecraft client and the user’s laptop were not available through the workspace UI controls; visual and laptop acceptance remain unverified.

Install the rebuilt MythicItems and ConfigurableCrafts JARs together; viewer-aware owned recipe previews require the updated ConfigurableCrafts API. No resource-pack changes are required for these gameplay/presentation changes.

## Resource pack and release

`tools/build_pack.py` verifies the supplied Rend sprite pixels remain unchanged and validates all custom model/texture references. `tools/package_release.py` builds the release and editable-source archives. `tools/verify_release.py` verifies JAR contents, release hashes, pack SHA-1, sprites and source archive contents.

## Limits

No graphical Minecraft client was used. Bossbars, sounds, particles and item models have server/pixel checks; their visual appearance and sound mix have not had a new graphical-client acceptance run.

## Locked Rend placement, shared damage interruption, and game-time dawn tracking

The clean build passes 424 tests (275 MythicItems, 111 ConfigurableCrafts, 38 ItemLock), with no failures, errors, or skips. New tests verify immediate rejection of invalid portal terrain without charge/cooldown, nine-column charging previews, initial target retention after aim changes, completion-time terrain revalidation, common non-Guardian damage reset without resource spending, inventory dawn bars, cursor exclusion, paused game time, skipped-night recharge, clock rollback protection, supplied defaults, and custom-setting preservation. Existing mode-switch and damage-interruption expectations now match the shared policy.

Paper 26.2 build 129 passes `nativechecks pockets`, `nativechecks tomus`, `nativechecks guardiansplash`, and `nativechecks selftest`. Pocket checks now reject invalid placement before charging and change the player's view during the ten-second charge while preserving the selected location. Native cooldown and geyser damage expectations use configured values. Geyser payloads and launch apexes remain verified at pressures 1–5; custom three-hit-per-second beam cadence and mitigation checks still pass. Log: `test-server/charge-dawn-native-check.log`. The isolated server was stopped cleanly. No new graphical-client acceptance check was performed.

Only supplied settings informed defaults; attached player/world state and purge timestamps were not imported. Revision 7 migrates the former 500-block border and one-third-second pulse defaults; other custom values are retained.

## Seraph and Nephilim Hearts — 1.4.0 (2026-10-08)

The full Gradle build and native-checks JAR build pass: 356 MythicItems, 111 ConfigurableCrafts and 38 ItemLock tests, totaling 505 with no failures, errors or skips. Angel coverage includes charge boundaries and affordable spending, release at maximum, independent cooldowns, mode/damage interruptions, immediate maximum-health changes without healing, fractional power/regen persistence, dawn rollback/skipped days, exhausted revival, attributed conversion, both critical-axe cure paths, recovery and cleanup. Potion tests verify cross-world sharing, half duration/actual healing, recursion prevention including hidden-effect expiration, infinite effects, cancellation and preservation of stronger/unrelated effects.

On isolated Paper 26.2 build 129 with Java 25, the final JAR passes `nativechecks angels`: actual movement and normal dash damage, exact 2 HP true fire damage per tick through armor/Resistance/absorption/hurt cooldown, overlapping patch deduplication, cancelled damage/PvP protections, supported-ground sword animation entities and distance falloff, Slowness III/upward launch/outward shockwave, one-charge revival with infinite 40 HP absorption and native heart animation, totem suppression, half actual Instant Health sharing, real sneaking melee criticals, visual-only lightning, real fatal critical axe cure, client-only golden names and unchanged server scoreboard membership, and cleanup. Log: `test-server/seraph-final-native-check.log`.

`nativechecks selftest` passes all existing server acceptance checks. `nativechecks hearts` passes undead revival, particles/sounds, vanilla-totem suppression, recovery, exhaustion and respawn bonuses. These runs used the same 1.4.0 combat implementation; log: `test-server/seraph-native-check.log`. Only the isolated acceptance worlds were used, and the server was stopped cleanly afterward.

Pack generation verifies every supplied sprite pixel and model/texture reference. Seraph's unchanged five-frame source is transposed into an animated texture with two ticks per frame; Nephilim remains static. Release verification checks all three JARs, hashes, resource-pack SHA-1, bundled native adapter, angel classes/tests and editable source sprites. Install MythicItems 1.4.0 and the updated resource pack together. No graphical Minecraft client was available: in-game appearance, sword/flame composition and sound mix remain unverified by a graphical client.

## Heart behavior and presentation — 1.4.1 (2026-10-08)

The full Gradle build and native-checks build pass 515 tests: 366 MythicItems, 111 ConfigurableCrafts, and 38 ItemLock, with no failures, errors or skips. Added coverage checks unchanged offhand metadata across power regeneration/spending and idempotent item refresh, white ten-segment power-bar ordering/recreation, all catalog items and operator click mappings, ambient/beacon exclusions including Instant Health and clouds, child infection with primary affiliation, four deduplicated fire pulses per second and custom cadence, expiration/cleanup preserving later block changes, and Judgment default migration preserving custom values.

On isolated Paper 26.2 build 129 with Java 25, `nativechecks angels` passes with the final 1.4.1 JAR. It verifies regeneration sends no inventory-slot reset packets; real ground fire replaces grass, creates no BlockDisplays, cannot spread/burn/ignite targets, and has no additional vanilla contact damage; airborne trail cells remain air; exact two-HP true fire pulses bypass armor/Resistance/absorption/hurt cooldown only once across overlaps, respect cancellation/PvP, and wait five ticks between pulses. Cleanup removes fire without restoring removed plants.

Judgment checks verify the sixty-power cost and independent cooldown, 200/100/0 damage at center/half-radius/outside, a single combined outward/upward vector without a second shockwave launch, Nephilim immunity, one golden-sword ItemDisplay using the neutral pose and a transformed tip approximately 0.25 blocks below supporting ground, and cleanup. Native cloud checks prove Instant Health II heals four HP at lingering potency, Resistance I lasts forty ticks, reapplication waits twenty ticks, radius shrinks linearly through the final second, and the pool ends at six hundred ticks. Half-actual angel healing sharing and attributed, cancellable undead healing inversion remain protected by PvP checks. Native criticals, axe cure, revival and nametag checks also pass.

`nativechecks selftest` passes all existing server acceptance checks. `nativechecks hearts` also passes undead revival, particles/sounds, totem suppression, recovery, exhaustion and respawn bonuses. Log: `test-server/heart-revision-native-check.log`. Only isolated acceptance worlds were used; the server was stopped cleanly. The vanilla 26.2 client model assets were inspected to avoid the inherited fixed-pose rotation when orienting the sword; no in-game graphical acceptance run was performed. Sword/flame appearance, bar layout and offhand animation still need graphical-client confirmation, although item metadata and outgoing slot packets are verified.

The supplied corrected Withered PNG is copied byte-for-byte into `sprites/withered.png`. Every authoritative frame is sixteen by sixteen, including frames in horizontal animation strips. Pack generation validates pixels, models and textures; release verification validates the 1.4.1 JAR, native adapter, bossbar controller, archive contents and hashes. Replace the MythicItems JAR and resource pack together.


## 1.4.2 heart presentation and charge revisions

- Full Java 25 Gradle build and native-checks JAR succeeded: 371 MythicItems, 111 ConfigurableCrafts, and 38 ItemLock tests (520 total), zero failures, errors or skips.
- Catalog tests cover operator click mappings and non-operator child exclusion: Totem 14, Seraph 15, Blazing 16, Nephilim 6, Withered 7. Both children are LEGENDARY; every artifact remains unbreakable with that vanilla tooltip hidden. Existing lore wording is preserved; three pre-existing syntax errors were repaired.
- Eight non-Guardian modes preserve charge progress, item use and resources when damaged: Sculk, Dial, skull attack, undead summons, Rend blink/opening, Seraph dash/Judgment. Tomus Abyssi retains charging suspension, beam termination and geyser interruption.
- Native Paper 26.2 build 129 checks `angels`, `selftest`, and `hearts` passed. The added checks verify Nephilim immunity to crossed-player dash damage and overlapping true-fire pulses, native tooltip components, and uninterrupted Seraph item use. One early `hearts` invocation overlapped asynchronous selftest fixtures; rerunning after fixture cleanup passed.
- Sword orientation accounts for the client ItemDisplay renderer's additional 180-degree Y rotation. Native matrix checks include that rotation and verify a vertical blade about ten blocks tall, with its tip slightly below ground. The local 26.2 client renderer was inspected directly.
- Resource pack rebuilt with pixel verification; release/source archives and packaged models/assets verified. No graphical-client appearance or offhand-animation verification was performed during this revision.
- Native acceptance log: `test-server/heart-presentation-native-check.log`. The isolated server was stopped after validation.


## 1.4.3 mythic and recipe toggles

- Full Java 25 Gradle build and native-checks JAR succeeded: 387 MythicItems, 124 ConfigurableCrafts, and 38 ItemLock tests (549 total), zero failures, errors or skips. ConfigurableCrafts is now 0.2.2; install it alongside MythicItems 1.4.3.
- Mythic toggle tests cover all nine types, op/edit permissions, right-click toggling versus left-click settings, recovery and allowance reset, parent/child independence, disabled infection, recipe/settings preservation, conservative startup migration, settings reset, and cleanup/persistence failures. Failed enables stay disabled and cleanup can be retried.
- Recipe tests cover immediate owned-recipe callbacks, admin-only Disabled filtering, search/direct-view restrictions, live menu refresh, stale list clicks, stale editor saves, persisted ingredients/flags, cached crafting/crafter events, four cooking stations, smithing, stonecutting, custom brewing, vanilla override disabling/restoration, and failed saves. Paper effective-name behavior is supplied only at the MockBukkit fixture boundary; no tests are skipped.
- Native Paper 26.2 build 129 checks `toggles`, `angels`, `hearts`, and `selftest` passed with both updated plugin JARs. Toggle checks exercised the actual menu listeners, parent/child curse removal, max-health cleanup, durable allowance reset, hidden recipes, persisted flags, and cached crafter/cooking cancellation.
- Native checking identified and corrected an owned-recipe registration timing bug: registration now follows the owner callback, so CC re-enabling immediately restores crafting. The native visibility assertion also accounts for disabled entries' existing blinking barrier presentation. Final native log contains no failures.
- Resource pack rebuilt and pixel-verified; release/source archives, versions, hashes, models, sprites and toggle API classes verified. Native menus were exercised through server inventory events; no graphical-client appearance check was performed.
- Acceptance log: `test-server/mythic-toggles-native-check.log`. The isolated server was stopped cleanly after validation. Existing workspace/lore changes are preserved.

## Catalog, inherited toggles, and Sculk coverage — 1.4.4

Full Java 25 Gradle build passed: 390 MythicItems, 124 ConfigurableCrafts, and 38 ItemLock tests (552 total; zero failures, errors, or skips). Tests cover hidden disabled catalog entries and stale clicks, retained admin settings, rejected child toggles, parent-controlled recovery/reset/persistence and legacy alignment, seeded area-scaled Sculk distribution and sequencing, concurrent terrain changes, loaded chunks, boundary particles, and default/custom migration.

Native Paper 26.2 build 129 checks `toggles`, `angels`, `hearts`, and `selftest` passed. The radius-16 terrain check requires more than 20 Sculk blocks beyond radius 12 while retaining protected blocks, supported veins, native decorations, and loaded-chunk limits. ConfigurableCrafts 0.2.3 fixes Paper rejecting a null cancelled-crafter result; a real event regression test verifies cancellation without exceptions. Final native log: `test-server/coverage-native-check.log`. Earlier diagnostic logs retain the discovered crafter error and a premature selftest invocation before asynchronous heart fixtures had cleared.

Resource-pack sprite pixels, models, release hashes, bundled JAR versions, and editable source/release archives were verified. Graphical-client menu/particle appearance has not been verified; no running client was interrupted.

## Dense native Sculk coverage — 1.4.5

Full Java 25 Gradle build passed: 394 MythicItems, 124 ConfigurableCrafts, and 38 ItemLock tests (556 total; zero failures, errors, or skips). New regression checks cover nearest exposed ground on hills and in caves, plant/liquid/foliage exclusions, native-only output, seeded overlapping cell placement, bounded repairs, cancelled and concurrently edited columns, chunk unloading, and recovery queue cancellation.

`nativechecks sculkcoverage` tested seeds 42, 1337, and 24301 on flat and stepped grass terrain at radius 16, with flowers occupying approximately one fifth of the columns. Reachable-ground coverage was 476/482, 473/479, and 469/475 on flat ground; 476/482, 468/479, and 469/475 on stepped ground (97.7–98.8%). Every case passed separate 90% inner/outer thresholds, retained blocking flowers, and left no interior gap larger than three reachable blocks. Repeated activation terminated correctly without loading distant chunks. Flowers are excluded from those coverage denominators because vanilla features cannot spread through them; no synthetic Sculk or plant-clearing writes were introduced. The initial diagnostic fixture counted blocked flowers and exposed this native limitation (`test-server/dense-sculk-initial-coverage.log`).

Native `selftest`, `toggles`, `angels`, and `hearts` also passed on Paper 26.2 build 129. Final log: `test-server/dense-sculk-native-check.log`. Sprite pixels, models, resource pack, JAR versions, release hashes, and editable source archives were verified. Graphical-client appearance remains unverified; the supplied image is the before-change reference.

## Sculk decoration spacing and bank progress — 1.4.6

Full Java 25 Gradle build passed: 420 MythicItems, 124 ConfigurableCrafts, and 38 ItemLock tests (582 total; zero failures, errors, or skips). Regression tests verify independent sensor/shrieker spacing, calibrated sensors, exact minimum-distance boundaries, vertical separation, zero-spacing bypass, loaded-chunk limits, fractional-level bank progress, 29/100 progress, full capacity, and cap changes without mutating stored XP.

Native `sculkcoverage` checks passed seven radius-16 fixtures. Sparse defaults produced 7–10 sensors and 3–4 shriekers while preserving 98.7–98.8% reachable-ground coverage. For flat seed 42, unrestricted generation produced 79 sensors and 7 shriekers; spacing produced 9 and 3 respectively, with identical ground coverage (476/482). Native pair-distance checks enforce 8-block sensor and 12-block shrieker spacing. Every fixture also exercised repeated activation. Blocking flowers remain outside eligible coverage, as documented for 1.4.5.

Native `selftest`, `toggles`, `angels`, and `hearts` passed on Paper 26.2 build 129. Final log: `test-server/sculk-spacing-native-check.log`. Resource-pack pixels/models, release hashes/JAR versions, and editable source/release archives were verified. Graphical-client appearance remains unverified.

## Sculk plant-covered ground — 1.4.7

Full Java 25 Gradle build passed: 398 MythicItems, 124 ConfigurableCrafts, and 38 ItemLock tests (560 total; zero failures, errors, or skips). New regressions cover flower-covered ground, removal of both tall-plant halves, protected ground/plants/upper halves, and concurrent plant changes during protection events. Native feature output remains authoritative for Sculk blocks and decorations; plant removal uses the existing spread-protection events.

Native Paper 26.2 build 129 `sculkcoverage` passed seeds 42, 1337, and 24301 on flat and stepped radius-16 terrain. One fifth of fixture columns contained mixed dandelions, short grass, ferns, tall grass, and rose bushes. Those columns are now included in coverage expectations. Coverage was 587–591 of 596–599 eligible columns (98.5–98.7%); inner coverage was 308–309/317 and outer coverage was 100%. Converted plant-covered ground retained neither lower nor upper plant halves. Repeated activation, loaded-chunk limits, supported veins, bounded repairs, and decoration spacing checks passed. Seed 42 flat produced 10 sensors with spacing versus 97 unrestricted, at identical coverage.

Native `selftest`, `toggles`, `angels`, and `hearts` passed. Final log: `test-server/sculk-plants-native-check.log`. Resource-pack pixels/models, release hashes/JAR versions, and editable source/release archives were verified. The isolated server was stopped cleanly. Graphical-client appearance remains unverified.

## Heart combat patches — 1.4.8

Full Java 25 Gradle build passed: 405 MythicItems, 124 ConfigurableCrafts, and 38 ItemLock tests (567 total; zero failures, errors, or skips). New checks cover angel/undead/neutral faction pairings, legion targeting, revival knockback, ordinary combat remaining available, raw sneak input before pose updates, default/custom/zero release grace, cancelled sneak transitions, successful revival impacts, exactly-once feedback and Smite spending, retained angel death charges without power/cooldown refill, cylindrical Judgment bounds, configured skull counts, and conservative cone/default migration.

Native Paper 26.2 build 129 `combat` checks passed normal/magic/true damage against diamond armor with and without Protection IV, Resistance V, absorption, and cancelled hits. Normal damage mitigates and wears armor; magic bypasses armor/wear while respecting Protection; true damage bypasses those defenses without armor wear. All four heart revivals retained armor wear for normal fatal hits, hurt flashes, hurt timing, and knockback. Undead hurt-sound packets occur once; angels receive vanilla damage packets that drive client hurt/audio playback. The helper does not dispatch a second damaging event. High Judgment targets and raw input/release-grace bounds passed.

Native `selftest`, `angels`, `toggles`, `sculkcoverage`, and `hearts` passed with the final JARs. Existing native shields, spell protections, healing pools, curse cures, resource consumption, skull flight/counts, and cleanup checks remained successful. Final log: `test-server/heart-combat-native-check.log`. Diagnostic logs preserve corrected fake-client handshake, equipment-attribute tick, absorption-capacity, and client-versus-server audio assumptions; those were acceptance-fixture issues, not production damage changes.

Resource-pack sprite pixels/models, JAR versions, release hashes, and editable source/release archives were verified. The isolated server was stopped cleanly. Graphical-client appearance and audible playback remain unverified; native packet/equipment behavior was checked instead. Existing workspace changes and lore line counts are preserved.

## Bleaching Barrage — 1.4.9

Full Java 25 Gradle build passed: 412 MythicItems, 128 ConfigurableCrafts, and 38 ItemLock tests (578 total; no failures, errors, or skips). New tests verify settings defaults/ranges, compact Dial lore, swept bounds and initial overlaps, stacking loss, exact refreshed recovery without healing, minimum health, independent summon loss, saved-state adoption, purge epochs, cancelled damage, stronger blindness preservation, ability-hit classification, and daytime charging. Existing Dial mode-switch and activation fixtures now reflect the additional mode and full-charge requirement.

Native Paper 26.2 build 129 `barrage` passed with the release JARs: daytime full-charge activation and independent cooldown; six successful impacts four ticks apart despite hurt cooldown; normal armor mitigation/wear; hand switching; changing aim per shot; custody-loss cleanup; cancelled hits; shield blocking without debuffs; stacked and refreshed health recovery; swept wall collision; creative-target exclusion; unloaded-chunk avoidance; all four heart revivals committing impact effects; and display cleanup. Native BlockDisplays use pale moss at 0.75 scale. Flash particles supply the Color data required by this Paper version. Projectiles and pending shots use snapshot iteration so event-driven cleanup cannot invalidate an active iterator.

Native `combat`, `selftest`, `angels`, `toggles`, `sculkcoverage`, and `hearts` passed. Final log: `test-server/barrage-native-check.log`. Diagnostic logs retain the initial flash-data failure and corrected aiming-fixture assumption. The ConfigurableCrafts and ItemLock JARs used for final acceptance match the release build. Resource-pack pixels/models and release/source archives are verified. Graphical-client model movement, trails, audible playback, and tooltip appearance remain unverified.

## Ability damage, sounds, revival, and Dial — 2026-10-09

Java 25 `gradlew build nativeChecksJar` passed with 616 tests: 450 MythicItems, 128 ConfigurableCrafts, and 38 ItemLock; zero failures, errors, or skips. The final build after acceptance-fixture corrections also passed. Build logs: `build/ability-final-build.log` and `build/ability-completed-build.log`.

Regression tests cover Sonorous's 3D center/midpoint/radius/outside damage and retained sight checks; Judgment's independent horizontal/above/below multipliers, combined 6.25% limits, outside bounds, and zero below-ground depth; uncancelled zero-health-damage revival with base/equipment modifiers retained and absorption consumption cleared; accepted-impact bookkeeping, cancellation, exhausted hearts and cure markers; nine charging modes' observer stop/resume behavior; marked/charged/cancelled skull explosion sounds with terrain damage enabled/disabled; Dial revision 11 migration, customized-value preservation, persistence/reset, aim-angle limits, near/far tolerance, direct-ray priority, angular/distance ordering, occlusion, and player exclusions.

On isolated Paper 26.2 build 129 at `127.0.0.1:25576`, the final JAR passed `nativechecks abilitybalance`. Actual sword attacks and lethal Wind Burst III mace smashes against Blazing, Withered, Seraph, and Nephilim each completed one uncancelled native impact with zero final health damage. Checks verified restored health/absorption, armor and weapon wear, hurt cooldown, successful attacker feedback, mace Wind Burst and fall-distance reset, no immediate second revival, and cancellation preserving revival resources and fall distance. Native packets verified charging sounds stop for caster and observer on suspension/cancellation and resume promptly; skull twinkle occurs once only for successful plugin-owned charged explosions, including terrain-disabled explosions; Judgment thunder occurs once at landing. Real Sonorous and Judgment attacks verified 3D and combined height/distance falloff. Dial checks verified five-degree aim misses at five and twenty blocks, the configured speed bonus, turned-back orientation, and wall occlusion.

Native `combat`, `hearts`, `angels`, `revivalanimations`, and `barrage` also passed with this gameplay JAR, covering damage mitigation, revival exhaustion/recovery, ability/projectile impacts, native presentation, charge accounting, and terminal cure behavior. Logs are consolidated in `test-server/ability-balance-native-check.log`; individual diagnostic runs remain in `test-server/ability-*-native.log`.

Initial acceptance attempts encountered transient Windows locks replacing `state.yml`; the native fixture now spaces setup writes by 25 ms on Windows, without changing production persistence. Other fixture corrections cleared sight lines across the full blast radius and reset fake players' head yaw as well as body yaw. Existing native broadphase boundary exclusions are retained: real-entity fixtures use positions just inside upper/radius bounds, while exact multiplier boundaries are covered by unit tests. Some early commands overlapped the asynchronous heart fixture; sequential reruns passed. The isolated server was stopped cleanly; no production deployment occurred. Sound emission/stopping and hit feedback were verified through native packets, without graphical-client or audible-playback acceptance.
