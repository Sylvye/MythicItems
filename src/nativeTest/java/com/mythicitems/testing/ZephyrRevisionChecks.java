package com.mythicitems.testing;

import static com.mythicitems.testing.NativeChecks.*;

import com.mythicitems.*;
import java.util.*;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffectType;

/** Actual packet handling and vanilla item use, rather than synthetic event results. */
final class ZephyrRevisionChecks {
  private final NativeChecks suite;
  private final MythicItemsPlugin plugin;
  private final Object soul;
  private final World world;
  private ServerPlayer caster, target;
  private Player owner, victim;
  private StateStore.Artifact artifact;
  private final Observation observation = new Observation();

  private final class Observation implements Listener {
    int hits, teleports;

    @EventHandler(priority = EventPriority.MONITOR)
    public void hit(EntityDamageByEntityEvent e) {
      if (e.getEntity().equals(victim) && e.getDamager().equals(owner) && !e.isCancelled()) hits++;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void teleport(PlayerTeleportEvent e) {
      if (e.getPlayer().equals(victim)) teleports++;
    }
  }

  ZephyrRevisionChecks(NativeChecks suite) throws Exception {
    this.suite = suite;
    plugin = suite.mythics;
    soul = field(field(plugin, "abilities"), "zephyr");
    world = suite.getServer().getWorlds().getFirst();
  }

