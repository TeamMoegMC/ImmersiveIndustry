package com.teammoeg.immersiveindustry.content.power;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Coordinates match the north-facing OBJ: pixels from controller centre X, floor Y, front Z. */
final class PlantEffects {
    static float speed(Plant plant) {
        return switch (plant.kind) {
            case HP_TURBINE -> 11;
            case LP_TURBINE -> 7;
            case ELECTRIC_COOLING_TOWER -> 9 * plant.fanSpeed;
            default -> 0;
        };
    }

    static void tick(Level level, BlockPos pos, BlockState state, Plant plant) {
        if (!state.getValue(PlantBlock.FORMED) || !plant.running()) return;
        plant.rotorPhase = (plant.rotorPhase + speed(plant)) % 360;
        RandomSource rng = level.random;
        Direction front = state.getValue(HorizontalDirectionalBlock.FACING);
        int tick = (int)(level.getGameTime() + pos.asLong()) & 63;
        switch (plant.kind) {
            case SOLID_COMBUSTOR -> {
                if (tick % 3 == 0)
                    emit(level, pos, front, ParticleTypes.SMOKE, -16, 48, 24, .053, 0);
                if (rng.nextInt(7) == 0)
                    emit(level, pos, front, ParticleTypes.SMALL_FLAME, -28 + rng.nextInt(10), 20, 1, .016, .025);
            }
            case LIQUID_COMBUSTOR -> {
                if (tick % 5 == 0)
                    emit(level, pos, front, ParticleTypes.SMOKE, -23, 27, 0, .022, .012);
            }
            case GAS_COMBUSTOR -> {
                if (tick % 6 == 0)
                    emit(level, pos, front, ParticleTypes.SOUL_FIRE_FLAME, rng.nextBoolean() ? -29 : -17, 18.5, 0, .009, .014);
            }
            case LP_BOILER -> {
                if (tick % 12 == 0)
                    emit(level, pos, front, ParticleTypes.CLOUD, -16, 64.5, 40, .042, 0);
            }
            case HP_BOILER -> {
                if (tick % 16 < 3)
                    emit(level, pos, front, ParticleTypes.CLOUD, (tick & 16) == 0 ? -28 : -5, 65, 17, .083, .018);
            }
            case LP_TURBINE -> {
                if (tick % 8 == 0)
                    emit(level, pos, front, ParticleTypes.CLOUD, -18, 47, 16, .028, 0);
            }
            case HP_TURBINE -> {
                if (tick % 16 < 2)
                    emit(level, pos, front, ParticleTypes.CLOUD, 1, 49, 31, .05, 0);
            }
            case COOLING_TOWER -> {
                // Start the plume six pixels below the rim, concentrated toward the centre.
                for (int i = 0; i < 2; i++) {
                    double angle = rng.nextDouble() * Math.PI * 2;
                    double radius = rng.nextDouble() * 16;
                    emit(level, pos, front, ParticleTypes.CLOUD, radius * Math.cos(angle), 106,
                        40 + radius * Math.sin(angle), .085, 0);
                }
                if (tick % 4 == 0) {
                    // Keep the drops inside the 3x3 opening between the tower supports.
                    double angle = rng.nextDouble() * Math.PI * 2;
                    double radius = Math.sqrt(rng.nextDouble()) * 22;
                    emit(level, pos, front, ParticleTypes.FALLING_WATER, radius * Math.cos(angle), 14,
                        40 + radius * Math.sin(angle), -.025, 0);
                }
            }
            case ELECTRIC_COOLING_TOWER -> {
                if (tick % 4 == 0)
                    emit(level, pos, front, ParticleTypes.CLOUD, rng.nextInt(19)-9, 49, 24 + rng.nextInt(15)-7, .064, 0);
            }
        }
    }

    private static void emit(Level level, BlockPos pos, Direction front, ParticleOptions type,
                             double x, double y, double z, double rise, double outward) {
        Direction left = front.getClockWise();
        double depth = 8 - z;
        level.addParticle(type,
            pos.getX()+.5+(left.getStepX()*x + front.getStepX()*depth)/16,
            pos.getY()+y/16,
            pos.getZ()+.5+(left.getStepZ()*x + front.getStepZ()*depth)/16,
            front.getStepX()*outward, rise, front.getStepZ()*outward);
    }
}
