package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import io.papermc.paper.event.player.PlayerStopUsingItemEvent;
import java.lang.reflect.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.block.BlockFace;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockbukkit.mockbukkit.world.WorldMock;

class ActiveRevisionTest {
  GameplayTest fixture;
  MythicItemsPlugin plugin;
  StateStore.Artifact artifact;

  @BeforeEach
  void setup() {
    fixture = new GameplayTest();
    fixture.setup();
    plugin = fixture.plugin;
    fixture.player.getWorld().setTime(14000);
  }

  @AfterEach
  void cleanup() {
    fixture.cleanup();
  }

  Object field(Object object, String name) throws Exception {
    var f = object.getClass().getDeclaredField(name);
    f.setAccessible(true);
    return f.get(object);
  }

  void field(Object object, String name, Object value) throws Exception {
    var f = object.getClass().getDeclaredField(name);
    f.setAccessible(true);
    f.set(object, value);
  }

  Object charge() throws Exception {
    return ((Map<?, ?>) field(plugin.abilities, "charges")).get(fixture.player.getUniqueId());
  }

  void use() {
    EquipmentSlot hand =
        Items.type(fixture.player.getInventory().getItemInMainHand()) == null
            ? EquipmentSlot.OFF_HAND
            : EquipmentSlot.HAND;
    var input = spy(fixture.player);
    doReturn(null).when(input).rayTraceBlocks(anyDouble(), any(FluidCollisionMode.class));
    plugin.abilities.use(
        new PlayerInteractEvent(
            input,
            Action.RIGHT_CLICK_AIR,
            fixture.player.getInventory().getItem(hand),
            null,
            BlockFace.SELF,
            hand));
  }

  Object begin(MythicType type, boolean summons) throws Exception {
    if (type == MythicType.DIAL) {
      var passive =
          plugin.settings.specs(type).stream()
              .filter(s -> s.key().equals("passives"))
              .findFirst()
              .orElseThrow();
      plugin.settings.set(type, passive, 0);
    }
    artifact = fixture.grant(type);
    artifact.xp = 2000;
    fixture.player.setSneaking(type == MythicType.GUARDIAN || type == MythicType.DIAL || summons);
    use();
    var c = charge();
    assertNotNull(c);
    return c;
  }

  void stop() {
    plugin.abilities.stop(
        new PlayerStopUsingItemEvent(
            fixture.player, fixture.player.getInventory().getItemInMainHand(), 10));
    fixture.server.getScheduler().performOneTick();
  }

  void invoke(String name, Object c, boolean withArtifact) throws Exception {
    Method method =
        withArtifact
            ? Abilities.class.getDeclaredMethod(
                name, org.bukkit.entity.Player.class, c.getClass(), StateStore.Artifact.class)
            : Abilities.class.getDeclaredMethod(name, org.bukkit.entity.Player.class, c.getClass());
    method.setAccessible(true);
    if (withArtifact) method.invoke(plugin.abilities, fixture.player, c, artifact);
    else method.invoke(plugin.abilities, fixture.player, c);
  }

  @ParameterizedTest
  @CsvSource({"1,19", "2.5,49"})
  void skullReleaseAndDirectActivationRequireConfiguredFullCharge(double seconds, double work)
      throws Exception {
    var spec =
        plugin.settings.specs(MythicType.BLAZING).stream()
            .filter(s -> s.key().equals("charge"))
            .findFirst()
            .orElseThrow();
    plugin.settings.set(MythicType.BLAZING, spec, seconds);
    Object c = begin(MythicType.BLAZING, false);
    field(c, "work", work);
    invoke("fireSkulls", c, true);
    invoke("finishFixedCharge", c, true);
    assertSame(c, charge());
    assertFalse((boolean) field(c, "activated"));
    assertTrue(artifact.cooldowns.isEmpty());
    stop();
    assertSame(c, charge());
    assertTrue((boolean) field(c, "suspended"));
    assertTrue(artifact.cooldowns.isEmpty());
  }

