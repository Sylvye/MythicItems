package com.mythicitems.testing;

import static com.mythicitems.testing.NativeChecks.*;

import com.mythicitems.*;
import java.util.*;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.world.*;
import org.bukkit.persistence.PersistentDataType;

/** Packet-level contacts and collision-clamped suspension on the isolated Paper server. */
final class ZephyrDynamicsChecks {
  final NativeChecks suite;
  final MythicItemsPlugin plugin;
  final Object soul, bridge;
  final World world;
  final NamespacedKey gravity = new NamespacedKey("mythicitems", "zephyr_hover_gravity");
  ServerPlayer caster, target;
  Player owner, victim;
  StateStore.Artifact artifact;
  LivingEntity mob;
  int teleports, hits;
  boolean cancelMovement;

  ZephyrDynamicsChecks(NativeChecks suite) throws Exception {
    this.suite = suite;
    plugin = suite.mythics;
    soul = field(field(plugin, "abilities"), "zephyr");
    bridge = field(plugin, "nativeBridge");
    world = suite.getServer().getWorlds().getFirst();
  }

  final Listener observer =
      new Listener() {
        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void teleport(PlayerTeleportEvent e) {
          if (e.getPlayer().equals(victim)) teleports++;
        }

        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void hit(EntityDamageByEntityEvent e) {
          if (e.getEntity().equals(victim) && e.getDamager().equals(owner)) hits++;
        }

        @EventHandler(priority = EventPriority.LOWEST)
        public void move(PlayerMoveEvent e) {
          if (cancelMovement && e.getPlayer().equals(owner) && !(e instanceof PlayerTeleportEvent))
            e.setCancelled(true);
        }
      };

