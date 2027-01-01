package com.teammoeg.immersiveindustry.content.power;

import static com.teammoeg.immersiveindustry.content.power.Power.*;
import static com.teammoeg.immersiveindustry.content.power.Power.Kind.*;
import static net.minecraftforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE;
import static net.minecraftforge.fluids.capability.IFluidHandler.FluidAction.SIMULATE;
import blusunrize.immersiveengineering.api.fluid.FluidUtils;
import blusunrize.immersiveengineering.api.utils.CapabilityReference;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.*;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.common.capabilities.*;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.*;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.templates.FluidTank;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.items.wrapper.CombinedInvWrapper;
import net.minecraftforge.items.wrapper.EmptyHandler;

final class Plant extends BlockEntity {
    final Kind kind;
    final PlantBatch batch;
    final PlantBatch waterBatch;
    private final PlantBatch dryBatch, passiveBatch, wetPassiveBatch;
    private int batchEnergy, batchInput;
    private boolean uncooled;
    // Only the fan's speed is sent to observers outside the menu.
    float fanSpeed;
    // Client-only phase, advanced by the client ticker even if the renderer is culled.
    float rotorPhase;

    boolean running() {
        return getBlockState().getValue(PlantBlock.RUNNING);
    }

    private void setRunning(boolean active) {
        float speed = active && kind == ELECTRIC_COOLING_TOWER ? (float) batchEnergy / batch.fixedEnergy() : 0;
        boolean fanChanged = speed != fanSpeed;
        fanSpeed = speed;
        BlockState state = getBlockState();
        if (running() != active)
            level.setBlock(worldPosition, state.setValue(PlantBlock.RUNNING, active),
                net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        else if (fanChanged)
            level.sendBlockUpdated(worldPosition, state, state, net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
    }

    @Override public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag();
        if (kind == ELECTRIC_COOLING_TOWER) tag.putFloat("fanSpeed", fanSpeed);
        return tag;
    }

    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return kind == ELECTRIC_COOLING_TOWER ? ClientboundBlockEntityDataPacket.create(this) : null;
    }

    @Override public void handleUpdateTag(CompoundTag tag) {
        fanSpeed = tag.getFloat("fanSpeed");
    }

    @Override public void onDataPacket(net.minecraft.network.Connection net, ClientboundBlockEntityDataPacket packet) {
        if (packet.getTag() != null) handleUpdateTag(packet.getTag());
    }

    @Override
    public net.minecraft.world.phys.AABB getRenderBoundingBox() {
        return new net.minecraft.world.phys.AABB(worldPosition).inflate(5).expandTowards(0, 3, 0);
    }
    private final FluidTank[] tanks = new FluidTank[4];
    private final Port main = new Port(2), secondary = new Port(3);
    private int heat, lastBurnTime;
    // Fraction of a burn tick or mB already paid for the next melt.
    private double meltCredit;
    private boolean melting, waterCooling;
    private boolean redstoneRequiresPower, redstoneBlocked;
    private int idleSaltTicks, bufferedSaltMb;
    private boolean repeatFreeze;
    private int legacyReturnMb;
    private final Battery battery;
    private LazyOptional<IFluidHandler> waterCap = LazyOptional.of(WaterInlet::new);

    Plant(BlockPos pos, BlockState state) {
        super(Power.entity.get(), pos, state);
        kind = ((PlantBlock) state.getBlock()).kind;
        batch = PlantBatch.of(kind);
        waterBatch = batch.waterCooled();
        dryBatch = batch.withoutCoolant();
        passiveBatch = batch.passive();
        wetPassiveBatch = passiveBatch == null ? null : passiveBatch.waterCooled();
        battery = new Battery(batch.capacity());
        for (int i = 0; i < tanks.length; i++) {
            final int slot = i;
            tanks[i] = new FluidTank(PlantBatch.tankCapacity(), stack -> slot >= 2 || accepts(slot, stack.getFluid())) {
                protected void onContentsChanged() { setChanged(); }
            };
        }
    }

