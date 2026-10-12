package com.mythicitems;

import java.util.*;
import java.util.function.BiPredicate;
import org.bukkit.*;
import org.bukkit.attribute.*;
import org.bukkit.entity.*;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.*;
import org.bukkit.util.*;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Straight, swept-volume projectiles and their independent temporary health-capacity loss. */
final class PaleBarrage {
  static final NamespacedKey LOSS = new NamespacedKey("mythicitems", "barrage_health_loss"),
      UNTIL = new NamespacedKey("mythicitems", "barrage_health_until"),
      EPOCH = new NamespacedKey("mythicitems", "barrage_health_epoch"),
      DISPLAY = new NamespacedKey("mythicitems", "barrage_display");
  private final MythicItemsPlugin plugin;
  private final BiPredicate<Player, LivingEntity> eligible;
  private final Map<UUID, Sequence> sequences = new HashMap<>();
  private final List<Shot> shots = new ArrayList<>();
  private final Map<UUID, LivingEntity> affected = new HashMap<>();
  private final Map<UUID, EntityDamageEvent> attempts = new HashMap<>();
  private static final Particle.DustOptions DUST =
      new Particle.DustOptions(Color.fromRGB(190, 200, 177), 1);

  private record Tuning(
      int count,
      long interval,
      double size,
      double speed,
      double range,
      double damage,
      double loss,
      long recovery,
      int blindness) {}

  private static final class Sequence {
    final Player owner;
    final UUID artifact;
    final World world;
    final Tuning tuning;
    int fired;
    long next;

    Sequence(Player owner, UUID artifact, Tuning tuning, long now) {
      this.owner = owner;
      this.artifact = artifact;
      this.world = owner.getWorld();
      this.tuning = tuning;
      next = now;
    }
  }

  private static final class Shot {
    final Sequence sequence;
    final Vector direction;
    final BlockDisplay display;
    Location at;
    double traveled;
    final long spawned;

    Shot(Sequence sequence, Location at, BlockDisplay display, long spawned) {
      this.spawned = spawned;
      this.sequence = sequence;
      this.at = at;
      this.display = display;
      direction = at.getDirection().normalize();
    }
  }

  record Impact(double distance, LivingEntity target) {}

  PaleBarrage(MythicItemsPlugin plugin, BiPredicate<Player, LivingEntity> eligible) {
    this.plugin = plugin;
    this.eligible = eligible;
  }

  private double v(String key) {
    return plugin.settings.value(MythicType.DIAL, "barrage-" + key);
  }

  private long now() {
    return plugin.store.gameTick;
  }

  boolean busy(Player owner) {
    return sequences.containsKey(owner.getUniqueId());
  }

  boolean start(Player owner, StateStore.Artifact artifact) {
    if (busy(owner) || !valid(owner, artifact.id, owner.getWorld())) return false;
    Tuning tuning = tuning();
    Location eye = owner.getEyeLocation();
    if (!loaded(eye.getWorld(), box(eye.toVector(), tuning.size / 2))) return false;
    var sequence = new Sequence(owner, artifact.id, tuning, now());
    sequences.put(owner.getUniqueId(), sequence);
    launch(sequence);
    return true;
  }

  private Tuning tuning() {
    return new Tuning(
        (int) v("count"),
        Math.max(1, StateStore.ticks(v("interval"))),
        v("size"),
        v("speed"),
        v("range"),
        v("damage"),
        v("health-loss"),
        StateStore.ticks(v("health-recovery")),
        (int) StateStore.ticks(v("blindness-time")));
  }

  boolean hit(Player owner, LivingEntity target) {
    if (!eligible.test(owner, target)) return false;
    return hit(owner, target, tuning());
  }

  private boolean valid(Player owner, UUID artifact, World world) {
    var a = plugin.store.artifacts.get(artifact);
    return owner.isOnline()
        && !owner.isDead()
        && owner.getWorld().equals(world)
        && a != null
        && a.type == MythicType.DIAL
        && plugin.protection.eligible(owner, a)
        && owner.getUniqueId().equals(a.holder)
        && plugin.settings.active(MythicType.DIAL)
        && owner.hasPermission("mythicitems.use")
        && java.util.Arrays.stream(owner.getInventory().getContents())
            .anyMatch(item -> artifact.equals(Items.id(item)));
  }

  void chargeFeedback(Player owner) {
    Location at = owner.getEyeLocation().add(owner.getEyeLocation().getDirection().multiply(.6));
    owner.getWorld().spawnParticle(Particle.DUST, at, 8, .2, .2, .2, 0, DUST);
  }

