package com.mythicitems;

import io.papermc.paper.ban.BanListType;
import java.util.*;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.*;
import org.bukkit.inventory.*;

public final class Protection implements Listener {
  private final MythicItemsPlugin plugin;
  private final Map<UUID, Item> dropped = new HashMap<>();
  private final Map<UUID, Item> pendingDrops = new HashMap<>();
  private final Map<UUID, Long> pendingAcquisitions = new HashMap<>();
  private long ticks;

  Protection(MythicItemsPlugin plugin) {
    this.plugin = plugin;
  }

  public StateStore.Artifact carried(Player p) {
    for (var stack : p.getInventory().getContents()) {
      var a = plugin.items.state(stack);
      if (a != null && a.bountyToken == null) return a;
    }
    var cursor = plugin.items.state(p.getItemOnCursor());
    return cursor != null && cursor.bountyToken == null ? cursor : null;
  }

  /** Cursor custody retains priority, but cannot grant abilities. */
  List<StateStore.Artifact> carriedAll(Player p) {
    Map<UUID, StateStore.Artifact> all = new LinkedHashMap<>();
    for (var stack : p.getInventory().getContents()) {
      var a = plugin.items.state(stack);
      if (a != null
          && a.bountyToken == null
          && (a.holder == null || p.getUniqueId().equals(a.holder))
          && !pendingDrops.containsKey(a.id)) all.put(a.id, a);
    }
    var cursor = plugin.items.state(p.getItemOnCursor());
    if (cursor != null && cursor.bountyToken == null
        && (cursor.holder == null || p.getUniqueId().equals(cursor.holder)))
      all.put(cursor.id, cursor);
    var heart = bound(p);
    if (heart != null) all.putIfAbsent(heart.id, heart);
    return new ArrayList<>(all.values());
  }

  private void initializeOrder(Player p) {
    var all = carriedAll(p);
    // Old saves could enable only one primary; a bound primary was authoritative.
    var heart = bound(p);
    boolean changed = false;
    if (heart != null && !heart.type.child() && heart.acquisitionOrder == 0) {
      heart.acquisitionOrder = plugin.store.nextAcquisitionSequence();
      changed = true;
    }
    if (heart == null) {
      var owned =
          plugin.store.artifacts.values().stream()
              .filter(a -> !a.type.child() && a.bountyToken == null && p.getUniqueId().equals(a.holder))
              .toList();
      if (owned.size() == 1 && owned.getFirst().acquisitionOrder == 0) {
        owned.getFirst().acquisitionOrder = plugin.store.nextAcquisitionSequence();
        changed = true;
      }
    }
    for (var a : all)
      if (a.acquisitionOrder == 0) {
        Long reserved = pendingAcquisitions.get(a.id);
        a.acquisitionOrder = reserved == null ? plugin.store.nextAcquisitionSequence() : reserved;
        changed = true;
      }
    if (changed) plugin.store.save();
  }

  void claim(Player p, StateStore.Artifact a) {
    initializeOrder(p);
    if (a.acquisitionOrder == 0 || a.holder != null && !p.getUniqueId().equals(a.holder))
      a.acquisitionOrder = plugin.store.nextAcquisitionSequence();
    a.holder = p.getUniqueId();
  }

  boolean canEscrow(Player player, StateStore.Artifact a) {
    return a != null && !a.type.heart() && a.bountyToken == null
        && player.getUniqueId().equals(a.holder) && !pendingDrops.containsKey(a.id)
        && !plugin.store.bindings.containsValue(a.id)
        && plugin.items.state(player.getInventory().getItemInMainHand()) == a;
  }

  StateStore.Artifact first(Player p) {
    initializeOrder(p);
    return carriedAll(p).stream()
        .filter(a -> !a.type.child())
        .min(Comparator.comparingLong(a -> a.acquisitionOrder))
        .orElse(null);
  }

  boolean eligible(Player p, StateStore.Artifact a) {
    if (p == null
        || a == null
        || a.bountyToken != null
        || plugin.store.artifacts.get(a.id) != a
        || a.holder != null && !p.getUniqueId().equals(a.holder)) return false;
    if (a.type.child()) return bound(p) == a;
    return first(p) == a
        && (bound(p) == a
            || Arrays.stream(p.getInventory().getContents())
                .anyMatch(stack -> plugin.items.state(stack) == a));
  }

  /** Prefer the enabled primary; an otherwise solitary physical Legend remains discoverable. */
  public StateStore.Artifact inventory(Player p) {
    var a = first(p);
    if (a != null) return eligible(p, a) ? a : null;
    return Arrays.stream(p.getInventory().getContents())
        .map(plugin.items::state)
        .filter(
            child ->
                child != null
                    && child.type.child()
                    && (child.holder == null || p.getUniqueId().equals(child.holder)))
        .findFirst()
        .orElse(null);
  }

