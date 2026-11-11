package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.file.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

class ImportedDefaultsTest {
  @TempDir Path folder;

  @Test
  void suppliedGameplayValuesAreFreshDefaultsAndResetValuesWithAllMythicsEnabled()
      throws Exception {
    var supplied =
        YamlConfiguration.loadConfiguration(
            new InputStreamReader(
                getClass().getResourceAsStream("/supplied-defaults.yml"),
                java.nio.charset.StandardCharsets.UTF_8));
    var settings = new Settings(folder);
    for (var type : MythicType.values()) {
      assertTrue(settings.on(type, "enabled"), type.key);
      var section = supplied.getConfigurationSection(type.key);
      if (section == null) continue;
      for (String key : section.getKeys(false)) {
        if (key.equals("enabled")) continue;
        assertEquals(section.getDouble(key), settings.value(type, key), 1e-9, type.key + "." + key);
      }
      for (var spec : settings.specs(type))
        if (!spec.key().equals("enabled")) settings.set(type, spec, spec.min());
      settings.reset(type);
      for (String key : section.getKeys(false))
        if (!key.equals("enabled"))
          assertEquals(
              section.getDouble(key), settings.value(type, key), 1e-9, type.key + "." + key);
    }
    settings.close();
    try { // Reload must also skip historical default substitutions.
      settings = new Settings(folder);
      assertEquals(50, settings.value(MythicType.BLAZING, "damage"));
      assertEquals(2, settings.value(MythicType.BLAZING, "charge"));
      assertEquals(1.5, settings.value(MythicType.BLAZING, "summon-charge"));
    } finally {
      settings.close();
    }
  }

  @Test
  void existingValuesIncludingPreviousDefaultsAndDisabledStatesArePreserved() throws Exception {
    Files.writeString(
        folder.resolve("settings.yml"),
        """
        revision: 11
        guardian:
          cooldown: 5
          damage: 10
          enabled: 0
        sculk:
          radius-max: 16
          charge: 5
          minimum: 90
          cooldown: 5
        blazing:
          damage: 25
          charge: 1
          enabled: 0
        zephyr:
          lacerate-hits: 10
          lacerate-interval: 0.25
          lacerate-damage: 5
          lacerate-lift-height: 0.4
          height-max-scale: 1.5
        """);
    var settings = new Settings(folder);
    assertEquals(5, settings.value(MythicType.GUARDIAN, "cooldown"));
    assertEquals(10, settings.value(MythicType.GUARDIAN, "damage"));
    assertFalse(settings.on(MythicType.GUARDIAN, "enabled"));
    assertEquals(16, settings.value(MythicType.SCULK, "radius-max"));
    assertEquals(1, settings.value(MythicType.SCULK, "windup"));
    assertEquals(15, settings.value(MythicType.SCULK, "charge-rate"));
    assertEquals(30, settings.sculkMinimumSpend());
    var saved = YamlConfiguration.loadConfiguration(folder.resolve("settings.yml").toFile());
    assertFalse(saved.isSet("sculk.charge"));
    assertEquals(90, saved.getInt("sculk.minimum"));
    assertEquals(5, settings.value(MythicType.SCULK, "cooldown"));
    assertEquals(25, settings.value(MythicType.BLAZING, "damage"));
    assertEquals(1, settings.value(MythicType.BLAZING, "charge"));
    assertFalse(settings.on(MythicType.WITHERED, "enabled"));
    assertEquals(10, settings.value(MythicType.ZEPHYR, "lacerate-hits"));
    assertEquals(.25, settings.value(MythicType.ZEPHYR, "lacerate-interval"));
    assertEquals(5, settings.value(MythicType.ZEPHYR, "lacerate-damage"));
    assertEquals(.4, settings.value(MythicType.ZEPHYR, "lacerate-lift-height"));
    assertEquals(1.5, settings.value(MythicType.ZEPHYR, "height-max-scale"));
    settings.close();
  }
}
