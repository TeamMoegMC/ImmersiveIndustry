package com.teammoeg.immersiveindustry.content.power;

import blusunrize.immersiveengineering.api.IEEnums.IOSideConfig;
import blusunrize.immersiveengineering.api.wires.*;
import blusunrize.immersiveengineering.common.blocks.generic.ConnectorBlock;
import blusunrize.immersiveengineering.common.blocks.metal.*;
import com.teammoeg.immersiveindustry.IIMain;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.registries.ForgeRegistries;

import static com.teammoeg.immersiveindustry.content.power.Power.*;
import static com.teammoeg.immersiveindustry.content.power.Power.Kind.*;
import static com.teammoeg.immersiveindustry.content.power.PowerGameTests.*;
import static net.minecraft.core.Direction.*;
import static net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING;
import static net.minecraftforge.fluids.capability.IFluidHandler.FluidAction.*;

@GameTestHolder(IIMain.MODID)
@PrefixGameTestTemplate(false)
public final class PlantNetworkTests {
    private static BlockState ie(String name) {
        return ForgeRegistries.BLOCKS.getValue(new ResourceLocation("immersiveengineering", name)).defaultBlockState();
    }

    private static void pump(GameTestHelper h, BlockPos source, Direction face) {
        var level = h.getLevel();
        var pos = source.relative(face);
        Direction outlet = face == UP ? NORTH : DOWN;
        var state = ie("fluid_pump");
        level.setBlockAndUpdate(pos, state);
        var pump = (FluidPumpBlockEntity)level.getBlockEntity(pos);
        pump.placeDummies(null, state);
        for (Direction side : Direction.values()) {
            if (side == UP) continue;
            IOSideConfig target = side == face.getOpposite() ? IOSideConfig.INPUT :
                side == outlet ? IOSideConfig.OUTPUT : IOSideConfig.NONE;
            for (int i=0; i<3 && pump.getSideConfig(side)!=target; i++) pump.toggleSide(side,null);
            h.assertTrue(pump.getSideConfig(side)==target,"Pump config " + side);
        }
        level.setBlockAndUpdate(pos.above(2), Blocks.REDSTONE_BLOCK.defaultBlockState());
    }

    private static void pipe(GameTestHelper h, BlockPos pos) {
        h.getLevel().setBlockAndUpdate(pos,ie("fluid_pipe"));
    }

    private static ConnectionPoint connector(GameTestHelper h, BlockPos pos) {
        h.getLevel().setBlockAndUpdate(pos, ie("connector_lv").setValue(ConnectorBlock.DEFAULT_FACING_PROP, DOWN));
        var be = h.getLevel().getBlockEntity(pos);
        h.assertTrue(be instanceof EnergyConnectorBlockEntity && be.getCapability(ForgeCapabilities.ENERGY, DOWN).isPresent(),
            "LV connector missing at "+pos);
        return new ConnectionPoint(pos,0);
    }

    private static void wire(GameTestHelper h, ConnectionPoint source, ConnectionPoint sink) {
        var network = GlobalWireNetwork.getNetwork(h.getLevel());
        network.addConnection(new Connection(WireType.COPPER,source,sink,network));
    }

    private static IFluidHandler fluid(GameTestHelper h, BlockPos pos, Direction face) {
        var tile = h.getLevel().getBlockEntity(pos);
        h.assertTrue(tile instanceof PlantTerminal.Contact, "missing terminal at "+pos);
        h.assertTrue(!tile.getCapability(ForgeCapabilities.FLUID_HANDLER, face.getOpposite()).isPresent(),
            "wrong face accepted at "+pos);
        var handler = tile.getCapability(ForgeCapabilities.FLUID_HANDLER, face).orElseThrow(IllegalStateException::new);
        h.assertTrue(handler.getTanks()==1, "terminal exposes multiple tanks at "+pos);
        return handler;
    }

