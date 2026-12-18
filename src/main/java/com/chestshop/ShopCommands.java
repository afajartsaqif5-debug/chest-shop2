package com.chestshop;

import java.util.Collection;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.command.CommandSource;
import net.minecraft.command.Commands;
import net.minecraft.command.arguments.EntityArgument;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.StringTextComponent;
import net.minecraft.util.text.TextFormatting;

public final class ShopCommands {
    private ShopCommands() {
    }

    public static void register(CommandDispatcher<CommandSource> d) {
        // /shop [search text]
        d.register(Commands.literal("shop")
                .executes(c -> openShop(c.getSource(), ""))
                .then(Commands.argument("search", StringArgumentType.greedyString())
                        .executes(c -> openShop(c.getSource(), StringArgumentType.getString(c, "search")))));

        // /balance [player]   and   /bal [player]
        d.register(balanceCommand("balance"));
        d.register(balanceCommand("bal"));

        // /pay <player> <amount>
        d.register(Commands.literal("pay")
                .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("amount", DoubleArgumentType.doubleArg(0.01D))
                                .executes(c -> pay(c.getSource(), EntityArgument.getPlayer(c, "player"),
                                        Money.toCents(DoubleArgumentType.getDouble(c, "amount")))))));

        // /price  (price of the item in your hand)
        d.register(Commands.literal("price").executes(c -> price(c.getSource())));

        // /sell hand | /sell handall
        d.register(Commands.literal("sell")
                .then(Commands.literal("hand").executes(c -> sellHand(c.getSource(), false)))
                .then(Commands.literal("handall").executes(c -> sellHand(c.getSource(), true))));

        // /eco give|take|set <players> <amount>   /eco reload      (operators only)
        d.register(Commands.literal("eco")
                .requires(s -> s.hasPermissionLevel(2))
                .then(Commands.literal("give").then(Commands.argument("targets", EntityArgument.players())
                        .then(Commands.argument("amount", DoubleArgumentType.doubleArg(0.0D))
                                .executes(c -> eco(c.getSource(), EntityArgument.getPlayers(c, "targets"),
                                        Money.toCents(DoubleArgumentType.getDouble(c, "amount")), 0)))))
                .then(Commands.literal("take").then(Commands.argument("targets", EntityArgument.players())
                        .then(Commands.argument("amount", DoubleArgumentType.doubleArg(0.0D))
                                .executes(c -> eco(c.getSource(), EntityArgument.getPlayers(c, "targets"),
                                        Money.toCents(DoubleArgumentType.getDouble(c, "amount")), 1)))))
                .then(Commands.literal("set").then(Commands.argument("targets", EntityArgument.players())
                        .then(Commands.argument("amount", DoubleArgumentType.doubleArg(0.0D))
                                .executes(c -> eco(c.getSource(), EntityArgument.getPlayers(c, "targets"),
                                        Money.toCents(DoubleArgumentType.getDouble(c, "amount")), 2)))))
                .then(Commands.literal("reload").executes(c -> {
                    PriceManager.load(c.getSource().getServer());
                    c.getSource().sendFeedback(msg("Prices reloaded. " + PriceManager.getShopItems().size()
                            + " items are in the shop.", TextFormatting.GREEN), true);
                    return 1;
                })));
    }

    private static LiteralArgumentBuilder<CommandSource> balanceCommand(String name) {
        return Commands.literal(name)
                .executes(c -> balance(c.getSource(), c.getSource().asPlayer()))
                .then(Commands.argument("player", EntityArgument.player())
                        .requires(s -> s.hasPermissionLevel(2))
                        .executes(c -> balance(c.getSource(), EntityArgument.getPlayer(c, "player"))));
    }

    // ------------------------------------------------------------------ implementations

    private static int openShop(CommandSource source, String search) throws CommandSyntaxException {
        ServerPlayerEntity player = source.asPlayer();
        if (PriceManager.getShopItems().isEmpty()) {
            source.sendFeedback(msg("The shop is still loading, try again in a moment.", TextFormatting.RED), false);
            return 0;
        }
        ShopContainer.open(player, search);
        return 1;
    }

    private static int balance(CommandSource source, ServerPlayerEntity target) {
        long bal = EconomyData.get(source.getServer()).getBalance(target.getUniqueID());
        boolean self = source.getEntity() == target;
        String who = self ? "Your balance" : target.getName().getString() + "'s balance";
        source.sendFeedback(msg(who + ": " + Money.fmt(bal), TextFormatting.GOLD), false);
        return 1;
    }

    private static int pay(CommandSource source, ServerPlayerEntity target, long cents) throws CommandSyntaxException {
        ServerPlayerEntity sender = source.asPlayer();
        if (sender.getUniqueID().equals(target.getUniqueID())) {
            source.sendFeedback(msg("You cannot pay yourself.", TextFormatting.RED), false);
            return 0;
        }
        EconomyData eco = EconomyData.get(source.getServer());
        if (!eco.take(sender.getUniqueID(), cents)) {
            source.sendFeedback(msg("You do not have " + Money.fmt(cents) + ".", TextFormatting.RED), false);
            return 0;
        }
        eco.add(target.getUniqueID(), cents);
        source.sendFeedback(msg("You paid " + target.getName().getString() + " " + Money.fmt(cents) + ".",
                TextFormatting.GREEN), false);
        target.sendStatusMessage(msg(sender.getName().getString() + " paid you " + Money.fmt(cents) + ".",
                TextFormatting.GREEN), false);
        return 1;
    }

    private static int price(CommandSource source) throws CommandSyntaxException {
        ServerPlayerEntity player = source.asPlayer();
        ItemStack held = player.getHeldItemMainhand();
        if (held.isEmpty()) {
            source.sendFeedback(msg("Hold an item in your main hand.", TextFormatting.RED), false);
            return 0;
        }
        long buy = PriceManager.getBuyPrice(held.getItem());
        if (buy <= 0L) {
            source.sendFeedback(msg("This item is not in the shop.", TextFormatting.RED), false);
            return 0;
        }
        long sell = PriceManager.getSellPrice(held.getItem());
        source.sendFeedback(msg("Buy: " + Money.fmt(buy) + "   Sell: " + Money.fmt(sell), TextFormatting.YELLOW), false);
        return 1;
    }

    private static int sellHand(CommandSource source, boolean all) throws CommandSyntaxException {
        ServerPlayerEntity player = source.asPlayer();
        ItemStack held = player.getHeldItemMainhand();
        if (held.isEmpty()) {
            source.sendFeedback(msg("Hold an item in your main hand.", TextFormatting.RED), false);
            return 0;
        }
        if (held.hasTag() || held.isDamaged()) {
            source.sendFeedback(msg("Damaged or special items cannot be sold.", TextFormatting.RED), false);
            return 0;
        }
        Item item = held.getItem();
        long unit = PriceManager.getSellPrice(item);
        if (unit <= 0L) {
            source.sendFeedback(msg("This item cannot be sold.", TextFormatting.RED), false);
            return 0;
        }

        int sold = 0;
        if (all) {
            for (int i = 0; i < player.inventory.mainInventory.size(); i++) {
                ItemStack s = player.inventory.mainInventory.get(i);
                if (s.getItem() == item && !s.hasTag() && !s.isDamaged() && !s.isEmpty()) {
                    sold += s.getCount();
                    player.inventory.mainInventory.set(i, ItemStack.EMPTY);
                }
            }
        } else {
            sold = held.getCount();
            held.shrink(sold);
        }
        if (sold <= 0) {
            return 0;
        }
        long total = unit * sold;
        EconomyData.get(source.getServer()).add(player.getUniqueID(), total);
        source.sendFeedback(msg("Sold " + sold + "x for " + Money.fmt(total) + ".", TextFormatting.GOLD), false);
        return 1;
    }

    /** mode: 0 = give, 1 = take, 2 = set */
    private static int eco(CommandSource source, Collection<ServerPlayerEntity> targets, long cents, int mode) {
        EconomyData eco = EconomyData.get(source.getServer());
        for (ServerPlayerEntity p : targets) {
            long bal = eco.getBalance(p.getUniqueID());
            if (mode == 0) {
                eco.setBalance(p.getUniqueID(), bal + cents);
            } else if (mode == 1) {
                eco.setBalance(p.getUniqueID(), bal - cents);
            } else {
                eco.setBalance(p.getUniqueID(), cents);
            }
            source.sendFeedback(msg(p.getName().getString() + " now has "
                    + Money.fmt(eco.getBalance(p.getUniqueID())) + ".", TextFormatting.GREEN), true);
        }
        return targets.size();
    }

    private static ITextComponent msg(String text, TextFormatting color) {
        return new StringTextComponent(text).mergeStyle(color);
    }
}
