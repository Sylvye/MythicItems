package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.junit.jupiter.api.*;

class CombatPatchTest {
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

  StateStore.Artifact bind(Player player, MythicType type) {
    var a = p.store.create(type);
    p.protection.bind(player, a);
    return a;
  }

  @Test
  void factionsApplyToEveryAbilityAndLegionButNotOrdinaryMelee() {
    var blazing = bind(f.player, MythicType.BLAZING);
    var withered = f.server.addPlayer();
    p.protection.curse(withered, blazing);
    var seraph = f.server.addPlayer();
    var angel = bind(seraph, MythicType.SERAPH);
    var nephilim = f.server.addPlayer();
    p.protection.curse(nephilim, angel);
    var human = f.server.addPlayer();
    for (Player target : List.of(seraph, nephilim, human))
      assertTrue(p.abilities.eligibleWild(f.player, target));
    assertFalse(p.abilities.eligibleWild(f.player, withered));
    assertFalse(p.abilities.eligibleWild(seraph, nephilim));
    assertTrue(p.abilities.eligibleWild(seraph, withered));
    assertTrue(p.abilities.eligibleWild(human, f.player));
    var legion = (Summons) field(p.abilities, "summons");
    var zombie = mock(Zombie.class);
    assertTrue(legion.canAttack(zombie, f.player, seraph));
    assertFalse(legion.canAttack(zombie, f.player, withered));
    f.player
        .getInventory()
        .setItemInMainHand(new org.bukkit.inventory.ItemStack(Material.IRON_SWORD));
    var event =
        new EntityDamageByEntityEvent(
            f.player, withered, EntityDamageEvent.DamageCause.ENTITY_ATTACK, 1);
    p.abilities.attack(event);
    assertFalse(event.isCancelled());
    var lethal = new EntityDamageEvent(f.player, EntityDamageEvent.DamageCause.CUSTOM, 100);
    p.hearts.damage(lethal);
    assertTrue(seraph.getVelocity().getY() > 0);
    assertEquals(0, withered.getVelocity().lengthSquared());
  }

  @Test
  void inputOverridesPoseAndGraceExpiresAtConfiguredBoundary() {
    bind(f.player, MythicType.SERAPH);
    var input = mock(Input.class);
    when(input.isSneak()).thenReturn(true);
    p.angels.input(new PlayerInputEvent(f.player, input));
    assertFalse(f.player.isSneaking());
    assertTrue(p.angels.smiteSneaking(f.player));
    when(input.isSneak()).thenReturn(false);
    p.angels.input(new PlayerInputEvent(f.player, input));
    assertTrue(p.angels.smiteSneaking(f.player));
    p.store.gameTick++;
    assertTrue(p.angels.smiteSneaking(f.player));
    p.store.gameTick++;
    assertFalse(p.angels.smiteSneaking(f.player));
    var spec =
        p.settings.specs(MythicType.SERAPH).stream()
            .filter(s -> s.key().equals("critical-sneak-grace"))
            .findFirst()
            .orElseThrow();
    p.settings.set(MythicType.SERAPH, spec, 0);
    p.angels.sneakChanged(new PlayerToggleSneakEvent(f.player, true));
    p.angels.sneakChanged(new PlayerToggleSneakEvent(f.player, false));
    assertFalse(p.angels.smiteSneaking(f.player));
    p.settings.set(MythicType.SERAPH, spec, .25);
    p.angels.sneakChanged(new PlayerToggleSneakEvent(f.player, true));
    p.angels.sneakChanged(new PlayerToggleSneakEvent(f.player, false));
    p.store.gameTick += 4;
    assertTrue(p.angels.smiteSneaking(f.player));
    p.store.gameTick++;
    assertFalse(p.angels.smiteSneaking(f.player));
    p.angels.depart(f.player);
    assertFalse(p.angels.smiteSneaking(f.player));
  }

