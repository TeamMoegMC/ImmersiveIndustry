package com.teammoeg.immersiveindustry.content.power;

import com.teammoeg.immersiveindustry.IIConfig;
import com.teammoeg.immersiveindustry.IIMain;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidUtil;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;
import static com.teammoeg.immersiveindustry.content.power.Power.*;
import static com.teammoeg.immersiveindustry.content.power.Power.Kind.*;
import static net.minecraftforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE;

@GameTestHolder(IIMain.MODID)
@PrefixGameTestTemplate(false)
public final class PowerGameTests {
    private static Plant machine(GameTestHelper h, Kind kind, int x) {
        return machine(h, kind, new BlockPos(x, 1, 2));
    }

    static Plant machine(GameTestHelper h, Kind kind, BlockPos relative) {
        return machine(h, kind, relative, Direction.NORTH);
    }

    static Plant machine(GameTestHelper h, Kind kind, BlockPos relative, Direction front) {
        var world = h.getLevel();
        BlockPos pos = h.absolutePos(relative);
        world.setBlockAndUpdate(pos, PlantAssembly.material(kind, -1).defaultBlockState());
        var shape = PlantStructure.of(kind);
        for (int i = shape.start; i < shape.end; i++) {
            if (shape.contains(i)) world.setBlockAndUpdate(pos.offset(PlantStructure.offset(front, i)),
                PlantAssembly.material(kind, i).defaultBlockState());
        }
        h.assertTrue(PlantAssembly.tryForm(world, pos, front, h.makeMockSurvivalPlayer())
            && world.getBlockEntity(pos) instanceof Plant plant && plant.kind==kind
            && world.getBlockState(pos).getValue(PlantBlock.FORMED), "formation failed: " + kind + " " + front);
        return (Plant)world.getBlockEntity(pos);
    }

    // Batch tests manipulate the internal reservoirs. PlantNetworkTests exercises the actual sided sockets.
    private static IFluidHandler port(Plant p, Direction face) { return p.port(face); }

    static IEnergyStorage power(Plant p) { return p.battery(); }

    static void fill(GameTestHelper h, Plant p, Fluid fluid, int volume) {
        h.assertTrue(port(p, Direction.NORTH).fill(new FluidStack(fluid, volume), EXECUTE) == volume,
            "rejected " + fluid + " at " + p.kind);
    }

    private static int pump(Plant src, Direction side, Plant dst, int limit) {
        if (limit <= 0) return 0;
        return FluidUtil.tryFluidTransfer(port(dst, Direction.NORTH), port(src, side), limit, true).getAmount();
    }

    @GameTest(template="power_lab", timeoutTicks=600)
    public static void lowPressureNatural(GameTestHelper h) { circuit(h, false); }

    @GameTest(template="power_lab", timeoutTicks=600)
    public static void cascadeElectric(GameTestHelper h) { circuit(h, true); }