    final ItemStackHandler fuel = new ItemStackHandler(1) {
        public boolean isItemValid(int slot, ItemStack stack) {
            return isSolidFuel(stack);
        }
        protected void onContentsChanged(int slot) { setChanged(); }
    };

    final ItemStackHandler salt = new ItemStackHandler(1) {
        public boolean isItemValid(int slot, ItemStack stack) {
            return stack.is(PlantBatch.SOLID_SALT);
        }
        protected void onContentsChanged(int slot) { setChanged(); }
    };

    // Internal storage views. Only the matching terminals can expose these to neighbours.
    IEnergyStorage battery() { return battery; }

    IItemHandler itemPorts() {
        if (kind == SOLID_COMBUSTOR) return new CombinedInvWrapper(fuel, salt);
        return batch.isCombustor() ? salt : EmptyHandler.INSTANCE;
    }

    static boolean isSolidFuel(ItemStack stack) {
        return !stack.isEmpty() && !stack.is(PlantBatch.SOLID_SALT)
            && !stack.hasCraftingRemainingItem() && burn(stack) > 0;
    }

    static int burn(ItemStack stack) {
        return ForgeHooks.getBurnTime(stack, RecipeType.SMELTING);
    }

    private boolean turbine() { return kind == LP_TURBINE || kind == HP_TURBINE; }

    private final class Battery extends EnergyStorage {
        Battery(int capacity) { super(capacity); }
        public boolean canReceive() { return kind == ELECTRIC_COOLING_TOWER; }
        public boolean canExtract() { return turbine(); }
        public int receiveEnergy(int amount, boolean simulate) {
            // A world restart can lower the configured capacity below the stored charge.
            if (energy >= capacity) return 0;
            int n = super.receiveEnergy(amount, simulate);
            if (!simulate && n > 0) setChanged();
            return n;
        }
        public int extractEnergy(int amount, boolean simulate) {
            int n = super.extractEnergy(amount, simulate);
            if (!simulate && n > 0) setChanged();
            return n;
        }
        boolean fits(int change) { return change < 0 ? change >= -energy : change <= capacity - energy; }
        void change(int delta) { energy += delta; setChanged(); }
    }

    private boolean accepts(int slot, Fluid fluid) {
        if (slot == 0) return fluid == batch.input();
        return fluid == batch.second() || batch.acceptsFuel(fluid)
            || waterBatch != null && fluid == waterBatch.second();
    }

    private Direction front() { return getBlockState().getValue(HorizontalDirectionalBlock.FACING); }
    IFluidHandler port(Direction side) {
        return side == front().getClockWise() && (turbine() || kind == HP_BOILER || kind == LP_BOILER)
            ? secondary : main;
    }

    Port terminalPort(PlantStructure.Channel channel) {
        return channel == PlantStructure.Channel.RETURN ? secondary : main;
    }

    int bufferedSaltItems() { return bufferedSaltMb / PlantBatch.saltMb(); }

    private boolean stacksWithFrozen(ItemStack stack) {
        return ItemStack.isSameItemSameTags(stack, new ItemStack(FROZEN_SALT.get()));
    }

    private int frozenSlotsFree() {
        ItemStack stack = salt.getStackInSlot(0);
        if (!stack.isEmpty() && !stacksWithFrozen(stack)) return 0;
        return Math.min(salt.getSlotLimit(0), FROZEN_SALT.get().getMaxStackSize()) - stack.getCount();
    }

    private boolean saltBlocked() {
        return bufferedSaltItems() > 0 || (bufferedSaltMb > 0 && frozenSlotsFree() <= 0);
    }

    // Frozen material occupies the same space as the two liquid salt reservoirs.
    // Heating just transfers existing salt between the two combustor tanks.
    private int fillPrimary(FluidStack stack, IFluidHandler.FluidAction action) {
        if (batch.isCombustor() && bufferedSaltMb > 0) {
            if (saltBlocked()) return 0;
            int space = tanks[0].getSpace() + tanks[2].getSpace() - bufferedSaltMb;
            if (space <= 0) return 0;
            if (stack.getAmount() > space) stack = new FluidStack(stack, space);
        }
        return tanks[0].fill(stack, action);
    }

