package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;

import com.bountysmp.configurablecrafts.ConfigurableCraftsPlugin;
import com.bountysmp.itemlock.ItemLockPlugin;
import io.papermc.paper.ban.BanListType;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.*;
import org.mockbukkit.mockbukkit.*;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

class GameplayTest {
  ServerMock server;
  MythicItemsPlugin plugin;
  PlayerMock player;

  @BeforeEach
  void setup() {
    server =
        MockBukkit.mock(
            new ServerMock() {
              private final org.bukkit.potion.PotionBrewer brewer =
                  org.mockito.Mockito.mock(org.bukkit.potion.PotionBrewer.class);
              private final org.bukkit.inventory.ItemFactory factory =
                  new org.mockbukkit.mockbukkit.inventory.ItemFactoryMock() {
                    @Override
                    public net.kyori.adventure.text.event.HoverEvent<
                            net.kyori.adventure.text.event.HoverEvent.ShowItem>
                        asHoverEvent(
                            ItemStack stack,
                            java.util.function.UnaryOperator<
                                    net.kyori.adventure.text.event.HoverEvent.ShowItem>
                                transform) {
                      return net.kyori.adventure.text.event.HoverEvent.showItem(
                          transform.apply(
                              net.kyori.adventure.text.event.HoverEvent.ShowItem.showItem(
                                  net.kyori.adventure.key.Key.key(
                                      "minecraft",
                                      stack.getType().name().toLowerCase(java.util.Locale.ROOT)),
                                  stack.getAmount())));
                    }
                  };

              @Override
              public org.bukkit.inventory.ItemFactory getItemFactory() {
                return factory;
              }

              @Override
              public org.bukkit.potion.PotionBrewer getPotionBrewer() {
                return brewer;
              }

              @Override
              @SuppressWarnings("unchecked")
              public <B extends BanList<E>, E> B getBanList(BanListType<B> type) {
                if (type.equals(BanListType.PROFILE)) return (B) getPlayerList().getProfileBans();
                return super.getBanList(type);
              }
            });
    MockBukkit.load(ConfigurableCraftsPlugin.class);
    MockBukkit.load(ItemLockPlugin.class);
    plugin = MockBukkit.load(MythicItemsPlugin.class);
    player = server.addPlayer();
    assertTrue(plugin.isEnabled());
  }

  @AfterEach
  void cleanup() {
    MockBukkit.unmock();
  }

  StateStore.Artifact grant(MythicType t) {
    var a = plugin.store.create(t);
    a.holder = player.getUniqueId();
    player.getInventory().setItem(0, plugin.items.make(a));
    return a;
  }

  static PlayerDeathEvent deathEvent(Player player, ItemStack... drops) {
    return new PlayerDeathEvent(player, DamageSource.builder(DamageType.GENERIC).build(),
        new ArrayList<>(List.of(drops)), 0, Component.text("test death"), false);
  }

  static void die(Player player) {
    player.getServer().getPluginManager().callEvent(deathEvent(player));
  }

  @Test
  void heartBindingSurvivesClearAndRejectsSwap() {
    var a = grant(MythicType.BLAZING);
    plugin.protection.bind(player, a);
    assertEquals(a.id, Items.id(player.getInventory().getItemInOffHand()));
    player.getInventory().clear();
    plugin.protection.tick();
    assertEquals(a.id, Items.id(player.getInventory().getItemInOffHand()));
    var swap =
        new PlayerSwapHandItemsEvent(
            player, new ItemStack(Material.AIR), player.getInventory().getItemInOffHand());
    plugin.protection.swap(swap);
    assertTrue(swap.isCancelled());
  }

  @Test
  void offhandOnlyParentStartsChargeWithoutSpendingCooldown() {
    var a = grant(MythicType.BLAZING);
    plugin.protection.bind(player, a);
    var event =
        new PlayerInteractEvent(
            player,
            org.bukkit.event.block.Action.RIGHT_CLICK_AIR,
            player.getInventory().getItemInOffHand(),
            null,
            org.bukkit.block.BlockFace.SELF,
            org.bukkit.inventory.EquipmentSlot.OFF_HAND);
    plugin.abilities.use(event);
    assertFalse(a.cooldowns.containsKey("active"));
    plugin.abilities.use(event);
    assertFalse(a.cooldowns.containsKey("active"));
  }

