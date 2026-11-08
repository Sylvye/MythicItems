package com.mythicitems;

import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;

public enum MythicType {
  GUARDIAN(
      "guardian",
      "Tomus Abyssi",
      0x36ced1,
      Material.PRISMARINE_BRICKS,
      Material.CONDUIT,
      Material.HEART_OF_THE_SEA),
  SCULK(
      "sculk",
      "Sculk-Encrusted Jewel",
      0x19bdb4,
      Material.SCULK_CATALYST,
      Material.ECHO_SHARD,
      Material.NETHER_STAR),
  DIAL(
      "dial",
      "Pale Dial",
      0xc8d8ba,
      Material.PALE_OAK_LOG,
      Material.RESIN_BLOCK,
      Material.CREAKING_HEART),
  REND(
      "rend",
      "Dimension’s Rend",
      0xe8a7bc,
      Material.GOLD_BLOCK,
      Material.AMETHYST_CLUSTER,
      Material.NETHER_STAR),
  TOTEM(
      "totem",
      "Hexed Totem",
      0xf0bc55,
      Material.EMERALD_BLOCK,
      Material.NETHERITE_INGOT,
      Material.TOTEM_OF_UNDYING),
  BLAZING(
      "blazing",
      "Blazing Wither Heart",
      0xe8815b,
      Material.WITHER_SKELETON_SKULL,
      Material.NETHERITE_INGOT,
      Material.NETHER_STAR),
  WITHERED("withered", "Withered Heart", 0xa47791, null, null, null),
  SERAPH(
      "seraph",
      "Seraph Heart",
      0xffcf54,
      Material.TOTEM_OF_UNDYING,
      Material.NETHERITE_INGOT,
      Material.NETHER_STAR),
  NEPHILIM("nephilim", "Nephilim Heart", 0xffcf54, null, null, null),
  ZEPHYR(
      "zephyr",
      "Zephyr Soul",
      0xb9c6ff,
      Material.FLOW_ARMOR_TRIM_SMITHING_TEMPLATE,
      Material.GUSTER_BANNER_PATTERN,
      Material.HEAVY_CORE);
  public final String key, title;
  public final TextColor color;
  public final Material corner, edge, center;

  MythicType(String key, String title, int color, Material corner, Material edge, Material center) {
    this.key = key;
    this.title = title;
    this.color = TextColor.color(color);
    this.corner = corner;
    this.edge = edge;
    this.center = center;
  }

  public boolean heart() {
    return undead() || angel();
  }

  public boolean undead() {
    return this == BLAZING || this == WITHERED;
  }

  public boolean angel() {
    return this == SERAPH || this == NEPHILIM;
  }

  public boolean child() {
    return this == WITHERED || this == NEPHILIM;
  }

  public MythicType parentType() {
    return this == WITHERED ? BLAZING : this == NEPHILIM ? SERAPH : this;
  }

  public MythicType childType() {
    return angel() ? NEPHILIM : WITHERED;
  }

  public Material base() {
    return Material.PAPER;
  }

  public static MythicType parse(String key) {
    if ("spyglass".equalsIgnoreCase(key)) return REND;
    for (var type : values()) if (type.key.equalsIgnoreCase(key)) return type;
    return null;
  }
}
