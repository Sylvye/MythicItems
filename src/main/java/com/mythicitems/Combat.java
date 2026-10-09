package com.mythicitems;

import java.util.*;
import org.bukkit.entity.*;
import org.bukkit.event.entity.EntityDamageEvent;

/** Shared faction eligibility and accepted impacts, including intercepted heart revivals. */
final class Combat {
  private final MythicItemsPlugin plugin;
  private final Set<EntityDamageEvent> revived = Collections.newSetFromMap(new WeakHashMap<>());

  private record Ability(Player owner, LivingEntity target) {}

  private final Deque<Ability> abilities = new ArrayDeque<>();

  boolean abilityHit(org.bukkit.event.entity.EntityDamageByEntityEvent event) {
    return abilities.stream()
        .anyMatch(a -> a.owner.equals(event.getDamager()) && a.target.equals(event.getEntity()));
  }

  void normalPulse(Player owner, LivingEntity target, double amount) {
    abilities.push(new Ability(owner, target));
    try {
      plugin.nativeBridge.guardianDamage(owner, target, amount);
    } finally {
      abilities.pop();
    }
  }

  Combat(MythicItemsPlugin plugin) {
    this.plugin = plugin;
  }

  private MythicType faction(LivingEntity entity) {
    UUID owner = Summons.owner(entity);
    Player player =
        owner == null ? entity instanceof Player p ? p : null : plugin.getServer().getPlayer(owner);
    var heart = player == null ? null : plugin.protection.bound(player);
    return heart != null && plugin.settings.on(heart.type, "enabled") ? heart.type : null;
  }

  boolean allies(LivingEntity owner, LivingEntity target) {
    var a = faction(owner);
    if (a == null) return false;
    var b = faction(target);
    return b != null && a.angel() == b.angel();
  }

  boolean accepted(EntityDamageEvent event) {
    return event != null
        && event.getFinalDamage() > 0
        && (!event.isCancelled() || revived.contains(event));
  }

  void revive(EntityDamageEvent event) {
    if (!revived.add(event)) return;
    event.getEntity().setLastDamageCause(event);
    plugin.nativeBridge.revivalHit(event);
  }
}
