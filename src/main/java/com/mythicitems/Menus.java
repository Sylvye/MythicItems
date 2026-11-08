package com.mythicitems;

import io.papermc.paper.event.player.AsyncChatEvent;
import java.util.*;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;

final class Menus implements Listener, CommandExecutor, TabCompleter {
  private static final Map<MythicType, Integer> CATALOG_SLOTS =
      Map.of(
          MythicType.GUARDIAN,
          10,
          MythicType.SCULK,
          11,
          MythicType.DIAL,
          12,
          MythicType.REND,
          13,
          MythicType.TOTEM,
          14,
          MythicType.BLAZING,
          16,
          MythicType.WITHERED,
          7,
          MythicType.SERAPH,
          15,
          MythicType.NEPHILIM,
          6,
          MythicType.ZEPHYR,
          17);
  private final MythicItemsPlugin plugin;
  private final Map<UUID, Prompt> prompts = new java.util.concurrent.ConcurrentHashMap<>();

  private record Prompt(MythicType type, Settings.Spec spec, int page, long expires) {}

  private static final class Holder implements InventoryHolder {
    final MythicType type;
    final boolean admin;
    final int page;
    final Inventory inventory;

    Holder(MythicType type, boolean admin, int page) {
      this.type = type;
      this.admin = admin;
      this.page = page;
      inventory =
          Bukkit.createInventory(
              this,
              type == null ? 27 : 54,
              Items.text(
                  type == null ? "Mythic Artifacts" : type.title + (admin ? " · Settings" : ""),
                  type == null ? NamedTextColor.GOLD : type.color));
    }

    public Inventory getInventory() {
      return inventory;
    }
  }

  Menus(MythicItemsPlugin p) {
    plugin = p;
  }