  void run() throws Exception {
    require(suite.getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    suite.getServer().getPluginManager().registerEvents(observer, suite);
    try {
      for (String surface : List.of("flat", "slab", "stairs", "edge")) {
        setup(surface);
        contacts(surface);
        close();
      }
      setup("flat");
      suspension();
      close();
      setup("flat");
      ceilingAndLifecycle();
      suite
          .getLogger()
          .info(
              "NATIVE PASS zephyrdynamics: sub-tick small-fall packets, stale ground flags,"
                  + " flat/slab/stair/partial support, duplicate and cancelled movement, three"
                  + " rebounds, stomp, 10-tick player/mob lift, hover, ceiling collision, aim,"
                  + " gravity ownership and unload/load cleanup");
    } finally {
      HandlerList.unregisterAll(observer);
      close();
    }
  }

  void setup(String surface) throws Exception {
    world.setPVP(true);
    for (int x = -5; x <= 12; x++)
      for (int z = -5; z <= 5; z++) {
        world.getBlockAt(x, 98, z).setType(Material.STONE);
        for (int y = 99; y <= 120; y++) world.getBlockAt(x, y, z).setType(Material.AIR);
      }
    double x = .5, y = 99;
    if (surface.equals("slab")) {
      world
          .getBlockAt(0, 98, 0)
          .setBlockData(Bukkit.createBlockData("minecraft:stone_slab[type=bottom]"));
      y = 98.5;
    } else if (surface.equals("stairs")) {
      world
          .getBlockAt(0, 98, 0)
          .setBlockData(
              Bukkit.createBlockData(
                  "minecraft:stone_stairs[facing=east,half=bottom,shape=straight]"));
      x = .8;
    } else if (surface.equals("edge")) {
      world.getBlockAt(1, 98, 0).setType(Material.AIR);
      x = 1.2;
    }
    caster = fake("DynamicsCaster", x, y);
    target = fake("DynamicsTarget", 2.5, 99);
    owner = caster.getBukkitEntity();
    victim = target.getBukkitEntity();
    owner.addAttachment(suite, "mythicitems.use", true);
    suite.grant(owner, MythicType.ZEPHYR);
    artifact =
        (StateStore.Artifact)
            call(field(plugin, "protection"), "inventory", new Class[] {Player.class}, owner);
    victim.getAttribute(Attribute.MAX_HEALTH).setBaseValue(1000);
    victim.setHealth(1000);
    hits = teleports = 0;
  }

  ServerPlayer fake(String name, double x, double y) throws Exception {
    var player =
        (ServerPlayer)
            call(
                suite,
                "fake",
                new Class[] {String.class, World.class, double.class, double.class, double.class},
                name,
                world,
                x,
                y,
                .5d);
    call(player.connection, "markClientLoaded", new Class[] {});
    return player;
  }

  void start(boolean lacerate) throws Exception {
    require(
        (boolean)
            call(
                soul,
                "start",
                new Class[] {Player.class, StateStore.Artifact.class, boolean.class},
                owner,
                artifact,
                lacerate),
        "cast starts");
  }

  void tick() throws Exception {
    plugin.states().gameTick++;
    call(soul, "tick", new Class[] {});
  }

  void ack(ServerPlayer player) throws Exception {
    if (field(player.connection, "awaitingPositionFromClient") != null)
      suite.acceptTeleport(player);
  }

  boolean supported(Location location) throws Exception {
    return (boolean)
        call(bridge, "supported", new Class[] {Player.class, Location.class}, owner, location);
  }

  void packet(double y, boolean ground) {
    caster.connection.handleMovePlayer(
        new ServerboundMovePlayerPacket.Pos(caster.getX(), y, caster.getZ(), ground, false));
  }

  Object bounce() throws Exception {
    return ((Map<?, ?>) field(soul, "bounces")).get(owner.getUniqueId());
  }

  void contacts(String surface) throws Exception {
    double feet = caster.getY();
    require(supported(owner.getLocation()), surface + " collision support");
    require(!supported(owner.getLocation().add(0, .08, 0)), surface + " airborne geometry");
    start(false);
    cancelMovement = true;
    packet(feet + .08, false);
    ack(caster);
    cancelMovement = false;
    tick();
    require((int) field(bounce(), "remaining") == 3, "cancelled takeoff must not arm contact");
    for (int leg = 0; leg < 4; leg++) {
      for (int i = 0; i < 3; i++) packet(feet, true);
      tick();
      require((int) field(bounce(), "remaining") == 3 - leg, "standing consumes no rebounds");
      caster.setOnGround(true); // Deliberately stale: geometry must observe takeoff.
      packet(feet + .08, true);
      require(caster.getY() > feet + .07, "real small takeoff packet accepted");
      packet(feet, false); // Deliberately false: real support must observe landing.
      require(Math.abs(caster.getY() - feet) < 1e-8, "real small landing packet accepted");
      require(field(bounce(), "contact") != null, "sub-tick landing queued");
      for (int i = 0; i < 3; i++) packet(feet, false);
      if (leg == 3)
        suite.getServer().getPluginManager().callEvent(new PlayerToggleSneakEvent(owner, true));
      tick();
      require((bounce() != null) == (leg < 3), surface + " one rebound per contact");
      if (leg < 3) require(owner.getVelocity().getY() == 1, "prompt native rebound impulse");
    }
  }

  void suspension() throws Exception {
    mob = (LivingEntity) world.spawnEntity(new Location(world, 3.5, 99, .5), EntityType.COW);
    mob.getAttribute(Attribute.MAX_HEALTH).setBaseValue(1000);
    mob.setHealth(1000);
    start(true);
    require(!victim.hasGravity() && !mob.hasGravity(), "accepted player/mob hit owns gravity");
    for (int i = 1; i <= 39; i++) {
      ack(target);
      float yaw = i * 2;
      target.connection.handleMovePlayer(
          new ServerboundMovePlayerPacket.Rot(yaw, 12, false, false));
      require(Math.abs(victim.getYaw() - yaw) < .01, "lift preserves camera rotation");
      target.connection.handleMovePlayer(
          new ServerboundMovePlayerPacket.PosRot(
              2.7, target.getY() + .2, .6, yaw, 12, false, false));
      ack(target);
      require(Math.abs(target.getX() - 2.5) < 1e-8, "player horizontal lock retained");
      double beforeFall = target.fallDistance;
      tick();
      require(target.fallDistance == beforeFall, "lift must not reset mace distance");
      double expected = 99 + .075 * Math.min(i, 10);
      require(
          Math.abs(target.getY() - expected) < 1e-7,
          "player lift tick " + i + ": " + target.getY());
      require(Math.abs(mob.getY() - expected) < 1e-7, "mob lift tick " + i);
      if (i == 15) {
        Location from = mob.getLocation(), to = from.clone().add(.2, -.2, 0);
        var move = new io.papermc.paper.event.entity.EntityMoveEvent(mob, from, to);
        suite.getServer().getPluginManager().callEvent(move);
        require(
            !move.isCancelled()
                && move.getTo().getX() == to.getX()
                && move.getTo().getY() == from.getY(),
            "mob keeps horizontal movement with vertical suspension");
      }
    }
    require(hits == 20 && teleports == 0, "all pulses survive lift without plugin teleports");
    tick();
    require(victim.hasGravity() && mob.hasGravity(), "gravity restored on finish");
    require(
        victim.getVelocity().getY() == 1.2 && mob.getVelocity().getY() == 0,
        "player-only finisher");
  }

  void ceilingAndLifecycle() throws Exception {
    // A standing player is 1.8 blocks tall: this roof allows only 0.2 blocks of rise.
    world.getBlockAt(2, 101, 0).setType(Material.STONE);
    start(true);
    for (int i = 0; i < 15; i++) {
      ack(target);
      tick();
    }
    require(
        target.getY() > 99.19 && target.getY() < 99.201,
        "lift clamps beneath real ceiling: " + target.getY());
    require(
        !target
            .level()
            .getBlockCollisions(target, target.getBoundingBox().deflate(1e-6))
            .iterator()
            .hasNext(),
        "suspended player does not clip");
    victim.teleport(victim.getLocation().add(1, 0, 0));
    require(
        victim.hasGravity() && !victim.getPersistentDataContainer().has(gravity),
        "legitimate teleport restores gravity");
    call(soul, "clear", new Class[] {});
    mob = (LivingEntity) world.spawnEntity(new Location(world, 3.5, 99, .5), EntityType.COW);
    mob.getAttribute(Attribute.MAX_HEALTH).setBaseValue(1000);
    mob.setHealth(1000);
    mob.setGravity(false);
    start(true);
    call(soul, "clear", new Class[] {});
    require(
        !mob.hasGravity() && !mob.getPersistentDataContainer().has(gravity),
        "preexisting no-gravity restored");
    mob.setGravity(true);
    start(true);
    suite
        .getServer()
        .getPluginManager()
        .callEvent(new EntitiesUnloadEvent(mob.getChunk(), List.of(mob)));
    require(
        mob.hasGravity() && !mob.getPersistentDataContainer().has(gravity),
        "unload releases owned gravity");
    mob.setGravity(false);
    mob.getPersistentDataContainer().set(gravity, PersistentDataType.BYTE, (byte) 1);
    suite
        .getServer()
        .getPluginManager()
        .callEvent(new EntitiesLoadEvent(mob.getChunk(), List.of(mob)));
    require(
        mob.hasGravity() && !mob.getPersistentDataContainer().has(gravity),
        "load repairs stale ownership");
  }

  void close() throws Exception {
    cancelMovement = false;
    call(soul, "clear", new Class[] {});
    if (mob != null) {
      mob.remove();
      mob = null;
    }
    call(suite, "clearFakes", new Class[] {});
  }
}
