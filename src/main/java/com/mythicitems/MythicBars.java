package com.mythicitems;

import java.util.*;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.entity.Player;

/** Owns only our bars; stable IDs and priorities keep updates from changing their order. */
final class MythicBars {
  private record Entry(String id, int priority, BossBar bar) {}

  private final Map<UUID, List<Entry>> visible = new HashMap<>();

  void show(Player player, String id, int priority, BossBar bar) {
    var bars = visible.computeIfAbsent(player.getUniqueId(), ignored -> new ArrayList<>());
    var entry = new Entry(id, priority, bar);
    if (bars.contains(entry)) return;
    var before = new ArrayList<>(bars);
    bars.removeIf(old -> old.id.equals(id) || old.bar == bar);
    bars.add(entry);
    bars.sort(Comparator.comparingInt(Entry::priority).thenComparing(Entry::id));
    // An append needs no reorder; changing progress or text never reaches this branch.
    if (bars.size() == before.size() + 1 && bars.subList(0, before.size()).equals(before)) {
      player.showBossBar(bar);
    } else {
      before.forEach(old -> player.hideBossBar(old.bar));
      bars.forEach(next -> player.showBossBar(next.bar));
    }
  }

  void show(Player player, BossBar bar) {
    show(player, "legacy:" + System.identityHashCode(bar), 300, bar);
  }

  void power(Player player, BossBar bar) {
    show(player, "resource:holy-power", 0, bar);
  }

  void hide(Player player, BossBar bar) {
    var bars = visible.get(player.getUniqueId());
    if (bars != null) {
      bars.removeIf(entry -> entry.bar == bar);
      if (bars.isEmpty()) visible.remove(player.getUniqueId());
    }
    player.hideBossBar(bar);
  }
}
