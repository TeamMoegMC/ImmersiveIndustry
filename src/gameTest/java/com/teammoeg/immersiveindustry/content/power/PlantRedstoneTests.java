package com.teammoeg.immersiveindustry.content.power;

import com.teammoeg.immersiveindustry.IIMain;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.state.properties.RedstoneSide;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;

import static com.teammoeg.immersiveindustry.content.power.Power.*;
import static com.teammoeg.immersiveindustry.content.power.Power.Kind.*;
import static com.teammoeg.immersiveindustry.content.power.PowerGameTests.*;
import static net.minecraft.core.Direction.*;
import static net.minecraft.world.InteractionHand.MAIN_HAND;
import static net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING;

@GameTestHolder(IIMain.MODID)
@PrefixGameTestTemplate(false)
public final class PlantRedstoneTests {
    private static BlockPos contact(GameTestHelper h, Plant p) {
        var level = h.getLevel();
        Direction front = p.getBlockState().getValue(FACING);
        var socket = PlantStructure.of(p.kind).redstone;
        var pos = p.getBlockPos().relative(front.getCounterClockWise());
        h.assertTrue(socket.outward(front)==front && pos.equals(p.getBlockPos().offset(PlantStructure.offset(front, socket.index()))),
            "redstone socket off model "+p.kind);
        var state = level.getBlockState(pos);
        var tile = level.getBlockEntity(pos);
        h.assertTrue(tile instanceof PlantTerminal.Contact, "missing redstone contact "+p.kind);
        // Forge passes the direction from the wire to its neighbour.
        for (Direction side : Direction.values())
            h.assertTrue(state.canRedstoneConnectTo(level, pos, side)==(side==front.getOpposite()),
                "wrong redstone side "+p.kind+" "+side);
        h.assertTrue(!tile.getCapability(ForgeCapabilities.FLUID_HANDLER, front).isPresent()
            && !tile.getCapability(ForgeCapabilities.ENERGY, front).isPresent()
            && !tile.getCapability(ForgeCapabilities.ITEM_HANDLER, front).isPresent(), "mixed terminal "+p.kind);
        return pos;
    }

    private static void feed(GameTestHelper h, Plant p) {
        var b = p.batch;
        fill(h, p, b.input(), b.amount());
        if (b.second()!=null) fill(h, p, b.second(), b.cost());
        if (p.kind==SOLID_COMBUSTOR) p.fuel.insertItem(0, new ItemStack(Items.COAL), false);
        if (p.kind==LIQUID_COMBUSTOR || p.kind==GAS_COMBUSTOR) {
            var fuel = ForgeRegistries.FLUIDS.getValue(new ResourceLocation("immersiveengineering",
                p.kind==LIQUID_COMBUSTOR ? "biodiesel" : "acetaldehyde"));
            fill(h, p, fuel, (int)b.fuelCost(fuel, false));
        }
        if (p.kind==ELECTRIC_COOLING_TOWER) power(p).receiveEnergy(-b.energy(), false);
    }

    @GameTest(template="power_lab", timeoutTicks=100)
    public static void allMachines(GameTestHelper h) {
        Plant[] plants = {
            machine(h,SOLID_COMBUSTOR,new BlockPos(4,1,1)), machine(h,LIQUID_COMBUSTOR,new BlockPos(10,1,1)),
            machine(h,GAS_COMBUSTOR,new BlockPos(16,1,1)), machine(h,LP_BOILER,new BlockPos(22,1,1)),
            machine(h,HP_BOILER,new BlockPos(28,1,1)), machine(h,COOLING_TOWER,new BlockPos(4,1,5)),
            machine(h,ELECTRIC_COOLING_TOWER,new BlockPos(10,1,5)), machine(h,LP_TURBINE,new BlockPos(16,1,5)),
            machine(h,HP_TURBINE,new BlockPos(25,1,5))
        };
        for (Plant p : plants) feed(h,p);
        h.runAfterDelay(20, () -> {
            for (Plant p : plants) {
                h.assertTrue(p.reading(5)==p.batch.yieldAmount(), "default operation "+p.kind);
                h.getLevel().setBlockAndUpdate(contact(h,p).north(), Blocks.REDSTONE_BLOCK.defaultBlockState());
                feed(h,p);
            }
        });
        h.runAfterDelay(40, () -> {
            for (Plant p : plants) {
                var b = p.batch;
                h.assertTrue(!p.running() && p.reading(1)==b.amount() && p.reading(3)==(p.kind==LIQUID_COMBUSTOR ? 90 : p.kind==GAS_COMBUSTOR ? 135 : b.cost())
                    && p.reading(5)==b.yieldAmount() && p.reading(7)==b.returnAmount(), "powered input loss "+p.kind);
                int stored = power(p).getEnergyStored();
                h.assertTrue(stored==Math.abs(b.energy()) && stored==((p.reading(8)&65535) | (p.reading(19)<<16)),
                    "powered energy change or truncated menu energy "+p.kind);
                if (p.kind==HP_TURBINE || p.kind==LP_TURBINE)
                    h.assertTrue(power(p).extractEnergy(stored,false)==stored, "stored FE inaccessible while stopped");
                if (p.kind==SOLID_COMBUSTOR) h.assertTrue(p.reading(9)==700 && p.fuel.getStackInSlot(0).getCount()==1, "powered fuel loss");
                h.getLevel().removeBlock(contact(h,p).north(), false);
            }
        });
        h.runAfterDelay(60, () -> {
            for (Plant p : plants) h.assertTrue(p.reading(1)==0 && p.reading(5)==2*p.batch.yieldAmount(),
                "did not restart "+p.kind);
            h.succeed();
        });
    }

