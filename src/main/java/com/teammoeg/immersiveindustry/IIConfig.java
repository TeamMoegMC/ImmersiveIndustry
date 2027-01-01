/*
 * Copyright (c) 2021 TeamMoeg
 *
 * This file is part of Immersive Industry.
 *
 * Immersive Industry is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, version 3.
 *
 * Immersive Industry is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Immersive Industry. If not, see <https://www.gnu.org/licenses/>.
 */

package com.teammoeg.immersiveindustry;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;

public class IIConfig {

    public static void register() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, IIConfig.SERVER_CONFIG);
    }


    public static class Server {
        public final ForgeConfigSpec.DoubleValue electrolyzerBaseRate;
        public final ForgeConfigSpec.DoubleValue rotaryKilnBaseRate;
        public final ForgeConfigSpec.DoubleValue carKilnBaseRate;
        public final ForgeConfigSpec.DoubleValue crucibleCoolDown;
        public final ForgeConfigSpec.DoubleValue steamTurbineGenerator;
        public final ForgeConfigSpec.DoubleValue steamTurbineSaturationRate;
        public final ForgeConfigSpec.DoubleValue steamTurbineUnsaturationRate;
        public final ForgeConfigSpec.DoubleValue steamTurbineSaturationMin;
        public final ForgeConfigSpec.DoubleValue steamTurbineSaturationMax;
        public final ForgeConfigSpec.IntValue steamTurbineInputMin;
        public final ForgeConfigSpec.IntValue steamTurbineInputMax;
        public final ForgeConfigSpec.DoubleValue electrodeCost;
        public final ForgeConfigSpec.DoubleValue chemicalBaseRate;
        public final Power power;

        Server(ForgeConfigSpec.Builder builder) {
            electrolyzerBaseRate = builder.defineInRange("ElectrolyzerBaseTickEnergyRate", 1d, 0, Integer.MAX_VALUE);
            rotaryKilnBaseRate = builder.defineInRange("RotaryKilnBaseTickEnergyRate", 1d, 0, Integer.MAX_VALUE);
            carKilnBaseRate = builder.defineInRange("CarKilnBaseTickEnergyRate", 1d, 0, Integer.MAX_VALUE);
            steamTurbineGenerator = builder.defineInRange("SteamTurbineGeneratePerSteam", 16d, 0, Integer.MAX_VALUE);
            steamTurbineSaturationRate=builder.defineInRange("SteamTurbineSaturationPerSteam", 0.000002, 0, 1);
            steamTurbineUnsaturationRate=builder.defineInRange("SteamTurbineUnsaturationPerTickPerLevel", 0.00024, 0, 1);
            steamTurbineSaturationMin=builder.defineInRange("SteamTurbineMinimumSaturation", 0.4d, 0d, 100000d);
            steamTurbineSaturationMax=builder.defineInRange("SteamTurbineMaximumSaturation", 4d, 0d, 100000d);
            steamTurbineInputMax=builder.defineInRange("SteamTurbineMaximumInput", 288, 0, Integer.MAX_VALUE);
            steamTurbineInputMin=builder.defineInRange("SteamTurbineMinimumInput", 48, 0, Integer.MAX_VALUE);
            electrodeCost = builder.defineInRange("ElectrodeCost", 0.25, 0, 96000);
            crucibleCoolDown=builder.defineInRange("CrucibleCooldownRate",0.25,0,Integer.MAX_VALUE);
            chemicalBaseRate=builder.defineInRange("ChemicalReactorBaseTickEnergyRate", 1d, 0, Integer.MAX_VALUE);
            power = new Power(builder);
        }
    }

    public static final class Power {
        // The menu decodes the combined salt backlog of two tanks as unsigned 16-bit.
        private static final int MAX_TANK_MB = Short.MAX_VALUE;

        public final ForgeConfigSpec.IntValue batchTicks;
        public final ForgeConfigSpec.IntValue tankCapacity;
        public final ForgeConfigSpec.IntValue turbineCapacity;
        public final ForgeConfigSpec.IntValue towerCapacity;
        public final ForgeConfigSpec.IntValue terminalOutput;

        public final ForgeConfigSpec.IntValue saltMb;
        public final ForgeConfigSpec.IntValue solidBurnTicks;
        public final ForgeConfigSpec.IntValue biodieselMb;
        public final ForgeConfigSpec.IntValue ethanolMb;
        public final ForgeConfigSpec.IntValue creosoteMb;
        public final ForgeConfigSpec.IntValue liquidFuelMb;
        public final ForgeConfigSpec.IntValue gasFuelMb;
        public final ForgeConfigSpec.DoubleValue meltingRatio;
        public final ForgeConfigSpec.IntValue idleTicks;
        public final ForgeConfigSpec.IntValue freezeTicks;

        public final ForgeConfigSpec.IntValue lpBoilerSalt;
        public final ForgeConfigSpec.IntValue lpBoilerWater;
        public final ForgeConfigSpec.IntValue lpBoilerSteam;
        public final ForgeConfigSpec.IntValue hpBoilerSalt;
        public final ForgeConfigSpec.IntValue hpBoilerWater;
        public final ForgeConfigSpec.IntValue hpBoilerSteam;

        public final ForgeConfigSpec.IntValue hpSteam;
        public final ForgeConfigSpec.IntValue hpExhaust;
        public final ForgeConfigSpec.IntValue hpCoolant;
        public final ForgeConfigSpec.DoubleValue hpMultiplier;
        public final ForgeConfigSpec.IntValue lpSteam;
        public final ForgeConfigSpec.IntValue lpWater;
        public final ForgeConfigSpec.IntValue lpCoolant;
        public final ForgeConfigSpec.DoubleValue lpMultiplier;
        public final ForgeConfigSpec.IntValue drySteam;
        public final ForgeConfigSpec.IntValue dryWater;
        public final ForgeConfigSpec.DoubleValue dryMultiplier;

        public final ForgeConfigSpec.IntValue naturalCooling;
        public final ForgeConfigSpec.IntValue electricCooling;
        public final ForgeConfigSpec.IntValue passiveCooling;
        public final ForgeConfigSpec.DoubleValue waterBoost;
        public final ForgeConfigSpec.IntValue towerWater;
        public final ForgeConfigSpec.IntValue fanEnergy;

        private Power(ForgeConfigSpec.Builder builder) {
            builder.comment("Thermal generation. Keep connected machines' batch ratios consistent when tuning flows.")
                .push("ThermalPower");
            batchTicks = builder.comment("Game ticks between processing attempts for all thermal machines.")
                .worldRestart().defineInRange("batchTicks", 10, 1, 200);
            tankCapacity = builder.comment("Capacity of each fluid tank in mB. Allow room for a full batch, including boosted cooling.")
                .worldRestart().defineInRange("tankCapacity", 16000, 1, MAX_TANK_MB);
            turbineCapacity = builder.comment("FE stored per turbine. Must hold at least one generation batch for full output.")
                .worldRestart().defineInRange("turbineCapacity", 128000, 1, Integer.MAX_VALUE);
            towerCapacity = builder.comment("FE stored by the electric cooling tower.")
                .worldRestart().defineInRange("towerCapacity", 64000, 1, Integer.MAX_VALUE);
            terminalOutput = builder.comment("Maximum FE pushed per turbine output terminal per game tick.")
                .worldRestart().defineInRange("terminalOutput", 4096, 1, Integer.MAX_VALUE);

            saltMb = mb(builder, "saltMb", 100, "Salt per heating batch and per item melted or solidified.");
            solidBurnTicks = builder.comment("Furnace burn ticks needed to heat one batch of molten salt.")
                .worldRestart().defineInRange("solidBurnTicks", 900, 1, Integer.MAX_VALUE / 16);
            biodieselMb = mb(builder, "biodieselMb", 90, "Biodiesel per heating batch.");
            ethanolMb = mb(builder, "ethanolMb", 180, "Ethanol per heating batch.");
            creosoteMb = mb(builder, "creosoteMb", 360, "Creosote per heating batch.");
            liquidFuelMb = mb(builder, "liquidFuelMb", 180, "Other tagged liquid fuel per heating batch.");
            gasFuelMb = mb(builder, "gasFuelMb", 135, "Tagged gas fuel per heating batch.");
            meltingRatio = builder.comment("Fuel needed to melt solid salt as a fraction of the heating cost.")
                .worldRestart().defineInRange("meltingRatio", 0.1, 0d, 16d);
            idleTicks = builder.comment("Idle game ticks before molten salt first solidifies in a combustor. Boiler salt stays liquid.")
                .worldRestart().defineInRange("idleTicks", 2400, 1, Integer.MAX_VALUE / 100);
            freezeTicks = builder.comment("Game ticks between subsequent solidification batches in a combustor.")
                .worldRestart().defineInRange("freezeTicks", 100, 1, Integer.MAX_VALUE / 100);

            lpBoilerSalt = mb(builder, "lpBoilerSalt", 100, "Hot salt used and returned as molten salt per LP boiler batch.");
            lpBoilerWater = mb(builder, "lpBoilerWater", 50, "Water consumed per LP boiler batch.");
            lpBoilerSteam = mb(builder, "lpBoilerSteam", 2400, "LP steam produced per LP boiler batch.");
            hpBoilerSalt = mb(builder, "hpBoilerSalt", 140, "Hot salt used and returned as molten salt per HP boiler batch.");
            hpBoilerWater = mb(builder, "hpBoilerWater", 35, "Water consumed per HP boiler batch.");
            hpBoilerSteam = mb(builder, "hpBoilerSteam", 840, "HP steam produced per HP boiler batch.");

            hpSteam = mb(builder, "hpSteam", 840, "HP steam consumed per HP turbine batch.");
            hpExhaust = mb(builder, "hpExhaust", 1680, "LP steam exhausted per HP turbine batch.");
            hpCoolant = mb(builder, "hpCoolant", 50, "Coolant heated per HP turbine batch.");
            hpMultiplier = builder.comment("HP turbine multiplier on SteamTurbineGeneratePerSteam.")
                .worldRestart().defineInRange("hpMultiplier", 9.0, 0d, Integer.MAX_VALUE);
            lpSteam = mb(builder, "lpSteam", 1680, "LP steam consumed per cooled LP turbine batch.");
            lpWater = mb(builder, "lpWater", 35, "Condensate returned per cooled LP turbine batch.");
            lpCoolant = mb(builder, "lpCoolant", 100, "Coolant heated per cooled LP turbine batch.");
            lpMultiplier = builder.comment("Cooled LP turbine multiplier on SteamTurbineGeneratePerSteam.")
                .worldRestart().defineInRange("lpMultiplier", 3.0, 0d, Integer.MAX_VALUE);
            drySteam = mb(builder, "drySteam", 1200, "LP steam consumed per uncooled LP turbine batch.");
            dryWater = mb(builder, "dryWater", 25, "Condensate returned per uncooled LP turbine batch.");
            dryMultiplier = builder.comment("Uncooled LP turbine multiplier on SteamTurbineGeneratePerSteam.")
                .worldRestart().defineInRange("dryMultiplier", 2.0, 0d, Integer.MAX_VALUE);

            naturalCooling = mb(builder, "naturalCooling", 300, "Coolant processed per natural tower batch before water boost.");
            electricCooling = mb(builder, "electricCooling", 300, "Coolant processed at full fan speed per electric tower batch before water boost.");
            passiveCooling = mb(builder, "passiveCooling", 50, "Coolant processed with the electric tower fan off per batch before water boost.");
            waterBoost = builder.comment("Cooling capacity multiplier when the tower uses make-up water.")
                .worldRestart().defineInRange("waterBoost", 1.5, 1d, MAX_TANK_MB);
            towerWater = mb(builder, "towerWater", 25, "Make-up water consumed per boosted batch.");
            fanEnergy = builder.comment("FE consumed per electric tower batch at full fan speed.")
                .worldRestart().defineInRange("fanEnergy", 240, 1, Integer.MAX_VALUE);
            builder.pop();
        }

        private static ForgeConfigSpec.IntValue mb(ForgeConfigSpec.Builder builder, String key, int amount, String description) {
            return builder.comment(description + " (mB)").worldRestart().defineInRange(key, amount, 1, MAX_TANK_MB);
        }
    }

    public static final ForgeConfigSpec SERVER_CONFIG;
    public static final Server SERVER;

    static {
        ForgeConfigSpec.Builder COMMON_BUILDER = new ForgeConfigSpec.Builder();
        SERVER = new Server(COMMON_BUILDER);
        SERVER_CONFIG = COMMON_BUILDER.build();
    }
}
