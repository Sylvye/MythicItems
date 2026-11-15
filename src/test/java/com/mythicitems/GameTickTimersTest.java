package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Zombie;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.*;

class GameTickTimersTest {
  GameplayTest f;

  @BeforeEach
  void setup() {
    f = new GameplayTest();
    f.setup();
  }

  @AfterEach
  void cleanup() {
    f.cleanup();
  }

  @Test
  void cooldownAndRechargeSurviveRestartWithoutWallClockProgress() throws Exception {
    var a = f.grant(MythicType.REND);
    f.plugin.store.gameTick = 100;
    a.charges = 0;
    a.recharge = 100;
    a.cooldowns.put("active", 1300L);
    f.plugin.store.save();
    Thread.sleep(75);
    var loaded = new StateStore(f.plugin.getDataFolder().toPath());
    assertEquals(100, loaded.gameTick);
    assertEquals(1300L, loaded.artifacts.get(a.id).cooldowns.get("active"));
    f.plugin.pockets.recharge(a);
    assertEquals(0, a.charges);
    f.plugin.store.gameTick = 599;
    f.plugin.pockets.recharge(a);
    assertEquals(0, a.charges);
    f.plugin.store.gameTick = 600;
    f.plugin.pockets.recharge(a);
    assertEquals(1, a.charges);
    f.plugin.store.gameTick = 1600;
    f.plugin.pockets.recharge(a);
    assertEquals(3, a.charges);
  }

  @Test
  void frozenSchedulerDoesNotAdvanceGameplayClock() {
    var previous = f.plugin.nativeBridge;
    f.plugin.nativeBridge = mock(NativeBridge.class);
    long before = f.plugin.store.gameTick;
    f.server.getScheduler().performTicks(5);
    assertEquals(before, f.plugin.store.gameTick);
    when(f.plugin.nativeBridge.gameTicking()).thenReturn(true);
    f.server.getScheduler().performOneTick();
    assertEquals(before + 1, f.plugin.store.gameTick);
    f.plugin.nativeBridge = previous;
  }

  @Test
  void legacyMillisecondCooldownsConvertOnceAndThenPause() throws Exception {
    var a = f.grant(MythicType.REND);
    var path = f.plugin.getDataFolder().toPath().resolve("state.yml");
    var y = YamlConfiguration.loadConfiguration(path.toFile());
    y.set("schema-version", 3);
    y.set("game-tick", null);
    y.set("artifacts." + a.id + ".cooldowns.active", System.currentTimeMillis() + 60000);
    y.set("artifacts." + a.id + ".recharge", System.currentTimeMillis() - 15000);
    y.save(path.toFile());
    var migrated = new StateStore(path.getParent());
    var artifact = migrated.artifacts.get(a.id);
    assertTrue(
        artifact.cooldowns.get("active") >= 1190 && artifact.cooldowns.get("active") <= 1200);
    assertTrue(artifact.recharge <= -300 && artifact.recharge >= -310);
    migrated.gameTick = 50;
    migrated.save();
    Thread.sleep(75);
    var reloaded = new StateStore(path.getParent());
    assertEquals(50, reloaded.gameTick);
    assertEquals(artifact.cooldowns, reloaded.artifacts.get(a.id).cooldowns);
    assertEquals(artifact.recharge, reloaded.artifacts.get(a.id).recharge);
  }

  @Test
  void summonExpiryUsesTicksAndLegacyExpiryMigrates() throws Exception {
    f.plugin.store.save();
    long cutover =
        YamlConfiguration.loadConfiguration(
                f.plugin.getDataFolder().toPath().resolve("state.yml").toFile())
            .getLong("timer-migration-millis");
    var mob = f.player.getWorld().spawn(f.player.getLocation(), Zombie.class);
    mob.getPersistentDataContainer()
        .set(Summons.OWNER, PersistentDataType.STRING, UUID.randomUUID().toString());
    mob.getPersistentDataContainer()
        .set(
            new org.bukkit.NamespacedKey("mythicitems", "summon_created"),
            PersistentDataType.LONG,
            System.currentTimeMillis());
    mob.getPersistentDataContainer()
        .set(
            new org.bukkit.NamespacedKey("mythicitems", "expiry"),
            PersistentDataType.LONG,
            cutover + 5000);
    f.plugin.abilities.summons.adopt(mob);
    long until = mob.getPersistentDataContainer().get(Summons.EXPIRY, PersistentDataType.LONG);
    assertTrue(until >= 90 && until <= 100);
    Thread.sleep(75);
    f.plugin.abilities.summons.tick();
    assertTrue(mob.isValid());
    f.plugin.store.gameTick = until;
    f.plugin.abilities.summons.tick();
    assertFalse(mob.isValid());
  }
}
