package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.*;
import org.bukkit.*;
import org.bukkit.attribute.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

class HeartRevivalTest {
  GameplayTest f;
  MythicItemsPlugin plugin;
  PlayerMock player;

  @BeforeEach
  void setup() {
    f = new GameplayTest();
    f.setup();
    plugin = f.plugin;
    player = f.player;
    player.teleport(new Location(player.getWorld(), 0, 64, 0));
  }

  @AfterEach
  void cleanup() {
    f.cleanup();
  }

  StateStore.Artifact bind(MythicType type) {
    var heart = f.grant(type);
    plugin.protection.bind(player, heart);
    return heart;
  }

  EntityDamageEvent lethal() {
    var event = new EntityDamageEvent(player, EntityDamageEvent.DamageCause.CUSTOM, 100);
    f.server.getPluginManager().callEvent(event);
    return event;
  }

  double max() {
    return player.getAttribute(Attribute.MAX_HEALTH).getValue();
  }

  @ParameterizedTest
  @EnumSource(
      value = MythicType.class,
      names = {"BLAZING", "GUARDIAN"})
  void craftingUsesWitherSpawnOnlyForBlazing(MythicType type) {
    var audience = f.server.addPlayer();
    var recipe = plugin.crafts.registry().owner("mythic_" + type.key);
    var item = recipe.create(player);
    recipe.completed(player, item);
    String expected =
        type == MythicType.BLAZING
            ? "minecraft:entity.wither.spawn"
            : "minecraft:ui.toast.challenge_complete";
    for (var listener : List.of(player, audience))
      assertEquals(
          1,
          listener.getHeardSounds().stream()
              .filter(sound -> sound.getSound().equals(expected))
              .count());
  }

  @ParameterizedTest
  @EnumSource(
      value = MythicType.class,
      names = {"BLAZING", "WITHERED"})
  void repeatedRevivalExhaustsWithoutZeroAttributeOrDuplicateBurst(MythicType type) {
    var bridge = mock(NativeBridge.class);
    plugin.nativeBridge = bridge;
    var heart = bind(type);
    var world = (WorldMock) player.getWorld();
    world.clearSpawnedParticles();
    for (int hp : new int[] {16, 12, 8, 4}) {
      var event = lethal();
      assertFalse(event.isCancelled());
      assertEquals(0, event.getFinalDamage());
      assertTrue(plugin.combat.revived(event));
      assertEquals(hp, max());
      assertEquals(hp, player.getHealth());
      assertEquals(1, player.getPotionEffect(PotionEffectType.RESISTANCE).getAmplifier());
      assertEquals(100, player.getPotionEffect(PotionEffectType.RESISTANCE).getDuration());
      plugin.hearts.damage(event);
      assertEquals(hp, max());
    }
    assertFalse(lethal().isCancelled());
    assertEquals(4, max());
    assertEquals(16, heart.healthDeficit);
    var particles = world.getSpawnedParticles();
    assertEquals(
        4, particles.stream().filter(p -> p.particle() == Particle.EXPLOSION_EMITTER).count());
    assertTrue(particles.stream().anyMatch(p -> p.particle() == Particle.SOUL));
    assertTrue(particles.stream().anyMatch(p -> p.particle() == Particle.SOUL_FIRE_FLAME));
    assertFalse(particles.stream().anyMatch(p -> p.particle() == Particle.TOTEM_OF_UNDYING));
    assertFalse(player.hasPotionEffect(PotionEffectType.ABSORPTION));
    assertFalse(player.hasPotionEffect(PotionEffectType.REGENERATION));
    verify(bridge, times(4))
        .revivalAnimation(eq(player), argThat(item -> Items.type(item) == type));
  }

  @Test
  void hexedAnimationUsesRemainingChargeModelAndNeverTriggersWithoutRevival() {
    var artifact = f.grant(MythicType.TOTEM);
    var bridge = mock(NativeBridge.class);
    plugin.nativeBridge = bridge;
    plugin.abilities.resurrect(new EntityResurrectEvent(player, null));
    verify(bridge)
        .prepareRevivalAnimation(
            eq(player),
            argThat(item -> item.getItemMeta().getItemModel().getKey().equals("totem_2")));
    artifact.charges = 0;
    plugin.abilities.resurrect(new EntityResurrectEvent(player, null));
    plugin.abilities.resurrect(
        new EntityResurrectEvent(player, org.bukkit.inventory.EquipmentSlot.HAND));
    verifyNoMoreInteractions(bridge);
  }

