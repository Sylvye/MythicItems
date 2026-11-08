package com.mythicitems.testing;

import static com.mythicitems.testing.NativeChecks.*;

import com.mythicitems.*;
import java.lang.reflect.Field;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.phys.Vec3;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.damage.DamageType;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.ItemStack;

/** Vanilla mace attacks after protected ability ticks, including naturally accumulated descent. */
final class MaceProtectionChecks {
  private enum Mode {
    VANILLA,
    BOUNCE,
    REBOUND_1,
    REBOUND_2,
    REBOUND_3,
    STOMP,
    TIMEOUT,
    FLIGHT,
    FLIGHT_AFTER
  }

  private final NativeChecks suite;
  private final MythicItemsPlugin plugin;
  private final Object soul, angels;
  private final World world;
  private int checks;

  MaceProtectionChecks(NativeChecks suite) throws Exception {
    this.suite = suite;
    plugin = suite.mythics;
    soul = field(field(plugin, "abilities"), "zephyr");
    angels = field(plugin, "angels");
    world = suite.getServer().getWorlds().getFirst();
  }

  void run() throws Exception {
    require(suite.getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    world.setPVP(true);
    for (int x = -5; x <= 6; x++)
      for (int z = -4; z <= 4; z++) {
        world.getBlockAt(x, 98, z).setType(Material.STONE);
        for (int y = 99; y <= 126; y++) world.getBlockAt(x, y, z).setType(Material.AIR);
      }
    double shallow = sample(Mode.VANILLA, 1, 0, false, false);
    double low = sample(Mode.VANILLA, 8, 0, false, false);
    double high = sample(Mode.VANILLA, 16, 0, false, false);
    double density = sample(Mode.VANILLA, 8, 3, false, false);
    double gliding = sample(Mode.VANILLA, 8, 0, true, false);
    require(high > low && low > shallow && density > low, "vanilla height/Density scaling");
    for (var mode : Mode.values()) {
      if (mode == Mode.VANILLA) continue;
      require(sample(mode, 8, 0, false, false) == low, mode + " altered normal smash damage");
      require(sample(mode, 16, 0, false, false) == high, mode + " altered high smash damage");
      require(sample(mode, 8, 3, false, false) == density, mode + " altered Density damage");
      require(sample(mode, 1, 0, false, false) == shallow, mode + " forced a shallow smash");
      require(sample(mode, 8, 0, true, false) == gliding, mode + " forced a gliding smash");
      sample(mode, 8, 3, false, true);
      missedLanding(mode);
    }
    naturalDescent();
    suite
        .getLogger()
        .info(
            "NATIVE PASS maceprotection: "
                + checks
                + " native attacks/landings; bounce/rebounds/stomp/timeout and both Flight phases"
                + " preserve height/Density/Wind Burst, cancellation, shallow/gliding rules and"
                + " landing immunity");
  }

  private final class Fixture implements AutoCloseable, Listener {
    final ServerPlayer caster, target;
    final Player owner, victim;
    final Mode mode;
    EntityDamageByEntityEvent event;
    boolean cancel;

    Fixture(Mode mode, int density) throws Exception {
      this.mode = mode;
      caster =
          (ServerPlayer)
              call(
                  suite,
                  "fake",
                  new Class[] {String.class, World.class, double.class, double.class, double.class},
                  "MaceCaster",
                  world,
                  .5d,
                  99d,
                  .5d);
      target =
          (ServerPlayer)
              call(
                  suite,
                  "fake",
                  new Class[] {String.class, World.class, double.class, double.class, double.class},
                  "MaceTarget",
                  world,
                  2.5d,
                  99d,
                  .5d);
      owner = caster.getBukkitEntity();
      victim = target.getBukkitEntity();
      call(caster.connection, "markClientLoaded", new Class[] {});
      call(target.connection, "markClientLoaded", new Class[] {});
      owner.addAttachment(suite, "mythicitems.use", true);
      owner.getInventory().clear();
      victim.getInventory().clear();
      victim.getAttribute(Attribute.MAX_HEALTH).setBaseValue(1000);
      victim.setHealth(1000);
      victim.setGameMode(GameMode.CREATIVE); // Keep Flight path damage out of the mace measurement.
      if (mode != Mode.VANILLA)
        suite.grant(owner, flight() ? MythicType.SERAPH : MythicType.ZEPHYR);
      if (mode != Mode.VANILLA && !flight())
        owner.getInventory().setItem(20, owner.getInventory().getItemInMainHand());
      var mace = new ItemStack(Material.MACE);
      mace.addUnsafeEnchantment(Enchantment.WIND_BURST, 3);
      if (density > 0) mace.addUnsafeEnchantment(Enchantment.DENSITY, density);
      owner.getInventory().setItemInMainHand(mace);
      caster.doTick();
      target.doTick();
      caster.setPos(.5, 99, .5);
      caster.setOnGround(true);
      owner.setSneaking(false);
      suite.getServer().getPluginManager().registerEvents(this, suite);
    }

    boolean flight() {
      return mode == Mode.FLIGHT || mode == Mode.FLIGHT_AFTER;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void cancel(EntityDamageByEntityEvent e) {
      if (cancel && e.getDamager().equals(owner) && e.getEntity().equals(victim))
        e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void record(EntityDamageByEntityEvent e) {
      if (e.getDamager().equals(owner) && e.getEntity().equals(victim)) event = e;
    }

    void ability() throws Exception {
      caster.fallDistance = 12; // Before activation: launch must not erase an existing descent.
      if (mode == Mode.VANILLA) return;
      var artifact =
          (StateStore.Artifact)
              call(field(plugin, "protection"), "inventory", new Class[] {Player.class}, owner);
      if (flight()) {
        require(
            (boolean)
                call(
                    angels,
                    "dash",
                    new Class[] {Player.class, StateStore.Artifact.class, double.class},
                    owner,
                    artifact,
                    20d),
            "Flight starts");
      } else {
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
      }
      require(caster.fallDistance == 12, mode + " launch erased distance");
      int rebounds =
          mode == Mode.REBOUND_1 ? 1 : mode == Mode.REBOUND_2 ? 2 : mode == Mode.REBOUND_3 ? 3 : 0;
      for (int i = 0; i < rebounds; i++) {
        caster.move(MoverType.SELF, new Vec3(0, 1, 0));
        caster.setOnGround(false);
        step();
        caster.move(MoverType.SELF, new Vec3(0, -2, 0));
        require(caster.onGround(), "real rebound ground collision");
        step();
      }
      caster.setPos(.5, 108, .5);
      caster.setOnGround(false);
      if (mode == Mode.STOMP)
        suite.getServer().getPluginManager().callEvent(new PlayerToggleSneakEvent(owner, true));
      if (mode == Mode.TIMEOUT || mode == Mode.FLIGHT_AFTER) {
        plugin.states().gameTick += mode == Mode.TIMEOUT ? 301 : 15;
        step();
      }
    }

    void step() throws Exception {
      plugin.states().gameTick++;
      call(soul, "tick", new Class[] {});
      call(angels, "tick", new Class[] {});
    }

    double attack(boolean smash, boolean cancelled) throws Exception {
      victim.setGameMode(GameMode.SURVIVAL);
      target.setPos(2.5, caster.getY(), .5);
      target.setOnGround(true);
      victim.setNoDamageTicks(0);
      cancel = cancelled;
      Field ticker =
          net.minecraft.world.entity.LivingEntity.class.getDeclaredField("attackStrengthTicker");
      ticker.setAccessible(true);
      ticker.setInt(caster, 100);
      double before = victim.getHealth(), distance = caster.fallDistance;
      require(MaceItem.canSmashAttack(caster) == smash, mode + " native eligibility mismatch");
      caster.attack(target);
      require(event != null, mode + " native attack did not fire damage");
      if (cancelled) {
        require(
            event.isCancelled() && victim.getHealth() == before, "cancelled attack damaged victim");
        require(caster.fallDistance == distance, "cancelled attack cleared distance");
        require(
            !caster.isIgnoringFallDamageFromCurrentImpulse(),
            "cancelled attack granted smash immunity");
        require(caster.getDeltaMovement().y() <= 0, "cancelled attack triggered Wind Burst");
      } else {
        require(!event.isCancelled() && before > victim.getHealth(), "native hit rejected");
        require(
            event.getDamageSource().getDamageType().equals(DamageType.MACE_SMASH) == smash,
            mode + " native damage source mismatch");
        if (smash) {
          require(caster.fallDistance == 0, "successful native smash did not reset distance");
          require(caster.getDeltaMovement().y() > .1, "Wind Burst did not launch attacker");
          step();
          require(caster.fallDistance == 0, "ability fabricated fall distance after a smash");
        }
      }
      checks++;
      return before - victim.getHealth();
    }

    @Override
    public void close() throws Exception {
      HandlerList.unregisterAll(this);
      call(soul, "clear", new Class[] {});
      call(suite, "clearFakes", new Class[] {});
    }
  }

  private double sample(Mode mode, double distance, int density, boolean gliding, boolean cancel)
      throws Exception {
    try (var f = new Fixture(mode, density)) {
      f.ability();
      f.caster.setPos(.5, 108, .5);
      f.caster.setOnGround(false);
      f.caster.setDeltaMovement(new Vec3(0, -.8, 0));
      f.caster.fallDistance = distance; // Seed BEFORE ability tick, never after it.
      if (gliding) f.caster.startFallFlying();
      f.step();
      require(f.caster.fallDistance == distance, mode + " ability tick erased distance");
      return f.attack(distance > 1.5 && !gliding, cancel);
    }
  }

  private void missedLanding(Mode mode) throws Exception {
    try (var f = new Fixture(mode, 0)) {
      f.ability();
      f.caster.setDeltaMovement(new Vec3(0, -1, 0));
      f.caster.fallDistance = 12;
      f.step();
      double health = f.owner.getHealth();
      f.caster.hurtServer(
          (net.minecraft.server.level.ServerLevel) f.caster.level(),
          f.caster.damageSources().fall(),
          7);
      require(f.owner.getHealth() == health, mode + " missed attack lost landing immunity");
      if (!f.flight()) {
        // End the current bounce on this landing rather than launching another protected fall.
        var event = new PlayerToggleSneakEvent(f.owner, true);
        suite.getServer().getPluginManager().callEvent(event);
      }
      f.caster.move(MoverType.SELF, new Vec3(0, -20, 0));
      f.caster.setOnGround(true);
      f.step();
      f.owner.setNoDamageTicks(0);
      f.caster.hurtServer(
          (net.minecraft.server.level.ServerLevel) f.caster.level(),
          f.caster.damageSources().fall(),
          7);
      require(f.owner.getHealth() < health, mode + " protected a later ordinary fall");
      checks++;
    }
  }

  private void naturalDescent() throws Exception {
    try (var f = new Fixture(Mode.BOUNCE, 3)) {
      f.ability();
      f.caster.setPos(.5, 118, .5);
      f.caster.fallDistance = 0;
      for (int i = 1; i <= 8; i++) {
        f.caster.setDeltaMovement(new Vec3(0, -.75, 0));
        f.caster.connection.handleMovePlayer(
            new ServerboundMovePlayerPacket.Pos(.5, 118 - .75 * i, .5, false, false));
        require(
            field(f.caster.connection, "awaitingPositionFromClient") == null,
            "natural descent was corrected");
        require(f.caster.fallDistance > 0, "descent packet did not accumulate distance");
        double before = f.caster.fallDistance;
        f.step();
        require(f.caster.fallDistance == before, "bounce tick erased packet-accumulated distance");
      }
      require(f.caster.fallDistance >= 6, "full packet descent was not counted");
      f.attack(true, false);
    }
  }
}
