package com.mythicitems;

import java.nio.file.Path;
import java.util.*;
import org.bukkit.configuration.file.YamlConfiguration;

/** Authoritative identities and bindings; presentation data is never authoritative. */
public final class StateStore implements AutoCloseable {
  public static final class Artifact {
    public final UUID id;
    public final MythicType type;
    public int xp, charges = 3;
    public boolean absorbXp = true;
    public long recharge, night = Long.MIN_VALUE;
    public long revision;
    public double healthDeficit;
    public int healthRecoveryTicks;
    public double holyPower;
    public int holyRecoveryTicks;
    public int revivalTicksRemaining;
    public final Map<String, Long> nights = new HashMap<>();
    public UUID holder;
    UUID bountyToken;
    String bountyStack;
    public long acquisitionOrder;
    public UUID parent;
    public long rechargeDay = Long.MIN_VALUE;
    public String world;
    public double x, y, z;
    public final Map<String, Long> cooldowns = new HashMap<>();
    public final Map<String, Long> cooldownDurations = new HashMap<>();

    Artifact(UUID id, MythicType type) {
      this.id = id;
      this.type = type;
      if (type.angel()) charges = 1;
      if (type == MythicType.SERAPH) holyPower = 100;
    }

    public void recharge(int cap, long interval, long now) {
      charges = Math.min(charges, cap);
      if (charges >= cap) {
        recharge = now;
        return;
      }
      if (now < recharge) {
        recharge = now;
        return;
      }
      long gain = (now - recharge) / interval;
      if (gain > 0) {
        charges = (int) Math.min(cap, charges + gain);
        recharge += gain * interval;
        if (charges == cap) recharge = now;
      }
    }
  }

  private final Path file;
  private StateWriter writer;
  private java.util.function.Consumer<RuntimeException> errors =
      e -> System.err.println(e.getMessage());
  public final Map<UUID, Artifact> artifacts = new LinkedHashMap<>();
  public final Map<UUID, UUID> bindings = new HashMap<>();
  public final Set<MythicType> crafted = EnumSet.noneOf(MythicType.class);
  public final Set<MythicType> pendingAllowanceResets = EnumSet.noneOf(MythicType.class);
  public volatile long gameTick;
  private long entitySequence;
  private long acquisitionSequence;
  private final long migrationMillis, migrationTick;
  public String clockWorld;
  public long clockDay = Long.MIN_VALUE;
  private long clockObservedDay = Long.MIN_VALUE;

