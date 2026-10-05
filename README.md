# MythicItems 1.2.2

Paper 26.2 build 129 · Java 25. Includes ConfigurableCrafts 0.2.0, ItemLock 0.2.0, and a format-88.0 resource pack. Native support is bundled; no additional plugin is required.

## Upgrade

1. Stop the server. Replace the three old plugin JARs with the supplied versions. Keep all plugin data folders; do not leave duplicate JAR versions installed.
2. Merge `resource-pack/assets/mythicitems/` into your server pack, replacing that namespace. Keep existing pack metadata and other namespaces. Publish the merged ZIP through your existing host and update its SHA-1. The supplied SHA-1 applies to the standalone ZIP only.
3. Restart on Paper 26.2 build 129 with Java 25. Existing mandatory-pack settings can remain configured.
4. Use `/mythics settings` to rebalance and open recipe editors. Menus remain open during clicks, update immediately, and save through one background writer. Shutdown flushes pending edits.

Migration preserves identities, XP, charges, cooldowns, recipe edits, and exhausted allowances. Existing children are linked to the existing parent. Daily recharge starts without an extra migration charge. The old Totem bonus setting converts health points to hearts. Customized skull damage is preserved; the previous default becomes 25. The next settings revision migrates Guardian knockback 1 to 0.15 and Dial radius 16 to 48, preserving other custom values, and enables skull terrain damage once. Subsequent edits, including disabling terrain damage, survive restart.

From 1.1.0, resource-pack assets and ItemLock are unchanged. The bundle includes the current ConfigurableCrafts build with existing project edits preserved and tested alongside MythicItems. Keep all plugin data folders during the upgrade.

## Commands

- `/mythics`: catalog and descriptions.
- `/mythics settings`: click/right-click adjustments, larger shift-click steps, exact chat entry, toggles, resets, and recipe editing. Chat prompts expire after 60 seconds; `cancel` aborts.
- `/mythics status`: carried mythic and identity.
- `/mythics give <player> <guardian|sculk|dial|spyglass|totem|blazing>`: give an online, living player a primary artifact. Requires console or `mythicitems.admin`; player/item arguments support completion. Respects one-mythic custody, enabled items, global uniqueness, inventory capacity, and the permanent craft allowance. The registered identity, custody, and both plugins’ allowances are saved before delivery. Blazing Hearts bind offhand and move an existing offhand item into available storage, including space in compatible stacks. Withered Hearts cannot be granted. Use recovery to remove an artifact and restore its allowance; a failed delivery after an allowance commits also requires recovery before retrying.
- `/mythics recover <guardian|sculk|dial|spyglass|totem|blazing|withered>`: remove the selected type from circulation and make its primary recipe craftable again. Removes online inventory/ender-chest copies, loaded item entities, container contents, and saved offline inventories/ender chests, including bundles, shulker boxes, and player-data backups. Invalidates every old identity and clears bindings/abilities. `blazing` also clears all child curses; `withered` clears children only and has no recipe. The item argument supports prefix completion.

Recovery now removes items instead of delivering them. The old `/mythics purge` and recovery player argument are removed. Copies in unloaded chunks are invalid immediately and physically removed when loaded; they cannot replace or coexist with a newly crafted identity. Permanent terrain changes remain. Recovery reports offline file failures in chat and the server log.

`mythicitems.use` is granted by default. Settings, giving, and recovery require `mythicitems.admin` (operators by default). Recipe editing additionally requires `configurablecrafts.admin`.

## Controls and revised behavior

| Item | Controls and changes |
|---|---|
| Tomus Abyssi | Hold sneak + use for three seconds; sustain the native guardian beam for up to five seconds. Release, damage, switching, teleporting, or stopping sneak pauses and fades charging progress; interruptions during the beam stop it. Default knockback is 0.15, with proportional lift; zero disables beam knockback. Hits eligible wild passive mobs as well as players/hostiles. Mining excludes containers, technical/unbreakable blocks, liquids, portals, and protected blocks. |
| Heart of the Sculk | Hold use to select XP over five seconds; sparse sculk souls preview the radius of the current selected spend. Release sends an outward sonic-boom wave through that radius and hits wild passive and hostile mobs as well as eligible players. Owner, pets, teammates, player-mode, PvP, and line-of-sight protections remain. An insufficient selected spend suspends and fades the charge. Darkness is prevented while held. |
| Pale Dial | Hold sneak + use for two seconds at night. Eight invulnerable creakings spawn apart. Their successful hits reduce the target's maximum health by one HP (half a heart), stacking down to at least one HP. All lost capacity returns 60 seconds after the last summoned-Creaking hit. This replaces poison; damage from other sources does not reset recovery. The holder cannot freeze summons; other players can. Once per world night; summons end at dawn, including skipped nights. Pale charge particles and an activation burst with Creaking/beacon sounds announce the ability. Native moss patches and pale trees cover a configurable area (default radius 48 blocks; maximum 128). |
| Rose Gold Spyglass | Native zoom for three seconds strips positive effects; sneak + zoom crystallizes for five seconds. Held spyglass allows eating amethyst shards in the other hand. |
| Hexed Totem | Held charged item prevents eligible death, restores health rapidly, and grants Health Boost V, Strength II, and Speed II for one minute. Regain one charge per primary-overworld dawn, including elapsed server days while offline; cap three. World hopping grants nothing. |
| Blazing Wither Heart | Hold use until fully charged (default one second) to automatically fire fifteen simultaneous blue skulls in a cone. Early release fires nothing; charge suspends, decays, and can resume. Blue flight speed defaults to 1.4 blocks/tick and is configurable from 0.1–5; native acceleration compensates for blue-skull drag. Skull terrain damage is enabled by default and remains configurable. Default direct damage 25, cooldown 30 seconds. Hold sneak + use for two seconds to summon armored undead with guaranteed helmets. Normal main-hand use takes priority; the offhand ability starts when vanilla yields to that hand. |
| Withered Heart | Bound offhand curse; ordinary main-hand right-click remains usable. Uses the supplied replacement sprite unchanged. |

