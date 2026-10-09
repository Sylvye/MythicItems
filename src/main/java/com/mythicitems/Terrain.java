package com.mythicitems;

import java.util.*;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.entity.Player;
import org.bukkit.event.block.*;
import org.bukkit.inventory.ItemStack;

final class Terrain {
  private final MythicItemsPlugin plugin;

  private record Job(MythicType type, Runnable task) {}

  private final Deque<Job> jobs = new ArrayDeque<>();
  private static final Set<Material> NATURAL =
      EnumSet.of(
          Material.STONE,
          Material.COBBLESTONE,
          Material.MOSSY_COBBLESTONE,
          Material.DEEPSLATE,
          Material.COBBLED_DEEPSLATE,
          Material.GRANITE,
          Material.DIORITE,
          Material.ANDESITE,
          Material.TUFF,
          Material.CALCITE,
          Material.DRIPSTONE_BLOCK,
          Material.DIRT,
          Material.COARSE_DIRT,
          Material.ROOTED_DIRT,
          Material.GRASS_BLOCK,
          Material.PODZOL,
          Material.MYCELIUM,
          Material.MUD,
          Material.CLAY,
          Material.SAND,
          Material.RED_SAND,
          Material.GRAVEL,
          Material.SANDSTONE,
          Material.RED_SANDSTONE,
          Material.NETHERRACK,
          Material.SOUL_SAND,
          Material.SOUL_SOIL,
          Material.BASALT,
          Material.SMOOTH_BASALT,
          Material.BLACKSTONE,
          Material.END_STONE,
          Material.OBSIDIAN,
          Material.ICE,
          Material.PACKED_ICE,
          Material.BLUE_ICE,
          Material.SNOW_BLOCK,
          Material.MOSS_BLOCK,
          Material.PALE_MOSS_BLOCK,
          Material.SCULK,
          Material.SCULK_VEIN,
          Material.SULFUR,
          Material.CINNABAR);

  Terrain(MythicItemsPlugin plugin) {
    this.plugin = plugin;
  }

  static boolean natural(Block block) {
    var m = block.getType();
    if (block.getState() instanceof TileState) return false;
    return NATURAL.contains(m)
        || Tag.LOGS.isTagged(m)
        || Tag.LEAVES.isTagged(m)
        || m.name().endsWith("_ORE")
        || m == Material.ANCIENT_DEBRIS
        || m == Material.AMETHYST_BLOCK
        || m == Material.AMETHYST_CLUSTER;
  }

  boolean mine(Player player, Block block) {
    if (!mineable(block)) return false;
    var event = new BlockBreakEvent(block, player);
    plugin.getServer().getPluginManager().callEvent(event);
    if (event.isCancelled()) return false;
    var drops = block.getDrops(new ItemStack(Material.DIAMOND_PICKAXE), player);
    block.setType(Material.AIR);
    if (event.isDropItems())
      for (var item : drops)
        block.getWorld().dropItemNaturally(block.getLocation().add(.5, .5, .5), item);
    return true;
  }

  static boolean mineable(Block block) {
    Material type = block.getType();
    return !type.isAir()
        && !block.isLiquid()
        && type.getHardness() >= 0
        && !(block.getState() instanceof TileState)
        && !Set.of(
                Material.NETHER_PORTAL,
                Material.END_PORTAL,
                Material.END_GATEWAY,
                Material.END_PORTAL_FRAME,
                Material.BARRIER,
                Material.LIGHT,
                Material.STRUCTURE_VOID,
                Material.MOVING_PISTON)
            .contains(type);
  }

  static boolean convertible(Block block) {
    return !(block.getState() instanceof TileState)
        && (block.isEmpty()
            || natural(block)
            || Tag.SMALL_FLOWERS.isTagged(block.getType())
            || block.getType() == Material.SHORT_GRASS
            || block.getType() == Material.PALE_MOSS_CARPET
            || block.getType() == Material.PALE_HANGING_MOSS);
  }

  static boolean sculkPlant(Block block) {
    return !(block.getState() instanceof TileState)
        && !block.isLiquid()
        && !(block.getBlockData() instanceof org.bukkit.block.data.Waterlogged w
            && w.isWaterlogged())
        && sculkPlant(block.getType());
  }