  @Test
  void onlyInstantPotionDamageIsSwappedToHealing() {
    plugin.protection.bind(player, grant(MythicType.WITHERED));
    player.setHealth(10);
    var unrelated = org.mockito.Mockito.mock(EntityDamageEvent.class);
    org.mockito.Mockito.when(unrelated.getEntity()).thenReturn(player);
    org.mockito.Mockito.when(unrelated.getCause()).thenReturn(EntityDamageEvent.DamageCause.MAGIC);
    org.mockito.Mockito.when(unrelated.getDamage()).thenReturn(6.0);
    plugin.abilities.damage(unrelated);
    org.mockito.Mockito.verify(unrelated, org.mockito.Mockito.never()).setCancelled(true);
    assertEquals(10, player.getHealth());
    plugin.abilities.instantEffect(
        new io.papermc.paper.event.entity.EntityEffectTickEvent(
            player, org.bukkit.potion.PotionEffectType.INSTANT_DAMAGE, 0));
    plugin.abilities.damage(unrelated);
    org.mockito.Mockito.verify(unrelated).setCancelled(true);
    assertEquals(14, player.getHealth());
  }

  @Test
  void instantHealingPotionBecomesDamage() {
    plugin.protection.bind(player, grant(MythicType.WITHERED));
    player.setHealth(20);
    plugin.abilities.instantEffect(
        new io.papermc.paper.event.entity.EntityEffectTickEvent(
            player, org.bukkit.potion.PotionEffectType.INSTANT_HEALTH, 0));
    var event = new EntityRegainHealthEvent(player, 4, EntityRegainHealthEvent.RegainReason.MAGIC);
    plugin.abilities.regain(event);
    assertTrue(event.isCancelled());
    assertEquals(14, player.getHealth());
  }

  @Test
  void childDeathPreservesBindingAndIdentity() {
    var a = grant(MythicType.WITHERED);
    plugin.protection.bind(player, a);
    die(player);
    assertSame(a, plugin.protection.bound(player));
    assertSame(a, plugin.store.artifacts.get(a.id));
  }

  @Test
  void missingOrdinaryArtifactIsRestoredWithoutChangingIdentity() {
    var a = grant(MythicType.TOTEM);
    player.getInventory().clear();
    plugin.protection.tick();
    assertEquals(a.id, plugin.protection.carried(player).id);
  }

  @Test
  void twoCopiesCannotBothRemainInInventory() {
    var a = grant(MythicType.TOTEM);
    player.getInventory().setItem(1, player.getInventory().getItem(0).clone());
    plugin.protection.tick();
    int count = 0;
    for (var s : player.getInventory().getContents()) if (a.id.equals(Items.id(s))) count++;
    assertEquals(1, count);
  }

  @Test
  void adminRecoveryRemovesOriginalAndMakesCraftableAgain() {
    var a = grant(MythicType.SCULK);
    var old = player.getInventory().getItem(0).clone();
    plugin.store.crafted.add(a.type);
    plugin.menus.onCommand(
        server.getConsoleSender(),
        plugin.getCommand("mythics"),
        "mythics",
        new String[] {"recover", "sculk"});
    assertNull(plugin.items.state(old));
    assertNull(plugin.protection.carried(player));
    assertFalse(plugin.store.crafted.contains(a.type));
    assertTrue(plugin.store.artifacts.isEmpty());
    plugin.protection.tick();
    assertNull(plugin.protection.carried(player));
  }

  @Test
  void previewCannotBecomeRealArtifact() {
    player.getInventory().setItem(0, plugin.items.preview(MythicType.TOTEM));
    plugin.protection.tick();
    assertNull(Items.type(player.getInventory().getItem(0)));
  }

  @Test
  void sculkBankHasCapAndOverflow() {
    var a = grant(MythicType.SCULK);
    a.xp = StateStore.xpAtLevel(100) - 5;
    var event = new PlayerExpChangeEvent(player, 20);
    plugin.abilities.xp(event);
    assertEquals(StateStore.xpAtLevel(100), a.xp);
    assertEquals(15, event.getAmount());
  }

  @Test
  void inventoryOnlySculkBanksXp() {
    var a = grant(MythicType.SCULK);
    player.getInventory().setHeldItemSlot(1);
    var event = new PlayerExpChangeEvent(player, 20);
    plugin.abilities.xp(event);
    assertEquals(20, a.xp);
    assertEquals(0, event.getAmount());
  }

