package com.mythicitems;

import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;

/** Message arguments deliberately match Judgment's victim/killer convention. */
enum MythicAttack {
  LASER("%1$s was electrocuted by %2$s"),
  GEYSER("%1$s was violently boiled by %2$s"),
  BLAST("%1$s was obliterated by a sonic blast from %2$s"),
  BARRAGE("%1$s had their life force drained by %2$s"),
  GARDEN("%1$s was reclaimed by %2$s's pale garden"),
  FANGS("%1$s was dragged under by %2$s"),
  REND("%1$s was shattered by %2$s"),
  HOLY_FIRE("%1$s was purified by %2$s"),
  JUDGMENT("%1$s perceived %2$s's true form"),
  SMITE("%1$s was smote by %2$s"),
  FLIGHT("%1$s was swept away by %2$s"),
  SALVO("%1$s was shredded by %2$s"),
  INFECTION("%1$s was infected by %2$s"),
  LEGION("%1$s was overwhelmed by %2$s's haunting legion"),
  LACERATE("%1$s was torn apart by %2$s's lacerating winds");

  final String fallback;

  MythicAttack(String fallback) {
    this.fallback = fallback;
  }

  TranslatableComponent message(Component victim, Component killer) {
    return Component.translatable()
        .key("mythicitems.death." + name().toLowerCase(Locale.ROOT))
        .fallback(fallback)
        .arguments(victim, killer)
        .build();
  }
}