    // Internal tank mapping used by the dedicated, single-tank fluid terminals.
    final class Port implements IFluidHandler {
        private final int output;
        Port(int output) { this.output = output; }
        void pushTo(CapabilityReference<IFluidHandler> target) {
            FluidUtils.multiblockFluidOutput(target, tanks[output], -1, -1, null);
        }
        public int getTanks() { return 3; }
        public FluidStack getFluidInTank(int slot) { return tanks[slot == 2 ? output : slot].getFluid(); }
        public int getTankCapacity(int slot) { return tanks[0].getCapacity(); }
        public boolean isFluidValid(int slot, FluidStack stack) { return slot < 2 && tanks[slot].isFluidValid(stack); }
        public int fill(FluidStack stack, FluidAction action) {
            return accepts(0, stack.getFluid()) ? fillPrimary(stack, action) : tanks[1].fill(stack, action);
        }
        public FluidStack drain(FluidStack stack, FluidAction action) { return tanks[output].drain(stack, action); }
        public FluidStack drain(int amount, FluidAction action) { return tanks[output].drain(amount, action); }
    }

    // Only the natural tower has a physical port on the model's origin block.
    private boolean waterInlet(Direction side) {
        return kind == COOLING_TOWER && !isRemoved() && getBlockState().getValue(PlantBlock.FORMED)
            && side == front();
    }

    private final class WaterInlet implements IFluidHandler {
        private final Direction face = front();
        private final LazyOptional<IFluidHandler> issued = waterCap;

        private boolean active() { return issued.isPresent() && waterInlet(face); }
        public int getTanks() { return 1; }
        public FluidStack getFluidInTank(int slot) {
            return slot == 0 && active() ? tanks[1].getFluid() : FluidStack.EMPTY;
        }
        public int getTankCapacity(int slot) {
            return slot == 0 && active() ? tanks[1].getCapacity() : 0;
        }
        public boolean isFluidValid(int slot, FluidStack stack) {
            return slot == 0 && active() && !stack.isEmpty() && stack.getFluid() == Fluids.WATER;
        }
        public int fill(FluidStack stack, FluidAction action) {
            return isFluidValid(0, stack) ? tanks[1].fill(stack, action) : 0;
        }
        public FluidStack drain(FluidStack stack, FluidAction action) { return FluidStack.EMPTY; }
        public FluidStack drain(int amount, FluidAction action) { return FluidStack.EMPTY; }
    }

    @Override public <T> LazyOptional<T> getCapability(Capability<T> cap, Direction side) {
        if (cap == ForgeCapabilities.FLUID_HANDLER && waterInlet(side)) return waterCap.cast();
        return super.getCapability(cap, side);
    }

    @Override public void invalidateCaps() {
        super.invalidateCaps();
        waterCap.invalidate();
    }

    @Override public void reviveCaps() {
        super.reviveCaps();
        waterCap = LazyOptional.of(WaterInlet::new);
    }

    private boolean process(PlantBatch recipe) {
        FluidStack a = new FluidStack(recipe.product(), recipe.yieldAmount());
        FluidStack b = recipe.returnAmount() == 0 ? FluidStack.EMPTY : new FluidStack(recipe.returned(), recipe.returnAmount());
        int energy = recipe.energy();
        if (tanks[0].getFluidAmount() < recipe.amount() || tanks[1].getFluidAmount() < recipe.cost()
                || !battery.fits(energy) || tanks[2].fill(a, SIMULATE) != recipe.yieldAmount()
                || tanks[3].fill(b, SIMULATE) != recipe.returnAmount()) return false;
        tanks[0].drain(recipe.amount(), EXECUTE);
        if (recipe.cost() > 0) tanks[1].drain(recipe.cost(), EXECUTE);
        tanks[2].fill(a, EXECUTE);
        if (recipe.returnAmount() > 0) tanks[3].fill(b, EXECUTE);
        battery.change(energy);
        batchEnergy = energy;
        batchInput = recipe.amount();
        uncooled = recipe == dryBatch;
        return true;
    }

