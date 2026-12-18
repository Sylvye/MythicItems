package com.mythicitems;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Consumable;
import io.papermc.paper.datacomponent.item.consumable.ItemUseAnimation;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.*;
import org.bukkit.*;
import org.bukkit.inventory.ItemFlag;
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
    meta.addItemFlags(ItemFlag.HIDE_UNBREAKABLE);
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
    if (a != null && t == MythicType.SCULK) {
      lore.add(text("Absorb mode: " + (a.absorbXp ? "ON" : "OFF"), t.color));
      lore.add(
          text(
              "Bank: " + String.format(Locale.ROOT, "%.1f", StateStore.levelAtXp(a.xp)) + " levels",
              t.color));
    }
    if (a != null && t.angel()) {
      lore.add(text("Revival: " + a.charges + " / 1", t.color));
    }
    if (a != null && (t == MythicType.TOTEM || t == MythicType.REND))
      lore.add(text("Charges: " + a.charges + " / " + settings.integer(t, "cap"), t.color));
    if (!settings.on(t, "enabled")) lore.add(text("Abilities disabled", NamedTextColor.RED));
    lore.add(Component.empty());
    lore.add(text(t.child() ? "LEGENDARY" : "MYTHIC", t.color).decorate(TextDecoration.BOLD));
    meta.lore(lore);
    stack.setItemMeta(meta);
    if (t == MythicType.REND
        || t == MythicType.GUARDIAN
        || t == MythicType.SCULK
        || t == MythicType.DIAL
        || t == MythicType.BLAZING
        || t == MythicType.TOTEM
        || t == MythicType.SERAPH
        || t == MythicType.ZEPHYR)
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
    if (stack.getType() == made.getType()
        && stack.getItemMeta().equals(made.getItemMeta())
        && Objects.equals(
            stack.getData(DataComponentTypes.CONSUMABLE),
            made.getData(DataComponentTypes.CONSUMABLE))) return;
    if (a.type == MythicType.REND
        || a.type == MythicType.TOTEM
        || a.type == MythicType.SERAPH
        || a.type == MythicType.ZEPHYR) {
      if (a.type == MythicType.REND) stack.setType(Material.PAPER);
      stack.setData(DataComponentTypes.CONSUMABLE, made.getData(DataComponentTypes.CONSUMABLE));
    }
    var meta = stack.getItemMeta();
    var generated = made.getItemMeta();
    generated.getPersistentDataContainer().copyTo(meta.getPersistentDataContainer(), true);
    meta.displayName(generated.displayName());
    meta.lore(generated.lore());
    meta.setItemModel(generated.getItemModel());
    meta.setEnchantmentGlintOverride(generated.getEnchantmentGlintOverride());
    meta.setMaxStackSize(generated.getMaxStackSize());
    meta.setUnbreakable(generated.isUnbreakable());
    meta.addItemFlags(ItemFlag.HIDE_UNBREAKABLE);
    if (!meta.equals(stack.getItemMeta())) stack.setItemMeta(meta);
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
          case SCULK -> "Convert stored XP into sculk power.";
          case DIAL -> "Call upon the pale garden.";
          case REND -> "Tear a path through dimensions.";
          case TOTEM -> "Rise like the phoenix.";
          case BLAZING -> "An undead curse that grows with kills.";
          case WITHERED -> "Serve the tyrant king. At all costs.";
          case SERAPH -> "An angelic curse fueled by holy power.";
          case NEPHILIM -> "Serve your holy savior. At all costs.";
          case ZEPHYR -> "Command the lashing winds.";
        };
    addLines(lore, summary, NamedTextColor.GRAY);
    switch (t) {
      case ZEPHYR -> {
        ability(
            lore,
            "Breezey Blasts",
            "Passive",
            "Thrown wind charges gain " + f(t, "wind-multiplier") + "x impulse.");
        ability(
            lore,
            MythicAbility.BOUNCE.title,
            "Charge Right Click",
            "Charge " + f(t, "charge") + "s. Launch upward and forward,",
            "then rebound up to " + f(t, "rebounds") + " times on landing.",
            "Sneak in midair to stomp.",
            "Landing bursts grow with fall height.",
            "Disable targets' thrown wind charges for " + f(t, "wind-lock-time") + "s.");
        detail(lore, "Cooldown: " + f(t, "cooldown") + "s");
        ability(
            lore,
            MythicAbility.LACERATE.title,
            "Sneak + Charge Right Click",
            "Charge " + f(t, "lacerate-charge") + "s. Capture targets within",
            f(t, "lacerate-radius") + " blocks, striking " + f(t, "lacerate-hits") + " times",
            "for " + f(t, "lacerate-damage") + " damage through hit invulnerability.",
            "Each landed hit lifts targets one step and holds them in the air.",
            "The full combo lifts targets up to " + f(t, "lacerate-lift-height") + " blocks.",
            "One blocked hit disables a raised shield for five seconds.",
            "Held players cannot throw or teleport with ender pearls.",
            "Launch hit enemies up and away, applying Slowness "
                + f(t, "lacerate-slow-level")
                + " for "
                + f(t, "lacerate-slow-time")
                + "s.");
        detail(lore, "Cooldown: " + f(t, "lacerate-cooldown") + "s");
      }
      case GUARDIAN -> {
        ability(
            lore,
            "Hydrodynamics",
            "Passive",
            "In water or rain: Dolphin's Grace, Water",
            "Breathing and Strength " + f(t, "strength") + ".",
            "Immune to Mining Fatigue. Guardians leave you alone.");
        ability(
            lore,
            MythicAbility.BEAM.title,
            "Sneak + Hold Right Click",
            "Charge " + f(t, "charge") + "s. Break blocks and",
            "damage enemies caught in your path.",
            "A landed hit or releasing use ends the beam.");
        detail(lore, "Cooldown: " + f(t, "cooldown") + "s");
        ability(
            lore,
            MythicAbility.GEYSER.title,
            "Charge Right Click",
            "Gain pressure while charging.",
            "Pressure increases geyser effectiveness.",
            "Charging interrupted by taking damage.");
        detail(lore, "Cooldown: " + f(t, "geyser-cooldown") + "s");
      }
      case SCULK -> {
        ability(
            lore,
            "Sculk Veil",
            "Passive",
            "Sculk sensors and Wardens ignore you.",
            "Block Darkness and store earned XP.");
        detail(lore, "XP capacity: " + f(t, "cap") + " levels");
        ability(
            lore,
            "Absorb Mode",
            "Shift + Right Click",
            "Toggle XP absorption on or off.",
            "Turn off to repair Mending gear with XP.");
        ability(
            lore,
            MythicAbility.DETONATION.title,
            "Charge Right Click",
            "Spend more XP for a stronger blast.",
            "Knock back enemies and spread sculk.");
        detail(
            lore,
            "Wind-up: " + f(t, "windup") + "s · Charge: " + f(t, "charge-rate") + " levels/s");
        int minimum = settings.sculkMinimumSpend();
        int maximum = settings.integer(t, "max-spend");
        String cost = minimum == maximum ? Integer.toString(maximum) : minimum + "–" + maximum;
        detail(lore, "Cost: " + cost + " stored levels");
        detail(lore, "Cooldown: " + f(t, "cooldown") + "s");
      }
      case DIAL -> {
        ability(
            lore,
            "Stalker",
            "Passive",
            "Creakings ignore you.",
            "Gain resistance in pale gardens.",
            "Stare at players' backs for +"
                + format(settings.value(t, "speed") * 100)
                + "% speed.");
        ability(
            lore,
            MythicAbility.BARRAGE.title,
            "Hold Right Click",
            f(t, "barrage-charge") + "s charge · " + f(t, "barrage-cooldown") + "s cooldown",
            f(t, "barrage-count")
                + " shots: "
                + f(t, "barrage-damage")
                + " damage, -"
                + f(t, "barrage-health-loss")
                + " max HP/hit.",
            "Blindness; max HP returns after " + f(t, "barrage-health-recovery") + "s.");
        ability(
            lore,
            MythicAbility.RECKONING.title,
            "Shift + Hold Use",
            "Charge " + f(t, "charge") + "s · Once per night",
            "Garden & Creakings that drain max HP.");
      }
      case REND -> {
        ability(
            lore,
            "Pocket Boons",
            "Passive",
            "Gain Resistance and Regeneration",
            "in your pocket dimension.");
        ability(
            lore,
            MythicAbility.OPEN.title,
            "Sneak + Hold Right Click",
            "Aim at a clear 3×3 floor.",
            "Charge " + f(t, "portal-charge") + "s to open a portal pair.");
        detail(lore, "Cooldown: " + f(t, "portal-create-cooldown") + "s");
        ability(
            lore,
            MythicAbility.CLOSE.title,
            "Sneak + Hold Right Click",
            "Aim at portal; charge " + f(t, "close-charge") + "s to close.",
            "The pocket must have no players inside.");
        ability(
            lore,
            MythicAbility.BLINK.title,
            "Hold Right Click",
            "Charge " + f(t, "charge") + "s to dash forward.",
            "Deal true damage and blind players hit.");
        detail(lore, "Cost: 1 charge · Recharge: " + f(t, "recharge") + "s");
      }
      case TOTEM -> {
        ability(
            lore,
            "Vexing Revival",
            "Fatal hit while held",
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
            MythicAbility.WRATH.title,
            "Hold Right Click",
            "Charge " + f(t, "charge") + "s; summon fangs for " + f(t, "duration") + "s.",
            "Pull nearby enemies down and summon fangs beneath them.",
            "Slowness " + f(t, "slow-level") + " for " + f(t, "slow-time") + "s on hit.");
        detail(lore, "Radius: " + f(t, "radius") + " blocks · Cooldown: " + f(t, "cooldown") + "s");
      }
      case SERAPH, NEPHILIM -> {
        ability(
            lore,
            "Angel's Curse",
            "Bound offhand",
            "Permanent fire resistance.",
            "Share non-ambient positive effects",
            "with other angels.",
            "Wither weakens you.");
        ability(lore, "Enlightenment", "On Player Kill", "Kills spread Angel's Curse.");
        ability(
            lore,
            "Rebirth",
            "Fatal hit",
            "Revive at 1 HP with " + f(t, "absorption") + " absorption hearts",
            "until depleted; Regeneration "
                + f(t, "regen-level")
                + " for "
                + f(t, "regen-time")
                + "s.");
        detail(lore, "Recharges after 10 minutes");
        detail(lore, "spent alive and online.");
        detail(lore, "Revival ignites holy fire within 3 blocks.");
        if (t == MythicType.SERAPH) {
          ability(
              lore,
              "Holy Power",
              "Bound offhand",
              "Regenerate "
                  + f(t, "power-regen")
                  + " power each second; max "
                  + f(t, "power-cap")
                  + ".",
              "Each power adds " + f(t, "health-per-power") + " maximum HP.");
          ability(
              lore,
              MythicAbility.FLIGHT.title,
              "Charge Right Click",
              "Charge "
                  + f(t, "charge-min")
                  + "–"
                  + f(t, "charge")
                  + "s; spend "
                  + f(t, "dash-cost")
                  + " power per second.",
              "Fly forward; crossed players take spent power as magic damage.");
          detail(lore, "Cooldown: " + f(t, "cooldown-min") + "–" + f(t, "cooldown") + "s");
          detail(
              lore,
              "Fire: "
                  + f(t, "fire-damage")
                  + " true HP / "
                  + f(t, "fire-pulse")
                  + "s; lasts "
                  + f(t, "fire-time")
                  + "s.");
          ability(
              lore,
              MythicAbility.JUDGMENT.title,
              "Sneak + Hold Right Click",
              "Charge " + f(t, "sword-charge") + "s; spend " + f(t, "sword-cost") + " holy power.",
              "Up to "
                  + f(t, "sword-damage")
                  + " damage; radius "
                  + f(t, "sword-radius")
                  + ", height "
                  + f(t, "sword-height-above")
                  + ".",
              "Launch & slow; "
                  + f(t, "pool-time")
                  + "s pool: Heal "
                  + f(t, "pool-heal-level")
                  + "/Resist "
                  + f(t, "pool-resistance-level")
                  + ".");
          detail(lore, "Judgment deals double armor durability damage.");
          detail(lore, "Cooldown: " + f(t, "sword-cooldown") + "s");
          ability(
              lore,
              "Divine Smite",
              "Sneaking critical hit",
              "Spend "
                  + f(t, "critical-cost")
                  + " power for "
                  + f(t, "critical-damage")
                  + " bonus damage.");
        }
      }
      case BLAZING, WITHERED -> {
        ability(
            lore,
            "Undead Curse",
            "Bound offhand",
            "Undead ignore you.",
            "Higher base damage on melee attacks",
            "Sunlight burns; Weak to smite.");
        detail(lore, "Undead potion inversions & immunities apply.");
        ability(lore, "Infection", "On Player Kill", "Killing players spreads the curse");
        if (t == MythicType.BLAZING) {
          detail(lore, "Each infection raises max health.");
        }
        if (t == MythicType.BLAZING) {
          ability(lore, "Withering Touch", "Night attacks", "Nighttime attacks inflict Wither.");
        }
        ability(
            lore,
            "Gruesome Revival",
            "Fatal hit",
            "Revive at full health and repel enemies,",
            "but lose 2 hearts.",
            "Fail to revive at 0 hearts remaining.");
        detail(lore, "Recover 1 max heart every 2 min.");
        if (t == MythicType.BLAZING) {
          ability(
              lore,
              MythicAbility.SALVO.title,
              "Hold Right Click",
              "Charge "
                  + f(t, "charge")
                  + "s to fire "
                  + f(t, "blue-skull-count")
                  + " blue skulls.");
          detail(lore, "Cooldown: " + f(t, "cooldown") + "s");
          ability(
              lore,
              MythicAbility.LEGION.title,
              "Sneak + Hold Right Click",
              "Charge " + f(t, "summon-charge") + "s to call undead allies.",
              "Summons copy your armor.");
          detail(lore, "Cooldown: " + f(t, "summon-cooldown") + "s");
        }
      }
    }
    if (t.heart() && !t.child()) {
      lore.add(new LoreLine("", NamedTextColor.GRAY));
      lore.add(new LoreLine("Hardcore", NamedTextColor.GOLD));
      detail(lore, "Final death destroys this heart.");
      if (settings.hardcoreBans())
        detail(lore, t.angel()
            ? "You and your Nephilim are permanently banned."
            : "You and your Withered are permanently banned.");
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
