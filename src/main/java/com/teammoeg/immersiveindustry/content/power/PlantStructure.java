package com.teammoeg.immersiveindustry.content.power;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import static net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING;
import static net.minecraft.core.Direction.*;
import static com.teammoeg.immersiveindustry.content.power.PlantStructure.Channel.*;

/** Coordinates start at the front left foot, seen from the operating side. */
enum PlantStructure {
    SOLID_BURNER(3, 3, combustorPorts(true)),
    FLUID_BURNER(3, 3, combustorPorts(false)),
    BOILER(4, 4, new Socket(3, EAST, INPUT), new Socket(8, WEST, RETURN),
        new Socket(24, EAST, SECOND), new Socket(52, UP, OUTPUT)),
    LOW_TURBINE(5, 3, turbinePorts(false)),
    HIGH_TURBINE(5, 3, turbinePorts(true)),
    // The natural tower's front water inlet is on the controller itself (82).
    NATURAL(TowerLayout.NATURAL, 60, new Socket(70, EAST, INPUT), new Socket(74, WEST, OUTPUT)),
    ELECTRIC(TowerLayout.ELECTRIC, 235, new Socket(238, EAST, INPUT), new Socket(240, WEST, OUTPUT),
        new Socket(241, NORTH, SECOND), new Socket(257, UP, POWER_IN));

    private static Socket[] combustorPorts(boolean solid) {
        var ports = new java.util.ArrayList<Socket>();
        ports.add(new Socket(22, SOUTH, SALT));
        ports.add(new Socket(20, WEST, INPUT));
        ports.add(new Socket(6, EAST, OUTPUT));
        if (solid) {
            // The whole 3x3 hopper shares one fuel inventory.
            for (int i = 30; i <= 38; i++) ports.add(new Socket(i, UP, FUEL));
        } else {
            ports.add(new Socket(2, NORTH, SECOND));
        }
        return ports.toArray(Socket[]::new);
    }

    private static final int OLD_BOILER_SALT_OUTLET = 2;
    // Positions as seen from behind the turbine.
    private static final int REAR_RIGHT = 27, REAR_CENTER = 28, REAR_LEFT = 29;

    private static Socket[] turbinePorts(boolean high) {
        var ports = new java.util.ArrayList<Socket>();
        ports.add(new Socket(34, UP, INPUT));
        ports.add(new Socket(24, EAST, SECOND));
        ports.add(new Socket(26, WEST, RETURN));
        if (high) {
            ports.add(new Socket(REAR_RIGHT, SOUTH, OUTPUT));
            ports.add(new Socket(REAR_LEFT, SOUTH, OUTPUT));
        } else ports.add(new Socket(REAR_CENTER, SOUTH, OUTPUT));
        ports.add(new Socket(39, UP, POWER_OUT));
        if (high) ports.add(new Socket(40, UP, POWER_OUT));
        ports.add(new Socket(41, UP, POWER_OUT));
        return ports.toArray(Socket[]::new);
    }

    enum Channel { SALT, FUEL, INPUT, SECOND, OUTPUT, RETURN, POWER_OUT, POWER_IN, REDSTONE }

    // Faces in the model with its controller pointing north.
    record Socket(int index, Direction face, Channel channel) {
        Direction outward(Direction front) {
            return switch (face) {
                case NORTH -> front;
                case SOUTH -> front.getOpposite();
                case EAST -> front.getClockWise();
                case WEST -> front.getCounterClockWise();
                default -> face;
            };
        }
    }

    final int depth, height, start, end;
    final TowerLayout tower;
    final Socket redstone;
    private final Socket[] sockets;

    int width() { return tower == null ? 3 : depth; }

    PlantStructure(int depth, int height, Socket... ports) {
        this(null, 1, depth, height, ports);
    }

    PlantStructure(TowerLayout tower, int start, Socket... ports) {
        this(tower, start, tower.radius * 2 + 1, tower.layers.length, ports);
    }

    PlantStructure(TowerLayout tower, int start, int depth, int height, Socket[] ports) {
        this.tower = tower;
        this.start = start;
        this.depth = depth;
        this.height = height;
        end = tower == null ? height * 15 : start + depth * depth * height;
        sockets = new Socket[end-start];
        // First block to the right of the controller, on the front row of the base.
        int controlIndex = tower == null ? 1 : start + (depth - 1) * depth + tower.radius + 1;
        redstone = new Socket(controlIndex, NORTH, REDSTONE);
        addSocket(redstone);
        for (Socket port : ports) addSocket(port);
    }

    private void addSocket(Socket port) {
        if (!contains(port.index) || socket(port.index) != null)
            throw new IllegalArgumentException("Invalid socket "+port);
        sockets[port.index-start] = port;
    }

    Socket socket(int index) {
        return index < start || index >= end ? null : sockets[index-start];
    }

    static PlantStructure of(Power.Kind kind) {
        return switch (kind) {
            case SOLID_COMBUSTOR -> SOLID_BURNER;
            case LIQUID_COMBUSTOR, GAS_COMBUSTOR -> FLUID_BURNER;
            case LP_BOILER, HP_BOILER -> BOILER;
            case LP_TURBINE -> LOW_TURBINE;
            case HP_TURBINE -> HIGH_TURBINE;
            case COOLING_TOWER -> NATURAL;
            case ELECTRIC_COOLING_TOWER -> ELECTRIC;
        };
    }

