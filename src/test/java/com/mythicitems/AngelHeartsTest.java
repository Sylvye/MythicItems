package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import io.papermc.paper.event.entity.EntityEffectTickEvent;
import java.util.*;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.BlockFace;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.potion.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

class AngelHeartsTest {
  GameplayTest f;
  MythicItemsPlugin plugin;
  PlayerMock player;

  @BeforeEach
  void setup() {
    f = new GameplayTest();
    f.setup();
    plugin = f.plugin;
    player = f.player;
    player.teleport(new Location(player.getWorld(), .5, 64, .5));
  }

  @AfterEach
  void cleanup() {
    f.cleanup();
  }

  StateStore.Artifact bind(Player p, MythicType type) {
    var a = plugin.store.create(type);
    plugin.protection.bind(p, a);
    return a;
  }

  void ticks(int n) {
    f.server.getScheduler().performTicks(n);
  }

  double max(Player p) {
    return p.getAttribute(Attribute.MAX_HEALTH).getValue();
  }

  Object field(Object owner, String name) throws Exception {
    var field = owner.getClass().getDeclaredField(name);
    field.setAccessible(true);
    return field.get(owner);
  }

  EntityDamageByEntityEvent melee(Player source, Player victim, boolean critical) {
    return new EntityDamageByEntityEvent(
        source,
        victim,
        EntityDamageEvent.DamageCause.ENTITY_ATTACK,
        DamageSource.builder(DamageType.PLAYER_ATTACK)
            .withCausingEntity(source)
            .withDirectEntity(source)
            .build(),
        new HashMap<>(Map.of(EntityDamageEvent.DamageModifier.BASE, 100d)),
        new HashMap<>(
            Map.of(
                EntityDamageEvent.DamageModifier.BASE,
                (com.google.common.base.Function<Double, Double>) damage -> 0d)),
        critical);
  }

  void die(Player p) {
    GameplayTest.die(p);
  }

  @Test
  void primaryRecipeChildExclusionsAndSpriteModels() {
    assertNotNull(plugin.crafts.registry().owner("mythic_seraph"));
    assertNull(plugin.crafts.registry().owner("mythic_nephilim"));
    var a = bind(player, MythicType.SERAPH);
    assertEquals(100, a.holyPower);
    assertEquals(1, a.charges);
    var item = player.getInventory().getItemInOffHand();
    assertEquals("seraph", item.getItemMeta().getItemModel().getKey());
    assertFalse(item.getItemMeta().getEnchantmentGlintOverride());
    assertTrue(
        plugin.items.description(MythicType.NEPHILIM).stream()
            .noneMatch(s -> s.contains("Judgment")));
    assertTrue(
        plugin.items.description(MythicType.SERAPH).stream().anyMatch(s -> s.contains("Judgment")));
    assertFalse(plugin.protection.recover(MythicType.NEPHILIM).contains("crafted again"));
    assertNotNull(plugin.store.artifacts.get(a.id));
  }

  @Test
  void powerHealthRegenAndStateSurviveReloadWithoutHealing() {
    var a = bind(player, MythicType.SERAPH);
    ticks(1);
    assertEquals(40, max(player));
    assertEquals(20, player.getHealth());
    a.holyPower = 10.5;
    a.holyRecoveryTicks = 0;
    ticks(19);
    assertEquals(10.5, a.holyPower);
    assertEquals(22.1, max(player), 1e-6);
    ticks(1);
    assertEquals(11.5, a.holyPower);
    assertEquals(20, player.getHealth());
    a.holyRecoveryTicks = 13;
    plugin.store.save();
    var loaded = new StateStore(plugin.getDataFolder().toPath()).artifacts.get(a.id);
    assertEquals(11.5, loaded.holyPower);
    assertEquals(13, loaded.holyRecoveryTicks);
    player.setHealth(22);
    a.holyPower = 0;
    ticks(1);
    assertEquals(20, player.getHealth());
    plugin.angels.depart(player);
    ticks(1);
    assertEquals(a.holyPower, plugin.store.artifacts.get(a.id).holyPower);
  }

