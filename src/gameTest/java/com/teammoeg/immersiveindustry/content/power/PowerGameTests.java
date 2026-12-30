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
        // 21 heating batches consume 18,900 burn ticks, leaving 300 ticks from 12 coal.
        burner.itemPorts().insertItem(0, new ItemStack(Items.COAL, 12), false);
        fill(h, burner, SALT.get(), 300);
        fill(h, boiler, Fluids.WATER, 300);
        fill(h, lp, COOL.get(), 600);
        if (cascade) {
            fill(h, hp, COOL.get(), 150);
            power(tower).receiveEnergy(1440, false);
        }
        int batches = cascade ? 15 : 30;
        int[] totals = new int[7];
        h.onEachTick(() -> {
            totals[0] += pump(burner, Direction.NORTH, boiler, 2100 - totals[0]);
            totals[1] += pump(boiler, Direction.EAST, burner, 1800 - totals[1]);
            pump(boiler, Direction.NORTH, cascade ? hp : lp, 2400);
            if (cascade) {
                pump(hp, Direction.NORTH, lp, 1680);
                // Collect each pair together so that fan load is independent of the machines' tick phases.
                if (hp.reading(7)>=50 && lp.reading(7)>=100) {
                    pump(hp, Direction.EAST, tower, 50);
                    pump(lp, Direction.EAST, tower, 100);
                }
                totals[5] += power(hp).extractEnergy(Integer.MAX_VALUE, false);
                totals[3] += pump(tower, Direction.NORTH, hp, 150 - hp.reading(3));
            } else pump(lp, Direction.EAST, tower, 100);
            totals[2] += pump(lp, Direction.NORTH, boiler, 35);
            totals[4] += pump(tower, Direction.NORTH, lp, 600 - lp.reading(3));
            totals[6] += power(lp).extractEnergy(Integer.MAX_VALUE, false);
            if (totals[2] != batches*35 || totals[3]+totals[4] != batches*(cascade ? 150 : 100)) return;
            int low = totals[6], high = totals[5];
            int cooling = cascade ? 1440-power(tower).getEnergyStored() : 0;
            double base = IIConfig.SERVER.steamTurbineGenerator.get();
            h.assertTrue(low == batches*(int)(1680*base*3), "LP power " + low);
            h.assertTrue(high == (cascade ? batches*(int)(840*base*9) : 0), "HP power " + high);
            h.assertTrue(cooling == (cascade ? batches*96 : 0), "fan cost " + cooling);
            h.assertTrue(burner.fuel.getStackInSlot(0).isEmpty() && burner.reading(9)==300, "coal imbalance");
            h.assertTrue(totals[0]==2100 && totals[1]==1800 && boiler.reading(7)==300, "salt loss");
            h.assertTrue(boiler.reading(3)==300 && boiler.reading(5)==0 && lp.reading(1)==0, "water or steam loss");
            h.assertTrue(lp.reading(3)==600, "LP coolant loss");
            if (cascade) h.assertTrue(hp.reading(3)==150 && hp.reading(1)==0 && hp.reading(5)==0, "HP imbalance");
            System.out.printf("II circuit cascade=%s ticks=%d salt=2100 condensed=%d coolant=%d LP=%d HP=%d fan=%d net=%d%n",
                cascade,h.getTick(),totals[2],totals[3]+totals[4],low,high,cooling,low+high-cooling);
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
            // Enough for a heating batch, with less than a melting charge left over.
            burners[0].fuel.insertItem(0, new ItemStack(Items.STICK, 9), false);
            fill(h, burners[1], diesel, 98);
            fill(h, burners[2], gas, 148);
        });
        h.runAfterDelay(45, () -> {
            for (Plant p : burners) {
                h.assertTrue(!p.running() && p.reading(5)==100 && p.reading(1)==0
                    && p.salt.getStackInSlot(0).getCount()==1,
                    "insufficient melting fuel consumed or return not heated first "+p.kind);
            }
            h.assertTrue(burners[0].reading(9)==0 && burners[0].reading(16)==0
                && burners[1].reading(3)==8 && burners[2].reading(3)==13, "unexpected residual fuel");
            burners[0].fuel.insertItem(0, new ItemStack(Items.COAL), false);
            h.assertTrue(burners[0].reading(16)==0, "queued coal changed the current flame");
            fill(h, burners[1], diesel, 91);
            fill(h, burners[2], gas, 136);
        });
        // Each controller has its own ten-tick phase. Observe the intermediate batch on actual server ticks.
        var melted = EnumSet.noneOf(Kind.class);
        h.onEachTick(() -> {
            for (Plant p : burners) if (h.getTick()<90 && p.reading(12)==1) {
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
            h.assertTrue(burners[0].reading(9)==610, "solid fuel cost mismatch");
            h.assertTrue(burners[0].reading(16)==4, "wrong coal flame after stopping");
            var restored = new Plant(burners[0].getBlockPos(), burners[0].getBlockState());
            restored.load(burners[0].saveWithoutMetadata());
            h.assertTrue(restored.reading(16)==4, "lost fuel gauge on reload");
            // Two 13.5 mB charges must total exactly 27 mB, even across a save/load.
            var gasBurner = burners[2];
            var saved = gasBurner.saveWithoutMetadata();
            gasBurner.load(new Plant(gasBurner.getBlockPos(), gasBurner.getBlockState()).saveWithoutMetadata());
            gasBurner.load(saved);
            gasBurner.salt.insertItem(0, new ItemStack(salt), false);
            fill(h, gasBurner, gas, 13);
        });
        h.runAfterDelay(110, () -> {
            h.assertTrue(burners[2].reading(1)==100 && burners[2].reading(3)==0 && burners[2].reading(5)==200
                && burners[2].salt.getStackInSlot(0).isEmpty(), "fractional gas credit lost on reload");
            h.succeed();
        });
    }

    // Fast-forward through the uneventful part of the two-minute idle period via the saved timer.
    private static void nearFreeze(Plant p) {
        var saved = p.saveWithoutMetadata();
        saved.putInt("idleSaltTicks", PlantBatch.idleTicks()-100);
        p.load(saved);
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
            fill(h, p, p.batch.input(), p.kind==SOLID_COMBUSTOR ? 200 : p.kind==HP_BOILER ? 240 : p.kind==LP_BOILER ? 150 : 100);
        }
        Plant liquid = plants[1], lp = plants[3], hp = plants[4];
        fill(h, lp, Fluids.WATER, 50);
        fill(h, hp, Fluids.WATER, 35);
        h.assertTrue(PlantBatch.idleTicks()==2400 && PlantBatch.freezeTicks()==100, "unexpected default freeze timers");
        // Wait for both batches to finish: running boilers reset the idle timer.
        var sequence = h.startSequence();
        sequence.thenWaitUntil(() -> h.assertTrue(!lp.running() && !hp.running()
                && lp.reading(7)==100 && hp.reading(7)==140, "isolated boilers did not retain their salt returns"));
        sequence.thenExecute(() -> {
            for (Plant p : plants) nearFreeze(p);
        });
        int step = PlantBatch.freezeTicks();
        Plant solid = plants[0];
        sequence.thenExecuteAfter(80, () -> {
            h.assertTrue(solid.reading(15)>=98 && solid.reading(15)<100, "wrong initial cooling progress");
            for (Plant p : plants)
                h.assertTrue((p == solid ? p.salt : p.frozen).getStackInSlot(0).isEmpty() && p.reading(13)==0,
                    "froze too early "+p.kind);
        });
        sequence.thenExecuteAfter(45, () -> {
            h.assertTrue(solid.reading(15)>=20 && solid.reading(15)<=30, "wrong repeat cooling progress");
            for (Plant p : plants) {
                var stack = (p == solid ? p.salt : p.frozen).getStackInSlot(0);
                h.assertTrue(stack.is(FROZEN_SALT.get()) && stack.getCount()==1 && p.reading(13)==0,
                    "first freeze amount "+p.kind);
            }
            h.assertTrue(hp.reading(7)==40 && hp.reading(1)==100, "first freeze consumed hot salt");
            var items = liquid.itemPorts();
            var recovered = items.extractItem(0, 1, false);
            h.assertTrue(recovered.is(FROZEN_SALT.get()) && items.insertItem(0, recovered, false).isEmpty(),
                "cannot recycle frozen salt");
            fill(h, liquid, ForgeRegistries.FLUIDS.getValue(new ResourceLocation("immersiveengineering","biodiesel")), 99);
        });
        sequence.thenExecuteAfter(step, () -> {
            h.assertTrue(solid.salt.getStackInSlot(0).getCount()==2 && solid.reading(15)==0, "shared salt stacking");
            h.assertTrue(lp.reading(1)==50 && lp.reading(7)==0 && lp.reading(13)==0 && lp.frozen.getStackInSlot(0).getCount()==1,
                "LP hot salt froze");
            h.assertTrue(liquid.reading(5)==100 && liquid.reading(3)==0 && liquid.salt.getStackInSlot(0).isEmpty(),
                "failed to remelt and heat recovered salt");
        });
        sequence.thenExecuteAfter(step, () -> {
            h.assertTrue(hp.reading(1)==100 && hp.reading(7)==0 && hp.reading(13)==40 && hp.reading(5)==840
                && hp.frozen.getStackInSlot(0).getCount()==1, "boiler salt or steam imbalance");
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
            h.assertTrue(player.getMainHandItem().is(FROZEN_SALT.get()) && player.getMainHandItem().getCount()==1
                && hp.frozen.getStackInSlot(0).isEmpty(), "sneaking did not extract boiler salt");
        });
        sequence.thenSucceed();
    }

    @GameTest(template="power_lab", timeoutTicks=300)
    public static void sharedSaltBackpressure(GameTestHelper h) {
        Plant occupied = machine(h, SOLID_COMBUSTOR, 4), full = machine(h, SOLID_COMBUSTOR, 9);
        var dust = ForgeRegistries.ITEMS.getValue(new ResourceLocation("immersiveengineering", "dust_saltpeter"));
        Plant liquid = machine(h, LIQUID_COMBUSTOR, 14), gas = machine(h, GAS_COMBUSTOR, 19);
        Plant[] fullSlots = {full, liquid, gas};
        occupied.salt.setStackInSlot(0, new ItemStack(dust));
        for (Plant p : fullSlots) p.salt.setStackInSlot(0, new ItemStack(FROZEN_SALT.get(), 64));
        for (Plant p : new Plant[]{occupied, full, liquid, gas}) {
            fill(h, p, SALT.get(), PlantBatch.saltMb());
            nearFreeze(p);
        }
        h.runAfterDelay(110, () -> {
            for (Plant p : new Plant[]{occupied, full, liquid, gas}) {
                h.assertTrue(p.reading(1)==0 && p.reading(13)==100 && p.reading(15)==0, "blocked salt did not freeze");
                h.assertTrue(port(p, Direction.NORTH).fill(new FluidStack(SALT.get(), 100), EXECUTE)==0, "accepted excess salt");
            }
            h.assertTrue(occupied.salt.extractItem(0, 1, false).is(dust), "overwrote input salt");
            full.fuel.insertItem(0, new ItemStack(Items.STICK), false);
            fill(h, liquid, ForgeRegistries.FLUIDS.getValue(new ResourceLocation("immersiveengineering","biodiesel")), 9);
            fill(h, gas, ForgeRegistries.FLUIDS.getValue(new ResourceLocation("immersiveengineering","acetaldehyde")), 14);
        });
        h.runAfterDelay(130, () -> {
            var stack = occupied.salt.getStackInSlot(0);
            h.assertTrue(stack.is(FROZEN_SALT.get()) && stack.getCount()==1 && occupied.reading(13)==0, "shared refill failed");
            for (Plant p : fullSlots)
                h.assertTrue(p.reading(1)==100 && p.reading(3)==0 && p.reading(5)==0 && p.reading(9)==(p==full ? 10 : 0)
                    && p.reading(13)==0 && p.salt.getStackInSlot(0).getCount()==64,
                    "shared slot deadlock or double consumption "+p.kind);
            h.assertTrue(full.reading(16)==1, "unexpected residual heat gauge");
            h.succeed();
        });
    }

    @GameTest(template="power_lab", timeoutTicks=500)
    public static void frozenSaltBackpressure(GameTestHelper h) {
        Plant burner = machine(h, LIQUID_COMBUSTOR, 4), boiler = machine(h, HP_BOILER, 9);
        Plant heating = machine(h, LIQUID_COMBUSTOR, 14);
        Plant[] blocked = {burner, boiler};
        var diesel = ForgeRegistries.FLUIDS.getValue(new ResourceLocation("immersiveengineering", "biodiesel"));
        for (Plant p : new Plant[]{burner, boiler, heating}) {
            p.frozen.setStackInSlot(0, new ItemStack(FROZEN_SALT.get(), 64));
            fill(h, p, p.batch.input(), p == heating ? 200 : 280);
        }
        fill(h, boiler, Fluids.WATER, 70);
        h.runAfterDelay(35, () -> {
            h.assertTrue(boiler.reading(7)==280 && port(boiler, Direction.NORTH).drain(1680,EXECUTE).getAmount()==1680,
                "did not prepare boiler return");
            for (Plant p : new Plant[]{burner, boiler, heating}) nearFreeze(p);
        });
        // After one freeze, the remaining 100 mB may still be heated in place.
        h.runAfterDelay(150, () -> fill(h, heating, diesel, 90));
        h.runAfterDelay(350, () -> {
            h.assertTrue(heating.reading(13)==100 && heating.reading(5)==100, "blocked existing salt heating");
            for (Plant p : blocked) {
                var saved = p.saveWithoutMetadata();
                p.load(new Plant(p.getBlockPos(), p.getBlockState()).saveWithoutMetadata());
                p.load(saved);
                h.assertTrue(p.reading(1)==0 && p.reading(13)==280 && p.frozen.getStackInSlot(0).getCount()==64,
                    "lost frozen backlog on reload "+p.kind);
                var salt = new FluidStack(p.batch.input(), 100);
                var input = port(p, Direction.NORTH);
                h.assertTrue(input.fill(salt, IFluidHandler.FluidAction.SIMULATE)==0 && input.fill(salt, EXECUTE)==0,
                    "salt bypassed full output "+p.kind);
            }
            fill(h, burner, diesel, 8); // Just below the 9 mB melting charge.
            fill(h, boiler, Fluids.WATER, 35);
        });
        h.runAfterDelay(370, () -> {
            h.assertTrue(burner.reading(3)==8 && burner.reading(1)==0 && burner.salt.getStackInSlot(0).getCount()==64,
                "insufficient fuel consumed against backpressure");
            for (Plant p : blocked) p.frozen.extractItem(0, 3, false);
        });
        h.runAfterDelay(372, () -> {
            for (Plant p : blocked) {
                h.assertTrue(p.frozen.getStackInSlot(0).getCount()==63 && p.reading(13)==80, "failed to refill "+p.kind);
                fill(h, p, p.batch.input(), p.batch.amount());
            }
            fill(h, burner, diesel, 82);
        });
        h.runAfterDelay(395, () -> {
            for (Plant p : blocked)
                h.assertTrue(p.reading(1)==0 && p.reading(5)==p.batch.yieldAmount() && p.reading(13)==80
                    && p.frozen.getStackInSlot(0).getCount()==63, "salt imbalance after restart "+p.kind);
            h.assertTrue(boiler.reading(7)==140, "missing boiler return after restart");
            h.succeed();
        });
    }

    @GameTest(template="power_lab", timeoutTicks=170)
    public static void optionalWaterCooling(GameTestHelper h) {
        Plant natural = machine(h, COOLING_TOWER, 4), fan = machine(h, ELECTRIC_COOLING_TOWER, 12);
        Plant[] towers = {natural, fan};
        var enhanced = EnumSet.noneOf(Kind.class);
        for (Plant p : towers) {
            fill(h, p, WARM.get(), 450);
            fill(h, p, Fluids.WATER, 25);
        }
        power(fan).receiveEnergy(240, false);
        h.onEachTick(() -> {
            for (Plant p : towers) if (p.reading(17) != 0) {
                h.assertTrue(p.running() && h.getTick() < 22 && p.reading(3)==0, "stale water boost flag "+p.kind);
                enhanced.add(p.kind);
            }
        });
        h.runAfterDelay(22, () -> {
            for (Plant p : towers) {
                h.assertTrue(enhanced.contains(p.kind) && p.reading(1)==0 && p.reading(3)==0 && p.reading(5)==450
                    && power(p).getEnergyStored()==0 && p.reading(17)==0, "wet batch imbalance "+p.kind);
                fill(h, p, WARM.get(), 300);
                fill(h, p, Fluids.WATER, 24);
            }
            power(fan).receiveEnergy(240, false);
        });
        h.runAfterDelay(44, () -> {
            for (Plant p : towers) {
                h.assertTrue(p.reading(1)==0 && p.reading(3)==24 && p.reading(5)==750
                    && power(p).getEnergyStored()==0, "partial water did not fall back "+p.kind);
                // Allow a single dry batch in the output. The natural tower cannot fit a wet batch.
                var snapshot = p.saveWithoutMetadata();
                snapshot.put("tank2", new FluidStack(COOL.get(), 15700).writeToNBT(new CompoundTag()));
                p.load(snapshot);
                fill(h, p, WARM.get(), 450);
            }
            fill(h, natural, Fluids.WATER, 1);
            power(fan).receiveEnergy(240, false);
        });
        h.runAfterDelay(66, () -> {
            for (Plant p : towers) {
                h.assertTrue(p.reading(1)==150 && p.reading(3)==(p==natural ? 25 : 24) && p.reading(5)==16000
                    && power(p).getEnergyStored()==0, "output space did not fall back "+p.kind);
                fill(h, p, WARM.get(), 300);
            }
            fill(h, fan, Fluids.WATER, 1);
            power(fan).receiveEnergy(240, false);
        });
        h.runAfterDelay(88, () -> {
            for (Plant p : towers)
                h.assertTrue(!p.running() && p.reading(1)==450 && p.reading(3)==25
                    && p.reading(5)==16000 && power(p).getEnergyStored()==(p==natural ? 0 : 240),
                    "blocked tower consumed inputs "+p.kind);
            h.succeed();
        });
    }

    @GameTest(template="power_lab", timeoutTicks=100)
    public static void fanSpeedAndPassiveCooling(GameTestHelper h) {
        Plant dry = machine(h, ELECTRIC_COOLING_TOWER, 4);
        Plant wet = machine(h, ELECTRIC_COOLING_TOWER, 10);
        Plant auto = machine(h, ELECTRIC_COOLING_TOWER, 16);
        Plant limited = machine(h, ELECTRIC_COOLING_TOWER, 22);
        fill(h, dry, WARM.get(), 50);
        fill(h, wet, WARM.get(), 75);
        fill(h, wet, Fluids.WATER, 25);
        fill(h, auto, WARM.get(), 150);
        power(auto).receiveEnergy(240, false);
        fill(h, limited, WARM.get(), 300);
        power(limited).receiveEnergy(120, false);
        var seen = new java.util.HashSet<Plant>();
        h.onEachTick(() -> {
            for (Plant p : new Plant[]{dry, wet, auto, limited}) {
                if (!p.running() || !seen.add(p)) continue;
                if (p==dry) h.assertTrue(p.reading(5)==50 && p.reading(17)==0, "dry passive rate");
                if (p==wet) h.assertTrue(p.reading(5)==75 && p.reading(3)==0 && p.reading(17)==1, "wet passive rate");
                if (p==auto) h.assertTrue(p.reading(5)==150 && power(p).getEnergyStored()==144, "fan load scaling");
                if (p==limited) h.assertTrue(p.reading(5)==175 && power(p).getEnergyStored()==0, "half-power fan rate");
            }
            if (seen.size()==4) h.succeed();
        });
    }

    @GameTest(template="power_lab", timeoutTicks=70)
    public static void liquidHeatingValues(GameTestHelper h) {
        String[] names = {"biodiesel", "ethanol", "creosote"};
        int[] costs = {90, 180, 360};
        for (int i=0; i<names.length; ++i) {
            Plant p = machine(h, LIQUID_COMBUSTOR, 4+6*i);
            var fuel = ForgeRegistries.FLUIDS.getValue(new ResourceLocation("immersiveengineering", names[i]));
            fill(h, p, SALT.get(), 100);
            fill(h, p, fuel, costs[i]-1);
            h.runAfterDelay(20, () -> {
                h.assertTrue(p.reading(1)==100 && p.reading(5)==0, "accepted short fuel charge "+fuel);
                fill(h, p, fuel, 1);
            });
            h.runAfterDelay(40, () -> h.assertTrue(p.reading(1)==0 && p.reading(3)==0 && p.reading(5)==100,
                "wrong fuel cost "+fuel));
        }
        h.runAfterDelay(45, h::succeed);
    }

    @GameTest(template="power_lab", timeoutTicks=100)
    public static void fuelsAndInterlocks(GameTestHelper h) {
        Plant liquid = machine(h, LIQUID_COMBUSTOR, 4);
        Plant gas = machine(h, GAS_COMBUSTOR, 9);
        Plant lp = machine(h, LP_TURBINE, 14);
        Plant tower = machine(h, ELECTRIC_COOLING_TOWER, 20);
        Plant hp = machine(h, HP_TURBINE, 26);
        fill(h, liquid, SALT.get(), 100);
        fill(h, gas, SALT.get(), 100);
        fill(h, liquid, ForgeRegistries.FLUIDS.getValue(new ResourceLocation("immersiveengineering","biodiesel")),90);
        fill(h, gas, ForgeRegistries.FLUIDS.getValue(new ResourceLocation("immersiveengineering","acetaldehyde")),135);
        fill(h, lp, LP.get(), 1200);
        fill(h, lp, COOL.get(), 99);
        fill(h, hp, HP.get(), 840);
        var inlet = h.getLevel().getBlockEntity(tower.getBlockPos().offset(0,2,1))
            .getCapability(ForgeCapabilities.ENERGY, Direction.UP).orElseThrow(IllegalStateException::new);
        double base = IIConfig.SERVER.steamTurbineGenerator.get();
        h.runAfterDelay(20, () -> {
            for (Plant p : new Plant[]{liquid, gas}) {
                var hot = port(p,Direction.NORTH).drain(100,EXECUTE);
                h.assertTrue(hot.getAmount()==100 && hot.getFluid()==HOT.get() && p.reading(3)==0, "fuel failure "+p.kind);
            }
            h.assertTrue(power(lp).getEnergyStored()==(int)(1200*base*2) && lp.reading(1)==0 && lp.reading(3)==99
                && lp.reading(5)==25 && lp.reading(7)==0, "dry LP batch imbalance");
            h.assertTrue(power(hp).getEnergyStored()==0 && hp.reading(1)==840 && hp.reading(5)==0, "HP ran dry");
            fill(h, lp, COOL.get(), 1);
            fill(h, lp, LP.get(), 1680);
            fill(h, hp, COOL.get(), 50);
            h.getLevel().destroyBlock(tower.getBlockPos().above(), false);
            h.assertTrue(tower.isRemoved() && inlet.receiveEnergy(240, false)==0, "broken tower still accepts power");
        });
        h.runAfterDelay(40, () -> {
            h.assertTrue(power(lp).getEnergyStored()==(int)(1200*base*2)+(int)(1680*base*3)
                && lp.reading(5)==60 && lp.reading(7)==100 && lp.reading(3)==0, "failed LP cooled restart");
            h.assertTrue(power(hp).getEnergyStored()==(int)(840*base*9)
                && hp.reading(5)==1680 && hp.reading(7)==50, "failed HP cooled restart");
            h.assertTrue(inlet.receiveEnergy(240, false)==0, "stale tower contact revived");
            h.succeed();
        });
    }
}
