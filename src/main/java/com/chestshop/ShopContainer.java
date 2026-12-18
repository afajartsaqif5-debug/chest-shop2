package com.chestshop;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.container.ChestContainer;
import net.minecraft.inventory.container.ClickType;
import net.minecraft.inventory.container.ContainerType;
import net.minecraft.inventory.container.SimpleNamedContainerProvider;
import net.minecraft.inventory.container.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.ListNBT;
import net.minecraft.nbt.StringNBT;
import net.minecraft.util.NonNullList;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.SoundEvents;
import net.minecraft.util.text.IFormattableTextComponent;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.StringTextComponent;
import net.minecraft.util.text.TextFormatting;

/**
 * Server-side chest GUI. The client just sees a normal 6-row chest; every click is handled here.
 *
 * Layout: rows 1-5 (slots 0-44) show the items of the current page, row 6 (slots 45-53) holds the controls.
 */
public class ShopContainer extends ChestContainer {
    private static final int ITEMS_PER_PAGE = 45;
    private static final int[] QTY = {1, 8, 16, 32, 64};

    private static final int SLOT_PREV = 45;
    private static final int SLOT_MODE = 46;
    private static final int SLOT_QTY = 47;
    private static final int SLOT_FILTER = 48;
    private static final int SLOT_BALANCE = 49;
    private static final int SLOT_SORT = 50;
    private static final int SLOT_SEARCH = 51;
    private static final int SLOT_PAGE = 52;
    private static final int SLOT_NEXT = 53;

    private static final String[] SORT_NAMES = {"Name (A-Z)", "Price (low to high)", "Price (high to low)"};

    private final ServerPlayerEntity owner;
    private final IInventory top;

    private boolean sellMode = false;
    private int qtyIdx = 0;
    private int nsIdx = 0; // 0 = all mods, otherwise index+1 into PriceManager.getNamespaces()
    private int sort = 0;
    private int page = 0;
    private String search;
    private String lastMessage = "";

    private List<Item> view = new ArrayList<>();
    private final Item[] slotItems = new Item[ITEMS_PER_PAGE];

    // ------------------------------------------------------------------ opening

    public static void open(ServerPlayerEntity player, String search) {
        player.openContainer(new SimpleNamedContainerProvider(
                (id, inv, p) -> new ShopContainer(id, inv, player, search),
                new StringTextComponent("Chest Shop")));
    }

    private ShopContainer(int id, PlayerInventory playerInv, ServerPlayerEntity owner, String search) {
        this(id, playerInv, owner, search, new Inventory(54));
    }

    private ShopContainer(int id, PlayerInventory playerInv, ServerPlayerEntity owner, String search, IInventory top) {
        super(ContainerType.GENERIC_9X6, id, playerInv, top, 6);
        this.owner = owner;
        this.top = top;
        this.search = search == null ? "" : search.trim().toLowerCase(Locale.ROOT);
        rebuildView();
        refresh();
    }

    // ------------------------------------------------------------------ click handling

    @Override
    public ItemStack slotClick(int slotId, int dragType, ClickType clickType, PlayerEntity player) {
        try {
            handleClick(slotId, dragType, clickType);
        } catch (Exception ex) {
            ChestShopMod.LOGGER.error("Chest Shop click error", ex);
        }
        // Make sure the client's prediction is replaced by the real state.
        owner.sendAllContents(this, this.getInventory());
        return ItemStack.EMPTY;
    }

    @Override
    public ItemStack transferStackInSlot(PlayerEntity player, int index) {
        return ItemStack.EMPTY;
    }

