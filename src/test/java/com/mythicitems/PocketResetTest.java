package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.*;
import org.junit.jupiter.api.*;
import org.mockbukkit.mockbukkit.world.WorldMock;
import org.mockito.MockedStatic;

class PocketResetTest {
  PocketDimensionsTest fixture;
  MythicItemsPlugin plugin;
  PocketDimensions pockets;
  World safe;
  MockedStatic<Bukkit> bukkit;
  Map<UUID, Player> playerModels = new HashMap<>();

  @BeforeEach
  void setup() throws Exception {
    fixture = new PocketDimensionsTest();
    fixture.setup();
    plugin = fixture.fixture.plugin;
    pockets = plugin.pockets;
    fixture.open();
    // MockBukkit does not implement passability or chunk generation. Native acceptance covers both.
    safe =
        new WorldMock(new WorldCreator("reset_spawn")) {
          final Map<String, org.mockbukkit.mockbukkit.block.BlockMock> blocks = new HashMap<>();

          @Override
          public org.mockbukkit.mockbukkit.block.BlockMock getBlockAt(int x, int y, int z) {
            return blocks.computeIfAbsent(
                x + ":" + y + ":" + z,
                key -> {
                  var b = spy(super.getBlockAt(x, y, z));
                  doAnswer(inv -> !b.getType().isSolid()).when(b).isPassable();
                  return b;
                });
          }
        };
    fixture.fixture.server.addWorld((WorldMock) safe);
    for (int x = 7; x <= 12; x++)
      for (int z = 7; z <= 12; z++) safe.getBlockAt(x, 63, z).setType(Material.STONE);
    bukkit = mockStatic(Bukkit.class, CALLS_REAL_METHODS);
    bukkit
        .when(Bukkit::getOnlinePlayers)
        .thenAnswer(
            inv ->
                fixture.fixture.server.getOnlinePlayers().stream()
                    .map(p -> playerModels.getOrDefault(p.getUniqueId(), p))
                    .toList());
    bukkit
        .when(() -> Bukkit.createWorld(any(WorldCreator.class)))
        .thenAnswer(
            inv -> {
              WorldMock fresh = new WorldMock((WorldCreator) inv.getArgument(0));
              fixture.floor(fresh);
              fixture.fixture.server.addWorld(fresh);
              return fresh;
            });
  }

  @AfterEach
  void cleanup() {
    if (bukkit != null) bukkit.close();
    fixture.cleanup();
  }

  Object field(String key) throws Exception {
    var f = PocketDimensions.class.getDeclaredField(key);
    f.setAccessible(true);
    return f.get(pockets);
  }

  org.mockbukkit.mockbukkit.entity.PlayerMock guest() {
    var p = spy(fixture.fixture.server.addPlayer());
    playerModels.put(p.getUniqueId(), p);
    doReturn(new Location(safe, 9.5, 64, 9.5)).when(p).getRespawnLocation(true);
    p.setRespawnLocation(new Location(safe, 9.5, 64, 9.5), true);
    p.teleport(new Location(fixture.inside, 4.5, 64, 4.5));
    p.getInventory().setItem(4, new ItemStack(Material.DIAMOND, 7));
    return p;
  }

