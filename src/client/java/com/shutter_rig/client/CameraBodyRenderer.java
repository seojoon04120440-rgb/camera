package com.shutter_rig.client;

import java.util.IdentityHashMap;
import java.util.Map;

import net.fabricmc.fabric.api.client.rendering.v1.BuiltinItemRendererRegistry;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.TexturedRenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.random.Random;

import com.shutter_rig.AttachmentItem;
import com.shutter_rig.BodySpec;
import com.shutter_rig.AttachmentSlot;
import com.shutter_rig.PartPlacement;
import com.shutter_rig.RigState;

/**
 * 모듈형 카메라 렌더러 (BuiltinItemRenderer).
 *
 * <p>camera_body.json 은 builtin/entity 로 디스플레이 변환만 정의하고, 실제 형상은
 * camera_body_base(바디) + 장착된 부착물 파츠 모델을 소켓 오프셋으로 옮겨 합성합니다.
 * GUI·액자·바닥 모드에서는 망원 렌즈·그립처럼 큰 조합도 칸 안에 들어오도록 자동으로 크기를 맞춥니다.
 */
public class CameraBodyRenderer implements BuiltinItemRendererRegistry.DynamicItemRenderer {
	private static final Direction[] FACES = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, null};
	private static final Random RANDOM = Random.create();
	private static final Map<BakedModel, float[]> BOUNDS = new IdentityHashMap<>();
	/** camera_body.json 디스플레이 변환이 기준으로 삼는 중심 (모델 픽셀). */
	public static final float[] BODY_CENTRE = {8.0f, 8.4f, 7.2f};
	/** 바디 + 기본 렌즈 조합의 최대 길이 (모델 픽셀). 이보다 크면 축소. */
	private static final float REFERENCE_EXTENT = 19.6f;
	private static BakedModel lastBody;

	@Override
	public void render(ItemStack stack, ModelTransformationMode mode, MatrixStack matrices, VertexConsumerProvider vertexConsumers,
			int light, int overlay) {
		if (mode.isFirstPerson() && ClientRigState.hideFirstPersonModel()) {
			return;   // 뷰파인더로 들여다보는 중에는 1인칭 모델 숨김
		}
		MinecraftClient mc = MinecraftClient.getInstance();
		BodySpec bodySpec = RigState.body(stack);
		BakedModel body = model(mc, bodySpec.model);
		checkReload(model(mc, ShutterRigClient.BODY_MODEL));
		VertexConsumer vc = vertexConsumers.getBuffer(TexturedRenderLayers.getEntityCutout());

		matrices.push();
		if (mode == ModelTransformationMode.GUI || mode == ModelTransformationMode.FIXED
				|| mode == ModelTransformationMode.GROUND || mode == ModelTransformationMode.NONE) {
			applyFit(fit(mc, stack), matrices);
		}
		if (mode.isFirstPerson()) {
			applyRecoil(matrices);
		}
		drawModel(body, matrices, vc, light, overlay);
		if (RigState.attachment(stack, AttachmentSlot.LENS) != null) {
			MonitorRig.drawLcd(matrices, vertexConsumers, MonitorFeed.isLiveFor(stack, mode), bodySpec);
		}
		for (AttachmentSlot slot : AttachmentSlot.VALUES) {
			AttachmentItem att = RigState.attachment(stack, slot);
			if (att == null) {
				continue;
			}
			PartPlacement s = PartPlacement.of(stack, slot, att);
			if (s == null) {
				continue;   // 렌즈 없이 필터만: 그리지 않음
			}
			matrices.push();
			applyPlacement(matrices, s);
			drawModel(model(mc, att.getPartModel()), matrices, vc, light, overlay);
			if (slot == AttachmentSlot.MONITOR && att.getSpec().liveView) {
				MonitorRig.drawScreen(matrices, vertexConsumers, MonitorFeed.isLiveFor(stack, mode), att.getSpec());
			}
			matrices.pop();
			if (slot == AttachmentSlot.MONITOR) {
				MonitorRig.drawCable(mc, matrices, vc, s, light, overlay, bodySpec, att.getSpec());
			}
		}
		matrices.pop();
	}

	/** pivot 기준으로 크기 조절: world = pivot + scale * (p + offset - pivot). */
	private static void applyPlacement(MatrixStack matrices, PartPlacement s) {
		matrices.translate(s.px() / 16.0f, s.py() / 16.0f, s.pz() / 16.0f);
		matrices.scale(s.scale(), s.scale(), s.scale());
		matrices.translate((s.ox() - s.px()) / 16.0f, (s.oy() - s.py()) / 16.0f, (s.oz() - s.pz()) / 16.0f);
	}

	private static BakedModel model(MinecraftClient mc, Identifier id) {
		return mc.getBakedModelManager().getModel(id);
	}

	/** 리소스 리로드로 모델 인스턴스가 바뀌면 경계 캐시를 비웁니다. */
	private static void checkReload(BakedModel body) {
		if (body != lastBody) {
			BOUNDS.clear();
			lastBody = body;
		}
	}

	private static void drawModel(BakedModel model, MatrixStack matrices, VertexConsumer vc, int light, int overlay) {
		MatrixStack.Entry entry = matrices.peek();
		for (Direction face : FACES) {
			RANDOM.setSeed(42L);
			for (BakedQuad quad : model.getQuads(null, face, RANDOM)) {
				vc.quad(entry, quad, 1.0f, 1.0f, 1.0f, light, overlay);
			}
		}
	}

	/** 셔터를 누른 직후 0.18초 동안 반동 (렌즈가 살짝 들리고 몸 쪽으로). */
	private static void applyRecoil(MatrixStack matrices) {
		double dt = (System.nanoTime() - ClientRigState.lastShotNanos) / 1.0E9;
		if (dt < 0.0 || dt > 0.18) {
			return;
		}
		float k = (float) ((1.0 - dt / 0.18) * (1.0 - dt / 0.18));
		float cx = BODY_CENTRE[0] / 16f, cy = BODY_CENTRE[1] / 16f, cz = BODY_CENTRE[2] / 16f;
		matrices.translate(0.0f, 0.0f, 0.035f * k);
		matrices.translate(cx, cy, cz);
		matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(5.5f * k));
		matrices.translate(-cx, -cy, -cz);
	}

	// ------------------------------------------------------------------------------------------
	// 자동 크기 맞춤

	/** scale + 조합 중심 (모델 픽셀). */
	public record Fit(float scale, float cx, float cy, float cz) {
	}

	public static Fit fit(MinecraftClient mc, ItemStack stack) {
		BakedModel body = model(mc, RigState.body(stack).model);
		checkReload(model(mc, ShutterRigClient.BODY_MODEL));
		float[] b = bounds(body).clone();
		for (AttachmentSlot slot : AttachmentSlot.VALUES) {
			AttachmentItem att = RigState.attachment(stack, slot);
			if (att == null) {
				continue;
			}
			PartPlacement s = PartPlacement.of(stack, slot, att);
			if (s == null) {
				continue;
			}
			float[] p = bounds(model(mc, att.getPartModel()));
			b[0] = Math.min(b[0], s.placeX(p[0]));
			b[1] = Math.min(b[1], s.placeY(p[1]));
			b[2] = Math.min(b[2], s.placeZ(p[2]));
			b[3] = Math.max(b[3], s.placeX(p[3]));
			b[4] = Math.max(b[4], s.placeY(p[4]));
			b[5] = Math.max(b[5], s.placeZ(p[5]));
		}
		float ext = Math.max(b[3] - b[0], Math.max(b[4] - b[1], b[5] - b[2]));
		float scale = ext <= 0.0f ? 1.0f : Math.min(1.0f, REFERENCE_EXTENT / ext);
		return new Fit(scale, (b[0] + b[3]) * 0.5f, (b[1] + b[4]) * 0.5f, (b[2] + b[5]) * 0.5f);
	}

	/** 조합 중심을 BODY_CENTRE 로 옮기고 scale 만큼 축소. */
	public static void applyFit(Fit fit, MatrixStack matrices) {
		matrices.translate(BODY_CENTRE[0] / 16f, BODY_CENTRE[1] / 16f, BODY_CENTRE[2] / 16f);
		matrices.scale(fit.scale(), fit.scale(), fit.scale());
		matrices.translate(-fit.cx() / 16f, -fit.cy() / 16f, -fit.cz() / 16f);
	}

	/** 모델 정점 경계 (모델 픽셀, minX minY minZ maxX maxY maxZ). 모델 인스턴스별로 캐시. */
	public static float[] bounds(BakedModel model) {
		return BOUNDS.computeIfAbsent(model, m -> {
			float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
			boolean any = false;
			for (Direction face : FACES) {
				RANDOM.setSeed(42L);
				for (BakedQuad quad : m.getQuads(null, face, RANDOM)) {
					int[] data = quad.getVertexData();
					int stride = data.length / 4;
					for (int v = 0; v < 4; v++) {
						for (int a = 0; a < 3; a++) {
							float c = Float.intBitsToFloat(data[v * stride + a]) * 16.0f;
							b[a] = Math.min(b[a], c);
							b[a + 3] = Math.max(b[a + 3], c);
						}
						any = true;
					}
				}
			}
			return any ? b : new float[] {0, 0, 0, 16, 16, 16};
		});
	}

	public static void clearCache() {
		BOUNDS.clear();
	}
}
