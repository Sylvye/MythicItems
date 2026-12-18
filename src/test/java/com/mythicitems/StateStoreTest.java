package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

class StateStoreTest {
  @TempDir Path folder;

  @Test
  void revivalCooldownSurvivesReloadAndOlderHeartsStartReady() throws Exception {
    var store = new StateStore(folder);
    var seraph = store.create(MythicType.SERAPH);
    var nephilim = store.create(MythicType.NEPHILIM);
    nephilim.revivalTicksRemaining = 9371;
    store.close();

    var file = folder.resolve("state.yml").toFile();
    var yaml = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
    yaml.set("artifacts." + seraph.id + ".revival-ticks-remaining", null);
    yaml.set("artifacts." + seraph.id + ".charges", 0);
    yaml.save(file);

    try (var loaded = new StateStore(folder)) {
      assertEquals(0, loaded.artifacts.get(seraph.id).revivalTicksRemaining);
      assertEquals(1, loaded.artifacts.get(seraph.id).charges);
      assertEquals(9371, loaded.artifacts.get(nephilim.id).revivalTicksRemaining);
      assertEquals(0, loaded.artifacts.get(nephilim.id).charges);
    }
  }

  @Test
  void absorptionPersistsAndLegacyJewelsDefaultToOn() throws Exception {
    var store = new StateStore(folder);
    var a = store.create(MythicType.SCULK);
    assertTrue(a.absorbXp);
    a.absorbXp = false;
    store.save();
    assertFalse(new StateStore(folder).artifacts.get(a.id).absorbXp);
    var file = folder.resolve("state.yml");
    java.nio.file.Files.writeString(
        file, java.nio.file.Files.readString(file).replace("    absorb-xp: false\n", ""));
    assertTrue(new StateStore(folder).artifacts.get(a.id).absorbXp);
  }

  @Test
  void queuedSnapshotsAreIndependentAndShutdownPersistsLatestCompleteState() throws Exception {
    UUID id;
    UUID holder = UUID.randomUUID();
    try (var store = new StateStore(folder)) {
      var artifact = store.create(MythicType.BLAZING);
      id = artifact.id;
      artifact.holder = holder;
      artifact.cooldowns.put("active", 123L);
      artifact.nights.put("world", 7L);
      store.bindings.put(holder, id);
      store.queueSave();
      artifact.cooldowns.put("active", 456L);
      artifact.nights.put("world", 8L);
      artifact.xp = 900;
      store.gameTick = 500;
      store.pendingAllowanceResets.add(MythicType.BLAZING);
      store.queueSave();
    }
    var loaded = new StateStore(folder);
    assertEquals(holder, loaded.artifacts.get(id).holder);
    assertEquals(id, loaded.bindings.get(holder));
    assertEquals(456L, loaded.artifacts.get(id).cooldowns.get("active"));
    assertEquals(8L, loaded.artifacts.get(id).nights.get("world"));
    assertEquals(900, loaded.artifacts.get(id).xp);
    assertEquals(500, loaded.gameTick);
    assertTrue(loaded.pendingAllowanceResets.contains(MythicType.BLAZING));
    assertFalse(java.nio.file.Files.exists(folder.resolve("state.yml.tmp")));
  }

  @Test
  void legacyHeartStartsWithoutDeficitOrRecoveryProgress() throws Exception {
    UUID id = UUID.randomUUID();
    java.nio.file.Files.writeString(
        folder.resolve("state.yml"), "artifacts:\n  " + id + ":\n    type: blazing\n");
    var heart = new StateStore(folder).artifacts.get(id);
    assertEquals(0, heart.healthDeficit);
    assertEquals(0, heart.healthRecoveryTicks);
  }

  @Test
  void levelSpendingPreservesTheRemainingLevelValue() {
    assertEquals(StateStore.xpAtLevel(10), StateStore.spendLevels(StateStore.xpAtLevel(100), 90));
    assertEquals(0, StateStore.spendLevels(StateStore.xpAtLevel(100), 100));
    assertEquals(0, StateStore.spendLevels(StateStore.xpAtLevel(100), 101));
    for (int xp = 0; xp < 40000; xp += 37) {
      double current = StateStore.levelAtXp(xp), spend = current * .6;
      int remaining = StateStore.spendLevels(xp, spend);
      assertEquals(current - spend, StateStore.levelAtXp(remaining), .09);
      assertEquals(xp, StateStore.spendLevels(xp, 0));
    }
  }

