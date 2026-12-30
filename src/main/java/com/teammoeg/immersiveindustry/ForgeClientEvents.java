package com.teammoeg.immersiveindustry;

import com.teammoeg.immersiveindustry.content.power.PlantMultiblockItem;
import com.teammoeg.immersiveindustry.mixin.MixinMultiblockPartBlockAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = IIMain.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public class ForgeClientEvents {
    
    @SubscribeEvent
    public static void renderMultiblockInHandBound(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        var minecraft = Minecraft.getInstance();
        var player = minecraft.player;
        if (player == null || !(minecraft.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return;
        var bounds = placementBounds(player, hit);
        if (bounds == null) return;
        var camera = event.getCamera().getPosition();
        var buffer = minecraft.renderBuffers().bufferSource().getBuffer(RenderType.LINES);
        LevelRenderer.renderLineBox(event.getPoseStack(), buffer, bounds.move(-camera.x(), -camera.y(), -camera.z()), 1, 1, 1, 1);
    }

    private static AABB placementBounds(Player player, BlockHitResult hit) {
        for (var hand : InteractionHand.values()) {
            var stack = player.getItemInHand(hand);
            if (stack.getItem() instanceof PlantMultiblockItem item && player.isCreative())
                return item.placementBounds(new BlockPlaceContext(player, hand, stack, hit));
            // A main-hand IE machine takes precedence over an off-hand power plant.
            if (stack.getItem() instanceof BlockItem block && block.getBlock() instanceof MixinMultiblockPartBlockAccess)
                break;
        }
        if (ForgeEvents.multiblockBound == null) return null;
        var pos = hit.getBlockPos().above();
        switch (player.getDirection()){
            case EAST -> pos = pos.east();
            case WEST -> pos = pos.south();
            case SOUTH -> pos = pos.east().south();
        }
        return ForgeEvents.multiblockBound.move(pos);
    }
}