    private static void checkRoot(GameTestHelper h, Plant plant) {
        for (Direction face : new Direction[]{null, UP, DOWN, NORTH, EAST, SOUTH, WEST}) {
            boolean water = plant.kind == COOLING_TOWER && face == NORTH;
            var fluid = plant.getCapability(ForgeCapabilities.FLUID_HANDLER, face);
            h.assertTrue(fluid.isPresent()==water
                    && !plant.getCapability(ForgeCapabilities.ENERGY, face).isPresent()
                    && !plant.getCapability(ForgeCapabilities.ITEM_HANDLER, face).isPresent(),
                "unexpected controller access " + plant.kind + " " + face);
            if (water) {
                var inlet = fluid.orElseThrow(IllegalStateException::new);
                h.assertTrue(inlet.getTanks()==1 && inlet.fill(new FluidStack(Fluids.WATER,25), EXECUTE)==25
                    && inlet.fill(new FluidStack(WARM.get(),300), EXECUTE)==0 && inlet.drain(25, EXECUTE).isEmpty(),
                    "natural tower controller must only accept make-up water");
            }
        }
    }

    @GameTest(template="power_lab")
    public static void onlyMarkedSockets(GameTestHelper h) {
        var world = h.getLevel();
        for (Kind kind : Kind.values()) {
            int i = kind.ordinal();
            var relative = new BlockPos(4+6*(i%5), 1, i<5 ? 1 : 5);
            var pos = h.absolutePos(relative);
            Plant p = machine(h, kind, relative);
            checkRoot(h, p);
            var shape = PlantStructure.of(kind);
            for (int n=shape.start; n<shape.end; n++) {
                if (!shape.contains(n)) continue;
                var socket = shape.socket(n);
                var tile = world.getBlockEntity(pos.offset(PlantStructure.offset(NORTH,n)));
                h.assertTrue((tile instanceof PlantTerminal.Contact)==(socket!=null), "wrong terminal " + kind + " " + n);
                if (socket==null) continue;
                for (Direction face : new Direction[]{null, UP, DOWN, NORTH, EAST, SOUTH, WEST}) {
                    boolean open = face == socket.outward(NORTH);
                    boolean power = false, items = false, fluids = false;
                    switch (socket.channel()) {
                        case POWER_IN, POWER_OUT -> power = open;
                        case SALT, FUEL -> items = open;
                        case INPUT, SECOND, OUTPUT, RETURN -> fluids = open;
                        case REDSTONE -> {}
                    }
                    h.assertTrue(tile.getCapability(ForgeCapabilities.ENERGY, face).isPresent()==power
                            && tile.getCapability(ForgeCapabilities.ITEM_HANDLER, face).isPresent()==items
                            && tile.getCapability(ForgeCapabilities.FLUID_HANDLER, face).isPresent()==fluids,
                        "wrong socket capability " + kind + " " + n + " " + face);
                }
            }
        }
        h.succeed();
    }

    @GameTest(template="power_lab", timeoutTicks=60)
    public static void towerClearance(GameTestHelper h) {
        var world = h.getLevel();
        var origin = new BlockPos(6,1,2);
        var corner = h.absolutePos(origin.offset(2,0,0));
        var waist = h.absolutePos(origin.offset(-2,3,2));
        world.setBlockAndUpdate(corner, Blocks.STONE.defaultBlockState());
        var natural = machine(h, COOLING_TOWER, origin);
        var fan = machine(h, ELECTRIC_COOLING_TOWER, new BlockPos(16,1,2));
        world.setBlockAndUpdate(waist, Blocks.STONE.defaultBlockState());
        var water = natural.getCapability(ForgeCapabilities.FLUID_HANDLER, NORTH).orElseThrow(IllegalStateException::new);
        h.runAfterDelay(15, () -> {
            h.assertTrue(world.getBlockEntity(natural.getBlockPos())==natural && !natural.isRemoved(),
                "exterior decoration dismantled the tower");
            world.setBlockAndUpdate(natural.getBlockPos().offset(0,3,2), Blocks.STONE.defaultBlockState());
            world.setBlockAndUpdate(fan.getBlockPos().offset(0,1,1), Blocks.STONE.defaultBlockState());
        });
        h.runAfterDelay(30, () -> {
            for (Plant tower : new Plant[]{natural,fan}) {
                var pos = tower.getBlockPos();
                h.assertTrue(tower.isRemoved() && world.getBlockState(pos).is(PlantAssembly.material(tower.kind,-1))
                        && !PlantAssembly.tryForm(world,pos,NORTH,h.makeMockSurvivalPlayer()),
                    "blocked tower remained formed or reassembled " + tower.kind);
            }
            h.assertTrue(water.fill(new FluidStack(Fluids.WATER,25),EXECUTE)==0, "stale make-up water capability");
            h.assertTrue(world.getBlockState(corner).is(Blocks.STONE) && world.getBlockState(waist).is(Blocks.STONE),
                "exterior blocks overwritten by disassembly");
            h.succeed();
        });
    }

