package com.mythicitems;

import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.persistence.PersistentDataType;

final class Summons {
  static final NamespacedKey OWNER = new NamespacedKey("mythicitems", "summoner"),
      EXPIRY = new NamespacedKey("mythicitems", "expiry"),
      CREATED = new NamespacedKey("mythicitems", "summon_created"),
      DAWN = new NamespacedKey("mythicitems", "dawn");
  private final MythicItemsPlugin plugin;
  private final Map<UUID, Mob> mobs = new HashMap<>();
  private final Map<UUID, UUID> targets = new HashMap<>();

  Summons(MythicItemsPlugin plugin) {
    this.plugin = plugin;
    for (var w : plugin.getServer().getWorlds()) for (var e : w.getEntities()) adopt(e);
  }

  void adopt(Entity e) {
    if (e instanceof Mob m && owner(m) != null) {
      String type = m instanceof Creaking ? "dial" : "blazing";
      long created =
          m.getPersistentDataContainer().getOrDefault(CREATED, PersistentDataType.LONG, 0L);
      if (plugin.getConfig().getLong("summon-purge." + type, -1) >= created) m.remove();
      else {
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
      double radius =
          creakings
              ? plugin.settings.value(MythicType.DIAL, "formation") * (i % 2 == 0 ? 1 : .75)
              : 4;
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
          .set(CREATED, PersistentDataType.LONG, System.currentTimeMillis());
      mob.getPersistentDataContainer()
          .set(
              EXPIRY,
              PersistentDataType.LONG,
              creakings ? Long.MAX_VALUE : System.currentTimeMillis() + (long) (seconds * 1000));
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
        if (!creakings) equip(mob);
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
      if (System.currentTimeMillis() >= expiry || mob.getWorld().getFullTime() >= dawn) {
        mob.getWorld()
            .spawnParticle(Particle.SMOKE, mob.getLocation().add(0, 1, 0), 15, .3, .6, .3, .02);
        mob.remove();
        iterator.remove();
        continue;
      }
      Player player = plugin.getServer().getPlayer(owner(mob));
      if (player == null || player.isDead() || player.getWorld() != mob.getWorld()) {
        mob.setTarget(null);
        continue;
      }
      Entity candidate =
          targets.containsKey(player.getUniqueId())
              ? plugin.getServer().getEntity(targets.get(player.getUniqueId()))
              : null;
      LivingEntity target =
          candidate instanceof LivingEntity living
                  && living.isValid()
                  && living.getWorld() == mob.getWorld()
                  && living.getLocation().distanceSquared(player.getLocation()) < 1024
                  && canAttack(mob, player, living)
              ? living
              : null;
      if (target != null) {
        mob.setTarget(target);
        if (mob instanceof Creaking c && target instanceof Player victim && !c.isActive())
          c.activate(victim);
        if (mob instanceof Creaking
            && mob.getLocation().distanceSquared(target.getLocation()) > 16) {
          double angle = formationAngle(mob);
          mob.getPathfinder()
              .moveTo(target.getLocation().add(Math.cos(angle) * 3, 0, Math.sin(angle) * 3), 1.2);
        } else mob.getPathfinder().moveTo(target, 1.2);
      } else {
        mob.setTarget(null);
        double radius =
            mob instanceof Creaking ? plugin.settings.value(MythicType.DIAL, "formation") : 3;
        double angle = formationAngle(mob);
        Location position =
            player.getLocation().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
        if (mob.getLocation().distanceSquared(position) > 4)
          mob.getPathfinder().moveTo(position, 1.1);
      }
    }
  }

  private static double formationAngle(Mob mob) {
    return (mob.getUniqueId().getLeastSignificantBits() & 0xffffL) / 65536.0 * Math.PI * 2;
  }

  private void equip(Mob mob) {
    var random = java.util.concurrent.ThreadLocalRandom.current();
    String[] families = {"LEATHER", "CHAINMAIL", "GOLDEN", "IRON"};
    var equipment = mob.getEquipment();
    equipment.setHelmet(
        new org.bukkit.inventory.ItemStack(
            Material.valueOf(families[random.nextInt(families.length)] + "_HELMET")));
    double chance = plugin.settings.value(MythicType.BLAZING, "armor");
    if (random.nextDouble() < chance)
      equipment.setChestplate(
          new org.bukkit.inventory.ItemStack(
              Material.valueOf(families[random.nextInt(families.length)] + "_CHESTPLATE")));
    if (random.nextDouble() < chance)
      equipment.setLeggings(
          new org.bukkit.inventory.ItemStack(
              Material.valueOf(families[random.nextInt(families.length)] + "_LEGGINGS")));
    if (random.nextDouble() < chance)
      equipment.setBoots(
          new org.bukkit.inventory.ItemStack(
              Material.valueOf(families[random.nextInt(families.length)] + "_BOOTS")));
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
    long epoch = System.currentTimeMillis();
    plugin.getConfig().set("summon-purge." + type.key, epoch);
    plugin.saveConfig();
  }

  boolean canAttack(Mob mob, Player owner, LivingEntity target) {
    return plugin.abilities.eligible(owner, target)
        && (!(target instanceof Player p)
            || mob instanceof Creaking
            || plugin.protection.bound(p) == null);
  }
}
