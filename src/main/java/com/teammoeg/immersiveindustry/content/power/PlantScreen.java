package com.teammoeg.immersiveindustry.content.power;

import blusunrize.immersiveengineering.api.Lib;
import blusunrize.immersiveengineering.api.energy.MutableEnergyStorage;
import blusunrize.immersiveengineering.client.gui.info.EnergyInfoArea;
import com.teammoeg.immersiveindustry.IIMain;
import com.teammoeg.immersiveindustry.util.AccessableFluidInfoArea;
import com.teammoeg.immersiveindustry.util.IIContainerScreen;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.templates.FluidTank;

/** Uses IE's inventory tray and IE's native gauge overlays and fluid sprites. */
final class PlantScreen extends IIContainerScreen<PlantMenu> {
    private static final ResourceLocation REFINERY = new ResourceLocation("immersiveengineering", "textures/gui/refinery.png");
    private static final ResourceLocation MIXER = new ResourceLocation("immersiveengineering", "textures/gui/mixer.png");
    private static final int TANK_Y = 26, TRACK_Y = 22, FRAME_WIDTH = 52, FRAME_HEIGHT = 54;
    private static final int[] BORDER = {0, 2, 18, 20};
    private static final int[] ROWS = {0, 2, FRAME_HEIGHT - 2, FRAME_HEIGHT};

    private enum Layout {
        SOLID(91, 44, -1, 39, -1, 148, -1),
        FLUID(91, 44, -1, 39, 62, 148, -1),
        BOILER(66, 44, -1, 10, 34, 126, 150),
        // Steam and product flank the turbine. Both coolant tanks sit outside them.
        TURBINE(56, 42, 161, 28, 6, 110, 140),
        PASSIVE(68, 46, -1, 13, 38, 133, -1),
        FAN(68, 46, 159, 13, 38, 133, -1);

        final int pocketX, trackX, energyX;
        final int[] slices, tankX;

        Layout(int pocketX, int width, int energyX, int... tankX) {
            this.pocketX = pocketX;
            this.trackX = pocketX - (FRAME_WIDTH - width) / 2;
            this.slices = new int[] {0, 2, width - 2, width};
            this.energyX = energyX;
            this.tankX = tankX;
        }

        static Layout of(Power.Kind kind) {
            return switch (kind) {
                case SOLID_COMBUSTOR -> SOLID;
                case LIQUID_COMBUSTOR, GAS_COMBUSTOR -> FLUID;
                case LP_BOILER, HP_BOILER -> BOILER;
                case LP_TURBINE, HP_TURBINE -> TURBINE;
                case COOLING_TOWER -> PASSIVE;
                case ELECTRIC_COOLING_TOWER -> FAN;
            };
        }
    }

    private final Layout layout;
    private final FluidTank[] tanks = new FluidTank[4];
    private final MutableEnergyStorage battery;

