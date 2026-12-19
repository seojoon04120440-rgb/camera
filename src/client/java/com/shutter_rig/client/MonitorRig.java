package com.shutter_rig.client;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.screen.PlayerScreenHandler;

import com.shutter_rig.AttachmentItem;
import com.shutter_rig.BodySpec;
import com.shutter_rig.PartPlacement;
import com.shutter_rig.ShutterRigMod;

/**
 * 외장 모니터의 화면과 HDMI 케이블.
 *
 * <p>화면: monitor_field 모델 좌표의 화면 사각형(베젤 안쪽)에 라이브 피드 또는 대기 화면을 붙이고,
 * 그 위에 반투명 OSD 를 겹칩니다. 둘 다 자체 발광(조명 무시)입니다.
 *
 * <p>케이블: 모니터 왼쪽 HDMI 플러그에서 나와 바깥으로 휘어 내려가 케이지 왼쪽 판의 케이블 클램프를
 * 지나고, 판의 포트 창으로 들어가 바디 옆 HDMI 단자에 꽂힙니다 (바디 좌표, Catmull-Rom 튜브).
 * 클램프가 케이블을 잡아 줘서 선이 카메라 몸체에 닿지 않습니다.
 */
final class MonitorRig {
	/** 모니터 모델 좌표의 화면 사각형·플러그 끝 (tools/gen_assets.py build_monitor_field 와 같은 식, 1px=7.5mm). */
	private record Geo(float sx0, float sx1, float sy0, float sy1, float sz, float[] plugTip) {
		static Geo of(AttachmentItem.Spec spec) {
			float w = spec.monW / 7.5f, h = spec.monH / 7.5f, d = spec.monD / 7.5f;
			float by0 = 2.0f + 4.5f;
			return new Geo(8f - w / 2f + w * 3f / 64f, 8f - w / 2f + w * 61f / 64f,
					by0 + h * (1f - 59f / 64f), by0 + h * (1f - 3f / 64f), 8f + d / 2f,
					new float[] {8f - w / 2f - 1.4f, by0 + 1.8f, 8f});
		}
	}

	private static final float CABLE_R = 0.42f;
	private static final int SIDES = 7;
	private static final int STEPS = 7;
	private static final float BODY_SIDE_X = -0.05f;

	private MonitorRig() {
	}

	/** 모니터 파츠 변환이 적용된 상태에서 호출 (모델 좌표). */
	static void drawScreen(MatrixStack matrices, VertexConsumerProvider buffers, boolean live, AttachmentItem.Spec spec) {
		Geo g = Geo.of(spec);
		float SX0 = g.sx0(), SX1 = g.sx1(), SY0 = g.sy0(), SY1 = g.sy1(), SZ = g.sz();
		MatrixStack.Entry e = matrices.peek();
		Matrix4f pos = e.getPositionMatrix();
		Matrix3f nrm = e.getNormalMatrix();
		int full = LightmapTextureManager.MAX_LIGHT_COORDINATE;
		float x0 = SX0 / 16f, x1 = SX1 / 16f, y0 = SY0 / 16f, y1 = SY1 / 16f;
		// 화면 (불투명, 조명 무시). 프레임버퍼 텍스처는 v 가 아래에서 위로.
		VertexConsumer screen = buffers.getBuffer(RenderLayer.getBeaconBeam(live ? MonitorFeed.LIVE : MonitorFeed.STANDBY, false));
		// 피드는 5.5" 비율이라, 화면 비율이 다르면 위아래(또는 좌우)를 잘라 늘어나지 않게
		float screenAspect = (SX1 - SX0) / (SY1 - SY0);
		float cutV = Math.max(0f, (1f - MonitorFeed.SCREEN_ASPECT / screenAspect) * 0.5f);
		float cutU = Math.max(0f, (1f - screenAspect / MonitorFeed.SCREEN_ASPECT) * 0.5f);
		float vTop = live ? 1f - cutV : 0f;
		float vBot = live ? cutV : 1f;
		float z = (SZ + 0.04f) / 16f;
		screenQuadUv(screen, pos, nrm, x0, y0, x1, y1, z, live ? cutU : 0f, live ? 1f - cutU : 1f, vTop, vBot, full);
		// OSD (반투명 글자·막대)
		VertexConsumer osd = buffers.getBuffer(RenderLayer.getText(MonitorFeed.OSD));
		float zo = (SZ + 0.08f) / 16f;
		textVertex(osd, pos, x0, y0, zo, 0f, 1f, full);
		textVertex(osd, pos, x1, y0, zo, 1f, 1f, full);
		textVertex(osd, pos, x1, y1, zo, 1f, 0f, full);
		textVertex(osd, pos, x0, y1, zo, 0f, 0f, full);
	}


