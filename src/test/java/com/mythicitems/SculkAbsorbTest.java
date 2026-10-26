package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.destroystokyo.paper.event.player.PlayerPickupExperienceEvent;
import java.util.Map;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.junit.jupiter.api.*;

class SculkAbsorbTest {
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

  void click() {
    f.plugin.abilities.use(
        new PlayerInteractEvent(
            f.player,
            Action.RIGHT_CLICK_AIR,
            f.player.getInventory().getItemInMainHand(),
            null,
            BlockFace.SELF,
            EquipmentSlot.HAND));
  }

  void advance(int ticks) {
    for (int i = 0; i < ticks; i++) f.plugin.abilities.tick();
  }

  @Test
  void toggleWorksWithEmptyBankAndCooldownAndRefreshesLore() {
    var a = f.grant(MythicType.SCULK);
    a.cooldowns.put("active", 10000L);
    f.player.setSneaking(true);
    click();
    assertFalse(a.absorbXp);
    assertEquals(0, a.xp);
    assertEquals(10000L, a.cooldowns.get("active"));
    assertTrue(
        f.player.getInventory().getItemInMainHand().lore().stream()
            .anyMatch(
                line ->
                    net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                        .plainText()
                        .serialize(line)
                        .equals("Absorb mode: OFF")));
    click();
    assertFalse(a.absorbXp);
    advance(19);
    click();
    assertFalse(a.absorbXp);
    advance(1);
    click();
    assertTrue(a.absorbXp);
    assertEquals(10000L, a.cooldowns.get("active"));
  }

  @Test
  void disabledAbsorptionLeavesOrbAndDirectXpUntouched() {
    var a = f.grant(MythicType.SCULK);
    a.absorbXp = false;
    var xp = new PlayerExpChangeEvent(f.player, 20);
    f.plugin.abilities.xp(xp);
    assertEquals(20, xp.getAmount());
    var orb = mock(ExperienceOrb.class);
    when(orb.getExperience()).thenReturn(20);
    var pickup = new PlayerPickupExperienceEvent(f.player, orb);
    f.plugin.abilities.orb(pickup);
    assertFalse(pickup.isCancelled());
    verify(orb, never()).remove();
    verify(orb, never()).setExperience(anyInt());
    assertEquals(0, a.xp);
  }

  @Test
  void enabledAbsorptionConsumesWholeOrb() {
    var a = f.grant(MythicType.SCULK);
    var orb = mock(ExperienceOrb.class);
    when(orb.getExperience()).thenReturn(20);
    var pickup = new PlayerPickupExperienceEvent(f.player, orb);
    f.plugin.abilities.orb(pickup);
    assertEquals(20, a.xp);
    assertTrue(pickup.isCancelled());
    verify(orb).remove();
  }

  @Test
  void enabledAbsorptionBanksOrbsAndReturnsOverflow() {
    var a = f.grant(MythicType.SCULK);
    a.xp = StateStore.xpAtLevel(100) - 5;
    var orb = mock(ExperienceOrb.class);
    when(orb.getExperience()).thenReturn(20);
    var pickup = new PlayerPickupExperienceEvent(f.player, orb);
    f.plugin.abilities.orb(pickup);
    assertEquals(StateStore.xpAtLevel(100), a.xp);
    verify(orb).setExperience(15);
    assertFalse(pickup.isCancelled());
  }

  @Test
  void bothStatesAllowChargeAndToggleCancelsWithoutCost() throws Exception {
    var a = f.grant(MythicType.SCULK);
    a.xp = 2000;
    var field = Abilities.class.getDeclaredField("charges");
    field.setAccessible(true);
    for (boolean enabled : new boolean[] {true, false}) {
      a.absorbXp = enabled;
      f.player.setSneaking(false);
      click();
      assertFalse(((Map<?, ?>) field.get(f.plugin.abilities)).isEmpty());
      f.player.setSneaking(true);
      click();
      assertTrue(((Map<?, ?>) field.get(f.plugin.abilities)).isEmpty());
      assertEquals(2000, a.xp);
      assertTrue(a.cooldowns.isEmpty());
      advance(20);
    }
  }

  @Test
  void toggleCooldownAllowsBlastChargeAndIgnoredToggleDoesNotCancelIt() throws Exception {
    var a = f.grant(MythicType.SCULK);
    a.xp = 2000;
    f.player.setSneaking(true);
    click();
    assertFalse(a.absorbXp);
    f.player.setSneaking(false);
    click();
    var field = Abilities.class.getDeclaredField("charges");
    field.setAccessible(true);
    var charges = (Map<?, ?>) field.get(f.plugin.abilities);
    var charge = charges.get(f.player.getUniqueId());
    assertNotNull(charge);
    f.player.setSneaking(true);
    click();
    assertSame(charge, charges.get(f.player.getUniqueId()));
    assertFalse(a.absorbXp);
    assertEquals(2000, a.xp);
    assertTrue(a.cooldowns.isEmpty());
  }

  @Test
  void toggleSoundIsCasterOnlyAndRespectsCooldown() {
    f.grant(MythicType.SCULK);
    var observer = f.server.addPlayer();
    observer.teleport(f.player.getLocation());
    f.player.setSneaking(true);
    click();
    assertEquals(1, toggleSounds(f.player));
    assertEquals(0, toggleSounds(observer));
    click();
    assertEquals(1, toggleSounds(f.player));
    advance(20);
    click();
    assertEquals(2, toggleSounds(f.player));
    assertEquals(0, toggleSounds(observer));
  }

  long toggleSounds(org.mockbukkit.mockbukkit.entity.PlayerMock player) {
    return player.getHeardSounds().stream()
        .filter(sound -> sound.getSound().equals("minecraft:block.sculk.place"))
        .count();
  }

  @Test
  void missingPermissionPreventsToggle() {
    var a = f.grant(MythicType.SCULK);
    f.player.addAttachment(f.plugin, "mythicitems.use", false);
    f.player.setSneaking(true);
    click();
    assertTrue(a.absorbXp);
  }
}