    // Only the pipes are simulated. Fuel use, conversion, power and cooling run on real server ticks.
    private static void circuit(GameTestHelper h, boolean cascade) {
        Plant burner = machine(h, SOLID_COMBUSTOR, 4);
        Plant boiler = machine(h, cascade ? HP_BOILER : LP_BOILER, 9);
        Plant hp = cascade ? machine(h, HP_TURBINE, 14) : null;
        Plant lp = machine(h, LP_TURBINE, 19);
        Plant tower = machine(h, cascade ? ELECTRIC_COOLING_TOWER : COOLING_TOWER, 25);
        burner.itemPorts()
            .insertItem(0, new ItemStack(Items.COAL), false);
        fill(h, burner, SALT.get(), 300);
        fill(h, boiler, Fluids.WATER, 300);
        fill(h, lp, COOL.get(), 300);
        if (cascade) {
            fill(h, hp, COOL.get(), 150);
            power(tower).receiveEnergy(4800, false);
        }
        int steam = cascade ? 2000 : 3000;
        int[] totals = new int[5];
        h.onEachTick(() -> {
            totals[0] += pump(burner, Direction.NORTH, boiler, 3000 - totals[0]);
            totals[1] += pump(boiler, Direction.EAST, burner, 2700 - totals[1]);
            pump(boiler, Direction.NORTH, cascade ? hp : lp, 300);
            if (cascade) {
                pump(hp, Direction.NORTH, lp, 300);
                pump(hp, Direction.EAST, tower, 300);
            }
            totals[2] += pump(lp, Direction.NORTH, boiler, steam - totals[2]);
            pump(lp, Direction.EAST, tower, 300);
            if (cascade) totals[3] += pump(tower, Direction.NORTH, hp, 150 - port(hp, Direction.NORTH).getFluidInTank(1).getAmount());
            totals[4] += pump(tower, Direction.NORTH, lp, 300 - port(lp, Direction.NORTH).getFluidInTank(1).getAmount());
            if (totals[2] != steam || totals[3]+totals[4] != 3000) return;
            int low = power(lp).getEnergyStored(), high = cascade ? power(hp).getEnergyStored() : 0;
            int cooling = cascade ? 4800-power(tower).getEnergyStored() : 0;
            double base = IIConfig.SERVER.steamTurbineGenerator.get();
            h.assertTrue(low == steam/100 * (int)(100*base), "LP power " + low);
            h.assertTrue(high == (cascade ? 20*(int)(75*base) : 0), "HP power " + high);
            h.assertTrue(cooling == (cascade ? 4800 : 0), "fan cost " + cooling);
            h.assertTrue(totals[0]==3000 && totals[1]==2700 && port(boiler,Direction.EAST).getFluidInTank(2).getAmount()==300, "salt loss");
            h.assertTrue(port(boiler,Direction.NORTH).getFluidInTank(1).getAmount()==300, "water loss");
            h.assertTrue(port(lp,Direction.NORTH).getFluidInTank(1).getAmount()==300, "LP coolant loss");
            if (cascade) h.assertTrue(port(hp,Direction.NORTH).getFluidInTank(1).getAmount()==150, "HP coolant loss");
            System.out.printf("II circuit cascade=%s ticks=%d salt=3000 steam=%d coolant=3000 LP=%d HP=%d fan=%d net=%d%n",
                cascade,h.getTick(),steam,low,high,cooling,low+high-cooling);
            h.succeed();
        });
    }

