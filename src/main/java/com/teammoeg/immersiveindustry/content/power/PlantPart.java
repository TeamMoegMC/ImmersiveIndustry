package com.teammoeg.immersiveindustry.content.power;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;

import static net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING;

/** The controller renders the OBJ. Parts retain collision, selection and steel drops. */
class PlantPart extends Block {
    static final IntegerProperty INDEX = IntegerProperty.create("part", 1, 261);

    PlantPart() {
        super(Properties.of().strength(4, 12).sound(SoundType.METAL).noOcclusion()
            .pushReaction(PushReaction.BLOCK).randomTicks());
    }

    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, INDEX);
    }

    public RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }

    @Override
    public java.util.List<net.minecraft.world.item.ItemStack> getDrops(BlockState state,
            net.minecraft.world.level.storage.loot.LootParams.Builder params) {
        return PlantStructure.material(state.getValue(INDEX)).defaultBlockState().getDrops(params);
    }

    @Override public ItemStack getCloneItemStack(BlockGetter level, BlockPos pos, BlockState state) {
        return new ItemStack(PlantStructure.material(state.getValue(INDEX)));
    }

    BlockPos origin(BlockState state, BlockPos p) {
        return p.subtract(PlantStructure.offset(state.getValue(FACING), state.getValue(INDEX)));
    }

    boolean belongs(BlockState state, BlockState controller) {
        return controller.getBlock() instanceof PlantBlock machine && machine.layout != null
            && controller.getValue(PlantBlock.FORMED) && state.getValue(FACING) == controller.getValue(FACING)
            && machine.layout.contains(state.getValue(INDEX));
    }

    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        // Only forward requests to open the menu. Relaying held items would let any
        // casing on the front row act as the tower's water inlet.
        if (!player.getItemInHand(hand).isEmpty() || player.isShiftKeyDown()) return InteractionResult.PASS;
        BlockPos root = origin(state, pos);
        if (!level.hasChunkAt(root)) return InteractionResult.PASS;
        BlockState controller = level.getBlockState(root);
        if (!belongs(state, controller)) return InteractionResult.PASS;
        return controller.use(level, player, hand, hit.withPosition(root));
    }

    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        super.onRemove(state, level, pos, next, moving);
        if (level.isClientSide || next.is(this)) return;
        BlockPos root = origin(state, pos);
        if (!level.hasChunkAt(root)) return;
        BlockState controller = level.getBlockState(root);
        if (!belongs(state, controller)) return;
        var layout = ((PlantBlock)controller.getBlock()).layout;
        if (!layout.migratesPart(state, next)) layout.release(level, root, controller);
    }

    // Recover an orphan if its controller was removed while this chunk was unloaded.
    public void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource rng) {
        BlockPos root = origin(state, pos);
        if (level.hasChunkAt(root) && !belongs(state, level.getBlockState(root)))
            level.setBlockAndUpdate(pos, PlantStructure.material(state.getValue(INDEX)).defaultBlockState());
    }
}
