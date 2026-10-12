package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import io.papermc.paper.event.player.PlayerItemFrameChangeEvent;
import io.papermc.paper.event.player.PlayerStopUsingItemEvent;
import java.lang.reflect.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.*;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.mockbukkit.mockbukkit.world.WorldMock;

class AbilityFixTest {
  GameplayTest fixture;
  MythicItemsPlugin plugin;

  @BeforeEach
  void setup() {
    fixture = new GameplayTest();
    fixture.setup();
    plugin = fixture.plugin;
    fixture.player.teleport(new Location(fixture.player.getWorld(), 0, 64, 0));
  }

  @AfterEach
  void cleanup() {
    fixture.cleanup();
  }

  private PlayerInteractEvent use(EquipmentSlot hand, Action action, Material target) {
    var block = target == null ? null : fixture.player.getWorld().getBlockAt(0, 63, 0);
    if (block != null) block.setType(target);
    return new PlayerInteractEvent(
        fixture.player,
        action,
        fixture.player.getInventory().getItem(hand),
        block,
        BlockFace.UP,
        hand);
  }

  private Object field(Object object, String name) throws Exception {
    Field f = object.getClass().getDeclaredField(name);
    f.setAccessible(true);
    return f.get(object);
  }

  private void field(Object object, String name, Object value) throws Exception {
    Field f = object.getClass().getDeclaredField(name);
    f.setAccessible(true);
    f.set(object, value);
  }

  private Map<?, ?> charges() throws Exception {
    return (Map<?, ?>) field(plugin.abilities, "charges");
  }

  private Object charge() throws Exception {
    return charges().get(fixture.player.getUniqueId());
  }

  private void call(String method, Object c, StateStore.Artifact a) throws Exception {
    var m =
        Abilities.class.getDeclaredMethod(
            method, Player.class, c.getClass(), StateStore.Artifact.class);
    m.setAccessible(true);
    m.invoke(plugin.abilities, fixture.player, c, a);
  }

  @ParameterizedTest
  @EnumSource(
      value = MythicType.class,
      names = {"BLAZING", "WITHERED"})
  void boundHeartsDoNotInterceptMainHand(MythicType type) throws Exception {
    plugin.protection.bind(fixture.player, fixture.grant(type));
    for (Material item :
        List.of(
            Material.COOKED_BEEF, Material.SHIELD, Material.OAK_PLANKS, Material.DIAMOND_SWORD)) {
      fixture.player.getInventory().setItemInMainHand(new ItemStack(item));
      for (Material block :
          List.of(Material.CHEST, Material.OAK_DOOR, Material.OAK_SHELF, Material.STONE)) {
        var event = use(EquipmentSlot.HAND, Action.RIGHT_CLICK_BLOCK, block);
        fixture.server.getPluginManager().callEvent(event);
        assertNotEquals(
            Event.Result.DENY, event.useItemInHand(), type + " / " + item + " / " + block);
        assertNotEquals(Event.Result.DENY, event.useInteractedBlock());
        assertTrue(charges().isEmpty());
      }
      var air = use(EquipmentSlot.HAND, Action.RIGHT_CLICK_AIR, null);
      plugin.abilities.use(air);
      assertNotEquals(Event.Result.DENY, air.useItemInHand());
      assertTrue(charges().isEmpty());
      var entity =
          new PlayerInteractEntityEvent(fixture.player, mock(Villager.class), EquipmentSlot.HAND);
      fixture.server.getPluginManager().callEvent(entity);
      assertFalse(entity.isCancelled());
    }
  }