    @GameTest(template="power_lab", timeoutTicks=120)
    public static void saltMelting(GameTestHelper h) {
        Plant[] burners = {machine(h, SOLID_COMBUSTOR, 4), machine(h, LIQUID_COMBUSTOR, 9),
            machine(h, GAS_COMBUSTOR, 14)};
        var salt = ForgeRegistries.ITEMS.getValue(new ResourceLocation("immersiveengineering", "dust_saltpeter"));
        h.assertTrue(salt != null, "missing IE saltpeter");
        for (Plant p : burners) {
            var items = p.itemPorts();
            int slot = p.kind == SOLID_COMBUSTOR ? 1 : 0;
            h.assertTrue(!items.insertItem(slot, new ItemStack(Items.COAL), true).isEmpty(), "salt slot accepts coal "+p.kind);
            h.assertTrue(items.insertItem(slot, new ItemStack(salt), false).isEmpty(), "rejected salt "+p.kind);
            var saved = p.saveWithoutMetadata();
            items.extractItem(slot, 1, false);
            p.load(saved);
            h.assertTrue(items.getStackInSlot(slot).is(salt), "lost salt on reload "+p.kind);
        }
        var diesel = ForgeRegistries.FLUIDS.getValue(new ResourceLocation("immersiveengineering", "biodiesel"));
        var gas = ForgeRegistries.FLUIDS.getValue(new ResourceLocation("immersiveengineering", "acetaldehyde"));
        h.runAfterDelay(20, () -> {
            for (Plant p : burners) {
                h.assertTrue(p.salt.getStackInSlot(0).getCount()==1 && p.reading(1)==0 && p.reading(5)==0
                    && !p.running(), "processed without fuel "+p.kind);
                fill(h, p, SALT.get(), 100);
            }
            // Two heating charges: one heats the return, one cannot melt the solid salt.
            burners[0].itemPorts()
                .insertItem(0, new ItemStack(Items.STICK), false);
            fill(h, burners[1], diesel, 20);
            fill(h, burners[2], gas, 30);
        });
        h.runAfterDelay(45, () -> {
            for (Plant p : burners) {
                h.assertTrue(!p.running() && p.reading(5)==100 && p.reading(1)==0
                    && p.salt.getStackInSlot(0).getCount()==1 && p.reading(3)==p.batch.cost(),
                    "insufficient melting fuel consumed or return not heated first "+p.kind);
            }
            h.assertTrue(burners[0].reading(9)==50 && burners[0].reading(16)==6, "expected half a stick of heat");
            burners[0].fuel.insertItem(0, new ItemStack(Items.COAL), false);
            h.assertTrue(burners[0].reading(16)==6, "queued coal changed the current flame");
            fill(h, burners[1], diesel, 20);
            fill(h, burners[2], gas, 30);
        });
        // Each controller has its own ten-tick phase. Observe the intermediate batch on actual server ticks.
        var melted = EnumSet.noneOf(Kind.class);
        h.onEachTick(() -> {
            for (Plant p : burners) if (p.reading(12)==1) {
                var input = port(p, Direction.NORTH).getFluidInTank(0);
                h.assertTrue(p.running() && p.salt.getStackInSlot(0).isEmpty() && input.getFluid()==SALT.get()
                    && input.getAmount()==100 && p.reading(5)==100, "wrong melting order or amount "+p.kind);
                melted.add(p.kind);
            }
        });
        h.runAfterDelay(90, () -> {
            for (Plant p : burners) {
                var hot = port(p, Direction.NORTH).getFluidInTank(2);
                h.assertTrue(melted.contains(p.kind) && !p.running() && p.reading(1)==0 && p.reading(3)==0
                    && hot.getFluid()==HOT.get() && hot.getAmount()==200, "salt or fuel imbalance "+p.kind);
            }
            int supplied = Plant.burn(new ItemStack(Items.STICK)) + Plant.burn(new ItemStack(Items.COAL));
            h.assertTrue(burners[0].reading(9)==supplied-200, "solid fuel cost mismatch");
            h.assertTrue(burners[0].reading(16)==11, "wrong coal flame after stopping");
            var restored = new Plant(burners[0].getBlockPos(), burners[0].getBlockState());
            restored.load(burners[0].saveWithoutMetadata());
            h.assertTrue(restored.reading(16)==11, "lost fuel gauge on reload");
            h.succeed();
        });
    }