  void run() throws Exception {
    require(suite.getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    try {
      setup();
      movement();
      wind();
      freeze();
    } catch (Throwable failure) {
      close();
      throw new IllegalStateException(failure);
    }
  }

  private ServerPlayer fake(UUID id, String name, double x) throws Exception {
    return (ServerPlayer)
        call(
            suite,
            "fake",
            new Class[] {
              UUID.class, String.class, World.class, double.class, double.class, double.class
            },
            id,
            name,
            world,
            x,
            99d,
            .5d);
  }

  private void setup() throws Exception {
    world.setPVP(true);
    for (int x = -5; x <= 8; x++)
      for (int z = -5; z <= 5; z++) {
        world.getBlockAt(x, 98, z).setType(Material.STONE);
        for (int y = 99; y <= 104; y++) world.getBlockAt(x, y, z).setType(Material.AIR);
      }
    caster = fake(UUID.randomUUID(), "ZephyrMoveCaster", .5);
    target = fake(UUID.randomUUID(), "ZephyrMoveTarget", 2.5);
    owner = caster.getBukkitEntity();
    victim = target.getBukkitEntity();
    call(caster.connection, "markClientLoaded", new Class[] {});
    call(target.connection, "markClientLoaded", new Class[] {});
    owner.addAttachment(suite, "mythicitems.use", true);
    suite.grant(owner, MythicType.ZEPHYR);
    artifact =
        (StateStore.Artifact)
            call(field(plugin, "protection"), "inventory", new Class[] {Player.class}, owner);
    victim.getInventory().clear();
    victim.getAttribute(Attribute.MAX_HEALTH).setBaseValue(1000);
    victim.setHealth(1000);
    suite.getServer().getPluginManager().registerEvents(observation, suite);
  }

  private void tick() throws Exception {
    plugin.states().gameTick++;
    caster.getCooldowns().tick();
    target.getCooldowns().tick();
    call(soul, "tick", new Class[] {});
  }

  private void acknowledge() throws Exception {
    if (field(target.connection, "awaitingPositionFromClient") != null)
      suite.acceptTeleport(target);
  }

  private void movement() throws Exception {
    Location anchor = victim.getLocation();
    require(
        (boolean)
            call(
                soul,
                "start",
                new Class[] {Player.class, StateStore.Artifact.class, boolean.class},
                owner,
                artifact,
                true),
        "Lacerate starts for packet test");
    require(observation.hits == 1, "initial accepted pulse");
    require(Math.abs(victim.getY() - (anchor.getY() + .0375)) < 1e-8, "first hit raises one step");
    for (int i = 0; i < 39; i++) {
      acknowledge();
      anchor = victim.getLocation();
      float yaw = i * 3 + 15;
      target.connection.handleMovePlayer(new ServerboundMovePlayerPacket.Rot(yaw, 20, true, false));
      require(Math.abs(victim.getLocation().getYaw() - yaw) < .01, "rotation remains available");
      target.connection.handleMovePlayer(
          new ServerboundMovePlayerPacket.PosRot(
              anchor.getX() + .2,
              anchor.getY() + (i % 2 == 0 ? .35 : 0),
              anchor.getZ() + .1,
              yaw,
              20,
              false,
              false));
      require(
          victim.getLocation().distanceSquared(anchor) < 1e-10,
          "walking/jumping packet escaped anchor on attempt " + i + ": " + victim.getLocation());
      acknowledge();
      require(observation.teleports == 0, "movement rollback must not emit a teleport event");
      tick();
      require(
          (boolean) call(soul, "busy", new Class[] {Player.class}, owner),
          "movement must not end Lacerate");
    }
    require(
        observation.hits == 20 && victim.getHealth() == 840,
        "all 20 x 8 HP pulses survive movement");
    tick();
    require(victim.getVelocity().getY() == 1.2, "movement lock released before final launch");
    require(
        victim.getPotionEffect(PotionEffectType.SLOWNESS).getAmplifier() == 3,
        "Slowness IV finisher");
    acknowledge();
    anchor = victim.getLocation();
    target.connection.handleMovePlayer(
        new ServerboundMovePlayerPacket.Pos(
            anchor.getX() + .2, anchor.getY(), anchor.getZ(), true, false));
    require(victim.getLocation().getX() > anchor.getX() + .1, "movement returns after finisher");
    require(observation.teleports == 0, "no hidden cleanup teleport");
    suite
        .getLogger()
        .info(
            "NATIVE PASS zephyr real move/rotation/jump packets, acknowledgements, 20 pulses and"
                + " finisher");
  }

  private void landBurst() throws Exception {
    caster.setOnGround(true);
    require(
        (boolean)
            call(
                soul,
                "start",
                new Class[] {Player.class, StateStore.Artifact.class, boolean.class},
                owner,
                artifact,
                false),
        "Bounce starts");
    caster.move(MoverType.SELF, new Vec3(0, 1, 0));
    caster.setOnGround(false);
    tick();
    suite.getServer().getPluginManager().callEvent(new PlayerToggleSneakEvent(owner, true));
    caster.move(MoverType.SELF, new Vec3(0, -2, 0));
    require(caster.onGround(), "native collision landing");
    tick();
    require(
        (boolean) call(soul, "windLocked", new Class[] {Player.class}, victim),
        "landing sets saved lockout");
    require(
        victim.getCooldown(Material.WIND_CHARGE) == 200, "landing sets visible native cooldown");
  }

  private long charges() {
    return world.getEntities().stream().filter(e -> e instanceof WindCharge).count();
  }

  private void attempt(InteractionHand hand, boolean direct, boolean allowed) {
    var stack = target.getItemInHand(hand);
    int count = stack.getCount();
    long entities = charges();
    if (direct) stack.use(target.level(), target, hand);
    else target.gameMode.useItem(target, target.level(), stack, hand);
    require(
        stack.getCount() == count - (allowed ? 1 : 0),
        "vanilla consumption " + hand + " direct=" + direct);
    require(
        charges() == entities + (allowed ? 1 : 0),
        "vanilla projectile spawn " + hand + " direct=" + direct);
  }

  private void wind() throws Exception {
    victim.getInventory().setItemInMainHand(new ItemStack(Material.WIND_CHARGE, 64));
    victim.getInventory().setItemInOffHand(new ItemStack(Material.WIND_CHARGE, 64));
    landBurst();
    int cooldown = victim.getCooldown(Material.WIND_CHARGE);
    for (var hand : InteractionHand.values()) {
      attempt(hand, false, false);
      attempt(hand, true, false);
    }
    require(victim.getCooldown(Material.WIND_CHARGE) == cooldown, "denied clicks never reset countdown");
    Object bridge = field(plugin, "nativeBridge");
    var group = net.minecraft.resources.Identifier.withDefaultNamespace("wind_charge");
    var reset = new net.minecraft.network.protocol.game.ClientboundCooldownPacket(group, 0);
    var transformTypes = new Class[] {Object.class, UUID.class, Map.class};
    require(((List<?>) call(bridge, "transform", transformTypes, reset, victim.getUniqueId(), new HashMap<>())).isEmpty(),
        "Paper's cancellation reset is filtered while lockout is active");
    for (int i = 0; i < 100; i++) tick();
    call(soul, "lockWind", new Class[] {Player.class, long.class}, victim, 200L);
    for (int i = 0; i < 199; i++) tick();
    attempt(InteractionHand.MAIN_HAND, true, false);
    tick();
    require(
        !(boolean) call(soul, "windLocked", new Class[] {Player.class}, victim), "exact expiry");
    require(victim.getCooldown(Material.WIND_CHARGE) == 0, "overlay expires");
    require(((List<?>) call(bridge, "transform", transformTypes, reset, victim.getUniqueId(), new HashMap<>())).size() == 1,
        "cooldown reset packet passes after lockout");
    for (var hand : InteractionHand.values()) {
      // A successful vanilla throw starts its own ordinary cooldown before the other-hand test.
      while (victim.getCooldown(Material.WIND_CHARGE) > 0) tick();
      attempt(hand, false, true);
    }
    var inFlight =
        world.getEntities().stream().filter(e -> e instanceof WindCharge).findFirst().orElseThrow();
    call(soul, "lockWind", new Class[] {Player.class, long.class}, victim, 200L);
    require(inFlight.isValid(), "already-thrown charges survive lockout");
    for (var entity : world.getEntities()) if (entity instanceof WindCharge) entity.remove();
    call(soul, "purge", new Class[] {});
    victim.setCooldown(Material.WIND_CHARGE, 30);
    call(soul, "lockWind", new Class[] {Player.class, long.class}, victim, 200L);
    for (int i = 0; i < 7; i++) tick();
    call(soul, "purge", new Class[] {});
    require(
        victim.getCooldown(Material.WIND_CHARGE) == 23, "purge restores elapsed prior cooldown");
    victim.setCooldown(Material.WIND_CHARGE, 300);
    call(soul, "lockWind", new Class[] {Player.class, long.class}, victim, 200L);
    call(soul, "purge", new Class[] {});
    require(victim.getCooldown(Material.WIND_CHARGE) == 300, "longer prior cooldown preserved");
    victim.setCooldown(Material.WIND_CHARGE, 0);
    call(soul, "lockWind", new Class[] {Player.class, long.class}, victim, 200L);
    victim.setCooldown(Material.WIND_CHARGE, 500);
    call(soul, "purge", new Class[] {});
    require(victim.getCooldown(Material.WIND_CHARGE) == 500, "later foreign cooldown preserved");
    victim.setCooldown(Material.WIND_CHARGE, 0);
    call(soul, "lockWind", new Class[] {Player.class, long.class}, victim, 200L);
    suite
        .getServer()
        .getPluginManager()
        .callEvent(new PlayerQuitEvent(victim, net.kyori.adventure.text.Component.empty()));
    require(victim.getCooldown(Material.WIND_CHARGE) == 0, "logout restores native overlay");
    suite
        .getServer()
        .getPluginManager()
        .callEvent(new PlayerJoinEvent(victim, net.kyori.adventure.text.Component.empty()));
    require(
        victim.getCooldown(Material.WIND_CHARGE) == 200,
        "login restores persisted lockout overlay");
    suite
        .getLogger()
        .info(
            "NATIVE PASS zephyr actual two-hand throws denied without consumption, exact"
                + " expiry/extension, prior/foreign cooldowns and login");
  }

  private void freeze() {
    var manager = ((CraftServer) suite.getServer()).getServer().tickRateManager();
    long tick = plugin.states().gameTick;
    manager.setFrozen(true);
    suite
        .getServer()
        .getScheduler()
        .runTaskLater(
            suite,
            () -> {
              try {
                require(
                    plugin.states().gameTick == tick,
                    "saved lockout clock pauses under tick freeze");
                for (var hand : InteractionHand.values()) attempt(hand, true, false);
                require(
                    (boolean) call(soul, "windLocked", new Class[] {Player.class}, victim),
                    "frozen lockout remains active");
                manager.setFrozen(false);
                victim.setHealth(0);
                require(
                    !(boolean) call(soul, "windLocked", new Class[] {Player.class}, victim),
                    "death clears lockout");
                require(
                    victim.getCooldown(Material.WIND_CHARGE) == 0, "death clears owned overlay");
                suite
                    .getLogger()
                    .info(
                        "NATIVE PASS zephyrrevision: packet movement, real throws, cooldown"
                            + " lifecycle, freeze and death");
              } catch (Throwable failure) {
                suite.getLogger().severe("NATIVE FAIL zephyrrevision: " + failure);
                failure.printStackTrace();
              } finally {
                manager.setFrozen(false);
                try {
                  close();
                } catch (Exception ex) {
                  throw new IllegalStateException(ex);
                }
              }
            },
            4);
  }

  void persistence(boolean load) throws Exception {
    require(suite.getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    var file = new java.io.File(suite.getDataFolder(), "zephyr-lock-probe.yml");
    var saved = load ? YamlConfiguration.loadConfiguration(file) : new YamlConfiguration();
    UUID id = load ? UUID.fromString(saved.getString("player")) : UUID.randomUUID();
    var player = fake(id, "ZephyrPersist", 2.5).getBukkitEntity();
    try {
      if (load) {
        player.loadData();
        suite
            .getServer()
            .getPluginManager()
            .callEvent(new PlayerJoinEvent(player, net.kyori.adventure.text.Component.empty()));
        require(
            (boolean) call(soul, "windLocked", new Class[] {Player.class}, player),
            "saved player lockout survives restart");
        long until =
            player
                .getPersistentDataContainer()
                .get(
                    new NamespacedKey("mythicitems", "zephyr_wind_until"), PersistentDataType.LONG);
        require(until == saved.getLong("until"), "restart retains original deadline");
        require(
            player.getCooldown(Material.WIND_CHARGE) == until - plugin.states().gameTick,
            "remaining overlay after restart");
        call(soul, "purge", new Class[] {});
        player.saveData();
      } else {
        call(soul, "lockWind", new Class[] {Player.class, long.class}, player, 20000L);
        saved.set("player", id.toString());
        saved.set(
            "until",
            player
                .getPersistentDataContainer()
                .get(
                    new NamespacedKey("mythicitems", "zephyr_wind_until"),
                    PersistentDataType.LONG));
        player.saveData();
        suite.getDataFolder().mkdirs();
        saved.save(file);
        plugin.states().save();
      }
    } finally {
      close();
    }
  }

  private void close() throws Exception {
    HandlerList.unregisterAll(observation);
    call(soul, "clear", new Class[] {});
    call(suite, "clearFakes", new Class[] {});
  }
}