  @ParameterizedTest
  @ValueSource(ints = {0, 40, 1, 9})
  void hexedRevivalRequiresEitherHand(int slot) {
    var artifact = f.grant(MythicType.TOTEM);
    player.getInventory().clear();
    player.getInventory().setHeldItemSlot(0);
    player.getInventory().setItem(slot, plugin.items.make(artifact));
    var bridge = mock(NativeBridge.class);
    plugin.nativeBridge = bridge;
    var event = new EntityResurrectEvent(player, null);
    event.setCancelled(true);

    plugin.abilities.resurrect(event);

    boolean held = slot == 0 || slot == 40;
    assertEquals(!held, event.isCancelled());
    assertEquals(held ? 2 : 3, artifact.charges);
    if (held) verify(bridge).prepareRevivalAnimation(eq(player), any(ItemStack.class));
    else {
      verifyNoInteractions(bridge);
      f.server.getScheduler().performOneTick();
      assertFalse(player.hasPotionEffect(PotionEffectType.HEALTH_BOOST));
      assertFalse(player.hasPotionEffect(PotionEffectType.STRENGTH));
      assertFalse(player.hasPotionEffect(PotionEffectType.SPEED));
    }
  }

  @ParameterizedTest
  @EnumSource(
      value = MythicType.class,
      names = {"BLAZING", "WITHERED"})
  void curseDeniesTotemsInEitherHandWithoutConsumption(MythicType type) {
    bind(type);
    for (var hand :
        List.of(
            org.bukkit.inventory.EquipmentSlot.HAND, org.bukkit.inventory.EquipmentSlot.OFF_HAND)) {
      player.getInventory().setItem(hand, new ItemStack(Material.TOTEM_OF_UNDYING));
      var event = new EntityResurrectEvent(player, hand);
      plugin.abilities.resurrect(event);
      assertTrue(event.isCancelled());
      assertEquals(1, player.getInventory().getItem(hand).getAmount());
    }
  }

  @Test
  void heldTotemWarningIsOncePerSecondAndStopsWhenReleased() {
    bind(MythicType.BLAZING);
    player.getInventory().setItemInMainHand(new ItemStack(Material.TOTEM_OF_UNDYING));
    for (int i = 0; i < 19; i++) plugin.hearts.tick();
    assertNull(player.nextActionBar());
    plugin.hearts.tick();
    assertEquals(
        Items.text(
            "Totems of Undying will not work while you are cursed.", MythicType.BLAZING.color),
        player.nextActionBar());
    assertNull(player.nextActionBar());
    player.getInventory().setItemInMainHand(null);
    for (int i = 0; i < 20; i++) plugin.hearts.tick();
    assertNull(player.nextActionBar());
  }

  @Test
  void cancelledAndNonlethalDamageDoNotSpendHealth() {
    var heart = bind(MythicType.BLAZING);
    var cancelled = new EntityDamageEvent(player, EntityDamageEvent.DamageCause.CUSTOM, 100);
    cancelled.setCancelled(true);
    f.server.getPluginManager().callEvent(cancelled);
    f.server
        .getPluginManager()
        .callEvent(new EntityDamageEvent(player, EntityDamageEvent.DamageCause.CUSTOM, 1));
    assertEquals(0, heart.healthDeficit);
    assertEquals(20, max());
  }

  @Test
  void recoveryPreservesProgressAcrossFurtherDeathsAndDoesNotHeal() {
    var heart = bind(MythicType.BLAZING);
    lethal();
    for (int i = 0; i < 1200; i++) plugin.hearts.tick();
    lethal();
    assertEquals(1200, heart.healthRecoveryTicks);
    player.setHealth(3);
    for (int i = 0; i < 1199; i++) plugin.hearts.tick();
    assertEquals(12, max());
    plugin.hearts.tick();
    assertEquals(14, max());
    assertEquals(3, player.getHealth());
    assertEquals(0, heart.healthRecoveryTicks);
    heart.healthRecoveryTicks = 5999;
    heart.healthDeficit = 1;
    plugin.hearts.tick();
    assertEquals(20, max());
    assertEquals(0, heart.healthDeficit);
  }

