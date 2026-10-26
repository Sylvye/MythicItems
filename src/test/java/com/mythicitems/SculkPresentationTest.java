package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.*;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.*;
import org.bukkit.block.BlockState;
import org.junit.jupiter.api.*;

class SculkPresentationTest {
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

  void setting(String key, double value) {
    var spec =
        f.plugin.settings.specs(MythicType.SCULK).stream()
            .filter(s -> s.key().equals(key))
            .findFirst()
            .orElseThrow();
    f.plugin.settings.set(MythicType.SCULK, spec, value);
  }

  @Test
  void bankBarUsesLevelsIncludingFractionalLevelsAndChangedCap() throws Exception {
    var artifact = f.grant(MythicType.SCULK);
    var field = Abilities.class.getDeclaredField("cooldownBars");
    field.setAccessible(true);
    @SuppressWarnings("unchecked")
    var bars = (Map<UUID, Map<String, BossBar>>) field.get(f.plugin.abilities);
    for (int points :
        new int[] {
          0, StateStore.xpAtLevel(29), StateStore.xpAtLevel(29) + 3, StateStore.xpAtLevel(100)
        }) {
      artifact.xp = points;
      f.plugin.abilities.tick();
      assertEquals(
          StateStore.levelAtXp(points) / 100.0,
          bars.get(f.player.getUniqueId()).get("resource:sculk-bank").progress(),
          .000001);
      assertEquals(points, artifact.xp);
    }
    artifact.absorbXp = false;
    f.plugin.abilities.tick();
    assertTrue(
        net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
            .serialize(bars.get(f.player.getUniqueId()).get("resource:sculk-bank").name())
            .contains("Absorb mode: OFF"));
    setting("cap", 20);
    artifact.xp = StateStore.xpAtLevel(29);
    f.plugin.abilities.tick();
    assertEquals(1, bars.get(f.player.getUniqueId()).get("resource:sculk-bank").progress());
    assertEquals(StateStore.xpAtLevel(29), artifact.xp, "presentation must not change stored XP");
    setting("cap", 50);
    f.plugin.abilities.tick();
    assertEquals(
        .58, bars.get(f.player.getUniqueId()).get("resource:sculk-bank").progress(), .000001);
  }

  @Test
  void decorationSpacingIsThreeDimensionalIndependentAndChunkSafe() {
    World world = mock(World.class);
    Chunk chunk = mock(Chunk.class);
    when(world.isChunkLoaded(0, 0)).thenReturn(true);
    when(world.getChunkAt(0, 0)).thenReturn(chunk);
    BlockState sensor = mock(BlockState.class), shrieker = mock(BlockState.class);
    when(sensor.getType()).thenReturn(Material.CALIBRATED_SCULK_SENSOR);
    when(sensor.getLocation()).thenReturn(new Location(world, 0, 64, 0));
    when(shrieker.getType()).thenReturn(Material.SCULK_SHRIEKER);
    when(shrieker.getLocation()).thenReturn(new Location(world, 15, 64, 15));
    when(chunk.getTileEntities()).thenReturn(new BlockState[] {sensor, shrieker});
    var terrain = f.plugin.abilities.terrain;
    assertFalse(
        terrain.sculkDecorationAllowed(new Location(world, 7, 64, 0), Material.SCULK_SENSOR));
    assertTrue(
        terrain.sculkDecorationAllowed(new Location(world, 8, 64, 0), Material.SCULK_SENSOR));
    assertTrue(
        terrain.sculkDecorationAllowed(new Location(world, 0, 72, 0), Material.SCULK_SENSOR));
    assertTrue(
        terrain.sculkDecorationAllowed(new Location(world, 0, 65, 0), Material.SCULK_SHRIEKER));
    assertFalse(
        terrain.sculkDecorationAllowed(new Location(world, 14, 64, 15), Material.SCULK_SHRIEKER));
    assertTrue(
        terrain.sculkDecorationAllowed(new Location(world, 0, 64, 0), Material.SCULK_CATALYST));
    setting("sensor-spacing", 0);
    assertTrue(
        terrain.sculkDecorationAllowed(new Location(world, 1, 64, 0), Material.SCULK_SENSOR));
    verify(world, never()).getChunkAt(-1, 0);
    verify(world, never()).getChunkAt(1, 0);
  }
}
