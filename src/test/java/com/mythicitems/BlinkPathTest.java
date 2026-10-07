package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.util.*;
import org.junit.jupiter.api.*;

class BlinkPathTest {
  World world;
  WorldBorder border;
  Map<List<Integer>, List<BoundingBox>> shapes;
  BoundingBox body = new BoundingBox(.2, 64, .2, .8, 65.8, .8);
  Location start, eyes;

  @BeforeEach
  void setup() {
    world = mock(World.class);
    border = mock(WorldBorder.class);
    when(world.getWorldBorder()).thenReturn(border);
    when(border.getCenter()).thenReturn(new Location(world, 0, 0, 0));
    when(border.getSize()).thenReturn(1000d);
    when(world.getMinHeight()).thenReturn(-64);
    when(world.getMaxHeight()).thenReturn(320);
    start = new Location(world, .5, 64, .5);
    eyes = start.clone().add(0, 1.62, 0);
    shapes = new HashMap<>();
    when(world.getBlockAt(anyInt(), anyInt(), anyInt()))
        .thenAnswer(
            inv -> {
              Block block = mock(Block.class);
              VoxelShape shape = mock(VoxelShape.class);
              when(shape.getBoundingBoxes())
                  .thenReturn(
                      shapes.getOrDefault(
                          List.of(inv.getArgument(0), inv.getArgument(1), inv.getArgument(2)),
                          List.of()));
              when(block.getCollisionShape()).thenReturn(shape);
              return block;
            });
  }

  void solid(int x, int y, int z) {
    shapes.put(List.of(x, y, z), List.of(new BoundingBox(0, 0, 0, 1, 1, 1)));
  }

  Location blink() {
    return BlinkPath.destination(start, eyes, body, 8);
  }

  @Test
  void shallowDownwardAimOnFlatGroundUsesEyeRay() {
    eyes.setPitch(5);
    for (int z = 0; z <= 9; z++) solid(0, 63, z);
    Location dest = blink();
    assertNotNull(dest);
    assertEquals(.5 + 8 * Math.cos(Math.toRadians(5)), dest.getZ(), 1e-6);
    assertTrue(dest.getY() > 64);
    verify(world).rayTraceBlocks(eyes, eyes.getDirection(), 8, FluidCollisionMode.NEVER, true);
  }

  @Test
  void onlyLandingBodyIsCheckedRatherThanSweepingThePath() {
    solid(0, 64, 3);
    assertEquals(8.5, blink().getZ(), 1e-6);
  }

  @Test
  void rayHitStopsBlinkBeforeWallAndLandingBodyRemainsClear() {
    for (int y = 64; y <= 68; y++) solid(0, y, 3);
    var hit =
        new RayTraceResult(
            new Vector(.5, 65.62, 3), world.getBlockAt(0, 65, 3), org.bukkit.block.BlockFace.NORTH);
    when(world.rayTraceBlocks(eyes, eyes.getDirection(), 8, FluidCollisionMode.NEVER, true))
        .thenReturn(hit);
    Location dest = blink();
    assertNotNull(dest);
    assertTrue(dest.getZ() + .3 <= 3);
    assertTrue(dest.getZ() > 2.5);
  }

  @Test
  void downwardRayCanLandOnTopOfGround() {
    eyes.setPitch(45);
    solid(0, 63, 2);
    var hit =
        new RayTraceResult(
            new Vector(.5, 64, 2.12), world.getBlockAt(0, 63, 2), org.bukkit.block.BlockFace.UP);
    when(world.rayTraceBlocks(eyes, eyes.getDirection(), 8, FluidCollisionMode.NEVER, true))
        .thenReturn(hit);
    Location dest = blink();
    assertNotNull(dest);
    assertEquals(64.01, dest.getY(), 1e-6);
  }

  @Test
  void blockedLandingBacksUpAlongRay() {
    solid(0, 66, 8);
    Location dest = blink();
    assertNotNull(dest);
    assertTrue(dest.getZ() + .3 <= 8 + 1e-7);
  }

  @Test
  void noLandingSpaceReturnsNull() {
    for (int z = 0; z <= 9; z++) solid(0, 66, z);
    assertNull(blink());
  }

  @Test
  void fullBodyRemainsInsideBorderAndWorldHeight() {
    when(border.getSize()).thenReturn(6d);
    Location dest = blink();
    assertNotNull(dest);
    assertTrue(dest.getZ() + .3 <= 3);
    when(world.getMaxHeight()).thenReturn(65);
    assertNull(blink());
  }
}
