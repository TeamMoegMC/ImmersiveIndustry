package com.teammoeg.immersiveindustry.content.power;

import com.teammoeg.immersiveindustry.IIConfig;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import static com.teammoeg.immersiveindustry.content.power.Power.*;

/** A ten-tick operation. A null second input denotes a fuel tag or no fluid. */
record PlantBatch(Kind kind, Fluid input, int amount, Fluid second, int cost,
                  Fluid product, int yieldAmount, Fluid returned, int returnAmount, int fixedEnergy) {
    static final int BURN_TICKS = 50;
    static final int SALT_MB = 100;
    static final int IDLE_TICKS = 200;
    static final int FREEZE_TICKS = 40;
    static final TagKey<Item> SOLID_SALT = ItemTags.create(new ResourceLocation("immersiveindustry", "melting_salts"));

    boolean isCombustor() {
        return kind == Kind.SOLID_COMBUSTOR || kind == Kind.LIQUID_COMBUSTOR || kind == Kind.GAS_COMBUSTOR;
    }

    boolean hasSalt() {
        return isCombustor() || kind == Kind.LP_BOILER || kind == Kind.HP_BOILER;
    }

    // Solid fuel uses burn ticks, liquid/gas use mB. Melting pays the extra heat of fusion.
    int fuelCost(boolean melting) {
        int base = kind == Kind.SOLID_COMBUSTOR ? BURN_TICKS : cost;
        return melting ? base * 2 : base;
    }

    static PlantBatch of(Kind k) {
        return switch (k) {
            case SOLID_COMBUSTOR, LIQUID_COMBUSTOR, GAS_COMBUSTOR ->
                new PlantBatch(k, SALT.get(),SALT_MB,null,k==Kind.SOLID_COMBUSTOR?0:k==Kind.LIQUID_COMBUSTOR?10:15,
                    HOT.get(),SALT_MB,null,0,0);
            case HP_BOILER, LP_BOILER -> {
                boolean high = k==Kind.HP_BOILER;
                int salt = high?150:100;
                yield new PlantBatch(k,HOT.get(),salt,Fluids.WATER,100,high?HP.get():LP.get(),100,SALT.get(),salt,0);
            }
            case HP_TURBINE -> new PlantBatch(k,HP.get(),100,COOL.get(),50,LP.get(),100,WARM.get(),50,0);
            case LP_TURBINE -> new PlantBatch(k,LP.get(),100,COOL.get(),100,Fluids.WATER,100,WARM.get(),100,0);
            case COOLING_TOWER -> new PlantBatch(k,WARM.get(),300,null,0,COOL.get(),300,null,0,0);
            case ELECTRIC_COOLING_TOWER -> new PlantBatch(k,WARM.get(),150,null,0,COOL.get(),150,null,0,-240);
        };
    }

    // Water is optional. Keep the dry recipe intact for operation without a water supply.
    PlantBatch waterCooled() {
        if (kind != Kind.COOLING_TOWER && kind != Kind.ELECTRIC_COOLING_TOWER) return null;
        return new PlantBatch(kind, input, amount * 3 / 2, Fluids.WATER, 25,
            product, yieldAmount * 3 / 2, null, 0, fixedEnergy);
    }

    // LP condenses the exhaust. HP extracts another 75% of the base work for 50% more salt.
    public int energy() {
        if (kind != Kind.HP_TURBINE && kind != Kind.LP_TURBINE) return fixedEnergy;
        double base = IIConfig.SERVER.steamTurbineGenerator.get() * amount;
        return (int) Math.min(64000, base * (kind == Kind.HP_TURBINE ? .75 : 1));
    }

    boolean acceptsFuel(Fluid fluid) {
        if (cost==0 || second!=null) return false;
        return fluid.is(net.minecraft.tags.FluidTags.create(new net.minecraft.resources.ResourceLocation(
            "immersiveindustry",kind==Kind.GAS_COMBUSTOR?"gas_fuels":"liquid_fuels")));
    }
}