	/**
	 * 바디 좌표계 상태에서 호출. 렌즈가 없으면 실제 카메라처럼 꺼진 화면(원래 텍스처)을 둡니다.
	 * 피드는 모니터 비율(1.648)이라 LCD 비율에 맞게 위아래를 살짝 잘라 붙입니다.
	 */
	static void drawLcd(MatrixStack matrices, VertexConsumerProvider buffers, boolean live, BodySpec body) {
		float LCD_X0 = body.lcd[0], LCD_Y0 = body.lcd[1], LCD_X1 = body.lcd[2], LCD_Y1 = body.lcd[3], LCD_Z = body.lcd[4];
		MatrixStack.Entry e = matrices.peek();
		Matrix4f pos = e.getPositionMatrix();
		Matrix3f nrm = e.getNormalMatrix();
		int full = LightmapTextureManager.MAX_LIGHT_COORDINATE;
		float x0 = LCD_X0 / 16f, x1 = LCD_X1 / 16f, y0 = LCD_Y0 / 16f, y1 = LCD_Y1 / 16f;
		float lcdAspect = (LCD_X1 - LCD_X0) / (LCD_Y1 - LCD_Y0);
		float cut = Math.max(0f, (1f - MonitorFeed.SCREEN_ASPECT / lcdAspect) * 0.5f);
		VertexConsumer screen = buffers.getBuffer(RenderLayer.getBeaconBeam(live ? MonitorFeed.LIVE : MonitorFeed.STANDBY, false));
		float vTop = live ? 1f - cut : cut;
		float vBot = live ? cut : 1f - cut;
		screenQuad(screen, pos, nrm, x0, y0, x1, y1, (LCD_Z + 0.03f) / 16f, vTop, vBot, full);
		VertexConsumer osd = buffers.getBuffer(RenderLayer.getText(MonitorFeed.LCD_OSD));
		float zo = (LCD_Z + 0.06f) / 16f;
		textVertex(osd, pos, x0, y0, zo, 0f, 1f, full);
		textVertex(osd, pos, x1, y0, zo, 1f, 1f, full);
		textVertex(osd, pos, x1, y1, zo, 1f, 0f, full);
		textVertex(osd, pos, x0, y1, zo, 0f, 0f, full);
	}

	private static void screenQuadUv(VertexConsumer vc, Matrix4f pos, Matrix3f nrm, float x0, float y0, float x1, float y1, float z,
			float u0, float u1, float vTop, float vBot, int light) {
		beamVertex(vc, pos, nrm, x0, y0, z, u0, vBot, light);
		beamVertex(vc, pos, nrm, x1, y0, z, u1, vBot, light);
		beamVertex(vc, pos, nrm, x1, y1, z, u1, vTop, light);
		beamVertex(vc, pos, nrm, x0, y1, z, u0, vTop, light);
	}

	private static void screenQuad(VertexConsumer vc, Matrix4f pos, Matrix3f nrm, float x0, float y0, float x1, float y1, float z,
			float vTop, float vBot, int light) {
		// +Z(촬영자 쪽)을 보는 반시계 방향
		beamVertex(vc, pos, nrm, x0, y0, z, 0f, vBot, light);
		beamVertex(vc, pos, nrm, x1, y0, z, 1f, vBot, light);
		beamVertex(vc, pos, nrm, x1, y1, z, 1f, vTop, light);
		beamVertex(vc, pos, nrm, x0, y1, z, 0f, vTop, light);
	}

	private static void beamVertex(VertexConsumer vc, Matrix4f pos, Matrix3f nrm, float x, float y, float z, float u, float v, int light) {
		vc.vertex(pos, x, y, z).color(255, 255, 255, 255).texture(u, v).overlay(OverlayTexture.DEFAULT_UV).light(light)
				.normal(nrm, 0f, 0f, 1f).next();
	}

	private static void textVertex(VertexConsumer vc, Matrix4f pos, float x, float y, float z, float u, float v, int light) {
		vc.vertex(pos, x, y, z).color(255, 255, 255, 255).texture(u, v).light(light).next();
	}

	// ------------------------------------------------------------------------------------------
	// HDMI 케이블