  @ParameterizedTest
  @EnumSource(
      value = MythicType.class,
      names = {"SERAPH", "NEPHILIM"})
  void revivalRechargesWithoutUndeadLossOrConsumingVanillaTotems(MythicType type) {
    var a = bind(player, type);
    ticks(1);
    player.getInventory().setItemInMainHand(new ItemStack(Material.TOTEM_OF_UNDYING));
    var bridge = mock(NativeBridge.class);
    plugin.nativeBridge = bridge;
    var event = new EntityDamageEvent(player, EntityDamageEvent.DamageCause.CUSTOM, 100);
    f.server.getPluginManager().callEvent(event);
    assertFalse(event.isCancelled());
    assertEquals(0, event.getFinalDamage());
    assertEquals(0, a.charges);
    assertEquals(12000, a.revivalTicksRemaining);
    assertEquals(1, player.getHealth());
    assertEquals(40, player.getAbsorptionAmount());
    assertEquals(0, a.healthDeficit);
    assertEquals(4, player.getPotionEffect(PotionEffectType.REGENERATION).getAmplifier());
    assertEquals(60, player.getPotionEffect(PotionEffectType.REGENERATION).getDuration());
    assertTrue(player.getPotionEffect(PotionEffectType.ABSORPTION).isInfinite());
    assertEquals(Material.TOTEM_OF_UNDYING, player.getInventory().getItemInMainHand().getType());
    verify(bridge).revivalAnimation(eq(player), argThat(s -> Items.type(s) == type));
    var exhausted = new EntityDamageEvent(player, EntityDamageEvent.DamageCause.CUSTOM, 100);
    f.server.getPluginManager().callEvent(exhausted);
    assertFalse(plugin.combat.revived(exhausted));
    plugin.store.dawn(player.getWorld(), 3, 1);
    player.getWorld().setFullTime(24000);
    plugin.store.dawn(player.getWorld(), 3, 1);
    assertEquals(12000, a.revivalTicksRemaining);
    a.revivalTicksRemaining = 2;
    plugin.angels.tick();
    assertEquals(1, a.revivalTicksRemaining);
    assertEquals(0, a.charges);
    plugin.angels.tick();
    assertEquals(0, a.revivalTicksRemaining);
    assertEquals(1, a.charges);
    plugin.angels.depart(player);
    assertEquals(40, player.getAbsorptionAmount());
    when(bridge.removeOfflineItems(anySet())).thenReturn(new NativeBridge.OfflineCleanup(0, 0, 0));
    plugin.protection.recover(type);
    assertFalse(player.hasPotionEffect(PotionEffectType.ABSORPTION));
  }

  @Test
  void nephilimRevivalPausesDuringLogoutAndDeath() {
    var heart = bind(player, MythicType.NEPHILIM);
    var event = new EntityDamageEvent(player, EntityDamageEvent.DamageCause.CUSTOM, 100);
    f.server.getPluginManager().callEvent(event);
    plugin.angels.tick();
    assertEquals(11999, heart.revivalTicksRemaining);

    f.server.getPlayerList().disconnectPlayer(player);
    plugin.angels.tick();
    assertEquals(11999, heart.revivalTicksRemaining);
    f.server.addPlayer(player);
    player.setHealth(0);
    plugin.angels.tick();
    assertEquals(11999, heart.revivalTicksRemaining);
    assertSame(heart, plugin.protection.bound(player));
    player.respawn();
    plugin.angels.tick();
    assertEquals(11998, heart.revivalTicksRemaining);
  }

  @Test
  void cancelledDamageCannotSpendRevival() {
    var a = bind(player, MythicType.SERAPH);
    var event = new EntityDamageEvent(player, EntityDamageEvent.DamageCause.CUSTOM, 100);
    event.setCancelled(true);
    f.server.getPluginManager().callEvent(event);
    assertEquals(1, a.charges);
  }