    private void handleClick(int slotId, int dragType, ClickType clickType) {
        if (clickType != ClickType.PICKUP && clickType != ClickType.QUICK_MOVE) {
            return;
        }
        if (slotId < 0) {
            return;
        }
        boolean shift = clickType == ClickType.QUICK_MOVE;
        boolean right = dragType == 1;

        if (slotId < ITEMS_PER_PAGE) {
            Item item = slotItems[slotId];
            if (item == null) {
                return;
            }
            if (sellMode) {
                int amount = shift ? Integer.MAX_VALUE : (right ? 1 : QTY[qtyIdx]);
                sellFromInventory(item, amount);
            } else {
                int amount = shift ? item.getMaxStackSize() : (right ? 1 : QTY[qtyIdx]);
                buy(item, amount);
            }
            refresh();
            return;
        }

        if (slotId < 54) {
            handleControl(slotId, right, shift);
            return;
        }

        // the player's own inventory
        if (sellMode) {
            Slot slot = this.inventorySlots.get(slotId);
            ItemStack stack = slot.getStack();
            if (stack.isEmpty()) {
                return;
            }
            int amount = shift ? stack.getCount() : (right ? 1 : QTY[qtyIdx]);
            sellSlot(slot, amount);
            refresh();
        }
    }

    private void handleControl(int slot, boolean right, boolean shift) {
        switch (slot) {
            case SLOT_PREV:
                if (page > 0) {
                    page--;
                }
                break;
            case SLOT_NEXT:
                if ((page + 1) * ITEMS_PER_PAGE < view.size()) {
                    page++;
                }
                break;
            case SLOT_MODE:
                sellMode = !sellMode;
                break;
            case SLOT_QTY:
                qtyIdx = cycle(qtyIdx, QTY.length, right);
                break;
            case SLOT_FILTER:
                if (shift) {
                    nsIdx = 0;
                } else {
                    nsIdx = cycle(nsIdx, PriceManager.getNamespaces().size() + 1, right);
                }
                page = 0;
                rebuildView();
                break;
            case SLOT_SORT:
                sort = cycle(sort, SORT_NAMES.length, right);
                page = 0;
                rebuildView();
                break;
            case SLOT_SEARCH:
                search = "";
                page = 0;
                rebuildView();
                break;
            default:
                return;
        }
        refresh();
    }

    private static int cycle(int value, int size, boolean backwards) {
        if (size <= 0) {
            return 0;
        }
        return backwards ? (value - 1 + size) % size : (value + 1) % size;
    }

    // ------------------------------------------------------------------ buying / selling

    private void buy(Item item, int wanted) {
        long unit = PriceManager.getBuyPrice(item);
        if (unit <= 0L) {
            say("That item is not for sale.", TextFormatting.RED);
            return;
        }
        EconomyData eco = EconomyData.get(owner.getServer());
        long balance = eco.getBalance(owner.getUniqueID());

        int amount = wanted;
        long affordable = balance / unit;
        if (affordable < amount) {
            amount = (int) affordable;
        }
        if (amount <= 0) {
            say("Not enough money. You need " + Money.fmt(unit) + ".", TextFormatting.RED);
            return;
        }
        int space = freeSpaceFor(item);
        if (space < amount) {
            amount = space;
        }
        if (amount <= 0) {
            say("Your inventory is full.", TextFormatting.RED);
            return;
        }

        long cost = unit * amount;
        if (!eco.take(owner.getUniqueID(), cost)) {
            say("Not enough money.", TextFormatting.RED);
            return;
        }

        int remaining = amount;
        int max = item.getMaxStackSize();
        while (remaining > 0) {
            int n = Math.min(remaining, max);
            ItemStack give = new ItemStack(item, n);
            owner.inventory.addItemStackToInventory(give);
            if (!give.isEmpty()) {
                owner.dropItem(give, false);
            }
            remaining -= n;
        }

        sound(true);
        say("Bought " + amount + "x " + nameOf(item) + " for " + Money.fmt(cost), TextFormatting.GREEN);
    }

    /** How many more of this item fit in the player's main inventory. */
    private int freeSpaceFor(Item item) {
        int max = item.getMaxStackSize();
        int space = 0;
        NonNullList<ItemStack> main = owner.inventory.mainInventory;
        for (int i = 0; i < main.size(); i++) {
            ItemStack s = main.get(i);
            if (s.isEmpty()) {
                space += max;
            } else if (s.getItem() == item && !s.hasTag() && s.getCount() < s.getMaxStackSize()) {
                space += s.getMaxStackSize() - s.getCount();
            }
        }
        return space;
    }

    private static boolean sellable(ItemStack s) {
        return !s.isEmpty() && !s.hasTag() && !s.isDamaged() && PriceManager.getSellPrice(s.getItem()) > 0L;
    }

