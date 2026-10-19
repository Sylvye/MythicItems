package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.*;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.entity.*;
import org.bukkit.util.*;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

class GeysersTest {
  @TempDir java.nio.file.Path folder;
  Settings settings;
  World world;
  Player owner;
  NativeBridge bridge;
  Geysers geysers;
  Map<String, Block> blocks;

  @BeforeEach
  void setup() {
    settings = new Settings(folder);
    world = mock(World.class);
    owner = mock(Player.class);
    bridge = mock(NativeBridge.class);
    blocks = new HashMap<>();
    when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
    when(world.getMinHeight()).thenReturn(-64);
    when(world.getMaxHeight()).thenReturn(320);
    when(world.getBlockAt(anyInt(), anyInt(), anyInt()))
        .thenAnswer(i -> block(i.getArgument(0), i.getArgument(1), i.getArgument(2)));
    when(owner.getWorld()).thenReturn(world);
    when(owner.getEyeLocation()).thenReturn(new Location(world, .5, 66, .5));
    when(world.getNearbyEntities(any(BoundingBox.class))).thenReturn(List.of());
    geysers = new Geysers(settings, bridge, (player, target) -> target != player);
  }

  @AfterEach
  void cleanup() {
    settings.close();
  }

  Block block(int x, int y, int z) {
    return blocks.computeIfAbsent(
        x + "/" + y + "/" + z,
        key -> {
          Block block = mock(Block.class);
          when(block.getWorld()).thenReturn(world);
          when(block.getX()).thenReturn(x);
          when(block.getY()).thenReturn(y);
          when(block.getZ()).thenReturn(z);
          when(block.getLocation()).thenAnswer(i -> new Location(world, x, y, z));
          shape(block, y == 63 ? List.of(new BoundingBox(0, 0, 0, 1, 1, 1)) : List.of());
          return block;
        });
  }

  void shape(Block block, List<BoundingBox> boxes) {
    VoxelShape shape = mock(VoxelShape.class);
    when(shape.getBoundingBoxes()).thenReturn(boxes);
    when(block.getCollisionShape()).thenReturn(shape);
  }

  <T extends Entity> T entity(Class<T> type, double x, double y, double z) {
    T entity = mock(type);
    when(entity.getUniqueId()).thenReturn(UUID.randomUUID());
    when(entity.isValid()).thenReturn(true);
    when(entity.getLocation()).thenAnswer(i -> new Location(world, x, y, z));
    when(entity.getBoundingBox())
        .thenReturn(new BoundingBox(x - .3, y, z - .3, x + .3, y + 1.8, z + .3));
    when(entity.getVelocity()).thenReturn(new Vector(.2, 0, -.1));
    return entity;
  }

  @Test
  void pressureAndFractionalPulseBoundaries() {
    assertEquals(0, Geysers.pressure(19));
    assertEquals(1, Geysers.pressure(20));
    assertEquals(4, Geysers.pressure(99));
    assertEquals(5, Geysers.pressure(100));
    assertEquals(5, Geysers.pressure(1000));
    List<Integer> pulses = new ArrayList<>();
    long previous = -1;
    for (int tick = 0; tick < 100; tick++) {
      long current = Abilities.pulseIndex(tick, 1.0 / 3);
      if (current > previous) pulses.add(tick);
      previous = current;
    }
    assertEquals(List.of(0, 7, 14, 20, 27, 34, 40, 47, 54, 60, 67, 74, 80, 87, 94), pulses);
    assertEquals(1, Abilities.pulseIndex(10, .5));
  }

  @Test
  void fieldUsesCircularFalloffRandomGapsAndStableSeeds() {
    var first = Geysers.columns(block(0, 63, 0), 5, new Random(123));
    assertEquals(first, Geysers.columns(block(0, 63, 0), 5, new Random(123)));
    assertNotEquals(first, Geysers.columns(block(0, 63, 0), 5, new Random(321)));
    assertTrue(first.size() > 10 && first.size() < 81);
    assertEquals(5, first.getFirst().pressure());
    assertTrue(first.stream().anyMatch(c -> c.pressure() == 1));
    assertTrue(
        first.stream().anyMatch(c -> c.base().getBlockX() != 0 && c.base().getBlockZ() != 0));
    for (var column : first) {
      double distance = Math.hypot(column.base().getBlockX(), column.base().getBlockZ());
      assertTrue(distance <= 5);
      assertEquals(Math.max(1, 5 - (int) Math.floor(distance)), column.pressure());
    }
  }

  @Test
  void terrainRejectsMissingSupportLiquidsUnloadedChunksAndLowCeilings() {
    Block target = block(0, 63, 0);
    when(target.isLiquid()).thenReturn(true);
    assertTrue(Geysers.columns(target, 5, new Random(1)).isEmpty());
    when(target.isLiquid()).thenReturn(false);
    shape(target, List.of());
    assertTrue(Geysers.columns(target, 5, new Random(1)).isEmpty());
    shape(target, List.of(new BoundingBox(0, 0, 0, 1, 1, 1)));
    when(world.isChunkLoaded(0, 0)).thenReturn(false);
    assertTrue(Geysers.columns(target, 5, new Random(1)).isEmpty());
    when(world.isChunkLoaded(0, 0)).thenReturn(true);
    shape(block(0, 65, 0), List.of(new BoundingBox(0, 0, 0, 1, 1, 1)));
    assertTrue(Geysers.columns(target, 5, new Random(1)).isEmpty());
    shape(block(0, 65, 0), List.of());
    shape(block(0, 70, 0), List.of(new BoundingBox(0, 0, 0, 1, 1, 1)));
    var columns = Geysers.columns(target, 5, new Random(1));
    assertEquals(70, columns.getFirst().top());
    shape(block(0, 63, 0), List.of(new BoundingBox(0, 0, 0, 1, .5, 1)));
    assertEquals(63.51, Geysers.columns(target, 1, new Random(1)).getFirst().base().getY(), .001);
  }

