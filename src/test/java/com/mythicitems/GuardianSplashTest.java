package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.lang.reflect.Method;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.*;
import org.mockbukkit.mockbukkit.world.WorldMock;

class GuardianSplashTest {
  GameplayTest fixture;
  WorldMock world;
  Location eye, impact;

  @BeforeEach
  void setup() {
    fixture = new GameplayTest();
    fixture.setup();
    world = spy((WorldMock) fixture.player.getWorld());
    doReturn(null)
        .when(world)
        .rayTraceBlocks(
            any(Location.class),
            any(Vector.class),
            anyDouble(),
            any(FluidCollisionMode.class),
            anyBoolean());
    fixture.player.teleport(new Location(world, 0, 64, 0));
    eye = fixture.player.getEyeLocation();
    impact = new Location(world, 0, 64, 6);
    for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) world.loadChunk(x, z);
  }

  @AfterEach
  void cleanup() {
    fixture.cleanup();
  }

  void pulse(Location point) throws Exception {
    Method method =
        Abilities.class.getDeclaredMethod(
            "guardianPulse",
            Player.class,
            Location.class,
            Vector.class,
            double.class,
            Location.class);
    method.setAccessible(true);
    method.invoke(fixture.plugin.abilities, fixture.player, eye, new Vector(0, 0, 1), 6.0, point);
  }

  void setting(String key, double value) {
    var settings = fixture.plugin.settings;
    settings.set(
        MythicType.GUARDIAN,
        settings.specs(MythicType.GUARDIAN).stream()
            .filter(s -> s.key().equals(key))
            .findFirst()
            .orElseThrow(),
        value);
  }

  @Test
  void widerRayHitsAnOffCenterMobAndCanBeRebalanced() throws Exception {
    Cow target = world.spawn(new Location(world, .95, 64, 4), Cow.class);
    double before = target.getHealth();
    setting("hit-padding", .2);
    pulse(null);
    assertEquals(before, target.getHealth());
    setting("hit-padding", .6);
    pulse(null);
    assertEquals(
        before - fixture.plugin.settings.value(MythicType.GUARDIAN, "damage"), target.getHealth());
  }

  @Test
  void splashHitsNearbyBodiesButNotDiagonalOrOutsideTargetsAndDoesNotDoubleHit() throws Exception {
    var direct = world.spawn(new Location(world, 0, 64, 5.8), Cow.class);
    var splash = world.spawn(new Location(world, 1.7, 64, 6), Cow.class);
    var outside = world.spawn(new Location(world, 2.1, 64, 6), Cow.class);
    var diagonal = world.spawn(new Location(world, 1.8, 64, 7.8), Cow.class);
    // Paper's nearby query includes intersecting bodies; MockBukkit only checks their positions.
    doReturn(java.util.List.of(direct, splash, outside, diagonal))
        .when(world)
        .getNearbyLivingEntities(impact, 1.5);
    double directBefore = direct.getHealth(), splashBefore = splash.getHealth();
    double outsideBefore = outside.getHealth(), diagonalBefore = diagonal.getHealth();
    setting("impact-damage", 7);
    pulse(impact);
    assertEquals(
        directBefore - fixture.plugin.settings.value(MythicType.GUARDIAN, "damage"),
        direct.getHealth());
    assertEquals(splashBefore - 7, splash.getHealth());
    assertEquals(outsideBefore, outside.getHealth());
    assertEquals(diagonalBefore, diagonal.getHealth());
  }

  @Test
  void splashRespectsPetsTeammatesAndDisabledPvp() throws Exception {
    var pet = world.spawn(impact.clone().add(1, 0, 0), Wolf.class);
    pet.setOwner(fixture.player);
    var ally = world.spawn(impact.clone().add(-1, 0, 0), Cow.class);
    var team = fixture.player.getScoreboard().registerNewTeam("splash_allies");
    team.addEntry(fixture.player.getName());
    team.addEntry(ally.getUniqueId().toString());
    var player = fixture.server.addPlayer();
    player.teleport(impact);
    world.setPVP(false);
    double petBefore = pet.getHealth(), allyBefore = ally.getHealth();
    pulse(impact);
    assertEquals(petBefore, pet.getHealth());
    assertEquals(allyBefore, ally.getHealth());
    assertEquals(20, player.getHealth());
    assertEquals(20, fixture.player.getHealth());
  }

  @Test
  void wallsBlockSplashAndZeroRadiusDisablesIt() throws Exception {
    var target = world.spawn(impact.clone().add(1.8, 0, 0), Cow.class);
    doReturn(java.util.List.of(target)).when(world).getNearbyLivingEntities(impact, 1.5);
    double before = target.getHealth();
    var wall = world.getBlockAt(1, 64, 6);
    doReturn(
            new org.bukkit.util.RayTraceResult(
                impact.toVector(), wall, org.bukkit.block.BlockFace.WEST))
        .when(world)
        .rayTraceBlocks(
            any(Location.class),
            any(Vector.class),
            anyDouble(),
            any(FluidCollisionMode.class),
            anyBoolean());
    pulse(impact);
    assertEquals(before, target.getHealth());
    doReturn(null)
        .when(world)
        .rayTraceBlocks(
            any(Location.class),
            any(Vector.class),
            anyDouble(),
            any(FluidCollisionMode.class),
            anyBoolean());
    setting("impact-radius", 0);
    pulse(impact);
    assertEquals(before, target.getHealth());
  }

  @Test
  void impactTelegraphUsesWaterAndSteamWithinTheConfiguredRadius() throws Exception {
    world.clearSpawnedParticles();
    Method particles = Abilities.class.getDeclaredMethod("guardianImpactParticles", Location.class);
    particles.setAccessible(true);
    particles.invoke(fixture.plugin.abilities, impact);
    var emitted = world.getSpawnedParticles();
    assertEquals(48, emitted.size());
    assertTrue(emitted.stream().anyMatch(p -> p.particle() == Particle.SPLASH));
    assertTrue(emitted.stream().anyMatch(p -> p.particle() == Particle.WHITE_SMOKE));
    for (var particle : emitted)
      assertTrue(
          new Location(world, particle.x(), particle.y(), particle.z()).distanceSquared(impact)
              <= 2.250001);
    setting("impact-radius", 0);
    world.clearSpawnedParticles();
    particles.invoke(fixture.plugin.abilities, impact);
    assertTrue(world.getSpawnedParticles().isEmpty());
  }
}
