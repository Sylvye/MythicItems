package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import io.papermc.paper.ban.BanListType;
import java.util.*;
import org.bukkit.*;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.bukkit.inventory.*;
import org.bukkit.potion.PotionEffectType;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;

class CustodyPatchTest {
  GameplayTest f;
  MythicItemsPlugin p;

  @BeforeEach
  void setup() {
    f = new GameplayTest();
    f.setup();
    p = f.plugin;
  }

  @AfterEach
  void cleanup() {
    f.cleanup();
  }

  @Test
  void ordinaryChunkUnloadDoesNotWriteArtifactHistory() {
    var original = p.store;
    p.store = spy(original);
    var item =
        f.player.getWorld().dropItem(f.player.getLocation(), new ItemStack(Material.DIAMOND));
    p.protection.unload(new EntitiesUnloadEvent(item.getLocation().getChunk(), List.of(item)));
    verify(p.store, never()).save();
    verify(p.store, never()).queueSave();
  }

  @Test
  void mythicChunkUnloadQueuesAndPersistsGroundLocation() {
    var artifact = p.store.create(MythicType.GUARDIAN);
    var location = f.player.getLocation().clone().add(12, 0, 9);
    var item = f.player.getWorld().dropItem(location, p.items.make(artifact));
    p.store = spy(p.store);
    p.protection.unload(new EntitiesUnloadEvent(location.getChunk(), List.of(item)));
    verify(p.store, never()).save();
    verify(p.store).queueSave();
    p.store.save();
    var restored = new StateStore(p.getDataFolder().toPath()).artifacts.get(artifact.id);
    assertEquals(location.getWorld().getName(), restored.world);
    assertEquals(location.getX(), restored.x);
    assertEquals(location.getY(), restored.y);
    assertEquals(location.getZ(), restored.z);
  }

  StateStore.Artifact acquire(MythicType type, int slot) {
    var a = p.store.create(type);
    p.protection.claim(f.player, a);
    f.player.getInventory().setItem(slot, p.items.make(a));
    p.store.save();
    return a;
  }

  Map<?, ?> charges() throws Exception {
    var field = Abilities.class.getDeclaredField("charges");
    field.setAccessible(true);
    return (Map<?, ?>) field.get(p.abilities);
  }

  PlayerInteractEvent use(EquipmentSlot hand) {
    return new PlayerInteractEvent(
        f.player,
        Action.RIGHT_CLICK_AIR,
        f.player.getInventory().getItem(hand),
        null,
        BlockFace.SELF,
        hand);
  }

  EntityDamageEvent fall() {
    var event = new EntityDamageEvent(f.player, EntityDamageEvent.DamageCause.FALL, 7);
    f.server.getPluginManager().callEvent(event);
    return event;
  }

  @Test
  void pickupsInOneTickKeepEventOrderInsteadOfDestinationSlotOrder() {
    var first = p.store.create(MythicType.GUARDIAN);
    var second = p.store.create(MythicType.SCULK);
    var one = f.player.getWorld().dropItem(f.player.getLocation(), p.items.make(first));
    var two = f.player.getWorld().dropItem(f.player.getLocation(), p.items.make(second));
    p.protection.pickedUp(new EntityPickupItemEvent(f.player, one, 0));
    f.player.getInventory().setItem(20, one.getItemStack());
    p.protection.pickedUp(new EntityPickupItemEvent(f.player, two, 0));
    f.player.getInventory().setItem(0, two.getItemStack());
    f.server.getScheduler().performTicks(1);
    assertSame(first, p.protection.inventory(f.player));
    assertTrue(first.acquisitionOrder < second.acquisitionOrder);
  }

  @Test
  void dormantTotemCannotReviveOrSpendACharge() {
    acquire(MythicType.GUARDIAN, 1);
    var totem = acquire(MythicType.TOTEM, 0);
    var event = new EntityResurrectEvent(f.player, null);
    event.setCancelled(true);
    p.abilities.resurrect(event);
    assertTrue(event.isCancelled());
    assertEquals(3, totem.charges);
  }

