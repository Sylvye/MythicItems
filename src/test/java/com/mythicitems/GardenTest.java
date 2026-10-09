package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.*;
import org.bukkit.Tag;
import org.bukkit.block.Biome;
import org.bukkit.block.data.Orientable;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockSpreadEvent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class GardenTest {
  GameplayTest fixture;
  Terrain terrain;
  NativeBridge bridge;
  Location origin;

  @BeforeEach
  void setup() {
    fixture = new GameplayTest();
    fixture.setup();
    origin = new Location(fixture.player.getWorld(), 0, 64, 0);
    for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) origin.getWorld().loadChunk(x, z);
    terrain = fixture.plugin.abilities.terrain;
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
    Field field = Terrain.class.getDeclaredField("jobs");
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

  void columnTask(String name, Location column) throws Exception {
    var method = Terrain.class.getDeclaredMethod(name, Location.class, Location.class);
    method.setAccessible(true);
    method.invoke(terrain, origin, column);
  }

  @Test
  void sculkPlanScalesAcrossBandsAndSequencesCommittedFeatures() throws Exception {
    for (int x = -16; x <= 16; x++)
      for (int z = -16; z <= 16; z++)
        origin.getWorld().getBlockAt(x, 63, z).setType(Material.STONE);
    var small = Terrain.sculkPlan(origin, 5, 42);
    var large = Terrain.sculkPlan(origin, 16, 42);
    assertEquals(large, Terrain.sculkPlan(origin, 16, 42));
    assertTrue(large.size() > small.size());
    assertTrue(large.stream().anyMatch(p -> p.distanceSquared(origin) > 12 * 12));
    for (int i = 0; i < large.size(); i++) {
      assertTrue(Terrain.inside(large.get(i).getBlockX(), large.get(i).getBlockZ(), 16, 42));
      for (int j = i + 1; j < large.size(); j++)
        assertNotEquals(
            Terrain.columnKey(
                Math.floorDiv(large.get(i).getBlockX(), 4),
                Math.floorDiv(large.get(i).getBlockZ(), 4)),
            Terrain.columnKey(
                Math.floorDiv(large.get(j).getBlockX(), 4),
                Math.floorDiv(large.get(j).getBlockZ(), 4)));
    }
    origin.getBlock().setType(Material.STONE);
    var calls = new AtomicInteger();
    when(bridge.feature(anyString(), any(), anyDouble(), anyLong()))
        .thenAnswer(
            invocation -> {
              if (calls.getAndIncrement() > 0)
                assertEquals(Material.SCULK, origin.getBlock().getType());
              return Map.of(origin, Material.SCULK.createBlockData());
            });
    terrain.sculk(origin, 16, 1);
    drain();
    assertTrue(calls.get() > 5);
  }

  @Test
  void sculkPlanSkipsUnloadedChunksAndCommitsPreserveConcurrentChanges() throws Exception {
    origin.getWorld().unloadChunk(0, 0);
    int loaded = origin.getWorld().getLoadedChunks().length;
    assertTrue(
        Terrain.sculkPlan(origin, 16, 42).stream()
            .noneMatch(p -> p.getBlockX() >> 4 == 0 && p.getBlockZ() >> 4 == 0));
    assertEquals(loaded, origin.getWorld().getLoadedChunks().length);
    origin.getWorld().loadChunk(0, 0);
    origin.getBlock().setType(Material.STONE);
    var staged = new AtomicInteger();
    when(bridge.feature(anyString(), any(), anyDouble(), anyLong()))
        .thenAnswer(
            invocation -> {
              staged.incrementAndGet();
              return Map.of(origin, Material.SCULK.createBlockData());
            });
    terrain.sculk(origin, 1, 1);
    while (staged.get() == 0) step();
    origin.getBlock().setType(Material.DIAMOND_BLOCK);
    drain();
    assertEquals(Material.DIAMOND_BLOCK, origin.getBlock().getType());
  }

  @Test
  void biomeExtendsThirtyTwoBlocksBothWaysAndClipsToWorldLimits() throws Exception {
    World world = origin.getWorld();
    origin.clone().add(0, -1, 0).getBlock().setType(Material.DIRT);
    columnTask("convertGardenColumn", origin);
    // MockBukkit stores individual coordinates; native checks verify quart-cell coverage.
    for (int y = 31; y <= 95; y += 4) assertEquals(Biome.PALE_GARDEN, world.getBiome(0, y, 0));
    assertNotEquals(Biome.PALE_GARDEN, world.getBiome(0, 27, 0));
    assertNotEquals(Biome.PALE_GARDEN, world.getBiome(0, 99, 0));
    for (int groundY : new int[] {world.getMinHeight() + 1, world.getMaxHeight() - 1}) {
      boolean bottom = groundY == world.getMinHeight() + 1;
      Location column = new Location(world, bottom ? 1 : 2, groundY + 1, 0);
      column.clone().add(0, -1, 0).getBlock().setType(Material.DIRT);
      assertDoesNotThrow(() -> columnTask("convertGardenColumn", column));
      int edge = bottom ? world.getMinHeight() : groundY;
      assertEquals(Biome.PALE_GARDEN, world.getBiome(column.getBlockX(), edge, 0));
    }
  }

  @Test
  void flowersAreSparseSeededUniqueAndIndependentOfTreeDensity() {
    for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) origin.getWorld().loadChunk(x, z);
    long attempts = 0, columns = 0;
    for (int seed = 0; seed < 16; seed++) {
      var plan = Terrain.gardenPlan(origin, 48, seed, 16);
      var flowers = plan.stream().flatMap(b -> b.flowers().stream()).toList();
      assertEquals(flowers.size(), new HashSet<>(flowers).size());
      assertEquals(
          flowers,
          Terrain.gardenPlan(origin, 48, seed, 0).stream()
              .flatMap(b -> b.flowers().stream())
              .toList());
      assertEquals(
          flowers,
          Terrain.gardenPlan(origin, 48, seed, 16).stream()
              .flatMap(b -> b.flowers().stream())
              .toList());
      for (var band : plan) assertTrue(band.columns().containsAll(band.flowers()));
      attempts += flowers.size();
      columns += plan.stream().mapToInt(b -> b.columns().size()).sum();
    }
    assertEquals(columns / 64.0, attempts, columns / 64.0 * .15);
  }

  @ParameterizedTest
  @CsvSource({
    "0,CLOSED_EYEBLOSSOM",
    "12999,CLOSED_EYEBLOSSOM",
    "13000,OPEN_EYEBLOSSOM",
    "22999,OPEN_EYEBLOSSOM",
    "23000,CLOSED_EYEBLOSSOM"
  })
  void flowersUseDayAndNightVariantsAndReplaceOnlyAllowedPlants(long time, Material flower)
      throws Exception {
    origin.getWorld().setTime(time);
    for (Material replace :
        List.of(Material.AIR, Material.SHORT_GRASS, Material.PALE_MOSS_CARPET)) {
      origin.clone().add(0, -1, 0).getBlock().setType(Material.PALE_MOSS_BLOCK);
      origin.getBlock().setType(replace);
      columnTask("plantEyeblossom", origin);
      assertEquals(flower, origin.getBlock().getType());
    }
  }

  @ParameterizedTest
  @EnumSource(
      value = Material.class,
      names = {"WATER", "LAVA", "GLASS", "CHEST", "DANDELION", "FERN", "TALL_GRASS", "OAK_LOG"})
  void flowersPreserveOccupiedLocations(Material occupied) throws Exception {
    origin.clone().add(0, -1, 0).getBlock().setType(Material.DIRT);
    origin.getBlock().setType(occupied);
    columnTask("plantEyeblossom", origin);
    assertEquals(occupied, origin.getBlock().getType());
  }

  @Test
  void flowersRequireValidSupportHonorProtectionAndSkipUnloadedChunks() throws Exception {
    origin.clone().add(0, -1, 0).getBlock().setType(Material.STONE);
    columnTask("plantEyeblossom", origin);
    assertEquals(Material.AIR, origin.getBlock().getType());
    origin.clone().add(0, -1, 0).getBlock().setType(Material.DIRT);
    fixture
        .plugin
        .getServer()
        .getPluginManager()
        .registerEvents(
            new Listener() {
              @EventHandler
              public void protect(BlockSpreadEvent event) {
                event.setCancelled(true);
              }
            },
            fixture.plugin);
    columnTask("plantEyeblossom", origin);
    assertEquals(Material.AIR, origin.getBlock().getType());
    origin.getWorld().unloadChunk(0, 0);
    columnTask("plantEyeblossom", origin);
    assertFalse(origin.getWorld().isChunkLoaded(0, 0));
  }

  @Test
  void flowersCommitAfterTreesBeforeNextBand() throws Exception {
    long seed = 42;
    var bands = Terrain.gardenPlan(origin, 16, seed, 16);
    var expected = new HashSet<Location>();
    for (var band : bands) {
      for (Location column : band.columns())
        column.clone().add(0, -1, 0).getBlock().setType(Material.DIRT);
      expected.addAll(band.flowers());
    }
    assertFalse(expected.isEmpty());
    when(bridge.feature(anyString(), any(), anyDouble(), anyLong()))
        .thenAnswer(
            invocation -> {
              Location patch = invocation.getArgument(1);
              int band = (int) Math.hypot(patch.getBlockX(), patch.getBlockZ()) / 4;
              for (Location flower : expected) {
                int flowerBand = (int) Math.hypot(flower.getBlockX(), flower.getBlockZ()) / 4;
                if (flowerBand < band)
                  assertEquals(Material.CLOSED_EYEBLOSSOM, flower.getBlock().getType());
                else assertEquals(Material.AIR, flower.getBlock().getType());
              }
              return Map.of();
            });
    var queue =
        Terrain.class.getDeclaredMethod(
            "queueGardenBand", Location.class, int.class, long.class, List.class, int.class);
    queue.setAccessible(true);
    queue.invoke(terrain, origin, 16, seed, bands, 0);
    drain();
    for (Location flower : expected)
      assertEquals(Material.CLOSED_EYEBLOSSOM, flower.getBlock().getType());
  }

  @Test
  void planSpreadsOutwardWithSeededScatteredPositionsAndAreaScaledDensity() {
    for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) origin.getWorld().loadChunk(x, z);
    var plan = Terrain.gardenPlan(origin, 48, 42, 16);
    assertEquals(plan, Terrain.gardenPlan(origin, 48, 42, 16));
    int area = plan.stream().mapToInt(b -> b.columns().size()).sum();
    var trees = plan.stream().flatMap(b -> b.trees().stream()).toList();
    assertEquals(Math.round(area / 16.0), trees.size());
    assertEquals(trees.size(), new HashSet<>(trees).size());
    assertTrue(trees.stream().anyMatch(p -> p.getBlockX() % 16 != 0 && p.getBlockZ() % 16 != 0));
    assertTrue(trees.stream().anyMatch(p -> p.distanceSquared(origin) > 32 * 32));
    assertNotEquals(
        trees,
        Terrain.gardenPlan(origin, 48, 43, 16).stream().flatMap(b -> b.trees().stream()).toList());
    for (int i = 0; i < plan.size(); i++) {
      final int band = i;
      assertTrue(
          plan.get(i).columns().stream().allMatch(p -> (int) (p.distance(origin) / 4) == band));
    }
    var columns = plan.get(4).columns();
    var sorted =
        columns.stream()
            .sorted(
                Comparator.comparingInt(Location::getBlockX).thenComparingInt(Location::getBlockZ))
            .toList();
    assertNotEquals(sorted, columns);
    assertEquals(
        Math.round(area / 8.0),
        Terrain.gardenPlan(origin, 48, 42, 32).stream().mapToInt(b -> b.trees().size()).sum());
    assertTrue(Terrain.gardenPlan(origin, 48, 42, 0).stream().allMatch(b -> b.trees().isEmpty()));
    assertTrue(
        plan.stream()
            .flatMap(b -> b.moss().stream())
            .anyMatch(p -> p.getBlockX() % 8 != 0 && p.getBlockZ() % 8 != 0));
  }

  @Test
  void planCountsOnlyLoadedColumnsAndDoesNotLoadChunks() {
    origin.getWorld().unloadChunk(0, 0);
    int chunks = origin.getWorld().getLoadedChunks().length;
    var plan = Terrain.gardenPlan(origin, 32, 42, 16);
    assertTrue(
        plan.stream()
            .flatMap(b -> b.columns().stream())
            .noneMatch(p -> p.getBlockX() >> 4 == 0 && p.getBlockZ() >> 4 == 0));
    int area = plan.stream().mapToInt(b -> b.columns().size()).sum();
    assertEquals(Math.round(area / 16.0), plan.stream().mapToInt(b -> b.trees().size()).sum());
    assertEquals(chunks, origin.getWorld().getLoadedChunks().length);
  }

  @Test
  void zeroDensityKeepsNativeMossAndBiomeConversion() throws Exception {
    var spec =
        fixture.plugin.settings.specs(MythicType.DIAL).stream()
            .filter(s -> s.key().equals("tree-density"))
            .findFirst()
            .orElseThrow();
    fixture.plugin.settings.set(MythicType.DIAL, spec, 0);
    origin.clone().add(0, -1, 0).getBlock().setType(Material.STONE);
    terrain.garden(origin, 12);
    drain();
    verify(bridge, atLeastOnce())
        .feature(eq("minecraft:pale_moss_patch"), any(), anyDouble(), anyLong());
    verify(bridge, never())
        .feature(eq("minecraft:pale_garden_vegetation"), any(), anyDouble(), anyLong());
    assertEquals(
        org.bukkit.block.Biome.PALE_GARDEN, origin.clone().add(0, -1, 0).getBlock().getBiome());
  }

  @Test
  void eachFeatureCommitsBeforeTheNextAndBandsNeverRegress() throws Exception {
    var calls = new AtomicInteger();
    var lastBand = new AtomicInteger(-1);
    when(bridge.feature(anyString(), any(), anyDouble(), anyLong()))
        .thenAnswer(
            invocation -> {
              if (calls.getAndIncrement() > 0)
                assertEquals(Material.PALE_OAK_LOG, origin.getBlock().getType());
              Location patch = invocation.getArgument(1);
              int band = (int) (Math.hypot(patch.getBlockX(), patch.getBlockZ()) / 4);
              assertTrue(band >= lastBand.getAndSet(band));
              return Map.of(origin, Material.PALE_OAK_LOG.createBlockData());
            });
    terrain.garden(origin, 24);
    drain();
    assertTrue(calls.get() > 20);
  }

  @Test
  void hangingMossCannotReplaceExistingOrEarlierFeatureLogs() throws Exception {
    origin.getBlock().setType(Material.OAK_LOG);
    when(bridge.feature(anyString(), any(), anyDouble(), anyLong()))
        .thenReturn(Map.of(origin, Material.PALE_HANGING_MOSS.createBlockData()));
    terrain.garden(origin, 12);
    drain();
    assertTrue(Tag.LOGS.isTagged(origin.getBlock().getType()));
  }

  @Test
  void stagedWritesDoNotReplaceConcurrentChanges() throws Exception {
    var ground = origin.clone().add(0, -1, 0).getBlock();
    ground.setType(Material.STONE);
    var staged = new AtomicInteger();
    when(bridge.feature(anyString(), any(), anyDouble(), anyLong()))
        .thenAnswer(
            invocation -> {
              staged.incrementAndGet();
              return Map.of(ground.getLocation(), Material.PALE_MOSS_BLOCK.createBlockData());
            });
    terrain.garden(origin, 1);
    while (staged.get() == 0) step();
    ground.setType(Material.DIAMOND_BLOCK);
    drain();
    assertEquals(Material.DIAMOND_BLOCK, ground.getType());
  }

  @Test
  void chunksUnloadedAfterStagingAreNotLoadedByCommits() throws Exception {
    var ground = origin.clone().add(0, -1, 0).getBlock();
    ground.setType(Material.STONE);
    var staged = new AtomicInteger();
    when(bridge.feature(anyString(), any(), anyDouble(), anyLong()))
        .thenAnswer(
            invocation -> {
              staged.incrementAndGet();
              return Map.of(ground.getLocation(), Material.PALE_MOSS_BLOCK.createBlockData());
            });
    terrain.garden(origin, 1);
    while (staged.get() == 0) step();
    origin.getWorld().unloadChunk(0, 0);
    drain();
    assertFalse(origin.getWorld().isChunkLoaded(0, 0));
    assertEquals(Material.STONE, ground.getType());
  }

  @Test
  void completeTreesAreRejectedAtTheBoundary() throws Exception {
    when(bridge.feature(eq("minecraft:pale_garden_vegetation"), any(), anyDouble(), anyLong()))
        .thenReturn(
            Map.of(
                origin,
                Material.PALE_OAK_LOG.createBlockData(),
                origin.clone().add(30, 6, 0),
                Material.PALE_OAK_LEAVES.createBlockData()));
    terrain.garden(origin, 12);
    drain();
    assertEquals(Material.AIR, origin.getBlock().getType());
  }

  @Test
  void recoloringRetainsLogAxisAndLeafProperties() throws Exception {
    origin.clone().add(0, -1, 0).getBlock().setType(Material.STONE);
    var log = (Orientable) Material.OAK_LOG.createBlockData();
    log.setAxis(Axis.X);
    origin.getBlock().setBlockData(log);
    var leaves = (Leaves) Material.OAK_LEAVES.createBlockData();
    leaves.setDistance(3);
    leaves.setPersistent(true);
    leaves.setWaterlogged(true);
    origin.clone().add(0, 1, 0).getBlock().setBlockData(leaves);
    terrain.garden(origin, 1);
    drain();
    assertEquals(Material.PALE_OAK_LOG, origin.getBlock().getType());
    assertEquals(Axis.X, ((Orientable) origin.getBlock().getBlockData()).getAxis());
    var result = (Leaves) origin.clone().add(0, 1, 0).getBlock().getBlockData();
    assertEquals(3, result.getDistance());
    assertTrue(result.isPersistent());
    assertTrue(result.isWaterlogged());
  }

  @Test
  void protectionCancellationAndPurgeRemainEffective() throws Exception {
    origin.clone().add(0, -1, 0).getBlock().setType(Material.STONE);
    fixture
        .plugin
        .getServer()
        .getPluginManager()
        .registerEvents(
            new Listener() {
              @EventHandler
              public void protect(BlockSpreadEvent event) {
                event.setCancelled(true);
              }
            },
            fixture.plugin);
    when(bridge.feature(anyString(), any(), anyDouble(), anyLong()))
        .thenReturn(Map.of(origin, Material.PALE_OAK_LOG.createBlockData()));
    terrain.garden(origin, 12);
    drain();
    assertEquals(Material.AIR, origin.getBlock().getType());
    terrain.garden(origin, 48);
    step();
    terrain.purge(MythicType.DIAL);
    assertTrue(jobs().isEmpty());
  }
}
