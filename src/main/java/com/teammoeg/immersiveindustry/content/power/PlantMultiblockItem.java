package com.teammoeg.immersiveindustry.content.power;

import blusunrize.immersiveengineering.api.multiblocks.blocks.registry.MultiblockItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;

import static net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING;

/** Debug placement uses the same front-centre trigger and formed parts as the hammer. */
public final class PlantMultiblockItem extends MultiblockItem {
    private final PlantStructure layout;

    PlantMultiblockItem(PlantBlock block) {
        super(block);
        layout = block.layout;
    }

    public AABB placementBounds(BlockPlaceContext context) {
        Direction front = context.getHorizontalDirection().getOpposite();
        return AABB.of(layout.bounds(layout.originFromTrigger(context.getClickedPos(), front), front));
    }

    @Override public InteractionResult place(BlockPlaceContext context) {
        Player player = context.getPlayer();
        if (player == null || !player.isCreative() || !player.mayBuild()) return InteractionResult.FAIL;
        Level level = context.getLevel();
        Direction front = context.getHorizontalDirection().getOpposite();
        BlockPos origin = layout.originFromTrigger(context.getClickedPos(), front);
        if (!layout.loaded(level, origin, front) || !canReplace(level, player, origin)
                || !layout.checkParts(level, origin, front, (pos, index) -> canReplace(level, player, pos)))
            return InteractionResult.FAIL;
        if (!level.isClientSide)
            layout.form(level, origin, getBlock().defaultBlockState().setValue(FACING, front));
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private boolean canReplace(Level level, Player player, BlockPos pos) {
        if (!level.isInWorldBounds(pos) || !level.mayInteract(player, pos)) return false;
        var state = level.getBlockState(pos);
        return state.canBeReplaced() && !state.hasBlockEntity()
            && level.isUnobstructed(getBlock().defaultBlockState(), pos, CollisionContext.empty());
    }
}
