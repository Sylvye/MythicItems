package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

class SettingsTest {
  @TempDir Path folder;

  @Test
  void dialBuffMigratesOnceAndAimSettingsPersistAndReset() throws Exception {
    for (double old : new double[] {.3, .7}) {
      java.nio.file.Files.writeString(
          folder.resolve("settings.yml"), "revision: 10\ndial:\n  speed: " + old + "\n");
      var settings = new Settings(folder);
      assertEquals(old == .3 ? .5 : old, settings.value(MythicType.DIAL, "speed"));
      assertEquals(6, settings.value(MythicType.DIAL, "aim-angle"));
      var angle =
          settings.specs(MythicType.DIAL).stream()
              .filter(s -> s.key().equals("aim-angle"))
              .findFirst()
              .orElseThrow();
      assertThrows(IllegalArgumentException.class, () -> angle.validate(-.1));
      assertThrows(IllegalArgumentException.class, () -> angle.validate(30.1));
      settings.set(MythicType.DIAL, angle, 12.5);
      var speed =
          settings.specs(MythicType.DIAL).stream()
              .filter(s -> s.key().equals("speed"))
              .findFirst()
              .orElseThrow();
      settings.set(MythicType.DIAL, speed, .3);
      settings.close();
      settings = new Settings(folder);
      assertEquals(.3, settings.value(MythicType.DIAL, "speed"));
      assertEquals(12.5, settings.value(MythicType.DIAL, "aim-angle"));
      settings.reset(MythicType.DIAL);
      assertEquals(.5, settings.value(MythicType.DIAL, "speed"));
      assertEquals(6, settings.value(MythicType.DIAL, "aim-angle"));
      settings.close();
    }
  }

  @Test
  void sculkCoverageDefaultsMigrateWithoutOverwritingCustomValues() throws Exception {
    java.nio.file.Files.writeString(
        folder.resolve("settings.yml"),
        "revision: 8\nsculk:\n  radius-max: 12\n  charge-particles: 12\n");
    var settings = new Settings(folder);
    assertEquals(16, settings.value(MythicType.SCULK, "radius-max"));
    assertEquals(48, settings.value(MythicType.SCULK, "charge-particles"));
    settings.close();
    java.nio.file.Files.writeString(
        folder.resolve("settings.yml"),
        "revision: 8\nsculk:\n  radius-max: 24\n  charge-particles: 32\n");
    settings = new Settings(folder);
    assertEquals(24, settings.value(MythicType.SCULK, "radius-max"));
    assertEquals(32, settings.value(MythicType.SCULK, "charge-particles"));
    settings.close();
  }

  @Test
  void suppliedDefaultsAndBorderMigrationPreserveOverrides() throws Exception {
    var s = new Settings(folder);
    var guardian =
        java.util.Map.ofEntries(
            java.util.Map.entry("cooldown", 15d), java.util.Map.entry("damage", 6d),
            java.util.Map.entry("mine-max", 2d), java.util.Map.entry("range", 32d),
            java.util.Map.entry("mine-min", .1), java.util.Map.entry("hardness", .1),
            java.util.Map.entry("knockback", .15), java.util.Map.entry("pulse", .25),
            java.util.Map.entry("geyser-damage", 35d),
                java.util.Map.entry("geyser-pressure-damage", 5d));
    for (var entry : guardian.entrySet())
      assertEquals(entry.getValue(), s.value(MythicType.GUARDIAN, entry.getKey()), entry.getKey());
    assertEquals(60, s.value(MythicType.SCULK, "cooldown"));
    assertEquals(4.5, s.value(MythicType.BLAZING, "base-bonus"));
    assertEquals(3.5, s.value(MythicType.WITHERED, "base-bonus"));
    assertEquals(15, s.value(MythicType.BLAZING, "cooldown"));
    assertEquals(32, s.value(MythicType.REND, "border-radius"));
    s.close();
    java.nio.file.Files.writeString(
        folder.resolve("settings.yml"),
        "revision: 6\nrend:\n  border-radius: 500\nguardian:\n  damage: 7\n  pulse: 0.25\n");
    s = new Settings(folder);
    assertTrue(s.hardcoreBans());
    assertEquals(32, s.value(MythicType.REND, "border-radius"));
    assertEquals(7, s.value(MythicType.GUARDIAN, "damage"));
    assertEquals(.25, s.value(MythicType.GUARDIAN, "pulse"));
    s.close();
    java.nio.file.Files.writeString(
        folder.resolve("settings.yml"), "revision: 6\nrend:\n  border-radius: 96\n");
    s = new Settings(folder);
    assertEquals(96, s.value(MythicType.REND, "border-radius"));
    s.close();
  }