  @ParameterizedTest
  @CsvSource({"40,1", "50,30", "100,64"})
  void fullyChargedVolleyUsesConfiguredBlueSkullsAndCannotFireTwice(double work, int count)
      throws Exception {
    var spec =
        plugin.settings.specs(MythicType.BLAZING).stream()
            .filter(s -> s.key().equals("blue-skull-count"))
            .findFirst()
            .orElseThrow();
    plugin.settings.set(MythicType.BLAZING, spec, count);
    Object c = begin(MythicType.BLAZING, false);
    field(c, "work", work);
    var player = mock(org.bukkit.entity.Player.class);
    when(player.getUniqueId()).thenReturn(fixture.player.getUniqueId());
    when(player.getLocation()).thenAnswer(i -> fixture.player.getLocation());
    when(player.getEyeLocation()).thenAnswer(i -> fixture.player.getEyeLocation());
    when(player.getWorld()).thenReturn(fixture.player.getWorld());
    var skulls = new ArrayList<org.bukkit.entity.WitherSkull>();
    var directions = new HashSet<org.bukkit.util.Vector>();
    when(player.launchProjectile(
            eq(org.bukkit.entity.WitherSkull.class), any(org.bukkit.util.Vector.class)))
        .thenAnswer(
            i -> {
              var skull = mock(org.bukkit.entity.WitherSkull.class);
              when(skull.getPersistentDataContainer())
                  .thenReturn(mock(org.bukkit.persistence.PersistentDataContainer.class));
              skulls.add(skull);
              directions.add(((org.bukkit.util.Vector) i.getArgument(1)).clone());
              return skull;
            });
    var fire =
        Abilities.class.getDeclaredMethod(
            "fireSkulls", org.bukkit.entity.Player.class, c.getClass(), StateStore.Artifact.class);
    fire.setAccessible(true);
    fire.invoke(plugin.abilities, player, c, artifact);
    assertEquals(count, skulls.size());
    assertEquals(count, directions.size());
    for (var skull : skulls) {
      verify(skull).setCharged(true);
      verify(skull).setVelocity(argThat(v -> Math.abs(v.length() - 1.4) < .0001));
    }
    long cooldown = artifact.cooldowns.get("active");
    fire.invoke(plugin.abilities, player, c, artifact);
    assertEquals(count, skulls.size());
    assertEquals(cooldown, artifact.cooldowns.get("active"));
  }

  @ParameterizedTest
  @CsvSource({
    "GUARDIAN,false",
    "SCULK,false",
    "DIAL,false",
    "BLAZING,false",
    "BLAZING,true",
    "REND,false"
  })
  void earlyReleaseDecaysAndResumesWithoutSpending(MythicType type, boolean summons)
      throws Exception {
    Object c = begin(type, summons);
    double work = type == MythicType.SCULK ? 1 : 10;
    field(c, "work", work);
    stop();
    assertSame(c, charge());
    assertTrue((boolean) field(c, "suspended"));
    long start = (long) field(c, "pauseStart");
    for (int i = 0; i < 20; i++) plugin.abilities.tick();
    assertEquals(work / 2, (double) field(c, "work"), .001);
    plugin.abilities.teleport(
        new PlayerTeleportEvent(
            fixture.player, fixture.player.getLocation(), fixture.player.getLocation()));
    stop();
    assertEquals(start, (long) field(c, "pauseStart"));
    double remaining = (double) field(c, "work");
    use();
    assertSame(c, charge());
    assertFalse((boolean) field(c, "suspended"));
    assertTrue((double) field(c, "work") <= remaining);
    assertTrue(artifact.cooldowns.isEmpty());
    assertEquals(2000, artifact.xp);
  }

  @ParameterizedTest
  @CsvSource({"GUARDIAN,false", "DIAL,false", "BLAZING,true", "BLAZING,false", "REND,false"})
  void sneakChangesPauseUntilInputSelectsAnAllowedAttack(MythicType type, boolean summons)
      throws Exception {
    Object c = begin(type, summons);
    field(c, "work", 10d);
    fixture.player.setSneaking(!fixture.player.isSneaking());
    plugin.abilities.tick();
    assertTrue((boolean) field(c, "suspended"));
    assertTrue(artifact.cooldowns.isEmpty());
    use();
    assertTrue((boolean) field(c, "suspended"));
    if (type == MythicType.GUARDIAN) {
      assertNotSame(c, charge());
      assertTrue((boolean) field(charge(), "geyser"));
      fixture.player.setSneaking(true);
      use();
      assertNotSame(c, charge());
      assertFalse((boolean) field(charge(), "geyser"));
      assertEquals(0d, (double) field(charge(), "work"));
      return;
    }
    if (type == MythicType.BLAZING || type == MythicType.DIAL) {
      assertNotSame(c, charge());
      assertEquals(0d, field(charge(), "work"));
      return;
    }
    if (type == MythicType.REND) {
      assertNull(charge()); // The newly selected opening action has no valid target.
      fixture.player.setSneaking(false);
      use();
      assertNotSame(c, charge());
      assertEquals(0d, field(charge(), "work"));
      return;
    }
    fixture.player.setSneaking(type == MythicType.GUARDIAN || type == MythicType.DIAL || summons);
    use();
    assertFalse((boolean) field(c, "suspended"));
    assertSame(c, charge());
  }