  @Test
  void lostTotemEligibilityEndsRageAndRestoresAnEarlierPotion() {
    var totem = acquire(MythicType.TOTEM, 0);
    f.player.addPotionEffect(new org.bukkit.potion.PotionEffect(PotionEffectType.SPEED, 900, 0));
    var event = new EntityResurrectEvent(f.player, null);
    event.setCancelled(true);
    p.abilities.resurrect(event);
    f.server.getScheduler().performTicks(1);
    assertTrue(f.player.hasPotionEffect(PotionEffectType.STRENGTH));
    p.protection.remove(f.player, totem.id);
    p.protection.drop(f.player.getLocation(), totem);
    p.abilities.tick();
    assertFalse(f.player.hasPotionEffect(PotionEffectType.STRENGTH));
    assertNotNull(f.player.getPotionEffect(PotionEffectType.SPEED));
    assertEquals(0, f.player.getPotionEffect(PotionEffectType.SPEED).getAmplifier());
    assertEquals(20, f.player.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue());
  }

  @Test
  void offhandEntityUseRespectsMainHandPearl() throws Exception {
    var guardian = acquire(MythicType.GUARDIAN, 0);
    f.player.getInventory().setItemInOffHand(p.items.make(guardian));
    f.player.getInventory().setItemInMainHand(new ItemStack(Material.ENDER_PEARL));
    var event = new PlayerInteractEntityEvent(f.player, mock(Cow.class), EquipmentSlot.OFF_HAND);
    p.abilities.entityUse(event);
    assertTrue(charges().isEmpty());
    assertFalse(event.isCancelled());
  }

  @Test
  void prioritySurvivesSlotsCursorAndRestartWithoutEjectingExtras() {
    var first = acquire(MythicType.GUARDIAN, 12);
    var second = acquire(MythicType.SCULK, 0);
    second.xp = 2000;
    for (int i = 0; i < 40; i++) p.protection.tick();
    assertSame(first, p.protection.inventory(f.player));
    assertEquals(2, p.protection.carriedAll(f.player).size());
    var stack = f.player.getInventory().getItem(12);
    f.player.getInventory().setItem(12, null);
    f.player.setItemOnCursor(stack);
    p.protection.tick();
    assertSame(first, p.protection.first(f.player));
    assertNull(p.protection.inventory(f.player));
    f.player.getInventory().setItem(21, stack);
    f.player.setItemOnCursor(null);
    p.protection.tick();
    p.store.save();
    var saved = new StateStore(p.getDataFolder().toPath());
    assertEquals(first.acquisitionOrder, saved.artifacts.get(first.id).acquisitionOrder);
    assertEquals(second.acquisitionOrder, saved.artifacts.get(second.id).acquisitionOrder);
    p.store = saved;
    p.items = new Items(saved, p.settings);
    assertEquals(first.id, p.protection.inventory(f.player).id);
    assertTrue(f.player.getWorld().getEntitiesByClass(Item.class).isEmpty());
  }

  @Test
  void dropPromotesNextAndReacquisitionGoesToBack() {
    var first = acquire(MythicType.GUARDIAN, 0);
    var second = acquire(MythicType.SCULK, 1);
    p.protection.remove(f.player, first.id);
    p.protection.drop(f.player.getLocation(), first);
    assertSame(second, p.protection.inventory(f.player));
    var ground = f.player.getWorld().getEntitiesByClass(Item.class).iterator().next();
    var event = new EntityPickupItemEvent(f.player, ground, 0);
    p.protection.pickup(event);
    assertFalse(event.isCancelled());
    p.protection.pickedUp(event);
    f.player.getInventory().setItem(0, ground.getItemStack());
    ground.remove();
    f.server.getScheduler().performTicks(1);
    assertSame(second, p.protection.inventory(f.player));
    assertTrue(first.acquisitionOrder > second.acquisitionOrder);
    assertEquals(f.player.getUniqueId(), first.holder);
  }

  @Test
  void craftingAndGrantsAllowAdditionalOrdinaryMythics() {
    acquire(MythicType.GUARDIAN, 0);
    var recipe = p.crafts.registry().owner("mythic_sculk");
    assertNull(recipe.failure(f.player));
    p.menus.onCommand(
        f.server.getConsoleSender(),
        p.getCommand("mythics"),
        "mythics",
        new String[] {"give", f.player.getName(), "dial"});
    assertEquals(2, p.protection.carriedAll(f.player).size());
    assertTrue(p.store.crafted.contains(MythicType.DIAL));
  }

