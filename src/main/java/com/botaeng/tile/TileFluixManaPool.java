package com.botaeng.tile;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import vazkii.botania.client.core.handler.HUDHandler;
import vazkii.botania.common.block.tile.mana.TilePool;
import vazkii.botania.common.item.ItemManaTablet;
import vazkii.botania.common.item.ModItems;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;
import appeng.api.storage.MEStorage;
import appeng.api.util.AECableType;
import appeng.api.util.AEPartLocation;
import appeng.api.util.DimensionalCoord;
import appeng.me.GridAccessException;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import appeng.me.helpers.MachineSource;
import appeng.util.Platform;

import com.botaeng.BotaEngItems;
import com.botaeng.me.ManaKey;
import com.botaeng.me.ManaKeyType;
import com.botaeng.me.ManaReading;

/**
 * A mana pool that holds nothing itself: what it shows is the mana of the ME network it is on, and what Botania
 * puts in or takes out goes to and from that network. Offline, or without a channel, it reads empty and full.
 * <p>
 * Botania counts a pool's mana in an int, so a network holding more shows two billion, less one pool: what Botania
 * may put in is the capacity less the mana shown, and that has to be more than nothing while there is room.
 */
public class TileFluixManaPool extends TilePool implements IGridProxyable, IActionHost {

    private static final int MOST_SHOWN = Integer.MAX_VALUE - ManaKeyType.POOL;

    private final AENetworkProxy proxy = new AENetworkProxy(this, "proxy",
            new ItemStack(BotaEngItems.FLUIX_MANA_POOL), true);
    private final IActionSource source = new MachineSource(this);

    /** The server's readings, sent along to the client. */
    private int shownMana;
    private int shownCapacity;

    /** The last answer a taker on the server got. */
    private int promised;
    /**
     * Mana that was given away and never left the network: an Alfheim portal asks every pool first and draws from
     * all of them after, and two of them may stand for one network. Collected as soon as the network has it.
     */
    private long owed;
    /** Little room is left, or little power to fill it: every insertion changes what fits after it. */
    private boolean tight;

    public TileFluixManaPool() {
        this.proxy.setFlags(GridFlags.REQUIRE_CHANNEL);
        // TilePool reads its capacity from Botania's own pool block when this is -1.
        this.manaCap = 0;
    }

    @Override
    public void update() {
        if (!this.world.isRemote) {
            if (!this.proxy.isReady()) {
                this.proxy.onReady();
            }
            this.settle();
            // Refreshed before Botania's tick uses it to charge the items thrown in.
            final int current = this.refreshCapacity();
            if (current != this.shownMana) {
                this.shownMana = current;
                this.markDispatchable();
                this.world.updateComparatorOutputLevel(this.pos, this.getBlockType());
            }
        }
        super.update();
    }

    private int refreshCapacity() {
        final int current = this.getCurrentMana();
        final int space = this.space();
        this.manaCap = clamp((long) current + space);
        this.tight = space < ManaKeyType.POOL;
        return current;
    }

    /**
     * What a taker would really get at this moment. Botania takes mana without asking whether it came, so a pool
     * that showed more would give the difference away for nothing. The network's list is not enough to go by: it
     * may count mana behind a bus that lets none out, and it hears of a pool drained from outside only later. So
     * the network is asked anew every time, and a reading must never be kept for the next taker.
     */
    @Override
    public int getCurrentMana() {
        if (this.world == null || this.world.isRemote) {
            return this.shownMana;
        }
        this.promised = (int) Math.max(0, Math.min(MOST_SHOWN, this.availableMana() - this.owed));
        return this.promised;
    }

    private long availableMana() {
        final MEStorage storage = this.storage();
        // The list is cheap to read, and never asking for more than it counts ends the search early.
        final long listed = storage == null ? 0 : this.cachedMana();
        if (listed <= 0) {
            return 0;
        }
        final long held = storage.extract(ManaKey.INSTANCE, Math.min(listed, Integer.MAX_VALUE), Actionable.SIMULATE,
                new ManaReading(this.source));
        if (held <= 0) {
            return 0;
        }
        try {
            final double perOperation = Math.max(1.0, ManaKeyType.INSTANCE.getAmountPerOperation());
            final double power = this.proxy.getEnergy().extractAEPower(held / perOperation, Actionable.SIMULATE,
                    PowerMultiplier.CONFIG);
            return Math.min(held, (long) (power * perOperation + 0.9));
        } catch (final GridAccessException e) {
            return 0;
        }
    }

    @Override
    public void recieveMana(final int mana) {
        if (this.world == null || this.world.isRemote) {
            return;
        }
        if (mana > 0) {
            // Like a pool, whatever does not fit is lost.
            this.insert(mana, Actionable.MODULATE);
            if (this.tight) {
                this.refreshCapacity();
            }
        } else if (mana < 0) {
            final long unpaid = Math.min(-(long) mana, this.promised) - this.draw(-(long) mana);
            if (unpaid > 0) {
                this.owed += unpaid;
                this.markDirty();
            }
        }
    }

    /** Takes what earlier takers got and the network could not give then. */
    private void settle() {
        if (this.owed > 0) {
            final long paid = this.draw(this.owed);
            if (paid > 0) {
                this.owed -= paid;
                this.markDirty();
            }
        }
    }

    private long draw(final long mana) {
        final MEStorage storage = this.storage();
        if (storage == null) {
            return 0;
        }
        try {
            return Platform.poweredExtraction(this.proxy.getEnergy(), storage, ManaKey.INSTANCE, mana, this.source);
        } catch (final GridAccessException e) {
            return 0;
        }
    }

