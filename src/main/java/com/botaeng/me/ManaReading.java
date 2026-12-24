package com.botaeng.me;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Optional;
import java.util.Set;

import javax.annotation.Nonnull;

import net.minecraft.entity.player.EntityPlayer;

import vazkii.botania.api.mana.IManaReceiver;

import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;

/**
 * The source of a simulated move whose answer is taken as a promise, as Botania takes the mana a pool shows. Two
 * storage buses on one pool each answer with all of it; asked by this source, a block answers once. One reading is
 * for one question: a new question needs a new one.
 */
public final class ManaReading implements IActionSource {

    private IActionSource asker;
    private final Set<IManaReceiver> drawn = Collections.newSetFromMap(new IdentityHashMap<>(4));
    private final Set<IManaReceiver> filled = Collections.newSetFromMap(new IdentityHashMap<>(4));

    public ManaReading(final IActionSource asker) {
        this.asker = asker;
    }

    /** The same question put to one more network. */
    public ManaReading askedBy(final IActionSource asker) {
        this.asker = asker;
        return this;
    }

    /** @return whether this block has not answered yet how much it gives */
    public boolean draws(final IManaReceiver receiver) {
        return this.drawn.add(receiver);
    }

    /** @return whether this block has not answered yet how much it takes */
    public boolean fills(final IManaReceiver receiver) {
        return this.filled.add(receiver);
    }

    @Nonnull
    @Override
    public Optional<EntityPlayer> player() {
        return this.asker.player();
    }

    @Nonnull
    @Override
    public Optional<IActionHost> machine() {
        return this.asker.machine();
    }

    @Nonnull
    @Override
    public <T> Optional<T> context(@Nonnull final Class<T> key) {
        return this.asker.context(key);
    }
}
