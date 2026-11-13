package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.*;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.*;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

class ZephyrSoulTest {
  GameplayTest f;
  ZephyrSoul soul;
  StateStore.Artifact artifact;
  Player owner;
  double ceiling = Double.POSITIVE_INFINITY;
  boolean physicalSupport;

  @BeforeEach
  void setup() {
    f = new GameplayTest();
    f.setup();
    f.player.teleport(new Location(f.player.getWorld(), 0, 64, 0));
    f.player.setOnGround(true);
    artifact = f.grant(MythicType.ZEPHYR);
    owner = spy(f.player);
    doReturn(true).when(owner).hasLineOfSight(any(Entity.class));
    doAnswer(i -> f.player.isOnGround()).when(owner).isOnGround();
    soul = f.plugin.abilities.zephyr;
    // MockBukkit's damage(double, Entity) changes health without firing native damage events.
    // Emit those events here; mitigation and hurt-cooldown behavior are checked on real Paper.
    f.plugin.nativeBridge =
        new NativeBridge() {
          @Override
          public boolean supported(Player player, Location feet) {
            return physicalSupport ? feet.getY() <= 64.00001 : player.isOnGround();
          }

          @Override
          public Location lift(LivingEntity entity, double y) {
            Location at = entity.getLocation();
            at.setY(Math.min(y, ceiling));
            ((org.mockbukkit.mockbukkit.entity.EntityMock) entity).setLocation(at);
            return at;
          }

          @Override
          public void guardianDamage(Player attacker, LivingEntity victim, double amount) {
            var event =
                new EntityDamageByEntityEvent(
                    attacker, victim, EntityDamageEvent.DamageCause.ENTITY_ATTACK, amount);
            assertTrue(f.plugin.combat.abilityHit(event));
            f.server.getPluginManager().callEvent(event);
            if (!event.isCancelled())
              victim.setHealth(Math.max(0, victim.getHealth() - event.getFinalDamage()));
          }
        };
  }

  @AfterEach
  void cleanup() {
    f.cleanup();
  }

  PlayerMock target(double x) {
    var target = f.server.addPlayer();
    target.teleport(new Location(owner.getWorld(), x, 64, 0));
    target.getAttribute(Attribute.MAX_HEALTH).setBaseValue(200);
    target.setHealth(200);
    return target;
  }

  void tick() {
    f.plugin.store.gameTick++;
    soul.tick();
  }

