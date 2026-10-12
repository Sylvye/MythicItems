package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.nio.file.*;
import java.util.*;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class GrantTest {
  GameplayTest fixture;
  MythicItemsPlugin plugin;
  CommandSender console;

  @BeforeEach
  void setup() {
    fixture = new GameplayTest();
    fixture.setup();
    plugin = fixture.plugin;
    console = fixture.server.getConsoleSender();
  }

  @AfterEach
  void cleanup() {
    fixture.cleanup();
  }

  void give(CommandSender sender, String player, String type) {
    plugin.menus.onCommand(
        sender, plugin.getCommand("mythics"), "mythics", new String[] {"give", player, type});
  }

  void give(MythicType type) {
    give(console, fixture.player.getName(), type.key);
  }

  @ParameterizedTest
  @EnumSource(
      value = MythicType.class,
      mode = EnumSource.Mode.EXCLUDE,
      names = {"WITHERED", "NEPHILIM"})
  void givesRegisteredPrimaryAndDurablyConsumesBothAllowances(MythicType type) {
    give(type);
    var artifact = plugin.protection.carried(fixture.player);
    assertNotNull(artifact);
    assertEquals(type, artifact.type);
    assertEquals(fixture.player.getUniqueId(), artifact.holder);
    assertTrue(plugin.store.crafted.contains(type));
    var saved = new StateStore(plugin.getDataFolder().toPath());
    assertTrue(saved.crafted.contains(type));
    assertEquals(artifact.holder, saved.artifacts.get(artifact.id).holder);
    String recipe = "mythic_" + type.key;
    assertNotNull(
        plugin.crafts.consumeOwnedAllowance(
            recipe, plugin.crafts.registry().owner(recipe), UUID.randomUUID()));
    if (type.heart())
      assertEquals(artifact.id, Items.id(fixture.player.getInventory().getItemInOffHand()));
  }

  @Test
  void permissionsTypesAndTargetsCannotCreateArtifacts() {
    give(fixture.player, fixture.player.getName(), "guardian");
    give(console, "OfflineRecipient", "guardian");
    give(console, fixture.player.getName(), "withered");
    give(console, fixture.player.getName(), "unknown");
    assertTrue(plugin.store.artifacts.isEmpty());
    assertTrue(plugin.store.crafted.isEmpty());
  }

  @Test
  void existingArtifactsAndSpentAllowancesPreventDuplicateGrants() {
    plugin.store.create(MythicType.GUARDIAN);
    give(MythicType.GUARDIAN);
    assertEquals(1, plugin.store.artifacts.size());
    assertNull(plugin.protection.carried(fixture.player));
    plugin.store.crafted.add(MythicType.DIAL);
    give(MythicType.DIAL);
    assertEquals(1, plugin.store.artifacts.size());
  }

  @Test
  void recipientWithBoundOrStoredCustodyCanReceiveAnotherOrdinaryMythic() {
    var bound = fixture.grant(MythicType.BLAZING);
    plugin.protection.bind(fixture.player, bound);
    give(MythicType.TOTEM);
    assertEquals(2, plugin.store.artifacts.size());
    assertSame(bound, plugin.protection.inventory(fixture.player));
    plugin.protection.recover(MythicType.BLAZING);
    plugin.protection.recover(MythicType.TOTEM);
    var missing = plugin.store.create(MythicType.SCULK);
    missing.holder = fixture.player.getUniqueId();
    give(MythicType.TOTEM);
    assertEquals(2, plugin.store.artifacts.size());
  }

  @Test
  void disabledItemsAndDeadPlayersAreRejected() {
    var spec =
        plugin.settings.specs(MythicType.GUARDIAN).stream()
            .filter(s -> s.key().equals("enabled"))
            .findFirst()
            .orElseThrow();
    plugin.settings.set(MythicType.GUARDIAN, spec, 0);
    give(MythicType.GUARDIAN);
    fixture.player.setHealth(0);
    give(MythicType.DIAL);
    assertTrue(plugin.store.artifacts.isEmpty());
    assertTrue(plugin.store.crafted.isEmpty());
  }

  @Test
  void fullInventoryDoesNotUseAllowanceOrDropDisplacedOffhand() {
    Arrays.fill(fixture.player.getInventory().getStorageContents(), new ItemStack(Material.STONE));
    var full = fixture.player.getInventory().getStorageContents();
    Arrays.fill(full, new ItemStack(Material.STONE));
    fixture.player.getInventory().setStorageContents(full);
    fixture.player.getInventory().setItemInOffHand(new ItemStack(Material.SHIELD));
    give(MythicType.GUARDIAN);
    give(MythicType.BLAZING);
    assertTrue(plugin.store.artifacts.isEmpty());
    assertTrue(plugin.store.crafted.isEmpty());
    assertEquals(Material.SHIELD, fixture.player.getInventory().getItemInOffHand().getType());
    assertTrue(
        fixture.player.getWorld().getEntitiesByClass(org.bukkit.entity.Item.class).isEmpty());
    fixture.player.getInventory().setItemInOffHand(null);
    give(MythicType.BLAZING);
    assertNotNull(plugin.protection.bound(fixture.player));
  }

  @Test
  void heartCanPreserveAnOffhandStackByMergingIntoFullStorage() {
    var storage = fixture.player.getInventory().getStorageContents();
    Arrays.fill(storage, new ItemStack(Material.DIRT, 64));
    storage[0] = new ItemStack(Material.STONE, 63);
    fixture.player.getInventory().setStorageContents(storage);
    fixture.player.getInventory().setItemInOffHand(new ItemStack(Material.STONE));
    give(MythicType.BLAZING);
    assertNotNull(plugin.protection.bound(fixture.player));
    assertEquals(64, fixture.player.getInventory().getItem(0).getAmount());
    assertEquals(Material.STONE, fixture.player.getInventory().getItem(0).getType());
    assertTrue(
        fixture.player.getWorld().getEntitiesByClass(org.bukkit.entity.Item.class).isEmpty());
  }

  @Test
  void heartMovesUnrelatedOffhandIntoStorage() {
    fixture.player.getInventory().setItemInOffHand(new ItemStack(Material.SHIELD));
    give(MythicType.BLAZING);
    assertNotNull(plugin.protection.bound(fixture.player));
    assertTrue(fixture.player.getInventory().contains(Material.SHIELD));
    assertTrue(
        fixture.player.getWorld().getEntitiesByClass(org.bukkit.entity.Item.class).isEmpty());
  }

  @Test
  void failedAllowanceClaimRemovesStagedIdentity() {
    plugin.crafts = spy(plugin.crafts);
    doThrow(new IllegalStateException("disk unavailable"))
        .when(plugin.crafts)
        .consumeOwnedAllowance(anyString(), any(), any());
    give(MythicType.GUARDIAN);
    assertTrue(plugin.store.artifacts.isEmpty());
    assertTrue(plugin.store.crafted.isEmpty());
    assertNull(plugin.protection.carried(fixture.player));
  }

  @Test
  void failureAfterDurableClaimDeliversNothingAndKeepsAllowanceSpent() throws Exception {
    Path state = plugin.getDataFolder().toPath().resolve("state.yml");
    Path backup = state.resolveSibling("state-test-backup.yml");
    plugin.crafts = spy(plugin.crafts);
    doAnswer(
            invocation -> {
              Object result = invocation.callRealMethod();
              Files.move(state, backup);
              Files.createDirectory(state);
              return result;
            })
        .when(plugin.crafts)
        .consumeOwnedAllowance(anyString(), any(), any());
    try {
      give(MythicType.BLAZING);
      assertTrue(plugin.store.artifacts.isEmpty());
      assertTrue(plugin.store.crafted.contains(MythicType.BLAZING));
      assertNull(plugin.protection.bound(fixture.player));
      assertNull(plugin.protection.carried(fixture.player));
    } finally {
      Files.deleteIfExists(state);
      if (Files.exists(backup)) Files.move(backup, state);
    }
  }

  @Test
  void bindingDeliveryFailureRestoresInventoryAndRequiresRecovery() {
    fixture.player.getInventory().setItemInOffHand(new ItemStack(Material.SHIELD));
    plugin.protection = spy(plugin.protection);
    doAnswer(
            invocation -> {
              invocation.callRealMethod();
              throw new IllegalStateException("delivery failed");
            })
        .when(plugin.protection)
        .bind(any(), any());
    give(MythicType.BLAZING);
    assertEquals(Material.SHIELD, fixture.player.getInventory().getItemInOffHand().getType());
    assertFalse(fixture.player.getInventory().contains(Material.PAPER));
    var saved = new StateStore(plugin.getDataFolder().toPath());
    assertTrue(saved.artifacts.isEmpty());
    assertTrue(saved.bindings.isEmpty());
    assertTrue(saved.crafted.contains(MythicType.BLAZING));
    String recipe = "mythic_blazing";
    assertNotNull(
        plugin.crafts.consumeOwnedAllowance(
            recipe, plugin.crafts.registry().owner(recipe), UUID.randomUUID()));
    plugin.protection.recover(MythicType.BLAZING);
    assertNull(
        plugin.crafts.consumeOwnedAllowance(
            recipe, plugin.crafts.registry().owner(recipe), UUID.randomUUID()));
  }

  @Test
  void recoveryRestoresBothAllowancesAndCompletionIsPermissionFiltered() {
    give(MythicType.GUARDIAN);
    plugin.protection.recover(MythicType.GUARDIAN);
    give(MythicType.GUARDIAN);
    assertEquals(1, plugin.store.artifacts.size());
    var command = plugin.getCommand("mythics");
    assertFalse(
        plugin
            .menus
            .onTabComplete(fixture.player, command, "mythics", new String[] {""})
            .contains("give"));
    assertTrue(
        plugin
            .menus
            .onTabComplete(console, command, "mythics", new String[] {"give", ""})
            .contains(fixture.player.getName()));
    assertFalse(
        plugin
            .menus
            .onTabComplete(
                console, command, "mythics", new String[] {"give", fixture.player.getName(), ""})
            .contains("withered"));
  }
}
