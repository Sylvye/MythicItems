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
    meta.setEnchantmentGlintOverride(!t.heart());
    meta.setMaxStackSize(1);
    meta.setUnbreakable(true);
    meta.setItemModel(
        new NamespacedKey(
            "mythicitems",
            t.key + (t == MythicType.TOTEM ? "_" + (a == null ? 3 : a.charges) : "")));
    List<Component> lore = new ArrayList<>();
    for (var line : loreText(t)) {
      var component = text(line.value(), line.color());
      if (line.trigger() != null)
        component = component.append(text(" · " + line.trigger(), NamedTextColor.YELLOW));
      lore.add(component);
    }
    if (a != null && t == MythicType.SCULK)
      lore.add(
          text(
              "Bank: " + String.format(Locale.ROOT, "%.1f", StateStore.levelAtXp(a.xp)) + " levels",
              t.color));
    if (a != null && t.angel()) {
      lore.add(text("Revival: " + a.charges + " / 1", t.color));
      if (t == MythicType.SERAPH)
        lore.add(
            text(
                "Holy power: "
                    + format(a.holyPower)
                    + " / "
                    + format(settings.value(t, "power-cap")),
                t.color));
    }
    if (a != null && (t == MythicType.TOTEM || t == MythicType.REND))
      lore.add(text("Charges: " + a.charges + " / " + settings.integer(t, "cap"), t.color));
    if (!settings.on(t, "enabled")) lore.add(text("Abilities disabled", NamedTextColor.RED));
    lore.add(Component.empty());
    lore.add(text("MYTHIC", t.color).decorate(TextDecoration.BOLD));
    meta.lore(lore);
    stack.setItemMeta(meta);
    if (t == MythicType.REND
        || t == MythicType.GUARDIAN
        || t == MythicType.SCULK
        || t == MythicType.DIAL
        || t == MythicType.BLAZING
        || t == MythicType.TOTEM
        || t == MythicType.SERAPH)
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
    if (a.type == MythicType.REND || a.type == MythicType.TOTEM || a.type == MythicType.SERAPH) {
      if (a.type == MythicType.REND) stack.setType(Material.PAPER);
      stack.setData(DataComponentTypes.CONSUMABLE, made.getData(DataComponentTypes.CONSUMABLE));
    }
    stack.setItemMeta(made.getItemMeta());
  }

  private record LoreLine(String value, TextColor color, String trigger) {
    LoreLine(String value, TextColor color) {
      this(value, color, null);
    }

    String plain() {
      return trigger == null ? value : value + " · " + trigger;
    }
  }

  public List<String> description(MythicType t) {
    return loreText(t).stream().map(LoreLine::plain).toList();
  }

  private List<LoreLine> loreText(MythicType t) {
    var lore = new ArrayList<LoreLine>();
    String summary =
        switch (t) {
          case GUARDIAN -> "Command the power of the deep.";
          case SCULK -> "Turn stored XP into sculk power.";
          case DIAL -> "Call upon the pale garden.";
          case REND -> "Tear a path through dimensions.";
          case TOTEM -> "A second chance, fueled by dawn.";
          case BLAZING -> "An undead curse that grows with kills.";
          case WITHERED -> "Bound to the Blazing Heart's holder.";
          case SERAPH -> "An angelic curse fueled by holy power.";
          case NEPHILIM -> "Bound to the Seraph Heart's holder.";
        };
    addLines(lore, summary, NamedTextColor.GRAY);
    switch (t) {
      case GUARDIAN -> {
        ability(
            lore,
            "Hydrodynamics",
            "Carry in inventory",
            "In water: Dolphin's Grace, Water",
            "Breathing and Strength " + f(t, "strength") + ".");
        ability(
            lore,
            "Guardian's Beam",
            "Sneak + Hold Right Click",
            "Charge " + f(t, "charge") + "s. Break blocks and",
            "damage enemies caught in your path.",
            "Interrupted by taking damage.");
        detail(lore, "Cooldown: " + f(t, "cooldown") + "s");
        ability(
            lore,
            "Geyser",
            "Hold Right Click to gain up to 5",
            "pressure. Pressure increases damage",
            "and size of the geyser.",
            "Interrupted by taking damage.");
        detail(lore, "Cooldown: " + f(t, "geyser-cooldown") + "s");
      }
      case SCULK -> {
        ability(
            lore,
            "Sculk Veil",
            "Carry in inventory",
            "Sculk sensors and Wardens ignore you.",
            "Block Darkness and store earned XP.");
        detail(lore, "XP capacity: " + f(t, "cap") + " levels");
        ability(
            lore,
            "Sonorous Detonation",
            "Hold Right Click, then release",
            "Spend more XP for a stronger blast.",
            "Knock back enemies and spread sculk.");
        detail(lore, "Cost: Selected XP (min. " + f(t, "minimum") + " levels)");
        detail(lore, "Cooldown: " + f(t, "cooldown") + "s");
      }
      case DIAL -> {
        ability(
            lore,
            "Pale Watcher",
            "Carry in inventory",
            "Creakings ignore you; gain",
            "resistance while in pale gardens.");
        ability(lore, "Stalk", "Look at a player's back", "Move faster when moving towards them.");
        ability(
            lore,
            "Bleak Reckoning",
            "Sneak + Hold Right Click",
            "Charge " + f(t, "charge") + "s. Call Creakings that",
            "temporarily drain maximum health.");
        detail(lore, "Creates a permanent pale garden.");
        detail(lore, "Limit: Once per night");
      }
      case REND -> {
        ability(
            lore,
            "Pocket Boons",
            "Carry in inventory",
            "Gain Resistance and Regeneration",
            "in your pocket dimension.");
        ability(
            lore,
            "Tear Rift",
            "Sneak + Hold Right Click",
            "Aim at a clear 3×3 floor.",
            "Charge " + f(t, "portal-charge") + "s to open a portal pair.");
        detail(lore, "Cooldown: " + f(t, "portal-create-cooldown") + "s");
        ability(
            lore,
            "Mend Rift",
            "Sneak + Hold Right Click",
            "Aim at portal; charge " + f(t, "close-charge") + "s to close.",
            "The pocket must have no online players.");
        ability(
            lore,
            "Blink",
            "Hold Right Click",
            "Charge " + f(t, "charge") + "s to dash forward.",
            "Deal true damage and blind players hit.");
        detail(lore, "Cost: 1 charge · Recharge: " + f(t, "recharge") + "s");
      }
      case TOTEM -> {
        ability(
            lore,
            "Vexing Revival",
            "Fatal hit while held in hand",
            "Heal to full; gain bonus hearts,",
            "and strong Strength & Speed.");
        detail(lore, "Cost: 1 charge");
        detail(
            lore,
            "Regain "
                + f(t, "recharge")
                + (settings.integer(t, "recharge") == 1 ? " charge" : " charges")
                + " each dawn.");
        ability(
            lore,
            "Evoker's Wrath",
            "Hold Right Click",
            "Charge " + f(t, "charge") + "s; summon fangs for " + f(t, "duration") + "s.",
            "Slowness " + f(t, "slow-level") + " for " + f(t, "slow-time") + "s on hit.");
        detail(lore, "Radius: " + f(t, "radius") + " blocks · Cooldown: " + f(t, "cooldown") + "s");
      }
      case SERAPH, NEPHILIM -> {
        ability(
            lore,
            "Angel's Curse",
            "Bound offhand (permanent)",
            "Fire Resistance and a golden nametag.",
            "Wither brings Weakness I and Slowness I.");
        ability(
            lore,
            "Communion",
            "Receive positive effects",
            "Share Strength, Speed, Regeneration,",
            "Invisibility, Water Breathing, Jump Boost,",
            "Night Vision and Resistance at half duration.",
            "Instant Health shares half the healing.");
        ability(
            lore,
            "Dawn's Mercy",
            "Fatal hit",
            "Revive at 1 HP with " + f(t, "absorption") + " absorption hearts",
            "until depleted; Regeneration "
                + f(t, "regen-level")
                + " for "
                + f(t, "regen-time")
                + "s.");
        detail(lore, "One revival; refreshes each overworld dawn.");
        if (t == MythicType.SERAPH) {
          ability(
              lore,
              "Holy Power",
              "Bound offhand",
              "Regenerate "
                  + f(t, "power-regen")
                  + " power each second; cap "
                  + f(t, "power-cap")
                  + ".",
              "Each power adds " + f(t, "health-per-power") + " maximum HP.",
              "Kills spread Angel's Curse.");
          ability(
              lore,
              "Holy Flight",
              "Hold Right Click, then release",
              "Charge "
                  + f(t, "charge-min")
                  + "–"
                  + f(t, "charge")
                  + "s; spend "
                  + f(t, "dash-cost")
                  + " power per second.",
              "Fly forward; crossed players take spent power as damage.");
          detail(lore, "Cooldown: " + f(t, "cooldown-min") + "–" + f(t, "cooldown") + "s");
          detail(
              lore,
              "Trail: " + f(t, "fire-damage") + " true HP/tick for " + f(t, "fire-time") + "s.");
          ability(
              lore,
              "Judgment",
              "Sneak + Hold Right Click",
              "Charge " + f(t, "sword-charge") + "s; spend " + f(t, "sword-cost") + " holy power.",
              "A golden sword falls within " + f(t, "sword-radius") + " blocks.",
              "Deals up to " + f(t, "sword-damage") + " damage; launches and slows.");
          detail(lore, "Cooldown: " + f(t, "sword-cooldown") + "s");
          ability(
              lore,
              "Divine Strike",
              "Sneaking critical hit",
              "Spend "
                  + f(t, "critical-cost")
                  + " power for "
                  + f(t, "critical-damage")
                  + " bonus damage.");
        }
        ability(
            lore,
            "Cure",
            "Die to a human's critical axe hit",
            "Break the curse after revival is spent.");
        detail(lore, "Opposing cursed kills convert child hearts.");
      }
      case BLAZING, WITHERED -> {
        ability(
            lore,
            "Undead Curse",
            "Bound offhand (permanent)",
            "Undead ignore you; deal more damage.",
            "Sunlight burns; Weak to smite.");
        detail(lore, "Healing potions hurt; harming heals.");
        if (t == MythicType.BLAZING) {
          ability(
              lore,
              "Infection",
              "Kills / Night attacks",
              "Kills spread the curse and add hearts.",
              "Nighttime attacks inflict Wither.");
          ability(
              lore, "Withering Touch", "Attack during night", "Nighttime attacks inflict Wither.");
        }
        ability(
            lore,
            "Gruesome Revival",
            "Fatal hit",
            "Revive at full health and repel enemies,",
            "but lose 2 hearts.",
            "Fail to revive at 0 hearts remaining.");
        detail(lore, "Recover 1 max heart per 2 min online.");
        if (t == MythicType.BLAZING) {
          ability(
              lore,
              "Spectral Salvo",
              "Hold Right Click",
              "Charge " + f(t, "charge") + "s to fire blue skulls.");
          detail(lore, "Cooldown: " + f(t, "cooldown") + "s");
          ability(
              lore,
              "Haunting Legion",
              "Sneak + Hold Right Click",
              "Charge " + f(t, "summon-charge") + "s to call undead allies.",
              "Summons copy your armor.");
          detail(lore, "Cooldown: " + f(t, "summon-cooldown") + "s");
        }
        ability(lore, "Cure", "Die to Smite + Weakness", "Break the curse.");
      }
    }
    return List.copyOf(lore);
  }

  private static void ability(List<LoreLine> lore, String name, String trigger, String... effects) {
    lore.add(new LoreLine("", NamedTextColor.GRAY));
    if (name.length() + 3 + trigger.length() <= 40)
      lore.add(new LoreLine(name, NamedTextColor.GOLD, trigger));
    else {
      addLines(lore, name, NamedTextColor.GOLD);
      addLines(lore, trigger, NamedTextColor.YELLOW);
    }
    for (String effect : effects) addLines(lore, effect, NamedTextColor.GRAY);
  }

  private static void detail(List<LoreLine> lore, String value) {
    addLines(lore, value, NamedTextColor.GRAY);
  }

  private static void addLines(List<LoreLine> lore, String value, TextColor color) {
    StringBuilder line = new StringBuilder();
    for (String word : value.split(" ")) {
      if (!line.isEmpty() && line.length() + 1 + word.length() > 40) {
        lore.add(new LoreLine(line.toString(), color));
        line.setLength(0);
      }
      if (!line.isEmpty()) line.append(' ');
      line.append(word);
    }
    if (!line.isEmpty()) lore.add(new LoreLine(line.toString(), color));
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
