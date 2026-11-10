package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.lang.reflect.Method;
import java.util.UUID;
import org.bukkit.*;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.block.*;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.util.RayTraceResult;
import org.junit.jupiter.api.*;

class PocketDimensionsTest {
  GameplayTest fixture;
  PocketDimensions pockets;
  World outside, inside;
  UUID id;

  @BeforeEach
  void setup() {
    fixture = new GameplayTest();
    fixture.setup();
    pockets = fixture.plugin.pockets;
    creationCooldown(0);
    id = fixture.grant(MythicType.REND).id;
    outside = fixture.player.getWorld();
    var pocketWorld =
        new org.mockbukkit.mockbukkit.world.WorldMock(new WorldCreator("mythic_pocket_shared"));
    fixture.server.addWorld(pocketWorld);
    inside = pocketWorld;
    floor(outside);
    floor(inside);
  }

  @AfterEach
  void cleanup() {
    fixture.cleanup();
  }

  void floor(World w) {
    for (int x = -20; x <= 20; x++)
      for (int z = -20; z <= 20; z++) {
        w.getBlockAt(x, 63, z).setType(Material.WHITE_CONCRETE);
        for (int y = 64; y <= 80; y++) w.getBlockAt(x, y, z).setType(Material.AIR);
      }
  }

  Object invoke(String name, Class<?>[] types, Object... args) throws Exception {
    Method m = PocketDimensions.class.getDeclaredMethod(name, types);
    m.setAccessible(true);
    return m.invoke(pockets, args);
  }

  void creationCooldown(double seconds) {
    var spec =
        fixture.plugin.settings.specs(MythicType.REND).stream()
            .filter(s -> s.key().equals("portal-create-cooldown"))
            .findFirst()
            .orElseThrow();
    fixture.plugin.settings.set(MythicType.REND, spec, seconds);
  }

  private PlayerInteractEvent useRend(Player player) {
    var event =
        new PlayerInteractEvent(
            player, Action.RIGHT_CLICK_AIR, player.getInventory().getItemInMainHand(),
            null, BlockFace.SELF, EquipmentSlot.HAND);
    fixture.plugin.abilities.use(event);
    return event;
  }

  @Test
  void emptyBlinkBankRejectsInputAndClearsStaleProgressUntilRecharge() throws Exception {
    var artifact = fixture.plugin.store.artifacts.get(id);
    long interval = StateStore.ticks(fixture.plugin.settings.value(MythicType.REND, "recharge"));
    fixture.plugin.store.gameTick = interval;
    assertEquals(Event.Result.ALLOW, useRend(fixture.player).useItemInHand());
    artifact.charges = 0;
    artifact.recharge = 1;
    assertEquals(Event.Result.DENY, useRend(fixture.player).useItemInHand());
    var charges = Abilities.class.getDeclaredField("charges");
    charges.setAccessible(true);
    assertTrue(((java.util.Map<?, ?>) charges.get(fixture.plugin.abilities)).isEmpty());
    var entityUse = new PlayerInteractEntityEvent(
        fixture.player, fixture.server.addPlayer(), EquipmentSlot.HAND);
    fixture.plugin.abilities.entityUse(entityUse);
    assertFalse(entityUse.isCancelled());
    assertFalse(fixture.player.hasActiveItem());
    assertTrue(((java.util.Map<?, ?>) charges.get(fixture.plugin.abilities)).isEmpty());
    fixture.plugin.store.gameTick++;
    assertEquals(Event.Result.ALLOW, useRend(fixture.player).useItemInHand());
    assertEquals(1, artifact.charges);
  }

  @Test
  void emptyBlinkBankStillAllowsPortalOpenAndCloseCharges() throws Exception {
    var artifact = fixture.plugin.store.artifacts.get(id);
    artifact.charges = 0;
    fixture.player.setSneaking(true);
    assertEquals(Event.Result.ALLOW, useRend(aim()).useItemInHand());
    fixture.plugin.abilities.purge(MythicType.REND);
    open();
    var portalId = pair().getClass().getDeclaredMethod("id");
    portalId.setAccessible(true);
    var closing = new PocketDimensions.Action(true, (UUID) portalId.invoke(pair()));
    fixture.plugin.pockets = spy(pockets);
    doReturn(closing).when(fixture.plugin.pockets).action(any());
    assertEquals(Event.Result.ALLOW, useRend(fixture.player).useItemInHand());
    assertEquals(0, artifact.charges);
  }

