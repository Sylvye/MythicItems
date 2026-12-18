package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.*;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.*;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.world.WorldMock;

class ChargeDawnRevisionTest {
  GameplayTest f;

  @BeforeEach
  void setup() {
    f = new GameplayTest();
    f.setup();
    f.player.teleport(new Location(f.player.getWorld(), 0, 64, 0));
  }

  @AfterEach
  void cleanup() {
    f.cleanup();
  }

  Object field(Object target, String key) throws Exception {
    var field = target.getClass().getDeclaredField(key);
    field.setAccessible(true);
    return field.get(target);
  }

  void set(Object target, String key, Object value) throws Exception {
    var field = target.getClass().getDeclaredField(key);
    field.setAccessible(true);
    field.set(target, value);
  }

  Object call(Object target, String key, Class<?>[] types, Object... args) throws Exception {
    var method = target.getClass().getDeclaredMethod(key, types);
    method.setAccessible(true);
    return method.invoke(target, args);
  }

  Object charge() throws Exception {
    return ((Map<?, ?>) field(f.plugin.abilities, "charges")).get(f.player.getUniqueId());
  }

  PlayerInteractEvent use(Player p) {
    var event =
        new PlayerInteractEvent(
            p,
            Action.RIGHT_CLICK_AIR,
            f.player.getInventory().getItemInMainHand(),
            null,
            BlockFace.SELF,
            EquipmentSlot.HAND);
    f.plugin.abilities.use(event);
    return event;
  }

  void floor(World w) {
    for (int x = -3; x <= 3; x++)
      for (int z = -3; z <= 3; z++) w.getBlockAt(x, 63, z).setType(Material.STONE);
  }

  Player aim() {
    floor(f.player.getWorld());
    var inside = new WorldMock(new WorldCreator("mythic_pocket_shared"));
    f.server.addWorld(inside);
    floor(inside);
    var p = spy(f.player);
    doReturn(
            new RayTraceResult(
                new Vector(.5, 64, .5), f.player.getWorld().getBlockAt(0, 63, 0), BlockFace.UP))
        .when(p)
        .rayTraceBlocks(anyDouble(), any(FluidCollisionMode.class));
    return p;
  }

  @Test
  void invalidPlacementRejectsImmediatelyWithoutChargeOrCooldown() throws Exception {
    f.grant(MythicType.REND);
    f.player.setSneaking(true);
    var p = aim();
    f.player.getWorld().getBlockAt(1, 63, 1).setType(Material.AIR);
    assertEquals(org.bukkit.event.Event.Result.DENY, use(p).useItemInHand());
    assertNull(charge());
    assertEquals(0, f.plugin.pockets.creationRemaining());
    verify(p, never()).clearActiveItem();
  }

  @Test
  void previewAndActivationRetainInitialTargetWhenAimChanges() throws Exception {
    var a = f.grant(MythicType.REND);
    f.player.setSneaking(true);
    var p = aim();
    use(p);
    var c = charge();
    assertNotNull(c);
    var action = (PocketDimensions.Action) field(c, "rend");
    f.plugin.pockets.preview(action);
    var particles = ((WorldMock) f.player.getWorld()).getSpawnedParticles();
    assertEquals(9, particles.size());
    doReturn(null).when(p).rayTraceBlocks(anyDouble(), any(FluidCollisionMode.class));
    use(p);
    assertSame(c, charge());
    set(c, "work", 200d);
    call(
        f.plugin.abilities,
        "finishFixedCharge",
        new Class<?>[] {Player.class, c.getClass(), StateStore.Artifact.class},
        p,
        c,
        a);
    var portal = field(f.plugin.pockets, "portal");
    assertNotNull(portal);
    var outside = (Location) call(portal, "outside", new Class<?>[] {});
    assertEquals(.5, outside.getX());
    assertEquals(64, outside.getY());
    assertTrue(f.plugin.pockets.creationRemaining() > 0);
    assertNull(charge());
  }

  @Test
  void ChangedTerrainAtCompletionDoesNotSpendCooldown() throws Exception {
    var a = f.grant(MythicType.REND);
    f.player.setSneaking(true);
    var p = aim();
    use(p);
    var c = charge();
    f.player.getWorld().getBlockAt(0, 65, 0).setType(Material.STONE);
    call(
        f.plugin.abilities,
        "finishFixedCharge",
        new Class<?>[] {Player.class, c.getClass(), StateStore.Artifact.class},
        p,
        c,
        a);
    assertNull(field(f.plugin.pockets, "portal"));
    assertNull(charge());
    assertEquals(0, f.plugin.pockets.creationRemaining());
  }