  @Test
  void nativeInputFallbackPausesAndDoesNotAccumulateTheMissingInputTick() throws Exception {
    Object c = begin(MythicType.GUARDIAN, false);
    field(c, "work", 10d);
    field(c, "inputStart", -10L);
    plugin.abilities.tick();
    assertTrue((boolean) field(c, "suspended"));
    assertEquals(10d, (double) field(c, "work"));
  }

  @Test
  void guardianDamageAndTeleportPauseChargingButEndAnActiveBeam() throws Exception {
    Object c = begin(MythicType.GUARDIAN, false);
    field(c, "work", 20d);
    plugin.abilities.damaged(
        new EntityDamageEvent(fixture.player, EntityDamageEvent.DamageCause.CUSTOM, 1));
    assertSame(c, charge());
    assertTrue((boolean) field(c, "suspended"));
    use();
    plugin.abilities.teleport(
        new PlayerTeleportEvent(
            fixture.player, fixture.player.getLocation(), fixture.player.getLocation()));
    assertTrue((boolean) field(c, "suspended"));
    use();
    field(c, "firing", true);
    plugin.abilities.damaged(
        new EntityDamageEvent(fixture.player, EntityDamageEvent.DamageCause.CUSTOM, 1));
    assertNull(charge());
  }

  @Test
  void elapsedDecayIsAppliedBeforeResumeEvenWithoutAnInterveningTick() throws Exception {
    Object c = begin(MythicType.GUARDIAN, false);
    field(c, "work", 20d);
    stop();
    field(plugin.abilities, "tick", (long) field(c, "pauseStart") + 20);
    use();
    assertSame(c, charge());
    assertEquals(10d, (double) field(c, "work"));
    stop();
    field(plugin.abilities, "tick", (long) field(c, "pauseStart") + 40);
    use();
    assertNotSame(c, charge());
    assertEquals(0d, (double) field(charge(), "work"));
  }

  @Test
  void eligibleSculkReleaseSpendsAndAnnouncesExactlyOnce() throws Exception {
    plugin.settings.set(
        MythicType.SCULK,
        plugin.settings.specs(MythicType.SCULK).stream()
            .filter(s -> s.key().equals("charge"))
            .findFirst()
            .orElseThrow(),
        5);
    Object c = begin(MythicType.SCULK, false);
    field(c, "work", 50d);
    stop();
    assertNull(charge());
    assertEquals(127, artifact.xp);
    assertTrue(artifact.cooldowns.containsKey("active"));
    WorldMock world = (WorldMock) fixture.player.getWorld();
    int particles = world.getSpawnedParticles().size();
    invoke("releaseCharge", c, false);
    assertEquals(127, artifact.xp);
    assertEquals(particles, world.getSpawnedParticles().size());
  }

  @ParameterizedTest
  @CsvSource({
    "GUARDIAN,false",
    "SCULK,false",
    "DIAL,false",
    "BLAZING,false",
    "BLAZING,true",
    "REND,false"
  })
  void suspendedChargesEmitNoChargingParticles(MythicType type, boolean summons) throws Exception {
    Object c = begin(type, summons);
    field(c, "work", type == MythicType.SCULK ? 1d : 10d);
    stop();
    WorldMock world = (WorldMock) fixture.player.getWorld();
    world.clearSpawnedParticles();
    for (int i = 0; i < 10; i++) plugin.abilities.tick();
    assertTrue(world.getSpawnedParticles().isEmpty());
    assertTrue(artifact.cooldowns.isEmpty());
  }

