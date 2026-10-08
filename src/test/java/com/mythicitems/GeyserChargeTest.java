package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.lang.reflect.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.util.*;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.*;
import org.mockbukkit.mockbukkit.world.WorldMock;

class GeyserChargeTest {
  GameplayTest fixture;
  WorldMock world;
  StateStore.Artifact artifact;

  @BeforeEach
  void setup() {
    fixture = new GameplayTest();
    fixture.setup();
    world = spy((WorldMock) fixture.player.getWorld());
    fixture.player.teleport(new Location(world, .5, 64.1, .5));
    artifact = fixture.grant(MythicType.GUARDIAN);
    for (int x = -1; x <= 0; x++) for (int z = -1; z <= 5; z++) world.loadChunk(x, z);
    doAnswer(
            i -> {
              int x = i.getArgument(0), y = i.getArgument(1), z = i.getArgument(2);
              Block block = mock(org.mockbukkit.mockbukkit.block.BlockMock.class);
              when(block.getWorld()).thenReturn(world);
              when(block.getX()).thenReturn(i.getArgument(0));
              when(block.getY()).thenReturn(y);
              when(block.getZ()).thenReturn(i.getArgument(2));
              when(block.getLocation()).thenReturn(new Location(world, x, y, z));
              VoxelShape shape = mock(VoxelShape.class);
              when(shape.getBoundingBoxes())
                  .thenReturn(y == 63 ? List.of(new BoundingBox(0, 0, 0, 1, 1, 1)) : List.of());
              when(block.getCollisionShape()).thenReturn(shape);
              return block;
            })
        .when(world)
        .getBlockAt(anyInt(), anyInt(), anyInt());
    doAnswer(
            i ->
                new RayTraceResult(
                    new Vector(.5, 64, 3.5), world.getBlockAt(0, 63, 3), BlockFace.UP))
        .when(world)
        .rayTrace(
            any(Location.class),
            any(Vector.class),
            anyDouble(),
            any(FluidCollisionMode.class),
            anyBoolean(),
            anyDouble(),
            any());
    doReturn(List.of()).when(world).getNearbyEntities(any(BoundingBox.class));
  }

  @AfterEach
  void cleanup() {
    fixture.cleanup();
  }

  static Object field(Object object, String name) throws Exception {
    Field field = object.getClass().getDeclaredField(name);
    field.setAccessible(true);
    return field.get(object);
  }

  static void field(Object object, String name, Object value) throws Exception {
    Field field = object.getClass().getDeclaredField(name);
    field.setAccessible(true);
    field.set(object, value);
  }

  Object charge() throws Exception {
    return ((Map<?, ?>) field(fixture.plugin.abilities, "charges"))
        .get(fixture.player.getUniqueId());
  }

  Object start(boolean sneak) throws Exception {
    fixture.player.setSneaking(sneak);
    fixture.plugin.abilities.use(
        new PlayerInteractEvent(
            fixture.player,
            Action.RIGHT_CLICK_AIR,
            fixture.player.getInventory().getItemInMainHand(),
            null,
            BlockFace.SELF,
            EquipmentSlot.HAND));
    return charge();
  }

  void release(Object charge) throws Exception {
    Method method =
        Abilities.class.getDeclaredMethod("releaseCharge", Player.class, charge.getClass());
    method.setAccessible(true);
    method.invoke(fixture.plugin.abilities, fixture.player, charge);
  }

  @Test
  void releaseUsesCurrentAimAndPersistsOnlyGeyserCooldown() throws Exception {
    Object charge = start(false);
    assertEquals(true, field(charge, "geyser"));
    field(charge, "work", 40d);
    release(charge);
    assertNull(charge());
    assertEquals(Set.of("geyser"), artifact.cooldowns.keySet());
    assertTrue(artifact.cooldowns.get("geyser") - fixture.plugin.store.gameTick > 580);
    verify(world)
        .rayTrace(
            any(Location.class),
            any(Vector.class),
            eq(64d),
            eq(FluidCollisionMode.NEVER),
            eq(true),
            eq(0d),
            any());
    assertNull(start(false));
    assertNotNull(start(true));
  }

