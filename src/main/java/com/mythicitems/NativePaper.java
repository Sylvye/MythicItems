package com.mythicitems;

import io.netty.channel.*;
import java.lang.reflect.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.sensing.PlayerSensor;
import net.minecraft.world.entity.ai.sensing.SensorType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Guardian;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.TeamColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.craftbukkit.entity.CraftCreaking;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Creaking;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;

/** Native presentation and bounded world generation for the pinned Paper baseline. */
@SuppressWarnings({"unchecked", "rawtypes"})
final class NativePaper implements NativeBridge, org.bukkit.event.Listener {
  private static final Map<Class<?>, Boolean> USE_ITEMS =
      new java.util.concurrent.ConcurrentHashMap<>();
  private static final Map<Class<?>, Boolean> USE_BLOCK_ITEMS =
      new java.util.concurrent.ConcurrentHashMap<>();

  @Override
  public boolean usableItem(org.bukkit.inventory.ItemStack stack) {
    if (Items.empty(stack)) return false;
    var nativeStack = org.bukkit.craftbukkit.inventory.CraftItemStack.asNMSCopy(stack);
    var equippable = nativeStack.get(net.minecraft.core.component.DataComponents.EQUIPPABLE);
    if (nativeStack.has(net.minecraft.core.component.DataComponents.CONSUMABLE)
        || nativeStack.has(net.minecraft.core.component.DataComponents.BLOCKS_ATTACKS)
        || nativeStack.has(net.minecraft.core.component.DataComponents.KINETIC_WEAPON)
        || equippable != null && equippable.swappable()) return true;
    return USE_ITEMS.computeIfAbsent(
        nativeStack.getItem().getClass(),
        type -> {
          try {
            return type.getMethod(
                            "use",
                            net.minecraft.world.level.Level.class,
                            net.minecraft.world.entity.player.Player.class,
                            net.minecraft.world.InteractionHand.class)
                        .getDeclaringClass()
                    != net.minecraft.world.item.Item.class
                || type.getMethod(
                            "interactLivingEntity",
                            net.minecraft.world.item.ItemStack.class,
                            net.minecraft.world.entity.player.Player.class,
                            net.minecraft.world.entity.LivingEntity.class,
                            net.minecraft.world.InteractionHand.class)
                        .getDeclaringClass()
                    != net.minecraft.world.item.Item.class;
          } catch (NoSuchMethodException ex) {
            throw new IllegalStateException("Cannot classify native item use", ex);
          }
        });
  }

  @Override
  public boolean usableOnBlock(org.bukkit.inventory.ItemStack stack) {
    if (usableItem(stack)) return true;
    if (Items.empty(stack)) return false;
    var item = org.bukkit.craftbukkit.inventory.CraftItemStack.asNMSCopy(stack).getItem();
    return USE_BLOCK_ITEMS.computeIfAbsent(
        item.getClass(),
        type -> {
          try {
            return type.getMethod("useOn", net.minecraft.world.item.context.UseOnContext.class)
                    .getDeclaringClass()
                != net.minecraft.world.item.Item.class;
          } catch (NoSuchMethodException ex) {
            throw new IllegalStateException("Cannot classify native block item use", ex);
          }
        });
  }

  @Override
  public boolean gameTicking() {
    return ((org.bukkit.craftbukkit.CraftServer) plugin.getServer())
        .getServer()
        .tickRateManager()
        .runsNormally();
  }

  @Override
  public void summonTarget(org.bukkit.entity.Mob mob, org.bukkit.entity.LivingEntity target) {
    if (!(mob instanceof Creaking creaking)) {
      mob.setTarget(target);
      return;
    }
    var event =
        new org.bukkit.event.entity.EntityTargetLivingEntityEvent(
            mob, target, org.bukkit.event.entity.EntityTargetEvent.TargetReason.CUSTOM);
    org.bukkit.Bukkit.getPluginManager().callEvent(event);
    if (event.isCancelled()) return;
    var brain = ((CraftCreaking) creaking).getHandle().getBrain();
    if (event.getTarget() == null) {
      brain.eraseMemory(MemoryModuleType.ATTACK_TARGET);
      brain.eraseMemory(MemoryModuleType.WALK_TARGET);
    } else {
      brain.setMemory(
          MemoryModuleType.ATTACK_TARGET,
          ((org.bukkit.craftbukkit.entity.CraftLivingEntity) event.getTarget()).getHandle());
    }
  }

  @Override
  public void guardianDamage(Player owner, org.bukkit.entity.LivingEntity victim, double damage) {
    guardianDamage(owner, victim, damage, 1);
  }

  private static final class ArmorDamageSource extends net.minecraft.world.damagesource.DamageSource {
    final int multiplier;

    ArmorDamageSource(net.minecraft.server.level.ServerPlayer attacker, int multiplier) {
      super(attacker.damageSources().playerAttack(attacker).typeHolder(), attacker);
      this.multiplier = multiplier;
    }

    @Override
    public boolean is(net.minecraft.tags.TagKey<net.minecraft.world.damagesource.DamageType> tag) {
      return tag == net.minecraft.tags.DamageTypeTags.BYPASSES_COOLDOWN || super.is(tag);
    }
  }

  @Override
  public void guardianDamage(Player owner, org.bukkit.entity.LivingEntity victim,
      double damage, int armorWearMultiplier) {
    var attacker = ((CraftPlayer) owner).getHandle();
    var target = ((org.bukkit.craftbukkit.entity.CraftLivingEntity) victim).getHandle();
    var source = new ArmorDamageSource(attacker, armorWearMultiplier);
    target.hurtServer((ServerLevel) target.level(), source, (float) damage);
  }

  @Override
  public void disableShield(Player owner, org.bukkit.entity.LivingEntity victim) {
    var target = ((org.bukkit.craftbukkit.entity.CraftLivingEntity) victim).getHandle();
    var shield = target.getItemBlockingWith();
    if (shield != null) {
      var blocking = shield.get(net.minecraft.core.component.DataComponents.BLOCKS_ATTACKS);
      blocking.disable(
          (ServerLevel) target.level(), target, 5, shield, ((CraftPlayer) owner).getHandle());
    }
  }