  @Override
  public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
    if (args.length > 0 && args[0].equalsIgnoreCase("give")) {
      give(sender, args);
      return true;
    }
    if (args.length > 0 && args[0].equalsIgnoreCase("recover")) {
      recover(sender, args);
      return true;
    }
    if (args.length > 0 && args[0].equalsIgnoreCase("resetdimension")) {
      if (!sender.hasPermission("mythicitems.admin"))
        sender.sendMessage("Admin permission required.");
      else if (args.length != 1) sender.sendMessage("/mythics resetdimension");
      else
        try {
          sender.sendMessage(plugin.pockets.reset());
        } catch (RuntimeException ex) {
          plugin
              .getLogger()
              .log(java.util.logging.Level.SEVERE, "Pocket dimension reset failed", ex);
          sender.sendMessage("Dimension reset could not finish: " + ex.getMessage());
        }
      return true;
    }
    if (!(sender instanceof Player p)) {
      sender.sendMessage(
          "Use /mythics recover <item>, /mythics give <player> <item>, or /mythics"
              + " resetdimension.");
      return true;
    }
    if (args.length > 0 && args[0].equalsIgnoreCase("status")) {
      var all = plugin.protection.carriedAll(p);
      if (all.isEmpty()) p.sendMessage(Items.text("You carry no mythic.", NamedTextColor.GRAY));
      for (var a : all) {
        String state =
            a.type.child() ? "Legendary" : plugin.protection.eligible(p, a) ? "Enabled" : "Dormant";
        p.sendMessage(
            Items.name(a.type)
                .append(Items.text(" · " + state + " · " + a.id, NamedTextColor.GRAY)));
      }
      return true;
    }
    boolean admin = args.length > 0 && args[0].equalsIgnoreCase("settings");
    if (admin && (!p.isOp() || !p.hasPermission("mythicitems.admin"))) {
      p.sendMessage("You cannot edit mythic settings.");
      return true;
    }
    open(p, null, admin, 0);
    return true;
  }

  private void recover(CommandSender sender, String[] args) {
    if (!sender.hasPermission("mythicitems.admin")) {
      sender.sendMessage("Admin permission required.");
      return;
    }
    MythicType type = args.length == 2 ? MythicType.parse(args[1]) : null;
    if (type == null) {
      sender.sendMessage("/mythics recover <item>");
      return;
    }
    try {
      sender.sendMessage(plugin.protection.recover(type));
    } catch (RuntimeException ex) {
      plugin.getLogger().log(java.util.logging.Level.SEVERE, "Mythic recovery failed", ex);
      sender.sendMessage("Recovery could not finish: " + ex.getMessage());
    }
  }

  private void give(CommandSender sender, String[] args) {
    if (!sender.hasPermission("mythicitems.admin")) {
      sender.sendMessage("Admin permission required.");
      return;
    }
    MythicType type = args.length == 3 ? MythicType.parse(args[2]) : null;
    if (type == null || type.child()) {
      sender.sendMessage("/mythics give <player> <guardian|sculk|dial|rend|totem|blazing|seraph>");
      return;
    }
    Player target = plugin.getServer().getPlayerExact(args[1]);
    if (target == null || !target.isOnline() || target.isDead()) {
      sender.sendMessage("The recipient must be online and alive.");
      return;
    }
    if (!plugin.settings.on(type, "enabled")) {
      sender.sendMessage("This mythic is disabled.");
      return;
    }
    if (!plugin.protection.mayAcquire(target, type)) {
      sender.sendMessage("The recipient is already bound to a heart.");
      return;
    }
    if (plugin.store.crafted.contains(type)
        || plugin.store.artifacts.values().stream().anyMatch(a -> a.type == type)) {
      sender.sendMessage(
          "This mythic already exists or its allowance is spent. Use /mythics recover "
              + type.key
              + " first.");
      return;
    }
    int slot = -1;
    var storage = target.getInventory().getStorageContents();
    for (int i = 0; i < storage.length; i++)
      if (Items.empty(storage[i])) {
        slot = i;
        break;
      }
    var offhand = target.getInventory().getItemInOffHand();
    int remaining = Items.empty(offhand) ? 0 : offhand.getAmount();
    if (type.heart() && remaining > 0) {
      int maximum = Math.min(offhand.getMaxStackSize(), target.getInventory().getMaxStackSize());
      for (var stored : storage) {
        if (Items.empty(stored)) remaining -= maximum;
        else if (stored.isSimilar(offhand)) remaining -= Math.max(0, maximum - stored.getAmount());
      }
    }
    if (type.heart() ? remaining > 0 : slot < 0) {
      sender.sendMessage("Make room in the recipient's inventory first.");
      return;
    }
    var before =
        Arrays.stream(target.getInventory().getContents())
            .map(stack -> stack == null ? null : stack.clone())
            .toArray(ItemStack[]::new);
    StateStore.Artifact artifact = null;
    boolean consumed = false;
    try {
      artifact = plugin.store.create(type);
      if (type == MythicType.REND) artifact.charges = plugin.settings.integer(type, "cap");
      var item = plugin.items.make(artifact);
      String recipe = "mythic_" + type.key;
      String failure =
          plugin.crafts.consumeOwnedAllowance(
              recipe, plugin.crafts.registry().owner(recipe), target.getUniqueId());
      if (failure != null) {
        plugin.store.artifacts.remove(artifact.id);
        plugin.store.save();
        sender.sendMessage(failure);
        return;
      }
      consumed = true;
      plugin.store.crafted.add(type);
      plugin.protection.claim(target, artifact);
      plugin.store.save();
      if (type.heart()) plugin.protection.bind(target, artifact);
      else target.getInventory().setItem(slot, item);
      sender.sendMessage("Gave " + type.title + " to " + target.getName() + ".");
      if (sender != target) target.sendMessage("You received " + type.title + ".");
    } catch (RuntimeException ex) {
      target.getInventory().setContents(before);
      if (artifact != null) {
        plugin.store.artifacts.remove(artifact.id);
        plugin.store.bindings.remove(target.getUniqueId(), artifact.id);
        try {
          plugin.store.save();
        } catch (RuntimeException cleanup) {
          ex.addSuppressed(cleanup);
        }
      }
      plugin.getLogger().log(java.util.logging.Level.SEVERE, "Mythic grant failed", ex);
      sender.sendMessage(
          "Grant failed."
              + (consumed
                  ? " The allowance is spent; use /mythics recover "
                      + type.key
                      + " before retrying."
                  : ""));
    }
  }

  void open(Player p, MythicType type, boolean admin, int page) {
    if (!p.isOp()) {
      type = null;
      admin = false;
      page = 0;
    }
    admin = admin && p.hasPermission("mythicitems.admin");
    if (type != null && !admin && !plugin.settings.on(type, "enabled")) {
      type = null;
      page = 0;
    }
    Holder holder = new Holder(type, admin, page);
    render(holder, p);
    p.openInventory(holder.inventory);
  }

  void refreshViews() {
    for (Player p : plugin.getServer().getOnlinePlayers())
      if (p.getOpenInventory().getTopInventory() != null
          && p.getOpenInventory().getTopInventory().getHolder() instanceof Holder h) {
        if (h.type != null && (!p.isOp() || !h.admin && !plugin.settings.on(h.type, "enabled")))
          openLater(p, null, false, 0);
        else render(h, p);
      }
  }

  private void openLater(Player p, MythicType type, boolean admin, int page) {
    plugin
        .getServer()
        .getScheduler()
        .runTask(
            plugin,
            () -> {
              if (p.isOnline()) open(p, type, admin, page);
            });
  }

  private List<Settings.Spec> visibleSpecs(MythicType type) {
    return plugin.settings.specs(type).stream()
        .filter(s -> !type.child() || !s.key().equals("enabled"))
        .toList();
  }

  private void render(Holder holder, Player viewer) {
    MythicType type = holder.type;
    boolean admin = holder.admin;
    int page = holder.page;
    Inventory inv = Bukkit.createInventory(null, holder.inventory.getSize());
    if (type == null) {
      CATALOG_SLOTS.forEach(
          (t, slot) -> {
            if ((!t.child() || viewer.isOp()) && (admin || plugin.settings.on(t, "enabled"))) {
              var icon = plugin.items.preview(t, viewer);
              if (admin && viewer.isOp() && viewer.hasPermission("mythicitems.admin")) {
                var lore = new ArrayList<>(icon.lore());
                lore.add(
                    Items.text(
                        plugin.settings.on(t, "enabled") ? "Enabled" : "Disabled",
                        NamedTextColor.GRAY));
                lore.add(
                    Items.text(
                        t.child()
                            ? "Controlled by " + t.parentType().title
                            : "Left-click settings; right-click toggle",
                        NamedTextColor.GRAY));
                icon.lore(lore);
              }
              inv.setItem(slot, icon);
            }
          });
      if (viewer.isOp())
        inv.setItem(
            22,
            button(
                Material.COMPARATOR,
                admin ? "Editing global settings" : "View global settings",
                "Click to browse"));
    } else {
      inv.setItem(4, plugin.items.preview(type, viewer));
      var specs = visibleSpecs(type);
      for (int n = page * 12; n < Math.min(specs.size(), (page + 1) * 12); n++) {
        var s = specs.get(n);
        int i = n - page * 12, slot = 10 + i / 4 * 9 + i % 4 * 2;
        double value = plugin.settings.value(type, s.key());
        inv.setItem(
            slot,
            button(
                Material.PAPER,
                s.label() + ": " + Items.format(value),
                admin ? "Left/right: ±" + Items.format(s.step()) : "Admin controlled",
                admin ? "Shift-click: ±" + Items.format(s.step() * 10) : "",
                s.min() + " – " + s.max()));
        inv.setItem(
            slot + 1,
            button(
                Material.NAME_TAG,
                "Enter exact value",
                admin ? "Click, then type in chat" : "Admin controlled"));
      }
      inv.setItem(45, button(Material.ARROW, "Back"));
      if (page > 0) inv.setItem(46, button(Material.ARROW, "Previous page"));
      if ((page + 1) * 12 < specs.size()) inv.setItem(52, button(Material.ARROW, "Next page"));
      if (admin) {
        inv.setItem(
            49, button(Material.BARRIER, "Reset settings", "Restore this item's ability defaults"));
        if (!type.child())
          inv.setItem(
              50, button(Material.CRAFTING_TABLE, "Edit recipe", "Open ConfigurableCrafts"));
      }
    }
    for (int i = 0; i < inv.getSize(); i++)
      if (!Objects.equals(inv.getItem(i), holder.inventory.getItem(i)))
        holder.inventory.setItem(i, inv.getItem(i));
  }

  private ItemStack button(Material material, String title, String... lines) {
    var item = new ItemStack(material);
    var meta = item.getItemMeta();
    meta.displayName(Items.text(title, NamedTextColor.AQUA));
    meta.lore(Arrays.stream(lines).map(s -> Items.text(s, NamedTextColor.GRAY)).toList());
    item.setItemMeta(meta);
    return item;
  }

  @EventHandler
  public void click(InventoryClickEvent e) {
    if (!(e.getView().getTopInventory().getHolder() instanceof Holder h)) return;
    e.setCancelled(true);
    if (!(e.getWhoClicked() instanceof Player p)
        || e.getRawSlot() < 0
        || e.getRawSlot() >= h.inventory.getSize()) return;
    int slot = e.getRawSlot();
    if (!p.isOp()) {
      if (h.type != null || h.admin) openLater(p, null, false, 0);
      return;
    }
    if (h.type == null) {
      for (var entry : CATALOG_SLOTS.entrySet())
        if (slot == entry.getValue()) {
          if (!h.admin && !plugin.settings.on(entry.getKey(), "enabled")) return;
          if (h.admin && entry.getKey().child() && e.isRightClick()) return;
          if (h.admin && p.hasPermission("mythicitems.admin") && e.isRightClick()) {
            try {
              plugin.setEnabled(entry.getKey(), !plugin.settings.on(entry.getKey(), "enabled"));
              p.sendMessage(
                  plugin.settings.on(entry.getKey(), "enabled")
                      ? "Mythic enabled."
                      : "Mythic disabled and recovered.");
            } catch (RuntimeException ex) {
              p.sendMessage("Could not finish mythic toggle: " + ex.getMessage());
              plugin.getLogger().log(java.util.logging.Level.SEVERE, "Mythic toggle failed", ex);
            }
            return;
          }
          openLater(p, entry.getKey(), h.admin, 0);
          return;
        }
      if (slot == 22) openLater(p, null, p.hasPermission("mythicitems.admin"), 0);
      return;
    }
    if (slot == 45) {
      openLater(p, null, h.admin, 0);
      return;
    }
    if (slot == 46 && h.page > 0) {
      openLater(p, h.type, h.admin, h.page - 1);
      return;
    }
    if (slot == 52) {
      openLater(p, h.type, h.admin, h.page + 1);
      return;
    }
    if (!h.admin || !p.isOp() || !p.hasPermission("mythicitems.admin")) return;
    if (slot == 49) {
      try {
        plugin.resetSettings(h.type);
      } catch (RuntimeException ex) {
        p.sendMessage("Could not reset settings: " + ex.getMessage());
      }
      return;
    }
    if (slot == 50 && !h.type.child()) {
      plugin
          .getServer()
          .getScheduler()
          .runTask(plugin, () -> plugin.crafts.openRecipe(p, "mythic_" + h.type.key));
      return;
    }
    var specs = visibleSpecs(h.type);
    for (int n = h.page * 12; n < Math.min(specs.size(), (h.page + 1) * 12); n++) {
      int i = n - h.page * 12, valueSlot = 10 + i / 4 * 9 + i % 4 * 2;
      var s = specs.get(n);
      if (slot == valueSlot + 1) {
        prompts.put(p.getUniqueId(), new Prompt(h.type, s, h.page, plugin.store.gameTick + 1200));
        plugin.getServer().getScheduler().runTask(plugin, () -> p.closeInventory());
        p.sendMessage(
            Items.text(
                "Type " + s.label() + " (" + s.min() + "–" + s.max() + "), or cancel.",
                h.type.color));
        return;
      }
      if (slot == valueSlot) {
        double next =
            Math.max(
                s.min(),
                Math.min(
                    s.max(),
                    plugin.settings.value(h.type, s.key())
                        + (e.isRightClick() ? -1 : 1) * s.step() * (e.isShiftClick() ? 10 : 1)));
        if (s.integer()) next = Math.rint(next);
        set(p, h.type, s, next);
        return;
      }
    }
  }

  @EventHandler
  public void drag(InventoryDragEvent e) {
    if (e.getView().getTopInventory().getHolder() instanceof Holder) e.setCancelled(true);
  }

  @EventHandler
  public void chat(AsyncChatEvent e) {
    Prompt prompt = prompts.get(e.getPlayer().getUniqueId());
    if (prompt == null) return;
    e.setCancelled(true);
    String input = PlainTextComponentSerializer.plainText().serialize(e.message());
    plugin
        .getServer()
        .getScheduler()
        .runTask(
            plugin,
            () -> {
              Player p = e.getPlayer();
              if (prompts.remove(p.getUniqueId(), prompt) && p.isOnline()) {
                if (!p.isOp() || !p.hasPermission("mythicitems.admin")) return;
                if (plugin.store.gameTick > prompt.expires) {
                  p.sendMessage("The prompt expired.");
                  return;
                }
                if (!input.equalsIgnoreCase("cancel")) {
                  try {
                    set(p, prompt.type, prompt.spec, Double.parseDouble(input));
                  } catch (IllegalArgumentException ex) {
                    p.sendMessage("Invalid number. " + ex.getMessage());
                  }
                }
                open(p, prompt.type, true, prompt.page);
              }
            });
  }

  private void set(Player p, MythicType t, Settings.Spec spec, double value) {
    if (!p.isOp() || !p.hasPermission("mythicitems.admin")) return;
    try {
      if (spec.key().equals("enabled")) plugin.setEnabled(t, value > 0);
      else {
        plugin.settings.set(t, spec, value);
        plugin.refreshAll();
      }
      if (plugin.settings.persistenceFailed())
        p.sendMessage(
            "Settings applied; saving is being retried. Check the server log if it continues.");
    } catch (RuntimeException ex) {
      p.sendMessage("Could not change setting: " + ex.getMessage());
    }
  }

  @EventHandler
  public void quit(PlayerQuitEvent e) {
    prompts.remove(e.getPlayer().getUniqueId());
  }

  @Override
  public List<String> onTabComplete(
      CommandSender sender, Command command, String alias, String[] args) {
    if (args.length == 1)
      return List.of("settings", "status", "recover", "give", "resetdimension").stream()
          .filter(s -> s.equals("status") || sender.hasPermission("mythicitems.admin"))
          .filter(s -> !s.equals("settings") || sender.isOp())
          .filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT)))
          .toList();
    if (args.length == 2
        && args[0].equalsIgnoreCase("give")
        && sender.hasPermission("mythicitems.admin"))
      return plugin.getServer().getOnlinePlayers().stream()
          .map(Player::getName)
          .filter(
              name -> name.toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT)))
          .toList();
    if (args.length == 3
        && args[0].equalsIgnoreCase("give")
        && sender.hasPermission("mythicitems.admin"))
      return Arrays.stream(MythicType.values())
          .filter(t -> !t.child())
          .map(t -> t.key)
          .filter(key -> key.startsWith(args[2].toLowerCase(Locale.ROOT)))
          .toList();
    if (args.length == 2
        && args[0].equalsIgnoreCase("recover")
        && sender.hasPermission("mythicitems.admin"))
      return Arrays.stream(MythicType.values())
          .map(t -> t.key)
          .filter(s -> s.startsWith(args[1].toLowerCase(Locale.ROOT)))
          .toList();
    return List.of();
  }
}