  /** Physical hand presence for revival; ordinary vanilla use cannot suppress it. */
  StateStore.Artifact physicallyHeld(Player p) {
    for (var stack :
        List.of(p.getInventory().getItemInMainHand(), p.getInventory().getItemInOffHand())) {
      var a = plugin.items.state(stack);
      if (eligible(p, a) && !a.type.child()) return a;
    }
    return null;
  }

  public StateStore.Artifact held(Player p) {
    var a = plugin.items.state(p.getInventory().getItemInMainHand());
    if (eligible(p, a) && !a.type.child()) return a;
    a = plugin.items.state(p.getInventory().getItemInOffHand());
    if (a == null || a.type.child() || offhandBlocked(p)) return null;
    return eligible(p, a) && !a.type.child() ? a : null;
  }

  boolean offhandBlocked(Player p) {
    var main = p.getInventory().getItemInMainHand();
    return !Items.empty(main)
        && Items.type(main) == null
        && plugin.nativeBridge.usableOnBlock(main);
  }

  boolean mayAcquire(Player p, MythicType type) {
    return !type.heart()
        || bound(p) == null
            && carriedAll(p).stream().noneMatch(a -> a.type.heart())
            && plugin.store.artifacts.values().stream()
                .noneMatch(a -> a.type.heart() && p.getUniqueId().equals(a.holder));
  }

  public StateStore.Artifact bound(Player p) {
    return plugin.store.artifacts.get(plugin.store.bindings.get(p.getUniqueId()));
  }

  public void bind(Player p, StateStore.Artifact a) {
    if (a == null || !a.type.heart()) return;
    if (bound(p) != null && bound(p) != a) return;
    claim(p, a);
    boolean newlyBound = !a.id.equals(plugin.store.bindings.get(p.getUniqueId()));
    plugin.store.bindings.put(p.getUniqueId(), a.id);
    plugin.store.save();
    reconcile(p);
    if (newlyBound && a.type == MythicType.BLAZING)
      p.sendMessage(
          Items.text(
              "You are cursed. Infect as many players as possible; each infected soul makes you"
                  + " stronger.",
              a.type.color));
    if (newlyBound && a.type == MythicType.SERAPH)
      p.sendMessage(
          Items.text(
              "Angel's Curse binds you. Share its blessings and spread it through kills.",
              a.type.color));
  }

  public void curse(Player p) {
    curse(p, null);
  }

  public void curse(Player p, StateStore.Artifact parent) {
    if (bound(p) != null) return;
    if (!plugin.settings.on(parent == null ? MythicType.BLAZING : parent.type, "enabled")) return;
    if (!plugin.settings.on(
        parent == null ? MythicType.WITHERED : parent.type.childType(), "enabled")) return;
    var child = plugin.store.create(parent == null ? MythicType.WITHERED : parent.type.childType());
    child.parent = parent == null ? null : parent.id;
    claim(p, child);
    plugin.store.bindings.put(p.getUniqueId(), child.id);
    plugin.store.save();
    p.getWorld()
        .playSound(
            p.getLocation(),
            child.type.angel()
                ? "minecraft:block.beacon.activate"
                : "minecraft:entity.zombie.infect",
            1,
            1);
    String master =
        parent == null || parent.holder == null
            ? "the " + (child.type.angel() ? "Seraph" : "Blazing Wither") + " Heart holder"
            : Optional.ofNullable(plugin.getServer().getOfflinePlayer(parent.holder).getName())
                .orElse("the Blazing Wither Heart holder");
    p.sendMessage(
        Items.text(
            "You are cursed. You must serve " + master + " at all costs.", child.type.color));
    plugin.abilities.refreshInfections();
  }