  @Test
  void vanillaXpCurveAndSmoothSelection() {
    assertEquals(160, StateStore.xpAtLevel(10));
    assertEquals(352, StateStore.xpAtLevel(16));
    assertEquals(1507, StateStore.xpAtLevel(31));
    assertEquals(30970, StateStore.xpAtLevel(100));
    for (int level = 0; level <= 200; level++)
      assertEquals(level, StateStore.levelAtXp(StateStore.xpAtLevel(level)), .000001);
    assertEquals(0, StateStore.selectedXp(30970, 0, 5));
    assertEquals(309, StateStore.selectedXp(30970, 1, 5));
    assertEquals(15485, StateStore.selectedXp(30970, 50, 5));
    assertEquals(30970, StateStore.selectedXp(30970, 100, 5));
    assertEquals(30970, StateStore.selectedXp(30970, 200, 5));
  }

  @Test
  void identitiesBindingsAndStateSurviveReload() {
    var first = new StateStore(folder);
    var a = first.create(MythicType.BLAZING);
    UUID player = UUID.randomUUID();
    a.holder = player;
    a.xp = 900;
    a.charges = 1;
    a.recharge = 1234;
    a.night = 123;
    a.nights.put("world", 123L);
    a.revision = 7;
    a.healthDeficit = 8;
    a.healthRecoveryTicks = 5927;
    a.cooldowns.put("active", 98765L);
    first.bindings.put(player, a.id);
    first.crafted.add(a.type);
    first.save();
    var second = new StateStore(folder);
    var loaded = second.artifacts.get(a.id);
    assertEquals(player, loaded.holder);
    assertEquals(a.id, second.bindings.get(player));
    assertTrue(second.crafted.contains(MythicType.BLAZING));
    assertEquals(900, loaded.xp);
    assertEquals(1, loaded.charges);
    assertEquals(1234, loaded.recharge);
    assertEquals(7, loaded.revision);
    assertEquals(8, loaded.healthDeficit);
    assertEquals(5927, loaded.healthRecoveryTicks);
    assertEquals(123L, loaded.nights.get("world"));
    assertEquals(98765L, loaded.cooldowns.get("active"));
  }

  @Test
  void rechargeIsOfflineAwareCappedAndRetainsFraction() {
    var a = new StateStore.Artifact(UUID.randomUUID(), MythicType.TOTEM);
    a.charges = 0;
    a.recharge = 1000;
    a.recharge(3, 1200000, 1201000);
    assertEquals(1, a.charges);
    a.recharge(3, 1200000, 1801000);
    assertEquals(1, a.charges);
    a.recharge(3, 1200000, 2401000);
    assertEquals(2, a.charges);
    a.recharge(3, 1200000, 9001000);
    assertEquals(3, a.charges);
    assertEquals(9001000, a.recharge);
    a.charges--;
    a.recharge(3, 1200000, 9001001);
    assertEquals(2, a.charges);
  }

  @Test
  void backwardsClockDoesNotGrantCharges() {
    var a = new StateStore.Artifact(UUID.randomUUID(), MythicType.TOTEM);
    a.charges = 0;
    a.recharge = 10000;
    a.recharge(3, 1200000, 5000);
    assertEquals(0, a.charges);
    assertEquals(5000, a.recharge);
  }

  @Test
  void rendSequentialRechargeSurvivesRestartTransferAndOfflineTime() {
    var store = new StateStore(folder);
    var a = store.create(MythicType.REND);
    a.charges = 0;
    a.recharge = 1000;
    a.holder = UUID.randomUUID();
    store.save();
    a = new StateStore(folder).artifacts.get(a.id);
    a.recharge(3, 20000, 20999);
    assertEquals(0, a.charges);
    a.recharge(3, 20000, 21000);
    assertEquals(1, a.charges);
    a.holder = UUID.randomUUID();
    a.recharge(3, 20000, 40999);
    assertEquals(1, a.charges);
    a.recharge(3, 20000, 41000);
    assertEquals(2, a.charges);
    a.recharge(3, 20000, 1000000);
    assertEquals(3, a.charges);
    a.charges--;
    a.recharge(3, 20000, 1000001);
    assertEquals(2, a.charges);
  }
}
