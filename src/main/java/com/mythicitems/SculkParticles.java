package com.mythicitems;

import java.util.*;
import org.bukkit.*;

/** Volume and boundary preview followed by a short outward-moving sonic wave. */
final class SculkParticles {
  private final Settings settings;
  private final List<Wave> waves = new ArrayList<>();
  private static final int WAVE_TICKS = 8;

  private static final class Wave {
    final Location origin;
    final double radius;
    final int rays;
    int step;

    Wave(Location origin, double radius, int rays) {
      this.origin = origin.clone();
      this.radius = radius;
      this.rays = rays;
    }
  }

  SculkParticles(Settings settings) {
    this.settings = settings;
  }

  void windup(Location origin) {
    for (int i = 0; i < 8; i++) {
      double angle = i * Math.PI / 4;
      Location point = origin.clone().add(.8 * Math.cos(angle), .9, .8 * Math.sin(angle));
      origin.getWorld().spawnParticle(Particle.SCULK_CHARGE_POP, point, 1, 0, 0, 0, 0);
    }
  }

  void charge(Location origin, double radius) {
    var random = java.util.concurrent.ThreadLocalRandom.current();
    int count = settings.integer(MythicType.SCULK, "charge-particles");
    int boundary = count / 2;
    double phase = random.nextDouble(Math.PI * 2);
    for (int i = 0; i < count; i++) {
      double y = random.nextDouble(-1, 1), angle = random.nextDouble(Math.PI * 2);
      double distance = Math.cbrt(random.nextDouble()) * radius, horizontal = Math.sqrt(1 - y * y);
      Location point =
          origin
              .clone()
              .add(
                  Math.cos(angle) * horizontal * distance,
                  y * distance,
                  Math.sin(angle) * horizontal * distance);
      if (i < boundary) {
        double edgeAngle = phase + i * Math.PI * 2 / boundary;
        point = origin.clone().add(Math.cos(edgeAngle) * radius, 0, Math.sin(edgeAngle) * radius);
      }
      if (visible(point) && !point.getBlock().getType().isSolid())
        point.getWorld().spawnParticle(Particle.SCULK_SOUL, point, 1, 0, 0, 0, 0);
    }
  }

  void explosion(Location origin, double radius) {
    origin.getWorld().spawnParticle(Particle.SONIC_BOOM, origin, 1, 0, 0, 0, 0);
    var random = java.util.concurrent.ThreadLocalRandom.current();
    for (int i = 0; i < settings.integer(MythicType.SCULK, "blast-pops"); i++) {
      double y = random.nextDouble(-1, 1), angle = random.nextDouble(Math.PI * 2);
      double distance = Math.cbrt(random.nextDouble()) * radius, horizontal = Math.sqrt(1 - y * y);
      Location point =
          origin
              .clone()
              .add(
                  Math.cos(angle) * horizontal * distance,
                  y * distance,
                  Math.sin(angle) * horizontal * distance);
      if (visible(point) && !point.getBlock().getType().isSolid())
        point.getWorld().spawnParticle(Particle.SCULK_CHARGE_POP, point, 1, 0, 0, 0, .04);
    }
    int rays = settings.integer(MythicType.SCULK, "blast-rays");
    if (radius > 0 && rays > 0) waves.add(new Wave(origin, radius, rays));
  }

  void tick() {
    for (var iterator = waves.iterator(); iterator.hasNext(); ) {
      Wave wave = iterator.next();
      double distance = wave.radius * (++wave.step) / (double) WAVE_TICKS;
      for (int i = 0; i < wave.rays; i++) {
        double y = 1 - 2 * (i + .5) / wave.rays,
            horizontal = Math.sqrt(1 - y * y),
            angle = i * 2.399963229728653;
        Location point =
            wave.origin
                .clone()
                .add(
                    Math.cos(angle) * horizontal * distance,
                    y * distance,
                    Math.sin(angle) * horizontal * distance);
        if (visible(point))
          point.getWorld().spawnParticle(Particle.SONIC_BOOM, point, 1, 0, 0, 0, 0);
      }
      if (wave.step >= WAVE_TICKS) iterator.remove();
    }
  }

  void clear() {
    waves.clear();
  }

  private static boolean visible(Location point) {
    World world = point.getWorld();
    return point.getY() >= world.getMinHeight()
        && point.getY() < world.getMaxHeight()
        && world.isChunkLoaded(point.getBlockX() >> 4, point.getBlockZ() >> 4);
  }
}
