# Supplied sprite sources

Original pixels are preserved. `tools/build_pack.py` crops frames and transposes the parent-heart strip without resampling or recoloring.

- `blazing.png`, `seraph.png`: horizontal animation; two ticks per frame.
- `dial.png`: 64 clock frames, selected by world time.
- `totem.png`: four frames, left to right: three, two, one, zero charges.
- `guardian.png`, `sculk.png`, `rend.png`, `withered.png`, `nephilim.png`, `zephyr.png`: unchanged static sprites.

Every frame is 16 × 16. Withered uses the corrected supplied 16 × 16 source unchanged.
