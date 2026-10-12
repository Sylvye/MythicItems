package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.google.common.base.Function;
import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.entity.EntityDamageEvent.DamageModifier;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

class AbilityBalanceTest {
  GameplayTest f;
  MythicItemsPlugin p;

  @BeforeEach
  void setup() {
    f = new GameplayTest();
    f.setup();
    p = f.plugin;
    f.player.teleport(new Location(f.player.getWorld(), 0, 64, 0));
  }

  @AfterEach
  void cleanup() {
    f.cleanup();
  }

  @ParameterizedTest
  @CsvSource({"0,10,1", "5,10,.625", "10,10,.25", "10.01,10,0", "0,0,1", "1,0,0"})
  void distanceFalloff(double distance, double radius, double expected) {
    assertEquals(expected, Abilities.damageFalloff(distance, radius), 1e-9);
  }

  @ParameterizedTest
  @CsvSource({
    "0,0,1",
    "5,0,.625",
    "0,16,.625",
    "0,32,.25",
    "0,-4,.625",
    "0,-8,.25",
    "10,32,.0625",
    "10,-8,.0625",
    "0,33,0"
  })
  void judgmentFalloff(double horizontal, double height, double expected) {
    var center = f.player.getLocation();
    assertEquals(
        expected,
        p.angels.judgmentFalloff(center.clone().add(horizontal, height, 0), center, 10),
        1e-9);
  }

  @Test
  void judgmentZeroDepthRetainsGroundDamageAndExcludesBelow() {
    set(MythicType.SERAPH, "sword-height-below", 0);
    var center = f.player.getLocation();
    assertEquals(1, p.angels.judgmentFalloff(center, center, 10));
    assertEquals(0, p.angels.judgmentFalloff(center.clone().add(0, -.1, 0), center, 10));
  }

  @ParameterizedTest
  @CsvSource({
    "SCULK,false,minecraft:block.sculk_sensor.clicking",
    "TOTEM,false,minecraft:entity.evoker.prepare_attack",
    "DIAL,true,minecraft:block.beacon.power_select",
    "BLAZING,false,minecraft:entity.wither.ambient",
    "BLAZING,true,minecraft:entity.zombie.ambient",
    "SERAPH,false,minecraft:item.firecharge.use",
    "SERAPH,true,minecraft:block.beacon.power_select",
    "REND,false,minecraft:block.amethyst_block.chime",
    "GUARDIAN,false,minecraft:block.beacon.activate"
  })
  void chargeStopsObserversAndResumesPromptly(MythicType type, boolean summoning, String sound)
      throws Exception {
    f.player.getWorld().setTime(14000);
    var helper = new ActiveRevisionTest();
    helper.fixture = f;
    helper.plugin = p;
    var listener = spy(new PlayerMock(f.server, "ChargeObserver"));
    f.server.addPlayer(listener);
    listener.teleport(f.player.getLocation().add(2, 0, 0));
    Object charge = helper.begin(type, summoning);
    helper.field(charge, "work", 10d);
    helper.invoke("chargeFeedback", charge, true);
    assertEquals(1, sounds(listener, sound));
    var suspend = Abilities.class.getDeclaredMethod("suspend", Player.class);
    suspend.setAccessible(true);
    suspend.invoke(p.abilities, f.player);
    verify(listener).stopSound(sound, SoundCategory.MASTER);
    assertTrue(((Map<?, ?>) helper.field(charge, "soundListeners")).isEmpty());
    helper.use();
    assertEquals(
        (long) helper.field(p.abilities, "tick") - 20, helper.field(charge, "lastChargeSound"));
    helper.invoke("chargeFeedback", charge, true);
    if (type != MythicType.GUARDIAN) assertEquals(2, sounds(listener, sound));
    var cancel = Abilities.class.getDeclaredMethod("cancelCharge", Player.class);
    cancel.setAccessible(true);
    cancel.invoke(p.abilities, f.player);
    if (type != MythicType.GUARDIAN)
      verify(listener, times(2)).stopSound(sound, SoundCategory.MASTER);
  }