  @Test
  void stoppingUseToSwitchItemsCannotSpendSculkBank() throws Exception {
    var a = grant(MythicType.SCULK);
    a.xp = 2000;
    plugin.abilities.use(
        new PlayerInteractEvent(
            player,
            org.bukkit.event.block.Action.RIGHT_CLICK_AIR,
            player.getInventory().getItemInMainHand(),
            null,
            org.bukkit.block.BlockFace.SELF,
            org.bukkit.inventory.EquipmentSlot.HAND));
    var tick = Abilities.class.getDeclaredField("tick");
    tick.setAccessible(true);
    tick.setLong(plugin.abilities, 100);
    plugin.abilities.stop(
        new io.papermc.paper.event.player.PlayerStopUsingItemEvent(
            player, player.getInventory().getItemInMainHand(), 100));
    plugin.abilities.switched(new PlayerItemHeldEvent(player, 0, 1));
    player.getInventory().setHeldItemSlot(1);
    server.getScheduler().performOneTick();
    assertEquals(2000, a.xp);
    assertFalse(a.cooldowns.containsKey("active"));
  }

  @Test
  void totemAtZeroChargesCannotRevive() {
    var a = grant(MythicType.TOTEM);
    a.charges = 0;
    a.recharge = plugin.store.gameTick;
    var event = new EntityResurrectEvent(player, null);
    event.setCancelled(true);
    plugin.abilities.resurrect(event);
    assertTrue(event.isCancelled());
  }

  @Test
  void chargedTotemRevivesWithoutConsumption() {
    var a = grant(MythicType.TOTEM);
    var event = new EntityResurrectEvent(player, null);
    event.setCancelled(true);
    plugin.abilities.resurrect(event);
    assertFalse(event.isCancelled());
    assertEquals(2, a.charges);
    assertEquals(a.id, Items.id(player.getInventory().getItemInMainHand()));
  }

  @Test
  void curseRejectsRegenerationAndPoison() {
    var a = grant(MythicType.WITHERED);
    plugin.protection.bind(player, a);
    for (var type :
        java.util.List.of(
            org.bukkit.potion.PotionEffectType.POISON,
            org.bukkit.potion.PotionEffectType.REGENERATION)) {
      var event =
          new EntityPotionEffectEvent(
              player,
              null,
              new org.bukkit.potion.PotionEffect(type, 100, 0),
              null,
              EntityPotionEffectEvent.Cause.PLUGIN,
              EntityPotionEffectEvent.Action.ADDED,
              true);
      plugin.abilities.potion(event);
      assertTrue(event.isCancelled());
    }
  }

  @Test
  void childCurseKeepsExistingMythic() {
    var old = grant(MythicType.TOTEM);
    plugin.protection.curse(player);
    assertEquals(MythicType.WITHERED, plugin.protection.bound(player).type);
    assertEquals(player.getUniqueId(), old.holder);
    plugin.protection.tick();
    assertEquals(MythicType.WITHERED, Items.type(player.getInventory().getItemInOffHand()));
    assertSame(old, plugin.protection.inventory(player));
  }

  @Test
  void parentDeathDestroysIdentityAndRecoveryReopensRecipe() {
    var a = grant(MythicType.BLAZING);
    plugin.store.crafted.add(a.type);
    plugin.protection.bind(player, a);
    die(player);
    assertNull(plugin.protection.bound(player));
    assertNull(plugin.store.artifacts.get(a.id));
    assertTrue(plugin.store.crafted.contains(a.type));
    var ban = server.getBanList(BanListType.PROFILE).getBanEntry(player.getPlayerProfile());
    assertNotNull(ban);
    assertEquals("You failed to prove yourself worthy.", ban.getReason());
    plugin.protection.recover(a.type);
    assertTrue(plugin.crafts.registry().owner("mythic_blazing").available());
  }

  private org.bukkit.entity.Arrow summonedArrow() {
    var skeleton = player.getWorld().spawn(player.getLocation(), org.bukkit.entity.Skeleton.class);
    skeleton
        .getPersistentDataContainer()
        .set(
            Summons.OWNER,
            org.bukkit.persistence.PersistentDataType.STRING,
            player.getUniqueId().toString());
    var arrow = org.mockito.Mockito.mock(org.bukkit.entity.Arrow.class);
    org.mockito.Mockito.when(arrow.getShooter()).thenReturn(skeleton);
    org.mockito.Mockito.when(arrow.getPersistentDataContainer())
        .thenReturn(player.getPersistentDataContainer());
    return arrow;
  }

