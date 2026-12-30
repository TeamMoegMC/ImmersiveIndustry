package com.teammoeg.immersiveindustry.content.power;

import com.teammoeg.immersiveindustry.IIMain;
import com.teammoeg.immersiveindustry.content.IICreativeTab;
import java.util.LinkedHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;

import static net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING;

@GameTestHolder(IIMain.MODID)
@PrefixGameTestTemplate(false)
public final class PlantAssemblyTests {
    @GameTest(template="power_lab", timeoutTicks=100)
    public static void debugItems(GameTestHelper h) {
        var world = h.getLevel();
        var params = new CreativeModeTab.ItemDisplayParameters(world.enabledFeatures(), true, world.registryAccess());
        var debug = IICreativeTab.MULTI_BLOCKS_TAB.get();
        var regular = IICreativeTab.MOD_TAB.get();
        debug.buildContents(params);
        regular.buildContents(params);
        var creative = h.makeMockPlayer();
        var survival = h.makeMockSurvivalPlayer();
        int tick = 0;
        for (var kind : Power.Kind.values()) {
            var stack = new ItemStack(new PlantAssembly(kind).getBlock());
            h.assertTrue(debug.contains(stack) && !regular.contains(stack), "wrong tab for " + kind);
            for (var front : Direction.Plane.HORIZONTAL)
                h.runAfterDelay(++tick, () -> placeDebug(h, creative, survival, stack, kind, front));
        }
        h.runAfterDelay(tick + 1, h::succeed);
    }

    private static void placeDebug(GameTestHelper h, Player creative, Player survival, ItemStack stack,
                                   Power.Kind kind, Direction front) {
        var world = h.getLevel();
        var shape = PlantStructure.of(kind);
        var trigger = h.absolutePos(new BlockPos(14, 1, 6));
        var root = shape.tower == null ? trigger.relative(front.getClockWise()) : trigger;
        String label = kind + " " + front;
        world.setBlockAndUpdate(trigger.below(), Blocks.STONE.defaultBlockState());
        var hit = new BlockHitResult(trigger.below().getCenter(), Direction.UP, trigger.below(), false);
        var item = (PlantMultiblockItem) stack.getItem();
        survival.setItemInHand(InteractionHand.MAIN_HAND, stack.copy());
        h.assertTrue(!item.useOn(new UseOnContext(survival, InteractionHand.MAIN_HAND, hit)).consumesAction(),
            "survival placement " + label);
        creative.setYRot(front.getOpposite().toYRot());
        creative.setItemInHand(InteractionHand.MAIN_HAND, stack);
        var use = new UseOnContext(creative, InteractionHand.MAIN_HAND, hit);
        var bounds = item.placementBounds(new BlockPlaceContext(use));
        var obstruction = root.above();
        world.setBlockAndUpdate(obstruction, Blocks.STONE.defaultBlockState());
        h.assertTrue(!item.useOn(use).consumesAction() && world.isEmptyBlock(root)
                && world.getBlockState(obstruction).is(Blocks.STONE), "overwrote obstruction " + label);
        world.removeBlock(obstruction, false);
        if (shape.tower != null) {
            var vent = trigger.relative(front.getOpposite());
            world.setBlockAndUpdate(vent, Blocks.STONE.defaultBlockState());
            h.assertTrue(!item.useOn(use).consumesAction() && world.isEmptyBlock(root), "blocked vent " + label);
            world.removeBlock(vent, false);
        }
        h.assertTrue(item.useOn(use).consumesAction() && world.getBlockEntity(root) instanceof Plant plant
                && plant.kind == kind && plant.getBlockState().getValue(PlantBlock.FORMED)
                && plant.getBlockState().getValue(FACING) == front && shape.check(world, root, front, null),
            "incomplete placement " + label);
        h.assertTrue(bounds.contains(root.getCenter()) && bounds.getXsize() * bounds.getYsize() * bounds.getZsize()
            == shape.width() * shape.height * shape.depth, "wrong preview size " + label);
        world.removeBlock(root, false);
        for (int i = shape.start; i < shape.end; i++) if (shape.contains(i)) {
            var pos = root.offset(PlantStructure.offset(front, i));
            h.assertTrue(bounds.contains(pos.getCenter()), "part outside preview " + label);
            world.removeBlock(pos, false);
        }
    }

