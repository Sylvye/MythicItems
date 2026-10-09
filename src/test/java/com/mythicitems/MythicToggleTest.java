package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.bountysmp.configurablecrafts.model.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class MythicToggleTest {
  GameplayTest f;

  @BeforeEach
  void setup() {
    f = new GameplayTest();
    f.setup();
  }

  @AfterEach
  void cleanup() {
    f.cleanup();
  }

  void click(int slot, ClickType click) {
    f.plugin.menus.click(
        new InventoryClickEvent(
            f.player.getOpenInventory(),
            InventoryType.SlotType.CONTAINER,
            slot,
            click,
            InventoryAction.PICKUP_ALL));
  }

  @ParameterizedTest
  @EnumSource(
      value = MythicType.class,
      names = {"WITHERED", "NEPHILIM"},
      mode = EnumSource.Mode.EXCLUDE)
  void allTypesRecoverAndKeepEditsWhenToggled(MythicType type) {
    assertTrue(f.plugin.settings.on(type, "enabled"));
    var artifact = f.grant(type);
    var old = f.plugin.items.make(artifact);
    if (type.heart()) f.plugin.protection.bind(f.player, artifact);
    if (!type.child()) {
      String id = "mythic_" + type.key;
      var owner = f.plugin.crafts.registry().owner(id);
      assertNull(f.plugin.crafts.consumeOwnedAllowance(id, owner, f.player.getUniqueId()));
      f.plugin.store.crafted.add(type);
      var recipe = f.plugin.crafts.registry().byId(id).copy();
      recipe.setIngredient(0, IngredientSpec.fromSample(new ItemStack(Material.DIAMOND_BLOCK)));
      f.plugin.crafts.registry().upsert(recipe);
    }
    f.plugin.setEnabled(type, false);
    assertFalse(f.plugin.settings.on(type, "enabled"));
    assertFalse(f.plugin.store.artifacts.containsKey(artifact.id));
    assertFalse(f.plugin.store.crafted.contains(type));
    assertNull(f.plugin.protection.bound(f.player));
    assertNull(f.plugin.items.state(old));
    assertTrue(
        Arrays.stream(f.player.getInventory().getContents()).noneMatch(i -> Items.type(i) == type));
    if (!type.child()) {
      var recipe = f.plugin.crafts.registry().byId("mythic_" + type.key);
      assertFalse(recipe.enabled());
      assertNull(Bukkit.getRecipe(recipe.managedKey(f.plugin.crafts)));
      assertFalse(f.player.hasDiscoveredRecipe(recipe.managedKey(f.plugin.crafts)));
    }
    f.plugin.setEnabled(type, true);
    assertTrue(f.plugin.store.artifacts.isEmpty(), "reenabling must not recreate identities");
    if (!type.child()) {
      var recipe = f.plugin.crafts.registry().byId("mythic_" + type.key);
      assertTrue(recipe.enabled());
      assertNotNull(Bukkit.getRecipe(recipe.managedKey(f.plugin.crafts)));
      assertEquals(Material.DIAMOND_BLOCK, recipe.ingredient(0).sample().getType());
      assertNull(
          f.plugin.crafts.consumeOwnedAllowance(
              recipe.id(), f.plugin.crafts.registry().owner(recipe.id()), f.player.getUniqueId()));
    }
  }

  @Test
  void catalogRightClickRequiresEditingPermissionAndLeftClickOpensSettings() {
    f.player.setOp(true);
    f.plugin.menus.open(f.player, null, false, 0);
    click(15, ClickType.RIGHT);
    assertTrue(f.plugin.settings.on(MythicType.SERAPH, "enabled"));
    f.server.getScheduler().performOneTick();
    f.plugin.menus.open(f.player, null, true, 0);
    click(15, ClickType.RIGHT);
    assertFalse(f.plugin.settings.on(MythicType.SERAPH, "enabled"));
    assertEquals(27, f.player.getOpenInventory().getTopInventory().getSize());
    click(15, ClickType.LEFT);
    f.server.getScheduler().performOneTick();
    assertEquals(
        MythicType.SERAPH, Items.type(f.player.getOpenInventory().getTopInventory().getItem(4)));
    f.player.setOp(false);
    f.plugin.menus.open(f.player, null, true, 0);
    click(15, ClickType.RIGHT);
    assertFalse(f.plugin.settings.on(MythicType.SERAPH, "enabled"));
  }

  @Test
  void childrenInheritParentAndCannotBeToggled() {
    var parent = f.grant(MythicType.SERAPH);
    f.plugin.protection.bind(f.player, parent);
    var child = f.server.addPlayer();
    f.plugin.protection.curse(child, parent);
    assertThrows(
        IllegalArgumentException.class, () -> f.plugin.setEnabled(MythicType.NEPHILIM, false));
    assertNotNull(f.plugin.protection.bound(child));
    f.plugin.setEnabled(MythicType.SERAPH, false);
    assertNull(f.plugin.protection.bound(child));
    assertNull(f.plugin.protection.bound(f.player));
    assertFalse(f.plugin.settings.on(MythicType.NEPHILIM, "enabled"));
    assertEquals(0, f.plugin.settings.value(MythicType.NEPHILIM, "enabled"));
    f.plugin.resetSettings(MythicType.NEPHILIM);
    assertFalse(f.plugin.settings.on(MythicType.NEPHILIM, "enabled"));
    f.plugin.setEnabled(MythicType.SERAPH, true);
    assertTrue(f.plugin.settings.on(MythicType.NEPHILIM, "enabled"));
    assertEquals(1, f.plugin.settings.value(MythicType.NEPHILIM, "enabled"));
    assertNull(f.plugin.protection.bound(child));
  }

  @Test
  void disabledCatalogEntriesAreHiddenButSettingsRetainThemAndChildrenHaveNoToggle() {
    f.player.setOp(true);
    f.plugin.setEnabled(MythicType.BLAZING, false);
    f.plugin.menus.open(f.player, null, false, 0);
    assertNull(Items.type(f.player.getOpenInventory().getTopInventory().getItem(16)));
    assertNull(Items.type(f.player.getOpenInventory().getTopInventory().getItem(7)));
    click(16, ClickType.LEFT);
    f.server.getScheduler().performOneTick();
    assertEquals(27, f.player.getOpenInventory().getTopInventory().getSize());
    f.plugin.menus.open(f.player, null, true, 0);
    assertEquals(
        MythicType.BLAZING, Items.type(f.player.getOpenInventory().getTopInventory().getItem(16)));
    assertEquals(
        MythicType.WITHERED, Items.type(f.player.getOpenInventory().getTopInventory().getItem(7)));
    click(7, ClickType.RIGHT);
    assertFalse(f.plugin.settings.on(MythicType.BLAZING, "enabled"));
    click(7, ClickType.LEFT);
    f.server.getScheduler().performOneTick();
    var names =
        Arrays.stream(f.player.getOpenInventory().getTopInventory().getContents())
            .filter(Objects::nonNull)
            .map(
                i ->
                    net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                        .plainText()
                        .serialize(i.displayName()))
            .toList();
    assertTrue(names.stream().noneMatch(n -> n.startsWith("Enabled:")));
  }

  @Test
  void startupAlignsLegacyChildFlagWithEnabledParent() {
    f.plugin.settings.set(
        MythicType.NEPHILIM,
        f.plugin.settings.specs(MythicType.NEPHILIM).stream()
            .filter(s -> s.key().equals("enabled"))
            .findFirst()
            .orElseThrow(),
        0);
    f.plugin.settings.save();
    f.server.getScheduler().cancelTasks(f.plugin);
    f.plugin.onDisable();
    f.plugin.onEnable();
    assertTrue(f.plugin.settings.on(MythicType.NEPHILIM, "enabled"));
    assertEquals(1, f.plugin.settings.value(MythicType.NEPHILIM, "enabled"));
  }

  @Test
  void configurableCraftsToggleAndEditorSavesUseSameMythicState() throws Exception {
    var a = f.grant(MythicType.SCULK);
    var registry = f.plugin.crafts.registry();
    registry.setEnabled("mythic_sculk", false);
    assertFalse(f.plugin.settings.on(MythicType.SCULK, "enabled"));
    assertFalse(f.plugin.store.artifacts.containsKey(a.id));
    var edited = registry.byId("mythic_sculk").copy();
    edited.setEnabled(true);
    registry.upsert(edited);
    assertTrue(f.plugin.settings.on(MythicType.SCULK, "enabled"));
    assertNotNull(
        Bukkit.getRecipe(registry.byId("mythic_sculk").managedKey(f.plugin.crafts)),
        "CC reenable must register immediately after the owner callback");
    f.plugin.settings.set(
        MythicType.SCULK,
        f.plugin.settings.specs(MythicType.SCULK).stream()
            .filter(s -> s.key().equals("cooldown"))
            .findFirst()
            .orElseThrow(),
        27);
    registry.setEnabled("mythic_sculk", false);
    assertEquals(27, f.plugin.settings.value(MythicType.SCULK, "cooldown"));
    f.plugin.resetSettings(MythicType.SCULK);
    assertTrue(registry.byId("mythic_sculk").enabled());
  }

  @Test
  void startupPreservesLegacyRecipeDisableAndRecoversRemainingIdentities() {
    var a = f.grant(MythicType.SERAPH);
    f.plugin.protection.bind(f.player, a);
    // Simulate the pre-migration independent recipe flag without the new callback.
    f.plugin.crafts.registry().byId("mythic_seraph").setEnabled(false);
    f.plugin.crafts.registry().save();
    f.plugin.store.save();
    f.server.getScheduler().cancelTasks(f.plugin);
    org.bukkit.event.HandlerList.unregisterAll(f.plugin);
    f.plugin.onDisable();
    f.plugin.onEnable();
    assertFalse(f.plugin.settings.on(MythicType.SERAPH, "enabled"));
    assertFalse(f.plugin.crafts.registry().byId("mythic_seraph").enabled());
    assertFalse(f.plugin.store.artifacts.containsKey(a.id));
    assertNull(f.plugin.protection.bound(f.player));
  }

  @Test
  void failedSettingsSaveStillBlocksAcquisitionAndRecoversTheItem() {
    var a = f.grant(MythicType.SCULK);
    var original = f.plugin.settings;
    f.plugin.settings = spy(original);
    doThrow(new IllegalStateException("test settings persistence failure"))
        .when(f.plugin.settings)
        .save();
    try {
      assertThrows(IllegalStateException.class, () -> f.plugin.setEnabled(MythicType.SCULK, false));
      assertFalse(f.plugin.settings.on(MythicType.SCULK, "enabled"));
      assertFalse(f.plugin.crafts.registry().byId("mythic_sculk").enabled());
      assertFalse(f.plugin.store.artifacts.containsKey(a.id));
    } finally {
      f.plugin.settings = original;
    }
    original.save();
    f.plugin.setEnabled(MythicType.SCULK, true);
    assertTrue(f.plugin.crafts.registry().byId("mythic_sculk").enabled());
  }

  @Test
  void failedRecipePersistenceCannotEnableMythicOrGrantItsItem() throws Exception {
    f.plugin.setEnabled(MythicType.SERAPH, false);
    var file = new java.io.File(f.plugin.crafts.getDataFolder(), "recipes.yml").toPath();
    var backup = java.nio.file.Files.readAllBytes(file);
    java.nio.file.Files.delete(file);
    java.nio.file.Files.createDirectory(file);
    try {
      assertThrows(IllegalStateException.class, () -> f.plugin.setEnabled(MythicType.SERAPH, true));
      assertFalse(f.plugin.settings.on(MythicType.SERAPH, "enabled"));
      assertFalse(f.plugin.crafts.registry().byId("mythic_seraph").enabled());
      assertFalse(f.plugin.crafts.registry().owner("mythic_seraph").available());
    } finally {
      java.nio.file.Files.delete(file);
      java.nio.file.Files.write(file, backup);
    }
    f.plugin.setEnabled(MythicType.SERAPH, true);
    assertTrue(f.plugin.crafts.registry().byId("mythic_seraph").enabled());
  }

  @Test
  void failedRecoveryStaysDisabledAndCanBeRetriedBeforeEnabling() {
    var a = f.grant(MythicType.REND);
    var real = f.plugin.protection;
    f.plugin.protection = spy(real);
    doThrow(new IllegalStateException("test recovery failure"))
        .when(f.plugin.protection)
        .recover(MythicType.REND);
    assertThrows(IllegalStateException.class, () -> f.plugin.setEnabled(MythicType.REND, false));
    assertFalse(f.plugin.settings.on(MythicType.REND, "enabled"));
    assertFalse(f.plugin.crafts.registry().byId("mythic_rend").enabled());
    assertTrue(f.plugin.store.artifacts.containsKey(a.id));
    assertThrows(IllegalStateException.class, () -> f.plugin.setEnabled(MythicType.REND, true));
    assertFalse(f.plugin.settings.on(MythicType.REND, "enabled"));
    assertThrows(
        IllegalStateException.class,
        () -> f.plugin.crafts.registry().setEnabled("mythic_rend", true));
    assertFalse(f.plugin.crafts.registry().byId("mythic_rend").enabled());
    f.plugin.protection = real;
    f.plugin.setEnabled(MythicType.REND, true);
    assertFalse(f.plugin.store.artifacts.containsKey(a.id));
    assertTrue(f.plugin.crafts.registry().byId("mythic_rend").enabled());
  }
}