    @GameTest(template="power_lab")
    public static void heatMachinesHaveNoElectricalContacts(GameTestHelper h) {
        int x = 4;
        for (Kind kind : new Kind[]{SOLID_COMBUSTOR, LIQUID_COMBUSTOR, GAS_COMBUSTOR, LP_BOILER, HP_BOILER}) {
            Plant plant = machine(h, kind, new BlockPos(x,2,3));
            x += 5;
            var root = plant.getBlockPos();
            var shape = PlantStructure.of(kind);
            h.assertTrue(plant.batch.energy()==0 && !plant.getCapability(ForgeCapabilities.ENERGY).isPresent(),
                "unexpected FE requirement or controller on " + kind);
            for (int i=shape.start; i<shape.end; i++) {
                if (!shape.contains(i)) continue;
                var tile = h.getLevel().getBlockEntity(root.offset(PlantStructure.offset(NORTH,i)));
                if (tile==null) continue;
                for (Direction face : Direction.values())
                    h.assertTrue(!tile.getCapability(ForgeCapabilities.ENERGY,face).isPresent(), "FE on " + kind + " part " + i);
            }
            if (plant.batch.isCombustor()) {
                var salt = h.getLevel().getBlockEntity(root.offset(-1,1,2));
                h.assertTrue(salt!=null && salt.getCapability(ForgeCapabilities.ITEM_HANDLER,SOUTH).isPresent(),
                    "missing rear salt input " + kind);
                if (kind==SOLID_COMBUSTOR) {
                    for (int col=0; col<3; col++) for (int row=0; row<3; row++) {
                        var hopper = h.getLevel().getBlockEntity(root.offset(-col,2,row));
                        h.assertTrue(hopper!=null && hopper.getCapability(ForgeCapabilities.ITEM_HANDLER,UP).isPresent(),
                            "missing hopper input " + col + "," + row);
                    }
                } else fluid(h,root.offset(-2,0,0),NORTH);
            }
        }
        h.succeed();
    }

    @GameTest(template="power_lab", timeoutTicks=2700)
    public static void idleBoilersKeepLiquidSalt(GameTestHelper h) {
        int finish = 25 + PlantBatch.idleTicks() + PlantBatch.freezeTicks();
        for (Kind kind : new Kind[]{LP_BOILER, HP_BOILER}) {
            var p = machine(h, kind, new BlockPos(kind==LP_BOILER ? 5 : 15, 1, 2));
            var root = p.getBlockPos();
            var front = root.west(2);
            h.assertTrue(h.getLevel().getBlockState(front).is(PART.get()) && h.getLevel().getBlockEntity(front)==null
                    && p.itemPorts().getSlots()==0 && new PlantMenu(0, h.makeMockSurvivalPlayer().getInventory(), p).slots.size()==36,
                "unexpected boiler item port or slot " + kind);
            fill(h, p, HOT.get(), p.batch.amount()+50);
            fill(h, p, Fluids.WATER, p.batch.cost());
            h.runAfterDelay(25, () -> {
                h.assertTrue(!p.running() && p.reading(7)==p.batch.returnAmount(), "missing initial salt return " + kind);
                p.load(p.saveWithoutMetadata());
            });
            h.runAfterDelay(finish, () -> {
                var returned = fluid(h, root.offset(-2,0,2), WEST).drain(PlantBatch.tankCapacity(), EXECUTE);
                h.assertTrue(returned.getFluid()==SALT.get() && returned.getAmount()==p.batch.returnAmount()
                        && p.reading(1)==50 && p.reading(5)==p.batch.yieldAmount() && p.reading(13)==0 && p.reading(14)==0,
                    "idle boiler lost hot salt, liquid return or steam " + kind);
            });
        }
        h.runAfterDelay(finish+1, h::succeed);
    }