  public StateStore(Path folder) {
    file = folder.resolve("state.yml");
    var yaml = new YamlConfiguration();
    if (java.nio.file.Files.exists(file)) {
      try {
        yaml.load(file.toFile());
      } catch (java.io.IOException | org.bukkit.configuration.InvalidConfigurationException ex) {
        throw new IllegalStateException("Cannot read artifact history safely", ex);
      }
    }
    gameTick = yaml.getLong("game-tick", 0);
    entitySequence = yaml.getLong("entity-sequence", 0);
    acquisitionSequence = yaml.getLong("acquisition-sequence", 0);
    boolean legacyTimers = yaml.getInt("schema-version", 0) < 4;
    migrationMillis =
        !legacyTimers && yaml.contains("timer-migration-millis")
            ? yaml.getLong("timer-migration-millis")
            : System.currentTimeMillis();
    migrationTick = legacyTimers ? gameTick : yaml.getLong("timer-migration-tick", gameTick);
    long migrationTime = legacyTimers ? migrationMillis : 0;
    for (String k : yaml.getStringList("crafted")) {
      var t = MythicType.parse(k);
      if (t != null) crafted.add(t);
    }
    clockWorld = yaml.getString("clock-world");
    clockDay = yaml.getLong("clock-day", Long.MIN_VALUE);
    clockObservedDay = yaml.getLong("clock-observed-day", clockDay);
    for (String k : yaml.getStringList("pending-allowance-resets")) {
      var t = MythicType.parse(k);
      if (t != null) pendingAllowanceResets.add(t);
    }
    var section = yaml.getConfigurationSection("artifacts");
    if (section != null)
      for (String id : section.getKeys(false)) {
        var s = section.getConfigurationSection(id);
        var t = MythicType.parse(s.getString("type", ""));
        if (t == null) throw new IllegalStateException("Unknown saved artifact " + id);
        var a = new Artifact(UUID.fromString(id), t);
        a.xp = s.getInt("xp");
        a.absorbXp = s.getBoolean("absorb-xp", true);
        a.charges = s.getInt("charges", t.angel() ? 1 : 3);
        if (t.angel()) {
          a.revivalTicksRemaining = Math.max(0, s.getInt("revival-ticks-remaining"));
          a.charges = a.revivalTicksRemaining == 0 ? 1 : 0;
        }
        a.holyPower = Math.max(0, s.getDouble("holy-power", t == MythicType.SERAPH ? 100 : 0));
        a.holyRecoveryTicks = Math.max(0, s.getInt("holy-recovery-ticks"));
        a.recharge =
            legacyTimers
                ? gameTick
                    - Math.max(0, (migrationTime - s.getLong("recharge", migrationTime)) / 50)
                : s.getLong("recharge", gameTick);
        a.night = s.getLong("night", Long.MIN_VALUE);
        a.revision = s.getLong("revision");
        a.acquisitionOrder = s.getLong("acquisition-order", 0);
        acquisitionSequence = Math.max(acquisitionSequence, a.acquisitionOrder);
        a.healthDeficit = Math.max(0, s.getDouble("health-deficit"));
        a.healthRecoveryTicks = Math.max(0, s.getInt("health-recovery-ticks"));
        a.rechargeDay = s.getLong("recharge-day", Long.MIN_VALUE);
        String parent = s.getString("parent");
        if (parent != null) a.parent = UUID.fromString(parent);
        var nights = s.getConfigurationSection("nights");
        if (nights != null)
          for (String world : nights.getKeys(false)) a.nights.put(world, nights.getLong(world));
        String holder = s.getString("holder");
        if (holder != null) a.holder = UUID.fromString(holder);
        String bountyToken = s.getString("bounty-token");
        if (bountyToken != null) {
          a.bountyToken = UUID.fromString(bountyToken);
          a.bountyStack = s.getString("bounty-stack");
        }
        a.world = s.getString("world");
        a.x = s.getDouble("x");
        a.y = s.getDouble("y");
        a.z = s.getDouble("z");
        var cds = s.getConfigurationSection("cooldowns");
        if (cds != null)
          for (String key : cds.getKeys(false))
            a.cooldowns.put(
                key,
                legacyTimers
                    ? gameTick + Math.max(0, (cds.getLong(key) - migrationTime + 49) / 50)
                    : cds.getLong(key));
        var durations = s.getConfigurationSection("cooldown-durations");
        if (durations != null)
          for (String key : durations.getKeys(false))
            if (durations.getLong(key) > 0) a.cooldownDurations.put(key, durations.getLong(key));
        artifacts.put(a.id, a);
      }
    var b = yaml.getConfigurationSection("bindings");
    if (b != null)
      for (String key : b.getKeys(false))
        bindings.put(UUID.fromString(key), UUID.fromString(b.getString(key)));
    var parents = artifacts.values().stream().filter(a -> a.type == MythicType.BLAZING).toList();
    if (parents.size() == 1)
      for (var a : artifacts.values())
        if (a.type == MythicType.WITHERED && a.parent == null) a.parent = parents.getFirst().id;
  }

  public Artifact create(MythicType type) {
    var a = new Artifact(UUID.randomUUID(), type);
    a.rechargeDay = clockDay;
    a.recharge = gameTick;
    artifacts.put(a.id, a);
    try {
      save();
    } catch (RuntimeException ex) {
      artifacts.remove(a.id);
      throw ex;
    }
    return a;
  }

  public void save() {
    String snapshot = snapshot();
    if (writer == null) StateWriter.atomic(snapshot, file);
    else writer.save(snapshot);
  }

  /** Capture on the game thread; only immutable YAML text reaches the worker. */
  public void queueSave() {
    if (writer == null) {
      writer = new StateWriter(file);
      writer.onError(errors);
    }
    writer.queue(snapshot());
  }

  public void onError(java.util.function.Consumer<RuntimeException> handler) {
    errors = handler;
    if (writer != null) writer.onError(handler);
  }

  @Override
  public void close() {
    try {
      save();
    } finally {
      if (writer != null) writer.close();
    }
  }

  private String snapshot() {
    var y = new YamlConfiguration();
    y.set("schema-version", 4);
    y.set("game-tick", gameTick);
    y.set("entity-sequence", entitySequence);
    y.set("acquisition-sequence", acquisitionSequence);
    y.set("timer-migration-millis", migrationMillis);
    y.set("timer-migration-tick", migrationTick);
    y.set("clock-world", clockWorld);
    y.set("clock-day", clockDay);
    y.set("clock-observed-day", clockObservedDay);
    y.set("pending-allowance-resets", pendingAllowanceResets.stream().map(t -> t.key).toList());
    y.set("crafted", crafted.stream().map(t -> t.key).toList());
    for (var a : artifacts.values()) {
      String p = "artifacts." + a.id + ".";
      y.set(p + "type", a.type.key);
      y.set(p + "xp", a.xp);
      if (a.type == MythicType.SCULK) y.set(p + "absorb-xp", a.absorbXp);
      y.set(p + "charges", a.charges);
      y.set(p + "recharge", a.recharge);
      y.set(p + "night", a.night);
      y.set(p + "revision", a.revision);
      y.set(p + "acquisition-order", a.acquisitionOrder);
      y.set(p + "health-deficit", a.healthDeficit);
      y.set(p + "health-recovery-ticks", a.healthRecoveryTicks);
      y.set(p + "holy-power", a.holyPower);
      y.set(p + "holy-recovery-ticks", a.holyRecoveryTicks);
      if (a.type.angel()) y.set(p + "revival-ticks-remaining", a.revivalTicksRemaining);
      y.set(p + "parent", a.parent == null ? null : a.parent.toString());
      y.set(p + "recharge-day", a.rechargeDay);
      y.set(p + "nights", a.nights);
      y.set(p + "holder", a.holder == null ? null : a.holder.toString());
      y.set(p + "bounty-token", a.bountyToken == null ? null : a.bountyToken.toString());
      y.set(p + "bounty-stack", a.bountyStack);
      y.set(p + "world", a.world);
      y.set(p + "x", a.x);
      y.set(p + "y", a.y);
      y.set(p + "z", a.z);
      y.set(p + "cooldowns", a.cooldowns);
      y.set(p + "cooldown-durations", a.cooldownDurations);
    }
    bindings.forEach((p, id) -> y.set("bindings." + p, id.toString()));
    return y.saveToString();
  }

