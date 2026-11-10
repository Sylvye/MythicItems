package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.BlockFace;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.potion.*;
import org.junit.jupiter.api.*;
import org.mockito.Mockito;

class RevisionTest {
  GameplayTest fixture;
  MythicItemsPlugin plugin;
  org.mockbukkit.mockbukkit.entity.PlayerMock player;

  @BeforeEach
  void setup() {
    fixture = new GameplayTest();
    fixture.setup();
    plugin = fixture.plugin;
    player = fixture.player;
  }

  @AfterEach
  void cleanup() {
    fixture.cleanup();
  }

  private PlayerInteractEvent use(MythicType type, boolean sneak) {
    fixture.grant(type);
    player.setSneaking(sneak);
    var event =
        new PlayerInteractEvent(
            player,
            Action.RIGHT_CLICK_AIR,
            player.getInventory().getItemInMainHand(),
            null,
            BlockFace.SELF,
            EquipmentSlot.HAND);
    plugin.abilities.use(event);
    return event;
  }

  private Map<UUID, Object> charges() throws Exception {
    var field = Abilities.class.getDeclaredField("charges");
    field.setAccessible(true);
    return (Map<UUID, Object>) field.get(plugin.abilities);
  }

  private void damage() {
    var event = Mockito.mock(EntityDamageEvent.class);
    Mockito.when(event.getEntity()).thenReturn(player);
    Mockito.when(event.getFinalDamage()).thenReturn(2.0);
    plugin.abilities.damaged(event);
  }

  @Test
  void fastSettingsClicksKeepSameInventoryAndCharge() throws Exception {
    use(MythicType.GUARDIAN, true);
    player.setOp(true);
    plugin.menus.open(player, MythicType.GUARDIAN, true, 0);
    Inventory original = player.getOpenInventory().getTopInventory();
    Object charge = charges().get(player.getUniqueId());
    for (int i = 0; i < 20; i++)
      plugin.menus.click(
          new InventoryClickEvent(
              player.getOpenInventory(),
              InventoryType.SlotType.CONTAINER,
              30,
              ClickType.LEFT,
              InventoryAction.PICKUP_ALL));
    assertSame(original, player.getOpenInventory().getTopInventory());
    assertSame(charge, charges().get(player.getUniqueId()));
    assertEquals(25, plugin.settings.value(MythicType.GUARDIAN, "damage"));
    plugin.settings.save();
    var restored = new Settings(plugin.getDataFolder().toPath());
    assertEquals(25, restored.value(MythicType.GUARDIAN, "damage"));
    restored.close();
  }

  @Test
  void previewRefreshDoesNotReplaceNativeRecipe() {
    var key = new NamespacedKey("configurablecrafts", "recipe/mythic_guardian");
    var before = fixture.server.getRecipe(key);
    var spec =
        plugin.settings.specs(MythicType.GUARDIAN).stream()
            .filter(s -> s.key().equals("charge"))
            .findFirst()
            .orElseThrow();
    plugin.settings.set(MythicType.GUARDIAN, spec, 4);
    plugin.refreshAll();
    assertSame(before, fixture.server.getRecipe(key));
    String lore =
        plugin.crafts.registry().byId("mythic_guardian").result().getItemMeta().lore().toString();
    assertTrue(lore.contains("Charge 4s"));
  }

  @Test
  void oldPlayerDeliverySyntaxDoesNotDeleteAnything() {
    var artifact = fixture.grant(MythicType.SCULK);
    plugin.menus.onCommand(
        fixture.server.getConsoleSender(),
        plugin.getCommand("mythics"),
        "mythics",
        new String[] {"recover", "sculk", player.getName()});
    assertSame(artifact, plugin.protection.carried(player));
  }

  @Test
  void recoveryCompletesTypesOnlyIncludingChild() {
    var console = fixture.server.getConsoleSender();
    var cmd = plugin.getCommand("mythics");
    assertEquals(
        List.of("sculk", "seraph"),
        plugin.menus.onTabComplete(console, cmd, "mythics", new String[] {"recover", "s"}));
    assertEquals(
        List.of("withered"),
        plugin.menus.onTabComplete(console, cmd, "mythics", new String[] {"recover", "w"}));
    assertEquals(
        List.of(),
        plugin.menus.onTabComplete(console, cmd, "mythics", new String[] {"recover", "sculk", ""}));
    assertFalse(
        plugin.menus.onTabComplete(console, cmd, "mythics", new String[] {""}).contains("purge"));
  }