    private long insert(final long mana, final Actionable mode) {
        final MEStorage storage = this.storage();
        if (storage == null) {
            return 0;
        }
        try {
            return Platform.poweredInsert(this.proxy.getEnergy(), storage, ManaKey.INSTANCE, mana,
                    mode == Actionable.SIMULATE ? new ManaReading(this.source) : this.source, mode);
        } catch (final GridAccessException e) {
            return 0;
        }
    }

    @Override
    public boolean isFull() {
        return this.space() <= 0;
    }

    @Override
    public int getAvailableSpaceForMana() {
        return this.space();
    }

    /** How much more the network would take right now, with the power it has. */
    private int space() {
        return clamp(this.insert(Integer.MAX_VALUE, Actionable.SIMULATE));
    }

    private long cachedMana() {
        try {
            return this.proxy.getStorage().getCachedInventory().get(ManaKey.INSTANCE);
        } catch (final GridAccessException e) {
            return 0;
        }
    }

    @Nullable
    private MEStorage storage() {
        if (this.world == null || this.world.isRemote || !this.proxy.isActive()) {
            return null;
        }
        try {
            return this.proxy.getStorage().getInventory();
        } catch (final GridAccessException e) {
            return null;
        }
    }

    private static int clamp(final long mana) {
        return (int) Math.max(0, Math.min(Integer.MAX_VALUE, mana));
    }

    /**
     * The reading of the last tick, not a new one: asking the network applies its pending storage changes, and a
     * storage monitor elsewhere then changed its chunk while the server was sending changed chunks to players
     * (crashed the server, 2026-11-07).
     */
    @Override
    public void writePacketNBT(final NBTTagCompound cmp) {
        super.writePacketNBT(cmp);
        cmp.setInteger("mana", this.shownMana);
    }

    @Override
    public void readPacketNBT(final NBTTagCompound cmp) {
        super.readPacketNBT(cmp);
        this.shownMana = cmp.getInteger("mana");
        if (this.world != null && this.world.isRemote) {
            this.shownCapacity = this.manaCap;
            // Botania's pool gives off particles by how full it is; this one does as a pool holding the same mana.
            this.manaCap = Math.max(TilePool.MAX_MANA, this.shownMana);
        }
    }

    @Nonnull
    @Override
    public NBTTagCompound writeToNBT(final NBTTagCompound tag) {
        super.writeToNBT(tag);
        this.proxy.writeToNBT(tag);
        if (this.owed > 0) {
            tag.setLong("owedMana", this.owed);
        }
        return tag;
    }

    @Override
    public void readFromNBT(final NBTTagCompound tag) {
        super.readFromNBT(tag);
        this.proxy.readFromNBT(tag);
        this.owed = Math.max(0, tag.getLong("owedMana"));
    }

    @Override
    public boolean shouldRefresh(final World world, final BlockPos pos, @Nonnull final IBlockState oldState,
            @Nonnull final IBlockState newState) {
        return oldState.getBlock() != newState.getBlock();
    }

    @Override
    public void onChunkUnload() {
        super.onChunkUnload();
        this.proxy.onChunkUnload();
    }

    @Override
    public void invalidate() {
        super.invalidate();
        this.proxy.invalidate();
    }

    @Override
    public void validate() {
        super.validate();
        this.proxy.validate();
    }

    /** Botania's own draws the pool block's variant, which this block does not have. */
    @SideOnly(Side.CLIENT)
    @Override
    public void renderHUD(final Minecraft mc, final ScaledResolution res) {
        final ItemStack pool = new ItemStack(BotaEngItems.FLUIX_MANA_POOL);
        HUDHandler.drawSimpleManaHUD(0x4444FF, this.getCurrentMana(), Math.max(1, this.shownCapacity),
                pool.getDisplayName(), res);
        final int x = res.getScaledWidth() / 2 - 11;
        final int y = res.getScaledHeight() / 2 + 30;
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(770, 771);
        mc.renderEngine.bindTexture(HUDHandler.manaBar);
        vazkii.botania.client.core.helper.RenderHelper.drawTexturedModalRect(x, y, 0, this.isOutputtingPower() ? 22 : 0,
                38, 22, 15);
        GlStateManager.color(1, 1, 1, 1);
        final ItemStack tablet = new ItemStack(ModItems.manaTablet);
        ItemManaTablet.setStackCreative(tablet);
        RenderHelper.enableGUIStandardItemLighting();
        mc.getRenderItem().renderItemAndEffectIntoGUI(tablet, x - 20, y);
        mc.getRenderItem().renderItemAndEffectIntoGUI(pool, x + 26, y);
        RenderHelper.disableStandardItemLighting();
        GlStateManager.disableLighting();
        GlStateManager.disableBlend();
    }

    @Override
    public AENetworkProxy getProxy() {
        return this.proxy;
    }

    @Override
    public DimensionalCoord getLocation() {
        return new DimensionalCoord(this);
    }

    @Override
    public void gridChanged() {
    }

    @Nullable
    @Override
    public IGridNode getGridNode(@Nonnull final AEPartLocation dir) {
        return this.proxy.getNode();
    }

    @Nonnull
    @Override
    public AECableType getCableConnectionType(@Nonnull final AEPartLocation dir) {
        return AECableType.SMART;
    }

    @Override
    public void securityBreak() {
        this.world.destroyBlock(this.pos, true);
    }

    @Override
    public IGridNode getActionableNode() {
        return this.proxy.getNode();
    }
}
