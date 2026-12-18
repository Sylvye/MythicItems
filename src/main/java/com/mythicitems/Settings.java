package com.mythicitems;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import org.bukkit.configuration.file.YamlConfiguration;

public final class Settings {
  private static final String HARDCORE_BANS = "hardcore.ban-infected";

  public record Spec(
      String key,
      String label,
      double initial,
      double min,
      double max,
      double step,
      boolean integer) {
    public double validate(double n) {
      if (!Double.isFinite(n) || n < min || n > max || (integer && n != Math.rint(n)))
        throw new IllegalArgumentException(
            "Allowed: " + min + "–" + max + (integer ? " (whole numbers)" : ""));
      return n;
    }
  }

  private final Path file;
  private final Map<MythicType, List<Spec>> specs = new EnumMap<>(MythicType.class);
  private YamlConfiguration yaml;
  private final java.util.concurrent.ScheduledExecutorService writer =
      java.util.concurrent.Executors.newSingleThreadScheduledExecutor(
          r -> {
            Thread thread = new Thread(r, "MythicItems-settings");
            thread.setDaemon(true);
            return thread;
          });
  private java.util.concurrent.ScheduledFuture<?> pending;
  private volatile RuntimeException writeFailure;
  private java.util.function.Consumer<RuntimeException> errors =
      e -> System.err.println(e.getMessage());

