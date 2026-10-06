package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.lang.reflect.Method;
import java.util.UUID;
import org.bukkit.*;
import org.bukkit.entity.Entity;
import org.bukkit.event.block.*;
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
    id = fixture.grant(MythicType.REND).id;
    outside = fixture.player.getWorld();
    var pocketWorld =
        new org.mockbukkit.mockbukkit.world.WorldMock(
            new WorldCreator("mythic_pocket_" + id.toString().replace("-", "")));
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

  org.bukkit.entity.Player aim() {
    var p = spy(fixture.player);
    doReturn(
            new RayTraceResult(
                new org.bukkit.util.Vector(.5, 64, .5),
                outside.getBlockAt(0, 63, 0),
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
}
