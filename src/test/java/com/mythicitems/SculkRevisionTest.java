package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.*;
import org.bukkit.*;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.MultipleFacing;
import org.bukkit.entity.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.junit.jupiter.api.*;
import org.mockbukkit.mockbukkit.world.WorldMock;

class SculkRevisionTest {
  GameplayTest fixture;
  MythicItemsPlugin plugin;
  WorldMock world;
  Location origin;

  @BeforeEach
  void setup() {
    fixture = new GameplayTest();
    fixture.setup();
    plugin = fixture.plugin;
    // Fixed selection/falloff fixtures are independent of the configurable default balance.
    for (var spec : plugin.settings.specs(MythicType.SCULK)) {
      if (spec.key().equals("charge")) plugin.settings.set(MythicType.SCULK, spec, 5);
      if (spec.key().equals("radius-max")) plugin.settings.set(MythicType.SCULK, spec, 16);
    }
    world = (WorldMock) fixture.player.getWorld();
    fixture.player.teleport(new Location(world, 0, 64, 0));
    origin = fixture.player.getLocation();
    for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) world.loadChunk(x, z);
    world.clearSpawnedParticles();
  }

  @AfterEach
  void cleanup() {
    fixture.cleanup();
  }

  @Test
  void chargeSoulParticlesStaySparseAndInsideItsRadius() {
    plugin.abilities.sculkParticles.charge(origin, 7);
    var particles = world.getSpawnedParticles();
    assertEquals(48, particles.size());
    assertEquals(
        24,
        particles.stream()
            .filter(
                p ->
                    Math.abs(new Location(world, p.x(), p.y(), p.z()).distanceSquared(origin) - 49)
                        < .000001)
            .count());
    for (var particle : particles) {
      assertEquals(Particle.SCULK_SOUL, particle.particle());
      assertEquals(1, particle.count());
      assertTrue(
          new Location(world, particle.x(), particle.y(), particle.z()).distanceSquared(origin)
              <= 49.000001);
      assertEquals(0, particle.offsetX());
      assertEquals(0, particle.offsetY());
      assertEquals(0, particle.offsetZ());
    }
  }

  @Test
  void sonicWaveExpandsToTheRadiusAndStops() {
    plugin.abilities.sculkParticles.explosion(origin, 12);
    assertEquals(Particle.SONIC_BOOM, world.getSpawnedParticles().getFirst().particle());
    world.clearSpawnedParticles();
    for (int step = 1; step <= 8; step++) {
      plugin.abilities.sculkParticles.tick();
      assertEquals(16, world.getSpawnedParticles().size());
      for (var particle : world.getSpawnedParticles()) {
        assertEquals(Particle.SONIC_BOOM, particle.particle());
        assertEquals(
            12 * step / 8.0,
            new Location(world, particle.x(), particle.y(), particle.z()).distance(origin),
            .000001);
      }
      world.clearSpawnedParticles();
    }
    plugin.abilities.sculkParticles.tick();
    assertTrue(world.getSpawnedParticles().isEmpty());
  }

  @Test
  void explosionAddsDenseSculkPopsWithinTheRadius() {
    plugin.abilities.sculkParticles.explosion(origin, 9);
    var pops =
        world.getSpawnedParticles().stream()
            .filter(p -> p.particle() == Particle.SCULK_CHARGE_POP)
            .toList();
    assertEquals(240, pops.size());
    for (var pop : pops)
      assertTrue(
          new Location(world, pop.x(), pop.y(), pop.z()).distanceSquared(origin) <= 81.000001);
    world.clearSpawnedParticles();
    var spec =
        plugin.settings.specs(MythicType.SCULK).stream()
            .filter(s -> s.key().equals("blast-pops"))
            .findFirst()
            .orElseThrow();
    plugin.settings.set(MythicType.SCULK, spec, 0);
    plugin.abilities.sculkParticles.explosion(origin, 9);
    assertTrue(
        world.getSpawnedParticles().stream()
            .noneMatch(p -> p.particle() == Particle.SCULK_CHARGE_POP));
  }

  private Object charge(StateStore.Artifact artifact, double work) throws Exception {
    plugin.abilities.use(
        new PlayerInteractEvent(
            fixture.player,
            Action.RIGHT_CLICK_AIR,
            fixture.player.getInventory().getItemInMainHand(),
            null,
            BlockFace.SELF,
            EquipmentSlot.HAND));
    var field = Abilities.class.getDeclaredField("charges");
    field.setAccessible(true);
    Object charge = ((Map<?, ?>) field.get(plugin.abilities)).get(fixture.player.getUniqueId());
    var progress = charge.getClass().getDeclaredField("work");
    progress.setAccessible(true);
    progress.setDouble(charge, work);
    return charge;
  }

  @Test
  void radiusPreviewUsesTheOriginalBankAndClampsToRemainingXp() throws Exception {
    var artifact = fixture.grant(MythicType.SCULK);
    artifact.xp = StateStore.xpAtLevel(100);
    Object charge = charge(artifact, 75);
    artifact.xp = 300;
    var radius =
        Abilities.class.getDeclaredMethod(
            "sculkRadius", charge.getClass(), StateStore.Artifact.class);
    radius.setAccessible(true);
    assertEquals(
        5 + 11 * StateStore.levelAtXp(300) / 100.0,
        (double) radius.invoke(plugin.abilities, charge, artifact),
        .000001);
    artifact.xp = StateStore.xpAtLevel(100);
    double current = (double) radius.invoke(plugin.abilities, charge, artifact);
    assertTrue(current > 5 && current < 16);
  }

  @Test
  void blastDamagesWildPassiveAndHostileMobsButSparesPetsOwnerAndTeammates() throws Exception {
    var artifact = fixture.grant(MythicType.SCULK);
    artifact.xp = StateStore.xpAtLevel(100);
    Object charge = charge(artifact, 100);
    var cow = world.spawn(origin.clone().add(2, 0, 0), Cow.class);
    var zombie = world.spawn(origin.clone().add(-2, 0, 0), Zombie.class);
    var wolf = world.spawn(origin.clone().add(0, 0, 2), Wolf.class);
    wolf.setOwner(fixture.player);
    var ally = world.spawn(origin.clone().add(0, 0, -2), Cow.class);
    var outside = world.spawn(origin.clone().add(17, 0, 17), Cow.class);
    double outsideHealth = outside.getHealth();
    double wolfHealth = wolf.getHealth(), allyHealth = ally.getHealth();
    fixture.player.getScoreboard().registerNewTeam("friend").addEntry(fixture.player.getName());
    fixture.player.getScoreboard().getTeam("friend").addEntry(ally.getUniqueId().toString());
    var player = spy(fixture.player);
    doReturn(true).when(player).hasLineOfSight(any(Entity.class));
    var blast = Abilities.class.getDeclaredMethod("blast", Player.class, charge.getClass());
    blast.setAccessible(true);
    blast.invoke(plugin.abilities, player, charge);
    assertTrue(cow.isDead() || cow.getHealth() < 10);
    assertTrue(zombie.isDead() || zombie.getHealth() < 20);
    assertEquals(20, fixture.player.getHealth());
    assertEquals(wolfHealth, wolf.getHealth());
    assertEquals(allyHealth, ally.getHealth());
    assertEquals(outsideHealth, outside.getHealth());
    assertEquals(0, artifact.xp);
  }

  @Test
  void blastScalesActualHitsByThreeDimensionalDistance() throws Exception {
    var artifact = fixture.grant(MythicType.SCULK);
    artifact.xp = StateStore.xpAtLevel(100);
    Object charge = charge(artifact, 100);
    var center = world.spawn(origin, Cow.class);
    var halfway = world.spawn(origin.clone().add(0, 8, 0), Cow.class);
    var edge = world.spawn(origin.clone().add(16, 0, 0), Cow.class);
    var outside = world.spawn(origin.clone().add(16.1, 0, 0), Cow.class);
    var hidden = world.spawn(origin.clone().add(2, 0, 0), Cow.class);
    var hits = new HashMap<LivingEntity, Double>();
    var bridge = mock(NativeBridge.class);
    doAnswer(
            i -> {
              hits.put(i.getArgument(1), i.getArgument(2));
              return null;
            })
        .when(bridge)
        .magicPulse(any(Player.class), any(LivingEntity.class), anyDouble());
    plugin.nativeBridge = bridge;
    var owner = spy(fixture.player);
    doReturn(true).when(owner).hasLineOfSight(any(Entity.class));
    doReturn(false).when(owner).hasLineOfSight(hidden);
    var queryWorld = spy(world);
    doReturn(List.of(center, halfway, edge, outside, hidden))
        .when(queryWorld)
        .getNearbyLivingEntities(any(Location.class), anyDouble());
    doReturn(queryWorld).when(owner).getWorld();
    var blast = Abilities.class.getDeclaredMethod("blast", Player.class, charge.getClass());
    blast.setAccessible(true);
    assertEquals(true, blast.invoke(plugin.abilities, owner, charge));
    assertEquals(200d, hits.get(center));
    assertEquals(125d, hits.get(halfway));
    assertEquals(50d, hits.get(edge));
    assertFalse(hits.containsKey(outside));
    assertFalse(hits.containsKey(hidden));
    assertEquals(0, artifact.xp);
  }

  private MultipleFacing vein(BlockFace... faces) {
    var data = new org.mockbukkit.mockbukkit.block.data.MultipleFacingDataMock(Material.SCULK_VEIN);
    for (var face : faces) data.setFace(face, true);
    return data;
  }

  private void feature(Map<Location, org.bukkit.block.data.BlockData> blocks) {
    var bridge = mock(NativeBridge.class, CALLS_REAL_METHODS);
    when(bridge.feature(eq("minecraft:sculk_patch_deep_dark"), any(), anyDouble(), anyLong()))
        .thenReturn(blocks);
    plugin.nativeBridge = bridge;
    for (int x = -5; x <= 5; x++)
      for (int z = -5; z <= 5; z++) world.getBlockAt(x, 63, z).setType(Material.STONE);
    plugin.abilities.terrain.sculk(origin, 5, 1);
    for (int i = 0; i < 100; i++) plugin.abilities.terrain.tick();
  }

  @Test
  void featureCannotPlaceFloatingVeinsOnImaginaryBoundarySupport() {
    var target = origin.clone().add(0, 4, 0);
    feature(Map.of(target, vein(BlockFace.UP, BlockFace.EAST)));
    assertEquals(Material.AIR, target.getBlock().getType());
  }

  @Test
  void veinFacesAreTrimmedAfterTheirRealSupportIsCommitted() {
    var target = origin.clone().add(1, 1, 0);
    var support = target.clone().add(0, -1, 0);
    var map = new LinkedHashMap<Location, org.bukkit.block.data.BlockData>();
    map.put(target, vein(BlockFace.DOWN, BlockFace.UP));
    map.put(support, Material.SCULK.createBlockData());
    feature(map);
    assertEquals(Material.SCULK, support.getBlock().getType());
    assertEquals(
        Set.of(BlockFace.DOWN), ((MultipleFacing) target.getBlock().getBlockData()).getFaces());
  }

  @Test
  void releaseRepairsOlderFloatingVeinsWithinTheAffectedArea() {
    var floating = origin.clone().add(1, 5, 1);
    floating.getBlock().setBlockData(vein(BlockFace.UP));
    var anchored = origin.clone().add(-1, 5, -1);
    anchored.clone().add(0, -1, 0).getBlock().setType(Material.STONE);
    anchored.getBlock().setBlockData(vein(BlockFace.DOWN, BlockFace.UP));
    feature(Map.of());
    assertEquals(Material.AIR, floating.getBlock().getType());
    assertEquals(
        Set.of(BlockFace.DOWN), ((MultipleFacing) anchored.getBlock().getBlockData()).getFaces());
  }

  @Test
  void gardenCommitsMossBeforeTreesAndPreservesSurface() {
    var moss = origin.clone().add(0, -1, 0);
    var tree = origin.clone().add(0, 0, 0);
    var untouched = origin.clone().add(2, -1, 0);
    var oldLog = origin.clone().add(2, 0, 0);
    moss.getBlock().setType(Material.DIRT);
    untouched.getBlock().setType(Material.GRASS_BLOCK);
    oldLog.getBlock().setType(Material.OAK_LOG);
    var keys = new ArrayList<String>();
    plugin.nativeBridge =
        new NativeBridge() {
          public Map<Location, org.bukkit.block.data.BlockData> feature(
              String key, Location point, double radius, long seed) {
            keys.add(key);
            if (key.equals("minecraft:pale_moss_patch"))
              return Map.of(moss, Material.PALE_MOSS_BLOCK.createBlockData());
            assertEquals(Material.PALE_MOSS_BLOCK, moss.getBlock().getType());
            assertEquals("minecraft:pale_garden_vegetation", key);
            return Map.of(tree, Material.PALE_OAK_LOG.createBlockData());
          }
        };
    plugin.abilities.terrain.garden(origin, 3);
    for (int i = 0; i < 100; i++) plugin.abilities.terrain.tick();
    assertTrue(keys.contains("minecraft:pale_moss_patch"));
    assertTrue(keys.contains("minecraft:pale_garden_vegetation"));
    assertEquals(Material.PALE_OAK_LOG, tree.getBlock().getType());
    assertEquals(Material.GRASS_BLOCK, untouched.getBlock().getType());
    assertEquals(Material.PALE_OAK_LOG, oldLog.getBlock().getType());
    assertEquals(org.bukkit.block.Biome.PALE_GARDEN, tree.getBlock().getBiome());
  }
}