  @Test
  void dormantSculkCannotChargeBankXpOrSuppressDarkness() throws Exception {
    acquire(MythicType.GUARDIAN, 1);
    var sculk = acquire(MythicType.SCULK, 0);
    sculk.xp = 2000;
    p.abilities.use(use(EquipmentSlot.HAND));
    assertTrue(charges().isEmpty());
    var xp = new PlayerExpChangeEvent(f.player, 35);
    p.abilities.xp(xp);
    assertEquals(35, xp.getAmount());
    assertEquals(2000, sculk.xp);
    assertTrue(sculk.cooldowns.isEmpty());
    f.player.addPotionEffect(new org.bukkit.potion.PotionEffect(PotionEffectType.DARKNESS, 100, 0));
    for (int i = 0; i < 10; i++) p.abilities.tick();
    assertTrue(f.player.hasPotionEffect(PotionEffectType.DARKNESS));
  }

  @ParameterizedTest
  @EnumSource(
      value = MythicType.class,
      names = {"WITHERED", "NEPHILIM"})
  void legendsKeepTheirCurseAndPermitMainHandMythic(MythicType type) throws Exception {
    var mythic = acquire(MythicType.GUARDIAN, 0);
    var child = p.store.create(type);
    p.protection.bind(f.player, child);
    p.protection.tick();
    assertSame(mythic, p.protection.inventory(f.player));
    assertTrue(p.protection.eligible(f.player, child));
    assertEquals(mythic.id, Items.id(f.player.getInventory().getItemInMainHand()));
    p.abilities.use(use(EquipmentSlot.HAND));
    assertFalse(charges().isEmpty());
    assertFalse(p.protection.mayAcquire(f.player, MythicType.SERAPH));
  }

  @ParameterizedTest
  @EnumSource(
      value = MythicType.class,
      names = {"BLAZING", "SERAPH"})
  void dormantPrimaryDoesNotReviveOrGrantBonuses(MythicType type) {
    acquire(MythicType.GUARDIAN, 0);
    var heart = p.store.create(type);
    p.protection.bind(f.player, heart);
    for (int i = 0; i < 20; i++) {
      p.abilities.tick();
      p.hearts.tick();
      p.angels.tick();
    }
    assertFalse(p.protection.eligible(f.player, heart));
    assertEquals(20, f.player.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue());
    var event = new EntityDamageEvent(f.player, EntityDamageEvent.DamageCause.CUSTOM, 100);
    f.server.getPluginManager().callEvent(event);
    assertFalse(p.combat.revived(event));
    assertEquals(0, heart.healthDeficit);
    assertEquals(type.angel() ? 1 : 3, heart.charges);
  }

  @Test
  void secondPrimaryHeartIsRejectedWithoutSpendingAllowance() {
    var first = p.store.create(MythicType.SERAPH);
    p.protection.bind(f.player, first);
    var recipe = p.crafts.registry().owner("mythic_blazing");
    assertNotNull(recipe.failure(f.player));
    p.menus.onCommand(
        f.server.getConsoleSender(),
        p.getCommand("mythics"),
        "mythics",
        new String[] {"give", f.player.getName(), "blazing"});
    assertFalse(p.store.crafted.contains(MythicType.BLAZING));
    var other = p.store.create(MythicType.BLAZING);
    var ground = f.player.getWorld().dropItem(f.player.getLocation(), p.items.make(other));
    var event = new EntityPickupItemEvent(f.player, ground, 0);
    p.protection.pickup(event);
    assertTrue(event.isCancelled());
    assertSame(first, p.protection.bound(f.player));
  }

