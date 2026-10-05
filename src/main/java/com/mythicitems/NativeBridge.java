package com.mythicitems;

import java.util.Map;
import org.bukkit.Location;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;

/** The version-specific adapter is never loaded by API-only test servers. */
interface NativeBridge {
  default boolean veinSupport(org.bukkit.block.Block target, org.bukkit.block.BlockFace face) {
    var adjacent = target.getRelative(face);
    return adjacent.getWorld().isChunkLoaded(adjacent.getX() >> 4, adjacent.getZ() >> 4)
        && adjacent.getType().isOccluding();
  }

  record OfflineCleanup(int items, int files, int failures) {}

  default OfflineCleanup removeOfflineItems(java.util.Set<MythicType> types) {
    return new OfflineCleanup(0, 0, 0);
  }

  default void skullSpeed(
      org.bukkit.entity.WitherSkull skull, org.bukkit.util.Vector direction, double speed) {
    skull.setVelocity(direction.clone().normalize().multiply(speed));
  }

  default void adoptSkull(org.bukkit.entity.WitherSkull skull) {}

  default void tick() {}

  default void beam(Player owner, Location endpoint) {}

  default void endBeam(Player owner) {}

  default void glow(Item item, MythicType type) {
    item.setGlowing(true);
  }

  default Map<Location, BlockData> feature(String key, Location origin, double radius, long seed) {
    return Map.of();
  }

  default void close() {}

  static NativeBridge create(MythicItemsPlugin plugin) {
    for (Class<?> type = plugin.getServer().getClass(); type != null; type = type.getSuperclass())
      if (type.getName().startsWith("org.mockbukkit.")) return new NativeBridge() {};
    try {
      return (NativeBridge)
          Class.forName("com.mythicitems.NativePaper")
              .getDeclaredConstructor(MythicItemsPlugin.class)
              .newInstance(plugin);
    } catch (ReflectiveOperationException ex) {
      throw new IllegalStateException("Native support requires Paper 26.2 build 129", ex);
    }
  }
}