  private static boolean sculkPlant(Material type) {
    return Tag.SMALL_FLOWERS.isTagged(type)
        || Set.of(
                Material.SHORT_GRASS,
                Material.TALL_GRASS,
                Material.FERN,
                Material.LARGE_FERN,
                Material.SUNFLOWER,
                Material.LILAC,
                Material.ROSE_BUSH,
                Material.PEONY,
                Material.PITCHER_PLANT,
                Material.DEAD_BUSH,
                Material.BROWN_MUSHROOM,
                Material.RED_MUSHROOM,
                Material.CRIMSON_ROOTS,
                Material.WARPED_ROOTS,
                Material.NETHER_SPROUTS,
                Material.CRIMSON_FUNGUS,
                Material.WARPED_FUNGUS,
                Material.PINK_PETALS,
                Material.WILDFLOWERS,
                Material.LEAF_LITTER,
                Material.SHORT_DRY_GRASS,
                Material.TALL_DRY_GRASS,
                Material.FIREFLY_BUSH)
            .contains(type);
  }

  static boolean treePlant(Block block) {
    Material type = block.getType();
    return !(block.getState() instanceof TileState)
        && Tag.REPLACEABLE_BY_TREES.isTagged(type)
        && !Tag.LEAVES.isTagged(type)
        && type != Material.WATER
        && type != Material.LAVA
        && type != Material.SEAGRASS
        && type != Material.TALL_SEAGRASS
        && !(block.getBlockData() instanceof org.bukkit.block.data.Waterlogged water
            && water.isWaterlogged());
  }

  static boolean inside(int x, int z, double radius, long seed) {
    double angle = Math.atan2(z, x), phase = (seed & 0xffff) / 65536.0 * Math.PI * 2;
    double edge =
        radius * (.86 + .08 * Math.sin(angle * 3 + phase) + .06 * Math.sin(angle * 7 - phase));
    return x * x + z * z <= edge * edge;
  }

  private record SculkSurface(Location ground, org.bukkit.block.data.BlockData expected) {}

  private static final class SculkRun {
    final Location origin;
    final double radius;
    final long seed;
    final Map<Long, SculkSurface> surfaces = new LinkedHashMap<>();
    final Set<Long> excluded = new HashSet<>();
    final Set<Location> clearedPlants = new HashSet<>();

    SculkRun(Location origin, double radius, long seed) {
      this.origin = origin.clone();
      this.radius = radius;
      this.seed = seed;
    }

    boolean current(long key) {
      SculkSurface surface = surfaces.get(key);
      if (surface == null || excluded.contains(key)) return false;
      Location ground = surface.ground();
      if (!loaded(ground.getWorld(), ground.getBlockX(), ground.getBlockY(), ground.getBlockZ()))
        return false;
      if (!ground.getBlock().getBlockData().equals(surface.expected())) {
        excluded.add(key);
        return false;
      }
      return true;
    }
  }

  void sculk(Location origin, double radius, double power) {
    sculk(origin, radius, java.util.concurrent.ThreadLocalRandom.current().nextLong());
  }

  void sculk(Location origin, double radius, long seed) {
    var run = new SculkRun(origin, radius, seed);
    int extent = (int) Math.ceil(radius);
    for (int x = -extent; x <= extent; x++)
      for (int z = -extent; z <= extent; z++) {
        if (!inside(x, z, radius, seed)) continue;
        int cx = origin.getBlockX() + x, cz = origin.getBlockZ() + z;
        jobs.add(new Job(MythicType.SCULK, () -> collectSculkSurface(run, cx, cz)));
      }
    jobs.add(
        new Job(
            MythicType.SCULK, () -> queueSculkPatches(run, sculkCells(run, 4, 0).iterator(), 0)));
  }

  private static void collectSculkSurface(SculkRun run, int x, int z) {
    Location surface = sculkSurface(run.origin, x, z);
    if (surface != null) {
      Location ground = surface.clone().add(0, -1, 0);
      run.surfaces.put(
          columnKey(x, z), new SculkSurface(ground, ground.getBlock().getBlockData().clone()));
    }
  }

