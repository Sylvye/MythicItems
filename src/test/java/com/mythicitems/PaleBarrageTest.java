package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import org.bukkit.*;
import org.bukkit.attribute.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.potion.*;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.*;

class PaleBarrageTest {
  GameplayTest f;
  MythicItemsPlugin p;
  PaleBarrage barrage;

  @BeforeEach
  void setup() {
    f = new GameplayTest();
    f.setup();
    p = f.plugin;
    barrage = p.abilities.barrage;
  }

  @AfterEach
  void cleanup() {
    f.cleanup();
  }

  void set(String key, double value) {
    p.settings.set(
        MythicType.DIAL,
        p.settings.specs(MythicType.DIAL).stream()
            .filter(s -> s.key().equals(key))
            .findFirst()
            .orElseThrow(),
        value);
  }

  @Test
  void settingsDefaultsAndLoreStayCompact() {
    assertEquals(5, p.settings.integer(MythicType.DIAL, "barrage-count"));
    assertEquals(.2, p.settings.value(MythicType.DIAL, "barrage-interval"));
    assertEquals(10, p.settings.value(MythicType.DIAL, "barrage-damage"));
    assertEquals(60, p.settings.value(MythicType.DIAL, "health-recovery"));
    assertEquals(30, p.settings.value(MythicType.DIAL, "barrage-health-recovery"));
    assertTrue(p.items.description(MythicType.DIAL).size() <= 15);
    assertThrows(IllegalArgumentException.class, () -> set("barrage-interval", 0));
  }

  @Test
  void sweptExpandedBoundsStopFastProjectilesAndDetectInitialOverlap() {
    BoundingBox wall = new BoundingBox(5, 0, 0, 6, 3, 1).expand(.375);
    assertEquals(
        4.625, PaleBarrage.intersection(wall, new Vector(0, 1, .5), new Vector(1, 0, 0), 10));
    assertEquals(
        Double.POSITIVE_INFINITY,
        PaleBarrage.intersection(wall, new Vector(0, 1, 2), new Vector(1, 0, 0), 10));
    assertEquals(0, PaleBarrage.intersection(wall, new Vector(5, 1, .5), new Vector(1, 0, 0), 10));
  }

  @Test
  void blockRayAndExpandedEntityBoundsCompeteByImpactDistance() {
    World world = mock(World.class);
    when(world.getMinHeight()).thenReturn(-64);
    when(world.getMaxHeight()).thenReturn(320);
    when(world.isChunkLoaded(0, 0)).thenReturn(true);
    Player target = mock(Player.class);
    when(target.getBoundingBox()).thenReturn(new BoundingBox(.2, 0, 6, .8, 1.8, 6.6));
    when(world.getNearbyEntities(any(BoundingBox.class))).thenReturn(java.util.List.of(target));
    var collisions = new PaleBarrage(p, (owner, entity) -> entity == target);
    var origin = new Location(world, .9, 1.6, .5);
    var direction = new Vector(0, 0, 1);

    assertEquals(target, collisions.collision(f.player, origin, direction, 10, .75).target());

    when(world.rayTraceBlocks(origin, direction, 10, FluidCollisionMode.NEVER, true))
        .thenReturn(new RayTraceResult(new Vector(.9, 1.6, 3)));
    var impact = collisions.collision(f.player, origin, direction, 10, .75);
    assertNull(impact.target());
    assertEquals(2.5, impact.distance());
  }

  @Test
  void stacksAndRefreshesIndependentTimerWithoutHealing() {
    var target = f.server.addPlayer();
    barrage.drain(target, 2, 600);
    assertEquals(18, target.getAttribute(Attribute.MAX_HEALTH).getValue());
    p.store.gameTick = 599;
    barrage.drain(target, 2, 600);
    assertEquals(16, target.getAttribute(Attribute.MAX_HEALTH).getValue());
    target.setHealth(5);
    p.store.gameTick = 600;
    barrage.tick();
    assertEquals(16, target.getAttribute(Attribute.MAX_HEALTH).getValue());
    p.store.gameTick = 1199;
    barrage.tick();
    assertEquals(20, target.getAttribute(Attribute.MAX_HEALTH).getValue());
    assertEquals(5, target.getHealth());
  }