  @Test
  void undeadSummonProjectilesSpareHeartCursedPlayers() {
    plugin.protection.bind(player, grant(MythicType.BLAZING));
    var victim = server.addPlayer();
    var child = plugin.store.create(MythicType.WITHERED);
    plugin.protection.bind(victim, child);
    player.getWorld().setPVP(true);
    var event = org.mockito.Mockito.mock(EntityDamageByEntityEvent.class);
    var arrow = summonedArrow();
    org.mockito.Mockito.when(event.getDamager()).thenReturn(arrow);
    org.mockito.Mockito.when(event.getEntity()).thenReturn(victim);
    plugin.abilities.attack(event);
    org.mockito.Mockito.verify(event).setCancelled(true);
  }

  @Test
  void killsFromSummonProjectilesAreCreditedToParentHolder() {
    plugin.protection.bind(player, grant(MythicType.BLAZING));
    var victim = server.addPlayer();
    player.getWorld().setPVP(true);
    var event = org.mockito.Mockito.mock(EntityDamageByEntityEvent.class);
    var arrow = summonedArrow();
    org.mockito.Mockito.when(event.getDamager()).thenReturn(arrow);
    org.mockito.Mockito.when(event.getEntity()).thenReturn(victim);
    org.mockito.Mockito.when(event.getFinalDamage()).thenReturn(20.0);
    plugin.abilities.attack(event);
    org.mockito.Mockito.verify(event, org.mockito.Mockito.never()).setCancelled(true);
    plugin.abilities.attacked(event);
    var death = org.mockito.Mockito.mock(PlayerDeathEvent.class);
    org.mockito.Mockito.when(death.getEntity()).thenReturn(victim);
    org.mockito.Mockito.when(death.getDrops()).thenReturn(new java.util.ArrayList<>());
    plugin.abilities.death(death);
    assertEquals(MythicType.WITHERED, plugin.protection.bound(victim).type);
  }

  @Test
  void foreignPlayerCannotTakeBoundIdentity() {
    var a = grant(MythicType.BLAZING);
    plugin.protection.bind(player, a);
    var other = server.addPlayer();
    other.getInventory().setItem(0, plugin.items.make(a));
    plugin.protection.tick();
    assertNull(plugin.protection.carried(other));
    assertEquals(a.id, Items.id(player.getInventory().getItemInOffHand()));
  }

  @Test
  void permanentOwnedRecipeCannotChangeOutputOrLimits() {
    var recipe = plugin.crafts.registry().byId("mythic_guardian").copy();
    recipe.setResult(new ItemStack(Material.DIAMOND, 64));
    recipe.setAllowCrafters(true);
    recipe.globalLimit().clear();
    plugin.crafts.registry().upsert(recipe);
    var saved = plugin.crafts.registry().byId(recipe.id());
    assertEquals(MythicType.GUARDIAN, Items.type(saved.result()));
    assertEquals(1, saved.result().getAmount());
    assertTrue(saved.globalLimit().permanent());
    assertEquals(1, saved.globalLimit().crafts());
    assertFalse(saved.allowCrafters());
    plugin.crafts.registry().removeOrRevert(recipe.id());
    assertFalse(plugin.crafts.registry().byId(recipe.id()).enabled());
  }

  @Test
  void duplicateResultRecipeIsRejected() {
    var recipe =
        new com.bountysmp.configurablecrafts.model.ManagedRecipe(
            "duplicate", com.bountysmp.configurablecrafts.model.RecipeKind.SHAPED);
    recipe.setResult(plugin.items.preview(MythicType.GUARDIAN));
    recipe.setIngredient(
        0,
        com.bountysmp.configurablecrafts.model.IngredientSpec.fromSample(
            new ItemStack(Material.DIRT)));
    assertNotNull(plugin.crafts.registry().validateForSave(recipe));
  }

