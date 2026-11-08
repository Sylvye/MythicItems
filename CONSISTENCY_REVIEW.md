# Consistency review — MythicItems 1.4.17

Zephyr now shares one collision-clamped rise/hover per affected entity, with contributing cast ownership and restoration of prior gravity. Only players are horizontally immobilized; mobs retain horizontal movement. Internal player positioning preserves aim and emits no Bukkit teleport event. Gravity ownership is repaired on entity load and released during existing lifecycle cleanup. Accepted movement observations and loaded-block collision shapes detect each Bounce contact once, including sub-tick takeoff/landing. Per-leg peak heights scale burst radius/impulse; three-dimensional distance reduces edge strength. Neither measurement nor lift writes Minecraft fall distance. New tuning defaults fill missing keys and preserve saved values; lore follows settings. Resource-pack assets are unchanged.

All fall-distance writes have been removed from production mythic logic. Zephyr Bounce/stomp and Seraph Holy Flight retain their existing landing-damage cancellation and cleanup windows; Lacerate retains its movement/knockback lock. Mace smash eligibility and callbacks remain entirely vanilla. Native launch, geyser, Judgment and Rend paths were audited: none adds fall-distance suppression or new landing immunity. Ordinary Minecraft resets, including teleports, landing, water and successful mace hits, remain intact.

Lacerate movement cancellation now uses an anchored rollback without generating teleport cleanup. Wind-charge lockouts mirror their saved deadlines into vanilla item cooldowns, enforce player-launch cancellation before consumption, restore on login, and preserve prior/foreign cooldowns. Fresh/reset Zephyr defaults are 20 hits at eight normal damage every 0.1 seconds; explicit operator values are retained. The resource pack is unchanged from 1.4.14.

Zephyr Soul adds two ordinary primary input modes and cooldown identities through the shared registry. It uses the same custody, eligibility, tick timers, charge interruption/decay, lore, settings, recipe allowance and recovery paths. Bounce movement and Lacerate locks live in a dedicated controller; Lacerate uses accepted normal damage pulses and existing death attribution. Wind-charge lockouts use player persistent data and a recovery/disable generation. Previously configured gameplay values and existing item assets are unchanged. See the Zephyr Soul README section for Zephyr's defaults and controls.

Reviewed all plugin subsystems: input and charge lifecycle, custody and acquisition, resources and clocks, bossbars, item/lore presentation, combat and targeting, both heart families, summons and projectiles, temporary health loss, native adapters, terrain jobs, settings/migrations, menus, recovery and persistence. Behavior changes are listed below. Existing ability identities, balance mechanics and saved deadlines remain authoritative.

## Common player rules

- The first-acquired primary mythic has priority throughout the physical player inventory, including armor and offhand. Extra primaries grant neither active nor passive abilities. Inventory rearrangement does not change acquisition order. Dropping the first item promotes the next; reacquiring it places it last. Bound primary hearts consume this priority; Legendary children do not.
- Cursor custody retains acquisition priority but suspends abilities and hides resource/cooldown bars. Containers and dropped items grant no abilities. Bound hearts remain fixed offhand, and the one-heart restriction remains.
- Actives require the eligible item in a usable hand and `mythicitems.use`. Usable vanilla main-hand items take priority over offhand charging. That arbitration affects active input only: a physically held Hexed Totem can still revive with food or a shield in the main hand. Existing curse passives retain their permission-independent behavior.
- Right-clicking air, allowed blocks, or entities selects the same ability. Cancelled/denied interactions are respected. Repeated entity interaction events continue one charge instead of activating twice. Legendary children retain ordinary interactions.
- Release, loss of held input, and teleport suspend incomplete charges; they fade linearly over the configured decay interval (default two seconds). Resume the same item/action to continue. Selecting another action starts fresh. Hand swaps/transfers suspend charging rather than counting as release-to-cast; a deliberate use in the new hand resumes the same action. Geyser pressure is discarded on interruption, and an interrupted firing beam ends, preserving Tomus's established mechanics. Damage interrupts only Tomus; cancelled and zero-damage hits do not.
- Confirmed custody loss, invalidated identity, death, logout, recovery, permission loss, disabled actives and shutdown clear incomplete charges without spending resources. Unrelated inventory clicks, drags, drops and compatible hotbar changes do not interrupt an unchanged charge.
- Resources/cooldowns are committed once on successful activation. Invalid/blocked Rend movement, invalid portal placement, insufficient resources and incomplete fixed-charge casts retain their existing no-cost behavior.

