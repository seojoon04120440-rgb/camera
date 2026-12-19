package com.shutter_rig.client.bag;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.TexturedRenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.random.Random;

import com.shutter_rig.ShutterRigMod;
import com.shutter_rig.client.CameraBodyRenderer;

/**
 * 메고 있는 카메라 가방: 오른 어깨에서 가슴을 가로질러 왼쪽 엉덩이 앞의 가방으로 이어지는 크로스백 끈.
 * 몸통(ModelPart body) 좌표를 따라가므로 웅크리기 · 카메라 자세에서도 몸에 붙어 있습니다. 상의 갑옷이 있으면 그 바깥으로.
 *
 * <p>모델 좌표: 1 = 1px, y 아래쪽, 앞 = -z, 플레이어 왼쪽 = +x.
 */
public class CameraBagFeatureRenderer extends FeatureRenderer<AbstractClientPlayerEntity, PlayerEntityModel<AbstractClientPlayerEntity>> {
	public static final Identifier WORN_MODEL = ShutterRigMod.id("item/rig/camera_bag_worn");
	private static final Identifier STRAP = ShutterRigMod.id("item/rig/bag_strap");
	private static final float WIDTH = 1.5f;
	private static final float THICK = 0.28f;
	private static final Direction[] FACES = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, null};
	private static final Random RANDOM = Random.create();

	public CameraBagFeatureRenderer(FeatureRendererContext<AbstractClientPlayerEntity, PlayerEntityModel<AbstractClientPlayerEntity>> context) {
		super(context);
	}

	@Override
	public void render(MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light, AbstractClientPlayerEntity player,
			float limbAngle, float limbDistance, float tickDelta, float animationProgress, float headYaw, float headPitch) {
		if (player.isInvisible() || !ClientBag.isWorn(player.getUuid())) {
			return;
		}
		MinecraftClient mc = MinecraftClient.getInstance();
		boolean armor = !player.getEquippedStack(EquipmentSlot.CHEST).isEmpty();
		float o = armor ? 1.1f : 0.32f;   // 스킨 겉옷 층(0.25) 바깥
		float zf = -2.0f - o, zb = 2.0f + o, xs = 4.0f + o, yt = -o;
		float sx = -2.6f;
		int overlay = OverlayTexture.DEFAULT_UV;

		matrices.push();
		this.getContextModel().body.rotate(matrices);
		Sprite strap = mc.getSpriteAtlas(PlayerScreenHandler.BLOCK_ATLAS_TEXTURE).apply(STRAP);
		VertexConsumer vc = vertexConsumers.getBuffer(RenderLayer.getEntityCutoutNoCull(PlayerScreenHandler.BLOCK_ATLAS_TEXTURE));
		MatrixStack.Entry e = matrices.peek();
		// 어깨 위 → 앞(가슴을 가로질러 가방 안쪽 끝) / 뒤(등을 가로질러 왼쪽 엉덩이) → 옆구리 → 가방 바깥 끝
		strap(e, vc, strap, light, overlay, new Vector3f(sx, yt, zf - 0.2f), new Vector3f(sx, yt, zb + 0.2f), new Vector3f(0, -1, 0));
		strap(e, vc, strap, light, overlay, new Vector3f(sx, yt, zf), new Vector3f(0.6f, 9.4f, zf), new Vector3f(0, 0, -1));
		strap(e, vc, strap, light, overlay, new Vector3f(sx, yt, zb), new Vector3f(xs, 9.7f, zb), new Vector3f(0, 0, 1));
		strap(e, vc, strap, light, overlay, new Vector3f(xs, 9.7f, zb + 0.2f), new Vector3f(xs, 9.7f, zf - 1.0f), new Vector3f(1, 0, 0));

		// 가방 몸체 (구운 모델, 폭 4.6px, 윗변 y 8.8, 등판이 몸 앞면에 닿게)
		BakedModel model = mc.getBakedModelManager().getModel(WORN_MODEL);
		float[] b = CameraBodyRenderer.bounds(model);
		float mw = Math.max(0.01f, b[3] - b[0]), mh = b[4] - b[1], md = b[5] - b[2];
		float s = 4.6f / mw;
		matrices.translate(2.4f / 16f, (8.8f + mh * s / 2f) / 16f, (zf - md * s / 2f) / 16f);
		matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(180.0f));
		matrices.scale(s, s, s);
		matrices.translate(-(b[0] + b[3]) / 32f, -(b[1] + b[4]) / 32f, -(b[2] + b[5]) / 32f);
		VertexConsumer bag = vertexConsumers.getBuffer(TexturedRenderLayers.getEntityCutout());
		MatrixStack.Entry be = matrices.peek();
		for (Direction face : FACES) {
			RANDOM.setSeed(42L);
			for (BakedQuad quad : model.getQuads(null, face, RANDOM)) {
				bag.quad(be, quad, 1.0f, 1.0f, 1.0f, light, overlay);
			}
		}
		matrices.pop();
	}

	/** 면 n 위에 놓인 납작한 끈 (a → b, 폭 WIDTH, 두께 THICK 은 n 쪽으로). */
	private static void strap(MatrixStack.Entry e, VertexConsumer vc, Sprite sp, int light, int overlay, Vector3f a, Vector3f b, Vector3f n) {
		Vector3f d = new Vector3f(b).sub(a);
		float len = d.length();
		if (len < 1.0E-4f) {
			return;
		}
		d.div(len);
		Vector3f side = new Vector3f(d).cross(n).normalize().mul(WIDTH / 2f);
		Vector3f up = new Vector3f(n).mul(THICK);
		Vector3f a0 = new Vector3f(a).sub(side), a1 = new Vector3f(a).add(side);
		Vector3f b0 = new Vector3f(b).sub(side), b1 = new Vector3f(b).add(side);
		Vector3f a0u = new Vector3f(a0).add(up), a1u = new Vector3f(a1).add(up);
		Vector3f b0u = new Vector3f(b0).add(up), b1u = new Vector3f(b1).add(up);
		float u0 = sp.getFrameU(0), u1 = sp.getFrameU(4), uE = sp.getFrameU(0.5);
		float v0 = sp.getFrameV(0), v1 = sp.getFrameV(Math.min(16.0, len * 1.6));
		Vector3f sn = new Vector3f(side).normalize();
		Vector3f nn = new Vector3f(n).normalize();
		quad(e, vc, light, overlay, a0u, a1u, b1u, b0u, u0, u1, v0, v1, nn);                     // 바깥면
		quad(e, vc, light, overlay, a0, b0, b1, a1, u0, u1, v0, v1, new Vector3f(nn).negate());   // 안쪽 면
		quad(e, vc, light, overlay, a1, b1, b1u, a1u, u0, uE, v0, v1, sn);                       // 옆
		quad(e, vc, light, overlay, a0, a0u, b0u, b0, u0, uE, v0, v1, new Vector3f(sn).negate());
		quad(e, vc, light, overlay, a0, a1, a1u, a0u, u0, u1, v0, sp.getFrameV(0.5), new Vector3f(d).negate()); // 끝
		quad(e, vc, light, overlay, b0, b0u, b1u, b1, u0, u1, v0, sp.getFrameV(0.5), d);
	}

	private static void quad(MatrixStack.Entry e, VertexConsumer vc, int light, int overlay, Vector3f p0, Vector3f p1, Vector3f p2, Vector3f p3,
			float u0, float u1, float v0, float v1, Vector3f n) {
		Matrix4f pos = e.getPositionMatrix();
		Matrix3f nm = e.getNormalMatrix();
		vertex(vc, pos, nm, p0, u0, v0, light, overlay, n);
		vertex(vc, pos, nm, p1, u1, v0, light, overlay, n);
		vertex(vc, pos, nm, p2, u1, v1, light, overlay, n);
		vertex(vc, pos, nm, p3, u0, v1, light, overlay, n);
	}

	private static void vertex(VertexConsumer vc, Matrix4f pos, Matrix3f nm, Vector3f p, float u, float v, int light, int overlay, Vector3f n) {
		vc.vertex(pos, p.x / 16f, p.y / 16f, p.z / 16f).color(255, 255, 255, 255).texture(u, v).overlay(overlay).light(light)
				.normal(nm, n.x, n.y, n.z).next();
	}
}