    @GameTest(template="power_lab", timeoutTicks=60)
    public static void legacyBoilerRecovery(GameTestHelper h) {
        var level = h.getLevel();
        for (Kind kind : new Kind[]{LP_BOILER, HP_BOILER}) {
            var p = machine(h, kind, new BlockPos(kind==LP_BOILER ? 5 : 15, 1, 2));
            var root = p.getBlockPos();
            var front = root.west(2);
            var formed = level.getBlockState(root);
            // Recreate the former item terminal without dismantling the multiblock.
            level.setBlockAndUpdate(root, formed.setValue(PlantBlock.FORMED, false));
            level.setBlockAndUpdate(front, TERMINAL.get().defaultBlockState().setValue(FACING, NORTH).setValue(PlantPart.INDEX, 2));
            level.setBlockAndUpdate(root, formed);
            int capacity = PlantBatch.tankCapacity();
            int initial = kind==LP_BOILER ? 100 : capacity-50;
            var saved = p.saveWithoutMetadata();
            var frozen = new ItemStackHandler(1);
            frozen.setStackInSlot(0, new ItemStack(FROZEN_SALT.get(), 2));
            saved.put("frozen", frozen.serializeNBT());
            saved.putInt("frozenRemainder", 40);
            saved.putInt("idleSaltTicks", PlantBatch.freezeTicks()-1);
            saved.putBoolean("repeatFreeze", true);
            saved.put("tank3", new FluidStack(SALT.get(), initial).writeToNBT(new CompoundTag()));
            p.load(saved);
            int total = initial + 2*PlantBatch.saltMb() + 40;
            int first = Math.min(capacity, total);
            var outlet = fluid(h, root.offset(-2,0,2), WEST);
            h.runAfterDelay(15, () -> {
                h.assertTrue(level.getBlockEntity(root)==p && level.getBlockState(root)==formed
                        && level.getBlockState(front).is(PART.get()) && level.getBlockEntity(front)==null,
                    "legacy boiler terminal was not replaced in place " + kind);
                var upgraded = p.saveWithoutMetadata();
                h.assertTrue(!upgraded.contains("frozen") && !upgraded.contains("frozenRemainder")
                        && !upgraded.contains("idleSaltTicks") && !upgraded.contains("repeatFreeze")
                        && p.reading(13)==0 && p.reading(14)==0, "legacy freeze state survived " + kind);
                p.load(upgraded);
                h.assertTrue(outlet.drain(new FluidStack(SALT.get(), capacity), EXECUTE).getAmount()==first,
                    "legacy liquid return was lost " + kind);
            });
            h.runAfterDelay(30, () -> {
                p.load(p.saveWithoutMetadata());
                h.assertTrue(outlet.drain(new FluidStack(SALT.get(), capacity), EXECUTE).getAmount()==total-first,
                    "legacy overflow lost or duplicated on reload " + kind);
            });
        }
        h.runAfterDelay(31, h::succeed);
    }

    @GameTest(template="power_lab", timeoutTicks=180)
    public static void distributedSaltLoop(GameTestHelper h) {
        Plant burner = machine(h,LIQUID_COMBUSTOR,new BlockPos(5,2,3));
        Plant boiler = machine(h,LP_BOILER,new BlockPos(15,2,3));
        // Independent model coordinates: neither pump nor pipe touches a controller.
        pump(h,h.absolutePos(new BlockPos(5,2,5)),EAST);
        pump(h,h.absolutePos(new BlockPos(13,2,5)),WEST);
        for (int x=2; x<=16; x++) pipe(h,h.absolutePos(new BlockPos(x,1,5)));
        for (int y=1; y<=3; y++) pipe(h,h.absolutePos(new BlockPos(2,y,4)));
        for (int y=1; y<=2; y++) pipe(h,h.absolutePos(new BlockPos(16,y,4)));
        h.runAfterDelay(6, () -> {
            var cold = fluid(h,h.absolutePos(new BlockPos(3,3,4)),WEST);
            var fuel = fluid(h,h.absolutePos(new BlockPos(3,2,3)),NORTH);
            var water = fluid(h,h.absolutePos(new BlockPos(15,3,6)),EAST);
            var diesel = ForgeRegistries.FLUIDS.getValue(new ResourceLocation("immersiveengineering","biodiesel"));
            h.assertTrue(cold.fill(new FluidStack(diesel,90),EXECUTE)==0 && fuel.fill(new FluidStack(SALT.get(),100),SIMULATE)==0,
                "salt and fuel ports crossed");
            h.assertTrue(cold.fill(new FluidStack(SALT.get(),100),SIMULATE)==100 && burner.reading(1)==0,
                "simulated fill changed the reservoir");
            h.assertTrue(cold.fill(new FluidStack(SALT.get(),100),EXECUTE)==100 && cold.drain(100,EXECUTE).isEmpty()
                && fuel.fill(new FluidStack(diesel,90),EXECUTE)==90 && water.fill(new FluidStack(Fluids.WATER,50),EXECUTE)==50,
                "independent inputs failed");
        });
        h.runAfterDelay(120, () -> {
            var steam = fluid(h,h.absolutePos(new BlockPos(14,5,5)),UP);
            h.assertTrue(steam.fill(new FluidStack(Fluids.WATER,100),EXECUTE)==0
                && steam.drain(2400,SIMULATE).getAmount()==2400 && steam.drain(new FluidStack(LP.get(),2400),EXECUTE).getAmount()==2400,
                "steam output failed");
            h.assertTrue(burner.reading(1)==100 && burner.reading(3)==0 && burner.reading(5)==0
                && boiler.reading(1)==0 && boiler.reading(3)==0 && boiler.reading(5)==0 && boiler.reading(7)==0, "incomplete IE terminal loop");
            h.succeed();
        });
    }

