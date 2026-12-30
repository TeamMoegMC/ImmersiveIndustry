package com.teammoeg.immersiveindustry.content.power;

import com.teammoeg.immersiveindustry.IIConfig;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.common.ForgeConfigSpec;
import static com.teammoeg.immersiveindustry.content.power.Power.*;

/** One operation. All fluid amounts and FE are per batch, including partial fan loads. */
record PlantBatch(Kind kind, Fluid input, int amount, Fluid second, int cost,
                  Fluid product, int yieldAmount, Fluid returned, int returnAmount, int fixedEnergy) {
    private static final IIConfig.Power CFG = IIConfig.SERVER.power;
    static final TagKey<Item> SOLID_SALT = ItemTags.create(new ResourceLocation("immersiveindustry", "melting_salts"));
    private static final TagKey<Fluid> LIQUID = FluidTags.create(new ResourceLocation("immersiveindustry", "liquid_fuels"));
    private static final TagKey<Fluid> GAS = FluidTags.create(new ResourceLocation("immersiveindustry", "gas_fuels"));
    private static final TagKey<Fluid> DIESEL = FluidTags.create(new ResourceLocation("forge", "biodiesel"));
    private static final TagKey<Fluid> ETHANOL = FluidTags.create(new ResourceLocation("forge", "ethanol"));
    private static final TagKey<Fluid> CREOSOTE = FluidTags.create(new ResourceLocation("forge", "creosote"));

    // Manual and recipe previews may be built before a server syncs its configuration.
    private static <T> T value(ForgeConfigSpec.ConfigValue<T> setting) {
        return IIConfig.SERVER_CONFIG.isLoaded() ? setting.get() : setting.getDefault();
    }

    static int batchTicks() { return value(CFG.batchTicks); }
    static int tankCapacity() { return value(CFG.tankCapacity); }
    static int saltMb() { return value(CFG.saltMb); }
    static int idleTicks() { return value(CFG.idleTicks); }
    static int freezeTicks() { return value(CFG.freezeTicks); }
    static int terminalOutput() { return value(CFG.terminalOutput); }

    int capacity() {
        return kind == Kind.ELECTRIC_COOLING_TOWER ? value(CFG.towerCapacity) : value(CFG.turbineCapacity);
    }

    boolean isCombustor() {
        return kind == Kind.SOLID_COMBUSTOR || kind == Kind.LIQUID_COMBUSTOR || kind == Kind.GAS_COMBUSTOR;
    }

    boolean hasSalt() {
        return isCombustor() || kind == Kind.LP_BOILER || kind == Kind.HP_BOILER;
    }

    boolean acceptsFuel(Fluid fluid) {
        return kind == Kind.LIQUID_COMBUSTOR && fluid.is(LIQUID)
            || kind == Kind.GAS_COMBUSTOR && fluid.is(GAS);
    }

    // Extra fluids in the pack's fuel tags use the corresponding fallback price.
    double fuelCost(Fluid fluid, boolean melting) {
        int base = kind == Kind.SOLID_COMBUSTOR ? value(CFG.solidBurnTicks) : cost;
        if (kind == Kind.LIQUID_COMBUSTOR && fluid != null) {
            if (fluid.is(DIESEL)) base = value(CFG.biodieselMb);
            else if (fluid.is(ETHANOL)) base = value(CFG.ethanolMb);
            else if (fluid.is(CREOSOTE)) base = value(CFG.creosoteMb);
        }
        return melting ? base * value(CFG.meltingRatio) : base;
    }

    int fuelCost(boolean melting) {
        return (int) Math.ceil(fuelCost(null, melting));
    }

    static PlantBatch of(Kind k) {
        return switch (k) {
            case SOLID_COMBUSTOR, LIQUID_COMBUSTOR, GAS_COMBUSTOR -> {
                int fuel = k == Kind.SOLID_COMBUSTOR ? 0
                    : k == Kind.LIQUID_COMBUSTOR ? value(CFG.liquidFuelMb) : value(CFG.gasFuelMb);
                yield new PlantBatch(k, SALT.get(), saltMb(), null, fuel, HOT.get(), saltMb(), null, 0, 0);
            }
            case HP_BOILER, LP_BOILER -> {
                boolean high = k == Kind.HP_BOILER;
                int salt = value(high ? CFG.hpBoilerSalt : CFG.lpBoilerSalt);
                yield new PlantBatch(k, HOT.get(), salt, Fluids.WATER, value(high ? CFG.hpBoilerWater : CFG.lpBoilerWater),
                    high ? HP.get() : LP.get(), value(high ? CFG.hpBoilerSteam : CFG.lpBoilerSteam), SALT.get(), salt, 0);
            }
            case HP_TURBINE -> new PlantBatch(k, HP.get(), value(CFG.hpSteam), COOL.get(), value(CFG.hpCoolant),
                LP.get(), value(CFG.hpExhaust), WARM.get(), value(CFG.hpCoolant), 0);
            case LP_TURBINE -> new PlantBatch(k, LP.get(), value(CFG.lpSteam), COOL.get(), value(CFG.lpCoolant),
                Fluids.WATER, value(CFG.lpWater), WARM.get(), value(CFG.lpCoolant), 0);
            case COOLING_TOWER -> tower(k, value(CFG.naturalCooling), 0);
            case ELECTRIC_COOLING_TOWER -> tower(k, value(CFG.electricCooling), -value(CFG.fanEnergy));
        };
    }

    private static PlantBatch tower(Kind kind, int flow, int energy) {
        return new PlantBatch(kind, WARM.get(), flow, null, 0, COOL.get(), flow, null, 0, energy);
    }

    PlantBatch withoutCoolant() {
        if (kind != Kind.LP_TURBINE) return null;
        return new PlantBatch(kind, input, value(CFG.drySteam), null, 0, Fluids.WATER, value(CFG.dryWater), null, 0, 0);
    }

    PlantBatch passive() {
        if (kind != Kind.ELECTRIC_COOLING_TOWER) return null;
        return tower(kind, Math.min(amount, value(CFG.passiveCooling)), 0);
    }

    PlantBatch waterCooled() {
        if (kind != Kind.COOLING_TOWER && kind != Kind.ELECTRIC_COOLING_TOWER) return null;
        int flow = (int) Math.min(tankCapacity(), Math.floor(amount * value(CFG.waterBoost)));
        return new PlantBatch(kind, input, flow, Fluids.WATER, value(CFG.towerWater), product, flow, null, 0, fixedEnergy);
    }

    // Only airflow above the unpowered rate costs FE. Round the affordable volume down
    // and the cost up so fractional fan loads never overdraw the battery.
    PlantBatch fanLoad(PlantBatch passive, int available, int energy) {
        if (available < passive.amount) return null;
        int range = amount - passive.amount;
        int fullCost = -fixedEnergy;
        if (range <= 0) return passive;
        int extra = Math.min(available, amount) - passive.amount;
        if (fullCost > 0 && energy < fullCost)
            extra = Math.min(extra, (int) ((long) energy * range / fullCost));
        if (extra == 0) return passive;
        if (extra == range) return this;
        int used = (int) (((long) fullCost * extra + range - 1) / range);
        int flow = passive.amount + extra;
        return new PlantBatch(kind, input, flow, second, cost, product, flow, null, 0, -used);
    }

    int energy() {
        if (kind != Kind.HP_TURBINE && kind != Kind.LP_TURBINE) return fixedEnergy;
        double multiplier = value(kind == Kind.HP_TURBINE ? CFG.hpMultiplier
            : second == null ? CFG.dryMultiplier : CFG.lpMultiplier);
        return (int) Math.min(capacity(), value(IIConfig.SERVER.steamTurbineGenerator) * amount * multiplier);
    }
}