  @Test
  void onlyJudgmentRequestsBonusArmorWear() throws Exception {
    var target = f.server.addPlayer();
    var bridge = mock(NativeBridge.class);
    plugin.nativeBridge = bridge;
    var damage = AngelHearts.class.getDeclaredMethod("damage", Player.class, LivingEntity.class,
        double.class, boolean.class);
    damage.setAccessible(true);
    damage.invoke(plugin.angels, player, target, 25d, false);
    verify(bridge).guardianDamage(player, target, 25d, 2);
    damage.invoke(plugin.angels, player, target, 2d, true);
    verify(bridge).trueDamage(player, target, 2d);
    verifyNoMoreInteractions(bridge);
  }

  @Test
  void revivalMakesExistingAbsorptionInfiniteWithoutStackingAndRestoresExternalBuffOnDeath() {
    bind(player, MythicType.SERAPH);
    player.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 400, 14));
    player.setAbsorptionAmount(12);
    var event = new EntityDamageEvent(player, EntityDamageEvent.DamageCause.CUSTOM, 100);
    f.server.getPluginManager().callEvent(event);
    assertFalse(event.isCancelled());
    assertEquals(0, event.getFinalDamage());
    assertEquals(40, player.getAbsorptionAmount());
    assertTrue(player.getPotionEffect(PotionEffectType.ABSORPTION).isInfinite());
    assertEquals(14, player.getPotionEffect(PotionEffectType.ABSORPTION).getAmplifier());
    die(player);
    assertFalse(player.getPotionEffect(PotionEffectType.ABSORPTION).isInfinite());
    assertEquals(14, player.getPotionEffect(PotionEffectType.ABSORPTION).getAmplifier());
  }

  @Test
  void nephilimGetsCurseOnlyAndWitherPenaltiesPreserveExternalEffects() {
    bind(player, MythicType.NEPHILIM);
    player.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 200, 0));
    player.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 200, 1));
    ticks(10);
    assertEquals(20, max(player));
    assertTrue(player.hasPotionEffect(PotionEffectType.FIRE_RESISTANCE));
    assertTrue(player.hasPotionEffect(PotionEffectType.REGENERATION));
    assertEquals(0, player.getPotionEffect(PotionEffectType.WEAKNESS).getAmplifier());
    player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 400, 3));
    player.removePotionEffect(PotionEffectType.WITHER);
    ticks(10);
    assertFalse(player.hasPotionEffect(PotionEffectType.WEAKNESS));
    assertEquals(3, player.getPotionEffect(PotionEffectType.SLOWNESS).getAmplifier());
    player.setSneaking(true);
    var event =
        new PlayerInteractEvent(
            player,
            Action.RIGHT_CLICK_AIR,
            player.getInventory().getItemInOffHand(),
            null,
            BlockFace.SELF,
            EquipmentSlot.OFF_HAND);
    plugin.abilities.use(event);
    assertNotEquals(Event.Result.ALLOW, event.useItemInHand());
  }

  @Test
  void sharingHalvesDurationOnceAcrossWorldsPreservesStrongerAndFiltersTypes() {
    bind(player, MythicType.SERAPH);
    var child = f.server.addPlayer();
    bind(child, MythicType.NEPHILIM);
    var far = f.server.addPlayer();
    bind(far, MythicType.NEPHILIM);
    far.teleport(new Location(f.server.addSimpleWorld("angel_elsewhere"), 0, 64, 0));
    plugin.settings.set(
        MythicType.NEPHILIM,
        plugin.settings.specs(MythicType.NEPHILIM).stream()
            .filter(s -> s.key().equals("sharing"))
            .findFirst()
            .orElseThrow(),
        0);
    child.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 300, 2));
    plugin.settings.set(
        MythicType.NEPHILIM,
        plugin.settings.specs(MythicType.NEPHILIM).stream()
            .filter(s -> s.key().equals("sharing"))
            .findFirst()
            .orElseThrow(),
        1);
    player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 200, 1, false));
    f.server.getScheduler().performOneTick();
    assertEquals(2, child.getPotionEffect(PotionEffectType.SPEED).getAmplifier());
    assertEquals(1, far.getPotionEffect(PotionEffectType.SPEED).getAmplifier());
    assertTrue(far.getPotionEffect(PotionEffectType.SPEED).getDuration() <= 100);
    assertEquals(1, player.getPotionEffect(PotionEffectType.SPEED).getAmplifier());
    player.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, 200, 1));
    f.server.getScheduler().performOneTick();
    assertFalse(child.hasPotionEffect(PotionEffectType.HASTE));
    player.addPotionEffect(
        new PotionEffect(PotionEffectType.NIGHT_VISION, PotionEffect.INFINITE_DURATION, 0, false));
    f.server.getScheduler().performOneTick();
    assertTrue(far.getPotionEffect(PotionEffectType.NIGHT_VISION).isInfinite());
  }

  @Test
  void nephilimSharesExternalAbsorptionAndKeepsRevivalAbsorptionPrivate() {
    bind(player, MythicType.SERAPH);
    var child = f.server.addPlayer();
    bind(child, MythicType.NEPHILIM);
    child.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 200, 1, false));
    f.server.getScheduler().performOneTick();
    var shared = player.getPotionEffect(PotionEffectType.ABSORPTION);
    assertNotNull(shared);
    assertEquals(1, shared.getAmplifier());
    assertEquals(100, shared.getDuration(), 1);
    assertTrue(child.getPotionEffect(PotionEffectType.ABSORPTION).getDuration() > 100);
    player.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 200, 2, false));
    f.server.getScheduler().performOneTick();
    assertEquals(2, child.getPotionEffect(PotionEffectType.ABSORPTION).getAmplifier());
    child.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, -1, 4, true));
    f.server.getScheduler().performOneTick();
    assertEquals(2, player.getPotionEffect(PotionEffectType.ABSORPTION).getAmplifier());
  }

  @Test
  void instantHealingSharesHalfActualHealingWithoutRecursionOrCancelledHealing() {
    bind(player, MythicType.SERAPH);
    var child = f.server.addPlayer();
    bind(child, MythicType.NEPHILIM);
    player.setHealth(18);
    child.setHealth(10);
    plugin.angels.instant(new EntityEffectTickEvent(player, PotionEffectType.INSTANT_HEALTH, 0));
    plugin.angels.heal(
        new EntityRegainHealthEvent(player, 8, EntityRegainHealthEvent.RegainReason.MAGIC));
    assertEquals(11, child.getHealth());
    assertEquals(18, player.getHealth());
    plugin.angels.heal(
        new EntityRegainHealthEvent(player, 8, EntityRegainHealthEvent.RegainReason.MAGIC));
    assertEquals(11, child.getHealth());
  }

  @Test
  void dashScalesPowerVelocityCooldownAndWaitsForReleaseAtMaximum() throws Exception {
    var a = bind(player, MythicType.SERAPH);
    assertFalse(plugin.angels.dash(player, a, 9));
    assertEquals(100, a.holyPower);
    assertTrue(plugin.angels.dash(player, a, 10));
    assertEquals(95, a.holyPower);
    assertEquals(60, a.cooldowns.get("dash"));
    assertEquals(1.2, player.getVelocity().length(), 1e-6);
    assertFalse(plugin.angels.dash(player, a, 60));
    a.cooldowns.clear();
    assertTrue(plugin.angels.dash(player, a, 60));
    assertEquals(65, a.holyPower);
    assertEquals(360, a.cooldowns.get("dash"));
    assertEquals(3, player.getVelocity().length(), 1e-6);
    a.cooldowns.clear();
    plugin.angels.purge();
    var use =
        new PlayerInteractEvent(
            player,
            Action.RIGHT_CLICK_AIR,
            player.getInventory().getItemInOffHand(),
            null,
            BlockFace.SELF,
            EquipmentSlot.OFF_HAND);
    plugin.abilities.use(use);
    player.startUsingItem(EquipmentSlot.OFF_HAND);
    assertEquals(Event.Result.ALLOW, use.useItemInHand());
    assertNotNull(
        ((Map<?, ?>) field(plugin.abilities, "charges")).get(player.getUniqueId()),
        "initial charge");
    // MockBukkit's inherited use method reads its separate LivingEntity equipment fixture.
    var equipmentField =
        org.mockbukkit.mockbukkit.entity.LivingEntityMock.class.getDeclaredField("equipment");
    equipmentField.setAccessible(true);
    ((EntityEquipment) equipmentField.get(player))
        .setItemInOffHand(player.getInventory().getItemInOffHand());
    player.startUsingItem(EquipmentSlot.OFF_HAND);
    assertTrue(player.hasActiveItem());
    for (int i = 0; i < 65; i++) plugin.abilities.tick();
    assertEquals(65, a.holyPower);
    assertTrue(a.cooldowns.isEmpty());
    var charges = (Map<?, ?>) field(plugin.abilities, "charges");
    var charge = charges.get(player.getUniqueId());
    assertNotNull(charge);
    assertEquals(60d, field(charge, "work"));
    plugin.abilities.stop(
        new io.papermc.paper.event.player.PlayerStopUsingItemEvent(
            player, player.getInventory().getItemInOffHand(), 60));
    f.server.getScheduler().performOneTick();
    assertEquals(35, a.holyPower);
  }

  @Test
  void actualDamagePreservesChargeAndSwitchingModesStartsFresh() throws Exception {
    var a = bind(player, MythicType.SERAPH);
    var use =
        new PlayerInteractEvent(
            player,
            Action.RIGHT_CLICK_AIR,
            player.getInventory().getItemInOffHand(),
            null,
            BlockFace.SELF,
            EquipmentSlot.OFF_HAND);
    plugin.abilities.use(use);
    player.startUsingItem(EquipmentSlot.OFF_HAND);
    plugin.abilities.tick();
    player.setSneaking(true);
    plugin.abilities.use(use);
    var charge = ((Map<?, ?>) field(plugin.abilities, "charges")).get(player.getUniqueId());
    assertEquals(0d, field(charge, "work"));
    assertEquals(true, field(charge, "summoning"));
    f.server
        .getPluginManager()
        .callEvent(new EntityDamageEvent(player, EntityDamageEvent.DamageCause.CUSTOM, 1));
    assertSame(charge, ((Map<?, ?>) field(plugin.abilities, "charges")).get(player.getUniqueId()));
    assertFalse((boolean) field(charge, "suspended"));
    assertEquals(100, a.holyPower);
    assertTrue(a.cooldowns.isEmpty());
  }

  @Test
  void conversionUsesRealKillCreditAndPrimaryDeathClearsTheFaction() {
    var seraph = bind(player, MythicType.SERAPH);
    var undead = f.server.addPlayer();
    var blazing = bind(undead, MythicType.BLAZING);
    player.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND_SWORD));
    undead.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND_SWORD));
    var child = f.server.addPlayer();
    plugin.protection.curse(child, seraph);
    var old = plugin.protection.bound(child);
    plugin.abilities.attacked(melee(undead, child, false));
    die(child);
    var converted = plugin.protection.bound(child);
    assertEquals(MythicType.WITHERED, converted.type);
    assertEquals(blazing.id, converted.parent);
    assertFalse(plugin.store.artifacts.containsKey(old.id));
    assertEquals(1, plugin.store.infected(blazing.id));
    plugin.abilities.attacked(melee(player, child, false));
    die(child);
    assertEquals(MythicType.NEPHILIM, plugin.protection.bound(child).type);
    assertEquals(0, plugin.store.infected(blazing.id));
    plugin.abilities.attacked(melee(undead, player, false));
    die(player);
    assertNull(plugin.protection.bound(player));
    assertNull(plugin.protection.bound(child));
    assertFalse(plugin.store.artifacts.containsKey(seraph.id));
    assertSame(blazing, plugin.protection.bound(undead));
  }

  @Test
  void primaryRecoveryClearsChildrenAndPowerButRetainsOtherFaction() {
    var seraph = bind(player, MythicType.SERAPH);
    ticks(1);
    var child = f.server.addPlayer();
    plugin.protection.curse(child, seraph);
    var undead = f.server.addPlayer();
    var blazing = bind(undead, MythicType.BLAZING);
    plugin.protection.recover(MythicType.SERAPH);
    assertNull(plugin.protection.bound(player));
    assertNull(plugin.protection.bound(child));
    assertEquals(blazing, plugin.protection.bound(undead));
    assertEquals(20, max(player));
  }

  @Test
  void criticalBonusSpendsOnceOnlyOnSuccessfulRealSneakingCritical() {
    var a = bind(player, MythicType.SERAPH);
    var target = f.server.addPlayer();
    player.setSneaking(true);
    var bridge = mock(NativeBridge.class);
    plugin.nativeBridge = bridge;
    var event = melee(player, target, true);
    plugin.angels.critical(event);
    assertEquals(110, event.getDamage());
    plugin.angels.criticalResult(event);
    assertEquals(95, a.holyPower);
    plugin.angels.criticalResult(event);
    assertEquals(95, a.holyPower);
    verify(bridge).holyLightning(target);
    var cancelled = melee(player, target, true);
    plugin.angels.critical(cancelled);
    cancelled.setCancelled(true);
    plugin.angels.criticalResult(cancelled);
    assertEquals(95, a.holyPower);
    var ordinary = melee(player, target, false);
    plugin.angels.critical(ordinary);
    plugin.angels.criticalResult(ordinary);
    assertEquals(100, ordinary.getDamage());
    assertEquals(95, a.holyPower);
    player.setSneaking(false);
    var standing = melee(player, target, true);
    plugin.angels.critical(standing);
    assertEquals(100, standing.getDamage());
  }

  @Test
  void criticalAxeDeathKeepsChildBoundAndChildKillsInfectHumans() {
    var parent = bind(player, MythicType.SERAPH);
    var child = f.server.addPlayer();
    plugin.protection.curse(child, parent);
    var heart = plugin.protection.bound(child);
    var human = f.server.addPlayer();
    human.getInventory().setItemInMainHand(new ItemStack(Material.IRON_AXE));
    var lethal = melee(human, child, true);
    f.server.getPluginManager().callEvent(lethal);
    assertFalse(lethal.isCancelled());
    assertEquals(0, lethal.getFinalDamage());
    assertEquals(0, heart.charges);
    assertEquals(heart, plugin.protection.bound(child));
    plugin.abilities.attacked(melee(child, human, false));
    die(human);
    assertEquals(MythicType.NEPHILIM, plugin.protection.bound(human).type);
    assertEquals(parent.id, plugin.protection.bound(human).parent);
    var unbound = f.server.addPlayer();
    unbound.getInventory().setItemInMainHand(new ItemStack(Material.IRON_AXE));
    plugin.abilities.attacked(melee(unbound, child, true));
    die(child);
    assertSame(heart, plugin.protection.bound(child));
    assertSame(heart, plugin.store.artifacts.get(heart.id));
  }

  @Test
  void holyFireCannotInheritSmiteDamage() throws Exception {
    bind(player, MythicType.SERAPH);
    var target = f.server.addPlayer();
    bind(target, MythicType.WITHERED);
    var sword = new ItemStack(Material.DIAMOND_SWORD);
    sword.addUnsafeEnchantment(org.bukkit.enchantments.Enchantment.SMITE, 5);
    player.getInventory().setItemInMainHand(sword);
    var method =
        AngelHearts.class.getDeclaredMethod(
            "damage", Player.class, LivingEntity.class, double.class, boolean.class);
    method.setAccessible(true);
    method.invoke(plugin.angels, player, target, 2d, true);
    assertEquals(18, target.getHealth());
    assertEquals(2, target.getLastDamageCause().getDamage());
  }

  @Test
  void aSharedEffectPromotedFromHiddenEffectsCannotShareAgain() {
    bind(player, MythicType.SERAPH);
    var other = f.server.addPlayer();
    bind(other, MythicType.NEPHILIM);
    var effect = new PotionEffect(PotionEffectType.STRENGTH, 100, 0);
    plugin.angels.potion(
        new EntityPotionEffectEvent(
            player,
            null,
            effect,
            null,
            EntityPotionEffectEvent.Cause.EXPIRATION,
            EntityPotionEffectEvent.Action.CHANGED,
            true));
    f.server.getScheduler().performOneTick();
    assertFalse(other.hasPotionEffect(PotionEffectType.STRENGTH));
  }
}
