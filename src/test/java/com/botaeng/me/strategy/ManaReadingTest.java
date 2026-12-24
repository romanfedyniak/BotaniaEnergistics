package com.botaeng.me.strategy;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import net.minecraft.item.EnumDyeColor;

import vazkii.botania.api.mana.IManaPool;
import vazkii.botania.api.mana.IManaReceiver;

import appeng.api.config.Actionable;
import appeng.me.helpers.BaseActionSource;
import appeng.me.storage.NetworkStorage;

import com.botaeng.me.ManaKey;
import com.botaeng.me.ManaReading;

/** What a network of storage buses promises, against what it then really moves. */
class ManaReadingTest {

    private final NetworkStorage network = new NetworkStorage();
    private final Pool pool = new Pool(1000, 600);

    @BeforeEach
    void twoBusesOnOnePool() {
        this.network.mount(0, new ManaStorageAdapter(this.pool, null));
        this.network.mount(0, new ManaStorageAdapter(this.pool, null));
    }

    private long give(final Actionable mode) {
        return this.network.extract(ManaKey.INSTANCE, Integer.MAX_VALUE, mode,
                mode == Actionable.SIMULATE ? new ManaReading(new BaseActionSource()) : new BaseActionSource());
    }

    private long take(final Actionable mode) {
        return this.network.insert(ManaKey.INSTANCE, Integer.MAX_VALUE, mode,
                mode == Actionable.SIMULATE ? new ManaReading(new BaseActionSource()) : new BaseActionSource());
    }

    @Test
    void aPoolBehindTwoBusesIsPromisedOnce() {
        assertEquals(600, this.give(Actionable.SIMULATE));
        assertEquals(600, this.give(Actionable.MODULATE));
        assertEquals(0, this.pool.mana);
    }

    @Test
    void roomBehindTwoBusesIsPromisedOnce() {
        assertEquals(400, this.take(Actionable.SIMULATE));
        assertEquals(400, this.take(Actionable.MODULATE));
        assertEquals(1000, this.pool.mana);
    }

    @Test
    void aPoolDrainedFromOutsideIsPromisedAsItIs() {
        this.pool.mana = 0;
        assertEquals(600, this.network.getAvailableStacks().get(ManaKey.INSTANCE) / 2);
        assertEquals(0, this.give(Actionable.SIMULATE));
    }

    @Test
    void aBlockThatDoesNotSayItsRoomIsPromisedLittle() {
        final NetworkStorage other = new NetworkStorage();
        final Altar altar = new Altar();
        other.mount(0, new ManaStorageAdapter(altar, null));
        assertEquals(1000, other.insert(ManaKey.INSTANCE, 1_000_000, Actionable.SIMULATE, new BaseActionSource()));
        assertEquals(5000, other.insert(ManaKey.INSTANCE, 1_000_000, Actionable.MODULATE, new BaseActionSource()));
    }

    private static class Altar implements IManaReceiver {

        int mana;

        @Override
        public int getCurrentMana() {
            return this.mana;
        }

        @Override
        public boolean isFull() {
            return this.mana >= 5000;
        }

        @Override
        public void recieveMana(final int mana) {
            this.mana = Math.min(5000, this.mana + mana);
        }

        @Override
        public boolean canRecieveManaFromBursts() {
            return true;
        }
    }

    /** A pool says its room only as something a spark can stand on. */
    private static final class Pool extends SparkStand implements IManaPool {

        private final int capacity;

        Pool(final int capacity, final int mana) {
            this.capacity = capacity;
            this.mana = mana;
        }

        @Override
        public int getAvailableSpaceForMana() {
            return this.capacity - this.mana;
        }

        @Override
        public boolean isFull() {
            return this.mana >= this.capacity;
        }

        @Override
        public void recieveMana(final int mana) {
            this.mana = Math.max(0, Math.min(this.capacity, this.mana + mana));
        }

        @Override
        public boolean isOutputtingPower() {
            return false;
        }

        @Override
        public EnumDyeColor getColor() {
            return EnumDyeColor.WHITE;
        }

        @Override
        public void setColor(final EnumDyeColor color) {
        }
    }
}
