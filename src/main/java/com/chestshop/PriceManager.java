package com.chestshop;

import java.io.IOException;
import java.io.Reader;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.item.crafting.IRecipeType;
import net.minecraft.item.crafting.Ingredient;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Works out a price for EVERY registered item (vanilla and modded).
 *
 * Order of priority for each item:
 *   1. config/chestshop/prices.json (your edits; a value <= 0 removes the item from the shop)
 *   2. built-in price table for vanilla raw materials
 *   3. cost of the cheapest crafting / smelting recipe (ingredients x craftMarkup)
 *   4. fallback by name (logs, ores, ...) and finally by item rarity
 *
 * The first time an item is seen its generated price is written into prices.json so you can edit it.
 */
public final class PriceManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type MAP_TYPE = new TypeToken<Map<String, Double>>() {
    }.getType();

    private static final Map<Item, Long> PRICES = new HashMap<>();
    private static List<Item> items = new ArrayList<>();
    private static List<String> namespaces = new ArrayList<>();

    // --- working state while computing ---
    private static Map<String, Long> overrides = new HashMap<>();
    private static Map<Item, List<IRecipe<?>>> recipeIndex = new HashMap<>();
    private static Map<Item, Long> memo = new HashMap<>();
    private static int cuts = 0;

    /** Items that must never be sold in the shop. */
    private static final Set<String> BLACKLIST = new HashSet<>(Arrays.asList(
            "minecraft:air", "minecraft:bedrock", "minecraft:barrier", "minecraft:command_block",
            "minecraft:chain_command_block", "minecraft:repeating_command_block",
            "minecraft:command_block_minecart", "minecraft:structure_block", "minecraft:structure_void",
            "minecraft:jigsaw", "minecraft:debug_stick", "minecraft:knowledge_book", "minecraft:spawner",
            "minecraft:end_portal_frame", "minecraft:petrified_oak_slab", "minecraft:farmland",
            "minecraft:grass_path", "minecraft:chorus_plant", "minecraft:reinforced_deepslate"));

    /** Built-in dollar prices for vanilla raw materials (everything else is derived). */
    private static final Map<String, Double> BASE = new HashMap<>();

    private static void base(String path, double dollars) {
        BASE.put("minecraft:" + path, dollars);
    }

    static {
        // blocks
        base("cobblestone", 1);
        base("dirt", 1);
        base("gravel", 1);
        base("sand", 2);
        base("red_sand", 2);
        base("netherrack", 1);
        base("end_stone", 3);
        base("obsidian", 30);
        base("clay_ball", 3);
        base("ice", 4);
        base("snow_block", 2);
        base("snowball", 1);
        base("cactus", 3);
        base("vine", 2);
        base("lily_pad", 4);
        base("sugar_cane", 3);
        base("bamboo", 2);
        base("kelp", 2);
        base("sea_pickle", 5);
        base("seagrass", 1);
        base("grass", 1);
        base("fern", 1);
        base("dead_bush", 1);
        base("mycelium", 10);
        base("podzol", 6);
        base("soul_sand", 4);
        base("soul_soil", 4);
        base("magma_block", 8);
        base("glowstone_dust", 8);
        base("crying_obsidian", 80);
        base("ancient_debris", 350);
        base("sponge", 60);
        base("wet_sponge", 60);
        base("turtle_egg", 60);
        // ores / minerals
        base("coal", 8);
        base("iron_ingot", 20);
        base("gold_ingot", 45);
        base("diamond", 150);
        base("emerald", 100);
        base("lapis_lazuli", 10);
        base("redstone", 6);
        base("quartz", 12);
        base("netherite_scrap", 300);
        base("iron_ore", 20);
        base("gold_ore", 45);
        base("nether_gold_ore", 12);
        base("prismarine_shard", 8);
        base("prismarine_crystals", 12);
        // mob drops
        base("string", 3);
        base("leather", 8);
        base("feather", 2);
        base("bone", 4);
        base("gunpowder", 10);
        base("flint", 3);
        base("slime_ball", 15);
        base("blaze_rod", 40);
        base("ender_pearl", 50);
        base("ghast_tear", 100);
        base("ink_sac", 6);
        base("spider_eye", 5);
        base("rotten_flesh", 1);
        base("phantom_membrane", 40);
        base("rabbit_hide", 4);
        base("rabbit_foot", 60);
        base("scute", 40);
        base("shulker_shell", 300);
        base("nautilus_shell", 150);
        base("heart_of_the_sea", 1500);
        base("nether_star", 5000);
        base("dragon_egg", 10000);
        base("dragon_breath", 100);
        base("elytra", 8000);
        base("totem_of_undying", 1500);
        base("trident", 1500);
        base("wither_skeleton_skull", 1500);
        base("name_tag", 80);
        base("saddle", 100);
        base("experience_bottle", 40);
        base("honeycomb", 10);
        base("honey_bottle", 12);
        base("egg", 3);
        // farming / food
        base("wheat", 3);
        base("wheat_seeds", 1);
        base("pumpkin_seeds", 2);
        base("melon_seeds", 2);
        base("beetroot_seeds", 2);
        base("carrot", 3);
        base("potato", 3);
        base("beetroot", 3);
        base("apple", 5);
        base("melon_slice", 2);
        base("pumpkin", 6);
        base("cocoa_beans", 5);
        base("sweet_berries", 3);
        base("nether_wart", 6);
        base("chorus_fruit", 8);
        base("brown_mushroom", 3);
        base("red_mushroom", 3);
        base("crimson_fungus", 6);
        base("warped_fungus", 6);
        base("beef", 8);
        base("porkchop", 8);
        base("chicken", 6);
        base("mutton", 6);
        base("rabbit", 6);
        base("cod", 4);
        base("salmon", 5);
        base("tropical_fish", 6);
        base("pufferfish", 8);
        base("milk_bucket", 15);
        base("water_bucket", 10);
        base("lava_bucket", 25);
        base("bucket", 60);
    }

    private PriceManager() {
    }

    // ------------------------------------------------------------------ public API

    /** Buy price in cents, or 0 if the item is not for sale. */
    public static long getBuyPrice(Item item) {
        Long p = PRICES.get(item);
        return p == null ? 0L : p;
    }

    /** Sell price in cents, or 0 if the item cannot be sold. */
    public static long getSellPrice(Item item) {
        long buy = getBuyPrice(item);
        if (buy <= 0L) {
            return 0L;
        }
        long sell = (long) Math.floor(buy * ShopConfig.SELL_RATIO.get());
        return Math.max(1L, sell);
    }

    public static List<Item> getShopItems() {
        return items;
    }

    public static List<String> getNamespaces() {
        return namespaces;
    }

    public static String idOf(Item item) {
        ResourceLocation rl = item.getRegistryName();
        return rl == null ? "" : rl.toString();
    }

    public static void clear() {
        PRICES.clear();
        items = new ArrayList<>();
        namespaces = new ArrayList<>();
    }

    // ------------------------------------------------------------------ loading

    public static synchronized void load(MinecraftServer server) {
        PRICES.clear();

        Path dir = FMLPaths.CONFIGDIR.get().resolve("chestshop");
        Path file = dir.resolve("prices.json");
        Map<String, Double> saved = readFile(file);

        overrides = new HashMap<>();
        for (Map.Entry<String, Double> e : saved.entrySet()) {
            if (e.getValue() != null) {
                overrides.put(e.getKey(), Money.toCents(e.getValue()));
            }
        }

        indexRecipes(server);
        memo = new HashMap<>();
        cuts = 0;

        Map<String, Double> out = new TreeMap<>(saved);
        int generated = 0;
        for (Item item : ForgeRegistries.ITEMS) {
            String id = idOf(item);
            if (id.isEmpty()) {
                continue;
            }
            long cents = price(item, new HashSet<Item>(), 0);
            if (cents > 0L) {
                PRICES.put(item, cents);
                if (!saved.containsKey(id)) {
                    out.put(id, cents / 100.0D);
                    generated++;
                }
            }
        }

        writeFile(dir, file, out);

        // free working memory
        recipeIndex = new HashMap<>();
        memo = new HashMap<>();
        overrides = new HashMap<>();

        buildLists();
        ChestShopMod.LOGGER.info("Chest Shop: {} items in the shop ({} new prices written to {})",
                items.size(), generated, file);
    }

    private static void indexRecipes(MinecraftServer server) {
        recipeIndex = new HashMap<>();
        for (IRecipe<?> recipe : server.getRecipeManager().getRecipes()) {
            try {
                IRecipeType<?> type = recipe.getType();
                if (type != IRecipeType.CRAFTING && type != IRecipeType.SMELTING) {
                    continue;
                }
                ItemStack result = recipe.getRecipeOutput();
                if (result.isEmpty()) {
                    continue;
                }
                List<IRecipe<?>> list = recipeIndex.get(result.getItem());
                if (list == null) {
                    list = new ArrayList<>();
                    recipeIndex.put(result.getItem(), list);
                }
                list.add(recipe);
            } catch (Exception ex) {
                // some modded recipes can throw here; just skip them
            }
        }
    }

    private static void buildLists() {
        List<Item> list = new ArrayList<>(PRICES.keySet());
        Collections.sort(list, new Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                String ia = idOf(a);
                String ib = idOf(b);
                boolean ma = ia.startsWith("minecraft:");
                boolean mb = ib.startsWith("minecraft:");
                if (ma != mb) {
                    return ma ? -1 : 1;
                }
                return ia.compareTo(ib);
            }
        });
        items = list;

        List<String> ns = new ArrayList<>();
        for (Item item : list) {
            ResourceLocation rl = item.getRegistryName();
            if (rl != null && !ns.contains(rl.getNamespace())) {
                ns.add(rl.getNamespace());
            }
        }
        namespaces = ns;
    }

    // ------------------------------------------------------------------ price computation (cents)

    private static long price(Item item, Set<Item> stack, int depth) {
        Long cached = memo.get(item);
        if (cached != null) {
            return cached;
        }
        String id = idOf(item);
        if (id.isEmpty() || BLACKLIST.contains(id)) {
            memo.put(item, 0L);
            return 0L;
        }
        Long ov = overrides.get(id);
        if (ov != null) {
            long v = Math.max(0L, ov);
            memo.put(item, v);
            return v;
        }
        Double table = BASE.get(id);
        if (table != null) {
            long v = Money.toCents(table);
            memo.put(item, v);
            return v;
        }
        if (stack.contains(item) || depth > 10) {
            cuts++;
            return 0L;
        }

        int cutsBefore = cuts;
        stack.add(item);

        long best = Long.MAX_VALUE;
        List<IRecipe<?>> recipes = recipeIndex.get(item);
        if (recipes != null) {
            double markup = ShopConfig.CRAFT_MARKUP.get();
            for (IRecipe<?> recipe : recipes) {
                try {
                    long cost = recipeCost(recipe, stack, depth);
                    if (cost <= 0L) {
                        continue;
                    }
                    int count = Math.max(1, recipe.getRecipeOutput().getCount());
                    long p = (long) Math.ceil(cost * markup / count);
                    best = Math.min(best, Math.max(1L, p));
                } catch (Exception ex) {
                    // skip broken recipe
                }
            }
        }

        stack.remove(item);

        long result;
        if (best != Long.MAX_VALUE) {
            result = best;
        } else {
            result = fallback(item, id);
        }

        if (cuts == cutsBefore || stack.isEmpty()) {
            memo.put(item, result);
        }
        return result;
    }

    /** Sum of the cheapest option for every ingredient, or 0 if some ingredient has no price. */
    private static long recipeCost(IRecipe<?> recipe, Set<Item> stack, int depth) {
        long sum = 0L;
        for (Ingredient ing : recipe.getIngredients()) {
            ItemStack[] options = ing.getMatchingStacks();
            if (options.length == 0) {
                continue; // empty crafting slot
            }
            long cheapest = Long.MAX_VALUE;
            for (ItemStack opt : options) {
                long p = price(opt.getItem(), stack, depth + 1);
                if (p > 0L && p < cheapest) {
                    cheapest = p;
                }
            }
            if (cheapest == Long.MAX_VALUE) {
                return 0L;
            }
            sum += cheapest;
        }
        return sum;
    }

    /** Last resort for items that have no recipe and no table entry (most modded raw items). */
    private static long fallback(Item item, String id) {
        String path = id.substring(id.indexOf(':') + 1);
        double dollars;
        if (path.endsWith("_log") || path.endsWith("_stem") || path.endsWith("_wood") || path.endsWith("_hyphae")) {
            dollars = 4;
        } else if (path.endsWith("_sapling")) {
            dollars = 5;
        } else if (path.endsWith("_leaves")) {
            dollars = 2;
        } else if (path.endsWith("_spawn_egg")) {
            dollars = 500;
        } else if (path.endsWith("_ore")) {
            dollars = 20;
        } else if (path.endsWith("_head") || path.endsWith("_skull")) {
            dollars = 200;
        } else if (path.startsWith("music_disc_")) {
            dollars = 200;
        } else {
            switch (new ItemStack(item).getRarity()) {
                case UNCOMMON:
                    dollars = ShopConfig.PRICE_UNCOMMON.get();
                    break;
                case RARE:
                    dollars = ShopConfig.PRICE_RARE.get();
                    break;
                case EPIC:
                    dollars = ShopConfig.PRICE_EPIC.get();
                    break;
                default:
                    dollars = ShopConfig.PRICE_COMMON.get();
                    break;
            }
        }
        return Math.max(1L, Money.toCents(dollars));
    }

    // ------------------------------------------------------------------ search helper

    public static boolean matches(Item item, String query) {
        if (query == null || query.isEmpty()) {
            return true;
        }
        String q = query.toLowerCase(Locale.ROOT).replace('_', ' ');
        String id = idOf(item).toLowerCase(Locale.ROOT).replace('_', ' ');
        if (id.contains(q)) {
            return true;
        }
        try {
            String name = new ItemStack(item).getDisplayName().getString().toLowerCase(Locale.ROOT);
            return name.contains(q);
        } catch (Exception ex) {
            return false;
        }
    }

    // ------------------------------------------------------------------ file io

    private static Map<String, Double> readFile(Path file) {
        if (!Files.exists(file)) {
            return new TreeMap<>();
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            Map<String, Double> map = GSON.fromJson(reader, MAP_TYPE);
            return map == null ? new TreeMap<String, Double>() : new TreeMap<>(map);
        } catch (Exception ex) {
            ChestShopMod.LOGGER.error("Chest Shop: prices.json is invalid, backing it up and regenerating", ex);
            try {
                Files.move(file, file.resolveSibling("prices.json.bak"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException io) {
                ChestShopMod.LOGGER.error("Chest Shop: could not back up prices.json", io);
            }
            return new TreeMap<>();
        }
    }

    private static void writeFile(Path dir, Path file, Map<String, Double> data) {
        try {
            Files.createDirectories(dir);
            Files.write(file, GSON.toJson(data, MAP_TYPE).getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            ChestShopMod.LOGGER.error("Chest Shop: could not write prices.json", ex);
        }
    }
}
