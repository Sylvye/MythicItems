package com.mythicitems;

import com.bountysmp.configurablecrafts.ConfigurableCraftsPlugin;
import com.bountysmp.configurablecrafts.api.OwnedRecipe;
import com.bountysmp.configurablecrafts.model.*;
import com.bountysmp.itemlock.ItemLockPlugin;
import com.bountysmp.itemlock.model.*;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.inventory.*;
import org.bukkit.plugin.java.JavaPlugin;

public class MythicItemsPlugin extends JavaPlugin {
  Settings settings;
  StateStore store;
  Items items;
  Protection protection;
  Abilities abilities;
  HeartRevival hearts;
  Menus menus;
  PocketDimensions pockets;
  ConfigurableCraftsPlugin crafts;
  com.bountysmp.itemlock.ItemLockPlugin locks;
  NativeBridge nativeBridge;

  @Override
  public void onEnable() {
    try {
      settings = new Settings(getDataFolder().toPath());
      settings.onError(
          ex -> getLogger().log(java.util.logging.Level.SEVERE, "Settings could not be saved", ex));
      store = new StateStore(getDataFolder().toPath());
      items = new Items(store, settings);
      crafts =
          (ConfigurableCraftsPlugin) getServer().getPluginManager().getPlugin("ConfigurableCrafts");
      locks = (ItemLockPlugin) getServer().getPluginManager().getPlugin("ItemLock");
      crafts.registry().removeOrRevert("mythic_spyglass");
      locks.registry().remove("mythic_spyglass");
      protection = new Protection(this);
      nativeBridge = NativeBridge.create(this);
      abilities = new Abilities(this);
      hearts = new HeartRevival(this);
      menus = new Menus(this);
      pockets = new PocketDimensions(this);
      for (var t : MythicType.values()) {
        var def = locks.registry().byId("mythic_" + t.key);
        if (def == null) {
          def = LockDefinition.create(items.preview(t), MatchType.PERSISTENT_TAG);
          def.setId("mythic_" + t.key);
        }
        def.setMatchType(MatchType.PERSISTENT_TAG);
        def.setPersistentTag("mythicitems:type");
        def.setEnabled(true);
        def.setDepositProtection(true);
        def.setPlaceProtection(true);
        def.setPickupProtection(true);
        def.setBurnProtection(true);
        def.setExplosionProtection(true);
        def.setDestructionProtection(true);
        def.setDropProtection(t.heart());
        locks.registry().upsert(def);
        locks.registry().recoveryValidator("mythic_" + t.key, protection::mayRecover);
        if (t == MythicType.WITHERED) continue;
        var recipe = new ManagedRecipe("mythic_" + t.key, RecipeKind.SHAPED);
        recipe.setResult(items.preview(t));
        for (int i = 0; i < 9; i++)
          recipe.setIngredient(
              i,
              IngredientSpec.fromSample(
                  new ItemStack(i == 4 ? t.center : (i % 2 == 0 ? t.corner : t.edge))));
        crafts
            .registry()
            .registerOwned(
                recipe,
                new OwnedRecipe() {
                  public boolean matches(ItemStack s) {
                    return Items.type(s) == t;
                  }

                  public ItemStack preview() {
                    return items.preview(t);
                  }

                  public boolean available() {
                    return !store.crafted.contains(t);
                  }

                  public String failure(Player player) {
                    return !settings.on(t, "enabled")
                        ? "This mythic is disabled."
                        : store.crafted.contains(t)
                            ? "This mythic has already been crafted."
                            : protection.hasMythic(player)
                                ? "You may carry only one mythic."
                                : null;
                  }

                  public ItemStack preview(Player viewer) {
                    return items.preview(t, viewer);
                  }

                  public ItemStack create(Player player) {
                    var a = store.create(t);
                    if (t == MythicType.REND) a.charges = settings.integer(t, "cap");
                    // Keep the staged identity out of custody until the durable allowance and
                    // result delivery commit. An interrupted attempt cannot restore a free item.
                    return items.make(a);
                  }

                  public void aborted(Player player, ItemStack result) {
                    store.artifacts.remove(Items.id(result));
                    store.save();
                  }

                  public void completed(Player player, ItemStack result) {
                    items.state(result).holder = player.getUniqueId();
                    store.crafted.add(t);
                    store.save();
                    if (t.heart()) protection.bind(player, items.state(result));
                    getServer()
                        .broadcast(
                            Component.text(
                                    player.getName() + " has forged the ", NamedTextColor.GOLD)
                                .append(Items.name(t).hoverEvent(result.asHoverEvent()))
                                .append(Component.text("!", NamedTextColor.GOLD)));
                    for (Player audience : getServer().getOnlinePlayers())
                      audience.playSound(
                          audience.getLocation(),
                          t == MythicType.BLAZING
                              ? "minecraft:entity.wither.spawn"
                              : "minecraft:ui.toast.challenge_complete",
                          SoundCategory.MASTER,
                          1,
                          1);
                    crafts.registry().refreshAvailability();
                  }
                });
      }
      locks.registry().flush();
      for (var type : List.copyOf(store.pendingAllowanceResets)) resetAllowance(type);
      for (var listener : List.of(protection, hearts, abilities, menus, pockets))
        getServer().getPluginManager().registerEvents(listener, this);
      Objects.requireNonNull(getCommand("mythics")).setExecutor(menus);
      Objects.requireNonNull(getCommand("mythics")).setTabCompleter(menus);
      getServer()
          .getScheduler()
          .runTaskTimer(
              this,
              () -> {
                protection.tick();
                abilities.tick();
                hearts.tick();
                pockets.tick();
                if (store.clockWorld == null)
                  getServer().getWorlds().stream()
                      .filter(w -> w.getEnvironment() == World.Environment.NORMAL)
                      .findFirst()
                      .ifPresent(
                          w ->
                              store.dawn(
                                  w,
                                  settings.integer(MythicType.TOTEM, "cap"),
                                  settings.integer(MythicType.TOTEM, "recharge")));
                else {
                  World clock = getServer().getWorld(UUID.fromString(store.clockWorld));
                  if (clock != null)
                    store.dawn(
                        clock,
                        settings.integer(MythicType.TOTEM, "cap"),
                        settings.integer(MythicType.TOTEM, "recharge"));
                }
                nativeBridge.tick();
              },
              1,
              1);
      getServer().getScheduler().runTaskTimer(this, store::save, 200, 200);
    } catch (RuntimeException e) {
      getLogger().log(java.util.logging.Level.SEVERE, "Cannot initialize MythicItems safely", e);
      getServer().getPluginManager().disablePlugin(this);
    }
  }

  @Override
  public void onDisable() {
    if (pockets != null) pockets.save();
    if (abilities != null) abilities.shutdown();
    if (nativeBridge != null) nativeBridge.close();
    if (store != null) store.save();
    if (settings != null) settings.close();
  }

  void refreshAll() {
    for (Player p : getServer().getOnlinePlayers())
      for (var stack : p.getInventory().getContents()) if (stack != null) items.refresh(stack);
    for (var t : MythicType.values())
      if (t != MythicType.WITHERED) {
        String id = "mythic_" + t.key;
        if (crafts.registry().owner(id) != null)
          crafts.registry().refreshOwnedPreview(id, crafts.registry().owner(id));
      }
    menus.refreshViews();
    abilities.refresh();
    if (pockets != null) pockets.refresh();
  }

  void resetAllowance(MythicType type) {
    if (type == MythicType.WITHERED) return;
    String id = "mythic_" + type.key;
    crafts.resetOwnedAllowance(id, crafts.registry().owner(id));
    store.crafted.remove(type);
    store.pendingAllowanceResets.remove(type);
    store.save();
    crafts.registry().refreshAvailability();
  }

  public StateStore states() {
    return store;
  }
}
