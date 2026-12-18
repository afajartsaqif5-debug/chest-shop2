package com.chestshop;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.nbt.CompoundNBT;
import net.minecraft.nbt.ListNBT;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.World;
import net.minecraft.world.server.ServerWorld;
import net.minecraft.world.storage.WorldSavedData;

/** Player balances, saved with the overworld (world/data/chestshop_economy.dat). */
public class EconomyData extends WorldSavedData {
    private static final String NAME = "chestshop_economy";

    private final Map<UUID, Long> balances = new HashMap<>();

    public EconomyData() {
        super(NAME);
    }

    public static EconomyData get(MinecraftServer server) {
        ServerWorld overworld = server.getWorld(World.OVERWORLD);
        return overworld.getSavedData().getOrCreate(EconomyData::new, NAME);
    }

    public long getBalance(UUID id) {
        Long b = balances.get(id);
        if (b == null) {
            b = Money.toCents(ShopConfig.STARTING_BALANCE.get());
            balances.put(id, b);
            markDirty();
        }
        return b;
    }

    public void setBalance(UUID id, long cents) {
        balances.put(id, Math.max(0L, cents));
        markDirty();
    }

    public void add(UUID id, long cents) {
        setBalance(id, getBalance(id) + cents);
    }

    /** @return true if the player had enough money and it was withdrawn. */
    public boolean take(UUID id, long cents) {
        long bal = getBalance(id);
        if (bal < cents) {
            return false;
        }
        setBalance(id, bal - cents);
        return true;
    }

    @Override
    public void read(CompoundNBT nbt) {
        balances.clear();
        ListNBT list = nbt.getList("accounts", 10);
        for (int i = 0; i < list.size(); i++) {
            CompoundNBT tag = list.getCompound(i);
            balances.put(tag.getUniqueId("id"), tag.getLong("bal"));
        }
    }

    @Override
    public CompoundNBT write(CompoundNBT nbt) {
        ListNBT list = new ListNBT();
        for (Map.Entry<UUID, Long> e : balances.entrySet()) {
            CompoundNBT tag = new CompoundNBT();
            tag.putUniqueId("id", e.getKey());
            tag.putLong("bal", e.getValue());
            list.add(tag);
        }
        nbt.put("accounts", list);
        return nbt;
    }
}
