package com.mythicitems;

import org.bukkit.*;
import org.bukkit.attribute.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.potion.*;
import org.bukkit.util.Vector;

/** Curse health loss is independent of infection health and other attribute bonuses. */
final class HeartRevival implements Listener {
  static final int RECOVERY_TICKS = 2400;
  private static final NamespacedKey LOSS = new NamespacedKey("mythicitems", "curse_health_loss");
  private final MythicItemsPlugin plugin;
  private long ticks;

  HeartRevival(MythicItemsPlugin plugin) {
    this.plugin = plugin;
  }

  private StateStore.Artifact active(Player player) {
    var heart = plugin.protection.bound(player);
    return heart != null
            && heart.type.undead()
            && plugin.protection.eligible(player, heart)
            && plugin.settings.passive(heart.type)
        ? heart
        : null;
  }

  void tick() {
    ticks++;
    for (Player player : plugin.getServer().getOnlinePlayers()) {
      if (player.isDead()) continue;
      var heart = active(player);
      if (heart != null && heart.healthDeficit > 0) {
        if (heart.healthRecoveryTicks >= RECOVERY_TICKS - 1) {
          heart.healthDeficit = Math.max(0, heart.healthDeficit - 2);
          heart.healthRecoveryTicks = 0;
          plugin.store.save();
        } else heart.healthRecoveryTicks++;
      }
      apply(player, heart);
      if (heart != null
          && ticks % 20 == 0
          && (player.getInventory().getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING
              || player.getInventory().getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING))
        player.sendActionBar(
            Items.text("Totems of Undying will not work while you are cursed.", heart.type.color));
    }
  }

  private void apply(Player player, StateStore.Artifact heart) {
    var attribute = player.getAttribute(Attribute.MAX_HEALTH);
    if (attribute == null) return;
    double loss = heart == null ? 0 : heart.healthDeficit;
    // Compensate for foreign scalar modifiers so each loss/recovery remains exactly 4/2 HP.
    double scalar = 0, multiplier = 1;
    for (var modifier : attribute.getModifiers()) {
      if (modifier.getOperation() == AttributeModifier.Operation.ADD_SCALAR)
        scalar += modifier.getAmount();
      else if (modifier.getOperation() == AttributeModifier.Operation.MULTIPLY_SCALAR_1)
        multiplier *= 1 + modifier.getAmount();
    }
    double factor = (1 + scalar) * multiplier;
    if (factor > 0) loss /= factor;
    var existing = attribute.getModifier(LOSS);
    if (existing != null && existing.getAmount() == -loss) return;
    clearModifier(player);
    if (loss > 0)
      attribute.addTransientModifier(
          new AttributeModifier(LOSS, -loss, AttributeModifier.Operation.ADD_NUMBER));
    if (!player.isDead() && player.getHealth() > attribute.getValue())
      player.setHealth(attribute.getValue());
  }

  void clearModifier(Player player) {
    var attribute = player.getAttribute(Attribute.MAX_HEALTH);
    if (attribute != null && attribute.getModifier(LOSS) != null)
      attribute.removeModifier(attribute.getModifier(LOSS));
  }

  static void reset(StateStore.Artifact heart) {
    heart.healthDeficit = 0;
    heart.healthRecoveryTicks = 0;
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void damage(EntityDamageEvent event) {
    if (event.isCancelled() || !(event.getEntity() instanceof Player player) || player.isDead())
      return;
    var heart = active(player);
    if (heart == null || event.getFinalDamage() < player.getHealth()) return;
    plugin.abilities.refreshInfections();
    apply(player, heart);
    var attribute = player.getAttribute(Attribute.MAX_HEALTH);
    // Attribute values are clamped above zero; check exhaustion before adding the loss.
    if (attribute.getValue() <= 4) return;
    heart.healthDeficit += 4;
    plugin.store.save();
    plugin.abilities.cancelHeartDeath(player);
    apply(player, heart);
    player.setHealth(attribute.getValue());
    player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 100, 1));
    plugin.combat.revive(event);
    plugin.nativeBridge.revivalAnimation(player, plugin.items.make(heart));
    var center = player.getLocation().add(0, 1, 0);
    var world = player.getWorld();
    world.spawnParticle(Particle.SOUL, center, 80, .5, .8, .5, .1);
    world.spawnParticle(Particle.SOUL_FIRE_FLAME, center, 80, .5, .8, .5, .1);
    world.spawnParticle(Particle.EXPLOSION_EMITTER, center, 1);
    world.playSound(player.getLocation(), "minecraft:entity.wither_skeleton.death", 1, 1);
    for (LivingEntity target : world.getNearbyLivingEntities(player.getLocation(), 5)) {
      if (target.getLocation().distanceSquared(player.getLocation()) > 25
          || Tag.ENTITY_TYPES_UNDEAD.isTagged(target.getType())
          || !plugin.abilities.eligibleWild(player, target)) continue;
      Vector away = target.getLocation().toVector().subtract(player.getLocation().toVector());
      away.setY(0);
      if (away.lengthSquared() < 1e-8) away = new Vector(1, 0, 0);
      target.setVelocity(away.normalize().multiply(1.5).setY(.4));
      plugin.deaths.wither(player, target,
          () -> target.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 600, 1)));
    }
  }

  @EventHandler(priority = EventPriority.LOWEST)
  public void death(PlayerDeathEvent event) {
    Player player = event.getEntity();
    var heart = active(player);
    if (heart == null || heart.type != MythicType.BLAZING) return;
    plugin.nativeBridge.heartDeath(player);
    player.getWorld().playSound(player.getLocation(), "minecraft:entity.wither.death", 1, 1);
  }

  @EventHandler
  public void respawn(PlayerRespawnEvent event) {
    plugin
        .getServer()
        .getScheduler()
        .runTask(
            plugin,
            () -> {
              Player player = event.getPlayer();
              var heart = plugin.protection.bound(player);
              if (heart == null || !heart.type.undead() || !player.isOnline() || player.isDead())
                return;
              reset(heart);
              clearModifier(player);
              plugin.abilities.refreshInfections();
              player.setHealth(player.getAttribute(Attribute.MAX_HEALTH).getValue());
              plugin.store.save();
            });
  }
}
