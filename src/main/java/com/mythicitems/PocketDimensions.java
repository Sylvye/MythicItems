package com.mythicitems;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.PortalCreateEvent;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;
import org.bukkit.potion.*;
import org.bukkit.util.Vector;

/** Persistent paired portals; world blocks and entities use ordinary Minecraft saves. */
final class PocketDimensions implements Listener {
  private final MythicItemsPlugin plugin;
  private final java.io.File file;
  private Portal portal;
  private Location exit;
  private long portalReadyAt;
  private long portalCooldownDuration;
  private String sharedWorld;
  private final Map<UUID, Long> linger = new HashMap<>();
  private final Map<UUID, Set<PotionEffectType>> owned = new HashMap<>();
  private boolean applying;
  private final Map<UUID, Long> cooldowns = new HashMap<>();
  private final Map<UUID, String> occupants = new HashMap<>();
  private final Map<UUID, Launch> launches = new HashMap<>();
  private boolean saveQueued;
  private long tick;

  private record Portal(UUID id, UUID artifact, Location outside, Location inside) {}

  private record Launch(UUID world, Vector velocity) {}

  record Action(boolean sneak, UUID closing, Location target, Location destination) {
    Action(boolean sneak, UUID closing) {
      this(sneak, closing, null, null);
    }
  }

  Action prepare(Player p, Action action) {
    if (!action.sneak || action.closing != null) return action;
    if (!readyToOpen(p)) return null;
    if (pocketWorld(p.getWorld())) {
      tell(p, "Open portals from outside the pocket dimension.");
      return null;
    }
    var hit = p.rayTraceBlocks(v("range"), FluidCollisionMode.NEVER);
    if (hit == null
        || hit.getHitBlock() == null
        || hit.getHitBlockFace() != org.bukkit.block.BlockFace.UP) {
      tell(p, "Target a flat, clear 3×3 floor.");
      return null;
    }
    Location target = hit.getHitBlock().getLocation().clone().add(.5, 1, .5);
    if (!valid(target)) {
      tell(p, "Portal needs a solid 3×3 floor and two clear blocks above it.");
      return null;
    }
    Location destination = pad(shared());
    if (destination == null) {
      tell(p, "No valid portal space near the pocket origin.");
      return null;
    }
    return new Action(true, null, target, destination);
  }

  void preview(Action action) {
    if (action.target == null || !valid(action.target)) return;
    for (int x = -1; x <= 1; x++)
      for (int z = -1; z <= 1; z++)
        action
            .target
            .getWorld()
            .spawnParticle(
                Particle.END_ROD, action.target.clone().add(x, .1, z), 1, .2, .05, .2, 0);
  }

  Action action(Player p) {
    Portal aimed = p.isSneaking() ? aimed(p) : null;
    return new Action(p.isSneaking(), aimed == null ? null : aimed.id);
  }

  private double v(String key) {
    return plugin.settings.value(MythicType.REND, key);
  }

  long creationRemaining() {
    return Math.max(0, portalReadyAt - plugin.store.gameTick);
  }

  long creationDuration() {
    return portalCooldownDuration > 0
        ? portalCooldownDuration
        : StateStore.ticks(v("portal-create-cooldown"));
  }

  boolean readyToOpen(Player p) {
    long remaining = creationRemaining();
    if (remaining == 0) return true;
    tell(p, MythicAbility.OPEN.title + " ready in " + (remaining + 19) / 20 + "s.");
    return false;
  }

  boolean readyToBlink(Player p, StateStore.Artifact artifact) {
    recharge(artifact);
    if (artifact.charges > 0) return true;
    tell(p, "No blink charges available.");
    return false;
  }

  void activate(Player p, UUID id, Action action) {
    var held = plugin.protection.held(p);
    if (held == null
        || !held.id.equals(id)
        || held.type != MythicType.REND
        || !p.getUniqueId().equals(held.holder)
        || !p.hasPermission("mythicitems.use")
        || !plugin.settings.active(MythicType.REND)) return;
    if (action.sneak) {
      if (action.closing == null) open(p, id, action);
      else close(p, action.closing);
    } else if (readyToBlink(p, held) && blink(p)) {
      if (held.charges == plugin.settings.integer(MythicType.REND, "cap"))
        held.recharge = plugin.store.gameTick;
      held.charges--;
      plugin.store.save();
      plugin.items.refresh(p.getInventory().getItemInMainHand());
    }
  }

  void recharge(StateStore.Artifact a) {
    int before = a.charges;
    a.recharge(
        plugin.settings.integer(MythicType.REND, "cap"),
        StateStore.ticks(v("recharge")),
        plugin.store.gameTick);
    if (before != a.charges) plugin.store.save();
  }