Incomplete Guardian, Sculk, Dial, skull, and undead charges suspend on early release, missing use input, switching, teleporting, or stopping required sneak. Guardian damage also suspends charging; an active beam ends on interruption. Progress decays linearly to zero over two seconds (configurable per item), and repeated interruptions do not reset decay. Holding use on the same artifact in the same activation mode resumes what remains. Eligible Sculk and skull releases still fire; Dial and undead summons require a full charge. Charges cannot activate while unheld. Death, logout, disabled abilities, recovery removal, lost custody, and shutdown clear progress. Resources and cooldowns are spent once on activation.

Nearby players receive themed charging and activation cues: aqua Guardian dust, Sculk sensor clicks, soft Dial beacon pulses, skull smoke/flame and Wither pulses, and undead soul/smoke and zombie pulses. New charge particles pulse eight at a time every five ticks; charging sounds occur at most once per second and stop while suspended. Successful activations produce a single burst; the Totem adds gold particles to its existing resurrection/rage feedback. Spyglass behavior is unchanged.

Separate themed bars show charge/bank progress and important cooldowns, including next night and next dawn. Dropped mythics glow in the closest supported team color without changing player scoreboard teams. Crafting announces “{player} has forged the {item}!” with themed hover text and plays the challenge-complete toast for everyone online.

Dial's health loss per hit and recovery delay are editable in its settings menu. The recovery deadline persists across logout, chunk unloading, and server restart; expired effects clear on load. Death clears the effect. Restoring maximum health does not heal damage already taken. The old poison settings are removed during upgrade.

## Safety, curses, and terrain

One mythic per player; each primary type has one permanent global craft allowance. Ordinary mythics allow player pickup, manual drops, and death drops. Hearts bind to offhand and survive death/clearing. ItemLock protects every appearance state and recovers destruction at world origin, validating identity just before replacement. Invalid copies are discarded without recovery. Custody is committed after confirmed transfers.

Parent-attributed kills infect uncursed players. Each currently infected player, including offline players, adds one maximum-health heart to the parent, capped at ten. Cures and child purges remove the bonus immediately. Undead players use zombie hurt/death/ambient feedback; infection and cure have their own sounds and messages.

A lethal melee Smite hit while the victim has Weakness cures either heart: the child disappears, or the parent drops unbound. Cure takes precedence over infection. The original craft allowance stays exhausted unless deliberately reset with `/mythics recover <item>`.

The sculk mini-biome is generated entirely by overlapping native `minecraft:sculk_patch_deep_dark` features; no sculk blocks or decorations are manually seeded. Changed locations receive the Deep Dark biome. Pale-garden conversion spreads outward in shuffled four-block bands. Randomly scattered native `minecraft:pale_moss_patch` features create the ground cover, followed by `minecraft:pale_garden_vegetation` trees in each band. `dial.tree-density` controls tree attempts per 256 loaded affected blocks: default 16, range 0–64; zero disables new trees. Obstructed or unsuitable attempts may fail. Pale moss and its decorations are never manually placed. Existing trees are recolored with log axes and leaf properties preserved; natural surface columns receive the Pale Garden biome from 32 blocks below to 32 blocks above the surface, rounded to biome cells and clipped to world height. Both conversions use seeded irregular boundaries. Each garden feature commits before the next is generated, using a shared 2 ms tick budget and loaded chunks only. After each band’s trees commit, seeded single-eyeblossom attempts occur on roughly one in 64 columns, replacing only air, short grass, or pale moss carpet on valid support. Blocked placements are skipped; flowers start open at night and closed by day, then follow vanilla updates. Staged reads include newly generated trunks; moss cannot overwrite logs, concurrent block changes are preserved, and trees crossing the boundary or unloaded chunks are rejected. Native tree staging treats replaceable grasses, flowers, ferns, vines, and similar vegetation as air so trunks reach the ground. Feature commits replace those plants and remove unsupported upper halves, preserving protected plant halves and concurrent changes. Fluids, glass, containers, and other built blocks remain protected. Generated shriekers can summon Wardens by default; `sculk.wardens` toggles newly generated shriekers without changing existing ones. Vanilla warning escalation, cooldowns, gamerules, difficulty, and spawning conditions still apply. Terrain changes are permanent. Summons provide no farmable equipment, drops, or XP.

Sculk veins are placed after the supporting terrain. Every face is checked against real Minecraft support shapes; unsupported faces are stripped, and veins with no support are omitted. Blast-area cleanup also repairs older floating veins in loaded terrain. Sculk's settings expose charge-particle density/interval and sonic-wave ray count. Resource-pack assets are unchanged.

## Editable sources and build

The workspace/source archive supplies this project beside `ConfigurableCrafts` and `ItemLock`. Run `bash gradlew build` on macOS/Linux or `gradlew.bat build` on Windows with Java 25 to build and test all three. Native support uses [Paper's development tooling](https://docs.papermc.io/paper/dev/userdev/) and the pinned 26.2 build-129 development bundle.

`sprites/` is authoritative. `tools/build_pack.py` uses Pillow to rebuild editable `resource-pack/`, the ZIP, and SHA-1, verifying frame pixels and model references. Temporary files and Downloads are no longer pack inputs.

See `VERIFICATION.md` for automated/native checks and the separate graphical-client limitations. Existing server worlds were not changed during testing.
