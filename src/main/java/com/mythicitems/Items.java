package com.mythicitems;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Consumable;
import io.papermc.paper.datacomponent.item.consumable.ItemUseAnimation;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.*;
import org.bukkit.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

@SuppressWarnings("UnstableApiUsage")
public final class Items {
  public static final NamespacedKey TYPE = new NamespacedKey("mythicitems", "type"),
      ID = new NamespacedKey("mythicitems", "id"),
      REVISION = new NamespacedKey("mythicitems", "revision");
  private final StateStore store;
  private final Settings settings;

  public Items(StateStore store, Settings settings) {
    this.store = store;
    this.settings = settings;
  }

  static ItemStack retireEdibleShard(ItemStack stack) {
    var key = new NamespacedKey("mythicitems", "edible_shard");
    if (empty(stack) || !stack.getPersistentDataContainer().has(key)) return stack;
    var result = stack.clone();
    result.editPersistentDataContainer(c -> c.remove(key));
    result.unsetData(DataComponentTypes.FOOD);
    result.unsetData(DataComponentTypes.CONSUMABLE);
    return result;
  }

  public static MythicType type(ItemStack stack) {
    return empty(stack)
        ? null
        : MythicType.parse(
            stack.getPersistentDataContainer().get(TYPE, PersistentDataType.STRING) == null
                ? ""
                : stack.getPersistentDataContainer().get(TYPE, PersistentDataType.STRING));
  }

  public static UUID id(ItemStack stack) {
    if (empty(stack)) return null;
    String s = stack.getPersistentDataContainer().get(ID, PersistentDataType.STRING);
    try {
      return s == null ? null : UUID.fromString(s);
    } catch (IllegalArgumentException ex) {
      return null;
    }
  }

  public StateStore.Artifact state(ItemStack stack) {
    var a = store.artifacts.get(id(stack));
    return a != null
            && a.type == type(stack)
            && a.revision
                == stack
                    .getPersistentDataContainer()
                    .getOrDefault(REVISION, PersistentDataType.LONG, 0L)
        ? a
        : null;
  }

  public ItemStack preview(MythicType t) {
    return make(t, null);
  }

  public ItemStack preview(MythicType t, org.bukkit.entity.Player viewer) {
    var stack = preview(t);
    if (viewer.isOp()) return stack;
    var meta = stack.getItemMeta();
    // Do not send the underlying ability text to preview viewers.
    meta.lore(
        List.of(
            text("Unique mythic", NamedTextColor.DARK_GRAY),
            Component.empty(),
            text("????????????????????????", NamedTextColor.GRAY)
                .decorate(TextDecoration.OBFUSCATED),
            text("????????????????????????", NamedTextColor.GRAY)
                .decorate(TextDecoration.OBFUSCATED)));
    stack.setItemMeta(meta);
    return stack;
  }

  public ItemStack make(StateStore.Artifact a) {
    return make(a.type, a);
  }

  private ItemStack make(MythicType t, StateStore.Artifact a) {
    var stack = new ItemStack(t.base());
    var meta = stack.getItemMeta();
    meta.getPersistentDataContainer().set(TYPE, PersistentDataType.STRING, t.key);
    if (a != null)
      meta.getPersistentDataContainer().set(ID, PersistentDataType.STRING, a.id.toString());
    if (a != null)
      meta.getPersistentDataContainer().set(REVISION, PersistentDataType.LONG, a.revision);
    meta.getPersistentDataContainer()
        .set(
            new NamespacedKey("itemlock", "lock_id"), PersistentDataType.STRING, "mythic_" + t.key);
    meta.getPersistentDataContainer()
        .set(new NamespacedKey("itemlock", "tracked"), PersistentDataType.BYTE, (byte) 1);
    meta.displayName(name(t));
    meta.setEnchantmentGlintOverride(t != MythicType.BLAZING && t != MythicType.WITHERED);
    meta.setMaxStackSize(1);
    meta.setUnbreakable(true);
    meta.setItemModel(
        new NamespacedKey(
            "mythicitems",
            t.key + (t == MythicType.TOTEM ? "_" + (a == null ? 3 : a.charges) : "")));
    List<Component> lore = new ArrayList<>();
    lore.add(
        text(
            t.heart() ? "Bound curse · Offhand" : "Unique mythic · Inventory passives",
            NamedTextColor.DARK_GRAY));
    lore.add(Component.empty());
    for (String line : description(t)) lore.add(text(line, NamedTextColor.GRAY));
    if (a != null && t == MythicType.SCULK)
      lore.add(
          text(
              "Bank: " + String.format(Locale.ROOT, "%.1f", StateStore.levelAtXp(a.xp)) + " levels",
              t.color));
    if (a != null && (t == MythicType.TOTEM || t == MythicType.REND))
      lore.add(text("Charges: " + a.charges + " / " + settings.integer(t, "cap"), t.color));
    if (!settings.on(t, "enabled")) lore.add(text("Abilities disabled", NamedTextColor.RED));
    meta.lore(lore);
    stack.setItemMeta(meta);
    if (t == MythicType.REND
        || t == MythicType.GUARDIAN
        || t == MythicType.SCULK
        || t == MythicType.DIAL
        || t == MythicType.BLAZING)
      stack.setData(
          DataComponentTypes.CONSUMABLE,
          Consumable.consumable()
              .consumeSeconds(3600)
              .animation(ItemUseAnimation.NONE)
              .hasConsumeParticles(false)
              .sound(org.bukkit.Sound.INTENTIONALLY_EMPTY.key())
              .build());
    return stack;
  }