  @Test
  void fullyMitigatedHitsStillLandUnlessShieldBlockedOrCancelled() {
    var damage = mock(EntityDamageEvent.class);
    var blocking = EntityDamageEvent.DamageModifier.BLOCKING;
    when(damage.getDamage()).thenReturn(2d);
    when(damage.getFinalDamage()).thenReturn(0d);
    assertTrue(p.combat.landed(damage));
    assertFalse(p.combat.accepted(damage));
    when(damage.getDamage(blocking)).thenReturn(-2d);
    assertFalse(p.combat.landed(damage));
    when(damage.getDamage(blocking)).thenReturn(0d);
    var hurtCooldown = EntityDamageEvent.DamageModifier.INVULNERABILITY_REDUCTION;
    when(damage.getDamage(hurtCooldown)).thenReturn(-2d);
    assertFalse(p.combat.landed(damage));
    when(damage.getDamage(hurtCooldown)).thenReturn(0d);
    when(damage.isCancelled()).thenReturn(true);
    assertFalse(p.combat.landed(damage));
    when(damage.isCancelled()).thenReturn(false);
    when(damage.getDamage()).thenReturn(0d);
    assertFalse(p.combat.landed(damage));
  }

  @Test
  void revivalIsAcceptedOnceAndDeathResetsOnlyCharge() {
    var a = bind(f.player, MythicType.SERAPH);
    var bridge = mock(NativeBridge.class);
    p.nativeBridge = bridge;
    var event = new EntityDamageEvent(f.player, EntityDamageEvent.DamageCause.CUSTOM, 100);
    p.angels.revival(event);
    assertFalse(event.isCancelled());
    assertEquals(0, event.getFinalDamage());
    assertTrue(p.combat.accepted(event));
    p.combat.revive(event);
    assertTrue(p.combat.revived(event));
    verify(bridge, times(1)).revivalAnimation(eq(f.player), any());
    assertEquals(0, a.charges);
    event.setCancelled(true);
    assertFalse(p.combat.accepted(event));
    a.holyPower = 37.5;
    a.cooldowns.put("sword", 900L);
    var death =
        new PlayerDeathEvent(
            f.player,
            org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.GENERIC).build(),
            new ArrayList<>(),
            0,
            net.kyori.adventure.text.Component.empty(),
            false);
    p.angels.death(death);
    assertEquals(1, a.charges);
    assertEquals(37.5, a.holyPower);
    assertEquals(900L, a.cooldowns.get("sword"));
    var cancel = new EntityDamageEvent(f.player, EntityDamageEvent.DamageCause.CUSTOM, 100);
    cancel.setCancelled(true);
    p.angels.revival(cancel);
    assertFalse(p.combat.accepted(cancel));
    assertEquals(1, a.charges);
  }

  @Test
  void smiteCommitsOnRevivalButCannotLeaveAnAxeCureMarker() {
    var seraph = bind(f.player, MythicType.SERAPH);
    var victim = f.server.addPlayer();
    bind(victim, MythicType.BLAZING);
    f.player.setSneaking(true);
    f.player
        .getInventory()
        .setItemInMainHand(new org.bukkit.inventory.ItemStack(Material.IRON_AXE));
    var helper = new AngelHeartsTest();
    var event = helper.melee(f.player, victim, true);
    p.angels.critical(event);
    p.hearts.damage(event);
    p.angels.criticalResult(event);
    assertEquals(95, seraph.holyPower);
    assertTrue(p.combat.accepted(event));
    p.abilities.attacked(event);
    assertFalse(((Set<?>) field(p.abilities, "cureHits")).contains(victim.getUniqueId()));
  }

  @Test
  void cancelledSneakTransitionDoesNotArmSmite() {
    bind(f.player, MythicType.SERAPH);
    var event = new PlayerToggleSneakEvent(f.player, true);
    event.setCancelled(true);
    f.server.getPluginManager().callEvent(event);
    assertFalse(p.angels.smiteSneaking(f.player));
  }

  @Test
  void judgmentUsesVerticalCylinderAndHorizontalFalloff() {
    bind(f.player, MythicType.SERAPH);
    var center = f.player.getLocation();
    var high = f.server.addPlayer();
    high.teleport(center.clone().add(5, 30, 0));
    var tooHigh = f.server.addPlayer();
    tooHigh.teleport(center.clone().add(0, 33, 0));
    var below = f.server.addPlayer();
    below.teleport(center.clone().add(0, -8, 0));
    assertTrue(p.angels.judgmentTargets(center, 10).contains(high));
    assertTrue(p.angels.judgmentTargets(center, 10).contains(below));
    assertFalse(p.angels.judgmentTargets(center, 10).contains(tooHigh));
    assertEquals(5, AngelHearts.horizontalDistance(center, high.getLocation()));
  }

  static Object field(Object object, String name) {
    try {
      var field = object.getClass().getDeclaredField(name);
      field.setAccessible(true);
      return field.get(object);
    } catch (ReflectiveOperationException ex) {
      throw new AssertionError(ex);
    }
  }
}