  @ParameterizedTest
  @EnumSource(
      value = MythicType.class,
      names = {"BLAZING", "WITHERED"})
  void itemLockRejectsHeartDepositsButAllowsMainHandTargets(MythicType type) {
    plugin.protection.bind(fixture.player, fixture.grant(type));
    ItemStack heart = fixture.player.getInventory().getItemInOffHand();
    for (ItemFrame frame : List.of(mock(ItemFrame.class), mock(GlowItemFrame.class))) {
      var event =
          new PlayerItemFrameChangeEvent(
              fixture.player, frame, heart, PlayerItemFrameChangeEvent.ItemFrameChangeAction.PLACE);
      fixture.server.getPluginManager().callEvent(event);
      assertTrue(event.isCancelled());
      var allowed =
          new PlayerItemFrameChangeEvent(
              fixture.player,
              frame,
              new ItemStack(Material.DIAMOND),
              PlayerItemFrameChangeEvent.ItemFrameChangeAction.PLACE);
      fixture.server.getPluginManager().callEvent(allowed);
      assertFalse(allowed.isCancelled());
    }
    var stand =
        new PlayerArmorStandManipulateEvent(
            fixture.player,
            mock(ArmorStand.class),
            heart,
            new ItemStack(Material.AIR),
            EquipmentSlot.HAND,
            EquipmentSlot.OFF_HAND);
    fixture.server.getPluginManager().callEvent(stand);
    assertTrue(stand.isCancelled());
    var allay =
        new PlayerInteractEntityEvent(fixture.player, mock(Allay.class), EquipmentSlot.OFF_HAND);
    fixture.server.getPluginManager().callEvent(allay);
    assertTrue(allay.isCancelled());
    var shelf = use(EquipmentSlot.OFF_HAND, Action.RIGHT_CLICK_BLOCK, Material.OAK_SHELF);
    fixture.server.getPluginManager().callEvent(shelf);
    assertTrue(shelf.isCancelled());
  }

  @Test
  void offhandStartsOnceAndNeverOverridesItemDenial() throws Exception {
    var a = fixture.grant(MythicType.BLAZING);
    plugin.protection.bind(fixture.player, a);
    var denied = use(EquipmentSlot.OFF_HAND, Action.RIGHT_CLICK_AIR, null);
    denied.setUseItemInHand(Event.Result.DENY);
    plugin.abilities.use(denied);
    assertTrue(charges().isEmpty());
    var event = use(EquipmentSlot.OFF_HAND, Action.RIGHT_CLICK_AIR, null);
    plugin.abilities.use(event);
    Object c = charge();
    assertNotNull(c);
    plugin.abilities.use(event);
    assertSame(c, charge());
    assertTrue(a.cooldowns.isEmpty());
  }

  @ParameterizedTest
  @EnumSource(
      value = MythicType.class,
      names = {"GUARDIAN", "SCULK", "DIAL", "BLAZING"})
  void allChargesDecayAndResumeSameIdentity(MythicType type) throws Exception {
    var a = fixture.grant(type);
    a.xp = 2000;
    if (type == MythicType.DIAL) {
      var view = spy((WorldMock) fixture.player.getWorld());
      doReturn(null)
          .when(view)
          .rayTrace(
              any(Location.class),
              any(Vector.class),
              anyDouble(),
              any(FluidCollisionMode.class),
              anyBoolean(),
              anyDouble(),
              any());
      fixture.player.teleport(new Location(view, 0, 64, 0));
    }
    fixture.player.getWorld().setTime(14000);
    fixture.player.setSneaking(type == MythicType.GUARDIAN || type == MythicType.DIAL);
    plugin.abilities.use(use(EquipmentSlot.HAND, Action.RIGHT_CLICK_AIR, null));
    Object c = charge();
    assertNotNull(c);
    field(c, "work", 30d);
    plugin.abilities.switched(new PlayerItemHeldEvent(fixture.player, 0, 1));
    fixture.player.getInventory().setHeldItemSlot(1);
    for (int i = 0; i < 20; i++) plugin.abilities.tick();
    assertEquals(15d, (double) field(c, "work"));
    assertTrue(a.cooldowns.isEmpty());
    fixture.player.getInventory().setHeldItemSlot(0);
    plugin.abilities.use(use(EquipmentSlot.HAND, Action.RIGHT_CLICK_AIR, null));
    assertSame(c, charge());
    assertFalse((boolean) field(c, "suspended"));
    assertEquals(15d, (double) field(c, "work"));
    if (type == MythicType.GUARDIAN) {
      // Old elapsed tick arithmetic would fire now, despite only 15 ticks of actual work.
      field(plugin.abilities, "tick", 200L);
      call("beam", c, a);
      assertFalse((boolean) field(c, "firing"));
      assertTrue(a.cooldowns.isEmpty());
    }
    plugin.abilities.switched(new PlayerItemHeldEvent(fixture.player, 0, 1));
    fixture.player.getInventory().setHeldItemSlot(1);
    for (int i = 0; i < 40; i++) plugin.abilities.tick();
    assertTrue(charges().isEmpty());
    assertTrue(a.cooldowns.isEmpty());
    assertEquals(2000, a.xp);
  }

