package dev.xardas.nekorocoins;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.stream.JsonReader;

/** Reads config/Nekoro/Coins/coins.json, which is written on first start with the names from the language file. */
public final class CoinConfig {
    /**
     * One coin. An empty name means the language file. recipe is a crafting recipe ({} for none);
     * recipeItem/recipeCount/resultCount is the older simple recipe, still read from files that have it.
     */
    public record Coin(String name, boolean enabled, JsonObject recipe, String recipeItem, int recipeCount, int resultCount) { }

    private static final String HEADER = """
            // Nekoro Coins. One line for each coin; the ids coin001 to coin120 never change.
            // name:    what the coin is called. Empty uses the language file. On a server everyone sees the server's names.
            // enabled: false takes the coin out of the creative tab and removes its recipe. Coins players already have stay.
            // recipe:  a crafting recipe, written like in a data pack:
            //          "pattern" (up to 3 rows of up to 3 letters) with "key" (letter: item or #tag) for a shaped recipe,
            //          or "ingredients" (a list of items or #tags) for a shapeless one; "count": how many coins it makes.
            //          A recipe with an item of a mod that is not installed is left out.
            //          The default recipes use the materials of Nekoro Gear, which have the same colours: the Copper Coin
            //          from 4 copper nuggets around an iron nugget, every other colour from a Copper Coin with 4 pieces of
            //          its material, or with one emerald, diamond or netherite scrap. A symbol coin is the coin of its
            //          colour with an ink sac, a cat coin the coin of its colour with string.
            // Older files may have recipe_item, recipe_count and result_count instead: recipe_count of recipe_item make
            // result_count coins. Both kinds work.
            """;

    /** Smallest piece of each colour's Nekoro Gear material; "1:" means one whole item instead of four pieces. */
    private static final List<String> PIECES = List.of(
            "nekorogear:ruby_shard", "minecraft:redstone", "nekorogear:garnet_shard", "nekorogear:bronze_nugget",
            "nekorogear:jasper_shard", "", "nekorogear:carnelian_shard", "nekorogear:tumbaga_nugget",
            "nekorogear:citrine_shard", "minecraft:gold_nugget", "nekorogear:topaz_shard", "nekorogear:peridot_shard",
            "nekorogear:jade_shard", "nekorogear:epidote_shard", "nekorogear:aventurine_shard", "1:minecraft:emerald",
            "nekorogear:chrysoprase_shard", "nekorogear:amazonite_shard", "nekorogear:mithril_nugget", "nekorogear:chrysocolla_shard",
            "1:minecraft:diamond", "nekorogear:fluorite_shard", "nekorogear:celestine_shard", "nekorogear:sapphire_shard",
            "nekorogear:cobalt_nugget", "minecraft:lapis_lazuli", "nekorogear:lepidolite_shard", "nekorogear:spinel_shard",
            "nekorogear:tanzanite_shard", "nekorogear:sugilite_shard", "minecraft:amethyst_shard", "nekorogear:rhodochrosite_shard",
            "nekorogear:kunzite_shard", "nekorogear:aquamarine_shard", "nekorogear:silver_nugget", "minecraft:iron_nugget",
            "nekorogear:tin_nugget", "nekorogear:lead_nugget", "nekorogear:onyx_shard", "1:minecraft:netherite_scrap");

    private static Path file = Path.of("config", "Nekoro", "Coins", "coins.json");
    private static Coin[] coins = new Coin[0];
    private static boolean recipesEnabled;

    private CoinConfig() { }

    /** Called by the loader entry point with its config folder. */
    public static void init(Path configDir) {
        file = configDir.resolve("Nekoro").resolve("Coins").resolve("coins.json");
        load();
    }

    public static boolean recipesEnabled() {
        return recipesEnabled;
    }