    // Connect an inlet or pump to the common pipe at y=1, z=2. Top ports run over the front wall.
    private static void branch(GameTestHelper h, int x, int y, int z, boolean overhead) {
        for (int row=3; row<=z; row++) pipe(h,h.absolutePos(new BlockPos(x,overhead ? y : 1,row)));
        for (int layer=2; layer<=y; layer++) pipe(h,h.absolutePos(new BlockPos(x,layer,overhead ? 2 : z)));
    }

    private static void checkPipe(GameTestHelper h, BlockPos socket, Direction face) {
        var tile = h.getLevel().getBlockEntity(socket.relative(face));
        h.assertTrue(tile instanceof FluidPipeBlockEntity pipe && pipe.hasOutputConnection(face.getOpposite()),
            "IE pipe did not connect to " + socket + " " + face);
    }

    @GameTest(template="power_lab", timeoutTicks=260)
    public static void automaticFluidOutputs(GameTestHelper h) {
        int delay = 1;
        for (Kind kind : Kind.values()) for (var front : Direction.Plane.HORIZONTAL) {
            h.runAfterDelay(delay, () -> checkOutputs(h, kind, front));
            delay += 6;
        }
        h.runAfterDelay(delay, h::succeed);
    }

    private static void checkOutputs(GameTestHelper h, Kind kind, Direction front) {
        var level = h.getLevel();
        var plant = machine(h, kind, new BlockPos(14, 1, front == NORTH ? 3 : 6), front);
        var root = plant.getBlockPos();
        var layout = PlantStructure.of(kind);
        var saved = plant.saveWithoutMetadata();
        // No inputs: the machine must empty both reservoirs even when idle.
        var receivers = new java.util.ArrayList<BlockPos>();
        for (int i = layout.start; i < layout.end; i++) {
            var socket = layout.socket(i);
            if (socket == null) continue;
            boolean returned = socket.channel() == PlantStructure.Channel.RETURN;
            if (!returned && socket.channel() != PlantStructure.Channel.OUTPUT) continue;
            var material = returned ? plant.batch.returned() : plant.batch.product();
            saved.put(returned ? "tank3" : "tank2", new FluidStack(material, 100).writeToNBT(new CompoundTag()));
            var face = socket.outward(front);
            var pos = root.offset(PlantStructure.offset(front, i));
            var source = fluid(h, pos, face);
            var dest = pos.relative(face);
            receivers.add(dest);
            level.setBlockAndUpdate(dest, ie("fluid_placer"));
            var sink = (FluidPlacerBlockEntity)level.getBlockEntity(dest);
            var side = face.getOpposite();
            for (int n=0; n<3 && sink.getSideConfig(side)!=IOSideConfig.INPUT; n++) sink.toggleSide(side,null);
            sink.tank.setCapacity(37);
            boolean shared = kind == HP_TURBINE && !returned;
            int remaining = 100 - (shared ? 2 : 1) * 37;
            String label = kind + " " + front + " " + socket.channel() + " " + i;
            h.runAfterDelay(2, () -> {
                h.assertTrue(sink.tank.getFluid().getFluid()==material && sink.tank.getFluidAmount()==37
                    && source.drain(100, SIMULATE).getAmount()==remaining, "partial transfer " + label);
                sink.tank.drain(37, EXECUTE);
                sink.tank.fill(new FluidStack(Fluids.LAVA, 1), EXECUTE);
            });
            h.runAfterDelay(4, () -> {
                h.assertTrue(sink.tank.getFluidAmount()==1
                        && source.drain(100, shared ? SIMULATE : EXECUTE).getAmount()==remaining,
                    "rejected fluid lost or external drain blocked " + label);
            });
        }
        int expected = kind == HP_TURBINE ? 3 : plant.batch.returned()==null ? 1 : 2;
        h.assertTrue(receivers.size()==expected, "wrong output count " + kind);
        plant.load(saved);
        h.runAfterDelay(5, () -> {
            if (kind == HP_TURBINE) {
                h.assertTrue(level.getBlockState(root.offset(PlantStructure.offset(front, 28))).is(PART.get()),
                    "centre must be a plain casing " + front);
                var first = fluid(h, root.offset(PlantStructure.offset(front, 27)), front.getOpposite());
                var second = fluid(h, root.offset(PlantStructure.offset(front, 29)), front.getOpposite());
                h.assertTrue(second.drain(100, EXECUTE).getAmount()==26 && first.drain(100, SIMULATE).isEmpty(),
                    "exhaust outlets must share a single tank " + front);
            }
            for (var pos : receivers) level.removeBlock(pos, false);
            level.removeBlock(root, false);
            for (int i=layout.start; i<layout.end; i++) if (layout.contains(i))
                level.removeBlock(root.offset(PlantStructure.offset(front, i)), false);
        });
    }

