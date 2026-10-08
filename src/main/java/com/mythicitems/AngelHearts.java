package com.mythicitems;

import io.papermc.paper.event.entity.EntityEffectTickEvent;
import java.util.*;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.*;
import org.bukkit.attribute.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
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
  private static final NamespacedKey HEALTH = new NamespacedKey("mythicitems", "holy_health");
  private static final NamespacedKey VISUAL = new NamespacedKey("mythicitems", "holy_visual");
  private static final NamespacedKey ABSORPTION =
      new NamespacedKey("mythicitems", "holy_absorption");
  private static final Set<PotionEffectType> SHARED =
      Set.of(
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
  private final List<Flame> flames = new ArrayList<>();
  private final List<Judgment> judgments = new ArrayList<>();
  private final Deque<DamageContext> damageContexts = new ArrayDeque<>();

  private record DamageContext(Player owner, LivingEntity target) {}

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

  private record Flame(
      UUID artifact,
      UUID owner,
      Location location,
      BoundingBox box,
      long end,
      BlockDisplay display) {}

  private static final class Judgment {
    final UUID artifact, owner;
    final Location center;
    final double radius;
    final long start;
    final List<BlockDisplay> sword;
    final Set<UUID> waveHit = new HashSet<>(), allowed = new HashSet<>();
    boolean impacted;

    Judgment(
        StateStore.Artifact a,
        Player p,
        Location center,
        double radius,
        long start,
        List<BlockDisplay> sword) {
      artifact = a.id;
      owner = p.getUniqueId();
      this.center = center;
      this.radius = radius;
      this.start = start;
      this.sword = sword;
    }

    void remove() {
      sword.forEach(Entity::remove);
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
    return a != null && a.type.angel() && plugin.settings.passive(a.type) ? a : null;
  }

  private boolean active(Player p, StateStore.Artifact a) {
    return p != null
        && p.isOnline()
        && !p.isDead()
        && a != null
        && a.type == MythicType.SERAPH
        && p.getUniqueId().equals(a.holder)
        && plugin.protection.bound(p) == a
        && plugin.settings.active(a.type)
        && p.hasPermission("mythicitems.use");
  }

  boolean abilityHit(EntityDamageByEntityEvent event) {
    return damageContexts.stream()
        .anyMatch(c -> c.owner.equals(event.getDamager()) && c.target.equals(event.getEntity()));
  }

  private void damage(Player owner, LivingEntity target, double amount, boolean trueDamage) {
    damageContexts.push(new DamageContext(owner, target));
    try {
      if (trueDamage) plugin.nativeBridge.trueDamage(owner, target, amount);
      else plugin.nativeBridge.guardianDamage(owner, target, amount);
    } finally {
      damageContexts.pop();
    }
  }

  void tick() {
    for (Player p : plugin.getServer().getOnlinePlayers()) {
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
            refreshItem(p);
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
                          BossBar.Color.YELLOW,
                          BossBar.Overlay.PROGRESS);
                  p.showBossBar(created);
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
    instantHealing.values().removeIf(deadline -> deadline < now());
    if (now() % 10 == 0) plugin.nativeBridge.curseNames();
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
    if (a == null || a.charges <= 0 || event.getFinalDamage() < p.getHealth()) return;
    a.charges = 0;
    plugin.store.save();
    event.setCancelled(true);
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
    plugin.nativeBridge.revivalAnimation(p, plugin.items.make(a));
    burst(p.getLocation().add(0, 1, 0), 60);
    p.getWorld().playSound(p.getLocation(), "minecraft:block.beacon.activate", 1, 1.5f);
    refreshItem(p);
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void potion(EntityPotionEffectEvent event) {
    if (!plugin.isEnabled() || sharing || !(event.getEntity() instanceof Player p)) return;
    var a = angel(p);
    var effect = event.getNewEffect();
    if (a == null
        || !plugin.settings.on(a.type, "sharing")
        || effect == null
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
        && event.getType() == PotionEffectType.INSTANT_HEALTH)
      instantHealing.put(p.getUniqueId(), now());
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
    refreshItem(p);
    return true;
  }

  static double fraction(double seconds, double minimum, double maximum) {
    return maximum <= minimum
        ? 1
        : Math.max(0, Math.min(1, (seconds - minimum) / (maximum - minimum)));
  }

  boolean dash(Player p, StateStore.Artifact a, double work) {
    if (!active(p, a) || a.cooldowns.getOrDefault("dash", 0L) > now()) return false;
    double seconds = Math.min(v("charge"), Math.min(work / 20, a.holyPower / v("dash-cost")));
    if (seconds + 1e-8 < v("charge-min")) return false;
    double cost = seconds * v("dash-cost");
    double fraction = fraction(seconds, v("charge-min"), v("charge"));
    if (!spend(p, a, cost)) return false;
    a.cooldowns.put(
        "dash",
        now()
            + StateStore.ticks(v("cooldown-min") + (v("cooldown") - v("cooldown-min")) * fraction));
    plugin.store.save();
    flights.put(
        p.getUniqueId(),
        new Flight(a, p.getLocation(), cost, now() + StateStore.ticks(v("dash-time"))));
    plugin.nativeBridge.portalLaunch(
        p,
        p.getEyeLocation()
            .getDirection()
            .normalize()
            .multiply(v("speed-min") + (v("speed-max") - v("speed-min")) * fraction));
    burst(p.getLocation().add(0, 1, 0), 24);
    p.getWorld().playSound(p.getLocation(), "minecraft:entity.firework_rocket.blast", 1, 2);
    return true;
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
    if (sword)
      for (LivingEntity target :
          p.getWorld().getNearbyLivingEntities(p.getLocation(), v("sword-radius"))) {
        if (!plugin.abilities.eligibleWild(p, target)) continue;
        Vector pull = p.getLocation().toVector().subtract(target.getLocation().toVector()).setY(0);
        if (pull.lengthSquared() > 1
            && pull.lengthSquared() <= v("sword-radius") * v("sword-radius"))
          target.setVelocity(target.getVelocity().add(pull.normalize().multiply(.025)));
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
          if (flight.hit.contains(target.getUniqueId())
              || !plugin.abilities.eligibleWild(p, target)) continue;
          if (target
                  .getBoundingBox()
                  .expand(.3, .9, .3)
                  .rayTrace(start, delta.clone().normalize(), length)
              != null) {
            flight.hit.add(target.getUniqueId());
            damage(p, target, flight.damage, false);
            if (flights.get(entry.getKey()) != flight) break;
            burst(target.getLocation().add(0, 1, 0), 12);
          }
        }
        if (flights.get(entry.getKey()) != flight) continue;
        int samples = Math.max(1, (int) Math.ceil(length / .5));
        for (int i = 0; i <= samples; i++) {
          Location point =
              flight.previous.clone().add(delta.clone().multiply(i / (double) samples));
          ignite(p, a, point.clone().add(0, .5, 0), flight);
          var ground = ground(point, 3);
          if (ground != null) ignite(p, a, ground, flight);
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

  private BlockDisplay display(Location at, Material material, Matrix4f transform) {
    return at.getWorld()
        .spawn(
            at,
            BlockDisplay.class,
            d -> {
              d.setBlock(material.createBlockData());
              d.setPersistent(false);
              d.setInvulnerable(true);
              d.setTransformationMatrix(transform);
              d.setBrightness(new Display.Brightness(15, 15));
              d.getPersistentDataContainer().set(VISUAL, PersistentDataType.BYTE, (byte) 1);
            });
  }

  private void ignite(Player owner, StateStore.Artifact a, Location at, Flight flight) {
    String cell = at.getBlockX() + ":" + at.getBlockY() + ":" + at.getBlockZ();
    if (!flight.cells.add(cell)
        || !at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) return;
    Location base = new Location(at.getWorld(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
    var visual = display(base, Material.FIRE, new Matrix4f());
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
            visual));
    at.getWorld().playSound(at, "minecraft:item.flintandsteel.use", .25f, 1.8f);
  }

  private void tickFlames() {
    Set<UUID> hit = new HashSet<>();
    for (Flame fire : new ArrayList<>(flames)) {
      if (!flames.contains(fire)) continue;
      Player owner = plugin.getServer().getPlayer(fire.owner);
      if (now() >= fire.end
          || !fire.display.isValid()
          || !active(owner, plugin.store.artifacts.get(fire.artifact))) {
        fire.display.remove();
        flames.remove(fire);
        continue;
      }
      if (now() % 5 == 0) burst(fire.location, 2);
      for (LivingEntity target :
          fire.location.getWorld().getNearbyLivingEntities(fire.location, 2)) {
        if (hit.contains(target.getUniqueId())
            || !fire.box.overlaps(target.getBoundingBox())
            || !plugin.abilities.eligibleWild(owner, target)) continue;
        hit.add(target.getUniqueId());
        if (v("fire-damage") > 0) damage(owner, target, v("fire-damage"), true);
      }
    }
  }

  boolean sword(Player p, StateStore.Artifact a) {
    if (!active(p, a) || a.cooldowns.getOrDefault("sword", 0L) > now()) return false;
    Location center = ground(p.getLocation(), 16);
    if (center == null) {
      p.sendActionBar(Items.text("Judgment needs solid ground below you", a.type.color));
      return false;
    }
    if (!spend(p, a, v("sword-cost"))) return false;
    a.cooldowns.put("sword", now() + StateStore.ticks(v("sword-cooldown")));
    plugin.store.save();
    List<BlockDisplay> pieces = new ArrayList<>();
    // Blade, guard and grip form one large vertical sword, with its tip facing down.
    pieces.add(
        display(
            center,
            Material.GOLD_BLOCK,
            new Matrix4f().translate(-.5f, 12, -.2f).scale(1, 8, .4f)));
    pieces.add(
        display(
            center,
            Material.GOLD_BLOCK,
            new Matrix4f().translate(-2.5f, 20, -.4f).scale(5, .6f, .8f)));
    pieces.add(
        display(
            center,
            Material.GOLD_BLOCK,
            new Matrix4f().translate(-.3f, 20.6f, -.3f).scale(.6f, 2, .6f)));
    judgments.add(new Judgment(a, p, center, v("sword-radius"), now(), pieces));
    p.getWorld().playSound(center, "minecraft:entity.firework_rocket.launch", 1, .6f);
    return true;
  }

  private void tickJudgments() {
    for (Judgment judgment : new ArrayList<>(judgments)) {
      Player owner = plugin.getServer().getPlayer(judgment.owner);
      if (!active(owner, plugin.store.artifacts.get(judgment.artifact))
          || judgment.sword.stream().anyMatch(d -> !d.isValid())) {
        judgment.remove();
        judgments.remove(judgment);
        continue;
      }
      long age = now() - judgment.start;
      double drop = Math.min(12, age * 1.2);
      for (var piece : judgment.sword) piece.teleport(judgment.center.clone().subtract(0, drop, 0));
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
        for (LivingEntity target :
            judgment.center.getWorld().getNearbyLivingEntities(judgment.center, radius + 1)) {
          if (!judgment.allowed.contains(target.getUniqueId())
              || judgment.waveHit.contains(target.getUniqueId())
              || !plugin.abilities.eligibleWild(owner, target)
              || target.getLocation().distanceSquared(judgment.center)
                  > (radius + 1) * (radius + 1)) continue;
          judgment.waveHit.add(target.getUniqueId());
          Vector away =
              target.getLocation().toVector().subtract(judgment.center.toVector()).setY(0);
          if (away.lengthSquared() < 1e-6) away = new Vector(1, 0, 0);
          target.setVelocity(
              away.normalize()
                  .multiply(v("sword-knockback"))
                  .setY(Math.max(.4, target.getVelocity().getY())));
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
    for (int i = 0; i < 120; i++) {
      double angle = i * 2.399963229728653, radius = judgment.radius * Math.sqrt(i / 120.0);
      burst(judgment.center.clone().add(Math.cos(angle) * radius, .2, Math.sin(angle) * radius), 2);
    }
    for (LivingEntity target :
        judgment.center.getWorld().getNearbyLivingEntities(judgment.center, judgment.radius)) {
      double distance = target.getLocation().distance(judgment.center);
      if (distance >= judgment.radius || !plugin.abilities.eligibleWild(owner, target)) continue;
      var before = target.getLastDamageCause();
      damage(owner, target, v("sword-damage") * Math.max(0, 1 - distance / judgment.radius), false);
      if (!judgments.contains(judgment)) return;
      var result = target.getLastDamageCause();
      if (result == null
          || result == before
          || result.isCancelled()
          || result.getFinalDamage() <= 0) continue;
      judgment.allowed.add(target.getUniqueId());
      target.setVelocity(target.getVelocity().setY(v("sword-launch")));
      int level = plugin.settings.integer(MythicType.SERAPH, "slow-level");
      if (level > 0)
        target.addPotionEffect(
            new PotionEffect(
                PotionEffectType.SLOWNESS, (int) StateStore.ticks(v("slow-time")), level - 1));
    }
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void critical(EntityDamageByEntityEvent event) {
    if (!(event.getDamager() instanceof Player p)
        || !(event.getEntity() instanceof LivingEntity target)
        || event.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK
        || !event.isCritical()
        || abilityHit(event)
        || !p.isSneaking()) return;
    var a = plugin.protection.bound(p);
    if (!active(p, a)
        || a.holyPower < v("critical-cost")
        || !plugin.abilities.eligibleWild(p, target)) return;
    event.setDamage(event.getDamage() + v("critical-damage"));
    criticals.put(event, a);
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void criticalResult(EntityDamageByEntityEvent event) {
    var a = criticals.remove(event);
    if (a == null || event.isCancelled() || event.getFinalDamage() <= 0) return;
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
    if (bar != null) p.hideBossBar(bar);
  }

  private void stopActions(UUID owner) {
    flights.remove(owner);
    flames.removeIf(
        f -> {
          if (!f.owner.equals(owner)) return false;
          f.display.remove();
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
    loadAbsorption(p);
    stopActions(p.getUniqueId());
    hidePower(p);
    health(p, 0);
    var effects = owned.get(p.getUniqueId());
    if (effects != null) for (var type : List.copyOf(effects.keySet())) releaseEffect(p, type);
    instantHealing.remove(p.getUniqueId());
  }

  void depart(Player p) {
    // Infinite absorption is an earned, saved buff and must survive logout/restart.
    stopActions(p.getUniqueId());
    hidePower(p);
    var effects = owned.get(p.getUniqueId());
    if (effects != null)
      for (var type : List.copyOf(effects.keySet()))
        if (type != PotionEffectType.ABSORPTION) releaseEffect(p, type);
    owned.remove(p.getUniqueId());
    instantHealing.remove(p.getUniqueId());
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
    flights.clear();
    flames.forEach(f -> f.display.remove());
    flames.clear();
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
    stopActions(event.getPlayer().getUniqueId());
  }

  @EventHandler
  public void loaded(EntitiesLoadEvent event) {
    for (Entity entity : event.getEntities())
      if (entity.getPersistentDataContainer().has(VISUAL)) entity.remove();
  }
}
