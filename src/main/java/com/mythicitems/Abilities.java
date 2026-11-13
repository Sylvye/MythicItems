package com.mythicitems;

import com.destroystokyo.paper.event.player.PlayerPickupExperienceEvent;
import io.papermc.paper.datacomponent.item.*;
import io.papermc.paper.event.entity.EntityEffectTickEvent;
import io.papermc.paper.event.entity.WardenAngerChangeEvent;
import io.papermc.paper.event.player.PlayerStopUsingItemEvent;
import java.util.*;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.attribute.*;
import org.bukkit.block.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.*;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.*;
import org.bukkit.util.Vector;

@SuppressWarnings({"UnstableApiUsage", "deprecation"})
public final class Abilities implements Listener {
  private final MythicItemsPlugin plugin;
  private final Settings settings;
  final Terrain terrain;
  final Summons summons;
  final CreakingDrain creakingDrain;
  final PaleBarrage barrage;
  final SculkParticles sculkParticles;
  final Geysers geysers;
  final EvokerWrath wrath;
  final ZephyrSoul zephyr;
  private long tick;
  private final Map<UUID, Charge> charges = new HashMap<>();
  private final Map<UUID, Long> absorbToggleCooldowns = new HashMap<>();
  private final Map<UUID, BossBar> bars = new HashMap<>();
  private final Map<UUID, Map<String, BossBar>> cooldownBars = new HashMap<>();
  private final DormantWarnings dormant;
  private final Map<UUID, Rage> rages = new HashMap<>();
  private final Map<UUID, Set<UUID>> retaliations = new HashMap<>();
  private final Map<UUID, UUID> credit = new HashMap<>();
  private final Map<UUID, Long> creditTime = new HashMap<>();
  private final Map<UUID, Long> heartUses = new HashMap<>();
  private final Set<UUID> guardianHits = new HashSet<>();
  private final Set<UUID> cureHits = new HashSet<>();
  private final Set<UUID> swapped = new HashSet<>();
  private final Map<UUID, PotionEffectType> instantEffects = new HashMap<>();
  private static final NamespacedKey ATTACK = new NamespacedKey("mythicitems", "undead_attack"),
      SPEED = new NamespacedKey("mythicitems", "pale_speed"),
      SKULL = new NamespacedKey("mythicitems", "skull"),
      SKULL_CREATED = new NamespacedKey("mythicitems", "skull_created_epoch"),
      INFECTION = new NamespacedKey("mythicitems", "infection_health"),
      RAGE_HEALTH = new NamespacedKey("mythicitems", "rage_health");

  private static final class Charge {
    final UUID id;
    final MythicType type;
    EquipmentSlot hand = EquipmentSlot.HAND;
    double work, pauseWork;
    long pauseStart, inputStart;
    boolean summoning, suspended, geyser;
    PocketDimensions.Action rend;
    final int bank;
    long windupRemaining, windupDuration, nextSculkPreview;
    boolean firing, activated;
    long lastChargeSound = -20;
    final Map<String, Set<UUID>> soundListeners = new HashMap<>();
    long fired;
    long pulseIndex = -1;
    long released = -1;
    Block block;
    long blockStart;
    int sourceId;

    MythicAbility ability() {
      if (type == MythicType.REND && rend != null && rend.closing() != null)
        return MythicAbility.CLOSE;
      return MythicAbility.input(
          type,
          type == MythicType.GUARDIAN
              ? !geyser
              : type == MythicType.REND ? rend.sneak() : summoning);
    }

    Charge(StateStore.Artifact a, long tick) {
      id = a.id;
      type = a.type;
      inputStart = tick;
      bank = a.xp;
    }
  }

  private record Rage(
      long healUntil,
      long end,
      double perTick,
      double oldAbsorption,
      long started,
      Map<PotionEffectType, PotionEffect> previous,
      Map<PotionEffectType, PotionEffect> applied) {}

  Abilities(MythicItemsPlugin p) {
    plugin = p;
    settings = p.settings;
    dormant = new DormantWarnings(p);
    wrath = new EvokerWrath(p);
    terrain = new Terrain(p);
    summons = new Summons(p);
    creakingDrain =
        new CreakingDrain(
            settings,
            () -> plugin.store.gameTick,
            plugin.store::legacyDeadline,
            () -> plugin.getConfig().getLong("creaking-purge-epoch", 0));
    barrage = new PaleBarrage(p, this::eligibleWild);
    zephyr = new ZephyrSoul(p, this::eligibleWild);
    sculkParticles = new SculkParticles(settings);
    geysers = new Geysers(settings, p.nativeBridge, this::eligibleWild, p.combat::landed, p.deaths);
    for (var world : p.getServer().getWorlds())
      for (var entity : world.getEntities()) {
        creakingDrain.adopt(entity);
        barrage.adopt(entity);
      }
  }

  private double v(MythicType t, String k) {
    return settings.value(t, k);
  }

  private boolean passive(Player p, MythicType t) {
    var a = t.heart() ? plugin.protection.bound(p) : plugin.protection.inventory(p);
    return a != null
        && a.type == t
        && plugin.protection.eligible(p, a)
        && settings.passive(t)
        && (t.heart() || p.hasPermission("mythicitems.use"));
  }

  private boolean undead(Player p) {
    var a = plugin.protection.bound(p);
    return a != null
        && a.type.undead()
        && plugin.protection.eligible(p, a)
        && settings.passive(a.type);
  }

  boolean active(Player p, MythicType type) {
    var a = p == null ? null : plugin.protection.inventory(p);
    return a != null
        && a.type == type
        && settings.active(type)
        && p.hasPermission("mythicitems.use");
  }

  boolean eligible(Player owner, LivingEntity target) {
    if (target.equals(owner)
        || target.isDead()
        || target instanceof ArmorStand
        || plugin.combat.allies(owner, target)) return false;
    UUID summoned = Summons.owner(target);
    if (summoned != null && summoned.equals(owner.getUniqueId())) return false;
    if (target instanceof Tameable pet && pet.isTamed()) return false;
    var allied = owner.getScoreboard().getEntryTeam(owner.getName());
    if (allied != null && allied.hasEntry(target.getUniqueId().toString())) return false;
    if (target instanceof Player other) {
      if (!owner.getWorld().getPVP()
          || other.getGameMode() != GameMode.SURVIVAL && other.getGameMode() != GameMode.ADVENTURE)
        return false;
      var team = owner.getScoreboard().getEntryTeam(owner.getName());
      return team == null || !team.hasEntry(other.getName());
    }
    return target instanceof Enemy;
  }

  private boolean ready(Player p, StateStore.Artifact a, String key) {
    long remaining = MythicAbility.remaining(a, key, plugin.store.gameTick);
    if (remaining <= 0) return true;
    var ability = MythicAbility.find(a.type, key);
    p.sendActionBar(
        Items.text(
            (ability == null ? a.type.title : ability.title)
                + " ready in "
                + (remaining + 19) / 20
                + "s",
            a.type.color));
    return false;
  }

  private void cooldown(StateStore.Artifact a, String key, double seconds) {
    MythicAbility.start(a, key, seconds, plugin.store);
  }