  @Test
  void aimingChoosesEntityGroundAndRejectsGroundOutsideRange() {
    Entity target = entity(Cow.class, .5, 66, 6.5);
    Block near = block(0, 63, 6), far = block(0, 63, 65);
    when(world.rayTrace(
            any(Location.class),
            any(Vector.class),
            anyDouble(),
            any(FluidCollisionMode.class),
            anyBoolean(),
            anyDouble(),
            any()))
        .thenReturn(new RayTraceResult(new Vector(.5, 66, 6.5), target));
    when(world.rayTraceBlocks(
            any(Location.class),
            any(Vector.class),
            anyDouble(),
            any(FluidCollisionMode.class),
            anyBoolean()))
        .thenReturn(new RayTraceResult(new Vector(.5, 64, 6.5), near, BlockFace.UP));
    assertSame(block(0, 63, 6), geysers.target(owner));
    when(world.rayTraceBlocks(
            any(Location.class),
            any(Vector.class),
            anyDouble(),
            any(FluidCollisionMode.class),
            anyBoolean()))
        .thenReturn(new RayTraceResult(new Vector(.5, 64, 65.5), far, BlockFace.UP));
    assertNull(geysers.target(owner));
  }

  @Test
  void attackHitsOnceAtStrongestPressureAndLaunchesCasterPetsAndItems() {
    Cow victim = entity(Cow.class, .5, 64.1, .5);
    Wolf pet = entity(Wolf.class, .5, 64.1, .5);
    Item item = entity(Item.class, .5, 64.1, .5);
    when(owner.isValid()).thenReturn(true);
    when(owner.getUniqueId()).thenReturn(UUID.randomUUID());
    BoundingBox ownerBox = victim.getBoundingBox();
    when(owner.getBoundingBox()).thenReturn(ownerBox);
    when(owner.getLocation()).thenReturn(new Location(world, .5, 64.1, .5));
    when(owner.getVelocity()).thenReturn(new Vector(.2, 0, -.1));
    geysers = new Geysers(settings, bridge, (p, target) -> target == victim);
    when(world.getNearbyEntities(any(BoundingBox.class)))
        .thenReturn(List.of(victim, pet, owner, item));
    Location base = new Location(world, .5, 64.01, .5);
    geysers.erupt(
        owner, List.of(new Geysers.Column(base, 1, 68.01), new Geysers.Column(base, 5, 88.01)));
    verify(victim, times(1))
        .damage(
            settings.value(MythicType.GUARDIAN, "geyser-damage")
                + 5 * settings.value(MythicType.GUARDIAN, "geyser-pressure-damage"),
            owner);
    verify(pet, never()).damage(anyDouble(), any(Entity.class));
    verify(owner, never()).damage(anyDouble(), any(Entity.class));
    for (Entity entity : List.of(victim, pet, owner, item)) {
      var velocity = org.mockito.ArgumentCaptor.forClass(Vector.class);
      verify(bridge).portalLaunch(eq(entity), velocity.capture());
      assertEquals(.2, velocity.getValue().getX());
      assertEquals(-.1, velocity.getValue().getZ());
      assertTrue(velocity.getValue().getY() > 1);
      verify(entity, never()).setFallDistance(anyFloat());
    }
    verify(world)
        .spawnParticle(
            eq(Particle.GEYSER),
            eq(base),
            eq(1),
            eq(0d),
            eq(0d),
            eq(0d),
            eq(0d),
            argThat((Particle.Geyser p) -> p.getWaterBlocks() == 5));
  }

  @Test
  void launchOnlyUsesIntersectingBodiesAndRespectsCancelledDamage() {
    Cow victim = entity(Cow.class, .5, 64.1, .5);
    Cow outside = entity(Cow.class, 2, 64.1, .5);
    var event = mock(org.bukkit.event.entity.EntityDamageEvent.class);
    when(event.isCancelled()).thenReturn(true);
    when(victim.getLastDamageCause()).thenReturn(event);
    when(world.getNearbyEntities(any(BoundingBox.class))).thenReturn(List.of(victim, outside));
    geysers.erupt(owner, List.of(new Geysers.Column(new Location(world, .5, 64.01, .5), 2, 73.01)));
    verify(victim)
        .damage(
            settings.value(MythicType.GUARDIAN, "geyser-damage")
                + 2 * settings.value(MythicType.GUARDIAN, "geyser-pressure-damage"),
            owner);
    verify(outside, never()).damage(anyDouble(), any(Entity.class));
    verifyNoInteractions(bridge);
  }

  @Test
  void velocityReachesOneBlockAboveEachNativePlumeTop() {
    for (int pressure = 1; pressure <= 5; pressure++) {
      double height = 5 * pressure;
      double velocity = Geysers.launchVelocity(height, .08, .98), rise = 0;
      while (velocity > 0) {
        rise += velocity;
        velocity = (velocity - .08) * .98;
      }
      assertEquals(height, rise, 1e-6);
    }
  }
}