    private void flushFrozenSalt() {
        int count = Math.min(bufferedSaltItems(), frozenSlotsFree());
        if (count <= 0) return;
        bufferedSaltMb -= count * PlantBatch.saltMb();
        salt.setStackInSlot(0, new ItemStack(FROZEN_SALT.get(), salt.getStackInSlot(0).getCount() + count));
    }

    void invertRedstone(Player player) {
        redstoneRequiresPower = !redstoneRequiresPower;
        setChanged();
        player.displayClientMessage(Component.translatable(redstoneRequiresPower
            ? "chat.immersiveengineering.info.rsControl.invertedOn"
            : "chat.immersiveengineering.info.rsControl.invertedOff"), true);
    }

    private boolean redstoneAllowsWork() {
        var input = PlantStructure.of(kind).redstone;
        Direction front = front();
        Direction face = input.outward(front);
        BlockPos source = worldPosition.offset(PlantStructure.offset(front, input.index())).relative(face);
        // Sample just the marked face. A powered pipe or a lever elsewhere must not lock the plant.
        return level.hasChunkAt(source) && level.hasSignal(source, face) == redstoneRequiresPower;
    }

    void tick() {
        if (!getBlockState().getValue(PlantBlock.FORMED)) return;
        if (batch.isCombustor() && bufferedSaltMb >= PlantBatch.saltMb()) flushFrozenSalt();
        if (legacyReturnMb > 0) restoreBoilerReturn();
        boolean batchTick = (level.getGameTime() + worldPosition.asLong()) % PlantBatch.batchTicks() == 0;
        // Idle time is measured in game ticks, independently of the process interval.
        if (!batchTick && batch.isCombustor()) updateSalt(running());
        if (batchTick) {
            PlantStructure layout = PlantStructure.of(kind);
            if (!layout.loaded(level, worldPosition, front())) {
                setRunning(false);
                updateSalt(false);
                return;
            }
            if (!layout.check(level, worldPosition, front(), null)) {
                layout.release(level, worldPosition, getBlockState());
                return;
            }
        }
        // A successful operation runs for one batch. Only transitions generate a block update.
        if (batchTick) {
            redstoneBlocked = !redstoneAllowsWork();
            boolean active = !redstoneBlocked && runBatch();
            setRunning(active);
            updateSalt(active);
        }
    }

    // A full return tank can take several drains to accommodate salt from an old save.
    private void restoreBoilerReturn() {
        if (legacyReturnMb > 0 && tanks[3].getSpace() > 0)
            legacyReturnMb -= tanks[3].fill(new FluidStack(SALT.get(), legacyReturnMb), EXECUTE);
    }

    private int freezeInterval() {
        return repeatFreeze ? PlantBatch.freezeTicks() : PlantBatch.idleTicks();
    }

    private void updateSalt(boolean active) {
        if (!batch.isCombustor()) return;
        FluidTank cold = tanks[0];
        if (active || cold.isEmpty()) {
            if (idleSaltTicks != 0 || repeatFreeze) {
                idleSaltTicks = 0;
                repeatFreeze = false;
                setChanged();
            }
            return;
        }
        if (++idleSaltTicks < freezeInterval()) {
            if (idleSaltTicks == 1 || idleSaltTicks % PlantBatch.batchTicks() == 0) setChanged();
            return;
        }
        bufferedSaltMb += cold.drain(PlantBatch.saltMb(), EXECUTE).getAmount();
        flushFrozenSalt();
        repeatFreeze = !cold.isEmpty();
        idleSaltTicks = 0;
        setChanged();
    }

    private int coolingPercent() {
        if (kind != SOLID_COMBUSTOR || running() || tanks[0].isEmpty()) return 0;
        return Math.min(100, idleSaltTicks * 100 / Math.max(1, freezeInterval() - 1));
    }