  @EventHandler(priority = EventPriority.HIGH)
  public void use(PlayerInteractEvent e) {
    if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK)
      return;
    // Air interactions are pre-cancelled by vanilla for blocks; only explicit item denial matters.
    if (e.useItemInHand() == Event.Result.DENY
        || e.getAction() == Action.RIGHT_CLICK_BLOCK && e.useInteractedBlock() == Event.Result.DENY)
      return;
    Player p = e.getPlayer();
    var a = plugin.items.state(e.getItem());
    // Passive hearts must never suppress the player's ordinary interaction.
    if (a == null || a.type.child()) return;
    if (!plugin.protection.eligible(p, a)) {
      e.setUseItemInHand(Event.Result.DENY);
      return;
    }
    if (e.getHand() == EquipmentSlot.OFF_HAND && plugin.protection.offhandBlocked(p)) return;
    if (!settings.active(a.type) || !p.hasPermission("mythicitems.use")) return;
    e.setUseInteractedBlock(Event.Result.DENY);
    if (a.type == MythicType.SCULK && p.isSneaking()) {
      e.setUseItemInHand(Event.Result.DENY);
      if (absorbToggleCooldowns.getOrDefault(a.id, Long.MIN_VALUE) > tick) return;
      cancelCharge(p);
      absorbToggleCooldowns.put(a.id, tick + 20);
      a.absorbXp = !a.absorbXp;
      plugin.store.save();
      plugin.items.refresh(e.getItem());
      p.sendActionBar(Items.text("Absorb mode: " + (a.absorbXp ? "ON" : "OFF"), a.type.color));
      p.playSound(p.getLocation(), "minecraft:block.sculk.place", SoundCategory.PLAYERS, 1, 1);
      return;
    }
    Charge existing = charges.get(p.getUniqueId());
    if (a.type == MythicType.REND && !p.isSneaking() && !plugin.pockets.readyToBlink(p, a)) {
      if (existing != null && existing.id.equals(a.id) && !existing.rend.sneak()) cancelCharge(p);
      e.setUseItemInHand(Event.Result.DENY);
      return;
    }
    if (existing != null && existing.hand != e.getHand()) {
      suspend(p);
      existing = charges.get(p.getUniqueId());
    }
    if (existing != null && (!existing.id.equals(a.id) || !chargeMode(p, existing))) {
      cancelCharge(p);
      existing = null;
    }
    if (existing != null && existing.suspended) {
      decay(existing);
      if (existing.work <= 0) {
        cancelCharge(p);
        existing = null;
      }
    }
    if (existing != null) {
      if (!existing.id.equals(a.id)
          || existing.summoning
              != ((a.type == MythicType.BLAZING
                      || a.type == MythicType.SERAPH
                      || a.type == MythicType.ZEPHYR
                      || a.type == MythicType.DIAL)
                  && p.isSneaking())
          || a.type == MythicType.REND
              && (existing.rend.sneak() != p.isSneaking()
                  || existing.rend.closing() != null
                      && !existing.rend.closing().equals(plugin.pockets.action(p).closing())))
        return;
      if (existing.suspended || existing.released >= 0) {
        existing.inputStart = tick;
        existing.lastChargeSound = tick - 20;
        if (a.type == MythicType.SCULK) startSculkWindup(p, existing);
      }
      existing.hand = e.getHand();
      existing.suspended = false;
      existing.released = -1;
      e.setUseItemInHand(Event.Result.ALLOW);
      return;
    }
    String key = MythicAbility.input(a.type, p.isSneaking()).key;
    PocketDimensions.Action rend = null;
    if (a.type == MythicType.REND) {
      rend = plugin.pockets.prepare(p, plugin.pockets.action(p));
      if (rend == null) {
        e.setUseItemInHand(Event.Result.DENY);
        return;
      }
    }
    if (a.type != MythicType.REND && !ready(p, a, key)) {
      e.setUseItemInHand(Event.Result.DENY);
      return;
    }
    if (a.type == MythicType.SERAPH && !plugin.angels.canCharge(p, a, p.isSneaking())) {
      e.setUseItemInHand(Event.Result.DENY);
      return;
    }
    if (a.type == MythicType.SCULK) {
      int minimum = settings.sculkMinimumSpend();
      if (a.xp < StateStore.xpAtLevel(minimum)) {
        p.sendActionBar(Items.text("Bank at least " + minimum + " levels", a.type.color));
        e.setUseItemInHand(Event.Result.DENY);
        return;
      }
    }
    if (a.type == MythicType.DIAL && (p.isSneaking() ? !dialReady(p, a) : barrage.busy(p))) {
      e.setUseItemInHand(Event.Result.DENY);
      return;
    }
    if (a.type == MythicType.ZEPHYR && zephyr.busy(p)) {
      e.setUseItemInHand(Event.Result.DENY);
      return;
    }
    Charge c = new Charge(a, tick);
    c.hand = e.getHand();
    c.geyser = a.type == MythicType.GUARDIAN && !p.isSneaking();
    c.summoning =
        (a.type == MythicType.BLAZING
                || a.type == MythicType.SERAPH
                || a.type == MythicType.ZEPHYR
                || a.type == MythicType.DIAL)
            && p.isSneaking();
    if (a.type == MythicType.REND) c.rend = rend;
    charges.put(p.getUniqueId(), c);
    if (a.type == MythicType.SCULK) startSculkWindup(p, c);
    if (a.type == MythicType.GUARDIAN) {
      playChargeSound(
          c,
          p.getLocation(),
          c.geyser
              ? "minecraft:block.potent_sulfur.geyser_eruption_active"
              : "minecraft:block.beacon.activate",
          1,
          1);
      c.lastChargeSound = tick;
    }
    e.setUseItemInHand(Event.Result.ALLOW);
  }

  private boolean dialReady(Player p, StateStore.Artifact a) {
    World w = p.getWorld();
    if (w.getEnvironment() != World.Environment.NORMAL
        || w.getTime() < 13000
        || w.getTime() >= 23000) {
      p.sendActionBar(Items.text("The Dial awakens only at night", a.type.color));
      return false;
    }
    if (a.nights.getOrDefault(w.getUID().toString(), Long.MIN_VALUE) == w.getFullTime() / 24000) {
      p.sendActionBar(Items.text("Already used this night", a.type.color));
      return false;
    }
    return true;
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void entityUse(PlayerInteractEntityEvent e) {
    Player player = e.getPlayer();
    var item = player.getInventory().getItem(e.getHand());
    var artifact = plugin.items.state(item);
    if (artifact == null || artifact.type.child()) return;
    var use =
        new PlayerInteractEvent(
            player, Action.RIGHT_CLICK_AIR, item, null, BlockFace.SELF, e.getHand());
    use(use);
    if (use.useItemInHand() == Event.Result.ALLOW) {
      e.setCancelled(true);
      if (!player.hasActiveItem()) player.startUsingItem(e.getHand());
    }
  }

  private double chargeSeconds(Charge c) {
    if (c.geyser) return 5;
    if (c.type == MythicType.SCULK) return v(c.type, "max-spend") / v(c.type, "charge-rate");
    if (c.type == MythicType.ZEPHYR) return v(c.type, c.summoning ? "lacerate-charge" : "charge");
    if (c.type == MythicType.DIAL) return v(c.type, c.summoning ? "charge" : "barrage-charge");
    if (c.type == MythicType.SERAPH) return v(c.type, c.summoning ? "sword-charge" : "charge");
    if (c.type == MythicType.REND && c.rend.sneak())
      return v(c.type, c.rend.closing() == null ? "portal-charge" : "close-charge");
    return c.summoning ? v(c.type, "summon-charge") : v(c.type, "charge");
  }

  @EventHandler
  public void stop(PlayerStopUsingItemEvent e) {
    Player p = e.getPlayer();
    Charge c = charges.get(p.getUniqueId());
    if (c == null || c.suspended || c.released >= 0) return;
    if (c.firing) {
      if (c.id.equals(Items.id(e.getItem()))) {
        // The native release is already clearing this item.
        c.released = tick;
        cancelCharge(p);
      }
      return;
    }
    stopChargeSounds(c);
    c.released = tick;
    plugin
        .getServer()
        .getScheduler()
        .runTask(
            plugin,
            () -> {
              if (charges.get(p.getUniqueId()) != c || c.suspended || c.released < 0) return;
              releaseCharge(p, c);
            });
  }

  private boolean validCharge(Player p, Charge c) {
    var artifact = plugin.store.artifacts.get(c.id);
    var first = plugin.protection.first(p);
    return p.isOnline()
        && !p.isDead()
        && artifact != null
        && (first == null || first == artifact)
        && p.getUniqueId().equals(artifact.holder)
        && settings.active(c.type)
        && p.hasPermission("mythicitems.use");
  }

  private boolean chargeMode(Player p, Charge c) {
    if (c.type == MythicType.GUARDIAN) return c.geyser != p.isSneaking();
    if (c.type == MythicType.REND) return c.rend.sneak() == p.isSneaking();
    return c.type == MythicType.BLAZING
            || c.type == MythicType.SERAPH
            || c.type == MythicType.ZEPHYR
            || c.type == MythicType.DIAL
        ? c.summoning == p.isSneaking()
        : c.type != MythicType.GUARDIAN && c.type != MythicType.DIAL || p.isSneaking();
  }

  private void releaseCharge(Player p, Charge c) {
    if (charges.get(p.getUniqueId()) != c) return;
    if (!validCharge(p, c)) {
      cancelCharge(p);
      return;
    }
    var held = plugin.protection.held(p);
    if (held == null || !held.id.equals(c.id) || !sameHand(p, c) || !chargeMode(p, c)) {
      suspend(p);
      return;
    }
    if (c.geyser) {
      int pressure = Geysers.pressure(c.work);
      if (pressure > 0 && geysers.release(p, pressure))
        cooldown(held, MythicAbility.GEYSER.key, v(c.type, "geyser-cooldown"));
      cancelCharge(p);
      return;
    }
    if (c.type == MythicType.SERAPH && !c.summoning && plugin.angels.dash(p, held, c.work)) {
      cancelCharge(p);
      p.clearActiveItem();
      return;
    }
    if (c.type == MythicType.SCULK && blast(p, c)) cancelCharge(p);
    else if (c.type == MythicType.BLAZING && !c.summoning && c.work >= chargeSeconds(c) * 20) {
      finishFixedCharge(p, c, held);
    } else suspend(p);
  }

  private void decay(Charge c) {
    c.work = c.pauseWork * Math.max(0, 1 - (tick - c.pauseStart) / (v(c.type, "decay") * 20));
  }

  private void suspend(Player p) {
    Charge c = charges.get(p.getUniqueId());
    if (c == null) return;
    if (!validCharge(p, c)) {
      cancelCharge(p);
      return;
    }
    if (c.geyser
        || c.type == MythicType.GUARDIAN && c.firing
        || c.type == MythicType.SCULK && c.work <= 0) {
      cancelCharge(p);
      return;
    }
    if (!c.suspended) {
      stopChargeSounds(c);
      c.suspended = true;
      c.pauseStart = tick;
      c.pauseWork = c.work;
      c.released = -1;
    }
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void switched(PlayerItemHeldEvent e) {
    var p = e.getPlayer();
    Charge c = charges.get(p.getUniqueId());
    if (c != null
        && c.id.equals(Items.id(p.getInventory().getItem(e.getPreviousSlot())))
        && !c.id.equals(Items.id(p.getInventory().getItem(e.getNewSlot())))) suspend(p);
    else checkHeldNextTick(p);
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void swappedHands(PlayerSwapHandItemsEvent e) {
    // A swap changes the active input hand even when the same artifact remains held.
    suspend(e.getPlayer());
  }

  private boolean sameHand(Player p, Charge c) {
    return c.id.equals(Items.id(p.getInventory().getItem(c.hand)));
  }

  private void checkHeldNextTick(Player p) {
    plugin
        .getServer()
        .getScheduler()
        .runTask(
            plugin,
            () -> {
              Charge c = charges.get(p.getUniqueId());
              var held = plugin.protection.held(p);
              if (c != null && (held == null || !held.id.equals(c.id) || !sameHand(p, c)))
                suspend(p);
            });
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void inventory(org.bukkit.event.inventory.InventoryClickEvent e) {
    if (e.getWhoClicked() instanceof Player p) checkHeldNextTick(p);
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void dropped(PlayerDropItemEvent e) {
    Charge c = charges.get(e.getPlayer().getUniqueId());
    if (c != null && c.id.equals(Items.id(e.getItemDrop().getItemStack()))) suspend(e.getPlayer());
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void sneakChanged(PlayerToggleSneakEvent e) {
    Charge c = charges.get(e.getPlayer().getUniqueId());
    if (c != null
        && (c.type == MythicType.REND
            || c.type == MythicType.GUARDIAN
            || c.type == MythicType.BLAZING
            || c.type == MythicType.SERAPH
            || c.type == MythicType.ZEPHYR
            || c.type == MythicType.DIAL)) suspend(e.getPlayer());
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void dragged(org.bukkit.event.inventory.InventoryDragEvent e) {
    if (e.getWhoClicked() instanceof Player p) checkHeldNextTick(p);
  }

  private void finishFixedCharge(Player p, Charge c, StateStore.Artifact a) {
    if (c.activated) return;
    if (c.type == MythicType.ZEPHYR) {
      if (c.work < chargeSeconds(c) * 20) return;
      if (zephyr.start(p, a, c.summoning)) {
        c.activated = true;
        cooldown(a, c.ability().key, v(a.type, c.summoning ? "lacerate-cooldown" : "cooldown"));
      }
      cancelCharge(p);
      p.clearActiveItem();
      return;
    }
    if (c.type == MythicType.DIAL && c.work < chargeSeconds(c) * 20) return;
    if (c.type == MythicType.SERAPH) {
      if (c.summoning && c.work >= chargeSeconds(c) * 20) plugin.angels.sword(p, a);
      cancelCharge(p);
      p.clearActiveItem();
      return;
    }
    if (c.type == MythicType.TOTEM && c.work < chargeSeconds(c) * 20) return;
    if (c.type == MythicType.BLAZING && !c.summoning && c.work < chargeSeconds(c) * 20) return;
    if (c.type == MythicType.REND) {
      c.activated = true;
      plugin.pockets.activate(p, a.id, c.rend);
    } else if (c.type == MythicType.TOTEM) {
      c.activated = true;
      cooldown(a, c.ability().key, v(a.type, "cooldown"));
      wrath.start(p);
    } else if (c.type == MythicType.DIAL && !c.summoning) {
      if (!barrage.start(p, a)) return;
      c.activated = true;
      cooldown(a, MythicAbility.BARRAGE.key, v(a.type, "barrage-cooldown"));
    } else if (c.type == MythicType.DIAL) {
      if (!dialReady(p, a)) return;
      long night = p.getWorld().getFullTime() / 24000;
      a.night = night;
      a.nights.put(p.getWorld().getUID().toString(), night);
      plugin.store.save();
      summons.spawn(p, true, settings.integer(a.type, "count"), 0);
      c.activated = true;
      announceGarden(p);
      if (settings.on(a.type, "conversion"))
        terrain.garden(p.getLocation(), settings.integer(a.type, "radius"));
    } else if (c.summoning) {
      cooldown(a, MythicAbility.LEGION.key, v(a.type, "summon-cooldown"));
      summons.spawn(p, false, settings.integer(a.type, "count"), v(a.type, "summon-time"));
      c.activated = true;
      activationFeedback(p, a.type, true);
    } else fireSkulls(p, c, a);
    cancelCharge(p);
    p.clearActiveItem();
  }

  private void announceGarden(Player player) {
    dialParticles(player, true);
    Location origin = player.getLocation().add(0, 1, 0);
    World world = player.getWorld();
    float volume = (float) v(MythicType.DIAL, "summon-volume");
    world.playSound(
        origin, "minecraft:block.creaking_heart.spawn", SoundCategory.PLAYERS, volume, 1);
    world.playSound(
        origin, "minecraft:entity.creaking.activate", SoundCategory.PLAYERS, volume, .7f);
    world.playSound(origin, "minecraft:block.beacon.activate", SoundCategory.PLAYERS, volume, .6f);
    int count = settings.integer(MythicType.DIAL, "summon-particles");
    world.spawnParticle(Particle.PALE_OAK_LEAVES, origin, count, 4, 1.5, 4, .02);
    world.spawnParticle(Particle.WHITE_SMOKE, origin, count / 3, 3, .5, 3, .03);
  }

  private void fireSkulls(Player p, Charge c, StateStore.Artifact a) {
    if (c.activated || c.work < chargeSeconds(c) * 20) return;
    c.activated = true;
    int count = settings.integer(a.type, "blue-skull-count");
    cooldown(a, c.ability().key, v(a.type, "cooldown"));
    Vector forward = p.getEyeLocation().getDirection().normalize();
    Vector right = forward.clone().crossProduct(new Vector(0, 1, 0));
    if (right.lengthSquared() < .001) right = new Vector(1, 0, 0);
    right.normalize();
    Vector up = right.clone().crossProduct(forward).normalize();
    double spread = Math.tan(Math.toRadians(v(a.type, "cone")));
    for (int i = 0; i < count; i++) {
      double radius = count <= 1 ? 0 : Math.sqrt(i / (double) (count - 1)) * spread;
      double angle = i * 2.399963229728653;
      Vector direction =
          forward
              .clone()
              .add(right.clone().multiply(Math.cos(angle) * radius))
              .add(up.clone().multiply(Math.sin(angle) * radius))
              .normalize();
      var skull = p.launchProjectile(WitherSkull.class, direction.clone().multiply(1.4));
      skull.setDirection(direction);
      skull.setCharged(true);
      plugin.nativeBridge.skullSpeed(skull, direction, v(a.type, "blue-skull-speed"));
      skull
          .getPersistentDataContainer()
          .set(SKULL, PersistentDataType.STRING, p.getUniqueId().toString());
      skull
          .getPersistentDataContainer()
          .set(SKULL_CREATED, PersistentDataType.LONG, plugin.store.nextEntitySequence());
    }
    activationFeedback(p, a.type, false);
  }

  private boolean blast(Player p, Charge c) {
    if (c.activated || c.windupRemaining > 0) return false;
    var a = plugin.store.artifacts.get(c.id);
    if (a == null || plugin.protection.held(p) != a || !settings.active(c.type)) return false;
    double levelsSpent = selectedSculkLevels(c, a);
    if (levelsSpent < settings.sculkMinimumSpend()) return false;
    c.activated = true;
    double power = levelsSpent / v(c.type, "max-spend");
    a.xp = StateStore.spendLevels(a.xp, levelsSpent);
    cooldown(a, c.ability().key, v(c.type, "cooldown"));
    double radius = scale(c.type, "radius", power),
        damage = v(c.type, "base-damage") + v(c.type, "damage-per-level") * levelsSpent;
    Location origin = p.getLocation();
    for (var target : p.getWorld().getNearbyLivingEntities(origin, radius))
      if (target.getLocation().distanceSquared(origin) <= radius * radius
          && eligibleWild(p, target)
          && p.hasLineOfSight(target))
        hit(
            p,
            target,
            damage * damageFalloff(target.getLocation().distance(origin), radius),
            scale(c.type, "knockback", power));
    sculkParticles.explosion(origin, radius);
    p.getWorld().playSound(origin, Sound.ENTITY_WARDEN_SONIC_BOOM, 1, 1);
    if (settings.on(c.type, "spread")) terrain.sculk(origin, radius, power);
    return true;
  }

  private void chargeFeedback(Player p, Charge c, StateStore.Artifact artifact) {
    if (c.type == MythicType.SERAPH) {
      plugin.angels.chargeFeedback(p, c.summoning, tick % 5 == 0);
      if (tick - c.lastChargeSound >= 20) {
        c.lastChargeSound = tick;
        playChargeSound(
            c,
            p.getLocation(),
            c.summoning ? "minecraft:block.beacon.power_select" : "minecraft:item.firecharge.use",
            .5f,
            1.5f);
      }
      return;
    }
    var world = p.getWorld();
    Location at = p.getLocation().add(0, 1, 0);
    if (tick % 5 == 0) {
      if (c.type == MythicType.REND && c.rend.sneak()) plugin.pockets.preview(c.rend);
      if (c.type == MythicType.GUARDIAN)
        world.spawnParticle(
            Particle.DUST,
            at,
            8,
            .5,
            .5,
            .5,
            0,
            new Particle.DustOptions(Color.fromRGB(c.type.color.value()), 1));
      else if (c.type == MythicType.TOTEM) {
        for (int i = 0; i < 8; i++) {
          double angle = tick * .15 + i * Math.PI / 4;
          world.spawnParticle(
              Particle.WITCH, at.clone().add(Math.cos(angle), 0, Math.sin(angle)), 1, 0, 0, 0, 0);
        }
      } else if (c.type == MythicType.DIAL) {
        if (c.summoning) dialParticles(p, false);
        else barrage.chargeFeedback(p);
      } else if (c.type == MythicType.REND && !c.rend.sneak()) {
        for (int i = 0; i < 8; i++) {
          double angle = tick * .15 + Math.PI * 2 * i / 8;
          Location particle = at.clone().add(Math.cos(angle) * .7, 0, Math.sin(angle) * .7);
          world.spawnParticle(Particle.END_ROD, particle, 1, 0, 0, 0, 0);
          world.spawnParticle(Particle.TOTEM_OF_UNDYING, particle, 1, 0, 0, 0, 0);
        }
      } else if (c.type == MythicType.ZEPHYR) {
        zephyr.chargeFeedback(p, c.summoning, c.work / (chargeSeconds(c) * 20));
      } else if (c.type == MythicType.BLAZING) {
        world.spawnParticle(Particle.SMOKE, at, 4, .5, .5, .5, 0);
        world.spawnParticle(c.summoning ? Particle.SOUL : Particle.FLAME, at, 4, .5, .5, .5, 0);
      }
    }
    if (c.type == MythicType.SCULK && tick >= c.nextSculkPreview) {
      c.nextSculkPreview = tick + StateStore.ticks(v(c.type, "particle-interval"));
      double power = selectedSculkLevels(c, artifact) / v(c.type, "max-spend");
      sculkParticles.charge(p.getLocation(), scale(c.type, "radius", power));
    }
    String sound =
        switch (c.type) {
          case TOTEM -> "minecraft:entity.evoker.prepare_attack";
          case SCULK -> "minecraft:block.sculk_sensor.clicking";
          case DIAL -> "minecraft:block.beacon.power_select";
          case REND -> "minecraft:block.amethyst_block.chime";
          case GUARDIAN -> c.geyser ? "minecraft:block.potent_sulfur.geyser_eruption_active" : null;
          case ZEPHYR -> "minecraft:entity.breeze.charge";
          case BLAZING ->
              c.summoning ? "minecraft:entity.zombie.ambient" : "minecraft:entity.wither.ambient";
          default -> null;
        };
    if (sound != null && tick - c.lastChargeSound >= 20) {
      c.lastChargeSound = tick;
      playChargeSound(
          c,
          at,
          sound,
          .5f,
          c.type == MythicType.TOTEM
              ? (float) (.6 + Math.min(1, c.work / (chargeSeconds(c) * 20)) * .8)
              : .8f);
    }
  }

  private void playChargeSound(Charge c, Location at, String sound, float volume, float pitch) {
    at.getWorld().playSound(at, sound, SoundCategory.MASTER, volume, pitch);
    var listeners = c.soundListeners.computeIfAbsent(sound, ignored -> new HashSet<>());
    double range = 16 * Math.max(1, volume);
    for (Player listener : at.getWorld().getPlayers())
      if (listener.getLocation().distanceSquared(at) <= range * range)
        listeners.add(listener.getUniqueId());
  }

  private void stopChargeSounds(Charge c) {
    c.soundListeners.forEach(
        (sound, listeners) -> {
          for (UUID id : listeners) {
            Player listener = plugin.getServer().getPlayer(id);
            if (listener != null) listener.stopSound(sound, SoundCategory.MASTER);
          }
        });
    c.soundListeners.clear();
  }

  private void activationFeedback(Player p, MythicType type, boolean summoning) {
    var world = p.getWorld();
    Location at = p.getLocation().add(0, 1, 0);
    if (type == MythicType.GUARDIAN || type == MythicType.TOTEM)
      world.spawnParticle(
          Particle.DUST,
          at,
          24,
          .8,
          .8,
          .8,
          0,
          new Particle.DustOptions(Color.fromRGB(type.color.value()), 1.5f));
    else if (type == MythicType.BLAZING) {
      world.spawnParticle(Particle.SMOKE, at, 16, .8, .8, .8, 0);
      world.spawnParticle(summoning ? Particle.SOUL : Particle.FLAME, at, 8, .8, .8, .8, 0);
      world.playSound(
          at,
          summoning
              ? "minecraft:entity.zombie_villager.converted"
              : "minecraft:entity.wither.shoot",
          1,
          1);
    }
  }

  private double sculkLevelLimit(Charge c, StateStore.Artifact a) {
    return Math.min(v(c.type, "max-spend"), StateStore.levelAtXp(Math.min(c.bank, a.xp)));
  }

  private double selectedSculkLevels(Charge c, StateStore.Artifact a) {
    double limit = sculkLevelLimit(c, a);
    double rate = v(c.type, "charge-rate");
    return c.work >= limit * 20 / rate ? limit : c.work * rate / 20;
  }

  private void startSculkWindup(Player p, Charge c) {
    c.windupDuration = StateStore.ticks(v(c.type, "windup"));
    c.windupRemaining = c.windupDuration;
    c.nextSculkPreview = tick;
    sculkParticles.windup(p.getLocation());
    playChargeSound(c, p.getLocation(), "minecraft:block.sculk_shrieker.shriek", 1, 1);
    bar(p, c.ability().title + " · Wind-up", 0, BossBar.Color.BLUE);
  }

  private void tickSculkCharge(Player p, Charge c, StateStore.Artifact a) {
    if (!p.hasActiveItem()) return;
    if (c.windupRemaining > 0) {
      c.windupRemaining--;
      long elapsed = c.windupDuration - c.windupRemaining;
      if (c.windupRemaining > 0 && elapsed % 5 == 0) sculkParticles.windup(p.getLocation());
      if (c.windupRemaining == 0) stopChargeSounds(c);
      bar(
          p,
          c.ability().title + " · Wind-up",
          elapsed / (double) c.windupDuration,
          BossBar.Color.BLUE);
      return;
    }
    double limitTicks = sculkLevelLimit(c, a) * 20 / v(c.type, "charge-rate");
    c.work = Math.min(c.work + 1, limitTicks);
    double levels = selectedSculkLevels(c, a);
    chargeFeedback(p, c, a);
    bar(
        p,
        c.ability().title + " · Spend " + Items.format(levels) + " levels",
        levels / v(c.type, "max-spend"),
        BossBar.Color.BLUE);
  }

  private double scale(MythicType t, String key, double fraction) {
    return v(t, key + "-min") + (v(t, key + "-max") - v(t, key + "-min")) * fraction;
  }

  static double damageFalloff(double distance, double radius) {
    if (radius <= 0) return distance == 0 ? 1 : 0;
    return distance > radius ? 0 : 1 - .75 * Math.max(0, distance) / radius;
  }

  private void hit(Player p, LivingEntity target, double damage, double knockback) {
    var previous = target.getLastDamageCause();
    plugin.deaths.damage(p, target, MythicAttack.BLAST,
        () -> plugin.nativeBridge.sculkPulse(p, target, damage));
    var last = target.getLastDamageCause();
    if (last != previous && plugin.combat.landed(last)) {
      Vector dir = target.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0);
      if (dir.lengthSquared() > .001)
        target.setVelocity(dir.normalize().multiply(knockback).setY(.35));
    }
  }

  private void guardianHit(Player owner, LivingEntity target, double damage, double knockback) {
    var previous = target.getLastDamageCause();
    guardianHits.add(target.getUniqueId());
    try {
      plugin.deaths.damage(owner, target, MythicAttack.LASER,
          () -> plugin.nativeBridge.magicPulse(owner, target, damage));
    } finally {
      guardianHits.remove(target.getUniqueId());
    }
    var last = target.getLastDamageCause();
    if (knockback <= 0 || last == previous || !plugin.combat.landed(last)) return;
    Vector direction =
        target.getLocation().toVector().subtract(owner.getLocation().toVector()).setY(0);
    if (direction.lengthSquared() > .001)
      target.setVelocity(direction.normalize().multiply(knockback).setY(knockback * .35));
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void guardianPaperKnockback(io.papermc.paper.event.entity.EntityKnockbackEvent e) {
    if (guardianHits.contains(e.getEntity().getUniqueId())) e.setCancelled(true);
  }

  private void dialParticles(Player player, boolean activation) {
    Location center = player.getLocation().add(0, .7, 0);
    int count = activation ? 48 : 8;
    double radius = activation ? 4 : 1.2;
    for (int i = 0; i < count; i++) {
      double angle = Math.PI * 2 * i / count + tick * .08;
      center
          .getWorld()
          .spawnParticle(
              Particle.DUST,
              center
                  .clone()
                  .add(Math.cos(angle) * radius, activation ? .5 : 0, Math.sin(angle) * radius),
              1,
              0,
              .15,
              0,
              0,
              new Particle.DustOptions(Color.fromRGB(190, 200, 177), activation ? 1.5f : 1f));
    }
  }

  void tick() {
    tick++;
    absorbToggleCooldowns.values().removeIf(deadline -> deadline <= tick);
    wrath.tick();
    zephyr.tick();
    creakingDrain.tick();
    barrage.tick();
    sculkParticles.tick();
    terrain.tick();
    if (tick % 10 == 0) summons.tick();
    for (Player p : plugin.getServer().getOnlinePlayers()) {
      if (p.isDead()) {
        cancelCharge(p);
        hideBar(p);
        hideCooldowns(p);
        dormant.clear(p);
        continue;
      }
      Charge c = charges.get(p.getUniqueId());
      if (c != null) {
        var a = plugin.store.artifacts.get(c.id);
        var held = plugin.protection.held(p);
        if (!validCharge(p, c)) cancelCharge(p);
        else if (c.type == MythicType.REND
            && !c.rend.sneak()
            && a.charges <= 0
            && !plugin.pockets.readyToBlink(p, a)) {
          cancelCharge(p);
          if (!c.suspended && sameHand(p, c)) p.clearActiveItem();
        } else {
          boolean same = held != null && held.id.equals(c.id) && sameHand(p, c);
          if (!same) suspend(p);
          if (same && !c.suspended && !chargeMode(p, c)) suspend(p);
          if (charges.get(p.getUniqueId()) == c) {
            if (c.suspended) {
              decay(c);
              bar(
                  p,
                  c.ability().title + " · Charge fading",
                  c.work / (chargeSeconds(c) * 20),
                  BossBar.Color.PURPLE);
              if (c.work <= 0) cancelCharge(p);
            } else if (c.released < 0) {
              if (tick - c.inputStart > 2 && !p.hasActiveItem()) {
                releaseCharge(p, c);
              } else if (c.type == MythicType.SCULK) {
                tickSculkCharge(p, c, a);
              } else {
                c.work++;
                if (c.geyser) c.work = Math.min(c.work, chargeSeconds(c) * 20);
                if (c.type == MythicType.SERAPH && !c.summoning)
                  c.work =
                      Math.min(
                          c.work,
                          Math.min(
                              chargeSeconds(c) * 20, a.holyPower * 20 / v(c.type, "dash-cost")));
                if (!c.firing) chargeFeedback(p, c, a);
                if (c.geyser)
                  bar(
                      p,
                      MythicAbility.GEYSER.title + " · Pressure " + Geysers.pressure(c.work) + "/5",
                      c.work / 100,
                      BossBar.Color.GREEN);
                else if (c.type == MythicType.GUARDIAN) beam(p, c, a);
                else {
                  double fraction = c.work / (chargeSeconds(c) * 20);
                  String title = c.ability().title;
                  if (c.type == MythicType.SERAPH)
                    title +=
                        " · "
                            + Items.format(
                                c.summoning
                                    ? v(c.type, "sword-cost")
                                    : c.work / 20 * v(c.type, "dash-cost"))
                            + " power";
                  bar(p, title, fraction, BossBar.Color.PURPLE);
                  if (fraction >= 1 && !(c.type == MythicType.SERAPH && !c.summoning))
                    finishFixedCharge(p, c, a);
                }
              }
            }
          }
        }
      }
      if (tick % 10 == 0) passives(p);

      Rage rage = rages.get(p.getUniqueId());
      if (rage != null && !passive(p, MythicType.TOTEM)) {
        clearRage(p);
        rage = null;
      }
      if (rage != null) {
        if (tick < rage.healUntil) {
          swapped.add(p.getUniqueId());
          p.setHealth(Math.min(maxHealth(p), p.getHealth() + rage.perTick));
          swapped.remove(p.getUniqueId());
        }
        if (tick >= rage.end) {
          clearRage(p);
        }
      }
      updateCooldowns(p);
      dormant.tick(p);
      if (!charges.containsKey(p.getUniqueId())) hideBar(p);
    }
  }

  private void beam(Player p, Charge c, StateStore.Artifact a) {
    if (!c.firing) {
      double progress = c.work / (v(c.type, "charge") * 20);
      bar(p, MythicAbility.BEAM.title + " · Charging", progress, BossBar.Color.GREEN);
      if (progress < 1) return;
      c.firing = true;
      c.fired = tick;
      cooldown(a, c.ability().key, v(c.type, "cooldown"));
      p.getWorld().playSound(p.getLocation(), Sound.ENTITY_GUARDIAN_ATTACK, 1, .6f);
      activationFeedback(p, c.type, false);
    }
    if (tick - c.fired >= v(c.type, "duration") * 20) {
      cancelCharge(p);
      return;
    }
    bar(
        p,
        MythicAbility.BEAM.title,
        1 - (tick - c.fired) / (v(c.type, "duration") * 20),
        BossBar.Color.GREEN);
    c.sourceId = p.getEntityId();
    Location eye = p.getEyeLocation();
    Vector dir = eye.getDirection();
    double distance = v(c.type, "range");
    var trace = p.getWorld().rayTraceBlocks(eye, dir, distance, FluidCollisionMode.NEVER, true);
    Block block = trace == null ? null : trace.getHitBlock();
    if (trace != null) distance = trace.getHitPosition().distance(eye.toVector());
    Location endpoint = eye.clone().add(dir.clone().multiply(distance));
    plugin.nativeBridge.beam(p, endpoint);
    Location impact = block == null ? null : endpoint.clone().subtract(dir.clone().multiply(.03));
    long pulseIndex = pulseIndex(tick - c.fired, v(c.type, "pulse"));
    boolean pulse = pulseIndex > c.pulseIndex;
    c.pulseIndex = pulseIndex;
    if (impact != null && (pulse || (tick - c.fired) % 4 == 0)) guardianImpactParticles(impact);
    if (pulse) guardianPulse(p, eye, dir, distance, impact);
    if (charges.get(p.getUniqueId()) != c) return;
    if (block == null || !settings.on(c.type, "mining") || !Terrain.mineable(block)) {
      clearCrack(c);
      return;
    }
    if (!block.equals(c.block)) {
      clearCrack(c);
      c.block = block;
      c.blockStart = tick;
    }
    double seconds =
        Math.max(
            v(c.type, "mine-min"),
            Math.min(
                v(c.type, "mine-max"),
                Math.max(0, block.getType().getHardness()) * v(c.type, "hardness")));
    float progress = (float) Math.min(1, (tick - c.blockStart) / (seconds * 20));
    for (var viewer : p.getWorld().getPlayers())
      if (viewer.getLocation().distanceSquared(block.getLocation()) < 4096)
        viewer.sendBlockDamage(block.getLocation(), progress, p.getEntityId());
    if (progress >= 1) {
      terrain.mine(p, block);
      clearCrack(c);
    }
  }

  private void guardianPulse(
      Player owner, Location eye, Vector direction, double distance, Location impact) {
    Set<UUID> hit = new HashSet<>();
    double padding = v(MythicType.GUARDIAN, "hit-padding");
    for (LivingEntity target : owner.getWorld().getNearbyLivingEntities(eye, distance + padding)) {
      if (eligibleWild(owner, target)
          && target.getBoundingBox().expand(padding).rayTrace(eye.toVector(), direction, distance)
              != null
          && guardianVisible(eye, target)) {
        guardianPulseHit(owner, target, v(MythicType.GUARDIAN, "damage"));
        hit.add(target.getUniqueId());
      }
    }
    double radius = v(MythicType.GUARDIAN, "impact-radius");
    if (impact == null || radius <= 0) return;
    for (LivingEntity target : owner.getWorld().getNearbyLivingEntities(impact, radius)) {
      if (!hit.contains(target.getUniqueId())
          && eligibleWild(owner, target)
          && withinGuardianSplash(target, impact, radius)
          && guardianVisible(impact, target))
        guardianPulseHit(owner, target, v(MythicType.GUARDIAN, "impact-damage"));
    }
  }

  static long pulseIndex(long elapsed, double intervalSeconds) {
    return (long) Math.floor(elapsed / Math.max(1, intervalSeconds * 20) + 1e-9);
  }

  static boolean withinGuardianSplash(LivingEntity target, Location impact, double radius) {
    var box = target.getBoundingBox();
    double x = Math.max(box.getMinX(), Math.min(box.getMaxX(), impact.getX())) - impact.getX();
    double y = Math.max(box.getMinY(), Math.min(box.getMaxY(), impact.getY())) - impact.getY();
    double z = Math.max(box.getMinZ(), Math.min(box.getMaxZ(), impact.getZ())) - impact.getZ();
    return x * x + y * y + z * z <= radius * radius;
  }

  private boolean guardianVisible(Location origin, LivingEntity target) {
    Vector delta = target.getBoundingBox().getCenter().subtract(origin.toVector());
    double distance = delta.length();
    return distance < .001
        || origin
                .getWorld()
                .rayTraceBlocks(
                    origin, delta.multiply(1 / distance), distance, FluidCollisionMode.NEVER, true)
            == null;
  }

  private void guardianPulseHit(Player owner, LivingEntity target, double damage) {
    var previous = target.getLastDamageCause();
    guardianHit(owner, target, damage, v(MythicType.GUARDIAN, "knockback"));
    var event = target.getLastDamageCause();
    if (event != previous && plugin.combat.landed(event))
      target.getWorld().playSound(target.getLocation(), "minecraft:enchant.thorns.hit", 1, 1);
  }

  private void guardianImpactParticles(Location impact) {
    double radius = v(MythicType.GUARDIAN, "impact-radius");
    if (radius <= 0) return;
    var random = java.util.concurrent.ThreadLocalRandom.current();
    int count = settings.integer(MythicType.GUARDIAN, "impact-particles");
    for (int i = 0; i < count; i++) {
      double angle = i * Math.PI * 2 / Math.max(1, count);
      double height = i % 3 == 0 ? 0 : random.nextDouble(-1, 1);
      double distance = i % 3 == 0 ? radius : Math.cbrt(random.nextDouble()) * radius;
      double horizontal = Math.sqrt(1 - height * height);
      Location point =
          impact
              .clone()
              .add(
                  Math.cos(angle) * horizontal * distance,
                  height * distance,
                  Math.sin(angle) * horizontal * distance);
      World world = point.getWorld();
      if (point.getY() < world.getMinHeight()
          || point.getY() >= world.getMaxHeight()
          || !world.isChunkLoaded(point.getBlockX() >> 4, point.getBlockZ() >> 4)
          || point.getBlock().getType().isSolid()) continue;
      world.spawnParticle(
          i % 3 == 0 ? Particle.SPLASH : Particle.WHITE_SMOKE, point, 1, 0, 0, 0, .015);
    }
  }

  private void clearCrack(Charge c) {
    if (c.block == null) return;
    for (Player p : c.block.getWorld().getPlayers())
      p.sendBlockDamage(c.block.getLocation(), 0, c.sourceId);
    c.block = null;
  }

  private void cancelCharge(Player p) {
    var c = charges.remove(p.getUniqueId());
    if (c != null) {
      stopChargeSounds(c);
      clearCrack(c);
      hideBar(p);
      if (c.geyser
          || c.firing
              && c.released < 0
              && p.hasActiveItem()
              && p.getActiveItemHand() == c.hand
              && c.id.equals(Items.id(p.getActiveItem())))
        p.clearActiveItem();
    }
    plugin.nativeBridge.endBeam(p);
  }

  private void passives(Player p) {
    var a = plugin.protection.inventory(p);
    boolean speed = false;
    if (a != null && settings.passive(a.type) && p.hasPermission("mythicitems.use"))
      switch (a.type) {
        case GUARDIAN -> {
          if (p.isInWaterOrRain()) {
            if (settings.on(a.type, "grace")) effect(p, PotionEffectType.DOLPHINS_GRACE, 1, 1);
            if (settings.on(a.type, "breathing")) effect(p, PotionEffectType.WATER_BREATHING, 1, 1);
            effect(p, PotionEffectType.STRENGTH, settings.integer(a.type, "strength"), 1);
          }
          p.removePotionEffect(PotionEffectType.MINING_FATIGUE);
          for (Guardian guardian : p.getWorld().getNearbyEntitiesByType(Guardian.class, p.getLocation(), 32))
            if (p.equals(guardian.getTarget())) guardian.setTarget(null);
        }
        case SCULK -> {
          if (settings.on(a.type, "darkness")) p.removePotionEffect(PotionEffectType.DARKNESS);
          for (Warden w : p.getWorld().getNearbyEntitiesByType(Warden.class, p.getLocation(), 64)) {
            w.clearAnger(p);
            if (p.equals(w.getTarget())) w.setTarget(null);
          }
        }
        case DIAL -> {
          if (p.getLocation().getBlock().getBiome() == Biome.PALE_GARDEN)
            effect(p, PotionEffectType.RESISTANCE, settings.integer(a.type, "resistance"), 1);
          for (Creaking creaking :
              p.getWorld().getNearbyEntitiesByType(Creaking.class, p.getLocation(), 32))
            if (p.equals(creaking.getTarget())) {
              creaking.setTarget(null);
              creaking.deactivate();
            }
          Player target = look(p, v(a.type, "range"), false);
          speed =
              target != null
                  && target
                          .getEyeLocation()
                          .getDirection()
                          .dot(
                              p.getEyeLocation()
                                  .toVector()
                                  .subtract(target.getEyeLocation().toVector())
                                  .normalize())
                      < .35;
        }
        case TOTEM -> {}
        default -> {}
      }
    modifier(
        p,
        Attribute.MOVEMENT_SPEED,
        SPEED,
        speed ? v(MythicType.DIAL, "speed") : 0,
        AttributeModifier.Operation.ADD_SCALAR);
    var curse = plugin.protection.bound(p);
    infectionHealth(p);
    modifier(
        p,
        Attribute.ATTACK_DAMAGE,
        ATTACK,
        undead(p) ? v(curse.type, "base-bonus") : 0,
        AttributeModifier.Operation.ADD_NUMBER);
    if (undead(p)) {
      if (settings.on(curse.type, "ignore"))
        for (Mob mob : p.getWorld().getNearbyEntitiesByType(Mob.class, p.getLocation(), 32))
          if (Tag.ENTITY_TYPES_UNDEAD.isTagged(mob.getType())
              && p.equals(mob.getTarget())
              && !retaliations.getOrDefault(mob.getUniqueId(), Set.of()).contains(p.getUniqueId()))
            mob.setTarget(null);
      if (settings.on(curse.type, "potions")) {
        p.removePotionEffect(PotionEffectType.POISON);
        p.removePotionEffect(PotionEffectType.REGENERATION);
      }
      var w = p.getWorld();
      if (settings.on(curse.type, "sunburn")
          && w.getEnvironment() == World.Environment.NORMAL
          && w.getTime() < 12000
          && !w.hasStorm()
          && Items.empty(p.getInventory().getHelmet())
          && !p.isInWater()
          && w.getHighestBlockYAt(p.getLocation()) <= p.getLocation().getBlockY()
          && p.getLocation().getBlock().getLightFromSky() >= 15)
        p.setFireTicks(Math.max(p.getFireTicks(), 40));
    }
  }

  private void modifier(
      Player p,
      Attribute attr,
      NamespacedKey key,
      double amount,
      AttributeModifier.Operation operation) {
    var instance = p.getAttribute(attr);
    if (instance == null) return;
    var old = instance.getModifier(key);
    if (old != null && old.getAmount() == amount) return;
    if (old != null) instance.removeModifier(old);
    if (amount != 0) instance.addTransientModifier(new AttributeModifier(key, amount, operation));
  }

  void clearUndead(Player p) {
    var timers = cooldownBars.get(p.getUniqueId());
    if (timers != null) {
      var recovery = timers.remove("Next maximum heart");
      if (recovery != null) plugin.bossBars.hide(p, recovery);
      if (timers.isEmpty()) cooldownBars.remove(p.getUniqueId());
    }
    plugin.hearts.clearModifier(p);
    modifier(p, Attribute.ATTACK_DAMAGE, ATTACK, 0, AttributeModifier.Operation.ADD_NUMBER);
    modifier(p, Attribute.MAX_HEALTH, INFECTION, 0, AttributeModifier.Operation.ADD_NUMBER);
    if (!p.isDead() && p.getHealth() > maxHealth(p)) p.setHealth(maxHealth(p));
  }

  private double maxHealth(Player p) {
    return Objects.requireNonNull(p.getAttribute(Attribute.MAX_HEALTH)).getValue();
  }

  private void effect(Player p, PotionEffectType type, int level, double seconds) {
    if (level > 0)
      p.addPotionEffect(
          new PotionEffect(type, (int) Math.ceil(seconds * 20), level - 1, true, false, true));
  }

  private Player look(Player p, double range, boolean offensive) {
    var hit =
        p.getWorld()
            .rayTrace(
                p.getEyeLocation(),
                p.getEyeLocation().getDirection(),
                range,
                FluidCollisionMode.NEVER,
                true,
                .15,
                e ->
                    e instanceof Player other
                        && (offensive
                            ? eligible(p, other)
                            : !other.equals(p)
                                && !other.isDead()
                                && other.getGameMode() != GameMode.SPECTATOR));
    if (hit != null && hit.getHitEntity() instanceof Player other) return other;
    if (offensive || v(MythicType.DIAL, "aim-angle") <= 0) return null;
    Location eye = p.getEyeLocation();
    Vector forward = eye.getDirection();
    double minimumDot = Math.cos(Math.toRadians(v(MythicType.DIAL, "aim-angle")));
    return p.getWorld().getPlayers().stream()
        .filter(
            other ->
                !other.equals(p) && !other.isDead() && other.getGameMode() != GameMode.SPECTATOR)
        .filter(
            other ->
                other.getBoundingBox().getCenter().distanceSquared(eye.toVector()) <= range * range)
        .filter(other -> aimDot(eye, forward, other) >= minimumDot)
        .filter(other -> guardianVisible(eye, other))
        .sorted(
            java.util.Comparator.<Player>comparingDouble(other -> -aimDot(eye, forward, other))
                .thenComparingDouble(
                    other -> other.getBoundingBox().getCenter().distanceSquared(eye.toVector()))
                .thenComparing(Player::getUniqueId))
        .findFirst()
        .orElse(null);
  }

  private static double aimDot(Location eye, Vector forward, Player other) {
    Vector delta = other.getBoundingBox().getCenter().subtract(eye.toVector());
    return delta.lengthSquared() < 1e-8 ? 1 : forward.dot(delta.normalize());
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void teleport(PlayerTeleportEvent e) {
    suspend(e.getPlayer());
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void orb(PlayerPickupExperienceEvent e) {
    Player p = e.getPlayer();
    if (!passive(p, MythicType.SCULK)) return;
    var a = plugin.protection.inventory(p);
    if (!a.absorbXp) return;
    int available = e.getExperienceOrb().getExperience();
    int deposit =
        Math.min(
            available, Math.max(0, StateStore.xpAtLevel(settings.integer(a.type, "cap")) - a.xp));
    if (deposit <= 0) return;
    a.xp += deposit;
    plugin.store.save();
    if (deposit == available) {
      e.setCancelled(true);
      e.getExperienceOrb().remove();
    } else e.getExperienceOrb().setExperience(available - deposit);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void xp(PlayerExpChangeEvent e) {
    if (!passive(e.getPlayer(), MythicType.SCULK) || e.getAmount() <= 0) return;
    var a = plugin.protection.inventory(e.getPlayer());
    if (!a.absorbXp) return;
    int n =
        Math.min(
            e.getAmount(),
            Math.max(0, StateStore.xpAtLevel(settings.integer(a.type, "cap")) - a.xp));
    a.xp += n;
    e.setAmount(e.getAmount() - n);
    if (n > 0) plugin.store.save();
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void game(GenericGameEvent e) {
    if (e.getEntity() instanceof Player p && passive(p, MythicType.SCULK)) e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void vibration(BlockReceiveGameEvent e) {
    if (e.getEntity() instanceof Player p && passive(p, MythicType.SCULK)) e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void anger(WardenAngerChangeEvent e) {
    if (e.getTarget() instanceof Player p
        && passive(p, MythicType.SCULK)
        && e.getNewAnger() > e.getOldAnger()) e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void guardianFatigue(EntityPotionEffectEvent e) {
    if (e.getEntity() instanceof Player p
        && e.getNewEffect() != null
        && e.getNewEffect().getType() == PotionEffectType.MINING_FATIGUE
        && passive(p, MythicType.GUARDIAN)) e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void target(EntityTargetLivingEntityEvent e) {
    UUID owner = Summons.owner(e.getEntity());
    if (owner != null && e.getEntity() instanceof Mob mob) {
      Player p = plugin.getServer().getPlayer(owner);
      if (e.getTarget() != null && (p == null || !summons.canAttack(mob, p, e.getTarget()))) {
        e.setCancelled(true);
        e.setTarget(null);
      }
      return;
    }
    if (!(e.getTarget() instanceof Player p)) return;
    boolean protect =
        e.getEntity() instanceof Warden && passive(p, MythicType.SCULK)
            || e.getEntity() instanceof Creaking && passive(p, MythicType.DIAL)
            || e.getEntity() instanceof Guardian && passive(p, MythicType.GUARDIAN);
    if (e.getEntity() instanceof LivingEntity mob
        && Tag.ENTITY_TYPES_UNDEAD.isTagged(mob.getType())
        && undead(p)
        && settings.on(plugin.protection.bound(p).type, "ignore"))
      protect |= !retaliations.getOrDefault(mob.getUniqueId(), Set.of()).contains(p.getUniqueId());
    if (protect) {
      e.setCancelled(true);
      e.setTarget(null);
      if (e.getEntity() instanceof Warden w) w.clearAnger(p);
    }
  }

  private Player attacker(EntityDamageByEntityEvent e) {
    Entity direct = e.getDamager();
    if (direct instanceof Player p) return p;
    if (direct instanceof Projectile projectile && projectile.getShooter() instanceof Player p)
      return p;
    UUID owner = Summons.owner(damageOrigin(direct));
    return owner == null ? null : plugin.getServer().getPlayer(owner);
  }

  private Entity damageOrigin(Entity direct) {
    return direct instanceof Projectile projectile
            && projectile.getShooter() instanceof Entity shooter
        ? shooter
        : direct;
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void attack(EntityDamageByEntityEvent e) {
    Player source = attacker(e);
    Entity origin = damageOrigin(e.getDamager());
    if (origin instanceof Guardian
        && e.getEntity() instanceof Player victim
        && passive(victim, MythicType.GUARDIAN)) {
      e.setCancelled(true);
      return;
    }
    UUID owner = Summons.owner(origin);
    if (owner != null
        && !active(
            source,
            origin instanceof Creaking
                ? MythicType.DIAL
                : origin instanceof EvokerFangs ? MythicType.TOTEM : MythicType.BLAZING)) {
      e.setCancelled(true);
      return;
    }
    if (owner != null
        && e.getEntity() instanceof LivingEntity target
        && (source == null
            || !(origin instanceof Mob m
                ? summons.canAttack(m, source, target)
                : eligibleWild(source, target)))) {
      e.setCancelled(true);
      return;
    }
    if (e.getDamager() instanceof WitherSkull skull
        && skull.getPersistentDataContainer().has(SKULL)) {
      if (!active(source, MythicType.BLAZING)) {
        e.setCancelled(true);
        return;
      }
      if (e.getEntity() instanceof LivingEntity living
          && source != null
          && !eligibleWild(source, living)) {
        e.setCancelled(true);
        return;
      }
      e.setDamage(v(MythicType.BLAZING, "damage"));
    }
    if (e.getEntity() instanceof Player victim
        && undead(victim)
        && !(plugin.angels.abilityHit(e) || plugin.combat.abilityHit(e))
        && source != null
        && e.getDamager() instanceof Player
        && (e.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK
            || e.getCause() == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK)
        && settings.on(plugin.protection.bound(victim).type, "smite")) {
      int smite = source.getInventory().getItemInMainHand().getEnchantmentLevel(Enchantment.SMITE);
      e.setDamage(e.getDamage() + smite * 2.5);
    }
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void attacked(EntityDamageByEntityEvent e) {
    if (!plugin.combat.landed(e)) return;
    Player source = attacker(e);
    if (source != null && e.getEntity() instanceof LivingEntity target) {
      Entity origin = damageOrigin(e.getDamager());
      if (Summons.owner(origin) != null)
        plugin.deaths.mark(e, source, origin instanceof Creaking ? MythicAttack.GARDEN
            : origin instanceof EvokerFangs ? MythicAttack.FANGS : MythicAttack.LEGION);
      else if (e.getDamager() instanceof WitherSkull skull
          && skull.getPersistentDataContainer().has(SKULL))
        plugin.deaths.mark(e, source, MythicAttack.SALVO);
      else if (e.getDamager() instanceof Player && passive(source, MythicType.BLAZING)
          && !plugin.angels.abilityHit(e) && !plugin.combat.abilityHit(e)
          && (e.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK
              || e.getCause() == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK))
        plugin.deaths.mark(e, source, MythicAttack.INFECTION);
      wrath.slow(e, target);
      credit.put(target.getUniqueId(), source.getUniqueId());
      creditTime.put(target.getUniqueId(), tick);
      summons.assist(source, target);
      if (Tag.ENTITY_TYPES_UNDEAD.isTagged(target.getType()) && Summons.owner(target) == null)
        retaliations
            .computeIfAbsent(target.getUniqueId(), k -> new HashSet<>())
            .add(source.getUniqueId());
      if (e.getDamager() instanceof Player
          && passive(source, MythicType.BLAZING)
          && eligibleWild(source, target)
          && isNight(source.getWorld())
          && settings.on(MythicType.BLAZING, "wither-level"))
        plugin.deaths.wither(source, target, () -> target.addPotionEffect(
            new PotionEffect(
                PotionEffectType.WITHER,
                (int) (v(MythicType.BLAZING, "wither-time") * 20),
                settings.integer(MythicType.BLAZING, "wither-level") - 1)));
      if (target instanceof Player victim) {
        cureHits.remove(victim.getUniqueId());
        var victimHeart = plugin.protection.bound(victim);
        if (!plugin.combat.revived(e)
            && victimHeart != null
            && victimHeart.type.undead()
            && !(plugin.angels.abilityHit(e) || plugin.combat.abilityHit(e))
            && e.getDamager() instanceof Player
            && source.getInventory().getItemInMainHand().getEnchantmentLevel(Enchantment.SMITE) > 0
            && victim.hasPotionEffect(PotionEffectType.WEAKNESS)
            && e.getFinalDamage() >= victim.getHealth()) cureHits.add(victim.getUniqueId());
        if (!plugin.combat.revived(e)
            && victimHeart != null
            && victimHeart.type.angel()
            && plugin.protection.bound(source) == null
            && e.getDamager() instanceof Player
            && e.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK
            && e.isCritical()
            && !plugin.combat.abilityHit(e)
            && source.getInventory().getItemInMainHand().getType().name().endsWith("_AXE")
            && e.getFinalDamage() >= victim.getHealth()) cureHits.add(victim.getUniqueId());
      }
    }
    if (e.getEntity() instanceof Player victim && e.getDamager() instanceof LivingEntity target)
      summons.assist(victim, target);
    if (Summons.owner(e.getDamager()) != null
        && e.getDamager() instanceof Creaking
        && e.getEntity() instanceof LivingEntity target) creakingDrain.hit(target);
  }

  static boolean isNight(World world) {
    return world.getTime() >= 13000 && world.getTime() < 23000;
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void damage(EntityDamageEvent e) {
    if (!(e.getEntity() instanceof Player p) || swapped.contains(p.getUniqueId())) return;
    if (undead(p)
        && settings.on(plugin.protection.bound(p).type, "potions")
        && e.getCause() == EntityDamageEvent.DamageCause.MAGIC
        && instantEffects.remove(p.getUniqueId()) == PotionEffectType.INSTANT_DAMAGE) {
      e.setCancelled(true);
      p.setHealth(Math.min(maxHealth(p), p.getHealth() + e.getDamage() * 2 / 3));
    }
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void instantEffect(EntityEffectTickEvent e) {
    if (!(e.getEntity() instanceof Player p)
        || !undead(p)
        || !settings.on(plugin.protection.bound(p).type, "potions")) return;
    if (e.getType() != PotionEffectType.INSTANT_HEALTH
        && e.getType() != PotionEffectType.INSTANT_DAMAGE) return;
    instantEffects.put(p.getUniqueId(), e.getType());
    plugin
        .getServer()
        .getScheduler()
        .runTask(plugin, () -> instantEffects.remove(p.getUniqueId(), e.getType()));
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void damaged(EntityDamageEvent e) {
    if (e.getEntity() instanceof Player p) {
      Charge c = charges.get(p.getUniqueId());
      if (c != null && c.type == MythicType.GUARDIAN
          && (c.geyser ? plugin.combat.accepted(e) : plugin.combat.landed(e))) suspend(p);
      if (!(e instanceof EntityDamageByEntityEvent)
          && e.getCause() != EntityDamageEvent.DamageCause.WITHER) cureHits.remove(p.getUniqueId());
    }
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void geyserDamageResult(EntityDamageEvent event) {
    geysers.damageEvent(event);
    barrage.damageEvent(event);
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void regain(EntityRegainHealthEvent e) {
    if (!(e.getEntity() instanceof Player p)
        || !undead(p)
        || !settings.on(plugin.protection.bound(p).type, "potions")
        || swapped.contains(p.getUniqueId())) return;
    if (e.getRegainReason() == EntityRegainHealthEvent.RegainReason.MAGIC_REGEN) {
      e.setCancelled(true);
      return;
    }
    if (e.getRegainReason() == EntityRegainHealthEvent.RegainReason.MAGIC
        && instantEffects.remove(p.getUniqueId()) == PotionEffectType.INSTANT_HEALTH) {
      e.setCancelled(true);
      swapped.add(p.getUniqueId());
      if (!plugin.angels.invertPoolHealing(p, e.getAmount() * 1.5)) p.damage(e.getAmount() * 1.5);
      swapped.remove(p.getUniqueId());
    }
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void potion(EntityPotionEffectEvent e) {
    if (e.getEntity() instanceof Player p
        && passive(p, MythicType.SCULK)
        && settings.on(MythicType.SCULK, "darkness")
        && e.getNewEffect() != null
        && e.getModifiedType() == PotionEffectType.DARKNESS) {
      e.setCancelled(true);
      return;
    }
    if (e.getEntity() instanceof Player p
        && undead(p)
        && settings.on(plugin.protection.bound(p).type, "potions")
        && e.getNewEffect() != null
        && (e.getModifiedType() == PotionEffectType.POISON
            || e.getModifiedType() == PotionEffectType.REGENERATION)) e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void resurrect(EntityResurrectEvent e) {
    if (!(e.getEntity() instanceof Player p)) return;
    var bound = plugin.protection.bound(p);
    if (bound != null
        && bound.type.angel()
        && plugin.protection.eligible(p, bound)
        && settings.passive(bound.type)) {
      e.setCancelled(true);
      return;
    }
    if (undead(p)) {
      e.setCancelled(true);
      return;
    }
    if (e.getHand() != null) return;
    var a = plugin.protection.physicallyHeld(p);
    if (a == null || a.type != MythicType.TOTEM || !passive(p, MythicType.TOTEM)) return;
    if (a.charges <= 0) return;
    a.charges--;
    plugin.store.save();
    double previousAbsorption = p.getAbsorptionAmount();
    PotionEffect previousAbsorptionEffect = p.getPotionEffect(PotionEffectType.ABSORPTION);
    e.setCancelled(false);
    plugin.nativeBridge.prepareRevivalAnimation(p, plugin.items.make(a));
    plugin
        .getServer()
        .getScheduler()
        .runTask(
            plugin,
            () -> {
              if (p.isDead() || !p.isOnline()) return;
              for (var stack : p.getInventory().getContents()) plugin.items.refresh(stack);
              if (!settings.passive(a.type) || !plugin.protection.eligible(p, a)) return;
              double old = previousAbsorption;
              p.removePotionEffect(PotionEffectType.ABSORPTION);
              if (previousAbsorptionEffect != null) p.addPotionEffect(previousAbsorptionEffect);
              p.setAbsorptionAmount(previousAbsorption);
              clearRage(p);
              Map<PotionEffectType, PotionEffect> previous = new HashMap<>();
              for (var type : List.of(PotionEffectType.STRENGTH, PotionEffectType.SPEED))
                previous.put(type, p.getPotionEffect(type));
              rageHearts(p, v(a.type, "rage"));
              effect(
                  p,
                  PotionEffectType.STRENGTH,
                  settings.integer(a.type, "strength"),
                  v(a.type, "rage"));
              effect(
                  p, PotionEffectType.SPEED, settings.integer(a.type, "speed"), v(a.type, "rage"));
              Map<PotionEffectType, PotionEffect> applied = new HashMap<>();
              previous.forEach(
                  (type, before) -> {
                    var after = p.getPotionEffect(type);
                    if (after != null && !after.equals(before)) applied.put(type, after);
                  });
              rages.put(
                  p.getUniqueId(),
                  new Rage(
                      tick + (long) (v(a.type, "healing") * 20),
                      tick + (long) (v(a.type, "rage") * 20),
                      maxHealth(p) / (v(a.type, "healing") * 20),
                      old,
                      tick,
                      previous,
                      applied));
              activationFeedback(p, MythicType.TOTEM, false);
              for (var stack : p.getInventory().getContents()) plugin.items.refresh(stack);
            });
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void resurrected(EntityResurrectEvent e) {
    if (e.getEntity() instanceof Player p) cureHits.remove(p.getUniqueId());
  }

  void cancelHeartDeath(Player player) {
    cureHits.remove(player.getUniqueId());
    credit.remove(player.getUniqueId());
    creditTime.remove(player.getUniqueId());
    cancelCharge(player);
    player.clearActiveItem();
  }

  @EventHandler(priority = EventPriority.HIGH)
  public void death(PlayerDeathEvent e) {
    wrath.stop(e.getEntity().getUniqueId());
    Player victim = e.getEntity();
    creakingDrain.restore(victim);
    barrage.restore(victim);
    barrage.stop(victim.getUniqueId());
    cancelCharge(victim);
    hideCooldowns(victim);
    dormant.clear(victim);
    hideBar(victim);
    clearRage(victim);
    var heart = plugin.protection.bound(victim);
    if (cureHits.remove(victim.getUniqueId()) && heart != null) {
      e.getDrops().removeIf(s -> heart.id.equals(Items.id(s)));
      plugin.protection.cure(victim);

      return;
    }
    UUID owner = credit.remove(victim.getUniqueId());
    long last = creditTime.getOrDefault(victim.getUniqueId(), Long.MIN_VALUE);
    creditTime.remove(victim.getUniqueId());
    Player killer = victim.getKiller();
    if (killer == null && owner != null && tick - last <= 200)
      killer = plugin.getServer().getPlayer(owner);
    var killerHeart = killer == null ? null : plugin.protection.bound(killer);
    if (killerHeart != null
        && plugin.protection.eligible(killer, killerHeart)
        && settings.passive(killerHeart.type)) {
      var parent =
          killerHeart.type.child() ? plugin.store.artifacts.get(killerHeart.parent) : killerHeart;
      if (parent == null || !settings.passive(parent.type) || !settings.on(parent.type, "cursing"))
        return;
      if (heart != null && heart.type.child() && heart.type.angel() != killerHeart.type.angel()) {
        e.getDrops().removeIf(s -> heart.id.equals(Items.id(s)));
        plugin.protection.convert(victim, parent);
        return;
      }
      if (heart != null) return;
      plugin.protection.curse(victim, parent);
    }
  }

  @EventHandler
  public void mobDeath(EntityDeathEvent e) {
    barrage.restore(e.getEntity());
    if (Summons.owner(e.getEntity()) != null) {
      e.getDrops().clear();
      e.setDroppedExp(0);
    }
    retaliations.remove(e.getEntity().getUniqueId());
    if (!(e.getEntity() instanceof Player)) credit.remove(e.getEntity().getUniqueId());
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void explode(EntityExplodeEvent e) {
    if (e.getEntity() instanceof WitherSkull skull
        && skull.getPersistentDataContainer().has(SKULL)
        && !active(skullOwner(skull), MythicType.BLAZING)) {
      e.setCancelled(true);
      return;
    }
    if (e.getEntity() instanceof WitherSkull skull
        && skull.getPersistentDataContainer().has(SKULL)
        && !settings.on(MythicType.BLAZING, "terrain")) e.blockList().clear();
  }

  private Player skullOwner(WitherSkull skull) {
    if (skull.getShooter() instanceof Player shooter) return shooter;
    String id = skull.getPersistentDataContainer().get(SKULL, PersistentDataType.STRING);
    try {
      return id == null ? null : plugin.getServer().getPlayer(UUID.fromString(id));
    } catch (IllegalArgumentException ex) {
      return null;
    }
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void skullExplosionSound(EntityExplodeEvent e) {
    if (e.getEntity() instanceof WitherSkull skull
        && skull.isCharged()
        && skull.getPersistentDataContainer().has(SKULL))
      e.getLocation()
          .getWorld()
          .playSound(e.getLocation(), "minecraft:entity.firework_rocket.twinkle", 1, 1);
  }

  @EventHandler
  public void load(EntitiesLoadEvent e) {
    e.getEntities()
        .forEach(
            entity -> {
              summons.adopt(entity);
              creakingDrain.adopt(entity);
              barrage.adopt(entity);
              if (entity instanceof WitherSkull skull
                  && skull.getPersistentDataContainer().has(SKULL)) {
                var data = skull.getPersistentDataContainer();
                var legacyCreated = new NamespacedKey("mythicitems", "skull_created");
                boolean legacy = !data.has(SKULL_CREATED);
                long created =
                    data.getOrDefault(
                        legacy ? legacyCreated : SKULL_CREATED, PersistentDataType.LONG, 0L);
                if (created
                    <= plugin
                        .getConfig()
                        .getLong(legacy ? "skull-purge" : "skull-purge-epoch", -1L)) skull.remove();
                else {
                  if (legacy)
                    data.set(
                        SKULL_CREATED, PersistentDataType.LONG, plugin.store.nextEntitySequence());
                  data.remove(legacyCreated);
                  plugin.nativeBridge.adoptSkull(skull);
                }
              }
            });
  }

  @EventHandler
  public void join(PlayerJoinEvent event) {
    creakingDrain.adopt(event.getPlayer());
    barrage.adopt(event.getPlayer());
  }

  private void bar(Player p, String title, double progress, BossBar.Color color) {
    BossBar bar =
        bars.computeIfAbsent(
            p.getUniqueId(),
            key -> {
              var b = BossBar.bossBar(Component.empty(), 0, color, BossBar.Overlay.PROGRESS);
              plugin.bossBars.show(p, "charge", 200, b);
              return b;
            });
    Charge charge = charges.get(p.getUniqueId());
    var held = plugin.protection.inventory(p);
    MythicType type = charge != null ? charge.type : held != null ? held.type : MythicType.GUARDIAN;
    bar.name(Items.text(title, type.color));
    bar.progress((float) Math.max(0, Math.min(1, progress)));
    bar.color(barColor(type));
  }

  private void hideBar(Player p) {
    var b = bars.remove(p.getUniqueId());
    if (b != null) plugin.bossBars.hide(p, b);
  }

  @EventHandler
  public void quit(PlayerQuitEvent e) {
    wrath.stop(e.getPlayer().getUniqueId());
    barrage.stop(e.getPlayer().getUniqueId());
    Player p = e.getPlayer();
    cancelCharge(p);
    hideBar(p);
    hideCooldowns(p);
    dormant.clear(p);
    clearUndead(p);
    plugin.angels.depart(p);
    clearRage(p);
    modifier(p, Attribute.MOVEMENT_SPEED, SPEED, 0, AttributeModifier.Operation.ADD_SCALAR);
    plugin.store.save();
  }

  void refresh() {
    for (Player p : plugin.getServer().getOnlinePlayers()) {
      passives(p);
      Rage rage = rages.get(p.getUniqueId());
      if (rage != null) rageHearts(p, Math.max(.05, (rage.end - tick) / 20.0));
    }
    plugin.angels.refresh();
  }

  private void rageHearts(Player p, double seconds) {
    double health = p.getHealth();
    int hearts = settings.integer(MythicType.TOTEM, "absorption");
    p.removePotionEffect(PotionEffectType.HEALTH_BOOST);
    if (hearts > 0) effect(p, PotionEffectType.HEALTH_BOOST, Math.max(1, hearts / 2), seconds);
    modifier(
        p,
        Attribute.MAX_HEALTH,
        RAGE_HEALTH,
        hearts > 0 ? hearts * 2 - Math.max(1, hearts / 2) * 4 : 0,
        AttributeModifier.Operation.ADD_NUMBER);
    if (!p.isDead()) p.setHealth(Math.min(health, maxHealth(p)));
  }

  boolean eligibleWild(Player owner, LivingEntity target) {
    if (target instanceof Player || target instanceof Enemy) return eligible(owner, target);
    if (target.equals(owner)
        || target.isDead()
        || target instanceof ArmorStand
        || plugin.combat.allies(owner, target)
        || target instanceof Tameable t && t.isTamed()) return false;
    UUID summon = Summons.owner(target);
    var team = owner.getScoreboard().getEntryTeam(owner.getName());
    return (summon == null || !summon.equals(owner.getUniqueId()))
        && (team == null || !team.hasEntry(target.getUniqueId().toString()));
  }

  void refreshInfections() {
    for (Player p : plugin.getServer().getOnlinePlayers()) infectionHealth(p);
  }

  private void infectionHealth(Player p) {
    var parent = plugin.protection.bound(p);
    double hearts =
        parent != null
                && parent.type == MythicType.BLAZING
                && plugin.protection.eligible(p, parent)
                && settings.passive(parent.type)
            ? Math.min(
                v(parent.type, "infection-cap"),
                plugin.store.infected(parent.id) * v(parent.type, "infection-hearts"))
            : 0;
    modifier(
        p, Attribute.MAX_HEALTH, INFECTION, hearts * 2, AttributeModifier.Operation.ADD_NUMBER);
    if (!p.isDead() && p.getHealth() > maxHealth(p)) p.setHealth(maxHealth(p));
  }

  void purge(MythicType type) {
    if (type == MythicType.ZEPHYR) zephyr.purge();
    if (type == MythicType.DIAL) {
      barrage.purge();
      plugin
          .getConfig()
          .set("creaking-purge-epoch", plugin.getConfig().getLong("creaking-purge-epoch", 0) + 1);
      plugin.saveConfig();
      for (World world : plugin.getServer().getWorlds())
        for (Entity entity : world.getEntities())
          if (entity instanceof LivingEntity living) creakingDrain.restore(living);
    }
    if (type == MythicType.SERAPH) plugin.angels.purge();
    if (type == MythicType.TOTEM) wrath.clear();
    if (type == MythicType.SCULK) sculkParticles.clear();
    for (Player p : plugin.getServer().getOnlinePlayers()) {
      Charge c = charges.get(p.getUniqueId());
      if (c != null
          && (c.type == type || type.heart() && !type.child() && c.type == type.childType()))
        cancelCharge(p);
      hideCooldowns(p);
      if (type == MythicType.TOTEM) clearRage(p);
    }
    summons.purge(type);
    terrain.purge(type);
    if (type == MythicType.BLAZING) {
      plugin.getConfig().set("skull-purge-epoch", plugin.store.nextEntitySequence());
      plugin.getConfig().set("skull-purge", Long.MAX_VALUE);
      plugin.store.save();
      plugin.saveConfig();
      for (World w : plugin.getServer().getWorlds())
        for (WitherSkull skull : w.getEntitiesByClass(WitherSkull.class))
          if (skull.getPersistentDataContainer().has(SKULL)) skull.remove();
    }
  }

  @EventHandler
  public void wrathWorldChange(PlayerChangedWorldEvent e) {
    wrath.stop(e.getPlayer().getUniqueId());
    barrage.stop(e.getPlayer().getUniqueId());
  }

  private void hideCooldowns(Player p) {
    var previous = cooldownBars.remove(p.getUniqueId());
    if (previous != null) previous.values().forEach(b -> plugin.bossBars.hide(p, b));
  }

  private record Timer(
      MythicType type,
      String title,
      double remaining,
      double total,
      boolean countdown,
      boolean resource) {}

  private void updateCooldowns(Player p) {
    if (p.isDead()) {
      hideCooldowns(p);
      return;
    }
    var a = plugin.protection.inventory(p);
    Map<String, Timer> timers = new LinkedHashMap<>();
    var heart = plugin.protection.bound(p);
    boolean heartPassive =
        heart != null && plugin.protection.eligible(p, heart) && settings.passive(heart.type);
    if (heartPassive && heart.healthDeficit > 0)
      timers.put(
          "recovery:heart",
          new Timer(
              heart.type,
              "Next maximum heart",
              Math.max(0, HeartRevival.RECOVERY_TICKS - heart.healthRecoveryTicks) / 20.0,
              HeartRevival.RECOVERY_TICKS / 20.0,
              true,
              false));
    if (a != null && settings.active(a.type) && p.hasPermission("mythicitems.use")) {
      for (var ability : MythicAbility.values()) {
        if (ability.type != a.type || ability.setting == null || ability == MythicAbility.OPEN)
          continue;
        long remaining = MythicAbility.remaining(a, ability.key, plugin.store.gameTick);
        if (remaining > 0)
          timers.put(
              ability.barId(),
              new Timer(
                  a.type,
                  ability.title,
                  remaining / 20.0,
                  a.cooldownDurations.getOrDefault(
                          ability.key, StateStore.ticks(v(a.type, ability.setting)))
                      / 20.0,
                  true,
                  false));
      }
      if (a.type == MythicType.DIAL && p.getWorld().getEnvironment() == World.Environment.NORMAL) {
        long time = p.getWorld().getTime();
        boolean used =
            a.nights.getOrDefault(p.getWorld().getUID().toString(), Long.MIN_VALUE)
                == p.getWorld().getFullTime() / 24000;
        if (used || time < 13000 || time >= 23000)
          timers.put(
              "world:night",
              new Timer(
                  a.type,
                  MythicAbility.RECKONING.title + " · Next night",
                  ((time < 13000 && !used ? 13000 : 37000) - time) / 20.0,
                  1200,
                  true,
                  false));
      }
      if (a.type == MythicType.REND) {
        double remaining = plugin.pockets.creationRemaining() / 20.0;
        if (remaining > 0)
          timers.put(
              MythicAbility.OPEN.barId(),
              new Timer(
                  a.type,
                  MythicAbility.OPEN.title,
                  remaining,
                  plugin.pockets.creationDuration() / 20.0,
                  true,
                  false));
        plugin.pockets.recharge(a);
        boolean full = a.charges >= settings.integer(a.type, "cap");
        double interval = v(a.type, "recharge");
        double next = Math.max(0, interval - (plugin.store.gameTick - a.recharge) / 20.0);
        timers.put(
            "resource:blinks",
            new Timer(
                a.type,
                "Blinks " + a.charges + "/" + settings.integer(a.type, "cap"),
                full ? interval : next,
                interval,
                !full,
                true));
      }
    }
    if (a != null && settings.passive(a.type) && p.hasPermission("mythicitems.use")) {
      if (a.type == MythicType.SCULK)
        timers.put(
            "resource:sculk-bank",
            new Timer(
                a.type,
                "Sculk bank: "
                    + Items.format(StateStore.levelAtXp(a.xp))
                    + " / "
                    + settings.integer(a.type, "cap")
                    + " levels · Absorb mode: "
                    + (a.absorbXp ? "ON" : "OFF"),
                StateStore.levelAtXp(a.xp),
                settings.integer(a.type, "cap"),
                false,
                true));
      if (a.type == MythicType.TOTEM && a.charges < settings.integer(a.type, "cap")) {
        World world = plugin.store.primaryClock(plugin.getServer());
        if (world != null)
          timers.put(
              "world:totem-dawn",
              new Timer(
                  a.type,
                  "Next charge at dawn",
                  (24000 - Math.floorMod(world.getFullTime(), 24000)) / 20.0,
                  1200,
                  true,
                  false));
      }
    }
    if (heartPassive && heart.type.angel() && heart.charges == 0) {
      World world = plugin.store.primaryClock(plugin.getServer());
      if (world != null)
        timers.put(
            "world:angel-dawn",
            new Timer(
                heart.type,
                "Revival at dawn",
                (24000 - Math.floorMod(world.getFullTime(), 24000)) / 20.0,
                1200,
                true,
                false));
    }
    var visible = cooldownBars.computeIfAbsent(p.getUniqueId(), ignored -> new HashMap<>());
    for (var it = visible.entrySet().iterator(); it.hasNext(); ) {
      var entry = it.next();
      if (!timers.containsKey(entry.getKey())) {
        plugin.bossBars.hide(p, entry.getValue());
        it.remove();
      }
    }
    for (var entry : timers.entrySet()) {
      var timer = entry.getValue();
      var bar =
          visible.computeIfAbsent(
              entry.getKey(),
              ignored ->
                  BossBar.bossBar(
                      Component.empty(), 0, barColor(timer.type), BossBar.Overlay.PROGRESS));
      bar.name(
          Items.text(
              timer.title
                  + (timer.countdown ? " · " + (long) Math.ceil(timer.remaining) + "s" : ""),
              timer.type.color));
      bar.color(barColor(timer.type));
      bar.progress((float) Math.clamp(timer.remaining / Math.max(.01, timer.total), 0, 1));
      plugin.bossBars.show(p, entry.getKey(), timer.resource ? 20 : 300, bar);
    }
    if (visible.isEmpty()) cooldownBars.remove(p.getUniqueId());
  }

  private static BossBar.Color barColor(MythicType type) {
    return switch (type) {
      case GUARDIAN -> BossBar.Color.GREEN;
      case SCULK -> BossBar.Color.BLUE;
      case DIAL -> BossBar.Color.WHITE;
      case REND -> BossBar.Color.PINK;
      case TOTEM -> BossBar.Color.YELLOW;
      case SERAPH, NEPHILIM -> BossBar.Color.YELLOW;
      case ZEPHYR -> BossBar.Color.BLUE;
      case BLAZING -> BossBar.Color.RED;
      case WITHERED -> BossBar.Color.PURPLE;
    };
  }

  private void clearRage(Player p) {
    var rage = rages.remove(p.getUniqueId());
    if (rage == null) return;
    rage.applied.forEach(
        (type, granted) -> {
          var current = p.getPotionEffect(type);
          long elapsed = tick - rage.started;
          if (current == null
              || current.getAmplifier() != granted.getAmplifier()
              || current.isAmbient() != granted.isAmbient()
              || current.hasParticles() != granted.hasParticles()
              || current.hasIcon() != granted.hasIcon()
              || current.getDuration() != granted.getDuration()
                  && Math.abs(current.getDuration() - Math.max(0, granted.getDuration() - elapsed))
                      > 1) return;
          p.removePotionEffect(type);
          var before = rage.previous.get(type);
          if (before != null && (before.isInfinite() || before.getDuration() > elapsed))
            p.addPotionEffect(
                new PotionEffect(
                    type,
                    before.isInfinite()
                        ? PotionEffect.INFINITE_DURATION
                        : (int) (before.getDuration() - elapsed),
                    before.getAmplifier(),
                    before.isAmbient(),
                    before.hasParticles(),
                    before.hasIcon()));
        });
    p.removePotionEffect(PotionEffectType.HEALTH_BOOST);
    modifier(p, Attribute.MAX_HEALTH, RAGE_HEALTH, 0, AttributeModifier.Operation.ADD_NUMBER);
    if (!p.isDead() && p.getHealth() > maxHealth(p)) p.setHealth(maxHealth(p));
  }

  void shutdown() {
    absorbToggleCooldowns.clear();
    barrage.shutdown();
    zephyr.clear();
    if (plugin.angels != null) plugin.angels.shutdown();
    wrath.clear();
    sculkParticles.clear();
    for (Player p : plugin.getServer().getOnlinePlayers()) {
      cancelCharge(p);
      hideBar(p);
      hideCooldowns(p);
      dormant.clear(p);
      clearUndead(p);
      clearRage(p);
      modifier(p, Attribute.MOVEMENT_SPEED, SPEED, 0, AttributeModifier.Operation.ADD_SCALAR);
    }
  }
}
