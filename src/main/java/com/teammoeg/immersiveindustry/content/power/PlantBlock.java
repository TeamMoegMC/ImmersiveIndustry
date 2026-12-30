package com.teammoeg.immersiveindustry.content.power;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.fluids.FluidUtil;
import static net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING;

final class PlantBlock extends BaseEntityBlock {
    static final BooleanProperty FORMED = BooleanProperty.create("formed");
    static final BooleanProperty RUNNING = BooleanProperty.create("running");
    final PlantStructure layout;
    final Power.Kind kind;

    PlantBlock(Power.Kind kind) {
        super(Properties.of().strength(4, 12).sound(SoundType.METAL).noOcclusion().pushReaction(PushReaction.BLOCK));
        this.kind = kind;
        layout = PlantStructure.of(kind);
        registerDefaultState(defaultBlockState().setValue(FORMED, false).setValue(RUNNING, false));
    }

    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, FORMED, RUNNING);
    }

    @Override public java.util.List<ItemStack> getDrops(BlockState state,
            net.minecraft.world.level.storage.loot.LootParams.Builder params) {
        return PlantAssembly.anchor(kind).defaultBlockState().getDrops(params);
    }

    @Override public ItemStack getCloneItemStack(BlockGetter level, BlockPos pos, BlockState state) {
        return new ItemStack(PlantAssembly.anchor(kind));
    }

    public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new Plant(pos, state); }

    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return createTickerHelper(type, Power.entity.get(), (l, p, s, machine) -> {
            if (l.isClientSide) PlantEffects.tick(l, p, s, machine);
            else machine.tick();
        });
    }

    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!state.getValue(FORMED) || !(level.getBlockEntity(pos) instanceof Plant plant))
            return InteractionResult.PASS;
        ItemStack held = player.getItemInHand(hand);
        if (held.isEmpty() && !player.isShiftKeyDown()) {
            if (!level.isClientSide)
                net.minecraftforge.network.NetworkHooks.openScreen((net.minecraft.server.level.ServerPlayer) player,
                    new SimpleMenuProvider((id, inv, user) -> new PlantMenu(id, inv, plant), getName()), pos);
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (!held.isEmpty() && FluidUtil.getFluidHandler(held).isPresent()) {
            var inlet = plant.getCapability(ForgeCapabilities.FLUID_HANDLER, hit.getDirection());
            if (!inlet.isPresent()) return InteractionResult.PASS;
            if (!level.isClientSide) inlet.ifPresent(port -> FluidUtil.interactWithFluidHandler(player, hand, port));
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        return InteractionResult.PASS;
    }

    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!level.isClientSide && !state.is(next.getBlock()) && layout != null && state.getValue(FORMED))
            layout.release(level, pos, state);
        if (!level.isClientSide && !state.is(next.getBlock()) && level.getBlockEntity(pos) instanceof Plant plant) {
            popResource(level, pos, plant.fuel.getStackInSlot(0));
            popResource(level, pos, plant.salt.getStackInSlot(0));
            if (!plant.batch.isCombustor()) popResource(level, pos, plant.frozen.getStackInSlot(0));
            int limit = plant.frozen.getSlotLimit(0);
            for (int n = plant.bufferedSaltItems(); n > 0; n -= limit)
                popResource(level, pos, new ItemStack(Power.FROZEN_SALT.get(), Math.min(n, limit)));
        }
        super.onRemove(state, level, pos, next, moving);
    }
}