    private boolean runBatch() {
        if (batch.isCombustor()) return fireCombustor();
        if (dryBatch != null && tanks[1].getFluidAmount() < batch.cost()) return process(dryBatch);
        if (waterBatch == null) return process(batch);

        // Reserve output space as well as feed. A dry or passive batch must never
        // accidentally drain water or charge for fan capacity it did not use.
        int available = Math.min(tanks[0].getFluidAmount(), tanks[2].getSpace());
        int stored = battery.getEnergyStored();
        waterCooling = false;
        if (tanks[1].getFluidAmount() >= waterBatch.cost()) {
            PlantBatch wet = wetPassiveBatch == null ? waterBatch
                : waterBatch.fanLoad(wetPassiveBatch, available, stored);
            if (wet != null && process(wet)) {
                waterCooling = true;
                return true;
            }
        }
        PlantBatch normal = passiveBatch == null ? batch : batch.fanLoad(passiveBatch, available, stored);
        return normal != null && process(normal);
    }

    private boolean fireCombustor() {
        // Only melt fresh salt when the return tank cannot supply a full heating batch.
        melting = false;
        boolean melt = tanks[0].getFluidAmount() < batch.amount();
        if (melt && !salt.isItemValid(0, salt.getStackInSlot(0))) return false;
        FluidStack hot = new FluidStack(batch.product(), batch.yieldAmount());
        if (tanks[2].fill(hot, SIMULATE) != hot.getAmount()) return false;
        FluidStack molten = new FluidStack(batch.input(), batch.amount());
        boolean recycle = melt && saltBlocked() && stacksWithFrozen(salt.getStackInSlot(0));
        if (melt && (recycle ? tanks[0].fill(molten, SIMULATE) : fillPrimary(molten, SIMULATE)) != molten.getAmount())
            return false;

        Fluid fuelFluid = tanks[1].getFluid().getFluid();
        double charge = batch.fuelCost(fuelFluid, melt) - (melt ? meltCredit : 0);
        // Pay in whole units up front. Two 13.5 mB melts debit 14 and 13 mB,
        // including when the machine is saved or heats the return between them.
        int required = (int) Math.ceil(charge - 1e-9);
        if (kind == SOLID_COMBUSTOR) {
            if (heat < required) {
                ItemStack stack = fuel.getStackInSlot(0);
                if (!fuel.isItemValid(0, stack)) return false;
                int ticks = burn(stack);
                int count = 1 + (required - heat - 1) / ticks;
                if (stack.getCount() < count) return false;
                fuel.extractItem(0, count, false);
                heat = (int) ((long) heat + (long) ticks * count - required);
                // The minimum number of items was burned, so only the last one can have heat left.
                lastBurnTime = ticks;
            } else heat -= required;
        } else if (required > 0) {
            if (tanks[1].getFluidAmount() < required || !batch.acceptsFuel(fuelFluid)) return false;
            tanks[1].drain(required, EXECUTE);
        }

        if (melt) {
            meltCredit = Math.max(0, required - charge);
            // Melting one unit from a full shared slot and immediately refilling it is a net
            // withdrawal from the backlog. This also works when all reservoir space is occupied.
            if (recycle && bufferedSaltItems() > 0) bufferedSaltMb -= PlantBatch.saltMb();
            else salt.extractItem(0, 1, false);
            tanks[0].fill(molten, EXECUTE);
            melting = true;
        } else {
            tanks[0].drain(batch.amount(), EXECUTE);
            tanks[2].fill(hot, EXECUTE);
        }
        return true;
    }

