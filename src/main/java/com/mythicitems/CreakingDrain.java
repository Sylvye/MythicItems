package com.mythicitems;

import java.util.*;
import java.util.function.LongSupplier;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.*;
import org.bukkit.entity.*;
import org.bukkit.persistence.PersistentDataType;

/** Temporary, stacking loss of health capacity; saved entities retain the inactivity deadline. */
final class CreakingDrain {
  static final NamespacedKey LOSS = new NamespacedKey("mythicitems", "creaking_health_loss"),
      UNTIL = new NamespacedKey("mythicitems", "creaking_health_until_tick");
  private static final NamespacedKey LEGACY_UNTIL =
      new NamespacedKey("mythicitems", "creaking_health_until");
  private final java.util.function.LongUnaryOperator migration;
  private final Settings settings;
  private final LongSupplier clock;
  private final Map<UUID, LivingEntity> affected = new HashMap<>();

  CreakingDrain(Settings settings, LongSupplier clock) {
    this(
        settings,
        clock,
        millis -> clock.getAsLong() + Math.max(0, (millis - System.currentTimeMillis() + 49) / 50));
  }

  CreakingDrain(
      Settings settings, LongSupplier clock, java.util.function.LongUnaryOperator migration) {
    this.migration = migration;
    this.settings = settings;
    this.clock = clock;
  }

  void hit(LivingEntity victim) {
    migrate(victim);
    var health = victim.getAttribute(Attribute.MAX_HEALTH);
    double amount = settings.value(MythicType.DIAL, "health-loss");
    if (health == null || victim.isDead() || amount <= 0) return;
    if (deadline(victim) <= clock.getAsLong()) restore(victim);
    var previous = health.getModifier(LOSS);
    double lost = previous == null ? 0 : -previous.getAmount();
    if (previous != null) health.removeModifier(LOSS);
    lost = Math.min(lost + amount, Math.max(0, health.getValue() - 1));
    if (lost > 0)
      health.addModifier(
          new AttributeModifier(LOSS, -lost, AttributeModifier.Operation.ADD_NUMBER));
    clamp(victim);
    victim
        .getPersistentDataContainer()
        .set(
            UNTIL,
            PersistentDataType.LONG,
            clock.getAsLong()
                + StateStore.ticks(settings.value(MythicType.DIAL, "health-recovery")));
    affected.put(victim.getUniqueId(), victim);
  }

  void adopt(Entity entity) {
    if (!(entity instanceof LivingEntity living)) return;
    migrate(living);
    var health = living.getAttribute(Attribute.MAX_HEALTH);
    if (!living.getPersistentDataContainer().has(UNTIL)
        && (health == null || health.getModifier(LOSS) == null)) return;
    if (deadline(living) <= clock.getAsLong() || living.isDead()) restore(living);
    else affected.put(living.getUniqueId(), living);
  }

  void tick() {
    for (var it = affected.values().iterator(); it.hasNext(); ) {
      var victim = it.next();
      // Offline/unloaded entities resume from their saved deadline when loaded again.
      if (!victim.isValid() || victim instanceof Player player && !player.isOnline()) {
        it.remove();
        continue;
      }
      if (deadline(victim) <= clock.getAsLong() || victim.isDead()) {
        restore(victim);
        it.remove();
      } else clamp(victim);
    }
  }

  void restore(LivingEntity victim) {
    var health = victim.getAttribute(Attribute.MAX_HEALTH);
    if (health != null && health.getModifier(LOSS) != null) health.removeModifier(LOSS);
    victim.getPersistentDataContainer().remove(UNTIL);
    victim.getPersistentDataContainer().remove(LEGACY_UNTIL);
  }

  private void migrate(LivingEntity victim) {
    var data = victim.getPersistentDataContainer();
    Long legacy = data.get(LEGACY_UNTIL, PersistentDataType.LONG);
    if (legacy == null) return;
    if (!data.has(UNTIL)) data.set(UNTIL, PersistentDataType.LONG, migration.applyAsLong(legacy));
    data.remove(LEGACY_UNTIL);
  }

  private static long deadline(LivingEntity victim) {
    return victim.getPersistentDataContainer().getOrDefault(UNTIL, PersistentDataType.LONG, 0L);
  }

  private static void clamp(LivingEntity victim) {
    var health = victim.getAttribute(Attribute.MAX_HEALTH);
    if (!victim.isDead() && health != null && victim.getHealth() > health.getValue())
      victim.setHealth(health.getValue());
  }
}
