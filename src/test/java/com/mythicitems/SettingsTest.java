package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

class SettingsTest {
  @TempDir Path folder;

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
    assertEquals(4, settings.value(MythicType.GUARDIAN, "damage"));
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
}
