package com.mythicitems;

import io.papermc.paper.event.entity.EntityEffectTickEvent;
import java.util.*;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.*;
import org.bukkit.attribute.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.*;
import org.bukkit.util.*;
import org.bukkit.util.Vector;
import org.joml.Matrix4f;

/**
 * Angel curse and flight effects use the same authoritative identities and game clock as mythics.
 */
final class AngelHearts implements Listener {
  static final int REVIVAL_COOLDOWN_TICKS = 10 * 60 * 20;
  private static final NamespacedKey HEALTH = new NamespacedKey("mythicitems", "holy_health");
  private static final NamespacedKey VISUAL = new NamespacedKey("mythicitems", "holy_visual");
  private static final NamespacedKey ABSORPTION =
      new NamespacedKey("mythicitems", "holy_absorption");
  private static final Set<PotionEffectType> SHARED =
      Set.of(
          PotionEffectType.ABSORPTION,
          PotionEffectType.STRENGTH,
          PotionEffectType.SPEED,
          PotionEffectType.REGENERATION,
          PotionEffectType.INVISIBILITY,
          PotionEffectType.WATER_BREATHING,
          PotionEffectType.JUMP_BOOST,
          PotionEffectType.NIGHT_VISION,
          PotionEffectType.RESISTANCE);
  private static final Particle.DustOptions GOLD =
      new Particle.DustOptions(Color.fromRGB(0xffcf54), 1.2f);
  private final MythicItemsPlugin plugin;
  private final Map<UUID, BossBar> powerBars = new HashMap<>();
  private final Map<UUID, Map<PotionEffectType, OwnedEffect>> owned = new HashMap<>();
  private final Map<UUID, Long> instantHealing = new HashMap<>();
  private final Map<EntityDamageByEntityEvent, StateStore.Artifact> criticals =
      new IdentityHashMap<>();
  private final Map<UUID, Flight> flights = new HashMap<>();
  private final Map<UUID, LandingProtection> safeLandings = new HashMap<>();

  private static final class LandingProtection {
    final long start;
    boolean airborne;

    LandingProtection(long start, boolean airborne) {
      this.start = start;
      this.airborne = airborne;
    }
  }

  private final List<Flame> flames = new ArrayList<>();
  private final List<Judgment> judgments = new ArrayList<>();
  private final List<Pool> pools = new ArrayList<>();
  private final Map<UUID, InstantApplication> instantApplications = new HashMap<>();
  private final Map<UUID, Boolean> sneakInput = new HashMap<>();
  private final Map<UUID, Long> sneakReleased = new HashMap<>();
  private long nextFirePulse;
  private final Map<UUID, PoolHealing> poolHealing = new HashMap<>();

  private record PoolHealing(Pool pool, long tick) {}

  private record InstantApplication(boolean shareable, long end) {}

  private record Pool(
      UUID artifact, UUID owner, AreaEffectCloud cloud, double radius, long start, long end) {
    double radius(long tick) {
      return radius * Math.max(0, (end - tick) / (double) (end - start));
    }
  }

  private final Deque<DamageContext> damageContexts = new ArrayDeque<>();

  private record DamageContext(Player owner, LivingEntity target, boolean customKnockback) {}

  private boolean sharing;

  private record OwnedEffect(PotionEffect applied, PotionEffect previous, long appliedAt) {}

  private static final class Flight {
    final UUID artifact;
    final double damage;
    final long end;
    final Set<UUID> hit = new HashSet<>();
    final Set<String> cells = new HashSet<>();
    Location previous;

    Flight(StateStore.Artifact a, Location from, double damage, long end) {
      artifact = a.id;
      previous = from;
      this.damage = damage;
      this.end = end;
    }
  }

  private enum FlameSource { FLIGHT, REVIVAL }

  private record Flame(
      UUID artifact, UUID owner, Location location, BoundingBox box, long end,
      boolean ground, FlameSource source) {}

  private static final class Judgment {
    final UUID artifact, owner;
    final Location center;
    final double radius;
    final long start;
    final ItemDisplay sword;
    boolean impacted;

    Judgment(
        StateStore.Artifact a,
        Player p,
        Location center,
        double radius,
        long start,
        ItemDisplay sword) {
      artifact = a.id;
      owner = p.getUniqueId();
      this.center = center;
      this.radius = radius;
      this.start = start;
      this.sword = sword;
    }

    void remove() {
      sword.remove();
    }
  }

  AngelHearts(MythicItemsPlugin plugin) {
    this.plugin = plugin;
  }

  private long now() {
    return plugin.store.gameTick;
  }

  private double v(String key) {
    return plugin.settings.value(MythicType.SERAPH, key);
  }

  private StateStore.Artifact angel(Player p) {
    var a = plugin.protection.bound(p);
    return a != null
            && a.type.angel()
            && plugin.protection.eligible(p, a)
            && plugin.settings.passive(a.type)
        ? a
        : null;
  }