  @Test
  void summonModeMustMatchBeforeResuming() throws Exception {
    var a = fixture.grant(MythicType.BLAZING);
    fixture.player.setSneaking(true);
    plugin.abilities.use(use(EquipmentSlot.HAND, Action.RIGHT_CLICK_AIR, null));
    Object c = charge();
    field(c, "work", 20d);
    plugin.abilities.switched(new PlayerItemHeldEvent(fixture.player, 0, 1));
    fixture.player.getInventory().setHeldItemSlot(1);
    for (int i = 0; i < 10; i++) plugin.abilities.tick();
    fixture.player.getInventory().setHeldItemSlot(0);
    fixture.player.setSneaking(false);
    plugin.abilities.use(use(EquipmentSlot.HAND, Action.RIGHT_CLICK_AIR, null));
    assertNotSame(c, charge());
    assertFalse((boolean) field(charge(), "summoning"));
    assertEquals(0d, field(charge(), "work"));
    fixture.player.setSneaking(true);
    plugin.abilities.use(use(EquipmentSlot.HAND, Action.RIGHT_CLICK_AIR, null));
    assertNotSame(c, charge());
    assertTrue((boolean) field(charge(), "summoning"));
    assertEquals(0d, field(charge(), "work"));
    assertTrue(a.cooldowns.isEmpty());
  }

  @Test
  void guardianStopBeforeSlotSwitchAndEarlyReleaseBothSuspend() throws Exception {
    fixture.grant(MythicType.GUARDIAN);
    fixture.player.setSneaking(true);
    plugin.abilities.use(use(EquipmentSlot.HAND, Action.RIGHT_CLICK_AIR, null));
    Object c = charge();
    field(c, "work", 20d);
    plugin.abilities.stop(
        new PlayerStopUsingItemEvent(
            fixture.player, fixture.player.getInventory().getItemInMainHand(), 20));
    plugin.abilities.switched(new PlayerItemHeldEvent(fixture.player, 0, 1));
    fixture.player.getInventory().setHeldItemSlot(1);
    fixture.server.getScheduler().performOneTick();
    assertSame(c, charge());
    assertTrue((boolean) field(c, "suspended"));
    fixture.player.getInventory().setHeldItemSlot(0);
    plugin.abilities.use(use(EquipmentSlot.HAND, Action.RIGHT_CLICK_AIR, null));
    plugin.abilities.stop(
        new PlayerStopUsingItemEvent(
            fixture.player, fixture.player.getInventory().getItemInMainHand(), 10));
    fixture.server.getScheduler().performOneTick();
    assertSame(c, charge());
    assertTrue((boolean) field(c, "suspended"));
  }

  @Test
  void activeGuardianBeamCannotResumeAfterSwitch() throws Exception {
    fixture.grant(MythicType.GUARDIAN);
    fixture.player.setSneaking(true);
    plugin.abilities.use(use(EquipmentSlot.HAND, Action.RIGHT_CLICK_AIR, null));
    field(charge(), "firing", true);
    plugin.abilities.switched(new PlayerItemHeldEvent(fixture.player, 0, 1));
    assertTrue(charges().isEmpty());
  }

