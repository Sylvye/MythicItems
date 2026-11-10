package com.mythicitems;

import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.*;
import org.bukkit.util.Vector;

final class EvokerWrath {
  static final NamespacedKey FANG = new NamespacedKey("mythicitems", "wrath_fang");
  private final MythicItemsPlugin plugin;
  private final Map<UUID, Cast> casts = new HashMap<>();
  private final Map<UUID, Cast> finishing = new HashMap<>();
  private final Random random = new Random();

  private static final class Cast {
    final UUID world;
    final List<EvokerFangs> fangs = new ArrayList<>();
    int age;
    double budget;

    Cast(Player player) {
      world = player.getWorld().getUID();
    }
  }

  EvokerWrath(MythicItemsPlugin plugin) {
    this.plugin = plugin;
  }

  private double value(String key) {
    return plugin.settings.value(MythicType.TOTEM, key);
  }

  void start(Player player) {
    stop(player.getUniqueId());
    casts.put(player.getUniqueId(), new Cast(player));
    player.getWorld().playSound(player.getLocation(), Sound.ENTITY_EVOKER_CAST_SPELL, 1, 1);
    player
        .getWorld()
        .spawnParticle(Particle.WITCH, player.getLocation().add(0, 1, 0), 40, 1, 1, 1, .05);
  }

  private boolean valid(Player player, Cast cast) {
    return player != null
        && player.isOnline()
        && !player.isDead()
        && player.getWorld().getUID().equals(cast.world)
        && plugin.abilities.active(player, MythicType.TOTEM);
  }

  void tick() {
    for (UUID id : List.copyOf(finishing.keySet())) {
      Cast cast = finishing.get(id);
      if (!valid(plugin.getServer().getPlayer(id), cast)) {
        stop(id);
        continue;
      }
      cast.fangs.removeIf(fang -> !fang.isValid());
      if (cast.fangs.isEmpty()) finishing.remove(id);
    }
    for (UUID id : List.copyOf(casts.keySet())) {
      Cast cast = casts.get(id);
      Player player = plugin.getServer().getPlayer(id);
      if (!valid(player, cast)) {
        stop(id);
        continue;
      }
      if (cast.age >= Math.round(value("duration") * 20)) {
        casts.remove(id);
        finishing.put(id, cast);
        continue;
      }
      cast.fangs.removeIf(fang -> !fang.isValid());
      targetPlayers(player, cast, cast.age % 20 == 0);
      cast.age++;
      cast.budget += value("fang-rate") / 20;
      while (cast.budget >= 1 - 1e-9) {
        cast.budget -= 1;
        double angle = random.nextDouble() * Math.PI * 2;
        double radius = Math.sqrt(random.nextDouble()) * value("radius");
        Location at =
            ground(player.getLocation().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius));
        if (at != null) spawnFang(player, cast, at);
      }
    }
  }

  private void targetPlayers(Player owner, Cast cast, boolean spawn) {
    double radius = value("radius");
    Location center = owner.getLocation();
    for (Player target : owner.getWorld().getNearbyPlayers(center, radius)) {
      Location feet = target.getLocation();
      if (feet.distanceSquared(center) > radius * radius
          || !plugin.abilities.eligibleWild(owner, target)) continue;
      Location ground = below(feet, radius);
      if (ground == null) continue;
      if (!target.isOnGround() && feet.getY() - ground.getY() > .05) {
        Vector velocity = target.getVelocity();
        if (velocity.getY() > -.65) target.setVelocity(velocity.setY(-.65));
      }
      if (spawn) spawnFang(owner, cast, ground);
    }
  }

  private static Location below(Location feet, double radius) {
    World world = feet.getWorld();
    if (!world.isChunkLoaded(feet.getBlockX() >> 4, feet.getBlockZ() >> 4)) return null;
    var hit = world.rayTraceBlocks(feet.clone().add(0, .05, 0), new Vector(0, -1, 0),
        radius + .05, FluidCollisionMode.NEVER, true);
    if (hit == null || hit.getHitBlock() == null || !hit.getHitBlock().getType().isSolid()
        || hit.getHitBlockFace() != org.bukkit.block.BlockFace.UP) return null;
    Location at = hit.getHitPosition().toLocation(world);
    return world.getWorldBorder().isInside(at) ? at : null;
  }

  private void spawnFang(Player player, Cast cast, Location at) {
    World world = player.getWorld();
    EvokerFangs fang = world.spawn(at, EvokerFangs.class, entity -> {
      entity.setOwner(player);
      entity.setAttackDelay(0);
      entity.getPersistentDataContainer()
          .set(Summons.OWNER, PersistentDataType.STRING, player.getUniqueId().toString());
      entity.getPersistentDataContainer().set(FANG, PersistentDataType.BYTE, (byte) 1);
    });
    cast.fangs.add(fang);
    world.spawnParticle(Particle.WITCH, at, 5, .2, .1, .2, 0);
    world.playSound(at, Sound.ENTITY_EVOKER_FANGS_ATTACK, .5f, 1);
  }

  static Location ground(Location sample) {
    World world = sample.getWorld();
    if (!world.isChunkLoaded(sample.getBlockX() >> 4, sample.getBlockZ() >> 4)) return null;
    int start = sample.getBlockY();
    for (int offset = 2; offset >= -4; offset--) {
      int y = start + offset;
      if (y <= world.getMinHeight() || y + 1 >= world.getMaxHeight()) continue;
      var floor = world.getBlockAt(sample.getBlockX(), y - 1, sample.getBlockZ());
      if (!floor.getType().isSolid() || floor.isPassable()) continue;
      if (!world.getBlockAt(sample.getBlockX(), y, sample.getBlockZ()).isPassable()
          || !world.getBlockAt(sample.getBlockX(), y + 1, sample.getBlockZ()).isPassable())
        continue;
      Location at = sample.clone();
      at.setY(
          y
              - 1
              + floor.getCollisionShape().getBoundingBoxes().stream()
                  .mapToDouble(box -> box.getMaxY())
                  .max()
                  .orElse(1));
      return world.getWorldBorder().isInside(at) ? at : null;
    }
    return null;
  }

  void slow(EntityDamageByEntityEvent event, LivingEntity target) {
    if (plugin.combat.landed(event)
        && event.getDamager() instanceof EvokerFangs fang
        && fang.getPersistentDataContainer().has(FANG))
      target.addPotionEffect(
          new PotionEffect(
              PotionEffectType.SLOWNESS,
              (int) Math.round(value("slow-time") * 20),
              plugin.settings.integer(MythicType.TOTEM, "slow-level") - 1));
  }

  void stop(UUID id) {
    Cast cast = casts.remove(id);
    if (cast != null) cast.fangs.forEach(Entity::remove);
    Cast remaining = finishing.remove(id);
    if (remaining != null) remaining.fangs.forEach(Entity::remove);
  }

  void clear() {
    for (UUID id : List.copyOf(casts.keySet())) stop(id);
    for (UUID id : List.copyOf(finishing.keySet())) stop(id);
  }
}