  @Test
  void creationCooldownPersistsAcrossRecoveryReloadAndClosure() throws Exception {
    creationCooldown(10);
    open();
    Object first = pair();
    assertTrue(pockets.creationRemaining() > 180);
    invoke("open", new Class[] {org.bukkit.entity.Player.class, UUID.class}, aim(6), id);
    assertSame(first, pair());
    var idMethod = first.getClass().getDeclaredMethod("id");
    idMethod.setAccessible(true);
    invoke(
        "close",
        new Class[] {org.bukkit.entity.Player.class, UUID.class},
        aim(),
        idMethod.invoke(first));
    assertNull(pair());
    fixture.plugin.protection.recover(MythicType.REND);
    id = fixture.grant(MythicType.REND).id;
    pockets = new PocketDimensions(fixture.plugin);
    assertTrue(pockets.creationRemaining() > 180);
    open();
    assertNull(pair());
    var ready = PocketDimensions.class.getDeclaredField("portalReadyAt");
    ready.setAccessible(true);
    ready.setLong(pockets, fixture.plugin.store.gameTick - 1);
    open();
    assertNotNull(pair());
    assertTrue(pockets.creationRemaining() > 180);
  }

  @Test
  void invalidCreationDoesNotStartCooldown() throws Exception {
    creationCooldown(10);
    outside.getBlockAt(1, 63, 1).setType(Material.AIR);
    open();
    assertEquals(0, pockets.creationRemaining());
    outside.getBlockAt(1, 63, 1).setType(Material.WHITE_CONCRETE);
    open();
    assertNotNull(pair());
  }

  org.bukkit.entity.Player aim() {
    return aim(0);
  }

  org.bukkit.entity.Player aim(int x) {
    var p = spy(fixture.player);
    doReturn(
            new RayTraceResult(
                new org.bukkit.util.Vector(x + .5, 64, .5),
                outside.getBlockAt(x, 63, 0),
                org.bukkit.block.BlockFace.UP))
        .when(p)
        .rayTraceBlocks(32, FluidCollisionMode.NEVER);
    return p;
  }

  void open() throws Exception {
    invoke("open", new Class[] {org.bukkit.entity.Player.class, UUID.class}, aim(), id);
  }

  @Test
  void invalidFloorAndObstructionNeverCreatePortal() throws Exception {
    outside.getBlockAt(1, 63, 1).setType(Material.AIR);
    open();
    assertFalse(pockets.protectedBlock(outside.getBlockAt(0, 64, 0)));
    outside.getBlockAt(1, 63, 1).setType(Material.WHITE_CONCRETE);
    outside.getBlockAt(-1, 65, -1).setType(Material.STONE);
    open();
    assertFalse(pockets.protectedBlock(outside.getBlockAt(0, 64, 0)));
  }

  @Test
  void savedPortalsRetainBothPadsAndProtectFloorAndHeadroom() throws Exception {
    open();
    pockets = new PocketDimensions(fixture.plugin);
    assertTrue(pockets.protectedBlock(outside.getBlockAt(1, 63, 1)));
    assertTrue(
        pockets.protectedBlock(inside.getBlockAt(-1, 65, -1)),
        java.nio.file.Files.readString(
            new java.io.File(fixture.plugin.getDataFolder(), "pockets.yml").toPath()));
    var place =
        new BlockPlaceEvent(
            outside.getBlockAt(1, 65, 1),
            outside.getBlockAt(1, 65, 1).getState(),
            outside.getBlockAt(1, 63, 1),
            new org.bukkit.inventory.ItemStack(Material.STONE),
            fixture.player,
            true,
            org.bukkit.inventory.EquipmentSlot.HAND);
    pockets.place(place);
    assertTrue(place.isCancelled());
    var flow = new BlockFromToEvent(outside.getBlockAt(2, 64, 0), outside.getBlockAt(1, 64, 0));
    pockets.flow(flow);
    assertTrue(flow.isCancelled());
    var breaking = new BlockBreakEvent(outside.getBlockAt(0, 63, 0), fixture.player);
    pockets.breakBlock(breaking);
    assertTrue(breaking.isCancelled());
  }

