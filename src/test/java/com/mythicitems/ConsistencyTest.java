package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.lang.reflect.Field;
import java.util.*;
import java.util.stream.Stream;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.*;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;

class ConsistencyTest {
  GameplayTest f;
  MythicItemsPlugin p;
  StateStore.Artifact artifact;

  @BeforeEach
  void setup() {
    f = new GameplayTest();
    f.setup();
    p = f.plugin;
    f.player.getWorld().setTime(14000);
    setting(MythicType.DIAL, "passives", 0);
  }

  @AfterEach
  void cleanup() {
    f.cleanup();
  }

  void setting(MythicType type, String key, double value) {
    p.settings.set(
        type,
        p.settings.specs(type).stream().filter(s -> s.key().equals(key)).findFirst().orElseThrow(),
        value);
  }

  static Object field(Object owner, String key) throws Exception {
    Field field = owner.getClass().getDeclaredField(key);
    field.setAccessible(true);
    return field.get(owner);
  }

  static void field(Object owner, String key, Object value) throws Exception {
    Field field = owner.getClass().getDeclaredField(key);
    field.setAccessible(true);
    field.set(owner, value);
  }

  Object charge() throws Exception {
    return ((Map<?, ?>) field(p.abilities, "charges")).get(f.player.getUniqueId());
  }

  void updateBars() throws Exception {
    var method = Abilities.class.getDeclaredMethod("updateCooldowns", Player.class);
    method.setAccessible(true);
    method.invoke(p.abilities, f.player);
  }

  @SuppressWarnings("unchecked")
  Map<String, BossBar> bars() throws Exception {
    updateBars();
    return ((Map<UUID, Map<String, BossBar>>) field(p.abilities, "cooldownBars"))
        .getOrDefault(f.player.getUniqueId(), Map.of());
  }

  static Stream<Arguments> modes() {
    return Stream.of(MythicType.values())
        .filter(t -> !t.child())
        .flatMap(
            t ->
                (t == MythicType.TOTEM || t == MythicType.SCULK
                        ? Stream.of(false)
                        : Stream.of(false, true))
                    .map(sneak -> Arguments.of(t, sneak)));
  }

  Object begin(MythicType type, boolean sneak) throws Exception {
    artifact = f.grant(type);
    artifact.xp = StateStore.xpAtLevel(100);
    f.player.setSneaking(sneak);
    if (type.heart()) p.protection.bind(f.player, artifact);
    if (type == MythicType.REND) {
      p.pockets = spy(p.pockets);
      doReturn(new PocketDimensions.Action(sneak, null)).when(p.pockets).prepare(any(), any());
      doReturn(new PocketDimensions.Action(sneak, null)).when(p.pockets).action(any());
    }
    use();
    assertNotNull(charge());
    field(charge(), "work", 5d);
    return charge();
  }

  EquipmentSlot hand() {
    return Items.type(f.player.getInventory().getItemInMainHand()) == null
        ? EquipmentSlot.OFF_HAND
        : EquipmentSlot.HAND;
  }

  void use() {
    p.abilities.use(
        new PlayerInteractEvent(
            f.player,
            Action.RIGHT_CLICK_AIR,
            f.player.getInventory().getItem(hand()),
            null,
            BlockFace.SELF,
            hand()));
  }

  @ParameterizedTest
  @MethodSource("modes")
  void damageOnlyInterruptsTomus(MythicType type, boolean sneak) throws Exception {
    Object c = begin(type, sneak);
    var cancelled = new EntityDamageEvent(f.player, EntityDamageEvent.DamageCause.CUSTOM, 1);
    cancelled.setCancelled(true);
    p.abilities.damaged(cancelled);
    p.abilities.damaged(new EntityDamageEvent(f.player, EntityDamageEvent.DamageCause.CUSTOM, 0));
    assertFalse((boolean) field(c, "suspended"));
    p.abilities.damaged(new EntityDamageEvent(f.player, EntityDamageEvent.DamageCause.CUSTOM, 1));
    if (type == MythicType.GUARDIAN && !sneak) assertNull(charge());
    else {
      assertSame(c, charge());
      assertEquals(type == MythicType.GUARDIAN, field(c, "suspended"));
    }
    assertTrue(artifact.cooldowns.isEmpty());
    assertEquals(StateStore.xpAtLevel(100), artifact.xp);
  }

