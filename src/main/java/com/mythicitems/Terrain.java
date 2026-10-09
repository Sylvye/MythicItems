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

  void sculk(Location origin, double radius, double power) {
    long seed = java.util.concurrent.ThreadLocalRandom.current().nextLong();
    queueSculkPatches(origin.clone(), radius, seed, sculkPlan(origin, radius, seed).iterator());
  }

  static List<Location> sculkPlan(Location origin, double radius, long seed) {
    return gardenPlan(origin, (int) Math.ceil(radius), seed, 0).stream()
        .flatMap(band -> band.moss().stream())
        .filter(
            p ->
                inside(
                    p.getBlockX() - origin.getBlockX(),
                    p.getBlockZ() - origin.getBlockZ(),
                    radius,
                    seed))
        .toList();
  }

  private void queueSculkPatches(
      Location origin, double radius, long seed, Iterator<Location> patches) {
    if (!patches.hasNext()) {
      queueVeinCleanup(origin, radius);
      return;
    }
    Location patch = patches.next().clone();
    long patchSeed =
        seed
            ^ ((long) patch.getBlockX() * 341873128712L)
            ^ ((long) patch.getBlockZ() * 132897987541L);
    queuePatch(
        MythicType.SCULK,
        "minecraft:sculk_patch_deep_dark",
        origin,
        radius,
        seed,
        patch,
        patchSeed,
        () -> queueSculkPatches(origin, radius, seed, patches));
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

  private void queuePatch(
      MythicType type,
      String key,
      Location origin,
      double radius,
      long seed,
      Location patch,
      long patchSeed,
      Runnable finished) {
    jobs.add(
        new Job(
            type,
            () -> {
              World world = origin.getWorld();
              if (!world.isChunkLoaded(patch.getBlockX() >> 4, patch.getBlockZ() >> 4)) {
                finished.run();
                return;
              }
              patch.setY(
                  surface(
                      world,
                      patch.getBlockX(),
                      patch.getBlockZ(),
                      type == MythicType.SCULK
                          ? origin.getBlockY()
                          : world.getHighestBlockYAt(patch.getBlockX(), patch.getBlockZ()) + 1));
              for (var entry :
                  plugin
                      .nativeBridge
                      .feature(key, patch, Math.min(radius, 7), patchSeed)
                      .entrySet()) {
                Location location = entry.getKey();
                var data = entry.getValue().clone();
                if (!inside(
                    location.getBlockX() - origin.getBlockX(),
                    location.getBlockZ() - origin.getBlockZ(),
                    radius,
                    seed)) continue;
                var expected = location.getBlock().getBlockData().clone();
                Runnable apply =
                    () -> {
                      if (loaded(
                              world,
                              location.getBlockX(),
                              location.getBlockY(),
                              location.getBlockZ())
                          && location.getBlock().getBlockData().equals(expected))
                        placeFeature(type, origin, location, data);
                    };
                if (data.getMaterial() == Material.SCULK_VEIN)
                  // Veins must see committed terrain, never the staging boundary's fake bedrock.
                  jobs.add(new Job(type, () -> jobs.add(new Job(type, apply))));
                else jobs.add(new Job(type, apply));
              }
              // The continuation runs after both terrain writes and deferred vein writes.
              jobs.add(new Job(type, () -> jobs.add(new Job(type, finished))));
            }));
  }

  private void placeFeature(
      MythicType type, Location origin, Location location, org.bukkit.block.data.BlockData data) {
    World world = location.getWorld();
    if (!loaded(world, location.getBlockX(), location.getBlockY(), location.getBlockZ())
        || !(convertible(location.getBlock())
            || type == MythicType.DIAL && treePlant(location.getBlock()))) return;
    if (type == MythicType.DIAL
        && paleMoss(data.getMaterial())
        && Tag.LOGS.isTagged(location.getBlock().getType())) return;
    if (data.getMaterial() == Material.SCULK_VEIN) {
      data = supportedVein(location.getBlock(), data);
      if (data == null) {
        if (location.getBlock().getType() == Material.SCULK_VEIN)
          spread(origin.getBlock(), location.getBlock(), Material.AIR);
        return;
      }
    }
    // A protected upper plant half must not be left unsupported by replacing its lower half.
    if (type == MythicType.DIAL
        && treePlant(location.getBlock())
        && location.getBlock().getBlockData() instanceof org.bukkit.block.data.Bisected plant
        && plant.getHalf() == org.bukkit.block.data.Bisected.Half.BOTTOM) {
      var above = location.clone().add(0, 1, 0);
      if (!loaded(world, above.getBlockX(), above.getBlockY(), above.getBlockZ())) return;
      if (above.getBlock().getType() == location.getBlock().getType()
          && above.getBlock().getBlockData() instanceof org.bukkit.block.data.Bisected top
          && top.getHalf() == org.bukkit.block.data.Bisected.Half.TOP) return;
    }
    if (type == MythicType.SCULK
        && data instanceof org.bukkit.block.data.type.SculkShrieker shrieker)
      shrieker.setCanSummon(plugin.settings.on(MythicType.SCULK, "wardens"));
    spread(origin.getBlock(), location.getBlock(), data);
    if (location.getBlock().getBlockData().equals(data))
      for (int dy = -4; dy <= 8; dy += 4)
        if (loaded(world, location.getBlockX(), location.getBlockY() + dy, location.getBlockZ()))
          world.setBiome(
              location.getBlockX(),
              location.getBlockY() + dy,
              location.getBlockZ(),
              type == MythicType.SCULK ? Biome.DEEP_DARK : Biome.PALE_GARDEN);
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

  private void spread(Block source, Block target, org.bukkit.block.data.BlockData data) {
    var state = target.getState();
    state.setBlockData(data);
    var event = new BlockSpreadEvent(target, source, state);
    plugin.getServer().getPluginManager().callEvent(event);
    if (!event.isCancelled()) event.getNewState().update(true, false);
  }

  void tick() {
    long started = System.nanoTime();
    while (!jobs.isEmpty() && System.nanoTime() - started < 2_000_000)
      jobs.removeFirst().task.run();
  }
}