  private void launch(Sequence sequence) {
    Location eye = sequence.owner.getEyeLocation();
    double half = sequence.tuning.size / 2;
    if (!loaded(sequence.world, box(eye.toVector(), half))) {
      stop(sequence.owner.getUniqueId());
      return;
    }
    BlockDisplay display =
        sequence.world.spawn(
            eye,
            BlockDisplay.class,
            entity -> {
              entity.setBlock(Material.PALE_MOSS_BLOCK.createBlockData());
              entity.setPersistent(false);
              entity.setRotation(0, 0);
              entity.setTransformation(
                  new Transformation(
                      new Vector3f((float) -half),
                      new Quaternionf(),
                      new Vector3f((float) sequence.tuning.size),
                      new Quaternionf()));
              entity.setTeleportDuration(1);
              entity.getPersistentDataContainer().set(DISPLAY, PersistentDataType.BYTE, (byte) 1);
            });
    shots.add(new Shot(sequence, eye, display, now()));
    sequence.fired++;
    sequence.next = now() + sequence.tuning.interval;
    sequence.world.playSound(
        eye, "minecraft:entity.evoker.cast_spell", SoundCategory.PLAYERS, .6f, 1.4f);
  }

  void tick() {
    tickLoss();
    for (Sequence sequence : List.copyOf(sequences.values())) {
      if (!valid(sequence.owner, sequence.artifact, sequence.world)) {
        stop(sequence.owner.getUniqueId());
        continue;
      }
      if (sequence.fired < sequence.tuning.count && now() >= sequence.next) launch(sequence);
    }
    for (Shot shot : List.copyOf(shots)) {
      if (!shots.contains(shot)) continue;
      if (now() <= shot.spawned) continue;
      if (!advance(shot)) {
        shot.display.remove();
        shots.remove(shot);
      }
    }
    sequences
        .values()
        .removeIf(s -> s.fired >= s.tuning.count && shots.stream().noneMatch(p -> p.sequence == s));
  }

  private boolean advance(Shot shot) {
    var tuning = shot.sequence.tuning;
    double distance = Math.min(tuning.speed, tuning.range - shot.traveled);
    if (distance <= 0 || !shot.display.isValid()) return false;
    Vector start = shot.at.toVector(),
        end = start.clone().add(shot.direction.clone().multiply(distance));
    BoundingBox swept = box(start, tuning.size / 2).union(box(end, tuning.size / 2));
    if (!loaded(shot.at.getWorld(), swept)) return false;
    Impact impact = collision(shot.sequence.owner, shot.at, shot.direction, distance, tuning.size);
    double traveled = impact == null ? distance : impact.distance;
    int samples = Math.max(1, (int) Math.ceil(traveled / .35));
    for (int i = 1; i <= samples; i++) {
      Location trail = shot.at.clone().add(shot.direction.clone().multiply(traveled * i / samples));
      shot.at.getWorld().spawnParticle(Particle.DUST, trail, 2, .08, .08, .08, 0, DUST);
    }
    shot.at.add(shot.direction.clone().multiply(traveled));
    shot.traveled += traveled;
    if (impact != null) {
      shot.at
          .getWorld()
          .spawnParticle(Particle.FLASH, shot.at, 1, 0, 0, 0, 0, Color.fromRGB(230, 236, 215));
      if (impact.target != null && hit(shot.sequence.owner, impact.target, tuning))
        shot.at
            .getWorld()
            .playSound(
                shot.at, "minecraft:entity.evoker_fangs.attack", SoundCategory.PLAYERS, 1, 1);
      return false;
    }
    if (shot.traveled >= tuning.range) return false;
    Location visual = shot.at.clone();
    visual.setYaw(0);
    visual.setPitch(0);
    shot.display.teleport(visual);
    return true;
  }

  Impact collision(Player owner, Location origin, Vector direction, double distance, double size) {
    Vector start = origin.toVector(), end = start.clone().add(direction.clone().multiply(distance));
    double half = size / 2;
    BoundingBox swept = box(start, half).union(box(end, half));
    World world = origin.getWorld();
    if (!loaded(world, swept)) return new Impact(0, null);
    double first = Double.POSITIVE_INFINITY;
    LivingEntity victim = null;
    for (int x = (int) Math.floor(swept.getMinX()); x <= (int) Math.floor(swept.getMaxX()); x++)
      for (int y = Math.max(world.getMinHeight(), (int) Math.floor(swept.getMinY()));
          y <= Math.min(world.getMaxHeight() - 1, (int) Math.floor(swept.getMaxY()));
          y++)
        for (int z = (int) Math.floor(swept.getMinZ()); z <= (int) Math.floor(swept.getMaxZ()); z++)
          for (BoundingBox shape :
              world.getBlockAt(x, y, z).getCollisionShape().getBoundingBoxes()) {
            double d =
                intersection(shape.clone().shift(x, y, z).expand(half), start, direction, distance);
            if (d < first) first = d;
          }
    for (Entity entity : world.getNearbyEntities(swept)) {
      if (!(entity instanceof LivingEntity living) || !eligible.test(owner, living)) continue;
      double d =
          intersection(entity.getBoundingBox().clone().expand(half), start, direction, distance);
      if (d < first) {
        first = d;
        victim = living;
      }
    }
    return Double.isFinite(first) ? new Impact(first, victim) : null;
  }

  static double intersection(BoundingBox bounds, Vector start, Vector direction, double distance) {
    if (bounds.contains(start)) return 0;
    var hit = bounds.rayTrace(start, direction, distance);
    return hit == null ? Double.POSITIVE_INFINITY : hit.getHitPosition().distance(start);
  }