    /** Reads the file, or writes it when it is missing. A coin that cannot be read keeps its default. */
    public static void load() {
        JsonObject names = languageFile();
        JsonObject root = read(names);
        // files from before release 8 have no switch; their recipes keep working (a new file says false)
        recipesEnabled = !root.has("recipes_enabled") || root.get("recipes_enabled").getAsBoolean();
        Coin[] loaded = new Coin[Coins.COUNT];
        for (int i = 1; i <= Coins.COUNT; i++) {
            String id = Coins.itemName(i);
            String name = defaultName(names, i);
            try {
                JsonObject o = root.has(id) ? root.getAsJsonObject(id) : new JsonObject();
                loaded[i - 1] = new Coin(
                        o.has("name") ? o.get("name").getAsString() : name,
                        !o.has("enabled") || o.get("enabled").getAsBoolean(),
                        o.has("recipe") && o.get("recipe").isJsonObject() ? o.getAsJsonObject("recipe") : new JsonObject(),
                        o.has("recipe_item") ? o.get("recipe_item").getAsString().trim() : "",
                        o.has("recipe_count") ? clamp(o.get("recipe_count").getAsInt(), 1, 9) : 1,
                        o.has("result_count") ? clamp(o.get("result_count").getAsInt(), 1, 64) : 1);
            } catch (RuntimeException e) {
                Coins.LOGGER.warn("Could not read {} in coins.json, using its defaults", id, e);
                loaded[i - 1] = new Coin(name, true, new JsonObject(), "", 1, 1);
            }
        }
        coins = loaded;
        CoinNames.fromConfig();
    }

    public static Coin coin(int number) {
        return coins[number - 1];
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static JsonObject read(JsonObject names) {
        String defaults = defaults(names);
        try {
            if (Files.notExists(file)) {
                Files.createDirectories(file.getParent());
                Files.writeString(file, defaults, StandardCharsets.UTF_8);
            }
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                return parse(reader);
            }
        } catch (IOException | RuntimeException e) {
            Coins.LOGGER.error("Could not read {}, using the defaults", file, e);
            return parse(new StringReader(defaults));
        }
    }

    private static JsonObject parse(Reader reader) {
        JsonReader json = new JsonReader(reader);
        json.setLenient(true);
        return JsonParser.parseReader(json).getAsJsonObject();
    }

    private static String defaults(JsonObject names) {
        StringBuilder out = new StringBuilder(HEADER).append("{\n")
                .append("  // false: no coin recipes at all, even the ones written below\n")
                .append("  \"recipes_enabled\": false,\n\n");
        for (int i = 1; i <= Coins.COUNT; i++) {
            out.append("  \"").append(Coins.itemName(i)).append("\": { \"name\": ").append(new JsonPrimitive(defaultName(names, i)))
                    .append(", \"enabled\": true");
            String recipe = defaultRecipe(i);
            if (!recipe.isEmpty()) out.append(", \"recipe\": ").append(recipe);
            out.append(" }").append(i < Coins.COUNT ? ",\n" : "\n");
        }
        return out.append("}\n").toString();
    }

    /**
     * The default recipe as JSON text: coins 001-040 from Nekoro Gear materials, a symbol coin (041-080) from the coin of
     * its colour and an ink sac, a cat coin (081-120) from the coin of its colour and string.
     */
    private static String defaultRecipe(int number) {
        if (number > PIECES.size()) {
            String extra = number <= 80 ? "minecraft:ink_sac" : "minecraft:string";
            String colourCoin = Coins.MODID + ":" + Coins.itemName((number - 1) % 40 + 1);
            return "{ \"ingredients\": [\"" + colourCoin + "\", \"" + extra + "\"], \"count\": 1 }";
        }
        String copperCoin = Coins.MODID + ":" + Coins.itemName(6);
        if (number == 6) {
            return "{ \"pattern\": [\" N \", \"NIN\", \" N \"], \"key\": { \"N\": \"nekorogear:copper_nugget\", "
                    + "\"I\": \"minecraft:iron_nugget\" }, \"count\": 1 }";
        }
        String piece = PIECES.get(number - 1);
        if (piece.startsWith("1:")) {
            return "{ \"ingredients\": [\"" + copperCoin + "\", \"" + piece.substring(2) + "\"], \"count\": 1 }";
        }
        return "{ \"pattern\": [\" P \", \"PCP\", \" P \"], \"key\": { \"P\": \"" + piece + "\", \"C\": \"" + copperCoin
                + "\" }, \"count\": 1 }";
    }

    private static String defaultName(JsonObject names, int number) {
        String key = "item." + Coins.MODID + "." + Coins.itemName(number);
        return names.has(key) ? names.get(key).getAsString() : "";
    }

    private static JsonObject languageFile() {
        String path = "/assets/" + Coins.MODID + "/lang/en_us.json";
        try (InputStream in = CoinConfig.class.getResourceAsStream(path)) {
            if (in == null) throw new IOException(path + " is missing from the jar");
            return parse(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            Coins.LOGGER.error("Could not read the default coin names", e);
            return new JsonObject();
        }
    }
}
