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

	private record Request(float focal, float magnification, float vignette, boolean flash, float longExposure, int frameNo) {
	}

	public static void request(RigState.Stats stats, float focal, float longExposureSeconds, int frameNo) {
		pending = new Request(focal, ClientRigState.aim > 0.5f ? stats.aimMagnification : 1.0f, stats.vignette, stats.hasFlash,
				longExposureSeconds, frameNo);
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

			float gain = (float) Math.min(6.0, Math.pow(2.0, req.longExposure() * 1.2));
			float vig = req.vignette();
			out = new NativeImage(cw, ch, false);
			float hx = cw * 0.5f, hy = ch * 0.5f;
			float invDiag = 1.0f / (float) Math.sqrt(hx * hx + hy * hy);
			for (int y = 0; y < ch; y++) {
				float dy = (y - hy);
				for (int x = 0; x < cw; x++) {
					float dx = (x - hx);
					float r = (float) Math.sqrt(dx * dx + dy * dy) * invDiag;   // 0 중심 ~ 1 모서리
					float g = gain * (1.0f - vig * r * r * (0.6f + 0.4f * r));
					if (req.flash()) {
						g *= 1.0f + 0.55f * (float) Math.exp(-r * r * 2.2f);
					}
					int abgr = shot.getColor(x0 + x, y0 + y);
					int rr = tone((abgr) & 0xFF, g);
					int gg = tone((abgr >> 8) & 0xFF, g);
					int bb = tone((abgr >> 16) & 0xFF, g);
					out.setColor(x, y, 0xFF000000 | (bb << 16) | (gg << 8) | rr);
				}
			}
			shot.close();

			dir.mkdirs();
			String name = String.format(Locale.ROOT, "SR_%s_%04d.png", LocalDateTime.now().format(STAMP), req.frameNo() % 10000);
			File file = new File(dir, name);
			out.writeTo(file);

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
				Text link = Text.literal(name).formatted(Formatting.UNDERLINE)
						.styled(s -> s.withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_FILE, file.getAbsolutePath())));
				mc.inGameHud.getChatHud().addMessage(Text.translatable("message.shutter_rig.photo_saved", link).formatted(Formatting.GRAY));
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

	/** 부드러운 하이라이트 숄더가 있는 게인 커브. */
	private static int tone(int c, float gain) {
		float x = c / 255.0f * gain;
		float y = x <= 0.8f ? x : 0.8f + (1.0f - (float) Math.exp(-(x - 0.8f) * 5.0f)) * 0.2f;
		return MathHelper.clamp(Math.round(y * 255.0f), 0, 255);
	}
}
