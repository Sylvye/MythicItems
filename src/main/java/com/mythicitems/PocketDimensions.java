package com.mythicitems;

import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.potion.*;
import org.bukkit.util.Vector;

/** Persistent paired portals; world blocks and entities use ordinary Minecraft saves. */
final class PocketDimensions implements Listener {
  private final MythicItemsPlugin plugin;
  private final java.io.File file;
  private final List<Portal> portals = new ArrayList<>();
  private final Map<UUID, Charge> charges = new HashMap<>();
  private final Map<UUID, Long> cooldowns = new HashMap<>();
  private final Map<UUID, UUID> routes = new HashMap<>();
  private final Map<UUID, String> occupants = new HashMap<>();
  private boolean saveQueued;
  private long tick;

  private record Portal(UUID id, UUID artifact, Location outside, Location inside) {}

  private record Charge(UUID artifact, boolean sneak, UUID closing, int start) {}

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
    for (String name : y.getStringList("worlds")) world(name);
    // Bukkit resolves Location worlds during YAML deserialization. Read again after loading
    // every pocket world so saved anchors have live world references on server restart.
    if (file.exists())
      try {
        y.load(file);
      } catch (Exception ex) {
        throw new IllegalStateException("Cannot resolve pocket portals", ex);
      }
    var section = y.getConfigurationSection("portals");
    if (section != null)
      for (String id : section.getKeys(false)) {
        Location out = readLocation(y, "portals." + id + ".outside");
        Location in = readLocation(y, "portals." + id + ".inside");
        if (out == null || in == null || out.getWorld() == null || in.getWorld() == null)
          throw new IllegalStateException("Missing world for saved portal " + id);
        portals.add(
            new Portal(
                UUID.fromString(id),
                UUID.fromString(y.getString("portals." + id + ".artifact")),
                out,
                in));
      }
    var players = y.getConfigurationSection("occupants");
    if (players != null)
      for (String id : players.getKeys(false))
        occupants.put(UUID.fromString(id), players.getString(id));
    var r = y.getConfigurationSection("routes");
    if (r != null)
      for (String id : r.getKeys(false))
        routes.put(UUID.fromString(id), UUID.fromString(r.getString(id)));
  }

  private World world(String name) {
    World w = Bukkit.getWorld(name);
    if (w != null) return w;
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
                              data.setBlock(bx, y, bz, Material.WHITE_CONCRETE);
                      }
                    }));
    if (w == null) throw new IllegalStateException("Cannot create pocket world " + name);
    w.setSpawnLocation(0, 64, 0);
    return w;
  }

  private String name(UUID artifact) {
    return "mythic_pocket_" + artifact.toString().replace("-", "");
  }

  void save() {
    var y = new YamlConfiguration();
    y.set(
        "worlds",
        Bukkit.getWorlds().stream()
            .map(World::getName)
            .filter(n -> n.startsWith("mythic_pocket_"))
            .toList());
    for (Portal p : portals) {
      String root = "portals." + p.id + ".";
      y.set(root + "artifact", p.artifact.toString());
      writeLocation(y, root + "outside", p.outside);
      writeLocation(y, root + "inside", p.inside);
    }
    occupants.forEach((id, world) -> y.set("occupants." + id, world));
    routes.forEach((id, portal) -> y.set("routes." + id, portal.toString()));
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
    return portals.stream()
        .anyMatch(
            p ->
                occupies(b.getLocation(), p.outside, 1, 1)
                    || occupies(b.getLocation(), p.inside, 1, 1));
  }

  private Portal aimed(Player player) {
    var hit = player.rayTraceBlocks(32, FluidCollisionMode.NEVER);
    if (hit == null || hit.getHitBlock() == null) return null;
    Location at = hit.getHitBlock().getLocation().add(0, 1, 0);
    return portals.stream()
        .filter(p -> occupies(at, p.outside, 0, 0) || occupies(at, p.inside, 0, 0))
        .findFirst()
        .orElse(null);
  }

  @EventHandler(priority = EventPriority.HIGH)
  public void use(PlayerInteractEvent e) {
    if (!e.getAction().isRightClick()
        || e.getHand() != EquipmentSlot.HAND
        || e.useItemInHand() == Event.Result.DENY
        || (e.getAction() == Action.RIGHT_CLICK_BLOCK
            && e.useInteractedBlock() == Event.Result.DENY)) return;
    var a = plugin.items.state(e.getItem());
    if (a == null
        || a.type != MythicType.REND
        || !plugin.settings.active(a.type)
        || !e.getPlayer().hasPermission("mythicitems.use")) return;
    Player p = e.getPlayer();
    e.setUseInteractedBlock(Event.Result.DENY);
    if (!charges.containsKey(p.getUniqueId())) {
      Portal close = p.isSneaking() ? aimed(p) : null;
      charges.put(
          p.getUniqueId(),
          new Charge(a.id, p.isSneaking(), close == null ? null : close.id, (int) tick));
    }
  }

  @EventHandler
  public void release(io.papermc.paper.event.player.PlayerStopUsingItemEvent e) {
    charges.remove(e.getPlayer().getUniqueId());
  }

  @EventHandler
  public void quit(PlayerQuitEvent e) {
    charges.remove(e.getPlayer().getUniqueId());
    track(e.getPlayer());
    queueSave();
  }

  @EventHandler
  public void changed(PlayerItemHeldEvent e) {
    charges.remove(e.getPlayer().getUniqueId());
  }

  private void track(Player p) {
    if (p.getWorld().getName().startsWith("mythic_pocket_"))
      occupants.put(p.getUniqueId(), p.getWorld().getName());
    else occupants.remove(p.getUniqueId());
  }

  @EventHandler
  public void join(PlayerJoinEvent e) {
    track(e.getPlayer());
    queueSave();
  }

  @EventHandler
  public void worldChange(PlayerChangedWorldEvent e) {
    charges.remove(e.getPlayer().getUniqueId());
    track(e.getPlayer());
    queueSave();
  }

  void tick() {
    tick++;
    for (Player p : Bukkit.getOnlinePlayers()) {
      Charge c = charges.get(p.getUniqueId());
      if (c != null) {
        var a = plugin.protection.held(p);
        if (a == null
            || !a.id.equals(c.artifact)
            || p.isDead()
            || p.isSneaking() != c.sneak
            || !p.hasPermission("mythicitems.use")
            || !plugin.settings.active(MythicType.REND)
            || (!p.hasActiveItem() && tick - c.start > 3)) charges.remove(p.getUniqueId());
        else {
          int needed = c.sneak && c.closing == null ? 40 : 20;
          p.sendActionBar(
              Items.text(
                  "Rending space " + Math.min(100, (tick - c.start) * 100 / needed) + "%",
                  MythicType.REND.color));
          if (tick - c.start >= needed) {
            charges.remove(p.getUniqueId());
            p.clearActiveItem();
            if (!c.sneak) blink(p);
            else if (c.closing != null) close(p, c.closing);
            else open(p, c.artifact);
          }
        }
      }
      var a = plugin.protection.held(p);
      if (a != null
          && a.type == MythicType.REND
          && p.getWorld().getName().equals(name(a.id))
          && p.hasPermission("mythicitems.use")
          && plugin.settings.passive(a.type)) {
        p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 100, 1, true, false));
        p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 100, 1, true, false));
      }
    }
    if (tick % 4 != 0) return;
    for (Portal p : List.copyOf(portals)) {
      particles(p.outside);
      particles(p.inside);
      cross(p, p.outside, p.inside, true);
      cross(p, p.inside, p.outside, false);
    }
    cooldowns.entrySet().removeIf(e -> e.getValue() < tick);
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
        if (protectedBlock(b.getBlock())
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
    if (player.getWorld().getName().startsWith("mythic_pocket_")) {
      tell(player, "Open portals from outside the pocket dimension.");
      return;
    }
    var hit = player.rayTraceBlocks(32, FluidCollisionMode.NEVER);
    if (hit == null
        || hit.getHitBlock() == null
        || hit.getHitBlockFace() != org.bukkit.block.BlockFace.UP) {
      tell(player, "Target a flat, clear 3×3 floor.");
      return;
    }
    Location outside = hit.getHitBlock().getLocation().add(.5, 1, .5);
    if (!valid(outside)) {
      tell(player, "Portal needs a solid 3×3 floor and two clear blocks above it.");
      return;
    }
    Location inside = pad(world(name(artifact)));
    if (inside == null) {
      tell(player, "No valid portal space near the pocket origin.");
      return;
    }
    Portal portal = new Portal(UUID.randomUUID(), artifact, outside, inside);
    portals.add(portal);
    save();
    sound(outside, "block.amethyst_block.resonate", 1);
    sound(inside, "block.beacon.activate", 1.5f);
  }

  private void close(Player player, UUID id) {
    Portal p = portals.stream().filter(v -> v.id.equals(id)).findFirst().orElse(null);
    if (p == null || aimed(player) != p) {
      tell(player, "Keep looking at the portal to close it.");
      return;
    }
    if (!p.inside.getWorld().getPlayers().isEmpty()
        || occupants.containsValue(p.inside.getWorld().getName())) {
      tell(player, "Cannot close a portal while a player is inside.");
      return;
    }
    portals.remove(p);
    routes.entrySet().removeIf(e -> e.getValue().equals(id));
    save();
    sound(p.outside, "block.beacon.deactivate", 1.5f);
    sound(p.inside, "block.amethyst_block.break", .7f);
  }

  private boolean clear(Entity entity, Location at) {
    if (!at.getWorld().getWorldBorder().isInside(at)) return false;
    double half = entity.getWidth() / 2 + .05;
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
      UUID route = routes.get(e.getUniqueId());
      if (!entering
          && route != null
          && !route.equals(p.id)
          && portals.stream().anyMatch(v -> v.id.equals(route))) continue;
      Location dest = landing(e, entering ? new Location(to.getWorld(), .5, 64, .5) : to);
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
      // Paper retains passenger trees when explicitly requested.
      if (e.teleport(dest, io.papermc.paper.entity.TeleportFlag.EntityState.RETAIN_PASSENGERS)) {
        for (Entity member : tree) {
          cooldowns.put(member.getUniqueId(), tick + 60);
          if (entering) routes.put(member.getUniqueId(), p.id);
          else routes.remove(member.getUniqueId());
          if (member instanceof Player player) track(player);
        }
        sound(from, "block.amethyst_block.chime", .8f);
        sound(dest, "block.beacon.power_select", 1.8f);
        queueSave();
      }
    }
  }

  private void collect(Entity entity, List<Entity> tree) {
    tree.add(entity);
    for (Entity passenger : entity.getPassengers()) collect(passenger, tree);
  }

  private void blink(Player p) {
    Location start = p.getLocation(), dest = start.clone();
    Vector direction = p.getEyeLocation().getDirection();
    for (double d = .25; d <= 4; d += .25) {
      Location next = start.clone().add(direction.clone().multiply(d));
      if (!clear(p, next)) break;
      dest = next;
    }
    if (dest.distanceSquared(start) < .1) {
      tell(p, "No clear space to blink.");
      return;
    }
    if (p.teleport(dest)) {
      p.setVelocity(direction.multiply(.8));
      sound(start, "block.amethyst_block.chime", 1.7f);
      sound(dest, "entity.allay.ambient_without_item", 1.4f);
    }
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