  @Test
  void failedTotemAttemptStillAllowsTerminalDeath() {
    var heart = grant(MythicType.BLAZING);
    plugin.protection.bind(player, heart);
    player.addPotionEffect(
        new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.WEAKNESS, 200, 0));
    var killer = server.addPlayer();
    var sword = new ItemStack(Material.DIAMOND_SWORD);
    sword.addEnchantment(org.bukkit.enchantments.Enchantment.SMITE, 3);
    killer.getInventory().setItemInMainHand(sword);
    var hit = org.mockito.Mockito.mock(EntityDamageByEntityEvent.class);
    org.mockito.Mockito.when(hit.getDamager()).thenReturn(killer);
    org.mockito.Mockito.when(hit.getEntity()).thenReturn(player);
    org.mockito.Mockito.when(hit.getCause())
        .thenReturn(EntityDamageEvent.DamageCause.ENTITY_ATTACK);
    org.mockito.Mockito.when(hit.getFinalDamage()).thenReturn(100.0);
    plugin.abilities.attacked(hit);
    var resurrection = new EntityResurrectEvent(player, null);
    resurrection.setCancelled(true);
    plugin.abilities.resurrect(resurrection);
    assertTrue(resurrection.isCancelled());
    var death = deathEvent(player, plugin.items.make(heart));
    server.getPluginManager().callEvent(death);
    assertNull(plugin.protection.bound(player));
    assertTrue(death.getDrops().isEmpty());
    assertFalse(plugin.store.artifacts.containsKey(heart.id));
  }

  private org.bukkit.event.inventory.CraftItemEvent craftEvent(boolean shift) {
    var recipe = plugin.crafts.registry().byId("mythic_totem");
    // Exercise configurable remainders while avoiding MockBukkit's unsupported native lookup.
    for (var ingredient : recipe.ingredients())
      ingredient.setRemainder(new ItemStack(Material.GOLD_NUGGET));
    var inventory = org.mockito.Mockito.mock(org.bukkit.inventory.CraftingInventory.class);
    var matrix = new ItemStack[9];
    for (int i = 0; i < 9; i++)
      matrix[i] =
          new ItemStack(
              i == 4
                  ? Material.TOTEM_OF_UNDYING
                  : (i % 2 == 0 ? Material.EMERALD_BLOCK : Material.NETHERITE_INGOT),
              4);
    org.mockito.Mockito.when(inventory.getMatrix()).thenReturn(matrix);
    var event = org.mockito.Mockito.mock(org.bukkit.event.inventory.CraftItemEvent.class);
    org.mockito.Mockito.when(event.getInventory()).thenReturn(inventory);
    org.mockito.Mockito.when(event.getRecipe())
        .thenReturn(
            new org.bukkit.inventory.ShapedRecipe(recipe.managedKey(plugin.crafts), recipe.result())
                .shape("ABA", "BCB", "ABA")
                .setIngredient('A', Material.EMERALD_BLOCK)
                .setIngredient('B', Material.NETHERITE_INGOT)
                .setIngredient('C', Material.TOTEM_OF_UNDYING));
    org.mockito.Mockito.when(event.getWhoClicked()).thenReturn(player);
    org.mockito.Mockito.when(event.isShiftClick()).thenReturn(shift);
    org.mockito.Mockito.when(event.getAction())
        .thenReturn(
            shift
                ? org.bukkit.event.inventory.InventoryAction.MOVE_TO_OTHER_INVENTORY
                : org.bukkit.event.inventory.InventoryAction.PICKUP_ALL);
    org.mockito.Mockito.when(event.getCursor()).thenReturn(new ItemStack(Material.AIR));
    return event;
  }

  private com.bountysmp.configurablecrafts.crafting.CraftingListener craftListener() {
    return new com.bountysmp.configurablecrafts.crafting.CraftingListener(
        plugin.crafts,
        plugin.crafts.registry(),
        new com.bountysmp.configurablecrafts.crafting.CraftLimitTracker(
            null, new java.io.File(plugin.getDataFolder(), "craft-test.yml")));
  }

  @Test
  void shiftCraftProducesOneAndConsumesOneOfEachIngredient() {
    var event = craftEvent(true);
    craftListener().onOwnedCraft(event);
    assertEquals(MythicType.TOTEM, plugin.protection.carried(player).type);
    for (var s : event.getInventory().getMatrix()) assertEquals(3, s.getAmount());
    assertEquals(
        9,
        player.getInventory().all(Material.GOLD_NUGGET).values().stream()
            .mapToInt(ItemStack::getAmount)
            .sum());
    assertEquals(1, plugin.store.artifacts.size());
  }

  @Test
  void competingPlayersCannotBothCraftTheGlobalItem() {
    var listener = craftListener();
    var first = craftEvent(true);
    listener.onOwnedCraft(first);
    assertNull(
        Bukkit.getRecipe(plugin.crafts.registry().byId("mythic_totem").managedKey(plugin.crafts)));
    player = server.addPlayer();
    var second = craftEvent(true);
    listener.onOwnedCraft(second);
    assertNull(plugin.protection.carried(player));
    for (var s : second.getInventory().getMatrix()) assertEquals(4, s.getAmount());
    assertEquals(1, plugin.store.artifacts.size());
  }

  @Test
  void removalRestoresExhaustedOwnedRecipeWithoutLosingEdits() {
    var edited = plugin.crafts.registry().byId("mythic_guardian").copy();
    edited.setIngredient(
        0,
        com.bountysmp.configurablecrafts.model.IngredientSpec.fromSample(
            new ItemStack(Material.DIAMOND)));
    plugin.crafts.registry().upsert(edited);
    plugin.store.crafted.add(MythicType.GUARDIAN);
    plugin.crafts.registry().refreshAvailability();
    assertNull(Bukkit.getRecipe(edited.managedKey(plugin.crafts)));
    assertTrue(plugin.crafts.registry().byId(edited.id()).enabled());
    plugin.resetAllowance(MythicType.GUARDIAN);
    assertNotNull(Bukkit.getRecipe(edited.managedKey(plugin.crafts)));
    assertEquals(
        Material.DIAMOND,
        plugin.crafts.registry().byId(edited.id()).ingredient(0).sample().getType());
  }

  @Test
  void blazingMeleeWitherOnlyAppliesAtNight() {
    plugin.protection.bind(player, grant(MythicType.BLAZING));
    var victim =
        player.getWorld().spawn(player.getLocation().add(2, 0, 0), org.bukkit.entity.Zombie.class);
    var hit = org.mockito.Mockito.mock(EntityDamageByEntityEvent.class);
    org.mockito.Mockito.when(hit.getDamager()).thenReturn(player);
    org.mockito.Mockito.when(hit.getEntity()).thenReturn(victim);
    org.mockito.Mockito.when(hit.getFinalDamage()).thenReturn(2.0);
    for (long time : new long[] {0, 12999, 23000, 23999}) {
      player.getWorld().setTime(time);
      plugin.abilities.attacked(hit);
      assertFalse(victim.hasPotionEffect(org.bukkit.potion.PotionEffectType.WITHER));
    }
    for (long time : new long[] {13000, 18000, 22999}) {
      player.getWorld().setTime(time);
      plugin.abilities.attacked(hit);
      assertTrue(victim.hasPotionEffect(org.bukkit.potion.PotionEffectType.WITHER));
      victim.removePotionEffect(org.bukkit.potion.PotionEffectType.WITHER);
    }
  }

  @Test
  void fullInventoryCraftConsumesNothing() {
    for (int slot = 0; slot < 36; slot++)
      player.getInventory().setItem(slot, new ItemStack(Material.STONE, 64));
    var event = craftEvent(true);
    craftListener().onOwnedCraft(event);
    assertTrue(plugin.store.artifacts.isEmpty());
    for (var s : event.getInventory().getMatrix()) assertEquals(4, s.getAmount());
  }

  @Test
  void additionalMythicCraftSucceeds() {
    grant(MythicType.SCULK);
    var event = craftEvent(true);
    craftListener().onOwnedCraft(event);
    assertEquals(2, plugin.store.artifacts.size());
    assertTrue(plugin.store.crafted.contains(MythicType.TOTEM));
    for (var s : event.getInventory().getMatrix()) assertEquals(3, s.getAmount());
  }

  @Test
  void clearedMythicDoesNotPreventAnotherCraftBeforeReconciliation() {
    grant(MythicType.SCULK);
    player.getInventory().clear();
    var event = craftEvent(true);
    craftListener().onOwnedCraft(event);
    assertEquals(2, plugin.store.artifacts.size());
    assertTrue(plugin.store.crafted.contains(MythicType.TOTEM));
    for (var s : event.getInventory().getMatrix()) assertEquals(3, s.getAmount());
  }

  @Test
  void cancelledOwnedCraftConsumesNothing() {
    server
        .getPluginManager()
        .registerEvents(
            new org.bukkit.event.Listener() {
              @org.bukkit.event.EventHandler
              public void cancel(com.bountysmp.configurablecrafts.api.OwnedCraftEvent event) {
                event.setCancelled(true);
              }
            },
            plugin);
    var event = craftEvent(true);
    craftListener().onOwnedCraft(event);
    assertTrue(plugin.store.artifacts.isEmpty());
    for (var s : event.getInventory().getMatrix()) assertEquals(4, s.getAmount());
  }
}
