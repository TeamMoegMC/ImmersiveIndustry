package com.teammoeg.immersiveindustry.content.power;

import blusunrize.immersiveengineering.api.multiblocks.ClientMultiblocks.MultiblockManualData;
import blusunrize.immersiveengineering.api.multiblocks.MultiblockHandler;
import com.teammoeg.immersiveindustry.IIMain;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.*;
import java.util.function.Consumer;
import static net.minecraft.core.Direction.*;
import static net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING;

/** All patterns use an IE redstone engineering block at the centre of the front foot. */
final class PlantAssembly implements MultiblockHandler.IMultiblock {
    private final Power.Kind kind;
    private final PlantStructure layout;
    private final ResourceLocation id;

    PlantAssembly(Power.Kind kind) {
        this.kind = kind;
        layout = PlantStructure.of(kind);
        id = new ResourceLocation(IIMain.MODID, "multiblocks/" + kind.name().toLowerCase(Locale.ROOT));
    }

    static Block ie(String name) {
        Block block = ForgeRegistries.BLOCKS.getValue(new ResourceLocation("immersiveengineering", name));
        if (block == null || block == net.minecraft.world.level.block.Blocks.AIR)
            throw new IllegalStateException("Missing IE structure material " + name);
        return block;
    }

    // The two towers have their origin at the hammer point. The seven rectangular
    // machines have a different IE component to its left, even at identical sizes.
    static Block anchor(Power.Kind kind) {
        return ie(switch (kind) {
            case SOLID_COMBUSTOR -> "blastbrick_reinforced";
            case LIQUID_COMBUSTOR -> "sheetmetal_copper";
            case GAS_COMBUSTOR -> "sheetmetal_aluminum";
            case LP_BOILER -> "light_engineering";
            case HP_BOILER -> "heavy_engineering";
            case LP_TURBINE -> "coil_mv";
            case HP_TURBINE -> "coil_hv";
            case COOLING_TOWER, ELECTRIC_COOLING_TOWER -> "rs_engineering";
        });
    }

    static Block material(Power.Kind kind, int index) {
        return index == -1 ? anchor(kind) : PlantStructure.material(index);
    }

    @Override public ResourceLocation getUniqueName() { return id; }
    @Override public Block getBlock() { return Power.BLOCKS.get(kind.ordinal()).get(); }
    @Override public Component getDisplayName() { return getBlock().getName(); }
    @Override public boolean isBlockTrigger(BlockState state, Direction face, Level level) {
        return state.is(ie("rs_engineering"));
    }

    @Override public boolean createStructure(Level level, BlockPos hit, Direction front, Player player) {
        if (!front.getAxis().isHorizontal()) return false;
        BlockPos origin = layout.tower == null ? hit.relative(front.getClockWise()) : hit;
        return form(level, origin, front, player);
    }

    private boolean form(Level level, BlockPos origin, Direction front, Player player) {
        if (player == null || !player.mayBuild() || !level.hasChunkAt(origin)
                || !level.getBlockState(origin).is(anchor(kind)) || !level.mayInteract(player, origin)
                || !layout.loaded(level, origin, front) || !layout.check(level, origin, front, player)) return false;
        // Leave the world untouched until the complete pattern has matched. IE
        // will continue trying other registered multiblocks on a mismatch.
        if (!level.isClientSide) layout.form(level, origin, getBlock().defaultBlockState().setValue(FACING, front));
        return true;
    }

    // Used by the server test fixtures to assemble from a known origin.
    static boolean tryForm(Level level, BlockPos origin, Direction front, Player player) {
        for (Power.Kind kind : Power.Kind.values())
            if (new PlantAssembly(kind).form(level, origin, front, player)) return true;
        return false;
    }

    // IE manual coordinates have their front at +Z.
    @Override public BlockPos getTriggerOffset() { return new BlockPos(layout.width()/2, 0, layout.depth-1); }
    @Override public Vec3i getSize(Level level) { return new Vec3i(layout.width(), layout.height, layout.depth); }
    @Override public float getManualScale() { return layout.height > 4 ? 8 : 12; }

    @Override public List<StructureBlockInfo> getStructure(Level level) {
        BlockPos origin = new BlockPos(layout.tower == null ? 0 : layout.tower.radius, 0, layout.depth-1);
        List<StructureBlockInfo> blocks = new ArrayList<>();
        blocks.add(new StructureBlockInfo(origin, anchor(kind).defaultBlockState(), null));
        for (int i=layout.start; i<layout.end; i++) if (layout.contains(i))
            blocks.add(new StructureBlockInfo(origin.offset(PlantStructure.offset(SOUTH, i)),
                material(kind, i).defaultBlockState(), null));
        return blocks;
    }

    @Override public void disassemble(Level level, BlockPos pos, boolean mirrored, Direction direction) {
        if (level.isClientSide || mirrored || !direction.getAxis().isHorizontal()) return;
        Direction front = direction.getOpposite();
        BlockPos origin = pos.relative(front, layout.depth-1);
        if (layout.tower != null) origin = origin.relative(front.getCounterClockWise(), layout.tower.radius);
        BlockState state = level.getBlockState(origin);
        if (state.is(getBlock()) && state.getValue(FACING) == front && state.getValue(PlantBlock.FORMED))
            layout.release(level, origin, state);
    }

    @Override public void initializeClient(Consumer<MultiblockManualData> out) {
        out.accept(new MultiblockManualData() {
            @Override public NonNullList<ItemStack> getTotalMaterials() {
                Map<Block, Integer> counts = new LinkedHashMap<>();
                for (var part : getStructure(null)) counts.merge(part.state().getBlock(), 1, Integer::sum);
                NonNullList<ItemStack> list = NonNullList.create();
                counts.forEach((block, count) -> list.add(new ItemStack(block, count)));
                return list;
            }
            @Override public boolean canRenderFormedStructure() { return false; }
            @Override public void renderFormedStructure(com.mojang.blaze3d.vertex.PoseStack pose,
                    net.minecraft.client.renderer.MultiBufferSource buffer) {}
        });
    }
}