  @Test
  void logoutRemovesModifierButRetainsSavedDeficitAndClock() {
    var heart = bind(MythicType.BLAZING);
    lethal();
    for (int i = 0; i < 57; i++) plugin.hearts.tick();
    plugin.abilities.quit(new PlayerQuitEvent(player, net.kyori.adventure.text.Component.empty()));
    var reloaded = new StateStore(plugin.getDataFolder().toPath()).artifacts.get(heart.id);
    assertEquals(4, reloaded.healthDeficit);
    assertEquals(57, reloaded.healthRecoveryTicks);
    assertEquals(20, max());
    plugin.hearts.tick();
    assertEquals(16, max());
  }

  @ParameterizedTest
  @EnumSource(
      value = MythicType.class,
      names = {"BLAZING", "WITHERED"})
  void bothHeartsRecoverCapacityAtTwoMinutes(MythicType type) {
    var heart = bind(type);
    lethal();
    player.setHealth(3);
    for (int i = 0; i < HeartRevival.RECOVERY_TICKS - 1; i++) plugin.hearts.tick();
    assertEquals(16, max());
    plugin.hearts.tick();
    assertEquals(18, max());
    assertEquals(3, player.getHealth());
    assertEquals(2, heart.healthDeficit);
    assertEquals(0, heart.healthRecoveryTicks);
  }

  @ParameterizedTest
  @ValueSource(ints = {1200, 2400, 5999})
  void savedRecoveryProgressSurvivesIntervalChange(int elapsed) {
    var heart = bind(MythicType.BLAZING);
    heart.healthDeficit = 4;
    heart.healthRecoveryTicks = elapsed;
    plugin.store.save();
    plugin.store = new StateStore(plugin.getDataFolder().toPath());
    plugin.items = new Items(plugin.store, plugin.settings);
    var loaded = plugin.protection.bound(player);
    assertEquals(elapsed, loaded.healthRecoveryTicks);
    plugin.hearts.tick();
    assertEquals(elapsed >= 2400 ? 2 : 4, loaded.healthDeficit);
    assertEquals(elapsed >= 2400 ? 0 : elapsed + 1, loaded.healthRecoveryTicks);
  }

  @Test
  void offlineAndDeadTimeDoNotAdvanceRecovery() {
    var heart = bind(MythicType.BLAZING);
    lethal();
    heart.healthRecoveryTicks = 123;
    f.server.getPlayerList().disconnectPlayer(player);
    for (int i = 0; i < 6000; i++) plugin.hearts.tick();
    assertEquals(123, heart.healthRecoveryTicks);
    assertEquals(4, heart.healthDeficit);
    f.server.addPlayer(player);
    player.setHealth(0);
    for (int i = 0; i < 6000; i++) plugin.hearts.tick();
    assertEquals(123, heart.healthRecoveryTicks);
  }

  @Test
  void infectionBonusesRemainIndependentAndRespawnResetsDeficit() {
    var heart = bind(MythicType.BLAZING);
    var child = f.server.addPlayer();
    plugin.protection.curse(child, heart);
    assertEquals(22, max());
    lethal();
    assertEquals(18, max());
    var second = f.server.addPlayer();
    plugin.protection.curse(second, heart);
    assertEquals(20, max());
    plugin.protection.cure(child);
    assertEquals(18, max());
    heart.healthRecoveryTicks = 500;
    plugin.hearts.respawn(new PlayerRespawnEvent(player, player.getLocation(), false));
    f.server.getScheduler().performOneTick();
    assertEquals(22, max());
    assertEquals(22, player.getHealth());
    assertEquals(0, heart.healthDeficit);
    assertEquals(0, heart.healthRecoveryTicks);
  }

  @Test
  void foreignHealthModifiersSurviveWithExactHpCost() {
    var heart = bind(MythicType.WITHERED);
    var attribute = player.getAttribute(Attribute.MAX_HEALTH);
    var bonus =
        new AttributeModifier(
            new NamespacedKey("other", "bonus"), 4, AttributeModifier.Operation.ADD_NUMBER);
    var scalar =
        new AttributeModifier(
            new NamespacedKey("other", "scalar"), .5, AttributeModifier.Operation.ADD_SCALAR);
    attribute.addModifier(bonus);
    attribute.addModifier(scalar);
    assertEquals(36, max());
    lethal();
    assertEquals(32, max());
    assertEquals(bonus, attribute.getModifier(bonus.getKey()));
    assertEquals(scalar, attribute.getModifier(scalar.getKey()));
    plugin.protection.cure(player);
    assertEquals(36, max());
    assertEquals(0, heart.healthDeficit);
  }