    private static Plant legacyExhaust(GameTestHelper h, int x, boolean dual) {
        var level = h.getLevel();
        var plant = machine(h, HP_TURBINE, new BlockPos(x, 1, 2));
        var root = plant.getBlockPos();
        var formed = level.getBlockState(root);
        level.setBlockAndUpdate(root, formed.setValue(PlantBlock.FORMED, false));
        var casing = PART.get().defaultBlockState().setValue(FACING, NORTH);
        var terminal = TERMINAL.get().defaultBlockState().setValue(FACING, NORTH);
        level.setBlockAndUpdate(root.offset(0, 1, 4), casing.setValue(PlantPart.INDEX, 27));
        level.setBlockAndUpdate(root.offset(-1, 1, 4), terminal.setValue(PlantPart.INDEX, 28));
        if (!dual) level.setBlockAndUpdate(root.offset(-2, 1, 4), casing.setValue(PlantPart.INDEX, 29));
        level.setBlockAndUpdate(root, formed);
        var saved = plant.saveWithoutMetadata();
        saved.put("tank2", new FluidStack(LP.get(), 4680).writeToNBT(new CompoundTag()));
        plant.load(saved);
        return plant;
    }

    @GameTest(template="power_lab", timeoutTicks=60)
    public static void highPressureExhaust(GameTestHelper h) {
        var level = h.getLevel();
        var original = legacyExhaust(h, 6, false);
        var plant = legacyExhaust(h, 14, true);
        var first = plant.getBlockPos().offset(0, 1, 4);
        var second = first.west(2);
        h.runAfterDelay(12, () -> {
            for (var turbine : new Plant[]{original, plant}) {
                var root = turbine.getBlockPos();
                h.assertTrue(level.getBlockEntity(root)==turbine && level.getBlockState(root).getValue(PlantBlock.FORMED)
                        && turbine.reading(5)==4680, "legacy turbine lost its controller or stored steam");
                fluid(h, root.offset(0, 1, 4), SOUTH);
                fluid(h, root.offset(-2, 1, 4), SOUTH);
                h.assertTrue(level.getBlockState(root.offset(-1, 1, 4)).is(PART.get())
                        && level.getBlockEntity(root.offset(-1, 1, 4))==null, "former centre outlet is still active");
            }
            var dest = first.south(2);
            level.setBlockAndUpdate(dest, ie("fluid_placer"));
            var sink = (FluidPlacerBlockEntity)level.getBlockEntity(dest);
            for (int n=0; n<3 && sink.getSideConfig(NORTH)!=IOSideConfig.INPUT; n++) sink.toggleSide(NORTH,null);
            sink.tank.setCapacity(8000);
            pipe(h, first.south());
        });
        h.runAfterDelay(13, () -> {
            h.assertTrue(plant.reading(5)==3680, "one unpumped IE pipe should receive 1000 mB/t, left " + plant.reading(5));
            pipe(h, first.west().south());
            pipe(h, second.south());
        });
        h.runAfterDelay(14, () -> {
            h.assertTrue(plant.reading(5)==1680, "two unpumped IE pipes should receive 2000 mB/t, left " + plant.reading(5));
            h.assertTrue(!fluid(h, second, SOUTH).drain(2000, SIMULATE).hasTag(), "pressure leaked into the source");
        });
        h.runAfterDelay(15, () -> {
            var sink = (FluidPlacerBlockEntity)level.getBlockEntity(first.south(2));
            h.assertTrue(plant.reading(5)==0 && sink.tank.getFluidAmount()==4680
                    && sink.tank.getFluid().getFluid()==LP.get() && !sink.tank.getFluid().hasTag(),
                "last exhaust batch lost, duplicated or tagged in transit");
            h.succeed();
        });
    }

