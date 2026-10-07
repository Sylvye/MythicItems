package com.mythicitems;

import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/** Eye-level targeting with collision checks only at the blink destination. */
final class BlinkPath {
  private static final double EPSILON = 1e-7;

  private BlinkPath() {}

  static Location destination(Location start, Location eyes, BoundingBox player, double range) {
    World world = start.getWorld();
    Vector direction = eyes.getDirection();
    var hit = world.rayTraceBlocks(eyes, direction, range, FluidCollisionMode.NEVER, true);
    double distance = hit == null ? range : eyes.toVector().distance(hit.getHitPosition());
    // Place the feet at the ray target, just outside the struck block.
    Vector offset =
        hit != null && hit.getHitBlockFace() != null
            ? hit.getHitBlockFace().getDirection().multiply(.01)
            : new Vector();
    for (double travel = distance; travel >= .25; travel -= .1) {
      var target = eyes.toVector().add(direction.clone().multiply(travel)).add(offset);
      Location dest =
          new Location(
              world, target.getX(), target.getY(), target.getZ(), start.getYaw(), start.getPitch());
      var body = player.clone().shift(dest.toVector().subtract(start.toVector()));
      if (clear(world, body)) return dest;
    }
    return null;
  }

  private static boolean clear(World world, BoundingBox body) {
    var border = world.getWorldBorder();
    var center = border.getCenter();
    double radius = border.getSize() / 2;
    if (body.getMinX() < center.getX() - radius
        || body.getMaxX() > center.getX() + radius
        || body.getMinZ() < center.getZ() - radius
        || body.getMaxZ() > center.getZ() + radius
        || body.getMinY() < world.getMinHeight()
        || body.getMaxY() > world.getMaxHeight()) return false;
    for (int x = (int) Math.floor(body.getMinX()) - 1; x <= Math.floor(body.getMaxX()) + 1; x++)
      for (int z = (int) Math.floor(body.getMinZ()) - 1; z <= Math.floor(body.getMaxZ()) + 1; z++)
        for (int y = Math.max(world.getMinHeight(), (int) Math.floor(body.getMinY()) - 1);
            y <= Math.min(world.getMaxHeight() - 1, (int) Math.floor(body.getMaxY()));
            y++) {
          var block = world.getBlockAt(x, y, z);
          for (var shape : block.getCollisionShape().getBoundingBoxes()) {
            var obstacle = shape.clone().shift(x, y, z);
            if (body.getMaxX() > obstacle.getMinX() + EPSILON
                && body.getMinX() < obstacle.getMaxX() - EPSILON
                && body.getMaxY() > obstacle.getMinY() + EPSILON
                && body.getMinY() < obstacle.getMaxY() - EPSILON
                && body.getMaxZ() > obstacle.getMinZ() + EPSILON
                && body.getMinZ() < obstacle.getMaxZ() - EPSILON) return false;
          }
        }
    return true;
  }
}