  private static BoundingBox box(Vector center, double half) {
    return new BoundingBox(
        center.getX() - half,
        center.getY() - half,
        center.getZ() - half,
        center.getX() + half,
        center.getY() + half,
        center.getZ() + half);
  }

  private static boolean loaded(World world, BoundingBox bounds) {
    if (bounds.getMinY() < world.getMinHeight() || bounds.getMaxY() >= world.getMaxHeight())
      return false;
    for (int x = (int) Math.floor(bounds.getMinX()) >> 4;
        x <= (int) Math.floor(bounds.getMaxX()) >> 4;
        x++)
      for (int z = (int) Math.floor(bounds.getMinZ()) >> 4;
          z <= (int) Math.floor(bounds.getMaxZ()) >> 4;
          z++) if (!world.isChunkLoaded(x, z)) return false;
    return true;
  }

  void damageEvent(EntityDamageEvent event) {
    if (attempts.containsKey(event.getEntity().getUniqueId()))
      attempts.put(event.getEntity().getUniqueId(), event);
  }

  private boolean hit(Player owner, LivingEntity target, Tuning tuning) {
    UUID id = target.getUniqueId();
    boolean nested = attempts.containsKey(id);
    EntityDamageEvent previous = attempts.put(id, null);
    try {
      plugin.combat.normalPulse(owner, target, tuning.damage);
      EntityDamageEvent event = attempts.get(id);
      if (!plugin.combat.accepted(event)) return false;
      if (!target.isDead()) {
        drain(target, tuning.loss, tuning.recovery);
        if (tuning.blindness > 0)
          target.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, tuning.blindness, 0));
      }
      return true;
    } finally {
      if (nested) attempts.put(id, previous);
      else attempts.remove(id);
    }
  }

  void drain(LivingEntity target, double amount, long recovery) {
    adopt(target);
    var health = target.getAttribute(Attribute.MAX_HEALTH);
    if (health == null || target.isDead() || amount <= 0) return;
    var previous = health.getModifier(LOSS);
    double lost = previous == null ? 0 : -previous.getAmount();
    if (previous != null) health.removeModifier(LOSS);
    lost = Math.min(lost + amount, Math.max(0, health.getValue() - 1));
    if (lost > 0)
      health.addModifier(
          new AttributeModifier(LOSS, -lost, AttributeModifier.Operation.ADD_NUMBER));
    clamp(target);
    var data = target.getPersistentDataContainer();
    data.set(UNTIL, PersistentDataType.LONG, now() + recovery);
    data.set(EPOCH, PersistentDataType.LONG, plugin.getConfig().getLong("barrage-purge-epoch", 0));
    affected.put(target.getUniqueId(), target);
  }

  void adopt(Entity entity) {
    if (entity instanceof BlockDisplay && entity.getPersistentDataContainer().has(DISPLAY)) {
      entity.remove();
      return;
    }
    if (!(entity instanceof LivingEntity target)) return;
    var data = target.getPersistentDataContainer();
    var health = target.getAttribute(Attribute.MAX_HEALTH);
    if (!data.has(UNTIL) && (health == null || health.getModifier(LOSS) == null)) return;
    if (target.isDead()
        || !plugin.settings.on(MythicType.DIAL, "enabled")
        || data.getOrDefault(UNTIL, PersistentDataType.LONG, 0L) <= now()
        || data.getOrDefault(EPOCH, PersistentDataType.LONG, -1L)
            != plugin.getConfig().getLong("barrage-purge-epoch", 0)) restore(target);
    else {
      affected.put(target.getUniqueId(), target);
      clamp(target);
    }
  }

  private void tickLoss() {
    for (LivingEntity target : List.copyOf(affected.values())) {
      if (!target.isValid() || target instanceof Player p && !p.isOnline()) {
        affected.remove(target.getUniqueId());
        continue;
      }
      adopt(target);
    }
  }

  void restore(LivingEntity target) {
    var health = target.getAttribute(Attribute.MAX_HEALTH);
    if (health != null && health.getModifier(LOSS) != null) health.removeModifier(LOSS);
    for (NamespacedKey key : List.of(UNTIL, EPOCH)) target.getPersistentDataContainer().remove(key);
    affected.remove(target.getUniqueId());
  }

  private static void clamp(LivingEntity target) {
    var health = target.getAttribute(Attribute.MAX_HEALTH);
    if (!target.isDead() && health != null && target.getHealth() > health.getValue())
      target.setHealth(health.getValue());
  }

  void stop(UUID owner) {
    sequences.remove(owner);
    shots.removeIf(
        shot -> {
          if (!shot.sequence.owner.getUniqueId().equals(owner)) return false;
          shot.display.remove();
          return true;
        });
  }

  void purge() {
    shutdown();
    plugin
        .getConfig()
        .set("barrage-purge-epoch", plugin.getConfig().getLong("barrage-purge-epoch", 0) + 1);
    plugin.saveConfig();
    for (World world : plugin.getServer().getWorlds())
      for (Entity entity : world.getEntities())
        if (entity instanceof LivingEntity living) restore(living);
  }

  void shutdown() {
    for (Shot shot : shots) shot.display.remove();
    shots.clear();
    sequences.clear();
  }
}
