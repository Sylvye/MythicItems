package com.mythicitems;

import java.util.*;
import java.util.function.BiPredicate;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.*;
import org.bukkit.util.Vector;

/** Zephyr's transient movement sequences; cooldowns remain in the shared artifact state. */
@SuppressWarnings("deprecation")
final class ZephyrSoul implements Listener {
  static final NamespacedKey WIND = new NamespacedKey("mythicitems", "zephyr_wind"),
      LOCK = new NamespacedKey("mythicitems", "zephyr_wind_until"),
      EPOCH = new NamespacedKey("mythicitems", "zephyr_wind_epoch"),
      HOVER_GRAVITY = new NamespacedKey("mythicitems", "zephyr_hover_gravity");
  private static final Particle.DustOptions BLUE =
      new Particle.DustOptions(Color.fromRGB(185, 215, 255), 1);
  private static final Particle.DustOptions LAVENDER =
      new Particle.DustOptions(Color.fromRGB(193, 179, 255), 1);
  private final MythicItemsPlugin plugin;
  private final BiPredicate<Player, LivingEntity> eligible;
  private final Map<UUID, Bounce> bounces = new HashMap<>();
  private final Map<UUID, Landing> landings = new HashMap<>();
  private final Map<UUID, Lacerate> casts = new HashMap<>();
  private final Map<UUID, Hold> locks = new HashMap<>();
  private final Map<UUID, EntityDamageEvent> impacts = new HashMap<>();
  private final List<Shockwave> waves = new ArrayList<>();
  private final Map<UUID, WindCooldown> windCooldowns = new HashMap<>();
  private final Set<UUID> writingWindCooldown = new HashSet<>();

  /** Count elapsed native cooldown ticks, including player ticks while the world is frozen. */
  private static final class WindCooldown {
    int previous, observed;
    long deadline;

    WindCooldown(int previous) {
      this.previous = previous;
      observed = previous;
    }

    void observe(int remaining) {
      previous = Math.max(0, previous - Math.max(0, observed - remaining));
      observed = remaining;
    }
  }

  private record Shockwave(Location origin, double radius, long start) {}

  private record BounceTuning(
      double forward,
      double upward,
      int rebounds,
      long duration,
      double radius,
      double knockback,
      double landingUpward,
      double stompHorizontal,
      double stompDownward,
      long windLock,
      double heightCap,
      double minScale,
      double maxScale,
      double edge) {}

  private static final class Hold {
    final LivingEntity target;
    final Location base;
    final Map<UUID, Double> owners = new HashMap<>();
    Location anchor;
    double achieved;

    Hold(LivingEntity target) {
      this.target = target;
      base = target.getLocation();
      anchor = base.clone();
    }
  }

  private static final class Landing {
    final Player owner;
    final UUID artifact;
    final World world;
    boolean airborne;

    Landing(Player owner, UUID artifact) {
      this.owner = owner;
      this.artifact = artifact;
      world = owner.getWorld();
      airborne = !owner.isOnGround();
    }
  }

  private static final class Bounce {
    final Landing landing;
    final BounceTuning tuning;
    final long start;
    int remaining;
    boolean airborne, stomp;
    Location previous, contact;
    double peak, drop;

    Bounce(Landing landing, BounceTuning tuning, long start) {
      this.landing = landing;
      this.tuning = tuning;
      this.start = start;
      remaining = tuning.rebounds;
    }
  }

  private static final class Lacerate {
    final Player owner;
    final UUID artifact;
    final World world;
    final long start, interval;
    final int count, slowLevel, slowTicks;
    final double damage, launch;
    final double liftHeight;
    final List<LivingEntity> targets;
    final Set<UUID> hit = new HashSet<>();
    int fired;