## Item and ability matrix

Values below are fresh-install/reset defaults. Stored operator values are preserved. Every row uses the common rules above unless its ability mechanics explicitly say otherwise.

| Item / ability | Input and activation | Resource / readiness | Effects, targeting and persistence |
|---|---|---|---|
| Tomus / Guardian's Beam | Sneak + hold 3s; auto-fire for up to 5s | Independent 15s cooldown from firing | Beam/mining and splash retain protections; only accepted damage interrupts. Charging fades; firing stops on interruption. |
| Tomus / Geyser | Hold ordinary use; release with 1–5 pressure | Independent 30s cooldown on valid eruption | Invalid terrain/early release costs nothing; pressure interruption discards it. Launch, damage and landing rules retained. |
| Sculk / Sonorous Detonation | Hold up to 6s; release selected spend | XP bank; minimum 10 levels; 60s cooldown | Selection uses the original bank and clamps to available XP. Maximum radius 24. Wild mobs/player/team/pet/line-of-sight rules and permanent native terrain remain. |
| Dial / Bleaching Barrage | Ordinary hold 2s; auto-fire | Independent 30s cooldown | Five configured projectiles follow launch-time aim; changing hands retains a committed sequence. Loss of custody, death, departure/world change stops it. Separate 30s health-loss recovery. |
| Dial / Bleak Reckoning | Sneak + hold 2s at night; auto-cast | Once per world night | Sixteen creakings; 2 HP lost per successful hit, recovered 60s after last hit. Summons expire at dawn; native garden conversion is permanent. |
| Rend / Blink | Ordinary hold 0.5s; auto-cast | Three sequential item-bound charges; 30s per charge | Safe landing/protected damage rules retained; failed/cancelled negligible movement costs nothing. Recharge includes offline server ticks. |
| Rend / Tear Rift, Mend Rift | Sneak + hold at valid floor/portal; auto-cast after 10s/1s | Opening/replacement has shared 10s cooldown; closing has no new cost | World and portals survive holder changes/recovery/restarts. Occupancy and safe transit behavior retained. Dropping Rend now clears incomplete charge like other items. |
| Totem / Evoker's Wrath | Hold 3s; auto-cast | Independent 60s cooldown; no revival-charge cost | Twelve fangs/second for 10s. Existing damage, slowness and protection rules retained; committed casting continues while the eligible item is carried, with world/death/departure cleanup. |
| Totem / Vexing Revival | Eligible fatal hit while physically in either hand | One of three charges; one restored per primary-overworld dawn | Existing rapid healing/rage and animation retained. Putting it in storage prevents revival. Revival is passive even with actives disabled. |
| Blazing / Spectral Salvo | Hold 2s; auto-fire | Independent 15s cooldown | Thirty blue skulls; configured direct damage 50. Normal damage, faction/vanilla protections, terrain toggle and purged-projectile tombstones retained. |
| Blazing / Haunting Legion | Sneak + hold 1.5s; auto-cast | Independent 300s cooldown | Eight undead, 120s lifetime; armor snapshots and native weapons retained. Summons pause AI without an online/same-world owner and cannot deal protected or unauthorized damage. |
| Seraph / Holy Flight | Hold 0.5–3s; release | 10 power per charged second; 3–18s cooldown | Existing travel/true-fire and first-landing protection retained. Short casts now begin with a full cooldown bar. |
| Seraph / Judgment | Sneak + hold 3s; auto-cast on valid ground | 60 power; independent 30s cooldown | Existing damage falloff, pull, launch, healing pool and protections retained. |
| Seraph / Divine Smite | Sneaking critical melee hit | Five power on accepted hit | Existing normal-damage bonus, sneak-release grace and native feedback retained. |
| Seraph / Nephilim curse | Bound offhand; eligible parent or Legendary child | One revival refreshed at primary-overworld dawn; Seraph alone has regenerating holy power | Faction, effect sharing, cure and earned absorption persistence retained. A dormant primary cannot show a revival countdown or grant abilities. |
| Blazing / Withered curse | Bound offhand; eligible parent or Legendary child | Revival spends maximum health; recover 2 HP per 120 online/alive seconds | Infection/cure, native revival, undead effects and distinct passive targeting retained. Offline recovery remains paused. |

