package com.mythicitems.testing;

import static com.mythicitems.testing.NativeChecks.*;

import com.mythicitems.*;
import java.sql.Connection;
import java.util.*;
import me.vanillabounties.BountyService;
import me.vanillabounties.api.MythicCustody;
import me.vanillabounties.model.*;
import me.vanillabounties.storage.BountyDatabase;
import net.minecraft.server.level.ServerPlayer;
import org.bukkit.*;
import org.bukkit.block.Biome;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftMob;
import org.bukkit.entity.*;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.*;
import org.bukkit.util.Vector;

final class MythicPatchChecks {
  private static final UUID RESTART_RECIPIENT = UUID.fromString("2ee9c87e-1adf-4ffc-b8ec-b125b732dbfb");
  private static final NamespacedKey MARK = new NamespacedKey("test", "bounty_marker");
  private final NativeChecks suite;
  private final MythicItemsPlugin mythics;
  private final World world;

  MythicPatchChecks(NativeChecks suite) {
    this.suite = suite;
    mythics = suite.mythics;
    world = suite.getServer().getWorlds().getFirst();
  }

  void run(String check) throws Exception {
    require(suite.getServer().getOnlinePlayers().isEmpty(), "empty isolated server required");
    try {
      switch (check) {
        case "mythicpatch" -> gameplay();
        case "mythicpatchbounty" -> bounty();
        case "mythicpatchbountyreload" -> reloadBounty();
        default -> throw new IllegalArgumentException(check);
      }
    } finally {
      call(suite, "clearFakes", new Class[] {});
    }
  }

  private ServerPlayer fake(UUID id, String name, double x, double y) throws Exception {
    var player = (ServerPlayer) call(suite, "fake",
        new Class[] {UUID.class, String.class, World.class, double.class, double.class, double.class},
        id, name, world, x, y, .5);
    call(player.connection, "markClientLoaded", new Class[] {});
    player.getBukkitEntity().addAttachment(suite, "mythicitems.use", true);
    return player;
  }