  @ParameterizedTest
  @EnumSource(
      value = MythicType.class,
      names = {"BLAZING", "WITHERED", "SERAPH", "NEPHILIM"})
  void revivalNeutralizesHealthWithoutChangingEquipmentDamage(MythicType type) {
    var heart = f.grant(type);
    p.protection.bind(f.player, heart);
    var modifiers = new EnumMap<DamageModifier, Double>(DamageModifier.class);
    var functions =
        new EnumMap<DamageModifier, Function<? super Double, Double>>(DamageModifier.class);
    modifiers.put(DamageModifier.BASE, 100d);
    modifiers.put(DamageModifier.ARMOR, -20d);
    modifiers.put(DamageModifier.RESISTANCE, -10d);
    modifiers.put(DamageModifier.MAGIC, -5d);
    modifiers.put(DamageModifier.ABSORPTION, -8d);
    for (var key : modifiers.keySet()) functions.put(key, ignored -> 0d);
    var event =
        new EntityDamageEvent(f.player, EntityDamageEvent.DamageCause.CUSTOM, modifiers, functions);
    f.server.getPluginManager().callEvent(event);
    assertFalse(event.isCancelled());
    assertEquals(0, event.getFinalDamage());
    assertEquals(100, event.getDamage());
    assertEquals(-20, event.getDamage(DamageModifier.ARMOR));
    assertEquals(-10, event.getDamage(DamageModifier.RESISTANCE));
    assertEquals(0, event.getDamage(DamageModifier.ABSORPTION));
    assertTrue(p.combat.accepted(event));
    double health = f.player.getHealth(), absorption = f.player.getAbsorptionAmount();
    double deficit = heart.healthDeficit;
    int charges = heart.charges;
    f.server.getPluginManager().callEvent(event);
    assertEquals(health, f.player.getHealth());
    assertEquals(absorption, f.player.getAbsorptionAmount());
    assertEquals(deficit, heart.healthDeficit);
    assertEquals(charges, heart.charges);
    event.setCancelled(true);
    assertFalse(p.combat.accepted(event));
  }

  @Test
  void skullTwinkleRequiresSuccessfulMarkedChargedExplosion() {
    f.plugin.protection.bind(f.player, f.grant(MythicType.BLAZING));
    var skull = f.player.getWorld().spawn(f.player.getLocation(), WitherSkull.class);
    skull.setShooter(f.player);
    var marker = new NamespacedKey("mythicitems", "skull");
    var block = f.player.getLocation().getBlock();
    for (int mode = 0; mode < 5; mode++) {
      skull.setCharged(mode != 1);
      if (mode > 0)
        skull.getPersistentDataContainer().set(marker, PersistentDataType.STRING, "owner");
      set(MythicType.BLAZING, "terrain", mode == 4 ? 1 : 0);
      var event =
          new EntityExplodeEvent(
              skull,
              skull.getLocation(),
              new ArrayList<>(List.of(block)),
              0,
              ExplosionResult.DESTROY);
      event.setCancelled(mode == 2);
      long before = sounds(f.player, "minecraft:entity.firework_rocket.twinkle");
      f.server.getPluginManager().callEvent(event);
      assertEquals(
          mode >= 3 ? 1 : 0, sounds(f.player, "minecraft:entity.firework_rocket.twinkle") - before);
      if (mode == 3) assertTrue(event.blockList().isEmpty());
      if (mode == 4) assertFalse(event.blockList().isEmpty());
    }
  }

