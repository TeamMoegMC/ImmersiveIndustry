package com.teammoeg.immersiveindustry.content.power;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.SlotItemHandler;

final class PlantMenu extends AbstractContainerMenu {
    static final int FLAME_HEIGHT = 12;
    final Plant plant;
    final SimpleContainerData readings = new SimpleContainerData(24);
    final boolean combustor, solid;
    final Slot saltSlot;
    private final int playerStart;

    PlantMenu(int id, Inventory inventory, Plant plant) {
        super(Power.MENU.get(), id);
        this.plant = plant;
        combustor = plant.batch.isCombustor();
        solid = plant.kind == Power.Kind.SOLID_COMBUSTOR;
        if (solid) addSlot(new SlotItemHandler(plant.fuel, 0, 62, 56));
        saltSlot = combustor ? addSlot(new SlotItemHandler(plant.salt, 0, 11, 40)) : null;
        playerStart = slots.size();
        for (int i = 0; i < 36; i++) {
            addSlot(new Slot(inventory, (i + 9) % 36, 8 + i % 9 * 18, 96 + i / 9 * 18 + (i >= 27 ? 4 : 0)));
        }
        addDataSlots(readings);
        refresh();
    }

    // Menu data uses signed shorts on the wire. Power and remaining heat need two slots.
    int combined(int low, int high) {
        return (readings.get(low) & 0xffff) | (readings.get(high) << 16);
    }

    private void refresh() {
        if (!plant.getLevel().isClientSide)
            for (int i = 0; i < readings.getCount(); i++) readings.set(i, plant.reading(i));
    }

    @Override public void broadcastChanges() {
        refresh();
        super.broadcastChanges();
    }

    @Override public boolean stillValid(Player player) {
        return !plant.isRemoved() && plant.getBlockState().getValue(PlantBlock.FORMED)
            && player.distanceToSqr(plant.getBlockPos().getCenter()) <= 64;
    }

    @Override public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem(), before = stack.copy();
        boolean moved;
        if (index < playerStart) moved = moveItemStackTo(stack, playerStart, slots.size(), true);
        else if (saltSlot != null && saltSlot.mayPlace(stack))
            moved = moveItemStackTo(stack, saltSlot.index, saltSlot.index + 1, false);
        else if (solid && slots.get(0).mayPlace(stack)) moved = moveItemStackTo(stack, 0, 1, false);
        else if (index < playerStart + 27) moved = moveItemStackTo(stack, playerStart + 27, slots.size(), false);
        else moved = moveItemStackTo(stack, playerStart, playerStart + 27, false);
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.set(ItemStack.EMPTY);
        else slot.setChanged();
        slot.onTake(player, stack);
        return before;
    }
}
