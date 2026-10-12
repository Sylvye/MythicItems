package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffectType;
import org.junit.jupiter.api.*;

class EvokerWrathTest {
  GameplayTest f;

  @BeforeEach
  void setup() {
    f = new GameplayTest();
    f.setup();
  }

  @AfterEach
  void cleanup() {
    f.cleanup();
  }

  Object field(Object target, String name) throws Exception {
    var field = target.getClass().getDeclaredField(name);
    field.setAccessible(true);
    return field.get(target);
  }

  @Test
  void chargeActivatesAtThreeSecondsWithoutSpendingRevival() throws Exception {
    var artifact = f.grant(MythicType.TOTEM);
    Player player = spy(f.player);
    doReturn(true).when(player).hasActiveItem();
    f.plugin.abilities.use(
        new PlayerInteractEvent(
            player,
            Action.RIGHT_CLICK_AIR,
            f.player.getInventory().getItemInMainHand(),
            null,
            org.bukkit.block.BlockFace.SELF));
    Map<?, ?> charges = (Map<?, ?>) field(f.plugin.abilities, "charges");
    Object charge = charges.get(player.getUniqueId());
    assertNotNull(charge);
    var work = charge.getClass().getDeclaredField("work");
    work.setAccessible(true);
    work.setDouble(charge, 59);
    var finish =
        f.plugin
            .abilities
            .getClass()
            .getDeclaredMethod(
                "finishFixedCharge", Player.class, charge.getClass(), StateStore.Artifact.class);
    finish.setAccessible(true);
    finish.invoke(f.plugin.abilities, player, charge, artifact);
    assertTrue(((Map<?, ?>) field(f.plugin.abilities.wrath, "casts")).isEmpty());
    assertTrue(artifact.cooldowns.isEmpty());
    work.setDouble(charge, 60);
    finish.invoke(f.plugin.abilities, player, charge, artifact);
    assertEquals(3, artifact.charges);
    assertTrue(artifact.cooldowns.get("active") > f.plugin.store.gameTick + 1199);
    assertFalse(charges.containsKey(player.getUniqueId()));
    assertEquals(1, ((Map<?, ?>) field(f.plugin.abilities.wrath, "casts")).size());
    f.plugin.abilities.wrath.clear();
    assertTrue(((Map<?, ?>) field(f.plugin.abilities.wrath, "casts")).isEmpty());
    f.plugin.abilities.use(
        new PlayerInteractEvent(
            player,
            Action.RIGHT_CLICK_AIR,
            f.player.getInventory().getItemInMainHand(),
            null,
            org.bukkit.block.BlockFace.SELF));
    assertTrue(charges.isEmpty());
  }

  @Test
  void onlySuccessfulMarkedFangHitsSlow() {
    var victim = f.server.addPlayer();
    EvokerFangs fang = mock(EvokerFangs.class);
    var data = new org.mockbukkit.mockbukkit.persistence.PersistentDataContainerMock();
    when(fang.getPersistentDataContainer()).thenReturn(data);
    var event = new EntityDamageByEntityEvent(fang, victim, EntityDamageEvent.DamageCause.MAGIC, 6);
    f.plugin.abilities.wrath.slow(event, victim);
    assertFalse(victim.hasPotionEffect(PotionEffectType.SLOWNESS));
    data.set(EvokerWrath.FANG, PersistentDataType.BYTE, (byte) 1);
    event.setCancelled(true);
    f.plugin.abilities.wrath.slow(event, victim);
    assertFalse(victim.hasPotionEffect(PotionEffectType.SLOWNESS));
    event.setCancelled(false);
    f.plugin.abilities.wrath.slow(event, victim);
    assertEquals(3, victim.getPotionEffect(PotionEffectType.SLOWNESS).getAmplifier());
    assertEquals(60, victim.getPotionEffect(PotionEffectType.SLOWNESS).getDuration());
  }

  @Test
  void fangProtectsCasterAndOwnSummonsAndDisabledPvp() {
    EvokerFangs fang = mock(EvokerFangs.class);
    var data = new org.mockbukkit.mockbukkit.persistence.PersistentDataContainerMock();
    data.set(Summons.OWNER, PersistentDataType.STRING, f.player.getUniqueId().toString());
    data.set(EvokerWrath.FANG, PersistentDataType.BYTE, (byte) 1);
    when(fang.getPersistentDataContainer()).thenReturn(data);
    var self =
        new EntityDamageByEntityEvent(fang, f.player, EntityDamageEvent.DamageCause.MAGIC, 6);
    f.plugin.abilities.attack(self);
    assertTrue(self.isCancelled());
    var victim = f.server.addPlayer();
    f.player.getWorld().setPVP(false);
    var pvp = new EntityDamageByEntityEvent(fang, victim, EntityDamageEvent.DamageCause.MAGIC, 6);
    f.plugin.abilities.attack(pvp);
    assertTrue(pvp.isCancelled());
    var cow = f.player.getWorld().spawn(f.player.getLocation(), Cow.class);
    cow.getPersistentDataContainer()
        .set(Summons.OWNER, PersistentDataType.STRING, f.player.getUniqueId().toString());
    var allied = new EntityDamageByEntityEvent(fang, cow, EntityDamageEvent.DamageCause.MAGIC, 6);
    f.plugin.abilities.attack(allied);
    assertTrue(allied.isCancelled());
  }

  @Test
  void activeEffectSurvivesItemSwitchAndStopsWhenDisabled() throws Exception {
    f.grant(MythicType.TOTEM);
    f.plugin.abilities.wrath.start(f.player);
    f.player.getInventory().setHeldItemSlot(1);
    f.plugin.abilities.wrath.tick();
    assertEquals(1, ((Map<?, ?>) field(f.plugin.abilities.wrath, "casts")).size());
    f.plugin.settings.set(
        MythicType.TOTEM,
        f.plugin.settings.specs(MythicType.TOTEM).stream()
            .filter(spec -> spec.key().equals("active"))
            .findFirst()
            .orElseThrow(),
        0);
    f.plugin.abilities.wrath.tick();
    assertTrue(((Map<?, ?>) field(f.plugin.abilities.wrath, "casts")).isEmpty());
  }

  @Test
  void renamedItemPreservesIdentityAndTotemRefreshEnablesHolding() {
    var artifact = f.grant(MythicType.SCULK);
    var item = f.player.getInventory().getItemInMainHand();
    f.plugin.items.refresh(item);
    assertEquals(artifact.id, Items.id(item));
    assertEquals("Sculk-Encrusted Jewel", MythicType.SCULK.title);
    var totem = f.grant(MythicType.TOTEM);
    item = f.player.getInventory().getItemInMainHand();
    item.unsetData(io.papermc.paper.datacomponent.DataComponentTypes.CONSUMABLE);
    f.plugin.items.refresh(item);
    assertEquals(totem.id, Items.id(item));
    assertTrue(item.hasData(io.papermc.paper.datacomponent.DataComponentTypes.CONSUMABLE));
  }
}