  @Test
  void burstRespectsUndeadTeamsPvpAndRadius() {
    bind(MythicType.BLAZING);
    var enemy = f.server.addPlayer();
    var ally = f.server.addPlayer();
    var undead = f.server.addPlayer();
    var outside = f.server.addPlayer();
    for (var target : List.of(enemy, ally, undead))
      target.teleport(player.getLocation().add(3, 0, 0));
    outside.teleport(player.getLocation().add(6, 0, 0));
    plugin.protection.curse(undead);
    var team = player.getScoreboard().registerNewTeam("allies");
    team.addEntry(player.getName());
    team.addEntry(ally.getName());
    player.getWorld().setPVP(true);
    lethal();
    assertEquals(1.5, enemy.getVelocity().getX(), .001);
    assertEquals(.4, enemy.getVelocity().getY(), .001);
    assertEquals(600, enemy.getPotionEffect(PotionEffectType.WITHER).getDuration());
    assertEquals(1, enemy.getPotionEffect(PotionEffectType.WITHER).getAmplifier());
    for (var target : List.of(ally, undead, outside))
      assertFalse(target.hasPotionEffect(PotionEffectType.WITHER));
    enemy.removePotionEffect(PotionEffectType.WITHER);
    player.getWorld().setPVP(false);
    lethal();
    assertFalse(enemy.hasPotionEffect(PotionEffectType.WITHER));
  }

  @ParameterizedTest
  @EnumSource(
      value = MythicType.class,
      names = {"BLAZING", "WITHERED"})
  void burstRepelsLivingMobsButSparesUndeadPetsAndOutsideRadius(MythicType type) {
    bind(type);
    var world = player.getWorld();
    var cow = world.spawn(player.getLocation().add(3, 0, 0), org.bukkit.entity.Cow.class);
    var zombie = world.spawn(player.getLocation().add(2, 0, 0), org.bukkit.entity.Zombie.class);
    var pet = world.spawn(player.getLocation().add(2, 0, 1), org.bukkit.entity.Wolf.class);
    pet.setOwner(player);
    var outside = world.spawn(player.getLocation().add(4, 0, 4), org.bukkit.entity.Cow.class);
    var stand = world.spawn(player.getLocation().add(2, 0, 0), org.bukkit.entity.ArmorStand.class);
    lethal();
    assertEquals(1.5, cow.getVelocity().getX(), .001);
    assertEquals(.4, cow.getVelocity().getY(), .001);
    assertEquals(600, cow.getPotionEffect(PotionEffectType.WITHER).getDuration());
    for (var target : List.of(zombie, pet, outside, stand))
      assertFalse(target.hasPotionEffect(PotionEffectType.WITHER));
  }

  @Test
  void smiteWithWeaknessRevivesBeforeTerminalCure() {
    var heart = bind(MythicType.BLAZING);
    var killer = f.server.addPlayer();
    var sword = new ItemStack(Material.DIAMOND_SWORD);
    sword.addEnchantment(org.bukkit.enchantments.Enchantment.SMITE, 3);
    killer.getInventory().setItemInMainHand(sword);
    player.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 200, 0));
    for (int i = 0; i < 5; i++) {
      var hit =
          new EntityDamageByEntityEvent(
              killer, player, EntityDamageEvent.DamageCause.ENTITY_ATTACK, 100);
      f.server.getPluginManager().callEvent(hit);
      assertFalse(hit.isCancelled());
      assertEquals(i < 4, plugin.combat.revived(hit));
    }
    assertSame(heart, plugin.protection.bound(player));
    var death = mock(PlayerDeathEvent.class);
    when(death.getEntity()).thenReturn(player);
    when(death.getDrops()).thenReturn(new ArrayList<>(List.of(plugin.items.make(heart))));
    plugin.abilities.death(death);
    assertNull(plugin.protection.bound(player));
    assertEquals(0, heart.healthDeficit);
  }
}
