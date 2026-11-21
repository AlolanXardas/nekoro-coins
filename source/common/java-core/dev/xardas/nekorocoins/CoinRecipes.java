package dev.xardas.nekorocoins;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

/** The recipes of the coins are written from coins.json each time recipes are loaded, as if they came from a data pack. */
public final class CoinRecipes {
    private CoinRecipes() { }

    /** Thrown for an item of a mod that is not installed: that recipe is left out quietly. */
    private static final class MissingMod extends RuntimeException {
        MissingMod() {
            super(null, null, false, false);
        }
    }

    private static final Map<String, Boolean> NAMESPACES = new ConcurrentHashMap<>();

    public static void add(Map<ResourceLocation, JsonElement> recipes) {
        CoinConfig.load();
        if (!CoinConfig.recipesEnabled()) return;
        for (int i = 1; i <= Coins.COUNT; i++) {
            CoinConfig.Coin coin = CoinConfig.coin(i);
            if (!coin.enabled()) continue;
            ResourceLocation id = ResourceLocation.tryBuild(Coins.MODID, Coins.itemName(i));
            try {
                if (coin.recipe().size() > 0) {
                    recipes.put(id, fromConfig(id, coin.recipe()));
                } else if (!coin.recipeItem().isEmpty()) {
                    recipes.put(id, simple(id, ingredient(coin.recipeItem()), coin));
                }
            } catch (MissingMod e) {
                // e.g. a Nekoro Gear material without Nekoro Gear
            } catch (RuntimeException e) {
                Coins.LOGGER.warn("Recipe of {} in coins.json skipped: {}", Coins.itemName(i), e.getMessage());
            }
        }
    }

    /** "pattern" + "key" (shaped) or "ingredients" (shapeless), and "count". */
    private static JsonObject fromConfig(ResourceLocation id, JsonObject config) {
        JsonObject recipe = new JsonObject();
        recipe.addProperty("category", "misc");
        if (config.has("pattern")) {
            recipe.addProperty("type", "minecraft:crafting_shaped");
            recipe.add("pattern", config.getAsJsonArray("pattern").deepCopy());
            JsonObject key = new JsonObject();
            for (Map.Entry<String, JsonElement> e : config.getAsJsonObject("key").entrySet()) {
                key.add(e.getKey(), ingredient(e.getValue().getAsString()));
            }
            recipe.add("key", key);
        } else if (config.has("ingredients")) {
            recipe.addProperty("type", "minecraft:crafting_shapeless");
            JsonArray ingredients = new JsonArray();
            for (JsonElement e : config.getAsJsonArray("ingredients")) ingredients.add(ingredient(e.getAsString()));
            recipe.add("ingredients", ingredients);
        } else {
            throw new IllegalArgumentException("a recipe needs \"pattern\" and \"key\", or \"ingredients\"");
        }
        int count = config.has("count") ? Math.max(1, Math.min(64, config.get("count").getAsInt())) : 1;
        recipe.add("result", result(id, count));
        return recipe;
    }

    /** {"item": ...} or {"tag": ...}. */
    private static JsonObject ingredient(String text) {
        boolean tag = text.startsWith("#");
        ResourceLocation id = ResourceLocation.tryParse(tag ? text.substring(1) : text);
        if (id == null) throw new IllegalArgumentException("not an id: " + text);
        if (!tag && !BuiltInRegistries.ITEM.containsKey(id)) {
            if (!hasNamespace(id.getNamespace())) throw new MissingMod();
            throw new IllegalArgumentException("unknown item " + id);
        }
        JsonObject out = new JsonObject();
        out.addProperty(tag ? "tag" : "item", id.toString());
        return out;
    }

    private static boolean hasNamespace(String namespace) {
        return NAMESPACES.computeIfAbsent(namespace,
                ns -> BuiltInRegistries.ITEM.keySet().stream().anyMatch(key -> key.getNamespace().equals(ns)));
    }

    /** The older recipe: recipe_count of recipe_item make result_count coins. */
    private static JsonObject simple(ResourceLocation id, JsonObject ingredient, CoinConfig.Coin coin) {
        JsonObject recipe = new JsonObject();
        recipe.addProperty("type", "minecraft:crafting_shapeless");
        recipe.addProperty("category", "misc");
        JsonArray ingredients = new JsonArray();
        for (int i = 0; i < coin.recipeCount(); i++) ingredients.add(ingredient);
        recipe.add("ingredients", ingredients);
        recipe.add("result", result(id, coin.resultCount()));
        return recipe;
    }

    private static JsonObject result(ResourceLocation id, int count) {
        JsonObject result = new JsonObject();
        // 1.20.1 reads "item", 1.21 reads "id"; each ignores the other
        result.addProperty("item", id.toString());
        result.addProperty("id", id.toString());
        result.addProperty("count", count);
        return result;
    }
}
