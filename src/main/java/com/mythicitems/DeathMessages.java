package com.mythicitems;

import java.util.*;
import java.util.function.Supplier;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.potion.PotionEffectType;

/** Attribution belongs to a damage event, never a player's most recently used item. */
final class DeathMessages implements Listener {
  private record Hit(MythicAttack attack, UUID owner) {}
  private record Context(Player owner, LivingEntity target, MythicAttack attack) {}
  private record Infection(UUID owner, long end) {}

  private final MythicItemsPlugin plugin;
  private final Deque<Context> contexts = new ArrayDeque<>();
  private final Deque<Context> effects = new ArrayDeque<>();
  private final Map<EntityDamageEvent, Hit> hits = new WeakHashMap<>();
  private final Map<UUID, Infection> infections = new HashMap<>();

  DeathMessages(MythicItemsPlugin plugin) {
    this.plugin = plugin;
  }

  <T> T during(Player owner, LivingEntity target, MythicAttack attack, Supplier<T> action) {
    contexts.push(new Context(owner, target, attack));
    try {
      return action.get();
    } finally {
      contexts.pop();
    }
  }

  void damage(Player owner, LivingEntity target, MythicAttack attack, Runnable action) {
    during(owner, target, attack, () -> { action.run(); return null; });
  }

  void wither(Player owner, LivingEntity target, Runnable action) {
    effects.push(new Context(owner, target, MythicAttack.INFECTION));
    try {
      action.run();
    } finally {
      effects.pop();
    }
  }

  void mark(EntityDamageEvent event, Player owner, MythicAttack attack) {
    hits.put(event, new Hit(attack, owner.getUniqueId()));
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void effect(EntityPotionEffectEvent event) {
    if (event.getModifiedType() != PotionEffectType.WITHER) return;
    if (event.getOldEffect() != null && event.getNewEffect() != null && !event.isOverride()) return;
    UUID id = event.getEntity().getUniqueId();
    infections.remove(id);
    if (event.getNewEffect() == null) return;
    for (Context context : effects) {
      if (!context.target.equals(event.getEntity())) continue;
      var effect = event.getNewEffect();
      infections.put(id, new Infection(context.owner.getUniqueId(),
          effect.isInfinite() ? Long.MAX_VALUE : plugin.store.gameTick + effect.getDuration()));
      break;
    }
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void damage(EntityDamageEvent event) {
    if (!(event.getEntity() instanceof LivingEntity target) || !plugin.combat.accepted(event)) return;
    for (Context context : contexts) {
      if (context.target.equals(target)
          && event instanceof EntityDamageByEntityEvent hit
          && hit.getDamager().equals(context.owner)) {
        mark(event, context.owner, context.attack);
        return;
      }
    }
    if (event.getCause() == EntityDamageEvent.DamageCause.WITHER) {
      var infection = infections.get(target.getUniqueId());
      if (infection != null) {
        if (infection.end <= plugin.store.gameTick || !target.hasPotionEffect(PotionEffectType.WITHER))
          infections.remove(target.getUniqueId());
        else hits.put(event, new Hit(MythicAttack.INFECTION, infection.owner));
      }
    }
  }

  // Runs after MythicItems' damage modifiers and before Judgment's HIGHEST death handler.
  @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
  public void death(PlayerDeathEvent event) {
    Player victim = event.getEntity();
    var cause = victim.getLastDamageCause();
    var hit = hits.remove(cause);
    infections.remove(victim.getUniqueId());
    if (hit == null || !plugin.combat.accepted(cause)) return;
    Player owner = plugin.getServer().getPlayer(hit.owner);
    if (owner == null) return;
    victim.setKiller(owner);
    if (event.deathMessage() != null)
      event.deathMessage(hit.attack.message(victim.displayName(), owner.displayName()));
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void died(EntityDeathEvent event) {
    if (!(event.getEntity() instanceof Player)) infections.remove(event.getEntity().getUniqueId());
  }

  @EventHandler
  public void quit(PlayerQuitEvent event) {
    UUID id = event.getPlayer().getUniqueId();
    infections.remove(id);
    hits.entrySet().removeIf(e -> e.getKey().getEntity().getUniqueId().equals(id));
  }
}