    @GameTest(template="power_lab", timeoutTicks=100)
    public static void hammerAllLayouts(GameTestHelper h) {
        var player = h.makeMockSurvivalPlayer();
        var hammer = ForgeRegistries.ITEMS.getValue(new ResourceLocation("immersiveengineering", "hammer"));
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(hammer));
        int tick = 0;
        for (var kind : Power.Kind.values()) for (var front : Direction.Plane.HORIZONTAL)
            h.runAfterDelay(++tick, () -> exercise(h, player, kind, front));
        h.runAfterDelay(tick + 1, h::succeed);
    }

    private static void exercise(GameTestHelper h, Player player, Power.Kind kind, Direction front) {
        var world = h.getLevel();
        var shape = PlantStructure.of(kind);
        var root = h.absolutePos(new BlockPos(14, 1, 5));
        var trigger = shape.tower == null ? root.relative(front.getCounterClockWise()) : root;
        String label = kind + " " + front;
        var materials = new LinkedHashMap<BlockPos, Block>();
        materials.put(root, PlantAssembly.material(kind, -1));
        for (int i = shape.start; i < shape.end; i++) if (shape.contains(i)) {
            var pos = root.offset(PlantStructure.offset(front, i));
            h.assertTrue(materials.put(pos, PlantAssembly.material(kind, i)) == null, "overlap " + label);
        }
        int count = switch (kind) {
            case SOLID_COMBUSTOR, LIQUID_COMBUSTOR, GAS_COMBUSTOR -> 27;
            case LP_BOILER, HP_BOILER -> 48;
            case LP_TURBINE, HP_TURBINE -> 45;
            case COOLING_TOWER -> 92;
            case ELECTRIC_COOLING_TOWER -> 25;
        };
        h.assertTrue(materials.size() == count, "wrong material count " + label);
        materials.forEach((pos, block) -> {
            h.assertTrue("immersiveengineering".equals(ForgeRegistries.BLOCKS.getKey(block).getNamespace()),
                "non-IE material " + label + " at " + pos);
            world.setBlockAndUpdate(pos, block.defaultBlockState());
        });
        h.assertTrue(world.getBlockState(trigger).is(ForgeRegistries.BLOCKS.getValue(
            new ResourceLocation("immersiveengineering", "rs_engineering"))), "wrong hammer target " + label);
        var hit = new BlockHitResult(trigger.getCenter(), front, trigger, false);
        var context = new UseOnContext(player, InteractionHand.MAIN_HAND, hit);
        var hammer = player.getMainHandItem();
        // Use the complete IE hammer dispatch, including all other registered multiblocks.
        var wrong = root.above();
        world.setBlockAndUpdate(wrong, Blocks.STONE.defaultBlockState());
        hammer.getItem().onItemUseFirst(hammer, context);
        materials.forEach((pos, block) -> h.assertTrue(world.getBlockState(pos).is(pos.equals(wrong) ? Blocks.STONE : block),
            "failed match changed blocks " + label + " at " + pos));
        world.setBlockAndUpdate(wrong, materials.get(wrong).defaultBlockState());
        h.assertTrue(hammer.getItem().onItemUseFirst(hammer, context).consumesAction()
                && world.getBlockEntity(root) instanceof Plant plant && plant.kind == kind
                && plant.getBlockState().getValue(PlantBlock.FORMED) && plant.getBlockState().getValue(FACING) == front,
            "wrong machine or facing " + label);
        // Exercise removal of both the internal origin and an ordinary part.
        var broken = front.getAxis() == Direction.Axis.X ? root : wrong;
        world.removeBlock(broken, false);
        materials.forEach((pos, block) -> {
            h.assertTrue(world.getBlockState(pos).is(pos.equals(broken) ? Blocks.AIR : block),
                "wrong dismantled material " + label + " at " + pos);
            world.removeBlock(pos, false);
        });
    }
}