  @Test
  void summonLossRemainsSeparateAndHealthHasFloor() {
    var target = f.server.addPlayer();
    p.abilities.creakingDrain.hit(target);
    barrage.drain(target, 100, 600);
    assertEquals(1, target.getAttribute(Attribute.MAX_HEALTH).getValue());
    barrage.restore(target);
    assertEquals(18, target.getAttribute(Attribute.MAX_HEALTH).getValue());
    assertNotNull(target.getAttribute(Attribute.MAX_HEALTH).getModifier(CreakingDrain.LOSS));
  }

  @Test
  void savedLossResumesAndPurgeInvalidatesUnloadedCopies() {
    var target = f.server.addPlayer();
    barrage.drain(target, 2, 600);
    var restored = new PaleBarrage(p, p.abilities::eligibleWild);
    restored.adopt(target);
    p.store.gameTick = 600;
    restored.tick();
    assertEquals(20, target.getAttribute(Attribute.MAX_HEALTH).getValue());
    barrage.drain(target, 2, 600);
    p.getConfig().set("barrage-purge-epoch", 1);
    restored.adopt(target);
    assertEquals(20, target.getAttribute(Attribute.MAX_HEALTH).getValue());
  }

  @Test
  void acceptedDamageUsesAbilityScopeAndCancelledHitsDoNotDrain() {
    var target = f.server.addPlayer();
    NativeBridge bridge = mock(NativeBridge.class);
    p.nativeBridge = bridge;
    boolean[] cancel = {false};
    doAnswer(
            inv -> {
              var event =
                  new EntityDamageByEntityEvent(
                      f.player, target, EntityDamageEvent.DamageCause.ENTITY_ATTACK, 10);
              assertTrue(p.combat.abilityHit(event));
              event.setCancelled(cancel[0]);
              barrage.damageEvent(event);
              return null;
            })
        .when(bridge)
        .guardianDamage(f.player, target, 10);
    assertTrue(barrage.hit(f.player, target));
    assertEquals(18, target.getAttribute(Attribute.MAX_HEALTH).getValue());
    assertEquals(20, target.getPotionEffect(PotionEffectType.BLINDNESS).getDuration());
    target.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 200, 1));
    assertTrue(barrage.hit(f.player, target));
    assertEquals(1, target.getPotionEffect(PotionEffectType.BLINDNESS).getAmplifier());
    cancel[0] = true;
    assertFalse(barrage.hit(f.player, target));
    assertEquals(16, target.getAttribute(Attribute.MAX_HEALTH).getValue());
  }

  @Test
  void ordinaryChargeWorksByDayButSummonChargeStillRequiresNight() {
    f.grant(MythicType.DIAL);
    f.player.getWorld().setTime(1000);
    var use =
        new PlayerInteractEvent(
            f.player,
            org.bukkit.event.block.Action.RIGHT_CLICK_AIR,
            f.player.getInventory().getItemInMainHand(),
            null,
            org.bukkit.block.BlockFace.SELF,
            org.bukkit.inventory.EquipmentSlot.HAND);
    p.abilities.use(use);
    assertEquals(Event.Result.ALLOW, use.useItemInHand());
    p.abilities.switched(new PlayerItemHeldEvent(f.player, 0, 1));
    f.player.setSneaking(true);
    var sneak =
        new PlayerInteractEvent(
            f.player,
            org.bukkit.event.block.Action.RIGHT_CLICK_AIR,
            f.player.getInventory().getItemInMainHand(),
            null,
            org.bukkit.block.BlockFace.SELF,
            org.bukkit.inventory.EquipmentSlot.HAND);
    p.abilities.use(sneak);
    assertEquals(Event.Result.DENY, sneak.useItemInHand());
  }
}