  static long ticks(double seconds) {
    return Math.max(0, Math.round(seconds * 20));
  }

  long legacyDeadline(long millis) {
    return millis == Long.MAX_VALUE
        ? Long.MAX_VALUE
        : migrationTick + Math.max(0, (millis - migrationMillis + 49) / 50);
  }

  long nextEntitySequence() {
    return ++entitySequence;
  }

  long nextAcquisitionSequence() {
    return ++acquisitionSequence;
  }

  public long infected(UUID parent) {
    return bindings.entrySet().stream()
        .filter(
            e -> {
              var a = artifacts.get(e.getValue());
              return a != null && a.type == MythicType.WITHERED && parent.equals(a.parent);
            })
        .count();
  }

  org.bukkit.World primaryClock(org.bukkit.Server server) {
    if (clockWorld != null) {
      try {
        var saved = server.getWorld(UUID.fromString(clockWorld));
        if (saved != null && saved.getEnvironment() == org.bukkit.World.Environment.NORMAL)
          return saved;
      } catch (IllegalArgumentException ignored) {
      }
    }
    var fallback =
        server.getWorlds().stream()
            .filter(world -> world.getEnvironment() == org.bukkit.World.Environment.NORMAL)
            .findFirst()
            .orElse(null);
    if (fallback != null) {
      // A replacement world starts observation here; its age is not elapsed recharge time.
      if (clockWorld != null) clockObservedDay = Math.floorDiv(fallback.getFullTime(), 24000);
      clockWorld = fallback.getUID().toString();
      save();
    }
    return fallback;
  }

  boolean dawn(org.bukkit.World world, int cap, int gain) {
    if (clockWorld == null) clockWorld = world.getUID().toString();
    if (!clockWorld.equals(world.getUID().toString())) return false;
    long day = Math.floorDiv(world.getFullTime(), 24000);
    boolean changed = clockObservedDay != day || clockDay == Long.MIN_VALUE;
    if (clockDay == Long.MIN_VALUE) clockDay = day;
    else if (clockObservedDay != Long.MIN_VALUE && day > clockObservedDay)
      clockDay += day - clockObservedDay;
    // Rewinding the world grants nothing, but the next forward dawn still counts.
    clockObservedDay = day;
    boolean recharged = false;
    for (var a : artifacts.values())
      if (a.type == MythicType.TOTEM) {
        if (a.rechargeDay != Long.MIN_VALUE && clockDay > a.rechargeDay) {
          int before = a.charges;
          a.charges =
              (int)
                  Math.min(
                      cap, a.charges + Math.min(cap, clockDay - a.rechargeDay) * gain);
          recharged |= before != a.charges;
        }
        if (a.rechargeDay == Long.MIN_VALUE || clockDay > a.rechargeDay) {
          a.rechargeDay = clockDay;
          changed = true;
        }
      }
    if (changed) save();
    return recharged;
  }

  public static int xpAtLevel(int level) {
    if (level <= 16) return level * level + 6 * level;
    if (level <= 31) return (int) (2.5 * level * level - 40.5 * level + 360);
    return (int) (4.5 * level * level - 162.5 * level + 2220);
  }

  public static double levelAtXp(int xp) {
    int level = 0;
    while (level < 1000 && xpAtLevel(level + 1) <= xp) level++;
    return level + (xp - xpAtLevel(level)) / (double) (xpAtLevel(level + 1) - xpAtLevel(level));
  }

  public static int xpAtLevel(double level) {
    if (level <= 0) return 0;
    int whole = (int) Math.floor(level);
    return (int)
        Math.round(xpAtLevel(whole) + (level - whole) * (xpAtLevel(whole + 1) - xpAtLevel(whole)));
  }

  public static int spendLevels(int bank, double levels) {
    return Math.min(bank, xpAtLevel(Math.max(0, levelAtXp(bank) - levels)));
  }

  public static int selectedXp(int bank, long elapsedTicks, double seconds) {
    return (int) Math.floor(bank * Math.max(0, Math.min(1, elapsedTicks / (seconds * 20))));
  }
}
