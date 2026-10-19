package com.mythicitems;

import java.util.*;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.entity.Player;

/** Observes committed custody, covering pickups, crafting, grants and foreign inventory edits. */
final class DormantWarnings {
  private record Alert(UUID artifact, long until) {}

  private final MythicItemsPlugin plugin;
  private final Map<UUID, Set<UUID>> known = new HashMap<>();
  private final Map<UUID, Alert> alerts = new HashMap<>();
  private final Map<UUID, BossBar> bars = new HashMap<>();

  DormantWarnings(MythicItemsPlugin plugin) {
    this.plugin = plugin;
  }

  void tick(Player player) {
    var id = player.getUniqueId();
    var all = plugin.protection.carriedAll(player);
    var first = plugin.protection.first(player);
    var previous = known.getOrDefault(id, Set.of());
    Set<UUID> current = new HashSet<>();
    for (var a : all) {
      current.add(a.id);
      if (!previous.contains(a.id)
          && a != first
          && !a.type.child()
          && player.getUniqueId().equals(a.holder))
        alerts.put(id, new Alert(a.id, plugin.store.gameTick + 80));
    }
    known.put(id, current);
    StateStore.Artifact extra = null;
    for (var stack :
        List.of(
            player.getInventory().getItemInMainHand(), player.getInventory().getItemInOffHand())) {
      var a = plugin.items.state(stack);
      if (a != null && a != first && !a.type.child() && current.contains(a.id)) {
        extra = a;
        break;
      }
    }
    var alert = alerts.get(id);
    if (alert != null
        && (alert.until <= plugin.store.gameTick
            || !current.contains(alert.artifact)
            || first != null && first.id.equals(alert.artifact))) {
      alerts.remove(id);
      alert = null;
    }
    if (extra == null && alert != null) extra = plugin.store.artifacts.get(alert.artifact);
    if (player.isDead() || first == null || extra == null) {
      hide(player);
      return;
    }
    var bar =
        bars.computeIfAbsent(
            id,
            ignored ->
                BossBar.bossBar(
                    net.kyori.adventure.text.Component.empty(),
                    1,
                    BossBar.Color.YELLOW,
                    BossBar.Overlay.PROGRESS));
    bar.name(
        Items.text(
            "Dormant: " + extra.type.title + " · " + first.type.title + " has priority",
            extra.type.color));
    plugin.bossBars.show(player, "warning:dormant", 100, bar);
  }

  private void hide(Player player) {
    var bar = bars.remove(player.getUniqueId());
    if (bar != null) plugin.bossBars.hide(player, bar);
  }

  void clear(Player player) {
    hide(player);
    known.remove(player.getUniqueId());
    alerts.remove(player.getUniqueId());
  }
}