    PlantScreen(PlantMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, new ResourceLocation(IIMain.MODID,
            "textures/gui/power/" + menu.plant.kind.name().toLowerCase(Locale.ROOT) + ".png"));
        layout = Layout.of(menu.plant.kind);
        battery = new MutableEnergyStorage(menu.plant.batch.capacity());
        imageWidth = 176;
        imageHeight = 177;
        for (int i = 0; i < tanks.length; i++)
            if (layout.tankX[i] >= 0) tanks[i] = new FluidTank(PlantBatch.tankCapacity());
    }

    @Override
    protected void makeInfoAreas() {
        for (int i = 0; i < tanks.length; i++) {
            if (tanks[i] == null) continue;
            int index = i;
            boolean fuelGauge = layout == Layout.FLUID && index == 1;
            var area = new Rect2i(leftPos + layout.tankX[i], topPos + TANK_Y, 16, 47);
            addInfoArea(new AccessableFluidInfoArea(tanks[i], area, 177, 31, 20, 51, REFINERY) {
                @Override
                public void fillTooltipOverArea(int x, int y, List<Component> tooltip) {
                    tooltip.add(Component.translatable(fuelGauge
                        ? (menu.plant.kind == Power.Kind.GAS_COMBUSTOR ? "plant.ii.gas_fuel" : "plant.ii.liquid_fuel")
                        : "plant.ii.tank" + index));
                    super.fillTooltipOverArea(x, y, tooltip);
                    if (!fuelGauge && tanks[index].isEmpty()) {
                        var batch = menu.plant.batch;
                        var expected = switch (index) {
                            case 0 -> batch.input();
                            case 1 -> tower() ? Fluids.WATER : batch.second();
                            case 2 -> batch.product();
                            default -> batch.returned();
                        };
                        if (expected != null) tooltip.add(new FluidStack(expected, 1).getDisplayName());
                    }
                    if (fuelGauge && !tanks[index].isEmpty()) {
                        var fluid = tanks[index].getFluid().getFluid();
                        tooltip.add(Component.translatable("plant.ii.fuel_costs",
                            number(menu.plant.batch.fuelCost(fluid, false)),
                            number(menu.plant.batch.fuelCost(fluid, true))).withStyle(ChatFormatting.GRAY));
                    }
                    if (index == 1 && menu.plant.kind == Power.Kind.LP_TURBINE)
                        tooltip.add(Component.translatable("plant.ii.coolant_optional",
                            menu.plant.batch.cost()).withStyle(ChatFormatting.GRAY));
                    if (index == 1 && tower())
                        tooltip.add(Component.translatable("plant.ii.water_boost", menu.plant.waterBatch.cost(),
                            menu.plant.waterBatch.yieldAmount()).withStyle(ChatFormatting.GRAY));
                    if (menu.plant.batch.hasSalt()) {
                        if (index == (menu.combustor ? 0 : 3)) saltTooltip(tooltip::add);
                        if (index == (menu.combustor ? 2 : 0))
                            tooltip.add(Component.translatable("plant.ii.hot_stable").withStyle(ChatFormatting.GRAY));
                    }
                }
            });
        }
        if (layout.energyX >= 0) addInfoArea(new EnergyInfoArea(leftPos + layout.energyX, topPos + TANK_Y, battery));
    }

    @Override
    protected void drawBackgroundTexture(GuiGraphics g) {
        g.blit(background, leftPos, topPos, 0, 0, 176, 88);
        g.blit(REFINERY, leftPos, topPos + 88, 0, 77, 176, 89);
        drawPocket(g);
        // Draw pipes first so each vertical tank occludes the section behind it.
        switch (layout) {
            case SOLID, FLUID -> {
                arrow(g, 29, 48, 37);
                arrow(g, 57, 48, 90);
                arrow(g, 135, 30, 146);
                arrow(g, 80, 64, 105);
                g.blit(REFINERY, leftPos + menu.saltSlot.x - 2, topPos + menu.saltSlot.y - 2, 131, 13, 20, 20);
                g.blit(REFINERY, leftPos + menu.saltSlot.x + 6, topPos + menu.saltSlot.y - 5, 139, 10, 4, 3);
                if (menu.solid) {
                    var fuel = menu.getSlot(0);
                    g.blit(REFINERY, leftPos + fuel.x - 2, topPos + fuel.y - 2, 131, 13, 20, 20);
                }
            }
            case BOILER -> {
                arrow(g, 28, 65, 66);
                arrow(g, 52, 36, 66);
                arrow(g, 110, 32, 124);
                arrow(g, 110, 49, 124);
                g.blit(REFINERY, leftPos + 144, topPos + 46, 58, 31, 4, 7);
            }
            case TURBINE -> {
                // Each route ends at its own tank frame. The longer coolant arrows pass behind the inner tanks.
                int right = layout.pocketX + layout.slices[3];
                arrow(g, layout.tankX[0] + 18, 34, layout.pocketX);
                arrow(g, right, 34, layout.tankX[2] - 2);
                arrow(g, layout.tankX[1] + 18, 65, layout.pocketX);
                arrow(g, right, 65, layout.tankX[3] - 2);
            }
            case PASSIVE, FAN -> {
                arrow(g, 31, 57, 68);
                arrow(g, 56, 34, 68);
                arrow(g, 114, 65, 131);
            }
        }
        for (int i = 0; i < tanks.length; i++) {
            if (tanks[i] == null) continue;
            int x = leftPos + layout.tankX[i] - 2;
            g.blit(REFINERY, x, topPos + 24, i < 2 ? 11 : 107, 18, 20, 51);
            g.blit(REFINERY, x + 8, topPos + 21, 139, i < 2 ? 10 : 49, 4, 3);
        }
        if (layout.energyX >= 0)
            g.blit(REFINERY, leftPos + layout.energyX - 2, topPos + 24, 155, 19, 11, 50);
    }

    private void drawPocket(GuiGraphics g) {
        // Nine-slice IE's slot, retaining its two-pixel bevel on each edge.
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                g.blit(REFINERY, leftPos + layout.pocketX + layout.slices[col], topPos + TRACK_Y + ROWS[row],
                    layout.slices[col+1] - layout.slices[col], ROWS[row+1] - ROWS[row],
                    131 + BORDER[col], 13 + BORDER[row],
                    BORDER[col+1] - BORDER[col], BORDER[row+1] - BORDER[row], 256, 256);
            }
        }
    }

    private void arrow(GuiGraphics g, int x, int y, int end) {
        int head = Math.min(18, end - x);
        g.blit(MIXER, leftPos + end - head, topPos + y - 6, 196 - head, 17, head, 13);
        for (int i = x; i < end - 15; i += 13)
            g.blit(REFINERY, leftPos + i, topPos + y - 3, 58, 31, Math.min(13, end - 15 - i), 7);
    }

    private boolean tower() { return layout == Layout.PASSIVE || layout == Layout.FAN; }

    private boolean spraying() { return tower() && menu.readings.get(17) != 0; }

    private boolean running() { return menu.readings.get(11) != 0; }

    private boolean melting() {
        return menu.saltSlot != null && running() && menu.readings.get(12) == 1;
    }

    static String number(double amount) {
        if (amount == (int)amount) return Integer.toString((int)amount);
        return BigDecimal.valueOf(amount).setScale(3, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private void saltTooltip(Consumer<Component> add) {
        int amount = menu.readings.get(13) & 0xffff;
        int unit = PlantBatch.saltMb();
        add.accept(Component.translatable("plant.ii.freeze_hint", number(PlantBatch.idleTicks() / 20.0),
            number(PlantBatch.freezeTicks() / 20.0), unit).withStyle(ChatFormatting.GRAY));
        add.accept(Component.translatable("plant.ii.frozen_progress", amount, amount / unit,
            amount % unit).withStyle(ChatFormatting.GRAY));
        if (menu.readings.get(14) != 0)
            add.accept(Component.translatable(menu.combustor ? "plant.ii.shared_salt_blocked" : "plant.ii.salt_blocked")
                .withStyle(ChatFormatting.GOLD));
    }

    private int heat() {
        return menu.combined(9, 10);
    }

    @Override
    protected void drawContainerBackgroundPre(GuiGraphics g, float partial, int x, int y) {
        // Mirror the menu's server-synchronised data, never the client's unsynchronised block tanks.
        for (int i = 0; i < tanks.length; i++) {
            if (tanks[i] == null) continue;
            var fluid = BuiltInRegistries.FLUID.byId(menu.readings.get(2 * i) & 65535);
            int amount = menu.readings.get(2 * i + 1) & 0xffff;
            if (tanks[i].getFluidAmount() != amount || tanks[i].getFluid().getFluid() != fluid)
                tanks[i].setFluid(amount <= 0 || fluid == null || fluid == Fluids.EMPTY
                    ? FluidStack.EMPTY : new FluidStack(fluid, amount));
        }
        if (layout.energyX >= 0) battery.setStoredEnergy(menu.combined(8, 19));
        if (menu.saltSlot != null && !menu.saltSlot.hasItem())
            g.blit(background, leftPos + menu.saltSlot.x, topPos + menu.saltSlot.y, 196, 0, 16, 16);
        boolean active = running();
        int frame = active ? (int) (menu.plant.getLevel().getGameTime() / 2 % 4) : 0;
        if (menu.combustor) {
            if (menu.solid) {
                var fuel = menu.getSlot(0);
                if (!fuel.hasItem()) g.blit(background, leftPos + fuel.x, topPos + fuel.y, 213, 0, 16, 16);
            }
            CombustorPanel.drawProcess(g, background, leftPos, topPos, active, melting(), frame);
            // Liquid and gas are metered directly. Only the solid burner holds residual heat.
            int flame = menu.solid ? menu.readings.get(16) : active ? PlantMenu.FLAME_HEIGHT : 0;
            CombustorPanel.drawFuel(g, leftPos, topPos, flame);
        } else {
            // Row 2 contains wet cooling frames for towers, or the masked flow overlay for turbines.
            int activeV = 90, secondV = activeV + FRAME_HEIGHT, idleV = secondV + FRAME_HEIGHT;
            int v = !active ? idleV : spraying() ? secondV : activeV;
            int x0 = leftPos + layout.trackX, y0 = topPos + TRACK_Y;
            g.blit(background, x0, y0, frame * FRAME_WIDTH, v, FRAME_WIDTH, FRAME_HEIGHT);
            if (active && layout == Layout.TURBINE && menu.readings.get(23) == 0)
                g.blit(background, x0, y0, frame * FRAME_WIDTH, secondV, FRAME_WIDTH, FRAME_HEIGHT);
        }
        if (active) g.blit(background, leftPos + 149, topPos + 7, 176, 0, 19, 9);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int x, int y) {
        var caption = menu.plant.kind == Power.Kind.COOLING_TOWER ? Component.translatable("plant.ii.natural")
            : menu.plant.kind == Power.Kind.ELECTRIC_COOLING_TOWER ? Component.translatable("plant.ii.electric") : title;
        if (menu.solid && titleLabelX + font.width(caption) > 145)
            caption = Component.translatable("plant.ii.solid_title");
        g.drawString(font, caption, titleLabelX, titleLabelY, Lib.COLOUR_I_ImmersiveOrange, true);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, 87, Lib.COLOUR_I_ImmersiveOrange, true);
    }

    @Override
    protected void gatherAdditionalTooltips(int x, int y, Consumer<Component> add, Consumer<Component> gray) {
        var batch = spraying() ? menu.plant.waterBatch : menu.plant.batch;
        var salt = menu.saltSlot;
        if (salt != null && !salt.hasItem() && isMouseIn(x, y, salt.x, salt.y, 16, 16)) {
            add.accept(Component.translatable("plant.ii.salt_slot"));
            gray.accept(Component.translatable("plant.ii.salt_examples",
                Component.translatable("item.immersiveengineering.dust_saltpeter")));
            gray.accept(Component.translatable("plant.ii.salt_yield", batch.amount(),
                new FluidStack(batch.input(), 1).getDisplayName()));
            gray.accept(Component.translatable("plant.ii.melt_ratio",
                number(100 * batch.fuelCost(null, true) / batch.fuelCost(null, false))));
            gray.accept(Component.translatable("plant.ii.salt_priority"));
        }
        if (salt != null && isMouseIn(x, y, salt.x, salt.y, 16, 16)) {
            if (salt.hasItem()) getTooltipFromContainerItem(salt.getItem()).forEach(add);
            gray.accept(Component.translatable("plant.ii.shared_salt"));
            if (menu.readings.get(14) != 0)
                add.accept(Component.translatable("plant.ii.shared_salt_blocked").withStyle(ChatFormatting.GOLD));
            return;
        }
        if (menu.solid && !menu.getSlot(0).hasItem() && isMouseIn(x, y, menu.getSlot(0).x, menu.getSlot(0).y, 16, 16))
            add.accept(Component.translatable("plant.ii.solid_fuel"));
        if (menu.solid && isMouseIn(x, y, CombustorPanel.FLAME_X, CombustorPanel.FLAME_Y,
                CombustorPanel.FLAME_WIDTH, PlantMenu.FLAME_HEIGHT)) {
            add.accept(Component.translatable("plant.ii.heat", heat()));
            return;
        }
        if (isMouseIn(x, y, layout.trackX, TRACK_Y, FRAME_WIDTH, FRAME_HEIGHT)
                || isMouseIn(x, y, 149, 7, 19, 9)) {
            boolean melting = melting();
            if (menu.readings.get(18) != 0)
                add.accept(Component.translatable("plant.ii.redstone_blocked").withStyle(ChatFormatting.RED));
            else if (salt != null && running())
                add.accept(Component.translatable(melting ? "plant.ii.melting" : "plant.ii.heating"));
            else add.accept(Component.translatable(running() ? "plant.ii.run" : "plant.ii.idle"));
            int energy = menu.combined(20, 21);
            if (running() && menu.plant.kind == Power.Kind.LP_TURBINE) {
                boolean dry = menu.readings.get(23) != 0;
                if (dry) batch = batch.withoutCoolant();
                gray.accept(Component.translatable(dry ? "plant.ii.dry" : "plant.ii.cooled"));
            }
            if (layout == Layout.FAN)
                gray.accept(Component.translatable(running() && energy == 0 ? "plant.ii.passive" : "plant.ii.auto_fan"));
            if (running() || (salt == null && layout != Layout.FAN)) {
                int output = running() && tower() ? menu.readings.get(22) & 0xffff
                    : melting ? batch.amount() : batch.yieldAmount();
                gray.accept(Component.translatable("plant.ii.batch", output,
                    new FluidStack(melting ? batch.input() : batch.product(), 1).getDisplayName(), PlantBatch.batchTicks()));
            }
            if (menu.combustor && isMouseIn(x, y, layout.trackX, TRACK_Y, FRAME_WIDTH, 30))
                gray.accept(Component.translatable("plant.ii.coil_flow"));
            if (menu.solid) {
                boolean needsMelt = running() ? melting : salt.hasItem() && menu.readings.get(1) < batch.amount();
                gray.accept(Component.translatable("plant.ii.heat_cost", batch.fuelCost(needsMelt), heat()));
            }
            if (layout.energyX >= 0 && running())
                gray.accept(Component.literal((energy > 0 ? "+" : "") + energy + " FE / " + PlantBatch.batchTicks() + " t"));
        }
    }
}
