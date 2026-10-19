package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.nio.file.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.world.WorldMock;
import org.mockito.MockedStatic;

class PocketResetTest {
  PocketDimensionsTest fixture;
  MythicItemsPlugin plugin;
  PocketDimensions pockets;
  World safe;
  @TempDir Path container;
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
    bukkit.when(Bukkit::getWorldContainer).thenReturn(container.toFile());
    var paths = spy(fixture.fixture.server);
    doReturn(container.resolve("primary")).when(paths).getLevelDirectory();
    bukkit.when(Bukkit::getServer).thenReturn(paths);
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
              WorldCreator creator = inv.getArgument(0);
              Path folder = Files.createDirectories(container.resolve(creator.name()));
              Files.writeString(folder.resolve("level.dat"), "test world");
              WorldMock fresh =
                  new WorldMock(creator) {
                    @Override
                    public java.io.File getWorldFolder() {
                      return folder.toFile();
                    }
                  };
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

  YamlConfiguration saved() {
    return YamlConfiguration.loadConfiguration(
        new java.io.File(plugin.getDataFolder(), "pockets.yml"));
  }

  long loadedPockets() {
    return Bukkit.getWorlds().stream()
        .filter(w -> w.getName().startsWith("mythic_pocket_"))
        .count();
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
  void resetEvacuatesDeletesOldWorldClearsTransientStateAndRetainsArtifact() throws Exception {
    var guest = guest();
    fixture.inside.getBlockAt(9, 64, 9).setType(Material.DIAMOND_BLOCK);
    var a = plugin.store.artifacts.get(fixture.id);
    a.charges = 1;
    a.recharge = plugin.store.gameTick;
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
    assertNull(Bukkit.getWorld(fixture.inside.getName()));
    assertSame(a, plugin.store.artifacts.get(fixture.id));
    assertEquals(1, a.charges);
    assertEquals(recharge, a.recharge);
    assertEquals(3, guest.getPotionEffect(PotionEffectType.REGENERATION).getAmplifier());
    World fresh = Bukkit.getWorld((String) field("sharedWorld"));
    assertEquals(64, fresh.getWorldBorder().getSize());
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
  void offlineReturnAndPocketRespawnEscapeInactiveWorldWithoutHistory() throws Exception {
    assertTrue(pockets.reset().startsWith("Pocket dimension reset."));
    String first = (String) field("sharedWorld");
    assertTrue(pockets.reset().startsWith("Pocket dimension reset."));
    String second = (String) field("sharedWorld");
    assertFalse(Files.exists(container.resolve(first)));
    assertEquals(1, loadedPockets());
    pockets = new PocketDimensions(plugin);
    assertEquals(second, field("sharedWorld"));
    assertNull(field("portal"));
    assertNull(Bukkit.getWorld(first));
    assertNull(Bukkit.getWorld(fixture.inside.getName()));
    assertFalse(saved().contains("archives"));
    assertFalse(saved().contains("reset-worlds"));
    assertFalse(saved().contains("worlds"));
    fixture.fixture.server.addWorld((WorldMock) fixture.inside);
    var returning = guest();
    pockets.join(new PlayerJoinEvent(returning, net.kyori.adventure.text.Component.empty()));
    assertEquals(safe.getName(), returning.getWorld().getName());
    assertEquals(7, returning.getInventory().getItem(4).getAmount());
    var event = new PlayerRespawnEvent(returning, new Location(fixture.inside, .5, 64, .5), false);
    pockets.respawn(event);
    assertEquals(safe.getName(), event.getRespawnLocation().getWorld().getName());
  }

  @Test
  void migrationDeletesExistingLegacyFoldersWithoutCreatingMissingWorlds() throws Exception {
    Path old = Files.createDirectories(container.resolve("mythic_pocket_old/region"));
    Path dimension =
        Files.createDirectories(
            container.resolve("primary/dimensions/minecraft/mythic_pocket_old/entities"));
    Files.writeString(dimension.resolve("r.0.0.mca"), "old entities");
    Files.writeString(old.resolve("r.0.0.mca"), "old terrain");
    var y = saved();
    y.set(
        "archives",
        List.of("mythic_pocket_old", "mythic_pocket_missing", fixture.inside.getName()));
    y.set("worlds", List.of("mythic_pocket_ancient"));
    y.set("reset-worlds", List.of("mythic_pocket_reset"));
    y.set("occupants." + UUID.randomUUID(), "mythic_pocket_old");
    y.save(new java.io.File(plugin.getDataFolder(), "pockets.yml"));
    pockets = new PocketDimensions(plugin);
    assertFalse(Files.exists(old.getParent()));
    assertFalse(Files.exists(dimension.getParent()));
    assertFalse(Files.exists(container.resolve("mythic_pocket_missing")));
    assertEquals(1, loadedPockets());
    assertTrue(((Map<?, ?>) field("occupants")).isEmpty());
    assertFalse(saved().contains("archives"));
    assertFalse(saved().contains("worlds"));
    assertFalse(saved().contains("reset-worlds"));
    bukkit.verify(() -> Bukkit.createWorld(any(WorldCreator.class)), never());
    pockets = new PocketDimensions(plugin);
    bukkit.verify(() -> Bukkit.createWorld(any(WorldCreator.class)), never());
    assertFalse(Files.exists(container.resolve("mythic_pocket_old")));
  }

  @Test
  void migrationDerivesActiveWorldFromPortalWithoutChoosingAnArchive() throws Exception {
    var y = saved();
    y.set("shared-world", null);
    y.set("archives", List.of("mythic_pocket_missing"));
    y.save(new java.io.File(plugin.getDataFolder(), "pockets.yml"));
    pockets = new PocketDimensions(plugin);
    assertEquals(fixture.inside.getName(), field("sharedWorld"));
    assertNotNull(field("portal"));
    bukkit.verify(() -> Bukkit.createWorld(any(WorldCreator.class)), never());
  }

  @Test
  void missingActiveWorldIsRecreatedAndSavedPortalResolvesToIt() throws Exception {
    String active = (String) field("sharedWorld");
    fixture.fixture.server.removeWorld((WorldMock) fixture.inside);
    pockets = new PocketDimensions(plugin);
    assertEquals(active, field("sharedWorld"));
    assertNotNull(field("portal"));
    assertSame(Bukkit.getWorld(active), ((Location) field("exit")).getWorld());
    assertEquals(1, loadedPockets());
    bukkit.verify(() -> Bukkit.createWorld(any(WorldCreator.class)), times(1));
  }

  @Test
  void unloadFailureAbortsAndRemovesReplacement() throws Exception {
    Object pair = field("portal"), active = field("sharedWorld");
    Listener cancel =
        new Listener() {
          @EventHandler
          public void unload(org.bukkit.event.world.WorldUnloadEvent e) {
            if (e.getWorld() == fixture.inside) e.setCancelled(true);
          }
        };
    fixture.fixture.server.getPluginManager().registerEvents(cancel, plugin);
    assertTrue(pockets.reset().startsWith("Reset aborted:"));
    assertEquals(active, field("sharedWorld"));
    assertSame(pair, field("portal"));
    assertEquals(active, saved().getString("shared-world"));
    assertEquals(1, loadedPockets());
    try (var paths = Files.list(container)) {
      assertEquals(0, paths.count());
    }
  }

  @Test
  void failedSaveRestoresLiveAnchorsAndRemovesReplacement() throws Exception {
    String active = (String) field("sharedWorld");
    Path file = plugin.getDataFolder().toPath().resolve("pockets.yml");
    Path blocker = file.resolveSibling("pockets.yml.tmp");
    Files.createDirectory(blocker);
    Files.writeString(blocker.resolve("block"), "cannot replace this directory");
    assertTrue(pockets.reset().startsWith("Reset aborted:"));
    assertEquals(active, field("sharedWorld"));
    assertNotNull(field("portal"));
    assertEquals(active, saved().getString("shared-world"));
    assertEquals(1, loadedPockets());
    assertSame(Bukkit.getWorld(active), ((Location) field("exit")).getWorld());
    Files.delete(blocker.resolve("block"));
    Files.delete(blocker);
    pockets.save();
    assertTrue(pockets.protectedBlock(fixture.outside.getBlockAt(0, 63, 0)));
    try (var paths = Files.list(container)) {
      assertEquals(List.of(active), paths.map(p -> p.getFileName().toString()).toList());
    }
  }

  @Test
  void replacementCreationFailureLeavesCurrentWorldAndPortal() throws Exception {
    Object pair = field("portal"), active = field("sharedWorld");
    bukkit.when(() -> Bukkit.createWorld(any(WorldCreator.class))).thenReturn(null);
    assertTrue(pockets.reset().startsWith("Reset aborted:"));
    assertSame(pair, field("portal"));
    assertEquals(active, field("sharedWorld"));
    assertEquals(1, loadedPockets());
  }

  @Test
  void deletionFailureReportsFolderAndNeverTracksOrRecreatesIt() throws Exception {
    // A link at the old folder is deliberately rejected, even after the world unloads.
    Path target = Files.createDirectory(container.resolve("external"));
    Files.writeString(target.resolve("keep"), "valuable");
    Path old = container.resolve(fixture.inside.getName());
    Files.createSymbolicLink(old, target);
    String result = pockets.reset();
    assertTrue(result.startsWith("Pocket dimension reset."));
    assertTrue(
        result.contains("Could not delete previous world folders: " + fixture.inside.getName()));
    assertTrue(Files.exists(target.resolve("keep")));
    assertEquals(1, loadedPockets());
    pockets = new PocketDimensions(plugin);
    assertNull(Bukkit.getWorld(fixture.inside.getName()));
    assertFalse(saved().contains("archives"));
  }

  @Test
  void cleanupRejectsTraversalOrdinaryWorldsAndActiveWorldAndDoesNotFollowNestedLinks()
      throws Exception {
    Path target = Files.createDirectory(container.resolve("external"));
    Files.writeString(target.resolve("keep"), "valuable");
    var retire = PocketDimensions.class.getDeclaredMethod("retire", String.class);
    retire.setAccessible(true);
    for (String name :
        List.of(
            "external",
            "mythic_pocket_../external",
            "../external",
            target.toString(),
            fixture.inside.getName())) assertEquals(false, retire.invoke(pockets, name));
    Path old = Files.createDirectory(container.resolve("mythic_pocket_link"));
    Files.createSymbolicLink(old.resolve("external"), target);
    assertEquals(true, retire.invoke(pockets, "mythic_pocket_link"));
    assertFalse(Files.exists(old));
    assertTrue(Files.exists(target.resolve("keep")));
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
