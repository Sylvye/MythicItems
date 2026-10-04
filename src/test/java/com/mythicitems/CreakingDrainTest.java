package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import org.bukkit.NamespacedKey;
import org.bukkit.attribute.*;
import org.bukkit.entity.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffectType;
import org.junit.jupiter.api.*;

class CreakingDrainTest {
  GameplayTest fixture;
  CreakingDrain drain;
  long now;

  @BeforeEach
  void setup() {
    fixture = new GameplayTest();
    fixture.setup();
    drain = new CreakingDrain(fixture.plugin.settings, () -> now);
  }

  @AfterEach
  void cleanup() {
    fixture.cleanup();
  }

  double maximum() {
    return fixture.player.getAttribute(Attribute.MAX_HEALTH).getValue();
  }

  @Test
  void hitsStackAndRestoreAllCapacityAfterSixtySeconds() {
    drain.hit(fixture.player);
    drain.hit(fixture.player);
    assertEquals(18, maximum());
    assertEquals(18, fixture.player.getHealth());
    now = 59_999;
    drain.tick();
    assertEquals(18, maximum());
    now = 60_000;
    drain.tick();
    assertEquals(20, maximum());
    assertEquals(18, fixture.player.getHealth());
    assertFalse(fixture.player.getPersistentDataContainer().has(CreakingDrain.UNTIL));
  }

  @Test
  void EveryHitRestartsTheSharedRecoveryTimer() {
    drain.hit(fixture.player);
    now = 30_000;
    drain.hit(fixture.player);
    now = 60_000;
    drain.tick();
    assertEquals(18, maximum());
    now = 89_999;
    drain.tick();
    assertEquals(18, maximum());
    now = 90_000;
    drain.tick();
    assertEquals(20, maximum());
  }

  @Test
  void reloadRetainsTheRemainingDeadlineAndExpiredOfflineEffectsClearOnLoad() {
    drain.hit(fixture.player);
    now = 30_000;
    var restored = new CreakingDrain(fixture.plugin.settings, () -> now);
    restored.adopt(fixture.player);
    restored.tick();
    assertEquals(19, maximum());
    now = 60_000;
    restored.tick();
    assertEquals(20, maximum());
    drain.hit(fixture.player);
    now = 121_000;
    new CreakingDrain(fixture.plugin.settings, () -> now).adopt(fixture.player);
    assertEquals(20, maximum());
  }

  @Test
  void lossCannotKillByRemovingAllCapacityOrChangeBaseHealth() {
    for (int i = 0; i < 40; i++) drain.hit(fixture.player);
    assertEquals(1, maximum());
    assertEquals(1, fixture.player.getHealth());
    assertEquals(20, fixture.player.getAttribute(Attribute.MAX_HEALTH).getBaseValue());
    now = 60_000;
    drain.tick();
    assertEquals(20, maximum());
  }

  @Test
  void unrelatedHealthBonusesSurviveAndOrdinaryDamageDoesNotDelayRecovery() {
    var bonus =
        new AttributeModifier(
            new NamespacedKey("test", "bonus"), 10, AttributeModifier.Operation.ADD_NUMBER);
    fixture.player.getAttribute(Attribute.MAX_HEALTH).addModifier(bonus);
    drain.hit(fixture.player);
    assertEquals(29, maximum());
    now = 45_000;
    fixture.player.setHealth(8);
    now = 60_000;
    drain.tick();
    assertEquals(30, maximum());
    assertEquals(8, fixture.player.getHealth());
    assertNotNull(fixture.player.getAttribute(Attribute.MAX_HEALTH).getModifier(bonus.getKey()));
  }

  @Test
  void onlySuccessfulSummonedCreakingHitsDrainWithoutPoison() {
    var owner = fixture.server.addPlayer();
    var entity = fixture.player.getWorld().spawn(fixture.player.getLocation(), Zombie.class);
    var creaking = mock(Creaking.class);
    when(creaking.getPersistentDataContainer()).thenReturn(entity.getPersistentDataContainer());
    when(creaking.getUniqueId()).thenReturn(entity.getUniqueId());
    var event = mock(EntityDamageByEntityEvent.class);
    when(event.getDamager()).thenReturn(creaking);
    when(event.getEntity()).thenReturn(fixture.player);
    when(event.getFinalDamage()).thenReturn(1.0);
    fixture.plugin.abilities.attacked(event);
    assertEquals(20, maximum());
    entity
        .getPersistentDataContainer()
        .set(Summons.OWNER, PersistentDataType.STRING, owner.getUniqueId().toString());
    when(event.isCancelled()).thenReturn(true);
    fixture.plugin.abilities.attacked(event);
    assertEquals(20, maximum());
    when(event.isCancelled()).thenReturn(false);
    when(event.getFinalDamage()).thenReturn(0.0);
    fixture.plugin.abilities.attacked(event);
    assertEquals(20, maximum());
    when(event.getFinalDamage()).thenReturn(1.0);
    fixture.plugin.abilities.attacked(event);
    fixture.plugin.abilities.attacked(event);
    assertEquals(18, maximum());
    assertFalse(fixture.player.hasPotionEffect(PotionEffectType.POISON));
  }
}