    @GameTest(template="power_lab", timeoutTicks=550)
    public static void realPipeAndWireLoop(GameTestHelper h) {
        pipeAndWireLoop(h, true);
    }

    @GameTest(template="power_lab", timeoutTicks=550)
    public static void pumplessPipeAndWireLoop(GameTestHelper h) {
        pipeAndWireLoop(h, false);
    }

    private static void outlet(GameTestHelper h, BlockPos socket, Direction face, boolean pumped) {
        if (pumped) pump(h, socket, face);
        else pipe(h, socket.relative(face));
    }

    private static void pipeAndWireLoop(GameTestHelper h, boolean pumped) {
        var level = h.getLevel();
        Plant burner = machine(h,LIQUID_COMBUSTOR,new BlockPos(4,2,3));
        Plant boiler = machine(h,HP_BOILER,new BlockPos(9,2,3));
        Plant hp = machine(h,HP_TURBINE,new BlockPos(14,2,3));
        Plant lp = machine(h,LP_TURBINE,new BlockPos(19,2,3));
        Plant tower = machine(h,ELECTRIC_COOLING_TOWER,new BlockPos(25,2,3));
        Plant[] machines = {burner,boiler,hp,lp,tower};
        for (int x=1;x<=27;x++) pipe(h,h.absolutePos(new BlockPos(x,1,2)));
        // Salt loop and water return. Steam leaves the top socket towards the front.
        outlet(h,burner.getBlockPos().south(2),EAST,pumped);
        outlet(h,boiler.getBlockPos().offset(-2,0,2),WEST,pumped);
        outlet(h,boiler.getBlockPos().offset(-1,3,2),UP,pumped);
        branch(h,1,3,4,false);
        branch(h,5,1,5,false);
        branch(h,6,1,5,false);
        branch(h,8,6,4,true);
        branch(h,10,2,4,false);
        branch(h,10,3,6,false);
        for (Plant turbine : new Plant[]{hp,lp}) {
            var root = turbine.getBlockPos();
            int x = turbine==hp ? 14 : 19;
            outlet(h,root.offset(-2,1,3),WEST,pumped);
            int exhaustX = turbine==hp ? 0 : -1;
            outlet(h,root.offset(exhaustX,1,4),SOUTH,pumped);
            branch(h,x-3,2,6,false);
            branch(h,x+exhaustX,2,8,false);
            branch(h,x-1,5,4,true);
            branch(h,x+1,3,6,false);
        }
        outlet(h,tower.getBlockPos().offset(-1,0,1),WEST,pumped);
        branch(h,23,1,4,false);
        branch(h,27,2,4,false);
        var destination = h.absolutePos(new BlockPos(9,4,1));
        level.setBlockAndUpdate(destination,ie("capacitor_lv"));
        var cap = (CapacitorBlockEntity)level.getBlockEntity(destination);
        for (int i=0;i<3 && cap.getSideConfig(UP)!=IOSideConfig.INPUT;i++) cap.toggleSide(UP,h.makeMockSurvivalPlayer());
        var hpOut = connector(h,hp.getBlockPos().offset(-1,3,3));
        var lpOut = connector(h,lp.getBlockPos().offset(0,3,3));
        var towerIn = connector(h,tower.getBlockPos().offset(0,3,1));
        var capIn = connector(h,destination.above());
        h.runAfterDelay(6, () -> {
            wire(h,hpOut,capIn);
            wire(h,lpOut,towerIn);
            checkPipe(h,burner.getBlockPos().offset(-2,1,1),WEST);
            checkPipe(h,boiler.getBlockPos().south(),EAST);
            checkPipe(h,boiler.getBlockPos().offset(0,1,3),EAST);
            checkPipe(h,tower.getBlockPos().offset(1,0,1),EAST);
            // Initial charge through the actual sockets. Both turbine inputs share the return pipe.
            var salt = fluid(h,burner.getBlockPos().offset(-2,1,1),WEST);
            var diesel = fluid(h,burner.getBlockPos().west(2),NORTH);
            var water = fluid(h,boiler.getBlockPos().offset(0,1,3),EAST);
            var fuel = ForgeRegistries.FLUIDS.getValue(new ResourceLocation("immersiveengineering","biodiesel"));
            h.assertTrue(salt.fill(new FluidStack(SALT.get(),300),EXECUTE)==300
                && diesel.fill(new FluidStack(fuel,630),EXECUTE)==630
                && water.fill(new FluidStack(Fluids.WATER,300),EXECUTE)==300, "initial fuel, water or salt rejected");
            for (Plant turbine : new Plant[]{hp,lp}) {
                checkPipe(h,turbine.getBlockPos().offset(-1,2,1),UP);
                checkPipe(h,turbine.getBlockPos().offset(0,1,3),EAST);
                var cooling = fluid(h,turbine.getBlockPos().offset(0,1,3),EAST);
                int charge = turbine==hp ? 250 : 500;
                h.assertTrue(cooling.fill(new FluidStack(COOL.get(),charge),EXECUTE)==charge,"coolant rejected");
            }
        });
        // Keep the LV circuit loaded without using it as the only sink for a 120,960 FE burst.
        // Account separately for the load on the other turbine outputs.
        int[] diverted = new int[2];
        h.onEachTick(() -> {
            diverted[0] += power(hp).extractEnergy(Math.max(0, power(hp).getEnergyStored()-3000), false);
            diverted[1] += power(lp).extractEnergy(Math.max(0, power(lp).getEnergyStored()-3000), false);
        });
        // Seven heating batches supply exactly five matched HP and LP turbine batches.
        h.runAfterDelay(300, () -> {
            int liquid = burner.reading(1);
            System.out.printf("II IE liquid return=%d mB fuel=%d mB%n", liquid, burner.reading(3));
            h.assertTrue(burner.reading(3)==0 && liquid==300, "incomplete liquid return before cooldown");
        });
        h.runAfterDelay(420, () -> {
            int received = cap.getCapability(ForgeCapabilities.ENERGY,UP).orElseThrow(IllegalStateException::new).getEnergyStored();
            int fan = power(tower).getEnergyStored();
            for (Plant p:machines)
                System.out.printf("II IE %s tanks=%d,%d,%d,%d FE=%d%n",p.kind,p.reading(1),p.reading(3),p.reading(5),p.reading(7),power(p).getEnergyStored());
            System.out.printf("II IE LV stored=%d tower=%d%n",received,fan);
            h.assertTrue(burner.reading(1)==300 && burner.reading(13)==0 && burner.salt.getStackInSlot(0).isEmpty(),
                "salt did not return before its idle timeout");
            h.assertTrue(boiler.reading(3)==300,"condensate did not return");
            h.assertTrue(hp.reading(3)+lp.reading(3)==750,"coolant did not return");
            for (Plant p : machines) {
                h.assertTrue(p.reading(5)==0 && p.reading(7)==0,"output blocked: "+p.kind);
                if (p!=burner) h.assertTrue(p.reading(1)==0,"unprocessed feed: "+p.kind);
            }
            int high = 5*hp.batch.energy()-diverted[0]-power(hp).getEnergyStored();
            int low = 5*lp.batch.energy()-diverted[1]-power(lp).getEnergyStored();
            h.assertTrue(received>0 && received>high*.9 && received<=high,"LV capacitor energy "+received);
            // A fan can run passively. Even at full speed 750 mB cannot cost more than 600 FE.
            h.assertTrue(fan>0 && fan+600>low*.9 && fan<=low,"LV cooling tower energy "+fan);
            h.succeed();
        });
    }
}