  @ParameterizedTest
  @CsvSource({"BLAZING, true", "SERAPH, true", "SERAPH, false"})
  void hardcoreDeathDestroysTheHeartAndOnlyItsFaction(MythicType type, boolean bansEnabled)
      throws Exception {
    var settingsFile = p.getDataFolder().toPath().resolve("settings.yml").toFile();
    var config = YamlConfiguration.loadConfiguration(settingsFile);
    assertTrue(config.getBoolean("hardcore.ban-infected"));
    if (!bansEnabled) {
      p.settings.close();
      config.set("hardcore.ban-infected", false);
      config.save(settingsFile);
      p.settings = new Settings(p.getDataFolder().toPath());
      p.items = new Items(p.store, p.settings);
    }
    assertEquals(bansEnabled, p.settings.hardcoreBans());

    var parent = p.store.create(type);
    p.protection.bind(f.player, parent);
    var follower = f.server.addPlayer();
    p.protection.curse(follower, parent);
    var online = p.protection.bound(follower);
    var offlinePlayer = f.server.addPlayer();
    p.protection.curse(offlinePlayer, parent);
    var offline = p.protection.bound(offlinePlayer);
    f.server.getPlayerList().disconnectPlayer(offlinePlayer);
    var unrelatedPlayer = f.server.addPlayer();
    p.protection.curse(unrelatedPlayer);
    var unrelated = p.protection.bound(unrelatedPlayer);
    p.protection.tick();
    p.angels.tick();
    if (type.angel()) assertTrue(follower.hasPotionEffect(PotionEffectType.FIRE_RESISTANCE));
    var stale = p.items.make(offline);
    var heartItem = p.items.make(parent);

    parent.revivalTicksRemaining = 12;
    var cancelled = GameplayTest.deathEvent(f.player, heartItem);
    cancelled.setCancelled(true);
    f.server.getPluginManager().callEvent(cancelled);
    assertSame(parent, p.protection.bound(f.player));
    assertEquals(12, parent.revivalTicksRemaining);
    assertSame(online, p.protection.bound(follower));
    assertTrue(follower.isOnline());

    var death = GameplayTest.deathEvent(f.player, heartItem);
    death.setKeepInventory(true);
    death.getItemsToKeep().add(heartItem);
    f.server.getPluginManager().callEvent(death);
    assertTrue(death.getKeepInventory());
    assertTrue(death.getDrops().isEmpty());
    assertTrue(death.getItemsToKeep().isEmpty());
    assertNull(Items.id(f.player.getInventory().getItemInOffHand()));
    assertNull(p.items.state(heartItem));
    assertNull(p.protection.bound(f.player));
    assertNull(p.protection.bound(follower));
    assertFalse(follower.hasPotionEffect(PotionEffectType.FIRE_RESISTANCE));
    assertFalse(p.store.artifacts.containsKey(online.id));
    assertFalse(p.store.artifacts.containsKey(offline.id));
    assertFalse(p.store.bindings.containsKey(offline.holder));
    assertNull(p.items.state(stale));
    assertSame(unrelated, p.protection.bound(unrelatedPlayer));
    assertFalse(p.store.artifacts.containsKey(parent.id));
    var bans = f.server.getBanList(BanListType.PROFILE);
    assertFalse(bans.isBanned(unrelatedPlayer.getPlayerProfile()));
    assertTrue(f.player.isOnline());
    assertTrue(follower.isOnline());
    for (var eliminated : List.of(f.player, follower, offlinePlayer)) {
      var entry = bans.getBanEntry(eliminated.getPlayerProfile());
      if (bansEnabled) {
        assertNotNull(entry);
        assertNull(entry.getExpiration());
        assertEquals(eliminated.getUniqueId(), entry.getBanTarget().getId());
        assertEquals(eliminated == f.player
            ? "You failed to prove yourself worthy."
            : "You failed to protect " + f.player.getName() + ". Your season is over.",
            entry.getReason());
      } else assertNull(entry);
    }
    f.server.getScheduler().performOneTick();
    assertEquals(!bansEnabled, f.player.isOnline());
    assertEquals(!bansEnabled, follower.isOnline());
    var lore = p.items.description(type);
    assertTrue(lore.contains("Hardcore"));
    assertTrue(lore.contains("Final death destroys this heart."));
    assertEquals(bansEnabled, lore.contains("banned."));
    for (var heartType : List.of(type, type.childType()))
      assertTrue(p.items.description(heartType).stream().noneMatch(line -> line.contains("Cure")));

    var saved = new StateStore(p.getDataFolder().toPath());
    assertFalse(saved.artifacts.containsKey(offline.id));
    assertFalse(saved.bindings.containsKey(offline.holder));
    saved.close();
  }

