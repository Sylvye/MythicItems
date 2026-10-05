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

  static boolean inside(int x, int z, double radius, long seed) {
    double angle = Math.atan2(z, x), phase = (seed & 0xffff) / 65536.0 * Math.PI * 2;
    double edge =
        radius * (.86 + .08 * Math.sin(angle * 3 + phase) + .06 * Math.sin(angle * 7 - phase));
    return x * x + z * z <= edge * edge;
  }

  void sculk(Location origin, double radius, double power) {
    long seed = java.util.concurrent.ThreadLocalRandom.current().nextLong();
    patches(MythicType.SCULK, "minecraft:sculk_patch_deep_dark", origin, radius, seed);
    // Run after patch writes and deferred veins; also repair older floating veins in this area.
    jobs.add(
        new Job(
            MythicType.SCULK,
            () -> jobs.add(new Job(MythicType.SCULK, () -> queueVeinCleanup(origin, radius)))));
  }

  void garden(Location origin, int radius) {
    long seed = java.util.concurrent.ThreadLocalRandom.current().nextLong();
    World world = origin.getWorld();
    for (int x = -radius; x <= radius; x++)
      for (int z = -radius; z <= radius; z++) {
        if (!inside(x, z, radius, seed)) continue;
        int bx = origin.getBlockX() + x, bz = origin.getBlockZ() + z;
        if (!world.isChunkLoaded(bx >> 4, bz >> 4)) continue;
        jobs.add(
            new Job(
                MythicType.DIAL,
                () -> {
                  if (!world.isChunkLoaded(bx >> 4, bz >> 4)) return;
                  int sy = world.getHighestBlockYAt(bx, bz);
                  for (int n = 0; n < 32 && sy > world.getMinHeight(); n++) {
                    var material = world.getBlockAt(bx, sy, bz).getType();
                    if (!Tag.LOGS.isTagged(material)
                        && !Tag.LEAVES.isTagged(material)
                        && material.isSolid()) break;
                    sy--;
                  }
                  Block ground = world.getBlockAt(bx, sy, bz);
                  if (!natural(ground)) return;
                  for (int y = Math.max(world.getMinHeight(), sy - 4);
                      y <= Math.min(world.getMaxHeight() - 1, sy + 8);
                      y += 4) world.setBiome(bx, y, bz, Biome.PALE_GARDEN);
                  for (int y = Math.max(world.getMinHeight(), sy - 12);
                      y < Math.min(world.getMaxHeight(), sy + 16);
                      y++) {
                    Block block = world.getBlockAt(bx, y, bz);
                    if (Tag.LOGS.isTagged(block.getType()))
                      spread(origin.getBlock(), block, Material.PALE_OAK_LOG);
                    else if (Tag.LEAVES.isTagged(block.getType()))
                      spread(origin.getBlock(), block, Material.PALE_OAK_LEAVES);
                  }
                }));
      }
    gardenPatches("minecraft:pale_moss_patch", origin, radius, seed, 8);
    // Moss feature jobs append their block writes. Queue vegetation only after those writes commit,
    // so trees see the native moss substrate rather than the original stone or other ground.
    jobs.add(
        new Job(
            MythicType.DIAL,
            () ->
                jobs.add(
                    new Job(
                        MythicType.DIAL,
                        () ->
                            gardenPatches(
                                "minecraft:pale_garden_vegetation", origin, radius, seed, 16)))));
  }

  private void gardenPatches(String key, Location origin, int radius, long seed, int spacing) {
    for (int x = -radius / spacing * spacing; x <= radius; x += spacing)
      for (int z = -radius / spacing * spacing; z <= radius; z += spacing) {
        if (!inside(x, z, radius, seed)) continue;
        Location patch = origin.clone().add(x, 0, z);
        long patchSeed =
            seed ^ ((long) x * 341873128712L) ^ ((long) z * 132897987541L) ^ key.hashCode();
        queuePatch(MythicType.DIAL, key, origin, radius, seed, patch, patchSeed);
      }
  }

  private void patches(MythicType type, String key, Location origin, double radius, long seed) {
    for (int i = 0; i < 5; i++) {
      double angle = i * 2.399963229728653;
      Location patch =
          origin
              .clone()
              .add(
                  i == 0 ? 0 : Math.cos(angle) * radius * .45,
                  0,
                  i == 0 ? 0 : Math.sin(angle) * radius * .45);
      long patchSeed = seed + i;
      queuePatch(type, key, origin, radius, seed, patch, patchSeed);
    }
  }

  private void queuePatch(
      MythicType type,
      String key,
      Location origin,
      double radius,
      long seed,
      Location patch,
      long patchSeed) {
    jobs.add(
        new Job(
            type,
            () -> {
              World world = origin.getWorld();
              if (!world.isChunkLoaded(patch.getBlockX() >> 4, patch.getBlockZ() >> 4)) return;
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
                Runnable apply = () -> placeFeature(type, origin, location, data);
                if (data.getMaterial() == Material.SCULK_VEIN)
                  // Veins must see committed terrain, never the staging boundary's fake bedrock.
                  jobs.add(new Job(type, () -> jobs.add(new Job(type, apply))));
                else jobs.add(new Job(type, apply));
              }
            }));
  }

  private void placeFeature(
      MythicType type, Location origin, Location location, org.bukkit.block.data.BlockData data) {
    World world = location.getWorld();
    if (!loaded(world, location.getBlockX(), location.getBlockY(), location.getBlockZ())
        || !convertible(location.getBlock())) return;
    if (data.getMaterial() == Material.SCULK_VEIN) {
      data = supportedVein(location.getBlock(), data);
      if (data == null) {
        if (location.getBlock().getType() == Material.SCULK_VEIN)
          spread(origin.getBlock(), location.getBlock(), Material.AIR);
        return;
      }
    }
    if (data instanceof org.bukkit.block.data.type.SculkShrieker shrieker)
      shrieker.setCanSummon(false);
    spread(origin.getBlock(), location.getBlock(), data);
    if (type == MythicType.SCULK && location.getBlock().getBlockData().equals(data))
      for (int dy = -4; dy <= 8; dy += 4)
        if (loaded(world, location.getBlockX(), location.getBlockY() + dy, location.getBlockZ()))
          world.setBiome(
              location.getBlockX(),
              location.getBlockY() + dy,
              location.getBlockZ(),
              Biome.DEEP_DARK);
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
    int y = Math.min(world.getMaxHeight() - 2, Math.max(world.getMinHeight() + 1, start));
    for (int n = 0; n < 24 && y > world.getMinHeight() + 1; n++) {
      Block below = world.getBlockAt(x, y - 1, z);
      if (below.getType().isSolid()
          && !Tag.LOGS.isTagged(below.getType())
          && !Tag.LEAVES.isTagged(below.getType())) break;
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
    for (int n = 0; n < 32 && !jobs.isEmpty() && System.nanoTime() - started < 2_000_000; n++)
      jobs.removeFirst().task.run();
  }
}
