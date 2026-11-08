package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.*;
import net.kyori.adventure.text.*;
import net.kyori.adventure.text.format.*;
import org.bukkit.GameMode;
import org.bukkit.entity.*;
import org.bukkit.persistence.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.potion.*;
import org.junit.jupiter.api.*;

class DeathMessagesTest {
  GameplayTest f;
  MythicItemsPlugin plugin;
  Player victim;

  @BeforeEach
  void setup() {
    f = new GameplayTest();
    f.setup();
    plugin = f.plugin;
    victim = mock(Player.class);
    when(victim.getUniqueId()).thenReturn(UUID.randomUUID());
    when(victim.displayName()).thenReturn(Component.text("Victim"));
  }

  @AfterEach
  void cleanup() {
    f.cleanup();
  }

  EntityDamageByEntityEvent hit(Player owner) {
    var event = mock(EntityDamageByEntityEvent.class);
    when(event.getDamager()).thenReturn(owner);
    when(event.getEntity()).thenReturn(victim);
    when(event.getFinalDamage()).thenReturn(30d);
    when(event.getCause()).thenReturn(EntityDamageEvent.DamageCause.ENTITY_ATTACK);
    return event;
  }

  PlayerDeathEvent death(EntityDamageEvent cause) {
    when(victim.getLastDamageCause()).thenReturn(cause);
    var event = mock(PlayerDeathEvent.class);
    when(event.getEntity()).thenReturn(victim);
    when(event.deathMessage()).thenReturn(Component.text("Original"));
    plugin.deaths.death(event);
    return event;
  }

  void combatTarget() {
    when(victim.getScoreboard()).thenReturn(f.player.getScoreboard());
    when(victim.getName()).thenReturn("Victim");
    when(victim.getPersistentDataContainer()).thenReturn(mock(PersistentDataContainer.class));
    when(victim.getGameMode()).thenReturn(GameMode.SURVIVAL);
    when(victim.getType()).thenReturn(EntityType.PLAYER);
    when(victim.getWorld()).thenReturn(f.player.getWorld());
    when(victim.getLocation()).thenAnswer(unused -> f.player.getLocation().clone().add(2, 0, 0));
  }

  @Test
  void ownedSummonsAndSalvoUseTheirSourceMetadata() {
    combatTarget();
    Entity[] sources = {mock(Creaking.class), mock(EvokerFangs.class), mock(Zombie.class),
        mock(WitherSkull.class), mock(Arrow.class)};
    MythicAttack[] expected = {MythicAttack.GARDEN, MythicAttack.FANGS, MythicAttack.LEGION,
        MythicAttack.SALVO, MythicAttack.LEGION};
    for (int i = 0; i < sources.length; i++) {
      Entity source = sources[i];
      var data = mock(PersistentDataContainer.class);
      when(source.getPersistentDataContainer()).thenReturn(data);
      if (source instanceof WitherSkull skull) {
        when(skull.getShooter()).thenReturn(f.player);
        when(data.has(new org.bukkit.NamespacedKey("mythicitems", "skull"))).thenReturn(true);
      } else if (source instanceof Arrow arrow) {
        Skeleton skeleton = mock(Skeleton.class);
        when(skeleton.getPersistentDataContainer()).thenReturn(data);
        when(arrow.getShooter()).thenReturn(skeleton);
        when(data.get(Summons.OWNER, PersistentDataType.STRING)).thenReturn(f.player.getUniqueId().toString());
      } else {
        when(data.get(Summons.OWNER, PersistentDataType.STRING)).thenReturn(f.player.getUniqueId().toString());
      }
      var event = hit(f.player);
      when(event.getDamager()).thenReturn(source);
      plugin.abilities.attacked(event);
      verify(death(event)).deathMessage(expected[i].message(victim.displayName(), f.player.displayName()));
    }
  }

  @Test
  void blazingMeleeIsDistinctFromScopedAbilityDamageAndPlainMelee() {
    combatTarget();
    var plain = hit(f.player);
    plugin.abilities.attacked(plain);
    verify(death(plain), never()).deathMessage(any(Component.class));
    var heart = plugin.store.create(MythicType.BLAZING);
    plugin.protection.bind(f.player, heart);
    var melee = hit(f.player);
    plugin.abilities.attacked(melee);
    verify(death(melee)).deathMessage(MythicAttack.INFECTION.message(victim.displayName(), f.player.displayName()));
    var ability = hit(f.player);
    plugin.deaths.damage(f.player, victim, MythicAttack.REND, () -> {
      plugin.abilities.attacked(ability);
      plugin.deaths.damage(ability);
    });
    verify(death(ability)).deathMessage(MythicAttack.REND.message(victim.displayName(), f.player.displayName()));
  }