  @Test
  void bucketsAndPistonHeadsCannotObscurePortals() throws Exception {
    open();
    var bucket = mock(org.bukkit.event.player.PlayerBucketEmptyEvent.class);
    when(bucket.getBlock()).thenReturn(outside.getBlockAt(1, 64, 0));
    when(bucket.getBlockClicked()).thenReturn(outside.getBlockAt(1, 63, 0));
    when(bucket.getBlockFace()).thenReturn(org.bukkit.block.BlockFace.UP);
    pockets.bucket(bucket);
    verify(bucket).setCancelled(true);
    var extend =
        new BlockPistonExtendEvent(
            outside.getBlockAt(2, 64, 0), java.util.List.of(), org.bukkit.block.BlockFace.WEST);
    pockets.piston(extend);
    assertTrue(extend.isCancelled());
    var retract =
        new BlockPistonRetractEvent(
            outside.getBlockAt(0, 66, 0),
            java.util.List.of(outside.getBlockAt(0, 66, 0)),
            org.bukkit.block.BlockFace.UP);
    pockets.retract(retract);
    assertTrue(retract.isCancelled());
  }

  @Test
  void arrivalSearchAvoidsSolidBlocksAndFitsEntityDimensions() throws Exception {
    World nativeWorld = spy(inside);
    doAnswer(
            inv -> {
              var b =
                  spy(
                      inside.getBlockAt(
                          (int) inv.getArgument(0),
                          (int) inv.getArgument(1),
                          (int) inv.getArgument(2)));
              doReturn(!b.getType().isSolid()).when(b).isPassable();
              return b;
            })
        .when(nativeWorld)
        .getBlockAt(anyInt(), anyInt(), anyInt());
    doAnswer(
            inv -> {
              Location at = inv.getArgument(0);
              return nativeWorld.getBlockAt(at.getBlockX(), at.getBlockY(), at.getBlockZ());
            })
        .when(nativeWorld)
        .getBlockAt(any(Location.class));
    Entity e = mock(Entity.class);
    when(e.getWidth()).thenReturn(.6);
    when(e.getHeight()).thenReturn(1.8);
    inside.getBlockAt(0, 64, 0).setType(Material.STONE);
    inside.getBlockAt(0, 65, 0).setType(Material.STONE);
    Location at =
        (Location)
            invoke(
                "landing",
                new Class[] {Entity.class, Location.class},
                e,
                new Location(nativeWorld, .5, 64, .5));
    assertNotNull(at);
    assertTrue((boolean) invoke("clear", new Class[] {Entity.class, Location.class}, e, at));
    assertEquals(nativeWorld, at.getWorld());
  }

