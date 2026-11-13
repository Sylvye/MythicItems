package com.mythicitems;

import java.util.Map;
import org.bukkit.Location;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;

/** The version-specific adapter is never loaded by API-only test servers. */
interface NativeBridge {
  /** Read-only classification: never call vanilla use to probe an item's behavior. */
  @SuppressWarnings("UnstableApiUsage")
  default boolean usableItem(org.bukkit.inventory.ItemStack stack) {
    if (Items.empty(stack)) return false;
    var type = stack.getType();
    return type.isEdible()
        || stack.hasData(io.papermc.paper.datacomponent.DataComponentTypes.CONSUMABLE)
        || stack.hasData(io.papermc.paper.datacomponent.DataComponentTypes.BLOCKS_ATTACKS)
        || stack.hasData(io.papermc.paper.datacomponent.DataComponentTypes.KINETIC_WEAPON)
        || stack.hasData(io.papermc.paper.datacomponent.DataComponentTypes.EQUIPPABLE)
        || switch (type) {
          case ENDER_PEARL,
              WIND_CHARGE,
              BOW,
              CROSSBOW,
              TRIDENT,
              SHIELD,
              FISHING_ROD,
              POTION,
              SPLASH_POTION,
              LINGERING_POTION,
              EXPERIENCE_BOTTLE,
              SNOWBALL,
              EGG,
              ENDER_EYE,
              FIREWORK_ROCKET,
              GOAT_HORN,
              SPYGLASS,
              BRUSH,
              WRITTEN_BOOK,
              WRITABLE_BOOK,
              BUCKET,
              WATER_BUCKET,
              LAVA_BUCKET,
              MILK_BUCKET,
              POWDER_SNOW_BUCKET,
              COD_BUCKET,
              SALMON_BUCKET,
              TROPICAL_FISH_BUCKET,
              PUFFERFISH_BUCKET,
              AXOLOTL_BUCKET,
              TADPOLE_BUCKET,
              NAME_TAG,
              LEAD,
              SHEARS ->
              true;
          default -> false;
        };
  }

  default boolean usableOnBlock(org.bukkit.inventory.ItemStack stack) {
    if (Items.empty(stack)) return false;
    String name = stack.getType().name();
    return usableItem(stack)
        || stack.getType().isBlock()
        || name.endsWith("_AXE")
        || name.endsWith("_HOE")
        || name.endsWith("_SHOVEL")
        || name.endsWith("_SPAWN_EGG")
        || stack.getType() == org.bukkit.Material.FLINT_AND_STEEL
        || stack.getType() == org.bukkit.Material.FIRE_CHARGE
        || stack.getType() == org.bukkit.Material.BONE_MEAL;
  }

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

  /** Normal damage with a scoped armor durability multiplier; health damage is unchanged. */
  default void guardianDamage(
      Player owner, org.bukkit.entity.LivingEntity target, double damage, int armorWearMultiplier) {
    guardianDamage(owner, target, damage);
  }

  default void disableShield(Player owner, org.bukkit.entity.LivingEntity target) {}

  /** Attributed normal magic damage, used when the undead curse inverts pool healing. */
  default void magicDamage(Player owner, org.bukkit.entity.LivingEntity target, double damage) {
    target.damage(damage, owner);
  }

  /** Armor-bypassing magic, preserving Protection and other normal mitigations. */
  default void magicPulse(Player owner, org.bukkit.entity.LivingEntity target, double damage) {
    guardianDamage(owner, target, damage);
  }

  default void sculkPulse(Player owner, org.bukkit.entity.LivingEntity target, double damage) {
    magicPulse(owner, target, damage);
  }

  default void windOverlay(Player player, boolean active) {}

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

  /** Apply an impulse without clearing mace fall distance; damage listeners own landing immunity. */
  default void portalLaunch(org.bukkit.entity.Entity entity, org.bukkit.util.Vector velocity) {
    entity.setVelocity(velocity);
  }

  /** Geometry at an accepted movement endpoint; Paper uses loaded block collision shapes. */
  default boolean supported(Player player, Location feet) {
    return player.isOnGround();
  }

  /** Collision-clamped repositioning without Bukkit teleport events or fall-distance writes. */
  default Location lift(org.bukkit.entity.LivingEntity entity, double y) {
    return entity.getLocation(); // API-only test adapters provide their own movement simulation.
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
    if (event.isCancelled()) return false;
    boolean revived = victim.getLastDamageCause() == event;
    double amount = Math.max(0, event.getFinalDamage());
    victim.setLastDamageCause(event);
    victim.setHealth(Math.max(0, victim.getHealth() - amount));
    return amount > 0 || revived;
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