    int reading(int index) {
        if (index < 8) {
            FluidTank tank = tanks[index / 2];
            return index % 2 == 0 ? net.minecraft.core.registries.BuiltInRegistries.FLUID.getId(tank.getFluid().getFluid())
                : tank.getFluidAmount();
        }
        return switch (index) {
            case 8 -> battery.getEnergyStored() & 65535;
            case 9 -> heat & 65535;
            case 10 -> heat >>> 16;
            case 11 -> running() ? 1 : 0;
            case 12 -> running() && melting ? 1 : 0;
            case 13 -> bufferedSaltMb;
            case 14 -> saltBlocked() ? 1 : 0;
            case 15 -> coolingPercent();
            case 16 -> lastBurnTime > 0 ? (int) ((long) PlantMenu.FLAME_HEIGHT * heat / lastBurnTime) : 0;
            case 17 -> waterCooling && running() ? 1 : 0;
            case 18 -> redstoneBlocked ? 1 : 0;
            case 19 -> battery.getEnergyStored() >>> 16;
            case 20 -> running() ? batchEnergy & 65535 : 0;
            case 21 -> running() ? batchEnergy >>> 16 : 0;
            case 22 -> running() ? batchInput : 0;
            case 23 -> running() && uncooled ? 1 : 0;
            default -> 0;
        };
    }

    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putBoolean("redstoneRequiresPower", redstoneRequiresPower);
        for (int i = 0; i < tanks.length; i++) tag.put("tank" + i, tanks[i].writeToNBT(new CompoundTag()));
        tag.put("fuel", fuel.serializeNBT());
        if (batch.isCombustor()) {
            tag.put("salt", salt.serializeNBT());
            tag.putBoolean("melting", melting && running());
            tag.putDouble("meltCredit", meltCredit);
            tag.putBoolean("repeatFreeze", repeatFreeze);
            tag.putInt("idleSaltTicks", idleSaltTicks);
            tag.putInt("frozenRemainder", bufferedSaltMb);
        }
        if (legacyReturnMb > 0) tag.putInt("legacyReturnMb", legacyReturnMb);
        if (waterBatch != null) tag.putBoolean("waterCooling", waterCooling && running());
        tag.putInt("heat", heat);
        if (kind == SOLID_COMBUSTOR) tag.putInt("lastBurnTime", lastBurnTime);
        tag.put("energy", battery.serializeNBT());
        if (running() && !batch.isCombustor()) {
            tag.putInt("batchEnergy", batchEnergy);
            tag.putInt("batchInput", batchInput);
            tag.putBoolean("uncooled", uncooled);
        }
    }

    public void load(CompoundTag tag) {
        super.load(tag);
        redstoneRequiresPower = tag.getBoolean("redstoneRequiresPower");
        for (int i = 0; i < tanks.length; i++) tanks[i].readFromNBT(tag.getCompound("tank" + i));
        fuel.deserializeNBT(tag.getCompound("fuel"));
        if (batch.isCombustor()) {
            salt.deserializeNBT(tag.getCompound("salt"));
            melting = tag.getBoolean("melting");
            meltCredit = tag.getDouble("meltCredit");
            idleSaltTicks = tag.getInt("idleSaltTicks");
            repeatFreeze = tag.getBoolean("repeatFreeze");
            int capacity = tanks[0].getCapacity() + tanks[2].getCapacity();
            bufferedSaltMb = Math.max(0, Math.min(capacity, tag.getInt("frozenRemainder")));
        } else if (kind == LP_BOILER || kind == HP_BOILER) {
            // Old boilers stored solid items separately from the unstacked millibuckets.
            legacyReturnMb = Math.max(0, tag.getInt("legacyReturnMb"));
            if (tag.contains("frozen")) {
                var oldSlot = new ItemStackHandler(1);
                oldSlot.deserializeNBT(tag.getCompound("frozen"));
                ItemStack stack = oldSlot.getStackInSlot(0);
                if (stack.is(FROZEN_SALT.get())) legacyReturnMb += stack.getCount() * PlantBatch.saltMb();
            }
            legacyReturnMb += Math.max(0, tag.getInt("frozenRemainder"));
            restoreBoilerReturn();
        }
        waterCooling = waterBatch != null && tag.getBoolean("waterCooling");
        heat = tag.getInt("heat");
        if (kind == SOLID_COMBUSTOR) lastBurnTime = tag.getInt("lastBurnTime");
        if (tag.contains("energy")) battery.deserializeNBT(tag.get("energy"));
        batchEnergy = tag.getInt("batchEnergy");
        batchInput = tag.getInt("batchInput");
        uncooled = tag.getBoolean("uncooled");
        if (kind == ELECTRIC_COOLING_TOWER) fanSpeed = (float) batchEnergy / batch.fixedEnergy();
    }
}
