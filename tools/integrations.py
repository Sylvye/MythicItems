from pathlib import Path

cc = Path('C:/Documents/BountySMP/ConfigurableCrafts')
il = Path('C:/Documents/BountySMP/ItemLock')
def change(path, old, new):
    s=path.read_text(encoding='utf-8')
    assert old in s, (path, old[:80])
    path.write_text(s.replace(old,new),encoding='utf-8')

change(cc/'build.gradle.kts','1.21.11-R0.1-SNAPSHOT','26.2.build.129-stable')
change(cc/'build.gradle.kts','JavaLanguageVersion.of(21)','JavaLanguageVersion.of(25)')
change(cc/'build.gradle.kts','options.release.set(21)','options.release.set(25)')
change(cc/'build.gradle.kts','mockbukkit-v1.21:4.110.0','mockbukkit-v26.2:4.116.1')
change(cc/'src/main/resources/plugin.yml',"api-version: '1.21.11'","api-version: '26.2'")
change(il/'build.gradle.kts','26.2.build.120-stable','26.2.build.129-stable')

p=cc/'src/main/java/com/bountysmp/configurablecrafts/model/RecipeLimit.java'
change(p,'return crafts > 0 && windowSeconds > 0;','return crafts > 0 && windowSeconds >= 0;')
change(p,'    public int crafts() {','    public boolean permanent() { return enabled() && windowSeconds == 0; }\n\n    public int crafts() {')
p=cc/'src/main/java/com/bountysmp/configurablecrafts/crafting/CraftLimitTracker.java'
change(p,'        long remaining = Math.max','        if (limit.permanent()) return "This recipe has reached its permanent " + label + " crafting limit.";\n        long remaining = Math.max')
change(p,'            scheduleSave();','            if (globalLimit.permanent() || playerLimit.permanent()) saveNow(); else scheduleSave();')
change(p,'windowSeconds <= 0L','windowSeconds < 0L')
change(p,'return now >= startedAtMillis + windowSeconds * 1000L;','return windowSeconds > 0 && now >= startedAtMillis + windowSeconds * 1000L;')
change(p,'window.windowSeconds != limit.windowSeconds()','(window.windowSeconds != limit.windowSeconds() && window.windowSeconds != 0)')
change(p,'            yaml.save(file);','''            java.nio.file.Path temp = file.toPath().resolveSibling(file.getName() + ".tmp");
            yaml.save(temp.toFile());
            try { java.nio.file.Files.move(temp, file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE); }
            catch (java.nio.file.AtomicMoveNotSupportedException e) { java.nio.file.Files.move(temp, file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING); }''')
p=cc/'src/main/java/com/bountysmp/configurablecrafts/ConfigurableCraftsPlugin.java'
change(p,'    @Override\n    public void onEnable()', '''    public ManagedRecipeRegistry registry() { return recipeRegistry; }
    public void openRecipe(org.bukkit.entity.Player player, String id) { guiManager.openRecipe(player, id); }

    @Override
    public void onEnable()''')
p=cc/'src/main/java/com/bountysmp/configurablecrafts/gui/GuiManager.java'
change(p,'    private void openEditor(Player player, EditorSession session) {','''    public void openRecipe(Player player, String id) {
        ManagedRecipe recipe = registry.byId(id);
        if (recipe != null) openEditor(player, new EditorSession(recipe.copy(), !isAdmin(player)));
    }

    private void openEditor(Player player, EditorSession session) {''')
change(p,'return limit.enabled() ? limit.crafts() + " crafts per " + formatDuration(limit.windowSeconds()) : "No limit.";', 'return limit.permanent() ? limit.crafts() + " crafts, permanently" : limit.enabled() ? limit.crafts() + " crafts per " + formatDuration(limit.windowSeconds()) : "No limit.";')
p=cc/'src/main/java/com/bountysmp/configurablecrafts/crafting/ManagedRecipeRegistry.java'
change(p,'public final class ManagedRecipeRegistry {','''public final class ManagedRecipeRegistry {
    private final java.util.Map<String, com.bountysmp.configurablecrafts.api.OwnedRecipe> owned = new java.util.HashMap<>();
    public com.bountysmp.configurablecrafts.api.OwnedRecipe owner(String id) { return owned.get(id); }
    public void registerOwned(ManagedRecipe defaults, com.bountysmp.configurablecrafts.api.OwnedRecipe policy) {
        owned.put(defaults.id(), policy);
        ManagedRecipe recipe = byId(defaults.id());
        upsert(recipe == null ? defaults : recipe);
    }
    private void enforceOwned(ManagedRecipe recipe) {
        var policy = owner(recipe.id());
        if (policy == null) return;
        recipe.setKind(com.bountysmp.configurablecrafts.model.RecipeKind.SHAPED);
        recipe.setSourceKey(null);
        recipe.setResult(policy.preview());
        recipe.setAllowCrafters(false);
        recipe.setGlobalLimit(new com.bountysmp.configurablecrafts.model.RecipeLimit(1, 0));
    }
''')
change(p,'    public String validateForSave(ManagedRecipe recipe) {','''    public String validateForSave(ManagedRecipe recipe) {
        for (var entry : owned.entrySet()) {
            if (!entry.getKey().equals(recipe.id()) && entry.getValue().matches(recipe.result()))
                return "That output belongs to another plugin's permanent recipe.";
        }
        enforceOwned(recipe);''')
change(p,'    public void upsert(ManagedRecipe recipe) {','    public void upsert(ManagedRecipe recipe) {\n        enforceOwned(recipe);')
change(p,'    public void removeOrRevert(String id) {','''    public void removeOrRevert(String id) {
        if (owner(id) != null) {
            ManagedRecipe existing = byId(id);
            if (existing != null) { existing.setEnabled(false); upsert(existing); }
            return;
        }''')