  @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.MONITOR, ignoreCancelled = true)
  public void judgmentArmorWear(org.bukkit.event.entity.EntityDamageEvent event) {
    if (!(event.getDamageSource() instanceof org.bukkit.craftbukkit.damage.CraftDamageSource craft)
        || !(craft.getHandle() instanceof ArmorDamageSource source)
        || source.multiplier <= 1 || !plugin.combat.accepted(event)) return;
    var target = ((org.bukkit.craftbukkit.entity.CraftLivingEntity) event.getEntity()).getHandle();
    // Vanilla only wears player armor for this source. Run the bonus native durability
    // pass before lethal hits drop equipment; both passes apply Unbreaking and item events.
    if (!(target instanceof net.minecraft.world.entity.player.Player)) return;
    float amount = (float) event.getDamage();
    for (var modifier : new org.bukkit.event.entity.EntityDamageEvent.DamageModifier[] {
        org.bukkit.event.entity.EntityDamageEvent.DamageModifier.INVULNERABILITY_REDUCTION,
        org.bukkit.event.entity.EntityDamageEvent.DamageModifier.BLOCKING,
        org.bukkit.event.entity.EntityDamageEvent.DamageModifier.FREEZING,
        org.bukkit.event.entity.EntityDamageEvent.DamageModifier.HARD_HAT}) {
      if (event.isApplicable(modifier)) amount += (float) event.getDamage(modifier);
    }
    if (amount <= 0) return;
    int extra = (int) Math.max(1, amount / 4) * (source.multiplier - 1);
    for (var slot : new net.minecraft.world.entity.EquipmentSlot[] {
        net.minecraft.world.entity.EquipmentSlot.FEET, net.minecraft.world.entity.EquipmentSlot.LEGS,
        net.minecraft.world.entity.EquipmentSlot.CHEST, net.minecraft.world.entity.EquipmentSlot.HEAD}) {
      var stack = target.getItemBySlot(slot);
      var equippable = stack.get(net.minecraft.core.component.DataComponents.EQUIPPABLE);
      if (equippable != null && equippable.damageOnHurt() && stack.isDamageableItem()
          && stack.canBeHurtBy(source)) stack.hurtAndBreak(extra, target, slot);
    }
  }

  @Override
  public void magicDamage(Player owner, org.bukkit.entity.LivingEntity victim, double damage) {
    var attacker = ((CraftPlayer) owner).getHandle();
    var target = ((org.bukkit.craftbukkit.entity.CraftLivingEntity) victim).getHandle();
    target.hurtServer(
        (ServerLevel) target.level(),
        attacker.damageSources().indirectMagic(attacker, attacker),
        (float) damage);
  }

  @Override
  public void magicPulse(Player owner, org.bukkit.entity.LivingEntity victim, double damage) {
    magicPulse(owner, victim, damage, false);
  }

  @Override
  public void sculkPulse(Player owner, org.bukkit.entity.LivingEntity victim, double damage) {
    magicPulse(owner, victim, damage, true);
  }

  private void magicPulse(
      Player owner, org.bukkit.entity.LivingEntity victim, double damage, boolean blockable) {
    var attacker = ((CraftPlayer) owner).getHandle();
    var target = ((org.bukkit.craftbukkit.entity.CraftLivingEntity) victim).getHandle();
    var magic = attacker.damageSources().indirectMagic(attacker, attacker);
    // Shields inspect the damage holder's tags directly. Keep the magic tags for all other checks.
    var holder = blockable ? attacker.damageSources().playerAttack(attacker).typeHolder() : magic.typeHolder();
    var source =
        new net.minecraft.world.damagesource.DamageSource(
            holder, attacker, attacker) {
          @Override
          public boolean is(
              net.minecraft.tags.TagKey<net.minecraft.world.damagesource.DamageType> tag) {
            if (blockable && tag == net.minecraft.tags.DamageTypeTags.BYPASSES_SHIELD) return false;
            return tag == net.minecraft.tags.DamageTypeTags.BYPASSES_COOLDOWN || magic.is(tag);
          }
        };
    target.hurtServer((ServerLevel) target.level(), source, (float) damage);
  }

  @Override
  public void preparePortalLaunch(Player player) {
    if (!channels.containsKey(player.getUniqueId())) installSounds(player);
  }

  @Override
  public boolean portalLaunchReady(Player player) {
    var connection = ((CraftPlayer) player).getHandle().connection;
    try {
      return clientWorldLoaded.getOrDefault(player.getUniqueId(), false)
          && connection.hasClientLoaded()
          && awaitingTeleportPosition.get(connection) == null;
    } catch (IllegalAccessException e) {
      throw new IllegalStateException("Cannot inspect portal teleport confirmation", e);
    }
  }

  @Override
  public void portalLaunch(org.bukkit.entity.Entity entity, org.bukkit.util.Vector velocity) {
    entity.setVelocity(velocity);
    if (entity instanceof CraftPlayer player)
      player
          .getHandle()
          .connection
          .send(
              new ClientboundSetEntityMotionPacket(
                  player.getEntityId(),
                  new Vec3(velocity.getX(), velocity.getY(), velocity.getZ())));
  }

  private boolean loaded(World world, net.minecraft.world.phys.AABB box) {
    for (int x = ((int) Math.floor(box.minX)) >> 4; x <= ((int) Math.floor(box.maxX)) >> 4; x++)
      for (int z = ((int) Math.floor(box.minZ)) >> 4; z <= ((int) Math.floor(box.maxZ)) >> 4; z++)
        if (!world.isChunkLoaded(x, z)) return false;
    return true;
  }

  @Override
  public boolean supported(Player player, Location feet) {
    var handle = ((CraftPlayer) player).getHandle();
    var box = handle.getBoundingBox().move(feet.getX() - handle.getX(),
        feet.getY() - handle.getY(), feet.getZ() - handle.getZ());
    var probe = new net.minecraft.world.phys.AABB(box.minX + 1e-6, box.minY - .003,
        box.minZ + 1e-6, box.maxX - 1e-6, box.minY, box.maxZ - 1e-6);
    return loaded(feet.getWorld(), probe)
        && handle.level().getBlockCollisions(handle, probe).iterator().hasNext();
  }

  @Override
  public Location lift(org.bukkit.entity.LivingEntity entity, double y) {
    var handle = ((org.bukkit.craftbukkit.entity.CraftLivingEntity) entity).getHandle();
    var delta = new Vec3(0, y - handle.getY(), 0);
    var sweep = handle.getBoundingBox().expandTowards(delta);
    if (!loaded(entity.getWorld(), sweep)) return entity.getLocation();
    var movement = net.minecraft.world.entity.Entity.collideBoundingBox(handle, delta,
        handle.getBoundingBox(), handle.level(), handle.level().getEntityCollisions(handle, sweep));
    if (Math.abs(movement.y()) > 1e-8) {
      var destination = handle.position().add(movement);
      if (entity instanceof CraftPlayer player) {
        // Relative rotations preserve the client's latest aim, including while acknowledging lifts.
        player.getHandle().connection.internalTeleport(
            new net.minecraft.world.entity.PositionMoveRotation(destination, Vec3.ZERO, 0, 0),
            Set.of(net.minecraft.world.entity.Relative.Y_ROT, net.minecraft.world.entity.Relative.X_ROT));
      } else handle.absSnapTo(destination.x(), destination.y(), destination.z());
    }
    return entity.getLocation();
  }

  @Override
  public boolean trueDamage(Player owner, org.bukkit.entity.LivingEntity victim, double damage) {
    var attacker = ((CraftPlayer) owner).getHandle();
    var target = ((org.bukkit.craftbukkit.entity.CraftLivingEntity) victim).getHandle();
    var source =
        new net.minecraft.world.damagesource.DamageSource(
            attacker.damageSources().playerAttack(attacker).typeHolder(), attacker) {
          @Override
          public boolean is(
              net.minecraft.tags.TagKey<net.minecraft.world.damagesource.DamageType> tag) {
            return tag == net.minecraft.tags.DamageTypeTags.BYPASSES_ARMOR
                || tag == net.minecraft.tags.DamageTypeTags.BYPASSES_SHIELD
                || tag == net.minecraft.tags.DamageTypeTags.BYPASSES_RESISTANCE
                || tag == net.minecraft.tags.DamageTypeTags.BYPASSES_EFFECTS
                || tag == net.minecraft.tags.DamageTypeTags.BYPASSES_ENCHANTMENTS
                || tag == net.minecraft.tags.DamageTypeTags.BYPASSES_COOLDOWN
                || tag == net.minecraft.tags.DamageTypeTags.NO_KNOCKBACK
                || super.is(tag);
          }
        };
    // Ignore absorption without consuming it. Keep native damage events, attribution and revival.
    var previous = victim.getLastDamageCause();
    float absorption = target.getAbsorptionAmount();
    target.setAbsorptionAmount(0);
    try {
      boolean hit = target.hurtServer((ServerLevel) target.level(), source, (float) damage);
      return hit
          || victim.getLastDamageCause() != previous
              && plugin.combat.accepted(victim.getLastDamageCause());
    } finally {
      target.setAbsorptionAmount(Math.max(absorption, target.getAbsorptionAmount()));
    }
  }

  private static final String HANDLER = "mythicitems_sounds";
  private final MythicItemsPlugin plugin;
  private final Field sensorsField, eventEntityId, awaitingTeleportPosition;
  private final Map<UUID, Beam> beams = new HashMap<>();
  private final Map<UUID, InstalledSensor> sensors = new HashMap<>();
  private final Map<UUID, Channel> channels = new HashMap<>();
  private final Set<UUID> windOverlays = java.util.concurrent.ConcurrentHashMap.newKeySet();

  @Override
  public void windOverlay(Player player, boolean active) {
    if (active) windOverlays.add(player.getUniqueId());
    else windOverlays.remove(player.getUniqueId());
  }
  private final Map<UUID, Boolean> clientWorldLoaded =
      new java.util.concurrent.ConcurrentHashMap<>();
  private final Map<UUID, EnumMap<MythicType, Set<String>>> viewerTeams = new HashMap<>();
  private volatile Map<UUID, Map<String, PlayerTeam>> nameOverlays = Map.of();
  private final Map<UUID, MythicType> glowing = new HashMap<>();
  private final Map<UUID, Long> ambience = new HashMap<>();
  private final Map<
          Integer,
          net.minecraft.world.entity.projectile.hurtingprojectile.AbstractHurtingProjectile>
      skulls = new HashMap<>();
  private volatile Map<Integer, Double> skullPowers = Map.of();
  private volatile Map<Integer, Subject> cursed = Map.of();
  private final Map<Integer, Long> heartDeaths = new java.util.concurrent.ConcurrentHashMap<>();
  private final Map<UUID, Revival> revivals = new java.util.concurrent.ConcurrentHashMap<>();

  private record Revival(int entityId, long deadline, ClientboundBundlePacket packet) {}

  private ClientboundBundlePacket revivalPacket(
      Player player, org.bukkit.inventory.ItemStack item) {
    var handle = ((CraftPlayer) player).getHandle();
    int slot = player.getInventory().getHeldItemSlot();
    var display = org.bukkit.craftbukkit.inventory.CraftItemStack.asNMSCopy(item);
    display.set(
        net.minecraft.core.component.DataComponents.DEATH_PROTECTION,
        new net.minecraft.world.item.component.DeathProtection(List.of()));
    var original =
        org.bukkit.craftbukkit.inventory.CraftItemStack.asNMSCopy(
            player.getInventory().getItemInMainHand());
    // The client captures the held death-protection item when handling event 35. Bundling
    // presentation, activation and restoration prevents an intervening render or input.
    return new ClientboundBundlePacket(
        List.of(
            new ClientboundSetPlayerInventoryPacket(slot, display),
            new ClientboundEntityEventPacket(handle, (byte) 35),
            new ClientboundSetPlayerInventoryPacket(slot, original)));
  }

  @Override
  public void revivalAnimation(Player player, org.bukkit.inventory.ItemStack item) {
    send(player, revivalPacket(player, item));
  }

  @Override
  public void prepareRevivalAnimation(Player player, org.bukkit.inventory.ItemStack item) {
    installSounds(player);
    revivals.put(
        player.getUniqueId(),
        new Revival(player.getEntityId(), ticks + 40, revivalPacket(player, item)));
  }

  private volatile Map<UUID, UUID> viewerWorlds = Map.of();
  private volatile Set<UUID> dialHolders = Set.of();
  private volatile long ticks;

  private record Subject(int id, UUID player, UUID world, Vec3 position) {}

  private record InstalledSensor(
      net.minecraft.world.entity.monster.creaking.Creaking entity,
      Map map,
      Object original,
      Object replacement) {}

  private static final class Beam {
    final Guardian guardian;
    final ArmorStand endpoint;
    final UUID world;
    final Set<UUID> viewers = new HashSet<>();
    final PlayerTeam collisionTeam;

    Beam(ServerLevel level, UUID world) {
      this.world = world;
      guardian = new Guardian(EntityTypes.GUARDIAN, level);
      endpoint = new ArmorStand(EntityTypes.ARMOR_STAND, level);
      guardian.setInvisible(true);
      guardian.setSilent(true);
      guardian.setNoAi(true);
      guardian.setNoGravity(true);
      guardian.getAttribute(Attributes.SCALE).setBaseValue(.0625);
      // Pose metadata refreshes the client's hitbox as soon as the spawn bundle is applied.
      guardian.setPose(Pose.SWIMMING);
      endpoint.setInvisible(true);
      endpoint.setSilent(true);
      endpoint.setMarker(true);
      guardian.setActiveAttackTarget(endpoint.getId());
      collisionTeam = new PlayerTeam(new Scoreboard(), "mi_beam_" + guardian.getId());
      collisionTeam.setCollisionRule(net.minecraft.world.scores.Team.CollisionRule.NEVER);
      collisionTeam.getPlayers().add(guardian.getUUID().toString());
      collisionTeam.getPlayers().add(endpoint.getUUID().toString());
    }
  }

  NativePaper(MythicItemsPlugin plugin) throws ReflectiveOperationException {
    this.plugin = plugin;
    awaitingTeleportPosition =
        net.minecraft.server.network.ServerGamePacketListenerImpl.class.getDeclaredField(
            "awaitingPositionFromClient");
    awaitingTeleportPosition.setAccessible(true);
    sensorsField = Brain.class.getDeclaredField("sensors");
    sensorsField.setAccessible(true);
    eventEntityId = ClientboundEntityEventPacket.class.getDeclaredField("entityId");
    eventEntityId.setAccessible(true);
    plugin.getServer().getPluginManager().registerEvents(this, plugin);
    for (World w : plugin.getServer().getWorlds()) {
      var registry =
          ((CraftWorld) w)
              .getHandle()
              .registryAccess()
              .lookupOrThrow(Registries.CONFIGURED_FEATURE);
      for (var entity : w.getEntities())
        if (entity instanceof org.bukkit.entity.WitherSkull skull
            && skull
                .getPersistentDataContainer()
                .has(new org.bukkit.NamespacedKey("mythicitems", "skull"))) adoptSkull(skull);
      for (String key :
          List.of("sculk_patch_deep_dark", "pale_moss_patch", "pale_garden_vegetation"))
        registry.getOrThrow(
            ResourceKey.create(
                Registries.CONFIGURED_FEATURE, Identifier.withDefaultNamespace(key)));
    }
  }

  @Override
  public void skullSpeed(
      org.bukkit.entity.WitherSkull skull, org.bukkit.util.Vector direction, double speed) {
    var handle = ((org.bukkit.craftbukkit.entity.CraftWitherSkull) skull).getHandle();
    // Paper 26.2 applies (velocity + acceleration) * 0.73f before moving blue skulls.
    // This equilibrium preserves the configured speed without replacing native
    // collision/explosions.
    handle.accelerationPower = speed * (1 / (double) .73f - 1);
    skull.setVelocity(direction.clone().normalize().multiply(speed));
    adoptSkull(skull);
  }

  @Override
  public void adoptSkull(org.bukkit.entity.WitherSkull skull) {
    if (!skull.isCharged()) return;
    var handle = ((org.bukkit.craftbukkit.entity.CraftWitherSkull) skull).getHandle();
    skulls.put(handle.getId(), handle);
    publishSkullPowers();
  }

  private void publishSkullPowers() {
    skulls.values().removeIf(entity -> entity.isRemoved());
    Map<Integer, Double> snapshot = new HashMap<>();
    skulls.forEach((id, entity) -> snapshot.put(id, entity.accelerationPower));
    skullPowers = Map.copyOf(snapshot);
  }

  private void send(Player player, Packet<?> packet) {
    ((CraftPlayer) player).getHandle().connection.send(packet);
  }

  private static ClientboundAddEntityPacket add(net.minecraft.world.entity.Entity entity) {
    return new ClientboundAddEntityPacket(
        entity.getId(),
        entity.getUUID(),
        entity.getX(),
        entity.getY(),
        entity.getZ(),
        entity.getXRot(),
        entity.getYRot(),
        entity.getType(),
        0,
        Vec3.ZERO,
        entity.getYRot());
  }

  private void metadata(Player viewer, net.minecraft.world.entity.Entity entity) {
    var values = entity.getEntityData().getNonDefaultValues();
    if (values != null && !values.isEmpty())
      send(viewer, new ClientboundSetEntityDataPacket(entity.getId(), values));
  }

  @Override
  public void beam(Player owner, Location endpoint) {
    Beam beam = beams.get(owner.getUniqueId());
    if (beam != null && !beam.world.equals(owner.getWorld().getUID())) {
      endBeam(owner);
      beam = null;
    }
    if (beam == null) {
      beam = new Beam(((CraftWorld) owner.getWorld()).getHandle(), owner.getWorld().getUID());
      beams.put(owner.getUniqueId(), beam);
    }
    Location eye = owner.getEyeLocation();
    var bounds = owner.getBoundingBox();
    // Collision teams prevent pushing, but the client still picks invisible entities.
    // Nest the miniature Guardian inside the caster so incoming rays pick the player first.
    double y = Math.max(
        bounds.getMinY(),
        Math.min(eye.getY() - beam.guardian.getEyeHeight(),
            bounds.getMaxY() - beam.guardian.getBbHeight()));
    beam.guardian.setPos(eye.getX(), y, eye.getZ());
    beam.endpoint.setPos(endpoint.getX(), endpoint.getY(), endpoint.getZ());
    Set<UUID> visible = new HashSet<>();
    for (Player viewer : owner.getWorld().getPlayers()) {
      if (!viewer.canSee(owner) || viewer.getLocation().distanceSquared(eye) > 4096) continue;
      visible.add(viewer.getUniqueId());
      if (beam.viewers.add(viewer.getUniqueId())) {
        send(
            viewer,
            ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(beam.collisionTeam, true));
        send(viewer, add(beam.endpoint));
        metadata(viewer, beam.endpoint);
        send(
            viewer,
            new ClientboundBundlePacket(
                List.of(
                    add(beam.guardian),
                    new ClientboundUpdateAttributesPacket(
                        beam.guardian.getId(), List.of(beam.guardian.getAttribute(Attributes.SCALE))),
                    new ClientboundSetEntityDataPacket(
                        beam.guardian.getId(), beam.guardian.getEntityData().getNonDefaultValues()))));
      } else {
        send(
            viewer,
            ClientboundTeleportEntityPacket.teleport(
                beam.endpoint.getId(), PositionMoveRotation.of(beam.endpoint), Set.of(), false));
        send(
            viewer,
            ClientboundTeleportEntityPacket.teleport(
                beam.guardian.getId(), PositionMoveRotation.of(beam.guardian), Set.of(), false));
      }
    }
    for (var it = beam.viewers.iterator(); it.hasNext(); ) {
      UUID id = it.next();
      if (!visible.contains(id)) {
        Player viewer = plugin.getServer().getPlayer(id);
        if (viewer != null) {
          send(
              viewer,
              new ClientboundRemoveEntitiesPacket(beam.guardian.getId(), beam.endpoint.getId()));
          send(viewer, ClientboundSetPlayerTeamPacket.createRemovePacket(beam.collisionTeam));
        }
        it.remove();
      }
    }
  }

  @Override
  public void endBeam(Player owner) {
    Beam beam = beams.remove(owner.getUniqueId());
    if (beam == null) return;
    for (UUID id : beam.viewers) {
      Player viewer = plugin.getServer().getPlayer(id);
      if (viewer != null) {
        send(
            viewer,
            new ClientboundRemoveEntitiesPacket(beam.guardian.getId(), beam.endpoint.getId()));
        send(viewer, ClientboundSetPlayerTeamPacket.createRemovePacket(beam.collisionTeam));
      }
    }
  }

  private static PlayerTeam team(MythicType type) {
    var team = new PlayerTeam(new Scoreboard(), "mi_glow_" + type.key);
    TeamColor nearest =
        Arrays.stream(TeamColor.values())
            .min(
                Comparator.comparingLong(
                    color -> {
                      int rgb = color.rgb(), source = type.color.value();
                      long r = (rgb >> 16 & 255) - (source >> 16 & 255),
                          g = (rgb >> 8 & 255) - (source >> 8 & 255),
                          b = (rgb & 255) - (source & 255);
                      return r * r + g * g + b * b;
                    }))
            .orElse(TeamColor.WHITE);
    team.setColor(Optional.of(nearest));
    return team;
  }

  @Override
  public void glow(Item item, MythicType type) {
    item.setGlowing(true);
    glowing.put(item.getUniqueId(), type);
    for (Player viewer : item.getWorld().getPlayers()) glowFor(viewer, item.getUniqueId(), type);
  }

  private void glowFor(Player viewer, UUID id, MythicType type) {
    var groups =
        viewerTeams.computeIfAbsent(viewer.getUniqueId(), key -> new EnumMap<>(MythicType.class));
    Set<String> entries = groups.get(type);
    PlayerTeam team = team(type);
    if (entries == null) {
      entries = new HashSet<>();
      groups.put(type, entries);
      send(viewer, ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, true));
    }
    if (entries.add(id.toString()))
      send(
          viewer,
          ClientboundSetPlayerTeamPacket.createPlayerPacket(
              team, id.toString(), ClientboundSetPlayerTeamPacket.Action.ADD));
  }

  @Override
  public void tick() {
    ticks++;
    heartDeaths.values().removeIf(deadline -> ticks >= deadline);
    revivals.values().removeIf(revival -> ticks >= revival.deadline);
    publishSkullPowers();
    Map<Integer, Subject> snapshot = new HashMap<>();
    Map<UUID, UUID> worlds = new HashMap<>();
    Set<UUID> holders = new HashSet<>();
    Set<UUID> online = new HashSet<>();
    for (Player p : plugin.getServer().getOnlinePlayers()) {
      online.add(p.getUniqueId());
      worlds.put(p.getUniqueId(), p.getWorld().getUID());
      var held = plugin.protection.inventory(p);
      if (held != null
          && held.type == MythicType.DIAL
          && p.hasPermission("mythicitems.use")
          && plugin.settings.passive(held.type)) holders.add(p.getUniqueId());
      var bound = plugin.protection.bound(p);
      if (bound != null
          && bound.type.undead()
          && plugin.protection.eligible(p, bound)
          && plugin.settings.passive(bound.type)) {
        Location l = p.getLocation();
        snapshot.put(
            p.getEntityId(),
            new Subject(
                p.getEntityId(),
                p.getUniqueId(),
                p.getWorld().getUID(),
                new Vec3(l.getX(), l.getY(), l.getZ())));
        if (!p.isDead() && ticks >= ambience.getOrDefault(p.getUniqueId(), 0L)) {
          p.getWorld()
              .playSound(
                  l, "minecraft:entity.zombie.ambient", org.bukkit.SoundCategory.PLAYERS, .8f, 1);
          double interval = plugin.settings.value(bound.type, "ambient");
          ambience.put(
              p.getUniqueId(),
              ticks + Math.max(40, (long) (interval * 20 * (.75 + Math.random() * .5))));
        }
      }
      if (!channels.containsKey(p.getUniqueId())) installSounds(p);
    }
    cursed = Map.copyOf(snapshot);
    viewerWorlds = Map.copyOf(worlds);
    dialHolders = Set.copyOf(holders);
    for (var installed : sensors.values())
      if (!installed.entity.isRemoved())
        filterGaze((ServerLevel) installed.entity.level(), installed.entity);
    for (var it = channels.entrySet().iterator(); it.hasNext(); ) {
      var entry = it.next();
      if (!online.contains(entry.getKey())) {
        removeHandler(entry.getValue());
        it.remove();
        viewerTeams.remove(entry.getKey());
        clientWorldLoaded.remove(entry.getKey());
      }
    }
    ambience.keySet().retainAll(online);
    if (ticks % 10 != 0) return;
    for (World world : plugin.getServer().getWorlds())
      for (Creaking creaking : world.getEntitiesByClass(Creaking.class)) installGaze(creaking);
    sensors.entrySet().removeIf(e -> e.getValue().entity.isRemoved());
    for (var it = glowing.entrySet().iterator(); it.hasNext(); ) {
      var entry = it.next();
      var entity = plugin.getServer().getEntity(entry.getKey());
      if (!(entity instanceof Item item) || !item.isValid()) {
        for (Player viewer : plugin.getServer().getOnlinePlayers()) {
          var groups = viewerTeams.get(viewer.getUniqueId());
          if (groups != null
              && groups.containsKey(entry.getValue())
              && groups.get(entry.getValue()).remove(entry.getKey().toString()))
            send(
                viewer,
                ClientboundSetPlayerTeamPacket.createPlayerPacket(
                    team(entry.getValue()),
                    entry.getKey().toString(),
                    ClientboundSetPlayerTeamPacket.Action.REMOVE));
        }
        it.remove();
      } else
        for (Player viewer : item.getWorld().getPlayers())
          glowFor(viewer, item.getUniqueId(), entry.getValue());
    }
  }

  private void installGaze(Creaking creaking) {
    if (sensors.containsKey(creaking.getUniqueId())) return;
    var entity = ((CraftCreaking) creaking).getHandle();
    try {
      Map map = (Map) sensorsField.get(entity.getBrain());
      Object original = map.get(SensorType.NEAREST_PLAYERS);
      if (original == null) throw new IllegalStateException("Creaking player sensor missing");
      PlayerSensor replacement =
          new PlayerSensor() {
            @Override
            protected void doTick(
                ServerLevel level, net.minecraft.world.entity.LivingEntity living) {
              super.doTick(level, living);
              filterGaze(level, living);
            }
          };
      map.put(SensorType.NEAREST_PLAYERS, replacement);
      sensors.put(creaking.getUniqueId(), new InstalledSensor(entity, map, original, replacement));
      filterGaze((ServerLevel) entity.level(), entity);
    } catch (IllegalAccessException ex) {
      throw new IllegalStateException("Cannot install creaking gaze filter", ex);
    }
  }

  private void filterGaze(ServerLevel level, net.minecraft.world.entity.LivingEntity entity) {
    var brain = entity.getBrain();
    var nearest =
        brain.getMemory(MemoryModuleType.NEAREST_PLAYERS).orElse(List.of()).stream()
            .filter(p -> !dialHolders.contains(p.getUUID()))
            .toList();
    brain.setMemory(MemoryModuleType.NEAREST_PLAYERS, nearest);
    var visible =
        nearest.stream().filter(p -> PlayerSensor.isEntityTargetable(level, entity, p)).toList();
    brain.setMemory(MemoryModuleType.NEAREST_VISIBLE_PLAYER, visible.stream().findFirst());
    var attackable =
        visible.stream().filter(p -> PlayerSensor.isEntityAttackable(level, entity, p)).toList();
    brain.setMemory(MemoryModuleType.NEAREST_VISIBLE_ATTACKABLE_PLAYERS, attackable);
    brain.setMemory(
        MemoryModuleType.NEAREST_VISIBLE_ATTACKABLE_PLAYER, attackable.stream().findFirst());
  }

  private void installSounds(Player viewer) {
    UUID viewerId = viewer.getUniqueId();
    Channel channel = ((CraftPlayer) viewer).getHandle().connection.connection.channel;
    if (channel == null) return;
    channels.put(viewerId, channel);
    channel
        .eventLoop()
        .execute(
            () -> {
              if (channel.pipeline().get(HANDLER) != null || !channel.isActive()) return;
              channel
                  .pipeline()
                  .addBefore(
                      "packet_handler",
                      HANDLER,
                      new ChannelDuplexHandler() {
                        private final Map<Integer, Long> deathSounds = new HashMap<>();

                        @Override
                        public void channelRead(ChannelHandlerContext context, Object message)
                            throws Exception {
                          if (message instanceof ServerboundPlayerLoadedPacket)
                            clientWorldLoaded.put(viewerId, true);
                          super.channelRead(context, message);
                        }

                        @Override
                        public void write(
                            ChannelHandlerContext context, Object message, ChannelPromise promise)
                            throws Exception {
                          List<Object> packets = transform(message, viewerId, deathSounds);
                          if (packets.isEmpty()) {
                            promise.trySuccess();
                            return;
                          }
                          for (int i = 0; i < packets.size(); i++)
                            context.write(
                                packets.get(i),
                                i == packets.size() - 1 ? promise : context.voidPromise());
                        }
                      });
            });
  }

  private List<Object> transform(Object message, UUID viewer, Map<Integer, Long> deaths)
      throws IllegalAccessException {
    // Paper sends this reset after a cancelled wind projectile launch.
    if (message instanceof ClientboundCooldownPacket packet
        && packet.duration() == 0
        && packet.cooldownGroup().equals(Identifier.withDefaultNamespace("wind_charge"))
        && windOverlays.contains(viewer)) return List.of();
    if (message instanceof ClientboundSetPlayerTeamPacket packet
        && !packet.getName().startsWith("mi_c_")) {
      var overlays = nameOverlays.getOrDefault(viewer, Map.of());
      if (!overlays.isEmpty()) {
        List<Object> output = new ArrayList<>();
        output.add(message);
        // A server team update must not undo the presentation-only curse color.
        for (var team : overlays.values()) {
          output.add(ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, false));
          output.add(
              ClientboundSetPlayerTeamPacket.createMultiplePlayerPacket(
                  team, team.getPlayers(), ClientboundSetPlayerTeamPacket.Action.ADD));
        }
        return output;
      }
    }
    if (message instanceof ClientboundEntityEventPacket event && event.getEventId() == 35) {
      var revival = revivals.get(viewer);
      if (revival != null
          && revival.entityId == eventEntityId.getInt(event)
          && revivals.remove(viewer, revival))
        return ticks < revival.deadline ? List.of(revival.packet) : List.of(message);
    }
    if (message instanceof ClientboundRespawnPacket) clientWorldLoaded.put(viewer, false);
    if (message instanceof ClientboundBundlePacket bundle) {
      List<Packet<? super ClientGamePacketListener>> children = new ArrayList<>();
      for (var child : bundle.subPackets())
        for (Object value : transform(child, viewer, deaths)) {
          if (value instanceof ClientboundBundlePacket nested)
            for (var packet : nested.subPackets()) children.add((Packet) packet);
          else children.add((Packet) value);
        }
      return children.isEmpty() ? List.of() : List.of(new ClientboundBundlePacket(children));
    }
    if (message instanceof ClientboundAddEntityPacket added) {
      Double power = skullPowers.get(added.getId());
      // Initial pairing does not otherwise send custom acceleration. Keep new and returning
      // observers' projectile prediction aligned with the server, including bundled spawn packets.
      if (power != null)
        return List.of(message, new ClientboundProjectilePowerPacket(added.getId(), power));
    }
    if (message instanceof ClientboundDamageEventPacket damage) {
      Subject subject = cursed.get(damage.entityId());
      if (subject != null) {
        // Preserve vanilla hurt feedback and source attribution. The local player's
        // sound override ignores silent metadata; remote player damage plays no local cue.
        List<Packet<? super ClientGamePacketListener>> output = new ArrayList<>();
        output.add(damage);
        if (subject.player.equals(viewer))
          output.add(new ClientboundStopSoundPacket(
              damage.sourceType().value().effects().sound().location(), SoundSource.PLAYERS));
        output.add(sound(subject, false));
        return List.of(new ClientboundBundlePacket(output));
      }
    }
    if (message instanceof ClientboundEntityEventPacket event && event.getEventId() == 3) {
      if (heartDeaths.containsKey(eventEntityId.getInt(event))) return List.of();
      Subject subject = cursed.get(eventEntityId.getInt(event));
      if (subject != null) return deathSound(subject, deaths);
    }
    if (message instanceof ClientboundSoundEntityPacket audio) {
      if (heartDeaths.containsKey(audio.getId()) && playerSound(audio.getSound(), true))
        return List.of();
      Subject subject = cursed.get(audio.getId());
      if (subject != null && playerSound(audio.getSound(), false)) return List.of();
      if (subject != null && playerSound(audio.getSound(), true))
        return deathSound(subject, deaths);
    }
    if (message instanceof ClientboundSoundPacket audio
        && (playerSound(audio.getSound(), false) || playerSound(audio.getSound(), true))) {
      for (Subject subject : cursed.values()) {
        if (!subject.world.equals(viewerWorlds.get(viewer))) continue;
        Vec3 point = new Vec3(audio.getX(), audio.getY(), audio.getZ());
        if (point.distanceToSqr(subject.position) < 1.0) {
          if (playerSound(audio.getSound(), true)) return deathSound(subject, deaths);
          return List.of();
        }
      }
    }
    return List.of(message);
  }

  private static boolean playerSound(Holder<net.minecraft.sounds.SoundEvent> sound, boolean death) {
    String key = sound.value().location().toString();
    return death
        ? key.equals("minecraft:entity.player.death")
        : key.startsWith("minecraft:entity.player.hurt");
  }

  private static ClientboundSoundPacket sound(Subject subject, boolean death) {
    return new ClientboundSoundPacket(
        Holder.direct(death ? SoundEvents.ZOMBIE_DEATH : SoundEvents.ZOMBIE_HURT),
        SoundSource.PLAYERS,
        subject.position.x,
        subject.position.y,
        subject.position.z,
        1,
        1,
        java.util.concurrent.ThreadLocalRandom.current().nextLong());
  }

  @Override
  public void heartDeath(Player player) {
    heartDeaths.put(player.getEntityId(), ticks + 40);
  }

  private List<Object> deathSound(Subject subject, Map<Integer, Long> deaths) {
    if (heartDeaths.containsKey(subject.id)) return List.of();
    long now = ticks;
    Long previous = deaths.put(subject.id, now);
    deaths.entrySet().removeIf(e -> now - e.getValue() > 200);
    return previous != null && now - previous < 2 ? List.of() : List.of(sound(subject, true));
  }

  @Override
  public OfflineCleanup removeOfflineItems(Set<MythicType> types) {
    int removed = 0, changed = 0, failures = 0;
    Set<java.nio.file.Path> folders = new HashSet<>();
    for (World world : plugin.getServer().getWorlds())
      folders.add(world.getWorldFolder().toPath().resolve("playerdata"));
    for (var folder : folders) {
      if (!java.nio.file.Files.isDirectory(folder)) continue;
      try (var paths = java.nio.file.Files.list(folder)) {
        for (var file :
            paths
                .filter(
                    p ->
                        p.getFileName()
                            .toString()
                            .matches(
                                "[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}\\.dat(_old)?"))
                .toList()) {
          String name = file.getFileName().toString();
          UUID id = UUID.fromString(name.substring(0, 36));
          // Online inventories are authoritative; never race a live player's next save.
          if (plugin.getServer().getPlayer(id) != null) continue;
          java.nio.file.Path temporary = null;
          try {
            var root =
                net.minecraft.nbt.NbtIo.readCompressed(
                    file, net.minecraft.nbt.NbtAccounter.create(16 * 1024 * 1024L));
            int count =
                removeItems(root.getListOrEmpty("Inventory"), types)
                    + removeItems(root.getListOrEmpty("EnderItems"), types);
            if (count == 0) continue;
            temporary = java.nio.file.Files.createTempFile(folder, "mythics-recover-", ".tmp");
            net.minecraft.nbt.NbtIo.writeCompressed(root, temporary);
            try {
              java.nio.file.Files.move(
                  temporary,
                  file,
                  java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                  java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
              java.nio.file.Files.move(
                  temporary, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            removed += count;
            changed++;
          } catch (Exception ex) {
            failures++;
            plugin
                .getLogger()
                .log(
                    java.util.logging.Level.SEVERE,
                    "Cannot remove recovered mythics from " + file,
                    ex);
          } finally {
            if (temporary != null)
              try {
                java.nio.file.Files.deleteIfExists(temporary);
              } catch (java.io.IOException ignored) {
              }
          }
        }
      } catch (java.io.IOException ex) {
        failures++;
        plugin
            .getLogger()
            .log(
                java.util.logging.Level.SEVERE,
                "Cannot inspect offline inventories in " + folder,
                ex);
      }
    }
    return new OfflineCleanup(removed, changed, failures);
  }

  private static int removeItems(net.minecraft.nbt.Tag tag, Set<MythicType> types) {
    int count = 0;
    if (tag instanceof net.minecraft.nbt.ListTag list) {
      for (int i = list.size() - 1; i >= 0; i--) {
        var entry = list.get(i);
        if (entry instanceof net.minecraft.nbt.CompoundTag item
            && (recoveredItem(item, types)
                || recoveredItem(item.getCompoundOrEmpty("item"), types))) {
          list.remove(i);
          count++;
        } else count += removeItems(entry, types);
      }
    } else if (tag instanceof net.minecraft.nbt.CompoundTag compound) {
      // Only item-bearing components: leave books, hover text and other player data intact.
      if (!compound.getCompoundOrEmpty("item").getString("id").isEmpty())
        count += removeItems(compound.get("item"), types);
      var components = compound.getCompoundOrEmpty("components");
      count += removeItems(components.get("minecraft:container"), types);
      count += removeItems(components.get("minecraft:bundle_contents"), types);
      count +=
          removeItems(
              compound.getCompoundOrEmpty("tag").getCompoundOrEmpty("BlockEntityTag").get("Items"),
              types);
    }
    return count;
  }

  private static boolean recoveredItem(net.minecraft.nbt.CompoundTag item, Set<MythicType> types) {
    if (item.getString("id").isEmpty()) return false;
    var components = item.getCompoundOrEmpty("components");
    var data =
        components
            .getCompoundOrEmpty("minecraft:custom_data")
            .getCompoundOrEmpty("PublicBukkitValues");
    // Also recognize pre-component saved stacks.
    if (data.isEmpty())
      data = item.getCompoundOrEmpty("tag").getCompoundOrEmpty("PublicBukkitValues");
    MythicType type = MythicType.parse(data.getStringOr("mythicitems:type", ""));
    return type != null && types.contains(type);
  }

  @Override
  public Map<Location, BlockData> feature(String key, Location origin, double radius, long seed) {
    ServerLevel level = ((CraftWorld) origin.getWorld()).getHandle();
    ConfiguredFeature<?, ?> feature =
        level
            .registryAccess()
            .lookupOrThrow(Registries.CONFIGURED_FEATURE)
            .getOrThrow(ResourceKey.create(Registries.CONFIGURED_FEATURE, Identifier.parse(key)))
            .value();
    Map<BlockPos, BlockState> staged = new LinkedHashMap<>();
    boolean vegetation = key.equals("minecraft:pale_garden_vegetation");
    boolean sculk = key.equals("minecraft:sculk_patch_deep_dark");
    class Stage implements InvocationHandler {
      final Map<net.minecraft.world.level.ChunkPos, net.minecraft.world.level.chunk.ProtoChunk>
          chunks = new HashMap<>();
      boolean incomplete;
      final Map<Long, Integer> stagedTops = new HashMap<>();

      int height(net.minecraft.world.level.levelgen.Heightmap.Types type, int x, int z) {
        var live = level.getChunkIfLoaded(x >> 4, z >> 4);
        if (live == null) return level.getMinY();
        int top = live.getHeight(type, x & 15, z & 15);
        top = Math.max(top, stagedTops.getOrDefault(Terrain.columnKey(x, z), level.getMinY()));
        for (int y = Math.min(top, level.getMaxY()); y >= level.getMinY(); y--) {
          var position = new BlockPos(x, y, z);
          var state = staged.get(position);
          if (state == null) {
            state = level.getBlockState(position);
            if (vegetation
                && state.is(net.minecraft.tags.BlockTags.REPLACEABLE_BY_TREES)
                && !state.is(net.minecraft.tags.BlockTags.LEAVES)
                && state.getFluidState().isEmpty()) state = Blocks.AIR.defaultBlockState();
          }
          if (type.isOpaque().test(state)) return y + 1;
        }
        return level.getMinY();
      }

      net.minecraft.world.level.chunk.ProtoChunk chunk(int x, int z) {
        if (level.getChunkIfLoaded(x, z) == null) return null;
        var pos = new net.minecraft.world.level.ChunkPos(x, z);
        return chunks.computeIfAbsent(
            pos,
            key ->
                new net.minecraft.world.level.chunk.ProtoChunk(
                    key,
                    net.minecraft.world.level.chunk.UpgradeData.EMPTY,
                    level,
                    level.palettedContainerFactory(),
                    null) {
                  @Override
                  public BlockState getBlockState(BlockPos position) {
                    return read(position);
                  }

                  @Override
                  public net.minecraft.world.level.material.FluidState getFluidState(
                      BlockPos position) {
                    return read(position).getFluidState();
                  }

                  @Override
                  public BlockState setBlockState(BlockPos position, BlockState state, int flags) {
                    BlockState previous = read(position);
                    return write(position, state) ? previous : null;
                  }

                  @Override
                  public int getHeight(
                      net.minecraft.world.level.levelgen.Heightmap.Types type, int x, int z) {
                    return height(type, (key.x() << 4) + x, (key.z() << 4) + z) - 1;
                  }

                  @Override
                  public void markPosForPostProcessing(BlockPos position) {}
                });
      }

      boolean inside(BlockPos pos) {
        return pos.getY() >= level.getMinY()
            && pos.getY() <= level.getMaxY()
            && Math.abs(pos.getY() - origin.getBlockY()) <= (vegetation ? 32 : 16)
            && (vegetation
                ? Math.abs(pos.getX() - origin.getBlockX()) <= radius
                    && Math.abs(pos.getZ() - origin.getBlockZ()) <= radius
                : Terrain.inside(
                    pos.getX() - origin.getBlockX(), pos.getZ() - origin.getBlockZ(), radius, seed))
            && level.getChunkIfLoaded(pos.getX() >> 4, pos.getZ() >> 4) != null;
      }

      BlockState read(BlockPos pos) {
        if (!inside(pos)) {
          if (vegetation) incomplete = true;
          return Blocks.BEDROCK.defaultBlockState();
        }
        BlockState state = staged.get(pos);
        if (state != null) return state;
        BlockState original = level.getBlockState(pos);
        if (original.hasBlockEntity()) return Blocks.BEDROCK.defaultBlockState();
        if (sculk
            && Terrain.sculkPlant(origin.getWorld().getBlockAt(pos.getX(), pos.getY(), pos.getZ())))
          return Blocks.AIR.defaultBlockState();
        // Dark oak's initial trunk test accepts only air/leaves, even though plants are
        // replaceable.
        if (vegetation
            && original.is(net.minecraft.tags.BlockTags.REPLACEABLE_BY_TREES)
            && !original.is(net.minecraft.tags.BlockTags.LEAVES)
            && original.getFluidState().isEmpty()) return Blocks.AIR.defaultBlockState();
        return original;
      }

      boolean write(BlockPos pos, BlockState state) {
        if (!inside(pos) || staged.size() >= 4096) {
          if (vegetation) incomplete = true;
          return false;
        }
        BlockState current = staged.getOrDefault(pos, level.getBlockState(pos));
        if (state.equals(current)) return false;
        if ((state.is(Blocks.PALE_MOSS_BLOCK)
                || state.is(Blocks.PALE_MOSS_CARPET)
                || state.is(Blocks.PALE_HANGING_MOSS))
            && current.is(net.minecraft.tags.BlockTags.LOGS)) return false;
        var block = origin.getWorld().getBlockAt(pos.getX(), pos.getY(), pos.getZ());
        if (!Terrain.convertible(block)
            && !(vegetation && Terrain.treePlant(block))
            && !(sculk && Terrain.sculkPlant(block))) return false;
        if (vegetation
            && Terrain.treePlant(block)
            && block.getBlockData() instanceof org.bukkit.block.data.Bisected plant
            && plant.getHalf() == org.bukkit.block.data.Bisected.Half.BOTTOM) {
          var upper = pos.above();
          if (!inside(upper)) {
            incomplete = true;
            return false;
          }
          var above = origin.getWorld().getBlockAt(upper.getX(), upper.getY(), upper.getZ());
          if (above.getType() == block.getType()
              && above.getBlockData() instanceof org.bukkit.block.data.Bisected top
              && top.getHalf() == org.bukkit.block.data.Bisected.Half.TOP
              && !staged.containsKey(upper)) write(upper, Blocks.AIR.defaultBlockState());
        }
        staged.put(pos.immutable(), state);
        stagedTops.merge(Terrain.columnKey(pos.getX(), pos.getZ()), pos.getY(), Math::max);
        return true;
      }

      public Object invoke(Object proxy, Method method, Object[] raw) throws Throwable {
        Object[] args = raw == null ? new Object[0] : raw;
        return switch (method.getName()) {
          case "toString" -> "MythicItems bounded feature stage";
          case "hashCode" -> System.identityHashCode(proxy);
          case "equals" -> proxy == args[0];
          case "getBlockState" -> read((BlockPos) args[0]);
          case "getFluidState" -> read((BlockPos) args[0]).getFluidState();
          case "getBlockEntity" -> args.length == 2 ? Optional.empty() : null;
          case "isStateAtPosition" ->
              ((java.util.function.Predicate<BlockState>) args[1]).test(read((BlockPos) args[0]));
          case "isFluidAtPosition" ->
              ((java.util.function.Predicate<net.minecraft.world.level.material.FluidState>)
                      args[1])
                  .test(read((BlockPos) args[0]).getFluidState());
          case "getHeightmapPos" -> {
            var position = (BlockPos) args[1];
            yield new BlockPos(
                position.getX(),
                height(
                    (net.minecraft.world.level.levelgen.Heightmap.Types) args[0],
                    position.getX(),
                    position.getZ()),
                position.getZ());
          }
          case "isEmptyBlock" -> read((BlockPos) args[0]).isAir();
          case "setBlock" -> write((BlockPos) args[0], (BlockState) args[1]);
          case "removeBlock", "destroyBlock" ->
              write((BlockPos) args[0], Blocks.AIR.defaultBlockState());
          case "ensureCanWrite" -> inside((BlockPos) args[0]);
          case "hasChunk" -> level.getChunkIfLoaded((int) args[0], (int) args[1]) != null;
          case "getChunk" -> {
            if (args[0] instanceof BlockPos pos) yield chunk(pos.getX() >> 4, pos.getZ() >> 4);
            yield chunk((int) args[0], (int) args[1]);
          }
          case "getHeight" -> {
            if (args.length == 0) yield level.getHeight();
            if (args.length == 2) {
              var position = (BlockPos) args[1];
              yield height(
                  (net.minecraft.world.level.levelgen.Heightmap.Types) args[0],
                  position.getX(),
                  position.getZ());
            }
            yield height(
                (net.minecraft.world.level.levelgen.Heightmap.Types) args[0],
                (int) args[1],
                (int) args[2]);
          }
          case "getLevel", "getMinecraftWorld" -> level;
          case "addFreshEntity", "addFreshEntityWithPassengers" ->
              method.getReturnType() == boolean.class ? false : null;
          case "scheduleTick",
              "playSound",
              "addParticle",
              "levelEvent",
              "gameEvent",
              "updateNeighborsAt",
              "neighborShapeChanged",
              "setCurrentlyGenerating" ->
              null;
          default -> {
            if (method.isDefault()) yield InvocationHandler.invokeDefault(proxy, method, args);
            try {
              yield method.invoke(level, args);
            } catch (InvocationTargetException ex) {
              throw ex.getCause();
            }
          }
        };
      }
    }
    Stage handler = new Stage();
    WorldGenLevel stage =
        (WorldGenLevel)
            Proxy.newProxyInstance(
                WorldGenLevel.class.getClassLoader(),
                new Class<?>[] {WorldGenLevel.class},
                handler);
    boolean placed = false;
    try {
      placed =
          feature.place(
              stage,
              level.getChunkSource().getGenerator(),
              RandomSource.create(seed),
              new BlockPos(origin.getBlockX(), origin.getBlockY(), origin.getBlockZ()));
    } catch (RuntimeException ex) {
      plugin
          .getLogger()
          .warning("Feature " + key + " could not place at this substrate: " + ex.getMessage());
    }
    if (vegetation && (!placed || handler.incomplete)) return Map.of();
    Map<Location, BlockData> result = new LinkedHashMap<>();
    staged.forEach(
        (pos, state) ->
            result.put(
                new Location(origin.getWorld(), pos.getX(), pos.getY(), pos.getZ()),
                CraftBlockData.createData(state)));
    return result;
  }

  @Override
  public boolean veinSupport(org.bukkit.block.Block target, org.bukkit.block.BlockFace face) {
    ServerLevel level = ((CraftWorld) target.getWorld()).getHandle();
    var position = new BlockPos(target.getX(), target.getY(), target.getZ());
    var direction = net.minecraft.core.Direction.valueOf(face.name());
    var adjacent = position.relative(direction);
    if (adjacent.getY() < level.getMinY()
        || adjacent.getY() > level.getMaxY()
        || level.getChunkIfLoaded(adjacent.getX() >> 4, adjacent.getZ() >> 4) == null) return false;
    return net.minecraft.world.level.block.MultifaceBlock.canAttachTo(level, position, direction);
  }

  private static void removeHandler(Channel channel) {
    channel
        .eventLoop()
        .execute(
            () -> {
              if (channel.pipeline().get(HANDLER) != null) channel.pipeline().remove(HANDLER);
            });
  }

  @Override
  public void curseNames() {
    Map<UUID, Map<String, PlayerTeam>> next = new HashMap<>();
    for (Player viewer : plugin.getServer().getOnlinePlayers()) {
      Map<String, PlayerTeam> names = new HashMap<>();
      var scoreboard =
          ((org.bukkit.craftbukkit.scoreboard.CraftScoreboard) viewer.getScoreboard()).getHandle();
      for (Player subject : plugin.getServer().getOnlinePlayers()) {
        var heart = plugin.protection.bound(subject);
        if (heart == null
            || !plugin.protection.eligible(subject, heart)
            || !plugin.settings.passive(heart.type)) continue;
        var source = scoreboard.getPlayersTeam(subject.getName());
        var team =
            new PlayerTeam(
                new Scoreboard(),
                "mi_c_" + subject.getUniqueId().toString().replace("-", "").substring(0, 12));
        if (source != null) {
          team.setDisplayName(source.getDisplayName());
          team.setPlayerPrefix(source.getPlayerPrefix());
          team.setPlayerSuffix(source.getPlayerSuffix());
          team.unpackOptions(source.packOptions());
          team.setNameTagVisibility(source.getNameTagVisibility());
          team.setDeathMessageVisibility(source.getDeathMessageVisibility());
          team.setCollisionRule(source.getCollisionRule());
          // Resolve viewer-relative visibility before splitting the client-side team.
          boolean ally = source.getPlayers().contains(viewer.getName());
          if (source.getNameTagVisibility()
              == net.minecraft.world.scores.Team.Visibility.HIDE_FOR_OTHER_TEAMS)
            team.setNameTagVisibility(
                ally
                    ? net.minecraft.world.scores.Team.Visibility.ALWAYS
                    : net.minecraft.world.scores.Team.Visibility.NEVER);
          else if (source.getNameTagVisibility()
              == net.minecraft.world.scores.Team.Visibility.HIDE_FOR_OWN_TEAM)
            team.setNameTagVisibility(
                ally
                    ? net.minecraft.world.scores.Team.Visibility.NEVER
                    : net.minecraft.world.scores.Team.Visibility.ALWAYS);
        }
        team.setColor(Optional.of(heart.type.angel() ? TeamColor.GOLD : TeamColor.RED));
        team.getPlayers().add(subject.getName());
        names.put(subject.getName(), team);
      }
      next.put(viewer.getUniqueId(), Map.copyOf(names));
    }
    var previous = nameOverlays;
    nameOverlays = Map.copyOf(next);
    for (Player viewer : plugin.getServer().getOnlinePlayers()) {
      var before = previous.getOrDefault(viewer.getUniqueId(), Map.of());
      var after = next.getOrDefault(viewer.getUniqueId(), Map.of());
      var scoreboard =
          ((org.bukkit.craftbukkit.scoreboard.CraftScoreboard) viewer.getScoreboard()).getHandle();
      for (var entry : before.entrySet())
        if (!after.containsKey(entry.getKey())) {
          send(viewer, ClientboundSetPlayerTeamPacket.createRemovePacket(entry.getValue()));
          var source = scoreboard.getPlayersTeam(entry.getKey());
          if (source != null)
            send(
                viewer,
                ClientboundSetPlayerTeamPacket.createPlayerPacket(
                    source, entry.getKey(), ClientboundSetPlayerTeamPacket.Action.ADD));
        }
      for (var entry : after.entrySet()) {
        var old = before.get(entry.getKey());
        if (old == null)
          send(
              viewer,
              ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(entry.getValue(), true));
        else if (!old.pack().equals(entry.getValue().pack()))
          send(
              viewer,
              ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(entry.getValue(), false));
      }
    }
  }

  @Override
  public void holyLightning(org.bukkit.entity.LivingEntity target) {
    target.getWorld().strikeLightningEffect(target.getLocation());
  }

  @Override
  public void close() {
    var overlays = nameOverlays;
    nameOverlays = Map.of();
    for (Player p : plugin.getServer().getOnlinePlayers()) {
      var scoreboard =
          ((org.bukkit.craftbukkit.scoreboard.CraftScoreboard) p.getScoreboard()).getHandle();
      for (var entry : overlays.getOrDefault(p.getUniqueId(), Map.of()).entrySet()) {
        send(p, ClientboundSetPlayerTeamPacket.createRemovePacket(entry.getValue()));
        var original = scoreboard.getPlayersTeam(entry.getKey());
        if (original != null)
          send(
              p,
              ClientboundSetPlayerTeamPacket.createPlayerPacket(
                  original, entry.getKey(), ClientboundSetPlayerTeamPacket.Action.ADD));
      }
    }
    revivals.clear();
    skulls.clear();
    skullPowers = Map.of();
    for (Player p : plugin.getServer().getOnlinePlayers()) {
      endBeam(p);
      var groups = viewerTeams.get(p.getUniqueId());
      if (groups != null)
        groups
            .keySet()
            .forEach(t -> send(p, ClientboundSetPlayerTeamPacket.createRemovePacket(team(t))));
    }
    channels.values().forEach(NativePaper::removeHandler);
    for (var sensor : sensors.values())
      if (sensor.map.get(SensorType.NEAREST_PLAYERS) == sensor.replacement)
        sensor.map.put(SensorType.NEAREST_PLAYERS, sensor.original);
    beams.clear();
    sensors.clear();
    channels.clear();
    clientWorldLoaded.clear();
    viewerTeams.clear();
    glowing.clear();
  }
}
