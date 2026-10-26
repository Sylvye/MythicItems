package com.mythicitems;

import java.util.*;
import java.util.function.BiPredicate;
import java.util.random.RandomGenerator;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/** A release-time terrain snapshot shared by the particles and the single attack. */
final class Geysers {
  record Column(Location base, int pressure, double top) {
    BoundingBox bounds() {
      return new BoundingBox(
          base.getX() - .5, base.getY(), base.getZ() - .5, base.getX() + .5, top, base.getZ() + .5);
    }
  }

  private final java.util.function.Predicate<org.bukkit.event.entity.EntityDamageEvent> accepted;
  private final DeathMessages deaths;
  private final Settings settings;
  private final NativeBridge nativeBridge;
  private final BiPredicate<Player, LivingEntity> eligible;
  private final Map<UUID, org.bukkit.event.entity.EntityDamageEvent> damageAttempts =
      new HashMap<>();

  Geysers(
      Settings settings, NativeBridge nativeBridge, BiPredicate<Player, LivingEntity> eligible) {
    this(settings, nativeBridge, eligible, e -> !e.isCancelled());
  }

  Geysers(
      Settings settings,
      NativeBridge nativeBridge,
      BiPredicate<Player, LivingEntity> eligible,
      java.util.function.Predicate<org.bukkit.event.entity.EntityDamageEvent> accepted) {
    this(settings, nativeBridge, eligible, accepted, null);
  }

  Geysers(
      Settings settings,
      NativeBridge nativeBridge,
      BiPredicate<Player, LivingEntity> eligible,
      java.util.function.Predicate<org.bukkit.event.entity.EntityDamageEvent> accepted,
      DeathMessages deaths) {
    this.deaths = deaths;
    this.accepted = accepted;
    this.settings = settings;
    this.nativeBridge = nativeBridge;
    this.eligible = eligible;
  }

  static int pressure(double ticks) {
    return Math.clamp((int) Math.floor(ticks / 20), 0, 5);
  }

  private double value(String key) {
    return settings.value(MythicType.GUARDIAN, key);
  }

  void damageEvent(org.bukkit.event.entity.EntityDamageEvent event) {
    UUID id = event.getEntity().getUniqueId();
    if (damageAttempts.containsKey(id)) damageAttempts.put(id, event);
  }

  private boolean damage(Player owner, LivingEntity target, double amount) {
    UUID id = target.getUniqueId();
    boolean nested = damageAttempts.containsKey(id);
    var previous = damageAttempts.put(id, null);
    try {
      if (deaths == null) target.damage(amount, owner);
      else deaths.damage(owner, target, MythicAttack.GEYSER, () -> target.damage(amount, owner));
      var event = damageAttempts.get(id);
      // API-only fixtures may not dispatch the native damage event.
      if (event == null) event = target.getLastDamageCause();
      return event == null || accepted.test(event);
    } finally {
      if (nested) damageAttempts.put(id, previous);
      else damageAttempts.remove(id);
    }
  }

  boolean release(Player owner, int pressure) {
    Block target = target(owner);
    if (target == null) return false;
    var columns = columns(target, pressure, java.util.concurrent.ThreadLocalRandom.current());
    if (columns.isEmpty()) return false;
    erupt(owner, columns);
    return true;
  }

  Block target(Player owner) {
    Location eye = owner.getEyeLocation();
    World world = owner.getWorld();
    Vector direction = eye.getDirection();
    double range = value("geyser-range");
    double loaded = loadedRange(eye, direction, range);
    if (loaded <= 0) return null;
    var hit =
        world.rayTrace(
            eye,
            direction,
            loaded,
            FluidCollisionMode.NEVER,
            true,
            0,
            entity -> !entity.equals(owner) && physical(entity));
    if (hit == null) return null;
    Block block = hit.getHitBlock();
    if (hit.getHitEntity() != null) {
      Location feet = hit.getHitEntity().getLocation().add(0, .05, 0);
      Vector down = new Vector(0, -1, 0);
      double depth = loadedRange(feet, down, range);
      if (depth <= 0) return null;
      var below = world.rayTraceBlocks(feet, down, depth, FluidCollisionMode.NEVER, true);
      block = below == null ? null : below.getHitBlock();
    }
    Location base = block == null ? null : surface(block);
    return base != null && base.distanceSquared(eye) <= range * range ? block : null;
  }