p=cc/'src/main/java/com/bountysmp/configurablecrafts/crafting/CraftingListener.java'
change(p,'        int craftCount = craftCount(event, recipe);\n        limitTracker.consume', '        if (registry.owner(recipe.id()) != null) return;\n        int craftCount = craftCount(event, recipe);\n        limitTracker.consume')
change(p,'        int craftCount = craftCount(event, recipe);\n        String limitFailure', '        int craftCount = registry.owner(recipe.id()) != null ? 1 : craftCount(event, recipe);\n        String limitFailure')
change(p,'return ConditionValidator.failureReason(recipe, player) == null && RecipePattern.matches(recipe, matrix);','return ConditionValidator.failureReason(recipe, player) == null && RecipePattern.matches(recipe, matrix) && limitTracker.check(recipe, player.getUniqueId(), 1) == null && (registry.owner(recipe.id()) == null || registry.owner(recipe.id()).failure(player) == null);')
change(p,'    private void validateCraft(CraftItemEvent event) {','''    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onOwnedCraft(CraftItemEvent event) {
        ManagedRecipe recipe = managedRecipe(event.getRecipe());
        if (recipe == null || registry.owner(recipe.id()) == null) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;
        var policy = registry.owner(recipe.id());
        String failure = policy.failure(player);
        if (failure == null && !valid(recipe, player, event.getInventory().getMatrix())) failure = "This mythic cannot be crafted now.";
        boolean shift = event.isShiftClick();
        boolean pickup = event.getAction() == InventoryAction.PICKUP_ALL || event.getAction() == InventoryAction.PICKUP_HALF
            || event.getAction() == InventoryAction.PICKUP_ONE || event.getAction() == InventoryAction.PICKUP_SOME;
        if (!shift && (!pickup || (event.getCursor() != null && !event.getCursor().getType().isAir()))) failure = "Use an empty cursor or shift-click to craft.";
        if (shift && player.getInventory().firstEmpty() < 0) failure = "Make room in your inventory first.";
        if (failure != null) { player.sendMessage(failure); return; }
        var gate = new com.bountysmp.configurablecrafts.api.OwnedCraftEvent(player, recipe.id());
        plugin.getServer().getPluginManager().callEvent(gate);
        if (gate.isCancelled()) return;
        ItemStack output;
        try {
            output = policy.create(player);
            String limit = limitTracker.tryConsume(recipe, player.getUniqueId(), 1);
            if (limit != null) { player.sendMessage(limit); return; }
        } catch (RuntimeException ex) { plugin.getLogger().log(java.util.logging.Level.SEVERE, "Owned craft persistence failed", ex); return; }
        ItemStack[] matrix = event.getInventory().getMatrix();
        for (int i = 0; i < matrix.length; i++) if (matrix[i] != null && !matrix[i].getType().isAir()) {
            MaterialRemainder: {
                org.bukkit.Material remainder = matrix[i].getType().getCraftingRemainingItem();
                if (matrix[i].getAmount() == 1) { matrix[i] = remainder == null ? null : new ItemStack(remainder); break MaterialRemainder; }
                matrix[i].subtract(1);
                if (remainder != null) player.getInventory().addItem(new ItemStack(remainder)).values().forEach(left -> player.getWorld().dropItemNaturally(player.getLocation(), left));
            }
        }
        event.getInventory().setMatrix(matrix);
        event.getInventory().setResult(null);
        if (shift) player.getInventory().addItem(output); else player.setItemOnCursor(output);
        policy.completed(player, output);
    }

    private void validateCraft(CraftItemEvent event) {''')

p=il/'src/main/java/com/bountysmp/itemlock/model/MatchType.java'
change(p,'    EXACT;','    EXACT,\n    PERSISTENT_TAG;')
change(p,'return this == MATERIAL ? EXACT : MATERIAL;','return values()[(ordinal() + 1) % values().length];')
p=il/'src/main/java/com/bountysmp/itemlock/model/LockDefinition.java'
change(p,'    private String id;','    private String id;\n    private String persistentTag = "mythicitems:type";\n    public String persistentTag() { return persistentTag; }\n    public void setPersistentTag(String key) { persistentTag = key; }')
change(p,'        copy.enabled = enabled;','        copy.persistentTag = persistentTag;\n        copy.enabled = enabled;')
p=il/'src/main/java/com/bountysmp/itemlock/lock/ItemMatcher.java'
change(p,'        if (definition.matchType() == MatchType.MATERIAL) {','''        if (definition.matchType() == MatchType.PERSISTENT_TAG) {
            NamespacedKey key = NamespacedKey.fromString(definition.persistentTag());
            if (key == null) return false;
            String expected = sample.getPersistentDataContainer().get(key, org.bukkit.persistence.PersistentDataType.STRING);
            return expected != null && expected.equals(itemStack.getPersistentDataContainer().get(key, org.bukkit.persistence.PersistentDataType.STRING));
        }
        if (definition.matchType() == MatchType.MATERIAL) {''')
p=il/'src/main/java/com/bountysmp/itemlock/storage/LockRepository.java'
change(p,'        definition.setEnabled(section.getBoolean("enabled", true));','        definition.setEnabled(section.getBoolean("enabled", true));\n        definition.setPersistentTag(section.getString("persistent-tag", "mythicitems:type"));')
change(p,'        section.set("enabled", definition.enabled());','        section.set("enabled", definition.enabled());\n        section.set("persistent-tag", definition.persistentTag());')
