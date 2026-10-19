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
  private final TimedHealthLoss loss;
  private static final NamespacedKey EPOCH =
      new NamespacedKey("mythicitems", "creaking_health_epoch");

  CreakingDrain(Settings settings, LongSupplier clock) {
    this(
        settings,
        clock,
        millis -> clock.getAsLong() + Math.max(0, (millis - System.currentTimeMillis() + 49) / 50));
  }

  CreakingDrain(
      Settings settings, LongSupplier clock, java.util.function.LongUnaryOperator migration) {
    this(settings, clock, migration, () -> 0);
  }

  CreakingDrain(
      Settings settings,
      LongSupplier clock,
      java.util.function.LongUnaryOperator migration,
      LongSupplier generation) {
    this.migration = migration;
    this.settings = settings;
    loss =
        new TimedHealthLoss(
            LOSS, UNTIL, EPOCH, clock, generation, () -> settings.on(MythicType.DIAL, "enabled"));
  }

  void hit(LivingEntity victim) {
    migrate(victim);
    loss.hit(
        victim,
        settings.value(MythicType.DIAL, "health-loss"),
        StateStore.ticks(settings.value(MythicType.DIAL, "health-recovery")));
  }

  void adopt(Entity entity) {
    if (entity instanceof LivingEntity living) {
      migrate(living);
      loss.adopt(living);
    }
  }

  void tick() {
    loss.tick();
  }

  void restore(LivingEntity victim) {
    loss.restore(victim);
    victim.getPersistentDataContainer().remove(LEGACY_UNTIL);
  }

  private void migrate(LivingEntity victim) {
    var data = victim.getPersistentDataContainer();
    Long legacy = data.get(LEGACY_UNTIL, PersistentDataType.LONG);
    if (legacy == null) return;
    if (!data.has(UNTIL)) data.set(UNTIL, PersistentDataType.LONG, migration.applyAsLong(legacy));
    data.remove(LEGACY_UNTIL);
  }
}
