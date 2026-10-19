package com.mythicitems;

import java.util.*;
import java.util.function.*;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.*;
import org.bukkit.entity.*;
import org.bukkit.persistence.PersistentDataType;

/** Independent named capacity losses share stacking, deadlines and lifecycle cleanup. */
final class TimedHealthLoss {
  private final NamespacedKey loss, until, epoch;
  private final LongSupplier clock, generation;
  private final BooleanSupplier enabled;
  private final Map<UUID, LivingEntity> affected = new HashMap<>();

  TimedHealthLoss(
      NamespacedKey loss,
      NamespacedKey until,
      NamespacedKey epoch,
      LongSupplier clock,
      LongSupplier generation,
      BooleanSupplier enabled) {
    this.loss = loss;
    this.until = until;
    this.epoch = epoch;
    this.clock = clock;
    this.generation = generation;
    this.enabled = enabled;
  }

  void hit(LivingEntity target, double amount, long recovery) {
    adopt(target);
    var health = target.getAttribute(Attribute.MAX_HEALTH);
    if (!enabled.getAsBoolean() || health == null || target.isDead() || amount <= 0) return;
    var previous = health.getModifier(loss);
    double lost = previous == null ? 0 : -previous.getAmount();
    if (previous != null) health.removeModifier(loss);
    lost = Math.min(lost + amount, Math.max(0, health.getValue() - 1));
    if (lost > 0)
      health.addModifier(
          new AttributeModifier(loss, -lost, AttributeModifier.Operation.ADD_NUMBER));
    clamp(target);
    var data = target.getPersistentDataContainer();
    data.set(until, PersistentDataType.LONG, clock.getAsLong() + recovery);
    data.set(epoch, PersistentDataType.LONG, generation.getAsLong());
    affected.put(target.getUniqueId(), target);
  }

  void adopt(LivingEntity target) {
    var data = target.getPersistentDataContainer();
    var health = target.getAttribute(Attribute.MAX_HEALTH);
    if (!data.has(until) && (health == null || health.getModifier(loss) == null)) return;
    if (target.isDead()
        || !enabled.getAsBoolean()
        || data.getOrDefault(until, PersistentDataType.LONG, 0L) <= clock.getAsLong()
        || data.getOrDefault(epoch, PersistentDataType.LONG, 0L) != generation.getAsLong())
      restore(target);
    else {
      affected.put(target.getUniqueId(), target);
      clamp(target);
    }
  }

  void tick() {
    for (var target : List.copyOf(affected.values())) {
      if (!target.isValid() || target instanceof Player p && !p.isOnline())
        affected.remove(target.getUniqueId());
      else adopt(target);
    }
  }

  void restore(LivingEntity target) {
    var health = target.getAttribute(Attribute.MAX_HEALTH);
    if (health != null && health.getModifier(loss) != null) health.removeModifier(loss);
    var data = target.getPersistentDataContainer();
    data.remove(until);
    data.remove(epoch);
    affected.remove(target.getUniqueId());
  }

  static void clamp(LivingEntity target) {
    var health = target.getAttribute(Attribute.MAX_HEALTH);
    if (!target.isDead() && health != null && target.getHealth() > health.getValue())
      target.setHealth(health.getValue());
  }
}