  @ParameterizedTest
  @EnumSource(
      value = Material.class,
      names = {
        "ENDER_PEARL",
        "WIND_CHARGE",
        "BOW",
        "CROSSBOW",
        "SHIELD",
        "POTION",
        "SPLASH_POTION",
        "COOKED_BEEF",
        "FISHING_ROD",
        "GOAT_HORN"
      })
  void mainHandUseNeverStartsOffhandCharge(Material material) throws Exception {
    var heart = p.store.create(MythicType.SERAPH);
    p.protection.bind(f.player, heart);
    f.player.getInventory().setItemInMainHand(new ItemStack(material));
    var event = use(EquipmentSlot.OFF_HAND);
    var original = event.useItemInHand();
    p.abilities.use(event);
    assertTrue(charges().isEmpty());
    assertTrue(heart.cooldowns.isEmpty());
    assertEquals(original, event.useItemInHand());
    assertTrue(p.nativeBridge.usableItem(new ItemStack(material)));
  }

  @ParameterizedTest
  @EnumSource(
      value = Material.class,
      names = {"AIR", "DIAMOND_SWORD"})
  void emptyHandAndSwordStillAllowOffhandCharge(Material material) throws Exception {
    p.protection.bind(f.player, p.store.create(MythicType.SERAPH));
    f.player.getInventory().setItemInMainHand(new ItemStack(material));
    p.abilities.use(use(EquipmentSlot.OFF_HAND));
    assertFalse(charges().isEmpty());
  }

  @Test
  void switchingToPearlCannotReleaseChargedFlight() throws Exception {
    var heart = p.store.create(MythicType.SERAPH);
    p.protection.bind(f.player, heart);
    p.abilities.use(use(EquipmentSlot.OFF_HAND));
    Object charge = charges().get(f.player.getUniqueId());
    var work = charge.getClass().getDeclaredField("work");
    work.setAccessible(true);
    work.set(charge, 30d);
    f.player.getInventory().setItemInMainHand(new ItemStack(Material.ENDER_PEARL));
    p.abilities.tick();
    assertEquals(100, heart.holyPower);
    assertTrue(heart.cooldowns.isEmpty());
  }

  @Test
  void flightProtectsFirstLandingBeyondDashTrackingOnly() {
    var heart = p.store.create(MythicType.SERAPH);
    p.protection.bind(f.player, heart);
    f.player.setFallDistance(18);
    assertTrue(p.angels.dash(f.player, heart, 20));
    assertEquals(18, f.player.getFallDistance());
    p.store.gameTick += 15;
    p.angels.tick();
    assertEquals(18, f.player.getFallDistance());
    assertTrue(fall().isCancelled());
    assertEquals(18, f.player.getFallDistance());
    assertFalse(fall().isCancelled());
  }

  @ParameterizedTest
  @ValueSource(strings = {"teleport", "logout", "death", "land"})
  void flightImmunityClearsOnExitOrSafeLanding(String reason) {
    var heart = p.store.create(MythicType.SERAPH);
    p.protection.bind(f.player, heart);
    assertTrue(p.angels.dash(f.player, heart, 20));
    switch (reason) {
      case "teleport" ->
          p.angels.teleport(
              new PlayerTeleportEvent(
                  f.player, f.player.getLocation(), f.player.getLocation().add(20, 0, 0)));
      case "logout" -> p.angels.depart(f.player);
      case "death" -> {
        var death = mock(PlayerDeathEvent.class);
        when(death.getEntity()).thenReturn(f.player);
        p.angels.deathSound(death);
      }
      case "land" -> {
        f.player.setOnGround(false);
        p.angels.tick();
        f.player.setOnGround(true);
        p.angels.tick();
      }
    }
    assertFalse(fall().isCancelled());
  }

  @Test
  void seraphCraftAndActualDeathUseRequestedSoundPitches() throws Exception {
    var recipe = p.crafts.registry().owner("mythic_seraph");
    var item = recipe.create(f.player);
    recipe.completed(f.player, item);
    assertTrue(
        f.player.getHeardSounds().stream()
            .anyMatch(
                s ->
                    s.getSound().equals("minecraft:ui.toast.challenge_complete")
                        && s.getPitch() == 1.5f));
    var death =
        new PlayerDeathEvent(
            f.player,
            org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.GENERIC).build(),
            new ArrayList<>(),
            0,
            net.kyori.adventure.text.Component.empty(),
            false);
    f.server.getPluginManager().callEvent(death);
    assertNull(p.protection.bound(f.player));
    assertEquals(
        1,
        f.player.getHeardSounds().stream()
            .filter(s -> s.getSound().equals("minecraft:item.trident.thunder") && s.getPitch() == 0)
            .count());
  }
}