  @Test
  void dialConeSelectsSmallestAngleThenDistanceAndChecksWalls() throws Exception {
    var world = spy((WorldMock) f.player.getWorld());
    var owner = spy(f.player);
    doReturn(world).when(owner).getWorld();
    doReturn(new Location(world, 0, f.player.getEyeLocation().getY(), 0))
        .when(owner)
        .getEyeLocation();
    doReturn(null)
        .when(world)
        .rayTrace(
            any(Location.class),
            any(org.bukkit.util.Vector.class),
            anyDouble(),
            any(FluidCollisionMode.class),
            anyBoolean(),
            anyDouble(),
            any());
    doReturn(null)
        .when(world)
        .rayTraceBlocks(
            any(Location.class),
            any(org.bukkit.util.Vector.class),
            anyDouble(),
            any(FluidCollisionMode.class),
            anyBoolean());
    var near = f.server.addPlayer();
    var far = f.server.addPlayer();
    var outside = f.server.addPlayer();
    doReturn(List.of(f.player, near, far, outside)).when(world).getPlayers();
    // Align body centers with the owner's eye; yaw zero looks along positive Z.
    double y = owner.getEyeLocation().getY() - near.getHeight() / 2;
    near.teleport(new Location(f.player.getWorld(), .3, y, 5));
    far.teleport(new Location(f.player.getWorld(), .6, y, 20));
    outside.teleport(new Location(f.player.getWorld(), 3, y, 20));
    assertSame(far, look(owner));
    far.teleport(new Location(f.player.getWorld(), 1.4, y, 20));
    assertSame(near, look(owner));
    // Identical angular offsets: choose the nearer target.
    far.teleport(new Location(f.player.getWorld(), 0, y, 20));
    near.teleport(new Location(f.player.getWorld(), 0, y, 5));
    assertSame(near, look(owner));
    doReturn(new org.bukkit.util.RayTraceResult(owner.getEyeLocation().toVector()))
        .when(world)
        .rayTraceBlocks(
            any(Location.class),
            any(org.bukkit.util.Vector.class),
            anyDouble(),
            any(FluidCollisionMode.class),
            anyBoolean());
    assertNull(look(owner));
    doReturn(null)
        .when(world)
        .rayTraceBlocks(
            any(Location.class),
            any(org.bukkit.util.Vector.class),
            anyDouble(),
            any(FluidCollisionMode.class),
            anyBoolean());
    set(MythicType.DIAL, "aim-angle", 0);
    assertNull(look(owner));
    doReturn(new org.bukkit.util.RayTraceResult(outside.getLocation().toVector(), outside))
        .when(world)
        .rayTrace(
            any(Location.class),
            any(org.bukkit.util.Vector.class),
            anyDouble(),
            any(FluidCollisionMode.class),
            anyBoolean(),
            anyDouble(),
            any());
    assertSame(outside, look(owner));
  }

  Object look(Player owner) throws Exception {
    var method =
        Abilities.class.getDeclaredMethod("look", Player.class, double.class, boolean.class);
    method.setAccessible(true);
    return method.invoke(p.abilities, owner, 24d, false);
  }

  @ParameterizedTest
  @CsvSource({"5,5,true", "20,5,true", "5,8,false", "20,8,false", "26,1,false"})
  void dialAngularToleranceGrowsWithDistance(double distance, double angle, boolean expected)
      throws Exception {
    var world = spy((WorldMock) f.player.getWorld());
    var owner = spy(f.player);
    doReturn(world).when(owner).getWorld();
    doReturn(new Location(world, 0, f.player.getEyeLocation().getY(), 0))
        .when(owner)
        .getEyeLocation();
    doReturn(null)
        .when(world)
        .rayTrace(
            any(Location.class),
            any(org.bukkit.util.Vector.class),
            anyDouble(),
            any(FluidCollisionMode.class),
            anyBoolean(),
            anyDouble(),
            any());
    doReturn(null)
        .when(world)
        .rayTraceBlocks(
            any(Location.class),
            any(org.bukkit.util.Vector.class),
            anyDouble(),
            any(FluidCollisionMode.class),
            anyBoolean());
    var target = f.server.addPlayer();
    doReturn(List.of(f.player, target)).when(world).getPlayers();
    target.teleport(
        new Location(
            f.player.getWorld(),
            distance * Math.tan(Math.toRadians(angle)),
            owner.getEyeLocation().getY() - target.getHeight() / 2,
            distance));
    assertEquals(expected, look(owner) == target);
    target.setGameMode(GameMode.SPECTATOR);
    assertNull(look(owner));
  }

  void set(MythicType type, String key, double value) {
    p.settings.set(
        type,
        p.settings.specs(type).stream().filter(s -> s.key().equals(key)).findFirst().orElseThrow(),
        value);
  }

  long sounds(Player player, String sound) {
    return ((org.mockbukkit.mockbukkit.entity.PlayerMock) player)
        .getHeardSounds().stream().filter(s -> s.getSound().equals(sound)).count();
  }
}
