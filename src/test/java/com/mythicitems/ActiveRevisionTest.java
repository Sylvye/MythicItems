package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;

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
    plugin.abilities.use(
        new PlayerInteractEvent(
            fixture.player,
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
  @CsvSource({"GUARDIAN,false", "SCULK,false", "DIAL,false", "BLAZING,false", "BLAZING,true"})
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
  @CsvSource({"GUARDIAN,false", "DIAL,false", "BLAZING,true", "BLAZING,false"})
  void changingSneakModePausesWithoutChangingActivationMode(MythicType type, boolean summons)
      throws Exception {
    Object c = begin(type, summons);
    field(c, "work", 10d);
    fixture.player.setSneaking(!fixture.player.isSneaking());
    plugin.abilities.tick();
    assertTrue((boolean) field(c, "suspended"));
    assertTrue(artifact.cooldowns.isEmpty());
    use();
    assertTrue((boolean) field(c, "suspended"));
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
    Object c = begin(MythicType.SCULK, false);
    field(c, "work", 50d);
    stop();
    assertNull(charge());
    assertEquals(1000, artifact.xp);
    assertTrue(artifact.cooldowns.containsKey("active"));
    WorldMock world = (WorldMock) fixture.player.getWorld();
    int particles = world.getSpawnedParticles().size();
    invoke("releaseCharge", c, false);
    assertEquals(1000, artifact.xp);
    assertEquals(particles, world.getSpawnedParticles().size());
  }

  @ParameterizedTest
  @CsvSource({"GUARDIAN,false", "SCULK,false", "DIAL,false", "BLAZING,false", "BLAZING,true"})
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
}