  static Location sculkSurface(Location origin, int x, int z) {
    World world = origin.getWorld();
    if (!world.isChunkLoaded(x >> 4, z >> 4)) return null;
    for (int distance = 0; distance <= 24; distance++) {
      for (int direction : distance == 0 ? new int[] {1} : new int[] {1, -1}) {
        int y = origin.getBlockY() - 1 + distance * direction;
        if (!loaded(world, x, y, z) || !loaded(world, x, y + 1, z)) continue;
        Block ground = world.getBlockAt(x, y, z), above = world.getBlockAt(x, y + 1, z);
        Material top = above.getType();
        if (!ground.getType().isSolid()
            || !natural(ground)
            || Tag.LOGS.isTagged(ground.getType())
            || Tag.LEAVES.isTagged(ground.getType())
            || above.isLiquid()) continue;
        boolean open =
            top.isAir()
                || top == Material.SCULK_VEIN
                || top == Material.SCULK_SENSOR
                || top == Material.SCULK_CATALYST
                || top == Material.SCULK_SHRIEKER
                || sculkPlant(above);
        if (open) return new Location(world, x, y + 1, z);
      }
    }
    return null;
  }

  static List<Location> sculkPlan(Location origin, double radius, long seed) {
    var run = new SculkRun(origin, radius, seed);
    int extent = (int) Math.ceil(radius);
    for (int x = -extent; x <= extent; x++)
      for (int z = -extent; z <= extent; z++)
        if (inside(x, z, radius, seed))
          collectSculkSurface(run, origin.getBlockX() + x, origin.getBlockZ() + z);
    return sculkCells(run, 4, 0);
  }

  private static List<Location> sculkCells(SculkRun run, int size, int pass) {
    Map<Long, List<Location>> cells = new LinkedHashMap<>();
    for (var entry : run.surfaces.entrySet()) {
      if (!run.current(entry.getKey())) continue;
      Location ground = entry.getValue().ground();
      if (ground.getBlock().getType() == Material.SCULK) continue;
      Location surface = sculkSurface(run.origin, ground.getBlockX(), ground.getBlockZ());
      if (surface == null || !surface.clone().add(0, -1, 0).equals(ground)) {
        run.excluded.add(entry.getKey());
        continue;
      }
      long cell =
          columnKey(
              Math.floorDiv(ground.getBlockX() - run.origin.getBlockX(), size),
              Math.floorDiv(ground.getBlockZ() - run.origin.getBlockZ(), size));
      cells.computeIfAbsent(cell, k -> new ArrayList<>()).add(surface);
    }
    var random = new Random(run.seed ^ ((long) pass * 0x9e3779b97f4a7c15L));
    List<Location> patches = new ArrayList<>();
    for (var cell : cells.values()) patches.add(cell.get(random.nextInt(cell.size())));
    patches.sort(
        java.util.Comparator.comparingDouble(
                (Location p) ->
                    Math.hypot(
                        p.getBlockX() - run.origin.getBlockX(),
                        p.getBlockZ() - run.origin.getBlockZ()))
            .thenComparingInt(Location::getBlockX)
            .thenComparingInt(Location::getBlockZ));
    return patches;
  }

  private void queueSculkPatches(SculkRun run, Iterator<Location> patches, int pass) {
    if (!patches.hasNext()) {
      if (pass < 2)
        jobs.add(
            new Job(
                MythicType.SCULK,
                () -> queueSculkPatches(run, sculkCells(run, 3, pass + 1).iterator(), pass + 1)));
      else queueVeinCleanup(run.origin, run.radius);
      return;
    }
    Location patch = patches.next().clone();
    long patchSeed =
        run.seed
            ^ ((long) patch.getBlockX() * 341873128712L)
            ^ ((long) patch.getBlockZ() * 132897987541L)
            ^ ((long) pass * 0x9e3779b97f4a7c15L);
    queuePatch(run, patch, patchSeed, () -> queueSculkPatches(run, patches, pass));
  }

  record GardenBand(
      List<Location> columns, List<Location> moss, List<Location> trees, List<Location> flowers) {}

  static long columnKey(int x, int z) {
    return ((long) x << 32) | (z & 0xffffffffL);
  }