    Lacerate(
        Player owner,
        UUID artifact,
        long start,
        long interval,
        int count,
        double damage,
        double launch,
        int slowLevel,
        int slowTicks,
        List<LivingEntity> targets,
        double liftHeight) {
      this.owner = owner;
      this.artifact = artifact;
      world = owner.getWorld();
      this.start = start;
      this.interval = interval;
      this.count = count;
      this.damage = damage;
      this.launch = launch;
      this.slowLevel = slowLevel;
      this.slowTicks = slowTicks;
      this.targets = targets;
      this.liftHeight = liftHeight;
    }
  }

  ZephyrSoul(MythicItemsPlugin plugin, BiPredicate<Player, LivingEntity> eligible) {
    this.plugin = plugin;
    this.eligible = eligible;
    for (World world : plugin.getServer().getWorlds())
      for (LivingEntity entity : world.getLivingEntities()) adopt(entity);
  }

  private double v(String key) {
    return plugin.settings.value(MythicType.ZEPHYR, key);
  }

  private long now() {
    return plugin.store.gameTick;
  }

  private boolean valid(Player owner, UUID artifact, World world) {
    var a = plugin.store.artifacts.get(artifact);
    return owner.isOnline()
        && !owner.isDead()
        && owner.getWorld().equals(world)
        && a != null
        && a.type == MythicType.ZEPHYR
        && owner.getUniqueId().equals(a.holder)
        && plugin.protection.eligible(owner, a)
        && plugin.settings.active(MythicType.ZEPHYR)
        && owner.hasPermission("mythicitems.use")
        && Arrays.stream(owner.getInventory().getContents())
            .anyMatch(i -> artifact.equals(Items.id(i)));
  }

  boolean busy(Player owner) {
    return bounces.containsKey(owner.getUniqueId()) || casts.containsKey(owner.getUniqueId());
  }

  boolean start(Player owner, StateStore.Artifact artifact, boolean lacerate) {
    if (busy(owner) || !valid(owner, artifact.id, owner.getWorld())) return false;
    if (lacerate) {
      double radius = v("lacerate-radius");
      var targets = targets(owner, radius);
      var cast =
          new Lacerate(
              owner,
              artifact.id,
              now(),
              Math.max(1, StateStore.ticks(v("lacerate-interval"))),
              (int) v("lacerate-hits"),
              v("lacerate-damage"),
              v("lacerate-launch"),
              (int) v("lacerate-slow-level"),
              (int) StateStore.ticks(v("lacerate-slow-time")),
              targets,
              v("lacerate-lift-height"));
      casts.put(owner.getUniqueId(), cast);
      ring(owner.getLocation(), radius, 40);
      sound(owner.getLocation(), "minecraft:entity.breeze.shoot", 1, .65f);
      pulse(cast);
    } else {
      var tuning =
          new BounceTuning(
              v("forward"),
              v("upward"),
              (int) v("rebounds"),
              StateStore.ticks(v("duration")),
              v("radius"),
              v("knockback"),
              v("landing-upward"),
              v("stomp-horizontal"),
              v("stomp-downward"),
              StateStore.ticks(v("wind-lock-time")),
              v("height-cap"),
              v("height-min-scale"),
              v("height-max-scale"),
              v("edge-strength"));
      var landing = new Landing(owner, artifact.id);
      landings.put(owner.getUniqueId(), landing);
      var bounce = new Bounce(landing, tuning, now());
      bounces.put(owner.getUniqueId(), bounce);
      launch(bounce);
    }
    return true;
  }

  private List<LivingEntity> targets(Player owner, double radius) {
    return targets(owner, owner.getLocation(), radius);
  }

  private List<LivingEntity> targets(Player owner, Location origin, double radius) {
    return new ArrayList<>(
        owner.getWorld().getNearbyLivingEntities(origin, radius + 1e-6).stream()
            .filter(t -> t.getLocation().distanceSquared(origin) <= radius * radius)
            .filter(t -> eligible.test(owner, t) && owner.hasLineOfSight(t))
            .toList());
  }