  PocketDimensions(MythicItemsPlugin plugin) {
    this.plugin = plugin;
    file = new java.io.File(plugin.getDataFolder(), "pockets.yml");
    var y = new YamlConfiguration();
    if (file.exists())
      try {
        y.load(file);
      } catch (Exception ex) {
        throw new IllegalStateException("Cannot read pocket portals", ex);
      }
    Set<String> obsolete = new LinkedHashSet<>(y.getStringList("worlds"));
    obsolete.addAll(y.getStringList("archives"));
    obsolete.addAll(y.getStringList("reset-worlds"));
    sharedWorld = y.getString("shared-world");
    var savedPortals = y.getConfigurationSection("portals");
    if (sharedWorld == null && savedPortals != null)
      for (String id : savedPortals.getKeys(false)) {
        String name = y.getString("portals." + id + ".inside.world");
        if (name != null) {
          sharedWorld = name;
          break;
        }
      }
    portalCooldownDuration = y.getLong("portal-cooldown-duration", 0);
    portalReadyAt =
        y.getBoolean("tick-timers")
            ? y.getLong("portal-ready-at")
            : plugin.store.legacyDeadline(y.getLong("portal-ready-at"));
    if (sharedWorld != null) world(sharedWorld);
    // Bukkit resolves Location worlds during YAML deserialization. Read again after loading
    // the active pocket world so saved anchors have live references on server restart.
    if (file.exists())
      try {
        y.load(file);
      } catch (Exception ex) {
        throw new IllegalStateException("Cannot resolve pocket portals", ex);
      }
    var section = y.getConfigurationSection("portals");
    if (section != null)
      for (String id : section.getKeys(false)) {
        String insideWorld = y.getString("portals." + id + ".inside.world");
        if (insideWorld != null && !insideWorld.equals(sharedWorld)) continue;
        Location out = readLocation(y, "portals." + id + ".outside");
        Location in = readLocation(y, "portals." + id + ".inside");
        if (in != null && in.getWorld() != null && !in.getWorld().getName().equals(sharedWorld))
          continue;
        if (out == null || in == null || out.getWorld() == null || in.getWorld() == null)
          throw new IllegalStateException("Missing world for saved portal " + id);
        portal =
            new Portal(
                UUID.fromString(id),
                UUID.fromString(y.getString("portals." + id + ".artifact")),
                out,
                in);
        break;
      }
    var players = y.getConfigurationSection("occupants");
    if (players != null)
      for (String id : players.getKeys(false))
        if (Objects.equals(sharedWorld, players.getString(id)) && sharedWorld != null)
          occupants.put(UUID.fromString(id), sharedWorld);
    exit = portal != null ? portal.inside : readLocation(y, "exit");
    if (exit != null && !exit.getWorld().getName().equals(sharedWorld)) exit = null;
    refresh();
    for (Player p : Bukkit.getOnlinePlayers()) redirect(p);
    save();
    obsolete.remove(sharedWorld);
    for (String name : obsolete) retire(name);
  }

  private World world(String name) {
    World w = Bukkit.getWorld(name);
    if (w != null) {
      rules(w);
      return w;
    }
    w =
        Bukkit.createWorld(
            new WorldCreator(name)
                .generateStructures(false)
                .generator(
                    new ChunkGenerator() {
                      @Override
                      public boolean shouldGenerateNoise() {
                        return false;
                      }

                      @Override
                      public boolean shouldGenerateSurface() {
                        return false;
                      }

                      @Override
                      public boolean shouldGenerateBedrock() {
                        return false;
                      }

                      @Override
                      public boolean shouldGenerateCaves() {
                        return false;
                      }

                      @Override
                      public boolean shouldGenerateDecorations() {
                        return false;
                      }

                      @Override
                      public boolean shouldGenerateMobs() {
                        return false;
                      }

                      @Override
                      public boolean shouldGenerateStructures() {
                        return false;
                      }

                      @Override
                      public void generateNoise(
                          WorldInfo info, Random random, int x, int z, ChunkData data) {
                        for (int bx = 0; bx < 16; bx++)
                          for (int bz = 0; bz < 16; bz++)
                            for (int y = data.getMinHeight(); y < 64; y++)
                              data.setBlock(
                                  bx,
                                  y,
                                  bz,
                                  y == data.getMinHeight()
                                      ? Material.BEDROCK
                                      : Material.WHITE_CONCRETE);
                      }
                    }));
    if (w == null) throw new IllegalStateException("Cannot create pocket world " + name);
    w.setSpawnLocation(0, 64, 0);
    rules(w);
    return w;
  }

  private World shared() {
    if (sharedWorld == null) sharedWorld = "mythic_pocket_shared";
    return world(sharedWorld);
  }

  void refresh() {
    if (sharedWorld != null) {
      World w = world(sharedWorld);
      for (Chunk c : w.getLoadedChunks()) bedrock(c);
    }
  }