  @ParameterizedTest
  @MethodSource("modes")
  void entityInputStartsOnceAndRespectsCancellation(MythicType type, boolean sneak)
      throws Exception {
    Object c = begin(type, sneak);
    p.abilities.purge(type);
    assertNull(charge());
    var event = new PlayerInteractEntityEvent(f.player, f.server.addPlayer(), hand());
    event.setCancelled(true);
    f.server.getPluginManager().callEvent(event);
    assertNull(charge());
    event.setCancelled(false);
    f.server.getPluginManager().callEvent(event);
    assertTrue(event.isCancelled());
    c = charge();
    assertNotNull(c);
    assertEquals(0d, field(c, "work"));
    var duplicate = new PlayerInteractEntityEvent(f.player, event.getRightClicked(), hand());
    f.server.getPluginManager().callEvent(duplicate);
    assertSame(c, charge());
    assertEquals(0d, field(c, "work"));
    assertTrue(artifact.cooldowns.isEmpty());
  }

  @ParameterizedTest
  @MethodSource("modes")
  void unrelatedDropAndInventoryEditsLeaveChargesRunning(MythicType type, boolean sneak)
      throws Exception {
    Object c = begin(type, sneak);
    var ordinary =
        f.player.getWorld().dropItem(f.player.getLocation(), new ItemStack(Material.DIRT));
    p.abilities.dropped(new PlayerDropItemEvent(f.player, ordinary));
    assertSame(c, charge());
    assertFalse((boolean) field(c, "suspended"));
    var click = mock(org.bukkit.event.inventory.InventoryClickEvent.class);
    when(click.getWhoClicked()).thenReturn(f.player);
    p.abilities.inventory(click);
    var drag = mock(org.bukkit.event.inventory.InventoryDragEvent.class);
    when(drag.getWhoClicked()).thenReturn(f.player);
    p.abilities.dragged(drag);
    f.server.getScheduler().performOneTick();
    assertSame(c, charge());
    assertFalse((boolean) field(c, "suspended"));
  }

  @ParameterizedTest
  @MethodSource("modes")
  void confirmedCustodyLossClearsEveryChargeWithoutSpending(MythicType type, boolean sneak)
      throws Exception {
    begin(type, sneak);
    artifact.holder = null;
    p.abilities.tick();
    assertNull(charge());
    assertTrue(artifact.cooldowns.isEmpty());
  }

  @ParameterizedTest
  @MethodSource("modes")
  void releaseFadesAndResumesIncompleteCharges(MythicType type, boolean sneak) throws Exception {
    if (type == MythicType.SCULK) setting(type, "minimum", 100);
    Object c = begin(type, sneak);
    p.abilities.stop(
        new io.papermc.paper.event.player.PlayerStopUsingItemEvent(
            f.player, f.player.getInventory().getItem(hand()), 5));
    f.server.getScheduler().performOneTick();
    if (type == MythicType.GUARDIAN && !sneak) {
      assertNull(charge());
      return;
    }
    assertSame(c, charge());
    assertTrue((boolean) field(c, "suspended"));
    field(p.abilities, "tick", (long) field(c, "pauseStart") + 20);
    use();
    assertSame(c, charge());
    assertEquals(2.5d, (double) field(c, "work"), .0001);
    assertFalse((boolean) field(c, "suspended"));
    assertTrue(artifact.cooldowns.isEmpty());
  }

  @ParameterizedTest
  @MethodSource("modes")
  void transferringInputHandsNeverCastsOnTheDeferredRelease(MythicType type, boolean sneak)
      throws Exception {
    Object c = begin(type, sneak);
    int xp = artifact.xp;
    var stack = f.player.getInventory().getItem(hand());
    EquipmentSlot oldHand = hand();
    EquipmentSlot nextHand =
        oldHand == EquipmentSlot.HAND ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND;
    p.abilities.stop(
        new io.papermc.paper.event.player.PlayerStopUsingItemEvent(f.player, stack, 5));
    f.player.getInventory().setItem(oldHand, null);
    f.player.getInventory().setItem(nextHand, stack);
    f.server.getScheduler().performOneTick();
    if (type == MythicType.GUARDIAN && !sneak) assertNull(charge());
    else {
      assertSame(c, charge());
      assertTrue((boolean) field(c, "suspended"));
    }
    assertEquals(xp, artifact.xp);
    assertTrue(artifact.cooldowns.isEmpty());
  }