  // The same seeded plan drives all phases: no feature can race a later band's conversion.
  static List<GardenBand> gardenPlan(Location origin, int radius, long seed, int density) {
    var random = new Random(seed);
    var columns = new ArrayList<Location>();
    var bands = new ArrayList<GardenBand>();
    for (int i = 0; i <= radius / 4; i++)
      bands.add(
          new GardenBand(
              new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>()));
    for (int x = -radius; x <= radius; x++)
      for (int z = -radius; z <= radius; z++) {
        if (!inside(x, z, radius, seed)) continue;
        Location column = origin.clone().add(x, 0, z);
        if (!origin.getWorld().isChunkLoaded(column.getBlockX() >> 4, column.getBlockZ() >> 4))
          continue;
        columns.add(column);
        bands.get(gardenBand(origin, column)).columns.add(column);
      }
    for (var band : bands) Collections.shuffle(band.columns, random);
    Collections.shuffle(columns, random);
    int trees = Math.min(columns.size(), (int) Math.round(columns.size() * density / 256.0));
    for (int i = 0; i < trees; i++) {
      Location column = columns.get(i);
      bands.get(gardenBand(origin, column)).trees.add(column);
    }
    // Random, separated patch centers give coverage without a visible grid or tight clusters.
    var moss = new ArrayList<Location>();
    var mossCells = new HashMap<Long, List<Location>>();
    int patches = (columns.size() + 63) / 64;
    if (!columns.isEmpty()) {
      Location center =
          Collections.min(columns, java.util.Comparator.comparingDouble(origin::distanceSquared));
      moss.add(center);
      mossCells
          .computeIfAbsent(
              columnKey(Math.floorDiv(center.getBlockX(), 4), Math.floorDiv(center.getBlockZ(), 4)),
              k -> new ArrayList<>())
          .add(center);
    }
    for (Location column : columns) {
      if (moss.size() >= patches) break;
      int cx = Math.floorDiv(column.getBlockX(), 4), cz = Math.floorDiv(column.getBlockZ(), 4);
      boolean nearby = false;
      for (int dx = -1; dx <= 1 && !nearby; dx++)
        for (int dz = -1; dz <= 1 && !nearby; dz++)
          for (Location center : mossCells.getOrDefault(columnKey(cx + dx, cz + dz), List.of()))
            if (center.distanceSquared(column) < 16) {
              nearby = true;
              break;
            }
      if (!nearby) {
        moss.add(column);
        mossCells.computeIfAbsent(columnKey(cx, cz), k -> new ArrayList<>()).add(column);
      }
    }
    for (Location column : moss) bands.get(gardenBand(origin, column)).moss.add(column);
    var flowers = new Random(seed ^ 0x657965626c6f7373L);
    for (var band : bands)
      for (Location column : band.columns) if (flowers.nextInt(64) == 0) band.flowers.add(column);
    return bands;
  }

  private static int gardenBand(Location origin, Location column) {
    return (int)
        (Math.hypot(
                column.getBlockX() - origin.getBlockX(), column.getBlockZ() - origin.getBlockZ())
            / 4);
  }

  void garden(Location origin, int radius) {
    long seed = java.util.concurrent.ThreadLocalRandom.current().nextLong();
    var bands =
        gardenPlan(origin, radius, seed, plugin.settings.integer(MythicType.DIAL, "tree-density"));
    queueGardenBand(origin.clone(), radius, seed, bands, 0);
  }

  private void queueGardenBand(
      Location origin, int radius, long seed, List<GardenBand> bands, int index) {
    if (index >= bands.size()) return;
    var band = bands.get(index);
    for (Location column : band.columns)
      jobs.add(new Job(MythicType.DIAL, () -> convertGardenColumn(origin, column)));
    queueGardenFeatures(
        "minecraft:pale_moss_patch",
        origin,
        radius,
        seed,
        band.moss.iterator(),
        () ->
            queueGardenFeatures(
                "minecraft:pale_garden_vegetation",
                origin,
                radius,
                seed,
                band.trees.iterator(),
                () -> {
                  for (Location column : band.flowers)
                    jobs.add(new Job(MythicType.DIAL, () -> plantEyeblossom(origin, column)));
                  queueGardenBand(origin, radius, seed, bands, index + 1);
                }));
  }

