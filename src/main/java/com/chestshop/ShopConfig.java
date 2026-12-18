package com.chestshop;

import net.minecraftforge.common.ForgeConfigSpec;

public final class ShopConfig {
    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.DoubleValue STARTING_BALANCE;
    public static final ForgeConfigSpec.DoubleValue SELL_RATIO;
    public static final ForgeConfigSpec.DoubleValue CRAFT_MARKUP;
    public static final ForgeConfigSpec.DoubleValue PRICE_COMMON;
    public static final ForgeConfigSpec.DoubleValue PRICE_UNCOMMON;
    public static final ForgeConfigSpec.DoubleValue PRICE_RARE;
    public static final ForgeConfigSpec.DoubleValue PRICE_EPIC;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

        b.comment("Economy settings").push("economy");
        STARTING_BALANCE = b
                .comment("Dollars a player receives the first time they use the shop.")
                .defineInRange("startingBalance", 1000.0D, 0.0D, 1.0E9D);
        SELL_RATIO = b
                .comment("Selling pays this fraction of the buy price (0.5 = half).")
                .defineInRange("sellRatio", 0.5D, 0.0D, 1.0D);
        b.pop();

        b.comment("Automatic price generation. Final prices live in config/chestshop/prices.json").push("pricing");
        CRAFT_MARKUP = b
                .comment("Items that can be crafted/smelted cost (ingredients x this multiplier).")
                .defineInRange("craftMarkup", 1.10D, 1.0D, 10.0D);
        PRICE_COMMON = b
                .comment("Fallback price (dollars) for COMMON items with no recipe and no built-in price.")
                .defineInRange("fallbackCommon", 5.0D, 0.01D, 1.0E7D);
        PRICE_UNCOMMON = b
                .comment("Fallback price (dollars) for UNCOMMON items.")
                .defineInRange("fallbackUncommon", 40.0D, 0.01D, 1.0E7D);
        PRICE_RARE = b
                .comment("Fallback price (dollars) for RARE items.")
                .defineInRange("fallbackRare", 150.0D, 0.01D, 1.0E7D);
        PRICE_EPIC = b
                .comment("Fallback price (dollars) for EPIC items.")
                .defineInRange("fallbackEpic", 800.0D, 0.01D, 1.0E7D);
        b.pop();

        SPEC = b.build();
    }

    private ShopConfig() {
    }
}