  void ticks(int n) {
    for (int i = 0; i < n; i++) tick();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void fullChargeActivatesOnceAtExactTickAndSpendsIndependentCooldown(boolean sneak)
      throws Exception {
    f.player.setSneaking(sneak);
    assertSame(artifact, f.plugin.items.state(f.player.getInventory().getItemInMainHand()));
    assertTrue(f.plugin.protection.eligible(f.player, artifact));
    assertTrue(f.player.hasPermission("mythicitems.use"));
    var use =
        new PlayerInteractEvent(
            f.player,
            Action.RIGHT_CLICK_AIR,
            f.player.getInventory().getItemInMainHand(),
            null,
            BlockFace.SELF,
            EquipmentSlot.HAND);
    f.plugin.abilities.use(use);
    assertEquals(Event.Result.ALLOW, use.useItemInHand());
    // MockBukkit reads LivingEntityMock's internal equipment, rather than the player's inventory.
    var equipment =
        org.mockbukkit.mockbukkit.entity.LivingEntityMock.class.getDeclaredField("equipment");
    equipment.setAccessible(true);
    ((EntityEquipment) equipment.get(f.player))
        .setItemInMainHand(f.player.getInventory().getItemInMainHand());
    f.player.startUsingItem(EquipmentSlot.HAND);
    assertTrue(f.player.hasActiveItem(), "held use starts");
    int duration = sneak ? 40 : 20;
    for (int i = 1; i < duration; i++) {
      f.plugin.store.gameTick++;
      f.plugin.abilities.tick();
      assertTrue(artifact.cooldowns.isEmpty());
    }
    f.plugin.store.gameTick++;
    f.plugin.abilities.tick();
    String key = sneak ? "lacerate" : "bounce";
    long cooldown = sneak ? 2400 : 400;
    assertEquals(f.plugin.store.gameTick + cooldown, artifact.cooldowns.get(key));
    assertEquals(cooldown, artifact.cooldownDurations.get(key));
    assertEquals(1, artifact.cooldowns.size());
    assertTrue(soul.busy(f.player));
    long deadline = artifact.cooldowns.get(key);
    f.plugin.abilities.entityUse(
        new PlayerInteractEntityEvent(f.player, f.player, EquipmentSlot.HAND));
    assertEquals(deadline, artifact.cooldowns.get(key));
  }

  EntityDamageEvent fall() {
    var event = new EntityDamageEvent(owner, EntityDamageEvent.DamageCause.FALL, 10);
    soul.fall(event);
    return event;
  }

  void airborne() {
    f.player.setOnGround(false);
    tick();
  }

  void land() {
    f.player.setOnGround(true);
    tick();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void bouncePreservesMaceFallDistanceThroughLaunchReboundsAndStomp(boolean stomp) {
    owner.setFallDistance(12);
    assertTrue(soul.start(owner, artifact, false));
    assertEquals(12, owner.getFallDistance());
    for (int i = 0; i < (stomp ? 1 : 4); i++) {
      airborne();
      assertEquals(12, owner.getFallDistance());
      if (stomp) soul.sneak(new PlayerToggleSneakEvent(owner, true));
      tick();
      assertEquals(12, owner.getFallDistance());
      assertTrue(fall().isCancelled());
      assertEquals(12, owner.getFallDistance());
      land();
      // MockBukkit does not perform the natural ground reset; the ability must not do it.
      assertEquals(12, owner.getFallDistance());
    }
    assertFalse(soul.busy(owner));
    assertFalse(fall().isCancelled());
  }

  @Test
  void bounceTimeoutRetainsLandingProtectionWithoutClearingMaceDistance() {
    soul.start(owner, artifact, false);
    owner.setFallDistance(12);
    airborne();
    ticks(300);
    assertEquals(12, owner.getFallDistance());
    assertTrue(fall().isCancelled());
    land();
    assertFalse(fall().isCancelled());
  }

  @Test
  void lacerateCaptureAndMovementLockDoNotEraseVictimFallDistance() {
    var victim = target(2);
    victim.setFallDistance(12);
    soul.start(owner, artifact, true);
    assertEquals(12, victim.getFallDistance());
    ticks(39);
    assertEquals(12, victim.getFallDistance());
    var move = new PlayerMoveEvent(victim, victim.getLocation(), victim.getLocation().add(1, 0, 0));
    soul.move(move);
    assertTrue(move.isCancelled());
    assertEquals(12, victim.getFallDistance());
    tick();
    assertEquals(1.2, victim.getVelocity().getY(), 1e-9);
    assertEquals(12, victim.getFallDistance());
  }

  @Test
  void bounceHasExactlyThreeReboundsAndFourLandingBursts() {
    var target = target(2);
    assertTrue(soul.start(owner, artifact, false));
    assertEquals(1, owner.getVelocity().getY(), 1e-9);
    assertEquals(1.2, owner.getVelocity().clone().setY(0).length(), 1e-9);
    assertFalse(soul.start(owner, artifact, true));
    for (int i = 0; i < 4; i++) {
      airborne();
      assertTrue(fall().isCancelled());
      land();
      assertTrue(soul.windLocked(target));
      assertEquals(i < 3, soul.busy(owner));
      assertEquals(.35 * .5 * .25, target.getVelocity().getY(), 1e-9);
      tick(); // Remaining grounded must never consume another bounce.
      assertEquals(i < 3, soul.busy(owner));
    }
    assertFalse(fall().isCancelled());
  }

  @Test
  void stompEndsReboundsButKeepsSafeLandingBurst() {
    var target = target(2);
    soul.start(owner, artifact, false);
    airborne();
    soul.sneak(new PlayerToggleSneakEvent(owner, true));
    assertEquals(-1.5, owner.getVelocity().getY(), 1e-9);
    assertEquals(.24, owner.getVelocity().clone().setY(0).length(), 1e-9);
    assertTrue(fall().isCancelled());
    land();
    assertFalse(soul.busy(owner));
    assertTrue(soul.windLocked(target));
    assertFalse(fall().isCancelled());
  }

  @Test
  void timeoutRetainsOnlyNextLandingProtection() {
    soul.start(owner, artifact, false);
    airborne();
    ticks(300);
    assertFalse(soul.busy(owner));
    assertTrue(fall().isCancelled());
    land();
    assertFalse(fall().isCancelled());
  }

  @Test
  void wallsAndEligibilityBlockLandingEffects() {
    var target = target(2);
    doReturn(false).when(owner).hasLineOfSight(target);
    soul.start(owner, artifact, false);
    airborne();
    land();
    assertFalse(soul.windLocked(target));
    assertEquals(new Vector(), target.getVelocity());
  }

  @Test
  void lacerateCapturesOnceHitsTwentyTimesAndFinishesAtFortyTicks() {
    var target = target(2);
    soul.start(owner, artifact, true);
    assertEquals(192, target.getHealth());
    var late = target(3);
    ticks(37);
    assertEquals(48, target.getHealth());
    tick();
    assertEquals(40, target.getHealth());
    tick();
    assertTrue(soul.busy(owner));
    tick();
    assertFalse(soul.busy(owner));
    assertEquals(40, target.getHealth());
    assertEquals(200, late.getHealth());
    assertEquals(1.2, target.getVelocity().getY(), 1e-9);
    assertEquals(3, target.getPotionEffect(PotionEffectType.SLOWNESS).getAmplifier());
    assertEquals(200, target.getPotionEffect(PotionEffectType.SLOWNESS).getDuration());
  }

  @Test
  void lacerateLocksPositionButAllowsRotationAndSuppressesKnockback() {
    var target = target(2);
    soul.start(owner, artifact, true);
    var to = target.getLocation().add(4, 3, 2);
    to.setYaw(90);
    var move = new PlayerMoveEvent(target, target.getLocation(), to);
    soul.move(move);
    assertEquals(target.getLocation().toVector(), move.getFrom().toVector());
    assertEquals(to, move.getTo());
    assertEquals(90, move.getFrom().getYaw());
    var kb =
        new io.papermc.paper.event.entity.EntityKnockbackEvent(
            target,
            io.papermc.paper.event.entity.EntityKnockbackEvent.Cause.ENTITY_ATTACK,
            new Vector(1, 1, 1));
    soul.knockback(kb);
    assertTrue(kb.isCancelled());
    var velocity = new PlayerVelocityEvent(target, new Vector(1, 1, 1));
    soul.velocity(velocity);
    assertEquals(new Vector(), velocity.getVelocity());
    assertTrue(move.isCancelled());
  }

  @Test
  void teleportReleasesVictimWithoutReacquiringOrFinishing() {
    var target = target(2);
    soul.start(owner, artifact, true);
    soul.teleport(
        new PlayerTeleportEvent(target, target.getLocation(), target.getLocation().add(1, 0, 0)));
    ticks(50);
    assertEquals(192, target.getHealth());
    assertFalse(target.hasPotionEffect(PotionEffectType.SLOWNESS));
    var move = new PlayerMoveEvent(target, target.getLocation(), target.getLocation().add(2, 0, 0));
    soul.move(move);
    assertEquals(4, move.getTo().getX());
  }

  @Test
  void lacerateIgnoresWallsOnlyAfterInitialCapture() {
    var target = target(2);
    doReturn(false).when(owner).hasLineOfSight(target);
    soul.start(owner, artifact, true);
    ticks(50);
    assertEquals(200, target.getHealth());
    assertFalse(target.hasPotionEffect(PotionEffectType.SLOWNESS));
  }

  @ParameterizedTest
  @ValueSource(strings = {"custody", "permission", "active", "recovery", "shutdown", "teleport"})
  void cancellationReleasesLocksWithoutFinisher(String reason) {
    var target = target(2);
    soul.start(owner, artifact, true);
    switch (reason) {
      case "custody" -> f.player.getInventory().clear();
      case "permission" -> f.player.addAttachment(f.plugin, "mythicitems.use", false);
      case "active" -> setting("active", 0);
      case "recovery" -> soul.purge();
      case "shutdown" -> soul.clear();
      case "teleport" ->
          soul.teleport(new PlayerTeleportEvent(owner, owner.getLocation(), owner.getLocation()));
    }
    ticks(50);
    assertFalse(soul.busy(owner));
    assertFalse(target.hasPotionEffect(PotionEffectType.SLOWNESS));
    var move = new PlayerMoveEvent(target, target.getLocation(), target.getLocation().add(2, 0, 0));
    soul.move(move);
    assertEquals(4, move.getTo().getX());
  }

  void setting(String key, double value) {
    f.plugin.settings.set(
        MythicType.ZEPHYR,
        f.plugin.settings.specs(MythicType.ZEPHYR).stream()
            .filter(s -> s.key().equals(key))
            .findFirst()
            .orElseThrow(),
        value);
  }

  @Test
  void changingHandsOrInventorySlotPreservesActiveBounce() {
    soul.start(owner, artifact, false);
    f.player.getInventory().setItem(20, f.player.getInventory().getItem(0));
    f.player.getInventory().setItem(0, null);
    tick();
    assertTrue(soul.busy(owner));
  }

  @Test
  void lockoutUsesPersistentTickDeadlineAndPurgeGeneration() {
    soul.lockWind(f.player, 200);
    var recreated = new ZephyrSoul(f.plugin, (o, t) -> true);
    assertTrue(recreated.windLocked(f.player));
    f.plugin.store.gameTick += 199;
    assertTrue(recreated.windLocked(f.player));
    f.plugin.store.gameTick++;
    assertFalse(recreated.windLocked(f.player));
    soul.lockWind(f.player, 200);
    soul.purge();
    assertFalse(soul.windLocked(f.player));
    soul.lockWind(f.player, 200);
    f.player.getPersistentDataContainer().set(ZephyrSoul.EPOCH, PersistentDataType.LONG, -1L);
    assertFalse(soul.windLocked(f.player));
  }

  @Test
  void lockoutBlocksBothHandsBeforeConsumptionButNotOtherItems() {
    soul.lockWind(f.player, 200);
    for (var hand : EquipmentSlot.values()) {
      if (hand != EquipmentSlot.HAND && hand != EquipmentSlot.OFF_HAND) continue;
      var event =
          new PlayerInteractEvent(
              f.player,
              Action.RIGHT_CLICK_AIR,
              new ItemStack(Material.WIND_CHARGE),
              null,
              BlockFace.SELF,
              hand);
      soul.windUse(event);
      assertEquals(Event.Result.DENY, event.useItemInHand());
    }
    var ordinary =
        new PlayerInteractEvent(
            f.player,
            Action.RIGHT_CLICK_AIR,
            new ItemStack(Material.ENDER_PEARL),
            null,
            BlockFace.SELF,
            EquipmentSlot.HAND);
    soul.windUse(ordinary);
    assertNotEquals(Event.Result.DENY, ordinary.useItemInHand());
  }

  WindCharge wind() {
    var charge = mock(WindCharge.class);
    when(charge.getShooter()).thenReturn(f.player);
    when(charge.getPersistentDataContainer())
        .thenReturn(new org.mockbukkit.mockbukkit.persistence.PersistentDataContainerMock());
    return charge;
  }

  @Test
  void passiveTagsAtLaunchAndScalesOnlyExplosionImpulse() {
    var wind = wind();
    soul.tagWind(new ProjectileLaunchEvent(wind));
    assertEquals(
        1.5, wind.getPersistentDataContainer().get(ZephyrSoul.WIND, PersistentDataType.DOUBLE));
    f.player.setVelocity(new Vector(.5, 0, 0));
    var event =
        new EntityKnockbackByEntityEvent(
            f.player,
            wind,
            EntityKnockbackEvent.KnockbackCause.EXPLOSION,
            1,
            new Vector(1, 1, 0),
            new Vector(1.5, 1, 0));
    soul.windImpulse(event);
    assertEquals(new Vector(2, 1.5, 0), event.getFinalKnockback());
  }

  @Test
  void dormantAndDisabledPassivesDoNotTagWindCharges() {
    f.player.getInventory().setItem(0, null);
    var first = f.grant(MythicType.TOTEM);
    f.plugin.protection.claim(f.player, first);
    f.player.getInventory().setItem(20, f.plugin.items.make(artifact));
    var wind = wind();
    soul.tagWind(new ProjectileLaunchEvent(wind));
    assertFalse(wind.getPersistentDataContainer().has(ZephyrSoul.WIND));
    f.player.getInventory().setItem(0, null);
    setting("passives", 0);
    soul.tagWind(new ProjectileLaunchEvent(wind));
    assertFalse(wind.getPersistentDataContainer().has(ZephyrSoul.WIND));
  }

  @Test
  void zeroDamageDoesNotLockOrFinish() {
    setting("lacerate-damage", 0);
    var target = target(2);
    soul.start(owner, artifact, true);
    ticks(50);
    assertEquals(200, target.getHealth());
    assertEquals(64, target.getY());
    assertTrue(target.hasGravity());
    assertFalse(target.getPersistentDataContainer().has(ZephyrSoul.HOVER_GRAVITY));
    assertFalse(target.hasPotionEffect(PotionEffectType.SLOWNESS));
  }

  @Test
  void cancelledHitsDoNotLockOrFinish() {
    var target = target(2);
    var listener =
        new org.bukkit.event.Listener() {
          @org.bukkit.event.EventHandler
          public void hit(EntityDamageByEntityEvent event) {
            event.setCancelled(true);
          }
        };
    f.server.getPluginManager().registerEvents(listener, f.plugin);
    soul.start(owner, artifact, true);
    ticks(50);
    assertEquals(200, target.getHealth());
    assertEquals(64, target.getY());
    assertTrue(target.hasGravity());
    assertFalse(target.getPersistentDataContainer().has(ZephyrSoul.HOVER_GRAVITY));
    assertFalse(target.hasPotionEffect(PotionEffectType.SLOWNESS));
    var move = new PlayerMoveEvent(target, target.getLocation(), target.getLocation().add(2, 0, 0));
    soul.move(move);
    assertEquals(4, move.getTo().getX());
  }

  @Test
  void pvpTeamsAndCreativeProtectTargets() {
    var target = target(2);
    var team = owner.getScoreboard().registerNewTeam("zephyr-ally");
    team.addEntry(owner.getName());
    team.addEntry(target.getName());
    soul.start(owner, artifact, true);
    ticks(50);
    assertEquals(200, target.getHealth());
    team.unregister();
    target.setGameMode(GameMode.CREATIVE);
    soul.start(owner, artifact, true);
    ticks(50);
    assertEquals(200, target.getHealth());
    target.setGameMode(GameMode.SURVIVAL);
    owner.getWorld().setPVP(false);
    soul.start(owner, artifact, true);
    ticks(50);
    assertEquals(200, target.getHealth());
  }

  @Test
  void lockoutAlsoCancelsProjectileLaunchAndOrdinaryWindHasUnchangedImpulse() {
    var wind = wind();
    soul.lockWind(f.player, 200);
    var launch = new ProjectileLaunchEvent(wind);
    f.server.getPluginManager().callEvent(launch);
    assertTrue(launch.isCancelled());
    assertFalse(wind.getPersistentDataContainer().has(ZephyrSoul.WIND));
    var event =
        new EntityKnockbackByEntityEvent(
            f.player,
            wind,
            EntityKnockbackEvent.KnockbackCause.EXPLOSION,
            1,
            new Vector(1, 1, 0),
            new Vector(1, 1, 0));
    soul.windImpulse(event);
    assertEquals(new Vector(1, 1, 0), event.getFinalKnockback());
  }

  @Test
  void rotationOnlyIsAllowedAndRepeatedWalkingJumpingDoesNotReleaseTheLock() {
    var target = target(2);
    soul.start(owner, artifact, true);
    for (int i = 0; i < 39; i++) {
      Location turn = target.getLocation();
      turn.setYaw(i * 3);
      turn.setPitch(20);
      var rotation = new PlayerMoveEvent(target, target.getLocation(), turn);
      soul.move(rotation);
      assertFalse(rotation.isCancelled());
      var attempted = turn.clone().add(.2, i % 2 == 0 ? .4 : -.1, .1);
      var move = new PlayerMoveEvent(target, turn, attempted);
      soul.move(move);
      assertTrue(move.isCancelled());
      assertEquals(target.getLocation().toVector(), move.getFrom().toVector());
      assertEquals(attempted, move.getTo());
      assertEquals(turn.getYaw(), move.getFrom().getYaw());
      assertEquals(20, move.getFrom().getPitch());
      tick();
      assertTrue(soul.busy(owner));
    }
    tick();
    assertEquals(40, target.getHealth());
    var free =
        new PlayerMoveEvent(target, target.getLocation(), target.getLocation().add(.2, 0, 0));
    soul.move(free);
    assertFalse(free.isCancelled());
    assertEquals(1.2, target.getVelocity().getY(), 1e-9);
  }

  @Test
  void overlappingCastsKeepTheVictimLockedUntilTheLastCastEnds() {
    var victim = target(2);
    victim.getAttribute(Attribute.MAX_HEALTH).setBaseValue(1000);
    victim.setHealth(1000);
    soul.start(owner, artifact, true);
    ticks(10);
    assertEquals(64 + 6 * .0375, victim.getY(), 1e-8);
    var second = spy(f.server.addPlayer());
    second.teleport(new Location(owner.getWorld(), -2, 64, 0));
    doReturn(true).when(second).hasLineOfSight(any(Entity.class));
    var team = owner.getScoreboard().registerNewTeam("zephyr-casters");
    team.addEntry(owner.getName());
    team.addEntry(second.getName());
    var other = f.plugin.store.create(MythicType.ZEPHYR);
    other.holder = second.getUniqueId();
    second.getInventory().setItemInMainHand(f.plugin.items.make(other));
    assertTrue(soul.start(second, other, true));
    ticks(5);
    assertEquals(64 + 8 * .0375, victim.getY(), 1e-8);
    ticks(25);
    assertFalse(soul.busy(owner));
    assertEquals(new Vector(), victim.getVelocity());
    var held = new PlayerMoveEvent(victim, victim.getLocation(), victim.getLocation().add(1, 0, 0));
    soul.move(held);
    assertTrue(held.isCancelled());
    ticks(9);
    assertFalse(victim.hasGravity());
    assertEquals(new Vector(), victim.getVelocity());
    assertEquals(64.75, victim.getY(), 1e-8);
    tick();
    assertTrue(victim.hasGravity());
    assertEquals(1.2, victim.getVelocity().getX(), 1e-9);
    var free = new PlayerMoveEvent(victim, victim.getLocation(), victim.getLocation().add(1, 0, 0));
    soul.move(free);
    assertFalse(free.isCancelled());
  }

  @Test
  void eachHitRaisesOneStepAndGravityReturnsBeforeFinisher() {
    var victim = target(2);
    soul.start(owner, artifact, true);
    assertFalse(victim.hasGravity());
    assertEquals(64.0375, victim.getY(), 1e-8);
    for (int i = 1; i <= 39; i++) {
      tick();
      assertEquals(64 + .0375 * (i / 2 + 1), victim.getY(), 1e-8);
      assertEquals(0, victim.getVelocity().getY());
    }
    tick();
    assertTrue(victim.hasGravity());
    assertFalse(victim.getPersistentDataContainer().has(ZephyrSoul.HOVER_GRAVITY));
    assertEquals(1.2, victim.getVelocity().getY());
  }

  @Test
  void ceilingClampsLiftAndUnblockingResumesGently() {
    var victim = target(2);
    ceiling = 64.3;
    soul.start(owner, artifact, true);
    ticks(19);
    assertEquals(64.3, victim.getY(), 1e-8);
    ceiling = Double.POSITIVE_INFINITY;
    tick();
    assertEquals(64.3375, victim.getY(), 1e-8);
    ticks(6);
    assertEquals(64.45, victim.getY(), 1e-8);
  }

  @Test
  void mobsHoverWithoutHorizontalStunAndReceiveFinisher() {
    var mob =
        (LivingEntity)
            owner.getWorld().spawnEntity(new Location(owner.getWorld(), 2, 64, 0), EntityType.COW);
    mob.getAttribute(Attribute.MAX_HEALTH).setBaseValue(1000);
    mob.setHealth(1000);
    soul.start(owner, artifact, true);
    ticks(10);
    assertEquals(64 + 6 * .0375, mob.getY(), 1e-8);
    assertFalse(mob.hasGravity());
    mob.setVelocity(new Vector(.3, .4, .2));
    tick();
    assertEquals(new Vector(.3, 0, .2), mob.getVelocity());
    var knock =
        new io.papermc.paper.event.entity.EntityKnockbackEvent(
            mob,
            io.papermc.paper.event.entity.EntityKnockbackEvent.Cause.ENTITY_ATTACK,
            new Vector(1, 1, 0));
    soul.knockback(knock);
    assertFalse(knock.isCancelled());
    ticks(29);
    assertTrue(mob.hasGravity());
    assertEquals(1.2, mob.getVelocity().getY(), 1e-9);
    assertEquals(1.2, mob.getVelocity().getX(), 1e-9);
    assertEquals(3, mob.getPotionEffect(PotionEffectType.SLOWNESS).getAmplifier());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void cancellationRestoresOriginalGravityAndStaleMarkersRecover(boolean gravity) {
    var victim = target(2);
    victim.setGravity(gravity);
    soul.start(owner, artifact, true);
    ticks(5);
    soul.clear();
    assertEquals(gravity, victim.hasGravity());
    victim.setGravity(false);
    victim
        .getPersistentDataContainer()
        .set(ZephyrSoul.HOVER_GRAVITY, PersistentDataType.BYTE, (byte) (gravity ? 1 : 0));
    soul.adopt(victim);
    assertEquals(gravity, victim.hasGravity());
    assertFalse(victim.getPersistentDataContainer().has(ZephyrSoul.HOVER_GRAVITY));
  }

  @Test
  void unloadingReleasesGravityAndPreventsReacquisition() {
    var victim = target(2);
    soul.start(owner, artifact, true);
    ticks(5);
    soul.unloadEntities(
        new org.bukkit.event.world.EntitiesUnloadEvent(victim.getChunk(), List.of(victim)));
    assertTrue(victim.hasGravity());
    double health = victim.getHealth();
    ticks(40);
    assertEquals(health, victim.getHealth());
    assertFalse(victim.hasPotionEffect(PotionEffectType.SLOWNESS));
  }

  @ParameterizedTest
  @CsvSource({"0,0.5", "6,1", "18,2", "36,2"})
  void heightAndDistanceScalingMatchConfiguredEndpoints(double height, double scale) {
    assertEquals(scale, ZephyrSoul.heightScale(height, 18, .5, 2), 1e-10);
    assertEquals(1, ZephyrSoul.distanceScale(0, 4 * scale, .25));
    assertEquals(.25, ZephyrSoul.distanceScale(4 * scale, 4 * scale, .25));
  }

  @Test
  void packetObservationsCatchSubTickTakeoffAndContactAndResetEachLeg() {
    physicalSupport = true;
    var victim = target(1);
    soul.start(owner, artifact, false);
    Location ground = owner.getLocation(), peak = ground.clone().add(0, 6, 0);
    soul.bounceMove(new PlayerMoveEvent(owner, ground, peak));
    soul.bounceMove(new PlayerMoveEvent(owner, peak, ground));
    assertFalse(soul.windLocked(victim), "landing is queued until after movement processing");
    tick();
    assertEquals(.35 * (1 - .75 / 4), victim.getVelocity().getY(), 1e-9);
    assertEquals(200, victim.getCooldown(Material.WIND_CHARGE));
    for (int i = 0; i < 3; i++) {
      soul.bounceMove(new PlayerMoveEvent(owner, ground, ground));
      tick();
    }
    assertTrue(soul.busy(owner));
    peak = ground.clone().add(0, .1, 0);
    soul.bounceMove(new PlayerMoveEvent(owner, ground, peak));
    soul.bounceMove(new PlayerMoveEvent(owner, peak, ground));
    soul.bounceMove(new PlayerMoveEvent(owner, peak, ground));
    tick();
    double scale = ZephyrSoul.heightScale(.1, 18, .5, 2);
    assertEquals(
        .35 * scale * ZephyrSoul.distanceScale(1, 4 * scale, .25),
        victim.getVelocity().getY(),
        1e-9);
    assertEquals(200, victim.getCooldown(Material.WIND_CHARGE));
  }

  @Test
  void scaledRadiusUsesThreeDimensionalDistanceAndFullLockoutAtEdge() {
    physicalSupport = true;
    var edge = target(7.9);
    var outside = target(8.1);
    var elevated = target(5);
    elevated.setLocation(elevated.getLocation().add(0, 5, 0));
    soul.start(owner, artifact, false);
    Location ground = owner.getLocation(), peak = ground.clone().add(0, 30, 0);
    soul.bounceMove(new PlayerMoveEvent(owner, ground, peak));
    soul.bounceMove(new PlayerMoveEvent(owner, peak, ground));
    tick();
    assertTrue(soul.windLocked(edge));
    assertEquals(200, edge.getCooldown(Material.WIND_CHARGE));
    assertFalse(soul.windLocked(outside));
    assertEquals(
        .35 * 2 * ZephyrSoul.distanceScale(Math.sqrt(50), 8, .25),
        elevated.getVelocity().getY(),
        1e-9);
  }

  @Test
  void nativeOverlayRefreshesFromSavedDeadlineAndExpiresOnTheSharedClock() {
    soul.lockWind(f.player, 200);
    assertEquals(200, f.player.getCooldown(Material.WIND_CHARGE));
    ticks(100);
    assertEquals(100, f.player.getCooldown(Material.WIND_CHARGE));
    soul.lockWind(f.player, 200);
    assertEquals(200, f.player.getCooldown(Material.WIND_CHARGE));
    soul.quit(new PlayerQuitEvent(f.player, net.kyori.adventure.text.Component.empty()));
    assertEquals(0, f.player.getCooldown(Material.WIND_CHARGE));
    assertTrue(soul.windLocked(f.player));
    f.plugin.store.gameTick += 50;
    soul.join(new PlayerJoinEvent(f.player, net.kyori.adventure.text.Component.empty()));
    assertEquals(150, f.player.getCooldown(Material.WIND_CHARGE));
    soul.clear(); // Plugin shutdown releases the overlay, retaining the persistent deadline.
    assertEquals(0, f.player.getCooldown(Material.WIND_CHARGE));
    soul.restoreWind();
    assertEquals(150, f.player.getCooldown(Material.WIND_CHARGE));
    ticks(150);
    assertFalse(soul.windLocked(f.player));
    assertEquals(0, f.player.getCooldown(Material.WIND_CHARGE));
  }

  @Test
  void purgeRestoresPriorCooldownAndLeavesLongerForeignCooldownsIntact() {
    f.player.setCooldown(Material.WIND_CHARGE, 30);
    soul.lockWind(f.player, 200);
    assertEquals(200, f.player.getCooldown(Material.WIND_CHARGE));
    soul.purge();
    assertEquals(30, f.player.getCooldown(Material.WIND_CHARGE));
    f.player.setCooldown(Material.WIND_CHARGE, 300);
    soul.lockWind(f.player, 200);
    assertEquals(300, f.player.getCooldown(Material.WIND_CHARGE));
    soul.purge();
    assertEquals(300, f.player.getCooldown(Material.WIND_CHARGE));
    f.player.setCooldown(Material.WIND_CHARGE, 0);
    soul.lockWind(f.player, 200);
    // MockBukkit's cooldown API omits Paper's notification; deliver the notification explicitly.
    soul.foreignCooldown(
        new io.papermc.paper.event.player.PlayerItemCooldownEvent(
            f.player, Material.WIND_CHARGE, NamespacedKey.minecraft("wind_charge"), 500));
    f.player.setCooldown(Material.WIND_CHARGE, 500);
    soul.purge();
    assertEquals(500, f.player.getCooldown(Material.WIND_CHARGE));
  }

  @Test
  void actualPlayerLaunchEventIsDeniedBeforeConsumptionAndUnrelatedThrowsAreAllowed() {
    soul.lockWind(f.player, 200);
    var event =
        new com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent(
            f.player, new ItemStack(Material.WIND_CHARGE, 16), wind());
    soul.playerWindLaunch(event);
    assertTrue(event.isCancelled());
    assertFalse(event.shouldConsume());
    assertEquals(16, event.getItemStack().getAmount());
    var ordinary =
        new com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent(
            f.player, new ItemStack(Material.SNOWBALL), mock(Snowball.class));
    soul.playerWindLaunch(ordinary);
    assertFalse(ordinary.isCancelled());
    assertTrue(ordinary.shouldConsume());
  }
}
