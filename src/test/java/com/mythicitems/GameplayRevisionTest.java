package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.lang.reflect.*;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.PortalCreateEvent;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class GameplayRevisionTest {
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

  Object field(Object target, String name) throws Exception {
    var f = target.getClass().getDeclaredField(name);
    f.setAccessible(true);
    return f.get(target);
  }

  void field(Object target, String name, Object value) throws Exception {
    var f = target.getClass().getDeclaredField(name);
    f.setAccessible(true);
    f.set(target, value);
  }

  Object call(Object target, String name, Class<?>[] types, Object... args) throws Exception {
    var m = target.getClass().getDeclaredMethod(name, types);
    m.setAccessible(true);
    return m.invoke(target, args);
  }

  Object charge(StateStore.Artifact a) throws Exception {
    var input = spy(fixture.player);
    if (a.type == MythicType.REND && fixture.player.isSneaking()) {
      var world = fixture.player.getWorld();
      World inside = fixture.server.getWorld("mythic_pocket_shared");
      if (inside == null) {
        inside =
            new org.mockbukkit.mockbukkit.world.WorldMock(new WorldCreator("mythic_pocket_shared"));
        fixture.server.addWorld((org.mockbukkit.mockbukkit.world.WorldMock) inside);
      }
      for (var w : List.of(world, inside))
        for (int x = -2; x <= 2; x++)
          for (int z = -2; z <= 2; z++) w.getBlockAt(x, 63, z).setType(Material.WHITE_CONCRETE);
      doReturn(
              new org.bukkit.util.RayTraceResult(
                  new Vector(.5, 64, .5),
                  world.getBlockAt(0, 63, 0),
                  org.bukkit.block.BlockFace.UP))
          .when(input)
          .rayTraceBlocks(anyDouble(), any(FluidCollisionMode.class));
    } else doReturn(null).when(input).rayTraceBlocks(anyDouble(), any(FluidCollisionMode.class));
    plugin.abilities.use(
        new PlayerInteractEvent(
            input,
            Action.RIGHT_CLICK_AIR,
            fixture.player.getInventory().getItemInMainHand(),
            null,
            org.bukkit.block.BlockFace.SELF,
            EquipmentSlot.HAND));
    return ((Map<?, ?>) field(plugin.abilities, "charges")).get(fixture.player.getUniqueId());
  }

  void setting(MythicType type, String key, double value) {
    plugin.settings.set(
        type,
        plugin.settings.specs(type).stream()
            .filter(s -> s.key().equals(key))
            .findFirst()
            .orElseThrow(),
        value);
  }

  @Test
  void sculkSpendAndDamageUseTheSameSelectedLevels() throws Exception {
    setting(MythicType.SCULK, "radius-max", 16);
    var a = fixture.grant(MythicType.SCULK);
    a.xp = StateStore.xpAtLevel(100);
    setting(MythicType.SCULK, "charge", 90.0 * a.xp / (20 * (StateStore.xpAtLevel(90) + .1)));
    var c = charge(a);
    // Selected XP is exactly the point equivalent of 90 levels, preserving the existing selection
    // curve.
    field(c, "work", 90d);
    var player = spy(fixture.player);
    doReturn(true).when(player).hasLineOfSight(any(Entity.class));
    var target = spy(player.getWorld().spawn(player.getLocation().add(2, 0, 0), Cow.class));
    var world = spy(player.getWorld());
    doReturn(List.of(target)).when(world).getNearbyLivingEntities(any(Location.class), anyDouble());
    doReturn(world).when(player).getWorld();
    call(plugin.abilities, "blast", new Class<?>[] {Player.class, c.getClass()}, player, c);
    assertEquals(StateStore.xpAtLevel(10), a.xp);
    verify(target).damage(180.0 * (1 - .75 * 2 / 14.9), player);
    assertTrue(a.cooldowns.containsKey("active"));
    assertEquals(a.xp, new StateStore(plugin.getDataFolder().toPath()).artifacts.get(a.id).xp);
  }

  @Test
  void sculkCustomDamageAndFullSpend() throws Exception {
    setting(MythicType.SCULK, "radius-max", 16);
    setting(MythicType.SCULK, "charge", 5);
    setting(MythicType.SCULK, "base-damage", 5);
    setting(MythicType.SCULK, "damage-per-level", .5);
    var a = fixture.grant(MythicType.SCULK);
    a.xp = StateStore.xpAtLevel(20);
    var c = charge(a);
    field(c, "work", 100d);
    var owner = spy(fixture.player);
    doReturn(true).when(owner).hasLineOfSight(any(Entity.class));
    var target = owner.getWorld().spawn(owner.getLocation().add(2, 0, 0), Cow.class);
    call(plugin.abilities, "blast", new Class<?>[] {Player.class, c.getClass()}, owner, c);
    assertEquals(20 - 15 * (1 - .75 * 2 / 7.2), target.getHealth(), .00001);
    assertEquals(0, a.xp);
  }

  @ParameterizedTest
  @EnumSource(MythicType.class)
  void physicalInventoryLookupIncludesStorageAndArmorButNotCursor(MythicType type) {
    var a = fixture.grant(type);
    var stack = fixture.player.getInventory().getItem(0);
    fixture.player.getInventory().clear();
    fixture.player.getInventory().setItem(20, stack);
    assertSame(a, plugin.protection.inventory(fixture.player));
    fixture.player.getInventory().setItem(20, null);
    fixture.player.getInventory().setHelmet(stack);
    assertSame(a, plugin.protection.inventory(fixture.player));
    fixture.player.getInventory().clear();
    fixture.player.setItemOnCursor(stack);
    assertNull(plugin.protection.inventory(fixture.player));
    fixture.player.setItemOnCursor(null);
    fixture.player.getInventory().setItem(20, stack);
    a.holder = UUID.randomUUID();
    assertNull(plugin.protection.inventory(fixture.player));
  }

  @Test
  void storedSculkBanksXpAndHonorsDisabledPassives() {
    var a = fixture.grant(MythicType.SCULK);
    var item = fixture.player.getInventory().getItem(0);
    fixture.player.getInventory().clear();
    fixture.player.getInventory().setItem(20, item);
    var xp = new PlayerExpChangeEvent(fixture.player, 50);
    plugin.abilities.xp(xp);
    assertEquals(50, a.xp);
    assertEquals(0, xp.getAmount());
    setting(MythicType.SCULK, "passives", 0);
    xp = new PlayerExpChangeEvent(fixture.player, 50);
    plugin.abilities.xp(xp);
    assertEquals(50, a.xp);
    assertEquals(50, xp.getAmount());
  }

  @Test
  void storedGuardianAppliesWaterEffectsAndStopsWhenRemoved() throws Exception {
    fixture.grant(MythicType.GUARDIAN);
    fixture.player.getInventory().setItem(20, fixture.player.getInventory().getItem(0));
    fixture.player.getInventory().setItem(0, null);
    var player = spy(fixture.player);
    doReturn(true).when(player).isInWater();
    call(plugin.abilities, "passives", new Class<?>[] {Player.class}, player);
    assertTrue(player.hasPotionEffect(PotionEffectType.DOLPHINS_GRACE));
    assertTrue(player.hasPotionEffect(PotionEffectType.WATER_BREATHING));
    assertEquals(2, player.getPotionEffect(PotionEffectType.STRENGTH).getAmplifier());
    fixture.player.getInventory().clear();
    clearInvocations(player);
    call(plugin.abilities, "passives", new Class<?>[] {Player.class}, player);
    verify(player, never()).addPotionEffect(any(org.bukkit.potion.PotionEffect.class));
  }

  @Test
  void storedDialProtectsFromCreakingsAndRespectsRemovalAndPermission() {
    fixture.grant(MythicType.DIAL);
    fixture.player.getInventory().setItem(20, fixture.player.getInventory().getItem(0));
    fixture.player.getInventory().setItem(0, null);
    var creaking = mock(Creaking.class);
    when(creaking.getPersistentDataContainer())
        .thenReturn(mock(org.bukkit.persistence.PersistentDataContainer.class));
    var event =
        new EntityTargetLivingEntityEvent(
            creaking, fixture.player, EntityTargetEvent.TargetReason.CLOSEST_PLAYER);
    plugin.abilities.target(event);
    assertTrue(event.isCancelled());
    fixture.player.addAttachment(plugin, "mythicitems.use", false);
    event =
        new EntityTargetLivingEntityEvent(
            creaking, fixture.player, EntityTargetEvent.TargetReason.CLOSEST_PLAYER);
    plugin.abilities.target(event);
    assertFalse(event.isCancelled());
    fixture.player.getInventory().clear();
    event =
        new EntityTargetLivingEntityEvent(
            creaking, fixture.player, EntityTargetEvent.TargetReason.CLOSEST_PLAYER);
    plugin.abilities.target(event);
    assertFalse(event.isCancelled());
  }

  @Test
  void storedSculkSuppressesVibrationsAndDarkness() {
    fixture.grant(MythicType.SCULK);
    fixture.player.getInventory().setItem(20, fixture.player.getInventory().getItem(0));
    fixture.player.getInventory().setItem(0, null);
    var vibration = mock(org.bukkit.event.block.BlockReceiveGameEvent.class);
    when(vibration.getEntity()).thenReturn(fixture.player);
    plugin.abilities.vibration(vibration);
    verify(vibration).setCancelled(true);
    var darkness = mock(EntityPotionEffectEvent.class);
    when(darkness.getEntity()).thenReturn(fixture.player);
    when(darkness.getNewEffect())
        .thenReturn(new org.bukkit.potion.PotionEffect(PotionEffectType.DARKNESS, 100, 0));
    when(darkness.getModifiedType()).thenReturn(PotionEffectType.DARKNESS);
    plugin.abilities.potion(darkness);
    verify(darkness).setCancelled(true);
  }

  @Test
  void offhandTotemRevivesAndRefreshesItsChargeLore() {
    var a = fixture.grant(MythicType.TOTEM);
    a.charges = 2;
    fixture.player.getInventory().setItemInOffHand(fixture.player.getInventory().getItem(0));
    fixture.player.getInventory().setItem(0, null);
    var revive = new EntityResurrectEvent(fixture.player, null);
    revive.setCancelled(true);
    plugin.abilities.resurrect(revive);
    assertFalse(revive.isCancelled());
    assertEquals(1, a.charges);
    fixture.server.getScheduler().performOneTick();
    assertTrue(
        fixture.player.getInventory().getItemInOffHand().lore().stream()
            .anyMatch(line -> line.toString().contains("Charges: 1 /")));
  }

  @Test
  void inventoryPassiveDoesNotAllowAnUnheldActive() throws Exception {
    var a = fixture.grant(MythicType.SCULK);
    a.xp = StateStore.xpAtLevel(100);
    fixture.player.getInventory().setItem(20, fixture.player.getInventory().getItem(0));
    fixture.player.getInventory().setItem(0, new ItemStack(Material.STONE));
    assertNull(charge(a));
  }

  @Test
  void openingRendDamagePreservesProgressWithoutCooldown() throws Exception {
    var a = fixture.grant(MythicType.REND);
    fixture.player.setSneaking(true);
    var c = charge(a);
    assertNotNull(c);
    field(c, "work", 150d);
    var damage = mock(EntityDamageEvent.class);
    when(damage.getEntity()).thenReturn(fixture.player);
    when(damage.getFinalDamage()).thenReturn(1d);
    plugin.abilities.damaged(damage);
    assertSame(
        c, ((Map<?, ?>) field(plugin.abilities, "charges")).get(fixture.player.getUniqueId()));
    assertEquals(150d, field(c, "work"));
    assertFalse((boolean) field(c, "suspended"));
    assertTrue(a.cooldowns.isEmpty());
    assertEquals(0, plugin.pockets.creationRemaining());
  }

  @Test
  void zeroDamageDoesNotInterruptOpening() throws Exception {
    var a = fixture.grant(MythicType.REND);
    fixture.player.setSneaking(true);
    var c = charge(a);
    var damage = mock(EntityDamageEvent.class);
    when(damage.getEntity()).thenReturn(fixture.player);
    plugin.abilities.damaged(damage);
    assertSame(
        c, ((Map<?, ?>) field(plugin.abilities, "charges")).get(fixture.player.getUniqueId()));
  }

  @Test
  void nonOperatorsSeeOnlyObfuscatedCatalogEvenWithAdminPermission() {
    fixture.player.addAttachment(plugin, "mythicitems.admin", true);
    plugin.menus.open(fixture.player, MythicType.SCULK, true, 0);
    var inv = fixture.player.getOpenInventory().getTopInventory();
    assertEquals(27, inv.getSize());
    assertNull(inv.getItem(22));
    assertFalse(
        Arrays.stream(inv.getContents())
            .filter(Objects::nonNull)
            .anyMatch(i -> Items.type(i).child()));
    var sculk = inv.getItem(11);
    assertTrue(
        sculk.lore().stream()
            .anyMatch(l -> l.decoration(TextDecoration.OBFUSCATED) == TextDecoration.State.TRUE));
    assertFalse(sculk.lore().toString().contains("Sonorous Detonation"));
    var click =
        new InventoryClickEvent(
            fixture.player.getOpenInventory(),
            InventoryType.SlotType.CONTAINER,
            11,
            ClickType.LEFT,
            InventoryAction.PICKUP_ALL);
    plugin.menus.click(click);
    fixture.server.getScheduler().performOneTick();
    assertEquals(27, fixture.player.getOpenInventory().getTopInventory().getSize());
    assertTrue(click.isCancelled());
  }

  @Test
  void operatorPreviewAndRealItemRemainDescriptive() {
    fixture.player.setOp(true);
    plugin.menus.open(fixture.player, null, true, 0);
    assertEquals(
        MythicType.WITHERED,
        Items.type(fixture.player.getOpenInventory().getTopInventory().getItem(7)));
    assertNotNull(fixture.player.getOpenInventory().getTopInventory().getItem(22));
    assertTrue(
        plugin
            .items
            .preview(MythicType.SCULK, fixture.player)
            .lore()
            .toString()
            .contains("Sonorous Detonation"));
    fixture.player.setOp(false);
    assertTrue(
        plugin
            .items
            .make(fixture.grant(MythicType.SCULK))
            .lore()
            .toString()
            .contains("Sonorous Detonation"));
  }

  @Test
  void revokedOperatorCannotUseOldSettingsView() {
    fixture.player.setOp(true);
    plugin.menus.open(fixture.player, MythicType.GUARDIAN, true, 0);
    double before = plugin.settings.value(MythicType.GUARDIAN, "damage");
    fixture.player.setOp(false);
    plugin.menus.click(
        new InventoryClickEvent(
            fixture.player.getOpenInventory(),
            InventoryType.SlotType.CONTAINER,
            30,
            ClickType.LEFT,
            InventoryAction.PICKUP_ALL));
    fixture.server.getScheduler().performOneTick();
    assertEquals(before, plugin.settings.value(MythicType.GUARDIAN, "damage"));
    assertEquals(27, fixture.player.getOpenInventory().getTopInventory().getSize());
  }

  @Test
  void ownedRecipePreviewDoesNotChangeStoredOrCraftedLore() {
    var owner = plugin.crafts.registry().owner("mythic_sculk");
    var preview = owner.preview(fixture.player);
    assertTrue(
        preview.lore().stream()
            .anyMatch(l -> l.decoration(TextDecoration.OBFUSCATED) == TextDecoration.State.TRUE));
    assertTrue(owner.preview().lore().toString().contains("Sonorous Detonation"));
    assertTrue(
        plugin
            .crafts
            .registry()
            .byId("mythic_sculk")
            .result()
            .lore()
            .toString()
            .contains("Sonorous Detonation"));
    assertTrue(owner.create(fixture.player).lore().toString().contains("Sonorous Detonation"));
    plugin.crafts.openRecipe(fixture.player, "mythic_sculk");
    var result =
        Arrays.stream(fixture.player.getOpenInventory().getTopInventory().getContents())
            .filter(Objects::nonNull)
            .filter(i -> Items.type(i) == MythicType.SCULK)
            .findFirst()
            .orElseThrow();
    assertFalse(result.lore().toString().contains("Sonorous Detonation"));
  }

  @Test
  void dialGlintRefreshesExistingItems() {
    var a = fixture.grant(MythicType.DIAL);
    var item = fixture.player.getInventory().getItem(0);
    item.editMeta(meta -> meta.setEnchantmentGlintOverride(false));
    plugin.items.refresh(item);
    assertEquals(Boolean.TRUE, item.getItemMeta().getEnchantmentGlintOverride());
    assertEquals(
        Boolean.TRUE,
        plugin.items.preview(MythicType.DIAL).getItemMeta().getEnchantmentGlintOverride());
    assertEquals(
        Boolean.TRUE,
        plugin
            .items
            .preview(MythicType.DIAL, fixture.player)
            .getItemMeta()
            .getEnchantmentGlintOverride());
  }

  @Test
  void fullInventoryBlazingCraftDropsExactlyTheOriginalOffhand() {
    for (int i = 0; i < 36; i++)
      fixture.player.getInventory().setItem(i, new ItemStack(Material.STONE, 64));
    var original = new ItemStack(Material.DIAMOND, 7);
    original.editMeta(
        meta -> {
          meta.displayName(Component.text("Precious"));
          meta.getPersistentDataContainer()
              .set(new NamespacedKey("test", "identity"), PersistentDataType.STRING, "original");
        });
    fixture.player.getInventory().setItemInOffHand(original.clone());
    var recipe = plugin.crafts.registry().byId("mythic_blazing");
    for (var ingredient : recipe.ingredients())
      ingredient.setRemainder(new ItemStack(Material.GOLD_NUGGET));
    var matrix = new ItemStack[9];
    for (int i = 0; i < 9; i++) matrix[i] = recipe.ingredient(i).sample().clone();
    var inventory = mock(CraftingInventory.class);
    when(inventory.getMatrix()).thenReturn(matrix);
    var event = mock(CraftItemEvent.class);
    when(event.getInventory()).thenReturn(inventory);
    when(event.getRecipe())
        .thenReturn(
            new ShapedRecipe(recipe.managedKey(plugin.crafts), recipe.result())
                .shape("ABA", "BCB", "ABA")
                .setIngredient('A', MythicType.BLAZING.corner)
                .setIngredient('B', MythicType.BLAZING.edge)
                .setIngredient('C', MythicType.BLAZING.center));
    when(event.getWhoClicked()).thenReturn(fixture.player);
    when(event.getAction()).thenReturn(InventoryAction.PICKUP_ALL);
    when(event.getCursor()).thenReturn(new ItemStack(Material.AIR));
    new com.bountysmp.configurablecrafts.crafting.CraftingListener(
            plugin.crafts,
            plugin.crafts.registry(),
            new com.bountysmp.configurablecrafts.crafting.CraftLimitTracker(
                null, new java.io.File(plugin.getDataFolder(), "offhand-test.yml")))
        .onOwnedCraft(event);
    assertEquals(MythicType.BLAZING, Items.type(fixture.player.getInventory().getItemInOffHand()));
    var drops =
        fixture.player.getWorld().getEntitiesByClass(Item.class).stream()
            .filter(i -> i.getItemStack().isSimilar(original))
            .toList();
    assertEquals(1, drops.size());
    assertEquals(original, drops.getFirst().getItemStack());
    plugin.protection.tick();
    assertEquals(
        1,
        fixture.player.getWorld().getEntitiesByClass(Item.class).stream()
            .filter(i -> i.getItemStack().isSimilar(original))
            .count());
  }

  @Test
  void netherPortalsAreBlockedInPocketWorldsOnly() throws Exception {
    var pocket = fixture.server.addSimpleWorld("mythic_pocket_legacy");
    var archive = fixture.server.addSimpleWorld("mythic_pocket_retired");
    for (World world : List.of(pocket, archive)) {
      var create =
          new PortalCreateEvent(
              List.of(), world, fixture.player, PortalCreateEvent.CreateReason.FIRE);
      plugin.pockets.netherPortalCreated(create);
      assertTrue(create.isCancelled());
      var travel = mock(PlayerPortalEvent.class);
      when(travel.getFrom()).thenReturn(new Location(world, 0, 64, 0));
      when(travel.getCause()).thenReturn(PlayerTeleportEvent.TeleportCause.NETHER_PORTAL);
      plugin.pockets.netherPortalTravel(travel);
      verify(travel).setCancelled(true);
    }
    var normal =
        new PortalCreateEvent(
            List.of(),
            fixture.player.getWorld(),
            fixture.player,
            PortalCreateEvent.CreateReason.FIRE);
    plugin.pockets.netherPortalCreated(normal);
    assertFalse(normal.isCancelled());
  }

  @SuppressWarnings("unchecked")
  Map<UUID, Object> launches() throws Exception {
    return (Map<UUID, Object>) field(plugin.pockets, "launches");
  }

  void queueLaunch() throws Exception {
    var cls = Class.forName("com.mythicitems.PocketDimensions$Launch");
    var constructor = cls.getDeclaredConstructor(UUID.class, Vector.class);
    constructor.setAccessible(true);
    launches()
        .put(
            fixture.player.getUniqueId(),
            constructor.newInstance(fixture.player.getWorld().getUID(), new Vector(.35, .6, 0)));
  }

  @Test
  void portalLaunchWaitsForReadinessAndAppliesOnce() throws Exception {
    var bridge = mock(NativeBridge.class, CALLS_REAL_METHODS);
    plugin.nativeBridge = bridge;
    when(bridge.portalLaunchReady(fixture.player)).thenReturn(false);
    queueLaunch();
    for (int i = 0; i < 40; i++) plugin.pockets.tick();
    verify(bridge, never()).portalLaunch(any(), any());
    assertEquals(1, launches().size());
    when(bridge.portalLaunchReady(fixture.player)).thenReturn(true);
    plugin.pockets.tick();
    plugin.pockets.tick();
    verify(bridge, times(1)).portalLaunch(eq(fixture.player), eq(new Vector(.35, .6, 0)));
    assertTrue(launches().isEmpty());
    assertEquals(.6, fixture.player.getVelocity().getY());
  }

  @Test
  void unrelatedTeleportAndLogoutDiscardQueuedLaunch() throws Exception {
    queueLaunch();
    plugin.pockets.teleported(
        new PlayerTeleportEvent(
            fixture.player,
            fixture.player.getLocation(),
            fixture.player.getLocation().add(2, 0, 0)));
    assertTrue(launches().isEmpty());
    queueLaunch();
    plugin.pockets.quit(new PlayerQuitEvent(fixture.player, Component.empty()));
    assertTrue(launches().isEmpty());
  }
}