  private void launch(Bounce bounce) {
    Player owner = bounce.landing.owner;
    bounce.previous = owner.getLocation();
    bounce.peak = bounce.previous.getY();
    bounce.contact = null;
    bounce.airborne = false;
    bounce.landing.airborne = false;
    double yaw = Math.toRadians(owner.getLocation().getYaw());
    Vector direction = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
    plugin.nativeBridge.portalLaunch(
        owner, direction.normalize().multiply(bounce.tuning.forward).setY(bounce.tuning.upward));
    sound(owner.getLocation(), "minecraft:entity.breeze.jump", 1, 1.1f);
    gust(owner.getLocation());
  }

  void tick() {
    restoreWind();
    for (var wave : waves)
      if (now() % 2 == 0 || now() - wave.start >= 8)
        ring(wave.origin, wave.radius * Math.min(1, (now() - wave.start + 1) / 8d), 24);
    waves.removeIf(w -> now() - w.start >= 8);
    for (var entry : List.copyOf(bounces.entrySet())) {
      Bounce b = entry.getValue();
      Player owner = b.landing.owner;
      if (!valid(owner, b.landing.artifact, b.landing.world)) {
        depart(owner.getUniqueId());
        continue;
      }
      if (now() - b.start >= b.tuning.duration) {
        bounces.remove(entry.getKey());
        continue;
      }
      observe(b, b.previous, owner.getLocation());
      if (b.contact == null) {
        if (!b.stomp && now() % 3 == 0)
          owner
              .getWorld()
              .spawnParticle(
                  Particle.DUST, owner.getLocation().add(0, .3, 0), 4, .3, .3, .3, 0, BLUE);
      } else {
        burst(b);
        if (b.stomp || b.remaining-- <= 0) {
          bounces.remove(entry.getKey());
          landings.remove(entry.getKey());
        } else {
          launch(b);
        }
      }
    }
    for (var entry : List.copyOf(landings.entrySet())) {
      Landing landing = entry.getValue();
      if (!valid(landing.owner, landing.artifact, landing.world)) landings.remove(entry.getKey());
      else if (!plugin.nativeBridge.supported(landing.owner, landing.owner.getLocation()))
        landing.airborne = true;
      else if (!bounces.containsKey(entry.getKey()) && landing.airborne)
        landings.remove(entry.getKey());
    }
    for (var cast : List.copyOf(casts.values())) {
      if (!valid(cast.owner, cast.artifact, cast.world)) {
        stopCast(cast, false);
        continue;
      }
      cast.targets.removeIf(
          target -> {
            boolean invalid =
                !target.isValid()
                    || target.isDead()
                    || !target.getWorld().equals(cast.world)
                    || !eligible.test(cast.owner, target);
            if (invalid) unlock(target.getUniqueId(), cast.owner.getUniqueId());
            return invalid;
          });
      if (cast.fired < cast.count && now() >= cast.start + cast.fired * cast.interval) pulse(cast);
      if (now() >= cast.start + cast.count * cast.interval) stopCast(cast, true);
    }
    tickHolds();
  }