  @Test
  void sculkDamageAndRendDefaultMigrationPreserveCustomSettings() throws Exception {
    java.nio.file.Files.writeString(
        folder.resolve("settings.yml"),
        "revision: 5\n"
            + "rend:\n"
            + "  portal-charge: 2\n"
            + "sculk:\n"
            + "  damage-min: 5\n"
            + "  damage-max: 80\n"
            + "  damage-per-level: 4\n");
    var settings = new Settings(folder);
    assertEquals(10, settings.value(MythicType.REND, "portal-charge"));
    assertEquals(0, settings.value(MythicType.SCULK, "base-damage"));
    assertEquals(4, settings.value(MythicType.SCULK, "damage-per-level"));
    assertFalse(
        settings.specs(MythicType.SCULK).stream()
            .anyMatch(s -> s.key().equals("damage-min") || s.key().equals("damage-max")));
    settings.close();
    var yaml =
        org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
            folder.resolve("settings.yml").toFile());
    assertFalse(yaml.isSet("sculk.damage-min"));
    assertFalse(yaml.isSet("sculk.damage-max"));
    yaml.set("revision", 5);
    yaml.set("rend.portal-charge", 4);
    yaml.save(folder.resolve("settings.yml").toFile());
    settings = new Settings(folder);
    assertEquals(4, settings.value(MythicType.REND, "portal-charge"));
    settings.close();
    java.nio.file.Files.delete(folder.resolve("settings.yml"));
    settings = new Settings(folder);
    assertEquals(3.5, settings.value(MythicType.SCULK, "damage-per-level"));
    settings.close();
  }

  @Test
  void fixedSkullChargeMigratesOnceAndRemovesScalingControls() throws Exception {
    java.nio.file.Files.writeString(
        folder.resolve("settings.yml"),
        "revision: 3\nblazing:\n  charge: 3\n  charge-min: 0.5\n  skulls: 2\n  skulls-max: 40\n");
    var settings = new Settings(folder);
    assertEquals(1, settings.value(MythicType.BLAZING, "charge"));
    assertTrue(
        settings.specs(MythicType.BLAZING).stream()
            .noneMatch(s -> Set.of("charge-min", "skulls", "skulls-max").contains(s.key())));
    var yaml =
        org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
            folder.resolve("settings.yml").toFile());
    assertEquals(11, yaml.getInt("revision"));
    for (String key : Set.of("charge-min", "skulls", "skulls-max"))
      assertFalse(yaml.isSet("blazing." + key));
    var charge =
        settings.specs(MythicType.BLAZING).stream()
            .filter(s -> s.key().equals("charge"))
            .findFirst()
            .orElseThrow();
    settings.set(MythicType.BLAZING, charge, 3);
    settings.close();
    var restored = new Settings(folder);
    assertEquals(3, restored.value(MythicType.BLAZING, "charge"));
    restored.close();
    java.nio.file.Files.writeString(
        folder.resolve("settings.yml"), "revision: 3\nblazing:\n  charge: 2.5\n");
    var custom = new Settings(folder);
    assertEquals(2.5, custom.value(MythicType.BLAZING, "charge"));
    custom.close();
    java.nio.file.Files.delete(folder.resolve("settings.yml"));
    var fresh = new Settings(folder);
    assertEquals(2, fresh.value(MythicType.BLAZING, "charge"));
    fresh.close();
  }

  @Test
  void combatDefaultsMigrateWithoutOverwritingCustomTuning() throws Exception {
    for (int cone : new int[] {18, 27}) {
      java.nio.file.Files.writeString(
          folder.resolve("settings.yml"),
          "revision: 9\nblazing:\n  cone: "
              + cone
              + "\n"
              + "  blue-skull-count: 47\n"
              + "seraph:\n"
              + "  critical-sneak-grace: 0.25\n"
              + "  sword-height-above: 48\n");
      var settings = new Settings(folder);
      assertEquals(cone == 18 ? 20 : 27, settings.value(MythicType.BLAZING, "cone"));
      assertEquals(47, settings.integer(MythicType.BLAZING, "blue-skull-count"));
      assertEquals(.25, settings.value(MythicType.SERAPH, "critical-sneak-grace"));
      assertEquals(48, settings.value(MythicType.SERAPH, "sword-height-above"));
      assertEquals(8, settings.value(MythicType.SERAPH, "sword-height-below"));
      settings.close();
    }
  }

  @Test
  void rejectsInvalidInputAndPersistsExactValues() {
    var settings = new Settings(folder);
    var spec =
        settings.specs(MythicType.GUARDIAN).stream()
            .filter(s -> s.key().equals("damage"))
            .findFirst()
            .orElseThrow();
    assertThrows(
        IllegalArgumentException.class, () -> settings.set(MythicType.GUARDIAN, spec, Double.NaN));
    assertThrows(IllegalArgumentException.class, () -> settings.set(MythicType.GUARDIAN, spec, -1));
    settings.set(MythicType.GUARDIAN, spec, 8.25);
    settings.save();
    var restored = new Settings(folder);
    assertEquals(8.25, restored.value(MythicType.GUARDIAN, "damage"));
    restored.close();
    settings.reset(MythicType.GUARDIAN);
    assertEquals(6, settings.value(MythicType.GUARDIAN, "damage"));
    settings.close();
  }

  @Test
  void rejectsFractionalCounts() {
    var settings = new Settings(folder);
    var spec =
        settings.specs(MythicType.DIAL).stream()
            .filter(s -> s.key().equals("count"))
            .findFirst()
            .orElseThrow();
    assertThrows(IllegalArgumentException.class, () -> settings.set(MythicType.DIAL, spec, 2.5));
    settings.close();
  }

  @Test
  void migrationPreservesCustomDamageAndConvertsExistingBonusHealth() throws Exception {
    java.nio.file.Files.writeString(
        folder.resolve("settings.yml"),
        "blazing:\n  damage: 17\ntotem:\n  absorption: 20\n  recharge: 1200\n");
    var settings = new Settings(folder);
    assertEquals(17, settings.value(MythicType.BLAZING, "damage"));
    assertEquals(10, settings.value(MythicType.TOTEM, "absorption"));
    assertEquals(1, settings.value(MythicType.TOTEM, "recharge"));
    settings.close();
    var restored = new Settings(folder);
    assertEquals(10, restored.value(MythicType.TOTEM, "absorption"));
    restored.close();
  }

  @Test
  void combatAndGardenDefaultsMigrateOnceAndKeepCustomValues() throws Exception {
    java.nio.file.Files.writeString(
        folder.resolve("settings.yml"),
        "revision: 2\nguardian:\n  knockback: 1\ndial:\n  radius: 16\nblazing:\n  terrain: 0\n");
    var settings = new Settings(folder);
    assertEquals(.15, settings.value(MythicType.GUARDIAN, "knockback"));
    assertEquals(48, settings.value(MythicType.DIAL, "radius"));
    assertEquals(1.4, settings.value(MythicType.BLAZING, "blue-skull-speed"));
    assertTrue(settings.on(MythicType.BLAZING, "terrain"));
    var terrain =
        settings.specs(MythicType.BLAZING).stream()
            .filter(s -> s.key().equals("terrain"))
            .findFirst()
            .orElseThrow();
    settings.set(MythicType.BLAZING, terrain, 0);
    settings.close();
    var restored = new Settings(folder);
    assertFalse(restored.on(MythicType.BLAZING, "terrain"));
    restored.close();
    java.nio.file.Files.writeString(
        folder.resolve("settings.yml"),
        "revision: 2\nguardian:\n  knockback: 0.4\ndial:\n  radius: 29\n");
    var custom = new Settings(folder);
    assertEquals(.4, custom.value(MythicType.GUARDIAN, "knockback"));
    assertEquals(29, custom.value(MythicType.DIAL, "radius"));
    custom.close();
  }

  @Test
  void guardianPulseMigrationPreservesCustomIntervalsAndGeyserDefaults() throws Exception {
    java.nio.file.Files.writeString(
        folder.resolve("settings.yml"), "revision: 4\nguardian:\n  pulse: 0.5\n");
    var settings = new Settings(folder);
    assertEquals(.25, settings.value(MythicType.GUARDIAN, "pulse"));
    assertEquals(64, settings.value(MythicType.GUARDIAN, "geyser-range"));
    assertEquals(60, settings.value(MythicType.GUARDIAN, "geyser-cooldown"));
    assertEquals(35, settings.value(MythicType.GUARDIAN, "geyser-damage"));
    assertEquals(5, settings.value(MythicType.GUARDIAN, "geyser-pressure-damage"));
    settings.close();
    java.nio.file.Files.writeString(
        folder.resolve("settings.yml"), "revision: 4\nguardian:\n  pulse: 0.7\n");
    settings = new Settings(folder);
    assertEquals(.7, settings.value(MythicType.GUARDIAN, "pulse"));
    settings.close();
  }

  @Test
  void newSpeedAndExpandedRadiusValidateAndPersist() {
    var settings = new Settings(folder);
    var speed =
        settings.specs(MythicType.BLAZING).stream()
            .filter(s -> s.key().equals("blue-skull-speed"))
            .findFirst()
            .orElseThrow();
    assertThrows(IllegalArgumentException.class, () -> settings.set(MythicType.BLAZING, speed, 0));
    assertThrows(
        IllegalArgumentException.class, () -> settings.set(MythicType.BLAZING, speed, 5.1));
    settings.set(MythicType.BLAZING, speed, 2.5);
    var radius =
        settings.specs(MythicType.DIAL).stream()
            .filter(s -> s.key().equals("radius"))
            .findFirst()
            .orElseThrow();
    settings.set(MythicType.DIAL, radius, 128);
    settings.close();
    var restored = new Settings(folder);
    assertEquals(2.5, restored.value(MythicType.BLAZING, "blue-skull-speed"));
    assertEquals(128, restored.value(MythicType.DIAL, "radius"));
    restored.close();
  }

  @Test
  void treeDensityDefaultsValidatesAndPersistsWithoutChangingExistingValues() {
    var settings = new Settings(folder);
    var density =
        settings.specs(MythicType.DIAL).stream()
            .filter(s -> s.key().equals("tree-density"))
            .findFirst()
            .orElseThrow();
    assertEquals(16, settings.value(MythicType.DIAL, "tree-density"));
    assertEquals(1, density.step());
    assertThrows(IllegalArgumentException.class, () -> settings.set(MythicType.DIAL, density, -1));
    assertThrows(IllegalArgumentException.class, () -> settings.set(MythicType.DIAL, density, 65));
    assertThrows(IllegalArgumentException.class, () -> settings.set(MythicType.DIAL, density, 1.5));
    settings.set(MythicType.DIAL, density, 0);
    settings.close();
    var restored = new Settings(folder);
    assertEquals(0, restored.value(MythicType.DIAL, "tree-density"));
    assertEquals(48, restored.value(MythicType.DIAL, "radius"));
    restored.set(MythicType.DIAL, density, 64);
    restored.close();
    var maximum = new Settings(folder);
    assertEquals(64, maximum.value(MythicType.DIAL, "tree-density"));
    maximum.close();
  }

  @Test
  void wardensDefaultEnabledAndPersistDisabled() {
    var settings = new Settings(folder);
    assertTrue(settings.on(MythicType.SCULK, "wardens"));
    var spec =
        settings.specs(MythicType.SCULK).stream()
            .filter(s -> s.key().equals("wardens"))
            .findFirst()
            .orElseThrow();
    assertThrows(IllegalArgumentException.class, () -> settings.set(MythicType.SCULK, spec, .5));
    settings.set(MythicType.SCULK, spec, 0);
    settings.close();
    var restored = new Settings(folder);
    assertFalse(restored.on(MythicType.SCULK, "wardens"));
    restored.close();
  }

  @Test
  void rendConfigurationValidatesPersistsAndResetsAllDefaults() {
    var settings = new Settings(folder);
    var defaults =
        java.util.Map.ofEntries(
            java.util.Map.entry("portal-charge", 10d),
            java.util.Map.entry("close-charge", 1d),
            java.util.Map.entry("portal-create-cooldown", 10d),
            java.util.Map.entry("charge", .5),
            java.util.Map.entry("distance", 8d),
            java.util.Map.entry("boost", 1.6),
            java.util.Map.entry("damage", 6d),
            java.util.Map.entry("blindness", 3d),
            java.util.Map.entry("cap", 3d),
            java.util.Map.entry("recharge", 25d),
            java.util.Map.entry("decay", 2d),
            java.util.Map.entry("range", 32d),
            java.util.Map.entry("portal-cooldown", 3d),
            java.util.Map.entry("exit-up", .6),
            java.util.Map.entry("exit-forward", .35),
            java.util.Map.entry("resistance", 2d),
            java.util.Map.entry("regeneration", 2d),
            java.util.Map.entry("linger", 5d),
            java.util.Map.entry("border-radius", 32d));
    defaults.forEach((key, value) -> assertEquals(value, settings.value(MythicType.REND, key)));
    for (var spec : settings.specs(MythicType.REND)) {
      assertThrows(
          IllegalArgumentException.class, () -> settings.set(MythicType.REND, spec, Double.NaN));
      assertThrows(
          IllegalArgumentException.class,
          () -> settings.set(MythicType.REND, spec, spec.min() - 1));
      settings.set(MythicType.REND, spec, spec.max());
    }
    settings.close();
    var restored = new Settings(folder);
    for (var spec : restored.specs(MythicType.REND))
      assertEquals(spec.max(), restored.value(MythicType.REND, spec.key()));
    restored.reset(MythicType.REND);
    restored.close();
    restored = new Settings(folder);
    for (var entry : defaults.entrySet())
      assertEquals(entry.getValue(), restored.value(MythicType.REND, entry.getKey()));
    restored.close();
  }
}