  @ParameterizedTest
  @org.junit.jupiter.params.provider.MethodSource("nonGuardianModes")
  void allNonGuardianChargesRetainProgressOnActualDamage(MythicType type, boolean sneak)
      throws Exception {
    var a = f.grant(type);
    a.xp = StateStore.xpAtLevel(100);
    f.player.setSneaking(sneak);
    if (type == MythicType.DIAL) {
      f.player.setSneaking(true);
      f.player.getWorld().setFullTime(14000);
    }
    var p = type == MythicType.REND && sneak ? aim() : spy(f.player);
    if (type != MythicType.REND || !sneak)
      doReturn(null).when(p).rayTraceBlocks(anyDouble(), any(FluidCollisionMode.class));
    use(p);
    var c = charge();
    assertNotNull(c);
    set(c, "work", 5d);
    var damage = mock(EntityDamageEvent.class);
    when(damage.getEntity()).thenReturn(p);
    f.plugin.abilities.damaged(damage);
    assertSame(c, charge());
    when(damage.getFinalDamage()).thenReturn(1d);
    f.plugin.abilities.damaged(damage);
    assertSame(c, charge());
    assertEquals(5d, field(c, "work"));
    assertFalse((boolean) field(c, "suspended"));
    verify(p, never()).clearActiveItem();
    assertTrue(a.cooldowns.isEmpty());
    assertEquals(StateStore.xpAtLevel(100), a.xp);
  }

  static java.util.stream.Stream<org.junit.jupiter.params.provider.Arguments> nonGuardianModes() {
    return java.util.stream.Stream.of(
        org.junit.jupiter.params.provider.Arguments.of(MythicType.SCULK, false),
        org.junit.jupiter.params.provider.Arguments.of(MythicType.DIAL, true),
        org.junit.jupiter.params.provider.Arguments.of(MythicType.BLAZING, false),
        org.junit.jupiter.params.provider.Arguments.of(MythicType.BLAZING, true),
        org.junit.jupiter.params.provider.Arguments.of(MythicType.REND, false),
        org.junit.jupiter.params.provider.Arguments.of(MythicType.REND, true),
        org.junit.jupiter.params.provider.Arguments.of(MythicType.SERAPH, false),
        org.junit.jupiter.params.provider.Arguments.of(MythicType.SERAPH, true));
  }

  @SuppressWarnings("unchecked")
  BossBar dawnBar() throws Exception {
    return timerBar("Next charge at dawn");
  }

  @SuppressWarnings("unchecked")
  BossBar timerBar(String title) throws Exception {
    call(f.plugin.abilities, "updateCooldowns", new Class<?>[] {Player.class}, f.player);
    var bars = (Map<UUID, Map<String, BossBar>>) field(f.plugin.abilities, "cooldownBars");
    return bars.getOrDefault(f.player.getUniqueId(), Map.of()).values().stream()
        .filter(bar -> bar.name().toString().contains(title))
        .findFirst()
        .orElse(null);
  }

  @Test
  void InventoryDawnBarTracksPausedTimeAndSkippedNight() throws Exception {
    var a = f.grant(MythicType.TOTEM);
    a.charges = 0;
    f.player.getInventory().setItem(20, f.player.getInventory().getItem(0));
    f.player.getInventory().setItem(0, null);
    var w = f.player.getWorld();
    w.setFullTime(18000);
    f.plugin.store.dawn(w, 3, 1);
    var bar = dawnBar();
    assertNotNull(bar);
    assertEquals(.25f, bar.progress());
    assertTrue(bar.name().toString().contains("300s"));
    assertSame(bar, dawnBar());
    assertEquals(.25f, bar.progress());
    w.setFullTime(24000);
    f.plugin.store.dawn(w, 3, 1);
    assertEquals(1, a.charges);
    assertEquals(1f, dawnBar().progress());
    w.setFullTime(18000);
    f.plugin.store.dawn(w, 3, 1);
    assertEquals(1, a.charges);
    assertTrue(dawnBar().name().toString().contains("300s"));
    w.setFullTime(24000);
    f.plugin.store.dawn(w, 3, 1);
    assertEquals(2, a.charges);
    assertTrue(dawnBar().name().toString().contains("1200s"));
    f.player.getInventory().setItem(20, null);
    assertNull(dawnBar());
  }

