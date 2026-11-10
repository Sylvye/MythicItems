package com.mythicitems;

import java.util.*;
import org.bukkit.entity.*;
import org.bukkit.event.entity.EntityDamageEvent;

/** Shared faction eligibility and accepted impacts, including intercepted heart revivals. */
final class Combat {
  private final MythicItemsPlugin plugin;
  private final Map<EntityDamageEvent, Double> revived = new WeakHashMap<>();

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
    return heart != null
            && plugin.protection.eligible(player, heart)
            && plugin.settings.on(heart.type, "enabled")
        ? heart.type
        : null;
  }

  boolean allies(LivingEntity owner, LivingEntity target) {
    var a = faction(owner);
    if (a == null) return false;
    var b = faction(target);
    return b != null && a.angel() == b.angel();
  }

  boolean accepted(EntityDamageEvent event) {
    return event != null
        && !event.isCancelled()
        && (event.getFinalDamage() > 0 || revived.getOrDefault(event, 0d) > 0);
  }

  /** Secondary effects follow landed hits even when mitigation absorbs all health damage. */
  @SuppressWarnings("deprecation")
  boolean landed(EntityDamageEvent event) {
    if (event == null || event.isCancelled()) return false;
    double impact = event.getDamage()
        + event.getDamage(EntityDamageEvent.DamageModifier.INVULNERABILITY_REDUCTION)
        + event.getDamage(EntityDamageEvent.DamageModifier.BLOCKING);
    return impact > 0 || accepted(event);
  }

  boolean revived(EntityDamageEvent event) {
    return revived.containsKey(event);
  }

  @SuppressWarnings("deprecation")
  void revive(EntityDamageEvent event) {
    if (event.isCancelled() || revived(event) || event.getFinalDamage() <= 0) return;
    revived.put(event, event.getFinalDamage());
    // Leave the native hit successful: its base amount drives hurt cooldown, armor wear,
    // knockback and the attacker's weapon/enchantment callbacks. Only health loss is intercepted.
    var absorption = EntityDamageEvent.DamageModifier.ABSORPTION;
    var magic = EntityDamageEvent.DamageModifier.MAGIC;
    if (event.isApplicable(absorption)) event.setDamage(absorption, 0);
    if (event.isApplicable(magic))
      event.setDamage(magic, event.getDamage(magic) - event.getFinalDamage());
    else
      // Synthetic API events can omit all native modifiers; they have no equipment consequences.
      event.setDamage(0);
    event.getEntity().setLastDamageCause(event);
  }
}
