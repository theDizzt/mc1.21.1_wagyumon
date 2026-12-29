package com.wagyumon.client.signboard;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.wagyumon.feature.signboard.SignBoardBlock;
import com.wagyumon.feature.signboard.SignBoardEntity;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.Minecraft;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class SignBoardRenderer implements BlockEntityRenderer<SignBoardEntity> {
    private static final float BOARD_DEPTH = 0.06f;
    private static final ResourceLocation WHITE = ResourceLocation.fromNamespaceAndPath("wagyumon", "textures/signboard/white.png");
    public SignBoardRenderer(BlockEntityRendererProvider.Context context) {}
    @Override public void render(SignBoardEntity entity, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var visual = entity.localSpec() == null ? ClientSignBoards.get(entity.visualId()) : ClientSignBoards.localVisual(entity);
        if (visual == null && entity.localSpec() == null) visual = ClientSignBoards.get(entity.design());
        if (visual == null) return;
        var d = visual.getDesign();
        float w = d.getWidth(), h = d.getHeight(), front = d.getDepth()/2, back = -front;
        // The sign can be far bigger than its block, so it renders off-screen (no vanilla culling): skip it here when
        // it lies wholly behind the camera, and draw only the side faces that face the camera.
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        var pos = entity.getBlockPos();
        var facing = entity.getBlockState().getValue(SignBoardBlock.FACING);
        float yaw = facing.toYRot();
        // Local +X is right when looking at the front, +Z points out of the sign.
        float dx = facing.getStepZ() * entity.offsetX() + facing.getStepX() * entity.offsetZ();
        float dz = -facing.getStepX() * entity.offsetX() + facing.getStepZ() * entity.offsetZ();
        Vector3f eye = new Vector3f((float) (camera.getPosition().x - (pos.getX() + 0.5)), (float) (camera.getPosition().y - pos.getY()),
                (float) (camera.getPosition().z - (pos.getZ() + 0.5)));
        eye.sub(dx, entity.offsetY(), dz);
        Vector3f look = camera.getLookVector();
        float radius = (float) Math.sqrt(w * w / 4 + h * h / 4) + front + 0.5f;
        float toCentreX = -eye.x(), toCentreY = h / 2 - eye.y(), toCentreZ = -eye.z();
        if (toCentreX * look.x() + toCentreY * look.y() + toCentreZ * look.z() < -radius) return;
        // Camera in the sign's own frame (the inverse of the facing rotation applied below).
        new Quaternionf().rotationY(yaw * ((float) Math.PI / 180f)).transform(eye);
        float ex = eye.x(), ey = eye.y(), ez = eye.z();
        pose.pushPose();
        pose.translate(0.5 + dx, entity.offsetY(), 0.5 + dz);
        pose.mulPose(Axis.YP.rotationDegrees(-yaw));
        int illumination = d.getEmissive() ? LightTexture.FULL_BRIGHT : light;
        // The block can override the design's backing board (on/off) and its colour.
        boolean board = switch (entity.board()) { case "on" -> true; case "off" -> false; default -> d.getBoard(); };
        if (entity.getBlockState().getValue(SignBoardBlock.WALL)) {
            // Leave a small gap to avoid coincident faces, including on signs without a backing.
            back = -0.5f + 0.001f + (board ? BOARD_DEPTH : 0f);
            front = back + d.getDepth();
        }
        if (board) {
            VertexConsumer solid = buffers.getBuffer(RenderType.entityCutoutNoCull(WHITE));
            int color = entity.boardColor() >= 0 ? 0xFF000000 | entity.boardColor() : d.getBoardColor();
            float z0 = back - BOARD_DEPTH, z1 = back - 0.001f;
            quad(solid, pose, -w/2,0,z1, w/2,0,z1, w/2,h,z1, -w/2,h,z1, 0,0,1,color,light);
            quad(solid, pose, w/2,0,z0, -w/2,0,z0, -w/2,h,z0, w/2,h,z0, 0,0,-1,color,light);
            quad(solid, pose, -w/2,0,z0, -w/2,0,z1, -w/2,h,z1, -w/2,h,z0, -1,0,0,color,light);
            quad(solid, pose, w/2,0,z1, w/2,0,z0, w/2,h,z0, w/2,h,z1, 1,0,0,color,light);
            quad(solid, pose, -w/2,h,z1, w/2,h,z1, w/2,h,z0, -w/2,h,z0, 0,1,0,color,light);
            quad(solid, pose, -w/2,0,z0, w/2,0,z0, w/2,0,z1, -w/2,0,z1, 0,-1,0,color,light);
        }
        VertexConsumer vertices = buffers.getBuffer(RenderType.entityCutoutNoCull(visual.getTexture()));
        // Front and rear silhouettes are cut out by the exact same binary-alpha texture as the side mesh.
        if (ez > back) {
            vertex(vertices,pose,-w/2,0,front,0,1,0,0,1,0xFFFFFFFF,illumination);
            vertex(vertices,pose,w/2,0,front,1,1,0,0,1,0xFFFFFFFF,illumination);
            vertex(vertices,pose,w/2,h,front,1,0,0,0,1,0xFFFFFFFF,illumination);
            vertex(vertices,pose,-w/2,h,front,0,0,0,0,1,0xFFFFFFFF,illumination);
        }
        if (ez < front) {
            vertex(vertices,pose,w/2,0,back,1,1,0,0,-1,0xFFCCCCCC,illumination);
            vertex(vertices,pose,-w/2,0,back,0,1,0,0,-1,0xFFCCCCCC,illumination);
            vertex(vertices,pose,-w/2,h,back,0,0,0,0,-1,0xFFCCCCCC,illumination);
            vertex(vertices,pose,w/2,h,back,1,0,0,0,-1,0xFFCCCCCC,illumination);
        }
        for (var edge : visual.getMesh().edges) {
            float x1 = (edge.x1()-0.5f)*w, x2 = (edge.x2()-0.5f)*w;
            float y1 = (1-edge.y1())*h, y2 = (1-edge.y2())*h;
            // Back-face cull: a side faces +x/-x (vertical edge) or +y/-y (horizontal edge); skip it when the camera is
            // behind its plane. The small margin keeps faces seen exactly edge-on from popping.
            if (edge.nx() != 0 ? (ex - x1) * edge.nx() < -0.01f : (ey - y1) * edge.ny() < -0.01f) continue;
            int shade = edge.ny() > 0 ? 0xFFE5E5E5 : edge.ny() < 0 ? 0xFF888888 : 0xFFBBBBBB;
            vertex(vertices,pose,x1,y1,front,edge.u1(),edge.v1(),edge.nx(),edge.ny(),0,shade,illumination);
            vertex(vertices,pose,x2,y2,front,edge.u2(),edge.v2(),edge.nx(),edge.ny(),0,shade,illumination);
            vertex(vertices,pose,x2,y2,back,edge.u2(),edge.v2(),edge.nx(),edge.ny(),0,shade,illumination);
            vertex(vertices,pose,x1,y1,back,edge.u1(),edge.v1(),edge.nx(),edge.ny(),0,shade,illumination);
        }
        pose.popPose();
    }
    private static void vertex(VertexConsumer v, PoseStack p, float x,float y,float z,float u,float t,float nx,float ny,float nz,int color,int light) {
        v.addVertex(p.last(),x,y,z).setColor(color).setUv(u,t).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p.last(),nx,ny,nz);
    }
    private static void quad(VertexConsumer v, PoseStack p, float x1,float y1,float z1,float x2,float y2,float z2,
            float x3,float y3,float z3,float x4,float y4,float z4,float nx,float ny,float nz,int color,int light) {
        vertex(v,p,x1,y1,z1,0,1,nx,ny,nz,color,light); vertex(v,p,x2,y2,z2,1,1,nx,ny,nz,color,light);
        vertex(v,p,x3,y3,z3,1,0,nx,ny,nz,color,light); vertex(v,p,x4,y4,z4,0,0,nx,ny,nz,color,light);
    }
    @Override public boolean shouldRenderOffScreen(SignBoardEntity entity) { return true; }
    @Override public int getViewDistance() { return 64; }
}