  private static double loadedRange(Location start, Vector direction, double range) {
    for (double distance = 0; distance <= range; distance += .25) {
      Location at = start.clone().add(direction.clone().multiply(distance));
      if (!at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4))
        return Math.max(0, distance - .25);
    }
    return range;
  }

  static boolean physical(Entity entity) {
    return entity.isValid()
        && !entity.isDead()
        && !(entity instanceof Display)
        && !(entity instanceof Interaction)
        && !(entity instanceof AreaEffectCloud)
        && !(entity instanceof ArmorStand stand && stand.isMarker())
        && !(entity instanceof Player player && player.getGameMode() == GameMode.SPECTATOR);
  }

  static List<Column> columns(Block target, int pressure, RandomGenerator random) {
    Location center = surface(target);
    if (center == null || pressure < 1 || pressure > 5) return List.of();
    Column main = column(center, pressure);
    if (main == null) return List.of();
    List<Column> result = new ArrayList<>();
    result.add(main);
    for (int dx = -pressure; dx <= pressure; dx++)
      for (int dz = -pressure; dz <= pressure; dz++) {
        double distance = Math.hypot(dx, dz);
        if (distance == 0
            || distance > pressure
            || random.nextDouble() > .9 - .4 * distance / pressure) continue;
        int local = Math.max(1, pressure - (int) Math.floor(distance));
        int x = target.getX() + dx, z = target.getZ() + dz;
        World world = target.getWorld();
        if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
        // Prefer the highest exposed nearby surface; never hop to another underground layer.
        for (int y = target.getY() + 2; y >= target.getY() - 2; y--) {
          if (y < world.getMinHeight() || y >= world.getMaxHeight()) continue;
          Location base = surface(world.getBlockAt(x, y, z));
          if (base == null || Math.abs(base.getY() - center.getY()) > 2) continue;
          Column candidate = column(base, local);
          if (candidate != null) {
            result.add(candidate);
            break;
          }
        }
      }
    return List.copyOf(result);
  }

  private static Location surface(Block block) {
    World world = block.getWorld();
    if (!world.isChunkLoaded(block.getX() >> 4, block.getZ() >> 4) || block.isLiquid()) return null;
    double top = -1;
    for (BoundingBox box : block.getCollisionShape().getBoundingBoxes())
      if (box.getMinX() <= .5 && box.getMaxX() >= .5 && box.getMinZ() <= .5 && box.getMaxZ() >= .5)
        top = Math.max(top, box.getMaxY());
    return top <= 0 ? null : block.getLocation().add(.5, top + .01, .5);
  }

  private static Column column(Location base, int pressure) {
    World world = base.getWorld();
    double top = Math.min(world.getMaxHeight(), base.getY() + 5 * pressure - 1);
    // Clip both the hit volume and intended apex to the first terrain obstruction.
    for (int y = base.getBlockY(); y < Math.ceil(top); y++) {
      Block block = world.getBlockAt(base.getBlockX(), y, base.getBlockZ());
      if (block.isLiquid()) return null;
      for (BoundingBox box : block.getCollisionShape().getBoundingBoxes()) {
        if (box.getMaxX() <= 0 || box.getMinX() >= 1 || box.getMaxZ() <= 0 || box.getMinZ() >= 1)
          continue;
        double bottom = y + box.getMinY();
        if (y + box.getMaxY() > base.getY()) top = Math.min(top, Math.max(base.getY(), bottom));
      }
      if (top <= y + 1) break;
    }
    return top - base.getY() < 2 ? null : new Column(base, pressure, top);
  }

  void erupt(Player owner, List<Column> columns) {
    if (columns.isEmpty()) return;
    owner
        .getWorld()
        .playSound(
            columns.getFirst().base(), "minecraft:block.potent_sulfur.geyser_eruption", 1, 1);
    Map<UUID, Column> hits = new HashMap<>();
    Map<UUID, Entity> entities = new HashMap<>();
    for (Column column : columns) {
      owner
          .getWorld()
          .spawnParticle(
              Particle.GEYSER,
              column.base(),
              1,
              0,
              0,
              0,
              0,
              new Particle.Geyser(column.pressure()));
      BoundingBox bounds = column.bounds();
      for (Entity entity : owner.getWorld().getNearbyEntities(bounds)) {
        if (!physical(entity) || !bounds.overlaps(entity.getBoundingBox())) continue;
        UUID id = entity.getUniqueId();
        Column previous = hits.get(id);
        if (previous == null
            || column.pressure() > previous.pressure()
            || column.pressure() == previous.pressure() && column.top() > previous.top()) {
          hits.put(id, column);
          entities.put(id, entity);
        }
      }
    }
    Map<UUID, Entity> launches = new HashMap<>();
    Map<UUID, Double> launchTops = new HashMap<>();
    Map<UUID, Vector> velocities = new HashMap<>();
    for (var entry : hits.entrySet()) {
      Entity entity = entities.get(entry.getKey());
      Entity vehicle = entity;
      while (vehicle.getVehicle() != null) vehicle = vehicle.getVehicle();
      Vector velocity = vehicle.getVelocity().clone();
      if (entity instanceof LivingEntity living && eligible.test(owner, living)) {
        if (!damage(
            owner,
            living,
            value("geyser-damage") + value("geyser-pressure-damage") * entry.getValue().pressure()))
          continue;
      }
      if (entity.isDead() || !vehicle.isValid()) continue;
      UUID id = vehicle.getUniqueId();
      launches.put(id, vehicle);
      velocities.putIfAbsent(id, velocity);
      launchTops.merge(id, entry.getValue().top() + 1, Math::max);
    }
    for (var entry : launches.entrySet()) {
      Entity entity = entry.getValue();
      double gravity = .04;
      if (entity instanceof LivingEntity living) {
        var attribute = living.getAttribute(Attribute.GRAVITY);
        gravity = attribute == null ? .08 : Math.max(.001, attribute.getValue());
      }
      double height = Math.max(0, launchTops.get(entry.getKey()) - entity.getLocation().getY());
      Vector velocity = velocities.get(entry.getKey());
      velocity.setY(launchVelocity(height, gravity, .98));
      nativeBridge.portalLaunch(entity, velocity);
    }
  }

  static double launchVelocity(double height, double gravity, double drag) {
    double low = 0, high = Math.max(1, height + gravity);
    for (int iteration = 0; iteration < 50; iteration++) {
      double velocity = (low + high) / 2, rise = 0;
      for (int tick = 0; tick < 10000 && velocity > 0 && rise < height; tick++) {
        rise += velocity;
        velocity = (velocity - gravity) * drag;
      }
      if (rise >= height) high = (low + high) / 2;
      else low = (low + high) / 2;
    }
    return high;
  }
}
