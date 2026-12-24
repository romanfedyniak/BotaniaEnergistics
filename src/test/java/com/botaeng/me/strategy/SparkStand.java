package com.botaeng.me.strategy;

import net.minecraft.item.ItemStack;

import vazkii.botania.api.mana.spark.ISparkAttachable;
import vazkii.botania.api.mana.spark.ISparkEntity;

/** The part of a pool a spark deals with, holding mana and no spark. */
abstract class SparkStand implements ISparkAttachable {

    int mana;

    @Override
    public int getCurrentMana() {
        return this.mana;
    }

    @Override
    public boolean canRecieveManaFromBursts() {
        return true;
    }

    @Override
    public boolean canAttachSpark(final ItemStack stack) {
        return true;
    }

    @Override
    public void attachSpark(final ISparkEntity entity) {
    }

    @Override
    public ISparkEntity getAttachedSpark() {
        return null;
    }

    @Override
    public boolean areIncomingTranfersDone() {
        return false;
    }
}