	/** 바디 좌표계 상태(파츠 변환 전)에서 호출. */
	static void drawCable(MinecraftClient mc, MatrixStack matrices, VertexConsumer vc, PartPlacement mon, int light, int overlay,
			BodySpec body, AttachmentItem.Spec spec) {
		float[] PLUG_TIP = Geo.of(spec).plugTip();
		float[][] VIA = body.cableVia;
		if (VIA == null || VIA.length == 0) {
			return;
		}
		if (mon.placeX(PLUG_TIP[0]) < VIA[0][0] - 0.3f && VIA.length > 2) {
			VIA = java.util.Arrays.copyOfRange(VIA, 1, VIA.length);   // 큰 모니터: 플러그가 이미 바깥이라 첫 경유점 생략
		}
		Sprite sprite = mc.getSpriteAtlas(PlayerScreenHandler.BLOCK_ATLAS_TEXTURE).apply(ShutterRigMod.id("item/rig/cable"));
		MatrixStack.Entry e = matrices.peek();
		Matrix4f pos = e.getPositionMatrix();
		Matrix3f nrm = e.getNormalMatrix();

		Vector3f start = new Vector3f(mon.placeX(PLUG_TIP[0]), mon.placeY(PLUG_TIP[1]), mon.placeZ(PLUG_TIP[2]));
		int n = VIA.length + 1;
		Vector3f[] pts = new Vector3f[n + 2];
		pts[1] = start;
		for (int i = 0; i < VIA.length; i++) {
			pts[i + 2] = new Vector3f(VIA[i][0], VIA[i][1], VIA[i][2]);
		}
		pts[0] = new Vector3f(start).add(1.4f, 0f, 0f);          // 플러그에서 -X 로 나옴
		pts[n + 1] = new Vector3f(pts[n]).add(1.4f, 0f, 0f);     // 바디 쪽 플러그로 +X 로 들어감

		int samples = (n - 1) * STEPS + 1;
		Vector3f[] c = new Vector3f[samples];
		for (int seg = 0; seg < n - 1; seg++) {
			for (int k = 0; k < STEPS; k++) {
				c[seg * STEPS + k] = catmull(pts[seg], pts[seg + 1], pts[seg + 2], pts[seg + 3], k / (float) STEPS);
			}
		}
		c[samples - 1] = new Vector3f(pts[n]);

		Vector3f[][] rings = new Vector3f[samples][];
		Vector3f[][] norms = new Vector3f[samples][];
		Vector3f prevN = null;
		for (int i = 0; i < samples; i++) {
			Vector3f t = new Vector3f(c[Math.min(samples - 1, i + 1)]).sub(c[Math.max(0, i - 1)]).normalize();
			Vector3f nv;
			if (prevN == null) {
				Vector3f ref = Math.abs(t.y) > 0.9f ? new Vector3f(1, 0, 0) : new Vector3f(0, 1, 0);
				nv = new Vector3f(t).cross(ref).normalize();
			} else {   // 이전 프레임을 이어 받아 비틀림 최소화
				nv = new Vector3f(prevN).sub(new Vector3f(t).mul(prevN.dot(t))).normalize();
			}
			prevN = nv;
			Vector3f bv = new Vector3f(t).cross(nv).normalize();
			rings[i] = new Vector3f[SIDES];
			norms[i] = new Vector3f[SIDES];
			for (int k = 0; k < SIDES; k++) {
				double a = 2 * Math.PI * k / SIDES;
				Vector3f d = new Vector3f(nv).mul((float) Math.cos(a)).add(new Vector3f(bv).mul((float) Math.sin(a)));
				norms[i][k] = d;
				rings[i][k] = new Vector3f(d).mul(CABLE_R).add(c[i]);
			}
		}
		float u0 = sprite.getMinU(), du = sprite.getMaxU() - sprite.getMinU();
		float v0 = sprite.getMinV(), dv = sprite.getMaxV() - sprite.getMinV();
		for (int i = 0; i < samples - 1; i++) {
			float va = v0 + dv * ((i % 4) / 4f);
			float vb = va + dv / 4f;
			for (int k = 0; k < SIDES; k++) {
				int k2 = (k + 1) % SIDES;
				float ua = u0 + du * (k / (float) SIDES);
				float ub = u0 + du * ((k + 1) / (float) SIDES);
				quad(vc, pos, nrm, light, overlay,
						rings[i][k], norms[i][k], ua, va,
						rings[i + 1][k], norms[i + 1][k], ua, vb,
						rings[i + 1][k2], norms[i + 1][k2], ub, vb,
						rings[i][k2], norms[i][k2], ub, va,
						c[i]);
			}
		}
		// 바디 쪽 마이크로 HDMI 플러그 (부트 + 금속 쉘, 포트 창을 지나 바디 옆면에 닿음)
		Vector3f end = pts[n];
		box(vc, pos, nrm, light, overlay, sprite, end.x - 0.15f, end.y - 0.5f, end.z - 0.62f, end.x + 0.75f, end.y + 0.5f, end.z + 0.62f, 1.0f);
		box(vc, pos, nrm, light, overlay, sprite, end.x + 0.75f, end.y - 0.36f, end.z - 0.5f, BODY_SIDE_X, end.y + 0.36f, end.z + 0.5f, 1.9f);
	}