  @Test
  void sculkUsesOnlyStagedFeatureOutput() {
    var world = player.getWorld();
    var origin = player.getLocation().clone();
    for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) world.loadChunk(x, z);
    world
        .getBlockAt(origin.getBlockX(), origin.getBlockY() - 1, origin.getBlockZ())
        .setType(Material.STONE);
    var target = origin.clone().add(1, -1, 0);
    target.getBlock().setType(Material.STONE);
    var feature = org.mockito.Mockito.mock(NativeBridge.class);
    org.mockito.Mockito.when(
            feature.feature(
                org.mockito.ArgumentMatchers.eq("minecraft:sculk_patch_deep_dark"),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyDouble(),
                org.mockito.ArgumentMatchers.anyLong()))
        .thenReturn(Map.of(target, Material.SCULK.createBlockData()));
    plugin.nativeBridge = feature;
    plugin.abilities.terrain.sculk(origin, 5, 1);
    for (int i = 0; i < 20; i++) plugin.abilities.terrain.tick();
    assertEquals(
        Material.STONE,
        world.getBlockAt(origin.getBlockX(), origin.getBlockY() - 1, origin.getBlockZ()).getType());
    assertEquals(Material.SCULK, target.getBlock().getType());
    org.mockito.Mockito.verify(feature, org.mockito.Mockito.atLeastOnce())
        .feature(
            org.mockito.ArgumentMatchers.eq("minecraft:sculk_patch_deep_dark"),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.anyDouble(),
            org.mockito.ArgumentMatchers.anyLong());
  }

  @Test
  void recoverInvalidatesCopiesAndResetsOwnedAllowance() throws Exception {
    var artifact = fixture.grant(MythicType.GUARDIAN);
    var copy = plugin.items.make(artifact);
    plugin.store.crafted.add(artifact.type);
    var trackerField =
        com.bountysmp.configurablecrafts.ConfigurableCraftsPlugin.class.getDeclaredField(
            "craftLimitTracker");
    trackerField.setAccessible(true);
    var tracker =
        (com.bountysmp.configurablecrafts.crafting.CraftLimitTracker)
            trackerField.get(plugin.crafts);
    var recipe = plugin.crafts.registry().byId("mythic_guardian");
    assertNull(tracker.tryConsume(recipe, player.getUniqueId(), 1));
    assertNotNull(tracker.check(recipe, player.getUniqueId(), 1));
    String report = plugin.protection.recover(artifact.type);
    assertNull(plugin.items.state(copy));
    assertNull(plugin.protection.carried(player));
    assertFalse(plugin.store.crafted.contains(artifact.type));
    assertTrue(report.contains("can be crafted again"));
    assertFalse(plugin.store.pendingAllowanceResets.contains(artifact.type));
    var reloaded = new StateStore(plugin.getDataFolder().toPath());
    assertFalse(reloaded.artifacts.containsKey(artifact.id));
    assertNull(tracker.check(recipe, player.getUniqueId(), 1));
  }

  @Test
  void recoveredGroundCopiesCannotReturnAfterRecraft() {
    var old = fixture.grant(MythicType.SCULK);
    var copy = plugin.items.make(old);
    plugin.protection.recover(MythicType.SCULK);
    var current = fixture.grant(MythicType.SCULK);
    var entity = player.getWorld().dropItem(player.getLocation(), copy);
    plugin.protection.auditGround();
    assertFalse(entity.isValid());
    assertSame(current, plugin.protection.carried(player));
    assertNull(plugin.items.state(copy));
    assertFalse(plugin.protection.mayRecover(copy));
  }

  @Test
  void parentPurgeClearsOfflineChildrenAndPreservesOtherTypes() {
    var parent = fixture.grant(MythicType.BLAZING);
    plugin.protection.bind(player, parent);
    UUID victim = UUID.randomUUID();
    var child = plugin.store.create(MythicType.WITHERED);
    child.parent = parent.id;
    child.holder = victim;
    plugin.store.bindings.put(victim, child.id);
    var other = plugin.store.create(MythicType.TOTEM);
    plugin.protection.recover(MythicType.BLAZING);
    assertNull(plugin.protection.bound(player));
    assertFalse(plugin.store.bindings.containsKey(victim));
    assertFalse(plugin.store.artifacts.containsKey(child.id));
    assertTrue(plugin.store.artifacts.containsKey(other.id));
  }

  @Test
  void childPurgeRemovesParentHealthBonusWithoutPurgingParent() {
    var parent = fixture.grant(MythicType.BLAZING);
    plugin.protection.bind(player, parent);
    for (int i = 0; i < 12; i++) {
      UUID victim = UUID.randomUUID();
      var child = plugin.store.create(MythicType.WITHERED);
      child.parent = parent.id;
      child.holder = victim;
      plugin.store.bindings.put(victim, child.id);
    }
    plugin.abilities.refreshInfections();
    assertEquals(40, player.getAttribute(Attribute.MAX_HEALTH).getValue());
    player.setHealth(38);
    plugin.protection.recover(MythicType.WITHERED);
    assertSame(parent, plugin.protection.bound(player));
    assertEquals(20, player.getAttribute(Attribute.MAX_HEALTH).getValue());
    assertEquals(20, player.getHealth());
  }

  @Test
  void guardianSuspendsButOtherChargesContinueOnDamage() throws Exception {
    use(MythicType.GUARDIAN, true);
    damage();
    assertFalse(charges().isEmpty());
    var suspended = charges().get(player.getUniqueId()).getClass().getDeclaredField("suspended");
    suspended.setAccessible(true);
    assertTrue(suspended.getBoolean(charges().get(player.getUniqueId())));
    plugin.abilities.purge(MythicType.GUARDIAN);
    player.getInventory().clear();
    plugin.store.artifacts.clear();
    player.setSneaking(false);
    var sculk = fixture.grant(MythicType.SCULK);
    sculk.xp = 1000;
    plugin.abilities.use(
        new PlayerInteractEvent(
            player,
            Action.RIGHT_CLICK_AIR,
            player.getInventory().getItemInMainHand(),
            null,
            BlockFace.SELF,
            EquipmentSlot.HAND));
    damage();
    assertTrue(charges().containsKey(player.getUniqueId()));
    assertFalse(suspended.getBoolean(charges().get(player.getUniqueId())));
    assertEquals(1000, sculk.xp);
  }

  @Test
  void switchedSculkChargeDecaysWithoutSpendingXp() throws Exception {
    var sculk = fixture.grant(MythicType.SCULK);
    sculk.xp = 1000;
    plugin.abilities.use(
        new PlayerInteractEvent(
            player,
            Action.RIGHT_CLICK_AIR,
            player.getInventory().getItemInMainHand(),
            null,
            BlockFace.SELF,
            EquipmentSlot.HAND));
    Object charge = charges().get(player.getUniqueId());
    var work = charge.getClass().getDeclaredField("work");
    work.setAccessible(true);
    work.setDouble(charge, 80);
    plugin.abilities.switched(new PlayerItemHeldEvent(player, 0, 1));
    player.getInventory().setHeldItemSlot(1);
    for (int i = 0; i < 20; i++) plugin.abilities.tick();
    assertEquals(40, work.getDouble(charge), .001);
    assertEquals(1000, sculk.xp);
    for (int i = 0; i < 20; i++) plugin.abilities.tick();
    assertTrue(charges().isEmpty());
    assertEquals(1000, sculk.xp);
    assertTrue(sculk.cooldowns.isEmpty());
  }

  @Test
  void childHeartLeavesOrdinaryRightClickUntouched() {
    var child = fixture.grant(MythicType.WITHERED);
    plugin.protection.bind(player, child);
    player.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND_SWORD));
    var event =
        new PlayerInteractEvent(
            player,
            Action.RIGHT_CLICK_BLOCK,
            player.getInventory().getItemInMainHand(),
            player.getLocation().getBlock(),
            BlockFace.UP,
            EquipmentSlot.HAND);
    Event.Result block = event.useInteractedBlock(), item = event.useItemInHand();
    plugin.abilities.use(event);
    assertEquals(block, event.useInteractedBlock());
    assertEquals(item, event.useItemInHand());
  }

  @Test
  void darknessIsRejectedForHeldSculk() {
    fixture.grant(MythicType.SCULK);
    var event =
        new EntityPotionEffectEvent(
            player,
            null,
            new PotionEffect(PotionEffectType.DARKNESS, 200, 0),
            null,
            EntityPotionEffectEvent.Cause.PLUGIN,
            EntityPotionEffectEvent.Action.ADDED,
            false);
    plugin.abilities.potion(event);
    assertTrue(event.isCancelled());
  }

  @Test
  void dailyRechargeIncludesSkippedDaysAndIgnoresWorldHopping() {
    World clock = player.getWorld();
    clock.setFullTime(1000);
    var artifact = fixture.grant(MythicType.TOTEM);
    artifact.charges = 0;
    plugin.store.dawn(clock, 3, 1);
    assertEquals(0, artifact.charges);
    clock.setFullTime(24000);
    plugin.store.dawn(clock, 3, 1);
    assertEquals(1, artifact.charges);
    World other = fixture.server.addSimpleWorld("other");
    other.setFullTime(240000);
    plugin.store.dawn(other, 3, 1);
    assertEquals(1, artifact.charges);
    clock.setFullTime(96000);
    plugin.store.dawn(clock, 3, 1);
    assertEquals(3, artifact.charges);
    artifact.charges--;
    plugin.store.dawn(clock, 3, 1);
    assertEquals(2, artifact.charges);
    clock.setFullTime(0);
    plugin.store.dawn(clock, 3, 1);
    assertEquals(2, artifact.charges);
  }

  @Test
  void heldAndPurgedCopiesCannotRecoverThroughItemLock() {
    var artifact = fixture.grant(MythicType.SCULK);
    var stack = plugin.items.make(artifact);
    assertFalse(plugin.locks.registry().mayRecover("mythic_sculk", stack));
    player.getInventory().clear();
    artifact.holder = null;
    assertTrue(plugin.locks.registry().mayRecover("mythic_sculk", stack));
    artifact.revision++;
    assertFalse(plugin.locks.registry().mayRecover("mythic_sculk", stack));
    stack = plugin.items.make(artifact);
    plugin.protection.recover(MythicType.SCULK);
    assertFalse(plugin.locks.registry().mayRecover("mythic_sculk", stack));
  }

  @Test
  void heldCreativeDuplicateOnGroundIsDiscarded() {
    var artifact = fixture.grant(MythicType.GUARDIAN);
    var ground = Mockito.mock(org.bukkit.entity.Item.class);
    Mockito.when(ground.getItemStack()).thenReturn(plugin.items.make(artifact));
    Mockito.when(ground.getUniqueId()).thenReturn(UUID.randomUUID());
    Mockito.when(ground.getPersistentDataContainer())
        .thenReturn(new org.mockbukkit.mockbukkit.persistence.PersistentDataContainerMock());
    var event = new ItemSpawnEvent(ground, player.getLocation());
    plugin.protection.spawn(event);
    assertTrue(event.isCancelled());
    Mockito.verify(ground).remove();
    assertSame(artifact, plugin.protection.carried(player));
  }

  @Test
  void guardianCanMineManufacturedBlocksButNotContainersOrBedrock() {
    var block = player.getWorld().getBlockAt(1, 90, 1);
    block.setType(Material.OAK_PLANKS);
    assertTrue(Terrain.mineable(block));
    block.setType(Material.CHEST);
    assertFalse(Terrain.mineable(block));
    block.setType(Material.BEDROCK);
    assertFalse(Terrain.mineable(block));
    block.setType(Material.END_PORTAL_FRAME);
    assertFalse(Terrain.mineable(block));
  }

  @Test
  void irregularShapeIsSeededAndStaysWithinRadius() {
    boolean changed = false;
    for (int x = -16; x <= 16; x++)
      for (int z = -16; z <= 16; z++) {
        boolean first = Terrain.inside(x, z, 16, 1), second = Terrain.inside(x, z, 16, 25000);
        assertEquals(first, Terrain.inside(x, z, 16, 1));
        if (first) assertTrue(x * x + z * z <= 16 * 16);
        changed |= first != second;
      }
    assertTrue(changed);
  }

  @Test
  void totemUsesHealthBoostInsteadOfCustomAbsorption() {
    fixture.grant(MythicType.TOTEM);
    var event = new EntityResurrectEvent(player, null);
    event.setCancelled(true);
    plugin.abilities.resurrect(event);
    fixture.server.getScheduler().performOneTick();
    assertEquals(4, player.getPotionEffect(PotionEffectType.HEALTH_BOOST).getAmplifier());
    assertFalse(player.hasPotionEffect(PotionEffectType.ABSORPTION));
  }

  @Test
  void cancelledDropKeepsCustodyAndDoesNotRestoreAnotherCopy() {
    var artifact = fixture.grant(MythicType.GUARDIAN);
    var item = Mockito.mock(org.bukkit.entity.Item.class);
    Mockito.when(item.getItemStack()).thenReturn(plugin.items.make(artifact));
    Mockito.when(item.isValid()).thenReturn(false);
    var event = new PlayerDropItemEvent(player, item);
    plugin.protection.dropped(event);
    event.setCancelled(true);
    fixture.server.getScheduler().performOneTick();
    assertEquals(player.getUniqueId(), artifact.holder);
    assertSame(artifact, plugin.protection.carried(player));
    assertEquals(
        1,
        Arrays.stream(player.getInventory().getContents())
            .filter(s -> artifact.id.equals(Items.id(s)))
            .count());
  }

  @Test
  void successfulDropCommitsOnlyAfterEntityExists() {
    var artifact = fixture.grant(MythicType.GUARDIAN);
    var item = Mockito.mock(org.bukkit.entity.Item.class);
    Mockito.when(item.getItemStack()).thenReturn(plugin.items.make(artifact));
    Mockito.when(item.isValid()).thenReturn(true);
    Mockito.when(item.getLocation()).thenReturn(player.getLocation());
    player.getInventory().clear();
    plugin.protection.dropped(new PlayerDropItemEvent(player, item));
    assertEquals(player.getUniqueId(), artifact.holder);
    plugin.protection.tick();
    assertNull(plugin.protection.carried(player));
    fixture.server.getScheduler().performOneTick();
    assertNull(artifact.holder);
    assertNull(plugin.protection.carried(player));
  }

  @Test
  void pickupWithoutDeliveryNeverClaimsCustody() {
    var artifact = fixture.grant(MythicType.GUARDIAN);
    player.getInventory().clear();
    artifact.holder = null;
    var item = Mockito.mock(org.bukkit.entity.Item.class);
    Mockito.when(item.getItemStack()).thenReturn(plugin.items.make(artifact));
    plugin.protection.pickedUp(new EntityPickupItemEvent(player, item, 0));
    fixture.server.getScheduler().performOneTick();
    assertNull(artifact.holder);
    assertNull(plugin.protection.carried(player));
  }

  @Test
  void leavingDuringRageClearsBonusCapacity() {
    fixture.grant(MythicType.TOTEM);
    var event = new EntityResurrectEvent(player, null);
    event.setCancelled(true);
    plugin.abilities.resurrect(event);
    fixture.server.getScheduler().performOneTick();
    assertTrue(player.hasPotionEffect(PotionEffectType.HEALTH_BOOST));
    plugin.abilities.quit(new PlayerQuitEvent(player, net.kyori.adventure.text.Component.empty()));
    assertFalse(player.hasPotionEffect(PotionEffectType.HEALTH_BOOST));
  }

  @Test
  void twoEditorsSeeLiveChangesWithoutReplacingEitherInventory() {
    player.setOp(true);
    var second = fixture.server.addPlayer();
    second.setOp(true);
    plugin.menus.open(player, MythicType.GUARDIAN, true, 0);
    plugin.menus.open(second, MythicType.GUARDIAN, true, 0);
    var firstView = player.getOpenInventory().getTopInventory();
    var secondView = second.getOpenInventory().getTopInventory();
    for (int i = 0; i < 10; i++) {
      plugin.menus.click(
          new InventoryClickEvent(
              player.getOpenInventory(),
              InventoryType.SlotType.CONTAINER,
              30,
              ClickType.LEFT,
              InventoryAction.PICKUP_ALL));
      plugin.menus.click(
          new InventoryClickEvent(
              second.getOpenInventory(),
              InventoryType.SlotType.CONTAINER,
              30,
              ClickType.LEFT,
              InventoryAction.PICKUP_ALL));
    }
    assertSame(firstView, player.getOpenInventory().getTopInventory());
    assertSame(secondView, second.getOpenInventory().getTopInventory());
    assertEquals(firstView.getItem(30), secondView.getItem(30));
    assertEquals(25, plugin.settings.value(MythicType.GUARDIAN, "damage"));
  }

  @Test
  void resumedSculkRetainsStartingBankAndClampsSpendToCurrentBalance() throws Exception {
    var artifact = fixture.grant(MythicType.SCULK);
    artifact.xp = 2000;
    plugin.abilities.use(
        new PlayerInteractEvent(
            player,
            Action.RIGHT_CLICK_AIR,
            player.getInventory().getItemInMainHand(),
            null,
            BlockFace.SELF,
            EquipmentSlot.HAND));
    Object charge = charges().get(player.getUniqueId());
    var work = charge.getClass().getDeclaredField("work");
    work.setAccessible(true);
    work.setDouble(charge, 80);
    plugin.abilities.switched(new PlayerItemHeldEvent(player, 0, 1));
    player.getInventory().setHeldItemSlot(1);
    for (int i = 0; i < 20; i++) plugin.abilities.tick();
    assertEquals(40, work.getDouble(charge));
    player.getInventory().setHeldItemSlot(0);
    plugin.abilities.use(
        new PlayerInteractEvent(
            player,
            Action.RIGHT_CLICK_AIR,
            player.getInventory().getItemInMainHand(),
            null,
            BlockFace.SELF,
            EquipmentSlot.HAND));
    assertSame(charge, charges().get(player.getUniqueId()));
    assertEquals(40, work.getDouble(charge));
    artifact.xp = 300;
    var windup = charge.getClass().getDeclaredField("windupRemaining");
    windup.setAccessible(true);
    assertEquals(20, windup.getLong(charge));
    windup.setLong(charge, 0);
    var blast =
        Abilities.class.getDeclaredMethod(
            "blast", org.bukkit.entity.Player.class, charge.getClass());
    blast.setAccessible(true);
    blast.invoke(plugin.abilities, player, charge);
    assertEquals(0, artifact.xp);
    assertTrue(artifact.cooldowns.containsKey("active"));
  }

  @Test
  void offlineRechargeTrackingAndCurseLineageSurviveRestart() {
    var world = player.getWorld();
    world.setFullTime(1000);
    plugin.store.dawn(world, 3, 1);
    var totem = plugin.store.create(MythicType.TOTEM);
    totem.charges = 0;
    var parent = plugin.store.create(MythicType.BLAZING);
    var child = plugin.store.create(MythicType.WITHERED);
    UUID owner = UUID.randomUUID();
    child.holder = owner;
    plugin.store.bindings.put(owner, child.id);
    plugin.store.save();
    var restored = new StateStore(plugin.getDataFolder().toPath());
    assertEquals(parent.id, restored.artifacts.get(child.id).parent);
    assertEquals(1, restored.infected(parent.id));
    world.setFullTime(72000);
    restored.dawn(world, 3, 1);
    assertEquals(3, restored.artifacts.get(totem.id).charges);
    var again = new StateStore(plugin.getDataFolder().toPath());
    again.dawn(world, 3, 1);
    assertEquals(3, again.artifacts.get(totem.id).charges);
  }
}
