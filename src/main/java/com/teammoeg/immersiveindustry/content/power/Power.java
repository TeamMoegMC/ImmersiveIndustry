package com.teammoeg.immersiveindustry.content.power;

import com.teammoeg.immersiveindustry.IIContent;
import com.teammoeg.immersiveindustry.IIMain;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.client.extensions.common.IClientFluidTypeExtensions;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fluids.*;
import net.minecraftforge.registries.*;

public final class Power {
    enum Kind {
        SOLID_COMBUSTOR, LIQUID_COMBUSTOR, GAS_COMBUSTOR, LP_BOILER, HP_BOILER,
        LP_TURBINE, HP_TURBINE, COOLING_TOWER, ELECTRIC_COOLING_TOWER
    }

    static final DeferredRegister<FluidType> TYPES = DeferredRegister.create(ForgeRegistries.Keys.FLUID_TYPES, IIMain.MODID);
    static final DeferredRegister<Fluid> FLUIDS = DeferredRegister.create(ForgeRegistries.FLUIDS, IIMain.MODID);
    public static final List<RegistryObject<Item>> ITEMS = new ArrayList<>();
    static final RegistryObject<Item> FROZEN_SALT = IIContent.IItems.ITEMS.register("solidified_salt",
        () -> new Item(new Item.Properties()));
    static final List<RegistryObject<? extends Block>> BLOCKS = new ArrayList<>();
    static final RegistryObject<PlantPart> PART = IIContent.IIBlocks.BLOCKS.register("plant_part", PlantPart::new);
    static final RegistryObject<PlantTerminal> TERMINAL = IIContent.IIBlocks.BLOCKS.register("plant_terminal", PlantTerminal::new);
    static final RegistryObject<BlockEntityType<PlantTerminal.Contact>> CONTACT =
        IIContent.IITileTypes.REGISTER.register("plant_terminal", () ->
            BlockEntityType.Builder.of(PlantTerminal.Contact::new, TERMINAL.get()).build(null));
    static RegistryObject<BlockEntityType<Plant>> entity;
    static final RegistryObject<net.minecraft.world.inventory.MenuType<PlantMenu>> MENU =
        IIContent.IIMenus.MENU_TYPES.register("power_plant", () ->
            net.minecraftforge.common.extensions.IForgeMenuType.create((id, inventory, data) ->
                new PlantMenu(id, inventory, (Plant) inventory.player.level().getBlockEntity(data.readBlockPos()))));

    static final class Medium {
        final RegistryObject<Fluid> source, flowing;
        final RegistryObject<FluidType> type;
        final RegistryObject<Item> bucket;

        Medium(String name, int temperature, int color, boolean vapor) {
            type = TYPES.register(name, () -> new FluidType(FluidType.Properties.create()
                    .temperature(temperature).density(vapor ? -100 : 1100)
                    .descriptionId("fluid.immersiveindustry." + name)) {
                @Override public void initializeClient(Consumer<IClientFluidTypeExtensions> consumer) {
                    consumer.accept(new IClientFluidTypeExtensions() {
                        public ResourceLocation getStillTexture() { return new ResourceLocation("block/water_still"); }
                        public ResourceLocation getFlowingTexture() { return new ResourceLocation("block/water_flow"); }
                        public int getTintColor() { return color; }
                    });
                }
            });
            source = FLUIDS.register(name, () -> new ForgeFlowingFluid.Source(properties()));
            flowing = FLUIDS.register("flowing_" + name, () -> new ForgeFlowingFluid.Flowing(properties()));
            bucket = IIContent.IItems.ITEMS.register(name + "_bucket", () ->
                new BucketItem(source, new Item.Properties().stacksTo(1).craftRemainder(Items.BUCKET)) {
                    @Override public net.minecraftforge.common.capabilities.ICapabilityProvider initCapabilities(ItemStack stack, net.minecraft.nbt.CompoundTag nbt) {
                        return new net.minecraftforge.fluids.capability.wrappers.FluidBucketWrapper(stack);
                    }
                    @Override public boolean emptyContents(Player p, Level level, BlockPos pos, BlockHitResult hit) {
                        return false;
                    }
                });
            ITEMS.add(bucket);
        }

        ForgeFlowingFluid.Properties properties() {
            return new ForgeFlowingFluid.Properties(type, source, flowing).bucket(bucket);
        }

        Fluid get() { return source.get(); }
    }

    static final Medium SALT = new Medium("molten_salt", 570, 0xffffb34c, false);
    static final Medium HOT = new Medium("hot_molten_salt", 835, 0xffff5226, false);
    static final Medium LP = new Medium("lp_steam", 420, 0xffc4ebff, true);
    static final Medium HP = new Medium("hp_steam", 770, 0xfffff4dc, true);
    static final Medium COOL = new Medium("coolant", 295, 0xff18daca, false);
    static final Medium WARM = new Medium("warm_coolant", 355, 0xffcb739e, false);

    public static void registerMultiblocks() {
        for (Kind kind : Kind.values())
            blusunrize.immersiveengineering.api.multiblocks.MultiblockHandler.registerMultiblock(new PlantAssembly(kind));
    }

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        FLUIDS.register(bus);
        ITEMS.add(FROZEN_SALT);
        for (Kind kind : Kind.values()) {
            String id = kind.name().toLowerCase(Locale.ROOT);
            var block = IIContent.IIBlocks.BLOCKS.register(id, () -> new PlantBlock(kind));
            IIContent.IItems.ITEMS.register(id, () -> new PlantMultiblockItem(block.get()));
            BLOCKS.add(block);
        }
        entity = IIContent.IITileTypes.REGISTER.register("power_plant", () ->
            BlockEntityType.Builder.of(Plant::new, BLOCKS.stream().map(RegistryObject::get).toArray(Block[]::new)).build(null));
    }
}
