package com.mythicitems;

import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.persistence.PersistentDataType;

final class Summons {
  static final NamespacedKey OWNER = new NamespacedKey("mythicitems", "summoner"),
      EXPIRY = new NamespacedKey("mythicitems", "expiry_tick"),
      CREATED = new NamespacedKey("mythicitems", "summon_created_epoch"),
      DAWN = new NamespacedKey("mythicitems", "dawn");
  private final MythicItemsPlugin plugin;
  private static final NamespacedKey
      LEGACY_CREATED = new NamespacedKey("mythicitems", "summon_created"),
      LEGACY_EXPIRY = new NamespacedKey("mythicitems", "expiry");
  private long formationTick;
  private final Map<UUID, Mob> mobs = new HashMap<>();
  private final Map<UUID, UUID> targets = new HashMap<>();
  private final Map<UUID, UUID> undeadTargets = new HashMap<>();

  Summons(MythicItemsPlugin plugin) {
    this.plugin = plugin;
    for (var w : plugin.getServer().getWorlds()) for (var e : w.getEntities()) adopt(e);
  }

  void adopt(Entity e) {
    if (e instanceof Mob m && owner(m) != null) {
      String type = m instanceof Creaking ? "dial" : "blazing";
      var data = m.getPersistentDataContainer();
      boolean legacy = !data.has(CREATED);
      long created =
          data.getOrDefault(legacy ? LEGACY_CREATED : CREATED, PersistentDataType.LONG, 0L);
      if (plugin.getConfig().getLong((legacy ? "summon-purge." : "summon-purge-epoch.") + type, -1)
          >= created) m.remove();
      else {
        if (legacy) data.set(CREATED, PersistentDataType.LONG, plugin.store.nextEntitySequence());
        if (!data.has(EXPIRY))
          data.set(
              EXPIRY,
              PersistentDataType.LONG,
              plugin.store.legacyDeadline(
                  data.getOrDefault(LEGACY_EXPIRY, PersistentDataType.LONG, 0L)));
        data.remove(LEGACY_CREATED);
        data.remove(LEGACY_EXPIRY);
        if (m instanceof Creaking) m.setInvulnerable(true);
        mobs.put(m.getUniqueId(), m);
      }
    }
  }

  static UUID owner(Entity e) {
    String s = e.getPersistentDataContainer().get(OWNER, PersistentDataType.STRING);
    try {
      return s == null ? null : UUID.fromString(s);
    } catch (IllegalArgumentException ex) {
      return null;
    }
  }

  void assist(Player p, LivingEntity target) {
    if (plugin.abilities.eligible(p, target)) targets.put(p.getUniqueId(), target.getUniqueId());
    if (plugin.abilities.eligibleWild(p, target))
      undeadTargets.put(p.getUniqueId(), target.getUniqueId());
  }

  void spawn(Player p, boolean creakings, int count, double seconds) {
    EntityType[] undead = {
      EntityType.WITHER_SKELETON,
      EntityType.ZOMBIE,
      EntityType.HUSK,
      EntityType.SKELETON,
      EntityType.PARCHED,
      EntityType.BOGGED
    };
    for (int i = 0; i < count; i++) {
      double angle = 2 * Math.PI * i / count;
      double radius = creakings ? formationRadius(count) : 4;
      Location l = p.getLocation().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
      if (!l.getWorld().isChunkLoaded(l.getBlockX() >> 4, l.getBlockZ() >> 4)) continue;
      for (int dy = 0; dy < 4 && !l.getBlock().isPassable(); dy++) l.add(0, 1, 0);
      if (!l.getBlock().isPassable() || !l.clone().add(0, 1, 0).getBlock().isPassable()) continue;
      Mob mob =
          (Mob)
              p.getWorld()
                  .spawnEntity(l, creakings ? EntityType.CREAKING : undead[i % undead.length]);
      mob.setPersistent(true);
      mob.setRemoveWhenFarAway(false);
      mob.setCanPickupItems(false);
      if (creakings) mob.setInvulnerable(true);
      mob.getPersistentDataContainer()
          .set(OWNER, PersistentDataType.STRING, p.getUniqueId().toString());
      mob.getPersistentDataContainer()
          .set(CREATED, PersistentDataType.LONG, plugin.store.nextEntitySequence());
      mob.getPersistentDataContainer()
          .set(
              EXPIRY,
              PersistentDataType.LONG,
              creakings ? Long.MAX_VALUE : plugin.store.gameTick + StateStore.ticks(seconds));
      if (creakings)
        mob.getPersistentDataContainer()
            .set(
                DAWN,
                PersistentDataType.LONG,
                (p.getWorld().getFullTime() / 24000) * 24000 + 23000);
      mob.customName(
          Items.text(
              p.getName() + "'s " + (creakings ? "Creaking" : "Undead"),
              creakings ? MythicType.DIAL.color : MythicType.BLAZING.color));
      mob.setCustomNameVisible(false);
      if (mob.getEquipment() != null) {
        if (!creakings) equip(mob, p);
        mob.getEquipment().setItemInMainHandDropChance(0);
        mob.getEquipment().setHelmetDropChance(0);
        mob.getEquipment().setChestplateDropChance(0);
        mob.getEquipment().setLeggingsDropChance(0);
        mob.getEquipment().setBootsDropChance(0);
        mob.getEquipment().setItemInOffHandDropChance(0);
      }
      mobs.put(mob.getUniqueId(), mob);
    }
  }

