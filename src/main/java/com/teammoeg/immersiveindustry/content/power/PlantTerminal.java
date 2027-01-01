package com.teammoeg.immersiveindustry.content.power;

import blusunrize.immersiveengineering.api.IETags;
import blusunrize.immersiveengineering.api.fluid.IFluidPipe;
import blusunrize.immersiveengineering.api.utils.CapabilityReference;
import blusunrize.immersiveengineering.common.blocks.metal.FluidPipeBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.*;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidUtil;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.items.IItemHandler;
import static net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING;
import static com.teammoeg.immersiveindustry.content.power.PlantStructure.Channel.*;

/** A face of the formed model. Inventory, fluid and energy always belong to the controller. */
final class PlantTerminal extends PlantPart implements EntityBlock {
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new Contact(pos, state);
    }

    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                          BlockEntityType<T> type) {
        if (level.isClientSide || type != Power.CONTACT.get()) return null;
        // Part indices are shared by different layouts. Only potential outputs need a ticker.
        int index = state.getValue(INDEX);
        for (var layout : PlantStructure.values()) {
            var socket = layout.socket(index);
            if (socket != null && (socket.channel() == OUTPUT || socket.channel() == RETURN || socket.channel() == POWER_OUT))
                return (world, pos, s, be) -> ((Contact)be).push();
        }
        return null;
    }

    @Override public boolean canConnectRedstone(BlockState state, BlockGetter world, BlockPos pos, Direction direction) {
        // Forge passes the direction from the wire toward this block.
        if (direction == null) return false;
        BlockPos root = origin(state, pos);
        if (world instanceof Level level && !level.hasChunkAt(root)) return false;
        BlockState controller = world.getBlockState(root);
        if (!belongs(state, controller)) return false;
        var input = ((PlantBlock)controller.getBlock()).layout.redstone;
        return state.getValue(INDEX) == input.index()
            && direction == input.outward(state.getValue(FACING)).getOpposite();
    }

    @Override public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                           InteractionHand hand, BlockHitResult hit) {
        ItemStack held = player.getItemInHand(hand);
        if (held.isEmpty() && !player.isShiftKeyDown()) return super.use(state, level, pos, player, hand, hit);
        if (!(level.getBlockEntity(pos) instanceof Contact terminal)) return InteractionResult.PASS;
        Direction side = hit.getDirection();
        if (held.is(IETags.screwdrivers)) {
            Plant plant = terminal.controller();
            if (plant != null && terminal.channel(plant) == REDSTONE
                    && side == terminal.socket(plant).outward(state.getValue(FACING))) {
                if (!level.isClientSide) plant.invertRedstone(player);
                return InteractionResult.sidedSuccess(level.isClientSide);
            }
        }
        if (!held.isEmpty() && FluidUtil.getFluidHandler(held).isPresent()) {
            if (!level.isClientSide) terminal.getCapability(ForgeCapabilities.FLUID_HANDLER, side)
                .ifPresent(port -> FluidUtil.interactWithFluidHandler(player, hand, port));
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        var items = terminal.getCapability(ForgeCapabilities.ITEM_HANDLER, side).resolve().orElse(null);
        if (items == null || (!held.isEmpty() && !items.isItemValid(0, held))) return InteractionResult.PASS;
        if (!level.isClientSide) {
            if (held.isEmpty()) player.setItemInHand(hand, items.extractItem(0, 64, false));
            else {
                ItemStack rest = items.insertItem(0, held.copy(), false);
                if (!player.isCreative()) player.setItemInHand(hand, rest);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Cached capabilities hold this proxy, never a reference to an unloaded or dismantled machine. */
    static final class Contact extends BlockEntity implements IEnergyStorage, IFluidHandler, IItemHandler {
        private LazyOptional<Contact> port = LazyOptional.of(() -> this);
        private CapabilityReference<IFluidHandler> fluidTarget;

        Contact(BlockPos pos, BlockState state) { super(Power.CONTACT.get(), pos, state); }

        private Plant controller() {
            if (isRemoved() || level == null || !port.isPresent()) return null;
            BlockState state = getBlockState();
            BlockPos root = Power.TERMINAL.get().origin(state, worldPosition);
            if (!level.hasChunkAt(root) || !(level.getBlockEntity(root) instanceof Plant p) || p.isRemoved()
                    || !Power.TERMINAL.get().belongs(state, p.getBlockState())) return null;
            return p;
        }

        private PlantStructure.Socket socket(Plant p) {
            return PlantStructure.of(p.kind).socket(getBlockState().getValue(INDEX));
        }

        private PlantStructure.Channel channel(Plant p) {
            var socket = socket(p);
            return socket == null ? null : socket.channel();
        }

        @Override public <T> LazyOptional<T> getCapability(Capability<T> cap, Direction side) {
            Plant p = controller();
            if (p != null) {
                var socket = socket(p);
                if (socket != null && side == socket.outward(getBlockState().getValue(FACING))) {
                    boolean matches = switch (socket.channel()) {
                        case POWER_IN, POWER_OUT -> cap == ForgeCapabilities.ENERGY;
                        case SALT, FUEL -> cap == ForgeCapabilities.ITEM_HANDLER;
                        case INPUT, SECOND, OUTPUT, RETURN -> cap == ForgeCapabilities.FLUID_HANDLER;
                        case REDSTONE -> false;
                    };
                    if (matches) return port.cast();
                }
            }
            return super.getCapability(cap, side);
        }

        @Override public void invalidateCaps() { super.invalidateCaps(); port.invalidate(); }
        @Override public void reviveCaps() { super.reviveCaps(); port = LazyOptional.of(() -> this); }

        private IItemHandler inventory() {
            Plant p = controller();
            if (p == null) return null;
            var c = channel(p);
            return c == SALT ? p.salt : c == FUEL ? p.fuel : null;
        }

        public int getSlots() { return 1; }
        public int getSlotLimit(int slot) {
            var items = inventory();
            return slot == 0 && items != null ? items.getSlotLimit(0) : 0;
        }
        public ItemStack getStackInSlot(int slot) {
            var items = inventory();
            return slot == 0 && items != null ? items.getStackInSlot(0) : ItemStack.EMPTY;
        }
        public boolean isItemValid(int slot, ItemStack stack) {
            var items = inventory();
            return slot == 0 && items != null && items.isItemValid(0, stack);
        }
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            var items = inventory();
            return slot == 0 && items != null ? items.insertItem(0, stack, simulate) : stack;
        }
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            var items = inventory();
            return slot == 0 && items != null ? items.extractItem(0, amount, simulate) : ItemStack.EMPTY;
        }

        // Controller ports expose two inputs plus one face-selected output at index 2.
        private IFluidHandler fluidPort(Plant p) {
            return p.terminalPort(channel(p));
        }
        private int tank(Plant p) {
            if (p == null) return -1;
            var c = channel(p);
            return c == INPUT ? 0 : c == SECOND ? 1 : c == OUTPUT || c == RETURN ? 2 : -1;
        }
        public int getTanks() { return 1; }
        public FluidStack getFluidInTank(int slot) {
            Plant p = controller();
            int i = tank(p);
            return slot == 0 && i >= 0 ? fluidPort(p).getFluidInTank(i) : FluidStack.EMPTY;
        }
        public int getTankCapacity(int slot) {
            Plant p = controller();
            int i = tank(p);
            return slot == 0 && i >= 0 ? fluidPort(p).getTankCapacity(i) : 0;
        }
        public boolean isFluidValid(int slot, FluidStack stack) {
            Plant p = controller();
            int i = tank(p);
            return slot == 0 && i >= 0 && i < 2 && fluidPort(p).isFluidValid(i, stack);
        }
        public int fill(FluidStack stack, FluidAction action) {
            Plant p = controller();
            int i = tank(p);
            if (i < 0 || i >= 2 || stack.isEmpty()) return 0;
            var port = fluidPort(p);
            return port.isFluidValid(i, stack) ? port.fill(stack, action) : 0;
        }
        public FluidStack drain(FluidStack stack, FluidAction action) {
            Plant p = controller();
            return tank(p) == 2 ? fluidPort(p).drain(stack, action) : FluidStack.EMPTY;
        }
        public FluidStack drain(int amount, FluidAction action) {
            Plant p = controller();
            return tank(p) == 2 ? fluidPort(p).drain(amount, action) : FluidStack.EMPTY;
        }

        private IEnergyStorage battery() {
            Plant p = controller();
            if (p == null || (channel(p) != POWER_IN && channel(p) != POWER_OUT)) return null;
            return p.battery();
        }
        private void push() {
            Plant p = controller();
            if (p == null) return;
            var socket = socket(p);
            if (socket == null) return;
            if (socket.channel() == OUTPUT || socket.channel() == RETURN) {
                Direction face = socket.outward(getBlockState().getValue(FACING));
                if (fluidTarget == null)
                    fluidTarget = CapabilityReference.forNeighbor(this, ForgeCapabilities.FLUID_HANDLER, face);
                var source = p.terminalPort(socket.channel());
                if (p.kind == Power.Kind.HP_TURBINE && socket.channel() == OUTPUT && fluidTarget.isPresent()
                        && level.getBlockEntity(worldPosition.relative(face)) instanceof FluidPipeBlockEntity) {
                    // Exhaust pressure belongs only to the copy entering an IE pipe, never the shared tank.
                    FluidStack steam = source.drain(IFluidPipe.AMOUNT_PRESSURIZED, FluidAction.SIMULATE);
                    if (steam.isEmpty()) return;
                    steam.getOrCreateTag().putBoolean(IFluidPipe.NBT_PRESSURIZED, true);
                    int accepted = fluidTarget.get().fill(steam, FluidAction.EXECUTE);
                    if (accepted > 0) source.drain(accepted, FluidAction.EXECUTE);
                } else source.pushTo(fluidTarget);
                return;
            }
            if (socket.channel() != POWER_OUT) return;
            IEnergyStorage source = p.battery();
            if (!source.canExtract() || source.getEnergyStored() == 0) return;
            BlockEntity target = level.getBlockEntity(worldPosition.above());
            if (target != null) target.getCapability(ForgeCapabilities.ENERGY, Direction.DOWN).ifPresent(sink -> {
                int accepted = sink.receiveEnergy(source.extractEnergy(PlantBatch.terminalOutput(), true), false);
                source.extractEnergy(accepted, false);
            });
        }
        public int receiveEnergy(int amount, boolean simulate) {
            IEnergyStorage s = battery();
            return s == null ? 0 : s.receiveEnergy(amount, simulate);
        }
        public int extractEnergy(int amount, boolean simulate) {
            IEnergyStorage s = battery();
            return s == null ? 0 : s.extractEnergy(amount, simulate);
        }
        public boolean canReceive() { IEnergyStorage s = battery(); return s != null && s.canReceive(); }
        public boolean canExtract() { IEnergyStorage s = battery(); return s != null && s.canExtract(); }
        public int getEnergyStored() { IEnergyStorage s = battery(); return s == null ? 0 : s.getEnergyStored(); }
        public int getMaxEnergyStored() { IEnergyStorage s = battery(); return s == null ? 0 : s.getMaxEnergyStored(); }
    }
}