## Presentation and duplication fixes

- One ability registry supplies names, input-mode selection, cooldown identities and settings. Lore, charge bars, cooldown bars and readiness messages use those names.
- One ordered bossbar manager owns stable IDs. Order is Holy Power, other resources, charging/fading, then cooldown/world/recovery timers. Text/progress changes update existing bars; only visible-set/order changes reorder our bars. Other plugins' bars are untouched.
- Existing resource and cooldown bars follow eligible physical inventory ownership. The Totem's ability cooldown no longer vanishes when put away. Sculk's bank remains visible alongside its spend/charge bar. Dormant primaries show no resource/cooldown bars; eligible Legendary heart timers can coexist.
- Countdown labels consistently round up to seconds. Charge progress fills; countdown progress drains. Existing resource bars retain their count/bank semantics, and ready cooldowns disappear.
- Optional `cooldown-durations` metadata preserves actual cast duration, including variable Holy Flight cooldowns, through restart and setting changes. Existing deadline keys and tick-clock migration remain unchanged. Older records fall back to the configured duration without resetting their deadline. Portal creation has equivalent optional duration metadata in `pockets.yml`.
- Extra primaries use the action bar to display `Dormant: {extra} · {first} has priority` for four server-game seconds on acquisition and continuously while held. Reconciliation covers pickups, crafting, grants, hand changes and promotion, without restarting the notification every tick. The action bar refreshes once per second and clears when the warning ends. Legendary children are excluded.
- Dial summons and barrage now share temporary-capacity-loss code while retaining independent modifier/deadline keys, recovery intervals and legacy migration. Both clear loaded effects on Dial recovery/disable; generation markers retire unloaded effects on later load. Recovery restores capacity without healing or changing unrelated modifiers.

## Default import and compatibility

The attached settings are retained as a test fixture. Every supplied gameplay key is checked against fresh defaults and resets; noisy floating-point values are normalized to their intended decimal values. Supplied `enabled` values and `revision` are not imported. All primary mythics start enabled, and child toggles follow their parent.

Changed defaults: Guardian cooldown 5→15s, pulse damage 10→5 and geyser base 30→35; Sculk charge 5→6s, cooldown 5→60s and maximum radius 16→24; Totem fangs/second 4→12; Blazing direct damage 25→50, skull charge 1→2s and legion charge 2→1.5s; Dial creakings 8→16, summon health loss 1→2 HP and barrage shots 6→5. Other supplied gameplay values already matched.

Existing explicit settings, including previous defaults and disabled states, are not migrated to these new values. Historical upgrade migrations still run for old saves; fresh installs skip them so they cannot overwrite the new Blazing defaults. Artifact identities, acquisition order, XP, charges, cooldown deadlines, curse affiliations and craft allowances remain intact. Resource-pack assets and bundled dependency versions are unchanged.

## Review boundaries

Different targeting sets, armor/magic/true-damage paths, release versus automatic casting, day/night versus tick-based resources, curse permission exceptions, persistent summons and portals, and completed terrain changes are intentional item mechanics. They were reviewed and retained. The native adapter continues to own version-specific damage, item-use classification, world-loading acknowledgments and visual packets; no balance or native damage-pipeline rewrite was introduced.

Automated and isolated Paper results, including limitations, are recorded in VERIFICATION.md. No graphical-client appearance/listening verification is claimed.