    @GameTest(template="power_lab", timeoutTicks=100)
    public static void dustAndScrewdriver(GameTestHelper h) {
        var level = h.getLevel();
        var player = h.makeMockSurvivalPlayer();
        Plant boiler = machine(h,LP_BOILER,new BlockPos(8,1,5));
        BlockPos terminal = contact(h,boiler), wire = terminal.north(), source = wire.west(2);
        level.setBlockAndUpdate(source, Blocks.REDSTONE_BLOCK.defaultBlockState());
        // Make an elbow so that a bare straight piece cannot pass the connection check by accident.
        for (BlockPos pos : new BlockPos[]{wire.west(),wire}) {
            level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
            var hit = new BlockHitResult(pos.below().getCenter(), UP, pos.below(), false);
            var ctx = new BlockPlaceContext(level, player, MAIN_HAND, new ItemStack(Items.REDSTONE), hit);
            level.setBlockAndUpdate(pos, Blocks.REDSTONE_WIRE.getStateForPlacement(ctx));
        }
        feed(h,boiler);
        player.setItemInHand(MAIN_HAND, new ItemStack(ForgeRegistries.ITEMS.getValue(
            new ResourceLocation("immersiveengineering","screwdriver"))));
        var click = new BlockHitResult(terminal.getCenter(), NORTH, terminal, false);
        Runnable toggle = () -> h.assertTrue(level.getBlockState(terminal).use(level, player, MAIN_HAND, click).consumesAction(),
            "IE screwdriver ignored");
        h.runAfterDelay(20, () -> {
            var dust = level.getBlockState(wire);
            h.assertTrue(dust.is(Blocks.REDSTONE_WIRE) && dust.getValue(RedStoneWireBlock.POWER)>0
                && dust.getValue(RedStoneWireBlock.SOUTH)==RedstoneSide.SIDE, "unconnected dust");
            h.assertTrue(boiler.reading(1)==boiler.batch.amount() && boiler.reading(5)==0, "dust did not stop boiler");
            toggle.run();
            var inverted = boiler.saveWithoutMetadata();
            toggle.run();
            boiler.load(inverted);
        });
        h.runAfterDelay(40, () -> {
            h.assertTrue(boiler.reading(5)==boiler.batch.yieldAmount(), "inversion lost after reload");
            level.removeBlock(source, false);
            feed(h,boiler);
        });
        h.runAfterDelay(60, () -> {
            h.assertTrue(boiler.reading(1)==boiler.batch.amount() && boiler.reading(5)==boiler.batch.yieldAmount(), "inverted boiler ran without power");
            toggle.run();
        });
        h.runAfterDelay(80, () -> {
            h.assertTrue(boiler.reading(5)==2*boiler.batch.yieldAmount(), "normal polarity not restored");
            h.succeed();
        });
    }

    @GameTest(template="power_lab", timeoutTicks=60)
    public static void rotatedContacts(GameTestHelper h) {
        var level = h.getLevel();
        var plants = new java.util.ArrayList<Plant>();
        for (Direction face : new Direction[]{NORTH,EAST,SOUTH,WEST}) {
            Plant p = machine(h, SOLID_COMBUSTOR, new BlockPos(4+plants.size()*7,2,4), face);
            plants.add(p);
            level.setBlockAndUpdate(contact(h,p).below(),Blocks.REDSTONE_BLOCK.defaultBlockState());
            feed(h,p);
        }
        h.runAfterDelay(20, () -> {
            for (Plant p : plants) {
                h.assertTrue(p.reading(5)==100, "signal leaked through underside");
                level.setBlockAndUpdate(contact(h,p).relative(p.getBlockState().getValue(FACING)),Blocks.REDSTONE_BLOCK.defaultBlockState());
                feed(h,p);
            }
        });
        h.runAfterDelay(40, () -> {
            for (Plant p : plants) h.assertTrue(p.reading(1)==100 && p.reading(5)==100, "rotated input ignored");
            h.succeed();
        });
    }
}