  @Test
  void onlyEmpoweredSmiteSelectsTheSmiteMessage() {
    combatTarget();
    var heart = plugin.store.create(MythicType.SERAPH);
    plugin.protection.bind(f.player, heart);
    heart.holyPower = 100;
    f.player.setSneaking(true);
    var smite = hit(f.player);
    when(smite.isCritical()).thenReturn(true);
    plugin.angels.critical(smite);
    plugin.abilities.attacked(smite);
    verify(death(smite)).deathMessage(MythicAttack.SMITE.message(victim.displayName(), f.player.displayName()));
    var ordinary = hit(f.player);
    plugin.angels.critical(ordinary);
    plugin.abilities.attacked(ordinary);
    verify(death(ordinary), never()).deathMessage(any(Component.class));
  }

  @Test
  void everyMessageHasExactWordingAndJudgmentsArgumentLayout() {
    String[] expected = {
      "%1$s was electrocuted by %2$s", "%1$s was violently boiled by %2$s",
      "%1$s was obliterated by a sonic blast from %2$s",
      "%1$s had their life force drained by %2$s",
      "%1$s was reclaimed by %2$s's pale garden", "%1$s was dragged under by %2$s",
      "%1$s was shattered by %2$s", "%1$s was purified by %2$s",
      "%1$s perceived %2$s's true form", "%1$s was smote by %2$s",
      "%1$s was swept away by %2$s", "%1$s was shredded by %2$s",
      "%1$s was infected by %2$s", "%1$s was overwhelmed by %2$s's haunting legion",
      "%1$s was torn apart by %2$s's lacerating winds"
    };
    Component killer = Component.text("Killer");
    for (var attack : MythicAttack.values()) {
      var message = attack.message(victim.displayName(), killer);
      assertEquals(expected[attack.ordinal()], message.fallback());
      assertEquals(victim.displayName(), message.arguments().getFirst().value());
      assertEquals(killer, message.arguments().get(1).value());
      // Same replacement used by Judgment: only argument 1 becomes obfuscated.
      List<ComponentLike> arguments = new ArrayList<>();
      for (var argument : message.arguments()) arguments.add((ComponentLike) argument.value());
      arguments.set(1, Component.text("ABCDEFGH", NamedTextColor.WHITE, TextDecoration.OBFUSCATED));
      var masked = message.arguments(arguments);
      assertEquals(message.fallback(), masked.fallback());
      assertFalse(masked.toString().contains("Killer"));
      assertEquals(TextDecoration.State.TRUE,
          ((Component) masked.arguments().get(1).value()).decoration(TextDecoration.OBFUSCATED));
    }
  }

  @Test
  void scopedDamageSelectsEachMessageAndPreservesKillerCredit() {
    for (var attack : MythicAttack.values()) {
      var hit = hit(f.player);
      plugin.deaths.damage(f.player, victim, attack, () -> plugin.deaths.damage(hit));
      var death = death(hit);
      verify(death).deathMessage(attack.message(victim.displayName(), f.player.displayName()));
    }
    verify(victim, times(MythicAttack.values().length)).setKiller(f.player);
  }

  @Test
  void nestedScopesAndExceptionsCannotLeakToLaterHits() {
    var outer = hit(f.player);
    var inner = hit(f.player);
    plugin.deaths.damage(f.player, victim, MythicAttack.LASER, () -> {
      plugin.deaths.damage(f.player, victim, MythicAttack.BLAST, () -> plugin.deaths.damage(inner));
      plugin.deaths.damage(outer);
    });
    verify(death(inner)).deathMessage(MythicAttack.BLAST.message(victim.displayName(), f.player.displayName()));
    verify(death(outer)).deathMessage(MythicAttack.LASER.message(victim.displayName(), f.player.displayName()));
    assertThrows(IllegalStateException.class, () -> plugin.deaths.damage(f.player, victim,
        MythicAttack.REND, () -> { throw new IllegalStateException(); }));
    var unrelated = hit(f.player);
    plugin.deaths.damage(unrelated);
    verify(death(unrelated), never()).deathMessage(any(Component.class));
  }