  @Test
  void chargingParticlesAppearBeforeGuardianActivationAndDoNotDuplicateItsBurst() throws Exception {
    WorldMock view = org.mockito.Mockito.spy((WorldMock) fixture.player.getWorld());
    org.mockito.Mockito.doReturn(null)
        .when(view)
        .rayTraceBlocks(
            org.mockito.ArgumentMatchers.any(Location.class),
            org.mockito.ArgumentMatchers.any(org.bukkit.util.Vector.class),
            org.mockito.ArgumentMatchers.anyDouble(),
            org.mockito.ArgumentMatchers.any(FluidCollisionMode.class),
            org.mockito.ArgumentMatchers.anyBoolean());
    fixture.player.teleport(new Location(view, 0, 64, 0));
    Object c = begin(MythicType.GUARDIAN, false);
    field(c, "work", 20d);
    WorldMock world = (WorldMock) fixture.player.getWorld();
    world.clearSpawnedParticles();
    field(plugin.abilities, "tick", 5L);
    invoke("chargeFeedback", c, true);
    assertEquals(1, world.getSpawnedParticles().size());
    field(c, "work", 60d);
    invoke("beam", c, true);
    assertEquals(2, world.getSpawnedParticles().size());
    invoke("beam", c, true);
    assertEquals(2, world.getSpawnedParticles().size());
  }

  @Test
  void blinkChargingParticlesSurroundPlayerAndStopDuringSuspension() throws Exception {
    Object c = begin(MythicType.REND, false);
    WorldMock world = (WorldMock) fixture.player.getWorld();
    world.clearSpawnedParticles();
    field(plugin.abilities, "tick", 5L);
    invoke("chargeFeedback", c, true);
    assertEquals(16, world.getSpawnedParticles().size());
    world.clearSpawnedParticles();
    field(c, "work", 8d);
    stop();
    for (int i = 0; i < 10; i++) plugin.abilities.tick();
    assertTrue(world.getSpawnedParticles().isEmpty());
    use();
    field(plugin.abilities, "tick", 5L);
    invoke("chargeFeedback", c, true);
    assertEquals(16, world.getSpawnedParticles().size());
  }

  @Test
  void disablingAbilityClearsSuspendedProgress() throws Exception {
    Object c = begin(MythicType.GUARDIAN, false);
    field(c, "work", 20d);
    stop();
    var active =
        plugin.settings.specs(MythicType.GUARDIAN).stream()
            .filter(s -> s.key().equals("active"))
            .findFirst()
            .orElseThrow();
    plugin.settings.set(MythicType.GUARDIAN, active, 0);
    plugin.abilities.tick();
    assertNull(charge());
  }

  @Test
  void rendDamagePreservesChargeWhileDropClearsAndRecoveryClears() throws Exception {
    Object c = begin(MythicType.REND, false);
    field(c, "work", 8d);
    plugin.abilities.damaged(
        new EntityDamageEvent(fixture.player, EntityDamageEvent.DamageCause.CUSTOM, 1));
    assertSame(c, charge());
    assertEquals(8d, field(c, "work"));
    assertFalse((boolean) field(c, "suspended"));
    fixture.player.getInventory().setItemInMainHand(null);
    artifact.holder = null;
    plugin.abilities.tick();
    assertNull(charge());
    assertTrue(((Map<?, ?>) field(plugin.abilities, "bars")).isEmpty());
    artifact.holder = fixture.player.getUniqueId();
    fixture.player.getInventory().setItemInMainHand(plugin.items.make(artifact));
    use();
    assertNotSame(c, charge());
    assertEquals(0d, field(charge(), "work"));
    plugin.protection.recover(MythicType.REND);
    assertNull(charge());
  }

  @ParameterizedTest
  @CsvSource({"identity", "logout", "disabled", "shutdown", "death"})
  void rendHardLifecycleEventsClearSuspendedProgress(String reason) throws Exception {
    Object c = begin(MythicType.REND, false);
    field(c, "work", 8d);
    stop();
    switch (reason) {
      case "identity" -> {
        plugin.store.artifacts.remove(artifact.id);
        plugin.abilities.tick();
      }
      case "logout" ->
          plugin.abilities.quit(
              new PlayerQuitEvent(fixture.player, net.kyori.adventure.text.Component.empty()));
      case "disabled" -> {
        var spec =
            plugin.settings.specs(MythicType.REND).stream()
                .filter(v -> v.key().equals("active"))
                .findFirst()
                .orElseThrow();
        plugin.settings.set(MythicType.REND, spec, 0);
        plugin.abilities.tick();
      }
      case "shutdown" -> plugin.abilities.shutdown();
      case "death" -> {
        fixture.player.setHealth(0);
        plugin.abilities.tick();
      }
    }
    assertNull(charge());
  }
}
