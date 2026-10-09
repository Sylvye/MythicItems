package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.*;

class LoreTest {
  GameplayTest fixture;

  @BeforeEach
  void setup() {
    fixture = new GameplayTest();
    fixture.setup();
  }

  @AfterEach
  void cleanup() {
    fixture.cleanup();
  }

  @Test
  void compactLoreHasReadableLinesAndStyledTriggersForEveryItem() {
    var plain = PlainTextComponentSerializer.plainText();
    for (var type : MythicType.values()) {
      var lore = fixture.plugin.items.preview(type).lore();
      assertNotNull(lore);
      var lines = lore.stream().map(plain::serialize).toList();
      assertEquals(type.child() ? "LEGENDARY" : "MYTHIC", lines.getLast());
      assertEquals(fixture.plugin.items.description(type), lines.subList(0, lines.size() - 2));
      assertTrue(lines.stream().allMatch(line -> line.length() <= 40), type.toString());
      assertTrue(
          lore.stream()
              .filter(line -> !plain.serialize(line).isEmpty())
              .allMatch(
                  line -> line.decoration(TextDecoration.ITALIC) == TextDecoration.State.FALSE));
      assertTrue(lore.stream().anyMatch(line -> NamedTextColor.GOLD.equals(line.color())));
      assertTrue(
          lore.stream()
              .anyMatch(
                  line ->
                      NamedTextColor.YELLOW.equals(line.color())
                          || line.children().stream()
                              .anyMatch(child -> NamedTextColor.YELLOW.equals(child.color()))));
      System.out.println(type.title + "\n" + String.join("\n", lines));
    }
  }

  @Test
  void everyArtifactRetainsUnbreakabilityWithoutItsVanillaTooltip() {
    for (var type : MythicType.values()) {
      var meta = fixture.plugin.items.preview(type).getItemMeta();
      assertTrue(meta.isUnbreakable(), type.toString());
      assertTrue(meta.hasItemFlag(org.bukkit.inventory.ItemFlag.HIDE_UNBREAKABLE), type.toString());
    }
  }

  @Test
  void liveStateAndDisabledNoticeStayAboveRarity() {
    for (var type : List.of(MythicType.SCULK, MythicType.TOTEM, MythicType.REND)) {
      var artifact = fixture.grant(type);
      var spec =
          fixture.plugin.settings.specs(type).stream()
              .filter(setting -> setting.key().equals("enabled"))
              .findFirst()
              .orElseThrow();
      fixture.plugin.settings.set(type, spec, 0);
      var lines =
          fixture.plugin.items.make(artifact).lore().stream()
              .map(PlainTextComponentSerializer.plainText()::serialize)
              .toList();
      assertTrue(
          lines.stream()
              .anyMatch(
                  line -> line.startsWith(type == MythicType.SCULK ? "Bank: " : "Charges: ")));
      assertTrue(lines.contains("Abilities disabled"));
      assertEquals(type.child() ? "LEGENDARY" : "MYTHIC", lines.getLast());
    }
  }
}