  @Test
  void occupiedDimensionPreventsClosingAndEmptyDimensionAllowsIt() throws Exception {
    open();
    var y =
        org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
            new java.io.File(fixture.plugin.getDataFolder(), "pockets.yml"));
    UUID portal =
        UUID.fromString(y.getConfigurationSection("portals").getKeys(false).iterator().next());
    var guest = fixture.server.addPlayer();
    guest.teleport(new Location(inside, 5, 64, 5));
    invoke("close", new Class[] {org.bukkit.entity.Player.class, UUID.class}, aim(), portal);
    assertTrue(pockets.protectedBlock(outside.getBlockAt(0, 64, 0)));
    guest.teleport(new Location(outside, 5, 64, 5));
    invoke("close", new Class[] {org.bukkit.entity.Player.class, UUID.class}, aim(), portal);
    assertFalse(pockets.protectedBlock(outside.getBlockAt(0, 64, 0)));
    assertEquals(Material.WHITE_CONCRETE, inside.getBlockAt(0, 63, 0).getType());
  }

  @Test
  void oldSpyglassFoodIsRemovedFromAmethyst() {
    var shard = new org.bukkit.inventory.ItemStack(Material.AMETHYST_SHARD);
    shard.editPersistentDataContainer(
        c ->
            c.set(
                new NamespacedKey("mythicitems", "edible_shard"),
                org.bukkit.persistence.PersistentDataType.BYTE,
                (byte) 1));
    shard.setData(
        io.papermc.paper.datacomponent.DataComponentTypes.FOOD,
        io.papermc.paper.datacomponent.item.FoodProperties.food().nutrition(4).build());
    fixture.player.getInventory().setItem(1, shard);
    fixture.plugin.protection.tick();
    var cleaned = fixture.player.getInventory().getItem(1);
    assertEquals(Material.AMETHYST_SHARD, cleaned.getType());
    assertFalse(cleaned.hasData(io.papermc.paper.datacomponent.DataComponentTypes.FOOD));
    assertFalse(
        cleaned.getPersistentDataContainer().has(new NamespacedKey("mythicitems", "edible_shard")));
  }

  @Test
  void legacyIdentityIsReplacedWithNewModelAndContinuousUse() {
    assertEquals(MythicType.REND, MythicType.parse("spyglass"));
    var stack = fixture.plugin.items.make(fixture.plugin.store.artifacts.get(id));
    assertEquals(Material.PAPER, stack.getType());
    assertEquals("rend", stack.getItemMeta().getItemModel().getKey());
    assertTrue(stack.hasData(io.papermc.paper.datacomponent.DataComponentTypes.CONSUMABLE));
  }

  Object pair() throws Exception {
    var field = PocketDimensions.class.getDeclaredField("portal");
    field.setAccessible(true);
    return field.get(pockets);
  }

  @Test
  void sequentialOpeningReplacesPairWhileStorageAndRecoveryPreserveIt() throws Exception {
    open();
    Object first = pair();
    invoke(
        "open",
        new Class[] {org.bukkit.entity.Player.class, UUID.class},
        aim(6),
        UUID.randomUUID());
    assertNotSame(first, pair());
    Object replacement = pair();
    assertFalse(pockets.protectedBlock(outside.getBlockAt(0, 64, 0)));
    assertTrue(pockets.protectedBlock(outside.getBlockAt(6, 64, 0)));
    fixture.player.getInventory().setItemInMainHand(null);
    pockets.tick();
    assertSame(replacement, pair());
    fixture.plugin.protection.recover(MythicType.REND);
    id = fixture.grant(MythicType.REND).id;
    assertSame(replacement, pair());
    assertEquals(
        1,
        fixture.server.getWorlds().stream()
            .filter(w -> w.getName().startsWith("mythic_pocket_"))
            .count());
    pockets = new PocketDimensions(fixture.plugin);
    assertNotNull(pair());
    assertTrue(pockets.protectedBlock(inside.getBlockAt(0, 64, 0)));
    var saved =
        org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
            new java.io.File(fixture.plugin.getDataFolder(), "pockets.yml"));
    assertEquals(1, saved.getConfigurationSection("portals").getKeys(false).size());
    assertTrue(pockets.protectedBlock(outside.getBlockAt(6, 64, 0)));
  }

  @Test
  void invalidReplacementRetainsExistingPair() throws Exception {
    open();
    Object first = pair();
    outside.getBlockAt(7, 63, 1).setType(Material.AIR);
    invoke("open", new Class[] {org.bukkit.entity.Player.class, UUID.class}, aim(6), id);
    assertSame(first, pair());
    assertTrue(pockets.protectedBlock(outside.getBlockAt(0, 64, 0)));
  }

  @Test
  void onlineOccupancyBlocksClosingButOfflineOccupancyLeavesReturningExit() throws Exception {
    open();
    Object first = pair();
    var guest = fixture.server.addPlayer();
    guest.teleport(new Location(inside, 5, 64, 5));
    invoke("open", new Class[] {org.bukkit.entity.Player.class, UUID.class}, aim(6), id);
    assertNotSame(first, pair());
    Object onlinePair = pair();
    assertEquals(inside, guest.getWorld());
    assertFalse(pockets.protectedBlock(outside.getBlockAt(0, 64, 0)));
    var idMethod = onlinePair.getClass().getDeclaredMethod("id");
    idMethod.setAccessible(true);
    invoke(
        "close",
        new Class[] {org.bukkit.entity.Player.class, UUID.class},
        aim(6),
        idMethod.invoke(onlinePair));
    assertSame(onlinePair, pair());
    guest.teleport(new Location(outside, 5, 64, 5));
    var occupants = PocketDimensions.class.getDeclaredField("occupants");
    occupants.setAccessible(true);
    ((java.util.Map<UUID, String>) occupants.get(pockets)).put(UUID.randomUUID(), inside.getName());
    invoke("open", new Class[] {org.bukkit.entity.Player.class, UUID.class}, aim(12), id);
    assertNotSame(onlinePair, pair());
    Object offlinePair = pair();
    assertFalse(pockets.protectedBlock(outside.getBlockAt(6, 64, 0)));
    invoke(
        "close",
        new Class[] {org.bukkit.entity.Player.class, UUID.class},
        aim(12),
        idMethod.invoke(offlinePair));
    assertNull(pair());
    pockets = new PocketDimensions(fixture.plugin);
    assertNull(pair());
    assertFalse(pockets.protectedBlock(outside.getBlockAt(12, 64, 0)));
    assertFalse(pockets.protectedBlock(inside.getBlockAt(0, 64, 0)));
    guest.teleport(new Location(inside, 5, 64, 5));
    pockets.join(new org.bukkit.event.player.PlayerJoinEvent(guest, ""));
    assertEquals(inside, guest.getWorld(), "returning player stays until using exit");
    assertTrue(pockets.protectedBlock(inside.getBlockAt(0, 64, 0)));
  }

  @Test
  void legacyClosedWorldGainsExitWhenPlayerReturns() throws Exception {
    var shared = PocketDimensions.class.getDeclaredField("sharedWorld");
    shared.setAccessible(true);
    shared.set(pockets, inside.getName());
    pockets.save();
    pockets = new PocketDimensions(fixture.plugin);
    var guest = fixture.server.addPlayer();
    guest.teleport(new Location(inside, 5, 64, 5));
    pockets.join(new org.bukkit.event.player.PlayerJoinEvent(guest, ""));
    assertNull(pair());
    assertTrue(pockets.protectedBlock(inside.getBlockAt(0, 64, 0)));
  }

  @Test
  void unlinkedExitUsesPersonalSpawnWithOrdinaryWorldFallback() throws Exception {
    var guest = mock(org.bukkit.entity.Player.class);
    when(guest.getPassengers()).thenReturn(java.util.List.of());
    Location personal = new Location(outside, 9, 64, 9);
    when(guest.getRespawnLocation(true)).thenReturn(personal);
    assertEquals(personal, invoke("spawn", new Class[] {Entity.class}, guest));
    when(guest.getRespawnLocation(true)).thenReturn(null);
    assertEquals(outside.getSpawnLocation(), invoke("spawn", new Class[] {Entity.class}, guest));
    when(guest.getRespawnLocation(true)).thenReturn(new Location(inside, 5, 64, 5));
    assertEquals(outside.getSpawnLocation(), invoke("spawn", new Class[] {Entity.class}, guest));
  }

  @Test
  void staleClosureCannotCloseReplacement() throws Exception {
    open();
    var idMethod = pair().getClass().getDeclaredMethod("id");
    idMethod.setAccessible(true);
    UUID old = (UUID) idMethod.invoke(pair());
    open();
    Object replacement = pair();
    invoke("close", new Class[] {org.bukkit.entity.Player.class, UUID.class}, aim(), old);
    assertSame(replacement, pair());
  }

  @Test
  void activeWorldWinsOverLegacyPairsAndStaleOccupantsAreDiscarded(
      @org.junit.jupiter.api.io.TempDir java.nio.file.Path container) throws Exception {
    open();
    var file = new java.io.File(fixture.plugin.getDataFolder(), "pockets.yml");
    var y = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
    String old = y.getConfigurationSection("portals").getKeys(false).iterator().next();
    var extraFolder =
        java.nio.file.Files.createDirectory(container.resolve("mythic_pocket_legacy"));
    var extra =
        new org.mockbukkit.mockbukkit.world.WorldMock(new WorldCreator("mythic_pocket_legacy")) {
          @Override
          public java.io.File getWorldFolder() {
            return extraFolder.toFile();
          }
        };
    fixture.server.addWorld(extra);
    floor(extra);
    extra.getBlockAt(9, 64, 9).setType(Material.DIAMOND_BLOCK);
    UUID newest = UUID.randomUUID(), offline = UUID.randomUUID();
    y.set("worlds", java.util.List.of(inside.getName(), extra.getName()));
    String root = "portals." + newest;
    y.set(root + ".artifact", UUID.randomUUID().toString());
    y.set(root + ".outside.world", outside.getName());
    y.set(root + ".outside.x", 10.5);
    y.set(root + ".outside.y", 64);
    y.set(root + ".outside.z", 10.5);
    y.set(root + ".inside.world", extra.getName());
    y.set(root + ".inside.x", .5);
    y.set(root + ".inside.y", 64);
    y.set(root + ".inside.z", .5);
    y.set("occupants." + offline, extra.getName());
    y.save(file);
    try (var bukkit = mockStatic(Bukkit.class, CALLS_REAL_METHODS)) {
      bukkit.when(Bukkit::getWorldContainer).thenReturn(container.toFile());
      var paths = spy(fixture.server);
      doReturn(container.resolve("primary")).when(paths).getLevelDirectory();
      bukkit.when(Bukkit::getServer).thenReturn(paths);
      pockets = new PocketDimensions(fixture.plugin);
      y = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
      assertEquals(inside.getName(), y.getString("shared-world"));
      assertEquals(java.util.Set.of(old), y.getConfigurationSection("portals").getKeys(false));
      assertNull(y.getString("occupants." + offline));
      assertFalse(y.contains("archives"));
      assertFalse(y.contains("worlds"));
      assertTrue(pockets.protectedBlock(outside.getBlockAt(0, 64, 0)));
      assertNull(Bukkit.getWorld(extra.getName()));
      assertFalse(java.nio.file.Files.exists(extraFolder));
      pockets = new PocketDimensions(fixture.plugin);
      assertNotNull(pair());
    }
  }

  @Test
  void strongerExternalEffectsAreNeverShortenedOrRemoved() throws Exception {
    var type = org.bukkit.potion.PotionEffectType.REGENERATION;
    fixture.player.addPotionEffect(new org.bukkit.potion.PotionEffect(type, 600, 3));
    invoke(
        "boon",
        new Class[] {
          org.bukkit.entity.Player.class,
          org.bukkit.potion.PotionEffectType.class,
          int.class,
          int.class
        },
        fixture.player,
        type,
        2,
        125);
    invoke(
        "boon",
        new Class[] {
          org.bukkit.entity.Player.class,
          org.bukkit.potion.PotionEffectType.class,
          int.class,
          int.class
        },
        fixture.player,
        type,
        2,
        0);
    assertEquals(3, fixture.player.getPotionEffect(type).getAmplifier());
    assertEquals(600, fixture.player.getPotionEffect(type).getDuration());
  }

  @Test
  void sweptDashDetectsBodyIntersectionsAndRejectsNearMisses() throws Exception {
    var owner = mock(org.bukkit.entity.Player.class);
    when(owner.getWidth()).thenReturn(.6);
    when(owner.getHeight()).thenReturn(1.8);
    var target = mock(Entity.class);
    Location start = new Location(outside, 0, 64, 0), end = new Location(outside, 0, 64, 6);
    for (double x : new double[] {0, .55}) {
      when(target.getBoundingBox())
          .thenReturn(new org.bukkit.util.BoundingBox(x - .3, 64, 2.7, x + .3, 65.8, 3.3));
      assertTrue(
          (boolean)
              invoke(
                  "intersects",
                  new Class[] {
                    org.bukkit.entity.Player.class, Entity.class, Location.class, Location.class
                  },
                  owner,
                  target,
                  start,
                  end));
    }
    for (var box :
        java.util.List.of(
            new org.bukkit.util.BoundingBox(1.7, 64, 2.7, 2.3, 65.8, 3.3),
            new org.bukkit.util.BoundingBox(-.3, 64, 7.7, .3, 65.8, 8.3),
            new org.bukkit.util.BoundingBox(-.3, 67, 2.7, .3, 68.8, 3.3))) {
      when(target.getBoundingBox()).thenReturn(box);
      assertFalse(
          (boolean)
              invoke(
                  "intersects",
                  new Class[] {
                    org.bukkit.entity.Player.class, Entity.class, Location.class, Location.class
                  },
                  owner,
                  target,
                  start,
                  end));
    }
  }

  @Test
  void trueDamageIgnoresAbsorptionAndRespectsCancellation() {
    var target = fixture.server.addPlayer();
    target.setAbsorptionAmount(8);
    assertTrue(fixture.plugin.nativeBridge.trueDamage(fixture.player, target, 2));
    assertEquals(18, target.getHealth());
    assertEquals(8, target.getAbsorptionAmount());
    var listener =
        new org.bukkit.event.Listener() {
          @org.bukkit.event.EventHandler
          public void damage(org.bukkit.event.entity.EntityDamageEvent e) {
            if (e.getEntity().equals(target)) e.setCancelled(true);
          }
        };
    fixture.server.getPluginManager().registerEvents(listener, fixture.plugin);
    try {
      assertFalse(fixture.plugin.nativeBridge.trueDamage(fixture.player, target, 2));
      assertEquals(18, target.getHealth());
      assertEquals(8, target.getAbsorptionAmount());
    } finally {
      org.bukkit.event.HandlerList.unregisterAll(listener);
    }
  }
}