  @ParameterizedTest
  @MethodSource("modes")
  void swappingHandsSuspendsInsteadOfCasting(MythicType type, boolean sneak) throws Exception {
    Object c = begin(type, sneak);
    p.abilities.swappedHands(
        new PlayerSwapHandItemsEvent(
            f.player,
            f.player.getInventory().getItemInOffHand(),
            f.player.getInventory().getItemInMainHand()));
    if (type == MythicType.GUARDIAN && !sneak) assertNull(charge());
    else {
      assertSame(c, charge());
      assertTrue((boolean) field(c, "suspended"));
    }
    assertTrue(artifact.cooldowns.isEmpty());
  }

  static Stream<Arguments> lifecycles() {
    return modes()
        .flatMap(
            args ->
                Stream.of(
                        "identity",
                        "logout",
                        "disabled",
                        "permission",
                        "shutdown",
                        "death",
                        "recovery")
                    .map(reason -> Arguments.of(args.get()[0], args.get()[1], reason)));
  }

  @ParameterizedTest
  @MethodSource("lifecycles")
  void hardLifecycleClearsEveryMode(MythicType type, boolean sneak, String reason)
      throws Exception {
    begin(type, sneak);
    switch (reason) {
      case "identity" -> p.store.artifacts.remove(artifact.id);
      case "logout" ->
          p.abilities.quit(
              new PlayerQuitEvent(f.player, net.kyori.adventure.text.Component.empty()));
      case "disabled" -> setting(type, "active", 0);
      case "permission" -> f.player.addAttachment(p, "mythicitems.use", false);
      case "shutdown" -> p.abilities.shutdown();
      case "death" -> f.player.setHealth(0);
      case "recovery" -> p.protection.recover(type);
    }
    p.abilities.tick();
    assertNull(charge());
    assertTrue(artifact.cooldowns.isEmpty());
  }

  @ParameterizedTest
  @MethodSource("modes")
  void modeSelectionNeverReusesAnotherActionsProgress(MythicType type, boolean sneak)
      throws Exception {
    Object old = begin(type, sneak);
    f.player.setSneaking(!sneak);
    if (type == MythicType.REND) {
      doReturn(new PocketDimensions.Action(!sneak, null)).when(p.pockets).action(any());
      doReturn(new PocketDimensions.Action(!sneak, null)).when(p.pockets).prepare(any(), any());
    }
    use();
    if (type == MythicType.SCULK) {
      assertNull(charge());
      assertFalse(artifact.absorbXp);
    } else if (type == MythicType.TOTEM) assertSame(old, charge());
    else {
      assertNotSame(old, charge());
      assertNotNull(charge());
      assertEquals(0d, field(charge(), "work"));
    }
    assertTrue(artifact.cooldowns.isEmpty());
  }

