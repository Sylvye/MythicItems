package com.mythicitems.testing;

import com.mythicitems.*;
import io.papermc.paper.ban.BanListType;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.data.BlockData;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.*;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

/** Installed only in the isolated acceptance server, never in the release archive. */
public final class NativeChecks extends JavaPlugin {
  MythicItemsPlugin mythics;

  @Override
  public void onEnable() {
    if (!getServer().getWorlds().getFirst().getName().equals("mythic-test")
        || !getServer().getIp().equals("127.0.0.1")
        || getServer().getPort() != 25576) {
      getLogger()
          .severe(
              "NativeChecks is restricted to the isolated mythic-test server at 127.0.0.1:25576.");
      getServer().getPluginManager().disablePlugin(this);
      return;
    }
    mythics = (MythicItemsPlugin) getServer().getPluginManager().getPlugin("MythicItems");
    getCommand("nativechecks")
        .setExecutor(
            (sender, command, label, args) -> {
              try {
                if (args.length == 1 && args[0].startsWith("mythicpatch")) {
                  new MythicPatchChecks(this).run(args[0]);
                  sender.sendMessage("NATIVE PASS " + args[0]);
                  return true;
                }
                if (args.length == 1 && args[0].equals("angelarmor")) {
                  angelArmorChecks();
                  sender.sendMessage("NATIVE PASS angelarmor");
                  return true;
                }
                if (args.length == 1 && args[0].equals("zephyrdynamics")) {
                  new ZephyrDynamicsChecks(this).run();
                  sender.sendMessage("NATIVE PASS zephyrdynamics");
                  return true;
                }
                if (args.length == 1 && args[0].equals("maceprotection")) {
                  new MaceProtectionChecks(this).run();
                  sender.sendMessage("NATIVE PASS maceprotection");
                  return true;
                }
                if (args.length == 1 && args[0].equals("zephyrrevision")) {
                  new ZephyrRevisionChecks(this).run();
                  sender.sendMessage("Zephyr revision checks started");
                  return true;
                }
                if (args.length == 1 && (args[0].equals("zephyrlocksave") || args[0].equals("zephyrlockload"))) {
                  new ZephyrRevisionChecks(this).persistence(args[0].equals("zephyrlockload"));
                  sender.sendMessage("NATIVE PASS " + args[0]);
                  return true;
                }
                if (args.length == 1 && args[0].equals("zephyr")) {
                  zephyrChecks();
                  sender.sendMessage("NATIVE PASS zephyr");
                  return true;
                }
                if (args.length == 1 && args[0].equals("undeadhurt")) {
                  undeadHurtChecks();
                  sender.sendMessage("NATIVE PASS undeadhurt");
                  return true;
                }
                if (args.length == 1 && args[0].equals("deathmessages")) {
                  deathMessageChecks();
                  sender.sendMessage("NATIVE PASS deathmessages");
                  return true;
                }
                if (args.length == 2 && args[0].equals("gardenbenchmark")) {
                  gardenBenchmark(args[1]);
                  return true;
                }
                if (args.length == 1 && args[0].equals("pocketsreload")) {
                  Object pockets = field(mythics, "pockets");
                  Object portal = field(pockets, "portal");
                  require(portal != null, "saved portal restored");
                  var saved =
                      org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                          new java.io.File(mythics.getDataFolder(), "pockets.yml"));
                  require(
                      saved.getLong("portal-cooldown-duration") > 0
                          && saved.getLong("portal-cooldown-duration")
                              == (long) call(pockets, "creationDuration", new Class[] {}),
                      "portal cooldown display duration survives restart");
                  Location inside = (Location) call(portal, "inside", new Class[] {});
                  World w = inside.getWorld();
                  w.loadChunk(0, 0);
                  require(
                      w.getBlockAt(8, 64, 8).getType() == Material.DIAMOND_BLOCK,
                      "stored construction survives restart");
                  require(
                      w.getEntities().stream()
                          .anyMatch(e -> "PocketPersistence".equals(e.getCustomName())),
                      "stored entity survives restart");
                  require(
                      w.getBlockAt(320, w.getMinHeight(), 320).getType() == Material.BEDROCK,
                      "new chunks have a bedrock bottom");
                  require(
                      w.getBlockAt(320, 63, 320).getType() == Material.WHITE_CONCRETE,
                      "new chunks retain white terrain");
                  require(
                      getServer().getWorlds().stream()
                              .filter(world -> world.getName().startsWith("mythic_pocket_"))
                              .count()
                          == 1,
                      "only the active pocket is loaded after restart");
                  sender.sendMessage(
                      "NATIVE PASS pocketsreload: portal, building and entity restored");
                  return true;
                }
                if (args.length == 1
                    && (args[0].equals("pocketsreset") || args[0].equals("pocketsresetreload"))) {
                  pocketResetChecks(args[0].equals("pocketsresetreload"));
                  sender.sendMessage("NATIVE PASS " + args[0]);
                  return true;
                }
                if (args.length == 1 && args[0].equals("renddash")) {
                  rendDashChecks();
                  sender.sendMessage("NATIVE PASS renddash");
                  return true;
                }
                if (args.length == 1 && args[0].equals("blinkpaths")) {
                  blinkPathChecks();
                  sender.sendMessage("NATIVE PASS blinkpaths");
                  return true;
                }
                if (args.length == 1
                    && (args[0].equals("pocketsclose") || args[0].equals("pocketsclosedreload"))) {
                  closedExitChecks(args[0].equals("pocketsclose"));
                  sender.sendMessage("NATIVE PASS " + args[0]);
                  return true;
                }
                if (args.length == 1 && args[0].equals("pockets")) {
                  pocketChecks();
                  sender.sendMessage("NATIVE PASS pockets");
                  return true;
                }
                if (args.length == 1 && args[0].equals("gametimers")) {
                  gameTimerChecks(sender);
                  return true;
                }
                if (args.length == 1 && args[0].equals("totemclock")) {
                  totemClockChecks(sender);
                  return true;
                }
                if (args.length == 1 && args[0].equals("consistency")) {
                  consistencyChecks();
                  sender.sendMessage("NATIVE PASS consistency");
                  return true;
                }
                if (args.length == 1 && args[0].equals("wrath")) {
                  wrathChecks();
                  sender.sendMessage("NATIVE PASS wrath");
                  return true;
                }
                if (args.length == 1 && args[0].equals("barrage")) {
                  barrageChecks();
                  return true;
                }
                if (args.length == 1 && args[0].equals("combat")) {
                  combatChecks();
                  return true;
                }
                if (args.length == 1 && args[0].equals("abilitybalance")) {
                  abilityBalanceChecks();
                  return true;
                }
                if (args.length == 1 && args[0].equals("sculkcoverage")) {
                  denseSculkCoverage();
                  return true;
                }
                if (args.length == 1 && args[0].equals("toggles")) {
                  toggleChecks();
                  return true;
                }
                if (args.length == 1 && args[0].equals("selftest")) {
                  selftest(sender);
                  return true;
                }
                if (args.length == 1 && args[0].equals("hearts")) {
                  heartRevivalChecks();
                  return true;
                }
                if (args.length == 1 && args[0].equals("angels")) {
                  angelChecks();
                  sender.sendMessage("NATIVE PASS angels");
                  return true;
                }
                if (args.length == 1 && args[0].equals("custodypatch")) {
                  custodyPatchChecks();
                  sender.sendMessage("NATIVE PASS custodypatch");
                  return true;
                }
                if (args.length == 1 && args[0].equals("hardcore")) {
                  hardcoreChecks(sender);
                  return true;
                }
                if (args.length == 1 && args[0].equals("hardcorerestart")) {
                  for (var type : List.of(MythicType.BLAZING, MythicType.SERAPH))
                    checkOfflineHardcoreBan(type);
                  sender.sendMessage("NATIVE PASS hardcorerestart");
                  return true;
                }
                if (args.length == 1 && args[0].equals("blazingtargets")) {
                  blazingTargetChecks();
                  sender.sendMessage("NATIVE PASS blazingtargets");
                  return true;
                }
                if (args.length == 1 && args[0].equals("revivalanimations")) {
                  revivalAnimationChecks();
                  sender.sendMessage("NATIVE PASS revivalanimations");
                  return true;
                }
                if (args.length == 1 && args[0].equals("guardiansplash")) {
                  guardianSplashChecks();
                  sender.sendMessage("NATIVE PASS guardiansplash");
                  return true;
                }
                if (args.length == 1 && args[0].equals("tomus")) {
                  tomusChecks();
                  sender.sendMessage("NATIVE PASS tomus");
                  return true;
                }
                if (args.length < 2)
                  throw new IllegalArgumentException(
                      "nativechecks <grant|features|summons|gaze|dupe|infect|pop|skulls>"
                          + " <player> [item]");
                Player p = getServer().getPlayerExact(args[1]);
                require(p != null, "online player");
                switch (args[0]) {
                  case "grant" -> grant(p, MythicType.parse(args[2]));
                  case "features" -> features(p);
                  case "summons" -> summons(p);
                  case "gaze" -> gaze(p);
                  case "dupe" -> dupe(p);
                  case "infect" -> infect(p);
                  case "pop" -> pop(p);
                  case "skulls" -> skulls(p);
                  default -> throw new IllegalArgumentException("Unknown check");
                }
                sender.sendMessage("NATIVE PASS " + args[0]);
              } catch (Throwable ex) {
                sender.sendMessage(
                    "NATIVE FAIL " + (args.length == 0 ? "command" : args[0]) + ": " + ex);
                getLogger().log(java.util.logging.Level.SEVERE, "Native check failed", ex);
              }
              return true;
            });
  }

  private final List<net.minecraft.server.level.ServerPlayer> fakes = new ArrayList<>();

  private static List<Object> flattenPackets(List<?> output) {
    List<Object> flat = new ArrayList<>();
    for (Object packet : output) {
      if (packet instanceof net.minecraft.network.protocol.game.ClientboundBundlePacket bundle) {
        List<Object> children = new ArrayList<>();
        bundle.subPackets().forEach(children::add);
        flat.addAll(flattenPackets(children));
      } else flat.add(packet);
    }
    return flat;
  }

  private static void assertNativeHurt(List<?> output,
      net.minecraft.network.protocol.game.ClientboundDamageEventPacket original, boolean self)
      throws Exception {
    var flat = flattenPackets(output);
    int index = flat.indexOf(original);
    int soundOffset = self ? 2 : 1;
    require(index >= 0 && index + soundOffset < flat.size(), "original damage packet retained in order");
    require(flat.get(index) == original, "damage source and attacker packet preserved unchanged");
    if (self) {
      require(flat.get(index + 1) instanceof net.minecraft.network.protocol.game.ClientboundStopSoundPacket,
          "native sound-only cancellation follows damage");
      var stop = (net.minecraft.network.protocol.game.ClientboundStopSoundPacket) flat.get(index + 1);
      require(stop.getName().equals(original.sourceType().value().effects().sound().location())
          && stop.getSource() == net.minecraft.sounds.SoundSource.PLAYERS,
          "only the damage source's exact player hurt cue is stopped");
    } else require(flat.stream().noneMatch(p -> p instanceof
        net.minecraft.network.protocol.game.ClientboundStopSoundPacket), "observer audio never stopped");
    require(flat.get(index + soundOffset) instanceof net.minecraft.network.protocol.game.ClientboundSoundPacket,
        "replacement zombie sound follows native damage");
    require(soundCount(flat, "minecraft:entity.zombie.hurt") == 1, "one zombie hurt sound");
    require(flat.stream().filter(p -> p == original).count() == 1, "one original damage packet");
    require(flat.stream().noneMatch(p -> p instanceof
        net.minecraft.network.protocol.game.ClientboundEntityEventPacket e && e.getEventId() == 2),
        "no synthetic kinetic-hit event");
  }

  private void undeadHurtChecks() throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    World world = getServer().getWorlds().getFirst();
    boolean pvp = world.getPVP();
    world.setPVP(true);
    Object bridge = field(mythics, "nativeBridge");
    var events = new org.bukkit.event.Listener() {
      boolean cancel;
      @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST)
      public void damage(org.bukkit.event.entity.EntityDamageEvent event) {
        if (cancel) event.setCancelled(true);
      }
    };
    getServer().getPluginManager().registerEvents(events, this);
    try {
      var owner = fake("HurtAttacker", world, 20, 99, 20);
      var target = fake("HurtUndead", world, 22, 99, 20);
      var observer = fake("HurtObserver", world, 24, 99, 20);
      for (var handle : List.of(owner, target, observer))
        call(handle.connection, "markClientLoaded", new Class[] {});
      Player victim = target.getBukkitEntity();
      for (MythicType type : List.of(MythicType.BLAZING, MythicType.WITHERED)) {
        purge(MythicType.BLAZING);
        victim.getInventory().clear();
        grant(victim, type);
        call(bridge, "tick", new Class[] {});
        var damage = new net.minecraft.network.protocol.game.ClientboundDamageEventPacket(
            target, target.damageSources().playerAttack(owner));
        for (var viewer : List.of(target, observer)) {
          packets(viewer);
          viewer.connection.send(damage);
          assertNativeHurt(packets(viewer), damage, viewer == target);
          viewer.connection.send(new net.minecraft.network.protocol.game.ClientboundBundlePacket(List.of(damage)));
          assertNativeHurt(packets(viewer), damage, viewer == target);
          var burning = new net.minecraft.network.protocol.game.ClientboundDamageEventPacket(
              target, target.damageSources().onFire());
          viewer.connection.send(burning);
          assertNativeHurt(packets(viewer), burning, viewer == target);
        }
        require(!victim.isSilent(), "sound replacement never changed server silence");
        victim.setSilent(true);
        call(bridge, "tick", new Class[] {});
        for (var viewer : List.of(target, observer)) {
          packets(viewer);
          viewer.connection.send(damage);
          assertNativeHurt(packets(viewer), damage, viewer == target);
        }
        require(victim.isSilent(), "existing server silence preserved");
        victim.setSilent(false);
        call(bridge, "tick", new Class[] {});
        packets(target);
        victim.setHealth(Math.min(20, victim.getAttribute(Attribute.MAX_HEALTH).getValue()));
        victim.setNoDamageTicks(0);
        victim.setVelocity(new org.bukkit.util.Vector());
        double before = victim.getHealth();
        victim.damage(2, owner.getBukkitEntity());
        require(victim.getHealth() < before, "accepted " + type + " hit loses health");
        require(victim.getNoDamageTicks() > 0, "native hurt cooldown retained");
        require(victim.getVelocity().lengthSquared() > 0, "native knockback retained");
        var accepted = flattenPackets(packets(target));
        var realDamage = accepted.stream().filter(p -> p instanceof
            net.minecraft.network.protocol.game.ClientboundDamageEventPacket).findFirst().orElseThrow();
        assertNativeHurt(accepted,
            (net.minecraft.network.protocol.game.ClientboundDamageEventPacket) realDamage, true);
        before = victim.getHealth();
        victim.damage(1, owner.getBukkitEntity());
        require(victim.getHealth() == before, "cooldown rejected hit preserves health");
        require(flattenPackets(packets(target)).stream().noneMatch(p -> p instanceof
            net.minecraft.network.protocol.game.ClientboundDamageEventPacket), "rejected hit creates no hurt packet");
        events.cancel = true;
        victim.setNoDamageTicks(0);
        victim.damage(2, owner.getBukkitEntity());
        require(victim.getHealth() == before, "cancelled hit preserves health");
        require(flattenPackets(packets(target)).stream().noneMatch(p -> p instanceof
            net.minecraft.network.protocol.game.ClientboundDamageEventPacket), "cancelled hit creates no hurt packet");
        events.cancel = false;
        victim.setHealth(1);
        victim.setNoDamageTicks(0);
        victim.damage(100, owner.getBukkitEntity());
        require(!victim.isDead() && victim.getHealth() > 1, "undead native revival preserved");
        var revived = flattenPackets(packets(target));
        var revivalDamage = revived.stream().filter(p -> p instanceof
            net.minecraft.network.protocol.game.ClientboundDamageEventPacket).findFirst().orElseThrow();
        assertNativeHurt(revived,
            (net.minecraft.network.protocol.game.ClientboundDamageEventPacket) revivalDamage, true);
        for (var effect : victim.getActivePotionEffects()) victim.removePotionEffect(effect.getType());
      }
      var plain = new net.minecraft.network.protocol.game.ClientboundDamageEventPacket(
          owner, owner.damageSources().generic());
      packets(observer);
      observer.connection.send(plain);
      var unchanged = packets(observer);
      require(unchanged.size() == 1 && unchanged.getFirst() == plain, "ordinary player's damage untouched");
      getLogger().info("NATIVE PASS undeadhurt: Blazing/Withered self and observer, ordered native damage,"
          + " bundles, exact sound cancellation, unchanged silence, accepted/rejected/cancelled hits, and revival");
    } finally {
      org.bukkit.event.HandlerList.unregisterAll(events);
      world.setPVP(pvp);
      purge(MythicType.BLAZING);
      clearFakes();
    }
  }

  private void deathMessageChecks() throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    World world = getServer().getWorlds().getFirst();
    Object deaths = field(mythics, "deaths");
    Object bridge = field(mythics, "nativeBridge");
    Class attackClass = Class.forName("com.mythicitems.MythicAttack");
    var captured = new HashMap<UUID, org.bukkit.event.entity.PlayerDeathEvent>();
    var listener = new org.bukkit.event.Listener() {};
    // Reproduce Judgment's HIGHEST listener contract without a runtime dependency.
    var maskListener = new org.bukkit.event.Listener() {};
    getServer().getPluginManager().registerEvent(
        org.bukkit.event.entity.PlayerDeathEvent.class, maskListener,
        org.bukkit.event.EventPriority.HIGHEST, (unused, raw) -> {
          var event = (org.bukkit.event.entity.PlayerDeathEvent) raw;
          var killer = event.getEntity().getKiller();
          if (killer == null || !killer.isInvisible() || event.deathMessage() == null) return;
          if (!(event.deathMessage() instanceof net.kyori.adventure.text.TranslatableComponent message)
              || message.arguments().size() < 2) return;
          List<net.kyori.adventure.text.ComponentLike> arguments = new ArrayList<>();
          for (var argument : message.arguments())
            arguments.add((net.kyori.adventure.text.ComponentLike) argument.value());
          arguments.set(1, net.kyori.adventure.text.Component.text("ABCDEFGH",
              net.kyori.adventure.text.format.NamedTextColor.WHITE,
              net.kyori.adventure.text.format.TextDecoration.OBFUSCATED));
          event.deathMessage(message.arguments(arguments));
        }, this, true);
    getServer().getPluginManager().registerEvent(
        org.bukkit.event.entity.PlayerDeathEvent.class, listener,
        org.bukkit.event.EventPriority.MONITOR, (unused, raw) -> {
          var event = (org.bukkit.event.entity.PlayerDeathEvent) raw;
          captured.put(event.getEntity().getUniqueId(), event);
        }, this, true);
    try {
      var ownerHandle = fake("DeathOwner", world, 20, 99, 20);
      call(ownerHandle.connection, "markClientLoaded", new Class[] {});
      Player owner = ownerHandle.getBukkitEntity();
      int index = 0;
      for (Object attack : attackClass.getEnumConstants()) {
        for (boolean invisible : new boolean[] {false, true}) {
          owner.setInvisible(invisible);
          var victimHandle = fake("Death" + index++, world, 22, 99, 20);
          call(victimHandle.connection, "markClientLoaded", new Class[] {});
          Player victim = victimHandle.getBukkitEntity();
          victim.setHealth(1);
          String method = attack.toString().equals("HOLY_FIRE") || attack.toString().equals("REND")
              ? "trueDamage" : attack.toString().equals("JUDGMENT") ? "guardianDamage" : "magicPulse";
          call(deaths, "damage", new Class[] {Player.class, LivingEntity.class, attackClass, Runnable.class},
              owner, victim, attack, (Runnable) () -> {
                try {
                  call(bridge, method, new Class[] {Player.class, LivingEntity.class, double.class},
                      owner, victim, 100d);
                } catch (Exception ex) { throw new RuntimeException(ex); }
              });
          var death = captured.remove(victim.getUniqueId());
          require(death != null, "native death captured for " + attack);
          require(victim.getKiller().equals(owner), "real killer preserved for " + attack);
          require(death.deathMessage() instanceof net.kyori.adventure.text.TranslatableComponent,
              "translatable native message for " + attack);
          var message = (net.kyori.adventure.text.TranslatableComponent) death.deathMessage();
          require(message.key().equals("mythicitems.death." + attack.toString().toLowerCase(Locale.ROOT)),
              "correct attack for " + attack);
          var killerName = (net.kyori.adventure.text.Component) message.arguments().get(1).value();
          require((killerName.decoration(net.kyori.adventure.text.format.TextDecoration.OBFUSCATED)
              == net.kyori.adventure.text.format.TextDecoration.State.TRUE) == invisible,
              "Judgment masking for " + attack);
        }
      }
      var victimHandle = fake("WitherDeath", world, 22, 99, 20);
      call(victimHandle.connection, "markClientLoaded", new Class[] {});
      Player victim = victimHandle.getBukkitEntity();
      victim.setHealth(1);
      call(deaths, "wither", new Class[] {Player.class, LivingEntity.class, Runnable.class},
          owner, victim, (Runnable) () -> victim.addPotionEffect(new org.bukkit.potion.PotionEffect(
              org.bukkit.potion.PotionEffectType.WITHER, 100, 1)));
      victimHandle.hurtServer(((org.bukkit.craftbukkit.CraftWorld) world).getHandle(),
          victimHandle.damageSources().wither(), 100);
      var death = captured.remove(victim.getUniqueId());
      require(death != null && victim.getKiller().equals(owner), "wither real killer credit");
      require(death.deathMessage() instanceof net.kyori.adventure.text.TranslatableComponent message
          && message.key().equals("mythicitems.death.infection"), "native wither attribution");
      getLogger().info("NATIVE PASS deathmessages: all templates, normal/magic/true damage,"
          + " real killer credit, invisible masking, and ongoing wither");
    } finally {
      org.bukkit.event.HandlerList.unregisterAll(listener);
      org.bukkit.event.HandlerList.unregisterAll(maskListener);
      clearFakes();
    }
  }

  private void toggleChecks() throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    var settings = (com.mythicitems.Settings) field(mythics, "settings");
    var crafts =
        (com.bountysmp.configurablecrafts.ConfigurableCraftsPlugin)
            getServer().getPluginManager().getPlugin("ConfigurableCrafts");
    var registry = crafts.registry();
    var gui = (com.bountysmp.configurablecrafts.gui.GuiManager) field(crafts, "guiManager");
    var protection = field(mythics, "protection");
    var menus = field(mythics, "menus");
    Map<MythicType, Boolean> previous = new EnumMap<>(MythicType.class);
    for (var type : MythicType.values()) previous.put(type, settings.on(type, "enabled"));
    var world = getServer().getWorlds().getFirst();
    try {
      for (var type : MythicType.values()) {
        purge(type);
        if (!type.child())
          call(mythics, "setEnabled", new Class[] {MythicType.class, boolean.class}, type, true);
      }
      var handle = fake("ToggleAdmin", world, 20, 99, 20);
      var childHandle = fake("ToggleChild", world, 23, 99, 20);
      for (var fake : List.of(handle, childHandle))
        call(fake.connection, "markClientLoaded", new Class[] {});
      var admin = handle.getBukkitEntity();
      var child = childHandle.getBukkitEntity();
      admin.setOp(true);
      grant(admin, MythicType.SERAPH);
      var parent =
          (StateStore.Artifact) call(protection, "bound", new Class[] {Player.class}, admin);
      call(
          protection,
          "curse",
          new Class[] {Player.class, StateStore.Artifact.class},
          child,
          parent);
      call(field(mythics, "angels"), "tick", new Class[] {});
      require(
          admin.getAttribute(Attribute.MAX_HEALTH).getValue() == 40,
          "initial holy health modifier absent");
      var owner = registry.owner("mythic_seraph");
      require(
          crafts.consumeOwnedAllowance("mythic_seraph", owner, admin.getUniqueId()) == null,
          "initial permanent allowance unavailable");
      mythics.states().crafted.add(MythicType.SERAPH);
      mythics.states().save();
      call(
          menus,
          "open",
          new Class[] {Player.class, MythicType.class, boolean.class, int.class},
          admin,
          null,
          true,
          0);
      var toggle =
          new org.bukkit.event.inventory.InventoryClickEvent(
              admin.getOpenInventory(),
              org.bukkit.event.inventory.InventoryType.SlotType.CONTAINER,
              15,
              org.bukkit.event.inventory.ClickType.RIGHT,
              org.bukkit.event.inventory.InventoryAction.PICKUP_ALL);
      getServer().getPluginManager().callEvent(toggle);
      require(
          !settings.on(MythicType.SERAPH, "enabled") && !registry.byId("mythic_seraph").enabled(),
          "mythic catalog toggle did not disable both states");
      require(
          mythics.states().artifacts.isEmpty()
              && call(protection, "bound", new Class[] {Player.class}, admin) == null
              && call(protection, "bound", new Class[] {Player.class}, child) == null,
          "disable did not recover parent and children");
      require(
          admin.getAttribute(Attribute.MAX_HEALTH).getValue() == 20,
          "disable retained holy power health modifier");
      call(
          menus,
          "open",
          new Class[] {Player.class, MythicType.class, boolean.class, int.class},
          admin,
          null,
          false,
          0);
      require(
          Items.type(admin.getOpenInventory().getTopInventory().getItem(15)) == null
              && Items.type(admin.getOpenInventory().getTopInventory().getItem(6)) == null,
          "disabled parent or child leaked into mythic catalog");
      call(
          menus,
          "open",
          new Class[] {Player.class, MythicType.class, boolean.class, int.class},
          admin,
          null,
          true,
          0);
      require(
          Items.type(admin.getOpenInventory().getTopInventory().getItem(15)) == MythicType.SERAPH
              && Items.type(admin.getOpenInventory().getTopInventory().getItem(6))
                  == MythicType.NEPHILIM,
          "admin settings lost disabled hearts");
      var key = registry.byId("mythic_seraph").managedKey(crafts);
      require(
          Bukkit.getRecipe(key) == null && !admin.hasDiscoveredRecipe(key),
          "disabled mythic recipe remained registered/discovered");
      gui.openMain(
          child, 0, "Seraph", com.bountysmp.configurablecrafts.model.RecipeListFilter.DISABLED);
      require(
          Arrays.stream(child.getOpenInventory().getTopInventory().getContents())
              .noneMatch(item -> Items.type(item) == MythicType.SERAPH),
          "disabled recipe leaked to non-admin");
      gui.openMain(
          admin, 0, "Seraph", com.bountysmp.configurablecrafts.model.RecipeListFilter.DISABLED);
      var disabledIcon = admin.getOpenInventory().getTopInventory().getItem(18);
      require(
          disabledIcon != null
              && disabledIcon.getItemMeta().hasDisplayName()
              && net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                  .serialize(disabledIcon.getItemMeta().displayName())
                  .contains("Seraph Heart"),
          "admin Disabled filter cannot find mythic (including its blinking barrier icon)");
      getServer()
          .getPluginManager()
          .callEvent(
              new org.bukkit.event.inventory.InventoryClickEvent(
                  admin.getOpenInventory(),
                  org.bukkit.event.inventory.InventoryType.SlotType.CONTAINER,
                  18,
                  org.bukkit.event.inventory.ClickType.RIGHT,
                  org.bukkit.event.inventory.InventoryAction.PICKUP_ALL));
      require(
          settings.on(MythicType.SERAPH, "enabled")
              && registry.byId("mythic_seraph").enabled()
              && Bukkit.getRecipe(key) != null
              && mythics.states().artifacts.isEmpty(),
          "CC toggle did not reenable crafting without recreating items");
      require(
          crafts.consumeOwnedAllowance("mythic_seraph", owner, admin.getUniqueId()) == null,
          "disable failed to restore allowance");
      crafts.resetOwnedAllowance("mythic_seraph", owner);
      admin.closeInventory();
      child.closeInventory();
      grant(admin, MythicType.SERAPH);
      parent = (StateStore.Artifact) call(protection, "bound", new Class[] {Player.class}, admin);
      call(
          protection,
          "curse",
          new Class[] {Player.class, StateStore.Artifact.class},
          child,
          parent);
      call(
          menus,
          "open",
          new Class[] {Player.class, MythicType.class, boolean.class, int.class},
          admin,
          null,
          true,
          0);
      getServer()
          .getPluginManager()
          .callEvent(
              new org.bukkit.event.inventory.InventoryClickEvent(
                  admin.getOpenInventory(),
                  org.bukkit.event.inventory.InventoryType.SlotType.CONTAINER,
                  6,
                  org.bukkit.event.inventory.ClickType.RIGHT,
                  org.bukkit.event.inventory.InventoryAction.PICKUP_ALL));
      require(settings.on(MythicType.NEPHILIM, "enabled"), "child menu changed inherited state");
      require(
          call(protection, "bound", new Class[] {Player.class}, child) != null,
          "child right click recovered holder");
      registry.setEnabled("mythic_seraph", false);
      require(
          call(protection, "bound", new Class[] {Player.class}, admin) == null,
          "CC disable failed to recover mythic");
      var saved =
          org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
              new java.io.File(mythics.getDataFolder(), "settings.yml"));
      require(saved.getDouble("seraph.enabled", 1) == 0, "shared disable did not persist settings");
      var recipes =
          new com.bountysmp.configurablecrafts.storage.RecipeRepository(
                  new java.io.File(crafts.getDataFolder(), "recipes.yml"))
              .load();
      require(
          recipes.stream().anyMatch(r -> r.id().equals("mythic_seraph") && !r.enabled()),
          "shared disable did not persist recipe state");
      var custom =
          new com.bountysmp.configurablecrafts.model.ManagedRecipe(
              "native_toggle", com.bountysmp.configurablecrafts.model.RecipeKind.SHAPELESS);
      custom.setResult(new ItemStack(Material.DIAMOND));
      custom.setIngredient(
          0,
          com.bountysmp.configurablecrafts.model.IngredientSpec.fromSample(
              new ItemStack(Material.STICK)));
      custom.setAllowCrafters(true);
      registry.upsert(custom);
      var cached =
          (org.bukkit.inventory.CraftingRecipe) Bukkit.getRecipe(custom.managedKey(crafts));
      registry.setEnabled(custom.id(), false);
      var crafter =
          new org.bukkit.event.block.CrafterCraftEvent(
              world.getBlockAt(20, 99, 20), cached, custom.result());
      getServer().getPluginManager().callEvent(crafter);
      require(crafter.isCancelled(), "cached allowed-crafter recipe bypassed disable");
      for (var kind :
          List.of(
              com.bountysmp.configurablecrafts.model.RecipeKind.SMELTING,
              com.bountysmp.configurablecrafts.model.RecipeKind.SMOKING,
              com.bountysmp.configurablecrafts.model.RecipeKind.BLASTING,
              com.bountysmp.configurablecrafts.model.RecipeKind.CAMPFIRE)) {
        var cooking =
            new com.bountysmp.configurablecrafts.model.ManagedRecipe(
                "native_toggle_" + kind.name().toLowerCase(), kind);
        cooking.setResult(new ItemStack(Material.DIAMOND));
        cooking.setIngredient(
            0,
            com.bountysmp.configurablecrafts.model.IngredientSpec.fromSample(
                new ItemStack(Material.STICK)));
        registry.upsert(cooking);
        var cachedCook =
            (org.bukkit.inventory.CookingRecipe<?>) Bukkit.getRecipe(cooking.managedKey(crafts));
        registry.setEnabled(cooking.id(), false);
        var cooked =
            new org.bukkit.event.block.BlockCookEvent(
                world.getBlockAt(20, 99, 20),
                new ItemStack(Material.STICK),
                cooking.result(),
                cachedCook);
        getServer().getPluginManager().callEvent(cooked);
        require(cooked.isCancelled(), "in-progress " + kind + " bypassed disable");
        registry.removeOrRevert(cooking.id());
      }
      getLogger()
          .info(
              "NATIVE PASS toggles: shared menu state, parent/child recovery, health cleanup,"
                  + " allowance reset, disabled visibility, persistence and cached crafter/cooking"
                  + " cancellation");
    } finally {
      registry.removeOrRevert("native_toggle");
      for (var entry : previous.entrySet()) {
        purge(entry.getKey());
        if (entry.getKey().child()) continue;
        call(
            mythics,
            "setEnabled",
            new Class[] {MythicType.class, boolean.class},
            entry.getKey(),
            entry.getValue());
      }
      for (var fake : fakes) fake.getBukkitEntity().setOp(false);
      clearFakes();
    }
  }

  private static int armorWear(Player player) {
    int wear = 0;
    for (var item : player.getInventory().getArmorContents())
      if (item != null && item.getItemMeta() instanceof org.bukkit.inventory.meta.Damageable d)
        wear += d.getDamage();
    return wear;
  }

  private void barrageChecks() throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    World world = getServer().getWorlds().getFirst();
    Settings tuning = (Settings) field(mythics, "settings");
    int shotCount = tuning.integer(MythicType.DIAL, "barrage-count");
    double expectedMaximum = 120 - shotCount * tuning.value(MythicType.DIAL, "barrage-health-loss");
    world.setPVP(true);
    world.setTime(1000);
    for (int x = -3; x <= 3; x++)
      for (int z = -2; z <= 40; z++)
        for (int y = 98; y <= 106; y++)
          world.getBlockAt(x, y, z).setType(y == 98 ? Material.STONE : Material.AIR, false);
    var caster = fake("BarrageCaster", world, .5, 99, .5);
    var handle = fake("BarrageVictim", world, .5, 99, 6.5);
    Player owner = caster.getBukkitEntity(), victim = handle.getBukkitEntity();
    call(caster.connection, "markClientLoaded", new Class[] {});
    call(handle.connection, "markClientLoaded", new Class[] {});
    caster.setYRot(0);
    caster.setXRot(0);
    Object abilities = field(mythics, "abilities"), barrage = field(abilities, "barrage");
    var events =
        new org.bukkit.event.Listener() {
          boolean cancel;
          final List<Long> ticks = new ArrayList<>();

          @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.LOWEST)
          public void hit(org.bukkit.event.entity.EntityDamageEvent event) {
            if (!event.getEntity().equals(victim)) return;
            if (cancel) event.setCancelled(true);
            else ticks.add(mythics.states().gameTick);
          }
        };
    getServer().getPluginManager().registerEvents(events, this);
    try {
      purge(MythicType.DIAL);
      grant(owner, MythicType.DIAL);
      var artifact =
          (StateStore.Artifact)
              call(field(mythics, "protection"), "held", new Class[] {Player.class}, owner);
      victim.getAttribute(Attribute.MAX_HEALTH).setBaseValue(120);
      victim
          .getInventory()
          .setArmorContents(
              new ItemStack[] {
                new ItemStack(Material.DIAMOND_BOOTS),
                new ItemStack(Material.DIAMOND_LEGGINGS),
                new ItemStack(Material.DIAMOND_CHESTPLATE),
                new ItemStack(Material.DIAMOND_HELMET)
              });
      handle.doTick();
      victim.setHealth(120);
      victim.setNoDamageTicks(0);
      begin(owner, false);
      Object charge = ((Map<?, ?>) field(abilities, "charges")).get(owner.getUniqueId());
      require(charge != null, "daytime ordinary Dial charging rejected");
      set(charge, "work", 39d);
      call(abilities, "tick", new Class[] {});
      require(
          artifact.cooldowns.containsKey("barrage"),
          "full charge did not start independent barrage cooldown");
      require(
          !artifact.nights.containsKey(world.getUID().toString()),
          "barrage consumed nightly summon allowance");
      require(
          (boolean) call(barrage, "busy", new Class[] {Player.class}, owner),
          "sequence did not start");
      require(
          !(boolean)
              call(
                  barrage,
                  "start",
                  new Class[] {Player.class, StateStore.Artifact.class},
                  owner,
                  artifact),
          "overlapping sequence accepted");
      var displays =
          world.getEntitiesByClass(BlockDisplay.class).stream()
              .filter(
                  d ->
                      d.getPersistentDataContainer()
                          .has(new NamespacedKey("mythicitems", "barrage_display")))
              .toList();
      require(
          displays.size() == 1
              && displays.getFirst().getBlock().getMaterial() == Material.PALE_MOSS_BLOCK,
          "pale moss model absent");
      require(
          Math.abs(displays.getFirst().getTransformation().getScale().x - .75) < .001,
          "projectile scale mismatch");
      owner.getInventory().setHeldItemSlot(1);
      for (int i = 0; i < 50; i++) {
        mythics.states().gameTick++;
        call(barrage, "tick", new Class[] {});
      }
      require(
          events.ticks.size() == shotCount,
          "expected " + shotCount + " consecutive projectile impacts, got " + events.ticks);
      for (int i = 1; i < events.ticks.size(); i++)
        require(
            events.ticks.get(i) - events.ticks.get(i - 1) == 4,
            "shot interval/i-frame bypass mismatch");
      require(
          armorWear(victim) > 0 && victim.getHealth() < expectedMaximum && victim.getHealth() > 60,
          "normal damage mitigation/wear missing: " + victim.getHealth());
      require(
          victim.getAttribute(Attribute.MAX_HEALTH).getValue() == expectedMaximum,
          "configured stacking health losses missing");
      require(
          victim.hasPotionEffect(org.bukkit.potion.PotionEffectType.BLINDNESS),
          "blindness missing");
      require(
          !(boolean) call(barrage, "busy", new Class[] {Player.class}, owner),
          "sequence not cleaned after range/impact");
      owner.getInventory().setHeldItemSlot(0);
      handle.setPos(6.5, 99, .5);
      require(
          (boolean)
              call(
                  barrage,
                  "start",
                  new Class[] {Player.class, StateStore.Artifact.class},
                  owner,
                  artifact),
          "second isolated sequence rejected");
      owner.setRotation(90, 0);
      for (int i = 0; i < 4; i++) {
        mythics.states().gameTick++;
        call(barrage, "tick", new Class[] {});
      }
      List<?> aimed = (List<?>) field(barrage, "shots");
      require(aimed.size() == 2, "four-tick follow-aim fixture shot count");
      var firstDirection = (org.bukkit.util.Vector) field(aimed.getFirst(), "direction");
      var secondDirection = (org.bukkit.util.Vector) field(aimed.getLast(), "direction");
      require(
          firstDirection.getZ() > .99 && secondDirection.getX() < -.99,
          "each shot did not follow current aim");
      owner.getInventory().clear();
      mythics.states().gameTick++;
      call(barrage, "tick", new Class[] {});
      require(
          !(boolean) call(barrage, "busy", new Class[] {Player.class}, owner),
          "custody loss did not stop barrage");
      owner.getInventory().setItemInMainHand(stack(artifact));
      owner.setRotation(0, 0);
      handle.setPos(.5, 99, 6.5);
      events.cancel = true;
      double before = victim.getHealth();
      require(
          !(boolean)
              call(barrage, "hit", new Class[] {Player.class, LivingEntity.class}, owner, victim),
          "cancelled damage accepted");
      require(
          victim.getHealth() == before
              && victim.getAttribute(Attribute.MAX_HEALTH).getValue() == expectedMaximum,
          "cancelled hit drained health");
      events.cancel = false;
      call(barrage, "restore", new Class[] {LivingEntity.class}, victim);
      long deadline = 600;
      call(
          barrage,
          "drain",
          new Class[] {LivingEntity.class, double.class, long.class},
          victim,
          2d,
          deadline);
      mythics.states().gameTick += 599;
      call(barrage, "tick", new Class[] {});
      require(victim.getAttribute(Attribute.MAX_HEALTH).getValue() == 118, "drain expired early");
      call(
          barrage,
          "drain",
          new Class[] {LivingEntity.class, double.class, long.class},
          victim,
          2d,
          deadline);
      mythics.states().gameTick++;
      call(barrage, "tick", new Class[] {});
      require(
          victim.getAttribute(Attribute.MAX_HEALTH).getValue() == 116,
          "latest hit failed to refresh timer");
      before = victim.getHealth();
      mythics.states().gameTick += 599;
      call(barrage, "tick", new Class[] {});
      require(
          victim.getAttribute(Attribute.MAX_HEALTH).getValue() == 120
              && victim.getHealth() == before,
          "recovery healed or failed");
      // Blocking retains vanilla shield behavior; no debuff is committed on a blocked hit.
      victim.getInventory().setArmorContents(new ItemStack[4]);
      victim.getInventory().setItemInOffHand(new ItemStack(Material.SHIELD));
      victim.setRotation(180, 0);
      victim.startUsingItem(EquipmentSlot.OFF_HAND);
      for (int i = 0; i < 10; i++) handle.doTick();
      handle.setYHeadRot(180);
      require(handle.isBlocking(), "barrage shield fixture not blocking");
      before = victim.getHealth();
      require(
          !(boolean)
              call(barrage, "hit", new Class[] {Player.class, LivingEntity.class}, owner, victim),
          "shield-blocked barrage accepted");
      require(
          victim.getHealth() == before
              && victim.getAttribute(Attribute.MAX_HEALTH).getValue() == 120,
          "blocked barrage drained health");
      victim.clearActiveItem();
      victim.getInventory().setItemInOffHand(null);
      // A wall wins over the entity beyond it, including a high-speed segment.
      world.getBlockAt(0, 100, 3).setType(Material.STONE, false);
      Class<?>[] collisionParameters = {
        Player.class, Location.class, org.bukkit.util.Vector.class, double.class, double.class
      };
      var forward = new org.bukkit.util.Vector(0, 0, 1);
      Object collision =
          call(
              barrage,
              "collision",
              collisionParameters,
              owner,
              owner.getEyeLocation(),
              forward,
              10d,
              .75d);
      require(
          collision != null
              && call(collision, "target", new Class[] {}) == null
              && Math.abs((double) call(collision, "distance", new Class[] {}) - 2.5) < 1e-6,
          "projectile did not stop at the block face");
      world.getBlockAt(0, 100, 3).setType(Material.AIR, false);
      world.getBlockAt(1, 100, 3).setType(Material.STONE, false);
      try {
        collision =
            call(
                barrage,
                "collision",
                collisionParameters,
                owner,
                owner.getEyeLocation().add(.4, 0, 0),
                forward,
                10d,
                .75d);
        require(
            collision != null && victim.equals(call(collision, "target", new Class[] {})),
            "grazing a block stopped a projectile that should hit the player's expanded bounds");
      } finally {
        world.getBlockAt(1, 100, 3).setType(Material.AIR, false);
      }
      victim.setGameMode(GameMode.CREATIVE);
      require(
          call(
                  barrage,
                  "collision",
                  new Class[] {
                    Player.class,
                    Location.class,
                    org.bukkit.util.Vector.class,
                    double.class,
                    double.class
                  },
                  owner,
                  owner.getEyeLocation(),
                  new org.bukkit.util.Vector(0, 0, 1),
                  10d,
                  .75d)
              == null,
          "protected player intercepted barrage");
      victim.setGameMode(GameMode.SURVIVAL);
      require(!world.isChunkLoaded(500, 500), "unloaded fixture already loaded");
      call(
          barrage,
          "collision",
          new Class[] {
            Player.class, Location.class, org.bukkit.util.Vector.class, double.class, double.class
          },
          owner,
          new Location(world, 8000.5, 100, 8000.5),
          new org.bukkit.util.Vector(0, 0, 1),
          10d,
          .75d);
      require(!world.isChunkLoaded(500, 500), "collision loaded an unavailable chunk");
      victim.getInventory().setArmorContents(new ItemStack[4]);
      handle.doTick();
      for (MythicType type :
          List.of(
              MythicType.BLAZING, MythicType.WITHERED, MythicType.SERAPH, MythicType.NEPHILIM)) {
        purge(MythicType.BLAZING);
        purge(MythicType.SERAPH);
        victim.getInventory().clear();
        grant(victim, type);
        victim.removePotionEffect(org.bukkit.potion.PotionEffectType.ABSORPTION);
        victim.removePotionEffect(org.bukkit.potion.PotionEffectType.RESISTANCE);
        victim.setAbsorptionAmount(0);
        victim.setHealth(1);
        victim.setNoDamageTicks(0);
        require(
            (boolean)
                call(barrage, "hit", new Class[] {Player.class, LivingEntity.class}, owner, victim),
            "revival hit not accepted for " + type);
        require(
            !victim.isDead()
                && victim
                        .getAttribute(Attribute.MAX_HEALTH)
                        .getModifier(new NamespacedKey("mythicitems", "barrage_health_loss"))
                    != null,
            "revival impact lost drain for " + type);
        call(barrage, "restore", new Class[] {LivingEntity.class}, victim);
      }
      purge(MythicType.BLAZING);
      purge(MythicType.SERAPH);
      victim.getInventory().clear();
      victim.removePotionEffect(org.bukkit.potion.PotionEffectType.ABSORPTION);
      victim.setAbsorptionAmount(0);
      victim.setHealth(100);
      call(
          barrage, "start", new Class[] {Player.class, StateStore.Artifact.class}, owner, artifact);
      call(barrage, "purge", new Class[] {});
      require(
          world.getEntitiesByClass(BlockDisplay.class).stream()
              .noneMatch(
                  d ->
                      d.getPersistentDataContainer()
                          .has(new NamespacedKey("mythicitems", "barrage_display"))),
          "purge left projectile displays");
      getLogger()
          .info(
              "NATIVE PASS barrage: daytime charge/cooldown, configured four-tick impacts, armor"
                  + " wear/mitigation, i-frame bypass, hand switching, cancellation, health"
                  + " stacking/recovery, walls, four-heart revival, and cleanup");
    } finally {
      org.bukkit.event.HandlerList.unregisterAll(events);
      call(barrage, "shutdown", new Class[] {});
      purge(MythicType.DIAL);
      purge(MythicType.BLAZING);
      purge(MythicType.SERAPH);
      clearFakes();
    }
  }

  private void abilityBalanceChecks() throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    World world = getServer().getWorlds().getFirst();
    boolean pvp = world.getPVP();
    world.setPVP(true);
    for (int x = -20; x <= 20; x++)
      for (int z = -20; z <= 28; z++) {
        world.getBlockAt(x, 98, z).setType(Material.STONE, false);
        for (int y = 99; y <= 133; y++) world.getBlockAt(x, y, z).setType(Material.AIR, false);
      }
    var caster = fake("BalanceCaster", world, .5, 99, .5);
    var target = fake("BalanceTarget", world, .5, 99, 3.5);
    Player owner = caster.getBukkitEntity(), victim = target.getBukkitEntity();
    call(caster.connection, "markClientLoaded", new Class[] {});
    call(target.connection, "markClientLoaded", new Class[] {});
    Object abilities = field(mythics, "abilities"), protection = field(mythics, "protection");
    var listener =
        new org.bukkit.event.Listener() {
          boolean cancel;
          boolean cancelExplosion;
          int hits;

          @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.LOWEST)
          public void cancel(org.bukkit.event.entity.EntityDamageEvent event) {
            if (cancel && event.getEntity().equals(victim)) event.setCancelled(true);
          }

          @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
          public void record(org.bukkit.event.entity.EntityDamageEvent event) {
            if (event.getEntity().equals(victim)) hits++;
          }

          @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.LOWEST)
          public void explosion(org.bukkit.event.entity.EntityExplodeEvent event) {
            if (cancelExplosion && event.getEntity() instanceof WitherSkull)
              event.setCancelled(true);
          }
        };
    getServer().getPluginManager().registerEvents(listener, this);
    var attackTicker =
        net.minecraft.world.entity.LivingEntity.class.getDeclaredField("attackStrengthTicker");
    attackTicker.setAccessible(true);
    try {
      chargeReleaseAndTelegraphs(caster, target);
      for (MythicType type :
          List.of(
              MythicType.BLAZING, MythicType.WITHERED, MythicType.SERAPH, MythicType.NEPHILIM)) {
        for (boolean mace : new boolean[] {false, true}) {
          purge(MythicType.BLAZING);
          purge(MythicType.SERAPH);
          for (var effect : victim.getActivePotionEffects())
            victim.removePotionEffect(effect.getType());
          victim.getInventory().clear();
          owner.getInventory().clear();
          grant(victim, type);
          var heart =
              (StateStore.Artifact) call(protection, "bound", new Class[] {Player.class}, victim);
          victim.getInventory().setChestplate(new ItemStack(Material.DIAMOND_CHESTPLATE));
          target.setPos(.5, 99, 2.5);
          caster.setPos(.5, 99, .5);
          target.doTick();
          victim.setHealth(1);
          victim.setAbsorptionAmount(0);
          victim.setNoDamageTicks(0);
          victim.setVelocity(new org.bukkit.util.Vector());
          var weapon = new ItemStack(mace ? Material.MACE : Material.DIAMOND_SWORD);
          if (mace) weapon.addUnsafeEnchantment(org.bukkit.enchantments.Enchantment.WIND_BURST, 3);
          owner.getInventory().setItemInMainHand(weapon);
          caster.doTick();
          caster.setPos(.5, 99, .5);
          caster.setOnGround(!mace);
          caster.fallDistance = mace ? 12 : 0;
          attackTicker.setInt(caster, 100);
          owner.setVelocity(new org.bukkit.util.Vector());
          packets(caster);
          packets(target);
          listener.hits = 0;
          caster.attack(target);
          var event = victim.getLastDamageCause();
          require(
              event != null && !event.isCancelled() && event.getFinalDamage() == 0,
              "revival must leave a successful zero-health-damage hit " + type + "/" + mace);
          require(listener.hits == 1, "revival replayed damage " + type);
          require(
              !victim.isDead() && victim.getHealth() == (type.angel() ? 1 : 16),
              "revival health changed after attack " + type);
          require(
              !type.angel() || victim.getAbsorptionAmount() == 40,
              "revival absorption consumed " + type);
          require(armorWear(victim) > 0, "revival lost armor wear " + type);
          require(
              ((org.bukkit.inventory.meta.Damageable)
                          owner.getInventory().getItemInMainHand().getItemMeta())
                      .getDamage()
                  == 1,
              "revival lost weapon wear " + type);
          require(victim.getNoDamageTicks() > 0, "revival lost hurt cooldown " + type);
          var output = packets(caster);
          if (mace) {
            require(caster.fallDistance == 0, "mace revival failed fall-distance reset " + type);
            require(owner.getVelocity().getY() > 0, "Wind Burst failed on revival " + type);
          } else
            require(
                output.stream()
                    .noneMatch(
                        packet ->
                            packet
                                    instanceof
                                    net.minecraft.network.protocol.game.ClientboundSoundPacket sound
                                && sound
                                    .getSound()
                                    .value()
                                    .location()
                                    .toString()
                                    .equals("minecraft:entity.player.attack.nodamage")),
                "attacker received unsuccessful-hit feedback " + type);
          double health = victim.getHealth(),
              absorption = victim.getAbsorptionAmount(),
              deficit = heart.healthDeficit;
          int charges = heart.charges;
          attackTicker.setInt(caster, 100);
          caster.attack(target);
          require(
              victim.getHealth() == health
                  && victim.getAbsorptionAmount() == absorption
                  && heart.healthDeficit == deficit
                  && heart.charges == charges,
              "immediate repeat hit bypassed cooldown " + type);

          // A protected hit must neither revive nor run the mace success callbacks.
          victim.setNoDamageTicks(0);
          victim.setHealth(1);
          victim.setAbsorptionAmount(0);
          for (var effect : victim.getActivePotionEffects())
            victim.removePotionEffect(effect.getType());
          if (type.angel()) {
            heart.charges = 1;
            heart.revivalTicksRemaining = 0;
          }
          listener.cancel = true;
          caster.fallDistance = mace ? 12 : 0;
          attackTicker.setInt(caster, 100);
          caster.attack(target);
          listener.cancel = false;
          require(
              victim.getHealth() == 1
                  && heart.healthDeficit == deficit
                  && (!type.angel() || heart.charges == 1),
              "cancelled hit consumed revival " + type);
          if (mace) require(caster.fallDistance == 12, "cancelled mace hit reset fall distance");
        }
      }
      purge(MythicType.BLAZING);
      purge(MythicType.SERAPH);
      Object angels = field(mythics, "angels");
      Settings settings = (Settings) field(mythics, "settings");
      victim.setGameMode(GameMode.CREATIVE);
      var terrain =
          settings.specs(MythicType.BLAZING).stream()
              .filter(s -> s.key().equals("terrain"))
              .findFirst()
              .orElseThrow();
      double oldTerrain = settings.value(MythicType.BLAZING, "terrain");
      try {
        for (int mode = 0; mode < 5; mode++) {
          settings.set(MythicType.BLAZING, terrain, mode == 4 ? 1 : 0);
          var skull = world.spawn(new Location(world, .5, 99, 7.5), WitherSkull.class);
          skull.setShooter(owner);
          skull.setCharged(mode != 1);
          if (mode != 0)
            skull
                .getPersistentDataContainer()
                .set(
                    new NamespacedKey("mythicitems", "skull"),
                    PersistentDataType.STRING,
                    owner.getUniqueId().toString());
          listener.cancelExplosion = mode == 2;
          packets(caster);
          packets(target);
          var nativeSkull = ((org.bukkit.craftbukkit.entity.CraftWitherSkull) skull).getHandle();
          var hit =
              net.minecraft.world.entity.projectile.hurtingprojectile.WitherSkull.class
                  .getDeclaredMethod("onHit", net.minecraft.world.phys.HitResult.class);
          hit.setAccessible(true);
          hit.invoke(
              nativeSkull,
              new net.minecraft.world.phys.BlockHitResult(
                  new net.minecraft.world.phys.Vec3(.5, 99, 7.5),
                  net.minecraft.core.Direction.UP,
                  new net.minecraft.core.BlockPos(0, 98, 7),
                  false));
          require(
              soundCount(packets(target), "minecraft:entity.firework_rocket.twinkle")
                  == (mode >= 3 ? 1 : 0),
              "native skull twinkle condition " + mode);
          listener.cancelExplosion = false;
          skull.remove();
        }
      } finally {
        settings.set(MythicType.BLAZING, terrain, oldTerrain);
      }

      // Real blasts must use 3D distance, including targets above the caster.
      grant(owner, MythicType.SCULK);
      var artifact =
          (StateStore.Artifact) call(protection, "held", new Class[] {Player.class}, owner);
      artifact.xp = StateStore.xpAtLevel(settings.integer(MythicType.SCULK, "cap"));
      caster.setPos(.5, 99, .5);
      owner.setVelocity(new org.bukkit.util.Vector());
      begin(owner, false);
      Object charge = ((Map<?, ?>) field(abilities, "charges")).get(owner.getUniqueId());
      double cap = settings.value(MythicType.SCULK, "max-spend");
      double spent = Math.min(cap, StateStore.levelAtXp(artifact.xp));
      set(charge, "windupRemaining", 0L);
      set(charge, "work", Math.ceil(spent * 20 / settings.value(MythicType.SCULK, "charge-rate")));
      double minRadius = settings.value(MythicType.SCULK, "radius-min");
      double maxRadius = settings.value(MythicType.SCULK, "radius-max");
      double radius = minRadius + (maxRadius - minRadius) * spent / cap;
      double damage =
          settings.value(MythicType.SCULK, "base-damage")
              + settings.value(MythicType.SCULK, "damage-per-level")
                  * spent;
      var cows = new ArrayList<Cow>();
      try {
        for (double distance : new double[] {0, radius / 2, radius - .0001, radius + 1}) {
          var cow =
              world.spawn(
                  owner
                      .getLocation()
                      .add(
                          distance > radius / 2 ? distance : 0,
                          distance <= radius / 2 ? distance : 0,
                          0),
                  Cow.class);
          cow.setAI(false);
          cow.getAttribute(Attribute.MAX_HEALTH).setBaseValue(1000);
          cow.setHealth(1000);
          cows.add(cow);
        }
        call(abilities, "blast", new Class[] {Player.class, charge.getClass()}, owner, charge);
        double[] factors = {1, .625, .25, 0};
        for (int i = 0; i < cows.size(); i++)
          require(
              Math.abs(cows.get(i).getHealth() - (1000 - damage * factors[i])) < .01,
              "native Sonorous 3D falloff "
                  + i
                  + ": health="
                  + cows.get(i).getHealth()
                  + ", expected="
                  + (1000 - damage * factors[i]));
      } finally {
        for (var cow : cows) cow.remove();
        cows.clear();
        call(abilities, "cancelCharge", new Class[] {Player.class}, owner);
        owner.clearActiveItem();
        purge(MythicType.SCULK);
      }

      grant(owner, MythicType.SERAPH);
      artifact = (StateStore.Artifact) call(protection, "bound", new Class[] {Player.class}, owner);
      artifact.holyPower = 100;
      target.setPos(.5, 99, 3.5);
      var offsets =
          new double[][] {{0, 0}, {5, 0}, {0, 16}, {0, 31.9999}, {0, -8}, {9, 31.9999}, {0, 33}};
      double[] factors = {1, .625, .625, .25, .25, .08125, 0};
      try {
        for (var offset : offsets) {
          var cow = world.spawn(new Location(world, .5 + offset[0], 99 + offset[1], .5), Cow.class);
          cow.setAI(false);
          cow.getAttribute(Attribute.MAX_HEALTH).setBaseValue(1000);
          cow.setHealth(1000);
          cows.add(cow);
        }
        packets(target);
        require(
            (boolean)
                call(
                    angels,
                    "sword",
                    new Class[] {Player.class, StateStore.Artifact.class},
                    owner,
                    artifact),
            "balance Judgment launch");
        mythics.states().gameTick += 10;
        call(angels, "tickJudgments", new Class[] {});
        require(
            soundCount(packets(target), "minecraft:item.trident.thunder") == 1,
            "Judgment landing thunder once");
        call(angels, "tickJudgments", new Class[] {});
        require(
            soundCount(packets(target), "minecraft:item.trident.thunder") == 0,
            "Judgment thunder repeated");
        for (int i = 0; i < offsets.length; i++)
          require(
              Math.abs(
                      cows.get(i).getHealth()
                          - (1000 - settings.value(MythicType.SERAPH, "sword-damage") * factors[i]))
                  < .01,
              "native Judgment falloff " + i);
      } finally {
        for (var cow : cows) cow.remove();
        cows.clear();
        purge(MythicType.SERAPH);
      }

      grant(owner, MythicType.DIAL);
      for (var effect : victim.getActivePotionEffects())
        victim.removePotionEffect(effect.getType());
      victim.setGameMode(GameMode.SURVIVAL);
      victim.setHealth(20);
      caster.setPos(.5, 99, .5);
      caster.setYRot(0);
      caster.setYHeadRot(0);
      caster.setXRot(0);
      // Match body center to caster eye height so angular tolerance is purely horizontal.
      for (double distance : new double[] {5, 20}) {
        target.setPos(
            .5 + distance * Math.tan(Math.toRadians(5)),
            owner.getEyeLocation().getY() - .9,
            .5 + distance);
        target.setYRot(0);
        target.setYHeadRot(0);
        target.setXRot(0);
        require(
            call(
                    abilities,
                    "look",
                    new Class[] {Player.class, double.class, boolean.class},
                    owner,
                    settings.value(MythicType.DIAL, "range"),
                    false)
                == victim,
            "native Dial cone selection "
                + distance
                + ": eye="
                + owner.getEyeLocation()
                + ", target="
                + victim.getBoundingBox()
                + ", players="
                + world.getPlayers().size());
        call(abilities, "passives", new Class[] {Player.class}, owner);
        var bonus =
            owner
                .getAttribute(Attribute.MOVEMENT_SPEED)
                .getModifier(new NamespacedKey("mythicitems", "pale_speed"));
        require(
            bonus != null && bonus.getAmount() == settings.value(MythicType.DIAL, "speed"),
            "Dial angular speed bonus "
                + distance
                + ": permission="
                + owner.hasPermission("mythicitems.use")
                + ", passive="
                + settings.passive(MythicType.DIAL)
                + ", inventory="
                + call(protection, "inventory", new Class[] {Player.class}, owner));
        target.setYRot(180);
        target.setYHeadRot(180);
        call(abilities, "passives", new Class[] {Player.class}, owner);
        require(
            owner
                    .getAttribute(Attribute.MOVEMENT_SPEED)
                    .getModifier(new NamespacedKey("mythicitems", "pale_speed"))
                == null,
            "Dial ignored facing target");
      }
      target.setYRot(0);
      target.setYHeadRot(0);
      for (int x = -1; x <= 3; x++)
        for (int y = 99; y <= 102; y++) world.getBlockAt(x, y, 10).setType(Material.STONE, false);
      call(abilities, "passives", new Class[] {Player.class}, owner);
      require(
          owner
                  .getAttribute(Attribute.MOVEMENT_SPEED)
                  .getModifier(new NamespacedKey("mythicitems", "pale_speed"))
              == null,
          "Dial speed through wall");
      for (int x = -1; x <= 3; x++)
        for (int y = 99; y <= 102; y++) world.getBlockAt(x, y, 10).setType(Material.AIR, false);
      getLogger()
          .info(
              "NATIVE PASS abilitybalance: four-heart melee/mace hit success, Wind Burst, fall"
                  + " reset, armor/weapon wear, hurt cooldown, health/absorption, cancellation,"
                  + " charging stop/resume packets, skull twinkle, Sonorous/Judgment falloff,"
                  + " landing thunder, and Dial angle/orientation/occlusion");
    } finally {
      org.bukkit.event.HandlerList.unregisterAll(listener);
      for (var type :
          List.of(
              MythicType.GUARDIAN,
              MythicType.SCULK,
              MythicType.DIAL,
              MythicType.BLAZING,
              MythicType.SERAPH)) purge(type);
      clearFakes();
      world.setPVP(pvp);
    }
  }

  private void zephyrChecks() throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    World world = getServer().getWorlds().getFirst();
    world.setPVP(true);
    Object abilities = field(mythics, "abilities"), soul = field(abilities, "zephyr");
    var caster = fake("ZephyrCaster", world, .5, 99, .5);
    var victimHandle = fake("ZephyrVictim", world, 2.5, 99, .5);
    Player owner = caster.getBukkitEntity(), victim = victimHandle.getBukkitEntity();
    call(caster.connection, "markClientLoaded", new Class[] {});
    call(victimHandle.connection, "markClientLoaded", new Class[] {});
    owner.addAttachment(this, "mythicitems.use", true);
    var observe =
        new org.bukkit.event.Listener() {
          int hits;
          boolean cancel;

          @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.HIGH)
          public void damage(org.bukkit.event.entity.EntityDamageByEntityEvent e) {
            if (e.getDamager().equals(owner) && e.getEntity().equals(victim)) {
              hits++;
              if (cancel) e.setCancelled(true);
            }
          }
        };
    getServer().getPluginManager().registerEvents(observe, this);
    try {
      for (int x = -5; x <= 8; x++)
        for (int z = -5; z <= 5; z++) {
          world.getBlockAt(x, 98, z).setType(Material.STONE);
          for (int y = 99; y <= 103; y++) world.getBlockAt(x, y, z).setType(Material.AIR);
        }
      grant(owner, MythicType.ZEPHYR);
      var artifact =
          (StateStore.Artifact)
              call(field(mythics, "protection"), "inventory", new Class[] {Player.class}, owner);
      for (boolean sneak : new boolean[] {false, true}) {
        begin(owner, sneak);
        String key = sneak ? "lacerate" : "bounce";
        int chargeTicks = sneak ? 30 : 20;
        for (int i = 1; i <= chargeTicks; i++) {
          mythics.states().gameTick++;
          call(abilities, "tick", new Class[] {});
          require(artifact.cooldowns.containsKey(key) == (i == chargeTicks), "exact native charge boundary " + key);
        }
        require(artifact.cooldowns.get(key) - mythics.states().gameTick == (sneak ? 2400 : 800),
            "native independent cooldown " + key);
        call(soul, "clear", new Class[] {});
      }
      observe.hits = 0;
      Settings zephyrSettings = (Settings) field(mythics, "settings");
      int hitCount = zephyrSettings.integer(MythicType.ZEPHYR, "lacerate-hits");
      int lacerateTicks = hitCount * (int) Math.max(1, Math.round(20 * zephyrSettings.value(MythicType.ZEPHYR, "lacerate-interval")));
      victim.getAttribute(Attribute.MAX_HEALTH).setBaseValue(200);
      victim.setHealth(200);
      victim
          .getInventory()
          .setArmorContents(
              new ItemStack[] {
                new ItemStack(Material.DIAMOND_BOOTS), new ItemStack(Material.DIAMOND_LEGGINGS),
                new ItemStack(Material.DIAMOND_CHESTPLATE), new ItemStack(Material.DIAMOND_HELMET)
              });
      victimHandle.doTick();
      victim.setNoDamageTicks(20);
      require(
          (boolean)
              call(
                  soul,
                  "start",
                  new Class[] {Player.class, StateStore.Artifact.class, boolean.class},
                  owner,
                  artifact,
                  true),
          "Lacerate starts");
      for (int i = 1; i < lacerateTicks; i++) {
        mythics.states().gameTick++;
        call(soul, "tick", new Class[] {});
      }
      require(observe.hits == hitCount, "configured native hits through hurt cooldown: " + observe.hits);
      require(
          victim.getHealth() > 200 - hitCount * zephyrSettings.value(MythicType.ZEPHYR, "lacerate-damage")
              && victim.getHealth() < 200 && armorWear(victim) > 0,
          "normal armor mitigation and wear: " + victim.getHealth());
      var move =
          new org.bukkit.event.player.PlayerMoveEvent(
              victim, victim.getLocation(), victim.getLocation().add(3, 0, 0));
      getServer().getPluginManager().callEvent(move);
      require(move.isCancelled() && move.getFrom().distanceSquared(victim.getLocation()) < .001, "native movement lock");
      var kb =
          new io.papermc.paper.event.entity.EntityKnockbackEvent(
              victim,
              io.papermc.paper.event.entity.EntityKnockbackEvent.Cause.ENTITY_ATTACK,
              new org.bukkit.util.Vector(1, 1, 1));
      getServer().getPluginManager().callEvent(kb);
      require(kb.isCancelled(), "native knockback suppressed");
      mythics.states().gameTick++;
      call(soul, "tick", new Class[] {});
      require(victim.getVelocity().getY() == 1.2, "final launch");
      require(
          victim.getPotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS).getAmplifier() == 3,
          "Slowness IV finisher");
      victim.removePotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS);
      observe.cancel = true;
      double health = victim.getHealth();
      call(
          soul,
          "start",
          new Class[] {Player.class, StateStore.Artifact.class, boolean.class},
          owner,
          artifact,
          true);
      for (int i = 0; i < lacerateTicks; i++) {
        mythics.states().gameTick++;
        call(soul, "tick", new Class[] {});
      }
      require(
          victim.getHealth() == health
              && !victim.hasPotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS),
          "cancelled hits do not damage or finish");
      observe.cancel = false;
      victimHandle.setPos(2.5, 99, .5);
      caster.setOnGround(true);
      owner.setRotation(-90, 0);
      call(
          soul,
          "start",
          new Class[] {Player.class, StateStore.Artifact.class, boolean.class},
          owner,
          artifact,
          false);
      for (int i = 0; i < 4; i++) {
        caster.move(
            net.minecraft.world.entity.MoverType.SELF, new net.minecraft.world.phys.Vec3(.1, 1, 0));
        caster.setOnGround(false);
        mythics.states().gameTick++;
        call(soul, "tick", new Class[] {});
        caster.move(
            net.minecraft.world.entity.MoverType.SELF, new net.minecraft.world.phys.Vec3(0, -2, 0));
        require(caster.onGround(), "native collision detects landing");
        mythics.states().gameTick++;
        call(soul, "tick", new Class[] {});
        require(
            (boolean) call(soul, "busy", new Class[] {Player.class}, owner) == (i < 3),
            "three native rebounds, landing " + i);
      }
      require(
          (boolean) call(soul, "windLocked", new Class[] {Player.class}, victim),
          "landing wind lockout");
      var use =
          new org.bukkit.event.player.PlayerInteractEvent(
              victim,
              org.bukkit.event.block.Action.RIGHT_CLICK_AIR,
              new ItemStack(Material.WIND_CHARGE),
              null,
              org.bukkit.block.BlockFace.SELF,
              EquipmentSlot.HAND);
      getServer().getPluginManager().callEvent(use);
      require(
          use.useItemInHand() == org.bukkit.event.Event.Result.DENY,
          "wind use blocked before consumption");
      call(soul, "clear", new Class[] {});
      victimHandle.setPos(5.5, 99, .5);
      owner.setVelocity(new org.bukkit.util.Vector());
      var plain = world.spawn(owner.getLocation().add(.5, 0, 0), WindCharge.class);
      plain.setShooter(owner);
      plain.explode();
      double baseline = owner.getVelocity().length();
      plain.remove();
      owner.setVelocity(new org.bukkit.util.Vector());
      var boosted = world.spawn(owner.getLocation().add(.5, 0, 0), WindCharge.class);
      boosted.setShooter(owner);
      getServer()
          .getPluginManager()
          .callEvent(new org.bukkit.event.entity.ProjectileLaunchEvent(boosted));
      boosted.explode();
      require(
          baseline > 0 && Math.abs(owner.getVelocity().length() / baseline - 1.5) < .001,
          "actual wind explosion self impulse scales 1.5x: "
              + baseline
              + " -> "
              + owner.getVelocity());
      boosted.remove();
      var packets = packets(caster);
      require(
          packets.stream()
              .anyMatch(
                  p ->
                      p
                          instanceof
                          net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket),
          "observer-visible particle packets");
      require(
          packets.stream()
              .anyMatch(
                  p -> p instanceof net.minecraft.network.protocol.game.ClientboundSoundPacket),
          "observer-audible sound packets");
      getLogger()
          .info(
              "NATIVE PASS zephyr: configured mitigated pulses, cancellation, lock/launch, collision"
                  + " rebounds, wind lockout and 1.5x vanilla impulse");
    } finally {
      org.bukkit.event.HandlerList.unregisterAll(observe);
      call(soul, "clear", new Class[] {});
      clearFakes();
    }
  }

  private void angelArmorChecks() throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    World world = getServer().getWorlds().getFirst();
    world.setPVP(true);
    var caster = fake("ArmorCaster", world, .5, 99, .5);
    var handle = fake("ArmorVictim", world, .5, 99, 3.5);
    Player owner = caster.getBukkitEntity(), victim = handle.getBukkitEntity();
    call(caster.connection, "markClientLoaded", new Class[] {});
    call(handle.connection, "markClientLoaded", new Class[] {});
    Object bridge = field(mythics, "nativeBridge");
    var observe = new org.bukkit.event.Listener() {
      boolean cancelHit, cancelWear, cancelPlace, cancelIgnite;
      int breaks, attempted;
      @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.LOWEST)
      public void hit(org.bukkit.event.entity.EntityDamageEvent event) {
        if (cancelHit && event.getEntity().equals(victim)) event.setCancelled(true);
      }
      @org.bukkit.event.EventHandler
      public void wear(org.bukkit.event.player.PlayerItemDamageEvent event) {
        if (!event.getPlayer().equals(victim)) return;
        attempted += event.getOriginalDamage();
        if (cancelWear) event.setCancelled(true);
      }
      @org.bukkit.event.EventHandler
      public void place(org.bukkit.event.block.BlockPlaceEvent event) {
        if (cancelPlace && event.getPlayer().equals(victim)) event.setCancelled(true);
      }
      @org.bukkit.event.EventHandler
      public void ignite(org.bukkit.event.block.BlockIgniteEvent event) {
        if (cancelIgnite && victim.equals(event.getPlayer())) event.setCancelled(true);
      }
      @org.bukkit.event.EventHandler
      public void broken(org.bukkit.event.player.PlayerItemBreakEvent event) {
        if (event.getPlayer().equals(victim)) breaks++;
      }
    };
    getServer().getPluginManager().registerEvents(observe, this);
    try {
      double normalHealth = 0;
      for (String mode : List.of("normal", "double", "cancelHit", "cancelWear", "unbreakable", "unbreaking", "break")) {
        var chest = new ItemStack(Material.DIAMOND_CHESTPLATE);
        if (mode.equals("unbreakable")) chest.editMeta(meta -> meta.setUnbreakable(true));
        if (mode.equals("unbreaking")) chest.addUnsafeEnchantment(org.bukkit.enchantments.Enchantment.UNBREAKING, 3);
        if (mode.equals("break")) chest.editMeta(meta -> ((org.bukkit.inventory.meta.Damageable) meta).setDamage(527));
        victim.getInventory().setArmorContents(new ItemStack[4]);
        victim.getInventory().setChestplate(chest);
        handle.doTick();
        victim.setHealth(20);
        victim.setAbsorptionAmount(0);
        victim.setNoDamageTicks(0);
        observe.cancelHit = mode.equals("cancelHit");
        observe.cancelWear = mode.equals("cancelWear");
        observe.attempted = 0;
        call(bridge, "guardianDamage", new Class[] {Player.class, LivingEntity.class, double.class, int.class},
            owner, victim, 10d, mode.equals("normal") ? 1 : 2);
        if (mode.equals("normal")) {
          require(armorWear(victim) == 2, "normal wear");
          normalHealth = victim.getHealth();
        } else if (mode.equals("double")) {
          require(armorWear(victim) == 4, "double wear");
          require(victim.getHealth() == normalHealth, "bonus wear changed health damage");
        } else if (mode.equals("cancelHit") || mode.equals("cancelWear") || mode.equals("unbreakable")) {
          require(armorWear(victim) == 0, "wear protection " + mode);
          if (mode.equals("cancelHit")) require(victim.getHealth() == 20, "cancelled health damage");
        } else if (mode.equals("unbreaking")) {
          require(observe.attempted == 4 && armorWear(victim) <= 4, "Unbreaking native processing");
        } else require(observe.breaks == 1 && (victim.getInventory().getChestplate() == null || victim.getInventory().getChestplate().getType().isAir()), "single native break: events=" + observe.breaks + " chest=" + victim.getInventory().getChestplate());
      }
      for (var type : List.of(MythicType.SERAPH, MythicType.NEPHILIM)) {
        purge(MythicType.SERAPH);
        grant(victim, type);
        for (int x = -3; x <= 3; x++)
          for (int z = 0; z <= 6; z++) {
            world.getBlockAt(x, 98, z).setType(Material.STONE);
            world.getBlockAt(x, 99, z).setType(Material.AIR);
          }
        victim.getInventory().setChestplate(new ItemStack(Material.DIAMOND_CHESTPLATE));
        handle.doTick();
        handle.setPos(.5, 99, 3.5);
        victim.setVelocity(new org.bukkit.util.Vector());
        victim.setHealth(1);
        victim.setAbsorptionAmount(0);
        victim.setNoDamageTicks(0);
        call(bridge, "guardianDamage", new Class[] {Player.class, LivingEntity.class, double.class, int.class}, owner, victim, 50d, 2);
        require(!victim.isDead() && victim.getHealth() == 1 && armorWear(victim) == 24, "revival double wear " + type);
        int fireCount = 0;
        for (int x = -3; x <= 3; x++)
          for (int z = 0; z <= 6; z++)
            if (world.getBlockAt(x, 99, z).getType() == Material.FIRE) fireCount++;
        require(fireCount == 29, "revival holy-fire footprint " + type + ": " + fireCount);
      }
      Object angels = field(mythics, "angels"), protection = field(mythics, "protection");
      call(angels, "clear", new Class[] {Player.class}, victim);
      var heart = (StateStore.Artifact) call(protection, "bound", new Class[] {Player.class}, victim);
      handle.setPos(.5, 99, 3.5);
      for (int x = -3; x <= 3; x++)
        for (int z = 0; z <= 6; z++)
          for (int y = 95; y <= 99; y++) world.getBlockAt(x, y, z).setType(Material.AIR);
      world.getBlockAt(1, 96, 3).setType(Material.STONE);
      world.getBlockAt(-1, 98, 3).setType(Material.STONE);
      world.getBlockAt(0, 98, 4).setType(Material.STONE);
      world.getBlockAt(0, 99, 4).setType(Material.WATER);
      var flames = (List<?>) field(angels, "flames");
      heart.charges = 1;
      heart.revivalTicksRemaining = 0;
      var cancelled = new org.bukkit.event.entity.EntityDamageEvent(victim, org.bukkit.event.entity.EntityDamageEvent.DamageCause.CUSTOM, 100);
      cancelled.setCancelled(true);
      call(angels, "revival", new Class[] {org.bukkit.event.entity.EntityDamageEvent.class}, cancelled);
      require(heart.charges == 1 && flames.isEmpty(), "cancelled revival created fire");
      victim.setHealth(20);
      call(angels, "revival", new Class[] {org.bukkit.event.entity.EntityDamageEvent.class},
          new org.bukkit.event.entity.EntityDamageEvent(victim, org.bukkit.event.entity.EntityDamageEvent.DamageCause.CUSTOM, 1));
      require(heart.charges == 1 && flames.isEmpty(), "nonfatal hit created fire");
      for (String mode : List.of("ignite", "place", "success")) {
        heart.charges = 1;
        heart.revivalTicksRemaining = 0;
        observe.cancelIgnite = mode.equals("ignite");
        observe.cancelPlace = mode.equals("place");
        call(angels, "revival", new Class[] {org.bukkit.event.entity.EntityDamageEvent.class},
            new org.bukkit.event.entity.EntityDamageEvent(victim, org.bukkit.event.entity.EntityDamageEvent.DamageCause.CUSTOM, 100));
        require(flames.size() == (mode.equals("success") ? 2 : 0), "floor protection " + mode);
      }
      require(world.getBlockAt(1, 97, 3).getType() == Material.FIRE, "lower floor missed");
      require(world.getBlockAt(0, 99, 4).getType() == Material.WATER, "liquid replaced");
      call(angels, "revival", new Class[] {org.bukkit.event.entity.EntityDamageEvent.class},
          new org.bukkit.event.entity.EntityDamageEvent(victim, org.bukkit.event.entity.EntityDamageEvent.DamageCause.CUSTOM, 100));
      require(flames.size() == 2, "exhausted revival duplicated fire");
      mythics.states().gameTick++;
      call(angels, "tickFlames", new Class[] {});
      require(flames.size() == 2 && world.getBlockAt(-1, 99, 3).getType() == Material.FIRE,
          "Nephilim rebirth fire vanished on the next tick");
      var settings = (Settings) field(mythics, "settings");
      long fireTicks = Math.round(settings.value(MythicType.SERAPH, "fire-time") * 20);
      mythics.states().gameTick += fireTicks - 2;
      call(angels, "tickFlames", new Class[] {});
      require(flames.size() == 2, "Nephilim rebirth fire expired early");
      world.getBlockAt(1, 97, 3).setType(Material.DIAMOND_BLOCK);
      mythics.states().gameTick++;
      call(angels, "tickFlames", new Class[] {});
      require(flames.isEmpty() && world.getBlockAt(-1, 99, 3).getType() == Material.AIR
          && world.getBlockAt(1, 97, 3).getType() == Material.DIAMOND_BLOCK, "expiration/changed block cleanup");
      getLogger().info("NATIVE PASS angelarmor: double wear, unchanged health, cancellations, Unbreaking, unbreakable, break events and both angel revivals");
    } finally {
      org.bukkit.event.HandlerList.unregisterAll(observe);
      purge(MythicType.SERAPH);
      clearFakes();
    }
  }

  private void combatChecks() throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    World world = getServer().getWorlds().getFirst();
    world.setPVP(true);
    Object bridge = field(mythics, "nativeBridge"), protection = field(mythics, "protection");
    var caster = fake("CombatCaster", world, .5, 99, .5);
    var victimHandle = fake("CombatVictim", world, .5, 99, 3.5);
    Player owner = caster.getBukkitEntity(), victim = victimHandle.getBukkitEntity();
    call(caster.connection, "markClientLoaded", new Class[] {});
    call(victimHandle.connection, "markClientLoaded", new Class[] {});
    var cancel =
        new org.bukkit.event.Listener() {
          boolean enabled;

          @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.LOWEST)
          public void hit(org.bukkit.event.entity.EntityDamageEvent event) {
            if (enabled && event.getEntity().equals(victim)) event.setCancelled(true);
          }
        };
    getServer().getPluginManager().registerEvents(cancel, this);
    try {
      for (String kind : List.of("guardianDamage", "magicPulse", "trueDamage")) {
        for (int protectionLevel : new int[] {0, 4}) {
          var armor =
              new ItemStack[] {
                new ItemStack(Material.DIAMOND_BOOTS),
                new ItemStack(Material.DIAMOND_LEGGINGS),
                new ItemStack(Material.DIAMOND_CHESTPLATE),
                new ItemStack(Material.DIAMOND_HELMET)
              };
          if (protectionLevel > 0)
            for (var piece : armor)
              piece.addUnsafeEnchantment(
                  org.bukkit.enchantments.Enchantment.PROTECTION, protectionLevel);
          victim.getInventory().setArmorContents(armor);
          victimHandle.doTick();
          victim.setHealth(20);
          victim.setNoDamageTicks(0);
          victim.setAbsorptionAmount(0);
          call(
              bridge,
              kind,
              new Class[] {Player.class, LivingEntity.class, double.class},
              owner,
              victim,
              10d);
          double damage = 20 - victim.getHealth();
          if (kind.equals("guardianDamage"))
            require(
                damage > 0 && damage < 10 && armorWear(victim) > 0,
                "normal damage must mitigate/wear armor: damage="
                    + damage
                    + " wear="
                    + armorWear(victim));
          else if (kind.equals("magicPulse"))
            require(
                armorWear(victim) == 0
                    && (protectionLevel == 0 ? damage == 10 : damage > 0 && damage < 10),
                "magic must bypass armor/wear but respect Protection: " + damage);
          else require(damage == 10 && armorWear(victim) == 0, "true damage mitigation/wear");
          victim.setHealth(20);
          victim.setNoDamageTicks(0);
          victim.addPotionEffect(
              new org.bukkit.potion.PotionEffect(
                  org.bukkit.potion.PotionEffectType.RESISTANCE, 100, 4));
          call(
              bridge,
              kind,
              new Class[] {Player.class, LivingEntity.class, double.class},
              owner,
              victim,
              10d);
          require(
              victim.getHealth() == (kind.equals("trueDamage") ? 10 : 20),
              "Resistance category " + kind);
          victim.removePotionEffect(org.bukkit.potion.PotionEffectType.RESISTANCE);
          victim.setHealth(20);
          victim.setNoDamageTicks(0);
          victim.addPotionEffect(
              new org.bukkit.potion.PotionEffect(
                  org.bukkit.potion.PotionEffectType.ABSORPTION, 100, 1));
          victim.setAbsorptionAmount(8);
          call(
              bridge,
              kind,
              new Class[] {Player.class, LivingEntity.class, double.class},
              owner,
              victim,
              4d);
          require(
              kind.equals("trueDamage")
                  ? victim.getHealth() == 16 && victim.getAbsorptionAmount() == 8
                  : victim.getHealth() == 20 && victim.getAbsorptionAmount() < 8,
              "absorption category " + kind);
          victim.setHealth(20);
          victim.setNoDamageTicks(0);
          victim.removePotionEffect(org.bukkit.potion.PotionEffectType.ABSORPTION);
          victim.setAbsorptionAmount(0);
          cancel.enabled = true;
          int beforeWear = armorWear(victim);
          call(
              bridge,
              kind,
              new Class[] {Player.class, LivingEntity.class, double.class},
              owner,
              victim,
              10d);
          require(
              victim.getHealth() == 20 && armorWear(victim) == beforeWear,
              "cancelled damage modified health/armor " + kind);
          cancel.enabled = false;
        }
      }
      for (MythicType type :
          List.of(
              MythicType.BLAZING, MythicType.WITHERED, MythicType.SERAPH, MythicType.NEPHILIM)) {
        purge(MythicType.BLAZING);
        purge(MythicType.SERAPH);
        grant(victim, type);
        victim.getInventory().setChestplate(new ItemStack(Material.DIAMOND_CHESTPLATE));
        victim.setAbsorptionAmount(0);
        victim.setHealth(1);
        victim.setNoDamageTicks(0);
        victim.removePotionEffect(org.bukkit.potion.PotionEffectType.RESISTANCE);
        call(bridge, "tick", new Class[] {});
        packets(victimHandle);
        packets(caster);
        call(
            bridge,
            "guardianDamage",
            new Class[] {Player.class, LivingEntity.class, double.class},
            owner,
            victim,
            50d);
        require(
            !victim.isDead() && victim.getHealth() > 0 && armorWear(victim) > 0,
            "revival lost native armor wear " + type);
        var output = flattenPackets(packets(victimHandle));
        require(
            output.stream()
                .anyMatch(
                    packet ->
                        packet
                                instanceof
                                net.minecraft.network.protocol.game.ClientboundDamageEventPacket),
            "native revival damage packet absent " + type);
        if (type == MythicType.BLAZING || type == MythicType.WITHERED)
          assertNativeHurt(output,
              (net.minecraft.network.protocol.game.ClientboundDamageEventPacket) output.stream()
                  .filter(p -> p instanceof net.minecraft.network.protocol.game.ClientboundDamageEventPacket)
                  .findFirst().orElseThrow(), true);
        else
          // Vanilla plays the victim's hurt sound from this damage packet; Player.playSound
          // deliberately excludes the victim. These fake clients do not run the client renderer.
          require(
              output.stream()
                  .anyMatch(
                      packet ->
                          packet
                              instanceof
                              net.minecraft.network.protocol.game.ClientboundDamageEventPacket),
              "angel revival client hurt/audio cue absent " + type);
        require(
            victim.getNoDamageTicks() > 0 && victim.getVelocity().lengthSquared() > 0,
            "revival hurt timing/knockback absent " + type);
      }
      purge(MythicType.BLAZING);
      purge(MythicType.SERAPH);
      grant(owner, MythicType.SERAPH);
      var heart =
          (StateStore.Artifact) call(protection, "bound", new Class[] {Player.class}, owner);
      Object angels = field(mythics, "angels");
      victimHandle.setPos(5.5, 129, .5);
      victim.setAbsorptionAmount(0);
      victim.setHealth(20);
      victim.setNoDamageTicks(0);
      victim.getInventory().setArmorContents(new ItemStack[4]);
      var targets =
          (Collection<?>)
              call(
                  angels,
                  "judgmentTargets",
                  new Class[] {Location.class, double.class},
                  owner.getLocation(),
                  10d);
      require(targets.contains(victim), "airborne target excluded from Judgment cylinder");
      victimHandle.setPos(5.5, 132, .5);
      require(
          !((Collection<?>)
                  call(
                      angels,
                      "judgmentTargets",
                      new Class[] {Location.class, double.class},
                      owner.getLocation(),
                      10d))
              .contains(victim),
          "Judgment exceeded vertical bound");
      org.bukkit.Input input =
          new org.bukkit.Input() {
            public boolean isSneak() {
              return true;
            }

            public boolean isSprint() {
              return false;
            }

            public boolean isJump() {
              return false;
            }

            public boolean isForward() {
              return false;
            }

            public boolean isBackward() {
              return false;
            }

            public boolean isLeft() {
              return false;
            }

            public boolean isRight() {
              return false;
            }
          };
      getServer()
          .getPluginManager()
          .callEvent(new org.bukkit.event.player.PlayerInputEvent(owner, input));
      require(
          (boolean) call(angels, "smiteSneaking", new Class[] {Player.class}, owner),
          "input not accepted before pose updates");
      getServer()
          .getPluginManager()
          .callEvent(new org.bukkit.event.player.PlayerToggleSneakEvent(owner, false));
      mythics.states().gameTick++;
      require(
          (boolean) call(angels, "smiteSneaking", new Class[] {Player.class}, owner),
          "sneak grace ended early");
      mythics.states().gameTick++;
      require(
          !(boolean) call(angels, "smiteSneaking", new Class[] {Player.class}, owner),
          "sneak grace did not expire");
      getLogger()
          .info(
              "NATIVE PASS combat: armor/magic/true mitigation, Protection, Resistance, absorption,"
                  + " cancellation, four-heart revival armor/flash/knockback, vertical Judgment,"
                  + " and sneak input/grace");
    } finally {
      org.bukkit.event.HandlerList.unregisterAll(cancel);
      purge(MythicType.BLAZING);
      purge(MythicType.SERAPH);
      clearFakes();
    }
  }

  private static UUID offlineHardcoreId(MythicType type) {
    return UUID.nameUUIDFromBytes(("hardcore-fixture-" + type.key).getBytes(StandardCharsets.UTF_8));
  }

  private static String hardcoreBearerName(MythicType type) {
    return type.angel() ? "HardcoreSeraph" : "HardcoreBlazing";
  }

  private static String hardcoreFollowerReason(MythicType type) {
    return "You failed to protect " + hardcoreBearerName(type) + ". Your season is over.";
  }

  private void checkOfflineHardcoreBan(MythicType type) {
    UUID id = offlineHardcoreId(type);
    var profile = getServer().createProfileExact(id, null);
    var ban = getServer().getBanList(BanListType.PROFILE).getBanEntry(profile);
    require(ban != null && ban.getExpiration() == null, "missing permanent offline ban for " + type);
    require(ban.getReason().equals(hardcoreFollowerReason(type)), "wrong offline ban reason");
    require(!mythics.states().bindings.containsKey(id), "offline follower still bound");
  }

  private void hardcoreChecks(CommandSender sender) throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    World world = getServer().getWorlds().getFirst();
    boolean keepInventory = world.getGameRuleValue(GameRule.KEEP_INVENTORY);
    var protection = field(mythics, "protection");
    var bans = getServer().getBanList(BanListType.PROFILE);
    Map<ServerPlayer, String> expectedKicks = new LinkedHashMap<>();
    world.setGameRule(GameRule.KEEP_INVENTORY, true);
    try {
      for (var type : List.of(MythicType.BLAZING, MythicType.SERAPH)) {
        purge(type);
        var bearerHandle = fake(hardcoreBearerName(type), world, 20, 99, 20);
        Player bearer = bearerHandle.getBukkitEntity();
        var followerHandle = fake(type.angel() ? "NephilimFixture" : "WitheredFixture", world, 24, 99, 20);
        call(bearerHandle.connection, "markClientLoaded", new Class[] {});
        call(followerHandle.connection, "markClientLoaded", new Class[] {});
        Player follower = followerHandle.getBukkitEntity();
        grant(bearer, type);
        var heart = mythics.states().artifacts.get(mythics.states().bindings.get(bearer.getUniqueId()));
        call(protection, "curse", new Class[] {Player.class, StateStore.Artifact.class}, follower, heart);
        var offline = mythics.states().create(type.childType());
        offline.parent = heart.id;
        offline.holder = offlineHardcoreId(type);
        bans.pardon(getServer().createProfileExact(offline.holder, null));
        mythics.states().bindings.put(offline.holder, offline.id);
        bearer.getInventory().setItemInMainHand(new ItemStack(Material.BREAD));
        bearer.setHealth(0);

        var bearerBan = bans.getBanEntry(bearer.getPlayerProfile());
        require(bearer.isDead() && bearerBan != null && bearerBan.getExpiration() == null,
            "bearer did not die and receive a permanent ban");
        String bearerReason = "You failed to prove yourself worthy.";
        require(bearerReason.equals(bearerBan.getReason()), "wrong bearer ban reason");
        require(Items.id(bearer.getInventory().getItemInOffHand()) == null, "heart survived keepInventory");
        require(bearer.getInventory().getItemInMainHand().getType() == Material.BREAD,
            "ordinary inventory did not survive keepInventory");
        require(!mythics.states().artifacts.containsKey(heart.id), "primary identity survived");
        var onlineBan = bans.getBanEntry(follower.getPlayerProfile());
        require(onlineBan != null && hardcoreFollowerReason(type).equals(onlineBan.getReason()),
            "missing or incorrect online follower ban");
        expectedKicks.put(bearerHandle, bearerReason);
        expectedKicks.put(followerHandle, onlineBan.getReason());
        checkOfflineHardcoreBan(type);
      }
    } catch (Exception | AssertionError ex) {
      clearFakes();
      throw ex;
    } finally {
      world.setGameRule(GameRule.KEEP_INVENTORY, keepInventory);
    }
    getServer().getScheduler().runTask(this, () -> {
      try {
        for (var expected : expectedKicks.entrySet())
          require(packets(expected.getKey()).stream().anyMatch(packet -> packet instanceof
              net.minecraft.network.protocol.common.ClientboundDisconnectPacket disconnect
              && disconnect.reason().getString().equals(expected.getValue())), "wrong kick message");
        sender.sendMessage("NATIVE PASS hardcore");
      } catch (AssertionError ex) {
        getLogger().log(java.util.logging.Level.SEVERE, "NATIVE FAIL hardcore", ex);
      } finally {
        for (var handle : expectedKicks.keySet()) bans.pardon(handle.getBukkitEntity().getPlayerProfile());
        try {
          clearFakes();
        } catch (Exception ex) {
          getLogger().log(java.util.logging.Level.SEVERE, "Could not clear Hardcore fixtures", ex);
        }
      }
    });
  }

  private void custodyPatchChecks() throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    World world = getServer().getWorlds().getFirst();
    for (int x = -2; x <= 2; x++)
      for (int z = -2; z <= 2; z++) {
        world.getBlockAt(x, 98, z).setType(Material.STONE, false);
        for (int y = 99; y < 130; y++) world.getBlockAt(x, y, z).setType(Material.AIR, false);
      }
    for (var type : MythicType.values()) if (!type.child()) purge(type);
    Object protection = field(mythics, "protection"),
        abilities = field(mythics, "abilities"),
        angels = field(mythics, "angels"),
        bridge = field(mythics, "nativeBridge");
    try {
      var handle = fake("CustodyPatch", world, .5, 99, .5);
      var followerHandle = fake("CustodyFollower", world, 3.5, 99, .5);
      call(handle.connection, "markClientLoaded", new Class[] {});
      call(followerHandle.connection, "markClientLoaded", new Class[] {});
      Player owner = handle.getBukkitEntity(), follower = followerHandle.getBukkitEntity();
      var first = mythics.states().create(MythicType.GUARDIAN);
      call(
          protection, "claim", new Class[] {Player.class, StateStore.Artifact.class}, owner, first);
      owner.getInventory().setItem(12, stack(first));
      var second = mythics.states().create(MythicType.SCULK);
      call(
          protection,
          "claim",
          new Class[] {Player.class, StateStore.Artifact.class},
          owner,
          second);
      owner.getInventory().setItem(0, stack(second));
      second.xp = 2000;
      call(protection, "tick", new Class[] {});
      require(
          call(protection, "inventory", new Class[] {Player.class}, owner) == first,
          "inventory slot order replaced acquisition priority");
      require(
          Arrays.stream(owner.getInventory().getContents()).filter(i -> Items.id(i) != null).count()
              == 2,
          "additional mythic ejected");
      var use =
          new org.bukkit.event.player.PlayerInteractEvent(
              owner,
              org.bukkit.event.block.Action.RIGHT_CLICK_AIR,
              owner.getInventory().getItemInMainHand(),
              null,
              org.bukkit.block.BlockFace.SELF,
              EquipmentSlot.HAND);
      call(abilities, "use", new Class[] {use.getClass()}, use);
      require(((Map<?, ?>) field(abilities, "charges")).isEmpty(), "dormant Sculk started charge");
      var xp = new org.bukkit.event.player.PlayerExpChangeEvent(owner, 25);
      call(abilities, "xp", new Class[] {xp.getClass()}, xp);
      require(xp.getAmount() == 25 && second.xp == 2000, "dormant Sculk banked XP");
      mythics.states().save();
      var saved = new StateStore(mythics.getDataFolder().toPath());
      require(
          saved.artifacts.get(first.id).acquisitionOrder
              < saved.artifacts.get(second.id).acquisitionOrder,
          "acquisition priority not persisted");
      owner.getInventory().setItem(0, stack(first));
      owner.getInventory().setItem(12, stack(second));
      var parent = mythics.states().create(MythicType.SERAPH);
      call(
          protection,
          "curse",
          new Class[] {Player.class, StateStore.Artifact.class},
          owner,
          parent);
      call(protection, "tick", new Class[] {});
      require(
          call(protection, "held", new Class[] {Player.class}, owner) == first,
          "Legendary child suppressed the main-hand mythic");
      require(
          Items.type(owner.getInventory().getItemInOffHand()) == MythicType.NEPHILIM,
          "Legendary child not bound");
      purge(MythicType.NEPHILIM);
      call(
          protection, "bind", new Class[] {Player.class, StateStore.Artifact.class}, owner, parent);
      call(
          protection,
          "curse",
          new Class[] {Player.class, StateStore.Artifact.class},
          follower,
          parent);
      var onlineChild =
          (StateStore.Artifact) call(protection, "bound", new Class[] {Player.class}, follower);
      var offlineChild = mythics.states().create(MythicType.NEPHILIM);
      offlineChild.parent = parent.id;
      offlineChild.holder = UUID.randomUUID();
      mythics.states().bindings.put(offlineChild.holder, offlineChild.id);
      purge(MythicType.SERAPH);
      require(
          !mythics.states().artifacts.containsKey(onlineChild.id)
              && !mythics.states().artifacts.containsKey(offlineChild.id)
              && !mythics.states().bindings.containsKey(offlineChild.holder),
          "parent recovery retained linked children");
      require(
          call(
                  protection,
                  "mayAcquire",
                  new Class[] {Player.class, MythicType.class},
                  follower,
                  MythicType.SERAPH)
              .equals(true),
          "freed child cannot acquire primary heart");
      for (var type : List.of(MythicType.GUARDIAN, MythicType.SCULK, MythicType.SERAPH))
        purge(type);
      owner.getInventory().clear();
      grant(owner, MythicType.SERAPH);
      var heart =
          (StateStore.Artifact) call(protection, "bound", new Class[] {Player.class}, owner);
      for (var material :
          List.of(
              Material.ENDER_PEARL,
              Material.WIND_CHARGE,
              Material.BOW,
              Material.CROSSBOW,
              Material.SHIELD,
              Material.COOKED_BEEF,
              Material.POTION,
              Material.FISHING_ROD,
              Material.GOAT_HORN,
              Material.FLINT_AND_STEEL,
              Material.STONE)) {
        owner.getInventory().setItemInMainHand(new ItemStack(material));
        require(
            call(bridge, "usableOnBlock", new Class[] {ItemStack.class}, new ItemStack(material))
                .equals(true),
            "native use classification missed " + material);
        var offhand =
            new org.bukkit.event.player.PlayerInteractEvent(
                owner,
                org.bukkit.event.block.Action.RIGHT_CLICK_AIR,
                owner.getInventory().getItemInOffHand(),
                null,
                org.bukkit.block.BlockFace.SELF,
                EquipmentSlot.OFF_HAND);
        call(abilities, "use", new Class[] {offhand.getClass()}, offhand);
        require(
            ((Map<?, ?>) field(abilities, "charges")).isEmpty(),
            "offhand charged behind " + material);
      }
      owner.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND_SWORD));
      begin(owner, false);
      require(
          ((Map<?, ?>) field(abilities, "charges")).containsKey(owner.getUniqueId()),
          "sword suppressed offhand charge");
      call(abilities, "cancelCharge", new Class[] {Player.class}, owner);
      owner.clearActiveItem();
      packets(handle);
      var crafts =
          (com.bountysmp.configurablecrafts.ConfigurableCraftsPlugin)
              getServer().getPluginManager().getPlugin("ConfigurableCrafts");
      crafts.registry().owner("mythic_seraph").completed(owner, stack(heart));
      require(
          packets(handle).stream()
              .anyMatch(
                  packet ->
                      packet
                              instanceof
                              net.minecraft.network.protocol.game.ClientboundSoundPacket sound
                          && sound
                              .getSound()
                              .value()
                              .location()
                              .toString()
                              .equals("minecraft:ui.toast.challenge_complete")
                          && sound.getPitch() == 1.5f),
          "Seraph craft sound/pitch");
      handle.setOnGround(false);
      owner.setFallDistance(18);
      require(
          call(
                  angels,
                  "dash",
                  new Class[] {Player.class, StateStore.Artifact.class, double.class},
                  owner,
                  heart,
                  20d)
              .equals(true),
          "flight refused");
      require(owner.getFallDistance() == 18, "flight erased mace fall distance");
      mythics.states().gameTick += 15;
      call(angels, "tick", new Class[] {});
      double health = owner.getHealth();
      handle.hurtServer(
          (net.minecraft.server.level.ServerLevel) handle.level(),
          handle.damageSources().fall(),
          7);
      require(owner.getHealth() == health, "flight landing hurt player after dash tracking");
      owner.setNoDamageTicks(0);
      handle.hurtServer(
          (net.minecraft.server.level.ServerLevel) handle.level(),
          handle.damageSources().fall(),
          7);
      require(owner.getHealth() < health, "flight protected a subsequent fall");
      packets(handle);
      owner.setHealth(0);
      var sounds =
          packets(handle).stream()
              .filter(
                  packet ->
                      packet
                              instanceof
                              net.minecraft.network.protocol.game.ClientboundSoundPacket sound
                          && sound
                              .getSound()
                              .value()
                              .location()
                              .toString()
                              .equals("minecraft:item.trident.thunder")
                          && sound.getPitch() == 0)
              .count();
      require(sounds == 1, "actual death thunder must play once at pitch zero: " + sounds);
      require(
          call(protection, "bound", new Class[] {Player.class}, owner) == null,
          "terminal fixture death retained the heart binding");
    } finally {
      for (var type : MythicType.values()) if (!type.child()) purge(type);
      clearFakes();
    }
  }

  private void angelChecks() throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    World world = getServer().getWorlds().getFirst();
    world.setPVP(true);
    for (int x = -12; x <= 12; x++)
      for (int z = -12; z <= 12; z++) {
        world.getBlockAt(x, 98, z).setType(Material.STONE, false);
        for (int y = 99; y <= 124; y++) world.getBlockAt(x, y, z).setType(Material.AIR, false);
      }
    purge(MythicType.SERAPH);
    purge(MythicType.BLAZING);
    Object angels = field(mythics, "angels"),
        protection = field(mythics, "protection"),
        bridge = field(mythics, "nativeBridge");
    List<Entity> mobs = new ArrayList<>();
    var listener =
        new org.bukkit.event.Listener() {
          boolean cancelled;

          @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST)
          public void damage(org.bukkit.event.entity.EntityDamageByEntityEvent event) {
            if (cancelled) event.setCancelled(true);
          }
        };
    getServer().getPluginManager().registerEvents(listener, this);
    try {
      var caster = fake("AngelCaster", world, .5, 99, .5);
      var childHandle = fake("AngelChild", world, 8.5, 99, .5);
      var enemyHandle = fake("AngelEnemy", world, .5, 99, 2.5);
      for (var handle : List.of(caster, childHandle, enemyHandle))
        call(handle.connection, "markClientLoaded", new Class[] {});
      Player owner = caster.getBukkitEntity(),
          child = childHandle.getBukkitEntity(),
          enemy = enemyHandle.getBukkitEntity();
      grant(owner, MythicType.SERAPH);
      var heart =
          (StateStore.Artifact) call(protection, "bound", new Class[] {Player.class}, owner);
      call(
          protection, "curse", new Class[] {Player.class, StateStore.Artifact.class}, child, heart);
      call(protection, "tick", new Class[] {});
      call(angels, "tick", new Class[] {});
      require(
          owner.getAttribute(Attribute.MAX_HEALTH).getValue() == 40,
          "holy power grants ten hearts");
      require(
          child.getAttribute(Attribute.MAX_HEALTH).getValue() == 20, "Nephilim has no holy health");
      for (var type : MythicType.values()) {
        var preview = ((Items) field(mythics, "items")).preview(type);
        var nativeItem = org.bukkit.craftbukkit.inventory.CraftItemStack.asNMSCopy(preview);
        var tooltip = nativeItem.get(net.minecraft.core.component.DataComponents.TOOLTIP_DISPLAY);
        require(
            nativeItem.has(net.minecraft.core.component.DataComponents.UNBREAKABLE)
                && tooltip != null
                && !tooltip.shows(net.minecraft.core.component.DataComponents.UNBREAKABLE),
            "artifact Unbreakable tooltip not hidden " + type);
      }
      var abilities = field(mythics, "abilities");
      for (boolean judgment : List.of(false, true)) {
        begin(owner, judgment);
        var charge = ((Map<?, ?>) field(abilities, "charges")).get(owner.getUniqueId());
        require(charge != null, "Seraph charge absent");
        set(charge, "work", 5d);
        getServer()
            .getPluginManager()
            .callEvent(
                new org.bukkit.event.entity.EntityDamageEvent(
                    owner, org.bukkit.event.entity.EntityDamageEvent.DamageCause.CUSTOM, 1));
        require(
            ((Map<?, ?>) field(abilities, "charges")).get(owner.getUniqueId()) == charge
                && !(boolean) field(charge, "suspended")
                && (double) field(charge, "work") == 5
                && owner.hasActiveItem(),
            "damage interrupted Seraph " + (judgment ? "Judgment" : "dash"));
        call(abilities, "cancelCharge", new Class[] {Player.class}, owner);
        owner.clearActiveItem();
      }
      owner.setSneaking(false);
      var stableHeart = owner.getInventory().getItemInOffHand().clone();
      caster.containerMenu.broadcastChanges();
      packets(caster);
      heart.holyPower = 50;
      heart.holyRecoveryTicks = 19;
      call(angels, "tick", new Class[] {});
      for (int i = 0; i < 20; i++) call(protection, "tick", new Class[] {});
      caster.containerMenu.broadcastChanges();
      require(
          heart.holyPower == 51 && stableHeart.equals(owner.getInventory().getItemInOffHand()),
          "power regeneration mutated offhand metadata");
      require(
          packets(caster).stream()
              .noneMatch(
                  packet ->
                      packet
                          instanceof
                          net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket),
          "power regeneration sent distracting inventory slot resets");
      heart.holyPower = 100;
      call(angels, "tick", new Class[] {});
      call(bridge, "tick", new Class[] {});
      call(bridge, "curseNames", new Class[] {});
      var presentation = packets(enemyHandle);
      require(
          presentation.stream()
              .anyMatch(
                  packet ->
                      packet
                              instanceof
                              net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket
                                  team
                          && team.getPlayers().contains(owner.getName())
                          && team.getParameters().isPresent()
                          && team.getParameters()
                              .get()
                              .color()
                              .equals(Optional.of(net.minecraft.world.scores.TeamColor.GOLD))),
          "golden curse name packet");
      require(
          owner.getScoreboard().getEntryTeam(owner.getName()) == null,
          "curse color changed server membership");
      enemy
          .getInventory()
          .setArmorContents(
              new ItemStack[] {
                new ItemStack(Material.NETHERITE_BOOTS),
                new ItemStack(Material.NETHERITE_LEGGINGS),
                new ItemStack(Material.NETHERITE_CHESTPLATE),
                new ItemStack(Material.NETHERITE_HELMET)
              });
      enemy.addPotionEffect(
          new org.bukkit.potion.PotionEffect(
              org.bukkit.potion.PotionEffectType.RESISTANCE, 200, 4));
      require(
          (boolean)
              call(
                  angels,
                  "dash",
                  new Class[] {Player.class, StateStore.Artifact.class, double.class},
                  owner,
                  heart,
                  10d),
          "minimum flight activates");
      require(
          heart.holyPower == 95 && heart.cooldowns.get("dash") == mythics.states().gameTick + 60,
          "flight cost and cooldown");
      childHandle.setPos(.5, 99, 2.5);
      world.getBlockAt(0, 99, 2).setType(Material.SHORT_GRASS, false);
      caster.setPos(.5, 99, 4.5);
      call(angels, "tickFlights", new Class[] {});
      require(enemy.getHealth() == 20, "flight incorrectly bypassed normal Resistance V");
      require(child.getHealth() == 20, "Nephilim harmed by Seraph dash");
      caster.setPos(.5, 104, 6.5);
      call(angels, "tickFlights", new Class[] {});
      require(
          world.getBlockAt(0, 104, 6).getType() == Material.AIR, "airborne trail mutated terrain");
      var fires = (List) field(angels, "flames");
      require(!fires.isEmpty(), "flight left no holy fire");
      require(
          world.getBlockAt(0, 99, 2).getType() == Material.FIRE,
          "real fire must replace ground grass");
      require(
          world.getEntitiesByClass(BlockDisplay.class).isEmpty(), "fire spawned block displays");
      var fireBlock = world.getBlockAt(0, 99, 2);
      var contact =
          new org.bukkit.event.entity.EntityDamageByBlockEvent(
              fireBlock, enemy, org.bukkit.event.entity.EntityDamageEvent.DamageCause.FIRE, 1);
      getServer().getPluginManager().callEvent(contact);
      require(contact.isCancelled(), "holy fire also dealt vanilla contact damage");
      var combustion = new org.bukkit.event.entity.EntityCombustByBlockEvent(fireBlock, enemy, 8);
      getServer().getPluginManager().callEvent(combustion);
      require(combustion.isCancelled(), "holy fire ignited target");
      var burn = new org.bukkit.event.block.BlockBurnEvent(world.getBlockAt(1, 99, 2), fireBlock);
      getServer().getPluginManager().callEvent(burn);
      require(burn.isCancelled(), "holy fire burned terrain");
      var spread =
          new org.bukkit.event.block.BlockSpreadEvent(
              world.getBlockAt(1, 99, 2), fireBlock, world.getBlockAt(1, 99, 2).getState());
      getServer().getPluginManager().callEvent(spread);
      require(spread.isCancelled(), "holy fire spread");
      fires.addAll(new ArrayList(fires));
      enemy.addPotionEffect(
          new org.bukkit.potion.PotionEffect(
              org.bukkit.potion.PotionEffectType.ABSORPTION, 200, 1));
      enemy.setAbsorptionAmount(8);
      enemy.setNoDamageTicks(20);
      call(angels, "tickFlames", new Class[] {});
      require(
          enemy.getHealth() == 18 && enemy.getAbsorptionAmount() == 8,
          "holy fire bypasses defenses once across overlaps: hp="
              + enemy.getHealth()
              + " absorption="
              + enemy.getAbsorptionAmount());
      call(angels, "tickFlames", new Class[] {});
      require(enemy.getHealth() == 18, "fire pulsed twice in the same tick");
      mythics.states().gameTick += 4;
      call(angels, "tickFlames", new Class[] {});
      require(enemy.getHealth() == 18, "holy fire pulsed before five ticks elapsed");
      mythics.states().gameTick++;
      call(angels, "tickFlames", new Class[] {});
      require(enemy.getHealth() == 16, "holy fire failed configurable five-tick cadence");
      require(child.getHealth() == 20, "Nephilim harmed by overlapping holy fire pulses");
      listener.cancelled = true;
      mythics.states().gameTick += 5;
      call(angels, "tickFlames", new Class[] {});
      require(enemy.getHealth() == 16, "cancelled holy fire changed health");
      listener.cancelled = false;
      world.setPVP(false);
      mythics.states().gameTick += 5;
      call(angels, "tickFlames", new Class[] {});
      require(enemy.getHealth() == 16, "holy fire ignored disabled PvP");
      world.setPVP(true);
      call(angels, "purge", new Class[] {});
      require(
          fireBlock.getType() == Material.AIR, "fire cleanup restored removed grass or left fire");
      heart.holyPower = 100;
      caster.setPos(.5, 99, .5);
      childHandle.setPos(8.5, 99, .5);
      Cow center = world.spawn(new Location(world, .5, 99, .5), Cow.class);
      Cow halfway = world.spawn(new Location(world, 5.5, 99, .5), Cow.class);
      Cow outside = world.spawn(new Location(world, 11.5, 99, .5), Cow.class);
      for (Cow cow : List.of(center, halfway, outside)) {
        mobs.add(cow);
        cow.setAI(false);
        cow.getAttribute(Attribute.MAX_HEALTH).setBaseValue(400);
        cow.setHealth(400);
      }
      require(
          (boolean)
              call(
                  angels,
                  "sword",
                  new Class[] {Player.class, StateStore.Artifact.class},
                  owner,
                  heart),
          "Judgment activates on ground");
      require(
          heart.holyPower == 40 && heart.cooldowns.get("sword") == mythics.states().gameTick + 600,
          "Judgment spend and independent cooldown");
      require(
          world.getEntitiesByClass(ItemDisplay.class).stream()
              .anyMatch(
                  d ->
                      d.getItemStack().getType() == Material.GOLDEN_SWORD
                          && d.getItemDisplayTransform() == ItemDisplay.ItemDisplayTransform.NONE),
          "golden sword item model absent");
      var swordDisplay = world.getEntitiesByClass(ItemDisplay.class).iterator().next();
      var transform = swordDisplay.getTransformation();
      var matrix =
          new org.joml.Matrix4f()
              .translation(transform.getTranslation())
              .rotate(transform.getLeftRotation())
              .scale(transform.getScale())
              .rotate(transform.getRightRotation());
      var tip =
          matrix.rotateY((float) Math.PI).transformPosition(new org.joml.Vector3f(.5f, .5f, 0));
      var hilt = matrix.transformPosition(new org.joml.Vector3f(-.5f, -.5f, 0));
      require(tip.y < -.1 && tip.y > -.4, "golden sword tip does not embed slightly into ground");
      require(
          hilt.y > 9.8 && Math.abs(hilt.x - tip.x) < .001 && Math.abs(hilt.z - tip.z) < .001,
          "golden sword blade is not vertical after the client renderer's Y rotation");
      mythics.states().gameTick += 10;
      call(angels, "tickJudgments", new Class[] {});
      require(
          center.getHealth() == 200 && halfway.getHealth() == 275 && outside.getHealth() == 400,
          "Judgment distance falloff");
      require(
          halfway.getVelocity().getY() == 1.2 && halfway.getVelocity().getX() > .9,
          "Judgment must launch in a single upward/outward vector");
      require(
          child.getHealth() == 20
              && child.getVelocity().lengthSquared() == 0
              && !child.hasPotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS),
          "Nephilim harmed by Judgment");
      var slow = halfway.getPotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS);
      require(
          slow != null && slow.getAmplifier() == 2 && slow.getDuration() == 100,
          "Judgment Slowness III");
      mythics.states().gameTick += 5;
      call(angels, "tickJudgments", new Class[] {});
      require(
          halfway.getVelocity().getX() > .9 && halfway.getVelocity().getY() == 1.2,
          "gust shockwave applied a second launch");
      var clouds = world.getEntitiesByClass(AreaEffectCloud.class);
      require(clouds.size() == 1, "Judgment healing pool missing");
      var cloud = clouds.iterator().next();
      require(
          cloud.getDuration() == 600
              && cloud.getReapplicationDelay() == 20
              && cloud.getRadius() == 10
              && cloud.getRadiusOnUse() == 0
              && cloud.getDurationOnUse() == 0,
          "Judgment pool defaults");
      var guestHandle = fake("PoolGuest", world, 1.5, 99, .5);
      call(guestHandle.connection, "markClientLoaded", new Class[] {});
      var guest = guestHandle.getBukkitEntity();
      guest.setHealth(4);
      var nativeCloud = ((org.bukkit.craftbukkit.entity.CraftAreaEffectCloud) cloud).getHandle();
      for (int i = 0; i < 5; i++) {
        nativeCloud.tickCount++;
        nativeCloud.tick();
      }
      require(guest.getHealth() == 8, "lingering Instant Health II must heal four HP");
      var resistance = guest.getPotionEffect(org.bukkit.potion.PotionEffectType.RESISTANCE);
      require(
          resistance != null && resistance.getAmplifier() == 0 && resistance.getDuration() == 40,
          "pool Resistance I must last two seconds");
      for (int i = 0; i < 15; i++) {
        nativeCloud.tickCount++;
        nativeCloud.tick();
      }
      require(guest.getHealth() == 8, "pool reapplied before twenty ticks");
      for (int i = 0; i < 5; i++) {
        nativeCloud.tickCount++;
        nativeCloud.tick();
      }
      require(guest.getHealth() == 12, "pool failed one-second healing reapplication");
      var undeadHandle = fake("PoolUndead", world, 2.5, 99, 2.5);
      call(undeadHandle.connection, "markClientLoaded", new Class[] {});
      Player undeadPlayer = undeadHandle.getBukkitEntity();
      grant(undeadPlayer, MythicType.BLAZING);
      undeadPlayer.setHealth(20);
      world.setPVP(false);
      for (int i = 0; i < 20; i++) {
        nativeCloud.tickCount++;
        nativeCloud.tick();
      }
      require(undeadPlayer.getHealth() == 20, "pool harmed undead player with PvP disabled");
      world.setPVP(true);
      undeadPlayer.setNoDamageTicks(0);
      for (int i = 0; i < 20; i++) {
        nativeCloud.tickCount++;
        nativeCloud.tick();
      }
      require(
          undeadPlayer.getHealth() == 14
              && undeadPlayer.getLastDamageCause()
                  instanceof org.bukkit.event.entity.EntityDamageByEntityEvent caused
              && caused.getDamager().equals(owner),
          "inverted pool healing lost damage attribution: HP="
              + undeadPlayer.getHealth()
              + " event="
              + undeadPlayer.getLastDamageCause()
              + " damager="
              + (undeadPlayer.getLastDamageCause()
                      instanceof org.bukkit.event.entity.EntityDamageByEntityEvent caused
                  ? caused.getDamager().getName()
                  : "none"));
      listener.cancelled = true;
      undeadPlayer.setNoDamageTicks(0);
      for (int i = 0; i < 20; i++) {
        nativeCloud.tickCount++;
        nativeCloud.tick();
      }
      require(undeadPlayer.getHealth() == 14, "pool curse damage ignored cancellation");
      listener.cancelled = false;
      undeadHandle.setPos(40, 99, 40);
      mythics.states().gameTick += 295;
      call(angels, "tickPools", new Class[] {});
      require(Math.abs(cloud.getRadius() - 5) < .01, "pool failed linear radius decay");
      owner.setHealth(4);
      child.setHealth(4);
      caster.setPos(.5, 99, .5);
      childHandle.setPos(25, 99, .5);
      for (int i = 0; i < 20; i++) {
        nativeCloud.tickCount++;
        nativeCloud.tick();
      }
      require(
          owner.getHealth() == 8 && child.getHealth() == 6,
          "non-ambient pool healing failed half-actual cross-world/faction sharing");
      mythics.states().gameTick += 290;
      call(angels, "tickPools", new Class[] {});
      require(
          cloud.isValid() && cloud.getRadius() < .2, "pool disappeared early or stopped shrinking");
      mythics.states().gameTick += 10;
      call(angels, "tickPools", new Class[] {});
      require(!cloud.isValid(), "pool survived thirty seconds");
      call(angels, "purge", new Class[] {});
      require(
          world.getEntities().stream()
              .noneMatch(
                  d ->
                      d.getPersistentDataContainer()
                          .has(new NamespacedKey("mythicitems", "holy_visual"))),
          "holy visuals survive cleanup");
      heart.holyPower = 100;
      call(angels, "tick", new Class[] {});
      owner.getInventory().setItemInMainHand(new ItemStack(Material.TOTEM_OF_UNDYING));
      owner.setNoDamageTicks(0);
      owner.damage(1000);
      require(
          !owner.isDead()
              && owner.getHealth() == 1
              && heart.charges == 0
              && heart.healthDeficit == 0,
          "native angel revival");
      require(
          owner.getAbsorptionAmount() == 40
              && owner.getPotionEffect(org.bukkit.potion.PotionEffectType.ABSORPTION).isInfinite(),
          "infinite twenty-heart absorption");
      require(
          owner.getPotionEffect(org.bukkit.potion.PotionEffectType.REGENERATION).getAmplifier()
              == 4,
          "Regeneration V revival");
      require(
          owner.getInventory().getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING,
          "vanilla totem consumed");
      Zombie undead = world.spawn(new Location(world, 2.5, 99, 2.5), Zombie.class);
      mobs.add(undead);
      undead.setAI(false);
      undead.addPotionEffect(
          new org.bukkit.potion.PotionEffect(
              org.bukkit.potion.PotionEffectType.ABSORPTION, 200, 0));
      undead.setAbsorptionAmount(4);
      double hp = undead.getHealth();
      require(
          (boolean)
              call(
                  bridge,
                  "trueDamage",
                  new Class[] {Player.class, LivingEntity.class, double.class},
                  owner,
                  undead,
                  2d),
          "living-entity true damage failed");
      require(
          undead.getHealth() == hp - 2 && undead.getAbsorptionAmount() == 4,
          "mob true damage consumed absorption");
      owner.setHealth(38);
      child.setHealth(10);
      getServer()
          .getPluginManager()
          .callEvent(
              new io.papermc.paper.event.entity.EntityEffectTickEvent(
                  owner, org.bukkit.potion.PotionEffectType.INSTANT_HEALTH, 0));
      caster.heal(8, org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason.MAGIC);
      require(
          owner.getHealth() == 40 && child.getHealth() == 11, "half actual Instant Health sharing");
      owner.getInventory().setItemInMainHand(new ItemStack(Material.IRON_SWORD));
      caster.doTick();
      call(caster.connection, "markClientLoaded", new Class[] {});
      owner.setSneaking(true);
      caster.setOnGround(false);
      caster.fallDistance = 1;
      var attackTicker =
          net.minecraft.world.entity.LivingEntity.class.getDeclaredField("attackStrengthTicker");
      attackTicker.setAccessible(true);
      attackTicker.setInt(caster, 100);
      var swapTicker =
          net.minecraft.world.entity.LivingEntity.class.getDeclaredField("itemSwapTicker");
      swapTicker.setAccessible(true);
      swapTicker.setInt(caster, 100);
      center.setNoDamageTicks(0);
      double beforeCritical = center.getHealth();
      caster.attack(((org.bukkit.craftbukkit.entity.CraftLivingEntity) center).getHandle());
      require(
          heart.holyPower == 95 && center.getHealth() <= beforeCritical - 10,
          "real sneaking critical bonus and cost");
      require(
          world.getEntitiesByClass(LightningStrike.class).stream()
              .anyMatch(LightningStrike::isEffect),
          "critical lightning must be visual only");
      owner.setSneaking(false);
      var humanHandle = fake("AngelHuman", world, 3.5, 99, .5);
      Player human = humanHandle.getBukkitEntity();
      human.getInventory().setItemInMainHand(new ItemStack(Material.NETHERITE_AXE));
      humanHandle.doTick();
      call(humanHandle.connection, "markClientLoaded", new Class[] {});
      humanHandle.setOnGround(false);
      humanHandle.fallDistance = 1;
      attackTicker.setInt(humanHandle, 100);
      swapTicker.setInt(humanHandle, 100);
      owner.removePotionEffect(org.bukkit.potion.PotionEffectType.ABSORPTION);
      owner.setAbsorptionAmount(0);
      owner.setHealth(1);
      owner.setNoDamageTicks(0);
      humanHandle.attack(caster);
      require(
          owner.isDead()
              && call(protection, "bound", new Class[] {Player.class}, owner) == null
              && !mythics.states().artifacts.containsKey(heart.id),
          "real fatal hit destroys Seraph after its revival is spent");
      getLogger()
          .info(
              "NATIVE PASS angels: holy health, nametags, normal flight, true"
                  + " fire/overlap/protections, sword/falloff/shockwave, revival, sharing,"
                  + " criticals, terminal death and cleanup");
    } finally {
      org.bukkit.event.HandlerList.unregisterAll(listener);
      mobs.forEach(Entity::remove);
      purge(MythicType.SERAPH);
      purge(MythicType.BLAZING);
      clearFakes();
    }
  }

  private void revivalAnimationChecks() throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    World world = getServer().getWorlds().getFirst();
    try {
      var handle = fake("RevivalModel", world, .5, 99, .5);
      var observer = fake("RevivalObserver", world, 3.5, 99, .5);
      call(handle.connection, "markClientLoaded", new Class[] {});
      Player player = handle.getBukkitEntity();
      for (var type : List.of(MythicType.BLAZING, MythicType.WITHERED, MythicType.TOTEM)) {
        purge(MythicType.BLAZING);
        purge(MythicType.TOTEM);
        StateStore.Artifact artifact;
        if (type == MythicType.WITHERED) {
          call(field(mythics, "protection"), "curse", new Class[] {Player.class}, player);
          call(field(mythics, "protection"), "tick", new Class[] {});
          artifact =
              (StateStore.Artifact)
                  call(field(mythics, "protection"), "bound", new Class[] {Player.class}, player);
        } else {
          grant(player, type);
          artifact =
              (StateStore.Artifact)
                  call(
                      field(mythics, "protection"),
                      "inventory",
                      new Class[] {Player.class},
                      player);
        }
        if (type == MythicType.TOTEM) {
          player.getInventory().setItemInOffHand(player.getInventory().getItemInMainHand());
          player.getInventory().setItemInMainHand(null);
        }
        player.getInventory().setHeldItemSlot(8);
        player.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND_SWORD));
        var before = player.getInventory().getItemInMainHand().clone();
        player.removePotionEffect(org.bukkit.potion.PotionEffectType.RESISTANCE);
        player.setNoDamageTicks(0);
        player.setHealth(player.getAttribute(Attribute.MAX_HEALTH).getValue());
        call(field(mythics, "nativeBridge"), "tick", new Class[] {});
        packets(handle);
        packets(observer);
        player.damage(100);
        require(!player.isDead(), "artifact revival failed " + type);
        require(player.getInventory().getItemInMainHand().equals(before), "real held item changed");
        require(
            !((org.bukkit.craftbukkit.inventory.CraftItemStack.asNMSCopy(before))
                .has(net.minecraft.core.component.DataComponents.DEATH_PROTECTION)),
            "real item gained death protection");
        var output = packets(handle);
        var bundles =
            output.stream()
                .filter(
                    packet ->
                        packet
                            instanceof net.minecraft.network.protocol.game.ClientboundBundlePacket)
                .map(packet -> (net.minecraft.network.protocol.game.ClientboundBundlePacket) packet)
                .toList();
        int pops = 0;
        for (var bundle : bundles) {
          List<Object> children = new ArrayList<>();
          bundle.subPackets().forEach(children::add);
          for (int i = 0; i < children.size(); i++) {
            require(
                !(children.get(i)
                    instanceof net.minecraft.network.protocol.game.ClientboundBundlePacket),
                "nested bundle");
            if (!(children.get(i)
                    instanceof
                    net.minecraft.network.protocol.game.ClientboundEntityEventPacket event)
                || event.getEventId() != 35) continue;
            pops++;
            require(i > 0 && i + 1 < children.size(), "missing animation inventory bracket");
            var display =
                (net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket)
                    children.get(i - 1);
            var restore =
                (net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket)
                    children.get(i + 1);
            require(display.slot() == 8 && restore.slot() == 8, "wrong animation hand slot");
            require(
                display
                    .contents()
                    .has(net.minecraft.core.component.DataComponents.DEATH_PROTECTION),
                "animation item lacks protection component");
            String model = "mythicitems:" + type.key + (type == MythicType.TOTEM ? "_2" : "");
            require(
                display
                    .contents()
                    .get(net.minecraft.core.component.DataComponents.ITEM_MODEL)
                    .toString()
                    .equals(model),
                "wrong revival model " + type);
            require(
                net.minecraft.world.item.ItemStack.matches(
                    restore.contents(),
                    org.bukkit.craftbukkit.inventory.CraftItemStack.asNMSCopy(before)),
                "held inventory restoration");
          }
        }
        require(pops == 1, "exactly one custom animation " + type + ": " + pops);
        require(
            output.stream()
                .noneMatch(
                    packet ->
                        packet
                                instanceof
                                net.minecraft.network.protocol.game.ClientboundEntityEventPacket
                                    event
                            && event.getEventId() == 35),
            "unwrapped/duplicate local animation");
        require(type != MythicType.TOTEM || artifact.charges == 2, "wrong Hexed charge cost");
        var nearby = packets(observer);
        require(
            nearby.stream()
                .noneMatch(
                    packet ->
                        packet
                            instanceof
                            net.minecraft.network.protocol.game
                                .ClientboundSetPlayerInventoryPacket),
            "animation spoof leaked to observer");
      }
      getLogger()
          .info(
              "NATIVE PASS custom revival models, atomic inventory restoration, single animation"
                  + " and charge accounting");
    } finally {
      purge(MythicType.BLAZING);
      purge(MythicType.TOTEM);
      clearFakes();
    }
  }

  private void blazingTargetChecks() throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    World world = getServer().getWorlds().getFirst();
    for (int x = -8; x <= 8; x++)
      for (int z = -8; z <= 8; z++) {
        world.getBlockAt(x, 98, z).setType(Material.STONE, false);
        for (int y = 99; y < 105; y++) world.getBlockAt(x, y, z).setType(Material.AIR, false);
      }
    purge(MythicType.BLAZING);
    Cow cow = world.spawn(new Location(world, 3, 99, 0), Cow.class);
    cow.setAI(false);
    cow.getAttribute(Attribute.MAX_HEALTH).setBaseValue(50);
    cow.setHealth(50);
    try {
      Player owner = fake("LegionOwner", world, 0, 99, 0).getBukkitEntity();
      grant(owner, MythicType.BLAZING);
      ItemStack chest = new ItemStack(Material.NETHERITE_CHESTPLATE);
      chest.addEnchantment(org.bukkit.enchantments.Enchantment.PROTECTION, 4);
      var meta = chest.getItemMeta();
      meta.displayName(net.kyori.adventure.text.Component.text("Legion snapshot"));
      chest.setItemMeta(meta);
      owner.getInventory().setChestplate(chest);
      owner.getInventory().setLeggings(new ItemStack(Material.DIAMOND_LEGGINGS));
      owner.getInventory().setBoots(null);
      owner.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND_SWORD));
      owner.getInventory().setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
      Object summons = field(field(mythics, "abilities"), "summons");
      call(
          summons,
          "spawn",
          new Class[] {Player.class, boolean.class, int.class, double.class},
          owner,
          false,
          6,
          30d);
      var legion =
          world.getEntitiesByClass(Mob.class).stream()
              .filter(
                  m ->
                      owner
                          .getUniqueId()
                          .toString()
                          .equals(
                              m.getPersistentDataContainer()
                                  .get(
                                      new NamespacedKey("mythicitems", "summoner"),
                                      PersistentDataType.STRING)))
              .toList();
      require(legion.size() == 6, "six legion species spawned");
      for (Mob mob : legion) {
        var equipment = mob.getEquipment();
        require(equipment.getHelmet().getType() == Material.GOLDEN_HELMET, "gold helmet required");
        require(equipment.getChestplate().equals(chest), "armor enchantment/metadata snapshot");
        require(
            equipment.getLeggings().equals(owner.getInventory().getLeggings()),
            "leggings snapshot");
        require(
            equipment.getBoots() == null || equipment.getBoots().getType().isAir(),
            "empty boots copied");
        require(
            equipment.getItemInMainHand().getType() != Material.DIAMOND_SWORD
                && equipment.getItemInOffHand().getType() != Material.TOTEM_OF_UNDYING,
            "caster hands copied");
        require(
            !mob.getCanPickupItems()
                && equipment.getHelmetDropChance() == 0
                && equipment.getChestplateDropChance() == 0
                && equipment.getLeggingsDropChance() == 0
                && equipment.getBootsDropChance() == 0
                && equipment.getItemInMainHandDropChance() == 0
                && equipment.getItemInOffHandDropChance() == 0,
            "farmable equipment");
        if (mob instanceof Skeleton || mob instanceof Bogged || mob.getType() == EntityType.PARCHED)
          require(equipment.getItemInMainHand().getType() == Material.BOW, "native bow retained");
        if (mob instanceof WitherSkeleton)
          require(
              equipment.getItemInMainHand().getType() == Material.STONE_SWORD,
              "native sword retained");
      }
      call(summons, "assist", new Class[] {Player.class, LivingEntity.class}, owner, cow);
      call(summons, "tick", new Class[] {});
      require(legion.stream().allMatch(m -> m.getTarget() == cow), "legion targets passive cow");
      WitherSkull skull = owner.launchProjectile(WitherSkull.class);
      try {
        skull
            .getPersistentDataContainer()
            .set(
                new NamespacedKey("mythicitems", "skull"),
                PersistentDataType.STRING,
                owner.getUniqueId().toString());
        cow.setNoDamageTicks(0);
        var nativeCow = ((org.bukkit.craftbukkit.entity.CraftCow) cow).getHandle();
        cow.damage(
            1,
            new org.bukkit.craftbukkit.damage.CraftDamageSource(
                nativeCow
                    .damageSources()
                    .witherSkull(
                        ((org.bukkit.craftbukkit.entity.CraftWitherSkull) skull).getHandle(),
                        ((org.bukkit.craftbukkit.entity.CraftPlayer) owner).getHandle())));
        require(cow.getHealth() == 25, "configured skull damage against passive cow");
      } finally {
        skull.remove();
      }
      cow.setNoDamageTicks(0);
      cow.damage(1, legion.getFirst());
      require(cow.getHealth() == 24, "legion melee damages passive cow");
      Arrow arrow = world.spawn(owner.getLocation(), Arrow.class);
      try {
        arrow.setShooter(legion.getFirst());
        cow.setNoDamageTicks(0);
        var nativeCow = ((org.bukkit.craftbukkit.entity.CraftCow) cow).getHandle();
        cow.damage(
            1,
            new org.bukkit.craftbukkit.damage.CraftDamageSource(
                nativeCow
                    .damageSources()
                    .arrow(
                        ((org.bukkit.craftbukkit.entity.CraftArrow) arrow).getHandle(),
                        ((org.bukkit.craftbukkit.entity.CraftLivingEntity) legion.getFirst())
                            .getHandle())));
        require(cow.getHealth() == 23, "legion projectile damages passive cow");
      } finally {
        arrow.remove();
      }
      owner.getInventory().setChestplate(null);
      legion.getFirst().getEquipment().setChestplate(new ItemStack(Material.LEATHER_CHESTPLATE));
      require(
          legion.stream().skip(1).allMatch(m -> m.getEquipment().getChestplate().equals(chest)),
          "independent snapshots survive caster and sibling changes");
      getLogger()
          .info(
              "NATIVE PASS broad Blazing targeting and independent armor snapshots with native"
                  + " weapons");
    } finally {
      cow.remove();
      purge(MythicType.BLAZING);
      clearFakes();
    }
  }

  private void heartRevivalChecks() throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    World world = getServer().getWorlds().getFirst();
    world.setPVP(true);
    for (int x = -8; x <= 8; x++)
      for (int z = -8; z <= 8; z++) {
        world.getBlockAt(x, 98, z).setType(Material.STONE, false);
        for (int y = 99; y < 105; y++) world.getBlockAt(x, y, z).setType(Material.AIR, false);
      }
    purge(MythicType.BLAZING);
    Object hearts = field(mythics, "hearts");
    Object protection = field(mythics, "protection");
    Object bridge = field(mythics, "nativeBridge");
    List<LivingEntity> burstMobs = new ArrayList<>();
    try {
      var parentHandle = fake("HeartParent", world, .5, 99, .5);
      var childHandle = fake("HeartChild", world, 2.5, 99, .5);
      var observer = fake("HeartEnemy", world, 3.5, 99, .5);
      for (var handle : List.of(parentHandle, childHandle, observer))
        call(handle.connection, "markClientLoaded", new Class[] {});
      Player parent = parentHandle.getBukkitEntity(), child = childHandle.getBukkitEntity();
      Player enemy = observer.getBukkitEntity();
      Cow burstCow = world.spawn(new Location(world, 3.5, 99, 1.5), Cow.class);
      Zombie burstUndead = world.spawn(new Location(world, 3.5, 99, 2.5), Zombie.class);
      burstCow.setAI(false);
      burstUndead.setAI(false);
      burstMobs.add(burstCow);
      burstMobs.add(burstUndead);
      grant(parent, MythicType.BLAZING);
      var parentHeart =
          (StateStore.Artifact) call(protection, "bound", new Class[] {Player.class}, parent);
      call(
          protection,
          "curse",
          new Class[] {Player.class, StateStore.Artifact.class},
          child,
          parentHeart);
      call(protection, "tick", new Class[] {});
      var childHeart =
          (StateStore.Artifact) call(protection, "bound", new Class[] {Player.class}, child);
      require(parent.getAttribute(Attribute.MAX_HEALTH).getValue() == 22, "parent infection bonus");
      call(bridge, "tick", new Class[] {});
      packets(observer);
      parent.getInventory().setItemInMainHand(new ItemStack(Material.TOTEM_OF_UNDYING));
      parent.setNoDamageTicks(0);
      parent.damage(100);
      require(
          !parent.isDead() && parent.getHealth() == 18,
          "native parent full-health revival: hp="
              + parent.getHealth()
              + " deficit="
              + parentHeart.healthDeficit);
      require(parentHeart.healthDeficit == 4, "native parent health deficit");
      require(
          parent.getInventory().getItemInMainHand().getAmount() == 1, "main-hand totem consumed");
      var resistance = parent.getPotionEffect(org.bukkit.potion.PotionEffectType.RESISTANCE);
      require(
          resistance != null && resistance.getAmplifier() == 1 && resistance.getDuration() == 100,
          "native Resistance II duration");
      require(
          !parent.hasPotionEffect(org.bukkit.potion.PotionEffectType.ABSORPTION)
              && !parent.hasPotionEffect(org.bukkit.potion.PotionEffectType.REGENERATION),
          "vanilla totem effects leaked");
      require(
          enemy.getPotionEffect(org.bukkit.potion.PotionEffectType.WITHER).getDuration() == 600
              && enemy.getPotionEffect(org.bukkit.potion.PotionEffectType.WITHER).getAmplifier()
                  == 1,
          "native burst Wither II duration");
      require(
          Math.abs(enemy.getVelocity().getX() - 1.5) < .001
              && Math.abs(enemy.getVelocity().getY() - .4) < .001,
          "native burst velocity");
      require(
          !child.hasPotionEffect(org.bukkit.potion.PotionEffectType.WITHER),
          "burst harmed undead child");
      require(
          burstCow.hasPotionEffect(org.bukkit.potion.PotionEffectType.WITHER)
              && burstCow.getVelocity().getY() > .39,
          "Blazing burst affects passive mobs");
      require(burstUndead.getVelocity().lengthSquared() == 0, "burst repelled undead mob");
      var output = packets(observer);
      for (var type :
          List.of(
              net.minecraft.core.particles.ParticleTypes.SOUL,
              net.minecraft.core.particles.ParticleTypes.SOUL_FIRE_FLAME,
              net.minecraft.core.particles.ParticleTypes.EXPLOSION_EMITTER))
        require(
            output.stream()
                .anyMatch(
                    packet ->
                        packet
                                instanceof
                                net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket
                                    particle
                            && particle.getParticle().getType() == type),
            "native revival particle " + type);
      require(
          soundCount(output, "minecraft:entity.wither_skeleton.death") == 1,
          "native revival sound");
      require(soundCount(output, "minecraft:item.totem.use") == 0, "vanilla totem sound leaked");
      require(
          output.stream()
              .noneMatch(
                  packet ->
                      packet
                              instanceof
                              net.minecraft.network.protocol.game.ClientboundEntityEventPacket event
                          && event.getEventId() == 35),
          "vanilla totem animation leaked");

      parentHeart.healthRecoveryTicks = 2399;
      parent.setHealth(5);
      call(hearts, "tick", new Class[] {});
      require(
          parent.getAttribute(Attribute.MAX_HEALTH).getValue() == 20 && parent.getHealth() == 5,
          "native recovery heals capacity only");
      parentHeart.healthDeficit = 16;
      call(hearts, "tick", new Class[] {});
      parent.setHealth(6);
      parent.removePotionEffect(org.bukkit.potion.PotionEffectType.RESISTANCE);
      parent.setNoDamageTicks(0);
      parent.damage(100);
      require(!parent.isDead() && parent.getHealth() == 2, "infection bonus permits extra revival");
      child.getInventory().setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
      child.setNoDamageTicks(0);
      child.damage(100);
      require(
          !child.isDead() && child.getHealth() == 16 && childHeart.healthDeficit == 4,
          "native child revival");
      require(child.getInventory().getItemInOffHand().getAmount() == 1, "offhand totem consumed");
      require(
          burstCow.getPotionEffect(org.bukkit.potion.PotionEffectType.WITHER).getDuration() == 600
              && burstCow.getVelocity().getY() > .39,
          "Withered burst affects passive mobs");
      childHeart.healthDeficit = 16;
      call(hearts, "tick", new Class[] {});
      packets(observer);
      for (Player victim : List.of(parent, child)) {
        victim.removePotionEffect(org.bukkit.potion.PotionEffectType.RESISTANCE);
        victim.setNoDamageTicks(0);
        victim.damage(100);
        require(victim.isDead(), "native exhausted curse did not die");
      }
      output = packets(observer);
      require(
          soundCount(output, "minecraft:entity.wither.death") == 1,
          "Blazing exhaustion death sound");
      observer.connection.send(
          new net.minecraft.network.protocol.game.ClientboundEntityEventPacket(
              childHandle, (byte) 3));
      output.addAll(packets(observer));
      require(
          soundCount(output, "minecraft:entity.zombie.death") == 1
              && soundCount(output, "minecraft:entity.player.death") == 0
              && soundCount(output, "minecraft:item.totem.use") == 0,
          "duplicate/vanilla death feedback");
      // Real respawn retains the Bukkit player wrapper but replaces the native handle.
      var server = ((org.bukkit.craftbukkit.CraftServer) getServer()).getServer();
      for (var handle : List.of(parentHandle, childHandle)) {
        var replacement =
            server
                .getPlayerList()
                .respawn(
                    handle,
                    false,
                    net.minecraft.world.entity.Entity.RemovalReason.KILLED,
                    org.bukkit.event.player.PlayerRespawnEvent.RespawnReason.DEATH);
        fakes.set(fakes.indexOf(handle), replacement);
      }
      getServer()
          .getScheduler()
          .runTaskLater(
              this,
              () -> {
                try {
                  require(
                      parentHeart.healthDeficit == 0 && childHeart.healthDeficit == 0,
                      "respawn clears deficit");
                  require(
                      parent.getAttribute(Attribute.MAX_HEALTH).getValue() == 22
                          && parent.getHealth() == 22,
                      "native respawn restores infection bonus and full health");
                  require(
                      child.getAttribute(Attribute.MAX_HEALTH).getValue() == 20
                          && child.getHealth() == 20,
                      "native child respawn restores full health");
                  getLogger()
                      .info(
                          "NATIVE PASS hearts: revival, particles, sounds, totem suppression,"
                              + " recovery, exhaustion and respawn bonuses");
                } catch (Throwable ex) {
                  getLogger().log(java.util.logging.Level.SEVERE, "NATIVE FAIL hearts respawn", ex);
                } finally {
                  try {
                    burstMobs.forEach(Entity::remove);
                    purge(MythicType.BLAZING);
                    clearFakes();
                  } catch (Exception ex) {
                    getLogger().log(java.util.logging.Level.SEVERE, "hearts cleanup", ex);
                  }
                }
              },
              2);
    } catch (Throwable ex) {
      burstMobs.forEach(Entity::remove);
      purge(MythicType.BLAZING);
      clearFakes();
      throw ex;
    }
  }

  void pocketResetChecks(boolean reload) throws Exception {
    require(
        getServer().getOnlinePlayers().isEmpty(), "reset check requires an empty isolated server");
    Object pockets = field(mythics, "pockets");
    java.io.File record = new java.io.File(getDataFolder(), "reset-check.yml");
    var y = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(record);
    World outside = getServer().getWorlds().getFirst();
    for (int x = 18; x <= 22; x++)
      for (int z = 18; z <= 22; z++) {
        outside.getBlockAt(x, 98, z).setType(Material.STONE, false);
        for (int h = 99; h <= 104; h++) outside.getBlockAt(x, h, z).setType(Material.AIR, false);
      }
    try {
      if (reload) {
        require(
            y.getString("current").equals(field(pockets, "sharedWorld")),
            "reset canonical world persisted");
        require(field(pockets, "portal") == null, "reset pair stays retired across restart");
        require(
            getServer().getWorld(y.getString("old")) == null,
            "retired reset world is not loaded after restart");
        require(
            !new java.io.File(getServer().getWorldContainer(), y.getString("old")).exists(),
            "retired reset folder is not recreated after restart");
        require(
            !getServer()
                .getLevelDirectory()
                .resolve("dimensions/minecraft")
                .resolve(y.getString("old"))
                .toFile()
                .exists(),
            "retired dimension storage is not recreated after restart");
        require(
            getServer().getWorlds().stream()
                    .filter(w -> w.getName().startsWith("mythic_pocket_"))
                    .count()
                == 1,
            "only one active dimension after reset and restart");
        var saved =
            org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                new java.io.File(mythics.getDataFolder(), "pockets.yml"));
        require(
            !saved.contains("archives")
                && !saved.contains("reset-worlds")
                && !saved.contains("worlds"),
            "historical dimensions are not persisted");
        return;
      }
      Object pair = field(pockets, "portal");
      require(pair != null, "run pockets before pocketsreset");
      World old = ((Location) call(pair, "inside", new Class[] {})).getWorld();
      old.getBlockAt(8, 64, 8).setType(Material.DIAMOND_BLOCK, false);
      Pig stored = old.spawn(new Location(old, 8.5, 65, 8.5), Pig.class);
      stored.setAI(false);
      stored.setCustomName("ResetArchivePig");
      Player guest = fake("ResetGuest", old, 4.5, 64, 4.5).getBukkitEntity();
      guest.setRespawnLocation(new Location(outside, 20.5, 99, 20.5), true);
      guest.getInventory().setItem(4, new ItemStack(Material.DIAMOND, 7));
      org.bukkit.event.Listener cancel =
          new org.bukkit.event.Listener() {
            @org.bukkit.event.EventHandler
            public void teleport(org.bukkit.event.player.PlayerTeleportEvent e) {
              if (e.getPlayer().equals(guest)) e.setCancelled(true);
            }
          };
      getServer().getPluginManager().registerEvents(cancel, this);
      try {
        mythics
            .getCommand("mythics")
            .execute(getServer().getConsoleSender(), "mythics", new String[] {"resetdimension"});
        require(
            field(pockets, "portal") == pair && guest.getWorld() == old,
            "cancelled evacuation preserves current pair and dimension");
      } finally {
        org.bukkit.event.HandlerList.unregisterAll(cancel);
      }
      purge(MythicType.REND);
      Player holder = fake("ResetHolder", outside, 20.5, 99, 20.5).getBukkitEntity();
      grant(holder, MythicType.REND);
      var a =
          (StateStore.Artifact)
              call(field(mythics, "protection"), "held", new Class[] {Player.class}, holder);
      a.charges = 1;
      a.recharge = mythics.states().gameTick;
      long recharge = a.recharge;
      begin(holder, false);
      Object abilities = field(mythics, "abilities");
      require(
          !((Map<?, ?>) field(abilities, "charges")).isEmpty(),
          "Rend charge in progress before reset");
      mythics
          .getCommand("mythics")
          .execute(getServer().getConsoleSender(), "mythics", new String[] {"resetdimension"});
      require(guest.getWorld() == outside, "online reset occupant evacuated despite occupied pair");
      require(
          guest.getInventory().getItem(4).getAmount() == 7,
          "online reset evacuation preserves inventory");
      require(field(pockets, "portal") == null, "reset retires entrance and exit pair");
      require((long) field(pockets, "portalReadyAt") == 0, "reset clears creation cooldown");
      require(((Map<?, ?>) field(pockets, "cooldowns")).isEmpty(), "reset clears transit cooldown");
      require(
          ((Map<?, ?>) field(abilities, "charges")).isEmpty(),
          "reset clears in-progress Rend charge");
      require(
          a.charges == 1
              && a.recharge == recharge
              && ((StateStore.Artifact)
                      call(
                          field(mythics, "protection"), "held", new Class[] {Player.class}, holder))
                  .id.equals(a.id),
          "reset preserves artifact and blink recharge state");
      World fresh = getServer().getWorld((String) field(pockets, "sharedWorld"));
      require(fresh != old, "reset creates a fresh canonical world");
      require(
          fresh.getBlockAt(8, 64, 8).getType().isAir(), "fresh dimension has no archived build");
      require(
          fresh.getBlockAt(8, 63, 8).getType() == Material.WHITE_CONCRETE,
          "fresh dimension has concrete floor");
      require(
          fresh.getBlockAt(8, fresh.getMinHeight(), 8).getType() == Material.BEDROCK,
          "fresh dimension has bedrock bottom");
      require(fresh.getWorldBorder().getSize() == 64, "reset preserves configured border");
      require(
          fresh.getTime() == 6000
              && !fresh.hasStorm()
              && Boolean.FALSE.equals(fresh.getGameRuleValue(GameRule.DO_DAYLIGHT_CYCLE))
              && Boolean.FALSE.equals(fresh.getGameRuleValue(GameRule.DO_MOB_SPAWNING)),
          "reset preserves pocket rules");
      require(getServer().getWorld(old.getName()) == null, "retired world unloaded");
      require(!old.getWorldFolder().exists(), "retired terrain and entities deleted");
      require(
          getServer().getWorlds().stream()
                  .filter(w -> w.getName().startsWith("mythic_pocket_"))
                  .count()
              == 1,
          "one active dimension after reset");
      getDataFolder().mkdirs();
      y.set("old", old.getName());
      y.set("current", fresh.getName());
      y.save(record);
    } finally {
      clearFakes();
    }
  }

  void guardianSplashChecks() throws Exception {
    require(
        getServer().getOnlinePlayers().isEmpty(),
        "guardian check requires an empty isolated server");
    World world = getServer().getWorlds().getFirst();
    List<Cow> targets = new ArrayList<>();
    try {
      for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) world.loadChunk(x, z);
      for (int x = -4; x <= 4; x++)
        for (int z = -2; z <= 10; z++) {
          world.getBlockAt(x, 98, z).setType(Material.STONE, false);
          for (int y = 99; y <= 104; y++) world.getBlockAt(x, y, z).setType(Material.AIR, false);
        }
      purge(MythicType.GUARDIAN);
      var handle = fake("SplashHolder", world, 0, 99, 0);
      Player owner = handle.getBukkitEntity();
      owner.setRotation(0, 30);
      grant(owner, MythicType.GUARDIAN);
      double impactZ = (owner.getEyeLocation().getY() - 99) / Math.tan(Math.toRadians(30));
      for (Location point :
          List.of(
              new Location(world, .95, 99, 1.8),
              new Location(world, 0, 99, 2.5),
              new Location(world, 1.8, 99, impactZ),
              new Location(world, 2.2, 99, impactZ),
              new Location(world, 1.8, 99, impactZ + 1.8),
              new Location(world, -1.7, 99, impactZ))) {
        Cow target = world.spawn(point, Cow.class);
        target.setAI(false);
        targets.add(target);
      }
      world.getBlockAt(-1, 99, (int) impactZ).setType(Material.STONE, false);
      world.getBlockAt(-1, 100, (int) impactZ).setType(Material.STONE, false);
      begin(owner, true);
      Object abilities = field(mythics, "abilities");
      Object charge = ((Map<?, ?>) field(abilities, "charges")).get(owner.getUniqueId());
      var work = charge.getClass().getDeclaredField("work");
      work.setAccessible(true);
      work.setDouble(charge, 60);
      var artifact = mythics.states().artifacts.get((UUID) field(charge, "id"));
      packets(handle);
      call(
          abilities,
          "beam",
          new Class[] {Player.class, charge.getClass(), StateStore.Artifact.class},
          owner,
          charge,
          artifact);
      Settings tuning = (Settings) field(mythics, "settings");
      double beamHealth = Math.max(0, 10 - tuning.value(MythicType.GUARDIAN, "damage"));
      double splashHealth = Math.max(0, 10 - tuning.value(MythicType.GUARDIAN, "impact-damage"));
      require(targets.get(0).getHealth() == beamHealth, "wider ray missed off-center cow");
      require(
          targets.get(1).getHealth() == beamHealth, "direct/splash overlap took duplicate damage");
      require(targets.get(2).getHealth() == splashHealth, "ground impact splash missed nearby cow");
      for (int i = 3; i < targets.size(); i++)
        require(targets.get(i).getHealth() == 10, "outside/diagonal/walled cow damaged: " + i);
      var particles =
          packets(handle).stream()
              .filter(
                  packet ->
                      packet
                          instanceof
                          net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket)
              .map(
                  packet ->
                      (net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket) packet)
              .toList();
      require(
          particles.stream()
              .anyMatch(
                  p ->
                      p.getParticle().getType()
                          == net.minecraft.core.particles.ParticleTypes.SPLASH),
          "missing water splash telegraph");
      require(
          particles.stream()
              .anyMatch(
                  p ->
                      p.getParticle().getType()
                          == net.minecraft.core.particles.ParticleTypes.WHITE_SMOKE),
          "missing steam telegraph");
      call(abilities, "cancelCharge", new Class[] {Player.class}, owner);
      owner.clearActiveItem();
      getLogger()
          .info(
              "NATIVE PASS"
                  + " guardian-wider-ray-ground-splash-no-double-hit-wall-and-radius-exclusions-water-steam");
    } finally {
      targets.forEach(Entity::remove);
      purge(MythicType.GUARDIAN);
      clearFakes();
    }
  }

  void tomusChecks() throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    World world = getServer().getWorlds().getFirst();
    List<Entity> spawned = new ArrayList<>();
    Object abilities = field(mythics, "abilities");
    Settings settings = (Settings) field(mythics, "settings");
    Map<String, Double> previousSettings = new HashMap<>();
    long originalTick = (long) field(abilities, "tick");
    boolean previousPvp = world.getPVP();
    org.bukkit.scoreboard.Team launchTeam = null;
    try {
      for (var entry :
          Map.of("pulse", 1.0 / 3, "damage", 4d, "charge", 3d, "duration", 5d).entrySet()) {
        previousSettings.put(entry.getKey(), settings.value(MythicType.GUARDIAN, entry.getKey()));
        settings.set(
            MythicType.GUARDIAN,
            settings.specs(MythicType.GUARDIAN).stream()
                .filter(s -> s.key().equals(entry.getKey()))
                .findFirst()
                .orElseThrow(),
            entry.getValue());
      }
      world.setPVP(true);
      for (int x = -8; x <= 8; x++)
        for (int z = -2; z <= 12; z++) {
          world.getBlockAt(x, 98, z).setType(Material.STONE, false);
          for (int y = 99; y <= 132; y++) world.getBlockAt(x, y, z).setType(Material.AIR, false);
        }
      purge(MythicType.GUARDIAN);
      var holder = fake("TomusHolder", world, .5, 99, .5);
      holder.connection.handleAcceptPlayerLoad(
          new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
      Player owner = holder.getBukkitEntity();
      owner.setOp(true);
      owner.setRotation(0, 0);
      grant(owner, MythicType.GUARDIAN);
      Cow target = world.spawn(new Location(world, .5, 99, 5.5), Cow.class);
      spawned.add(target);
      target.setAI(false);
      target.getAttribute(Attribute.MAX_HEALTH).setBaseValue(100);
      target.setHealth(100);
      begin(owner, true);
      Object charge = ((Map<?, ?>) field(abilities, "charges")).get(owner.getUniqueId());
      set(charge, "work", 60d);
      var artifact = mythics.states().artifacts.get((UUID) field(charge, "id"));
      packets(holder);
      call(
          abilities,
          "beam",
          new Class[] {Player.class, charge.getClass(), StateStore.Artifact.class},
          owner,
          charge,
          artifact);
      var firstPackets = packets(holder);
      int teamIndex = -1, spawnIndex = -1;
      String teamName = null;
      for (int i = 0; i < firstPackets.size(); i++) {
        Object packet = firstPackets.get(i);
        if (packet
                instanceof net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket team
            && team.getName().startsWith("mi_beam_")) {
          teamIndex = i;
          teamName = team.getName();
          require(
              team.getPlayers().size() == 2, "beam collision team contains both visual entities");
          require(
              team.getParameters().orElseThrow().collisionRule()
                  == net.minecraft.world.scores.Team.CollisionRule.NEVER,
              "beam team disables client collision");
        }
        if (spawnIndex < 0
            && packet instanceof net.minecraft.network.protocol.game.ClientboundAddEntityPacket)
          spawnIndex = i;
      }
      require(
          teamIndex >= 0 && spawnIndex > teamIndex, "collision membership sent before beam spawn");
      guardianPickBounds(holder, firstPackets);
      require(target.getHealth() == 96, "initial beam pulse damage");
      long fired = (long) field(charge, "fired");
      int pulses = 1;
      for (int age = 1; age < 100; age++) {
        double before = target.getHealth();
        target.setNoDamageTicks(20);
        set(abilities, "tick", fired + age);
        call(
            abilities,
            "beam",
            new Class[] {Player.class, charge.getClass(), StateStore.Artifact.class},
            owner,
            charge,
            artifact);
        if (target.getHealth() < before) pulses++;
      }
      require(
          pulses == 15 && target.getHealth() == 40,
          "fifteen full pulses through active hurt cooldown in five seconds");
      packets(holder);
      call(abilities, "cancelCharge", new Class[] {Player.class}, owner);
      final String removedTeam = teamName;
      require(
          packets(holder).stream()
              .anyMatch(
                  packet ->
                      packet
                              instanceof
                              net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket
                                  team
                          && team.getName().equals(removedTeam)
                          && team.getTeamAction()
                              == net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket
                                  .Action.REMOVE),
          "beam collision team removed on end");
      owner.clearActiveItem();

      // Verify normal armour, resistance, absorption, shields and event cancellation remain active.
      var victimHandle = fake("TomusVictim", world, .5, 99, 3.5);
      Player victim = victimHandle.getBukkitEntity();
      victim
          .getInventory()
          .setArmorContents(
              new ItemStack[] {
                new ItemStack(Material.NETHERITE_BOOTS),
                new ItemStack(Material.NETHERITE_LEGGINGS),
                new ItemStack(Material.NETHERITE_CHESTPLATE),
                new ItemStack(Material.NETHERITE_HELMET)
              });
      victimHandle.doTick();
      victimHandle.connection.handleAcceptPlayerLoad(
          new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
      victim.addPotionEffect(
          new org.bukkit.potion.PotionEffect(
              org.bukkit.potion.PotionEffectType.RESISTANCE, 100, 1));
      victim.addPotionEffect(
          new org.bukkit.potion.PotionEffect(
              org.bukkit.potion.PotionEffectType.ABSORPTION, 100, 1));
      victim.setAbsorptionAmount(8);
      victim.setNoDamageTicks(20);
      Object bridge = field(mythics, "nativeBridge");
      call(
          bridge,
          "guardianDamage",
          new Class[] {Player.class, LivingEntity.class, double.class},
          owner,
          victim,
          10d);
      require(
          victim.getHealth() == 20
              && victim.getAbsorptionAmount() < 8
              && victim.getAbsorptionAmount() > 0,
          "armour resistance and absorption mitigate iframe-bypassing damage: health="
              + victim.getHealth()
              + " absorption="
              + victim.getAbsorptionAmount());
      victim.getInventory().setArmorContents(new ItemStack[4]);
      victim.removePotionEffect(org.bukkit.potion.PotionEffectType.RESISTANCE);
      victim.setAbsorptionAmount(0);
      victim.getInventory().setItemInOffHand(new ItemStack(Material.SHIELD));
      victim.setRotation(180, 0);
      victim.startUsingItem(EquipmentSlot.OFF_HAND);
      for (int i = 0; i < 10; i++) victimHandle.doTick();
      victimHandle.setYHeadRot(180);
      require(victimHandle.isBlocking(), "shield fixture finished its blocking delay");
      call(
          bridge,
          "guardianDamage",
          new Class[] {Player.class, LivingEntity.class, double.class},
          owner,
          victim,
          4d);
      require(victim.getHealth() == 20, "shield still blocks guardian damage");
      victim.clearActiveItem();
      var canceller = new org.bukkit.event.Listener() {};
      getServer()
          .getPluginManager()
          .registerEvent(
              org.bukkit.event.entity.EntityDamageEvent.class,
              canceller,
              org.bukkit.event.EventPriority.HIGHEST,
              (listener, event) -> {
                if (((org.bukkit.event.entity.EntityDamageEvent) event).getEntity().equals(victim))
                  ((org.bukkit.event.entity.EntityDamageEvent) event).setCancelled(true);
              },
              this);
      try {
        call(
            bridge,
            "guardianDamage",
            new Class[] {Player.class, LivingEntity.class, double.class},
            owner,
            victim,
            4d);
        require(victim.getHealth() == 20, "cancelled guardian damage preserves health");
      } finally {
        org.bukkit.event.HandlerList.unregisterAll(canceller);
      }
      guardianInterruption(abilities, artifact, holder, victimHandle);
      victim.teleport(new Location(world, 15, 99, .5));

      // All five payloads and actual native airborne gravity/drag, with launch-only team
      // protection.
      target.setHealth(100);
      var team = owner.getScoreboard().registerNewTeam("tomus_launch");
      launchTeam = team;
      team.addEntry(owner.getName());
      team.addEntry(target.getUniqueId().toString());
      Object geysers = field(abilities, "geysers");
      for (int pressure = 1; pressure <= 5; pressure++) {
        target.teleport(new Location(world, .5, 99.01, 5.5));
        target.setVelocity(new org.bukkit.util.Vector());
        Object columns =
            call(
                geysers,
                "columns",
                new Class[] {
                  org.bukkit.block.Block.class, int.class, java.util.random.RandomGenerator.class
                },
                world.getBlockAt(0, 98, 5),
                pressure,
                new Random(123));
        packets(holder);
        call(geysers, "erupt", new Class[] {Player.class, List.class}, owner, columns);
        final int expectedPressure = pressure;
        require(
            packets(holder).stream()
                .anyMatch(
                    packet ->
                        packet
                                instanceof
                                net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket
                                    particle
                            && particle.getParticle()
                                instanceof
                                net.minecraft.core.particles.GeyserParticleOptions options
                            && options.getType()
                                == net.minecraft.core.particles.ParticleTypes.GEYSER
                            && options.waterBlocks() == expectedPressure),
            "native geyser payload pressure " + pressure);
        require(target.getHealth() == 100, "protected target takes no geyser damage");
        var nativeTarget = ((org.bukkit.craftbukkit.entity.CraftLivingEntity) target).getHandle();
        double apex = target.getLocation().getY();
        for (int i = 0; i < 100; i++) {
          nativeTarget.travel(net.minecraft.world.phys.Vec3.ZERO);
          apex = Math.max(apex, target.getLocation().getY());
          if (nativeTarget.getDeltaMovement().y <= 0) break;
        }
        require(
            Math.abs(apex - (99.01 + 5 * pressure)) < .15,
            "native geyser apex pressure " + pressure + ": " + apex);
        target.teleport(new Location(world, .5, 99.01, 5.5));
        target.setNoDamageTicks(0);
        team.removeEntry(target.getUniqueId().toString());
        call(geysers, "erupt", new Class[] {Player.class, List.class}, owner, columns);
        require(
            target.getHealth()
                == 100
                    - ((com.mythicitems.Settings) field(mythics, "settings"))
                        .value(MythicType.GUARDIAN, "geyser-damage")
                    - ((com.mythicitems.Settings) field(mythics, "settings"))
                            .value(MythicType.GUARDIAN, "geyser-pressure-damage")
                        * pressure,
            "one native geyser damage hit at pressure " + pressure);
        target.setHealth(100);
        team.addEntry(target.getUniqueId().toString());
      }
      target.teleport(new Location(world, .5, 99.01, 5.5));
      target.setNoDamageTicks(0);
      target.setVelocity(new org.bukkit.util.Vector());
      team.removeEntry(target.getUniqueId().toString());
      var geyserCancel = new org.bukkit.event.Listener() {};
      getServer()
          .getPluginManager()
          .registerEvent(
              org.bukkit.event.entity.EntityDamageEvent.class,
              geyserCancel,
              org.bukkit.event.EventPriority.HIGHEST,
              (listener, event) -> {
                if (((org.bukkit.event.entity.EntityDamageEvent) event).getEntity().equals(target))
                  ((org.bukkit.event.entity.EntityDamageEvent) event).setCancelled(true);
              },
              this);
      try {
        Object columns =
            call(
                geysers,
                "columns",
                new Class[] {
                  org.bukkit.block.Block.class, int.class, java.util.random.RandomGenerator.class
                },
                world.getBlockAt(0, 98, 5),
                1,
                new Random(123));
        call(geysers, "erupt", new Class[] {Player.class, List.class}, owner, columns);
        require(
            target.getHealth() == 100 && target.getVelocity().getY() == 0,
            "cancelled native geyser causes neither damage nor launch");
      } finally {
        org.bukkit.event.HandlerList.unregisterAll(geyserCancel);
      }
      Object selfColumns =
          call(
              geysers,
              "columns",
              new Class[] {
                org.bukkit.block.Block.class, int.class, java.util.random.RandomGenerator.class
              },
              world.getBlockAt(0, 98, 0),
              1,
              new Random(123));
      owner.setVelocity(new org.bukkit.util.Vector(.2, 0, -.1));
      double ownerHealth = owner.getHealth();
      call(geysers, "erupt", new Class[] {Player.class, List.class}, owner, selfColumns);
      require(
          owner.getHealth() == ownerHealth
              && owner.getVelocity().getY() > 0
              && Math.abs(owner.getVelocity().getX() - .2) < .001,
          "caster launched without attack damage and retains horizontal velocity");
      getLogger()
          .info(
              "NATIVE PASS tomus: 15 iframe pulses, mitigation/shields/cancellation, collision"
                  + " packets, five geyser payloads and native launch apexes");
    } finally {
      set(abilities, "tick", originalTick);
      world.setPVP(previousPvp);
      if (launchTeam != null) launchTeam.unregister();
      for (var entry : previousSettings.entrySet())
        settings.set(
            MythicType.GUARDIAN,
            settings.specs(MythicType.GUARDIAN).stream()
                .filter(s -> s.key().equals(entry.getKey()))
                .findFirst()
                .orElseThrow(),
            entry.getValue());
      spawned.forEach(Entity::remove);
      purge(MythicType.GUARDIAN);
      clearFakes();
    }
  }

  private void guardianPickBounds(ServerPlayer holder, List<Object> packets) {
    var spawn = packets.stream()
        .filter(ClientboundBundlePacket.class::isInstance)
        .map(ClientboundBundlePacket.class::cast)
        .filter(bundle -> bundle.subPackets().iterator().next() instanceof ClientboundAddEntityPacket add
            && add.getType() == EntityTypes.GUARDIAN)
        .findFirst().orElseThrow();
    var contents = spawn.subPackets().iterator();
    var guardian = (ClientboundAddEntityPacket) contents.next();
    var scale = (ClientboundUpdateAttributesPacket) contents.next();
    var metadata = (ClientboundSetEntityDataPacket) contents.next();
    var attribute = scale.getValues().getFirst();
    require(scale.getEntityId() == guardian.getId() && attribute.attribute() == Attributes.SCALE
        && attribute.base() == .0625, "minimum scale is sent with the Guardian spawn");
    require(metadata.id() == guardian.getId()
        && metadata.packedItems().stream().anyMatch(value -> value.value() == Pose.SWIMMING),
        "spawn applies pose after scale to refresh the client hitbox immediately");
    var center = new Vec3(guardian.getX(), guardian.getY(), guardian.getZ());
    var ghost = EntityTypes.GUARDIAN.getDimensions().scale((float) attribute.base()).makeBoundingBox(center);
    var caster = holder.getBoundingBox();
    require(caster.contains(ghost.getMinPosition()) && caster.contains(ghost.getMaxPosition()),
        "beam source hitbox is enclosed by caster hitbox");
    Vec3 end = ghost.getCenter();
    for (var offset : List.of(new Vec3(2, 0, 0), new Vec3(-2, 0, 0), new Vec3(0, 0, 2),
        new Vec3(0, 0, -2), new Vec3(0, 2, 0))) {
      var start = end.add(offset);
      require(caster.clip(start, end).orElseThrow().distanceToSqr(start)
          < ghost.clip(start, end).orElseThrow().distanceToSqr(start),
          "incoming attack ray picks caster before beam source");
    }
  }

  private void guardianInterruption(
      Object abilities, StateStore.Artifact artifact, ServerPlayer holder, ServerPlayer attacker)
      throws Exception {
    Player owner = holder.getBukkitEntity();
    var charges = (Map<?, ?>) field(abilities, "charges");
    var wall = owner.getWorld().getBlockAt(0, 100, 8);
    wall.setType(Material.OAK_PLANKS);
    artifact.cooldowns.clear();
    owner.setRotation(0, 0);
    holder.setYHeadRot(0);
    attacker.getBukkitEntity().teleport(new Location(owner.getWorld(), .5, 99, 2.5, 180, 0));
    acceptTeleport(attacker);
    begin(owner, true);
    Object charge = charges.get(owner.getUniqueId());
    var beamTypes = new Class<?>[] {Player.class, charge.getClass(), StateStore.Artifact.class};
    set(charge, "work", 60d);
    call(abilities, "beam", beamTypes, owner, charge, artifact);
    require(field(charge, "block") != null, "firing beam tracks a mining crack");
    var cooldowns = Map.copyOf(artifact.cooldowns);
    var attack = new ServerboundAttackPacket(holder.getId());
    double health = owner.getHealth();

    var canceller = new org.bukkit.event.Listener() {};
    getServer().getPluginManager().registerEvent(
        org.bukkit.event.entity.EntityDamageByEntityEvent.class, canceller,
        org.bukkit.event.EventPriority.HIGHEST,
        (listener, event) -> ((org.bukkit.event.entity.EntityDamageByEntityEvent) event).setCancelled(true),
        this);
    try {
      attacker.connection.handleAttack(attack);
      require(charges.get(owner.getUniqueId()) == charge && owner.getHealth() == health,
          "cancelled melee leaves beam firing");
    } finally {
      org.bukkit.event.HandlerList.unregisterAll(canceller);
    }

    owner.clearActiveItem();
    owner.getInventory().setItemInOffHand(new ItemStack(Material.SHIELD));
    owner.startUsingItem(EquipmentSlot.OFF_HAND);
    for (int i = 0; i < 10; i++) holder.doTick();
    require(holder.isBlocking(), "caster shield test has an active shield");
    attacker.connection.handleAttack(attack);
    require(charges.get(owner.getUniqueId()) == charge && owner.getHealth() == health,
        "fully blocked melee leaves beam firing");

    owner.clearActiveItem();
    owner.getInventory().setItemInOffHand(null);
    owner.startUsingItem(EquipmentSlot.HAND);
    holder.invulnerableTime = 0;
    packets(attacker);
    attacker.connection.handleAttack(attack);
    require(owner.getHealth() < health, "incoming native melee hits caster during beam");
    require(charges.isEmpty() && !owner.hasActiveItem() && field(charge, "block") == null
        && packets(attacker).stream().anyMatch(ClientboundRemoveEntitiesPacket.class::isInstance),
        "melee immediately clears beam visuals, crack and active item");
    require(artifact.cooldowns.equals(cooldowns), "interruption retains spent cooldown");

    artifact.cooldowns.clear();
    begin(owner, true);
    Object released = charges.get(owner.getUniqueId());
    set(released, "work", 60d);
    call(abilities, "beam", beamTypes, owner, released, artifact);
    packets(attacker);
    holder.releaseUsingItem();
    require(charges.isEmpty() && !owner.hasActiveItem() && field(released, "block") == null
        && packets(attacker).stream().anyMatch(ClientboundRemoveEntitiesPacket.class::isInstance),
        "native release clears the beam before the next tick");

    artifact.cooldowns.clear();
    begin(owner, true);
    Object charging = charges.get(owner.getUniqueId());
    set(charging, "work", 30d);
    holder.invulnerableTime = 0;
    attacker.connection.handleAttack(attack);
    require(charges.get(owner.getUniqueId()) == charging && (boolean) field(charging, "suspended"),
        "melee suspends an incomplete beam charge");
    for (int i = 0; i < 20; i++) call(abilities, "tick", new Class[] {});
    require((double) field(charging, "work") == 15, "interrupted charge decays as before");
    call(abilities, "cancelCharge", new Class[] {Player.class}, owner);
    owner.clearActiveItem();
    wall.setType(Material.AIR);
  }

  void gardenBenchmark(String label) throws Exception {
    require(
        getServer().getOnlinePlayers().isEmpty(), "benchmark requires an empty isolated server");
    require(label.matches("[a-z]+"), "benchmark label must contain lowercase letters only");
    require(
        !new java.io.File(getServer().getWorldContainer(), "mythic-benchmark-" + label).exists(),
        "benchmark needs fresh terrain; use a new label");
    World world =
        new WorldCreator("mythic-benchmark-" + label)
            .seed(42)
            .generator(
                new org.bukkit.generator.ChunkGenerator() {
                  @Override
                  public void generateNoise(
                      org.bukkit.generator.WorldInfo info,
                      Random random,
                      int chunkX,
                      int chunkZ,
                      ChunkData data) {
                    data.setRegion(0, 62, 0, 16, 63, 16, Material.STONE);
                    data.setRegion(0, 63, 0, 16, 64, 16, Material.DIRT);
                  }
                })
            .createWorld();
    world.setTime(14000);
    Object terrain = field(field(mythics, "abilities"), "terrain");
    Deque<?> jobs = (Deque<?>) field(terrain, "jobs");
    require(jobs.isEmpty(), "benchmark requires an empty terrain queue");
    for (int radius : new int[] {48, 128}) {
      Location origin = new Location(world, radius == 48 ? 0 : 512, 64, 0);
      for (int x = origin.getBlockX() - radius - 18; x <= origin.getBlockX() + radius + 18; x += 16)
        for (int z = -radius - 18; z <= radius + 18; z += 16) world.loadChunk(x >> 4, z >> 4);
      int chunks = world.getLoadedChunks().length;
      long start = System.nanoTime();
      List<?> bands =
          (List<?>)
              call(
                  terrain,
                  "gardenPlan",
                  new Class[] {Location.class, int.class, long.class, int.class},
                  origin,
                  radius,
                  42L,
                  16);
      call(
          terrain,
          "queueGardenBand",
          new Class[] {Location.class, int.class, long.class, List.class, int.class},
          origin,
          radius,
          42L,
          bands,
          0);
      long planned = System.nanoTime() - start;
      int ticks = 0;
      long work = 0, maximum = 0;
      while (!jobs.isEmpty() && ticks < 100000) {
        start = System.nanoTime();
        call(terrain, "tick", new Class[] {});
        long elapsed = System.nanoTime() - start;
        work += elapsed;
        maximum = Math.max(maximum, elapsed);
        ticks++;
      }
      require(jobs.isEmpty(), "benchmark did not finish");
      require(world.getLoadedChunks().length == chunks, "benchmark forced chunk loads");
      getLogger()
          .info(
              String.format(
                  Locale.ROOT,
                  "GARDEN BENCHMARK %s radius=%d seed=42 density=16 ticks=%d plan-ms=%.3f"
                      + " work-ms=%.3f max-tick-ms=%.3f",
                  label,
                  radius,
                  ticks,
                  planned / 1e6,
                  work / 1e6,
                  maximum / 1e6));
    }
  }

  private net.minecraft.server.level.ServerPlayer fake(
      String name, World world, double x, double y, double z) throws Exception {
    return fake(UUID.randomUUID(), name, world, x, y, z);
  }

  private net.minecraft.server.level.ServerPlayer fake(
      UUID id, String name, World world, double x, double y, double z) throws Exception {
    var server = ((org.bukkit.craftbukkit.CraftServer) getServer()).getServer();
    var level = ((org.bukkit.craftbukkit.CraftWorld) world).getHandle();
    var profile = new com.mojang.authlib.GameProfile(id, name);
    var player =
        new net.minecraft.server.level.ServerPlayer(
            server, level, profile, net.minecraft.server.level.ClientInformation.createDefault());
    var connection =
        new net.minecraft.network.Connection(
            net.minecraft.network.protocol.PacketFlow.SERVERBOUND) {
          @Override
          public void send(
              net.minecraft.network.protocol.Packet<?> packet,
              io.netty.channel.ChannelFutureListener listener,
              boolean flush) {
            if (flush) channel.writeAndFlush(packet);
            else channel.write(packet);
          }

          @Override
          public void send(net.minecraft.network.protocol.Packet<?> packet) {
            channel.writeAndFlush(packet);
          }

          @Override
          public void send(
              net.minecraft.network.protocol.Packet<?> packet,
              io.netty.channel.ChannelFutureListener listener) {
            channel.writeAndFlush(packet);
          }
        };
    var channel = new io.netty.channel.embedded.EmbeddedChannel();
    channel.pipeline().addLast("packet_handler", new io.netty.channel.ChannelDuplexHandler());
    connection.channel = channel;
    player.connection =
        new net.minecraft.server.network.ServerGamePacketListenerImpl(
            server,
            connection,
            player,
            net.minecraft.server.network.CommonListenerCookie.createInitial(profile, false));
    connection.savedPlayerForLegacyEvents = player;
    player.setPos(x, y, z);
    player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
    var list = server.getPlayerList();
    ((List) field(list, "players")).add(player);
    ((Map) field(list, "playersByUUID")).put(player.getUUID(), player);
    ((Map) field(list, "playersByName")).put(name.toLowerCase(Locale.ROOT), player);
    fakes.add(player);
    level.addNewPlayer(player);
    player.getBukkitEntity().getInventory().setHelmet(new ItemStack(Material.IRON_HELMET));
    return player;
  }

  static List<Object> packets(net.minecraft.server.level.ServerPlayer player) {
    var channel = (io.netty.channel.embedded.EmbeddedChannel) player.connection.connection.channel;
    channel.runPendingTasks();
    channel.flushOutbound();
    List<Object> result = new ArrayList<>();
    Object packet;
    while ((packet = channel.readOutbound()) != null) result.add(packet);
    return result;
  }

  private void clearFakes() throws Exception {
    var server = ((org.bukkit.craftbukkit.CraftServer) getServer()).getServer();
    var list = server.getPlayerList();
    for (var player : fakes) {
      var bukkit = player.getBukkitEntity();
      if (bukkit.getWorld().getName().startsWith("mythic_pocket_"))
        require(
            bukkit.teleport(new Location(getServer().getWorlds().getFirst(), 20, 99, 20)),
            "fake exits pocket before cleanup");
      getServer()
          .getPluginManager()
          .callEvent(
              new org.bukkit.event.player.PlayerQuitEvent(
                  bukkit, net.kyori.adventure.text.Component.empty()));
      ((List) field(list, "players")).remove(player);
      ((Map) field(list, "playersByUUID")).remove(player.getUUID());
      ((Map) field(list, "playersByName"))
          .remove(player.getGameProfile().name().toLowerCase(Locale.ROOT));
      player.discard();
      ((io.netty.channel.embedded.EmbeddedChannel) player.connection.connection.channel)
          .finishAndReleaseAll();
    }
    fakes.clear();
  }

  private void blinkPathChecks() throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    World world = getServer().getWorlds().getFirst();
    Object pockets = field(mythics, "pockets");
    Settings settings = (Settings) field(mythics, "settings");
    var distanceSpec =
        settings.specs(MythicType.REND).stream()
            .filter(s -> s.key().equals("distance"))
            .findFirst()
            .orElseThrow();
    double previousDistance = settings.value(MythicType.REND, "distance");
    var border = world.getWorldBorder();
    Location previousCenter = border.getCenter();
    double previousSize = border.getSize();
    Map<org.bukkit.block.Block, BlockData> terrain = new LinkedHashMap<>();
    for (int x = 158; x <= 170; x++)
      for (int z = 158; z <= 170; z++)
        for (int y = 98; y <= 110; y++) {
          var block = world.getBlockAt(x, y, z);
          terrain.put(block, block.getBlockData());
        }
    try {
      purge(MythicType.REND);
      settings.set(MythicType.REND, distanceSpec, 8);
      var handle = fake("BlinkPaths", world, 160.5, 99, 160.5);
      Player player = handle.getBukkitEntity();
      player.setOp(true);
      grant(player, MythicType.REND);
      var artifact =
          (StateStore.Artifact)
              call(field(mythics, "protection"), "held", new Class[] {Player.class}, player);
      Location start = new Location(world, 160.5, 99, 160.5, -90, 0);

      for (Material material :
          List.of(
              Material.WATER,
              Material.COBWEB,
              Material.SHORT_GRASS,
              Material.TALL_GRASS,
              Material.SEAGRASS)) {
        clearBlinkTerrain(terrain.keySet());
        for (int x = 161; x <= 166; x++) world.getBlockAt(x, 99, 160).setType(material, false);
        player.teleport(start);
        require(
            (boolean) call(pockets, "blink", new Class[] {Player.class}, player),
            "blink through " + material);
        require(
            Math.abs(player.getLocation().getX() - 168.5) < .001,
            "full distance through " + material);
      }
      clearBlinkTerrain(terrain.keySet());
      world
          .getBlockAt(163, 99, 160)
          .setBlockData(
              Bukkit.createBlockData(
                  "minecraft:oak_trapdoor[open=true,waterlogged=true,facing=north]"),
              false);
      player.teleport(start);
      require(
          (boolean) call(pockets, "blink", new Class[] {Player.class}, player),
          "waterlogged open trapdoor");
      require(
          Math.abs(player.getLocation().getX() - 168.5) < .001,
          "waterlogged shape does not block empty space");

      clearBlinkTerrain(terrain.keySet());
      for (int y = 99; y <= 100; y++) {
        world.getBlockAt(159, y, 160).setType(Material.STONE, false);
        world.getBlockAt(161, y, 160).setType(Material.STONE, false);
        world.getBlockAt(160, y, 159).setType(Material.STONE, false);
        world.getBlockAt(160, y, 161).setType(Material.STONE, false);
      }
      player.teleport(new Location(world, 160.3, 99, 160.5, 0, -90));
      require(
          (boolean) call(pockets, "blink", new Class[] {Player.class}, player),
          "upward blink while touching hole wall");
      require(Math.abs(player.getLocation().getY() - 107) < .001, "full upward blink from hole");

      clearBlinkTerrain(terrain.keySet());
      for (int x = 161; x <= 166; x++)
        world
            .getBlockAt(x, 99, 160)
            .setBlockData(Bukkit.createBlockData("minecraft:stone_slab[type=bottom]"), false);
      player.teleport(start.clone().add(0, .5, 0));
      require(
          (boolean) call(pockets, "blink", new Class[] {Player.class}, player),
          "blink above slabs");
      require(
          Math.abs(player.getLocation().getX() - 168.5) < .001, "actual partial collision shape");

      clearBlinkTerrain(terrain.keySet());
      world
          .getBlockAt(163, 99, 160)
          .setBlockData(
              Bukkit.createBlockData("minecraft:oak_trapdoor[open=true,facing=west]"), false);
      player.teleport(start);
      require(
          (boolean) call(pockets, "blink", new Class[] {Player.class}, player),
          "blink stops at thin trapdoor");
      require(
          player.getLocation().getX() > 162.6 && player.getLocation().getX() < 163.6,
          "cannot cross thin collision shape");

      clearBlinkTerrain(terrain.keySet());
      world.getBlockAt(163, 99, 160).setType(Material.STONE, false);
      player.teleport(start);
      int charges = artifact.charges;
      call(
          pockets,
          "activate",
          new Class[] {
            Player.class, UUID.class, Class.forName("com.mythicitems.PocketDimensions$Action")
          },
          player,
          artifact.id,
          blinkAction());
      require(
          Math.abs(player.getLocation().getX() - 162.7) < .001,
          "shortened blink stops before wall");
      require(artifact.charges == charges - 1, "shortened blink spends one charge");
      call(
          pockets,
          "activate",
          new Class[] {
            Player.class, UUID.class, Class.forName("com.mythicitems.PocketDimensions$Action")
          },
          player,
          artifact.id,
          blinkAction());
      require(artifact.charges == charges - 1, "under quarter block does not spend charge");

      player.teleport(start);
      var cancellation = new org.bukkit.event.Listener() {};
      getServer()
          .getPluginManager()
          .registerEvent(
              org.bukkit.event.player.PlayerTeleportEvent.class,
              cancellation,
              org.bukkit.event.EventPriority.HIGHEST,
              (listener, event) -> {
                if (((org.bukkit.event.player.PlayerTeleportEvent) event)
                    .getPlayer()
                    .equals(player))
                  ((org.bukkit.event.player.PlayerTeleportEvent) event).setCancelled(true);
              },
              this);
      try {
        call(
            pockets,
            "activate",
            new Class[] {
              Player.class, UUID.class, Class.forName("com.mythicitems.PocketDimensions$Action")
            },
            player,
            artifact.id,
            blinkAction());
        require(
            artifact.charges == charges - 1 && player.getLocation().distanceSquared(start) < .001,
            "cancelled blink preserves charge and position");
      } finally {
        org.bukkit.event.HandlerList.unregisterAll(cancellation);
      }

      clearBlinkTerrain(terrain.keySet());
      world.getBlockAt(160, 103, 160).setType(Material.STONE, false);
      player.teleport(start.clone().setDirection(new org.bukkit.util.Vector(0, 1, 0)));
      require(
          (boolean) call(pockets, "blink", new Class[] {Player.class}, player),
          "shortened upward blink");
      require(
          Math.abs(player.getBoundingBox().getMaxY() - 103) < .001,
          "full body stops below ceiling");

      clearBlinkTerrain(terrain.keySet());
      border.setCenter(160.5, 160.5);
      border.setSize(6);
      player.teleport(start);
      require(
          (boolean) call(pockets, "blink", new Class[] {Player.class}, player),
          "shortened border blink");
      require(
          player.getBoundingBox().getMaxX() <= 163.5 && player.getLocation().getX() > 163.1,
          "body stays within border");
      getLogger()
          .info(
              "NATIVE PASS blink collision shapes, fluids, vegetation, hole walls, slabs, thin"
                  + " obstacles, shortened movement, charge accounting and borders");
    } finally {
      border.setCenter(previousCenter);
      border.setSize(previousSize);
      settings.set(MythicType.REND, distanceSpec, previousDistance);
      clearFakes();
      purge(MythicType.REND);
      terrain.forEach((block, data) -> block.setBlockData(data, false));
    }
  }

  private void clearBlinkTerrain(Collection<org.bukkit.block.Block> blocks) {
    for (var block : blocks)
      block.setType(block.getY() == 98 ? Material.STONE : Material.AIR, false);
  }

  private Object blinkAction() throws Exception {
    var constructor =
        Class.forName("com.mythicitems.PocketDimensions$Action")
            .getDeclaredConstructor(boolean.class, UUID.class);
    constructor.setAccessible(true);
    return constructor.newInstance(false, null);
  }

  private void rendDashChecks() throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    World w = getServer().getWorlds().getFirst();
    w.setPVP(true);
    for (int x = -4; x <= 4; x++)
      for (int z = -4; z <= 12; z++) {
        w.getBlockAt(x, 98, z).setType(Material.STONE);
        for (int y = 99; y < 110; y++) w.getBlockAt(x, y, z).setType(Material.AIR);
      }
    Object pockets = field(mythics, "pockets");
    Settings settings = (Settings) field(mythics, "settings");
    double distance = settings.value(MythicType.REND, "distance");
    double expectedHealth = 20 - settings.value(MythicType.REND, "damage");
    try {
      var attacker = fake("DashAttacker", w, .5, 99, .5);
      Player p = attacker.getBukkitEntity();
      p.setOp(true);
      p.setRotation(0, 0);
      var victimHandle = fake("DashVictim", w, .5, 99, 3.5);
      Player victim = victimHandle.getBukkitEntity();
      var missed = fake("DashMissed", w, 2.5, 99, 3.5).getBukkitEntity();
      Pig pig = w.spawn(new Location(w, .5, 99, 4.5), Pig.class);
      pig.setAI(false);
      try {
        ItemStack[] armour = {
          new ItemStack(Material.NETHERITE_BOOTS),
          new ItemStack(Material.NETHERITE_LEGGINGS),
          new ItemStack(Material.NETHERITE_CHESTPLATE),
          new ItemStack(Material.NETHERITE_HELMET)
        };
        for (var piece : armour)
          piece.addUnsafeEnchantment(org.bukkit.enchantments.Enchantment.PROTECTION, 4);
        victim.getInventory().setArmorContents(armour);
        victimHandle.doTick();
        victimHandle.connection.handleAcceptPlayerLoad(
            new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        require(
            victim.getAttribute(Attribute.ARMOR).getValue() == 20, "full armour fixture active");
        victim.addPotionEffect(
            new org.bukkit.potion.PotionEffect(
                org.bukkit.potion.PotionEffectType.RESISTANCE, 200, 4));
        victim.addPotionEffect(
            new org.bukkit.potion.PotionEffect(
                org.bukkit.potion.PotionEffectType.ABSORPTION, 200, 1));
        victim.setAbsorptionAmount(8);
        victim.setNoDamageTicks(20);
        packets(victimHandle);
        var teleports = new org.bukkit.event.Listener() {};
        getServer()
            .getPluginManager()
            .registerEvent(
                org.bukkit.event.player.PlayerTeleportEvent.class,
                teleports,
                org.bukkit.event.EventPriority.HIGHEST,
                (listener, e) -> {
                  if (((org.bukkit.event.player.PlayerTeleportEvent) e).getPlayer().equals(p))
                    ((org.bukkit.event.player.PlayerTeleportEvent) e).setCancelled(true);
                },
                this);
        try {
          require(
              !(boolean) call(pockets, "blink", new Class[] {Player.class}, p),
              "cancelled dash fails");
        } finally {
          org.bukkit.event.HandlerList.unregisterAll(teleports);
        }
        require(
            victim.getHealth() == 20
                && !victim.hasPotionEffect(org.bukkit.potion.PotionEffectType.BLINDNESS),
            "cancelled teleport cannot damage or blind");
        require(
            packets(victimHandle).stream()
                .noneMatch(
                    packet ->
                        packet
                            instanceof
                            net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket),
            "cancelled teleport has no trail");
        require((boolean) call(pockets, "blink", new Class[] {Player.class}, p), "successful dash");
        require(
            Math.abs(victim.getHealth() - expectedHealth) < .001,
            "configured true damage through armour, resistance, enchantments and hurt cooldown");
        require(victim.getAbsorptionAmount() == 8, "true damage does not consume absorption");
        require(
            victim.getPotionEffect(org.bukkit.potion.PotionEffectType.BLINDNESS).getDuration()
                == (int) (20 * settings.value(MythicType.REND, "blindness")),
            "configured blindness duration");
        require(
            missed.getHealth() == 20
                && !missed.hasPotionEffect(org.bukkit.potion.PotionEffectType.BLINDNESS),
            "near miss is unaffected");
        require(pig.getHealth() == 10, "non-player contact only plays the sound");
        var output = packets(victimHandle);
        for (var type :
            List.of(
                net.minecraft.core.particles.ParticleTypes.END_ROD,
                net.minecraft.core.particles.ParticleTypes.TOTEM_OF_UNDYING)) {
          var line =
              output.stream()
                  .filter(
                      packet ->
                          packet
                                  instanceof
                                  net.minecraft.network.protocol.game
                                          .ClientboundLevelParticlesPacket
                                      particles
                              && particles.getParticle().getType() == type)
                  .toList();
          require(line.size() == Math.ceil(distance / .25) + 1, "particle line samples: " + type);
          for (Object packet : line) {
            var particles =
                (net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket) packet;
            require(
                Math.abs(particles.getX() - .5) < .001
                    && particles.getZ() >= .5
                    && particles.getZ() <= .5 + distance,
                "straight teleport trail");
          }
        }
        require(
            output.stream()
                    .filter(
                        packet ->
                            packet
                                    instanceof
                                    net.minecraft.network.protocol.game.ClientboundSoundPacket sound
                                && sound
                                    .getSound()
                                    .value()
                                    .location()
                                    .toString()
                                    .equals("minecraft:entity.evoker_fangs.attack"))
                    .count()
                == 2,
            "one fangs sound per crossed entity");
        pig.remove();
        p.teleport(new Location(w, .5, 99, .5, 0, 0));
        victim.removePotionEffect(org.bukkit.potion.PotionEffectType.BLINDNESS);
        var protectedHit = new org.bukkit.event.Listener() {};
        getServer()
            .getPluginManager()
            .registerEvent(
                org.bukkit.event.entity.EntityDamageEvent.class,
                protectedHit,
                org.bukkit.event.EventPriority.HIGHEST,
                (listener, e) -> {
                  if (((org.bukkit.event.entity.EntityDamageEvent) e).getEntity().equals(victim))
                    ((org.bukkit.event.entity.EntityDamageEvent) e).setCancelled(true);
                },
                this);
        try {
          require(
              (boolean) call(pockets, "blink", new Class[] {Player.class}, p),
              "dash still moves when damage is protected");
          require(
              victim.getHealth() == expectedHealth
                  && !victim.hasPotionEffect(org.bukkit.potion.PotionEffectType.BLINDNESS),
              "protected damage prevents blindness");
        } finally {
          org.bukkit.event.HandlerList.unregisterAll(protectedHit);
        }
        p.teleport(new Location(w, .5, 99, .5, 0, 0));
        w.setPVP(false);
        require(
            (boolean) call(pockets, "blink", new Class[] {Player.class}, p),
            "dash works with PvP disabled");
        require(
            victim.getHealth() == expectedHealth
                && !victim.hasPotionEffect(org.bukkit.potion.PotionEffectType.BLINDNESS),
            "PvP rules preserved");
      } finally {
        pig.remove();
      }
    } finally {
      w.setPVP(true);
      clearFakes();
    }
  }

  private void closedExitChecks(boolean prepare) throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    Object pockets = field(mythics, "pockets");
    try {
      if (prepare) {
        Object pair = field(pockets, "portal");
        require(pair != null, "pair exists before closing for restart");
        Location out = (Location) call(pair, "outside", new Class[] {});
        for (int x = -1; x <= 1; x++)
          for (int z = -1; z <= 1; z++) {
            out.getWorld()
                .getBlockAt(out.getBlockX() + x, out.getBlockY() - 1, out.getBlockZ() + z)
                .setType(Material.STONE);
            for (int y = 0; y < 4; y++)
              out.getWorld()
                  .getBlockAt(out.getBlockX() + x, out.getBlockY() + y, out.getBlockZ() + z)
                  .setType(Material.AIR);
          }
        Player closer =
            fake("PocketCloser", out.getWorld(), out.getX(), out.getY(), out.getZ())
                .getBukkitEntity();
        closer.setRotation(0, 90);
        call(
            pockets,
            "close",
            new Class[] {Player.class, UUID.class},
            closer,
            call(pair, "id", new Class[] {}));
        require(field(pockets, "portal") == null, "closed pair saved without linked entrance");
      } else {
        require(field(pockets, "portal") == null, "closed pair remains absent after restart");
        Location exit = (Location) field(pockets, "exit");
        require(exit != null && exit.getWorld() != null, "unlinked exit anchor restored");
        exit.getWorld().loadChunk(exit.getBlockX() >> 4, exit.getBlockZ() >> 4);
        Player returning =
            fake("ReturningGuest", exit.getWorld(), exit.getX(), exit.getY(), exit.getZ())
                .getBukkitEntity();
        World outside = getServer().getWorlds().getFirst();
        for (int x = 18; x <= 22; x++)
          for (int z = 18; z <= 22; z++) {
            outside.getBlockAt(x, 98, z).setType(Material.STONE);
            for (int y = 99; y < 104; y++) outside.getBlockAt(x, y, z).setType(Material.AIR);
          }
        returning.setRespawnLocation(new Location(outside, 20.5, 99, 20.5), true);
        require(returning.getRespawnLocation(true) != null, "personal spawn fixture valid");
        returning.getInventory().setItem(4, new ItemStack(Material.DIAMOND, 7));
        call(
            pockets,
            "join",
            new Class[] {org.bukkit.event.player.PlayerJoinEvent.class},
            new org.bukkit.event.player.PlayerJoinEvent(
                returning, net.kyori.adventure.text.Component.empty()));
        require(returning.getWorld() == exit.getWorld(), "returning player waits to use exit");
        Class<?> pairType =
            Arrays.stream(pockets.getClass().getDeclaredClasses())
                .filter(c -> c.getSimpleName().equals("Portal"))
                .findFirst()
                .orElseThrow();
        call(
            pockets,
            "cross",
            new Class[] {pairType, Location.class, Location.class, boolean.class},
            null,
            exit,
            null,
            false);
        require(
            returning.getWorld() == outside
                && returning.getLocation().distance(new Location(outside, 20.5, 99, 20.5)) < 2,
            "returning guest exits to personal spawn after closed-world restart: "
                + returning.getLocation());
        require(
            returning.getInventory().getItem(4).getAmount() == 7,
            "returning guest keeps inventory");
        require(returning.getVelocity().getY() > .59, "returning guest receives launch momentum");
      }
    } finally {
      clearFakes();
    }
  }

  private static void expirePortalCreation(Object pockets) throws Exception {
    var ready = pockets.getClass().getDeclaredField("portalReadyAt");
    ready.setAccessible(true);
    ready.setLong(pockets, 0);
  }

  void acknowledgeWorldLoad(net.minecraft.server.level.ServerPlayer handle) {
    var channel = (io.netty.channel.embedded.EmbeddedChannel) handle.connection.connection.channel;
    channel.runPendingTasks();
    var packet = new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket();
    channel.writeInbound(packet);
    channel.readInbound();
    handle.connection.handleAcceptPlayerLoad(packet);
  }

  void acceptTeleport(net.minecraft.server.level.ServerPlayer handle) throws Exception {
    handle.connection.handleAcceptTeleportPacket(
        new net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket(
            (int) field(handle.connection, "awaitingTeleport")));
  }

  private void pocketChecks() throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    World outside = getServer().getWorlds().getFirst();
    for (int x = -8; x <= 8; x++)
      for (int z = -8; z <= 8; z++) {
        outside.getBlockAt(x, 98, z).setType(Material.STONE);
        for (int y = 99; y < 110; y++) outside.getBlockAt(x, y, z).setType(Material.AIR);
      }
    Object pockets = field(mythics, "pockets");
    var pairField = pockets.getClass().getDeclaredField("portal");
    pairField.setAccessible(true);
    pairField.set(pockets, null);
    expirePortalCreation(pockets);
    ((Map<?, ?>) field(pockets, "occupants")).clear();
    call(pockets, "save", new Class[] {});
    try {
      var first = fake("PocketHolder", outside, .5, 99, .5);
      Player p = first.getBukkitEntity();
      p.setOp(true);
      p.teleport(new Location(outside, .5, 99, .5, 0, 90));
      purge(MythicType.REND);
      grant(p, MythicType.REND);
      var a =
          (StateStore.Artifact)
              call(field(mythics, "protection"), "held", new Class[] {Player.class}, p);
      var bottom = Material.STONE_SLAB.createBlockData();
      outside.getBlockAt(1, 98, 1).setBlockData(bottom);
      require(
          !(boolean)
              call(
                  pockets,
                  "valid",
                  new Class[] {Location.class},
                  new Location(outside, .5, 99, .5)),
          "partial floor rejected");
      p.setSneaking(true);
      var invalid =
          new org.bukkit.event.player.PlayerInteractEvent(
              p,
              org.bukkit.event.block.Action.RIGHT_CLICK_AIR,
              p.getInventory().getItemInMainHand(),
              null,
              null,
              EquipmentSlot.HAND);
      invalid.setUseItemInHand(org.bukkit.event.Event.Result.ALLOW);
      call(
          field(mythics, "abilities"),
          "use",
          new Class[] {org.bukkit.event.player.PlayerInteractEvent.class},
          invalid);
      require(
          !((Map<?, ?>) field(field(mythics, "abilities"), "charges")).containsKey(p.getUniqueId()),
          "invalid placement must reject before charging");
      require(
          (long) call(pockets, "creationRemaining", new Class[] {}) == 0,
          "invalid placement spends no cooldown");
      outside.getBlockAt(1, 98, 1).setType(Material.STONE);
      var event =
          new org.bukkit.event.player.PlayerInteractEvent(
              p,
              org.bukkit.event.block.Action.RIGHT_CLICK_AIR,
              p.getInventory().getItemInMainHand(),
              null,
              null,
              EquipmentSlot.HAND);
      event.setUseItemInHand(org.bukkit.event.Event.Result.ALLOW);
      call(
          field(mythics, "abilities"),
          "use",
          new Class[] {org.bukkit.event.player.PlayerInteractEvent.class},
          event);
      first.startUsingItem(net.minecraft.world.InteractionHand.MAIN_HAND);
      first.setXRot(0);
      first.setYRot(180);
      for (int t = 0; t < 199; t++) call(field(mythics, "abilities"), "tick", new Class[] {});
      require(field(pockets, "portal") == null, "ten-second charge must not activate early");
      call(field(mythics, "abilities"), "tick", new Class[] {});
      p.setSneaking(false);
      Object portal = field(pockets, "portal");
      require(portal != null, "portal creation");
      long remaining = (long) call(pockets, "creationRemaining", new Class[] {});
      require(remaining > 180 && remaining <= 200, "ten-second portal creation cooldown");
      call(pockets, "open", new Class[] {Player.class, UUID.class}, p, a.id);
      require(
          field(pockets, "portal") == portal, "creation cooldown rejects simultaneous activation");
      call(field(mythics, "abilities"), "updateCooldowns", new Class[] {Player.class}, p);
      require(
          ((Map<?, ?>)
                  ((Map<?, ?>) field(field(mythics, "abilities"), "cooldownBars"))
                      .get(p.getUniqueId()))
              .containsKey("cooldown:rend:portal"),
          "portal cooldown bossbar");
      Location in = (Location) call(portal, "inside", new Class[] {}),
          out = (Location) call(portal, "outside", new Class[] {});
      require(
          in.getWorld().getBlockAt(0, 63, 0).getType() == Material.WHITE_CONCRETE,
          "white terrain generator");
      require(in.getWorld().getBlockAt(0, 64, 0).getType() == Material.AIR, "clear pocket surface");
      require(in.getWorld().getWorldBorder().getSize() == 64, "32-block radius border");
      require(
          in.getWorld().getTime() == 6000 && !in.getWorld().hasStorm(),
          "fixed noon and clear weather");
      require(!in.getWorld().getGameRuleValue(GameRule.DO_DAYLIGHT_CYCLE), "daylight frozen");
      require(!in.getWorld().getGameRuleValue(GameRule.DO_WEATHER_CYCLE), "weather frozen");
      require(
          !in.getWorld().getGameRuleValue(GameRule.DO_MOB_SPAWNING), "natural spawning disabled");
      require(
          in.getWorld().getBlockAt(0, in.getWorld().getMinHeight(), 0).getType()
              == Material.BEDROCK,
          "bedrock floor");
      in.getWorld().getBlockAt(0, in.getWorld().getMinHeight(), 0).setType(Material.STONE);
      call(pockets, "refresh", new Class[] {});
      require(
          in.getWorld().getBlockAt(0, in.getWorld().getMinHeight(), 0).getType()
              == Material.BEDROCK,
          "legacy bedrock repair");
      Object oldPortal = portal;
      var guestHandle = fake("PocketGuest", in.getWorld(), 5.5, 64, 5.5);
      Player guest = guestHandle.getBukkitEntity();
      guest.getInventory().setItem(4, new ItemStack(Material.DIAMOND, 7));
      p.teleport(new Location(outside, 4.5, 99, .5, 0, 90));
      expirePortalCreation(pockets);
      call(pockets, "open", new Class[] {Player.class, UUID.class}, p, a.id);
      portal = field(pockets, "portal");
      require(portal != oldPortal, "second opening replaces the pair");
      require(
          guest.getWorld() == in.getWorld() && guest.getInventory().getItem(4).getAmount() == 7,
          "occupied replacement preserves guest and inventory");
      Location previousOut = out;
      out = (Location) call(portal, "outside", new Class[] {});
      require(out.getBlockX() == 4, "replacement entrance at new target");
      require(
          !(boolean)
              call(
                  pockets,
                  "protectedBlock",
                  new Class[] {org.bukkit.block.Block.class},
                  previousOut.getBlock()),
          "retired entrance no longer protected");
      require(
          ((Location) call(portal, "inside", new Class[] {})).getWorld() == in.getWorld(),
          "replacement retains shared world");
      call(
          pockets,
          "close",
          new Class[] {Player.class, UUID.class},
          p,
          call(oldPortal, "id", new Class[] {}));
      require(field(pockets, "portal") == portal, "stale closure cannot close replacement");
      call(
          pockets,
          "close",
          new Class[] {Player.class, UUID.class},
          p,
          call(portal, "id", new Class[] {}));
      require(field(pockets, "portal") == portal, "online occupant prevents closing pair");
      guest.teleport(new Location(outside, 20, 99, 20));
      UUID offlineGuest = UUID.randomUUID();
      var tracked = (Map<UUID, String>) field(pockets, "occupants");
      tracked.put(offlineGuest, in.getWorld().getName());
      Object onlinePair = portal;
      expirePortalCreation(pockets);
      call(pockets, "open", new Class[] {Player.class, UUID.class}, p, a.id);
      portal = field(pockets, "portal");
      require(portal != onlinePair, "offline occupant allows replacement");
      call(
          pockets,
          "close",
          new Class[] {Player.class, UUID.class},
          p,
          call(portal, "id", new Class[] {}));
      require(field(pockets, "portal") == null, "offline occupant permits closing pair");
      tracked.remove(offlineGuest);
      for (int x = 18; x <= 22; x++)
        for (int z = 18; z <= 22; z++) {
          outside.getBlockAt(x, 98, z).setType(Material.STONE);
          for (int y = 99; y < 104; y++) outside.getBlockAt(x, y, z).setType(Material.AIR);
        }
      guest.setRespawnLocation(new Location(outside, 20.5, 99, 20.5), true);
      guest.teleport(in.clone().setDirection(new org.bukkit.util.Vector(-1, 0, 0)));
      var cancelExit = new org.bukkit.event.Listener() {};
      getServer()
          .getPluginManager()
          .registerEvent(
              org.bukkit.event.player.PlayerTeleportEvent.class,
              cancelExit,
              org.bukkit.event.EventPriority.HIGHEST,
              (listener, eventExit) -> {
                if (((org.bukkit.event.player.PlayerTeleportEvent) eventExit)
                    .getPlayer()
                    .equals(guest))
                  ((org.bukkit.event.player.PlayerTeleportEvent) eventExit).setCancelled(true);
              },
              this);
      try {
        call(
            pockets,
            "cross",
            new Class[] {portal.getClass(), Location.class, Location.class, boolean.class},
            null,
            in,
            null,
            false);
        require(guest.getWorld() == in.getWorld(), "cancelled unlinked exit stays inside");
        require(
            !((Map<?, ?>) field(pockets, "cooldowns")).containsKey(guest.getUniqueId()),
            "cancelled exit does not consume transit cooldown");
      } finally {
        org.bukkit.event.HandlerList.unregisterAll(cancelExit);
      }
      call(
          field(mythics, "nativeBridge"), "preparePortalLaunch", new Class[] {Player.class}, guest);
      packets(guestHandle);
      call(
          pockets,
          "cross",
          new Class[] {portal.getClass(), Location.class, Location.class, boolean.class},
          null,
          in,
          null,
          false);
      require(
          guest.getWorld() == outside
              && guest.getLocation().distance(new Location(outside, 20.5, 99, 20.5)) < 2,
          "unlinked exit returns player to personal spawn");
      require(
          guest.getInventory().getItem(4).getAmount() == 7, "fallback exit preserves inventory");
      guest.setVelocity(new org.bukkit.util.Vector());
      set(guestHandle.connection, "clientLoadedTimeoutTimer", 60);
      for (int t = 0; t < 40; t++) call(pockets, "pendingLaunches", new Class[] {});
      require(guest.getVelocity().getY() == 0, "slow client must not launch before loading");
      acknowledgeWorldLoad(guestHandle);
      call(pockets, "pendingLaunches", new Class[] {});
      require(guest.getVelocity().getY() == 0, "loaded client must await teleport confirmation");
      acceptTeleport(guestHandle);
      call(pockets, "pendingLaunches", new Class[] {});
      require(
          Math.abs(guest.getVelocity().getY() - .6) < .001 && guest.getVelocity().getX() < -.34,
          "player exit launches up and forward after readiness");
      require(
          packets(guestHandle).stream()
              .anyMatch(
                  packet ->
                      packet
                              instanceof
                              net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket
                                  motion
                          && motion.id() == guest.getEntityId()
                          && motion.movement().y() > .59),
          "ready player receives launch velocity packet");
      guest.setVelocity(new org.bukkit.util.Vector());
      new io.papermc.paper.event.player.PlayerClientLoadedWorldEvent(guest, false).callEvent();
      call(pockets, "pendingLaunches", new Class[] {});
      require(guest.getVelocity().getY() == 0, "completed launch is never repeated");
      expirePortalCreation(pockets);
      call(pockets, "open", new Class[] {Player.class, UUID.class}, p, a.id);
      portal = field(pockets, "portal");
      in.getWorld().loadChunk(1, 1);
      for (var reason :
          List.of(
              org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.NATURAL,
              org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.PATROL,
              org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.RAID)) {
        Pig unwanted =
            in.getWorld().spawn(new Location(in.getWorld(), 20, 64, 20), Pig.class, reason);
        require(!unwanted.isValid(), "unsolicited spawn rejected: " + reason);
      }
      for (var reason :
          List.of(
              org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.SPAWNER_EGG,
              org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.BREEDING,
              org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.SPAWNER,
              org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.CUSTOM)) {
        Pig deliberate =
            in.getWorld().spawn(new Location(in.getWorld(), 20, 64, 20), Pig.class, reason);
        require(deliberate.isValid(), "deliberate spawn allowed: " + reason);
        deliberate.remove();
      }
      Location currentOutside = (Location) call(portal, "outside", new Class[] {});
      guest.teleport(currentOutside);
      ((Map<?, ?>) field(pockets, "cooldowns")).clear();
      call(
          pockets,
          "cross",
          new Class[] {portal.getClass(), Location.class, Location.class, boolean.class},
          portal,
          currentOutside,
          in,
          true);
      require(guest.getWorld() == in.getWorld(), "standalone player enters pocket");
      guest.setVelocity(new org.bukkit.util.Vector());
      set(guestHandle.connection, "clientLoadedTimeoutTimer", 60);
      acceptTeleport(guestHandle);
      call(pockets, "pendingLaunches", new Class[] {});
      require(guest.getVelocity().getY() == 0, "confirmed teleport waits for client loading");
      call(guestHandle.connection, "markClientLoaded", new Class[] {boolean.class}, true);
      call(pockets, "pendingLaunches", new Class[] {});
      require(
          guest.getVelocity().getY() == 0, "Paper loading timeout cannot trigger an early launch");
      acknowledgeWorldLoad(guestHandle);
      call(pockets, "pendingLaunches", new Class[] {});
      require(
          guest.getVelocity().getY() > .59 && guest.getVelocity().clone().setY(0).length() > .34,
          "player entering gets up and forward launch");
      guest.teleport(new Location(in.getWorld(), 20.5, 64, 20.5));
      var netherCreate =
          new org.bukkit.event.world.PortalCreateEvent(
              List.of(),
              in.getWorld(),
              guest,
              org.bukkit.event.world.PortalCreateEvent.CreateReason.FIRE);
      netherCreate.callEvent();
      require(netherCreate.isCancelled(), "pocket Nether portal creation blocked");
      var netherTravel =
          new org.bukkit.event.player.PlayerPortalEvent(
              guest,
              guest.getLocation(),
              currentOutside,
              org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.NETHER_PORTAL);
      netherTravel.callEvent();
      require(netherTravel.isCancelled(), "pocket Nether portal travel blocked");
      guest.teleport(new Location(outside, 20.5, 99, 20.5));
      Pig pig = outside.spawn(out, Pig.class);
      pig.setAI(false);
      Player rider =
          fake("PocketRider", outside, out.getX(), out.getY() + 1, out.getZ()).getBukkitEntity();
      rider.setRotation(90, 0);
      require(pig.addPassenger(rider), "player passenger mounted");
      Item dropped = outside.dropItem(out.clone().add(.8, 0, .8), new ItemStack(Material.STONE));
      dropped.setPickupDelay(1000);
      call(
          pockets,
          "cross",
          new Class[] {portal.getClass(), Location.class, Location.class, boolean.class},
          portal,
          out,
          in,
          true);
      require(pig.getWorld() == in.getWorld(), "non-player dimension crossing");
      require(
          rider.getWorld() == in.getWorld() && rider.getVehicle() != null,
          "passenger travels with vehicle");
      var riderHandle = ((org.bukkit.craftbukkit.entity.CraftPlayer) rider).getHandle();
      acknowledgeWorldLoad(riderHandle);
      acceptTeleport(riderHandle);
      call(pockets, "pendingLaunches", new Class[] {});
      require(
          rider.getVelocity().getY() > .59 && rider.getVelocity().clone().setY(0).length() > .34,
          "player passenger gets upward and forward velocity");
      require(
          dropped.getWorld() == in.getWorld()
              && dropped.getVelocity().getY() > .59
              && dropped.getVelocity().clone().setY(0).length() > .34,
          "item gets upward and forward velocity");
      dropped.remove();
      require(
          pig.getLocation().getBlockX() == 0 && pig.getLocation().getBlockZ() == 0,
          "origin arrival");
      require(Math.abs(pig.getVelocity().getY() - .6) < .001, "portal upward velocity");
      require(
          Math.abs(pig.getVelocity().clone().setY(0).length() - .35) < .001,
          "portal horizontal momentum");
      pig.teleport(in, io.papermc.paper.entity.TeleportFlag.EntityState.RETAIN_PASSENGERS);
      call(
          pockets,
          "cross",
          new Class[] {portal.getClass(), Location.class, Location.class, boolean.class},
          portal,
          in,
          out,
          false);
      require(pig.getWorld() == in.getWorld(), "portal cooldown");
      ((Map<?, ?>) field(pockets, "cooldowns")).clear();
      call(
          pockets,
          "cross",
          new Class[] {portal.getClass(), Location.class, Location.class, boolean.class},
          portal,
          in,
          out,
          false);
      require(pig.getWorld() == outside, "paired return portal");
      require(rider.getWorld() == outside, "passenger uses paired return portal");
      rider.leaveVehicle();
      rider.teleport(new Location(outside, 20, 99, 20));
      pig.remove();
      p.getInventory().setItem(20, p.getInventory().getItemInMainHand());
      p.getInventory().setItemInMainHand(new ItemStack(Material.AIR));
      p.teleport(new Location(in.getWorld(), 4.5, 64, 4.5));
      call(pockets, "tick", new Class[] {});
      require(
          p.getPotionEffect(org.bukkit.potion.PotionEffectType.RESISTANCE).getAmplifier() == 1,
          "Resistance II");
      require(
          p.getPotionEffect(org.bukkit.potion.PotionEffectType.REGENERATION).getAmplifier() == 1,
          "Regeneration II");
      p.setFoodLevel(0);
      p.setHealth(10);
      for (int elapsed = 0; elapsed < 100; elapsed++) {
        call(pockets, "tick", new Class[] {});
        // Tick the native active-effect container, including its own remaining duration.
        var effects = first.getActiveEffectsMap();
        for (var entry : new ArrayList<>(effects.entrySet())) {
          if (!entry
              .getValue()
              .tickServer((net.minecraft.server.level.ServerLevel) first.level(), first, () -> {}))
            effects.remove(entry.getKey());
        }
      }
      require(
          p.getHealth() >= 13.9 && p.getHealth() <= 14.1,
          "Regeneration II heals four HP over 100 native effect ticks");
      p.teleport(out.clone().setDirection(new org.bukkit.util.Vector(0, -1, 0)));
      call(
          pockets,
          "close",
          new Class[] {Player.class, UUID.class},
          p,
          (UUID) call(portal, "id", new Class[] {}));
      require(field(pockets, "portal") == null, "empty portal closes");
      for (int elapsed = 0; elapsed < 99; elapsed++) call(pockets, "tick", new Class[] {});
      require(
          p.hasPotionEffect(org.bukkit.potion.PotionEffectType.REGENERATION),
          "exit boon lasts just under five seconds");
      call(pockets, "tick", new Class[] {});
      require(
          !p.hasPotionEffect(org.bukkit.potion.PotionEffectType.REGENERATION),
          "owned exit boon ends at five seconds");
      p.getInventory().setItemInMainHand(p.getInventory().getItem(20));
      p.getInventory().setItem(20, null);
      // Start the collision fixture on the floor, rather than the portal exit offset.
      p.teleport(new Location(outside, .5, 99, .5));
      Location before = p.getLocation();
      p.setRotation(0, 0);
      Object abilities = field(mythics, "abilities");
      packets(first);
      event =
          new org.bukkit.event.player.PlayerInteractEvent(
              p,
              org.bukkit.event.block.Action.RIGHT_CLICK_AIR,
              p.getInventory().getItemInMainHand(),
              null,
              null,
              EquipmentSlot.HAND);
      event.setUseItemInHand(org.bukkit.event.Event.Result.ALLOW);
      call(
          abilities, "use", new Class[] {org.bukkit.event.player.PlayerInteractEvent.class}, event);
      first.startUsingItem(net.minecraft.world.InteractionHand.MAIN_HAND);
      for (int t = 0; t < 9; t++) call(abilities, "tick", new Class[] {});
      var bar =
          (net.kyori.adventure.bossbar.BossBar)
              ((Map<?, ?>) field(abilities, "bars")).get(p.getUniqueId());
      require(
          net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
              .serialize(bar.name())
              .equals("Blink"),
          "blink charging bossbar name");
      var chargingPackets = packets(first);
      for (var type :
          List.of(
              net.minecraft.core.particles.ParticleTypes.END_ROD,
              net.minecraft.core.particles.ParticleTypes.TOTEM_OF_UNDYING)) {
        var ring =
            chargingPackets.stream()
                .filter(
                    packet ->
                        packet
                                instanceof
                                net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket
                                    particle
                            && particle.getParticle().getType() == type)
                .toList();
        require(ring.size() >= 8, "both particles while charging blink");
        for (Object packet : ring) {
          var particle =
              (net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket) packet;
          double dx = particle.getX() - p.getLocation().getX();
          double dz = particle.getZ() - p.getLocation().getZ();
          require(Math.abs(dx * dx + dz * dz - .49) < .001, "particles surround charging player");
        }
      }
      call(abilities, "cancelCharge", new Class[] {Player.class}, p);
      Object dash = call(pockets, "action", new Class[] {Player.class}, p);
      var canceller = new org.bukkit.event.Listener() {};
      getServer()
          .getPluginManager()
          .registerEvent(
              org.bukkit.event.player.PlayerTeleportEvent.class,
              canceller,
              org.bukkit.event.EventPriority.HIGHEST,
              (listener, e) -> {
                if (((org.bukkit.event.player.PlayerTeleportEvent) e).getPlayer().equals(p))
                  ((org.bukkit.event.player.PlayerTeleportEvent) e).setCancelled(true);
              },
              this);
      try {
        call(
            pockets,
            "activate",
            new Class[] {Player.class, UUID.class, dash.getClass()},
            p,
            a.id,
            dash);
        require(
            a.charges == 3 && p.getLocation().distance(before) < .001,
            "cancelled dash consumes nothing");
      } finally {
        org.bukkit.event.HandlerList.unregisterAll(canceller);
      }
      outside.getBlockAt(0, 100, 0).setType(Material.STONE);
      p.setRotation(0, 90);
      call(
          pockets,
          "activate",
          new Class[] {Player.class, UUID.class, dash.getClass()},
          p,
          a.id,
          dash);
      require(a.charges == 3, "fully obstructed dash consumes nothing");
      outside.getBlockAt(0, 100, 0).setType(Material.AIR);
      p.setRotation(0, 0);
      call(
          pockets,
          "activate",
          new Class[] {Player.class, UUID.class, dash.getClass()},
          p,
          a.id,
          dash);
      require(
          a.charges == 2 && p.getLocation().distance(before) > 5.9,
          "six-block dash spends one charge");
      require(p.getVelocity().length() > 1.5, "dash boost");
      for (int spent = 0; spent < 2; spent++)
        call(
            pockets,
            "activate",
            new Class[] {Player.class, UUID.class, dash.getClass()},
            p,
            a.id,
            dash);
      require(a.charges == 0, "three dash capacity");
      Location empty = p.getLocation();
      call(
          pockets,
          "activate",
          new Class[] {Player.class, UUID.class, dash.getClass()},
          p,
          a.id,
          dash);
      require(empty.distance(p.getLocation()) < .001, "empty dash pool cannot teleport");
      double rechargeSeconds =
          ((com.mythicitems.Settings) field(mythics, "settings"))
              .value(MythicType.REND, "recharge");
      a.recharge = mythics.states().gameTick - Math.round(rechargeSeconds * 20) - 1;
      call(pockets, "recharge", new Class[] {StateStore.Artifact.class}, a);
      require(a.charges == 1, "one sequential recharge after the configured interval");
      p.teleport(new Location(outside, .5, 99, .5, 0, 90));
      in.getWorld().getBlockAt(8, 64, 8).setType(Material.DIAMOND_BLOCK);
      Pig stored = in.getWorld().spawn(new Location(in.getWorld(), 8.5, 64, 10.5), Pig.class);
      stored.setAI(false);
      stored.setCustomName("PocketPersistence");
      stored.setPersistent(true);
      p.setRotation(0, 90);
      expirePortalCreation(pockets);
      call(pockets, "open", new Class[] {Player.class, UUID.class}, p, a.id);
      require(field(pockets, "portal") != null, "portal retained for restart");
      Object retained = field(pockets, "portal");
      String canonical = (String) field(pockets, "sharedWorld");
      purge(MythicType.REND);
      require(field(pockets, "portal") == retained, "recovery preserves pair");
      grant(p, MythicType.REND);
      require(field(pockets, "sharedWorld").equals(canonical), "regrant preserves canonical world");
      var replacement =
          (StateStore.Artifact)
              call(field(mythics, "protection"), "held", new Class[] {Player.class}, p);
      expirePortalCreation(pockets);
      call(pockets, "open", new Class[] {Player.class, UUID.class}, p, replacement.id);
      require(field(pockets, "portal") != retained, "replacement item can replace the pair");
      require(
          field(pockets, "sharedWorld").equals(canonical), "replacement retains canonical world");
      var saved =
          org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
              new java.io.File(mythics.getDataFolder(), "pockets.yml"));
      require(
          saved.getConfigurationSection("portals").getKeys(false).size() == 1,
          "replacement saves exactly one pair");
      in.getWorld().save();
      getLogger()
          .info(
              "NATIVE PASS pockets: white world, entity transit, origin, cooldown, return, boons,"
                  + " closure, blink");
    } finally {
      clearFakes();
    }
  }

  private void gameTimerChecks(CommandSender sender) throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "requires empty isolated server");
    var world = getServer().getWorlds().getFirst();
    var manager = ((org.bukkit.craftbukkit.CraftServer) getServer()).getServer().tickRateManager();
    float previousRate = manager.tickrate();
    boolean previousFrozen = manager.isFrozen();
    purge(MythicType.TOTEM);
    purge(MythicType.REND);
    purge(MythicType.BLAZING);
    purge(MythicType.DIAL);
    for (int x = -9; x <= 9; x++)
      for (int z = -9; z <= 9; z++) {
        world.loadChunk(x >> 4, z >> 4);
        world.getBlockAt(x, 98, z).setType(Material.STONE, false);
        for (int y = 99; y <= 103; y++) world.getBlockAt(x, y, z).setType(Material.AIR, false);
      }
    var casterHandle = fake("TickCaster", world, .5, 99, .5);
    acknowledgeWorldLoad(casterHandle);
    Player player = casterHandle.getBukkitEntity();
    grant(player, MythicType.TOTEM);
    // A Totem holder cannot sustain Blazing summons under the shared custody rules.
    var summonerHandle = fake("TickSummoner", world, .5, 99, -4.5);
    acknowledgeWorldLoad(summonerHandle);
    Player summoner = summonerHandle.getBukkitEntity();
    grant(summoner, MythicType.BLAZING);
    var artifact =
        (StateStore.Artifact)
            call(field(mythics, "protection"), "held", new Class[] {Player.class}, player);
    Settings settings = (Settings) field(mythics, "settings");
    long cooldownTicks = Math.round(settings.value(MythicType.TOTEM, "cooldown") * 20);
    require(cooldownTicks > 0, "fixture requires positive cooldown");
    Object abilities = field(mythics, "abilities"),
        drain = field(abilities, "creakingDrain"),
        summons = field(abilities, "summons");
    var victimHandle = fake("TickVictim", world, 6.5, 99, 6.5);
    acknowledgeWorldLoad(victimHandle);
    Player victim = victimHandle.getBukkitEntity();
    victim.setInvulnerable(true);
    double victimMaximum = victim.getAttribute(Attribute.MAX_HEALTH).getValue();
    Object pockets = field(mythics, "pockets");
    var blink = mythics.states().create(MythicType.REND);
    blink.charges = 0;
    manager.setFrozen(true);
    long timeout = System.nanoTime() + 30_000_000_000L;
    new org.bukkit.scheduler.BukkitRunnable() {
      int frozenChecks;
      long frozenTick = -1, began, fired = -1, startedReal, drainUntil;
      boolean resumed;
      List<LivingEntity> undead = new ArrayList<>();

      public void run() {
        try {
          require(System.nanoTime() < timeout, "game timer fixture timeout");
          if (!resumed) {
            if (++frozenChecks == 2) frozenTick = mythics.states().gameTick;
            if (frozenChecks > 2)
              require(mythics.states().gameTick == frozenTick, "freeze advanced gameplay clock");
            if (frozenChecks < 6) return;
            manager.setFrozen(false);
            manager.setTickRate(10000);
            resumed = true;
            began = mythics.states().gameTick;
            startedReal = System.nanoTime();
            blink.recharge = began;
            call(drain, "hit", new Class[] {LivingEntity.class}, victim);
            drainUntil =
                victim
                    .getPersistentDataContainer()
                    .get(
                        new NamespacedKey("mythicitems", "creaking_health_until_tick"),
                        PersistentDataType.LONG);
            call(
                summons,
                "spawn",
                new Class[] {Player.class, boolean.class, int.class, double.class},
                summoner,
                false,
                1,
                2d);
            for (var mob : world.getLivingEntities())
              if (summoner
                  .getUniqueId()
                  .toString()
                  .equals(
                      mob.getPersistentDataContainer()
                          .get(
                              new NamespacedKey("mythicitems", "summoner"),
                              PersistentDataType.STRING))) undead.add(mob);
            require(undead.size() == 1, "summon fixture count: " + undead.size());
            begin(player, false);
            return;
          }
          long now = mythics.states().gameTick;
          long elapsed = now - began;
          if (!artifact.cooldowns.containsKey("active")) {
            begin(player, false);
            if (elapsed > 500) {
              Object pending = ((Map) field(abilities, "charges")).get(player.getUniqueId());
              throw new AssertionError(
                  "charge did not finish: active="
                      + player.hasActiveItem()
                      + ", charge="
                      + (pending == null ? "none" : field(pending, "work")));
            }
          }
          if (elapsed < 40) require(undead.getFirst().isValid(), "summon expired early");
          if (elapsed >= 50)
            require(!undead.getFirst().isValid(), "summon expiry ignored game ticks");
          if (now < drainUntil)
            require(
                victim.getAttribute(Attribute.MAX_HEALTH).getValue()
                    == victimMaximum - settings.value(MythicType.DIAL, "health-loss"),
                "health recovered early");
          else
            require(
                victim.getAttribute(Attribute.MAX_HEALTH).getValue() == victimMaximum,
                "health recovery ignored game ticks");
          long rechargeTicks = Math.round(settings.value(MythicType.REND, "recharge") * 20);
          if (elapsed < rechargeTicks) require(blink.charges == 0, "blink recharged early");
          if (elapsed >= rechargeTicks + 10)
            require(blink.charges >= 1, "blink ignored game ticks");
          if (artifact.cooldowns.containsKey("active")) {
            long until = artifact.cooldowns.get("active");
            if (fired < 0) {
              fired = now;
              require(until == now + cooldownTicks, "ability did not store a tick deadline");
              require(artifact.charges == 3, "wrath consumed revival charges");
            }
            if (now >= until && now >= drainUntil && elapsed >= rechargeTicks + 10) {
              require(
                  System.nanoTime() - startedReal < 10_000_000_000L,
                  "game seconds did not accelerate");
              require(
                  (boolean)
                      call(
                          abilities,
                          "ready",
                          new Class[] {Player.class, StateStore.Artifact.class, String.class},
                          player,
                          artifact,
                          "active"),
                  "ability not ready at tick deadline");
              sender.sendMessage(
                  "NATIVE PASS gametimers: freeze, charge, cooldown, blink recharge, summon expiry,"
                      + " health recovery at rate 10000");
              finish();
            } else if (now < until)
              require(
                  !(boolean)
                      call(
                          abilities,
                          "ready",
                          new Class[] {Player.class, StateStore.Artifact.class, String.class},
                          player,
                          artifact,
                          "active"),
                  "ability ready before tick deadline");
          }
        } catch (Throwable ex) {
          sender.sendMessage("NATIVE FAIL gametimers: " + ex);
          getLogger().log(java.util.logging.Level.SEVERE, "Game timer check failed", ex);
          finish();
        }
      }

      private void finish() {
        cancel();
        manager.setTickRate(previousRate);
        manager.setFrozen(previousFrozen);
        try {
          purge(MythicType.TOTEM);
          purge(MythicType.REND);
          purge(MythicType.BLAZING);
          clearFakes();
        } catch (Exception ex) {
          getLogger().log(java.util.logging.Level.SEVERE, "Game timer cleanup", ex);
        }
      }
    }.runTaskTimer(this, 1, 1);
    sender.sendMessage("NATIVE RUNNING gametimers");
  }

  private void totemClockChecks(CommandSender sender) throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "requires empty isolated server");
    World world =
        (World)
            call(field(mythics, "store"), "primaryClock", new Class[] {Server.class}, getServer());
    var manager = ((org.bukkit.craftbukkit.CraftServer) getServer()).getServer().tickRateManager();
    float previousRate = manager.tickrate();
    boolean previousCycle = world.getGameRuleValue(GameRule.DO_DAYLIGHT_CYCLE);
    long previousTime = world.getFullTime();
    Settings settings = (Settings) field(mythics, "settings");
    var gainSpec =
        settings.specs(MythicType.TOTEM).stream()
            .filter(spec -> spec.key().equals("recharge"))
            .findFirst()
            .orElseThrow();
    var capSpec =
        settings.specs(MythicType.TOTEM).stream()
            .filter(spec -> spec.key().equals("cap"))
            .findFirst()
            .orElseThrow();
    double previousGain = settings.value(MythicType.TOTEM, "recharge");
    double previousCap = settings.value(MythicType.TOTEM, "cap");
    settings.set(MythicType.TOTEM, gainSpec, 1);
    settings.set(MythicType.TOTEM, capSpec, 3);
    purge(MythicType.TOTEM);
    var handle = fake("DawnHolder", world, .5, 99, .5);
    Player player = handle.getBukkitEntity();
    grant(player, MythicType.TOTEM);
    var a =
        (StateStore.Artifact)
            call(field(mythics, "protection"), "held", new Class[] {Player.class}, player);
    a.charges = 0;
    a.cooldowns.put("active", mythics.states().gameTick + 1200);
    world.setFullTime(Math.floorDiv(previousTime, 24000) * 24000 + 23000);
    world.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, true);
    long initialDay = Math.floorDiv(world.getFullTime(), 24000);
    Object abilities = field(mythics, "abilities");
    long deadline = System.nanoTime() + 180_000_000_000L;
    manager.setTickRate(10000);
    new org.bukkit.scheduler.BukkitRunnable() {
      long seenDay = initialDay;
      int dawns, checks;

      @SuppressWarnings("unchecked")
      public void run() {
        try {
          require(System.nanoTime() < deadline, "accelerated dawn timeout");
          require(manager.tickrate() == 10000, "tick rate changed");
          long day = Math.floorDiv(world.getFullTime(), 24000);
          var allBars =
              (Map<UUID, Map<String, net.kyori.adventure.bossbar.BossBar>>)
                  field(abilities, "cooldownBars");
          var bars = allBars.getOrDefault(player.getUniqueId(), Map.of());
          var dawn = bars.get("world:totem-dawn");
          if (checks++ > 2 && day == seenDay) {
            require(dawn != null, "missing depleted-totem countdown");
            require(
                dawn.name().toString().contains("s") && !dawn.name().toString().contains("ticks"),
                "dawn units");
            if (dawns == 0 && mythics.states().gameTick < a.cooldowns.get("active")) {
              var cooldown = bars.get("cooldown:totem:active");
              require(
                  cooldown != null && !cooldown.name().toString().contains("ticks"),
                  "ability cooldown seconds");
            }
          }
          if (day > seenDay) {
            require(day == seenDay + 1, "fixture missed a dawn");
            require(a.charges == 1, "dawn failed to replenish charge: " + a.charges);
            require(
                player
                    .getInventory()
                    .getItemInMainHand()
                    .getItemMeta()
                    .getItemModel()
                    .getKey()
                    .equals("totem_1"),
                "stale charge model");
            require(
                player
                    .getInventory()
                    .getItemInMainHand()
                    .lore()
                    .toString()
                    .contains("Charges: 1 / 3"),
                "stale charge lore");
            require(dawn != null && dawn.progress() > .99f, "dawn bar did not reset");
            dawns++;
            getLogger().info("NATIVE PASS totem-natural-dawn-" + dawns + "-rate-10000");
            seenDay = day;
            if (dawns == 3) {
              sender.sendMessage("NATIVE PASS totemclock");
              finish();
              return;
            }
            var event = new org.bukkit.event.entity.EntityResurrectEvent(player, null);
            event.setCancelled(true);
            call(
                abilities,
                "resurrect",
                new Class[] {org.bukkit.event.entity.EntityResurrectEvent.class},
                event);
            require(!event.isCancelled() && a.charges == 0, "charge was not spent by revival");
          }
        } catch (Throwable ex) {
          sender.sendMessage("NATIVE FAIL totemclock: " + ex);
          getLogger().log(java.util.logging.Level.SEVERE, "Totem clock check failed", ex);
          finish();
        }
      }

      private void finish() {
        cancel();
        manager.setTickRate(previousRate);
        world.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, previousCycle);
        world.setFullTime(previousTime);
        settings.set(MythicType.TOTEM, gainSpec, previousGain);
        settings.set(MythicType.TOTEM, capSpec, previousCap);
        try {
          purge(MythicType.TOTEM);
          clearFakes();
        } catch (Exception ex) {
          getLogger().log(java.util.logging.Level.SEVERE, "Totem fixture cleanup", ex);
        }
        getLogger().info("NATIVE restored tick rate " + manager.tickrate());
      }
    }.runTaskTimer(this, 1, 1);
    sender.sendMessage("NATIVE RUNNING totemclock at tick rate 10000");
  }

  @SuppressWarnings("unchecked")
  private void consistencyChecks() throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "requires empty isolated server");
    World world = getServer().getWorlds().getFirst();
    Object abilities = field(mythics, "abilities"), protection = field(mythics, "protection");
    Settings settings = (Settings) field(mythics, "settings");
    for (int x = -4; x <= 4; x++)
      for (int z = -4; z <= 4; z++) {
        world.loadChunk(x >> 4, z >> 4);
        world.getBlockAt(x, 98, z).setType(Material.STONE, false);
        for (int y = 99; y <= 104; y++) world.getBlockAt(x, y, z).setType(Material.AIR, false);
      }
    long oldTime = world.getFullTime();
    world.setTime(14000);
    var handle = fake("Consistency", world, .5, 99, .5);
    acknowledgeWorldLoad(handle);
    Player player = handle.getBukkitEntity();
    Cow target = world.spawn(player.getLocation().add(2, 0, 0), Cow.class);
    try {
      for (var type : MythicType.values()) {
        if (type.child()) continue;
        purge(type);
        player.getInventory().clear();
        grant(player, type);
        var a =
            (StateStore.Artifact) call(protection, "inventory", new Class[] {Player.class}, player);
        a.xp = StateStore.xpAtLevel(100);
        for (boolean sneak :
            type == MythicType.TOTEM || type == MythicType.SCULK
                ? new boolean[] {false}
                : new boolean[] {false, true}) {
          player.clearActiveItem();
          call(abilities, "cancelCharge", new Class[] {Player.class}, player);
          player.setSneaking(sneak);
          player.setRotation(0, 90);
          EquipmentSlot hand = type.heart() ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND;
          var denied = new org.bukkit.event.player.PlayerInteractEntityEvent(player, target, hand);
          denied.setCancelled(true);
          getServer().getPluginManager().callEvent(denied);
          require(
              ((Map<?, ?>) field(abilities, "charges")).isEmpty(),
              "cancelled entity input " + type);
          var event =
              new org.bukkit.event.player.PlayerInteractAtEntityEvent(
                  player, target, new org.bukkit.util.Vector(), hand);
          getServer().getPluginManager().callEvent(event);
          Object charge = ((Map<?, ?>) field(abilities, "charges")).get(player.getUniqueId());
          require(
              event.isCancelled() && charge != null && player.hasActiveItem(),
              "native entity use " + type + "/" + sneak);
          getServer()
              .getPluginManager()
              .callEvent(
                  new org.bukkit.event.player.PlayerInteractEntityEvent(player, target, hand));
          require(
              ((Map<?, ?>) field(abilities, "charges")).get(player.getUniqueId()) == charge,
              "duplicate entity activation " + type);
          require(a.cooldowns.isEmpty(), "entity input spent a cooldown " + type);
        }
        call(abilities, "cancelCharge", new Class[] {Player.class}, player);
        player.clearActiveItem();
        purge(type);
      }
      player.getInventory().clear();
      grant(player, MythicType.TOTEM);
      var totem =
          (StateStore.Artifact) call(protection, "inventory", new Class[] {Player.class}, player);
      totem.charges = 1;
      totem.cooldowns.put("active", mythics.states().gameTick + 1200);
      call(abilities, "updateCooldowns", new Class[] {Player.class}, player);
      var all =
          (Map<UUID, Map<String, net.kyori.adventure.bossbar.BossBar>>)
              field(abilities, "cooldownBars");
      var cooldown = all.get(player.getUniqueId()).get("cooldown:totem:active");
      require(cooldown != null, "native Totem cooldown missing");
      player.getInventory().setItem(20, player.getInventory().getItemInMainHand());
      player.getInventory().setItemInMainHand(null);
      call(abilities, "updateCooldowns", new Class[] {Player.class}, player);
      require(
          all.get(player.getUniqueId()).get("cooldown:totem:active") == cooldown,
          "putting Totem away recreated/hid cooldown");
      packets(handle);
      call(abilities, "updateCooldowns", new Class[] {Player.class}, player);
      int[] churn = {0};
      for (Object packet : packets(handle)) {
        if (packet
            instanceof net.minecraft.network.protocol.game.ClientboundBossEventPacket barPacket)
          barPacket.dispatch(
              new net.minecraft.network.protocol.game.ClientboundBossEventPacket.Handler() {
                @Override
                public void remove(UUID id) {
                  churn[0]++;
                }

                @Override
                public void add(
                    UUID id,
                    net.minecraft.network.chat.Component name,
                    float progress,
                    net.minecraft.world.BossEvent.BossBarColor color,
                    net.minecraft.world.BossEvent.BossBarOverlay overlay,
                    boolean darken,
                    boolean music,
                    boolean fog) {
                  churn[0]++;
                }
              });
      }
      require(churn[0] == 0, "unchanged bar set was hidden/recreated");
      var extra = mythics.states().create(MythicType.SCULK);
      extra.holder = player.getUniqueId();
      call(
          protection,
          "claim",
          new Class[] {Player.class, StateStore.Artifact.class},
          player,
          extra);
      player.getInventory().setItemInMainHand(stack(extra));
      packets(handle);
      call(abilities, "tick", new Class[] {});
      require(
          packets(handle).stream()
              .anyMatch(
                  packet ->
                      packet
                              instanceof
                              net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket
                                  actionBar
                          && actionBar
                              .text()
                              .getString()
                              .contains("Dormant: Sculk-Encrusted Jewel")),
          "native extra mythic action bar warning missing");
      require(
          all.get(player.getUniqueId()).get("resource:sculk-bank") == null,
          "dormant bank displayed");
      player.getInventory().setItemInMainHand(null);
      mythics.states().artifacts.remove(extra.id);
      call(abilities, "tick", new Class[] {});
      require(
          packets(handle).stream()
              .anyMatch(
                  packet ->
                      packet
                              instanceof
                              net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket
                                  actionBar
                          && actionBar.text().getString().isEmpty()),
          "removed mythic action bar warning remained");
      player.getInventory().setItemInOffHand(stack(totem));
      player.getInventory().setItem(20, null);
      player.getInventory().setItemInMainHand(new ItemStack(Material.APPLE));
      player.setNoDamageTicks(0);
      player.damage(1000);
      require(!player.isDead() && totem.charges == 0, "food prevented offhand Totem revival");
      require(
          player.getInventory().getItemInMainHand().getType() == Material.APPLE,
          "revival changed food");
      purge(MythicType.TOTEM);
      player.getInventory().clear();
      grant(player, MythicType.SERAPH);
      var seraph =
          (StateStore.Artifact) call(protection, "bound", new Class[] {Player.class}, player);
      require(
          (boolean)
              call(
                  field(mythics, "angels"),
                  "dash",
                  new Class[] {Player.class, StateStore.Artifact.class, double.class},
                  player,
                  seraph,
                  10d),
          "native minimum flight failed");
      require(seraph.cooldownDurations.get("dash") == 60, "minimum flight duration metadata");
      call(field(mythics, "angels"), "tick", new Class[] {});
      call(abilities, "updateCooldowns", new Class[] {Player.class}, player);
      require(
          all.get(player.getUniqueId()).get("cooldown:seraph:dash").progress() == 1,
          "minimum flight bar did not start full");
      var entries =
          (List<?>)
              ((Map<?, ?>) field(field(mythics, "bossBars"), "visible")).get(player.getUniqueId());
      require(
          field(entries.getFirst(), "id").equals("resource:holy-power"), "holy power is not first");
      int previous = -1;
      for (Object entry : entries) {
        int priority = (int) field(entry, "priority");
        require(priority >= previous, "native bossbar order");
        previous = priority;
      }
      getLogger()
          .info(
              "NATIVE PASS consistency: twelve entity-input modes, cancellation, duplicate input,"
                  + " inventory Totem bars, stable packets, offhand food revival, minimum-flight"
                  + " cooldown and bar order");
    } finally {
      target.remove();
      for (var type : MythicType.values()) if (!type.child()) purge(type);
      clearFakes();
      world.setFullTime(oldTime);
    }
  }

  private void wrathChecks() throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "requires empty isolated server");
    World world = getServer().getWorlds().getFirst();
    for (int x = -20; x <= 20; x++)
      for (int z = -20; z <= 20; z++) {
        world.loadChunk(x >> 4, z >> 4);
        world.getBlockAt(x, 98, z).setType(Material.STONE, false);
        for (int y = 99; y <= 105; y++) world.getBlockAt(x, y, z).setType(Material.AIR, false);
      }
    Object abilities = field(mythics, "abilities");
    Object wrath = field(abilities, "wrath");
    Cow cow = null;
    try {
      purge(MythicType.TOTEM);
      Player player = fake("WrathCaster", world, .5, 99, .5).getBukkitEntity();
      grant(player, MythicType.TOTEM);
      begin(player, false);
      for (int n = 0; n < 59; n++) call(abilities, "tick", new Class[] {});
      require(((Map) field(wrath, "casts")).isEmpty(), "early activation");
      call(abilities, "tick", new Class[] {});
      require(((Map) field(wrath, "casts")).size() == 1, "missing activation");
      var artifact =
          (StateStore.Artifact)
              call(field(mythics, "protection"), "held", new Class[] {Player.class}, player);
      require(artifact.charges == 3 && artifact.cooldowns.containsKey("active"), "cost/cooldown");
      for (int n = 0; n < 200; n++) call(wrath, "tick", new Class[] {});
      var fangs =
          world.getEntitiesByClass(EvokerFangs.class).stream()
              .filter(
                  f ->
                      f.getPersistentDataContainer()
                          .has(new NamespacedKey("mythicitems", "wrath_fang")))
              .filter(
                  f ->
                      f.getOwner() != null
                          && f.getOwner().getUniqueId().equals(player.getUniqueId()))
              .toList();
      Settings tuning = (Settings) field(mythics, "settings");
      require(
          fangs.size() == Math.round(tuning.value(MythicType.TOTEM, "fang-rate") * 10),
          "fang rate/duration: " + fangs.size());
      for (var fang : fangs) {
        require(fang.getLocation().distanceSquared(player.getLocation()) <= 64.001, "fang radius");
        require(fang.getLocation().getY() == 99, "fang ground");
        require(fang.getOwner().equals(player), "fang owner");
      }
      var fang = fangs.getFirst();
      cow = world.spawn(fang.getLocation(), Cow.class);
      var handle = ((org.bukkit.craftbukkit.entity.CraftEvokerFangs) fang).getHandle();
      for (int n = 0; n < 10; n++) handle.tick();
      require(cow.getHealth() < 20, "native fang damage");
      var slow = cow.getPotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS);
      require(
          slow != null && slow.getAmplifier() == 3 && slow.getDuration() == 60, "native fang slow");
      call(wrath, "tick", new Class[] {});
      require(((Map) field(wrath, "casts")).isEmpty(), "duration cleanup");
      purge(MythicType.TOTEM);
      purge(MythicType.DIAL);
      grant(player, MythicType.DIAL);
      Object summons = field(abilities, "summons");
      world.setTime(18000);
      call(
          summons,
          "spawn",
          new Class[] {Player.class, boolean.class, int.class, double.class},
          player,
          true,
          8,
          0d);
      var creakings =
          world.getEntitiesByClass(Creaking.class).stream()
              .filter(
                  c ->
                      c.getPersistentDataContainer()
                          .has(new NamespacedKey("mythicitems", "summoner")))
              .toList();
      require(creakings.size() == 8, "creaking count");
      for (var c : creakings) {
        require(
            c.getLocation().distanceSquared(player.getLocation()) >= 81 - .001, "owner separation");
        for (var other : creakings)
          if (c != other)
            require(c.getLocation().distanceSquared(other.getLocation()) >= 9, "ally separation");
      }
      Location before = creakings.getFirst().getLocation();
      call(summons, "tick", new Class[] {});
      require(creakings.getFirst().getLocation().equals(before), "formation teleported creaking");
      var constructor = summons.getClass().getDeclaredConstructor(MythicItemsPlugin.class);
      constructor.setAccessible(true);
      Object adopted = constructor.newInstance(mythics);
      Set<Double> angles = new HashSet<>();
      for (var c : creakings) {
        double angle = (double) call(summons, "formationAngle", new Class[] {Mob.class}, c);
        angles.add(angle);
        require(
            angle == (double) call(adopted, "formationAngle", new Class[] {Mob.class}, c),
            "reload changed formation slot");
      }
      require(angles.size() == 8, "duplicate formation slots");
      creakings.getFirst().remove();
      angles.clear();
      for (var c : creakings)
        if (c.isValid())
          angles.add((double) call(summons, "formationAngle", new Class[] {Mob.class}, c));
      require(angles.size() == 7, "removal did not rebuild slots");
      Player victim = fake("FormationVictim", world, 15, 99, 0).getBukkitEntity();
      require(
          (boolean)
              call(
                  abilities,
                  "eligible",
                  new Class[] {Player.class, LivingEntity.class},
                  player,
                  victim),
          "combat target eligible, pvp=" + world.getPVP());
      call(summons, "assist", new Class[] {Player.class, LivingEntity.class}, player, victim);
      call(summons, "tick", new Class[] {});
      require(
          creakings.stream().filter(Entity::isValid).filter(c -> c.getTarget() != null).count()
              == 1,
          "combat formation permits one melee approach, targets="
              + creakings.stream()
                  .filter(Entity::isValid)
                  .filter(c -> c.getTarget() != null)
                  .count());
      getLogger().info("NATIVE PASS wrath-charge-rate-ground-damage-slow-and-creaking-spacing");
    } finally {
      if (cow != null) cow.remove();
      purge(MythicType.TOTEM);
      purge(MythicType.DIAL);
      clearFakes();
    }
  }

  private void selftest(CommandSender sender) throws Exception {
    require(getServer().getOnlinePlayers().isEmpty(), "selftest requires an empty isolated server");
    World world = getServer().getWorlds().getFirst();
    for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) world.loadChunk(x, z);
    for (int x = -24; x <= 24; x++)
      for (int z = -24; z <= 24; z++) {
        world.getBlockAt(x, 98, z).setType(Material.STONE, false);
        for (int y = 99; y <= 124; y++) world.getBlockAt(x, y, z).setType(Material.AIR, false);
      }
    for (var type : MythicType.values()) purge(type);
    try {
      var first = fake("NativeHolder", world, 0, 99, 0);
      var second = fake("NativeVictim", world, 4, 99, 0);
      Player p = first.getBukkitEntity(), victim = second.getBukkitEntity();
      offlineRemoval();
      commandGrants(p, victim);
      chargeReleaseAndTelegraphs(first, second);
      generatedWardens(first);
      features(p);
      paleTreeIntegrity(p);
      plantWriteGuards(p);
      expandedGarden(p);
      getLogger().info("NATIVE PASS feature-staging-and-decorations");
      creakingHealth(p, victim);
      sculkBlast(first, victim);
      grant(p, MythicType.GUARDIAN);
      dupe(p);
      getLogger().info("NATIVE PASS ground-duplicate-rejection");
      Object bridge = field(mythics, "nativeBridge");
      packets(first);
      int realEntities = world.getEntities().size();
      call(
          bridge,
          "beam",
          new Class[] {Player.class, Location.class},
          p,
          p.getEyeLocation().add(0, 0, 8));
      var beamPackets = packets(first).stream().flatMap(packet -> {
        if (packet instanceof net.minecraft.network.protocol.game.ClientboundBundlePacket bundle)
          return java.util.stream.StreamSupport.stream(bundle.subPackets().spliterator(), false);
        return java.util.stream.Stream.of(packet);
      });
      require(
          beamPackets
                  .filter(
                      packet ->
                          packet
                              instanceof
                              net.minecraft.network.protocol.game.ClientboundAddEntityPacket)
                  .count()
              == 2,
          "native beam helper packets");
      require(realEntities == world.getEntities().size(), "beam added physical helper entities");
      call(bridge, "endBeam", new Class[] {Player.class}, p);
      require(
          packets(first).stream()
              .anyMatch(
                  packet ->
                      packet
                          instanceof
                          net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket),
          "beam cleanup packet");
      getLogger().info("NATIVE PASS guardian-beam-packets-and-cleanup");
      guardianResume(p);
      guardianKnockback(p);
      guardian(p);
      transfers(first);
      recover(MythicType.GUARDIAN);
      require(
          call(field(mythics, "protection"), "carried", new Class[] {Player.class}, p) == null,
          "recover kept online item");
      purge(MythicType.GUARDIAN);
      grant(p, MythicType.BLAZING);
      nightWither(p);
      infect(victim);
      heartMainHand(first);
      heartMainHand(second);
      blueSkullPhysics(p);
      chargeSkulls(p);
      fixedSkullTiming(p);
      call(bridge, "tick", new Class[] {});
      packets(first);
      var originalDamage = new net.minecraft.network.protocol.game.ClientboundDamageEventPacket(
          first, first.damageSources().generic());
      first.connection.send(originalDamage);
      var audio = packets(first);
      assertNativeHurt(audio, originalDamage, true);
      getLogger().info("NATIVE PASS zombie-hurt-replacement-and-native-damage-feedback");
      packets(first);
      first.connection.send(
          new net.minecraft.network.protocol.game.ClientboundEntityEventPacket(first, (byte) 3));
      audio = packets(first);
      require(
          audio.stream()
              .anyMatch(
                  packet ->
                      packet
                              instanceof
                              net.minecraft.network.protocol.game.ClientboundSoundPacket sound
                          && sound
                              .getSound()
                              .value()
                              .location()
                              .toString()
                              .equals("minecraft:entity.zombie.death")),
          "zombie death packet");
      require(
          audio.stream()
              .noneMatch(
                  packet ->
                      packet
                              instanceof
                              net.minecraft.network.protocol.game.ClientboundEntityEventPacket event
                          && event.getEventId() == 3),
          "native player death sound still triggered");
      purge(MythicType.WITHERED);
      require(
          p.getAttribute(Attribute.MAX_HEALTH).getValue() == 20,
          "child recovery did not subtract bonus heart");
      summons(p);
      getLogger().info("NATIVE PASS infection-health-recovery-and-armored-summons");
      purge(MythicType.BLAZING);
      grant(p, MythicType.DIAL);
      dialFeedback(first);
      gaze(p);
      getLogger().info("NATIVE PASS creaking-owner-gaze-filter");
      // The preceding feedback fixture already spent this artifact's use for the night.
      var usedDial =
          (StateStore.Artifact)
              call(field(mythics, "protection"), "held", new Class[] {Player.class}, p);
      long usedNight = usedDial.nights.getOrDefault(world.getUID().toString(), Long.MIN_VALUE);
      world.setFullTime((Math.max(world.getFullTime() / 24000, usedNight) + 1) * 24000 + 18000);
      packets(first);
      begin(p, true);
      for (int i = 0; i < 40; i++) call(field(mythics, "abilities"), "tick", new Class[] {});
      var dialPackets = packets(first);
      require(
          dialPackets.stream()
              .anyMatch(
                  packet ->
                      packet
                              instanceof
                              net.minecraft.network.protocol.game.ClientboundSoundPacket sound
                          && sound
                              .getSound()
                              .value()
                              .location()
                              .toString()
                              .equals("minecraft:block.creaking_heart.spawn")),
          "missing Dial announcement sound");
      require(
          dialPackets.stream()
              .anyMatch(
                  packet ->
                      packet
                              instanceof
                              net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket
                                  particle
                          && particle.getParticle().getType()
                              == net.minecraft.core.particles.ParticleTypes.PALE_OAK_LEAVES),
          "missing Dial announcement particles");
      getLogger().info("NATIVE PASS dial-charge-announcement-sound-and-particles");
      int invulnerable = 0;
      for (Creaking c : world.getEntitiesByClass(Creaking.class))
        if (c.getPersistentDataContainer().has(new NamespacedKey("mythicitems", "summoner"))) {
          require(c.isInvulnerable(), "creaking vulnerability");
          require(c.getLocation().distanceSquared(p.getLocation()) >= 36, "creaking crowding");
          invulnerable++;
        }
      require(invulnerable == 8, "creaking count");
      getLogger().info("NATIVE PASS invulnerable-spread-creakings");
      Object summoned = field(field(mythics, "abilities"), "summons");
      call(
          summoned,
          "assist",
          new Class[] {Player.class, org.bukkit.entity.LivingEntity.class},
          p,
          victim);
      packets(first);
      for (int i = 0; i < 10; i++) call(summoned, "tick", new Class[] {});
      var watches =
          packets(first).stream()
              .filter(
                  packet ->
                      packet
                              instanceof
                              net.minecraft.network.protocol.game.ClientboundSoundPacket sound
                          && sound
                              .getSound()
                              .value()
                              .location()
                              .toString()
                              .equals("minecraft:entity.creaking.activate"))
              .count();
      require(watches == 8, "creaking activation repeats while already active: " + watches);
      getLogger().info("NATIVE PASS creaking-activation-sound-once-per-summon");
      purge(MythicType.DIAL);
      grant(p, MythicType.TOTEM);
      packets(second);
      pop(p);
      sender.sendMessage("NATIVE checks pending Health Boost completion");
      getServer()
          .getScheduler()
          .runTaskLater(
              this,
              () -> {
                try {
                  require(
                      p.hasPotionEffect(org.bukkit.potion.PotionEffectType.HEALTH_BOOST),
                      "Health Boost missing");
                  require(
                      p.getAttribute(Attribute.MAX_HEALTH).getValue() == 40,
                      "native Health Boost maximum");
                  require(
                      packets(second).stream()
                              .filter(
                                  packet ->
                                      packet
                                              instanceof
                                              net.minecraft.network.protocol.game
                                                      .ClientboundLevelParticlesPacket
                                                  particles
                                          && particles.getCount() == 24)
                              .count()
                          == 1,
                      "Totem gold rage burst missing or duplicated nearby");
                  purge(MythicType.TOTEM);
                  getLogger().info("NATIVE PASS totem-single-nearby-gold-rage-burst");
                  getLogger().info("NATIVE PASS ALL SERVER CHECKS");
                } catch (Throwable ex) {
                  getLogger().log(java.util.logging.Level.SEVERE, "NATIVE SELFTEST FAIL", ex);
                } finally {
                  try {
                    clearFakes();
                  } catch (Exception ex) {
                    getLogger().log(java.util.logging.Level.SEVERE, "Fake player cleanup", ex);
                  }
                }
              },
              4);
    } catch (Throwable ex) {
      clearFakes();
      throw new IllegalStateException(ex);
    }
  }

  static Object field(Object target, String name) throws Exception {
    for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
      try {
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
      } catch (NoSuchFieldException ignored) {
      }
    }
    throw new NoSuchFieldException(name);
  }

  static Object call(Object target, String name, Class<?>[] types, Object... args)
      throws Exception {
    Method m = target.getClass().getDeclaredMethod(name, types);
    m.setAccessible(true);
    try {
      return m.invoke(target, args);
    } catch (InvocationTargetException ex) {
      throw new IllegalStateException(ex.getCause());
    }
  }

  static void require(boolean value, String detail) {
    if (!value) throw new AssertionError(detail);
  }

  void purge(MythicType type) throws Exception {
    fixtureWriteGap();
    call(field(mythics, "protection"), "recover", new Class[] {MythicType.class}, type);
    fixtureWriteGap();
  }

  private void fixtureWriteGap() throws InterruptedException {
    // Rapid fixture saves can encounter briefly locked replacement files on Windows.
    // Space setup writes only; production persistence and gameplay timing stay unchanged.
    if (System.getProperty("os.name", "").startsWith("Windows")) Thread.sleep(25);
  }

  void recover(MythicType type) throws Exception {
    call(
        field(mythics, "menus"),
        "onCommand",
        new Class[] {
          CommandSender.class, org.bukkit.command.Command.class, String.class, String[].class
        },
        getServer().getConsoleSender(),
        mythics.getCommand("mythics"),
        "mythics",
        new String[] {"recover", type.key});
    require(
        mythics.states().artifacts.values().stream().noneMatch(a -> a.type == type),
        "recovery retained identity");
    require(!mythics.states().crafted.contains(type), "recovery did not reset craft allowance");
  }

  void begin(Player p, boolean sneak) throws Exception {
    p.setSneaking(sneak);
    Object abilities = field(mythics, "abilities");
    EquipmentSlot hand =
        Items.type(p.getInventory().getItemInMainHand()) == null
                && Items.type(p.getInventory().getItemInOffHand()) != null
                && Items.type(p.getInventory().getItemInOffHand()).heart()
                && !Items.type(p.getInventory().getItemInOffHand()).child()
            ? EquipmentSlot.OFF_HAND
            : EquipmentSlot.HAND;
    var event =
        new org.bukkit.event.player.PlayerInteractEvent(
            p,
            org.bukkit.event.block.Action.RIGHT_CLICK_AIR,
            p.getInventory().getItem(hand),
            null,
            org.bukkit.block.BlockFace.SELF,
            hand);
    call(abilities, "use", new Class[] {org.bukkit.event.player.PlayerInteractEvent.class}, event);
    if (!p.hasActiveItem()) p.startUsingItem(hand);
    require(p.hasActiveItem(), "native charge input did not start use");
  }

  void commandGrants(Player p, Player other) throws Exception {
    var crafts =
        (com.bountysmp.configurablecrafts.ConfigurableCraftsPlugin)
            getServer().getPluginManager().getPlugin("ConfigurableCrafts");
    for (var type : Arrays.stream(MythicType.values()).filter(t -> !t.child()).toList()) {
      p.getInventory().clear();
      if (type == MythicType.BLAZING)
        p.getInventory().setItemInOffHand(new ItemStack(Material.SHIELD));
      mythics
          .getCommand("mythics")
          .execute(
              getServer().getConsoleSender(),
              "mythics",
              new String[] {"give", p.getName(), type.key});
      var artifact =
          (StateStore.Artifact)
              call(field(mythics, "protection"), "carried", new Class[] {Player.class}, p);
      require(artifact != null && artifact.type == type, "command did not deliver " + type);
      var saved = new StateStore(mythics.getDataFolder().toPath());
      require(
          saved.crafted.contains(type)
              && p.getUniqueId().equals(saved.artifacts.get(artifact.id).holder),
          "command did not save allowance/custody");
      String recipe = "mythic_" + type.key;
      require(
          crafts.consumeOwnedAllowance(recipe, crafts.registry().owner(recipe), other.getUniqueId())
              != null,
          "command did not consume ConfigurableCrafts allowance");
      mythics
          .getCommand("mythics")
          .execute(
              getServer().getConsoleSender(),
              "mythics",
              new String[] {"give", other.getName(), type.key});
      require(
          call(field(mythics, "protection"), "carried", new Class[] {Player.class}, other) == null,
          "command duplicated a unique artifact");
      if (type == MythicType.BLAZING) {
        require(
            Items.id(p.getInventory().getItemInOffHand()).equals(artifact.id),
            "command did not bind heart");
        require(p.getInventory().contains(Material.SHIELD), "command discarded offhand shield");
      }
      recover(type);
      require(
          crafts.consumeOwnedAllowance(recipe, crafts.registry().owner(recipe), other.getUniqueId())
              == null,
          "recovery did not restore command allowance");
      purge(type);
    }
    p.getInventory().clear();
    getLogger()
        .info(
            "NATIVE PASS"
                + " six-command-grants-durable-custody-both-allowances-uniqueness-offhand-recovery");
  }

  static void set(Object object, String name, Object value) throws Exception {
    var f = object.getClass().getDeclaredField(name);
    f.setAccessible(true);
    f.set(object, value);
  }

  static long stopSoundCount(List<Object> output, String key) {
    return output.stream()
        .filter(
            packet ->
                packet
                        instanceof
                        net.minecraft.network.protocol.game.ClientboundStopSoundPacket stop
                    && stop.getName() != null
                    && stop.getName().toString().equals(key))
        .count();
  }

  static long soundCount(List<Object> output, String key) {
    return output.stream()
        .filter(
            packet ->
                packet instanceof net.minecraft.network.protocol.game.ClientboundSoundPacket sound
                        && sound.getSound().value().location().toString().equals(key)
                    || packet
                            instanceof
                            net.minecraft.network.protocol.game.ClientboundSoundEntityPacket
                                soundEntity
                        && soundEntity.getSound().value().location().toString().equals(key))
        .count();
  }

  static int particleCount(List<Object> output) {
    return output.stream()
        .filter(
            packet ->
                packet
                    instanceof net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket)
        .mapToInt(
            packet ->
                ((net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket) packet)
                    .getCount())
        .sum();
  }

  void chargeReleaseAndTelegraphs(
      net.minecraft.server.level.ServerPlayer handle,
      net.minecraft.server.level.ServerPlayer observer)
      throws Exception {
    Player p = handle.getBukkitEntity();
    Object abilities = field(mythics, "abilities");
    Object protection = field(mythics, "protection");
    long time = p.getWorld().getFullTime();
    p.getWorld().setTime(14000);
    try {
      for (int mode = 0; mode < 5; mode++) {
        var type =
            mode == 0
                ? MythicType.GUARDIAN
                : mode == 1 ? MythicType.SCULK : mode == 2 ? MythicType.DIAL : MythicType.BLAZING;
        boolean summoning = mode == 4;
        grant(p, type);
        var artifact =
            (StateStore.Artifact) call(protection, "held", new Class[] {Player.class}, p);
        artifact.xp = 2000;
        begin(p, type == MythicType.GUARDIAN || type == MythicType.DIAL || summoning);
        Object charge = ((Map<?, ?>) field(abilities, "charges")).get(p.getUniqueId());
        require(charge != null, "charge did not begin: " + mode);
        double work = type == MythicType.SCULK ? 1 : 10;
        set(charge, "work", work);
        set(abilities, "tick", ((long) field(abilities, "tick") / 5 + 1) * 5);
        packets(handle);
        packets(observer);
        call(
            abilities,
            "chargeFeedback",
            new Class[] {Player.class, charge.getClass(), StateStore.Artifact.class},
            p,
            charge,
            artifact);
        var nearby = packets(observer);
        require(particleCount(nearby) > 0, "nearby player missed charge particles " + mode);
        if (type != MythicType.SCULK)
          require(particleCount(nearby) == 8, "charge particle count " + mode);
        String sound =
            type == MythicType.SCULK
                ? "minecraft:block.sculk_sensor.clicking"
                : type == MythicType.DIAL
                    ? "minecraft:block.beacon.power_select"
                    : type == MythicType.BLAZING
                        ? summoning
                            ? "minecraft:entity.zombie.ambient"
                            : "minecraft:entity.wither.ambient"
                        : null;
        if (sound != null) require(soundCount(nearby, sound) == 1, "nearby charging sound " + mode);
        call(
            abilities,
            "chargeFeedback",
            new Class[] {Player.class, charge.getClass(), StateStore.Artifact.class},
            p,
            charge,
            artifact);
        require(
            sound == null || soundCount(packets(observer), sound) == 0,
            "charge sound repeated within second");
        p.clearActiveItem();
        call(abilities, "releaseCharge", new Class[] {Player.class, charge.getClass()}, p, charge);
        require((boolean) field(charge, "suspended"), "early release discarded charge " + mode);
        long pause = (long) field(charge, "pauseStart");
        if (sound != null) {
          require(stopSoundCount(packets(observer), sound) == 1, "observer charge stop " + mode);
          require(stopSoundCount(packets(handle), sound) == 1, "caster charge stop " + mode);
        } else {
          packets(observer);
          packets(handle);
        }
        for (int i = 0; i < 20; i++) call(abilities, "tick", new Class[] {});
        require((double) field(charge, "work") == work / 2, "release did not decay " + mode);
        require(
            particleCount(packets(observer)) == 0, "suspended charge emitted particles " + mode);
        call(
            abilities,
            "teleport",
            new Class[] {org.bukkit.event.player.PlayerTeleportEvent.class},
            new org.bukkit.event.player.PlayerTeleportEvent(p, p.getLocation(), p.getLocation()));
        require(
            (long) field(charge, "pauseStart") == pause, "repeated interruption restarted decay");
        begin(p, type == MythicType.GUARDIAN || type == MythicType.DIAL || summoning);
        require(
            ((Map<?, ?>) field(abilities, "charges")).get(p.getUniqueId()) == charge
                && !(boolean) field(charge, "suspended"),
            "same charge did not resume " + mode);
        require(artifact.xp == 2000 && artifact.cooldowns.isEmpty(), "suspension spent resources");
        if (sound != null) {
          call(
              abilities,
              "chargeFeedback",
              new Class[] {Player.class, charge.getClass(), StateStore.Artifact.class},
              p,
              charge,
              artifact);
          require(soundCount(packets(observer), sound) == 1, "resumed charge sound " + mode);
          packets(handle);
        }
        call(
            abilities,
            "damaged",
            new Class[] {org.bukkit.event.entity.EntityDamageEvent.class},
            new org.bukkit.event.entity.EntityDamageEvent(
                p, org.bukkit.event.entity.EntityDamageEvent.DamageCause.CUSTOM, 1));
        require(
            ((Map<?, ?>) field(abilities, "charges")).get(p.getUniqueId()) == charge,
            "damage discarded charge " + mode);
        require(
            (boolean) field(charge, "suspended") == (type == MythicType.GUARDIAN),
            "damage interruption must be exclusive to Tomus Abyssi " + mode);
        if (type == MythicType.GUARDIAN) begin(p, true);
        p.clearActiveItem();
        purge(type);
        if (sound != null) {
          require(stopSoundCount(packets(observer), sound) == 1, "cancelled charge sound " + mode);
          require(stopSoundCount(packets(handle), sound) == 1, "cancelled caster sound " + mode);
        }
      }
    } finally {
      p.getWorld().setFullTime(time);
      p.clearActiveItem();
    }
    getLogger()
        .info(
            "NATIVE PASS"
                + " five-modes-release-decay-resume-no-spending-nearby-eight-particle-pulses-throttled-sounds");
  }

  void generatedWardens(net.minecraft.server.level.ServerPlayer handle) throws Exception {
    Player p = handle.getBukkitEntity();
    World world = p.getWorld();
    var level = ((org.bukkit.craftbukkit.CraftWorld) world).getHandle();
    Object terrain = field(field(mythics, "abilities"), "terrain");
    Settings settings = (Settings) field(mythics, "settings");
    var spec =
        settings.specs(MythicType.SCULK).stream()
            .filter(s -> s.key().equals("wardens"))
            .findFirst()
            .orElseThrow();
    double previous = settings.value(MythicType.SCULK, "wardens");
    Location at = new Location(world, 10, 99, 10), disabled = at.clone().add(-20, 0, -20);
    try {
      world.getEntitiesByClass(Warden.class).forEach(Entity::remove);
      settings.set(MythicType.SCULK, spec, 1);
      call(
          terrain,
          "placeFeature",
          new Class[] {MythicType.class, Location.class, Location.class, BlockData.class},
          MythicType.SCULK,
          at,
          at,
          Material.SCULK_SHRIEKER.createBlockData());
      require(
          ((org.bukkit.block.data.type.SculkShrieker) at.getBlock().getBlockData()).isCanSummon(),
          "default generated shrieker cannot summon");
      for (var fake : fakes)
        fake.getWardenSpawnTracker()
            .ifPresent(net.minecraft.world.entity.monster.warden.WardenSpawnTracker::reset);
      handle.getWardenSpawnTracker().orElseThrow().setWarningLevel(3);
      var block =
          (net.minecraft.world.level.block.entity.SculkShriekerBlockEntity)
              level.getBlockEntity(new net.minecraft.core.BlockPos(10, 99, 10));
      block.tryShriek(level, handle);
      require((int) field(block, "warningLevel") == 4, "vanilla warning escalation failed");
      block.tryRespond(level);
      require(
          !world.getEntitiesByClass(Warden.class).isEmpty(),
          "eligible native shrieker did not summon a Warden");
      world.getEntitiesByClass(Warden.class).forEach(Entity::remove);
      settings.set(MythicType.SCULK, spec, 0);
      require(
          ((org.bukkit.block.data.type.SculkShrieker) at.getBlock().getBlockData()).isCanSummon(),
          "toggle changed existing shrieker");
      call(
          terrain,
          "placeFeature",
          new Class[] {MythicType.class, Location.class, Location.class, BlockData.class},
          MythicType.SCULK,
          disabled,
          disabled,
          Material.SCULK_SHRIEKER.createBlockData());
      require(
          !((org.bukkit.block.data.type.SculkShrieker) disabled.getBlock().getBlockData())
              .isCanSummon(),
          "disabled generated shrieker can summon");
      var off =
          (net.minecraft.world.level.block.entity.SculkShriekerBlockEntity)
              level.getBlockEntity(
                  new net.minecraft.core.BlockPos(
                      disabled.getBlockX(), disabled.getBlockY(), disabled.getBlockZ()));
      off.tryShriek(level, handle);
      require((int) field(off, "warningLevel") == 0, "disabled shrieker added a warning");
      off.tryRespond(level);
      require(
          world.getEntitiesByClass(Warden.class).isEmpty(), "disabled shrieker spawned a Warden");
    } finally {
      settings.set(MythicType.SCULK, spec, previous);
      at.getBlock().setType(Material.AIR, false);
      disabled.getBlock().setType(Material.AIR, false);
      // Removing a still-shrieking block can respond once more before removal.
      world.getEntitiesByClass(Warden.class).forEach(Entity::remove);
      for (var fake : fakes)
        fake.getWardenSpawnTracker()
            .ifPresent(net.minecraft.world.entity.monster.warden.WardenSpawnTracker::reset);
    }
    getLogger()
        .info(
            "NATIVE PASS"
                + " generated-shrieker-vanilla-warning-warden-spawn-toggle-existing-unchanged");
  }

  void paleTreeIntegrity(Player p) throws Exception {
    World world = p.getWorld();
    Location origin = new Location(world, -96, 190, -96);
    for (int x = -8; x <= -4; x++) for (int z = -8; z <= -4; z++) world.loadChunk(x, z);
    for (int x = -18; x <= 18; x++)
      for (int z = -18; z <= 18; z++) {
        world.getBlockAt(-96 + x, 189, -96 + z).setType(Material.DIRT, false);
        for (int y = 190; y <= 225; y++)
          world.getBlockAt(-96 + x, y, -96 + z).setType(Material.AIR, false);
      }
    int chunks = world.getLoadedChunks().length;
    Object bridge = field(mythics, "nativeBridge");
    Material[] plants = {
      Material.SHORT_GRASS,
      Material.FERN,
      Material.DANDELION,
      Material.TALL_GRASS,
      Material.LARGE_FERN,
      Material.ROSE_BUSH
    };
    Object terrain = field(field(mythics, "abilities"), "terrain");
    for (long seed = 0; seed < 24; seed++) {
      Material plant = plants[(int) seed % plants.length];
      for (int x = 0; x <= 1; x++)
        for (int z = 0; z <= 1; z++) {
          var bottom = plant.createBlockData();
          origin.clone().add(x, 0, z).getBlock().setBlockData(bottom, false);
          if (bottom instanceof org.bukkit.block.data.Bisected top) {
            top.setHalf(org.bukkit.block.data.Bisected.Half.TOP);
            origin.clone().add(x, 1, z).getBlock().setBlockData(top, false);
          }
        }
      Map<Location, BlockData> result =
          (Map<Location, BlockData>)
              call(
                  bridge,
                  "feature",
                  new Class[] {String.class, Location.class, double.class, long.class},
                  "minecraft:pale_garden_vegetation",
                  origin,
                  16.0,
                  seed);
      require(!result.isEmpty(), "native tree failed on clear dirt at seed " + seed);
      for (int x = 0; x <= 1; x++)
        for (int z = 0; z <= 1; z++)
          for (int y = 0; y < 3; y++) {
            var data = result.get(origin.clone().add(x, y, z));
            require(
                data != null
                    && (data.getMaterial() == Material.PALE_OAK_LOG
                        || data.getMaterial() == Material.CREAKING_HEART),
                "hanging moss replaced native basal trunk at seed "
                    + seed
                    + " position "
                    + x
                    + ","
                    + y
                    + ","
                    + z);
          }
      require(
          result.values().stream().filter(d -> d.getMaterial() == Material.PALE_OAK_LOG).count()
              >= 20,
          "native tree trunk was truncated at seed " + seed);
      require(
          result.values().stream().anyMatch(d -> d.getMaterial() == Material.PALE_OAK_LEAVES),
          "native tree lost canopy");
      require(origin.getBlock().getType() == plant, "tree staging modified live vegetation");
      for (var entry : result.entrySet())
        call(
            terrain,
            "placeFeature",
            new Class[] {MythicType.class, Location.class, Location.class, BlockData.class},
            MythicType.DIAL,
            origin,
            entry.getKey(),
            entry.getValue());
      for (int x = 0; x <= 1; x++)
        for (int z = 0; z <= 1; z++)
          for (int y = 0; y < 3; y++)
            require(
                Tag.LOGS.isTagged(origin.clone().add(x, y, z).getBlock().getType())
                    || origin.clone().add(x, y, z).getBlock().getType() == Material.CREAKING_HEART,
                "committed tree floated through " + plant + " seed " + seed);
      for (var location : result.keySet())
        location
            .getBlock()
            .setType(location.getBlockY() < 190 ? Material.DIRT : Material.AIR, false);
      for (int x = 0; x <= 1; x++)
        for (int z = 0; z <= 1; z++)
          for (int y = 0; y < 2; y++)
            origin.clone().add(x, y, z).getBlock().setType(Material.AIR, false);
    }
    // A feature must not return a clipped tree when its staging view crosses an unloaded chunk.
    var edgeChunk =
        Arrays.stream(world.getLoadedChunks())
            .filter(chunk -> !world.isChunkLoaded(chunk.getX() - 1, chunk.getZ()))
            .findFirst()
            .orElseThrow();
    Location edge = new Location(world, edgeChunk.getX() * 16, 190, edgeChunk.getZ() * 16 + 8);
    for (int x = 0; x <= 1; x++)
      for (int z = 0; z <= 1; z++) {
        edge.clone().add(x, -1, z).getBlock().setType(Material.DIRT, false);
        for (int y = 0; y <= 16; y++)
          edge.clone().add(x, y, z).getBlock().setType(Material.AIR, false);
      }
    require(
        !world.isChunkLoaded(edgeChunk.getX() - 1, edgeChunk.getZ()),
        "unloaded native tree fixture");
    Map<Location, BlockData> edgeResult =
        (Map<Location, BlockData>)
            call(
                bridge,
                "feature",
                new Class[] {String.class, Location.class, double.class, long.class},
                "minecraft:pale_garden_vegetation",
                edge,
                16.0,
                42L);
    require(edgeResult.isEmpty(), "tree staged across an unloaded chunk");
    require(world.getLoadedChunks().length <= chunks, "native trees forced chunk loads");
    getLogger()
        .info(
            "NATIVE PASS"
                + " pale-tree-staged-predicates-grounded-trunks-six-plants-canopies-24-seeds-loaded-only");
  }

  void plantWriteGuards(Player p) throws Exception {
    Location origin = new Location(p.getWorld(), -96, 190, -96);
    Location upper = origin.clone().add(0, 1, 0), changed = origin.clone().add(1, 0, 0);
    Object terrain = field(field(mythics, "abilities"), "terrain");
    var bottom = Material.TALL_GRASS.createBlockData();
    origin.getBlock().setBlockData(bottom, false);
    var top = (org.bukkit.block.data.Bisected) bottom.clone();
    top.setHalf(org.bukkit.block.data.Bisected.Half.TOP);
    upper.getBlock().setBlockData(top, false);
    org.bukkit.event.Listener guard = new org.bukkit.event.Listener() {};
    getServer()
        .getPluginManager()
        .registerEvent(
            org.bukkit.event.block.BlockSpreadEvent.class,
            guard,
            org.bukkit.event.EventPriority.HIGHEST,
            (listener, event) -> {
              if (((org.bukkit.event.block.BlockSpreadEvent) event)
                  .getBlock()
                  .getLocation()
                  .equals(upper))
                ((org.bukkit.event.block.BlockSpreadEvent) event).setCancelled(true);
            },
            this);
    try {
      Deque<?> jobs = (Deque<?>) field(terrain, "jobs");
      require(jobs.isEmpty(), "previous native terrain jobs unfinished");
      call(
          terrain,
          "queueGardenFeatures",
          new Class[] {
            String.class, Location.class, int.class, long.class, Iterator.class, Runnable.class
          },
          "minecraft:pale_garden_vegetation",
          origin,
          16,
          42L,
          List.of(origin).iterator(),
          (Runnable) () -> {});
      // Stage one actual native feature, then edit its live terrain before queued commits.
      ((Runnable) call(jobs.removeFirst(), "task", new Class[] {})).run();
      require(jobs.size() > 20, "native guarded tree did not stage");
      changed.getBlock().setType(Material.GLASS, false);
      while (!jobs.isEmpty()) call(terrain, "tick", new Class[] {});
      require(
          origin.getBlock().getType() == Material.TALL_GRASS
              && upper.getBlock().getType() == Material.TALL_GRASS,
          "protected upper half was destroyed or left unsupported");
      require(
          changed.getBlock().getType() == Material.GLASS,
          "concurrent edit was overwritten by native tree commit");
      Location built = origin.clone().add(3, 0, 0);
      for (Material material :
          List.of(Material.WATER, Material.LAVA, Material.GLASS, Material.CHEST)) {
        built.getBlock().setType(material, false);
        call(
            terrain,
            "placeFeature",
            new Class[] {MythicType.class, Location.class, Location.class, BlockData.class},
            MythicType.DIAL,
            origin,
            built,
            Material.PALE_OAK_LOG.createBlockData());
        require(built.getBlock().getType() == material, "tree replaced excluded block " + material);
      }
    } finally {
      org.bukkit.event.HandlerList.unregisterAll(guard);
      for (int x = -18; x <= 18; x++)
        for (int z = -18; z <= 18; z++)
          for (int y = 0; y <= 35; y++)
            origin.clone().add(x, y, z).getBlock().setType(Material.AIR, false);
    }
    getLogger()
        .info(
            "NATIVE PASS"
                + " native-tree-protected-tall-plant-halves-stale-edits-no-fluid-glass-container-replacement");
  }

  void expandedGarden(Player p) throws Exception {
    World world = p.getWorld();
    Location origin = new Location(world, 96, 190, 96);
    for (int x = 2; x <= 9; x++) for (int z = 2; z <= 9; z++) world.loadChunk(x, z);
    for (int x = -48; x <= 48; x++)
      for (int z = -48; z <= 48; z++) {
        world.getBlockAt(96 + x, 189, 96 + z).setType(Material.STONE, false);
        for (int y = 190; y <= 210; y++)
          world.getBlockAt(96 + x, y, 96 + z).setType(Material.AIR, false);
      }
    var chest = origin.clone().add(1, -1, 0).getBlock();
    chest.setType(Material.CHEST, false);
    var bedrock = origin.clone().add(2, -1, 0).getBlock();
    bedrock.setType(Material.BEDROCK, false);
    int chunks = world.getLoadedChunks().length;
    Object terrain = field(field(mythics, "abilities"), "terrain");
    call(terrain, "garden", new Class[] {Location.class, int.class}, origin, 48);
    for (int i = 0; i < 10000 && !((Deque<?>) field(terrain, "jobs")).isEmpty(); i++)
      call(terrain, "tick", new Class[] {});
    require(
        ((Deque<?>) field(terrain, "jobs")).isEmpty(),
        "expanded garden did not finish bounded jobs");
    int outerMoss = 0, logs = 0, flowers = 0;
    for (int x = -48; x <= 48; x++)
      for (int z = -48; z <= 48; z++) {
        var ground = world.getBlockAt(96 + x, 189, 96 + z);
        Material flower = world.getBlockAt(96 + x, 190, 96 + z).getType();
        if (flower == Material.OPEN_EYEBLOSSOM || flower == Material.CLOSED_EYEBLOSSOM) {
          flowers++;
          require(
              flower.createBlockData().isSupported(world.getBlockAt(96 + x, 190, 96 + z)),
              "native eyeblossom has invalid support");
        }
        if (x * x + z * z > 32 * 32 && ground.getType() == Material.PALE_MOSS_BLOCK) outerMoss++;
        for (int y = 190; y <= 210; y++)
          if (world.getBlockAt(96 + x, y, 96 + z).getType() == Material.PALE_OAK_LOG) logs++;
      }
    require(outerMoss > 100, "expanded native moss coverage stayed near center: " + outerMoss);
    require(logs > 1000, "expanded garden did not produce a dense native forest: " + logs);
    require(flowers > 0 && flowers < 200, "expanded garden missing sparse eyeblossoms: " + flowers);
    require(
        world.getBiome(96, 157, 96) == org.bukkit.block.Biome.PALE_GARDEN
            && world.getBiome(96, 221, 96) == org.bukkit.block.Biome.PALE_GARDEN,
        "native garden biome does not cover surface +/-32");
    require(
        world.getBiome(96, 152, 96) != org.bukkit.block.Biome.PALE_GARDEN
            && world.getBiome(96, 224, 96) != org.bukkit.block.Biome.PALE_GARDEN,
        "native garden biome extends beyond intended cells");
    require(
        chest.getType() == Material.CHEST && bedrock.getType() == Material.BEDROCK,
        "expanded garden replaced protected blocks");
    require(world.getLoadedChunks().length == chunks, "expanded garden forced chunk loads");
    getLogger()
        .info(
            "NATIVE PASS expanded-48-block-garden-native-moss-trees-loaded-only outer-moss="
                + outerMoss
                + " logs="
                + logs
                + " eyeblossoms="
                + flowers);
  }

  void guardianResume(Player p) throws Exception {
    Object abilities = field(mythics, "abilities");
    begin(p, true);
    for (int i = 0; i < 30; i++) call(abilities, "tick", new Class[] {});
    Object charge = ((Map<?, ?>) field(abilities, "charges")).get(p.getUniqueId());
    call(
        abilities,
        "switched",
        new Class[] {org.bukkit.event.player.PlayerItemHeldEvent.class},
        new org.bukkit.event.player.PlayerItemHeldEvent(p, 0, 1));
    p.getInventory().setHeldItemSlot(1);
    p.clearActiveItem();
    for (int i = 0; i < 20; i++) call(abilities, "tick", new Class[] {});
    require((double) field(charge, "work") == 15, "guardian did not decay to half charge");
    p.getInventory().setHeldItemSlot(0);
    begin(p, true);
    require(
        ((Map<?, ?>) field(abilities, "charges")).get(p.getUniqueId()) == charge,
        "guardian resume replaced charge identity");
    for (int i = 0; i < 44; i++) call(abilities, "tick", new Class[] {});
    require(!(boolean) field(charge, "firing"), "guardian counted suspended wall ticks as charge");
    packets(fakes.get(1));
    call(abilities, "tick", new Class[] {});
    require((boolean) field(charge, "firing"), "guardian failed to fire after remaining charge");
    require(
        packets(fakes.get(1)).stream()
                .filter(
                    packet ->
                        packet
                                instanceof
                                net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket
                                    particles
                            && particles.getCount() == 24)
                .count()
            == 1,
        "Guardian beam start burst missing or duplicated");
    call(abilities, "tick", new Class[] {});
    require(
        packets(fakes.get(1)).stream()
            .noneMatch(
                packet ->
                    packet
                            instanceof
                            net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket
                                particles
                        && particles.getCount() == 24),
        "Guardian repeated activation burst");
    call(
        abilities,
        "switched",
        new Class[] {org.bukkit.event.player.PlayerItemHeldEvent.class},
        new org.bukkit.event.player.PlayerItemHeldEvent(p, 0, 1));
    require(
        ((Map<?, ?>) field(abilities, "charges")).isEmpty(),
        "active guardian beam resumed after switch");
    p.clearActiveItem();
    ((StateStore.Artifact)
            call(field(mythics, "protection"), "held", new Class[] {Player.class}, p))
        .cooldowns.clear();
    getLogger().info("NATIVE PASS guardian-decay-resume-and-active-beam-cancellation");
  }

  void guardianKnockback(Player p) throws Exception {
    Object abilities = field(mythics, "abilities");
    Cow target = p.getWorld().spawn(p.getLocation().add(8, 0, 0), Cow.class);
    target.setAI(false);
    try {
      for (double amount : new double[] {0, .15, 1}) {
        target.setHealth(10);
        target.setNoDamageTicks(0);
        target.setVelocity(new org.bukkit.util.Vector());
        call(
            abilities,
            "guardianHit",
            new Class[] {Player.class, LivingEntity.class, double.class, double.class},
            p,
            target,
            1.0,
            amount);
        require(target.getHealth() < 10, "guardian knockback fixture did not take damage");
        require(
            Math.abs(target.getVelocity().getX() - amount) < .00001
                && Math.abs(target.getVelocity().getY() - amount * .35) < .00001
                && Math.abs(target.getVelocity().getZ()) < .00001,
            "guardian native knockback not suppressed/scaled: " + target.getVelocity());
      }
    } finally {
      target.remove();
    }
    getLogger().info("NATIVE PASS guardian-zero-default-custom-knockback");
  }

  void heartMainHand(net.minecraft.server.level.ServerPlayer handle) throws Exception {
    Player p = handle.getBukkitEntity();
    p.setFoodLevel(10);
    p.setSneaking(false);
    call(handle.connection, "markClientLoaded", new Class[] {});
    require(handle.connection.hasClientLoaded(), "native input fixture is not client-loaded");
    try {
      for (Material item : List.of(Material.COOKED_BEEF, Material.SHIELD)) {
        p.getInventory().setItemInMainHand(new ItemStack(item));
        handle.connection.handleUseItem(
            new net.minecraft.network.protocol.game.ServerboundUseItemPacket(
                net.minecraft.world.InteractionHand.MAIN_HAND, 0, p.getYaw(), p.getPitch()));
        require(
            p.hasActiveItem()
                && handle.getUsedItemHand() == net.minecraft.world.InteractionHand.MAIN_HAND,
            "bound heart intercepted native " + item + " main-hand use");
        require(
            !((Map<?, ?>) field(field(mythics, "abilities"), "charges"))
                .containsKey(p.getUniqueId()),
            "main-hand item started heart charge");
        p.clearActiveItem();
      }
    } finally {
      p.getInventory().setItemInMainHand(null);
    }
    getLogger()
        .info(
            "NATIVE PASS "
                + Items.type(p.getInventory().getItemInOffHand())
                + "-main-hand-food-and-shield-input");
  }

  void blueSkullPhysics(Player p) throws Exception {
    Object bridge = field(mythics, "nativeBridge");
    Settings settings = (Settings) field(mythics, "settings");
    var terrain =
        settings.specs(MythicType.BLAZING).stream()
            .filter(spec -> spec.key().equals("terrain"))
            .findFirst()
            .orElseThrow();
    for (double speed : new double[] {.1, 1.4, 5}) {
      WitherSkull skull =
          p.getWorld().spawn(new Location(p.getWorld(), 0, 200, 0), WitherSkull.class);
      skull.setShooter(p);
      skull.setCharged(true);
      try {
        call(
            bridge,
            "skullSpeed",
            new Class[] {WitherSkull.class, org.bukkit.util.Vector.class, double.class},
            skull,
            new org.bukkit.util.Vector(0, 1, 0),
            speed);
        var handle = ((org.bukkit.craftbukkit.entity.CraftWitherSkull) skull).getHandle();
        var spawn =
            (net.minecraft.network.protocol.Packet)
                call(bridge, "add", new Class[] {net.minecraft.world.entity.Entity.class}, handle);
        var transformed =
            (List<?>)
                call(
                    bridge,
                    "transform",
                    new Class[] {Object.class, UUID.class, Map.class},
                    new net.minecraft.network.protocol.game.ClientboundBundlePacket(List.of(spawn)),
                    p.getUniqueId(),
                    new HashMap<>());
        int powerPackets = 0;
        for (var packet :
            ((net.minecraft.network.protocol.game.ClientboundBundlePacket) transformed.getFirst())
                .subPackets())
          if (packet
              instanceof
              net.minecraft.network.protocol.game.ClientboundProjectilePowerPacket power) {
            require(
                power.getId() == skull.getEntityId()
                    && Math.abs(power.getAccelerationPower() - handle.accelerationPower) < .000001,
                "new observer received wrong blue skull acceleration");
            powerPackets++;
          }
        require(powerPackets == 1, "missing blue skull acceleration in bundled spawn");
        double start = skull.getLocation().getY();
        for (int i = 0; i < 12; i++) {
          handle.tick();
          require(
              Math.abs(skull.getVelocity().length() - speed) < .00001,
              "blue skull slowed after tick " + i);
        }
        require(
            Math.abs(skull.getLocation().getY() - start - speed * 12) < .0001,
            "blue skull configured speed did not match displacement");
      } finally {
        skull.remove();
      }
    }
    var cancelled = new java.util.concurrent.atomic.AtomicBoolean(false);
    var listener =
        new org.bukkit.event.Listener() {
          @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST)
          public void explode(org.bukkit.event.entity.EntityExplodeEvent event) {
            if (event.getEntity() instanceof WitherSkull && cancelled.get())
              event.setCancelled(true);
          }
        };
    getServer().getPluginManager().registerEvents(listener, this);
    try {
      for (int mode = 0; mode < 3; mode++) {
        settings.set(MythicType.BLAZING, terrain, mode == 1 ? 0 : 1);
        cancelled.set(mode == 2);
        Location target = new Location(p.getWorld(), 0, 200, 0);
        target.getBlock().setType(Material.DIRT, false);
        WitherSkull skull = p.getWorld().spawn(target.clone().add(.5, .5, -.1), WitherSkull.class);
        skull.setShooter(p);
        skull.setCharged(true);
        skull
            .getPersistentDataContainer()
            .set(
                new NamespacedKey("mythicitems", "skull"),
                PersistentDataType.STRING,
                p.getUniqueId().toString());
        try {
          var handle = ((org.bukkit.craftbukkit.entity.CraftWitherSkull) skull).getHandle();
          handle.preHitTargetOrDeflectSelf(
              new net.minecraft.world.phys.BlockHitResult(
                  new net.minecraft.world.phys.Vec3(.5, 200.5, 0),
                  net.minecraft.core.Direction.NORTH,
                  new net.minecraft.core.BlockPos(0, 200, 0),
                  false));
          require(
              target.getBlock().getType() == (mode == 0 ? Material.AIR : Material.DIRT),
              "blue skull terrain/cancellation failed in mode " + mode);
        } finally {
          skull.remove();
          target.getBlock().setType(Material.AIR, false);
        }
      }
    } finally {
      org.bukkit.event.HandlerList.unregisterAll(listener);
      settings.set(MythicType.BLAZING, terrain, 1);
    }
    getLogger()
        .info("NATIVE PASS blue-skull-multitick-speeds-and-vanilla-terrain-toggle-cancellation");
  }

  void dialFeedback(net.minecraft.server.level.ServerPlayer handle) throws Exception {
    Player player = handle.getBukkitEntity();
    Object abilities = field(mythics, "abilities");
    World world = player.getWorld();
    long time = world.getFullTime();
    Settings settings = (Settings) field(mythics, "settings");
    var conversion =
        settings.specs(MythicType.DIAL).stream()
            .filter(spec -> spec.key().equals("conversion"))
            .findFirst()
            .orElseThrow();
    settings.set(MythicType.DIAL, conversion, 0);
    world.setTime(14000);
    try {
      packets(handle);
      begin(player, true);
      for (int i = 0; i < 40; i++) call(abilities, "tick", new Class[] {});
      var output = packets(handle);
      require(
          output.stream()
              .anyMatch(
                  packet ->
                      packet
                          instanceof
                          net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket),
          "missing Dial pale particles");
      for (String sound :
          List.of("minecraft:entity.creaking.activate", "minecraft:block.beacon.activate"))
        require(
            output.stream()
                    .filter(
                        packet ->
                            packet
                                    instanceof
                                    net.minecraft.network.protocol.game.ClientboundSoundPacket audio
                                && audio.getSound().value().location().toString().equals(sound))
                    .count()
                == 1,
            "Dial activation sound missing or duplicated: " + sound);
      begin(player, true);
      for (int i = 0; i < 40; i++) call(abilities, "tick", new Class[] {});
      require(
          packets(handle).stream()
              .noneMatch(
                  packet ->
                      packet
                              instanceof
                              net.minecraft.network.protocol.game.ClientboundSoundPacket audio
                          && audio
                              .getSound()
                              .value()
                              .location()
                              .toString()
                              .equals("minecraft:entity.creaking.activate")),
          "rejected Dial use announced activation");
      call(field(abilities, "summons"), "purge", new Class[] {MythicType.class}, MythicType.DIAL);
    } finally {
      settings.set(MythicType.DIAL, conversion, 1);
      world.setFullTime(time);
      player.clearActiveItem();
    }
    getLogger().info("NATIVE PASS dial-charge-and-successful-only-activation-feedback");
  }

  void guardian(Player p) throws Exception {
    p.setRotation(0, 0);
    for (int x = -1; x <= 1; x++)
      for (int z = 0; z <= 9; z++)
        for (int y = 99; y <= 102; y++)
          p.getWorld().getBlockAt(x, y, z).setType(Material.AIR, false);
    p.getWorld().getBlockAt(0, 100, 7).setType(Material.OAK_PLANKS, false);
    Cow cow = p.getWorld().spawn(new Location(p.getWorld(), 0, 99.5, 4), Cow.class);
    cow.setAI(false);
    try {
      begin(p, true);
      Object abilities = field(mythics, "abilities");
      for (int i = 0; i < 100; i++) call(abilities, "tick", new Class[] {});
      require(cow.isDead() || cow.getHealth() < 10, "guardian did not hit wild passive mob");
      require(
          p.getWorld().getBlockAt(0, 100, 7).getType() == Material.AIR,
          "guardian did not mine manufactured block");
      var event =
          new org.bukkit.event.entity.EntityDamageEvent(
              p, org.bukkit.event.entity.EntityDamageEvent.DamageCause.CUSTOM, 1);
      call(
          abilities,
          "damaged",
          new Class[] {org.bukkit.event.entity.EntityDamageEvent.class},
          event);
      require(((Map) field(abilities, "charges")).isEmpty(), "guardian damage interruption");
      p.clearActiveItem();
      getLogger().info("NATIVE PASS guardian-wild-target-mining-and-interruption");
    } finally {
      cow.remove();
    }
  }

  void creakingHealth(Player owner, Player victim) throws Exception {
    var creaking = owner.getWorld().spawn(owner.getLocation().add(14, 0, 0), Creaking.class);
    try {
      creaking
          .getPersistentDataContainer()
          .set(
              new NamespacedKey("mythicitems", "summoner"),
              PersistentDataType.STRING,
              owner.getUniqueId().toString());
      var hit =
          new org.bukkit.event.entity.EntityDamageByEntityEvent(
              creaking,
              victim,
              org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK,
              1);
      Object abilities = field(mythics, "abilities");
      call(
          abilities,
          "attacked",
          new Class[] {org.bukkit.event.entity.EntityDamageByEntityEvent.class},
          hit);
      call(
          abilities,
          "attacked",
          new Class[] {org.bukkit.event.entity.EntityDamageByEntityEvent.class},
          hit);
      require(
          victim.getAttribute(Attribute.MAX_HEALTH).getValue()
              == 20
                  - 2
                      * ((Settings) field(mythics, "settings"))
                          .value(MythicType.DIAL, "health-loss"),
          "summon hits did not stack HP loss");
      require(
          !victim.hasPotionEffect(org.bukkit.potion.PotionEffectType.POISON),
          "summon still applied poison");
      victim
          .getPersistentDataContainer()
          .set(
              new NamespacedKey("mythicitems", "creaking_health_until_tick"),
              PersistentDataType.LONG,
              mythics.states().gameTick - 1);
      call(abilities, "tick", new Class[] {});
      require(
          victim.getAttribute(Attribute.MAX_HEALTH).getValue() == 20,
          "expired HP loss did not restore native health");
      getLogger().info("NATIVE PASS creaking-health-loss-stacking-restoration-without-poison");
    } finally {
      creaking.remove();
    }
  }

  void sculkBlast(net.minecraft.server.level.ServerPlayer first, Player victim) throws Exception {
    Player owner = first.getBukkitEntity();
    World world = owner.getWorld();
    Location origin = owner.getLocation();
    Location originalVictim = victim.getLocation();
    victim.teleport(origin.clone().add(30, 0, 30));
    for (int x = -16; x <= 16; x++)
      for (int z = -16; z <= 16; z++)
        for (int y = 99; y <= 116; y++) world.getBlockAt(x, y, z).setType(Material.AIR, false);
    grant(owner, MythicType.SCULK);
    var artifact =
        mythics.states().artifacts.values().stream()
            .filter(a -> a.type == MythicType.SCULK)
            .findFirst()
            .orElseThrow();
    artifact.xp = StateStore.xpAtLevel(100);
    mythics.states().save();
    Cow cow = world.spawn(origin.clone().add(2, 0, 0), Cow.class);
    cow.setAI(false);
    var zombie = world.spawn(origin.clone().add(-2, 0, 0), org.bukkit.entity.Zombie.class);
    zombie.setAI(false);
    var settings = (Settings) field(mythics, "settings");
    double maxRadius = settings.value(MythicType.SCULK, "radius-max");
    Cow outside = world.spawn(origin.clone().add(maxRadius + 1, 0, 0), Cow.class);
    outside.setAI(false);
    double outsideHealth = outside.getHealth();
    try {
      begin(owner, false);
      Object abilities = field(mythics, "abilities");
      Object charge = ((Map<?, ?>) field(abilities, "charges")).get(owner.getUniqueId());
      var work = charge.getClass().getDeclaredField("work");
      work.setAccessible(true);
      set(charge, "windupRemaining", 0L);
      work.setDouble(charge, settings.value(MythicType.SCULK, "max-spend") * 20
          / settings.value(MythicType.SCULK, "charge-rate"));
      packets(first);
      for (int i = 0; i < 10; i++) call(abilities, "tick", new Class[] {});
      var preview =
          packets(first).stream()
              .filter(
                  packet ->
                      packet
                              instanceof
                              net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket
                                  particle
                          && particle.getParticle().getType()
                              == net.minecraft.core.particles.ParticleTypes.SCULK_SOUL)
              .toList();
      require(!preview.isEmpty(), "missing sculk_soul charge packets");
      for (var packet : preview) {
        var particle = (net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket) packet;
        require(
            new Location(world, particle.getX(), particle.getY(), particle.getZ())
                    .distanceSquared(origin)
                <= maxRadius * maxRadius + .0001,
            "charge particle escaped blast radius");
      }
      double before = cow.getHealth(), zombieBefore = zombie.getHealth();
      call(abilities, "blast", new Class[] {Player.class, charge.getClass()}, owner, charge);
      call(abilities, "cancelCharge", new Class[] {Player.class}, owner);
      owner.clearActiveItem();
      for (int i = 0; i < 8; i++) call(abilities, "tick", new Class[] {});
      var release = packets(first);
      long sonic =
          release.stream()
              .filter(
                  packet ->
                      packet
                              instanceof
                              net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket
                                  particle
                          && particle.getParticle().getType()
                              == net.minecraft.core.particles.ParticleTypes.SONIC_BOOM)
              .count();
      require(sonic > 16, "missing outward sonic_boom wave packets");
      long pops =
          release.stream()
              .filter(
                  packet ->
                      packet
                              instanceof
                              net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket
                                  particle
                          && particle.getParticle().getType()
                              == net.minecraft.core.particles.ParticleTypes.SCULK_CHARGE_POP)
              .count();
      require(pops >= 100, "missing dense sculk_charge_pop explosion: " + pops);
      require(cow.isDead() || cow.getHealth() < before, "sculk blast excluded passive cow");
      require(
          zombie.isDead() || zombie.getHealth() < zombieBefore,
          "sculk blast excluded hostile zombie");
      require(owner.getHealth() > 0, "sculk blast damaged owner");
      require(outside.getHealth() == outsideHealth, "sculk blast exceeded the particle radius");
      getLogger().info("NATIVE PASS sculk-charge-sonic-wave-and-passive-hostile-damage");
    } finally {
      cow.remove();
      zombie.remove();
      outside.remove();
      recover(MythicType.SCULK);
      victim.teleport(originalVictim);
    }
  }

  void chargeSkulls(Player p) throws Exception {
    begin(p, false);
    Object abilities = field(mythics, "abilities");
    Object charge = ((Map<?, ?>) field(abilities, "charges")).get(p.getUniqueId());
    var artifact =
        (StateStore.Artifact)
            call(field(mythics, "protection"), "held", new Class[] {Player.class}, p);
    packets(fakes.get(1));
    for (int i = 0; i < 19; i++) call(abilities, "tick", new Class[] {});
    require(
        ownedSkulls(p).isEmpty() && artifact.cooldowns.isEmpty(),
        "skulls fired before the default one-second charge");
    call(abilities, "tick", new Class[] {});
    require(
        ownedSkulls(p).size()
                == ((Settings) field(mythics, "settings"))
                    .integer(MythicType.BLAZING, "blue-skull-count")
            && ownedSkulls(p).stream().allMatch(WitherSkull::isCharged),
        "default charge did not fire configured blue skulls at tick twenty");
    require(
        soundCount(packets(fakes.get(1)), "minecraft:entity.wither.shoot") == 1,
        "skull firing feedback missing or duplicated nearby");
    long cooldown = artifact.cooldowns.get("active");
    call(
        abilities,
        "fireSkulls",
        new Class[] {Player.class, charge.getClass(), StateStore.Artifact.class},
        p,
        charge,
        artifact);
    require(
        artifact.cooldowns.get("active") == cooldown
            && soundCount(packets(fakes.get(1)), "minecraft:entity.wither.shoot") == 0,
        "skull activation repeated cooldown or feedback");
    skulls(p);
    Set<String> directions = new HashSet<>();
    for (WitherSkull skull : p.getWorld().getEntitiesByClass(WitherSkull.class))
      if (skull.getShooter() == p) {
        directions.add(skull.getDirection().toString());
        Zombie target = p.getWorld().spawn(p.getLocation().add(10, 0, 0), Zombie.class);
        try {
          var event =
              new org.bukkit.event.entity.EntityDamageByEntityEvent(
                  skull,
                  target,
                  org.bukkit.event.entity.EntityDamageEvent.DamageCause.PROJECTILE,
                  6);
          call(
              abilities,
              "attack",
              new Class[] {org.bukkit.event.entity.EntityDamageByEntityEvent.class},
              event);
          require(event.getDamage() == 25, "boosted skull direct damage");
        } finally {
          target.remove();
        }
        skull.remove();
      }
    require(
        directions.size()
            == ((Settings) field(mythics, "settings"))
                .integer(MythicType.BLAZING, "blue-skull-count"),
        "skulls did not spread into cone");
    require(
        ((Map) field(abilities, "charges")).isEmpty(), "maximum charge did not fire automatically");
    begin(p, true);
    charge = ((Map<?, ?>) field(abilities, "charges")).get(p.getUniqueId());
    packets(fakes.get(1));
    for (int i = 0; i < 40; i++) call(abilities, "tick", new Class[] {});
    require(
        soundCount(packets(fakes.get(1)), "minecraft:entity.zombie_villager.converted") == 1,
        "summoning feedback missing or duplicated nearby");
    cooldown = artifact.cooldowns.get("summons");
    call(
        abilities,
        "finishFixedCharge",
        new Class[] {Player.class, charge.getClass(), StateStore.Artifact.class},
        p,
        charge,
        artifact);
    require(
        artifact.cooldowns.get("summons") == cooldown
            && soundCount(packets(fakes.get(1)), "minecraft:entity.zombie_villager.converted") == 0,
        "summoning repeated cooldown or feedback");
    require(
        ((Map) field(abilities, "charges")).isEmpty(), "undead charge did not fire automatically");
    require(
        p.getWorld().getEntitiesByClass(Mob.class).stream()
                .filter(
                    m ->
                        p.getUniqueId()
                            .toString()
                            .equals(
                                m.getPersistentDataContainer()
                                    .get(
                                        new NamespacedKey("mythicitems", "summoner"),
                                        PersistentDataType.STRING)))
                .count()
            >= 8,
        "charged undead summon count");
    getLogger().info("NATIVE PASS simultaneous-blue-cone-damage-and-summon-charge");
  }

  List<WitherSkull> ownedSkulls(Player p) {
    return p.getWorld().getEntitiesByClass(WitherSkull.class).stream()
        .filter(skull -> skull.getShooter() == p)
        .toList();
  }

  void fixedSkullTiming(Player p) throws Exception {
    Settings settings = (Settings) field(mythics, "settings");
    var spec =
        settings.specs(MythicType.BLAZING).stream()
            .filter(s -> s.key().equals("charge"))
            .findFirst()
            .orElseThrow();
    double previous = settings.value(MythicType.BLAZING, "charge");
    Object abilities = field(mythics, "abilities");
    var artifact =
        (StateStore.Artifact)
            call(field(mythics, "protection"), "held", new Class[] {Player.class}, p);
    Long cooldown = artifact.cooldowns.remove("active");
    try {
      settings.set(MythicType.BLAZING, spec, 2.5);
      begin(p, false);
      Object charge = ((Map<?, ?>) field(abilities, "charges")).get(p.getUniqueId());
      for (int i = 0; i < 49; i++) call(abilities, "tick", new Class[] {});
      require(ownedSkulls(p).isEmpty(), "custom skull charge fired early");
      p.clearActiveItem();
      call(abilities, "releaseCharge", new Class[] {Player.class, charge.getClass()}, p, charge);
      require(
          (boolean) field(charge, "suspended") && !artifact.cooldowns.containsKey("active"),
          "partial custom charge fired on release");
      for (int i = 0; i < 20; i++) call(abilities, "tick", new Class[] {});
      require((double) field(charge, "work") == 24.5, "custom skull charge did not decay");
      begin(p, false);
      require(
          ((Map<?, ?>) field(abilities, "charges")).get(p.getUniqueId()) == charge,
          "custom skull charge did not resume same identity");
      for (int i = 0; i < 25; i++) call(abilities, "tick", new Class[] {});
      require(ownedSkulls(p).isEmpty(), "resumed skull charge fired early");
      call(abilities, "tick", new Class[] {});
      require(
          ownedSkulls(p).size()
                  == ((Settings) field(mythics, "settings"))
                      .integer(MythicType.BLAZING, "blue-skull-count")
              && ownedSkulls(p).stream().allMatch(WitherSkull::isCharged),
          "resumed custom charge did not fire configured blue skulls");
      ownedSkulls(p).forEach(Entity::remove);
      artifact.cooldowns.remove("active");
      begin(p, false);
      charge = ((Map<?, ?>) field(abilities, "charges")).get(p.getUniqueId());
      set(charge, "work", 50d);
      p.clearActiveItem();
      call(abilities, "releaseCharge", new Class[] {Player.class, charge.getClass()}, p, charge);
      require(
          ownedSkulls(p).size()
                  == ((Settings) field(mythics, "settings"))
                      .integer(MythicType.BLAZING, "blue-skull-count")
              && ((Map<?, ?>) field(abilities, "charges")).isEmpty(),
          "full custom charge failed to fire once on release");
      getLogger().info("NATIVE PASS configured-blue-skulls-custom-charge-release-decay-resume");
    } finally {
      ownedSkulls(p).forEach(Entity::remove);
      call(abilities, "cancelCharge", new Class[] {Player.class}, p);
      settings.set(MythicType.BLAZING, spec, previous);
      artifact.cooldowns.remove("active");
      if (cooldown != null) artifact.cooldowns.put("active", cooldown);
    }
  }

  void transfers(net.minecraft.server.level.ServerPlayer handle) throws Exception {
    Player p = handle.getBukkitEntity();
    Object protection = field(mythics, "protection");
    var scoreboard = p.getScoreboard();
    var original = scoreboard.registerNewTeam("nt_" + p.getUniqueId().toString().substring(0, 8));
    original.addEntry(p.getName());
    var artifact = (StateStore.Artifact) call(protection, "held", new Class[] {Player.class}, p);
    var listener = new org.bukkit.event.Listener() {};
    getServer()
        .getPluginManager()
        .registerEvent(
            org.bukkit.event.player.PlayerDropItemEvent.class,
            listener,
            org.bukkit.event.EventPriority.MONITOR,
            (l, event) -> ((org.bukkit.event.player.PlayerDropItemEvent) event).setCancelled(true),
            this);
    try {
      handle.drop(false);
      require(
          artifact == call(protection, "held", new Class[] {Player.class}, p),
          "cancelled native drop lost inventory item");
      require(p.getUniqueId().equals(artifact.holder), "cancelled native drop changed custody");
    } finally {
      org.bukkit.event.HandlerList.unregisterAll(listener);
    }
    require(handle.drop(false), "successful native drop rejected");
    var item =
        p.getWorld().getEntitiesByClass(Item.class).stream()
            .filter(
                candidate ->
                    artifact
                        .id
                        .toString()
                        .equals(
                            candidate
                                .getItemStack()
                                .getItemMeta()
                                .getPersistentDataContainer()
                                .get(
                                    new NamespacedKey("mythicitems", "id"),
                                    PersistentDataType.STRING)))
            .findFirst()
            .orElseThrow();
    call(
        protection,
        "confirmDrop",
        new Class[] {StateStore.Artifact.class, Item.class},
        artifact,
        item);
    require(artifact.holder == null, "successful native drop did not commit");
    require(item.isGlowing(), "dropped item did not glow");
    require(
        packets(handle).stream()
            .anyMatch(
                packet ->
                    packet
                        instanceof
                        net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket),
        "colored glow team packet missing");
    require(
        original.getName().equals(scoreboard.getEntryTeam(p.getName()).getName())
            && original.getEntries().equals(Set.of(p.getName())),
        "colored glow modified player scoreboard team");
    original.unregister();
    p.getInventory().setItemInMainHand(item.getItemStack().clone());
    artifact.holder = p.getUniqueId();
    item.getPersistentDataContainer()
        .set(
            new NamespacedKey("itemlock", "authorized_removal"), PersistentDataType.BYTE, (byte) 1);
    item.remove();
    getLogger().info("NATIVE PASS cancelled-and-successful-drops-with-colored-glow");
  }

  ItemStack stack(StateStore.Artifact artifact) throws Exception {
    return (ItemStack)
        call(field(mythics, "items"), "make", new Class[] {StateStore.Artifact.class}, artifact);
  }

  void grant(Player p, MythicType type) throws Exception {
    fixtureWriteGap();
    require(type != null, "valid type");
    require(
        call(field(mythics, "protection"), "held", new Class[] {Player.class}, p) == null,
        "recipient empty");
    var artifact = mythics.states().create(type);
    fixtureWriteGap();
    artifact.holder = p.getUniqueId();
    if (type.heart())
      call(
          field(mythics, "protection"),
          "bind",
          new Class[] {Player.class, StateStore.Artifact.class},
          p,
          artifact);
    else p.getInventory().setItemInMainHand(stack(artifact));
    fixtureWriteGap();
    mythics.states().save();
    fixtureWriteGap();
  }

  void offlineRemoval() throws Exception {
    UUID offline = UUID.randomUUID();
    var artifact = mythics.states().create(MythicType.SCULK);
    artifact.holder = offline;
    mythics.states().crafted.add(MythicType.SCULK);
    mythics.states().save();
    var crafts =
        (com.bountysmp.configurablecrafts.ConfigurableCraftsPlugin)
            getServer().getPluginManager().getPlugin("ConfigurableCrafts");
    crafts.registry().refreshAvailability();
    var recipeKey = crafts.registry().byId("mythic_sculk").managedKey(crafts);
    require(getServer().getRecipe(recipeKey) == null, "exhausted mythic recipe still registered");
    var server = ((org.bukkit.craftbukkit.CraftServer) getServer()).getServer();
    var ops =
        net.minecraft.resources.RegistryOps.create(
            net.minecraft.nbt.NbtOps.INSTANCE, server.registryAccess());
    var item =
        (net.minecraft.nbt.CompoundTag)
            net.minecraft.world.item.ItemStack.CODEC
                .encodeStart(
                    ops, org.bukkit.craftbukkit.inventory.CraftItemStack.asNMSCopy(stack(artifact)))
                .getOrThrow();
    var ordinary = new net.minecraft.nbt.CompoundTag();
    ordinary.putString("id", "minecraft:diamond");
    ordinary.putInt("count", 32);
    var bundle = new net.minecraft.nbt.CompoundTag();
    bundle.putString("id", "minecraft:bundle");
    bundle.putInt("count", 1);
    var contents = new net.minecraft.nbt.ListTag();
    contents.add(item.copy());
    contents.add(ordinary.copy());
    var components = new net.minecraft.nbt.CompoundTag();
    components.put("minecraft:bundle_contents", contents);
    bundle.put("components", components);
    var shulker = new net.minecraft.nbt.CompoundTag();
    shulker.putString("id", "minecraft:shulker_box");
    shulker.putInt("count", 1);
    var entries = new net.minecraft.nbt.ListTag();
    for (var contained : List.of(item, ordinary)) {
      var entry = new net.minecraft.nbt.CompoundTag();
      entry.putInt("slot", entries.size());
      entry.put("item", contained.copy());
      entries.add(entry);
    }
    var containerComponents = new net.minecraft.nbt.CompoundTag();
    containerComponents.put("minecraft:container", entries);
    shulker.put("components", containerComponents);
    var inventory = new net.minecraft.nbt.ListTag();
    inventory.add(item.copy());
    inventory.add(ordinary.copy());
    inventory.add(bundle);
    inventory.add(shulker);
    var ender = new net.minecraft.nbt.ListTag();
    ender.add(item.copy());
    ender.add(ordinary.copy());
    var root = new net.minecraft.nbt.CompoundTag();
    root.put("Inventory", inventory);
    root.put("EnderItems", ender);
    root.putInt("XpTotal", 987);
    root.putString("marker", "untouched");
    var folder = getServer().getWorlds().getFirst().getWorldFolder().toPath().resolve("playerdata");
    java.nio.file.Files.createDirectories(folder);
    var file = folder.resolve(offline + ".dat");
    var backup = folder.resolve(offline + ".dat_old");
    var online = getServer().getOnlinePlayers().iterator().next();
    var liveBundle =
        org.bukkit.craftbukkit.inventory.CraftItemStack.asBukkitCopy(
            net.minecraft.world.item.ItemStack.CODEC.parse(ops, bundle).getOrThrow());
    var liveShulker =
        org.bukkit.craftbukkit.inventory.CraftItemStack.asBukkitCopy(
            net.minecraft.world.item.ItemStack.CODEC.parse(ops, shulker).getOrThrow());
    online.getInventory().setItem(8, liveBundle);
    online.getEnderChest().setItem(0, liveShulker);
    var chestBlock = online.getLocation().clone().add(4, 0, 0).getBlock();
    var previous = chestBlock.getBlockData().clone();
    chestBlock.setType(Material.CHEST, false);
    ((org.bukkit.block.Chest) chestBlock.getState()).getInventory().setItem(0, stack(artifact));
    try {
      net.minecraft.nbt.NbtIo.writeCompressed(root, file);
      net.minecraft.nbt.NbtIo.writeCompressed(root, backup);
      recover(MythicType.SCULK);
      require(getServer().getRecipe(recipeKey) != null, "recovery did not restore mythic recipe");
      getLogger().info("NATIVE PASS exhausted-recipe-removal-and-recovery-restoration");
      for (var path : List.of(file, backup)) {
        var cleaned =
            net.minecraft.nbt.NbtIo.readCompressed(
                path, net.minecraft.nbt.NbtAccounter.unlimitedHeap());
        require(cleaned.getListOrEmpty("Inventory").size() == 3, "offline inventory item retained");
        require(cleaned.getListOrEmpty("EnderItems").size() == 1, "offline ender item retained");
        var savedBundle = cleaned.getListOrEmpty("Inventory").getCompoundOrEmpty(1);
        require(
            savedBundle
                    .getCompoundOrEmpty("components")
                    .getListOrEmpty("minecraft:bundle_contents")
                    .size()
                == 1,
            "offline bundle item retained");
        var savedShulker = cleaned.getListOrEmpty("Inventory").getCompoundOrEmpty(2);
        require(
            savedShulker
                    .getCompoundOrEmpty("components")
                    .getListOrEmpty("minecraft:container")
                    .size()
                == 1,
            "offline shulker item retained");
        require(
            cleaned.getIntOr("XpTotal", 0) == 987
                && cleaned.getStringOr("marker", "").equals("untouched"),
            "offline data changed");
      }
      var cleanBundle =
          (org.bukkit.inventory.meta.BundleMeta) online.getInventory().getItem(8).getItemMeta();
      require(
          cleanBundle.getItems().size() == 1
              && cleanBundle.getItems().getFirst().getType() == Material.DIAMOND,
          "online bundle removal");
      var cleanShulker =
          (org.bukkit.inventory.meta.BlockStateMeta)
              online.getEnderChest().getItem(0).getItemMeta();
      var cleanContainer =
          ((org.bukkit.inventory.InventoryHolder) cleanShulker.getBlockState()).getInventory();
      require(
          cleanContainer.getItem(0) == null
              && cleanContainer.getItem(1).getType() == Material.DIAMOND,
          "online shulker removal");
      require(
          ((org.bukkit.block.Chest) chestBlock.getState()).getInventory().getItem(0) == null,
          "loaded chest removal");
      getLogger()
          .info(
              "NATIVE PASS offline-inventory-ender-bundle-shulker-backup-and-loaded-chest-removal");
    } finally {
      java.nio.file.Files.deleteIfExists(file);
      java.nio.file.Files.deleteIfExists(backup);
      online.getInventory().setItem(8, null);
      online.getEnderChest().setItem(0, null);
      chestBlock.setBlockData(previous, false);
    }
  }

  void denseSculkCoverage() throws Exception {
    require(
        getServer().getOnlinePlayers().isEmpty(),
        "coverage checks require an empty isolated server");
    World world = getServer().getWorlds().getFirst();
    for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) world.loadChunk(x, z);
    Object terrain = field(field(mythics, "abilities"), "terrain");
    Location origin = new Location(world, 0, 99, 0);
    Settings settings = (Settings) field(mythics, "settings");
    var sensorSpec =
        settings.specs(MythicType.SCULK).stream()
            .filter(spec -> spec.key().equals("sensor-spacing"))
            .findFirst()
            .orElseThrow();
    var shriekerSpec =
        settings.specs(MythicType.SCULK).stream()
            .filter(spec -> spec.key().equals("shrieker-spacing"))
            .findFirst()
            .orElseThrow();
    double oldSensors = settings.value(MythicType.SCULK, "sensor-spacing"),
        oldShriekers = settings.value(MythicType.SCULK, "shrieker-spacing");
    int sparseSensors = 0;
    try {
      settings.set(MythicType.SCULK, sensorSpec, 8);
      settings.set(MythicType.SCULK, shriekerSpec, 12);
      for (int variant = 0; variant < 7; variant++) {
        boolean stepped = variant >= 3 && variant < 6;
        long seed = new long[] {42, 1337, 0x5eed}[variant % 3];
        boolean unrestricted = variant == 6;
        if (unrestricted) {
          settings.set(MythicType.SCULK, sensorSpec, 0);
          settings.set(MythicType.SCULK, shriekerSpec, 0);
        }
        call(terrain, "purge", new Class[] {MythicType.class}, MythicType.SCULK);
        for (int x = -20; x <= 20; x++)
          for (int z = -20; z <= 20; z++) {
            int top = 98 + (stepped ? Math.floorDiv(x, 4) : 0);
            for (int y = 70; y <= 125; y++)
              world
                  .getBlockAt(x, y, z)
                  .setType(
                      y < top ? Material.STONE : y == top ? Material.GRASS_BLOCK : Material.AIR,
                      false);
            if (Math.floorMod(x * 31 + z, 5) == 0) {
              Material plant =
                  new Material[] {
                        Material.DANDELION,
                        Material.SHORT_GRASS,
                        Material.FERN,
                        Material.TALL_GRASS,
                        Material.ROSE_BUSH
                      }
                      [Math.floorMod(x + z, 5)];
              var plantData = plant.createBlockData();
              world.getBlockAt(x, top + 1, z).setBlockData(plantData, false);
              if (plantData instanceof org.bukkit.block.data.Bisected tall) {
                tall.setHalf(org.bukkit.block.data.Bisected.Half.TOP);
                world.getBlockAt(x, top + 2, z).setBlockData(tall, false);
              }
            }
          }
        int chunks = world.getLoadedChunks().length;
        call(
            terrain,
            "sculk",
            new Class[] {Location.class, double.class, long.class},
            origin,
            16.0,
            seed);
        var jobs = (java.util.Deque<?>) field(terrain, "jobs");
        for (int tick = 0; tick < 20000 && !jobs.isEmpty(); tick++)
          call(terrain, "tick", new Class[] {});
        require(jobs.isEmpty(), "dense Sculk queue failed to terminate");
        List<Location> sensors = new ArrayList<>(), shriekers = new ArrayList<>();
        for (var chunk : world.getLoadedChunks())
          for (var tile : chunk.getTileEntities()) {
            Location point = tile.getLocation();
            if (Math.abs(point.getBlockX()) > 16
                || Math.abs(point.getBlockZ()) > 16
                || point.getY() < 70
                || point.getY() > 125) continue;
            if (tile.getType() == Material.SCULK_SENSOR) sensors.add(point);
            if (tile.getType() == Material.SCULK_SHRIEKER) shriekers.add(point);
          }
        if (!unrestricted) {
          for (int i = 0; i < sensors.size(); i++)
            for (int j = i + 1; j < sensors.size(); j++)
              require(
                  sensors.get(i).distanceSquared(sensors.get(j)) >= 64, "sensor spacing violation");
          for (int i = 0; i < shriekers.size(); i++)
            for (int j = i + 1; j < shriekers.size(); j++)
              require(
                  shriekers.get(i).distanceSquared(shriekers.get(j)) >= 144,
                  "shrieker spacing violation");
          if (variant == 0) sparseSensors = sensors.size();
        } else
          require(
              sensors.size() >= 4 && sparseSensors <= sensors.size() * .5,
              "sensor reduction insufficient: " + sparseSensors + " vs " + sensors.size());
        getLogger()
            .info(
                "SCULK DECORATIONS variant="
                    + variant
                    + " unrestricted="
                    + unrestricted
                    + " sensors="
                    + sensors.size()
                    + " shriekers="
                    + shriekers.size());
        int eligible = 0, covered = 0, inner = 0, innerCovered = 0, outer = 0, outerCovered = 0;
        Set<Long> gaps = new HashSet<>();
        for (int x = -16; x <= 16; x++)
          for (int z = -16; z <= 16; z++) {
            if (!(boolean)
                call(
                    terrain,
                    "inside",
                    new Class[] {int.class, int.class, double.class, long.class},
                    x,
                    z,
                    16.0,
                    seed)) continue;
            int y = 98 + (stepped ? Math.floorDiv(x, 4) : 0);
            boolean sculk = world.getBlockAt(x, y, z).getType() == Material.SCULK;
            if (sculk && Math.floorMod(x * 31 + z, 5) == 0)
              require(
                  !Set.of(
                              Material.DANDELION,
                              Material.SHORT_GRASS,
                              Material.FERN,
                              Material.TALL_GRASS,
                              Material.ROSE_BUSH)
                          .contains(world.getBlockAt(x, y + 1, z).getType())
                      && !Set.of(Material.TALL_GRASS, Material.ROSE_BUSH)
                          .contains(world.getBlockAt(x, y + 2, z).getType()),
                  "converted ground retained its plant or upper half");
            eligible++;
            if (sculk) covered++;
            if (x * x + z * z <= 100) {
              inner++;
              if (sculk) innerCovered++;
            } else {
              outer++;
              if (sculk) outerCovered++;
            }
            if (!sculk && x * x + z * z <= 144) gaps.add(((long) x << 32) | (z & 0xffffffffL));
          }
        int largestGap = 0;
        while (!gaps.isEmpty()) {
          var queue = new ArrayDeque<Long>();
          long first = gaps.iterator().next();
          gaps.remove(first);
          queue.add(first);
          int size = 0;
          while (!queue.isEmpty()) {
            long cell = queue.removeFirst();
            size++;
            int x = (int) (cell >> 32), z = (int) cell;
            for (int[] neighbor : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
              long key = ((long) (x + neighbor[0]) << 32) | ((z + neighbor[1]) & 0xffffffffL);
              if (gaps.remove(key)) queue.add(key);
            }
          }
          largestGap = Math.max(largestGap, size);
        }
        String label =
            "seed="
                + seed
                + " stepped="
                + stepped
                + " coverage="
                + covered
                + "/"
                + eligible
                + " inner="
                + innerCovered
                + "/"
                + inner
                + " outer="
                + outerCovered
                + "/"
                + outer
                + " largestGap="
                + largestGap;
        getLogger().info("SCULK COVERAGE " + label);
        require(
            covered >= eligible * .9 && innerCovered >= inner * .9 && outerCovered >= outer * .9,
            "insufficient coverage: " + label);
        require(largestGap <= 9, "large remaining interior gap: " + label);
        require(world.getLoadedChunks().length == chunks, "coverage loaded distant chunks");
        call(
            terrain,
            "sculk",
            new Class[] {Location.class, double.class, long.class},
            origin,
            16.0,
            seed);
        for (int tick = 0; tick < 20000 && !jobs.isEmpty(); tick++)
          call(terrain, "tick", new Class[] {});
        require(jobs.isEmpty(), "repeat activation did not terminate");
      }
    } finally {
      settings.set(MythicType.SCULK, sensorSpec, oldSensors);
      settings.set(MythicType.SCULK, shriekerSpec, oldShriekers);
    }
    getLogger().info("NATIVE PASS dense-sculk-flat-stepped-multiple-seeds-and-repeat");
  }

  void features(Player p) throws Exception {
    World world = p.getWorld();
    Location origin = p.getLocation().getBlock().getLocation();
    int y = origin.getBlockY() - 1;
    for (int x = -18; x <= 18; x++)
      for (int z = -18; z <= 18; z++) {
        require(
            world.isChunkLoaded((origin.getBlockX() + x) >> 4, (origin.getBlockZ() + z) >> 4),
            "preloaded fixture");
        world
            .getBlockAt(origin.getBlockX() + x, y, origin.getBlockZ() + z)
            .setType(Material.STONE, false);
        for (int dy = 1; dy <= 4; dy++)
          world
              .getBlockAt(origin.getBlockX() + x, y + dy, origin.getBlockZ() + z)
              .setType(Material.AIR, false);
      }
    Location chest = origin.clone().add(1, -1, 0);
    chest.getBlock().setType(Material.CHEST, false);
    Location bedrock = origin.clone().add(2, -1, 0);
    bedrock.getBlock().setType(Material.BEDROCK, false);
    int chunks = world.getLoadedChunks().length;
    Map<Location, BlockData> before = new HashMap<>();
    for (int x = -9; x <= 9; x++)
      for (int z = -9; z <= 9; z++)
        for (int dy = -16; dy <= 16; dy++) {
          Location position = origin.clone().add(x, dy, z);
          before.put(position, position.getBlock().getBlockData().clone());
        }
    for (String feature :
        List.of(
            "minecraft:sculk_patch_deep_dark",
            "minecraft:pale_moss_patch",
            "minecraft:pale_garden_vegetation")) {
      if (feature.equals("minecraft:pale_garden_vegetation")) {
        for (int dx = -9; dx <= 9; dx++)
          for (int dz = -9; dz <= 9; dz++) {
            Location ground = origin.clone().add(dx, -1, dz);
            if (ground.equals(chest) || ground.equals(bedrock)) continue;
            ground.getBlock().setType(Material.DIRT, false);
            before.put(ground, ground.getBlock().getBlockData().clone());
          }
      }
      Map<Location, BlockData> result =
          (Map<Location, BlockData>)
              call(
                  field(mythics, "nativeBridge"),
                  "feature",
                  new Class[] {String.class, Location.class, double.class, long.class},
                  feature,
                  origin,
                  7.0,
                  42L);
      require(!result.isEmpty(), feature + " placed no blocks");
      if (feature.equals("minecraft:pale_garden_vegetation"))
        require(
            result.values().stream().anyMatch(data -> data.getMaterial() == Material.PALE_OAK_LOG),
            "vegetation feature did not produce trees");
      require(
          !result.containsKey(chest) && !result.containsKey(bedrock), "protected blocks staged");
      require(
          chest.getBlock().getType() == Material.CHEST
              && bedrock.getBlock().getType() == Material.BEDROCK,
          "staging changed terrain");
      for (var entry : result.entrySet()) {
        Location l = entry.getKey();
        require(l.getBlock().getBlockData().equals(before.get(l)), "staging escaped");
      }
      getLogger().info("STAGED " + feature + " blocks=" + result.size());
    }
    require(chunks == world.getLoadedChunks().length, "feature forced chunk load");
    Location floating = origin.clone().add(0, 5, 0);
    var floatingData = (org.bukkit.block.data.MultipleFacing) Material.SCULK_VEIN.createBlockData();
    floatingData.setFace(org.bukkit.block.BlockFace.UP, true);
    floating.getBlock().setBlockData(floatingData, false);
    Object terrain = field(field(mythics, "abilities"), "terrain");
    call(
        terrain,
        "sculk",
        new Class[] {Location.class, double.class, double.class},
        origin,
        16.0,
        1.0);
    for (int i = 0; i < 500; i++) call(terrain, "tick", new Class[] {});
    int outerSculk = 0;
    for (int dx = -16; dx <= 16; dx++)
      for (int dz = -16; dz <= 16; dz++) {
        if (dx * dx + dz * dz > 144
            && world.getBlockAt(origin.getBlockX() + dx, y, origin.getBlockZ() + dz).getType()
                == Material.SCULK) outerSculk++;
      }
    require(outerSculk > 20, "large sculk area failed outer coverage: " + outerSculk);
    getLogger().info("NATIVE PASS sculk-radius-16-outer-coverage blocks=" + outerSculk);
    require(
        chest.getBlock().getType() == Material.CHEST
            && bedrock.getBlock().getType() == Material.BEDROCK,
        "conversion replaced protected blocks");
    boolean decorated = false;
    for (int x = -7; x <= 7; x++)
      for (int z = -7; z <= 7; z++) {
        Material material =
            world.getBlockAt(origin.getBlockX() + x, y + 1, origin.getBlockZ() + z).getType();
        decorated |=
            material == Material.SCULK_CATALYST
                || material == Material.SCULK_SENSOR
                || material == Material.SCULK_SHRIEKER;
        if (material == Material.SCULK_SHRIEKER)
          require(
              ((org.bukkit.block.data.type.SculkShrieker)
                      world
                          .getBlockAt(origin.getBlockX() + x, y + 1, origin.getBlockZ() + z)
                          .getBlockData())
                  .isCanSummon(),
              "generated shrieker cannot summon Wardens by default");
      }
    require(decorated, "sculk decoration missing");
    require(floating.getBlock().getType() == Material.AIR, "older floating sculk vein retained");
    int veins = 0;
    for (int x = -7; x <= 7; x++)
      for (int z = -7; z <= 7; z++)
        for (int dy = -16; dy <= 16; dy++) {
          var block = origin.clone().add(x, dy, z).getBlock();
          if (block.getType() != Material.SCULK_VEIN) continue;
          var data = (org.bukkit.block.data.MultipleFacing) block.getBlockData();
          require(!data.getFaces().isEmpty(), "empty sculk vein retained");
          for (var face : data.getFaces())
            require(
                (boolean)
                    call(
                        field(mythics, "nativeBridge"),
                        "veinSupport",
                        new Class[] {
                          org.bukkit.block.Block.class, org.bukkit.block.BlockFace.class
                        },
                        block,
                        face),
                "vein attached to imaginary support");
          veins++;
        }
    require(veins > 0, "support validation removed all native veins");
    require(chunks == world.getLoadedChunks().length, "vein cleanup loaded distant chunks");
    getLogger().info("NATIVE PASS sculk-veins-retain-only-real-supported-faces");
    // Exercise the complete feature-only Dial pipeline, not just the adapter.
    for (int x = -16; x <= 16; x++)
      for (int z = -16; z <= 16; z++) {
        Location ground = origin.clone().add(x, -1, z);
        if (!ground.equals(chest) && !ground.equals(bedrock))
          ground.getBlock().setType(Material.DIRT, false);
        for (int dy = 0; dy <= 17; dy++)
          origin.clone().add(x, dy, z).getBlock().setType(Material.AIR, false);
      }
    call(terrain, "garden", new Class[] {Location.class, int.class}, origin, 12);
    for (int i = 0; i < 300; i++) call(terrain, "tick", new Class[] {});
    boolean trees = false;
    for (int x = -12; x <= 12; x++)
      for (int z = -12; z <= 12; z++)
        for (int dy = 0; dy <= 16; dy++)
          trees |= origin.clone().add(x, dy, z).getBlock().getType() == Material.PALE_OAK_LOG;
    require(trees, "Dial vegetation pipeline produced no feature trees");
    require(
        chest.getBlock().getType() == Material.CHEST
            && bedrock.getBlock().getType() == Material.BEDROCK,
        "garden replaced protected blocks");
    require(chunks == world.getLoadedChunks().length, "garden forced chunk load");
    getLogger().info("NATIVE PASS dial-native-moss-and-trees-without-manual-conversion");
  }

  void nightWither(Player owner) throws Exception {
    Cow target = owner.getWorld().spawn(owner.getLocation().add(2, 0, 0), Cow.class);
    long before = owner.getWorld().getFullTime();
    try {
      var hit =
          new org.bukkit.event.entity.EntityDamageByEntityEvent(
              owner,
              target,
              org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK,
              1);
      Object abilities = field(mythics, "abilities");
      owner.getWorld().setTime(6000);
      call(
          abilities,
          "attacked",
          new Class[] {org.bukkit.event.entity.EntityDamageByEntityEvent.class},
          hit);
      require(
          !target.hasPotionEffect(org.bukkit.potion.PotionEffectType.WITHER),
          "daytime Wither applied");
      owner.getWorld().setTime(18000);
      call(
          abilities,
          "attacked",
          new Class[] {org.bukkit.event.entity.EntityDamageByEntityEvent.class},
          hit);
      require(
          target.hasPotionEffect(org.bukkit.potion.PotionEffectType.WITHER),
          "nighttime Wither missing");
      getLogger().info("NATIVE PASS blazing-wither-night-only");
    } finally {
      target.remove();
      owner.getWorld().setFullTime(before);
    }
  }

  void summons(Player p) throws Exception {
    Object summons = field(field(mythics, "abilities"), "summons");
    call(
        summons,
        "spawn",
        new Class[] {Player.class, boolean.class, int.class, double.class},
        p,
        false,
        8,
        30.0);
    int found = 0;
    for (Mob mob : p.getWorld().getEntitiesByClass(Mob.class)) {
      if (!p.getUniqueId()
          .toString()
          .equals(
              mob.getPersistentDataContainer()
                  .get(new NamespacedKey("mythicitems", "summoner"), PersistentDataType.STRING)))
        continue;
      if (mob instanceof Creaking) continue;
      found++;
      require(
          mob.getEquipment().getHelmet() != null
              && mob.getEquipment().getHelmet().getType() == Material.GOLDEN_HELMET,
          "gold helmet missing");
      require(mob.getEquipment().getHelmetDropChance() == 0, "farmable helmet");
    }
    require(found >= 8, "missing undead summons");
  }

  void gaze(Player p) throws Exception {
    Creaking creaking = p.getWorld().spawn(p.getLocation().add(0, 0, 6), Creaking.class);
    try {
      var nms = ((org.bukkit.craftbukkit.entity.CraftCreaking) creaking).getHandle();
      var holder = ((org.bukkit.craftbukkit.entity.CraftPlayer) p).getHandle();
      var other =
          getServer().getOnlinePlayers().stream()
              .filter(candidate -> candidate != p)
              .findFirst()
              .orElseThrow();
      var observer = ((org.bukkit.craftbukkit.entity.CraftPlayer) other).getHandle();
      nms.getBrain()
          .setMemory(
              net.minecraft.world.entity.ai.memory.MemoryModuleType.NEAREST_PLAYERS,
              List.of(holder, observer));
      for (int i = 0; i < 10; i++) call(field(mythics, "nativeBridge"), "tick", new Class[] {});
      var candidates =
          nms.getBrain()
              .getMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.NEAREST_PLAYERS)
              .orElseThrow();
      require(!candidates.contains(holder), "holder can freeze creaking");
      require(candidates.contains(observer), "observer gaze removed");
    } finally {
      creaking.remove();
    }
  }

  void dupe(Player p) throws Exception {
    var artifact =
        (StateStore.Artifact)
            call(field(mythics, "protection"), "held", new Class[] {Player.class}, p);
    require(artifact != null, "held mythic");
    var item = p.getWorld().dropItem(p.getLocation().add(0, 0, 4), stack(artifact));
    require(!item.isValid(), "duplicate remained on ground");
  }

  void infect(Player p) throws Exception {
    Player parent =
        getServer().getOnlinePlayers().stream()
            .filter(candidate -> candidate != p)
            .findFirst()
            .orElseThrow();
    var artifact =
        (StateStore.Artifact)
            call(field(mythics, "protection"), "bound", new Class[] {Player.class}, parent);
    require(artifact != null && artifact.type == MythicType.BLAZING, "parent required");
    call(
        field(mythics, "protection"),
        "curse",
        new Class[] {Player.class, StateStore.Artifact.class},
        p,
        artifact);
    call(field(mythics, "protection"), "tick", new Class[] {});
    require(mythics.states().infected(artifact.id) == 1, "infection ledger");
    require(parent.getAttribute(Attribute.MAX_HEALTH).getValue() == 22, "infection health");
  }

  void pop(Player p) throws Exception {
    var event = new org.bukkit.event.entity.EntityResurrectEvent(p, null);
    event.setCancelled(true);
    call(
        field(mythics, "abilities"),
        "resurrect",
        new Class[] {org.bukkit.event.entity.EntityResurrectEvent.class},
        event);
    require(!event.isCancelled(), "charged totem failed");
    getServer()
        .getScheduler()
        .runTaskLater(
            this,
            () -> {
              require(
                  p.hasPotionEffect(org.bukkit.potion.PotionEffectType.HEALTH_BOOST),
                  "Health Boost missing");
              require(
                  p.getAttribute(Attribute.MAX_HEALTH).getValue() == 40, "bonus maximum health");
              require(
                  !p.hasPotionEffect(org.bukkit.potion.PotionEffectType.ABSORPTION),
                  "unexpected absorption");
              getLogger().info("NATIVE PASS health-boost");
            },
            2);
  }

  void skulls(Player p) throws Exception {
    int count = 0, blue = 0;
    for (WitherSkull skull : p.getWorld().getEntitiesByClass(WitherSkull.class))
      if (skull.getShooter() == p) {
        count++;
        if (skull.isCharged()) blue++;
      }
    require(
        count
                == ((Settings) field(mythics, "settings"))
                    .integer(MythicType.BLAZING, "blue-skull-count")
            && blue == count,
        "maximum cone count=" + count + " blue=" + blue);
  }
}