  @Test
  void CursorTotemDoesNotShowDawnBar() throws Exception {
    var a = f.grant(MythicType.TOTEM);
    a.charges = 0;
    f.player.setItemOnCursor(f.player.getInventory().getItem(0));
    f.player.getInventory().setItem(0, null);
    assertNull(dawnBar());
  }

  @ParameterizedTest
  @ValueSource(ints = {0, 40, 20})
  void DawnBarUsesPrimaryClockInAnyInventorySlotAndHidesAtCap(int slot) throws Exception {
    var a = f.grant(MythicType.TOTEM);
    f.player.getInventory().clear();
    f.player.getInventory().setItem(slot, f.plugin.items.make(a));
    a.charges = 2;
    World clock = f.player.getWorld();
    clock.setFullTime(23000);
    f.plugin.store.dawn(clock, 3, 1);
    var other =
        new WorldMock(new WorldCreator("countdown_nether").environment(World.Environment.NETHER));
    f.server.addWorld(other);
    other.setFullTime(100);
    f.player.teleport(new Location(other, 0, 64, 0));
    assertTrue(dawnBar().name().toString().contains("50s"));
    clock.setFullTime(24000);
    f.plugin.store.dawn(clock, 3, 1);
    assertEquals(3, a.charges);
    assertNull(dawnBar());
  }

  @ParameterizedTest
  @EnumSource(
      value = MythicType.class,
      names = {"BLAZING", "WITHERED"})
  void HeartBarTracksRecoveryAndHidesAtFullCapacity(MythicType type) throws Exception {
    var heart = f.grant(type);
    f.plugin.protection.bind(f.player, heart);
    heart.healthDeficit = 2;
    f.player.getInventory().clear();
    var bar = timerBar("Next maximum heart");
    assertNotNull(bar);
    assertTrue(bar.name().toString().contains("120s"));
    assertEquals(1f, bar.progress());
    heart.healthRecoveryTicks = 1200;
    assertSame(bar, timerBar("Next maximum heart"));
    assertTrue(bar.name().toString().contains("60s"));
    assertEquals(.5f, bar.progress());
    heart.healthRecoveryTicks = 2399;
    assertTrue(timerBar("Next maximum heart").name().toString().contains("1s"));
    f.plugin.hearts.tick();
    assertEquals(0, heart.healthDeficit);
    assertNull(timerBar("Next maximum heart"));
  }

  @Test
  void heartBarHidesOnDeathRecoveryLogoutAndShutdown() throws Exception {
    var heart = f.grant(MythicType.WITHERED);
    f.plugin.protection.bind(f.player, heart);
    heart.healthDeficit = 4;
    assertNotNull(timerBar("Next maximum heart"));
    f.player.setHealth(0);
    assertNull(timerBar("Next maximum heart"));
    f.player.respawn();
    assertNotNull(timerBar("Next maximum heart"));
    f.plugin.abilities.quit(
        new org.bukkit.event.player.PlayerQuitEvent(
            f.player, net.kyori.adventure.text.Component.empty()));
    assertTrue(((Map<?, ?>) field(f.plugin.abilities, "cooldownBars")).isEmpty());
    assertNotNull(timerBar("Next maximum heart"));
    f.plugin.abilities.shutdown();
    assertTrue(((Map<?, ?>) field(f.plugin.abilities, "cooldownBars")).isEmpty());
    assertNotNull(timerBar("Next maximum heart"));
    f.plugin.protection.recover(MythicType.WITHERED);
    assertNull(timerBar("Next maximum heart"));
  }

  @Test
  void DisabledHeartPassivesHideRecoveryBar() throws Exception {
    var heart = f.grant(MythicType.BLAZING);
    f.plugin.protection.bind(f.player, heart);
    heart.healthDeficit = 4;
    assertNotNull(timerBar("Next maximum heart"));
    var passive =
        f.plugin.settings.specs(MythicType.BLAZING).stream()
            .filter(s -> s.key().equals("passives"))
            .findFirst()
            .orElseThrow();
    f.plugin.settings.set(MythicType.BLAZING, passive, 0);
    assertNull(timerBar("Next maximum heart"));
  }
}
