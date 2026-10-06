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
    meta.setEnchantmentGlintOverride(
        t != MythicType.DIAL && t != MythicType.BLAZING && t != MythicType.WITHERED);
    meta.setMaxStackSize(1);
    meta.setUnbreakable(true);
    meta.setItemModel(
        new NamespacedKey(
            "mythicitems",
            t.key + (t == MythicType.TOTEM ? "_" + (a == null ? 3 : a.charges) : "")));
    List<Component> lore = new ArrayList<>();
    lore.add(
        text(
            t.heart() ? "Bound curse · Offhand" : "Unique mythic · Hold to awaken",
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
    return switch (t) {
      case GUARDIAN ->
          List.of(
              "Water: Grace, breathing, Strength " + settings.integer(t, "strength"),
              "Sneak + hold use: charge an abyssal beam",
              f(t, "charge")
                  + "s charge · "
                  + f(t, "duration")
                  + "s beam · "
                  + f(t, "cooldown")
                  + "s cooldown");
      case SCULK ->
          List.of(
              "Unheard by sculk. Unseen by Wardens. Darkness immunity.",
              "Earned XP banks up to level " + settings.integer(t, "cap"),
              "Hold use to select power; release to blast",
              "Minimum "
                  + settings.integer(t, "minimum")
                  + " levels · "
                  + f(t, "cooldown")
                  + "s cooldown");
      case DIAL ->
          List.of(
              "Creakings ignore you. Watch the unwary.",
              "Pale gardens grant Resistance " + settings.integer(t, "resistance"),
              "Sneak + hold use "
                  + f(t, "charge")
                  + "s: summon "
                  + settings.integer(t, "count")
                  + " creakings",
              "Hits: −"
                  + f(t, "health-loss")
                  + " max HP · Returns "
                  + f(t, "health-recovery")
                  + "s after last summon hit",
              "Once each night · Garden conversion is permanent");
      case REND ->
          List.of(
              "Sneak + hold use " + f(t, "portal-charge") + "s: open or replace a pocket portal",
              "Sneak + hold use " + f(t, "close-charge") + "s at a portal: close it if empty",
              "Portal creation/replacement cooldown: " + f(t, "portal-create-cooldown") + "s",
              "Hold use "
                  + f(t, "charge")
                  + "s: blink "
                  + f(t, "distance")
                  + " blocks; boost "
                  + f(t, "boost"),
              "Through players: "
                  + f(t, "damage")
                  + " true damage & "
                  + f(t, "blindness")
                  + "s blindness",
              "Recover one blink charge every " + f(t, "recharge") + "s",
              "Pocket boons: Resistance "
                  + f(t, "resistance")
                  + " & Regeneration "
                  + f(t, "regeneration"),
              "Boons linger for " + f(t, "linger") + "s after leaving");
      case TOTEM ->
          List.of(
              "A held charge prevents a fatal blow.",
              "Regain " + f(t, "recharge") + " charge at each overworld dawn",
              "On revival: heal, +" + f(t, "absorption") + " hearts, Strength & Speed",
              "Rage lasts " + f(t, "rage") + "s");
      case BLAZING ->
          List.of(
              "Undead flesh. Smite and sunlight threaten you.",
              "Your kills spread the curse. Nighttime hits inflict Wither.",
              "Hold use "
                  + f(t, "charge")
                  + "s: 15 blue skulls · "
                  + f(t, "cooldown")
                  + "s cooldown",
              "Sneak + hold use " + f(t, "summon-charge") + "s: undead legion",
              "+"
                  + f(t, "infection-hearts")
                  + " heart per infected soul · up to "
                  + f(t, "infection-cap"),
              "Cure: die to Smite while afflicted with Weakness");
      case WITHERED ->
          List.of(
              "Undead flesh. Smite and sunlight threaten you.",
              "This heart cannot leave your offhand.",
              "Cure: die to Smite while afflicted with Weakness");
    };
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
