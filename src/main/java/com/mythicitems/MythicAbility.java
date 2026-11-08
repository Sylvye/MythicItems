package com.mythicitems;

/** Stable identities shared by input, lore, readiness and cooldown presentation. */
enum MythicAbility {
  BEAM(MythicType.GUARDIAN, "active", "Guardian's Beam", "cooldown"),
  GEYSER(MythicType.GUARDIAN, "geyser", "Geyser", "geyser-cooldown"),
  DETONATION(MythicType.SCULK, "active", "Sonorous Detonation", "cooldown"),
  BARRAGE(MythicType.DIAL, "barrage", "Bleaching Barrage", "barrage-cooldown"),
  RECKONING(MythicType.DIAL, "night", "Bleak Reckoning", null),
  BLINK(MythicType.REND, "blink", "Blink", null),
  OPEN(MythicType.REND, "portal", "Tear Rift", "portal-create-cooldown"),
  CLOSE(MythicType.REND, "close", "Mend Rift", null),
  WRATH(MythicType.TOTEM, "active", "Evoker's Wrath", "cooldown"),
  SALVO(MythicType.BLAZING, "active", "Spectral Salvo", "cooldown"),
  LEGION(MythicType.BLAZING, "summons", "Haunting Legion", "summon-cooldown"),
  FLIGHT(MythicType.SERAPH, "dash", "Holy Flight", "cooldown"),
  JUDGMENT(MythicType.SERAPH, "sword", "Judgment", "sword-cooldown"),
  BOUNCE(MythicType.ZEPHYR, "bounce", "Blustery Bounce", "cooldown"),
  LACERATE(MythicType.ZEPHYR, "lacerate", "Lacerate", "lacerate-cooldown");

  final MythicType type;
  final String key, title, setting;

  MythicAbility(MythicType type, String key, String title, String setting) {
    this.type = type;
    this.key = key;
    this.title = title;
    this.setting = setting;
  }

  static MythicAbility input(MythicType type, boolean sneak) {
    return switch (type) {
      case GUARDIAN -> sneak ? BEAM : GEYSER;
      case SCULK -> DETONATION;
      case DIAL -> sneak ? RECKONING : BARRAGE;
      case REND -> sneak ? OPEN : BLINK;
      case TOTEM -> WRATH;
      case BLAZING -> sneak ? LEGION : SALVO;
      case SERAPH -> sneak ? JUDGMENT : FLIGHT;
      case ZEPHYR -> sneak ? LACERATE : BOUNCE;
      default -> throw new IllegalArgumentException("No active ability for " + type);
    };
  }

  String barId() {
    return "cooldown:" + type.key + ":" + key;
  }

  static MythicAbility find(MythicType type, String key) {
    for (var ability : values())
      if (ability.type == type && ability.key.equals(key)) return ability;
    return null;
  }

  static long remaining(StateStore.Artifact artifact, String key, long now) {
    return Math.max(0, artifact.cooldowns.getOrDefault(key, 0L) - now);
  }

  static void start(StateStore.Artifact artifact, String key, double seconds, StateStore store) {
    long duration = StateStore.ticks(seconds);
    artifact.cooldowns.put(key, store.gameTick + duration);
    artifact.cooldownDurations.put(key, duration);
    store.save();
  }
}