  public Settings(Path folder) {
    file = folder.resolve("settings.yml");
    for (var t : MythicType.values()) {
      specs.put(t, new ArrayList<>());
      add(t, "enabled", "Enabled", 1, 0, 1, 1, true);
      add(t, "passives", "Passives enabled", 1, 0, 1, 1, true);
      add(t, "active", "Actives enabled", 1, 0, 1, 1, true);
      if (t == MythicType.SCULK
          || t == MythicType.DIAL
          || t == MythicType.BLAZING
          || t == MythicType.REND
          || t == MythicType.TOTEM
          || t == MythicType.ZEPHYR)
        add(t, "decay", "Suspended charge decay seconds", 2, .1, 10, .1, false);
    }
    add(MythicType.SERAPH, "decay", "Suspended charge decay seconds", 2, .1, 10, .1, false);
    n(MythicType.ZEPHYR, "charge", "Bounce charge seconds", 1, .1, 30, .1, false);
    n(MythicType.ZEPHYR, "cooldown", "Bounce cooldown seconds", 40, 0, 600, 1, false);
    n(MythicType.ZEPHYR, "forward", "Bounce horizontal velocity", 1.2, 0, 4, .1, false);
    n(MythicType.ZEPHYR, "upward", "Bounce upward velocity", 1.5, .1, 4, .1, false);
    n(MythicType.ZEPHYR, "rebounds", "Maximum landing rebounds", 3, 0, 10, 1, true);
    n(MythicType.ZEPHYR, "duration", "Bounce tracking seconds", 15, 1, 60, 1, false);
    n(MythicType.ZEPHYR, "radius", "Landing burst radius blocks", 4, 1, 16, 1, false);
    n(MythicType.ZEPHYR, "knockback", "Landing horizontal velocity", 1.2, 0, 4, .1, false);
    n(MythicType.ZEPHYR, "landing-upward", "Landing upward velocity", .35, 0, 4, .05, false);
    n(MythicType.ZEPHYR, "height-cap", "Fall height for maximum burst blocks", 18, 1, 256, 1, false);
    n(MythicType.ZEPHYR, "height-min-scale", "Minimum landing burst scale", .5, .1, 1, .05, false);
    n(MythicType.ZEPHYR, "height-max-scale", "Maximum landing burst scale", 2, 1, 4, .1, false);
    n(MythicType.ZEPHYR, "edge-strength", "Knockback fraction at burst edge", .25, 0, 1, .05, false);
    n(MythicType.ZEPHYR, "stomp-horizontal", "Stomp horizontal multiplier", .2, 0, 1, .05, false);
    n(MythicType.ZEPHYR, "stomp-downward", "Stomp downward speed", 1.5, .1, 4, .1, false);
    n(MythicType.ZEPHYR, "wind-lock-time", "Wind charge lockout seconds", 10, .1, 120, 1, false);
    n(
        MythicType.ZEPHYR,
        "wind-multiplier",
        "Thrown wind charge impulse multiplier",
        1.5,
        1,
        4,
        .1,
        false);
    n(MythicType.ZEPHYR, "lacerate-charge", "Lacerate charge seconds", 1.5, .1, 30, .1, false);
    n(MythicType.ZEPHYR, "lacerate-cooldown", "Lacerate cooldown seconds", 120, 0, 600, 5, false);
    n(MythicType.ZEPHYR, "lacerate-radius", "Lacerate radius blocks", 6, 1, 24, 1, false);
    n(MythicType.ZEPHYR, "lacerate-damage", "Lacerate normal damage per hit", 5, 0, 100, .5, false);
    n(MythicType.ZEPHYR, "lacerate-hits", "Lacerate hit count", 30, 1, 40, 1, true);
    n(
        MythicType.ZEPHYR,
        "lacerate-interval",
        "Lacerate hit interval seconds",
        .1,
        .05,
        2,
        .05,
        false);
    n(MythicType.ZEPHYR, "lacerate-launch", "Lacerate final outward and upward speed", 1.2, 0, 4, .1, false);
    n(MythicType.ZEPHYR, "lacerate-lift-height", "Lacerate hover height blocks", 3, 0, 3, .05, false);
    n(MythicType.ZEPHYR, "lacerate-slow-level", "Lacerate slowness level", 4, 1, 10, 1, true);
    n(MythicType.ZEPHYR, "lacerate-slow-time", "Lacerate slowness seconds", 10, .1, 120, 1, false);
    for (var t : List.of(MythicType.SERAPH, MythicType.NEPHILIM)) {
      n(t, "absorption", "Revival absorption hearts", 20, 0, 100, 1, false);
      n(t, "regen-level", "Revival regeneration level", 5, 0, 10, 1, true);
      n(t, "regen-time", "Revival regeneration seconds", 3, .1, 60, .1, false);
      n(t, "sharing", "Share positive potion effects", 1, 0, 1, 1, true);
      n(t, "fire-resistance", "Permanent fire resistance", 1, 0, 1, 1, true);
    }
    n(MythicType.SERAPH, "cursing", "Spread child curses", 1, 0, 1, 1, true);
    n(MythicType.SERAPH, "power-cap", "Maximum holy power", 100, 80, 1000, 10, false);
    n(MythicType.SERAPH, "power-regen", "Holy power per second", 1, 0, 100, .1, false);
    n(MythicType.SERAPH, "health-per-power", "Maximum HP per holy power", .2, 0, 2, .05, false);
    n(MythicType.SERAPH, "charge-min", "Minimum flight charge seconds", .5, .05, 3, .05, false);
    n(MythicType.SERAPH, "charge", "Maximum flight charge seconds", 3, .1, 30, .1, false);
    n(MythicType.SERAPH, "dash-cost", "Flight power per charged second", 10, .1, 100, 1, false);
    n(MythicType.SERAPH, "speed-min", "Minimum flight blocks per tick", 1.2, .1, 5, .1, false);
    n(MythicType.SERAPH, "speed-max", "Maximum flight blocks per tick", 3, .1, 5, .1, false);
    n(MythicType.SERAPH, "cooldown-min", "Minimum flight cooldown seconds", 3, 0, 600, 1, false);
    n(MythicType.SERAPH, "cooldown", "Maximum flight cooldown seconds", 18, 0, 600, 1, false);
    n(MythicType.SERAPH, "dash-time", "Flight tracking seconds", .5, .05, 5, .05, false);
    n(MythicType.SERAPH, "fire-damage", "Holy fire true damage per pulse", 2, 0, 100, .5, false);
    n(MythicType.SERAPH, "fire-pulse", "Holy fire pulse interval seconds", .25, .05, 5, .05, false);
    n(MythicType.SERAPH, "fire-time", "Holy fire lifetime seconds", 10, .05, 60, 1, false);
    n(MythicType.SERAPH, "sword-charge", "Judgment charge seconds", 3, .1, 30, .1, false);
    n(MythicType.SERAPH, "sword-cost", "Judgment holy power cost", 60, 0, 1000, 5, false);
    n(MythicType.SERAPH, "sword-cooldown", "Judgment cooldown seconds", 30, 0, 600, 1, false);
    n(MythicType.SERAPH, "sword-radius", "Judgment radius blocks", 10, 1, 32, 1, false);
    n(
        MythicType.SERAPH,
        "sword-height-above",
        "Judgment height above ground",
        32,
        1,
        128,
        1,
        false);
    n(MythicType.SERAPH, "sword-height-below", "Judgment depth below ground", 8, 0, 128, 1, false);
    n(MythicType.SERAPH, "sword-damage", "Judgment center damage", 200, 0, 1000, 5, false);
    n(MythicType.SERAPH, "sword-launch", "Judgment upward velocity", 1.2, 0, 5, .1, false);
    n(MythicType.SERAPH, "sword-knockback", "Judgment horizontal velocity", 1, 0, 5, .1, false);
    n(MythicType.SERAPH, "slow-level", "Judgment slowness level", 3, 0, 10, 1, true);
    n(MythicType.SERAPH, "slow-time", "Judgment slowness seconds", 5, .1, 60, .5, false);
    n(MythicType.SERAPH, "pool-time", "Judgment pool lifetime seconds", 30, 1, 120, 1, false);
    n(MythicType.SERAPH, "pool-pulse", "Pool reapplication seconds", 1, .25, 30, .25, false);
    n(MythicType.SERAPH, "pool-heal-level", "Pool instant healing level", 2, 0, 5, 1, true);
    n(MythicType.SERAPH, "pool-resistance-level", "Pool resistance level", 1, 0, 5, 1, true);
    n(
        MythicType.SERAPH,
        "critical-sneak-grace",
        "Critical sneak release grace seconds",
        .1,
        0,
        1,
        .05,
        false);
    n(MythicType.SERAPH, "critical-cost", "Critical strike holy power cost", 5, 0, 1000, 1, false);
    n(MythicType.SERAPH, "critical-damage", "Critical strike bonus damage", 10, 0, 1000, 1, false);
    n(MythicType.GUARDIAN, "strength", "Water strength level", 3, 0, 10, 1, true);
    n(MythicType.GUARDIAN, "grace", "Dolphin's Grace", 1, 0, 1, 1, true);
    n(MythicType.GUARDIAN, "breathing", "Water breathing", 1, 0, 1, 1, true);
    n(MythicType.GUARDIAN, "charge", "Charge seconds", 3, .1, 60, .5, false);
    n(MythicType.GUARDIAN, "duration", "Beam seconds", 5, .1, 60, .5, false);
    n(MythicType.GUARDIAN, "range", "Beam range", 32, 1, 128, 1, false);
    n(MythicType.GUARDIAN, "damage", "Damage per pulse", 6, 0, 100, 1, false);
    n(MythicType.GUARDIAN, "pulse", "Pulse interval seconds", .25, .1, 5, .1, false);
    n(MythicType.GUARDIAN, "knockback", "Knockback", .15, 0, 4, .05, false);
    n(MythicType.GUARDIAN, "cooldown", "Cooldown seconds", 15, 0, 600, 5, false);
    n(MythicType.GUARDIAN, "mining", "Block mining enabled", 1, 0, 1, 1, true);
    n(MythicType.GUARDIAN, "hardness", "Mining hardness multiplier", .1, .05, 10, .05, false);
    n(MythicType.GUARDIAN, "mine-min", "Minimum mining seconds", .1, .1, 60, .1, false);
    n(MythicType.GUARDIAN, "mine-max", "Maximum mining seconds", 2, .1, 60, .5, false);
    n(MythicType.GUARDIAN, "decay", "Suspended charge decay seconds", 2, .1, 10, .1, false);
    n(MythicType.GUARDIAN, "hit-padding", "Beam hitbox padding", .6, 0, 3, .1, false);
    n(MythicType.GUARDIAN, "impact-radius", "Block impact splash radius", 1.5, 0, 8, .25, false);
    n(MythicType.GUARDIAN, "impact-damage", "Splash damage per pulse", 4, 0, 100, 1, false);
    n(MythicType.GUARDIAN, "impact-particles", "Splash particles per burst", 48, 0, 200, 8, true);
    n(MythicType.GUARDIAN, "geyser-range", "Geyser range", 64, 1, 128, 1, false);
    n(MythicType.GUARDIAN, "geyser-cooldown", "Geyser cooldown seconds", 60, 0, 600, 5, false);
    n(MythicType.GUARDIAN, "geyser-damage", "Geyser base damage", 35, 0, 100, 1, false);
    n(
        MythicType.GUARDIAN,
        "geyser-pressure-damage",
        "Damage per geyser pressure",
        5,
        0,
        100,
        1,
        false);
    n(MythicType.SCULK, "cap", "XP bank level cap", 100, 10, 200, 1, true);
    n(MythicType.SCULK, "minimum", "Minimum spend level", 10, 1, 200, 1, true);
    n(MythicType.SCULK, "max-spend", "Maximum spend level", 30, 1, 200, 1, true);
    n(MythicType.SCULK, "windup", "Wind-up seconds", 1, .1, 10, .1, false);
    n(MythicType.SCULK, "charge-rate", "Charge rate (levels per second)", 15, 1, 100, .5, false);
    n(MythicType.SCULK, "cooldown", "Cooldown seconds", 60, 0, 600, 5, false);
    n(MythicType.SCULK, "base-damage", "Blast base damage (HP)", 0, 0, 1000, 1, false);
    n(MythicType.SCULK, "damage-per-level", "Blast damage per level (HP)", 3.5, 0, 100, .5, false);
    for (String k : List.of("radius", "knockback")) {
      double low = k.equals("radius") ? 5 : 1, high = k.equals("radius") ? 24 : 3;
      n(
          MythicType.SCULK,
          k + "-min",
          "Minimum " + k,
          low,
          0,
          k.equals("knockback") ? 4 : 100,
          .5,
          false);
      n(
          MythicType.SCULK,
          k + "-max",
          "Maximum " + k,
          high,
          0,
          k.equals("knockback") ? 4 : 100,
          .5,
          false);
    }
    n(MythicType.SCULK, "sensor-spacing", "Minimum sensor spacing (blocks)", 8, 0, 64, 1, false);
    n(
        MythicType.SCULK,
        "shrieker-spacing",
        "Minimum shrieker spacing (blocks)",
        12,
        0,
        64,
        1,
        false);
    n(MythicType.SCULK, "wardens", "Generated shriekers can summon Wardens", 1, 0, 1, 1, true);
    n(MythicType.SCULK, "spread", "Sculk spread enabled", 1, 0, 1, 1, true);
    n(MythicType.SCULK, "darkness", "Darkness immunity", 1, 0, 1, 1, true);
    n(MythicType.SCULK, "charge-particles", "Charge soul particles per pulse", 64, 0, 64, 1, true);
    n(
        MythicType.SCULK,
        "particle-interval",
        "Charge particle interval seconds",
        .25,
        .05,
        2,
        .05,
        false);
    n(MythicType.SCULK, "blast-rays", "Blast sonic wave rays", 16, 0, 48, 1, true);
    n(MythicType.SCULK, "blast-pops", "Explosion sculk pop particles", 240, 0, 1200, 20, true);
    n(MythicType.DIAL, "barrage-charge", "Barrage charge seconds", 2, 0.1, 30, 0.1, false);
    n(MythicType.DIAL, "barrage-cooldown", "Barrage cooldown seconds", 30, 0, 600, 1, false);
    n(MythicType.DIAL, "barrage-count", "Barrage projectile count", 5, 1, 64, 1, true);
    n(
        MythicType.DIAL,
        "barrage-interval",
        "Barrage shot interval seconds",
        0.2,
        0.05,
        5,
        0.05,
        false);
    n(
        MythicType.DIAL,
        "barrage-size",
        "Barrage projectile width blocks",
        0.75,
        0.1,
        4,
        0.05,
        false);
    n(MythicType.DIAL, "barrage-speed", "Barrage speed blocks per tick", 2.5, 0.1, 10, 0.1, false);
    n(MythicType.DIAL, "barrage-range", "Barrage maximum range blocks", 32, 1, 128, 1, false);
    n(MythicType.DIAL, "barrage-damage", "Barrage damage per hit", 10, 0, 200, 0.5, false);
    n(
        MythicType.DIAL,
        "barrage-health-loss",
        "Barrage maximum HP loss per hit",
        2,
        0,
        20,
        0.5,
        false);
    n(
        MythicType.DIAL,
        "barrage-health-recovery",
        "Barrage recovery after last hit seconds",
        30,
        1,
        600,
        1,
        false);
    n(
        MythicType.DIAL,
        "barrage-blindness-time",
        "Barrage blindness seconds",
        1,
        0,
        30,
        0.05,
        false);
    n(MythicType.DIAL, "speed", "Turned-back speed bonus fraction", .5, 0, 2, .05, false);
    n(MythicType.DIAL, "range", "Stare range", 24, 1, 128, 1, false);
    n(MythicType.DIAL, "aim-angle", "Stare aim half-angle degrees", 6, 0, 30, .5, false);
    n(MythicType.DIAL, "resistance", "Pale garden resistance level", 1, 0, 10, 1, true);
    n(MythicType.DIAL, "count", "Creaking count", 16, 1, 32, 1, true);
    n(MythicType.DIAL, "health-loss", "Maximum HP lost per summon hit", 2, 0, 20, .5, false);
    n(
        MythicType.DIAL,
        "health-recovery",
        "Health recovery after last hit (seconds)",
        60,
        1,
        600,
        5,
        false);
    n(MythicType.DIAL, "radius", "Conversion radius", 48, 1, 128, 1, true);
    n(MythicType.DIAL, "tree-density", "Tree attempts per 256 blocks", 16, 0, 64, 1, true);
    n(MythicType.DIAL, "conversion", "Garden conversion enabled", 1, 0, 1, 1, true);
    n(MythicType.DIAL, "charge", "Summon charge seconds", 2, .1, 30, .1, false);
    n(MythicType.DIAL, "separation", "Minimum summon separation", 3, 1, 12, .5, false);
    n(MythicType.DIAL, "formation", "Summon formation radius", 9, 3, 24, 1, false);
    n(MythicType.DIAL, "summon-particles", "Summon announcement particles", 120, 0, 600, 20, true);
    n(MythicType.DIAL, "summon-volume", "Summon announcement volume", 1, 0, 4, .1, false);
    n(MythicType.REND, "portal-charge", "Portal opening seconds", 10, 0.1, 60, 0.1, false);
    n(MythicType.REND, "close-charge", "Portal closing seconds", 1, 0.1, 60, 0.1, false);
    n(
        MythicType.REND,
        "portal-create-cooldown",
        "Portal creation cooldown seconds",
        10,
        0,
        600,
        1,
        false);
    n(MythicType.REND, "charge", "Blink charge seconds", 0.5, 0.05, 60, 0.05, false);
    n(MythicType.REND, "distance", "Blink distance", 8, 0.25, 32, 0.25, false);
    n(MythicType.REND, "boost", "Blink boost", 1.6, 0, 4, 0.1, false);
    n(MythicType.REND, "damage", "Blink true damage (HP)", 6, 0, 100, .5, false);
    n(MythicType.REND, "blindness", "Blink blindness seconds", 3, 0, 60, .5, false);
    n(MythicType.REND, "cap", "Maximum blink charges", 3, 1, 10, 1, true);
    n(MythicType.REND, "recharge", "Sequential blink recharge seconds", 25, 1, 600, 1, false);
    n(MythicType.REND, "range", "Portal targeting range", 32, 1, 128, 1, false);
    n(
        MythicType.REND,
        "portal-cooldown",
        "Portal transit cooldown seconds",
        3,
        0.1,
        60,
        0.1,
        false);
    n(MythicType.REND, "exit-up", "Portal upward velocity", 0.6, 0, 4, 0.05, false);
    n(MythicType.REND, "exit-forward", "Portal horizontal velocity", 0.35, 0, 4, 0.05, false);
    n(MythicType.REND, "resistance", "Pocket resistance level", 2, 0, 10, 1, true);
    n(MythicType.REND, "regeneration", "Pocket regeneration level", 2, 0, 10, 1, true);
    n(MythicType.REND, "linger", "Exit boon linger seconds", 5, 0, 120, 1, false);
    n(MythicType.REND, "border-radius", "Pocket border radius", 32, 32, 10000, 32, true);
    n(MythicType.TOTEM, "charge", "Fang charge seconds", 3, 0.1, 30, 0.1, false);
    n(MythicType.TOTEM, "duration", "Fang casting seconds", 10, 1, 60, 1, false);
    n(MythicType.TOTEM, "radius", "Fang radius", 8, 1, 32, 1, false);
    n(MythicType.TOTEM, "fang-rate", "Fangs per second", 24, 1, 40, 1, true);
    n(MythicType.TOTEM, "cooldown", "Fang cooldown seconds", 60, 0, 600, 5, false);
    n(MythicType.TOTEM, "slow-level", "Fang slowness level", 4, 1, 10, 1, true);
    n(MythicType.TOTEM, "slow-time", "Fang slowness seconds", 3, 0.1, 30, 0.1, false);
    n(MythicType.TOTEM, "cap", "Maximum charges", 3, 1, 3, 1, true);
    n(MythicType.TOTEM, "recharge", "Charges per overworld dawn", 1, 1, 3, 1, true);
    n(MythicType.TOTEM, "healing", "Full healing seconds", 3, .1, 60, .5, false);
    n(MythicType.TOTEM, "rage", "Rage seconds", 60, 1, 600, 5, false);
    n(MythicType.TOTEM, "absorption", "Health Boost bonus hearts", 10, 0, 40, 2, true);
    n(MythicType.TOTEM, "strength", "Rage strength level", 2, 0, 10, 1, true);
    n(MythicType.TOTEM, "speed", "Rage speed level", 2, 0, 10, 1, true);
    n(MythicType.BLAZING, "charge", "Full skull charge seconds", 2, .1, 30, .1, false);
    n(
        MythicType.BLAZING,
        "blue-skull-speed",
        "Blue skull speed (blocks/tick)",
        1.4,
        .1,
        5,
        .1,
        false);
    n(MythicType.BLAZING, "blue-skull-count", "Blue skull count", 30, 1, 128, 1, true);
    n(MythicType.BLAZING, "cone", "Skull cone half-angle degrees", 20, 0, 60, 1, false);
    n(MythicType.BLAZING, "summon-charge", "Undead charge seconds", 1.5, .1, 30, .1, false);
    n(MythicType.BLAZING, "infection-cap", "Maximum infection bonus hearts", 10, 0, 40, 1, true);
    n(MythicType.BLAZING, "infection-hearts", "Hearts per infected player", 1, 0, 10, .5, false);
    n(MythicType.BLAZING, "damage", "Skull direct damage", 50, 0, 100, 1, false);
    n(MythicType.BLAZING, "cooldown", "Skull cooldown seconds", 15, 0, 600, 5, false);
    n(MythicType.BLAZING, "summon-cooldown", "Summon cooldown seconds", 300, 0, 3600, 30, false);
    n(MythicType.BLAZING, "count", "Undead summon count", 8, 1, 32, 1, true);
    n(MythicType.BLAZING, "summon-time", "Undead lifetime seconds", 120, 1, 600, 10, false);
    n(MythicType.BLAZING, "wither-level", "On-hit Wither level", 2, 0, 10, 1, true);
    n(MythicType.BLAZING, "wither-time", "On-hit Wither seconds", 10, 0, 120, 1, false);
    n(MythicType.BLAZING, "terrain", "Skulls damage terrain", 1, 0, 1, 1, true);
    n(MythicType.BLAZING, "cursing", "Spread child curses", 1, 0, 1, 1, true);
    for (var t : List.of(MythicType.BLAZING, MythicType.WITHERED)) {
      n(
          t,
          "base-bonus",
          "Base attack damage bonus",
          t == MythicType.BLAZING ? 4.5 : 3.5,
          0,
          30,
          .5,
          false);
      n(t, "sunburn", "Daylight burning", 1, 0, 1, 1, true);
      n(t, "smite", "Smite vulnerability", 1, 0, 1, 1, true);
      n(t, "potions", "Undead potion properties", 1, 0, 1, 1, true);
      n(t, "ignore", "Undead ignore holder", 1, 0, 1, 1, true);
      n(t, "ambient", "Zombie ambience interval seconds", 15, 2, 120, 1, false);
    }
    yaml = YamlConfiguration.loadConfiguration(file.toFile());
    if (!yaml.isBoolean(HARDCORE_BANS)) yaml.set(HARDCORE_BANS, true);
    // Historical migrations apply only to existing saves, never to a fresh install.
    if (!Files.exists(file)) yaml.set("revision", 11);
    yaml.set("spyglass", null);
    yaml.set("dial.poison-level", null);
    yaml.set("dial.poison-time", null);
    yaml.set("dial.decorations", null);
    if (yaml.getInt("revision", 1) < 2) {
      yaml.set("totem.recharge", 1);
      if (yaml.isSet("totem.absorption"))
        yaml.set("totem.absorption", Math.round(yaml.getDouble("totem.absorption") / 2));
      if (yaml.getDouble("blazing.damage", 6) == 6) yaml.set("blazing.damage", 25);
      yaml.set("revision", 2);
    }
    if (yaml.getInt("revision", 1) < 3) {
      if (yaml.getDouble("guardian.knockback", 1) == 1) yaml.set("guardian.knockback", .15);
      if (yaml.getDouble("dial.radius", 16) == 16) yaml.set("dial.radius", 48);
      yaml.set("blazing.terrain", 1);
      yaml.set("revision", 3);
    }
    yaml.set("dial.decorations", null);
    if (yaml.getInt("revision", 1) < 4) {
      if (yaml.getDouble("blazing.charge", 3) == 3) yaml.set("blazing.charge", 1);
      yaml.set("revision", 4);
    }
    yaml.set("blazing.charge-min", null);
    yaml.set("blazing.skulls", null);
    yaml.set("blazing.skulls-max", null);
    if (yaml.getInt("revision", 1) < 5) {
      if (yaml.getDouble("guardian.pulse", .5) == .5) yaml.set("guardian.pulse", .25);
      yaml.set("revision", 5);
    }
    if (yaml.getInt("revision", 1) < 6) {
      if (yaml.getDouble("rend.portal-charge", 2) == 2) yaml.set("rend.portal-charge", 10);
      yaml.set("revision", 6);
    }
    if (yaml.getInt("revision", 1) < 7) {
      if (yaml.getDouble("guardian.pulse", .25) == 1.0 / 3) yaml.set("guardian.pulse", .25);
      if (yaml.getDouble("rend.border-radius", 500) == 500) yaml.set("rend.border-radius", 32);
      yaml.set("revision", 7);
    }
    if (yaml.getInt("revision", 1) < 8) {
      if (yaml.getDouble("seraph.sword-cost", 60) == 80) yaml.set("seraph.sword-cost", 60);
      if (yaml.getDouble("seraph.sword-damage", 200) == 100) yaml.set("seraph.sword-damage", 200);
      yaml.set("revision", 8);
    }
    if (yaml.getInt("revision", 1) < 9) {
      if (yaml.getDouble("sculk.radius-max", 16) == 12) yaml.set("sculk.radius-max", 16);
      if (yaml.getDouble("sculk.charge-particles", 48) == 12)
        yaml.set("sculk.charge-particles", 48);
      yaml.set("revision", 9);
    }
    if (yaml.getInt("revision", 1) < 10) {
      if (yaml.getDouble("blazing.cone", 18) == 18) yaml.set("blazing.cone", 20);
      yaml.set("revision", 10);
    }
    if (yaml.getInt("revision", 1) < 11) {
      if (yaml.getDouble("dial.speed", .5) == .3) yaml.set("dial.speed", .5);
      yaml.set("revision", 11);
    }
    yaml.set("sculk.damage-min", null);
    yaml.set("sculk.damage-max", null);
    yaml.set("sculk.charge", null);
    for (var t : MythicType.values())
      for (var s : specs(t)) {
        try {
          s.validate(value(t, s.key));
        } catch (IllegalArgumentException e) {
          yaml.set(path(t, s.key), s.initial);
        }
      }
    save();
  }

