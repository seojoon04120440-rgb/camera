package com.shutter_rig.client;

import java.io.File;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;
import net.minecraft.util.math.MathHelper;

import com.shutter_rig.FrameMath;
import com.shutter_rig.RigState;
import com.shutter_rig.ShutterRigMod;

/**
 * 사진 모드: 실제 스크린샷 촬영.
 *
 * <ol>
 *   <li>셔터를 누르면 요청만 걸어 두고</li>
 *   <li>WorldRenderEvents.END (월드는 다 그렸고 손·HUD 는 아직) 시점에 프레임버퍼를 읽어</li>
 *   <li>HUD 프레임과 똑같은 영역(렌즈 화각, 3:2)으로 자르고, 비네팅·플래시 필·장노출 게인을 입혀</li>
 *   <li>IO 스레드에서 .minecraft/screenshots/shutter_rig/ 에 PNG 로 저장, 화면 구석에 리뷰 썸네일 표시</li>
 * </ol>
 */
public final class PhotoCapture {
	public static final Identifier REVIEW_TEXTURE = ShutterRigMod.id("photo_review");
	private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.ROOT);

	private static Request pending;

	// HUD 리뷰 썸네일
	public static boolean reviewReady;
	public static int reviewWidth;
	public static int reviewHeight;
	public static long reviewStartNanos;
	public static String reviewName = "";

	private PhotoCapture() {
	}

	private record Request(float focal, float magnification, float vignette, float fill, float longExposure, int frameNo,
			float gain, float saturation, boolean infrared, float bokeh, float distortion, float film) {
	}

	public static void request(RigState.Stats stats, float focal, float longExposureSeconds, int frameNo) {
		pending = new Request(stats.frameFocal(focal), ClientRigState.aim > 0.5f ? stats.aimMagnification : 1.0f, stats.vignette,
				stats.hasFlash ? Math.max(stats.photoFill, 0.2f) : 0.0f, longExposureSeconds, frameNo,
				stats.photoGain, stats.photoSaturation, stats.photoIR, stats.photoBokeh, stats.photoDistortion, stats.photoFilm);
		if (stats.hasFlash) {
			ClientRigState.flash(0.7f, 90);
		}
	}

	/** 렌더 스레드, 월드 렌더 직후. */
	public static void onWorldRenderEnd() {
		Request req = pending;
		if (req == null) {
			return;
		}
		pending = null;
		MinecraftClient mc = MinecraftClient.getInstance();
		NativeImage shot;
		try {
			shot = ScreenshotRecorder.takeScreenshot(mc.getFramebuffer());
		} catch (Exception e) {
			ShutterRigMod.LOGGER.error("[ShutterRig] framebuffer read failed", e);
			return;
		}
		float screenFov = ClientRigState.lastWorldFov;
		File dir = new File(mc.runDirectory, "screenshots/shutter_rig");
		Util.getIoWorkerExecutor().execute(() -> develop(mc, shot, req, screenFov, dir));
	}

	/** IO 스레드: 자르기 + 현상 + 저장 + 썸네일. */
	private static void develop(MinecraftClient mc, NativeImage shot, Request req, float screenFov, File dir) {
		NativeImage out = null;
		try {
			int w = shot.getWidth();
			int h = shot.getHeight();
			// HUD 프레임과 같은 영역: 렌즈 수직 화각 / 화면 수직 화각, 3:2
			double lensHalf = FrameMath.halfTanV(req.focal()) / req.magnification();
			double screenHalf = Math.tan(Math.toRadians(screenFov * 0.5));
			double frac = MathHelper.clamp(lensHalf / screenHalf, 0.08, 1.0);
			int ch = (int) Math.round(h * frac);
			int cw = (int) Math.round(ch * FrameMath.ASPECT);
			if (cw > w) {
				cw = w;
				ch = (int) Math.round(w / FrameMath.ASPECT);
			}
			cw = Math.max(16, cw);
			ch = Math.max(16, ch);
			int x0 = (w - cw) / 2;
			int y0 = (h - ch) / 2;

			float gain = (float) Math.min(6.0, Math.pow(2.0, req.longExposure() * 1.2)) * req.gain();
			float vig = req.vignette();
			float hx = cw * 0.5f, hy = ch * 0.5f;
			float invDiag = 1.0f / (float) Math.sqrt(hx * hx + hy * hy);
			float k = req.distortion();
			int n = cw * ch;
			float[] rr = new float[n], gg = new float[n], bb = new float[n], rad = new float[n];
			for (int y = 0; y < ch; y++) {
				float dy = y - hy;
				for (int x = 0; x < cw; x++) {
					float dx = x - hx;
					float r = (float) Math.sqrt(dx * dx + dy * dy) * invDiag;   // 0 중심 ~ 1 모서리
					int sx = x0 + x, sy = y0 + y;
					if (k > 0.0f) {
						// 배럴 왜곡: 바깥으로 갈수록 더 넓은 범위를 끌어옴 (피시아이)
						float f = (1.0f + k * r * r) / (1.0f + k);
						sx = MathHelper.clamp(Math.round(x0 + hx + dx * f), 0, w - 1);
						sy = MathHelper.clamp(Math.round(y0 + hy + dy * f), 0, h - 1);
					}
					int abgr = shot.getColor(sx, sy);
					float g = gain * (1.0f - vig * r * r * (0.6f + 0.4f * r));
					if (req.fill() > 0.0f) {
						g *= 1.0f + req.fill() * (float) Math.exp(-r * r * 2.2f);
					}
					int i = y * cw + x;
					float cr = (abgr & 0xFF), cg = ((abgr >> 8) & 0xFF), cb = ((abgr >> 16) & 0xFF);
					if (req.infrared()) {
						// 적외선 가색: 빨강·파랑 교환 + 초록 반사 강조
						float t = cr; cr = cb; cb = t;
						cr = Math.min(255.0f, cr + cg * 0.35f);
					}
					float sat = 1.0f + req.saturation() + (req.infrared() ? 0.25f : 0.0f);
					if (sat != 1.0f) {
						float lum = 0.299f * cr + 0.587f * cg + 0.114f * cb;
						cr = lum + (cr - lum) * sat; cg = lum + (cg - lum) * sat; cb = lum + (cb - lum) * sat;
					}
					rr[i] = cr * g; gg[i] = cg * g; bb[i] = cb * g;
					rad[i] = r;
				}
			}
			if (req.bokeh() > 0.0f) {
				int br = Math.max(2, cw / 140);
				float[] r2 = blur(rr, cw, ch, br), g2 = blur(gg, cw, ch, br), b2 = blur(bb, cw, ch, br);
				for (int i = 0; i < n; i++) {
					float t = smoothstep(0.22f, 0.62f, rad[i]) * req.bokeh();
					rr[i] += (r2[i] - rr[i]) * t; gg[i] += (g2[i] - gg[i]) * t; bb[i] += (b2[i] - bb[i]) * t;
				}
			}
			if (req.film() > 0.0f) {
				// 필름 색감: 따뜻한 하이라이트, 살짝 빠진 채도, 들뜬 검정, 입자
				float fa = req.film();
				java.util.Random grain = new java.util.Random(req.frameNo() * 31L + 7L);
				for (int i = 0; i < n; i++) {
					float lum = 0.299f * rr[i] + 0.587f * gg[i] + 0.114f * bb[i];
					float cr = lum + (rr[i] - lum) * 0.82f, cg = lum + (gg[i] - lum) * 0.82f, cb = lum + (bb[i] - lum) * 0.82f;
					cr *= 1.06f; cg *= 1.01f; cb *= 0.88f;
					float lift = 18.0f, noise = (float) grain.nextGaussian() * 6.0f;
					cr = lift + cr * (1 - lift / 255f) + noise; cg = lift + cg * (1 - lift / 255f) + noise; cb = lift * 0.9f + cb * (1 - lift / 255f) + noise;
					rr[i] += (cr - rr[i]) * fa; gg[i] += (cg - gg[i]) * fa; bb[i] += (cb - bb[i]) * fa;
				}
			}
			out = new NativeImage(cw, ch, false);
			for (int y = 0; y < ch; y++) {
				for (int x = 0; x < cw; x++) {
					int i = y * cw + x;
					int r8 = tone(rr[i]), g8 = tone(gg[i]), b8 = tone(bb[i]);
					out.setColor(x, y, 0xFF000000 | (b8 << 16) | (g8 << 8) | r8);
				}
			}
			shot.close();

			// SD 카드로: 긴 변 480px JPEG 으로 줄여 서버에 올림 (월드에 저장, 카드에는 id)
			int ow = Math.min(480, cw);
			int oh = Math.max(1, Math.round(ow * ch / (float) cw));
			NativeImage small = new NativeImage(ow, oh, false);
			out.resizeSubRectTo(0, 0, cw, ch, small);
			byte[] jpeg = com.shutter_rig.client.photo.PhotoCache.encodeJpeg(small, 0.86f);
			small.close();
			java.util.UUID photoId = java.util.UUID.randomUUID();
			com.shutter_rig.client.photo.PhotoCache.putLocal(mc, photoId, jpeg);
			mc.execute(() -> com.shutter_rig.client.photo.PhotoCache.upload(photoId, jpeg));
			String name = String.format(Locale.ROOT, "#%04d", req.frameNo() % 10000);

			int tw = 132;
			int th = Math.max(8, Math.round(tw / (float) FrameMath.ASPECT));
			NativeImage thumb = new NativeImage(tw, th, false);
			out.resizeSubRectTo(0, 0, cw, ch, thumb);
			out.close();
			out = null;

			mc.execute(() -> {
				mc.getTextureManager().registerTexture(REVIEW_TEXTURE, new NativeImageBackedTexture(thumb));
				reviewReady = true;
				reviewWidth = tw;
				reviewHeight = th;
				reviewName = name;
				reviewStartNanos = System.nanoTime();
			});
		} catch (Exception e) {
			ShutterRigMod.LOGGER.error("[ShutterRig] photo develop failed", e);
			if (out != null) {
				out.close();
			}
		} finally {
			shot.close();   // NativeImage.close() 는 여러 번 불러도 안전
		}
	}

	private static float smoothstep(float a, float b, float x) {
		float t = MathHelper.clamp((x - a) / (b - a), 0.0f, 1.0f);
		return t * t * (3.0f - 2.0f * t);
	}

	/** 분리형 박스 블러 2회 (가우시안 근사). */
	private static float[] blur(float[] src, int w, int h, int r) {
		float[] a = src.clone(), b = new float[src.length];
		for (int pass = 0; pass < 2; pass++) {
			for (int y = 0; y < h; y++) {
				float acc = 0; int row = y * w;
				for (int x = -r; x <= r; x++) acc += a[row + MathHelper.clamp(x, 0, w - 1)];
				for (int x = 0; x < w; x++) {
					b[row + x] = acc / (2 * r + 1);
					acc += a[row + Math.min(w - 1, x + r + 1)] - a[row + Math.max(0, x - r)];
				}
			}
			for (int x = 0; x < w; x++) {
				float acc = 0;
				for (int y = -r; y <= r; y++) acc += b[MathHelper.clamp(y, 0, h - 1) * w + x];
				for (int y = 0; y < h; y++) {
					a[y * w + x] = acc / (2 * r + 1);
					acc += b[Math.min(h - 1, y + r + 1) * w + x] - b[Math.max(0, y - r) * w + x];
				}
			}
		}
		return a;
	}

	/** 부드러운 하이라이트 숄더가 있는 톤 커브 (입력은 게인 적용된 0~255+ 값). */
	private static int tone(float c) {
		float x = Math.max(0.0f, c) / 255.0f;
		float y = x <= 0.8f ? x : 0.8f + (1.0f - (float) Math.exp(-(x - 0.8f) * 5.0f)) * 0.2f;
		return MathHelper.clamp(Math.round(y * 255.0f), 0, 255);
	}
}
