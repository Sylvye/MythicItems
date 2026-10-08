package com.mythicitems;

import java.util.*;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.entity.Player;

/** Keeps the resource bar before our other bars without touching other plugins' bars. */
final class MythicBars {
  private final Map<UUID, List<BossBar>> visible = new HashMap<>();

  void show(Player player, BossBar bar) {
    var bars = visible.computeIfAbsent(player.getUniqueId(), id -> new ArrayList<>());
    if (bars.contains(bar)) return;
    bars.add(bar);
    player.showBossBar(bar);
  }

  void power(Player player, BossBar bar) {
    var bars = visible.computeIfAbsent(player.getUniqueId(), id -> new ArrayList<>());
    if (!bars.isEmpty() && bars.getFirst() == bar) return;
    // Only reorder on creation. Progress/name changes never hide or recreate bars.
    bars.forEach(player::hideBossBar);
    bars.remove(bar);
    bars.addFirst(bar);
    bars.forEach(player::showBossBar);
  }

  void hide(Player player, BossBar bar) {
    var bars = visible.get(player.getUniqueId());
    if (bars != null) {
      bars.remove(bar);
      if (bars.isEmpty()) visible.remove(player.getUniqueId());
    }
    player.hideBossBar(bar);
  }
}
