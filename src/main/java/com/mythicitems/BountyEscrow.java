package com.mythicitems;

import java.sql.SQLException;
import java.util.*;
import java.util.logging.Level;
import me.vanillabounties.api.MythicCustody;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.ServicePriority;

/** Loaded only when the optional VanillaBounties ledger is present. */
final class BountyEscrow implements MythicCustody {
  private final MythicItemsPlugin plugin;
  private final Set<UUID> waitingForSpace = new HashSet<>();

  private BountyEscrow(MythicItemsPlugin plugin) {
    this.plugin = plugin;
  }

  static void connect(MythicItemsPlugin plugin) {
    var services = plugin.getServer().getServicesManager();
    if (services.load(Ledger.class) == null) return;
    var custody = new BountyEscrow(plugin);
    services.register(MythicCustody.class, custody, plugin, ServicePriority.Normal);
    custody.reconcileAll();
    plugin.getServer().getScheduler().runTaskTimer(plugin, custody::reconcileAll, 100, 100);
  }

  @Override
  public UUID reserve(Player placer, ItemStack item) {
    var a = plugin.items.state(item);
    if (item.getAmount() != 1 || !plugin.protection.canEscrow(placer, a)
        || plugin.getServer().getServicesManager().load(Ledger.class) == null) return null;
    try {
      a.bountyStack = Base64.getEncoder().encodeToString(item.serializeAsBytes());
      a.bountyToken = UUID.randomUUID();
      plugin.store.save();
      return a.bountyToken;
    } catch (RuntimeException ex) {
      a.bountyToken = null;
      a.bountyStack = null;
      plugin.getLogger().log(Level.SEVERE, "Could not reserve mythic bounty " + a.id, ex);
      return null;
    }
  }

  @Override
  public boolean reserved(UUID token, ItemStack item) {
    var a = plugin.items.state(item);
    return a != null && token.equals(a.bountyToken);
  }

  @Override
  public void reconcile(UUID token) {
    for (var a : plugin.store.artifacts.values())
      if (token.equals(a.bountyToken)) {
        reconcile(a);
        return;
      }
  }

  private void reconcileAll() {
    for (var a : List.copyOf(plugin.store.artifacts.values()))
      if (a.bountyToken != null) reconcile(a);
  }

  private void reconcile(StateStore.Artifact a) {
    try {
      var ledger = plugin.getServer().getServicesManager().load(Ledger.class);
      if (ledger == null) return;
      var outcome = ledger.outcome(a.bountyToken);
      switch (outcome.state()) {
        case ESCROWED -> {}
        case MISSING -> deliver(a, a.holder);
        case DELIVERED -> deliver(a, outcome.recipient());
        case DELETED -> {
          plugin.store.artifacts.remove(a.id);
          try {
            plugin.store.save();
          } catch (RuntimeException ex) {
            plugin.store.artifacts.put(a.id, a);
            throw ex;
          }
        }
      }
    } catch (RuntimeException | SQLException ex) {
      plugin.getLogger().log(Level.WARNING, "Could not reconcile mythic bounty " + a.id, ex);
    }
  }

  private void deliver(StateStore.Artifact a, UUID recipient) {
    Player player = recipient == null ? null : plugin.getServer().getPlayer(recipient);
    if (player == null || player.isDead()) return;
    var inv = player.getInventory();
    int slot = inv.firstEmpty();
    for (int i = 0; i < inv.getSize(); i++) {
      if (plugin.items.state(inv.getItem(i)) == a) {
        slot = i;
        break;
      }
    }
    if (slot < 0) {
      if (waitingForSpace.add(a.bountyToken))
        player.sendMessage("Make room in your inventory to receive your mythic bounty item.");
      return;
    }
    var stack = ItemStack.deserializeBytes(Base64.getDecoder().decode(a.bountyStack));
    if (plugin.items.state(stack) != a)
      throw new IllegalStateException("Escrow stack does not match " + a.id);
    inv.setItem(slot, stack);
    for (int i = 0; i < inv.getSize(); i++)
      if (i != slot && a.id.equals(Items.id(inv.getItem(i)))) inv.setItem(i, null);
    if (a.id.equals(Items.id(player.getItemOnCursor()))) player.setItemOnCursor(null);
    // The ledger outcome can be replayed until both the recipient inventory and custody are durable.
    player.saveData();
    UUID previousHolder = a.holder;
    long previousOrder = a.acquisitionOrder;
    UUID token = a.bountyToken;
    String snapshot = a.bountyStack;
    a.holder = recipient;
    if (!recipient.equals(previousHolder)) a.acquisitionOrder = plugin.store.nextAcquisitionSequence();
    a.bountyToken = null;
    a.bountyStack = null;
    try {
      plugin.store.save();
      waitingForSpace.remove(token);
    } catch (RuntimeException ex) {
      a.holder = previousHolder;
      a.acquisitionOrder = previousOrder;
      a.bountyToken = token;
      a.bountyStack = snapshot;
      throw ex;
    }
  }
}
