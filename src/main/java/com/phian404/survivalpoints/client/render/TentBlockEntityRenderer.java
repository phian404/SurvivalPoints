package com.phian404.survivalpoints.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.phian404.survivalpoints.camp.block.TentBlock;
import com.phian404.survivalpoints.camp.blockentity.TentBlockEntity;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.model.Material;
import net.minecraft.core.Direction;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.client.renderer.MultiBufferSource;
import com.mojang.blaze3d.vertex.VertexConsumer;

/**
 * Renders only the two bed-textured cuboids. The remaining tent geometry is
 * rendered by the normal baked block model and does not require a BER.
 */
public final class TentBlockEntityRenderer implements BlockEntityRenderer<TentBlockEntity> {
    private static final Material WHITE_BED = Sheets.BED_TEXTURES[DyeColor.WHITE.getId()];

    // BlockFaceUV coordinates are expressed in the model's 0..16 UV space.
    private static final float MODEL_UV_SIZE = 16.0F;

    public TentBlockEntityRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(TentBlockEntity blockEntity, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        BlockState state = blockEntity.getBlockState();
        Direction facing = state.hasProperty(TentBlock.FACING)
                ? state.getValue(TentBlock.FACING)
                : Direction.NORTH;

        float rotation = switch (facing) {
            case EAST -> -90.0F;
            case SOUTH -> 180.0F;
            case WEST -> 90.0F;
            default -> 0.0F;
        };

        poseStack.pushPose();
        poseStack.translate(0.5D, 0.0D, 0.5D);
        poseStack.mulPose(Axis.YP.rotationDegrees(rotation));
        poseStack.translate(-0.5D, 0.0D, -0.5D);

        VertexConsumer consumer = WHITE_BED.buffer(bufferSource, RenderType::entityCutoutNoCull);

        // These are the two original #3 elements from tent_base.json.
        // UV rectangles and per-face rotations are copied from the Blockbench source.
        renderBox(poseStack, consumer, packedLight, packedOverlay,
                0, 1, 9, 16, 2, 25,
                new FaceUv(
                        new float[]{5.5F, 6.5F, 9.5F, 6.75F},
                        new float[]{6.25F, 1.5F, 6.5F, 5.5F}, 270,
                        new float[]{1.5F, 1.25F, 5.5F, 1.5F},
                        new float[]{6.25F, 1.5F, 6.5F, 5.5F}, 90,
                        new float[]{1.5F, 1.5F, 5.5F, 5.5F}, 180,
                        new float[]{0, 0, 4, 4}
                ));

        // Pillow end: rotate its top-face UV in the opposite direction from the previous attempt.
        renderBox(poseStack, consumer, packedLight, packedOverlay,
                0, 1, -7, 16, 2, 9,
                new FaceUv(
                        new float[]{5.5F, 6.0F, 9.5F, 6.25F},
                        new float[]{5.5F, 6.5F, 9.5F, 6.75F},
                        new float[]{5.5F, 6.5F, 9.5F, 6.75F},
                        new float[]{5.5F, 6.5F, 9.5F, 6.75F},
                        new float[]{1.5F, 7.0F, 5.5F, 11.0F}, 180,
                        new float[]{0, 0, 4, 4}
                ));

        poseStack.popPose();
    }

    private static void renderBox(PoseStack poseStack, VertexConsumer consumer,
                                  int light, int overlay,
                                  float x1, float y1, float z1,
                                  float x2, float y2, float z2,
                                  FaceUv uv) {
        PoseStack.Pose pose = poseStack.last();

        face(pose, consumer, light, overlay,
                new float[][]{{x1,y2,z1},{x2,y2,z1},{x2,y1,z1},{x1,y1,z1}},
                uv.north, 0, 0, 0, -1);
        face(pose, consumer, light, overlay,
                new float[][]{{x2,y2,z1},{x2,y2,z2},{x2,y1,z2},{x2,y1,z1}},
                uv.east, uv.eastRotation, 1, 0, 0);
        face(pose, consumer, light, overlay,
                new float[][]{{x2,y2,z2},{x1,y2,z2},{x1,y1,z2},{x2,y1,z2}},
                uv.south, 0, 0, 0, 1);
        face(pose, consumer, light, overlay,
                new float[][]{{x1,y2,z2},{x1,y2,z1},{x1,y1,z1},{x1,y1,z2}},
                uv.west, uv.westRotation, -1, 0, 0);
        face(pose, consumer, light, overlay,
                new float[][]{{x1,y2,z1},{x1,y2,z2},{x2,y2,z2},{x2,y2,z1}},
                uv.up, uv.upRotation, 0, 1, 0);
        face(pose, consumer, light, overlay,
                new float[][]{{x1,y1,z1},{x1,y1,z2},{x2,y1,z2},{x2,y1,z1}},
                uv.down, 0, 0, -1, 0);
    }

    private static void face(PoseStack.Pose pose, VertexConsumer consumer,
                             int light, int overlay, float[][] vertices,
                             float[] uv, int rotation, float nx, float ny, float nz) {
        for (int i = 0; i < 4; i++) {
            // Match Minecraft's BlockFaceUV#getU/getV corner selection exactly.
            int shiftedIndex = (i + rotation / 90) & 3;
            float u = shiftedIndex == 0 || shiftedIndex == 1 ? uv[0] : uv[2];
            float v = shiftedIndex == 0 || shiftedIndex == 3 ? uv[1] : uv[3];

            consumer.vertex(pose.pose(), vertices[i][0] / 16.0F, vertices[i][1] / 16.0F,
                            vertices[i][2] / 16.0F)
                    .color(255, 255, 255, 255)
                    .uv(u / MODEL_UV_SIZE, v / MODEL_UV_SIZE)
                    .overlayCoords(overlay)
                    .uv2(light)
                    .normal(pose.normal(), nx, ny, nz)
                    .endVertex();
        }
    }

    private record FaceUv(float[] north, float[] east, int eastRotation,
                          float[] south, float[] west, int westRotation,
                          float[] up, int upRotation, float[] down) {
        private FaceUv(float[] north, float[] east, float[] south, float[] west,
                       float[] up, int upRotation, float[] down) {
            this(north, east, 0, south, west, 0, up, upRotation, down);
        }
    }
}