    /** Sell up to {@code wanted} of an item type from the player's inventory (plain, undamaged items only). */
    private void sellFromInventory(Item item, int wanted) {
        long unit = PriceManager.getSellPrice(item);
        if (unit <= 0L) {
            say("That item cannot be sold.", TextFormatting.RED);
            return;
        }
        int sold = 0;
        NonNullList<ItemStack> main = owner.inventory.mainInventory;
        for (int i = 0; i < main.size() && sold < wanted; i++) {
            ItemStack s = main.get(i);
            if (s.getItem() == item && sellable(s)) {
                int take = Math.min(s.getCount(), wanted - sold);
                s.shrink(take);
                sold += take;
                if (s.isEmpty()) {
                    main.set(i, ItemStack.EMPTY);
                }
            }
        }
        NonNullList<ItemStack> off = owner.inventory.offHandInventory;
        for (int i = 0; i < off.size() && sold < wanted; i++) {
            ItemStack s = off.get(i);
            if (s.getItem() == item && sellable(s)) {
                int take = Math.min(s.getCount(), wanted - sold);
                s.shrink(take);
                sold += take;
                if (s.isEmpty()) {
                    off.set(i, ItemStack.EMPTY);
                }
            }
        }
        finishSale(item, sold, unit);
    }

    private void sellSlot(Slot slot, int wanted) {
        ItemStack stack = slot.getStack();
        if (stack.hasTag() || stack.isDamaged()) {
            say("Damaged or special items cannot be sold.", TextFormatting.RED);
            return;
        }
        long unit = PriceManager.getSellPrice(stack.getItem());
        if (unit <= 0L) {
            say("That item cannot be sold.", TextFormatting.RED);
            return;
        }
        int n = Math.min(wanted, stack.getCount());
        Item item = stack.getItem();
        stack.shrink(n);
        if (stack.isEmpty()) {
            slot.putStack(ItemStack.EMPTY);
        } else {
            slot.onSlotChanged();
        }
        finishSale(item, n, unit);
    }

    private void finishSale(Item item, int sold, long unit) {
        if (sold <= 0) {
            say("You have none of that to sell.", TextFormatting.RED);
            return;
        }
        long total = unit * sold;
        EconomyData.get(owner.getServer()).add(owner.getUniqueID(), total);
        owner.inventory.markDirty();
        sound(true);
        say("Sold " + sold + "x " + nameOf(item) + " for " + Money.fmt(total), TextFormatting.GOLD);
    }

    // ------------------------------------------------------------------ view / display

    private void rebuildView() {
        List<Item> all = PriceManager.getShopItems();
        String ns = null;
        List<String> namespaces = PriceManager.getNamespaces();
        if (nsIdx > 0 && nsIdx - 1 < namespaces.size()) {
            ns = namespaces.get(nsIdx - 1);
        } else {
            nsIdx = 0;
        }

        List<Item> result = new ArrayList<>();
        for (Item item : all) {
            if (ns != null) {
                String id = PriceManager.idOf(item);
                if (!id.startsWith(ns + ":")) {
                    continue;
                }
            }
            if (!search.isEmpty() && !PriceManager.matches(item, search)) {
                continue;
            }
            result.add(item);
        }

        if (sort == 1) {
            Collections.sort(result, new Comparator<Item>() {
                @Override
                public int compare(Item a, Item b) {
                    return Long.compare(PriceManager.getBuyPrice(a), PriceManager.getBuyPrice(b));
                }
            });
        } else if (sort == 2) {
            Collections.sort(result, new Comparator<Item>() {
                @Override
                public int compare(Item a, Item b) {
                    return Long.compare(PriceManager.getBuyPrice(b), PriceManager.getBuyPrice(a));
                }
            });
        }
        view = result;
        clampPage();
    }

    private void clampPage() {
        int pages = pageCount();
        if (page >= pages) {
            page = pages - 1;
        }
        if (page < 0) {
            page = 0;
        }
    }

