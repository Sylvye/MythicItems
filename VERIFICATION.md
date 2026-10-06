# Verification record — MythicItems 1.3.3

Checked on 2026-10-06 with Java 25 and Paper 26.2 build 129. Native checks ran on the isolated loopback acceptance server; production worlds were not used.

## Automated tests

`gradlew.bat build nativeChecksJar` builds all three projects and runs their regression suites.

| Project | Tests | Failures | Skipped |
|---|---:|---:|---:|
| MythicItems | 209 | 0 | 0 |
| ConfigurableCrafts | 109 | 0 | 0 |
| ItemLock | 17 | 0 | 0 |
| Total | 335 | 0 | 0 |

Rend coverage includes bossbar fading, release/resume, sneak changes, damage, dropped custody, recovery, death, logout, invalid identities, disabled abilities and shutdown. Config tests validate every Rend setting, exact persisted values and resets. Artifact state tests exercise sequential 20-second recharge, holder changes, reload, offline elapsed time and no banking at full capacity.

Pocket tests cover invalid placement, protection against obstruction, entity-sized arrivals, occupied closure, portal replacement, invalid replacement preservation, online/offline occupancy, inventory storage, recovery/regrant, stale closure targets, restart persistence, newest legacy portal selection, retired portals, archived blocks, consolidated offline occupancy and preservation of stronger unrelated effects. MockBukkit's missing block passability implementation is supplied by the arrival fixture; native checks verify the actual Paper behavior.

## Native Paper acceptance

`nativechecks renddash` checks a straight line of both end-rod and totem particles; one hit per intersected entity; the fangs attack sound; and exact 2 HP damage through full enchanted netherite armour, Resistance V, absorption and an active hurt cooldown. Absorption remains intact. Crossed players receive 60 ticks of Blindness I; missed players and contacted non-player mobs take no damage. Cancelled teleports cause no particles, damage or blindness. Cancelled damage and disabled PvP prevent harmful effects.

`nativechecks pockets` verifies rotating end-rod/totem charging particles around the player and Blink bossbar naming; replacement at a new target retires the old entrance, retains the shared world, and rejects stale closure attempts. It also verifies the shared two-second creation charge, full-floor validation, one portal pair, origin arrival, live entity transit, cooldown and paired return. It checks 0.6 upward and 0.35 horizontal velocity; Resistance II; and exactly four HP healed over 100 native potion-effect ticks by Regeneration II, including renewal near expiry. Owned exit effects remain until the five-second deadline and then end.

The blink checks prove blocked paths and cancelled teleports consume nothing; successful six-block blinks apply a 1.6 boost and spend one charge; capacity is three; an empty pool cannot teleport; and twenty seconds restores one charge. Recovery and replacement grants preserve the world and portal pair.

World checks verify fixed noon, clear weather, disabled natural spawning/daylight/weather cycles, the centered 1,000-block border, bedrock at minimum height and repair of an existing loaded chunk. Natural, patrol and raid spawns are rejected. Spawn eggs, breeding, spawners and custom/mythic summons are accepted.

`nativechecks pocketsreload`, after a clean stop/restart, verifies the saved pair, a diamond-block construction and a named stored pig. Newly generated chunks retain white concrete over bedrock. A player returning from an archived dimension moves into the canonical world with inventory intact.

`nativechecks selftest` also passes all existing server acceptance checks for grants/recovery, inventory transfers, offline removal, Guardian beams, Sculk, Blazing/Withered Hearts, Dial summons and Totem revival. The Dial fixture advances beyond its recorded used night before testing a second activation.

World blocks and entities remain ordinary Minecraft saves. `pockets.yml` stores one canonical world, at most one active pair, archived world references and online/offline player occupancy. Legacy worlds retain their blocks/entities without an automatic merge. Opening/closing and shutdown flush state immediately; transit and occupancy writes are coalesced.

## Resource pack and release

`tools/build_pack.py` verifies the supplied Rend sprite pixels remain unchanged and validates all custom model/texture references. `tools/package_release.py` builds the release and editable-source archives. `tools/verify_release.py` verifies JAR contents, release hashes, pack SHA-1, sprites and source archive contents.

## Limits

No graphical Minecraft client was used. Bossbars, sounds, particles and item models have server/pixel checks; their visual appearance and sound mix have not had a new graphical-client acceptance run.