    @GameTest(template="power_lab", timeoutTicks=400)
    public static void idleSaltFreezing(GameTestHelper h) {
        Plant[] plants = {machine(h, SOLID_COMBUSTOR, 4), machine(h, LIQUID_COMBUSTOR, 9),
            machine(h, GAS_COMBUSTOR, 14), machine(h, LP_BOILER, 19), machine(h, HP_BOILER, 25)};
        for (Plant p : plants) {
            var items = p.itemPorts();
            int out = p.kind == SOLID_COMBUSTOR ? 1 : 0;
            boolean shared = p.batch.isCombustor();
            h.assertTrue((p.frozen == p.salt) == shared, "wrong salt recovery target "+p.kind);
            var menu = new PlantMenu(0, h.makeMockSurvivalPlayer().getInventory(), p);
            int inputs = shared ? out + 1 : 0;
            h.assertTrue(menu.slots.size()==36+inputs, "unexpected machine slot "+p.kind);
            h.assertTrue(items.getSlots()==out+1 && items.insertItem(out, new ItemStack(FROZEN_SALT.get()), true).isEmpty()==shared,
                "invalid frozen salt slot "+p.kind);
            fill(h, p, p.batch.input(), p.kind==SOLID_COMBUSTOR ? 200 : p.kind==HP_BOILER ? 250 : p.kind==LP_BOILER ? 150 : 100);
        }
        Plant liquid = plants[1], lp = plants[3], hp = plants[4];
        fill(h, hp, Fluids.WATER, 100); // Leaves 150 mB return and 100 mB hot salt in separate tanks.
        int idle = PlantBatch.IDLE_TICKS, step = PlantBatch.FREEZE_TICKS;
        Plant solid = plants[0];
        h.runAfterDelay(idle-20, () -> {
            h.assertTrue(solid.reading(15)>=85 && solid.reading(15)<=95, "wrong initial cooling progress");
            for (Plant p : plants)
                h.assertTrue((p == solid ? p.salt : p.frozen).getStackInSlot(0).isEmpty() && p.reading(13)==0,
                    "froze too early "+p.kind);
        });
        h.runAfterDelay(idle+25, () -> {
            h.assertTrue(solid.reading(15)>=50 && solid.reading(15)<=75, "wrong repeat cooling progress");
            for (Plant p : plants) {
                var stack = (p == solid ? p.salt : p.frozen).getStackInSlot(0);
                h.assertTrue(stack.is(FROZEN_SALT.get()) && stack.getCount()==1 && p.reading(13)==0,
                    "first freeze amount "+p.kind);
            }
            h.assertTrue(hp.reading(7)==50 && hp.reading(1)==100, "hot salt froze before return");
            var items = liquid.itemPorts();
            var recovered = items.extractItem(0, 1, false);
            h.assertTrue(recovered.is(FROZEN_SALT.get()) && items.insertItem(0, recovered, false).isEmpty(),
                "cannot recycle frozen salt");
            fill(h, liquid, ForgeRegistries.FLUIDS.getValue(new ResourceLocation("immersiveengineering","biodiesel")), 30);
        });
        h.runAfterDelay(idle+step+25, () -> {
            h.assertTrue(solid.salt.getStackInSlot(0).getCount()==2 && solid.reading(15)==0, "shared salt stacking");
            h.assertTrue(lp.reading(1)==0 && lp.reading(13)==50 && lp.frozen.getStackInSlot(0).getCount()==1,
                "lost partial salt on freeze");
            h.assertTrue(liquid.reading(5)==100 && liquid.reading(3)==0 && liquid.salt.getStackInSlot(0).isEmpty(),
                "failed to remelt and heat recovered salt");
        });
        h.runAfterDelay(idle+3*step+25, () -> {
            h.assertTrue(hp.reading(1)==0 && hp.reading(7)==0 && hp.reading(13)==50 && hp.reading(5)==100
                && hp.frozen.getStackInSlot(0).getCount()==2, "boiler salt or steam imbalance");
            h.assertTrue(liquid.reading(5)==100 && liquid.frozen.getStackInSlot(0).isEmpty(),
                "restart did not reset idle timer");
            var out = h.getLevel().getBlockEntity(lp.getBlockPos().west(2))
                .getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.NORTH).orElseThrow(IllegalStateException::new);
            h.assertTrue(out.extractItem(0, 1, false).is(FROZEN_SALT.get()) && lp.frozen.getStackInSlot(0).isEmpty(),
                "could not extract boiler salt via automation");
            var player = h.makeMockSurvivalPlayer();
            player.setShiftKeyDown(true);
            var recovery = hp.getBlockPos().west(2);
            var hit = new BlockHitResult(recovery.getCenter(), Direction.NORTH, recovery, false);
            h.getLevel().getBlockState(recovery).use(h.getLevel(), player, InteractionHand.MAIN_HAND, hit);
            h.assertTrue(player.getMainHandItem().is(FROZEN_SALT.get()) && player.getMainHandItem().getCount()==2
                && hp.frozen.getStackInSlot(0).isEmpty(), "sneaking did not extract boiler salt");
            h.succeed();
        });
    }

    @GameTest(template="power_lab", timeoutTicks=300)
    public static void sharedSaltBackpressure(GameTestHelper h) {
        Plant occupied = machine(h, SOLID_COMBUSTOR, 4), full = machine(h, SOLID_COMBUSTOR, 9);
        var dust = ForgeRegistries.ITEMS.getValue(new ResourceLocation("immersiveengineering", "dust_saltpeter"));
        Plant liquid = machine(h, LIQUID_COMBUSTOR, 14), gas = machine(h, GAS_COMBUSTOR, 19);
        Plant[] fullSlots = {full, liquid, gas};
        occupied.salt.setStackInSlot(0, new ItemStack(dust));
        for (Plant p : fullSlots) p.salt.setStackInSlot(0, new ItemStack(FROZEN_SALT.get(), 64));
        for (Plant p : new Plant[]{occupied, full, liquid, gas}) fill(h, p, SALT.get(), PlantBatch.SALT_MB);
        h.runAfterDelay(PlantBatch.IDLE_TICKS + 5, () -> {
            for (Plant p : new Plant[]{occupied, full, liquid, gas}) {
                h.assertTrue(p.reading(1)==0 && p.reading(13)==100 && p.reading(15)==0, "blocked salt did not freeze");
                h.assertTrue(port(p, Direction.NORTH).fill(new FluidStack(SALT.get(), 100), EXECUTE)==0, "accepted excess salt");
            }
            h.assertTrue(occupied.salt.extractItem(0, 1, false).is(dust), "overwrote input salt");
            full.fuel.insertItem(0, new ItemStack(Items.STICK), false);
            fill(h, liquid, ForgeRegistries.FLUIDS.getValue(new ResourceLocation("immersiveengineering","biodiesel")), 20);
            fill(h, gas, ForgeRegistries.FLUIDS.getValue(new ResourceLocation("immersiveengineering","acetaldehyde")), 30);
        });
        h.runAfterDelay(PlantBatch.IDLE_TICKS + 25, () -> {
            var stack = occupied.salt.getStackInSlot(0);
            h.assertTrue(stack.is(FROZEN_SALT.get()) && stack.getCount()==1 && occupied.reading(13)==0, "shared refill failed");
            for (Plant p : fullSlots)
                h.assertTrue(p.reading(1)==100 && p.reading(3)==0 && p.reading(5)==0 && p.reading(9)==0
                    && p.reading(13)==0 && p.salt.getStackInSlot(0).getCount()==64,
                    "shared slot deadlock or double consumption "+p.kind);
            h.assertTrue(full.reading(16)==0, "spent fuel still lights the gauge");
            h.succeed();
        });
    }

    @GameTest(template="power_lab", timeoutTicks=400)
    public static void frozenSaltBackpressure(GameTestHelper h) {
        Plant burner = machine(h, LIQUID_COMBUSTOR, 4), boiler = machine(h, LP_BOILER, 9);
        Plant heating = machine(h, LIQUID_COMBUSTOR, 14);
        Plant[] blocked = {burner, boiler};
        var diesel = ForgeRegistries.FLUIDS.getValue(new ResourceLocation("immersiveengineering", "biodiesel"));
        for (Plant p : new Plant[]{burner, boiler, heating}) {
            p.frozen.setStackInSlot(0, new ItemStack(FROZEN_SALT.get(), 64));
            fill(h, p, p.batch.input(), p == heating ? 200 : 250);
        }
        // After one freeze, the remaining 100 mB may still be heated in place.
        h.runAfterDelay(215, () -> fill(h, heating, diesel, 10));
        h.runAfterDelay(300, () -> {
            h.assertTrue(heating.reading(13)==100 && heating.reading(5)==100, "blocked existing salt heating");
            for (Plant p : blocked) {
                var saved = p.saveWithoutMetadata();
                p.load(new Plant(p.getBlockPos(), p.getBlockState()).saveWithoutMetadata());
                p.load(saved);
                h.assertTrue(p.reading(1)==0 && p.reading(13)==250 && p.frozen.getStackInSlot(0).getCount()==64,
                    "lost frozen backlog on reload "+p.kind);
                var salt = new FluidStack(p.batch.input(), 100);
                var input = port(p, Direction.NORTH);
                h.assertTrue(input.fill(salt, IFluidHandler.FluidAction.SIMULATE)==0 && input.fill(salt, EXECUTE)==0,
                    "salt bypassed full output "+p.kind);
            }
            fill(h, burner, diesel, 10); // Enough to heat a return, too little to melt the full slot.
            fill(h, boiler, Fluids.WATER, 100);
        });
        h.runAfterDelay(320, () -> {
            h.assertTrue(burner.reading(3)==10 && burner.reading(1)==0 && burner.salt.getStackInSlot(0).getCount()==64,
                "insufficient fuel consumed against backpressure");
            for (Plant p : blocked) p.frozen.extractItem(0, 3, false);
        });
        h.runAfterDelay(322, () -> {
            for (Plant p : blocked) {
                h.assertTrue(p.frozen.getStackInSlot(0).getCount()==63 && p.reading(13)==50, "failed to refill "+p.kind);
                fill(h, p, p.batch.input(), 100);
            }
        });
        h.runAfterDelay(345, () -> {
            for (Plant p : blocked)
                h.assertTrue(p.reading(1)==0 && p.reading(5)==100 && p.reading(13)==50
                    && p.frozen.getStackInSlot(0).getCount()==63, "salt imbalance after restart "+p.kind);
            h.assertTrue(boiler.reading(7)==100, "missing boiler return after restart");
            h.succeed();
        });
    }

    @GameTest(template="power_lab", timeoutTicks=170)
    public static void optionalWaterCooling(GameTestHelper h) {
        Plant natural = machine(h, COOLING_TOWER, 4), fan = machine(h, ELECTRIC_COOLING_TOWER, 12);
        Plant[] towers = {natural, fan};
        var enhanced = EnumSet.noneOf(Kind.class);
        for (Plant p : towers) {
            int base = p == natural ? 300 : 150;
            fill(h, p, WARM.get(), base * 3 / 2);
            fill(h, p, Fluids.WATER, 25);
        }
        h.onEachTick(() -> {
            for (Plant p : towers) if (p.reading(17) != 0) {
                h.assertTrue(p.running() && h.getTick() < 44 && p.reading(3)==0, "stale water boost flag "+p.kind);
                enhanced.add(p.kind);
            }
        });
        h.runAfterDelay(22, () -> {
            h.assertTrue(fan.reading(1)==225 && fan.reading(3)==25 && fan.reading(5)==0,
                "unpowered fan consumed coolant or water");
            power(fan).receiveEnergy(240, false);
        });
        h.runAfterDelay(44, () -> {
            for (Plant p : towers) {
                int wet = p == natural ? 450 : 225;
                h.assertTrue(enhanced.contains(p.kind) && p.reading(1)==0 && p.reading(3)==0 && p.reading(5)==wet
                    && p.reading(8)==0 && p.reading(17)==0, "wet batch imbalance "+p.kind);
                fill(h, p, WARM.get(), wet);
                fill(h, p, Fluids.WATER, 24);
            }
            power(fan).receiveEnergy(240, false);
        });
        h.runAfterDelay(66, () -> {
            for (Plant p : towers) {
                int base = p == natural ? 300 : 150;
                h.assertTrue(p.reading(1)==base/2 && p.reading(3)==24 && p.reading(5)==base*5/2
                    && p.reading(8)==0, "partial water did not fall back "+p.kind);
                fill(h, p, Fluids.WATER, 1);
                fill(h, p, WARM.get(), base/2);
            }
            power(fan).receiveEnergy(240, false);
        });
        h.runAfterDelay(88, () -> {
            for (Plant p : towers) {
                int base = p == natural ? 300 : 150;
                h.assertTrue(p.reading(1)==0 && p.reading(3)==25 && p.reading(5)==base*7/2
                    && p.reading(8)==0, "insufficient warm coolant wasted water "+p.kind);
                // Set up exactly one dry batch of room in the output tank.
                var snapshot = p.saveWithoutMetadata();
                snapshot.put("tank2", new FluidStack(COOL.get(), 16000-base).writeToNBT(new CompoundTag()));
                p.load(snapshot);
                fill(h, p, WARM.get(), base*3/2);
            }
            power(fan).receiveEnergy(240, false);
        });
        h.runAfterDelay(110, () -> {
            for (Plant p : towers) {
                int base = p == natural ? 300 : 150;
                h.assertTrue(p.reading(1)==base/2 && p.reading(3)==25 && p.reading(5)==16000
                    && p.reading(8)==0, "output space did not fall back "+p.kind);
                fill(h, p, WARM.get(), base);
            }
            power(fan).receiveEnergy(240, false);
        });
        h.runAfterDelay(132, () -> {
            for (Plant p : towers)
                h.assertTrue(!p.running() && p.reading(1)==(p==natural ? 450 : 225) && p.reading(3)==25
                    && p.reading(5)==16000 && p.reading(8)==(p==natural ? 0 : 240), "blocked tower consumed inputs "+p.kind);
            h.succeed();
        });
    }

    @GameTest(template="power_lab", timeoutTicks=100)
    public static void fuelsAndInterlocks(GameTestHelper h) {
        Plant liquid = machine(h, LIQUID_COMBUSTOR, 4);
        Plant gas = machine(h, GAS_COMBUSTOR, 9);
        Plant lp = machine(h, LP_TURBINE, 14);
        Plant tower = machine(h, ELECTRIC_COOLING_TOWER, 20);
        fill(h, liquid, SALT.get(), 100);
        fill(h, gas, SALT.get(), 100);
        fill(h, liquid, ForgeRegistries.FLUIDS.getValue(new ResourceLocation("immersiveengineering","biodiesel")),10);
        fill(h, gas, ForgeRegistries.FLUIDS.getValue(new ResourceLocation("immersiveengineering","acetaldehyde")),15);
        fill(h, lp, LP.get(), 100);
        fill(h, tower, WARM.get(), 150);
        var inlet = h.getLevel().getBlockEntity(tower.getBlockPos().offset(0,2,1))
            .getCapability(ForgeCapabilities.ENERGY, Direction.UP).orElseThrow(IllegalStateException::new);
        h.runAfterDelay(20, () -> {
            for (Plant p : new Plant[]{liquid, gas}) {
                var hot = port(p,Direction.NORTH).drain(100,EXECUTE);
                h.assertTrue(hot.getAmount()==100 && hot.getFluid()==HOT.get(), "fuel failure "+p.kind);
            }
            h.assertTrue(power(lp).getEnergyStored()==0 && port(lp,Direction.NORTH).getFluidInTank(0).getAmount()==100, "ran dry");
            h.assertTrue(port(tower,Direction.NORTH).getFluidInTank(0).getAmount()==150,"fan ran without energy");
            fill(h, lp, COOL.get(), 100);
            h.getLevel().destroyBlock(tower.getBlockPos().above(), false);
            h.assertTrue(tower.isRemoved() && inlet.receiveEnergy(240, false)==0, "broken tower still accepts power");
        });
        h.runAfterDelay(40, () -> {
            h.assertTrue(power(lp).getEnergyStored()==lp.batch.energy(),"failed restart");
            h.assertTrue(inlet.receiveEnergy(240, false)==0, "stale tower contact revived");
            h.succeed();
        });
    }
}