  void tick() {
    formationTick++;
    for (var iterator = mobs.values().iterator(); iterator.hasNext(); ) {
      Mob mob = iterator.next();
      if (!mob.isValid()) {
        iterator.remove();
        continue;
      }
      long
          expiry =
              mob.getPersistentDataContainer().getOrDefault(EXPIRY, PersistentDataType.LONG, 0L),
          dawn =
              mob.getPersistentDataContainer()
                  .getOrDefault(DAWN, PersistentDataType.LONG, Long.MAX_VALUE);
      if (plugin.store.gameTick >= expiry || mob.getWorld().getFullTime() >= dawn) {
        mob.getWorld()
            .spawnParticle(Particle.SMOKE, mob.getLocation().add(0, 1, 0), 15, .3, .6, .3, .02);
        mob.remove();
        iterator.remove();
        continue;
      }
      Player player = plugin.getServer().getPlayer(owner(mob));
      if (player != null
          && !plugin.abilities.active(
              player, mob instanceof Creaking ? MythicType.DIAL : MythicType.BLAZING)) {
        mob.remove();
        iterator.remove();
        continue;
      }
      if (player == null || player.isDead() || player.getWorld() != mob.getWorld()) {
        plugin.nativeBridge.summonTarget(mob, null);
        continue;
      }
      var selected = mob instanceof Creaking ? targets : undeadTargets;
      Entity candidate =
          selected.containsKey(player.getUniqueId())
              ? plugin.getServer().getEntity(selected.get(player.getUniqueId()))
              : null;
      LivingEntity target =
          candidate instanceof LivingEntity living
                  && living.isValid()
                  && living.getWorld() == mob.getWorld()
                  && living.getLocation().distanceSquared(player.getLocation()) < 1024
                  && canAttack(mob, player, living)
              ? living
              : null;
      if (mob instanceof Creaking && separate(mob, player)) {
        plugin.nativeBridge.summonTarget(mob, null);
        continue;
      }
      if (target != null) {
        if (mob instanceof Creaking c && target instanceof Player victim && !c.isActive())
          c.activate(victim);
        plugin.nativeBridge.summonTarget(
            mob, mob instanceof Creaking && !meleeSlot(mob) ? null : target);
        if (mob instanceof Creaking && !meleeSlot(mob)) {
          double angle = formationAngle(mob);
          mob.getPathfinder()
              .moveTo(
                  target
                      .getLocation()
                      .add(
                          Math.cos(angle) * approachRadius(mob),
                          0,
                          Math.sin(angle) * approachRadius(mob)),
                  1.2);
        } else mob.getPathfinder().moveTo(target, 1.2);
      } else {
        plugin.nativeBridge.summonTarget(mob, null);
        double radius = mob instanceof Creaking ? formationRadius(group(mob).size()) : 3;
        double angle = formationAngle(mob);
        Location position =
            player.getLocation().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
        if (mob.getLocation().distanceSquared(position) > 4)
          mob.getPathfinder().moveTo(position, 1.1);
      }
    }
  }