  private void plantEyeblossom(Location origin, Location column) {
    World world = origin.getWorld();
    int x = column.getBlockX(), z = column.getBlockZ();
    if (!world.isChunkLoaded(x >> 4, z >> 4)) return;
    int y = surface(world, x, z, world.getHighestBlockYAt(x, z) + 1);
    if (!loaded(world, x, y, z) || y <= world.getMinHeight()) return;
    Block ground = world.getBlockAt(x, y - 1, z), target = world.getBlockAt(x, y, z);
    Material current = target.getType();
    if (!Tag.SUPPORTS_VEGETATION.isTagged(ground.getType())
        || !(current.isAir()
            || current == Material.SHORT_GRASS
            || current == Material.PALE_MOSS_CARPET)) return;
    boolean night = world.getTime() >= 13000 && world.getTime() < 23000;
    spread(
        origin.getBlock(), target, night ? Material.OPEN_EYEBLOSSOM : Material.CLOSED_EYEBLOSSOM);
  }

  private void convertGardenColumn(Location origin, Location column) {
    World world = origin.getWorld();
    int x = column.getBlockX(), z = column.getBlockZ();
    if (!world.isChunkLoaded(x >> 4, z >> 4)) return;
    int sy = surface(world, x, z, world.getHighestBlockYAt(x, z) + 1) - 1;
    if (sy < world.getMinHeight() || !natural(world.getBlockAt(x, sy, z))) return;
    for (int y = Math.max(world.getMinHeight(), sy - 32);
        y <= Math.min(world.getMaxHeight() - 1, sy + 32);
        y += 4) world.setBiome(x, y, z, Biome.PALE_GARDEN);
    for (int y = Math.max(world.getMinHeight(), sy - 12);
        y < Math.min(world.getMaxHeight(), sy + 16);
        y++) {
      Block block = world.getBlockAt(x, y, z);
      if (Tag.LOGS.isTagged(block.getType()) && block.getType() != Material.PALE_OAK_LOG) {
        var data = (org.bukkit.block.data.Orientable) Material.PALE_OAK_LOG.createBlockData();
        if (block.getBlockData() instanceof org.bukkit.block.data.Orientable old)
          data.setAxis(old.getAxis());
        spread(origin.getBlock(), block, data);
      } else if (Tag.LEAVES.isTagged(block.getType())
          && block.getType() != Material.PALE_OAK_LEAVES) {
        var data = (org.bukkit.block.data.type.Leaves) Material.PALE_OAK_LEAVES.createBlockData();
        if (block.getBlockData() instanceof org.bukkit.block.data.type.Leaves old) {
          data.setDistance(old.getDistance());
          data.setPersistent(old.isPersistent());
          data.setWaterlogged(old.isWaterlogged());
        }
        spread(origin.getBlock(), block, data);
      }
    }
  }

  private void queueGardenFeatures(
      String key,
      Location origin,
      int radius,
      long seed,
      Iterator<Location> patches,
      Runnable finished) {
    jobs.add(
        new Job(
            MythicType.DIAL,
            () -> {
              if (!patches.hasNext()) {
                finished.run();
                return;
              }
              Location patch = patches.next().clone();
              World world = origin.getWorld();
              if (world.isChunkLoaded(patch.getBlockX() >> 4, patch.getBlockZ() >> 4)) {
                patch.setY(
                    surface(
                        world,
                        patch.getBlockX(),
                        patch.getBlockZ(),
                        world.getHighestBlockYAt(patch.getBlockX(), patch.getBlockZ()) + 1));
                long patchSeed =
                    seed
                        ^ ((long) patch.getBlockX() * 341873128712L)
                        ^ ((long) patch.getBlockZ() * 132897987541L)
                        ^ key.hashCode();
                boolean tree = key.equals("minecraft:pale_garden_vegetation");
                var changes = plugin.nativeBridge.feature(key, patch, tree ? 16 : 7, patchSeed);
                boolean complete =
                    !tree
                        || changes.entrySet().stream()
                            .noneMatch(
                                entry ->
                                    (Tag.LOGS.isTagged(entry.getValue().getMaterial())
                                            || Tag.LEAVES.isTagged(entry.getValue().getMaterial()))
                                        && !gardenLocation(origin, entry.getKey(), radius, seed));
                if (complete) {
                  for (var entry : changes.entrySet()) {
                    Location location = entry.getKey().clone();
                    if (!gardenLocation(origin, location, radius, seed)) continue;
                    var expected = location.getBlock().getBlockData().clone();
                    var data = entry.getValue().clone();
                    jobs.add(
                        new Job(
                            MythicType.DIAL,
                            () -> {
                              if (loaded(
                                      world,
                                      location.getBlockX(),
                                      location.getBlockY(),
                                      location.getBlockZ())
                                  && location.getBlock().getBlockData().equals(expected))
                                placeFeature(MythicType.DIAL, origin, location, data);
                            }));
                  }
                }
              }
              // All this feature's writes commit before the next feature is staged.
              queueGardenFeatures(key, origin, radius, seed, patches, finished);
            }));
  }

