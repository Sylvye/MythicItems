package com.mythicitems;

import java.util.Map;
import org.bukkit.Location;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;

/** The version-specific adapter is never loaded by API-only test servers. */
interface NativeBridge {
  /** Bypass only the hurt cooldown; all normal damage protections still apply. */
  default void guardianDamage(Player owner, org.bukkit.entity.LivingEntity target, double damage) {
    int previous = target.getNoDamageTicks();
    target.setNoDamageTicks(0);
    try {
      target.damage(damage, owner);
    } finally {
      target.setNoDamageTicks(Math.max(previous, target.getNoDamageTicks()));
    }
  }

  /** Attributed normal magic damage, used when the undead curse inverts pool healing. */
  default void magicDamage(Player owner, org.bukkit.entity.LivingEntity target, double damage) {
    target.damage(damage, owner);
  }

  /** Armor-bypassing magic, preserving Protection and other normal mitigations. */
  default void magicPulse(Player owner, org.bukkit.entity.LivingEntity target, double damage) {
    guardianDamage(owner, target, damage);
  }

  /**
   * Accepted fatal-hit presentation/equipment consequences without applying health damage again.
   */
  default void revivalHit(org.bukkit.event.entity.EntityDamageEvent event) {}

  default boolean gameTicking() {
    return true;
  }

  default void summonTarget(org.bukkit.entity.Mob mob, org.bukkit.entity.LivingEntity target) {
    mob.setTarget(target);
  }

  default void preparePortalLaunch(Player player) {}

  default boolean portalLaunchReady(Player player) {
    return true;
  }

  default void portalLaunch(org.bukkit.entity.Entity entity, org.bukkit.util.Vector velocity) {
    entity.setVelocity(velocity);
  }

  default boolean veinSupport(org.bukkit.block.Block target, org.bukkit.block.BlockFace face) {
    var adjacent = target.getRelative(face);
    return adjacent.getWorld().isChunkLoaded(adjacent.getX() >> 4, adjacent.getZ() >> 4)
        && adjacent.getType().isOccluding();
  }

  record OfflineCleanup(int items, int files, int failures) {}

  default OfflineCleanup removeOfflineItems(java.util.Set<MythicType> types) {
    return new OfflineCleanup(0, 0, 0);
  }

  default void skullSpeed(
      org.bukkit.entity.WitherSkull skull, org.bukkit.util.Vector direction, double speed) {
    skull.setVelocity(direction.clone().normalize().multiply(speed));
  }

  /** API-only fallback; Paper uses its native damage pipeline below. */
  default boolean trueDamage(Player owner, org.bukkit.entity.LivingEntity victim, double damage) {
    var event =
        new org.bukkit.event.entity.EntityDamageByEntityEvent(
            owner,
            victim,
            org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK,
            damage);
    org.bukkit.Bukkit.getPluginManager().callEvent(event);
    if (event.isCancelled()) return victim.getLastDamageCause() == event;
    double amount = Math.max(0, event.getFinalDamage());
    victim.setLastDamageCause(event);
    victim.setHealth(Math.max(0, victim.getHealth() - amount));
    return amount > 0;
  }

  default void adoptSkull(org.bukkit.entity.WitherSkull skull) {}

  default void tick() {}

  /** Presentation only; does not alter server scoreboard membership. */
  default void curseNames() {}

  default void holyLightning(org.bukkit.entity.LivingEntity target) {}

  /** Suppress the ordinary player/zombie death feedback for a curse exhaustion. */
  default void heartDeath(Player player) {}

  /** Display an artifact using the native revival animation, without changing inventory. */
  default void revivalAnimation(Player player, org.bukkit.inventory.ItemStack item) {}

  /** Replace the next native revival animation with this artifact's model. */
  default void prepareRevivalAnimation(Player player, org.bukkit.inventory.ItemStack item) {}

  default void beam(Player owner, Location endpoint) {}

  default void endBeam(Player owner) {}

  default void glow(Item item, MythicType type) {
    item.setGlowing(true);
  }

  default Map<Location, BlockData> feature(String key, Location origin, double radius, long seed) {
    return Map.of();
  }

  default void close() {}

  static NativeBridge create(MythicItemsPlugin plugin) {
    for (Class<?> type = plugin.getServer().getClass(); type != null; type = type.getSuperclass())
      if (type.getName().startsWith("org.mockbukkit.")) return new NativeBridge() {};
    try {
      return (NativeBridge)
          Class.forName("com.mythicitems.NativePaper")
              .getDeclaredConstructor(MythicItemsPlugin.class)
              .newInstance(plugin);
    } catch (ReflectiveOperationException ex) {
      throw new IllegalStateException("Native support requires Paper 26.2 build 129", ex);
    }
  }
}
