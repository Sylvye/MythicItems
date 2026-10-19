package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.*;

class BlazingTargetsTest {
  GameplayTest f;
  MythicItemsPlugin plugin;
  Mob legion;

  @BeforeEach
  void setup() {
    f = new GameplayTest();
    f.setup();
    plugin = f.plugin;
    plugin.protection.bind(f.player, f.grant(MythicType.BLAZING));
    f.player.teleport(new Location(f.player.getWorld(), 0, 64, 0));
    legion = f.player.getWorld().spawn(f.player.getLocation(), Skeleton.class);
    legion
        .getPersistentDataContainer()
        .set(Summons.OWNER, PersistentDataType.STRING, f.player.getUniqueId().toString());
    legion
        .getPersistentDataContainer()
        .set(Summons.EXPIRY, PersistentDataType.LONG, Long.MAX_VALUE);
  }

  @AfterEach
  void cleanup() {
    f.cleanup();
  }

  WitherSkull skull() {
    var skull = f.player.getWorld().spawn(f.player.getLocation(), WitherSkull.class);
    skull.setShooter(f.player);
    skull
        .getPersistentDataContainer()
        .set(
            new NamespacedKey("mythicitems", "skull"),
            PersistentDataType.STRING,
            f.player.getUniqueId().toString());
    return skull;
  }

  @Test
  void skullAndLegionMeleeAndProjectilesAcceptPassiveAndHostileMobs() {
    var arrow = f.player.getWorld().spawn(f.player.getLocation(), Arrow.class);
    arrow.setShooter(legion);
    for (var type : List.of(Cow.class, Zombie.class)) {
      var target = f.player.getWorld().spawn(f.player.getLocation().add(2, 0, 0), type);
      for (Entity source : List.of(skull(), legion, arrow)) {
        var hit =
            new EntityDamageByEntityEvent(
                source, target, EntityDamageEvent.DamageCause.ENTITY_ATTACK, 1);
        plugin.abilities.attack(hit);
        assertFalse(hit.isCancelled());
        if (source instanceof WitherSkull)
          assertEquals(plugin.settings.value(MythicType.BLAZING, "damage"), hit.getDamage());
      }
      var targeting =
          new EntityTargetLivingEntityEvent(legion, target, EntityTargetEvent.TargetReason.CUSTOM);
      plugin.abilities.target(targeting);
      assertFalse(targeting.isCancelled());
    }
  }

  @Test
  void protectedTargetsRemainExcludedFromSkullsAndLegion() {
    var pet = f.player.getWorld().spawn(f.player.getLocation(), Wolf.class);
    pet.setOwner(f.player);
    var teammate = f.server.addPlayer();
    var team = f.player.getScoreboard().registerNewTeam("allies");
    team.addEntry(f.player.getName());
    team.addEntry(teammate.getName());
    var arrow = f.player.getWorld().spawn(f.player.getLocation(), Arrow.class);
    arrow.setShooter(legion);
    for (LivingEntity target : List.of(f.player, pet, teammate, legion))
      for (Entity source : List.of(skull(), legion, arrow)) {
        var hit =
            new EntityDamageByEntityEvent(
                source, target, EntityDamageEvent.DamageCause.ENTITY_ATTACK, 1);
        plugin.abilities.attack(hit);
        assertTrue(hit.isCancelled());
      }
    var opponent = f.server.addPlayer();
    f.player.getWorld().setPVP(false);
    assertFalse(plugin.abilities.summons.canAttack(legion, f.player, opponent));
  }

  @Test
  void legionAssistSelectsPassiveMobsWithoutReplacingDialTarget() throws Exception {
    var hostile = f.player.getWorld().spawn(f.player.getLocation().add(2, 0, 0), Zombie.class);
    var passive = f.player.getWorld().spawn(f.player.getLocation().add(3, 0, 0), Cow.class);
    var summons = plugin.abilities.summons;
    summons.assist(f.player, hostile);
    summons.assist(f.player, passive);
    var ordinary = Summons.class.getDeclaredField("targets");
    ordinary.setAccessible(true);
    assertEquals(
        hostile.getUniqueId(), ((Map<?, ?>) ordinary.get(summons)).get(f.player.getUniqueId()));
    var creaking = f.player.getWorld().spawn(f.player.getLocation(), Creaking.class);
    assertFalse(summons.canAttack(creaking, f.player, passive));
    assertTrue(summons.canAttack(legion, f.player, passive));
    var mobile = spy(legion);
    doReturn(mock(com.destroystokyo.paper.entity.Pathfinder.class)).when(mobile).getPathfinder();
    summons.adopt(mobile);
    summons.tick();
    assertEquals(passive, mobile.getTarget());
  }

  @Test
  void equipmentIsIndependentArmorSnapshotWithGoldHelmetAndNativeWeapons() throws Exception {
    var chest = new ItemStack(Material.NETHERITE_CHESTPLATE);
    chest.addEnchantment(org.bukkit.enchantments.Enchantment.PROTECTION, 4);
    var meta = chest.getItemMeta();
    meta.displayName(net.kyori.adventure.text.Component.text("Owner armor"));
    chest.setItemMeta(meta);
    f.player.getInventory().setChestplate(chest);
    f.player.getInventory().setLeggings(new ItemStack(Material.DIAMOND_LEGGINGS));
    f.player.getInventory().setHelmet(new ItemStack(Material.NETHERITE_HELMET));
    f.player.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND_SWORD));
    f.player.getInventory().setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
    legion.getEquipment().setItemInMainHand(new ItemStack(Material.BOW));
    legion.getEquipment().setBoots(new ItemStack(Material.IRON_BOOTS));
    var other = f.player.getWorld().spawn(f.player.getLocation(), Zombie.class);
    var equip = Summons.class.getDeclaredMethod("equip", Mob.class, Player.class);
    equip.setAccessible(true);
    for (var mob : List.of(legion, other)) equip.invoke(plugin.abilities.summons, mob, f.player);
    assertEquals(Material.GOLDEN_HELMET, legion.getEquipment().getHelmet().getType());
    assertEquals(chest, legion.getEquipment().getChestplate());
    assertTrue(Items.empty(legion.getEquipment().getBoots()));
    assertEquals(Material.BOW, legion.getEquipment().getItemInMainHand().getType());
    assertTrue(Items.empty(legion.getEquipment().getItemInOffHand()));
    f.player.getInventory().setChestplate(null);
    legion.getEquipment().setChestplate(new ItemStack(Material.LEATHER_CHESTPLATE));
    assertEquals(chest, other.getEquipment().getChestplate());
    assertEquals(Material.NETHERITE_HELMET, f.player.getInventory().getHelmet().getType());
    assertEquals(Material.DIAMOND_SWORD, f.player.getInventory().getItemInMainHand().getType());
    assertTrue(
        plugin.settings.specs(MythicType.BLAZING).stream().noneMatch(s -> s.key().equals("armor")));
  }
}
