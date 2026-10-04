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
    if (args.length > 0 && args[0].equalsIgnoreCase("recover")) {
      recover(sender, args);
      return true;
    }
    if (!(sender instanceof Player p)) {
      sender.sendMessage("Use /mythics recover <item>.");
      return true;
    }
    if (args.length > 0 && args[0].equalsIgnoreCase("status")) {
      var a = plugin.protection.carried(p);
      p.sendMessage(
          a == null
              ? Items.text("You carry no mythic.", NamedTextColor.GRAY)
              : Items.name(a.type).append(Items.text(" · " + a.id, NamedTextColor.GRAY)));
      return true;
    }
    boolean admin = args.length > 0 && args[0].equalsIgnoreCase("settings");
    if (admin && !p.hasPermission("mythicitems.admin")) {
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

  void open(Player p, MythicType type, boolean admin, int page) {
    Holder holder = new Holder(type, admin && p.hasPermission("mythicitems.admin"), page);
    render(holder);
    p.openInventory(holder.inventory);
  }

  void refreshViews() {
    for (Player p : plugin.getServer().getOnlinePlayers())
      if (p.getOpenInventory().getTopInventory() != null
          && p.getOpenInventory().getTopInventory().getHolder() instanceof Holder h) render(h);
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

  private void render(Holder holder) {
    MythicType type = holder.type;
    boolean admin = holder.admin;
    int page = holder.page;
    Inventory inv = Bukkit.createInventory(null, holder.inventory.getSize());
    if (type == null) {
      int i = 0;
      for (var t : MythicType.values()) inv.setItem(10 + i++, plugin.items.preview(t));
      inv.setItem(
          22,
          button(
              Material.COMPARATOR,
              admin ? "Editing global settings" : "View global settings",
              "Click to browse"));
    } else {
      inv.setItem(4, plugin.items.preview(type));
      var specs = plugin.settings.specs(type);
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
        if (type != MythicType.WITHERED)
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
    if (h.type == null) {
      if (slot >= 10 && slot < 10 + MythicType.values().length)
        openLater(p, MythicType.values()[slot - 10], h.admin, 0);
      else if (slot == 22) openLater(p, null, p.hasPermission("mythicitems.admin"), 0);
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
    if (!h.admin || !p.hasPermission("mythicitems.admin")) return;
    if (slot == 49) {
      plugin.settings.reset(h.type);
      plugin.refreshAll();
      return;
    }
    if (slot == 50 && h.type != MythicType.WITHERED) {
      plugin
          .getServer()
          .getScheduler()
          .runTask(plugin, () -> plugin.crafts.openRecipe(p, "mythic_" + h.type.key));
      return;
    }
    var specs = plugin.settings.specs(h.type);
    for (int n = h.page * 12; n < Math.min(specs.size(), (h.page + 1) * 12); n++) {
      int i = n - h.page * 12, valueSlot = 10 + i / 4 * 9 + i % 4 * 2;
      var s = specs.get(n);
      if (slot == valueSlot + 1) {
        prompts.put(
            p.getUniqueId(), new Prompt(h.type, s, h.page, System.currentTimeMillis() + 60000));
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
                if (System.currentTimeMillis() > prompt.expires) {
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
    if (!p.hasPermission("mythicitems.admin")) return;
    try {
      plugin.settings.set(t, spec, value);
      plugin.refreshAll();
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
      return List.of("settings", "status", "recover").stream()
          .filter(s -> s.equals("status") || sender.hasPermission("mythicitems.admin"))
          .filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT)))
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