  private List<Mob> group(Mob mob) {
    return mobs.values().stream()
        .filter(
            other ->
                other.isValid()
                    && other instanceof Creaking
                    && other.getWorld().equals(mob.getWorld())
                    && Objects.equals(owner(other), owner(mob)))
        .sorted(Comparator.comparing(Entity::getUniqueId))
        .toList();
  }

  private double formationRadius(int count) {
    double separation = plugin.settings.value(MythicType.DIAL, "separation");
    return Math.max(
        plugin.settings.value(MythicType.DIAL, "formation"),
        count < 2 ? separation : separation / (2 * Math.sin(Math.PI / count)));
  }

  private double formationAngle(Mob mob) {
    if (!(mob instanceof Creaking))
      return (mob.getUniqueId().getLeastSignificantBits() & 0xffffL) / 65536.0 * Math.PI * 2;
    List<Mob> group = group(mob);
    return Math.PI * 2 * Math.max(0, group.indexOf(mob)) / Math.max(1, group.size());
  }

  private boolean meleeSlot(Mob mob) {
    List<Mob> group = group(mob);
    return group.indexOf(mob) == (formationTick / 4) % Math.max(1, group.size());
  }

  private double approachRadius(Mob mob) {
    int count = group(mob).size();
    return Math.max(
        3,
        count < 2
            ? 3
            : plugin.settings.value(MythicType.DIAL, "separation")
                / (2 * Math.sin(Math.PI / count)));
  }

  private boolean separate(Mob mob, Player player) {
    double minimum = plugin.settings.value(MythicType.DIAL, "separation");
    org.bukkit.util.Vector push = new org.bukkit.util.Vector();
    List<Entity> neighbors = new ArrayList<>(group(mob));
    neighbors.add(player);
    for (Entity other : neighbors) {
      if (other.equals(mob)) continue;
      var delta = mob.getLocation().toVector().subtract(other.getLocation().toVector()).setY(0);
      double distance = delta.length();
      if (distance >= minimum) continue;
      if (distance < .001) {
        double angle = formationAngle(mob);
        delta = new org.bukkit.util.Vector(Math.cos(angle), 0, Math.sin(angle));
      } else delta.normalize();
      push.add(delta.multiply(minimum - distance + .5));
    }
    if (push.lengthSquared() < .01) return false;
    Location destination = EvokerWrath.ground(mob.getLocation().add(push));
    if (destination == null) return false;
    mob.getPathfinder().moveTo(destination, 1.2);
    return true;
  }

  private void equip(Mob mob, Player owner) {
    var equipment = mob.getEquipment();
    var inventory = owner.getInventory();
    equipment.setHelmet(new org.bukkit.inventory.ItemStack(Material.GOLDEN_HELMET));
    equipment.setChestplate(copy(inventory.getChestplate()));
    equipment.setLeggings(copy(inventory.getLeggings()));
    equipment.setBoots(copy(inventory.getBoots()));
  }

  private static org.bukkit.inventory.ItemStack copy(org.bukkit.inventory.ItemStack stack) {
    return Items.empty(stack) ? null : stack.clone();
  }

  void purge(MythicType type) {
    if (type != MythicType.DIAL && type != MythicType.BLAZING) return;
    for (var it = mobs.values().iterator(); it.hasNext(); ) {
      Mob mob = it.next();
      if ((mob instanceof Creaking) == (type == MythicType.DIAL)) {
        mob.remove();
        it.remove();
      }
    }
    // Unloaded summons retain an expiry tombstone checked when they are adopted.
    long epoch = plugin.store.nextEntitySequence();
    plugin.getConfig().set("summon-purge-epoch." + type.key, epoch);
    plugin.getConfig().set("summon-purge." + type.key, Long.MAX_VALUE);
    plugin.saveConfig();
    plugin.store.save();
  }

  boolean canAttack(Mob mob, Player owner, LivingEntity target) {
    return plugin.abilities.active(
            owner, mob instanceof Creaking ? MythicType.DIAL : MythicType.BLAZING)
        && (mob instanceof Creaking
            ? plugin.abilities.eligible(owner, target)
            : plugin.abilities.eligibleWild(owner, target));
  }
}