  @Test
  void beamCooldownLeavesGeyserAvailableAndChargingCapsWithoutFiring() throws Exception {
    artifact.cooldowns.put("active", fixture.plugin.store.gameTick + 600);
    assertNull(start(true));
    Object charge = start(false);
    assertNotNull(charge);
    field(charge, "work", 99d);
    // Keep the native-input grace period open; MockBukkit does not implement active-item input.
    field(charge, "inputStart", (long) field(fixture.plugin.abilities, "tick") + 1000);
    for (int i = 0; i < 25; i++) fixture.plugin.abilities.tick();
    assertSame(charge, charge());
    assertEquals(100d, field(charge, "work"));
    assertFalse(artifact.cooldowns.containsKey("geyser"));
    verify(world, never())
        .rayTrace(
            any(Location.class),
            any(Vector.class),
            anyDouble(),
            any(FluidCollisionMode.class),
            anyBoolean(),
            anyDouble(),
            any());
  }

  @Test
  void earlyReleaseAndMissingTargetSpendNothing() throws Exception {
    Object charge = start(false);
    field(charge, "work", 19d);
    release(charge);
    assertNull(charge());
    assertTrue(artifact.cooldowns.isEmpty());
    charge = start(false);
    field(charge, "work", 100d);
    doReturn(null)
        .when(world)
        .rayTrace(
            any(Location.class),
            any(Vector.class),
            anyDouble(),
            any(FluidCollisionMode.class),
            anyBoolean(),
            anyDouble(),
            any());
    release(charge);
    assertNull(charge());
    assertTrue(artifact.cooldowns.isEmpty());
  }

  @Test
  void damageSwitchTeleportAndSneakDiscardPressureWithoutCooldown() throws Exception {
    Object charge = start(false);
    field(charge, "work", 80d);
    fixture.plugin.abilities.damaged(
        new EntityDamageEvent(fixture.player, EntityDamageEvent.DamageCause.FALL, 2));
    assertNull(charge());
    start(false);
    fixture.plugin.abilities.switched(new PlayerItemHeldEvent(fixture.player, 0, 1));
    assertNull(charge());
    start(false);
    fixture.plugin.abilities.teleport(
        new PlayerTeleportEvent(
            fixture.player,
            fixture.player.getLocation(),
            fixture.player.getLocation().add(1, 0, 0)));
    assertNull(charge());
    start(false);
    fixture.plugin.abilities.sneakChanged(new PlayerToggleSneakEvent(fixture.player, true));
    assertNull(charge());
    assertTrue(artifact.cooldowns.isEmpty());
  }

  @Test
  void disabledAbilityAndInvalidCustodyCannotRelease() throws Exception {
    Object charge = start(false);
    field(charge, "work", 100d);
    fixture.plugin.settings.set(
        MythicType.GUARDIAN,
        fixture.plugin.settings.specs(MythicType.GUARDIAN).stream()
            .filter(s -> s.key().equals("active"))
            .findFirst()
            .orElseThrow(),
        0);
    release(charge);
    assertNull(charge());
    assertTrue(artifact.cooldowns.isEmpty());
  }

  @Test
  void clickingAnEntityStartsGeyserAndRespectsCancelledInteractions() throws Exception {
    Player player = spy(fixture.player);
    doNothing().when(player).startUsingItem(EquipmentSlot.HAND);
    var target = mock(org.bukkit.entity.Villager.class);
    var denied = new PlayerInteractEntityEvent(player, target, EquipmentSlot.HAND);
    denied.setCancelled(true);
    fixture.server.getPluginManager().callEvent(denied);
    assertNull(charge());
    var event = new PlayerInteractEntityEvent(player, target, EquipmentSlot.HAND);
    fixture.plugin.abilities.tomusEntityUse(event);
    assertTrue(event.isCancelled());
    assertNotNull(charge());
    verify(player).startUsingItem(EquipmentSlot.HAND);
  }

  @Test
  void changingAttackModeStartsFreshWithoutWaitingForBeamChargeDecay() throws Exception {
    Object beam = start(true);
    field(beam, "work", 40d);
    Object geyser = start(false);
    assertNotSame(beam, geyser);
    assertEquals(true, field(geyser, "geyser"));
    assertEquals(0d, field(geyser, "work"));
    Object nextBeam = start(true);
    assertNotSame(geyser, nextBeam);
    assertEquals(false, field(nextBeam, "geyser"));
    assertTrue(artifact.cooldowns.isEmpty());
  }
}