  @Test
  void environmentalDeathsCancelledHitsAndRevivalKeepTheirMessages() {
    var hit = hit(f.player);
    plugin.deaths.damage(f.player, victim, MythicAttack.LASER, () -> plugin.deaths.damage(hit));
    var fall = mock(EntityDamageEvent.class);
    when(fall.getEntity()).thenReturn(victim);
    when(fall.getFinalDamage()).thenReturn(30d);
    verify(death(fall), never()).deathMessage(any(Component.class));
    when(hit.isCancelled()).thenReturn(true);
    verify(death(hit), never()).deathMessage(any(Component.class));
    var revived = hit(f.player);
    plugin.deaths.mark(revived, f.player, MythicAttack.SMITE);
    when(revived.getFinalDamage()).thenReturn(0d);
    verify(death(revived), never()).deathMessage(any(Component.class));
  }

  @Test
  void suppressedMessagesStaySuppressedAndQuitClearsAttribution() {
    var hit = hit(f.player);
    plugin.deaths.mark(hit, f.player, MythicAttack.FANGS);
    when(victim.getLastDamageCause()).thenReturn(hit);
    var death = mock(PlayerDeathEvent.class);
    when(death.getEntity()).thenReturn(victim);
    plugin.deaths.death(death);
    verify(death, never()).deathMessage(any(Component.class));
    plugin.deaths.mark(hit, f.player, MythicAttack.LEGION);
    var quit = mock(PlayerQuitEvent.class);
    when(quit.getPlayer()).thenReturn(victim);
    plugin.deaths.quit(quit);
    verify(death(hit), never()).deathMessage(any(Component.class));
  }

  EntityPotionEffectEvent effect(PotionEffect next, boolean override) {
    var event = mock(EntityPotionEffectEvent.class);
    when(event.getEntity()).thenReturn(victim);
    when(event.getModifiedType()).thenReturn(PotionEffectType.WITHER);
    when(event.getOldEffect()).thenReturn(new PotionEffect(PotionEffectType.WITHER, 10, 0));
    when(event.getNewEffect()).thenReturn(next);
    when(event.isOverride()).thenReturn(override);
    return event;
  }

  EntityDamageEvent witherHit() {
    var hit = mock(EntityDamageEvent.class);
    when(hit.getEntity()).thenReturn(victim);
    when(hit.getFinalDamage()).thenReturn(30d);
    when(hit.getCause()).thenReturn(EntityDamageEvent.DamageCause.WITHER);
    when(victim.hasPotionEffect(PotionEffectType.WITHER)).thenReturn(true);
    plugin.deaths.damage(hit);
    return hit;
  }

  void infect() {
    plugin.deaths.wither(f.player, victim, () -> plugin.deaths.effect(
        effect(new PotionEffect(PotionEffectType.WITHER, 40, 1), true)));
  }

  @Test
  void ongoingWitherHasRealOwnerAndInfectionMessage() {
    infect();
    verify(death(witherHit())).deathMessage(
        MythicAttack.INFECTION.message(victim.displayName(), f.player.displayName()));
    verify(victim).setKiller(f.player);
  }

  @Test
  void witherRemovalReplacementAndExpiryClearAttribution() {
    infect();
    plugin.deaths.effect(effect(null, true));
    verify(death(witherHit()), never()).deathMessage(any(Component.class));
    infect();
    plugin.deaths.effect(effect(new PotionEffect(PotionEffectType.WITHER, 100, 2), true));
    verify(death(witherHit()), never()).deathMessage(any(Component.class));
    infect();
    plugin.store.gameTick += 40;
    verify(death(witherHit()), never()).deathMessage(any(Component.class));
    verify(victim, never()).setKiller(any());
  }

  @Test
  void rejectedReplacementDoesNotStealExistingWither() {
    infect();
    plugin.deaths.effect(effect(new PotionEffect(PotionEffectType.WITHER, 5, 0), false));
    verify(death(witherHit())).deathMessage(
        MythicAttack.INFECTION.message(victim.displayName(), f.player.displayName()));
  }
}
