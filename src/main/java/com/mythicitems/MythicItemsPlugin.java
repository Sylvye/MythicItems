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
  Combat combat;
  DeathMessages deaths;
  HeartRevival hearts;
  AngelHearts angels;
  final MythicBars bossBars = new MythicBars();
  Menus menus;
  PocketDimensions pockets;
  ConfigurableCraftsPlugin crafts;
  com.bountysmp.itemlock.ItemLockPlugin locks;
  NativeBridge nativeBridge;
  private final Set<MythicType> changingEnabled = EnumSet.noneOf(MythicType.class);

  @Override
  public void onEnable() {
    try {
      settings = new Settings(getDataFolder().toPath());
      settings.onError(
          ex -> getLogger().log(java.util.logging.Level.SEVERE, "Settings could not be saved", ex));
      store = new StateStore(getDataFolder().toPath());
      store.onError(ex -> {
        getLogger().log(java.util.logging.Level.SEVERE, "Artifact history could not be saved", ex);
        if (isEnabled()) getServer().getScheduler().runTask(this,
            () -> getServer().getPluginManager().disablePlugin(this));
      });
      items = new Items(store, settings);
      crafts =
          (ConfigurableCraftsPlugin) getServer().getPluginManager().getPlugin("ConfigurableCrafts");
      locks = (ItemLockPlugin) getServer().getPluginManager().getPlugin("ItemLock");
      crafts.registry().removeOrRevert("mythic_spyglass");
      locks.registry().remove("mythic_spyglass");
      protection = new Protection(this);
      combat = new Combat(this);
      deaths = new DeathMessages(this);
      nativeBridge = NativeBridge.create(this);
      abilities = new Abilities(this);
      hearts = new HeartRevival(this);
      angels = new AngelHearts(this);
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
        if (t.child()) continue;
        var savedRecipe = crafts.registry().byId("mythic_" + t.key);
        if (savedRecipe != null && !savedRecipe.enabled()) settings.set(t, enabledSpec(t), 0);
        var recipe = new ManagedRecipe("mythic_" + t.key, RecipeKind.SHAPED);
        recipe.setResult(items.preview(t));
        recipe.setEnabled(settings.on(t, "enabled"));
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
                    return settings.on(t, "enabled") && !store.crafted.contains(t);
                  }

                  public void enabledChanged(boolean enabled) {
                    setEnabled(t, enabled);
                  }

                  public String failure(Player player) {
                    return !settings.on(t, "enabled")
                        ? "This mythic is disabled."
                        : store.crafted.contains(t)
                            ? "This mythic has already been crafted."
                            : !protection.mayAcquire(player, t)
                                ? "You may be bound to only one heart."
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
                    protection.claim(player, items.state(result));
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
                          t == MythicType.SERAPH ? 1.5f : 1);
                    crafts.registry().refreshAvailability();
                  }
                });
      }
      for (var type : MythicType.values())
        if (type.child())
          settings.set(type, enabledSpec(type), settings.on(type.parentType(), "enabled") ? 1 : 0);
      settings.save();
      for (var type : MythicType.values())
        if (!type.child() && !settings.on(type, "enabled")) {
          try {
            setEnabled(type, false);
          } catch (RuntimeException ex) {
            getLogger()
                .log(
                    java.util.logging.Level.SEVERE,
                    "Disabled mythic cleanup failed; acquisition remains blocked: " + type.key,
                    ex);
          }
        }
      locks.registry().flush();
      for (var type : List.copyOf(store.pendingAllowanceResets)) resetAllowance(type);
      for (var listener :
          List.of(protection, hearts, angels, abilities, abilities.zephyr, menus, pockets, deaths))
        getServer().getPluginManager().registerEvents(listener, this);
      if (getServer().getPluginManager().isPluginEnabled("VanillaBounties")) {
        try {
          BountyEscrow.connect(this);
        } catch (LinkageError ex) {
          getLogger().warning("This version of VanillaBounties does not provide mythic custody.");
        }
      }
      abilities.zephyr.restoreWind();
      Objects.requireNonNull(getCommand("mythics")).setExecutor(menus);
      Objects.requireNonNull(getCommand("mythics")).setTabCompleter(menus);
      getServer()
          .getScheduler()
          .runTaskTimer(
              this,
              () -> {
                if (!nativeBridge.gameTicking()) return;
                store.gameTick++;
                World clock = store.primaryClock(getServer());
                if (clock != null
                    && store.dawn(
                        clock,
                        settings.integer(MythicType.TOTEM, "cap"),
                        settings.integer(MythicType.TOTEM, "recharge"))) {
                  for (Player player : getServer().getOnlinePlayers())
                    for (var stack : player.getInventory().getContents())
                      if (Items.type(stack) == MythicType.TOTEM
                          || Items.type(stack) != null && Items.type(stack).angel())
                        items.refresh(stack);
                }
                protection.tick();
                abilities.tick();
                hearts.tick();
                angels.tick();
                pockets.tick();
                nativeBridge.tick();
              },
              1,
              1);
      getServer().getScheduler().runTaskTimer(this, store::queueSave, 200, 200);
    } catch (RuntimeException e) {
      getLogger().log(java.util.logging.Level.SEVERE, "Cannot initialize MythicItems safely", e);
      getServer().getPluginManager().disablePlugin(this);
    }
  }

  @Override
  public void onDisable() {
    try {
      if (pockets != null) pockets.save();
      if (abilities != null) abilities.shutdown();
      if (nativeBridge != null) nativeBridge.close();
    } finally {
      try {
        if (store != null) store.close();
      } finally {
        if (settings != null) settings.close();
      }
    }
  }

  private Settings.Spec enabledSpec(MythicType type) {
    return settings.specs(type).stream()
        .filter(s -> s.key().equals("enabled"))
        .findFirst()
        .orElseThrow();
  }

  private boolean needsRecovery(MythicType type) {
    return store.crafted.contains(type)
        || store.pendingAllowanceResets.contains(type)
        || store.artifacts.values().stream()
            .anyMatch(
                a -> a.type == type || type.heart() && !type.child() && a.type == type.childType());
  }

  private void syncEnabledRecipe(MythicType type, boolean enabled) {
    if (type.child()) return;
    String id = "mythic_" + type.key;
    var recipe = crafts.registry().byId(id);
    if (recipe != null && recipe.enabled() != enabled) crafts.registry().setEnabled(id, enabled);
  }

  private void enabledState(MythicType type, boolean enabled) {
    settings.set(type, enabledSpec(type), enabled ? 1 : 0);
    if (type.heart() && !type.child())
      settings.set(type.childType(), enabledSpec(type.childType()), enabled ? 1 : 0);
  }

  void setEnabled(MythicType type, boolean enabled) {
    if (type.child())
      throw new IllegalArgumentException("Child hearts are controlled by their parent.");
    if (!changingEnabled.add(type)) return;
    boolean previous = settings.on(type, "enabled");
    try {
      // A failed disable must finish invalidation before the mythic can be enabled again.
      if (enabled && !previous && needsRecovery(type)) protection.recover(type);
      enabledState(type, enabled);
      RuntimeException persistence = null;
      try {
        settings.save();
      } catch (RuntimeException ex) {
        if (enabled) {
          enabledState(type, previous);
          syncEnabledRecipe(type, previous);
          throw ex;
        }
        persistence = ex;
      }
      try {
        syncEnabledRecipe(type, enabled);
      } catch (RuntimeException ex) {
        if (enabled) {
          enabledState(type, false);
          try {
            settings.save();
          } catch (RuntimeException save) {
            ex.addSuppressed(save);
          }
          try {
            syncEnabledRecipe(type, false);
          } catch (RuntimeException save) {
            ex.addSuppressed(save);
          }
          if (needsRecovery(type)) {
            try {
              protection.recover(type);
            } catch (RuntimeException cleanup) {
              ex.addSuppressed(cleanup);
            }
          }
        }
        throw ex;
      }
      if (!enabled && (previous || needsRecovery(type))) protection.recover(type);
      if (persistence != null) throw persistence;
    } finally {
      changingEnabled.remove(type);
      refreshAll();
    }
  }

  void resetSettings(MythicType type) {
    if (!type.child()) setEnabled(type, true);
    settings.reset(type);
    if (type.child())
      settings.set(type, enabledSpec(type), settings.on(type.parentType(), "enabled") ? 1 : 0);
    settings.save();
    refreshAll();
  }

  void refreshAll() {
    for (Player p : getServer().getOnlinePlayers())
      for (var stack : p.getInventory().getContents()) if (stack != null) items.refresh(stack);
    for (var t : MythicType.values())
      if (!t.child()) {
        String id = "mythic_" + t.key;
        if (crafts.registry().owner(id) != null)
          crafts.registry().refreshOwnedPreview(id, crafts.registry().owner(id));
      }
    menus.refreshViews();
    abilities.refresh();
    if (pockets != null) pockets.refresh();
  }

  void resetAllowance(MythicType type) {
    if (type.child()) return;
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