  @ParameterizedTest
  @ValueSource(doubles = {0, .15, 1})
  void guardianKnockbackScalesAndSuppressesVanilla(double amount) throws Exception {
    var target = mock(Cow.class);
    UUID id = UUID.randomUUID();
    when(target.getUniqueId()).thenReturn(id);
    when(target.getLocation()).thenReturn(fixture.player.getLocation().add(3, 0, 0));
    var damage = mock(EntityDamageEvent.class);
    when(damage.getFinalDamage()).thenReturn(4d);
    when(target.getLastDamageCause()).thenReturn(null, damage);
    doAnswer(
            invocation -> {
              var event =
                  new io.papermc.paper.event.entity.EntityKnockbackEvent(
                      target,
                      io.papermc.paper.event.entity.EntityKnockbackEvent.Cause.ENTITY_ATTACK,
                      new Vector(1, .4, 0));
              plugin.abilities.guardianPaperKnockback(event);
              assertTrue(event.isCancelled());
              return null;
            })
        .when(target)
        .damage(4, fixture.player);
    var method =
        Abilities.class.getDeclaredMethod(
            "guardianHit", Player.class, LivingEntity.class, double.class, double.class);
    method.setAccessible(true);
    method.invoke(plugin.abilities, fixture.player, target, 4d, amount);
    if (amount == 0) verify(target, never()).setVelocity(any());
    else verify(target).setVelocity(new Vector(amount, amount * .35, 0));
    var unrelated =
        new io.papermc.paper.event.entity.EntityKnockbackEvent(
            target,
            io.papermc.paper.event.entity.EntityKnockbackEvent.Cause.ENTITY_ATTACK,
            new Vector(1, .4, 0));
    plugin.abilities.guardianPaperKnockback(unrelated);
    assertFalse(unrelated.isCancelled());
  }

  @Test
  void skullTerrainToggleRespectsCancellation() {
    plugin.protection.bind(fixture.player, fixture.grant(MythicType.BLAZING));
    var skull = mock(WitherSkull.class);
    var data = new org.mockbukkit.mockbukkit.persistence.PersistentDataContainerMock();
    data.set(
        new NamespacedKey("mythicitems", "skull"),
        PersistentDataType.STRING,
        fixture.player.getUniqueId().toString());
    when(skull.getPersistentDataContainer()).thenReturn(data);
    var block = fixture.player.getWorld().getBlockAt(0, 63, 0);
    var explosion = mock(EntityExplodeEvent.class);
    when(explosion.getEntity()).thenReturn(skull);
    var blocks = new ArrayList<org.bukkit.block.Block>(List.of(block));
    when(explosion.blockList()).thenReturn(blocks);
    plugin.abilities.explode(explosion);
    assertEquals(1, blocks.size());
    var setting =
        plugin.settings.specs(MythicType.BLAZING).stream()
            .filter(s -> s.key().equals("terrain"))
            .findFirst()
            .orElseThrow();
    plugin.settings.set(MythicType.BLAZING, setting, 0);
    plugin.abilities.explode(explosion);
    assertTrue(blocks.isEmpty());
  }

