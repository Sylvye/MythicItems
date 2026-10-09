package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.nio.file.Files;
import java.util.*;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.potion.*;
import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class HeartPresentationTest {
  AngelHeartsTest f;

  @BeforeEach
  void setup() {
    f = new AngelHeartsTest();
    f.setup();
  }

  @AfterEach
  void cleanup() {
    f.cleanup();
  }

  void setting(String key, double value) {
    f.plugin.settings.set(
        MythicType.SERAPH,
        f.plugin.settings.specs(MythicType.SERAPH).stream()
            .filter(s -> s.key().equals(key))
            .findFirst()
            .orElseThrow(),
        value);
  }

  Object call(String name, Class<?>[] types, Object... args) throws Exception {
    var method = AngelHearts.class.getDeclaredMethod(name, types);
    method.setAccessible(true);
    return method.invoke(f.plugin.angels, args);
  }

  @Test
  void powerChangesLeaveOffhandItemUnchanged() {
    var a = f.bind(f.player, MythicType.SERAPH);
    var original = f.player.getInventory().getItemInOffHand().clone();
    a.holyPower = 50;
    f.ticks(20);
    assertEquals(51, a.holyPower);
    assertEquals(original, f.player.getInventory().getItemInOffHand());
    assertTrue(f.plugin.angels.dash(f.player, a, 10));
    assertEquals(46, a.holyPower);
    assertEquals(original, f.player.getInventory().getItemInOffHand());
    assertEquals(29.2, f.max(f.player), 1e-6);
    assertFalse(original.lore().toString().contains("Holy power:"));
    var checked = spy(f.player.getInventory().getItemInOffHand());
    f.plugin.items.refresh(checked);
    verify(checked, never()).setItemMeta(any());
  }

  @Test
  void resourceBarReordersOnlyOurBarsOnceAndIsVisuallyDistinct() {
    var player = mock(Player.class);
    when(player.getUniqueId()).thenReturn(UUID.randomUUID());
    var manager = new MythicBars();
    var cooldown =
        BossBar.bossBar(
            net.kyori.adventure.text.Component.empty(),
            1,
            BossBar.Color.PURPLE,
            BossBar.Overlay.PROGRESS);
    var power =
        BossBar.bossBar(
            net.kyori.adventure.text.Component.empty(),
            1,
            BossBar.Color.WHITE,
            BossBar.Overlay.NOTCHED_10);
    manager.show(player, cooldown);
    manager.power(player, power);
    var sequence = inOrder(player);
    sequence.verify(player).showBossBar(cooldown);
    sequence.verify(player).hideBossBar(cooldown);
    sequence.verify(player).showBossBar(power);
    sequence.verify(player).showBossBar(cooldown);
    manager.power(player, power);
    verify(player, times(1)).showBossBar(power);
    manager.hide(player, power);
    manager.power(player, power);
    verify(player, times(2)).showBossBar(power);
    f.bind(f.player, MythicType.SERAPH);
    f.ticks(1);
    var shown =
        f.player.getBossBars().stream()
            .filter(b -> b.name().toString().contains("Holy power"))
            .findFirst()
            .orElseThrow();
    assertEquals(BossBar.Color.WHITE, shown.color());
    assertEquals(BossBar.Overlay.NOTCHED_10, shown.overlay());
  }

  @Test
  void ambientAndBeaconEffectsNeverShareIncludingInstantHealth() {
    f.bind(f.player, MythicType.SERAPH);
    var child = f.f.server.addPlayer();
    f.bind(child, MythicType.NEPHILIM);
    f.player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 200, 1, true));
    f.ticks(1);
    assertFalse(child.hasPotionEffect(PotionEffectType.SPEED));
    var beacon = new PotionEffect(PotionEffectType.STRENGTH, 200, 1, false);
    var event =
        new EntityPotionEffectEvent(
            f.player,
            null,
            beacon,
            null,
            EntityPotionEffectEvent.Cause.BEACON,
            EntityPotionEffectEvent.Action.ADDED,
            true);
    f.plugin.angels.potion(event);
    f.ticks(1);
    assertFalse(child.hasPotionEffect(PotionEffectType.STRENGTH));
    f.player.setHealth(10);
    child.setHealth(10);
    var instant = new PotionEffect(PotionEffectType.INSTANT_HEALTH, 1, 1, true);
    f.plugin.angels.potion(
        new EntityPotionEffectEvent(
            f.player,
            null,
            instant,
            null,
            EntityPotionEffectEvent.Cause.PLUGIN,
            EntityPotionEffectEvent.Action.ADDED,
            true));
    f.plugin.angels.instant(
        new io.papermc.paper.event.entity.EntityEffectTickEvent(
            f.player, PotionEffectType.INSTANT_HEALTH, 1));
    f.plugin.angels.heal(
        new EntityRegainHealthEvent(f.player, 8, EntityRegainHealthEvent.RegainReason.MAGIC));
    assertEquals(10, child.getHealth());
    instant = new PotionEffect(PotionEffectType.INSTANT_HEALTH, 1, 1, false);
    f.plugin.angels.potion(
        new EntityPotionEffectEvent(
            f.player,
            null,
            instant,
            null,
            EntityPotionEffectEvent.Cause.BEACON,
            EntityPotionEffectEvent.Action.ADDED,
            true));
    f.plugin.angels.instant(
        new io.papermc.paper.event.entity.EntityEffectTickEvent(
            f.player, PotionEffectType.INSTANT_HEALTH, 1));
    f.plugin.angels.heal(
        new EntityRegainHealthEvent(f.player, 8, EntityRegainHealthEvent.RegainReason.MAGIC));
    assertEquals(10, child.getHealth());
  }

  @Test
  void ambientCloudHealingDoesNotShareAndUndeadPoolDamageCreditsCaster() throws Exception {
    var a = f.bind(f.player, MythicType.SERAPH);
    var child = f.f.server.addPlayer();
    f.bind(child, MythicType.NEPHILIM);
    child.setHealth(10);
    f.player.setHealth(10);
    var cloud = mock(AreaEffectCloud.class);
    when(cloud.getCustomEffects())
        .thenReturn(List.of(new PotionEffect(PotionEffectType.INSTANT_HEALTH, 1, 1, true)));
    f.plugin.angels.poolEffects(
        new AreaEffectCloudApplyEvent(cloud, new ArrayList<>(List.of(f.player))));
    f.plugin.angels.instant(
        new io.papermc.paper.event.entity.EntityEffectTickEvent(
            f.player, PotionEffectType.INSTANT_HEALTH, 1));
    f.plugin.angels.heal(
        new EntityRegainHealthEvent(f.player, 4, EntityRegainHealthEvent.RegainReason.MAGIC));
    assertEquals(10, child.getHealth());
    var victim = f.f.server.addPlayer();
    f.bind(victim, MythicType.WITHERED);
    var type = Class.forName("com.mythicitems.AngelHearts$Pool");
    var constructor = type.getDeclaredConstructors()[0];
    constructor.setAccessible(true);
    var pools = (List<Object>) f.field(f.plugin.angels, "pools");
    pools.add(
        constructor.newInstance(
            a.id,
            f.player.getUniqueId(),
            cloud,
            10d,
            f.plugin.store.gameTick,
            f.plugin.store.gameTick + 600));
    when(cloud.getCustomEffects())
        .thenReturn(List.of(new PotionEffect(PotionEffectType.INSTANT_HEALTH, 1, 1, false)));
    f.plugin.angels.poolEffects(
        new AreaEffectCloudApplyEvent(cloud, new ArrayList<>(List.of(victim))));
    f.plugin.abilities.instantEffect(
        new io.papermc.paper.event.entity.EntityEffectTickEvent(
            victim, PotionEffectType.INSTANT_HEALTH, 1));
    var bridge = mock(NativeBridge.class);
    f.plugin.nativeBridge = bridge;
    var heal = new EntityRegainHealthEvent(victim, 4, EntityRegainHealthEvent.RegainReason.MAGIC);
    f.plugin.abilities.regain(heal);
    assertTrue(heal.isCancelled());
    verify(bridge).magicDamage(f.player, victim, 6);
  }

  @Test
  void holyFireDealsFourDeduplicatedPulsesPerSecondAndHonorsConfiguredCadence() throws Exception {
    var a = f.bind(f.player, MythicType.SERAPH);
    var target = f.f.server.addPlayer();
    target.teleport(f.player.getLocation());
    target.getWorld().loadChunk(0, 0);
    assertTrue(target.getWorld().getNearbyLivingEntities(target.getLocation(), 2).contains(target));
    var type = Class.forName("com.mythicitems.AngelHearts$Flame");
    var constructor = type.getDeclaredConstructors()[0];
    constructor.setAccessible(true);
    Object fire =
        constructor.newInstance(
            a.id,
            f.player.getUniqueId(),
            target.getLocation(),
            new BoundingBox(0, 63, 0, 1, 67, 1),
            f.plugin.store.gameTick + 200,
            false);
    var flames = (List<Object>) f.field(f.plugin.angels, "flames");
    flames.add(fire);
    flames.add(fire);
    long start = f.plugin.store.gameTick;
    for (int i = 0; i < 20; i++) {
      f.plugin.store.gameTick = start + i;
      call("tickFlames", new Class[] {});
    }
    assertEquals(12, target.getHealth());
    assertTrue(target.getFireTicks() <= 0);
    setting("fire-pulse", .5);
    target.setHealth(20);
    for (int i = 20; i < 40; i++) {
      f.plugin.store.gameTick = start + i;
      call("tickFlames", new Class[] {});
    }
    assertEquals(16, target.getHealth());
    f.plugin.angels.purge();
    assertTrue(flames.isEmpty());
  }

  @Test
  void groundFireExpiresAndNeverOverwritesLaterBlockChanges() throws Exception {
    var a = f.bind(f.player, MythicType.SERAPH);
    var block = f.player.getLocation().getBlock();
    block.getWorld().loadChunk(0, 0);
    block.setType(Material.FIRE, false);
    var type = Class.forName("com.mythicitems.AngelHearts$Flame");
    var constructor = type.getDeclaredConstructors()[0];
    constructor.setAccessible(true);
    var flames = (List<Object>) f.field(f.plugin.angels, "flames");
    flames.add(
        constructor.newInstance(
            a.id,
            f.player.getUniqueId(),
            block.getLocation(),
            new BoundingBox(0, 63, 0, 1, 67, 1),
            f.plugin.store.gameTick + 1,
            true));
    f.plugin.store.gameTick++;
    call("tickFlames", new Class[] {});
    assertEquals(Material.AIR, block.getType());
    block.setType(Material.FIRE, false);
    flames.add(
        constructor.newInstance(
            a.id,
            f.player.getUniqueId(),
            block.getLocation(),
            new BoundingBox(0, 63, 0, 1, 67, 1),
            f.plugin.store.gameTick + 200,
            true));
    block.setType(Material.DIAMOND_BLOCK, false);
    f.plugin.angels.clear(f.player);
    assertEquals(Material.DIAMOND_BLOCK, block.getType());
    assertTrue(flames.isEmpty());
  }

  @ParameterizedTest
  @EnumSource(
      value = MythicType.class,
      names = {"SERAPH", "BLAZING"})
  void childKillsInfectAndKeepPrimaryAffiliation(MythicType type) {
    var parent = f.bind(f.player, type);
    var child = f.f.server.addPlayer();
    f.plugin.protection.curse(child, parent);
    var victim = f.f.server.addPlayer();
    f.plugin.abilities.attacked(f.melee(child, victim, false));
    f.die(victim);
    var infected = f.plugin.protection.bound(victim);
    assertEquals(type.childType(), infected.type);
    assertEquals(parent.id, infected.parent);
    assertEquals(
        2,
        f.plugin.store.artifacts.values().stream().filter(a -> parent.id.equals(a.parent)).count());
  }

  @Test
  void catalogVisibilityAndOperatorClicksMatchSlots() {
    Map<MythicType, Integer> slots =
        Map.of(
            MythicType.GUARDIAN,
            10,
            MythicType.SCULK,
            11,
            MythicType.DIAL,
            12,
            MythicType.REND,
            13,
            MythicType.TOTEM,
            14,
            MythicType.BLAZING,
            16,
            MythicType.WITHERED,
            7,
            MythicType.SERAPH,
            15,
            MythicType.NEPHILIM,
            6);
    for (boolean op : List.of(false, true)) {
      f.player.setOp(op);
      f.plugin.menus.open(f.player, null, true, 0);
      var inv = f.player.getOpenInventory().getTopInventory();
      slots.forEach(
          (type, slot) ->
              assertEquals(!op && type.child() ? null : type, Items.type(inv.getItem(slot))));
      if (op) {
        for (var entry : slots.entrySet()) {
          f.plugin.menus.open(f.player, null, true, 0);
          f.plugin.menus.click(
              new InventoryClickEvent(
                  f.player.getOpenInventory(),
                  InventoryType.SlotType.CONTAINER,
                  entry.getValue(),
                  ClickType.LEFT,
                  InventoryAction.PICKUP_ALL));
          f.f.server.getScheduler().performOneTick();
          assertEquals(
              entry.getKey(), Items.type(f.player.getOpenInventory().getTopInventory().getItem(4)));
        }
      } else assertNull(inv.getItem(22));
    }
  }

  @Test
  void judgmentDefaultsMigrateWithoutReplacingCustomValues() throws Exception {
    var folder = Files.createTempDirectory("angel-settings");
    Files.writeString(
        folder.resolve("settings.yml"),
        "revision: 7\nseraph:\n  sword-cost: 80\n  sword-damage: 100\n");
    var settings = new Settings(folder);
    assertEquals(60, settings.value(MythicType.SERAPH, "sword-cost"));
    assertEquals(200, settings.value(MythicType.SERAPH, "sword-damage"));
    assertEquals(.25, settings.value(MythicType.SERAPH, "fire-pulse"));
    settings.close();
    Files.writeString(
        folder.resolve("settings.yml"),
        "revision: 7\nseraph:\n  sword-cost: 73\n  sword-damage: 154\n");
    settings = new Settings(folder);
    assertEquals(73, settings.value(MythicType.SERAPH, "sword-cost"));
    assertEquals(154, settings.value(MythicType.SERAPH, "sword-damage"));
    settings.close();
  }
}