  private void gameplay() throws Exception {
    world.setPVP(true);
    for (int x = -8; x <= 10; x++) for (int z = -8; z <= 8; z++) {
      world.getBlockAt(x, 198, z).setType(Material.STONE);
      for (int y = 199; y <= 205; y++) world.getBlockAt(x, y, z).setType(Material.AIR);
    }
    var caster = fake(UUID.randomUUID(), "PatchCaster", .5, 199);
    var handle = fake(UUID.randomUUID(), "PatchVictim", 3.5, 199);
    Player owner = caster.getBukkitEntity(), victim = handle.getBukkitEntity();
    Object bridge = field(mythics, "nativeBridge");
    var shield = new ItemStack(Material.SHIELD);
    victim.getInventory().setItemInOffHand(shield);
    victim.setRotation(90, 0);
    handle.setYHeadRot(90);
    victim.startUsingItem(EquipmentSlot.OFF_HAND);
    for (int i = 0; i < 10; i++) handle.doTick();
    require(handle.isBlocking(), "shield must be raised");
    var sculk = new Class[] {Player.class, LivingEntity.class, double.class};
    call(bridge, "sculkPulse", sculk, owner, victim, 4d);
    require(victim.getHealth() == 20, "front shield blocks sculk damage");
    victim.setRotation(-90, 0);
    handle.setYHeadRot(-90);
    victim.getInventory().setChestplate(new ItemStack(Material.NETHERITE_CHESTPLATE));
    call(bridge, "sculkPulse", sculk, owner, victim, 4d);
    require(victim.getHealth() == 16, "sculk bypasses shield when attacking from behind");
    victim.clearActiveItem();
    victim.getInventory().clear();

    suite.grant(victim, MythicType.GUARDIAN);
    Object abilities = field(mythics, "abilities");
    world.setBiome(3, 199, 0, Biome.PLAINS);
    world.setStorm(true);
    ((CraftWorld) world).getHandle().setRainLevel(1f);
    require(victim.isInRain(), "rain fixture is exposed");
    call(abilities, "passives", new Class[] {Player.class}, victim);
    require(victim.hasPotionEffect(PotionEffectType.STRENGTH), "rain grants Tome buffs");
    world.getBlockAt(3, 202, 0).setType(Material.STONE);
    victim.removePotionEffect(PotionEffectType.STRENGTH);
    require(!victim.isInRain(), "roof shelters rain fixture");
    call(abilities, "passives", new Class[] {Player.class}, victim);
    require(!victim.hasPotionEffect(PotionEffectType.STRENGTH), "rain buffs require exposure");
    victim.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, 200, 2));
    require(!victim.hasPotionEffect(PotionEffectType.MINING_FATIGUE), "Tome blocks Mining Fatigue");
    for (Class<? extends Guardian> type : List.of(Guardian.class, ElderGuardian.class)) {
      Guardian guardian = world.spawn(victim.getLocation(), type);
      try {
        ((CraftMob) guardian).getHandle().setTarget(handle, EntityTargetEvent.TargetReason.CLOSEST_PLAYER);
        require(guardian.getTarget() == null, type.getSimpleName() + " ignores Tome in AI targeting");
        // Bukkit's programmatic setter skips the targeting event.
        guardian.setTarget(victim);
        call(abilities, "passives", new Class[] {Player.class}, victim);
        require(guardian.getTarget() == null, type.getSimpleName() + " drops an existing target");
        victim.damage(3, guardian);
        require(victim.getHealth() == 16, "guardians cannot damage the Tome wielder");
        guardian.setTarget(owner);
        require(owner.equals(guardian.getTarget()), "other players remain valid targets");
      } finally {
        guardian.remove();
      }
    }
    world.setStorm(false);
    world.getBlockAt(3, 202, 0).setType(Material.AIR);

    suite.grant(owner, MythicType.TOTEM);
    victim.teleport(new Location(world, 3.5, 203, .5));
    handle.setOnGround(false);
    victim.setVelocity(new Vector(.2, .3, -.2));
    Object wrath = field(abilities, "wrath");
    call(wrath, "start", new Class[] {Player.class}, owner);
    try {
      call(wrath, "tick", new Class[] {});
      Vector pulled = victim.getVelocity();
      require(pulled.getY() < 0 && pulled.getX() == .2 && pulled.getZ() == -.2,
          "Wrath pulls an airborne target down without changing horizontal motion: " + pulled);
      require(world.getNearbyEntitiesByType(EvokerFangs.class, new Location(world, 3.5, 199, .5), .1)
          .stream().anyMatch(fang -> owner.equals(fang.getOwner())), "fang directly beneath target");
    } finally {
      call(wrath, "clear", new Class[] {});
    }
  }

  private BountyService service() throws Exception {
    return (BountyService) field(suite.getServer().getPluginManager().getPlugin("VanillaBounties"), "bountyService");
  }

  private MythicCustody custody() {
    var custody = suite.getServer().getServicesManager().load(MythicCustody.class);
    require(custody != null, "custody provider registered");
    return custody;
  }

  private void bounty() throws Exception {
    Player placer = fake(UUID.randomUUID(), "BountyPlacer", .5, 199).getBukkitEntity();
    Player winner = fake(UUID.randomUUID(), "BountyWinner", 3.5, 199).getBukkitEntity();
    BountyService service = service();
    BountyDatabase db = (BountyDatabase) field(service, "database");
    var target = new KnownPlayer(UUID.randomUUID(), "BountyTarget", 0);
    suite.grant(placer, MythicType.SCULK);
    var item = placer.getInventory().getItemInMainHand();
    item.editPersistentDataContainer(pdc -> pdc.set(MARK, PersistentDataType.STRING, "preserved"));
    UUID id = Items.id(item);
    var artifact = mythics.states().artifacts.get(id);
    artifact.xp = 800;
    artifact.cooldowns.put("active", mythics.states().gameTick + 500);

    try (var sql = ((Connection) field(db, "connection")).createStatement()) {
      sql.execute("CREATE TEMP TRIGGER fail_mythic BEFORE INSERT ON bounties BEGIN SELECT RAISE(ABORT, 'fixture'); END");
      try {
        require(!service.placeBounty(placer, target).success(), "failed insert refuses placement");
        require(count(placer, id) == 1 && artifact.holder.equals(placer.getUniqueId()),
            "failed insert restores original custody");
      } finally {
        sql.execute("DROP TRIGGER fail_mythic");
      }
    }
    require(service.placeBounty(placer, target).success(), "mythic placement");
    Object protection = field(mythics, "protection");
    call(protection, "tick", new Class[] {});
    require(count(placer, id) == 0, "placer does not get escrowed item restored");
    require(!(boolean) call(protection, "mayRecover", new Class[] {ItemStack.class}, item),
        "ItemLock cannot recover escrowed mythic");
    var reward = db.listActiveRewards(target.uuid()).getFirst();
    require(id.equals(Items.id(reward.item())) && reward.escrowToken() != null,
        "bounty row preserves identity and token");
    db.markActiveRewardsClaimable(target.uuid(), winner.getUniqueId(), winner.getName(), 1);
    for (int slot = 0; slot < 36; slot++) winner.getInventory().setItem(slot, new ItemStack(Material.STONE, 64));
    require(!service.claimRewards(winner, target.uuid()).success(), "full inventory leaves claim retryable");
    winner.getInventory().clear();
    require(service.claimRewards(winner, target.uuid()).success(), "bounty claim");
    call(protection, "tick", new Class[] {});
    require(count(winner, id) == 1 && count(placer, id) == 0
        && winner.getUniqueId().equals(artifact.holder) && artifact.xp == 800
        && artifact.cooldowns.containsKey("active"), "exactly one item and preserved state");
    var received = winner.getInventory().getItemInMainHand();
    ((Items) field(mythics, "items")).refresh(received);
    require("preserved".equals(received.getPersistentDataContainer().get(MARK, PersistentDataType.STRING)),
        "custom metadata survives claim and refresh");
    require(!service.claimRewards(winner, target.uuid()).success(), "claim cannot be repeated");
    require(!service.addAutoBountyTemplate(0, received), "mythic auto-bounty rejected");

    var legacy = new KnownPlayer(UUID.randomUUID(), "LegacyTarget", 0);
    db.insertActiveBounty(legacy, placer.getUniqueId(), placer.getName(), item, 1);
    db.markActiveRewardsClaimable(legacy.uuid(), placer.getUniqueId(), placer.getName(), 1);
    require(!service.claimRewards(placer, legacy.uuid()).success(), "legacy row cannot duplicate mythic");

    require(service.placeBounty(winner, target).success(), "second placement for refund");
    require(service.clearActiveBounties(target.uuid(), BountyService.ClearMode.REFUND).refunded() == 1
        && count(winner, id) == 1, "refund delivers the same identity");
    require(service.placeBounty(winner, target).success(), "third placement for delete");
    service.clearActiveBounties(target.uuid(), BountyService.ClearMode.DELETE);
    require(count(winner, id) == 0 && !mythics.states().artifacts.containsKey(id), "delete retires escrow");

    suite.grant(placer, MythicType.SERAPH);
    var bound = placer.getInventory().getItemInOffHand();
    require(custody().reserve(placer, bound) == null, "bound heart rejected");
    suite.grant(winner, MythicType.DIAL);
    var restartItem = winner.getInventory().getItemInMainHand();
    UUID token = custody().reserve(winner, restartItem);
    require(token != null, "restart fixture reserved");
    winner.getInventory().setItemInMainHand(null);
    db.insertActiveBounty(target, winner.getUniqueId(), winner.getName(), restartItem, 1,
        BountyVisibility.NORMAL, token);
    db.markActiveRewardsClaimable(target.uuid(), RESTART_RECIPIENT, "EscrowRestart", 1);
    var row = db.listClaimableRewards(target.uuid(), RESTART_RECIPIENT).getFirst();
    require(db.markRewardsDelivering(List.of(row.id()), RESTART_RECIPIENT), "restart fixture delivering");
    db.markRewardsClaimed(List.of(row.id()), RESTART_RECIPIENT, 1);
    java.nio.file.Files.createDirectories(suite.getDataFolder().toPath());
    java.nio.file.Files.writeString(suite.getDataFolder().toPath().resolve("escrow-fixture"),
        Items.id(restartItem) + "\n" + token);
  }

  private void reloadBounty() throws Exception {
    var fixture = java.nio.file.Files.readAllLines(suite.getDataFolder().toPath().resolve("escrow-fixture"));
    UUID id = UUID.fromString(fixture.getFirst()), token = UUID.fromString(fixture.get(1));
    Player recipient = fake(RESTART_RECIPIENT, "EscrowRestart", .5, 199).getBukkitEntity();
    require(count(recipient, id) == 0, "restart begins before delivery");
    custody().reconcile(token);
    custody().reconcile(token);
    require(count(recipient, id) == 1
        && RESTART_RECIPIENT.equals(mythics.states().artifacts.get(id).holder),
        "restart replays durable outcome exactly once");
  }

  private static long count(Player player, UUID id) {
    return Arrays.stream(player.getInventory().getContents()).filter(item -> id.equals(Items.id(item))).count();
  }
}