    private int pageCount() {
        return Math.max(1, (view.size() + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE);
    }

    private void refresh() {
        clampPage();

        // item area
        for (int i = 0; i < ITEMS_PER_PAGE; i++) {
            int idx = page * ITEMS_PER_PAGE + i;
            if (idx < view.size()) {
                Item item = view.get(idx);
                slotItems[i] = item;
                top.setInventorySlotContents(i, displayStack(item));
            } else {
                slotItems[i] = null;
                top.setInventorySlotContents(i, ItemStack.EMPTY);
            }
        }

        // control bar
        ItemStack filler = named(new ItemStack(Items.BLACK_STAINED_GLASS_PANE), " ", TextFormatting.WHITE);
        for (int i = 45; i < 54; i++) {
            top.setInventorySlotContents(i, filler.copy());
        }

        // prev / next
        if (page > 0) {
            top.setInventorySlotContents(SLOT_PREV, control(Items.ARROW, "Previous page", TextFormatting.YELLOW,
                    lore(gray("Go to page " + page))));
        }
        if ((page + 1) * ITEMS_PER_PAGE < view.size()) {
            top.setInventorySlotContents(SLOT_NEXT, control(Items.ARROW, "Next page", TextFormatting.YELLOW,
                    lore(gray("Go to page " + (page + 2)))));
        }

        // mode
        if (sellMode) {
            top.setInventorySlotContents(SLOT_MODE, control(Items.GOLD_INGOT, "Mode: SELL", TextFormatting.GOLD,
                    lore(gray("Click an item here, or an item in"),
                            gray("your inventory, to sell it."),
                            blank(),
                            gray("Click to switch to BUY mode"))));
        } else {
            top.setInventorySlotContents(SLOT_MODE, control(Items.EMERALD, "Mode: BUY", TextFormatting.GREEN,
                    lore(gray("Click an item to buy it."),
                            blank(),
                            gray("Click to switch to SELL mode"))));
        }

        // quantity
        ItemStack qty = control(Items.PAPER, "Amount: " + QTY[qtyIdx], TextFormatting.AQUA,
                lore(gray("Left-click an item: " + (sellMode ? "sell " : "buy ") + QTY[qtyIdx]),
                        gray("Right-click an item: 1"),
                        gray("Shift-click an item: " + (sellMode ? "all you have" : "a full stack")),
                        blank(),
                        gray("Click here to change the amount")));
        qty.setCount(QTY[qtyIdx]);
        top.setInventorySlotContents(SLOT_QTY, qty);

        // mod filter
        String filterName = "All mods";
        List<String> namespaces = PriceManager.getNamespaces();
        if (nsIdx > 0 && nsIdx - 1 < namespaces.size()) {
            filterName = namespaces.get(nsIdx - 1);
        }
        top.setInventorySlotContents(SLOT_FILTER, control(Items.COMPASS, "Filter: " + filterName, TextFormatting.LIGHT_PURPLE,
                lore(gray("Click: next mod"),
                        gray("Right-click: previous mod"),
                        gray("Shift-click: show all mods"))));

        // balance
        EconomyData eco = EconomyData.get(owner.getServer());
        List<ITextComponent> balLore = new ArrayList<>();
        balLore.add(gray("Your money"));
        if (!lastMessage.isEmpty()) {
            balLore.add(blank());
            balLore.add(gray(lastMessage));
        }
        top.setInventorySlotContents(SLOT_BALANCE, control(Items.GOLD_NUGGET,
                "Balance: " + Money.fmt(eco.getBalance(owner.getUniqueID())), TextFormatting.GOLD, balLore));

        // sort
        top.setInventorySlotContents(SLOT_SORT, control(Items.HOPPER, "Sort: " + SORT_NAMES[sort], TextFormatting.YELLOW,
                lore(gray("Click: next sort order"),
                        gray("Right-click: previous"))));

        // search
        String searchLabel = search.isEmpty() ? "none" : "\"" + search + "\"";
        top.setInventorySlotContents(SLOT_SEARCH, control(Items.OAK_SIGN, "Search: " + searchLabel, TextFormatting.WHITE,
                lore(gray("Use /shop <text> to search."),
                        gray("Click here to clear the search."))));

        // page info
        top.setInventorySlotContents(SLOT_PAGE, control(Items.BOOK, "Page " + (page + 1) + " / " + pageCount(),
                TextFormatting.WHITE, lore(gray(view.size() + " items"))));
    }

    private ItemStack displayStack(Item item) {
        ItemStack stack = new ItemStack(item);
        long buy = PriceManager.getBuyPrice(item);
        long sell = PriceManager.getSellPrice(item);

        List<ITextComponent> lines = new ArrayList<>();
        lines.add(base().appendSibling(txt("Buy: ", TextFormatting.GRAY)).appendSibling(txt(Money.fmt(buy), TextFormatting.GREEN)));
        lines.add(base().appendSibling(txt("Sell: ", TextFormatting.GRAY)).appendSibling(txt(Money.fmt(sell), TextFormatting.GOLD)));
        lines.add(blank());
        if (sellMode) {
            lines.add(gray("Left-click: sell " + QTY[qtyIdx]));
            lines.add(gray("Right-click: sell 1"));
            lines.add(gray("Shift-click: sell all"));
            lines.add(base().appendSibling(txt("You have: ", TextFormatting.GRAY))
                    .appendSibling(txt(String.valueOf(countInInventory(item)), TextFormatting.WHITE)));
        } else {
            lines.add(gray("Left-click: buy " + QTY[qtyIdx]));
            lines.add(gray("Right-click: buy 1"));
            lines.add(gray("Shift-click: buy " + item.getMaxStackSize()));
        }
        setLore(stack, lines);
        return stack;
    }

    private int countInInventory(Item item) {
        int n = 0;
        for (ItemStack s : owner.inventory.mainInventory) {
            if (s.getItem() == item && sellable(s)) {
                n += s.getCount();
            }
        }
        for (ItemStack s : owner.inventory.offHandInventory) {
            if (s.getItem() == item && sellable(s)) {
                n += s.getCount();
            }
        }
        return n;
    }

    // ------------------------------------------------------------------ messages & helpers

    private void say(String text, TextFormatting color) {
        lastMessage = text;
        owner.sendStatusMessage(new StringTextComponent(text).mergeStyle(color), true);
    }

    private void sound(boolean ok) {
        owner.world.playSound(null, owner.getPosX(), owner.getPosY(), owner.getPosZ(),
                ok ? SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP : SoundEvents.BLOCK_NOTE_BLOCK_BASS,
                SoundCategory.PLAYERS, 0.4F, ok ? 1.2F : 0.8F);
    }

    private static String nameOf(Item item) {
        try {
            String n = new ItemStack(item).getDisplayName().getString();
            if (n != null && !n.isEmpty() && !n.contains("item.") && !n.contains("block.")) {
                return n;
            }
        } catch (Exception ignored) {
            // fall through
        }
        String id = PriceManager.idOf(item);
        String path = id.substring(id.indexOf(':') + 1).replace('_', ' ');
        return path.isEmpty() ? id : Character.toUpperCase(path.charAt(0)) + path.substring(1);
    }

    private static IFormattableTextComponent base() {
        return new StringTextComponent("").modifyStyle(s -> s.setItalic(false));
    }

    private static IFormattableTextComponent txt(String s, TextFormatting color) {
        return new StringTextComponent(s).mergeStyle(color);
    }

    private static ITextComponent gray(String s) {
        return base().appendSibling(txt(s, TextFormatting.GRAY));
    }

    private static ITextComponent blank() {
        return base().appendString(" ");
    }

    private static List<ITextComponent> lore(ITextComponent... lines) {
        List<ITextComponent> list = new ArrayList<>();
        for (ITextComponent l : lines) {
            list.add(l);
        }
        return list;
    }

    private static ItemStack named(ItemStack stack, String name, TextFormatting color) {
        stack.setDisplayName(base().appendSibling(txt(name, color)));
        return stack;
    }

    private static ItemStack control(Item item, String name, TextFormatting color, List<ITextComponent> loreLines) {
        ItemStack stack = named(new ItemStack(item), name, color);
        setLore(stack, loreLines);
        return stack;
    }

    private static void setLore(ItemStack stack, List<ITextComponent> lines) {
        ListNBT list = new ListNBT();
        for (ITextComponent c : lines) {
            list.add(StringNBT.valueOf(ITextComponent.Serializer.toJson(c)));
        }
        stack.getOrCreateChildTag("display").put("Lore", list);
    }
}