  private static boolean gardenLocation(Location origin, Location location, int radius, long seed) {
    return loaded(
            location.getWorld(), location.getBlockX(), location.getBlockY(), location.getBlockZ())
        && inside(
            location.getBlockX() - origin.getBlockX(),
            location.getBlockZ() - origin.getBlockZ(),
            radius,
            seed);
  }

  private void queuePatch(SculkRun run, Location patch, long patchSeed, Runnable finished) {
    jobs.add(
        new Job(
            MythicType.SCULK,
            () -> {
              World world = run.origin.getWorld();
              long center = columnKey(patch.getBlockX(), patch.getBlockZ());
              Location surface =
                  run.current(center)
                      ? sculkSurface(run.origin, patch.getBlockX(), patch.getBlockZ())
                      : null;
              if (surface == null) {
                finished.run();
                return;
              }
              for (var entry :
                  plugin
                      .nativeBridge
                      .feature(
                          "minecraft:sculk_patch_deep_dark",
                          surface,
                          Math.min(run.radius, 7),
                          patchSeed)
                      .entrySet()) {
                Location location = entry.getKey().clone();
                var data = entry.getValue().clone();
                long column = columnKey(location.getBlockX(), location.getBlockZ());
                if (!inside(
                        location.getBlockX() - run.origin.getBlockX(),
                        location.getBlockZ() - run.origin.getBlockZ(),
                        run.radius,
                        run.seed)
                    || !loaded(
                        world, location.getBlockX(), location.getBlockY(), location.getBlockZ())
                    || run.excluded.contains(column)) continue;
                var expected = location.getBlock().getBlockData().clone();
                Runnable apply =
                    () -> {
                      if (!loaded(
                          world, location.getBlockX(), location.getBlockY(), location.getBlockZ()))
                        return;
                      if (!location.getBlock().getBlockData().equals(expected)
                          && !(run.clearedPlants.contains(location)
                              && location.getBlock().getType().isAir())) {
                        run.excluded.add(column);
                        return;
                      }
                      if (run.surfaces.containsKey(column) && !run.current(column)) return;
                      if (!placeFeature(
                          MythicType.SCULK, run.origin, location, data, run.clearedPlants)) {
                        run.excluded.add(column);
                        return;
                      }
                      SculkSurface previous = run.surfaces.get(column);
                      if (previous != null && previous.ground().equals(location))
                        run.surfaces.put(
                            column,
                            new SculkSurface(location, location.getBlock().getBlockData().clone()));
                    };
                if (data.getMaterial() == Material.SCULK_VEIN)
                  jobs.add(
                      new Job(MythicType.SCULK, () -> jobs.add(new Job(MythicType.SCULK, apply))));
                else jobs.add(new Job(MythicType.SCULK, apply));
              }
              jobs.add(
                  new Job(MythicType.SCULK, () -> jobs.add(new Job(MythicType.SCULK, finished))));
            }));
  }

  boolean sculkDecorationAllowed(Location candidate, Material material) {
    boolean sensor =
        material == Material.SCULK_SENSOR || material == Material.CALIBRATED_SCULK_SENSOR;
    if (!sensor && material != Material.SCULK_SHRIEKER) return true;
    double spacing =
        plugin.settings.value(MythicType.SCULK, sensor ? "sensor-spacing" : "shrieker-spacing");
    if (spacing <= 0) return true;
    World world = candidate.getWorld();
    int reach = (int) Math.ceil(spacing);
    for (int cx = (candidate.getBlockX() - reach) >> 4;
        cx <= (candidate.getBlockX() + reach) >> 4;
        cx++)
      for (int cz = (candidate.getBlockZ() - reach) >> 4;
          cz <= (candidate.getBlockZ() + reach) >> 4;
          cz++) {
        if (!world.isChunkLoaded(cx, cz)) continue;
        for (var state : world.getChunkAt(cx, cz).getTileEntities()) {
          Material existing = state.getType();
          boolean same =
              sensor
                  ? existing == Material.SCULK_SENSOR
                      || existing == Material.CALIBRATED_SCULK_SENSOR
                  : existing == Material.SCULK_SHRIEKER;
          if (same
              && !state.getLocation().equals(candidate)
              && state.getLocation().distanceSquared(candidate) < spacing * spacing) return false;
        }
      }
    return true;
  }

