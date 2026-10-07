package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.*;

class TotemClockTest {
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
  void consecutiveDawnsRechargeAfterSpendingAndAfterRewind() {
    var w = f.player.getWorld();
    w.setFullTime(1000);
    var a = f.grant(MythicType.TOTEM);
    a.charges = 0;
    f.plugin.store.dawn(w, 3, 1);
    for (int day = 1; day <= 4; day++) {
      w.setFullTime(day * 24000L);
      assertTrue(f.plugin.store.dawn(w, 3, 1));
      assertEquals(1, a.charges);
      a.charges--;
      assertFalse(f.plugin.store.dawn(w, 3, 1));
      assertEquals(0, a.charges);
    }
    w.setFullTime(18000);
    assertFalse(f.plugin.store.dawn(w, 3, 1));
    w.setFullTime(24000);
    assertTrue(f.plugin.store.dawn(w, 3, 1));
    assertEquals(1, a.charges);
  }

  @Test
  void legacyFutureClockRebasesAndForwardLegacyClockCatchesUp() throws Exception {
    var folder = f.plugin.getDataFolder().toPath();
    var w = f.player.getWorld();
    var a = f.grant(MythicType.TOTEM);
    a.charges = 0;
    a.rechargeDay = 100;
    f.plugin.store.clockWorld = w.getUID().toString();
    f.plugin.store.clockDay = 100;
    f.plugin.store.save();
    var yaml = YamlConfiguration.loadConfiguration(folder.resolve("state.yml").toFile());
    yaml.set("schema-version", 2);
    yaml.set("clock-observed-day", null);
    yaml.save(folder.resolve("state.yml").toFile());
    var migrated = new StateStore(folder);
    w.setFullTime(24000);
    migrated.dawn(w, 3, 1);
    assertEquals(0, migrated.artifacts.get(a.id).charges);
    w.setFullTime(48000);
    migrated.dawn(w, 3, 1);
    assertEquals(1, migrated.artifacts.get(a.id).charges);
    var restarted = new StateStore(folder);
    restarted.dawn(w, 3, 1);
    assertEquals(1, restarted.artifacts.get(a.id).charges);
    w.setFullTime(96000);
    restarted.dawn(w, 3, 1);
    assertEquals(3, restarted.artifacts.get(a.id).charges);
    // The unchanged legacy snapshot retains forward-day catch-up.
    yaml.save(folder.resolve("state.yml").toFile());
    var forward = new StateStore(folder);
    w.setFullTime(102 * 24000L);
    forward.dawn(w, 3, 1);
    assertEquals(2, forward.artifacts.get(a.id).charges);
  }

  @Test
  void invalidClockWorldRecoversWithoutGrantingForReplacementWorldAge() {
    var w = f.player.getWorld();
    w.setFullTime(1000);
    var a = f.grant(MythicType.TOTEM);
    a.charges = 0;
    f.plugin.store.dawn(w, 3, 1);
    f.plugin.store.clockWorld = "invalid-world-id";
    w.setFullTime(200 * 24000L + 23000);
    assertSame(w, f.plugin.store.primaryClock(f.server));
    f.plugin.store.dawn(w, 3, 1);
    assertEquals(0, a.charges);
    w.setFullTime(201 * 24000L);
    f.plugin.store.dawn(w, 3, 1);
    assertEquals(1, a.charges);
    f.plugin.store.clockWorld = UUID.randomUUID().toString();
    assertSame(w, f.plugin.store.primaryClock(f.server));
  }

  @SuppressWarnings("unchecked")
  @Test
  void dawnAndAbilityCooldownBothUseSecondsAndCoexist() throws Exception {
    var a = f.grant(MythicType.TOTEM);
    a.charges = 1;
    a.cooldowns.put("active", System.currentTimeMillis() + 60000);
    f.player.getWorld().setFullTime(23000);
    var update =
        Abilities.class.getDeclaredMethod("updateCooldowns", org.bukkit.entity.Player.class);
    update.setAccessible(true);
    update.invoke(f.plugin.abilities, f.player);
    var field = Abilities.class.getDeclaredField("cooldownBars");
    field.setAccessible(true);
    var bars =
        ((Map<UUID, Map<String, BossBar>>) field.get(f.plugin.abilities))
            .get(f.player.getUniqueId());
    assertTrue(bars.get("Next charge at dawn").name().toString().contains("50s"));
    assertTrue(bars.get(MythicType.TOTEM.title).name().toString().contains("60s"));
    assertTrue(bars.values().stream().noneMatch(bar -> bar.name().toString().contains("ticks")));
    assertEquals(1, a.charges);
  }
}
