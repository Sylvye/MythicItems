package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.*;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockSpreadEvent;
import org.junit.jupiter.api.*;

class DenseSculkTest {
  GameplayTest fixture;
  Terrain terrain;
  Location origin;
  NativeBridge bridge;

  @BeforeEach
  void setup() {
    fixture = new GameplayTest();
    fixture.setup();
    terrain = fixture.plugin.abilities.terrain;
    origin = new Location(fixture.player.getWorld(), 0, 64, 0);
    for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) origin.getWorld().loadChunk(x, z);
    bridge = mock(NativeBridge.class);
    fixture.plugin.nativeBridge = bridge;
    when(bridge.feature(anyString(), any(), anyDouble(), anyLong())).thenReturn(Map.of());
  }

  @AfterEach
  void cleanup() {
    fixture.cleanup();
  }

  @SuppressWarnings("unchecked")
  Deque<Object> jobs() throws Exception {
    var field = Terrain.class.getDeclaredField("jobs");
    field.setAccessible(true);
    return (Deque<Object>) field.get(terrain);
  }

  void step() throws Exception {
    Object job = jobs().removeFirst();
    var task = job.getClass().getDeclaredMethod("task");
    task.setAccessible(true);
    ((Runnable) task.invoke(job)).run();
  }

  void drain() throws Exception {
    for (int i = 0; i < 100000 && !jobs().isEmpty(); i++) step();
    assertTrue(jobs().isEmpty());
  }

  @Test
  void groundSearchHandlesHillsCavesPlantsWaterAndFoliage() {
    var world = origin.getWorld();
    for (int x = -2; x <= 2; x++) world.getBlockAt(x, 63 + x * 3, 0).setType(Material.GRASS_BLOCK);
    world.getBlockAt(2, 70, 0).setType(Material.SHORT_GRASS);
    for (int x = -2; x <= 2; x++)
      assertEquals(64 + x * 3, Terrain.sculkSurface(origin, x, 0).getBlockY());
    world.getBlockAt(2, 70, 0).setType(Material.DANDELION);
    assertEquals(70, Terrain.sculkSurface(origin, 2, 0).getBlockY());
    world.getBlockAt(2, 70, 0).setType(Material.WATER);
    assertNull(Terrain.sculkSurface(origin, 2, 0));
    world.getBlockAt(0, 63, 0).setType(Material.OAK_LOG);
    assertNull(Terrain.sculkSurface(origin, 0, 0));
    world.getBlockAt(0, 63, 0).setType(Material.STONE);
    world.getBlockAt(0, 80, 0).setType(Material.STONE);
    assertEquals(
        64, Terrain.sculkSurface(origin, 0, 0).getBlockY(), "cave floor must win over roof");
    assertNull(Terrain.sculkSurface(origin, 48, 0));
    assertFalse(world.isChunkLoaded(3, 0));
  }

  @Test
  void nativeGroundConversionClearsFlowersButRespectsBothProtectionTargets() throws Exception {
    var ground = origin.clone().add(0, -1, 0);
    ground.getBlock().setType(Material.GRASS_BLOCK);
    origin.getBlock().setType(Material.DANDELION);
    when(bridge.feature(anyString(), any(), anyDouble(), anyLong()))
        .thenReturn(Map.of(ground, Material.SCULK.createBlockData()));
    terrain.sculk(origin, 1, 42L);
    drain();
    assertEquals(Material.SCULK, ground.getBlock().getType());
    assertTrue(origin.getBlock().getType().isAir());
    for (boolean protectBase : List.of(true, false)) {
      ground.getBlock().setType(Material.GRASS_BLOCK);
      origin.getBlock().setType(Material.DANDELION);
      Listener protect =
          new Listener() {
            @EventHandler
            public void protect(BlockSpreadEvent event) {
              if (event.getBlock().getLocation().equals(protectBase ? ground : origin))
                event.setCancelled(true);
            }
          };
      fixture.plugin.getServer().getPluginManager().registerEvents(protect, fixture.plugin);
      terrain.sculk(origin, 1, 42L);
      drain();
      assertEquals(Material.GRASS_BLOCK, ground.getBlock().getType());
      assertEquals(Material.DANDELION, origin.getBlock().getType());
      HandlerList.unregisterAll(protect);
    }
  }

  @Test
  void tallPlantsClearBothHalvesAndPreserveProtectedOrChangedUpperHalf() throws Exception {
    var ground = origin.clone().add(0, -1, 0);
    var upper = origin.clone().add(0, 1, 0);
    when(bridge.feature(anyString(), any(), anyDouble(), anyLong()))
        .thenReturn(Map.of(ground, Material.SCULK.createBlockData()));
    for (int mode = 0; mode < 3; mode++) {
      ground.getBlock().setType(Material.GRASS_BLOCK);
      var bottom = (org.bukkit.block.data.Bisected) Material.TALL_GRASS.createBlockData();
      bottom.setHalf(org.bukkit.block.data.Bisected.Half.BOTTOM);
      origin.getBlock().setBlockData(bottom);
      var top = (org.bukkit.block.data.Bisected) bottom.clone();
      top.setHalf(org.bukkit.block.data.Bisected.Half.TOP);
      upper.getBlock().setBlockData(top);
      int behavior = mode;
      Listener protect =
          new Listener() {
            @EventHandler
            public void protect(BlockSpreadEvent event) {
              if (!event.getBlock().getLocation().equals(upper)) return;
              if (behavior == 1) event.setCancelled(true);
              if (behavior == 2) upper.getBlock().setType(Material.GLASS);
            }
          };
      fixture.plugin.getServer().getPluginManager().registerEvents(protect, fixture.plugin);
      terrain.sculk(origin, 1, 42L);
      drain();
      if (mode == 0) {
        assertEquals(Material.SCULK, ground.getBlock().getType());
        assertTrue(origin.getBlock().getType().isAir());
        assertTrue(upper.getBlock().getType().isAir());
      } else {
        assertEquals(Material.GRASS_BLOCK, ground.getBlock().getType());
        assertEquals(Material.TALL_GRASS, origin.getBlock().getType());
        assertEquals(mode == 1 ? Material.TALL_GRASS : Material.GLASS, upper.getBlock().getType());
      }
      HandlerList.unregisterAll(protect);
    }
  }

  @Test
  void emptyNativeFeaturesHaveOnlyTwoBoundedRepairPasses() throws Exception {
    origin.clone().add(0, -1, 0).getBlock().setType(Material.STONE);
    terrain.sculk(origin, 1, 42L);
    drain();
    verify(bridge, times(3))
        .feature(eq("minecraft:sculk_patch_deep_dark"), any(), anyDouble(), anyLong());
    assertEquals(Material.STONE, origin.clone().add(0, -1, 0).getBlock().getType());
  }

  @Test
  void cancelledGroundIsNotRetriedAndPurgeRemovesContinuations() throws Exception {
    var ground = origin.clone().add(0, -1, 0);
    ground.getBlock().setType(Material.STONE);
    var cancelled = new AtomicInteger();
    fixture
        .plugin
        .getServer()
        .getPluginManager()
        .registerEvents(
            new Listener() {
              @EventHandler
              public void protect(BlockSpreadEvent event) {
                cancelled.incrementAndGet();
                event.setCancelled(true);
              }
            },
            fixture.plugin);
    when(bridge.feature(anyString(), any(), anyDouble(), anyLong()))
        .thenReturn(Map.of(ground, Material.SCULK.createBlockData()));
    terrain.sculk(origin, 1, 42L);
    drain();
    assertEquals(1, cancelled.get());
    verify(bridge, times(1)).feature(anyString(), any(), anyDouble(), anyLong());
    terrain.sculk(origin, 16, 42L);
    step();
    terrain.purge(MythicType.SCULK);
    assertTrue(jobs().isEmpty());
  }

  @Test
  void concurrentNaturalGroundChangesAndChunkUnloadCannotBecomeRepairTargets() throws Exception {
    var ground = origin.clone().add(0, -1, 0);
    ground.getBlock().setType(Material.STONE);
    var staged = new AtomicInteger();
    when(bridge.feature(anyString(), any(), anyDouble(), anyLong()))
        .thenAnswer(
            invocation -> {
              staged.incrementAndGet();
              return Map.of(ground, Material.SCULK.createBlockData());
            });
    terrain.sculk(origin, 1, 42L);
    while (staged.get() == 0) step();
    ground.getBlock().setType(Material.DIRT);
    drain();
    assertEquals(Material.DIRT, ground.getBlock().getType());
    assertEquals(1, staged.get());
    terrain.sculk(origin, 1, 42L);
    while (staged.get() < 2) step();
    origin.getWorld().unloadChunk(0, 0);
    drain();
    assertFalse(origin.getWorld().isChunkLoaded(0, 0));
  }
}