  /** Replace a child identity atomically in custody; primary hearts are never converted. */
  void convert(Player player, StateStore.Artifact parent) {
    var old = bound(player);
    if (old == null
        || !old.type.child()
        || parent == null
        || old.type.angel() == parent.type.angel()
        || !plugin.settings.on(parent.type.childType(), "enabled")) return;
    var child = plugin.store.create(parent.type.childType());
    child.parent = parent.id;
    child.holder = player.getUniqueId();
    plugin.store.bindings.put(player.getUniqueId(), child.id);
    plugin.store.artifacts.remove(old.id);
    try {
      plugin.store.save();
    } catch (RuntimeException ex) {
      plugin.store.artifacts.remove(child.id);
      plugin.store.artifacts.put(old.id, old);
      plugin.store.bindings.put(player.getUniqueId(), old.id);
      throw ex;
    }
    remove(player, old.id);
    plugin.abilities.clearUndead(player);
    plugin.angels.clear(player);
    player
        .getWorld()
        .playSound(
            player.getLocation(),
            child.type.angel()
                ? "minecraft:block.beacon.activate"
                : "minecraft:entity.zombie.infect",
            1,
            1);
    player.sendMessage(
        Items.text(
            "Your curse has become "
                + (child.type.angel() ? "Angel's Curse." : "the undead curse."),
            child.type.color));
    plugin.abilities.refreshInfections();
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void primaryDeath(PlayerDeathEvent event) {
    Player bearer = event.getEntity();
    var parent = bound(bearer);
    if (parent == null || !parent.type.heart() || parent.type.child()) return;

    Map<UUID, StateStore.Artifact> destroyed = new LinkedHashMap<>();
    destroyed.put(parent.id, parent);
    for (var a : plugin.store.artifacts.values())
      if (a.type.child() && parent.id.equals(a.parent)) destroyed.put(a.id, a);
    Map<UUID, UUID> removedBindings = new HashMap<>();
    plugin.store.bindings.forEach(
        (player, id) -> {
          if (destroyed.containsKey(id)) removedBindings.put(player, id);
        });
    plugin.store.artifacts.keySet().removeAll(destroyed.keySet());
    plugin.store.bindings.keySet().removeAll(removedBindings.keySet());
    try {
      plugin.store.save();
    } catch (RuntimeException ex) {
      plugin.store.artifacts.putAll(destroyed);
      plugin.store.bindings.putAll(removedBindings);
      throw ex;
    }

    pendingDrops.keySet().removeAll(destroyed.keySet());
    dropped.keySet().removeAll(destroyed.keySet());
    clearDestroyedHeart(bearer);
    removedBindings.remove(bearer.getUniqueId());
    for (UUID id : removedBindings.keySet()) {
      Player follower = plugin.getServer().getPlayer(id);
      if (follower != null) clearDestroyedHeart(follower);
    }
    if (plugin.settings.hardcoreBans()) {
      Map<UUID, String> recipients = new LinkedHashMap<>();
      recipients.put(bearer.getUniqueId(), "You failed to prove yourself worthy.");
      String reason = "You failed to protect " + bearer.getName() + ". Your season is over.";
      for (UUID id : removedBindings.keySet()) recipients.put(id, reason);
      banHardcore(recipients);
    }
    // Invalidated offline/unloaded copies are scrubbed by the normal join/load paths.
    for (World world : plugin.getServer().getWorlds())
      for (Entity entity : world.getEntities()) cleanEntity(entity);
    plugin.abilities.refreshInfections();
  }

  private void clearDestroyedHeart(Player player) {
    cleanInventory(player.getInventory());
    cleanInventory(player.getEnderChest());
    player.setItemOnCursor(scrub(player.getItemOnCursor(), this::invalid));
    plugin.abilities.clearUndead(player);
    plugin.angels.clear(player);
  }

  private void banHardcore(Map<UUID, String> recipients) {
    var server = plugin.getServer();
    var bans = server.getBanList(BanListType.PROFILE);
    for (var recipient : recipients.entrySet()) {
      UUID id = recipient.getKey();
      String reason = recipient.getValue();
      try {
        var profile = server.createProfileExact(id, server.getOfflinePlayer(id).getName());
        var existing = bans.getBanEntry(profile);
        if (existing == null || existing.getExpiration() != null)
          bans.addBan(profile, reason, (Date) null, plugin.getName());
        Player online = server.getPlayer(id);
        if (online != null)
          server.getScheduler().runTask(plugin, () -> {
            if (online.isOnline()) online.kick(Component.text(reason), PlayerKickEvent.Cause.BANNED);
          });
      } catch (RuntimeException ex) {
        plugin.getLogger().log(Level.SEVERE, "Could not apply the Hardcore ban to " + id, ex);
      }
    }
  }

  void remove(Player p, UUID id) {
    for (int slot = 0; slot < p.getInventory().getSize(); slot++)
      if (id.equals(Items.id(p.getInventory().getItem(slot)))) p.getInventory().setItem(slot, null);
    if (id.equals(Items.id(p.getItemOnCursor()))) p.setItemOnCursor(null);
  }

  void drop(Location location, StateStore.Artifact a) {
    a.holder = null;
    a.acquisitionOrder = 0;
    remember(a, location);
    plugin.store.save();
    var item = location.getWorld().dropItemNaturally(location, plugin.items.make(a));
    dropped.put(a.id, item);
  }

  private void remember(StateStore.Artifact a, Location l) {
    a.world = l.getWorld().getName();
    a.x = l.getX();
    a.y = l.getY();
    a.z = l.getZ();
  }

  void tick() {
    ticks++;
    for (Player p : plugin.getServer().getOnlinePlayers()) if (!p.isDead()) reconcile(p);
    if (ticks % 20 == 0) auditGround();
  }

  boolean mayRecover(ItemStack stack) {
    if (!plugin.isEnabled()) return false;
    var a = plugin.items.state(stack);
    if (a == null
        || a.holder != null
        || a.bountyToken != null
        || pendingDrops.containsKey(a.id)
        || plugin.store.bindings.containsValue(a.id)) return false;
    for (Player p : plugin.getServer().getOnlinePlayers()) {
      for (ItemStack carried : p.getInventory().getContents())
        if (plugin.items.state(carried) == a) return false;
      if (plugin.items.state(p.getItemOnCursor()) == a) return false;
    }
    var existing = dropped.get(a.id);
    return existing == null
        || !existing.isValid()
        || plugin.items.state(existing.getItemStack()) != a;
  }

  void auditGround() {
    dropped.entrySet().removeIf(e -> !e.getValue().isValid());
    for (World world : plugin.getServer().getWorlds())
      for (Item item : world.getEntitiesByClass(Item.class)) {
        if (Items.type(item.getItemStack()) == null) continue;
        var a = plugin.items.state(item.getItemStack());
        if (a != null && pendingDrops.get(a.id) == item) continue;
        if (a == null || a.bountyToken != null || a.holder != null
            || plugin.store.bindings.containsValue(a.id)) {
          discard(item);
          continue;
        }
        Item canonical = dropped.get(a.id);
        if (canonical != null
            && canonical.isValid()
            && plugin.items.state(canonical.getItemStack()) == a
            && canonical != item) {
          discard(item);
          continue;
        }
        dropped.put(a.id, item);
        plugin.nativeBridge.glow(item, a.type);
      }
  }

  String recover(MythicType type) {
    Set<MythicType> types =
        type.heart() && !type.child() ? EnumSet.of(type, type.childType()) : EnumSet.of(type);
    Set<UUID> ids = new HashSet<>();
    for (var a : plugin.store.artifacts.values()) if (types.contains(a.type)) ids.add(a.id);
    Map<UUID, StateStore.Artifact> previous = new LinkedHashMap<>(plugin.store.artifacts);
    Map<UUID, UUID> bindings = new HashMap<>(plugin.store.bindings);
    plugin.store.artifacts.keySet().removeAll(ids);
    plugin.store.bindings.values().removeIf(ids::contains);
    if (!type.child()) plugin.store.pendingAllowanceResets.add(type);
    try {
      plugin.store.save();
    } catch (RuntimeException ex) {
      plugin.store.artifacts.putAll(previous);
      plugin.store.bindings.clear();
      plugin.store.bindings.putAll(bindings);
      plugin.store.pendingAllowanceResets.remove(type);
      throw ex;
    }
    // Persist invalidation and the allowance reset before optional physical cleanup.
    plugin.resetAllowance(type);
    pendingDrops.keySet().removeAll(ids);
    plugin.abilities.purge(type);
    for (Player p : plugin.getServer().getOnlinePlayers()) {
      removeTypes(p.getInventory(), types);
      removeTypes(p.getEnderChest(), types);
      Inventory top = p.getOpenInventory().getTopInventory();
      if (top != null
          && (top.getHolder() instanceof org.bukkit.block.BlockState
              || top.getType() == InventoryType.CRAFTING)) removeTypes(top, types);
      p.setItemOnCursor(scrub(p.getItemOnCursor(), stack -> types.contains(Items.type(stack))));
      if (bindings.containsKey(p.getUniqueId()) && ids.contains(bindings.get(p.getUniqueId()))) {
        plugin.abilities.clearUndead(p);
        plugin.angels.clear(p);
        p.sendMessage(Items.text("Your curse has been removed.", type.color));
        p.getWorld()
            .playSound(
                p.getLocation(),
                type.angel()
                    ? "minecraft:block.beacon.deactivate"
                    : "minecraft:entity.zombie_villager.cure",
                1,
                1);
      }
    }
    for (World w : plugin.getServer().getWorlds()) {
      for (Chunk chunk : w.getLoadedChunks())
        for (var block : chunk.getTileEntities())
          if (block instanceof InventoryHolder holder) {
            removeTypes(holder.getInventory(), types);
          }
      for (Entity entity : w.getEntities()) {
        if (entity instanceof Item item && types.contains(Items.type(item.getItemStack())))
          discard(item);
        else if (entity instanceof ItemDisplay display
            && types.contains(Items.type(display.getItemStack()))) display.remove();
        else if (entity instanceof ItemFrame frame && types.contains(Items.type(frame.getItem())))
          frame.setItem(null);
        else cleanEntity(entity);
      }
    }
    auditGround();
    plugin.abilities.refreshInfections();
    var offline = plugin.nativeBridge.removeOfflineItems(types);
    plugin.menus.refreshViews();
    return "Removed "
        + type.title
        + " from circulation: "
        + ids.size()
        + " identities invalidated. "
        + "Online copies and loaded item entities removed; "
        + offline.items()
        + " offline saved copies removed. "
        + (type.child()
            ? "Children cleared; parent retained. "
            : "This mythic can be crafted again. ")
        + "Unloaded copies are invalid and will be deleted on load."
        + (offline.failures() == 0
            ? ""
            : " Offline cleanup failed for " + offline.failures() + " files; see the server log.");
  }

  private int removeTypes(Inventory inventory, Set<MythicType> types) {
    if (inventory == null) return 0;
    int removed = 0;
    for (int i = 0; i < inventory.getSize(); i++) {
      var stack = inventory.getItem(i);
      var cleaned = scrub(stack, item -> types.contains(Items.type(item)));
      if (!Objects.equals(stack, cleaned)) {
        inventory.setItem(i, cleaned);
        removed++;
      }
    }
    return removed;
  }

  /** Also removes copies hidden in bundles or container items by creative actions. */
  private ItemStack scrub(ItemStack stack, java.util.function.Predicate<ItemStack> remove) {
    return scrub(stack, remove, 0);
  }

  private ItemStack scrub(
      ItemStack stack, java.util.function.Predicate<ItemStack> remove, int depth) {
    if (Items.empty(stack)) return stack;
    stack = Items.retireEdibleShard(stack);
    if (remove.test(stack)) return null;
    if (depth >= 64) return stack;
    var meta = stack.getItemMeta();
    if (!(meta instanceof org.bukkit.inventory.meta.BundleMeta)
        && !(meta instanceof org.bukkit.inventory.meta.BlockStateMeta)) return stack;
    var result = stack.clone();
    if (meta instanceof org.bukkit.inventory.meta.BundleMeta bundle) {
      List<ItemStack> contents = new ArrayList<>();
      for (var item : bundle.getItems()) {
        var cleaned = scrub(item, remove, depth + 1);
        if (!Items.empty(cleaned)) contents.add(cleaned);
      }
      bundle.setItems(contents);
      result.setItemMeta(bundle);
    } else if (meta instanceof org.bukkit.inventory.meta.BlockStateMeta container
        && container.hasBlockState()
        && container.getBlockState() instanceof InventoryHolder) {
      var state = container.getBlockState();
      var inventory = ((InventoryHolder) state).getInventory();
      for (int slot = 0; slot < inventory.getSize(); slot++)
        inventory.setItem(slot, scrub(inventory.getItem(slot), remove, depth + 1));
      container.setBlockState(state);
      result.setItemMeta(container);
    }
    return result;
  }

  private void cleanInventory(Inventory inventory) {
    if (inventory == null) return;
    for (int i = 0; i < inventory.getSize(); i++) {
      ItemStack stack = inventory.getItem(i);
      var cleaned = scrub(stack, this::invalid);
      if (!Objects.equals(stack, cleaned)) inventory.setItem(i, cleaned);
    }
  }

  private void cleanChunk(Chunk chunk) {
    for (var state : chunk.getTileEntities())
      if (state instanceof InventoryHolder holder) cleanInventory(holder.getInventory());
  }

  private boolean invalid(ItemStack stack) {
    if (Items.type(stack) == null) return false;
    var a = plugin.items.state(stack);
    return a == null || a.bountyToken != null;
  }

  private void cleanEntity(Entity entity) {
    if (entity instanceof InventoryHolder holder && !(entity instanceof Player))
      cleanInventory(holder.getInventory());
    if (entity instanceof Item item) {
      var cleaned = scrub(item.getItemStack(), this::invalid);
      if (Items.empty(cleaned)) discard(item);
      else if (!item.getItemStack().equals(cleaned)) item.setItemStack(cleaned);
    }
    if (entity instanceof ItemDisplay display) {
      var original = display.getItemStack();
      var cleaned = scrub(original, this::invalid);
      if (!Objects.equals(original, cleaned)) {
        if (Items.empty(cleaned)) display.remove();
        else display.setItemStack(cleaned);
      }
    }
    if (entity instanceof ItemFrame frame) {
      var cleaned = scrub(frame.getItem(), this::invalid);
      if (!Objects.equals(frame.getItem(), cleaned)) frame.setItem(cleaned);
    }
    if (entity instanceof LivingEntity living
        && !(entity instanceof Player)
        && living.getEquipment() != null) {
      var equipment = living.getEquipment();
      for (var slot :
          List.of(
              EquipmentSlot.HAND,
              EquipmentSlot.OFF_HAND,
              EquipmentSlot.HEAD,
              EquipmentSlot.CHEST,
              EquipmentSlot.LEGS,
              EquipmentSlot.FEET)) {
        var cleaned = scrub(equipment.getItem(slot), this::invalid);
        if (!Objects.equals(equipment.getItem(slot), cleaned)) equipment.setItem(slot, cleaned);
      }
    }
  }

  @EventHandler
  public void chunkLoad(ChunkLoadEvent event) {
    cleanChunk(event.getChunk());
  }

  @EventHandler
  public void inventoryOpened(InventoryOpenEvent event) {
    if (event.getInventory().getHolder() instanceof org.bukkit.block.BlockState
        || event.getInventory().getType() == InventoryType.ENDER_CHEST)
      cleanInventory(event.getInventory());
  }

  private void storeOrDrop(Player player, ItemStack displaced) {
    var remaining = displaced.clone();
    var inventory = player.getInventory();
    var storage = inventory.getStorageContents();
    int maximum = Math.min(remaining.getMaxStackSize(), inventory.getMaxStackSize());
    for (int slot = 0; slot < storage.length && remaining.getAmount() > 0; slot++) {
      var stack = storage[slot];
      if (!Items.empty(stack) && stack.isSimilar(remaining)) {
        int moved = Math.min(remaining.getAmount(), Math.max(0, maximum - stack.getAmount()));
        var merged = stack.clone();
        merged.setAmount(stack.getAmount() + moved);
        inventory.setItem(slot, merged);
        remaining.setAmount(remaining.getAmount() - moved);
      }
    }
    for (int slot = 0; slot < storage.length && remaining.getAmount() > 0; slot++) {
      if (Items.empty(storage[slot])) {
        int moved = Math.min(maximum, remaining.getAmount());
        var placed = remaining.clone();
        placed.setAmount(moved);
        inventory.setItem(slot, placed);
        remaining.setAmount(remaining.getAmount() - moved);
      }
    }
    if (remaining.getAmount() > 0)
      player.getWorld().dropItemNaturally(player.getLocation(), remaining);
  }

  private void reconcile(Player p) {
    var bound = bound(p);
    initializeOrder(p);
    Set<UUID> seen = new HashSet<>();
    for (int slot = 0; slot < p.getInventory().getSize(); slot++) {
      ItemStack stack = p.getInventory().getItem(slot);
      var retired = Items.retireEdibleShard(stack);
      if (retired != stack) {
        p.getInventory().setItem(slot, retired);
        stack = retired;
      }
      if (Items.type(stack) == null) continue;
      var a = plugin.items.state(stack);
      if (a == null || a.bountyToken != null
          || (a.holder != null && !a.holder.equals(p.getUniqueId())) || !seen.add(a.id)) {
        p.getInventory().setItem(slot, null);
        continue;
      }
      if (bound != null && a.type.heart() && !a.id.equals(bound.id)) {
        p.getInventory().setItem(slot, null);
        drop(p.getLocation(), a);
        continue;
      }
      stack.setAmount(1);
      claim(p, a);
      remember(a, p.getLocation());
      if (a.type.heart() && bound == null) {
        plugin.store.bindings.put(p.getUniqueId(), a.id);
        bound = a;
        plugin.store.save();
      }
      if (ticks % 20 == 0) plugin.items.refresh(stack);
    }
    ItemStack cursor = p.getItemOnCursor();
    var cur = plugin.items.state(cursor);
    if (Items.type(cursor) != null) {
      if (cur == null
          || cur.bountyToken != null
          || seen.contains(cur.id)
          || (cur.holder != null && !cur.holder.equals(p.getUniqueId()))) p.setItemOnCursor(null);
      else if (bound != null && cur.type.heart() && !cur.id.equals(bound.id)) {
        p.setItemOnCursor(null);
        drop(p.getLocation(), cur);
      } else {
        claim(p, cur);
        if (cur.type.heart()) {
          bound = cur;
          plugin.store.bindings.put(p.getUniqueId(), cur.id);
          plugin.store.save();
        }
      }
    }
    if (bound != null) {
      UUID id = bound.id;
      ItemStack off = p.getInventory().getItemInOffHand().clone();
      if (!id.equals(Items.id(off))) {
        if (!Items.empty(off)) {
          p.getInventory().setItemInOffHand(null);
          storeOrDrop(p, off);
        }
        remove(p, id);
        p.getInventory().setItemInOffHand(plugin.items.make(bound));
      }
    }
    // Commands and foreign inventory edits have no general cancellable event. Restore an
    // authoritative held artifact if it vanished without a drop.
    for (var a : plugin.store.artifacts.values())
      if (p.getUniqueId().equals(a.holder)
          && a.bountyToken == null
          && !pendingDrops.containsKey(a.id)
          && !seen.contains(a.id)
          && (cur == null || !cur.id.equals(a.id))
          && (bound == null || !bound.id.equals(a.id))) {
        var leftovers = p.getInventory().addItem(plugin.items.make(a));
        if (!leftovers.isEmpty()) drop(p.getLocation(), a);
      }
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void pickup(EntityPickupItemEvent e) {
    ItemStack stack = e.getItem().getItemStack();
    if (Items.type(stack) == null) return;
    if (!(e.getEntity() instanceof Player p)) {
      e.setCancelled(true);
      return;
    }
    var a = plugin.items.state(stack);
    if (a == null || a.bountyToken != null || a.holder != null || !mayAcquire(p, a.type)) {
      e.setCancelled(true);
      return;
    }
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void pickedUp(EntityPickupItemEvent e) {
    var a = plugin.items.state(e.getItem().getItemStack());
    if (a == null || !(e.getEntity() instanceof Player p)) return;
    initializeOrder(p);
    long order =
        pendingAcquisitions.computeIfAbsent(
            a.id, ignored -> plugin.store.nextAcquisitionSequence());
    plugin
        .getServer()
        .getScheduler()
        .runTask(
            plugin,
            () -> {
              pendingAcquisitions.remove(a.id, order);
              if (e.isCancelled() || plugin.store.artifacts.get(a.id) != a
                  || a.bountyToken != null || !p.isOnline()) return;
              boolean delivered =
                  Arrays.stream(p.getInventory().getContents())
                      .anyMatch(stack -> plugin.items.state(stack) == a);
              if (!delivered) return;
              a.acquisitionOrder = order;
              claim(p, a);
              dropped.remove(a.id);
              plugin.store.save();
              if (a.type.heart()) bind(p, a);
            });
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void spawn(ItemSpawnEvent e) {
    var a = plugin.items.state(e.getEntity().getItemStack());
    if (a == null || a.bountyToken != null) {
      if (Items.type(e.getEntity().getItemStack()) != null) {
        e.setCancelled(true);
        discard(e.getEntity());
      }
      return;
    }
    var old = dropped.get(a.id);
    if (old != null
        && old.isValid()
        && plugin.items.state(old.getItemStack()) != null
        && !old.getUniqueId().equals(e.getEntity().getUniqueId())) {
      e.setCancelled(true);
      discard(e.getEntity());
      return;
    }
    if (a.holder != null) {
      Player p = plugin.getServer().getPlayer(a.holder);
      if (plugin.store.bindings.containsValue(a.id)
          || p == null
          || !p.isDead() && carriedAll(p).stream().anyMatch(owned -> owned == a)) {
        e.setCancelled(true);
        discard(e.getEntity());
        return;
      }
    }
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void spawned(ItemSpawnEvent e) {
    var a = plugin.items.state(e.getEntity().getItemStack());
    if (a == null) return;
    stageDrop(a, e.getEntity());
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void drop(PlayerDropItemEvent e) {
    var a = plugin.items.state(e.getItemDrop().getItemStack());
    if (a == null) return;
    if (a.type.heart()) {
      e.setCancelled(true);
      return;
    }
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void dropped(PlayerDropItemEvent e) {
    var a = plugin.items.state(e.getItemDrop().getItemStack());
    if (a == null) return;
    stageDrop(a, e.getItemDrop());
  }

  private void stageDrop(StateStore.Artifact a, Item item) {
    if (a.bountyToken != null) {
      discard(item);
      return;
    }
    Item previous = pendingDrops.putIfAbsent(a.id, item);
    if (previous == item) return;
    if (previous != null) {
      if (previous.isValid()) {
        discard(item);
        return;
      }
      pendingDrops.put(a.id, item);
    }
    plugin.getServer().getScheduler().runTask(plugin, () -> confirmDrop(a, item));
  }

  private void confirmDrop(StateStore.Artifact a, Item item) {
    if (!pendingDrops.remove(a.id, item)) return;
    if (!item.isValid() || plugin.items.state(item.getItemStack()) != a) return;
    if (a.bountyToken != null || plugin.store.bindings.containsValue(a.id)) {
      discard(item);
      return;
    }
    for (Player p : plugin.getServer().getOnlinePlayers())
      if (Arrays.stream(p.getInventory().getContents())
              .anyMatch(stack -> plugin.items.state(stack) == a)
          || plugin.items.state(p.getItemOnCursor()) == a) {
        discard(item);
        return;
      }
    a.holder = null;
    a.acquisitionOrder = 0;
    remember(a, item.getLocation());
    dropped.put(a.id, item);
    plugin.nativeBridge.glow(item, a.type);
    plugin.store.save();
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void swap(PlayerSwapHandItemsEvent e) {
    if (bound(e.getPlayer()) != null) e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void click(InventoryClickEvent e) {
    if (!(e.getWhoClicked() instanceof Player p)) return;
    boolean heart = bound(p) != null;
    if (heart
        && (e.getSlot() == 40 && e.getClickedInventory() == p.getInventory()
            || e.getClick() == ClickType.SWAP_OFFHAND
            || Items.type(e.getCurrentItem()) != null && Items.type(e.getCurrentItem()).heart()
            || Items.type(e.getCursor()) != null && Items.type(e.getCursor()).heart())) {
      e.setCancelled(true);
      return;
    }
    if (e instanceof InventoryCreativeEvent
        && (Items.type(e.getCursor()) != null || Items.type(e.getCurrentItem()) != null)) {
      e.setCancelled(true);
      return;
    }
    if (e.getClickedInventory() != p.getInventory()
        && Items.type(e.getCurrentItem()) != null
        && Items.type(e.getCurrentItem()).heart()
        && e.getSlotType() != InventoryType.SlotType.RESULT) e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void drag(InventoryDragEvent e) {
    if (e.getWhoClicked() instanceof Player p
        && bound(p) != null
        && (Items.type(e.getOldCursor()) != null && Items.type(e.getOldCursor()).heart()
            || e.getInventorySlots().contains(40))) e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void prepare(PrepareItemCraftEvent e) {
    for (var s : e.getInventory().getMatrix())
      if (Items.type(s) != null) {
        e.getInventory().setResult(null);
        return;
      }
    var t = Items.type(e.getInventory().getResult());
    if (t != null
        && (!(e.getRecipe() instanceof Keyed key)
            || !key.getKey()
                .equals(new NamespacedKey("configurablecrafts", "recipe/mythic_" + t.key))))
      e.getInventory().setResult(null);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void craft(CraftItemEvent e) {
    var t = Items.type(e.getCurrentItem());
    if (t != null
        && (!(e.getRecipe() instanceof Keyed key)
            || !key.getKey()
                .equals(new NamespacedKey("configurablecrafts", "recipe/mythic_" + t.key))))
      e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void automated(org.bukkit.event.block.CrafterCraftEvent e) {
    if (Items.type(e.getResult()) != null) e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void consume(PlayerItemConsumeEvent e) {
    if (Items.type(e.getItem()) != null) e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void death(PlayerDeathEvent e) {
    Player p = e.getEntity();
    var b = bound(p);
    e.getDrops().removeIf(stack -> {
      var a = plugin.items.state(stack);
      return b != null && b.id.equals(Items.id(stack)) || a != null && a.bountyToken != null;
    });
    if (b != null && !b.type.child())
      e.getItemsToKeep().removeIf(stack -> b.id.equals(Items.id(stack)));
    if (!e.getKeepInventory())
      for (var s : e.getDrops()) {
        var a = plugin.items.state(s);
        if (a != null) {
          a.holder = null;
          a.acquisitionOrder = 0;
          remember(a, p.getLocation());
        }
      }
    plugin.store.save();
  }

  @EventHandler
  public void respawn(PlayerRespawnEvent e) {
    plugin.getServer().getScheduler().runTask(plugin, () -> reconcile(e.getPlayer()));
  }

  @EventHandler
  public void join(PlayerJoinEvent e) {
    plugin
        .getServer()
        .getScheduler()
        .runTask(
            plugin,
            () -> {
              cleanInventory(e.getPlayer().getInventory());
              cleanInventory(e.getPlayer().getEnderChest());
              reconcile(e.getPlayer());
              auditGround();
            });
  }

  private void discard(Item item) {
    item.getPersistentDataContainer()
        .set(
            new NamespacedKey("itemlock", "authorized_removal"),
            org.bukkit.persistence.PersistentDataType.BYTE,
            (byte) 1);
    item.remove();
  }

  @EventHandler
  public void load(EntitiesLoadEvent e) {
    e.getEntities().forEach(this::cleanEntity);
    for (Entity entity : e.getEntities())
      if (entity instanceof Item item) {
        var a = plugin.items.state(item.getItemStack());
        if (Items.type(item.getItemStack()) != null
            && (a == null || a.holder != null || plugin.store.bindings.containsValue(a.id))) {
          discard(item);
          continue;
        }
        if (a != null) {
          var old = dropped.get(a.id);
          if (old != null
              && old.isValid()
              && plugin.items.state(old.getItemStack()) != null
              && !old.getUniqueId().equals(item.getUniqueId())) discard(item);
          else dropped.put(a.id, item);
        }
      }
  }

  @EventHandler
  public void unload(EntitiesUnloadEvent e) {
    boolean changed = false;
    for (Entity entity : e.getEntities())
      if (entity instanceof Item item) {
        var a = plugin.items.state(item.getItemStack());
        if (a != null) {
          remember(a, item.getLocation());
          dropped.remove(a.id, item);
          changed = true;
        }
      }
    if (changed) plugin.store.queueSave();
  }
}