  private void n(
      MythicType t, String k, String l, double d, double min, double max, double step, boolean i) {
    add(t, k, l, d, min, max, step, i);
  }

  private void add(
      MythicType t, String k, String l, double d, double min, double max, double step, boolean i) {
    specs.get(t).add(new Spec(k, l, d, min, max, step, i));
  }

  private String path(MythicType t, String key) {
    return t.key + "." + key;
  }

  public List<Spec> specs(MythicType t) {
    return Collections.unmodifiableList(specs.get(t));
  }

  public double value(MythicType t, String key) {
    var s = specs(t).stream().filter(x -> x.key.equals(key)).findFirst().orElseThrow();
    return yaml.getDouble(path(t, key), s.initial);
  }

  public int integer(MythicType t, String key) {
    return (int) Math.round(value(t, key));
  }

  int sculkMinimumSpend() {
    return Math.min(integer(MythicType.SCULK, "minimum"), integer(MythicType.SCULK, "max-spend"));
  }

  public boolean on(MythicType t, String key) {
    return value(key.equals("enabled") ? t.parentType() : t, key) > 0;
  }

  boolean hardcoreBans() {
    return yaml.getBoolean(HARDCORE_BANS);
  }

  public boolean passive(MythicType t) {
    return on(t, "enabled") && on(t, "passives");
  }