	private static Vector3f catmull(Vector3f p0, Vector3f p1, Vector3f p2, Vector3f p3, float t) {
		float t2 = t * t, t3 = t2 * t;
		return new Vector3f(
				0.5f * (2 * p1.x + (-p0.x + p2.x) * t + (2 * p0.x - 5 * p1.x + 4 * p2.x - p3.x) * t2 + (-p0.x + 3 * p1.x - 3 * p2.x + p3.x) * t3),
				0.5f * (2 * p1.y + (-p0.y + p2.y) * t + (2 * p0.y - 5 * p1.y + 4 * p2.y - p3.y) * t2 + (-p0.y + 3 * p1.y - 3 * p2.y + p3.y) * t3),
				0.5f * (2 * p1.z + (-p0.z + p2.z) * t + (2 * p0.z - 5 * p1.z + 4 * p2.z - p3.z) * t2 + (-p0.z + 3 * p1.z - 3 * p2.z + p3.z) * t3));
	}

	/** 바깥쪽을 보도록 감기 방향을 맞춰 사각형 하나를 냅니다 (centre: 튜브 중심). */
	private static void quad(VertexConsumer vc, Matrix4f pos, Matrix3f nrm, int light, int overlay,
			Vector3f a, Vector3f na, float ua, float va, Vector3f b, Vector3f nb, float ub, float vb,
			Vector3f c, Vector3f nc, float uc, float vcv, Vector3f d, Vector3f nd, float ud, float vd, Vector3f centre) {
		Vector3f face = new Vector3f(b).sub(a).cross(new Vector3f(d).sub(a));
		Vector3f out = new Vector3f(a).add(c).mul(0.5f).sub(centre);
		if (face.dot(out) >= 0) {
			vertex(vc, pos, nrm, a, na, ua, va, light, overlay);
			vertex(vc, pos, nrm, b, nb, ub, vb, light, overlay);
			vertex(vc, pos, nrm, c, nc, uc, vcv, light, overlay);
			vertex(vc, pos, nrm, d, nd, ud, vd, light, overlay);
		} else {
			vertex(vc, pos, nrm, d, nd, ud, vd, light, overlay);
			vertex(vc, pos, nrm, c, nc, uc, vcv, light, overlay);
			vertex(vc, pos, nrm, b, nb, ub, vb, light, overlay);
			vertex(vc, pos, nrm, a, na, ua, va, light, overlay);
		}
	}

	private static void vertex(VertexConsumer vc, Matrix4f pos, Matrix3f nrm, Vector3f p, Vector3f n, float u, float v, int light, int overlay) {
		vc.vertex(pos, p.x / 16f, p.y / 16f, p.z / 16f).color(255, 255, 255, 255).texture(u, v).overlay(overlay).light(light)
				.normal(nrm, n.x, n.y, n.z).next();
	}

	/** 축 정렬 상자 (바디 좌표 px). shade > 1 이면 금속처럼 밝게. */
	private static void box(VertexConsumer vc, Matrix4f pos, Matrix3f nrm, int light, int overlay, Sprite sp,
			float xa, float ya, float za, float xb, float yb, float zb, float shade) {
		float x0 = Math.min(xa, xb), x1 = Math.max(xa, xb);
		float y0 = Math.min(ya, yb), y1 = Math.max(ya, yb);
		float z0 = Math.min(za, zb), z1 = Math.max(za, zb);
		int g = Math.min(255, Math.round(255 * Math.min(1f, shade / 2f) + (shade > 1f ? 60 : 0)));
		float u0 = sp.getMinU(), u1 = sp.getMinU() + (sp.getMaxU() - sp.getMinU()) * 0.5f;
		float v0 = sp.getMinV(), v1 = sp.getMinV() + (sp.getMaxV() - sp.getMinV()) * 0.25f;
		float[][] faces = {
				// x y z 꼭짓점 4개 (바깥에서 볼 때 반시계) + 법선
				{x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0, 0, 1},
				{x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0, 0, -1},
				{x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1, 0, 0},
				{x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1, 0, 0},
				{x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0, 1, 0},
				{x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0, -1, 0},
		};
		float[] us = {u0, u1, u1, u0};
		float[] vs = {v1, v1, v0, v0};
		for (float[] f : faces) {
			for (int i = 0; i < 4; i++) {
				vc.vertex(pos, f[i * 3] / 16f, f[i * 3 + 1] / 16f, f[i * 3 + 2] / 16f).color(g, g, g, 255).texture(us[i], vs[i])
						.overlay(overlay).light(light).normal(nrm, f[12], f[13], f[14]).next();
			}
		}
	}
}
