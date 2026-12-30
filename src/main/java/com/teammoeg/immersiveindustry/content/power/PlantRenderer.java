package com.teammoeg.immersiveindustry.content.power;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.teammoeg.immersiveindustry.IIMain;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;

/** Front-facing details use the same 16 pixels per block coordinate frame as PlantEffects. */
final class PlantRenderer implements BlockEntityRenderer<Plant> {
    private static final RenderType DETAIL = texture("detail");
    private static final RenderType ROTOR = texture("rotor");

    private static RenderType texture(String name) {
        return RenderType.entityCutoutNoCull(new ResourceLocation(IIMain.MODID, "textures/block/power/" + name + ".png"));
    }

    @Override
    public void render(Plant plant, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var state = plant.getBlockState();
        if (!state.getValue(PlantBlock.FORMED)) return;
        boolean on = plant.running();
        float time = ((plant.getLevel().getGameTime() + plant.getBlockPos().asLong()) & 4095) + partial;
        float phase = plant.rotorPhase + (on ? partial * PlantEffects.speed(plant.kind) : 0);
        pose.pushPose();
        pose.translate(.5, 0, .5);
        pose.mulPose(Axis.YP.rotationDegrees(180 - state.getValue(HorizontalDirectionalBlock.FACING).toYRot()));
        pose.scale(1/16f, 1/16f, 1/16f);
        pose.translate(0, 0, -8);

        VertexConsumer detail = buffers.getBuffer(DETAIL);
        // Pilot lamp sits above the port so the pump flange does not cover it.
        quad(pose, detail, 5.5f, 13.5f, -.05f, 2, 2, on ? 0x81ed82 : 0x873b2f,
            on ? LightTexture.FULL_BRIGHT : light, overlay);
        switch (plant.kind) {
            case SOLID_COMBUSTOR -> {
                if (on) fire(pose, detail, -30, 19, 1.96f, 13, 2, time, false, overlay);
            }
            case LIQUID_COMBUSTOR -> {
                if (on) for (int i=0; i<3; i++)
                    fire(pose, detail, -29, 13+4*i, .96f, 11, 1, time+3*i, false, overlay);
            }
            case GAS_COMBUSTOR -> {
                if (on) {
                    fire(pose, detail, -31, 18, .96f, 4, 1, time, true, overlay);
                    fire(pose, detail, -19, 18, .96f, 4, 1, time+2, true, overlay);
                }
            }
            case LP_BOILER, HP_BOILER -> {
                boolean high = plant.kind == Power.Kind.HP_BOILER;
                pose.pushPose();
                pose.translate(high ? -18 : 0, high ? 35 : 27, high ? .96 : 2.96);
                // Mechanical telltale only, not a simulated pressure reading.
                float angle = on ? (high ? 47 : 12) + 3 * Mth.sin(time*.64f) : -68;
                pose.mulPose(Axis.ZP.rotationDegrees(angle));
                quad(pose, detail, 0, 1.2f, 0, .68f, 2.4f, 0x382b22, light, overlay);
                quad(pose, detail, 0, 0, -.025f, 1, 1, 0x812e1b, light, overlay);
                pose.popPose();
            }
            case LP_TURBINE, HP_TURBINE -> {
                boolean high = plant.kind == Power.Kind.HP_TURBINE;
                pose.translate(-18, 25, high ? 4.92 : 3.92);
                pose.mulPose(Axis.ZP.rotationDegrees(phase));
                int diameter = high ? 26 : 36;
                quad(pose, buffers.getBuffer(ROTOR), 0, 0, 0, diameter, diameter, 0xffffff, light, overlay);
            }
            case ELECTRIC_COOLING_TOWER -> {
                pose.translate(0, 47.04, 24);
                pose.mulPose(Axis.XP.rotationDegrees(90));
                pose.mulPose(Axis.ZP.rotationDegrees(phase));
                quad(pose, buffers.getBuffer(ROTOR), 0, 0, 0, 38, 38, 0xffffff, light, overlay);
            }
            case COOLING_TOWER -> { /* Natural draft is visible through the plume and falling water. */ }
        }
        pose.popPose();
    }

    private static void fire(PoseStack pose, VertexConsumer out, int x, int y, float z, int width, int height,
                             float time, boolean gas, int overlay) {
        for (int i=0; i<width; i++) {
            float wave = .5f + .3f*Mth.sin(time*.93f + i*.76f) + .2f*Mth.sin(time*1.72f - i*.38f);
            int brightness = (int)(wave*94);
            int color = gas ? 0x399bff + (brightness<<8) : 0xff6216 + (brightness<<8);
            quad(pose, out, x+i+.5f, y+height*.5f, z, 1, height, color, LightTexture.FULL_BRIGHT, overlay);
        }
    }

    private static void quad(PoseStack pose, VertexConsumer out, float x, float y, float z, float w, float h,
                             int color, int light, int overlay) {
        var transform = pose.last();
        for (int i=0; i<4; i++) {
            int u = i==0 || i==3 ? 0 : 1, v = i<2 ? 0 : 1;
            out.vertex(transform.pose(), x+(.5f-u)*w, y+(.5f-v)*h, z)
                .color(color>>16 & 255, color>>8 & 255, color & 255, 255)
                .uv(u,v).overlayCoords(overlay).uv2(light).normal(transform.normal(),0,0,-1).endVertex();
        }
    }
}