  private boolean active(Player p, StateStore.Artifact a) {
    return p != null
        && p.isOnline()
        && !p.isDead()
        && a != null
        && a.type == MythicType.SERAPH
        && p.getUniqueId().equals(a.holder)
        && plugin.protection.bound(p) == a
        && plugin.protection.eligible(p, a)
        && plugin.settings.active(a.type)
        && p.hasPermission("mythicitems.use");
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void impactKnockback(io.papermc.paper.event.entity.EntityKnockbackEvent event) {
    if (damageContexts.stream()
        .anyMatch(c -> c.customKnockback && c.target.equals(event.getEntity())))
      event.setCancelled(true);
  }

  boolean abilityHit(EntityDamageByEntityEvent event) {
    return damageContexts.stream()
        .anyMatch(c -> c.owner.equals(event.getDamager()) && c.target.equals(event.getEntity()));
  }

  private void damage(Player owner, LivingEntity target, double amount, boolean trueDamage) {
    damageContexts.push(new DamageContext(owner, target, !trueDamage));
    try {
      plugin.deaths.damage(owner, target,
          trueDamage ? MythicAttack.HOLY_FIRE : MythicAttack.JUDGMENT, () -> {
            if (trueDamage) plugin.nativeBridge.trueDamage(owner, target, amount);
            else plugin.nativeBridge.guardianDamage(owner, target, amount, 2);
          });
    } finally {
      damageContexts.pop();
    }
  }

  void tick() {
    tickLandings();
    for (Player p : plugin.getServer().getOnlinePlayers()) {
      tickRevival(p);
      loadAbsorption(p);
      var a = angel(p);
      if (a == null) {
        clear(p);
        continue;
      }
      if (p.isDead()) {
        stopActions(p.getUniqueId());
        hidePower(p);
        continue;
      }
      if (a.type == MythicType.SERAPH) {
        a.holyPower = Math.min(v("power-cap"), a.holyPower);
        if (a.holyPower < v("power-cap")) {
          if (++a.holyRecoveryTicks >= 20) {
            a.holyRecoveryTicks = 0;
            a.holyPower = Math.min(v("power-cap"), a.holyPower + v("power-regen"));
            dust(p.getLocation().add(0, 1, 0), 2);
          }
        } else a.holyRecoveryTicks = 0;
        health(p, a.holyPower * v("health-per-power"));
        var bar =
            powerBars.computeIfAbsent(
                p.getUniqueId(),
                id -> {
                  var created =
                      BossBar.bossBar(
                          Items.text("Holy power", a.type.color),
                          1,
                          BossBar.Color.WHITE,
                          BossBar.Overlay.NOTCHED_10);
                  plugin.bossBars.power(p, created);
                  return created;
                });
        bar.name(
            Items.text(
                "Holy power · " + Items.format(a.holyPower) + " / " + Items.format(v("power-cap")),
                a.type.color));
        bar.progress((float) Math.max(0, Math.min(1, a.holyPower / v("power-cap"))));
      } else {
        health(p, 0);
        hidePower(p);
      }
      if (now() % 10 == 0) {
        if (plugin.settings.on(a.type, "fire-resistance"))
          ownEffect(p, PotionEffectType.FIRE_RESISTANCE, 0, 40);
        else releaseEffect(p, PotionEffectType.FIRE_RESISTANCE);
        var wither = p.getPotionEffect(PotionEffectType.WITHER);
        for (var type : List.of(PotionEffectType.WEAKNESS, PotionEffectType.SLOWNESS)) {
          if (wither == null) releaseEffect(p, type);
          else ownEffect(p, type, 0, Math.min(40, wither.isInfinite() ? 40 : wither.getDuration()));
        }
      }
      if (now() % 20 == 0
          && p.getInventory().getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING)
        p.sendActionBar(
            Items.text("Totems of Undying will not work while you are cursed.", a.type.color));
    }
    tickFlights();
    tickFlames();
    tickJudgments();
    tickPools();
    instantHealing.values().removeIf(deadline -> deadline < now());
    poolHealing.values().removeIf(healing -> healing.tick < now());
    instantApplications.values().removeIf(application -> application.end < now());
    if (now() % 10 == 0) plugin.nativeBridge.curseNames();
  }

  private void tickRevival(Player player) {
    var heart = plugin.protection.bound(player);
    if (heart == null || !heart.type.angel() || player.isDead() || heart.revivalTicksRemaining == 0)
      return;
    heart.revivalTicksRemaining--;
    if (heart.revivalTicksRemaining == 0) {
      heart.charges = 1;
      plugin.store.save();
      refreshItem(player);
    }
  }

  private void health(Player p, double bonus) {
    var attr = p.getAttribute(Attribute.MAX_HEALTH);
    if (attr == null) return;
    var old = attr.getModifier(HEALTH);
    if (old != null && old.getAmount() == bonus) return;
    if (old != null) attr.removeModifier(old);
    if (bonus > 0)
      attr.addTransientModifier(
          new AttributeModifier(HEALTH, bonus, AttributeModifier.Operation.ADD_NUMBER));
    if (!p.isDead() && p.getHealth() > attr.getValue()) p.setHealth(attr.getValue());
  }

  private static boolean matches(PotionEffect current, OwnedEffect effect, long tick) {
    if (current == null) return false;
    var expected = effect.applied;
    int remaining =
        expected.isInfinite()
            ? PotionEffect.INFINITE_DURATION
            : (int) Math.max(0, expected.getDuration() - (tick - effect.appliedAt));
    return current.getAmplifier() == expected.getAmplifier()
        && current.isAmbient() == expected.isAmbient()
        && current.hasParticles() == expected.hasParticles()
        && current.hasIcon() == expected.hasIcon()
        && (expected.isInfinite()
            ? current.isInfinite()
            : Math.abs(current.getDuration() - remaining) <= 1);
  }

  private void ownEffect(Player p, PotionEffectType type, int amplifier, int duration) {
    var effects = owned.computeIfAbsent(p.getUniqueId(), id -> new HashMap<>());
    var before = p.getPotionEffect(type);
    // Keep a stronger absorption capacity, while making the revival buffer last until depleted.
    if (type == PotionEffectType.ABSORPTION && before != null && !before.isInfinite())
      amplifier = Math.max(amplifier, before.getAmplifier());
    var previous = effects.get(type);
    if (before != null
        && (before.getAmplifier() > amplifier
            || before.getAmplifier() == amplifier
                && (before.isInfinite()
                    || duration != PotionEffect.INFINITE_DURATION
                        && before.getDuration() >= duration))) return;
    var effect = new PotionEffect(type, duration, amplifier, true, false, true);
    if (p.addPotionEffect(effect)) {
      PotionEffect saved =
          previous != null && matches(before, previous, now()) ? previous.previous : before;
      if (saved != null && previous != null && saved == previous.previous && !saved.isInfinite())
        saved =
            saved.withDuration(
                (int) Math.max(0, saved.getDuration() - (now() - previous.appliedAt)));
      effects.put(type, new OwnedEffect(effect, saved, now()));
      if (type == PotionEffectType.ABSORPTION) saveAbsorption(p, effects.get(type));
    }
  }

  private void releaseEffect(Player p, PotionEffectType type) {
    var effects = owned.get(p.getUniqueId());
    if (effects == null) return;
    var effect = effects.remove(type);
    if (type == PotionEffectType.ABSORPTION) p.getPersistentDataContainer().remove(ABSORPTION);
    if (effect != null && matches(p.getPotionEffect(type), effect, now())) {
      p.removePotionEffect(type);
      var previous = effect.previous;
      if (previous != null) {
        int duration =
            previous.isInfinite()
                ? PotionEffect.INFINITE_DURATION
                : (int) Math.max(0, previous.getDuration() - (now() - effect.appliedAt));
        if (duration != 0) p.addPotionEffect(previous.withDuration(duration));
      }
    }
    if (effects.isEmpty()) owned.remove(p.getUniqueId());
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void revival(EntityDamageEvent event) {
    if (event.isCancelled() || !(event.getEntity() instanceof Player p) || p.isDead()) return;
    var a = angel(p);
    if (a == null || a.revivalTicksRemaining > 0 || event.getFinalDamage() < p.getHealth()) return;
    a.revivalTicksRemaining = REVIVAL_COOLDOWN_TICKS;
    a.charges = 0;
    plugin.store.save();
    plugin.abilities.cancelHeartDeath(p);
    stopActions(p.getUniqueId());
    p.setHealth(Math.min(1, p.getAttribute(Attribute.MAX_HEALTH).getValue()));
    double absorption = plugin.settings.value(a.type, "absorption") * 2;
    if (absorption > 0) {
      double previousAbsorption = p.getAbsorptionAmount();
      ownEffect(
          p,
          PotionEffectType.ABSORPTION,
          (int) Math.ceil(absorption / 4) - 1,
          PotionEffect.INFINITE_DURATION);
      p.setAbsorptionAmount(Math.max(previousAbsorption, absorption));
    }
    int level = plugin.settings.integer(a.type, "regen-level");
    if (level > 0)
      ownEffect(
          p,
          PotionEffectType.REGENERATION,
          level - 1,
          (int) StateStore.ticks(plugin.settings.value(a.type, "regen-time")));
    plugin.combat.revive(event);
    plugin.nativeBridge.revivalAnimation(p, plugin.items.make(a));
    burst(p.getLocation().add(0, 1, 0), 60);
    p.getWorld().playSound(p.getLocation(), "minecraft:block.beacon.activate", 1, 1.5f);
    revivalFire(p, a);
    refreshItem(p);
  }

  private void revivalFire(Player owner, StateStore.Artifact a) {
    Location center = owner.getLocation();
    Set<String> cells = new HashSet<>();
    for (int x = center.getBlockX() - 3; x <= center.getBlockX() + 3; x++) {
      for (int z = center.getBlockZ() - 3; z <= center.getBlockZ() + 3; z++) {
        double dx = x + .5 - center.getX(), dz = z + .5 - center.getZ();
        if (dx * dx + dz * dz > 9) continue;
        Location floor = ground(new Location(center.getWorld(), x + .5, center.getY(), z + .5), 3);
        if (floor != null) ignite(owner, a, floor, cells, true, FlameSource.REVIVAL);
      }
    }
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void potion(EntityPotionEffectEvent event) {
    if (!plugin.isEnabled() || sharing || !(event.getEntity() instanceof Player p)) return;
    var a = angel(p);
    var effect = event.getNewEffect();
    if (effect != null
        && effect.getType() == PotionEffectType.INSTANT_HEALTH
        && event.getCause() != EntityPotionEffectEvent.Cause.EXPIRATION
        && (event.getAction() != EntityPotionEffectEvent.Action.CHANGED || event.isOverride()))
      instantApplications.put(
          p.getUniqueId(),
          new InstantApplication(
              !effect.isAmbient() && event.getCause() != EntityPotionEffectEvent.Cause.BEACON,
              now()
                  + Math.max(
                      2, effect.isInfinite() ? Long.MAX_VALUE - now() : effect.getDuration())));
    if (a == null
        || !plugin.settings.on(a.type, "sharing")
        || effect == null
        || effect.isAmbient()
        || event.getCause() == EntityPotionEffectEvent.Cause.BEACON
        || event.getCause() == EntityPotionEffectEvent.Cause.EXPIRATION
        || !SHARED.contains(effect.getType())
        || event.getAction() == EntityPotionEffectEvent.Action.CHANGED && !event.isOverride())
      return;
    // Wait until the original application is committed, then guard every recipient application.
    plugin
        .getServer()
        .getScheduler()
        .runTask(
            plugin,
            () -> {
              if (event.isCancelled() || !p.isOnline() || angel(p) != a || p.isDead()) return;
              var current = p.getPotionEffect(effect.getType());
              if (current == null || current.getAmplifier() != effect.getAmplifier()) return;
              int duration =
                  effect.isInfinite()
                      ? PotionEffect.INFINITE_DURATION
                      : Math.max(1, effect.getDuration() / 2);
              var shared =
                  new PotionEffect(
                      effect.getType(),
                      duration,
                      effect.getAmplifier(),
                      effect.isAmbient(),
                      effect.hasParticles(),
                      effect.hasIcon());
              sharing = true;
              try {
                for (Player other : recipients(p)) other.addPotionEffect(shared);
              } finally {
                sharing = false;
              }
            });
  }

  private List<? extends Player> recipients(Player source) {
    return plugin.getServer().getOnlinePlayers().stream()
        .filter(
            p ->
                !p.equals(source)
                    && !p.isDead()
                    && angel(p) != null
                    && plugin.settings.on(angel(p).type, "sharing"))
        .toList();
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void instant(EntityEffectTickEvent event) {
    if (!sharing
        && event.getEntity() instanceof Player p
        && angel(p) != null
        && plugin.settings.on(angel(p).type, "sharing")
        && event.getType() == PotionEffectType.INSTANT_HEALTH
        && instantShareable(p)) instantHealing.put(p.getUniqueId(), now());
  }

  private boolean instantShareable(Player player) {
    var effect = player.getPotionEffect(PotionEffectType.INSTANT_HEALTH);
    var application = instantApplications.get(player.getUniqueId());
    return (effect == null || !effect.isAmbient())
        && (application == null || application.end < now() || application.shareable);
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void heal(EntityRegainHealthEvent event) {
    if (event.isCancelled()
        || sharing
        || !(event.getEntity() instanceof Player p)
        || angel(p) == null
        || event.getRegainReason() != EntityRegainHealthEvent.RegainReason.MAGIC
        || !instantHealing.remove(p.getUniqueId(), now())) return;
    double amount =
        Math.min(
                event.getAmount(),
                Math.max(0, p.getAttribute(Attribute.MAX_HEALTH).getValue() - p.getHealth()))
            / 2;
    if (amount <= 0) return;
    sharing = true;
    try {
      for (Player other : recipients(p)) {
        var heal =
            new EntityRegainHealthEvent(other, amount, EntityRegainHealthEvent.RegainReason.MAGIC);
        plugin.getServer().getPluginManager().callEvent(heal);
        if (!heal.isCancelled() && !other.isDead())
          other.setHealth(
              Math.min(
                  other.getAttribute(Attribute.MAX_HEALTH).getValue(),
                  other.getHealth() + Math.max(0, heal.getAmount())));
      }
    } finally {
      sharing = false;
    }
  }

  boolean canCharge(Player p, StateStore.Artifact a, boolean sword) {
    double cost = sword ? v("sword-cost") : v("charge-min") * v("dash-cost");
    if (a.holyPower + 1e-8 >= cost) return true;
    p.sendActionBar(Items.text("Need " + Items.format(cost) + " holy power", a.type.color));
    return false;
  }

  private boolean spend(Player p, StateStore.Artifact a, double cost) {
    if (a.holyPower + 1e-8 < cost) return false;
    a.holyPower = Math.max(0, a.holyPower - cost);
    health(p, plugin.settings.passive(a.type) ? a.holyPower * v("health-per-power") : 0);
    plugin.store.save();
    return true;
  }

  static double fraction(double seconds, double minimum, double maximum) {
    return maximum <= minimum
        ? 1
        : Math.max(0, Math.min(1, (seconds - minimum) / (maximum - minimum)));
  }

  boolean dash(Player p, StateStore.Artifact a, double work) {
    if (!active(p, a) || MythicAbility.remaining(a, "dash", now()) > 0) return false;
    double seconds = Math.min(v("charge"), Math.min(work / 20, a.holyPower / v("dash-cost")));
    if (seconds + 1e-8 < v("charge-min")) return false;
    double cost = seconds * v("dash-cost");
    double fraction = fraction(seconds, v("charge-min"), v("charge"));
    if (!spend(p, a, cost)) return false;
    MythicAbility.start(
        a,
        "dash",
        v("cooldown-min") + (v("cooldown") - v("cooldown-min")) * fraction,
        plugin.store);
    flights.put(
        p.getUniqueId(),
        new Flight(a, p.getLocation(), cost, now() + StateStore.ticks(v("dash-time"))));
    plugin.nativeBridge.portalLaunch(
        p,
        p.getEyeLocation()
            .getDirection()
            .normalize()
            .multiply(v("speed-min") + (v("speed-max") - v("speed-min")) * fraction));
    safeLandings.put(p.getUniqueId(), new LandingProtection(now(), !p.isOnGround()));
    burst(p.getLocation().add(0, 1, 0), 24);
    p.getWorld().playSound(p.getLocation(), "minecraft:entity.firework_rocket.blast", 1, 2);
    return true;
  }

  private void tickLandings() {
    safeLandings
        .entrySet()
        .removeIf(
            entry -> {
              Player p = plugin.getServer().getPlayer(entry.getKey());
              if (p == null || !p.isOnline() || p.isDead()) return true;
              var landing = entry.getValue();
              if (!p.isOnGround()) landing.airborne = true;
              // Give the launch a tick to leave the floor; a blocked launch cannot grant lasting
              // immunity.
              return p.isOnGround() && (landing.airborne || now() - landing.start >= 20);
            });
  }

  @EventHandler(priority = EventPriority.LOWEST)
  public void flightLanding(EntityDamageEvent event) {
    if (event.getEntity() instanceof Player p
        && event.getCause() == EntityDamageEvent.DamageCause.FALL
        && safeLandings.remove(p.getUniqueId()) != null) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST)
  public void deathSound(PlayerDeathEvent event) {
    Player p = event.getEntity();
    safeLandings.remove(p.getUniqueId());
    var heart = plugin.protection.bound(p);
    if (heart != null
        && heart.type == MythicType.SERAPH
        && plugin.settings.on(heart.type, "enabled")) {
      plugin.nativeBridge.heartDeath(p);
      p.getWorld().playSound(p.getLocation(), "minecraft:item.trident.thunder", 1, 0);
    }
  }

  void chargeFeedback(Player p, boolean sword, boolean particles) {
    if (particles) {
      burst(p.getLocation().add(0, 1, 0), 8);
      if (sword) {
        var center = p.getLocation();
        double radius = v("sword-radius");
        for (int i = 0; i < 48; i++) {
          double angle = Math.PI * 2 * i / 48;
          for (int y = 0; y < 6; y += 2)
            dust(center.clone().add(Math.cos(angle) * radius, y, Math.sin(angle) * radius), 1);
        }
        p.getWorld()
            .spawnParticle(
                Particle.TRIAL_SPAWNER_DETECTION, p.getLocation().add(0, 1, 0), 8, .4, .6, .4, .02);
      }
    }
    if (sword) {
      Location center = ground(p.getLocation(), 16);
      if (center == null) return;
      for (LivingEntity target : judgmentTargets(center, v("sword-radius"))) {
        if (!holyTarget(p, target)) continue;
        Vector pull = p.getLocation().toVector().subtract(target.getLocation().toVector()).setY(0);
        if (pull.lengthSquared() > 1)
          target.setVelocity(target.getVelocity().add(pull.normalize().multiply(.025)));
      }
    }
  }

  private void tickFlights() {
    for (var entry : new ArrayList<>(flights.entrySet())) {
      Player p = plugin.getServer().getPlayer(entry.getKey());
      Flight flight = entry.getValue();
      var a = plugin.store.artifacts.get(flight.artifact);
      if (p == null || !active(p, a) || !p.getWorld().equals(flight.previous.getWorld())) {
        flights.remove(entry.getKey(), flight);
        continue;
      }
      Location to = p.getLocation();
      Vector delta = to.toVector().subtract(flight.previous.toVector());
      double length = delta.length();
      // A teleport is handled separately; this bound also excludes discontinuous external movement.
      if (length > 10) {
        flights.remove(entry.getKey(), flight);
        continue;
      }
      if (length > 1e-6) {
        Vector start = flight.previous.toVector().add(new Vector(0, .9, 0));
        for (Player target : p.getWorld().getPlayers()) {
          if (flight.hit.contains(target.getUniqueId()) || !holyTarget(p, target)) continue;
          if (target
                  .getBoundingBox()
                  .expand(.3, .9, .3)
                  .rayTrace(start, delta.clone().normalize(), length)
              != null) {
            flight.hit.add(target.getUniqueId());
            magicDamage(p, target, flight.damage);
            if (flights.get(entry.getKey()) != flight) break;
            burst(target.getLocation().add(0, 1, 0), 12);
          }
        }
        if (flights.get(entry.getKey()) != flight) continue;
        int samples = Math.max(1, (int) Math.ceil(length / .5));
        for (int i = 0; i <= samples; i++) {
          Location point =
              flight.previous.clone().add(delta.clone().multiply(i / (double) samples));
          var air = point.clone().add(0, .5, 0);
          var ground = ground(point, 3);
          if (ground != null) ignite(p, a, ground, flight.cells, true, FlameSource.FLIGHT);
          if (ground == null || !air.getBlock().equals(ground.getBlock()))
            ignite(p, a, air, flight.cells, false, FlameSource.FLIGHT);
        }
      }
      flight.previous = to;
      if (now() >= flight.end) flights.remove(entry.getKey(), flight);
    }
  }

  private Location ground(Location origin, int depth) {
    World world = origin.getWorld();
    if (!world.isChunkLoaded(origin.getBlockX() >> 4, origin.getBlockZ() >> 4)) return null;
    for (int y = origin.getBlockY();
        y >= Math.max(world.getMinHeight(), origin.getBlockY() - depth);
        y--) {
      var block = world.getBlockAt(origin.getBlockX(), y, origin.getBlockZ());
      if (!block.getType().isSolid()) continue;
      var above = block.getRelative(org.bukkit.block.BlockFace.UP);
      if (above.isPassable() && !above.isLiquid())
        return new Location(world, origin.getX(), y + 1, origin.getZ());
      return null;
    }
    return null;
  }

  private boolean holyTarget(Player owner, LivingEntity target) {
    if (target instanceof Player player) {
      var heart = plugin.protection.bound(player);
      if (heart != null && heart.type == MythicType.NEPHILIM) return false;
    }
    return plugin.abilities.eligibleWild(owner, target);
  }

  private boolean holyBlock(org.bukkit.block.Block block) {
    return block != null
        && flames.stream().anyMatch(f -> f.ground && f.location.getBlock().equals(block));
  }

  private void removeFlame(Flame fire) {
    flames.remove(fire);
    if (!fire.ground
        || !fire.location
            .getWorld()
            .isChunkLoaded(fire.location.getBlockX() >> 4, fire.location.getBlockZ() >> 4)) return;
    var block = fire.location.getBlock();
    if (fire.ground && !holyBlock(block) && block.getType() == Material.FIRE)
      block.setType(Material.AIR, false);
  }

  private void ignite(
      Player owner, StateStore.Artifact a, Location at, Set<String> cells, boolean ground,
      FlameSource source) {
    String cell = at.getBlockX() + ":" + at.getBlockY() + ":" + at.getBlockZ() + ":" + ground;
    if (!cells.add(cell)
        || !at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) return;
    var block = at.getBlock();
    if (!ground && (!block.isPassable() || block.isLiquid())) return;
    if (ground && !holyBlock(block)) {
      if (!block.isReplaceable() || block.isLiquid() || block.getType() == Material.FIRE) return;
      var ignition =
          new BlockIgniteEvent(block, BlockIgniteEvent.IgniteCause.FLINT_AND_STEEL, owner);
      plugin.getServer().getPluginManager().callEvent(ignition);
      if (ignition.isCancelled()) return;
      var state = block.getState();
      var place =
          new BlockPlaceEvent(
              block,
              state,
              block.getRelative(org.bukkit.block.BlockFace.DOWN),
              new org.bukkit.inventory.ItemStack(Material.FIRE_CHARGE),
              owner,
              true,
              org.bukkit.inventory.EquipmentSlot.OFF_HAND);
      plugin.getServer().getPluginManager().callEvent(place);
      if (place.isCancelled() || !place.canBuild()) return;
      var above = block.getRelative(org.bukkit.block.BlockFace.UP);
      if ((block.getType() == Material.TALL_GRASS || block.getType() == Material.LARGE_FERN)
          && above.getType() == block.getType()) above.setType(Material.AIR, false);
      block.setType(Material.FIRE, false);
    }
    Location base = block.getLocation();
    if (flames.isEmpty()) nextFirePulse = now();
    flames.add(
        new Flame(
            a.id,
            owner.getUniqueId(),
            base.clone().add(.5, .5, .5),
            new BoundingBox(
                base.getX(),
                base.getY(),
                base.getZ(),
                base.getX() + 1,
                base.getY() + 1.5,
                base.getZ() + 1),
            now() + StateStore.ticks(v("fire-time")),
            ground,
            source));
    burst(base.clone().add(.5, .5, .5), 2);
    if (ground) at.getWorld().playSound(at, "minecraft:item.flintandsteel.use", .25f, 1.8f);
  }

  private boolean flameActive(Player owner, Flame flame) {
    var artifact = plugin.store.artifacts.get(flame.artifact);
    if (flame.source == FlameSource.FLIGHT) return active(owner, artifact);
    return artifact != null && owner != null && owner.isOnline() && !owner.isDead()
        && angel(owner) == artifact;
  }

  private void tickFlames() {
    boolean pulse = now() >= nextFirePulse;
    if (pulse) nextFirePulse = now() + StateStore.ticks(v("fire-pulse"));
    Set<UUID> hit = new HashSet<>();
    for (Flame fire : new ArrayList<>(flames)) {
      if (!flames.contains(fire)) continue;
      Player owner = plugin.getServer().getPlayer(fire.owner);
      if (now() >= fire.end
          || !fire.location
              .getWorld()
              .isChunkLoaded(fire.location.getBlockX() >> 4, fire.location.getBlockZ() >> 4)
          || fire.ground && fire.location.getBlock().getType() != Material.FIRE
          || !flameActive(owner, fire)) {
        removeFlame(fire);
        continue;
      }
      if (now() % 5 == 0) burst(fire.location, 2);
      if (!pulse) continue;
      for (LivingEntity target :
          fire.location.getWorld().getNearbyLivingEntities(fire.location, 2)) {
        if (hit.contains(target.getUniqueId())
            || !fire.box.overlaps(target.getBoundingBox())
            || !holyTarget(owner, target)) continue;
        hit.add(target.getUniqueId());
        if (v("fire-damage") > 0) damage(owner, target, v("fire-damage"), true);
      }
    }
  }

  @EventHandler(priority = EventPriority.LOWEST)
  public void fireDamage(EntityDamageEvent event) {
    if (event.getCause() != EntityDamageEvent.DamageCause.FIRE) return;
    if (event instanceof EntityDamageByBlockEvent byBlock && holyBlock(byBlock.getDamager())
        || flames.stream()
            .anyMatch(f -> f.ground && f.box.overlaps(event.getEntity().getBoundingBox())))
      event.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void combust(EntityCombustByBlockEvent event) {
    if (holyBlock(event.getCombuster())) event.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void spread(BlockSpreadEvent event) {
    if (holyBlock(event.getSource())) event.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void burn(BlockBurnEvent event) {
    if (holyBlock(event.getIgnitingBlock())) event.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void igniteBlock(BlockIgniteEvent event) {
    if (holyBlock(event.getIgnitingBlock())) event.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void fade(BlockFadeEvent event) {
    if (holyBlock(event.getBlock())
        && now()
            < flames.stream()
                .filter(f -> f.ground && f.location.getBlock().equals(event.getBlock()))
                .mapToLong(f -> f.end)
                .max()
                .orElse(0)) event.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void unload(ChunkUnloadEvent event) {
    for (var fire : new ArrayList<>(flames))
      if (fire.location.getWorld().equals(event.getWorld())
          && fire.location.getBlockX() >> 4 == event.getChunk().getX()
          && fire.location.getBlockZ() >> 4 == event.getChunk().getZ()) removeFlame(fire);
    for (var pool : new ArrayList<>(pools))
      if (pool.cloud.getWorld().equals(event.getWorld())
          && pool.cloud.getLocation().getBlockX() >> 4 == event.getChunk().getX()
          && pool.cloud.getLocation().getBlockZ() >> 4 == event.getChunk().getZ()) {
        pool.cloud.remove();
        pools.remove(pool);
      }
  }

  boolean sword(Player p, StateStore.Artifact a) {
    if (!active(p, a) || MythicAbility.remaining(a, "sword", now()) > 0) return false;
    Location center = ground(p.getLocation(), 16);
    if (center == null) {
      p.sendActionBar(Items.text("Judgment needs solid ground below you", a.type.color));
      return false;
    }
    if (!spend(p, a, v("sword-cost"))) return false;
    MythicAbility.start(a, "sword", v("sword-cooldown"), plugin.store);
    // The vanilla icon's blade points diagonally up-right: rotate it tip-down in its fixed plane.
    var sword =
        center
            .getWorld()
            .spawn(
                center.clone().add(0, 12, 0),
                ItemDisplay.class,
                d -> {
                  d.setItemStack(new org.bukkit.inventory.ItemStack(Material.GOLDEN_SWORD));
                  d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                  d.setPersistent(false);
                  d.setInvulnerable(true);
                  d.setBrightness(new Display.Brightness(15, 15));
                  d.setTransformationMatrix(
                      new Matrix4f()
                          .rotateY((float) Math.toRadians(-p.getYaw()))
                          .translate(0, 4.84f, 0)
                          // ItemDisplay rendering rotates the model 180 degrees around Y first.
                          .rotateZ((float) Math.toRadians(135))
                          .scale(7.2f));
                  d.getPersistentDataContainer().set(VISUAL, PersistentDataType.BYTE, (byte) 1);
                });
    judgments.add(new Judgment(a, p, center, v("sword-radius"), now(), sword));
    p.getWorld().playSound(center, "minecraft:entity.firework_rocket.launch", 1, .6f);
    return true;
  }

  private void tickJudgments() {
    for (Judgment judgment : new ArrayList<>(judgments)) {
      Player owner = plugin.getServer().getPlayer(judgment.owner);
      if (!active(owner, plugin.store.artifacts.get(judgment.artifact))
          || !judgment.sword.isValid()) {
        judgment.remove();
        judgments.remove(judgment);
        continue;
      }
      long age = now() - judgment.start;
      double drop = Math.min(12, age * 1.2);
      judgment.sword.teleport(judgment.center.clone().add(0, 12 - drop, 0));
      if (age >= 10 && !judgment.impacted) {
        judgment.impacted = true;
        impact(owner, judgment);
        if (!judgments.contains(judgment)) continue;
      }
      if (age >= 10 && age <= 20) {
        double radius = judgment.radius * (age - 10) / 10;
        for (int i = 0; i < 32; i++) {
          double angle = i * Math.PI * 2 / 32;
          judgment
              .center
              .getWorld()
              .spawnParticle(
                  Particle.GUST_EMITTER_SMALL,
                  judgment
                      .center
                      .clone()
                      .add(Math.cos(angle) * radius, .3, Math.sin(angle) * radius),
                  1,
                  0,
                  0,
                  0,
                  0);
        }
      }
      if (age >= 60) {
        judgment.remove();
        judgments.remove(judgment);
      }
    }
  }

  private void impact(Player owner, Judgment judgment) {
    burst(judgment.center.clone().add(0, 1, 0), 100);
    judgment
        .center
        .getWorld()
        .playSound(judgment.center, "minecraft:entity.firework_rocket.blast", 1.5f, .6f);
    judgment
        .center
        .getWorld()
        .playSound(judgment.center, "minecraft:item.trident.thunder", 1.5f, 1);
    for (int i = 0; i < 120; i++) {
      double angle = i * 2.399963229728653, radius = judgment.radius * Math.sqrt(i / 120.0);
      burst(judgment.center.clone().add(Math.cos(angle) * radius, .2, Math.sin(angle) * radius), 2);
    }
    for (LivingEntity target : judgmentTargets(judgment.center, judgment.radius)) {
      double distance = horizontalDistance(target.getLocation(), judgment.center);
      if (distance >= judgment.radius || !holyTarget(owner, target)) continue;
      var before = target.getLastDamageCause();
      damage(
          owner,
          target,
          v("sword-damage")
              * judgmentFalloff(target.getLocation(), judgment.center, judgment.radius),
          false);
      if (!judgments.contains(judgment)) return;
      var result = target.getLastDamageCause();
      if (result == before || !plugin.combat.landed(result)) continue;
      Vector away = target.getLocation().toVector().subtract(judgment.center.toVector()).setY(0);
      if (away.lengthSquared() < 1e-6) away = owner.getLocation().getDirection().setY(0);
      if (away.lengthSquared() < 1e-6) away = new Vector(1, 0, 0);
      target.setVelocity(away.normalize().multiply(v("sword-knockback")).setY(v("sword-launch")));
      int level = plugin.settings.integer(MythicType.SERAPH, "slow-level");
      if (level > 0)
        target.addPotionEffect(
            new PotionEffect(
                PotionEffectType.SLOWNESS, (int) StateStore.ticks(v("slow-time")), level - 1));
    }
    pool(owner, judgment);
  }

  private void pool(Player owner, Judgment judgment) {
    int duration = (int) StateStore.ticks(v("pool-time"));
    var cloud =
        judgment
            .center
            .getWorld()
            .spawn(
                judgment.center.clone().add(0, .1, 0),
                AreaEffectCloud.class,
                c -> {
                  c.setPersistent(false);
                  c.setSource(owner);
                  c.setWaitTime(0);
                  c.setDuration(duration);
                  c.setRadius((float) judgment.radius);
                  // Manual shrinking avoids vanilla radius-decay discarding the cloud below 0.5
                  // blocks.
                  c.setRadiusPerTick(0);
                  c.setRadiusOnUse(0);
                  c.setDurationOnUse(0);
                  c.setReapplicationDelay((int) StateStore.ticks(v("pool-pulse")));
                  c.setParticle(Particle.DUST, GOLD);
                  int healing = plugin.settings.integer(MythicType.SERAPH, "pool-heal-level");
                  int resistance =
                      plugin.settings.integer(MythicType.SERAPH, "pool-resistance-level");
                  if (healing > 0)
                    c.addCustomEffect(
                        new PotionEffect(PotionEffectType.INSTANT_HEALTH, 1, healing - 1, false),
                        true);
                  // Custom clouds use full timed durations; renew Resistance for two seconds.
                  if (resistance > 0)
                    c.addCustomEffect(
                        new PotionEffect(PotionEffectType.RESISTANCE, 40, resistance - 1, false),
                        true);
                  c.getPersistentDataContainer().set(VISUAL, PersistentDataType.BYTE, (byte) 1);
                });
    pools.add(
        new Pool(
            judgment.artifact, judgment.owner, cloud, judgment.radius, now(), now() + duration));
  }

  private void tickPools() {
    for (var pool : new ArrayList<>(pools)) {
      var owner = plugin.getServer().getPlayer(pool.owner);
      if (!pool.cloud.isValid()
          || now() >= pool.end
          || !active(owner, plugin.store.artifacts.get(pool.artifact))) {
        pool.cloud.remove();
        pools.remove(pool);
        continue;
      }
      pool.cloud.setRadius((float) pool.radius(now()));
    }
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void poolTargets(AreaEffectCloudApplyEvent event) {
    var pool =
        pools.stream().filter(p -> p.cloud.equals(event.getEntity())).findFirst().orElse(null);
    if (pool == null) return;
    var owner = plugin.getServer().getPlayer(pool.owner);
    if (!active(owner, plugin.store.artifacts.get(pool.artifact))) {
      event.setCancelled(true);
      return;
    }
    event
        .getAffectedEntities()
        .removeIf(
            target -> {
              var delta =
                  target
                      .getLocation()
                      .toVector()
                      .subtract(pool.cloud.getLocation().toVector())
                      .setY(0);
              boolean harmful =
                  event.getEntity().hasCustomEffect(PotionEffectType.INSTANT_HEALTH)
                      && harmedByHealing(target);
              return delta.lengthSquared() > pool.radius(now()) * pool.radius(now())
                  || harmful && !plugin.abilities.eligibleWild(owner, target);
            });
  }

  private boolean harmedByHealing(LivingEntity target) {
    if (target instanceof Player p) {
      var heart = plugin.protection.bound(p);
      return heart != null
          && heart.type.undead()
          && plugin.settings.passive(heart.type)
          && plugin.settings.on(heart.type, "potions");
    }
    return Tag.ENTITY_TYPES_UNDEAD.isTagged(target.getType());
  }

  boolean invertPoolHealing(Player victim, double amount) {
    var healing = poolHealing.remove(victim.getUniqueId());
    if (healing == null || healing.tick != now()) return false;
    var owner = plugin.getServer().getPlayer(healing.pool.owner);
    if (!active(owner, plugin.store.artifacts.get(healing.pool.artifact))
        || !plugin.abilities.eligibleWild(owner, victim)) return true;
    damageContexts.push(new DamageContext(owner, victim, false));
    try {
      plugin.deaths.damage(owner, victim, MythicAttack.JUDGMENT,
          () -> plugin.nativeBridge.magicDamage(owner, victim, amount));
    } finally {
      damageContexts.pop();
    }
    return true;
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void poolEffects(AreaEffectCloudApplyEvent event) {
    var pool =
        pools.stream().filter(p -> p.cloud.equals(event.getEntity())).findFirst().orElse(null);
    var effects = new ArrayList<>(event.getEntity().getCustomEffects());
    var base = event.getEntity().getBasePotionType();
    if (base != null) effects.addAll(base.getPotionEffects());
    var healing =
        effects.stream()
            .filter(e -> e.getType() == PotionEffectType.INSTANT_HEALTH)
            .findFirst()
            .orElse(null);
    if (healing == null) return;
    // The native instantaneous-effect event follows this application event. Keep source metadata
    // here because instant effects do not enter the player's stored potion-effect collection.
    for (var target : event.getAffectedEntities()) {
      if (target instanceof Player p) {
        instantApplications.put(
            p.getUniqueId(), new InstantApplication(!healing.isAmbient(), now()));
        if (pool != null && harmedByHealing(p))
          poolHealing.put(p.getUniqueId(), new PoolHealing(pool, now()));
      }
    }
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void splash(PotionSplashEvent event) {
    var healing =
        event.getPotion().getEffects().stream()
            .filter(e -> e.getType() == PotionEffectType.INSTANT_HEALTH)
            .findFirst()
            .orElse(null);
    if (healing == null) return;
    for (var target : event.getAffectedEntities())
      if (target instanceof Player p && event.getIntensity(target) > 0)
        instantApplications.put(
            p.getUniqueId(), new InstantApplication(!healing.isAmbient(), now()));
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void cancelledInstant(EntityEffectTickEvent event) {
    if (event.isCancelled() && event.getType() == PotionEffectType.INSTANT_HEALTH) {
      poolHealing.remove(event.getEntity().getUniqueId());
      instantHealing.remove(event.getEntity().getUniqueId());
    }
  }

  private void magicDamage(Player owner, LivingEntity target, double amount) {
    damageContexts.push(new DamageContext(owner, target, false));
    try {
      plugin.deaths.damage(owner, target, MythicAttack.FLIGHT,
          () -> plugin.nativeBridge.magicPulse(owner, target, amount));
    } finally {
      damageContexts.pop();
    }
  }

  static double horizontalDistance(Location a, Location b) {
    return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
  }

  double judgmentFalloff(Location target, Location center, double radius) {
    double height = target.getY() - center.getY();
    double limit = v(height < 0 ? "sword-height-below" : "sword-height-above");
    double vertical = height == 0 ? 1 : Abilities.damageFalloff(Math.abs(height), limit);
    return Abilities.damageFalloff(horizontalDistance(target, center), radius) * vertical;
  }

  Collection<LivingEntity> judgmentTargets(Location center, double radius) {
    double below = v("sword-height-below"), above = v("sword-height-above");
    var middle = center.clone().add(0, (above - below) / 2, 0);
    return center
        .getWorld()
        .getNearbyLivingEntities(middle, radius, (above + below) / 2, radius)
        .stream()
        .filter(
            t ->
                t.getLocation().getY() >= center.getY() - below
                    && t.getLocation().getY() <= center.getY() + above
                    && horizontalDistance(t.getLocation(), center) < radius)
        .toList();
  }

  private void sneak(Player p, boolean value) {
    boolean old = sneakInput.getOrDefault(p.getUniqueId(), p.isSneaking());
    sneakInput.put(p.getUniqueId(), value);
    if (old && !value) sneakReleased.put(p.getUniqueId(), now());
    if (value) sneakReleased.remove(p.getUniqueId());
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void sneakChanged(PlayerToggleSneakEvent event) {
    sneak(event.getPlayer(), event.isSneaking());
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void input(PlayerInputEvent event) {
    sneak(event.getPlayer(), event.getInput().isSneak());
  }

  boolean smiteSneaking(Player p) {
    if (sneakInput.getOrDefault(p.getUniqueId(), p.isSneaking())) return true;
    long grace = StateStore.ticks(v("critical-sneak-grace"));
    Long released = sneakReleased.get(p.getUniqueId());
    return grace > 0 && released != null && now() - released >= 0 && now() - released < grace;
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void death(PlayerDeathEvent event) {
    Player p = event.getEntity();
    sneakInput.remove(p.getUniqueId());
    sneakReleased.remove(p.getUniqueId());
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void critical(EntityDamageByEntityEvent event) {
    if (!(event.getDamager() instanceof Player p)
        || !(event.getEntity() instanceof LivingEntity target)
        || event.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK
        || !event.isCritical()
        || abilityHit(event)
        || plugin.combat.abilityHit(event)
        || !smiteSneaking(p)) return;
    var a = plugin.protection.bound(p);
    if (!active(p, a)
        || a.holyPower < v("critical-cost")
        || !plugin.abilities.eligibleWild(p, target)) return;
    event.setDamage(event.getDamage() + v("critical-damage"));
    criticals.put(event, a);
    plugin.deaths.mark(event, p, MythicAttack.SMITE);
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void criticalResult(EntityDamageByEntityEvent event) {
    var a = criticals.remove(event);
    if (a == null || !plugin.combat.landed(event)) return;
    Player p = (Player) event.getDamager();
    if (!spend(p, a, v("critical-cost"))) return;
    Location at = event.getEntity().getLocation();
    plugin.nativeBridge.holyLightning((LivingEntity) event.getEntity());
    burst(at.clone().add(0, 1, 0), 24);
    at.getWorld().playSound(at, "minecraft:entity.lightning_bolt.impact", .7f, 1.8f);
  }

  private void dust(Location at, int count) {
    at.getWorld().spawnParticle(Particle.DUST, at, count, .2, .2, .2, 0, GOLD);
  }

  private void burst(Location at, int count) {
    dust(at, count);
    at.getWorld().spawnParticle(Particle.FLAME, at, Math.max(1, count / 2), .3, .3, .3, .01);
  }

  private void refreshItem(Player p) {
    for (var stack : p.getInventory().getContents())
      if (Items.type(stack) != null && Items.type(stack).angel()) plugin.items.refresh(stack);
  }

  private void saveAbsorption(Player p, OwnedEffect effect) {
    var yaml = new org.bukkit.configuration.file.YamlConfiguration();
    yaml.set("effect", effect.applied);
    yaml.set("previous", effect.previous);
    yaml.set("tick", effect.appliedAt);
    p.getPersistentDataContainer().set(ABSORPTION, PersistentDataType.STRING, yaml.saveToString());
  }

  private void loadAbsorption(Player p) {
    if (owned.getOrDefault(p.getUniqueId(), Map.of()).containsKey(PotionEffectType.ABSORPTION))
      return;
    String data = p.getPersistentDataContainer().get(ABSORPTION, PersistentDataType.STRING);
    if (data == null) return;
    try {
      var yaml = new org.bukkit.configuration.file.YamlConfiguration();
      yaml.loadFromString(data);
      var effect = yaml.getObject("effect", PotionEffect.class);
      if (effect != null)
        owned
            .computeIfAbsent(p.getUniqueId(), id -> new HashMap<>())
            .put(
                PotionEffectType.ABSORPTION,
                new OwnedEffect(
                    effect, yaml.getObject("previous", PotionEffect.class), yaml.getLong("tick")));
    } catch (org.bukkit.configuration.InvalidConfigurationException ex) {
      plugin.getLogger().warning("Cannot restore owned angel absorption for " + p.getUniqueId());
    }
  }

  private void hidePower(Player p) {
    var bar = powerBars.remove(p.getUniqueId());
    if (bar != null) plugin.bossBars.hide(p, bar);
  }

  private void stopActions(UUID owner) {
    flights.remove(owner);
    for (var fire : new ArrayList<>(flames)) if (fire.owner.equals(owner)) removeFlame(fire);
    pools.removeIf(
        p -> {
          if (!p.owner.equals(owner)) return false;
          p.cloud.remove();
          return true;
        });
    judgments.removeIf(
        j -> {
          if (!j.owner.equals(owner)) return false;
          j.remove();
          return true;
        });
  }

  void clear(Player p) {
    sneakInput.remove(p.getUniqueId());
    sneakReleased.remove(p.getUniqueId());
    loadAbsorption(p);
    stopActions(p.getUniqueId());
    hidePower(p);
    health(p, 0);
    var effects = owned.get(p.getUniqueId());
    if (effects != null) for (var type : List.copyOf(effects.keySet())) releaseEffect(p, type);
    instantHealing.remove(p.getUniqueId());
    instantApplications.remove(p.getUniqueId());
    poolHealing.remove(p.getUniqueId());
  }

  void depart(Player p) {
    safeLandings.remove(p.getUniqueId());
    sneakInput.remove(p.getUniqueId());
    sneakReleased.remove(p.getUniqueId());
    // Infinite absorption is an earned, saved buff and must survive logout/restart.
    stopActions(p.getUniqueId());
    hidePower(p);
    var effects = owned.get(p.getUniqueId());
    if (effects != null)
      for (var type : List.copyOf(effects.keySet()))
        if (type != PotionEffectType.ABSORPTION) releaseEffect(p, type);
    owned.remove(p.getUniqueId());
    instantHealing.remove(p.getUniqueId());
    instantApplications.remove(p.getUniqueId());
    poolHealing.remove(p.getUniqueId());
  }

  void refresh() {
    for (Player p : plugin.getServer().getOnlinePlayers()) if (angel(p) == null) clear(p);
    flights
        .entrySet()
        .removeIf(
            e ->
                !active(
                    plugin.getServer().getPlayer(e.getKey()),
                    plugin.store.artifacts.get(e.getValue().artifact)));
    plugin.nativeBridge.curseNames();
  }

  void purge() {
    safeLandings.clear();
    sneakInput.clear();
    sneakReleased.clear();
    flights.clear();
    for (var fire : new ArrayList<>(flames)) removeFlame(fire);
    pools.forEach(p -> p.cloud.remove());
    pools.clear();
    poolHealing.clear();
    nextFirePulse = now();
    judgments.forEach(Judgment::remove);
    judgments.clear();
  }

  void shutdown() {
    purge();
    for (Player p : plugin.getServer().getOnlinePlayers()) {
      depart(p);
      health(p, 0);
    }
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void teleport(PlayerTeleportEvent event) {
    safeLandings.remove(event.getPlayer().getUniqueId());
    stopActions(event.getPlayer().getUniqueId());
  }

  @EventHandler
  public void loaded(EntitiesLoadEvent event) {
    for (Entity entity : event.getEntities())
      if (entity.getPersistentDataContainer().has(VISUAL)) entity.remove();
  }
}