  @Test
  void resetEvacuatesPreservesInventoryAndArchivesClearsTransientStateAndRetainsArtifact()
      throws Exception {
    var guest = guest();
    fixture.inside.getBlockAt(9, 64, 9).setType(Material.DIAMOND_BLOCK);
    var a = plugin.store.artifacts.get(fixture.id);
    a.charges = 1;
    a.recharge = System.currentTimeMillis();
    long recharge = a.recharge;
    var holder = fixture.fixture.player;
    plugin.abilities.use(
        new PlayerInteractEvent(
            holder,
            org.bukkit.event.block.Action.RIGHT_CLICK_AIR,
            holder.getInventory().getItemInMainHand(),
            null,
            org.bukkit.block.BlockFace.SELF,
            org.bukkit.inventory.EquipmentSlot.HAND));
    var chargeField = Abilities.class.getDeclaredField("charges");
    chargeField.setAccessible(true);
    assertFalse(((Map<?, ?>) chargeField.get(plugin.abilities)).isEmpty());
    ((Map<UUID, Long>) field("cooldowns")).put(guest.getUniqueId(), 999L);
    ((Map<UUID, Long>) field("linger")).put(guest.getUniqueId(), 999L);
    guest.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 600, 3));
    assertTrue(pockets.reset().startsWith("Pocket dimension reset."));
    assertEquals(safe.getName(), guest.getWorld().getName());
    assertEquals(7, guest.getInventory().getItem(4).getAmount());
    assertNull(field("portal"));
    assertEquals(0, pockets.creationRemaining());
    assertTrue(((Map<?, ?>) field("cooldowns")).isEmpty());
    assertTrue(((Map<?, ?>) field("linger")).isEmpty());
    assertTrue(((Map<?, ?>) chargeField.get(plugin.abilities)).isEmpty());
    assertFalse(pockets.protectedBlock(fixture.outside.getBlockAt(0, 63, 0)));
    assertNotEquals(fixture.inside.getName(), field("sharedWorld"));
    assertTrue(((Set<?>) field("resetWorlds")).contains(fixture.inside.getName()));
    assertEquals(Material.DIAMOND_BLOCK, fixture.inside.getBlockAt(9, 64, 9).getType());
    assertSame(a, plugin.store.artifacts.get(fixture.id));
    assertEquals(1, a.charges);
    assertEquals(recharge, a.recharge);
    assertEquals(3, guest.getPotionEffect(PotionEffectType.REGENERATION).getAmplifier());
    World fresh = Bukkit.getWorld((String) field("sharedWorld"));
    assertEquals(1000, fresh.getWorldBorder().getSize());
    assertEquals(false, fresh.getGameRuleValue(GameRule.DO_MOB_SPAWNING));
    fixture.invoke("open", new Class[] {Player.class, UUID.class}, fixture.aim(6), fixture.id);
    assertNotNull(field("portal"));
    assertEquals(fresh.getName(), ((Location) field("exit")).getWorld().getName());
  }

  @Test
  void cancelledEvacuationAbortsBeforeWorldOrPairReplacement() throws Exception {
    var guest = guest();
    Object pair = field("portal"), world = field("sharedWorld");
    Listener cancel =
        new Listener() {
          @EventHandler
          public void teleport(PlayerTeleportEvent e) {
            if (e.getPlayer().equals(guest)) e.setCancelled(true);
          }
        };
    fixture.fixture.server.getPluginManager().registerEvents(cancel, plugin);
    try {
      assertTrue(pockets.reset().startsWith("Reset aborted:"));
      assertSame(pair, field("portal"));
      assertEquals(world, field("sharedWorld"));
      assertEquals(fixture.inside, guest.getWorld());
      assertEquals(
          1,
          fixture.fixture.server.getWorlds().stream()
              .filter(w -> w.getName().startsWith("mythic_pocket_"))
              .count());
      assertEquals(7, guest.getInventory().getItem(4).getAmount());
    } finally {
      HandlerList.unregisterAll(cancel);
    }
  }

  @Test
  void offlineReturnAndPocketRespawnEscapeArchivedResetWorldAcrossReloadAndRepeatedResets()
      throws Exception {
    assertTrue(pockets.reset().startsWith("Pocket dimension reset."));
    String first = (String) field("sharedWorld");
    assertTrue(pockets.reset().startsWith("Pocket dimension reset."));
    String second = (String) field("sharedWorld");
    pockets = new PocketDimensions(plugin);
    assertEquals(second, field("sharedWorld"));
    assertNull(field("portal"));
    assertTrue(
        ((Set<?>) field("resetWorlds")).containsAll(List.of(first, fixture.inside.getName())));
    var returning = guest();
    pockets.join(new PlayerJoinEvent(returning, net.kyori.adventure.text.Component.empty()));
    assertEquals(safe.getName(), returning.getWorld().getName());
    assertEquals(7, returning.getInventory().getItem(4).getAmount());
    var event = new PlayerRespawnEvent(returning, new Location(fixture.inside, .5, 64, .5), false);
    pockets.respawn(event);
    assertEquals(safe.getName(), event.getRespawnLocation().getWorld().getName());
  }

  @Test
  void commandRequiresAdminValidSyntaxAndSupportsConsoleAndCompletion() throws Exception {
    var menus = plugin.menus;
    var command = plugin.getCommand("mythics");
    var user = fixture.fixture.player;
    Object pair = field("portal");
    assertFalse(
        menus
            .onTabComplete(user, command, "mythics", new String[] {"reset"})
            .contains("resetdimension"));
    menus.onCommand(user, command, "mythics", new String[] {"resetdimension"});
    assertSame(pair, field("portal"));
    var console = fixture.fixture.server.getConsoleSender();
    assertEquals(
        List.of("resetdimension"),
        menus.onTabComplete(console, command, "mythics", new String[] {"reset"}));
    menus.onCommand(console, command, "mythics", new String[] {"resetdimension", "extra"});
    assertSame(pair, field("portal"));
    menus.onCommand(console, command, "mythics", new String[] {"resetdimension"});
    assertNull(field("portal"));
    assertNotEquals(fixture.inside.getName(), field("sharedWorld"));
  }
}