  private void observe(Bounce b, Location from, Location to) {
    if (b.contact != null || from == null || !b.landing.world.equals(to.getWorld())) return;
    Player owner = b.landing.owner;
    b.peak = Math.max(b.peak, Math.max(from.getY(), to.getY()));
    boolean support = plugin.nativeBridge.supported(owner, to);
    if (!support || !plugin.nativeBridge.supported(owner, from)) {
      b.airborne = true;
      b.landing.airborne = true;
    }
    if (b.airborne && support && to.getY() <= from.getY() + 1e-7) {
      b.contact = to.clone();
      b.drop = Math.max(0, b.peak - to.getY());
    }
    b.previous = to.clone();
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void bounceMove(PlayerMoveEvent event) {
    if (event instanceof PlayerTeleportEvent || event.getTo() == null) return;
    var bounce = bounces.get(event.getPlayer().getUniqueId());
    if (bounce != null) observe(bounce, event.getFrom(), event.getTo());
  }

  static double heightScale(double height, double cap, double minimum, double maximum) {
    return minimum + (maximum - minimum) * Math.min(1, Math.max(0, height / cap));
  }

  static double distanceScale(double distance, double radius, double edge) {
    return 1 - (1 - edge) * Math.min(1, Math.max(0, distance / radius));
  }

  private void burst(Bounce b) {
    Player owner = b.landing.owner;
    Location at = b.contact;
    double height = heightScale(b.drop, b.tuning.heightCap, b.tuning.minScale, b.tuning.maxScale);
    double radius = b.tuning.radius * height;
    waves.add(new Shockwave(at.clone(), radius, now()));
    gust(at);
    sound(at, "minecraft:entity.wind_charge.wind_burst", 1.2f, .8f);
    for (LivingEntity target : targets(owner, at, radius)) {
      double strength =
          height * distanceScale(target.getLocation().distance(at), radius, b.tuning.edge);
      Vector away = target.getLocation().toVector().subtract(at.toVector()).setY(0);
      if (away.lengthSquared() < 1e-8) away = new Vector(0, 0, 1);
      target.setVelocity(
          away.normalize()
              .multiply(b.tuning.knockback * strength)
              .setY(b.tuning.landingUpward * strength));
      if (target instanceof Player player) lockWind(player, b.tuning.windLock);
    }
  }

  private void pulse(Lacerate cast) {
    cast.fired++;
    for (LivingEntity target : List.copyOf(cast.targets)) {
      if (casts.get(cast.owner.getUniqueId()) != cast
          || !valid(cast.owner, cast.artifact, cast.world)) return;
      if (!target.isValid()
          || target.isDead()
          || !target.getWorld().equals(cast.world)
          || !eligible.test(cast.owner, target)) continue;
      EntityDamageEvent event;
      impacts.put(target.getUniqueId(), null);
      try {
        plugin.deaths.damage(
            cast.owner,
            target,
            MythicAttack.LACERATE,
            () -> plugin.combat.normalPulse(cast.owner, target, cast.damage));
        event = impacts.get(target.getUniqueId());
      } finally {
        impacts.remove(target.getUniqueId());
      }
      if (event == null || event.isCancelled()) continue;
      boolean landed = plugin.combat.landed(event);
      boolean blocked = !landed && event.getDamage(EntityDamageEvent.DamageModifier.BLOCKING) < 0;
      if (!landed && !blocked) continue;
      target.getWorld().spawnParticle(
          Particle.SWEEP_ATTACK, target.getLocation().add(0, target.getHeight() * .5, 0), 1);
      if (target.isDead()
          || !cast.targets.contains(target)
          || casts.get(cast.owner.getUniqueId()) != cast
          || !valid(cast.owner, cast.artifact, cast.world)
          || !target.getWorld().equals(cast.world)
          || !eligible.test(cast.owner, target)) continue;
      if (blocked) {
        plugin.nativeBridge.disableShield(cast.owner, target);
        continue;
      }
      cast.hit.add(target.getUniqueId());
      hold(cast, target);
      Location at = target.getLocation().add(0, target.getHeight() * .5, 0);
      slash(at, cast.fired);
      sound(at, "minecraft:entity.breeze.hurt", .65f, 1.6f);
    }
  }

  private void stopCast(Lacerate cast, boolean finish) {
    if (!casts.remove(cast.owner.getUniqueId(), cast)) return;
    Vector origin = cast.owner.getLocation().toVector();
    for (LivingEntity target : List.copyOf(cast.targets)) {
      unlock(target.getUniqueId(), cast.owner.getUniqueId());
      if (finish
          && cast.hit.contains(target.getUniqueId())
          && target.isValid()
          && !target.isDead()
          && target.getWorld().equals(cast.world)
          && eligible.test(cast.owner, target)) {
        Location at = target.getLocation();
        if (!locks.containsKey(target.getUniqueId())) {
          Vector away = at.toVector().subtract(origin).setY(0);
          if (away.lengthSquared() > 1e-8) away.normalize().multiply(cast.launch);
          else away.zero();
          target.setVelocity(away.setY(cast.launch));
        }
        target.addPotionEffect(
            new PotionEffect(PotionEffectType.SLOWNESS, cast.slowTicks, cast.slowLevel - 1));
        gust(at);
        sound(at, "minecraft:entity.breeze.wind_burst", 1, 1.2f);
      }
    }
  }

  private void unlock(UUID target, UUID owner) {
    var held = locks.get(target);
    if (held != null) {
      held.owners.remove(owner);
      if (held.owners.isEmpty()) release(target);
    }
  }

  private void hold(Lacerate cast, LivingEntity target) {
    if (!(target instanceof Player) && cast.liftHeight <= 0) return;
    Hold held = locks.get(target.getUniqueId());
    if (held == null) {
      adopt(target);
      if (target.isInsideVehicle()) target.leaveVehicle();
      held = new Hold(target);
      target
          .getPersistentDataContainer()
          .set(HOVER_GRAVITY, PersistentDataType.BYTE, (byte) (target.hasGravity() ? 1 : 0));
      target.setGravity(false);
      locks.put(target.getUniqueId(), held);
    }
    UUID owner = cast.owner.getUniqueId();
    double next = held.owners.getOrDefault(owner, 0d) + cast.liftHeight / cast.count;
    if (next > held.achieved) {
      held.anchor = plugin.nativeBridge.lift(target, held.base.getY() + next).clone();
      held.achieved = Math.max(held.achieved, held.anchor.getY() - held.base.getY());
    }
    // Hits against a ceiling do not bank motion for later.
    held.owners.put(owner, Math.min(next, held.achieved));
    Vector velocity = target.getVelocity();
    target.setVelocity(target instanceof Player ? new Vector() : velocity.setY(0));
  }

  private void tickHolds() {
    for (Hold held : List.copyOf(locks.values())) {
      LivingEntity target = held.target;
      if (!target.isValid() || target.isDead() || !target.getWorld().equals(held.base.getWorld())) {
        depart(target.getUniqueId());
        continue;
      }
      Location actual = plugin.nativeBridge.lift(target, held.anchor.getY());
      held.anchor = actual.clone();
      Vector velocity = target.getVelocity();
      target.setVelocity(target instanceof Player ? new Vector() : velocity.setY(0));
    }
  }

  private void release(UUID id) {
    Hold held = locks.remove(id);
    if (held != null) restoreGravity(held.target);
  }

  private void restoreGravity(LivingEntity entity) {
    var data = entity.getPersistentDataContainer();
    Byte previous = data.get(HOVER_GRAVITY, PersistentDataType.BYTE);
    if (previous == null) return;
    if (!entity.hasGravity()) entity.setGravity(previous != 0);
    data.remove(HOVER_GRAVITY);
  }

  void adopt(LivingEntity entity) {
    if (!locks.containsKey(entity.getUniqueId())) restoreGravity(entity);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void mobMove(io.papermc.paper.event.entity.EntityMoveEvent event) {
    Hold held = locks.get(event.getEntity().getUniqueId());
    if (held == null) return;
    Location actual = plugin.nativeBridge.lift(held.target, held.anchor.getY());
    Location to = event.getTo().clone();
    to.setY(actual.getY());
    event.setTo(to);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void move(PlayerMoveEvent event) {
    var held = locks.get(event.getPlayer().getUniqueId());
    if (held == null || event instanceof PlayerTeleportEvent || event.getTo() == null) return;
    Location anchor = held.anchor.clone();
    Location to = event.getTo();
    if (to.getX() == anchor.getX() && to.getY() == anchor.getY() && to.getZ() == anchor.getZ())
      return;
    anchor.setYaw(event.getTo().getYaw());
    anchor.setPitch(event.getTo().getPitch());
    // setTo triggers a PLUGIN teleport and our departure cleanup. Cancellation instead
    // rolls back internally, without a teleport event, and retains the requested look.
    event.setFrom(anchor);
    event.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void velocity(PlayerVelocityEvent event) {
    if (locks.containsKey(event.getPlayer().getUniqueId())) event.setVelocity(new Vector());
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void knockback(io.papermc.paper.event.entity.EntityKnockbackEvent event) {
    if (event.getEntity() instanceof Player
        && (locks.containsKey(event.getEntity().getUniqueId())
            || impacts.containsKey(event.getEntity().getUniqueId()))) event.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void damage(EntityDamageByEntityEvent event) {
    if (impacts.containsKey(event.getEntity().getUniqueId()) && plugin.combat.abilityHit(event))
      impacts.put(event.getEntity().getUniqueId(), event);
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void windImpulse(EntityKnockbackByEntityEvent event) {
    // On the pinned Paper build, this source event retains the exploding charge;
    // the modern event identifies its attacker instead, losing the projectile's tag.
    if (event.getCause() != EntityKnockbackEvent.KnockbackCause.EXPLOSION
        || !(event.getSourceEntity() instanceof WindCharge charge)) return;
    double factor =
        charge.getPersistentDataContainer().getOrDefault(WIND, PersistentDataType.DOUBLE, 1d);
    if (!Double.isFinite(factor) || factor <= 1) return;
    Vector velocity = event.getEntity().getVelocity();
    Vector impulse = event.getFinalKnockback().subtract(velocity);
    event.setFinalKnockback(velocity.add(impulse.multiply(factor)));
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void fall(EntityDamageEvent event) {
    if (event.getCause() == EntityDamageEvent.DamageCause.FALL
        && event.getEntity() instanceof Player owner) {
      Landing landing = landings.get(owner.getUniqueId());
      // Cancel landing damage without erasing the airborne counter used by vanilla maces.
      if (landing != null && valid(owner, landing.artifact, landing.world))
        event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void sneak(PlayerToggleSneakEvent event) {
    Bounce b = bounces.get(event.getPlayer().getUniqueId());
    if (b == null || b.stomp || !event.isSneaking() || event.getPlayer().isOnGround()) return;
    b.stomp = true;
    b.remaining = 0;
    Vector velocity = event.getPlayer().getVelocity().multiply(b.tuning.stompHorizontal);
    event.getPlayer().setVelocity(velocity.setY(-b.tuning.stompDownward));
    sound(event.getPlayer().getLocation(), "minecraft:entity.breeze.slide", 1, .7f);
  }

  private long epoch() {
    return plugin.getConfig().getLong("zephyr-purge-epoch", 0);
  }

  void lockWind(Player player, long ticks) {
    long until = now() + ticks;
    var data = player.getPersistentDataContainer();
    if (data.getOrDefault(EPOCH, PersistentDataType.LONG, -1L) == epoch())
      until = Math.max(until, data.getOrDefault(LOCK, PersistentDataType.LONG, 0L));
    data.set(LOCK, PersistentDataType.LONG, until);
    data.set(EPOCH, PersistentDataType.LONG, epoch());
    syncWind(player);
  }

  boolean windLocked(Player player) {
    var data = player.getPersistentDataContainer();
    if (!plugin.settings.on(MythicType.ZEPHYR, "enabled")
        || data.getOrDefault(EPOCH, PersistentDataType.LONG, -1L) != epoch()
        || data.getOrDefault(LOCK, PersistentDataType.LONG, 0L) <= now()) {
      clearWind(player);
      return false;
    }
    return true;
  }

  private void clearWind(Player player) {
    plugin.nativeBridge.windOverlay(player, false);
    restoreWindCooldown(player);
    player.getPersistentDataContainer().remove(LOCK);
    player.getPersistentDataContainer().remove(EPOCH);
  }

  void restoreWind() {
    for (Player player : plugin.getServer().getOnlinePlayers())
      if (player.getPersistentDataContainer().has(LOCK)
          || windCooldowns.containsKey(player.getUniqueId())) syncWind(player);
  }

  private void syncWind(Player player) {
    if (!windLocked(player)) return;
    plugin.nativeBridge.windOverlay(player, true);
    long deadline = player.getPersistentDataContainer().get(LOCK, PersistentDataType.LONG);
    int remaining =
        (int)
            Math.min(Integer.MAX_VALUE, deadline - now());
    int current = player.getCooldown(Material.WIND_CHARGE);
    var id = player.getUniqueId();
    var layer = windCooldowns.get(id);
    if (layer != null && current > layer.observed) {
      windCooldowns.remove(id); // A native caller replaced the cooldown without a Paper event.
      layer = null;
    }
    boolean fresh = layer == null;
    if (fresh) {
      if (current >= remaining) return; // Never shorten a foreign cooldown.
      layer = new WindCooldown(current);
      windCooldowns.put(id, layer);
    } else layer.observe(current);
    int desired = Math.max(remaining, layer.previous);
    // The player cooldown and the world clock can tick on opposite sides of this callback.
    if (current != desired && (fresh || layer.deadline != deadline || Math.abs(current - desired) > 1)) {
      setWindCooldown(player, desired);
      int applied = player.getCooldown(Material.WIND_CHARGE);
      if (applied > desired || fresh && applied == current) windCooldowns.remove(id);
      else layer.observed = applied;
    }
    layer.deadline = deadline;
  }

  private void setWindCooldown(Player player, int ticks) {
    writingWindCooldown.add(player.getUniqueId());
    try {
      player.setCooldown(Material.WIND_CHARGE, ticks);
    } finally {
      writingWindCooldown.remove(player.getUniqueId());
    }
  }

  private void restoreWindCooldown(Player player) {
    var layer = windCooldowns.remove(player.getUniqueId());
    if (layer == null) return;
    int current = player.getCooldown(Material.WIND_CHARGE);
    if (current > layer.observed) return;
    layer.observe(current);
    if (current != layer.previous) setWindCooldown(player, layer.previous);
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void foreignCooldown(io.papermc.paper.event.player.PlayerItemGroupCooldownEvent event) {
    if (event.getCooldownGroup().equals(NamespacedKey.minecraft("wind_charge"))
        && !writingWindCooldown.contains(event.getPlayer().getUniqueId()))
      windCooldowns.remove(event.getPlayer().getUniqueId());
  }

  private boolean denyWind(Player player) {
    if (!windLocked(player)) return false;
    player.sendActionBar(Component.text("Wind charges disabled", MythicType.ZEPHYR.color));
    return true;
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void windUse(PlayerInteractEvent event) {
    if (event.getAction() != Action.RIGHT_CLICK_AIR
        && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
    if (event.getItem() != null
        && event.getItem().getType() == Material.WIND_CHARGE
        && denyWind(event.getPlayer())) {
      event.setUseItemInHand(Event.Result.DENY);
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void playerWindLaunch(
      com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent event) {
    if (event.getProjectile() instanceof WindCharge && denyWind(event.getPlayer())) {
      event.setShouldConsume(false);
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void pearlLaunch(com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent event) {
    if (event.getProjectile() instanceof EnderPearl
        && locks.containsKey(event.getPlayer().getUniqueId())) {
      event.setShouldConsume(false);
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void windLaunch(ProjectileLaunchEvent event) {
    if (event.getEntity() instanceof WindCharge charge
        && charge.getShooter() instanceof Player player
        && denyWind(player)) event.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void tagWind(ProjectileLaunchEvent event) {
    if (!(event.getEntity() instanceof WindCharge charge)
        || !(charge.getShooter() instanceof Player player)) return;
    var artifact = plugin.protection.inventory(player);
    if (artifact != null
        && artifact.type == MythicType.ZEPHYR
        && plugin.protection.eligible(player, artifact)
        && plugin.settings.passive(MythicType.ZEPHYR)
        && player.hasPermission("mythicitems.use"))
      charge
          .getPersistentDataContainer()
          .set(WIND, PersistentDataType.DOUBLE, v("wind-multiplier"));
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void pearlTeleport(PlayerTeleportEvent event) {
    if (event.getCause() == PlayerTeleportEvent.TeleportCause.ENDER_PEARL
        && locks.containsKey(event.getPlayer().getUniqueId())) event.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void teleport(PlayerTeleportEvent event) {
    depart(event.getPlayer().getUniqueId());
  }

  @EventHandler
  public void world(PlayerChangedWorldEvent event) {
    depart(event.getPlayer().getUniqueId());
  }

  @EventHandler
  public void quit(PlayerQuitEvent event) {
    plugin.nativeBridge.windOverlay(event.getPlayer(), false);
    restoreWindCooldown(event.getPlayer());
    depart(event.getPlayer().getUniqueId());
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void join(PlayerJoinEvent event) {
    adopt(event.getPlayer());
    syncWind(event.getPlayer());
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void entityTeleport(EntityTeleportEvent event) {
    depart(event.getEntity().getUniqueId());
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void unload(ChunkUnloadEvent event) {
    for (Entity entity : event.getChunk().getEntities())
      if (locks.containsKey(entity.getUniqueId())) depart(entity.getUniqueId());
  }

  @EventHandler
  public void unloadEntities(EntitiesUnloadEvent event) {
    for (Entity entity : event.getEntities())
      if (locks.containsKey(entity.getUniqueId())) depart(entity.getUniqueId());
  }

  @EventHandler
  public void load(EntitiesLoadEvent event) {
    for (Entity entity : event.getEntities())
      if (entity instanceof LivingEntity living) adopt(living);
  }

  @EventHandler
  public void entityDeath(EntityDeathEvent event) {
    depart(event.getEntity().getUniqueId());
  }

  @EventHandler
  public void death(PlayerDeathEvent event) {
    depart(event.getEntity().getUniqueId());
    clearWind(event.getEntity());
  }

  private void depart(UUID id) {
    bounces.remove(id);
    landings.remove(id);
    var cast = casts.get(id);
    if (cast != null) stopCast(cast, false);
    for (var other : casts.values()) other.targets.removeIf(t -> t.getUniqueId().equals(id));
    release(id);
  }

  void clear() {
    for (Player player : plugin.getServer().getOnlinePlayers()) {
      plugin.nativeBridge.windOverlay(player, false);
      restoreWindCooldown(player);
    }
    bounces.clear();
    landings.clear();
    casts.clear();
    for (var id : List.copyOf(locks.keySet())) release(id);
    impacts.clear();
    waves.clear();
  }

  void purge() {
    clear();
    plugin.getConfig().set("zephyr-purge-epoch", epoch() + 1);
    plugin.saveConfig();
    for (Player player : plugin.getServer().getOnlinePlayers()) clearWind(player);
  }

  void chargeFeedback(Player owner, boolean lacerate, double progress) {
    Location at = owner.getLocation().add(0, .2 + Math.min(1, progress), 0);
    ring(at, .6 + progress * .4, 8);
    if (lacerate) ring(owner.getLocation(), v("lacerate-radius"), 32);
  }

  private void ring(Location at, double radius, int count) {
    for (int i = 0; i < count; i++) {
      double angle = 2 * Math.PI * i / count + now() * .12;
      at.getWorld()
          .spawnParticle(
              Particle.DUST,
              at.clone().add(Math.cos(angle) * radius, .15, Math.sin(angle) * radius),
              1,
              0,
              0,
              0,
              0,
              i % 2 == 0 ? BLUE : LAVENDER);
    }
  }

  private void gust(Location at) {
    at.getWorld().spawnParticle(Particle.GUST, at.clone().add(0, .4, 0), 3, .4, .2, .4, 0);
  }

  private void slash(Location at, int pulse) {
    for (int i = 0; i < 12; i++) {
      double t = (i - 5.5) / 8;
      at.getWorld()
          .spawnParticle(
              Particle.DUST,
              at.clone().add(t, t * (pulse % 2 == 0 ? 1 : -1), Math.sin(t * 3) * .3),
              1,
              0,
              0,
              0,
              0,
              i % 2 == 0 ? BLUE : LAVENDER);
    }
  }

  private void sound(Location at, String sound, float volume, float pitch) {
    at.getWorld().playSound(at, sound, SoundCategory.PLAYERS, volume, pitch);
  }
}