  private void rules(World w) {
    w.setTime(6000);
    w.setStorm(false);
    w.setThundering(false);
    w.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);
    w.setGameRule(GameRule.DO_WEATHER_CYCLE, false);
    w.setGameRule(GameRule.DO_MOB_SPAWNING, false);
    w.setGameRule(GameRule.DO_PATROL_SPAWNING, false);
    w.setGameRule(GameRule.DO_TRADER_SPAWNING, false);
    w.setGameRule(GameRule.DO_WARDEN_SPAWNING, false);
    w.setGameRule(GameRule.DISABLE_RAIDS, true);
    w.getWorldBorder().setCenter(0, 0);
    w.getWorldBorder().setSize(v("border-radius") * 2);
  }

  private void bedrock(Chunk c) {
    int y = c.getWorld().getMinHeight();
    for (int x = 0; x < 16; x++)
      for (int z = 0; z < 16; z++)
        if (c.getBlock(x, y, z).getType() != Material.BEDROCK)
          c.getBlock(x, y, z).setType(Material.BEDROCK, false);
  }

  @EventHandler
  public void loaded(org.bukkit.event.world.ChunkLoadEvent e) {
    if (e.getWorld().getName().equals(sharedWorld)) bedrock(e.getChunk());
  }

  @EventHandler(ignoreCancelled = true)
  public void spawn(CreatureSpawnEvent e) {
    if (!e.getLocation().getWorld().getName().equals(sharedWorld)) return;
    switch (e.getSpawnReason()) {
      case NATURAL,
          CHUNK_GEN,
          PATROL,
          RAID,
          VILLAGE_INVASION,
          VILLAGE_DEFENSE,
          REINFORCEMENTS,
          NETHER_PORTAL,
          LIGHTNING,
          TRAP,
          JOCKEY ->
          e.setCancelled(true);
      default -> {}
    }
  }

  void save() {
    var y = new YamlConfiguration();
    y.set("shared-world", sharedWorld);
    y.set("tick-timers", true);
    y.set("portal-ready-at", portalReadyAt);
    y.set("portal-cooldown-duration", portalCooldownDuration);
    if (exit != null) writeLocation(y, "exit", exit);
    if (portal != null) {
      String root = "portals." + portal.id + ".";
      y.set(root + "artifact", portal.artifact.toString());
      writeLocation(y, root + "outside", portal.outside);
      writeLocation(y, root + "inside", portal.inside);
    }
    occupants.forEach((id, world) -> y.set("occupants." + id, world));
    Settings.atomic(y, file.toPath());
    saveQueued = false;
  }

  private void queueSave() {
    if (saveQueued) return;
    saveQueued = true;
    Bukkit.getScheduler()
        .runTask(
            plugin,
            () -> {
              if (saveQueued) save();
            });
  }

  private void writeLocation(YamlConfiguration y, String path, Location at) {
    y.set(path + ".world", at.getWorld().getName());
    y.set(path + ".x", at.getX());
    y.set(path + ".y", at.getY());
    y.set(path + ".z", at.getZ());
  }

  private Location readLocation(YamlConfiguration y, String path) {
    String name = y.getString(path + ".world");
    if (name == null) return y.getLocation(path); // Previous development saves.
    World w = Bukkit.getWorld(name);
    return w == null
        ? null
        : new Location(
            w, y.getDouble(path + ".x"), y.getDouble(path + ".y"), y.getDouble(path + ".z"));
  }

  private boolean occupies(Location at, Location center, int below, int above) {
    return at.getWorld().equals(center.getWorld())
        && Math.abs(at.getBlockX() - center.getBlockX()) <= 1
        && Math.abs(at.getBlockZ() - center.getBlockZ()) <= 1
        && at.getBlockY() >= center.getBlockY() - below
        && at.getBlockY() <= center.getBlockY() + above;
  }

  boolean protectedBlock(Block b) {
    return portal != null
        ? occupies(b.getLocation(), portal.outside, 1, 1)
            || occupies(b.getLocation(), portal.inside, 1, 1)
        : fallbackActive() && occupies(b.getLocation(), exit, 1, 1);
  }

  private Portal aimed(Player player) {
    var hit = player.rayTraceBlocks(v("range"), FluidCollisionMode.NEVER);
    if (hit == null || hit.getHitBlock() == null) return null;
    Location at = hit.getHitBlock().getLocation().clone().add(0, 1, 0);
    return portal != null
            && (occupies(at, portal.outside, 0, 0) || occupies(at, portal.inside, 0, 0))
        ? portal
        : null;
  }

  private void track(Player p) {
    if (p.getWorld().getName().equals(sharedWorld)) occupants.put(p.getUniqueId(), sharedWorld);
    else occupants.remove(p.getUniqueId());
  }

  private void redirect(Player p) {
    if (inactivePocket(p.getWorld()) && !p.isDead()) {
      Location dest = escape(p);
      if (dest != null) p.teleport(dest);
    }
    track(p);
    if (portal == null && p.getWorld().getName().equals(sharedWorld) && exit == null) {
      exit = pad(shared());
      if (exit != null) queueSave();
    }
  }

  /** Evacuate players, commit a fresh dimension, then delete the retired world saves. */
  String reset() {
    Set<String> retired = new LinkedHashSet<>();
    if (sharedWorld != null) retired.add(sharedWorld);
    for (World w : Bukkit.getWorlds())
      if (w.getName().startsWith("mythic_pocket_")) retired.add(w.getName());
    Map<Player, Location> destinations = new LinkedHashMap<>();
    for (Player p : Bukkit.getOnlinePlayers()) {
      if (!retired.contains(p.getWorld().getName()) || p.isDead()) continue;
      Location dest = escape(p);
      if (dest == null)
        return "Reset aborted: no safe spawn for " + p.getName() + ". Portals remain unchanged.";
      destinations.put(p, dest);
    }
    for (var entry : destinations.entrySet()) {
      Player p = entry.getKey();
      p.leaveVehicle();
      if (!p.teleport(
              entry.getValue(), io.papermc.paper.entity.TeleportFlag.EntityState.RETAIN_PASSENGERS)
          || retired.contains(p.getWorld().getName()))
        return "Reset aborted: could not evacuate " + p.getName() + ". Portals remain unchanged.";
      p.setVelocity(new Vector());
    }
    String previous = sharedWorld;
    Portal previousPortal = portal;
    Location previousExit = exit;
    long previousReady = portalReadyAt;
    Map<UUID, String> previousOccupants = new HashMap<>(occupants);
    List<String> unloaded = new ArrayList<>();
    String freshName = "mythic_pocket_" + UUID.randomUUID();
    try {
      World fresh = world(freshName);
      Location freshExit = pad(fresh);
      if (freshExit == null)
        throw new IllegalStateException("Replacement pocket has no safe entrance");
      for (String name : retired) {
        World old = Bukkit.getWorld(name);
        if (old != null) {
          if (!old.getPlayers().isEmpty() || !Bukkit.unloadWorld(old, true))
            throw new IllegalStateException("Cannot unload pocket world " + name);
          unloaded.add(name);
        }
      }
      sharedWorld = freshName;
      portal = null;
      exit = freshExit;
      portalReadyAt = 0;
      occupants.clear();
      save();
    } catch (RuntimeException ex) {
      sharedWorld = previous;
      portal = previousPortal;
      exit = previousExit;
      portalReadyAt = previousReady;
      occupants.clear();
      occupants.putAll(previousOccupants);
      boolean cleaned = retire(freshName);
      // Reload only worlds unloaded by this attempt, and rebind anchors to the live instance.
      try {
        for (String name : unloaded) world(name);
        if (!unloaded.isEmpty()) {
          if (portal != null)
            portal =
                new Portal(
                    portal.id, portal.artifact, rebind(portal.outside), rebind(portal.inside));
          if (exit != null) exit = rebind(exit);
        }
      } catch (RuntimeException recovery) {
        recovery.addSuppressed(ex);
        throw new IllegalStateException(
            "Pocket reset recovery failed; previous world files retained", recovery);
      }
      plugin.getLogger().log(java.util.logging.Level.WARNING, "Pocket reset aborted", ex);
      return "Reset aborted: "
          + ex.getMessage()
          + ". Existing dimension and portals retained."
          + (cleaned
              ? ""
              : " Could not remove replacement folder " + freshName + "; see server log.");
    }
    plugin.abilities.purge(MythicType.REND);
    cooldowns.clear();
    launches.clear();
    linger.clear();
    for (Player p : Bukkit.getOnlinePlayers()) {
      boon(p, PotionEffectType.RESISTANCE, 0, 0);
      boon(p, PotionEffectType.REGENERATION, 0, 0);
    }
    owned.clear();
    List<String> failures = new ArrayList<>();
    for (String name : retired) if (!retire(name)) failures.add(name);
    plugin.getLogger().info("Pocket dimension reset to " + sharedWorld);
    return "Pocket dimension reset. Players moved to spawn; portals and portal cooldowns cleared. "
        + "Rend and blink charges are unchanged. "
        + (failures.isEmpty()
            ? "Previous world folders deleted."
            : "Could not delete previous world folders: "
                + String.join(", ", failures)
                + ". See server log for paths; these worlds will not be loaded or recreated.");
  }

  private Location rebind(Location at) {
    Location rebound = at.clone();
    rebound.setWorld(Bukkit.getWorld(at.getWorld().getName()));
    return rebound;
  }

  private boolean inactivePocket(World w) {
    return pocketWorld(w) && !w.getName().equals(sharedWorld);
  }

  /** Never load a retired world, traverse links, or delete outside the world container. */
  private boolean retire(String name) {
    try {
      List<Path> folders = pocketFolders(name);
      World old = Bukkit.getWorld(name);
      if (old != null) {
        if (!folders.contains(old.getWorldFolder().toPath().toRealPath()))
          throw new IOException("Pocket world folder does not match " + folders);
        for (Player p : new ArrayList<>(old.getPlayers())) redirect(p);
        if (!old.getPlayers().isEmpty() || !Bukkit.unloadWorld(old, true))
          throw new IOException("Cannot unload " + name);
      }
      for (Path folder : folders) deleteFolder(folder);
      return true;
    } catch (IOException | RuntimeException ex) {
      plugin
          .getLogger()
          .log(
              java.util.logging.Level.WARNING,
              "Could not delete retired pocket folder "
                  + name
                  + " (world container: "
                  + Bukkit.getWorldContainer()
                  + ", level directory: "
                  + Bukkit.getServer().getLevelDirectory()
                  + ")",
              ex);
      return false;
    }
  }

  private void deleteFolder(Path folder) throws IOException {
    Files.walkFileTree(
        folder,
        new SimpleFileVisitor<>() {
          @Override
          public FileVisitResult visitFile(Path path, BasicFileAttributes attrs)
              throws IOException {
            Files.delete(path);
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult postVisitDirectory(Path path, IOException error)
              throws IOException {
            if (error != null) throw error;
            Files.delete(path);
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFileFailed(Path path, IOException error) throws IOException {
            if (path.equals(folder) && error instanceof NoSuchFileException)
              return FileVisitResult.CONTINUE;
            throw error;
          }
        });
  }

  private List<Path> pocketFolders(String name) throws IOException {
    Path relative = Path.of(name);
    if (name.equals(sharedWorld)
        || !name.startsWith("mythic_pocket_")
        || relative.isAbsolute()
        || relative.getNameCount() != 1
        || name.contains("/")
        || name.contains("\\"))
      throw new IOException("Refusing to delete unverified pocket folder " + name);
    Path configuredContainer = Bukkit.getWorldContainer().toPath().toAbsolutePath().normalize();
    Path configuredLevel = Bukkit.getServer().getLevelDirectory().toAbsolutePath().normalize();
    if (!configuredLevel.startsWith(configuredContainer))
      throw new IOException("Level directory is outside world container: " + configuredLevel);
    Path container = configuredContainer.toRealPath();
    // Paper 26.2 keeps custom dimensions inside the primary save; older versions used siblings.
    Path dimension =
        container
            .resolve(configuredContainer.relativize(configuredLevel))
            .resolve("dimensions/minecraft")
            .resolve(relative)
            .normalize();
    List<Path> folders = List.of(container.resolve(relative).normalize(), dimension);
    for (Path folder : folders) {
      if (!folder.startsWith(container) || folder.equals(container))
        throw new IOException("Refusing to delete pocket folder " + folder);
      Path current = container;
      for (Path part : container.relativize(folder)) {
        current = current.resolve(part);
        if (Files.isSymbolicLink(current))
          throw new IOException("Refusing to traverse pocket folder link " + current);
      }
    }
    return folders;
  }

  private Location escape(Player p) {
    Location dest = landing(p, spawn(p));
    if (dest != null) return dest;
    for (World w : Bukkit.getWorlds())
      if (!w.getName().startsWith("mythic_pocket_") && !w.getName().equals(sharedWorld)) {
        dest = landing(p, w.getSpawnLocation());
        if (dest != null) return dest;
      }
    return null;
  }

  @EventHandler
  public void respawn(PlayerRespawnEvent e) {
    if (inactivePocket(e.getRespawnLocation().getWorld())) {
      Location dest = escape(e.getPlayer());
      if (dest != null) e.setRespawnLocation(dest);
    }
  }

  @EventHandler
  public void quit(PlayerQuitEvent e) {
    launches.remove(e.getPlayer().getUniqueId());
    track(e.getPlayer());
    queueSave();
  }

  @EventHandler
  public void join(PlayerJoinEvent e) {
    redirect(e.getPlayer());
    queueSave();
  }

  @EventHandler
  public void worldChange(PlayerChangedWorldEvent e) {
    Player p = e.getPlayer();
    launches.remove(p.getUniqueId());
    if (e.getFrom().getName().equals(sharedWorld) && eligible(p))
      linger.put(p.getUniqueId(), tick + (long) (v("linger") * 20));
    track(p);
    queueSave();
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void teleported(PlayerTeleportEvent e) {
    launches.remove(e.getPlayer().getUniqueId());
  }

  @EventHandler
  public void died(PlayerDeathEvent e) {
    launches.remove(e.getEntity().getUniqueId());
  }

  @EventHandler(ignoreCancelled = true)
  public void netherPortalCreated(PortalCreateEvent e) {
    if (pocketWorld(e.getWorld()) && e.getReason() != PortalCreateEvent.CreateReason.END_PLATFORM)
      e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void netherPortalTravel(EntityPortalEvent e) {
    if (pocketWorld(e.getFrom().getWorld()) && e.getPortalType() == PortalType.NETHER)
      e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void netherPortalTravel(PlayerPortalEvent e) {
    if (pocketWorld(e.getFrom().getWorld())
        && e.getCause() == PlayerTeleportEvent.TeleportCause.NETHER_PORTAL) e.setCancelled(true);
  }

  private void pendingLaunches() {
    for (var entry : new ArrayList<>(launches.entrySet())) {
      Player player = Bukkit.getPlayer(entry.getKey());
      Launch launch = entry.getValue();
      if (player == null
          || !player.isOnline()
          || player.isDead()
          || !player.getWorld().getUID().equals(launch.world)) {
        launches.remove(entry.getKey());
      } else if (plugin.nativeBridge.portalLaunchReady(player)) {
        launches.remove(entry.getKey());
        plugin.nativeBridge.portalLaunch(player, launch.velocity.clone());
      }
    }
  }

  private boolean eligible(Player p) {
    var a = plugin.protection.inventory(p);
    return !p.isDead()
        && a != null
        && a.type == MythicType.REND
        && p.hasPermission("mythicitems.use")
        && plugin.settings.passive(MythicType.REND);
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void effect(EntityPotionEffectEvent e) {
    if (!applying
        && !(e.getAction() == EntityPotionEffectEvent.Action.CHANGED && !e.isOverride())) {
      var effects = owned.get(e.getEntity().getUniqueId());
      if (effects != null) effects.remove(e.getModifiedType());
    }
  }

  private void boon(Player p, PotionEffectType type, int level, int duration) {
    var effects = owned.computeIfAbsent(p.getUniqueId(), id -> new HashSet<>());
    PotionEffect current = p.getPotionEffect(type);
    if (level == 0 || duration <= 0) {
      if (effects.remove(type)) {
        applying = true;
        try {
          p.removePotionEffect(type);
        } finally {
          applying = false;
        }
      }
      return;
    }
    if (current != null
        && !effects.contains(type)
        && (current.getAmplifier() >= level - 1 || current.getDuration() > duration)) return;
    if (current != null && current.getAmplifier() > level - 1) return;
    if (current != null && current.getAmplifier() == level - 1 && current.getDuration() > 30)
      return;
    // Extend by whole healing periods; duration modulo 25 stays unchanged for Regen II.
    int period = Math.max(1, 50 >> Math.min(30, level - 1));
    int remaining = current == null ? 0 : Math.max(0, current.getDuration());
    int renewed = remaining + Math.max(0, (duration - remaining) / period) * period;
    if (renewed <= remaining) return;
    applying = true;
    try {
      if (p.addPotionEffect(new PotionEffect(type, renewed, level - 1, true, false)))
        effects.add(type);
    } finally {
      applying = false;
    }
  }

  void tick() {
    tick++;
    pendingLaunches();
    if (tick % 10 == 0) {
      for (var a : plugin.store.artifacts.values()) if (a.type == MythicType.REND) recharge(a);
    }
    for (Player p : Bukkit.getOnlinePlayers()) {
      if (tick % 20 == 0 && inactivePocket(p.getWorld())) redirect(p);
      if (portal == null && exit == null && p.getWorld().getName().equals(sharedWorld)) redirect(p);
      int duration =
          eligible(p)
              ? p.getWorld().getName().equals(sharedWorld)
                  ? 125
                  : (int) Math.max(0, linger.getOrDefault(p.getUniqueId(), 0L) - tick)
              : 0;
      boon(
          p,
          PotionEffectType.RESISTANCE,
          plugin.settings.integer(MythicType.REND, "resistance"),
          duration);
      boon(
          p,
          PotionEffectType.REGENERATION,
          plugin.settings.integer(MythicType.REND, "regeneration"),
          duration);
    }
    if (tick % 4 != 0) return;
    Portal p = portal;
    if (p != null) {
      particles(p.outside);
      particles(p.inside);
      cross(p, p.outside, p.inside, true);
      cross(p, p.inside, p.outside, false);
    } else if (fallbackActive()) {
      particles(exit);
      cross(null, exit, null, false);
    }
    cooldowns.entrySet().removeIf(e -> e.getValue() < tick);
    linger.entrySet().removeIf(e -> e.getValue() < tick);
  }

  private boolean fullFloor(Block floor) {
    if (!floor.getType().isSolid()) return false;
    return floor.getType().isOccluding()
        || floor
            .getBlockData()
            .isFaceSturdy(org.bukkit.block.BlockFace.UP, org.bukkit.block.BlockSupport.FULL);
  }

  private boolean valid(Location at) {
    World w = at.getWorld();
    if (at.getBlockY() <= w.getMinHeight()
        || at.getBlockY() + 2 >= w.getMaxHeight()
        || !w.getWorldBorder().isInside(at)) return false;
    for (int x = -1; x <= 1; x++)
      for (int z = -1; z <= 1; z++) {
        Location b = at.clone().add(x, 0, z);
        if (!w.getWorldBorder().isInside(b)
            || !fullFloor(b.clone().subtract(0, 1, 0).getBlock())
            || !b.getBlock().getType().isAir()
            || !b.add(0, 1, 0).getBlock().getType().isAir()) return false;
      }
    return true;
  }

  private Location pad(World w) {
    for (int r = 0; r <= 24; r++)
      for (int x = -r; x <= r; x++)
        for (int z = -r; z <= r; z++) {
          if (Math.max(Math.abs(x), Math.abs(z)) != r) continue;
          for (int y = 64; y <= 80; y++) {
            Location at = new Location(w, x + .5, y, z + .5);
            if (valid(at)) return at;
          }
        }
    return null;
  }

  private void open(Player player, UUID artifact) {
    Action action = prepare(player, new Action(true, null));
    if (action != null) open(player, artifact, action);
  }

  private void open(Player player, UUID artifact, Action action) {
    if (action.target == null) {
      open(player, artifact);
      return;
    }
    if (!readyToOpen(player)) return;
    Location outside = action.target, inside = action.destination;
    if (!player.getWorld().getUID().equals(outside.getWorld().getUID())
        || !valid(outside)
        || !valid(inside)) {
      tell(player, "Portal space is no longer clear.");
      return;
    }
    Portal previous = portal;
    portal = new Portal(UUID.randomUUID(), artifact, outside, inside);
    exit = inside;
    portalCooldownDuration = StateStore.ticks(v("portal-create-cooldown"));
    portalReadyAt = plugin.store.gameTick + portalCooldownDuration;
    save();
    if (previous != null) closingSounds(previous);
    sound(outside, "block.amethyst_block.resonate", 1);
    sound(inside, "block.beacon.activate", 1.5f);
  }

  private void close(Player player, UUID id) {
    Portal p = portal != null && portal.id.equals(id) ? portal : null;
    if (p == null || aimed(player) != p) {
      tell(player, "Keep looking at the portal to close it.");
      return;
    }
    if (occupied(p)) {
      tell(player, "Cannot close the portal pair while an online player is inside.");
      return;
    }
    portal = null;
    save();
    closingSounds(p);
  }

  private boolean occupied(Portal p) {
    return !p.inside.getWorld().getPlayers().isEmpty();
  }

  private boolean fallbackActive() {
    return portal == null && exit != null && !exit.getWorld().getPlayers().isEmpty();
  }

  private void closingSounds(Portal p) {
    sound(p.outside, "block.beacon.deactivate", 1.5f);
    sound(p.inside, "block.amethyst_block.break", .7f);
  }

  private boolean clear(Entity entity, Location at) {
    if (!at.getWorld().getWorldBorder().isInside(at)) return false;
    double half = entity.getWidth() / 2 + .05;
    if (!at.getWorld().getWorldBorder().isInside(at.clone().add(half, 0, half))
        || !at.getWorld().getWorldBorder().isInside(at.clone().add(-half, 0, -half))) return false;
    for (int x = (int) Math.floor(at.getX() - half); x <= (int) Math.floor(at.getX() + half); x++)
      for (int z = (int) Math.floor(at.getZ() - half); z <= (int) Math.floor(at.getZ() + half); z++)
        for (int y = at.getBlockY(); y <= Math.floor(at.getY() + entity.getHeight()); y++) {
          Block b = at.getWorld().getBlockAt(x, y, z);
          if (!b.isPassable() || b.isLiquid()) return false;
        }
    return true;
  }

  private Location landing(Entity e, Location center) {
    for (int r = 0; r <= 16; r++)
      for (int x = -r; x <= r; x++)
        for (int z = -r; z <= r; z++) {
          if (Math.max(Math.abs(x), Math.abs(z)) != r) continue;
          for (int dy = 0; dy <= 8; dy++) {
            Location at = center.clone().add(x, dy, z);
            if (at.clone().subtract(0, 1, 0).getBlock().getType().isSolid() && clear(e, at))
              return at;
          }
        }
    return null;
  }

  private void cross(Portal p, Location from, Location to, boolean entering) {
    if (!from.getWorld().isChunkLoaded(from.getBlockX() >> 4, from.getBlockZ() >> 4)) return;
    for (Entity e : from.getWorld().getNearbyEntities(from, 1.5, 1, 1.5)) {
      if (e.isDead()
          || cooldowns.getOrDefault(e.getUniqueId(), 0L) > tick
          || e.getVehicle() != null) continue;
      Location center =
          entering ? new Location(to.getWorld(), .5, 64, .5) : to == null ? spawn(e) : to;
      Location dest = landing(e, center);
      if (dest == null) continue;
      dest.setYaw(e.getLocation().getYaw());
      dest.setPitch(e.getLocation().getPitch());
      List<Entity> tree = new ArrayList<>();
      collect(e, tree);
      if (tree.stream()
          .anyMatch(
              member ->
                  !clear(
                      member,
                      dest.clone()
                          .add(
                              0,
                              Math.max(0, member.getLocation().getY() - e.getLocation().getY()),
                              0)))) continue;
      for (Entity member : tree)
        if (member instanceof Player player) plugin.nativeBridge.preparePortalLaunch(player);
      // Paper retains passenger trees when explicitly requested.
      if (e.teleport(dest, io.papermc.paper.entity.TeleportFlag.EntityState.RETAIN_PASSENGERS)) {
        for (Entity member : tree) {
          cooldowns.put(member.getUniqueId(), tick + (long) (v("portal-cooldown") * 20));
          if (member instanceof Player player) track(player);
          double yaw = Math.toRadians(member.getLocation().getYaw());
          Vector velocity = new Vector(-Math.sin(yaw), v("exit-up"), Math.cos(yaw));
          velocity.setX(velocity.getX() * v("exit-forward"));
          velocity.setZ(velocity.getZ() * v("exit-forward"));
          if (member instanceof Player)
            launches.put(member.getUniqueId(), new Launch(member.getWorld().getUID(), velocity));
          else plugin.nativeBridge.portalLaunch(member, velocity);
        }
        sound(from, "block.amethyst_block.chime", .8f);
        sound(dest, "block.beacon.power_select", 1.8f);
        queueSave();
      }
    }
  }

  private boolean pocketWorld(World w) {
    return w.getName().startsWith("mythic_pocket_") || w.getName().equals(sharedWorld);
  }

  private Location spawn(Entity entity) {
    List<Entity> tree = new ArrayList<>();
    collect(entity, tree);
    for (Entity member : tree) {
      if (!(member instanceof Player p)) continue;
      Location at = p.getRespawnLocation(true);
      if (at != null && !pocketWorld(at.getWorld())) return at;
    }
    return Bukkit.getWorlds().stream()
        .filter(w -> !pocketWorld(w))
        .findFirst()
        .orElseThrow()
        .getSpawnLocation();
  }

  private void collect(Entity entity, List<Entity> tree) {
    tree.add(entity);
    for (Entity passenger : entity.getPassengers()) collect(passenger, tree);
  }

  private boolean blink(Player p) {
    Location start = p.getLocation();
    Vector direction = p.getEyeLocation().getDirection();
    Location dest =
        BlinkPath.destination(start, p.getEyeLocation(), p.getBoundingBox(), v("distance"));
    if (dest == null) {
      tell(p, "No clear space to blink.");
      return false;
    }
    if (p.teleport(dest)) {
      dashTrail(p, start, dest);
      p.setVelocity(direction.multiply(v("boost")));
      sound(start, "block.amethyst_block.chime", 1.7f);
      sound(dest, "entity.allay.ambient_without_item", 1.4f);
      return true;
    }
    return false;
  }

  private void dashTrail(Player owner, Location start, Location end) {
    Vector from = start.toVector().add(new Vector(0, owner.getHeight() / 2, 0));
    Vector to = end.toVector().add(new Vector(0, owner.getHeight() / 2, 0));
    Vector delta = to.clone().subtract(from);
    double distance = delta.length();
    int steps = Math.max(1, (int) Math.ceil(distance / .25));
    for (int i = 0; i <= steps; i++) {
      Location at =
          from.clone().add(delta.clone().multiply(i / (double) steps)).toLocation(start.getWorld());
      start.getWorld().spawnParticle(Particle.END_ROD, at, 1, 0, 0, 0, 0);
      start.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, at, 1, 0, 0, 0, 0);
    }
    var bounds =
        org.bukkit.util.BoundingBox.of(from, to)
            .expand(owner.getWidth() / 2, owner.getHeight() / 2, owner.getWidth() / 2);
    for (Entity entity : start.getWorld().getNearbyEntities(bounds)) {
      if (!(entity instanceof LivingEntity)
          || entity.equals(owner)
          || entity.isDead()
          || !intersects(owner, entity, start, end)) continue;
      if (entity instanceof Player victim) {
        if (!plugin.abilities.eligible(owner, victim)) continue;
        if (v("damage") > 0 && !plugin.deaths.during(owner, victim, MythicAttack.REND,
            () -> plugin.nativeBridge.trueDamage(owner, victim, v("damage"))))
          continue;
        int ticks = (int) Math.round(v("blindness") * 20);
        if (ticks > 0 && !victim.isDead())
          victim.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, ticks, 0));
      }
      sound(entity.getLocation(), "entity.evoker_fangs.attack", 1);
    }
  }

  private boolean intersects(Player owner, Entity target, Location start, Location end) {
    Vector from = start.toVector().add(new Vector(0, owner.getHeight() / 2, 0));
    Vector delta = end.toVector().subtract(start.toVector());
    var box =
        target
            .getBoundingBox()
            .clone()
            .expand(owner.getWidth() / 2, owner.getHeight() / 2, owner.getWidth() / 2);
    return box.contains(from)
        || delta.lengthSquared() > 0
            && box.rayTrace(from, delta.clone().normalize(), delta.length()) != null;
  }

  private void particles(Location center) {
    for (int i = 0; i < 12; i++) {
      double a = tick * .12 + i * Math.PI / 6, r = .3 + 1.1 * i / 12.;
      Location at = center.clone().add(Math.cos(a) * r, .12, Math.sin(a) * r);
      center.getWorld().spawnParticle(Particle.END_ROD, at, 1, 0, .05, 0, 0);
      if (i % 3 == 0)
        center.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, at, 1, 0, .05, 0, 0);
    }
  }

  private void sound(Location at, String sound, float pitch) {
    at.getWorld().playSound(at, "minecraft:" + sound, SoundCategory.PLAYERS, .8f, pitch);
  }

  private void tell(Player p, String text) {
    p.sendMessage(Items.text(text, MythicType.REND.color));
  }

  @EventHandler(ignoreCancelled = true)
  public void place(BlockPlaceEvent e) {
    if (protectedBlock(e.getBlock())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void multi(BlockMultiPlaceEvent e) {
    if (e.getReplacedBlockStates().stream().anyMatch(b -> protectedBlock(b.getBlock())))
      e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void breakBlock(BlockBreakEvent e) {
    if (protectedBlock(e.getBlock())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void bucket(PlayerBucketEmptyEvent e) {
    if (protectedBlock(e.getBlock())
        || protectedBlock(e.getBlockClicked().getRelative(e.getBlockFace()))) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void ignite(BlockIgniteEvent e) {
    if (protectedBlock(e.getBlock())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void burn(BlockBurnEvent e) {
    if (protectedBlock(e.getBlock())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void fade(BlockFadeEvent e) {
    if (protectedBlock(e.getBlock())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void decay(LeavesDecayEvent e) {
    if (protectedBlock(e.getBlock())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void flow(BlockFromToEvent e) {
    if (protectedBlock(e.getToBlock())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void grow(BlockGrowEvent e) {
    if (protectedBlock(e.getBlock())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void structure(org.bukkit.event.world.StructureGrowEvent e) {
    if (e.getBlocks().stream().anyMatch(b -> protectedBlock(b.getBlock()))) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void spread(BlockSpreadEvent e) {
    if (protectedBlock(e.getBlock())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void fertilize(BlockFertilizeEvent e) {
    if (e.getBlocks().stream().anyMatch(b -> protectedBlock(b.getBlock()))) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void form(BlockFormEvent e) {
    if (protectedBlock(e.getBlock())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void entityBlock(EntityChangeBlockEvent e) {
    if (protectedBlock(e.getBlock())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void piston(BlockPistonExtendEvent e) {
    if (protectedBlock(e.getBlock().getRelative(e.getDirection()))
        || e.getBlocks().stream()
            .anyMatch(b -> protectedBlock(b) || protectedBlock(b.getRelative(e.getDirection()))))
      e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void retract(BlockPistonRetractEvent e) {
    if (e.getBlocks().stream()
        .anyMatch(
            b ->
                protectedBlock(b)
                    || protectedBlock(b.getRelative(e.getDirection().getOppositeFace()))))
      e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void explode(EntityExplodeEvent e) {
    e.blockList().removeIf(this::protectedBlock);
  }

  @EventHandler(ignoreCancelled = true)
  public void explode(BlockExplodeEvent e) {
    e.blockList().removeIf(this::protectedBlock);
  }
}