  public void refresh(ItemStack stack) {
    var a = state(stack);
    if (a == null) return;
    var made = make(a);
    if (a.type == MythicType.REND) {
      stack.setType(Material.PAPER);
      stack.setData(DataComponentTypes.CONSUMABLE, made.getData(DataComponentTypes.CONSUMABLE));
    }
    stack.setItemMeta(made.getItemMeta());
  }

  public List<String> description(MythicType t) {
    var lines =
        switch (t) {
          case GUARDIAN ->
              List.of(
                  "Passive · Carry in your inventory",
                  "In water: Dolphin’s Grace, Water Breathing",
                  "and Strength " + settings.integer(t, "strength") + ".",
                  "Beam · Sneak + hold right-click",
                  "Charge " + f(t, "charge") + "s; channel for " + f(t, "duration") + "s.",
                  "Range " + f(t, "range") + " blocks; " + f(t, "damage") + " HP per pulse.",
                  "Pulse every " + f(t, "pulse") + "s, even during hurt immunity.",
                  "Breaks targeted blocks and splashes nearby foes.",
                  "Geyser · Hold right-click, then release",
                  "Gain one pressure each second, up to five.",
                  "Aim on release; range " + f(t, "geyser-range") + " blocks.",
                  "Damage: "
                      + f(t, "geyser-damage")
                      + " + "
                      + f(t, "geyser-pressure-damage")
                      + " HP per local pressure.",
                  "Launches allies and caster without direct damage.",
                  "Landing damage still applies; damage interrupts charging.",
                  "Cooldowns · Beam "
                      + f(t, "cooldown")
                      + "s; geyser "
                      + f(t, "geyser-cooldown")
                      + "s.");
          case SCULK ->
              List.of(
                  "Passive · Carry in your inventory",
                  "Sculk sensors and Wardens ignore you.",
                  "Immune to Darkness; earned XP fills the heart.",
                  "Bank capacity: " + settings.integer(t, "cap") + " levels.",
                  "Blast · Hold right-click, then release",
                  "Charge up to " + f(t, "charge") + "s to select banked levels.",
                  "Spend at least " + settings.integer(t, "minimum") + " levels.",
                  "Damage: "
                      + f(t, "base-damage")
                      + " + "
                      + f(t, "damage-per-level")
                      + " HP per level spent.",
                  "More levels increase blast radius and knockback.",
                  "Hits visible nearby foes and spreads sculk.",
                  "Cost · Selected levels are removed from the bank.",
                  "Cooldown · " + f(t, "cooldown") + "s after a successful blast.");
          case DIAL ->
              List.of(
                  "Passive · Carry in your inventory",
                  "Creakings ignore you; pale gardens grant",
                  "Resistance " + settings.integer(t, "resistance") + ". Gain speed when watching",
                  "a player who is not looking back at you.",
                  "Summon · Sneak + hold right-click",
                  "Charge "
                      + f(t, "charge")
                      + "s to call "
                      + settings.integer(t, "count")
                      + " Creakings.",
                  "Their hits remove " + f(t, "health-loss") + " maximum HP.",
                  "Health returns " + f(t, "health-recovery") + "s after the last summon hit.",
                  "Limit · Once per night in each world.",
                  "Converts nearby terrain into a permanent pale garden.");
          case REND ->
              List.of(
                  "Passive · Carry in your inventory",
                  "Pocket boons: Resistance "
                      + f(t, "resistance")
                      + " and Regeneration "
                      + f(t, "regeneration")
                      + ".",
                  "Boons linger " + f(t, "linger") + "s after leaving.",
                  "Portal · Sneak + hold right-click",
                  "Charge " + f(t, "portal-charge") + "s to open or replace the portal pair.",
                  "Select a clear 3×3 floor before charging; aim stays locked.",
                  "Taking damage cancels charging; create from outside.",
                  "Aim at a portal and charge " + f(t, "close-charge") + "s to close it.",
                  "Closing requires the pocket to have no online players.",
                  "Transit launches you upward and forward.",
                  "Nether portals cannot open inside the pocket.",
                  "Blink · Hold right-click for " + f(t, "charge") + "s",
                  "Travel " + f(t, "distance") + " blocks with forward momentum.",
                  "Crossed players take " + f(t, "damage") + " true HP damage",
                  "and " + f(t, "blindness") + "s of Blindness.",
                  "Cost · One blink charge; regain one every " + f(t, "recharge") + "s.",
                  "Portal creation cooldown · " + f(t, "portal-create-cooldown") + "s.");
          case TOTEM ->
              List.of(
                  "Passive · Carry in your inventory",
                  "A stored charge saves you from a fatal blow.",
                  "Regain " + f(t, "recharge") + " charge at each overworld dawn.",
                  "Skipped nights count; the tracker follows world time.",
                  "Revival · Triggers automatically",
                  "Recover full health over " + f(t, "healing") + "s.",
                  "Gain " + f(t, "absorption") + " bonus hearts, Strength " + f(t, "strength"),
                  "and Speed " + f(t, "speed") + " for " + f(t, "rage") + "s.",
                  "Cost · One stored charge per revival.");
          case BLAZING ->
              List.of(
                  "Curse · Permanently bound to your offhand",
                  "Undead creatures ignore you; gain " + f(t, "base-bonus") + " attack damage.",
                  "Sunlight burns you and Smite deals extra damage.",
                  "Healing and harming potions have undead effects.",
                  "Kills spread the curse; nighttime attacks inflict Wither.",
                  "Each infected soul grants " + f(t, "infection-hearts") + " bonus hearts",
                  "up to " + f(t, "infection-cap") + " hearts.",
                  "Revival · Lose 2 maximum hearts, revive at full health.",
                  "Gain Resistance II for 5s; repel foes with Wither II for 30s.",
                  "Recover 1 maximum heart per 5 minutes online.",
                  "Totems fail; exhausted hearts permit death and reset on respawn.",
                  "Skulls · Hold right-click for " + f(t, "charge") + "s",
                  "Fire 15 blue skulls; " + f(t, "damage") + " HP per direct hit.",
                  "Cooldown · " + f(t, "cooldown") + "s.",
                  "Legion · Sneak + hold right-click for " + f(t, "summon-charge") + "s",
                  "Call " + f(t, "count") + " undead allies for " + f(t, "summon-time") + "s.",
                  "Cooldown · " + f(t, "summon-cooldown") + "s.",
                  "Cure · Die to Smite while afflicted with Weakness.");
          case WITHERED ->
              List.of(
                  "Curse · Permanently bound to your offhand",
                  "Serve the Blazing Wither Heart’s holder.",
                  "Revival · Lose 2 maximum hearts, revive at full health.",
                  "Gain Resistance II for 5s; repel foes with Wither II for 30s.",
                  "Recover 1 maximum heart per 5 minutes online.",
                  "Totems fail; exhausted hearts permit death and reset on respawn.",
                  "Undead creatures ignore you; gain " + f(t, "base-bonus") + " attack damage.",
                  "Sunlight burns you and Smite deals extra damage.",
                  "Healing and harming potions have undead effects.",
                  "Cure · Die to Smite while afflicted with Weakness.");
        };
    if (t == MythicType.SCULK
        || t == MythicType.DIAL
        || t == MythicType.REND
        || t == MythicType.BLAZING) {
      var result = new ArrayList<>(lines);
      result.add("Restriction · Taking damage resets charging without cost.");
      return List.copyOf(result);
    }
    return lines;
  }

  private String f(MythicType t, String k) {
    return format(settings.value(t, k));
  }

  public static String format(double n) {
    return n == Math.rint(n)
        ? Long.toString((long) n)
        : String.format(Locale.ROOT, "%.2f", n).replaceAll("0+$", "").replaceAll("\\.$", "");
  }

  public static Component name(MythicType t) {
    return text(t.title, t.color);
  }

  public static Component text(String s, TextColor color) {
    return Component.text(s, color).decoration(TextDecoration.ITALIC, false);
  }

  public static boolean empty(ItemStack s) {
    return s == null || s.getType().isAir();
  }
}