  @Test
  void gardenOnlyPlacesNativeMossAndCoversExpandedRadius() throws Exception {
    World world = fixture.player.getWorld();
    Location origin = fixture.player.getLocation();
    for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) world.loadChunk(x, z);
    var ground = world.getBlockAt(0, 63, 0);
    ground.setType(Material.STONE);
    NativeBridge bridge = mock(NativeBridge.class);
    plugin.nativeBridge = bridge;
    var positions = new ArrayList<Location>();
    when(bridge.feature(anyString(), any(), anyDouble(), anyLong()))
        .thenAnswer(
            invocation -> {
              Location patch = invocation.getArgument(1);
              positions.add(patch.clone());
              return Map.of();
            });
    plugin.abilities.terrain.garden(origin, 48);
    for (int i = 0;
        i < 2000 && !((Deque<?>) field(plugin.abilities.terrain, "jobs")).isEmpty();
        i++) plugin.abilities.terrain.tick();
    assertEquals(Material.STONE, ground.getType());
    assertTrue(positions.stream().anyMatch(p -> p.distanceSquared(origin) > 32 * 32));
    assertTrue(positions.size() > 50);
    verify(bridge, atLeastOnce())
        .feature(eq("minecraft:pale_moss_patch"), any(), anyDouble(), anyLong());
  }

  @Test
  void dialAnnouncesOnlySuccessfulActivationOnce() throws Exception {
    WorldMock world = (WorldMock) fixture.player.getWorld();
    world.setTime(14000);
    var a = fixture.grant(MythicType.DIAL);
    fixture.player.setSneaking(true);
    plugin.abilities.use(use(EquipmentSlot.HAND, Action.RIGHT_CLICK_AIR, null));
    Object c = charge();
    field(c, "work", plugin.settings.value(MythicType.DIAL, "charge") * 20);
    world.setTime(1000);
    world.clearSpawnedParticles();
    call("finishFixedCharge", c, a);
    assertTrue(world.getSpawnedParticles().isEmpty());
    assertTrue(a.nights.isEmpty());
    world.setTime(14000);
    call("finishFixedCharge", c, a);
    var particles = List.copyOf(world.getSpawnedParticles());
    assertEquals(50, particles.size());
    assertEquals(48, particles.stream().filter(p -> p.particle() == Particle.DUST).count());
    assertEquals(
        1, particles.stream().filter(p -> p.particle() == Particle.PALE_OAK_LEAVES).count());
    assertEquals(1, particles.stream().filter(p -> p.particle() == Particle.WHITE_SMOKE).count());
    assertTrue(charges().isEmpty());
    call("finishFixedCharge", c, a);
    assertEquals(particles, world.getSpawnedParticles());
    assertEquals(1, a.nights.size());
  }

  @Test
  void treesGenerateAfterNativeMossCommits() throws Exception {
    World world = fixture.player.getWorld();
    Location origin = fixture.player.getLocation();
    world.loadChunk(0, 0);
    var ground = world.getBlockAt(0, 63, 0);
    ground.setType(Material.STONE);
    NativeBridge bridge = mock(NativeBridge.class);
    plugin.nativeBridge = bridge;
    when(bridge.feature(eq("minecraft:pale_moss_patch"), any(), anyDouble(), anyLong()))
        .thenReturn(Map.of(ground.getLocation(), Material.PALE_MOSS_BLOCK.createBlockData()));
    when(bridge.feature(eq("minecraft:pale_garden_vegetation"), any(), anyDouble(), anyLong()))
        .thenAnswer(
            invocation -> {
              assertEquals(
                  Material.PALE_MOSS_BLOCK,
                  ground.getType(),
                  "trees must see committed feature ground");
              return Map.of(origin, Material.PALE_OAK_LOG.createBlockData());
            });
    plugin.abilities.terrain.garden(origin, 5);
    for (int i = 0; i < 100; i++) plugin.abilities.terrain.tick();
    assertEquals(Material.PALE_OAK_LOG, origin.getBlock().getType());
  }

  @ParameterizedTest
  @EnumSource(
      value = MythicType.class,
      names = {"GUARDIAN", "SCULK", "DIAL", "BLAZING"})
  void lostCustodyAndLogoutClearChargesWithoutSpending(MythicType type) throws Exception {
    var a = fixture.grant(type);
    a.xp = 2000;
    if (type == MythicType.DIAL) {
      var view = spy((WorldMock) fixture.player.getWorld());
      doReturn(null)
          .when(view)
          .rayTrace(
              any(Location.class),
              any(Vector.class),
              anyDouble(),
              any(FluidCollisionMode.class),
              anyBoolean(),
              anyDouble(),
              any());
      fixture.player.teleport(new Location(view, 0, 64, 0));
    }
    fixture.player.getWorld().setTime(14000);
    fixture.player.setSneaking(type == MythicType.GUARDIAN || type == MythicType.DIAL);
    plugin.abilities.use(use(EquipmentSlot.HAND, Action.RIGHT_CLICK_AIR, null));
    field(charge(), "work", 20d);
    a.holder = null;
    plugin.abilities.tick();
    assertTrue(charges().isEmpty());
    assertTrue(a.cooldowns.isEmpty());
    assertEquals(2000, a.xp);
    a.holder = fixture.player.getUniqueId();
    plugin.abilities.use(use(EquipmentSlot.HAND, Action.RIGHT_CLICK_AIR, null));
    assertNotNull(charge());
    plugin.abilities.quit(
        new PlayerQuitEvent(fixture.player, net.kyori.adventure.text.Component.empty()));
    assertTrue(charges().isEmpty());
    assertTrue(a.cooldowns.isEmpty());
    assertEquals(2000, a.xp);
  }

  @Test
  void resumingBeforeDeferredReleaseDoesNotCancelGuardian() throws Exception {
    fixture.grant(MythicType.GUARDIAN);
    fixture.player.setSneaking(true);
    plugin.abilities.use(use(EquipmentSlot.HAND, Action.RIGHT_CLICK_AIR, null));
    Object c = charge();
    field(c, "work", 20d);
    plugin.abilities.stop(
        new PlayerStopUsingItemEvent(
            fixture.player, fixture.player.getInventory().getItemInMainHand(), 20));
    plugin.abilities.switched(new PlayerItemHeldEvent(fixture.player, 0, 1));
    plugin.abilities.use(use(EquipmentSlot.HAND, Action.RIGHT_CLICK_AIR, null));
    fixture.server.getScheduler().performOneTick();
    assertSame(c, charge());
    assertFalse((boolean) field(c, "suspended"));
  }

  @Test
  void rejectedGuardianPulseDoesNotAddKnockbackFromPreviousHit() throws Exception {
    var target = mock(Cow.class);
    when(target.getUniqueId()).thenReturn(UUID.randomUUID());
    when(target.getLastDamageCause()).thenReturn(mock(EntityDamageEvent.class));
    var method =
        Abilities.class.getDeclaredMethod(
            "guardianHit", Player.class, LivingEntity.class, double.class, double.class);
    method.setAccessible(true);
    method.invoke(plugin.abilities, fixture.player, target, 4d, .15);
    verify(target, never()).setVelocity(any());
  }

  @ParameterizedTest
  @EnumSource(
      value = MythicType.class,
      names = {"GUARDIAN", "SCULK", "DIAL", "BLAZING"})
  void deathClearsChargeWithoutSpending(MythicType type) throws Exception {
    var a = fixture.grant(type);
    a.xp = 2000;
    if (type == MythicType.DIAL) {
      var view = spy((WorldMock) fixture.player.getWorld());
      doReturn(null)
          .when(view)
          .rayTrace(
              any(Location.class),
              any(Vector.class),
              anyDouble(),
              any(FluidCollisionMode.class),
              anyBoolean(),
              anyDouble(),
              any());
      fixture.player.teleport(new Location(view, 0, 64, 0));
    }
    fixture.player.getWorld().setTime(14000);
    fixture.player.setSneaking(type == MythicType.GUARDIAN || type == MythicType.DIAL);
    plugin.abilities.use(use(EquipmentSlot.HAND, Action.RIGHT_CLICK_AIR, null));
    assertNotNull(charge());
    var event = mock(PlayerDeathEvent.class);
    when(event.getEntity()).thenReturn(fixture.player);
    when(event.getDrops()).thenReturn(new ArrayList<>());
    plugin.abilities.death(event);
    assertTrue(charges().isEmpty());
    assertTrue(a.cooldowns.isEmpty());
    assertEquals(2000, a.xp);
  }
}