  public boolean active(MythicType t) {
    return on(t, "enabled") && on(t, "active");
  }

  public void set(MythicType t, Spec s, double n) {
    yaml.set(path(t, s.key), s.validate(n));
    queueSave();
  }

  public void reset(MythicType t) {
    for (var s : specs(t)) yaml.set(path(t, s.key), s.initial);
    queueSave();
  }

  public void onError(java.util.function.Consumer<RuntimeException> handler) {
    errors = handler;
  }

  public boolean persistenceFailed() {
    return writeFailure != null;
  }

  private synchronized void queueSave() {
    if (pending != null) pending.cancel(false);
    String snapshot = yaml.saveToString();
    pending =
        writer.schedule(
            () -> writeSnapshot(snapshot), 200, java.util.concurrent.TimeUnit.MILLISECONDS);
  }

  private void writeSnapshot(String snapshot) {
    try {
      var copy = new YamlConfiguration();
      copy.loadFromString(snapshot);
      atomic(copy, file);
      writeFailure = null;
    } catch (Exception ex) {
      writeFailure = new IllegalStateException("Cannot persist mythic settings", ex);
      errors.accept(writeFailure);
    }
  }

  public synchronized void save() {
    if (pending != null) pending.cancel(false);
    String snapshot = yaml.saveToString();
    try {
      writer.submit(() -> writeSnapshot(snapshot)).get();
    } catch (Exception ex) {
      throw new IllegalStateException("Cannot flush settings", ex);
    }
    if (writeFailure != null) throw writeFailure;
  }

  public void close() {
    try {
      save();
    } finally {
      writer.shutdown();
    }
  }

  static void atomic(YamlConfiguration yaml, Path file) {
    try {
      Files.createDirectories(file.getParent());
      Path temp = file.resolveSibling(file.getFileName() + ".tmp");
      yaml.save(temp.toFile());
      try {
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (AtomicMoveNotSupportedException e) {
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
      }
    } catch (IOException e) {
      throw new IllegalStateException("Cannot save " + file, e);
    }
  }
}
