package com.teammoeg.immersiveindustry.content.power;

import java.util.ArrayList;
import mezz.jei.api.forge.ForgeTypes;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.*;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.registration.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.registries.ForgeRegistries;
import static mezz.jei.api.recipe.RecipeIngredientRole.*;
import static com.teammoeg.immersiveindustry.content.power.Power.*;

public final class PlantCategory implements IRecipeCategory<PlantCategory.Display> {
    record Display(PlantBatch batch, boolean melting) {
        int secondaryAmount() {
            return batch.isCombustor() && batch.kind() != Kind.SOLID_COMBUSTOR
                ? batch.fuelCost(melting) : batch.cost();
        }

        FluidStack output() {
            return melting ? new FluidStack(batch.input(), batch.amount())
                : new FluidStack(batch.product(), batch.yieldAmount());
        }
    }

    private static final RecipeType<Display> TYPE =
        new RecipeType<>(new ResourceLocation("immersiveindustry","thermal_power"),Display.class);
    private final IDrawable background,icon;

    public PlantCategory(IGuiHelper gui) {
        background=gui.createBlankDrawable(170,78);
        icon=gui.createDrawableItemStack(machine(Kind.HP_TURBINE));
    }
    private static ItemStack machine(Kind k) { return new ItemStack(PlantAssembly.anchor(k)); }
    public static void catalysts(IRecipeCatalystRegistration reg) {
        for (Kind k : Kind.values()) reg.addRecipeCatalyst(machine(k),TYPE);
    }
    public static void recipes(IRecipeRegistration reg) {
        var recipes = new ArrayList<Display>();
        for (Kind kind : Kind.values()) {
            PlantBatch batch = PlantBatch.of(kind);
            if (batch.isCombustor()) recipes.add(new Display(batch, true));
            recipes.add(new Display(batch, false));
            PlantBatch waterBatch = batch.waterCooled();
            if (waterBatch != null) recipes.add(new Display(waterBatch, false));
        }
        reg.addRecipes(TYPE, recipes);
    }
    public RecipeType<Display> getRecipeType() { return TYPE; }
    public Component getTitle() { return Component.translatable("plant.ii.category"); }
    public IDrawable getBackground() { return background; }
    public IDrawable getIcon() { return icon; }

    public void setRecipe(IRecipeLayoutBuilder builder,Display recipe,IFocusGroup focus) {
        PlantBatch b = recipe.batch();
        builder.addSlot(CATALYST,2,1).addItemStack(machine(b.kind()));
        var input = builder.addSlot(INPUT,9,25);
        if (recipe.melting()) input.addIngredients(Ingredient.of(PlantBatch.SOLID_SALT));
        else input.addIngredient(ForgeTypes.FLUID_STACK,new FluidStack(b.input(),b.amount()));
        if (b.kind()==Kind.SOLID_COMBUSTOR) {
            builder.addSlot(INPUT,47,25).addItemStacks(ForgeRegistries.ITEMS.getValues().stream()
                .map(ItemStack::new).filter(Plant::isSolidFuel).toList());
        } else if (b.second()!=null) {
            builder.addSlot(INPUT,47,25).addIngredient(ForgeTypes.FLUID_STACK,new FluidStack(b.second(),b.cost()));
        } else if (b.cost()>0) {
            var fuels=ForgeRegistries.FLUIDS.getValues().stream().filter(b::acceptsFuel)
                .map(f -> new FluidStack(f,recipe.secondaryAmount())).toList();
            if (!fuels.isEmpty()) builder.addSlot(INPUT,47,25).addIngredients(ForgeTypes.FLUID_STACK,fuels);
        }
        builder.addSlot(OUTPUT,106,25).addIngredient(ForgeTypes.FLUID_STACK,recipe.output());
        if (b.returned()!=null) builder.addSlot(OUTPUT,144,25)
            .addIngredient(ForgeTypes.FLUID_STACK,new FluidStack(b.returned(),b.returnAmount()));
    }

    public void draw(Display recipe,IRecipeSlotsView slots,GuiGraphics g,double mx,double my) {
        PlantBatch b = recipe.batch();
        var font=Minecraft.getInstance().font;
        g.drawString(font,BLOCKS.get(b.kind().ordinal()).get().getName(),22,5,0x45413d,false);
        g.drawString(font,"→",81,29,0x544332,false);
        int[] amounts={recipe.melting() ? 1 : b.amount(),recipe.secondaryAmount(),recipe.output().getAmount(),b.returnAmount()};
        int[] xs={17,55,114,152};
        for(int i=0;i<4;i++) if(amounts[i]>0 || i==1 && b.kind()==Kind.SOLID_COMBUSTOR) {
            g.fill(xs[i]-10,23,xs[i]+10,43,0xff514d49);
            if(amounts[i]>0) g.drawCenteredString(font,i==0 && recipe.melting() ? "1×" : Integer.toString(amounts[i]),xs[i],46,0xffffff);
        }
        var label=Component.literal("10 t  ·  mB");
        if (b.energy()!=0) label.append("  "+(b.energy()>0?"+":"")+b.energy()+" FE");
        if (b.kind()==Kind.SOLID_COMBUSTOR) label.append("  ").append(Component.translatable("plant.ii.burn",b.fuelCost(recipe.melting())));
        g.drawString(font,label,3,63,0x45413d,false);
    }
}