  private boolean placeFeature(
      MythicType type, Location origin, Location location, org.bukkit.block.data.BlockData data) {
    return placeFeature(type, origin, location, data, null);
  }

  private boolean placeFeature(
      MythicType type,
      Location origin,
      Location location,
      org.bukkit.block.data.BlockData data,
      Set<Location> clearedPlants) {
    World world = location.getWorld();
    if (!loaded(world, location.getBlockX(), location.getBlockY(), location.getBlockZ())
        || !(convertible(location.getBlock())
            || type == MythicType.DIAL && treePlant(location.getBlock())
            || type == MythicType.SCULK && sculkPlant(location.getBlock()))) return false;
    // A skipped decoration is successful for repair bookkeeping; its ground remains eligible.
    if (type == MythicType.SCULK && !sculkDecorationAllowed(location, data.getMaterial()))
      return true;
    if (type == MythicType.DIAL
        && paleMoss(data.getMaterial())
        && Tag.LOGS.isTagged(location.getBlock().getType())) return false;
    if (data.getMaterial() == Material.SCULK_VEIN) {
      data = supportedVein(location.getBlock(), data);
      if (data == null) {
        if (location.getBlock().getType() == Material.SCULK_VEIN)
          spread(origin.getBlock(), location.getBlock(), Material.AIR);
        return true;
      }
    }
    // A protected upper plant half must not be left unsupported by replacing its lower half.
    if (type == MythicType.DIAL
        && treePlant(location.getBlock())
        && location.getBlock().getBlockData() instanceof org.bukkit.block.data.Bisected plant
        && plant.getHalf() == org.bukkit.block.data.Bisected.Half.BOTTOM) {
      var above = location.clone().add(0, 1, 0);
      if (!loaded(world, above.getBlockX(), above.getBlockY(), above.getBlockZ())) return false;
      if (above.getBlock().getType() == location.getBlock().getType()
          && above.getBlock().getBlockData() instanceof org.bukkit.block.data.Bisected top
          && top.getHalf() == org.bukkit.block.data.Bisected.Half.TOP) return false;
    }
    if (type == MythicType.SCULK
        && data instanceof org.bukkit.block.data.type.SculkShrieker shrieker)
      shrieker.setCanSummon(plugin.settings.on(MythicType.SCULK, "wardens"));
    boolean applied = spread(origin.getBlock(), location.getBlock(), data, clearedPlants);
    if (applied)
      for (int dy = -4; dy <= 8; dy += 4)
        if (loaded(world, location.getBlockX(), location.getBlockY() + dy, location.getBlockZ()))
          world.setBiome(
              location.getBlockX(),
              location.getBlockY() + dy,
              location.getBlockZ(),
              type == MythicType.SCULK ? Biome.DEEP_DARK : Biome.PALE_GARDEN);
    return applied;
  }

  static boolean paleMoss(Material material) {
    return material == Material.PALE_MOSS_BLOCK
        || material == Material.PALE_MOSS_CARPET
        || material == Material.PALE_HANGING_MOSS;
  }

  private org.bukkit.block.data.BlockData supportedVein(
      Block target, org.bukkit.block.data.BlockData data) {
    var vein = (org.bukkit.block.data.MultipleFacing) data.clone();
    for (var face : new HashSet<>(vein.getFaces()))
      if (!plugin.nativeBridge.veinSupport(target, face)) vein.setFace(face, false);
    return vein.getFaces().isEmpty() ? null : vein;
  }