  @Test
  void unrelatedHotbarSwitchPreservesUsableOffhandCharge() throws Exception {
    Object c = begin(MythicType.TOTEM, false);
    f.player.getInventory().setItemInOffHand(p.items.make(artifact));
    f.player.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND_SWORD));
    // Deliberately resume in the offhand before testing an unrelated main-hand slot change.
    use();
    f.player.getInventory().setItem(1, new ItemStack(Material.IRON_SWORD));
    p.abilities.switched(new PlayerItemHeldEvent(f.player, 0, 1));
    f.player.getInventory().setHeldItemSlot(1);
    f.server.getScheduler().performOneTick();
    assertSame(c, charge());
    assertFalse((boolean) field(c, "suspended"));
  }

  @ParameterizedTest
  @EnumSource(
      value = MythicAbility.class,
      names = {
        "BEAM",
        "GEYSER",
        "DETONATION",
        "BARRAGE",
        "WRATH",
        "SALVO",
        "LEGION",
        "FLIGHT",
        "JUDGMENT",
        "BOUNCE",
        "LACERATE"
      })
  void cooldownBarsFollowInventoryAndKeepIdentity(MythicAbility ability) throws Exception {
    artifact = f.grant(ability.type);
    MythicAbility.start(artifact, ability.key, 3, p.store);
    BossBar bar = null;
    for (int slot : new int[] {0, 20, 36, 40}) {
      f.player.getInventory().clear();
      f.player.getInventory().setItem(slot, p.items.make(artifact));
      var next = bars().get(ability.barId());
      assertNotNull(next);
      if (bar != null) assertSame(bar, next);
      bar = next;
      assertEquals(1f, bar.progress());
      assertTrue(bar.name().toString().contains(ability.title));
    }
    p.store.gameTick += 20;
    assertEquals(2f / 3, bars().get(ability.barId()).progress(), .0001);
    f.player.setItemOnCursor(p.items.make(artifact));
    f.player.getInventory().clear();
    assertTrue(bars().isEmpty());
    f.player.setItemOnCursor(null);
    f.player.getInventory().setItem(20, p.items.make(artifact));
    setting(artifact.type, "active", 0);
    assertFalse(bars().containsKey(ability.barId()));
    setting(artifact.type, "active", 1);
    p.store.gameTick += 40;
    assertFalse(bars().containsKey(ability.barId()));
  }

  @ParameterizedTest
  @ValueSource(strings = {"SHIELD", "APPLE", "ENDER_PEARL", "BOW"})
  void offhandTotemRevivesRegardlessOfMainHandUse(String material) {
    var a = f.grant(MythicType.TOTEM);
    f.player.getInventory().setItemInOffHand(p.items.make(a));
    f.player.getInventory().setItemInMainHand(new ItemStack(Material.valueOf(material)));
    setting(MythicType.TOTEM, "active", 0);
    var event = new EntityResurrectEvent(f.player, null);
    event.setCancelled(true);
    p.abilities.resurrect(event);
    assertFalse(event.isCancelled());
    assertEquals(2, a.charges);
    f.server.getScheduler().performOneTick();
    assertTrue(f.player.hasPotionEffect(org.bukkit.potion.PotionEffectType.HEALTH_BOOST));
  }

  @Test
  void dormantAlertsExpireRepeatWhileHeldAndDisappearOnPromotion() throws Exception {
    var first = f.grant(MythicType.GUARDIAN);
    p.protection.claim(f.player, first);
    f.player.getInventory().setItem(20, p.items.make(first));
    var extra = f.grant(MythicType.TOTEM);
    p.protection.claim(f.player, extra);
    p.abilities.tick();
    var warning =
        Items.text(
            "Dormant: Hexed Totem · " + first.type.title + " has priority", extra.type.color);
    assertEquals(warning, f.player.nextActionBar());
    assertTrue(
        f.player.getBossBars().stream().noneMatch(b -> b.name().toString().contains("Dormant:")));
    p.abilities.tick();
    assertNull(f.player.nextActionBar());
    f.player.getInventory().setItem(21, p.items.make(extra));
    f.player.getInventory().setItem(0, null);
    p.store.gameTick += 81;
    p.abilities.tick();
    assertEquals(net.kyori.adventure.text.Component.empty(), f.player.nextActionBar());
    p.abilities.tick();
    assertNull(f.player.nextActionBar());
    f.player.getInventory().setItemInOffHand(p.items.make(extra));
    f.player.getInventory().setItem(21, null);
    p.abilities.tick();
    assertEquals(warning, f.player.nextActionBar());
    p.abilities.tick();
    assertNull(f.player.nextActionBar());
    p.store.gameTick += 20;
    p.abilities.tick();
    assertEquals(warning, f.player.nextActionBar());
    f.player.getInventory().setItem(20, null);
    first.holder = null;
    p.abilities.tick();
    assertEquals(net.kyori.adventure.text.Component.empty(), f.player.nextActionBar());
    p.abilities.tick();
    assertNull(f.player.nextActionBar());
  }

  @Test
  void dormantAngelHasNoRevivalBarButLegendaryCoexists() throws Exception {
    var first = f.grant(MythicType.GUARDIAN);
    p.protection.claim(f.player, first);
    f.player.getInventory().setItem(20, p.items.make(first));
    var angel = f.grant(MythicType.SERAPH);
    p.protection.bind(f.player, angel);
    angel.revivalTicksRemaining = AngelHearts.REVIVAL_COOLDOWN_TICKS;
    String timer = "recovery:angel-revival";
    assertFalse(bars().containsKey(timer));
    GameplayTest.die(f.player);
    var child = p.store.create(MythicType.NEPHILIM);
    p.protection.bind(f.player, child);
    child.revivalTicksRemaining = AngelHearts.REVIVAL_COOLDOWN_TICKS / 2;
    var bar = bars().get(timer);
    assertNotNull(bar);
    assertEquals(BossBar.Color.YELLOW, bar.color());
    assertEquals(.5f, bar.progress());
    assertTrue(bar.name().toString().contains("300s"));
    child.revivalTicksRemaining = 0;
    assertFalse(bars().containsKey(timer));
    assertSame(first, p.protection.first(f.player));
  }

  @Test
  void cooldownMetadataSurvivesReloadAndLegacyDeadlineDoesNotMove() throws Exception {
    var a = f.grant(MythicType.SERAPH);
    MythicAbility.start(a, "dash", 3, p.store);
    long deadline = a.cooldowns.get("dash");
    p.store.gameTick += 20;
    p.store.save();
    try (var restored = new StateStore(p.getDataFolder().toPath())) {
      assertEquals(deadline, restored.artifacts.get(a.id).cooldowns.get("dash"));
      assertEquals(60, restored.artifacts.get(a.id).cooldownDurations.get("dash"));
    }
    a.cooldownDurations.clear();
    assertEquals(deadline, a.cooldowns.get("dash"));
    assertNotNull(bars().get(MythicAbility.FLIGHT.barId()));
  }

  @Test
  void resourceBarsPrecedeChargeAndCooldownWithoutUpdateChurn() {
    var player = mock(Player.class);
    when(player.getUniqueId()).thenReturn(UUID.randomUUID());
    var manager = new MythicBars();
    var cooldown =
        BossBar.bossBar(
            net.kyori.adventure.text.Component.empty(),
            1,
            BossBar.Color.RED,
            BossBar.Overlay.PROGRESS);
    var charge =
        BossBar.bossBar(
            net.kyori.adventure.text.Component.empty(),
            1,
            BossBar.Color.RED,
            BossBar.Overlay.PROGRESS);
    var power =
        BossBar.bossBar(
            net.kyori.adventure.text.Component.empty(),
            1,
            BossBar.Color.WHITE,
            BossBar.Overlay.PROGRESS);
    manager.show(player, "cooldown", 300, cooldown);
    manager.show(player, "charge", 200, charge);
    manager.power(player, power);
    clearInvocations(player);
    cooldown.progress(.5f);
    manager.show(player, "cooldown", 300, cooldown);
    manager.power(player, power);
    verify(player, never()).showBossBar(any());
    verify(player, never()).hideBossBar(any());
    manager.hide(player, power);
    verify(player).hideBossBar(power);
    verifyNoMoreInteractions(ignoreStubs(player));
  }

  @Test
  void independentDialDebuffsCleanUpAfterPurgeEvenWhenUnloaded() {
    p.abilities.creakingDrain.hit(f.player);
    p.abilities.barrage.drain(f.player, 2, 600);
    assertEquals(16, f.player.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue());
    p.abilities.barrage.restore(f.player);
    assertEquals(18, f.player.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue());
    var until =
        f.player
            .getPersistentDataContainer()
            .get(CreakingDrain.UNTIL, org.bukkit.persistence.PersistentDataType.LONG);
    p.abilities.purge(MythicType.DIAL);
    assertEquals(20, f.player.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue());
    // Restore an unloaded entity's pre-purge saved modifier/deadline; old generation must retire
    // it.
    f.player
        .getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH)
        .addModifier(
            new org.bukkit.attribute.AttributeModifier(
                CreakingDrain.LOSS,
                -2,
                org.bukkit.attribute.AttributeModifier.Operation.ADD_NUMBER));
    f.player
        .getPersistentDataContainer()
        .set(CreakingDrain.UNTIL, org.bukkit.persistence.PersistentDataType.LONG, until);
    p.abilities.creakingDrain.adopt(f.player);
    assertEquals(20, f.player.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue());
  }
}