    // Fixed strides allow a part to locate its controller without loading a block entity.
    static BlockPos offset(Direction front, int index) {
        if (index >= NATURAL.start) {
            PlantStructure layout = index >= ELECTRIC.start ? ELECTRIC : NATURAL;
            int i = index - layout.start, width = layout.depth;
            return BlockPos.ZERO.relative(front.getCounterClockWise(), i % width - layout.tower.radius)
                .relative(front.getOpposite(), width - 1 - i / width % width).above(i / (width * width));
        }
        return BlockPos.ZERO.relative(front.getCounterClockWise(), index % 3)
            .relative(front.getOpposite(), index / 3 % 5).above(index / 15);
    }

    boolean contains(int index) {
        if (tower != null) return index >= start && index < end && ". C".indexOf(symbol(index)) < 0;
        return index > 0 && index / 15 < height && index / 3 % 5 < depth;
    }

    private char symbol(int index) {
        int i = index - start;
        return tower.layers[i / (depth * depth)][i / depth % depth].charAt(i % depth);
    }

    static Block material(int index) {
        // Fixed part indices also determine pick-block, drops and orphan recovery.
        if (index < NATURAL.start) return PlantAssembly.ie(switch (index) {
            case 1 -> "rs_engineering";
            case 19, 22, 49, 52 -> "radiator";
            case 13, 28, 43 -> "generator";
            default -> "sheetmetal_steel";
        });
        char symbol = (index >= ELECTRIC.start ? ELECTRIC : NATURAL).symbol(index);
        if (symbol == '.' || symbol == ' ' || symbol == 'C') return net.minecraft.world.level.block.Blocks.AIR;
        return PlantAssembly.ie(TowerLayout.material(symbol));
    }

    BlockPos originFromTrigger(BlockPos trigger, Direction front) {
        return tower == null ? trigger.relative(front.getClockWise()) : trigger;
    }

    BoundingBox bounds(BlockPos origin, Direction front) {
        int left = tower == null ? 0 : tower.radius;
        BlockPos a = origin.relative(front.getClockWise(), left);
        BlockPos b = a.relative(front.getCounterClockWise(), width() - 1)
            .relative(front.getOpposite(), depth - 1).above(height - 1);
        return BoundingBox.fromCorners(a, b);
    }

    boolean loaded(Level level, BlockPos origin, Direction front) {
        var box = bounds(origin, front);
        return level.hasChunksAt(box.minX(), box.minZ(), box.maxX(), box.maxZ());
    }

    private BlockState part(Direction front, int index) {
        return (socket(index) != null ? Power.TERMINAL.get() : Power.PART.get()).defaultBlockState().setValue(FACING, front).setValue(PlantPart.INDEX, index);
    }

    // Older HP turbines used the centre outlet, with or without the left outlet.
    boolean migratesPart(BlockState old, BlockState replacement) {
        if (this == BOILER && old.is(Power.TERMINAL.get()))
            return old.getValue(PlantPart.INDEX) == OLD_BOILER_SALT_OUTLET
                && replacement == part(old.getValue(FACING), OLD_BOILER_SALT_OUTLET);
        if (this != HIGH_TURBINE || !(old.getBlock() instanceof PlantPart)) return false;
        int index = old.getValue(PlantPart.INDEX);
        boolean legacy = switch (index) {
            case REAR_RIGHT, REAR_LEFT -> old.is(Power.PART.get());
            case REAR_CENTER -> old.is(Power.TERMINAL.get());
            default -> false;
        };
        return legacy && replacement == part(old.getValue(FACING), index);
    }

    boolean check(Level level, BlockPos origin, Direction front, Player builder) {
        return checkParts(level, origin, front, (pos, i) -> {
            BlockState state = level.getBlockState(pos);
            if (builder != null) return state.is(material(i)) && level.mayInteract(builder, pos);
            BlockState expected = part(front, i);
            return state == expected || (migratesPart(state, expected) && level.setBlockAndUpdate(pos, expected));
        });
    }

    @FunctionalInterface
    interface PartCheck {
        boolean test(BlockPos pos, int index);
    }

    boolean checkParts(Level level, BlockPos origin, Direction front, PartCheck check) {
        for (int i = start; i < end; i++) {
            if (!contains(i)) {
                if (tower != null && symbol(i) == '.' && !level.isEmptyBlock(origin.offset(offset(front, i))))
                    return false;
                continue;
            }
            BlockPos p = origin.offset(offset(front, i));
            if (!level.hasChunkAt(p) || !check.test(p, i)) return false;
        }
        return true;
    }

    void form(Level level, BlockPos origin, BlockState controller) {
        Direction front = controller.getValue(FACING);
        level.setBlockAndUpdate(origin, controller.setValue(PlantBlock.FORMED, true));
        for (int i = start; i < end; i++) {
            if (contains(i)) level.setBlockAndUpdate(origin.offset(offset(front, i)), part(front, i));
        }
    }

    void release(Level level, BlockPos origin, BlockState controller) {
        Direction front = controller.getValue(FACING);
        if (level.getBlockState(origin) == controller) {
            // Disable the controller before removing any parts to avoid recursive disassembly.
            level.setBlock(origin, controller.setValue(PlantBlock.FORMED, false).setValue(PlantBlock.RUNNING, false), Block.UPDATE_CLIENTS);
            level.setBlockAndUpdate(origin, PlantAssembly.anchor(((PlantBlock)controller.getBlock()).kind).defaultBlockState());
        }
        for (int i = start; i < end; i++) {
            if (!contains(i)) continue;
            BlockPos p = origin.offset(offset(front, i));
            if (!level.hasChunkAt(p)) continue;
            BlockState current = level.getBlockState(p), expected = part(front, i);
            if (current == expected || migratesPart(current, expected))
                level.setBlockAndUpdate(p, material(i).defaultBlockState());
        }
    }
}