  private void queueVeinCleanup(Location origin, double radius) {
    int extent = (int) Math.ceil(radius);
    World world = origin.getWorld();
    for (int dx = -extent; dx <= extent; dx++)
      for (int dz = -extent; dz <= extent; dz++) {
        if (dx * dx + dz * dz > radius * radius) continue;
        int x = origin.getBlockX() + dx, z = origin.getBlockZ() + dz;
        if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
        jobs.add(
            new Job(
                MythicType.SCULK,
                () -> {
                  if (!world.isChunkLoaded(x >> 4, z >> 4)) return;
                  for (int y = Math.max(world.getMinHeight(), origin.getBlockY() - 40);
                      y <= Math.min(world.getMaxHeight() - 1, origin.getBlockY() + 16);
                      y++) {
                    Block block = world.getBlockAt(x, y, z);
                    if (block.getType() != Material.SCULK_VEIN) continue;
                    var original = block.getBlockData();
                    var supported = supportedVein(block, original);
                    if (supported == null) spread(origin.getBlock(), block, Material.AIR);
                    else if (!supported.equals(original))
                      spread(origin.getBlock(), block, supported);
                  }
                }));
      }
  }

  private static int surface(World world, int x, int z, int start) {
    // Reads are below y, so maxHeight itself is safe when the ground reaches the ceiling.
    int y = Math.min(world.getMaxHeight(), Math.max(world.getMinHeight() + 1, start));
    for (int n = 0; n < 24 && y > world.getMinHeight() + 1; n++) {
      Block below = world.getBlockAt(x, y - 1, z);
      if (below.getType().isSolid()
          && !Tag.LOGS.isTagged(below.getType())
          && !Tag.LEAVES.isTagged(below.getType())
          && !treePlant(below)) break;
      y--;
    }
    return y;
  }

  private static boolean loaded(World world, int x, int y, int z) {
    return y >= world.getMinHeight()
        && y < world.getMaxHeight()
        && world.isChunkLoaded(x >> 4, z >> 4);
  }

  void purge(MythicType type) {
    jobs.removeIf(job -> job.type == type);
  }

  private void spread(Block source, Block target, Material material) {
    spread(source, target, material.createBlockData());
  }

  private boolean spread(Block source, Block target, org.bukkit.block.data.BlockData data) {
    return spread(source, target, data, null);
  }

  private boolean spread(
      Block source,
      Block target,
      org.bukkit.block.data.BlockData data,
      Set<Location> clearedPlants) {
    var original = target.getBlockData().clone();
    var state = target.getState();
    state.setBlockData(data);
    var event = new BlockSpreadEvent(target, source, state);
    List<BlockSpreadEvent> plants = new ArrayList<>();
    Map<Block, org.bukkit.block.data.BlockData> originals = new LinkedHashMap<>();
    boolean tallPlantReplacement =
        sculkPlant(target)
            && target.getBlockData() instanceof org.bukkit.block.data.Bisected plant
            && plant.getHalf() == org.bukkit.block.data.Bisected.Half.BOTTOM;
    if (data.getMaterial() == Material.SCULK || tallPlantReplacement) {
      int height = data.getMaterial() == Material.SCULK ? 2 : 1;
      for (int dy = 1; dy <= height; dy++) {
        if (!loaded(target.getWorld(), target.getX(), target.getY() + dy, target.getZ())) break;
        Block plant = target.getRelative(0, dy, 0);
        if (!sculkPlant(plant)) break;
        originals.put(plant, plant.getBlockData().clone());
        var clean = plant.getState();
        clean.setType(Material.AIR);
        plants.add(new BlockSpreadEvent(plant, source, clean));
      }
    }
    plugin.getServer().getPluginManager().callEvent(event);
    if (event.isCancelled()) return false;
    for (var plant : plants) {
      plugin.getServer().getPluginManager().callEvent(plant);
      if (plant.isCancelled() || !plant.getNewState().getType().isAir()) return false;
    }
    if (!plants.isEmpty()
        && (!event.getNewState().getBlockData().equals(data)
            || !target.getBlockData().equals(original)
            || originals.entrySet().stream()
                .anyMatch(e -> !e.getKey().getBlockData().equals(e.getValue())))) return false;
    if (!event.getNewState().update(true, false)) return false;
    for (var plant : plants) {
      plant.getNewState().update(true, false);
      if (clearedPlants != null) clearedPlants.add(plant.getBlock().getLocation());
    }
    if (clearedPlants != null) clearedPlants.remove(target.getLocation());
    return target.getBlockData().equals(data);
  }

  void tick() {
    long started = System.nanoTime();
    while (!jobs.isEmpty() && System.nanoTime() - started < 2_000_000)
      jobs.removeFirst().task.run();
  }
}
