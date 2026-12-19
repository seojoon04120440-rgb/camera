package com.shutter_rig.client;

import java.util.Locale;

import com.mojang.blaze3d.systems.RenderSystem;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import com.shutter_rig.AttachmentSlot;
import com.shutter_rig.FrameMath;
import com.shutter_rig.RigState;

/**
 * 촬영 HUD.
 *
 * <ul>
 *   <li>캡처 프레임: 렌즈 화각(3:2)을 현재 화면 화각에 맞춰 그대로 그립니다. 프레임 안 = 판정 영역.</li>
 *   <li>중앙 초점 브라켓 [ ] : 크리티컬 영역. 대상이 들어오면 앰버색.</li>
 *   <li>AF 박스: 조준 중(또는 루페 장착 시) 프레임 안의 생물 추적.</li>
 *   <li>조준 중: 레터박스, 3분할선, EVF 상단 노출 정보.</li>
 *   <li>오른쪽 아래 정보 패널: 모드, 초점거리·줌 배율, 노출 게이지, 장착 조합, 셔터 카운트.</li>
 *   <li>십자선 아래 쿨다운 막대, 벌브 충전 막대, 화이트 플래시, 사진 리뷰 썸네일.</li>
 * </ul>
 */
public final class ClientRigHud {
	private static final int WHITE = 0xFFE8EAED;
	private static final int DIM = 0xFF8B9199;
	private static final int FAINT = 0xFF4A4F56;
	private static final int ACCENT = 0xFFF2A93B;
	private static final int RED = 0xFFE25A4E;
	private static final int CYAN = 0xFF86CFE0;
	private static final int PANEL = 0x9A0D0E10;
	private static final String[] SHUTTERS = {"1/15", "1/30", "1/60", "1/125", "1/250", "1/500", "1/1000", "1/2000"};

	/** 이번 프레임 중앙 브라켓 아래 끝 (cy 기준 픽셀). 프레임을 안 그리면 -1. */
	private static int bracketBottom = -1;

	private ClientRigHud() {
	}

	/** 1인칭 + 렌즈 장착 + 화면 없음 = 카메라 프레임이 중앙 표시를 대신함 → 바닐라 십자선 숨김. */
	public static boolean replacesCrosshair() {
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc.player == null || mc.options.hudHidden || mc.currentScreen != null
				|| !mc.options.getPerspective().isFirstPerson()) {
			return false;
		}
		ItemStack cam = ClientRigState.heldCamera(mc.player);
		return !cam.isEmpty() && RigState.attachment(cam, AttachmentSlot.LENS) != null;
	}

	public static void render(DrawContext ctx, float tickDelta) {
		MinecraftClient mc = MinecraftClient.getInstance();
		int w = ctx.getScaledWindowWidth();
		int h = ctx.getScaledWindowHeight();
		if (mc.player != null && !mc.options.hudHidden) {
			ItemStack cam = ClientRigState.heldCamera(mc.player);
			if (!cam.isEmpty()) {
				drawRig(ctx, mc, cam, w, h, tickDelta);
			}
			drawReview(ctx, mc, w, h);
		}
		float flash = ClientRigState.flashAlpha();
		if (flash > 0.003f) {
			ctx.fill(0, 0, w, h, argb(flash, 0xFFFFFF));
		}
	}

	private static void drawRig(DrawContext ctx, MinecraftClient mc, ItemStack cam, int w, int h, float tickDelta) {
		RigState.Stats st = RigState.stats(cam);
		RigState.Mode mode = RigState.getMode(cam);
		float focal = ClientRigState.focal(st);
		float aim = ClientRigState.aimDelta(tickDelta);
		boolean firstPerson = mc.options.getPerspective().isFirstPerson();
		bracketBottom = -1;
		if (st.hasLens && firstPerson && mc.currentScreen == null) {
			drawFrame(ctx, mc, st, mode, focal, aim, w, h, tickDelta);
		}
		drawPanel(ctx, mc, cam, st, mode, focal, w, h);
		drawCooldown(ctx, w, h, tickDelta);
		drawBulb(ctx, mc, st, w, h);
	}

	// ------------------------------------------------------------------------------------------
	// 프레임 / 브라켓 / AF

	private static void drawFrame(DrawContext ctx, MinecraftClient mc, RigState.Stats st, RigState.Mode mode, float focal, float aim,
			int w, int h, float tickDelta) {
		boolean aiming = aim > 0.5f;
		double screenHalf = Math.tan(Math.toRadians(ClientRigState.lastWorldFov * 0.5));
		double lensHalf = FrameMath.halfTanV(st.frameFocal(focal) * (aiming ? st.aimMagnification : 1.0f));
		int cx = w / 2;
		int cy = h / 2;
		int hh = (int) Math.min(h / 2.0 - 1, lensHalf / screenHalf * h / 2.0);
		int hw = (int) Math.min(w / 2.0 - 1, hh * FrameMath.ASPECT);
		float alpha = MathHelper.lerp(aim, 0.38f, 0.95f);
		int line = argb(alpha, 0xFFFFFF);

		if (aim > 0.02f) {
			int mask = argb(0.58f * aim, 0x000000);
			ctx.fill(0, 0, w, cy - hh, mask);
			ctx.fill(0, cy + hh, w, h, mask);
			ctx.fill(0, cy - hh, cx - hw, cy + hh, mask);
			ctx.fill(cx + hw, cy - hh, w, cy + hh, mask);
		}
		if (aim > 0.3f) {
			int third = argb(0.16f * aim, 0xFFFFFF);
			for (int i = 1; i <= 2; i++) {
				int x = cx - hw + (2 * hw * i) / 3;
				int y = cy - hh + (2 * hh * i) / 3;
				ctx.fill(x, cy - hh, x + 1, cy + hh, third);
				ctx.fill(cx - hw, y, cx + hw, y + 1, third);
			}
		}
		// 프레임 모서리 눈금
		int tick = Math.max(6, Math.min(14, hh / 5));
		corner(ctx, cx - hw, cy - hh, tick, 1, 1, line);
		corner(ctx, cx + hw - 1, cy - hh, tick, -1, 1, line);
		corner(ctx, cx - hw, cy + hh - 1, tick, 1, -1, line);
		corner(ctx, cx + hw - 1, cy + hh - 1, tick, -1, -1, line);

		// 중앙 초점 브라켓
		int rc = Math.max(6, (int) (st.centerRadius(ClientRigState.aimingNow) * hh));
		int bc = ClientRigState.centerLocked ? ACCENT : line;
		int arm = Math.max(3, rc / 3);
		int half = Math.max(4, (int) (rc * 0.7));
		ctx.fill(cx - rc, cy - half, cx - rc + 1, cy + half + 1, bc);
		ctx.fill(cx - rc, cy - half, cx - rc + arm, cy - half + 1, bc);
		ctx.fill(cx - rc, cy + half, cx - rc + arm, cy + half + 1, bc);
		ctx.fill(cx + rc, cy - half, cx + rc + 1, cy + half + 1, bc);
		ctx.fill(cx + rc - arm + 1, cy - half, cx + rc + 1, cy - half + 1, bc);
		ctx.fill(cx + rc - arm + 1, cy + half, cx + rc + 1, cy + half + 1, bc);
		bracketBottom = half;
		// 바닐라 십자선 대신 가운데 점 (가는 십자 + 가운데 비움: 겨냥 대상이 가려지지 않게)
		int dot = ClientRigState.centerLocked ? ACCENT : argb(Math.max(alpha, 0.7f), 0xFFFFFF);
		ctx.fill(cx, cy, cx + 1, cy + 1, dot);
		int g = argb(Math.max(alpha, 0.55f) * 0.6f, 0xFFFFFF);
		ctx.fill(cx - 3, cy, cx - 1, cy + 1, g);
		ctx.fill(cx + 2, cy, cx + 4, cy + 1, g);
		ctx.fill(cx, cy - 3, cx + 1, cy - 1, g);
		ctx.fill(cx, cy + 2, cx + 1, cy + 4, g);

		// AF 박스
		if (!ClientRigState.AF.isEmpty()) {
			Camera camera = mc.gameRenderer.getCamera();
			Vec3d eye = camera.getPos();
			FrameMath.Basis basis = FrameMath.Basis.of(camera.getPitch(), camera.getYaw());
			TextRenderer tr = mc.textRenderer;
			for (ClientRigState.AfTarget t : ClientRigState.AF) {
				Entity e = t.entity();
				if (e.isRemoved()) {
					continue;
				}
				Vec3d p = e.getLerpedPos(tickDelta).add(0.0, e.getHeight() * 0.5, 0.0);
				FrameMath.Projection pr = FrameMath.project(eye, basis, p, screenHalf);
				if (pr.depth() <= 0.1) {
					continue;
				}
				int sx = cx + (int) (pr.nx() * h / 2.0);
				int sy = cy - (int) (pr.ny() * h / 2.0);
				int size = (int) MathHelper.clamp(e.getHeight() / pr.depth() / screenHalf * h / 2.0 * 0.55, 5, 90);
				int col = t.center() ? ACCENT : argb(0.85f * Math.max(alpha, 0.6f), 0xFFFFFF);
				int len = Math.max(3, size / 3);
				corner(ctx, sx - size, sy - size, len, 1, 1, col);
				corner(ctx, sx + size, sy - size, len, -1, 1, col);
				corner(ctx, sx - size, sy + size, len, 1, -1, col);
				corner(ctx, sx + size, sy + size, len, -1, -1, col);
				if (aiming) {
					small(ctx, tr, String.format(Locale.ROOT, "%.0fm", pr.depth()), sx - size, sy + size + 3, t.center() ? ACCENT : DIM);
				}
			}
		}

		// EVF 노출 정보 (조준 중)
		if (aim > 0.6f) {
			TextRenderer tr = mc.textRenderer;
			int a = argb(aim, 0xFFFFFF);
			int d = argb(aim * 0.75f, 0x9AA0A8);
			int light = mc.world == null ? 15 : mc.world.getLightLevel(mc.player.getBlockPos());
			int sIndex = MathHelper.clamp(light / 2, 0, SHUTTERS.length - 1);
			int iso = light < 4 ? 3200 : light < 8 ? 800 : light < 12 ? 400 : 100;
			int top = cy - hh + 5;
			int left = cx - hw + 6;
			int x = left;
			x = text(ctx, tr, String.format(Locale.ROOT, "F%.1f", st.apertureAt(focal)), x, top, a) + 10;
			x = text(ctx, tr, SHUTTERS[sIndex], x, top, a) + 10;
			text(ctx, tr, "ISO " + iso, x, top, d);
			String fl = String.format(Locale.ROOT, "%.0fmm", focal * (aiming ? st.aimMagnification : 1.0f));
			String eq = String.format(Locale.ROOT, "%.0f eq", FrameMath.equivalent35(st.frameFocal(focal)));
			int right = cx + hw - 6;
			text(ctx, tr, fl, right - tr.getWidth(fl), top, a);
			small(ctx, tr, eq, right - (int) (tr.getWidth(eq) * 0.75f), top + 10, d);
			int bottom = cy + hh - 13;
			String m = mode == RigState.Mode.ATTACK ? "ATK" : "PHOTO";
			text(ctx, tr, m, left, bottom, mode == RigState.Mode.ATTACK ? argb(aim, ACCENT & 0xFFFFFF) : argb(aim, CYAN & 0xFFFFFF));
			String exp = String.format(Locale.ROOT, "EXP %d", Math.round(ClientRigState.exposure));
			text(ctx, tr, exp, right - tr.getWidth(exp), bottom, d);
			if (st.isZoom()) {
				// 줌 위치 눈금 (화면 아래 가운데)
				int zw = Math.min(90, hw);
				int zy = cy + hh - 8;
				ctx.fill(cx - zw / 2, zy, cx + zw / 2, zy + 1, d);
				float zt = (focal - st.focalMin) / Math.max(1.0f, st.focalMax - st.focalMin);
				int zx = cx - zw / 2 + (int) (zt * zw);
				ctx.fill(zx - 1, zy - 3, zx + 1, zy + 4, a);
			}
		}
	}

	private static void corner(DrawContext ctx, int x, int y, int len, int dx, int dy, int color) {
		int x2 = x + dx * len;
		int y2 = y + dy * len;
		ctx.fill(Math.min(x, x2), y, Math.max(x, x2) + 1, y + 1, color);
		ctx.fill(x, Math.min(y, y2), x + 1, Math.max(y, y2) + 1, color);
	}

	// ------------------------------------------------------------------------------------------
	// 정보 패널

	private static void drawPanel(DrawContext ctx, MinecraftClient mc, ItemStack cam, RigState.Stats st, RigState.Mode mode, float focal,
			int w, int h) {
		TextRenderer tr = mc.textRenderer;
		int pw = 124;
		int ph = 48;
		int x0 = w - pw - 6;
		int y0 = h - ph - 6;
		if (x0 < w / 2 + 91 + 6) {
			// 좁은 화면: 핫바·배고픔·방어구·공기 줄(아래에서 ~59px) 위로 올림
			y0 = h - 59 - ph - 4;
		}
		int modeColor = mode == RigState.Mode.ATTACK ? ACCENT : CYAN;
		ctx.fill(x0, y0, x0 + pw, y0 + ph, PANEL);
		ctx.fill(x0, y0, x0 + 1, y0 + ph, modeColor);

		int x = x0 + 6;
		int y = y0 + 5;
		String m = mode == RigState.Mode.ATTACK ? "ATK" : "PHOTO";
		int mw = (int) (tr.getWidth(m) * 0.75f) + 6;
		outline(ctx, x, y - 1, mw, 8, modeColor);
		small(ctx, tr, m, x + 3, y + 1, modeColor);
		String lens = st.lens == null ? "NO LENS" : st.lens.getName().getString();
		int maxW = (int) ((pw - mw - 16) / 0.75f);
		if (tr.getWidth(lens) > maxW) {
			lens = tr.trimToWidth(lens, maxW - tr.getWidth("…")) + "…";
		}
		small(ctx, tr, lens, x + mw + 4, y + 1, st.lens == null ? RED : DIM);

		y += 11;
		if (st.hasLens) {
			int nx = text(ctx, tr, String.format(Locale.ROOT, "%.0fmm", focal), x, y, WHITE);
			nx = smallW(ctx, tr, String.format(Locale.ROOT, " ×%.1f", ClientRigState.zoomFactor(st)), nx + 2, y + 2, DIM);
			smallW(ctx, tr, String.format(Locale.ROOT, "  F%.1f  %.0fm", st.apertureAt(focal), st.rangeAt(focal)), nx, y + 2, DIM);
		} else {
			text(ctx, tr, "— — —", x, y, FAINT);
		}

		y += 12;
		small(ctx, tr, "EXP", x, y, DIM);
		int bx = x + 18;
		int bw = 66;
		ctx.fill(bx, y + 2, bx + bw, y + 4, 0x40FFFFFF);
		int fill = (int) (bw * MathHelper.clamp(ClientRigState.exposure / 100.0f, 0.0f, 1.0f));
		ctx.fill(bx, y + 2, bx + fill, y + 4, WHITE);
		if (ClientRigState.bulbCharge >= 0.0f) {
			int c = (int) (bw * MathHelper.clamp(ClientRigState.bulbCharge / 100.0f, 0.0f, 1.0f));
			ctx.fill(bx + Math.max(0, fill - c), y + 1, bx + fill, y + 5, RED);
		}
		small(ctx, tr, String.valueOf(Math.round(ClientRigState.exposure)), bx + bw + 4, y, DIM);

		y += 10;
		int gx = x;
		for (AttachmentSlot slot : AttachmentSlot.VALUES) {
			boolean on = ClientRigState.slotFilled(cam, slot);
			String g = switch (slot) {
				case LENS -> "L";
				case FLASH -> "F";
				case GRIP -> "G";
				case VIEWFINDER -> "V";
				case FILTER -> "O";
				case MONITOR -> "M";
				case CARD -> "S";
			};
			if (on) {
				ctx.fill(gx, y - 1, gx + 9, y + 8, 0x30FFFFFF);
			}
			outline(ctx, gx, y - 1, 9, 9, on ? WHITE : FAINT);
			small(ctx, tr, g, gx + 3, y + 1, on ? WHITE : FAINT);
			gx += 12;
		}
		String sc = String.format(Locale.ROOT, "#%04d", RigState.getShutterCount(cam) % 10000);
		small(ctx, tr, sc, x0 + pw - 6 - (int) (tr.getWidth(sc) * 0.75f), y + 1, DIM);
	}

	private static void drawCooldown(DrawContext ctx, int w, int h, float tickDelta) {
		float p = ClientRigState.cooldownProgress(tickDelta);
		if (p <= 0.0f) {
			return;
		}
		int cx = w / 2;
		int y = h / 2 + (bracketBottom >= 0 ? bracketBottom + 4 : 9);
		int bw = 22;
		ctx.fill(cx - bw / 2, y, cx + bw / 2, y + 1, 0x40FFFFFF);
		ctx.fill(cx - bw / 2, y, cx - bw / 2 + (int) (bw * p), y + 1, 0xDDFFFFFF);
	}

	private static void drawBulb(DrawContext ctx, MinecraftClient mc, RigState.Stats st, int w, int h) {
		TextRenderer tr = mc.textRenderer;
		int cx = w / 2;
		int y = h / 2 + (bracketBottom >= 0 ? bracketBottom + 8 : 16);
		if (ClientRigState.bulbCharge >= 0.0f) {
			float c = MathHelper.clamp(ClientRigState.bulbCharge / 100.0f, 0.0f, 1.0f);
			String label = String.format(Locale.ROOT, "BULB  %.0f  r %.1fm", ClientRigState.bulbCharge, st.bulbRadiusAt(c));
			small(ctx, tr, label, cx - (int) (tr.getWidth(label) * 0.375f), y, c >= 0.12f ? WHITE : DIM);
			int bw = 80;
			ctx.fill(cx - bw / 2, y + 9, cx + bw / 2, y + 11, 0x40FFFFFF);
			ctx.fill(cx - bw / 2, y + 9, cx - bw / 2 + (int) (bw * c), y + 11, lerpColor(c, ACCENT, RED));
			int min = cx - bw / 2 + (int) (bw * 0.12f);
			ctx.fill(min, y + 8, min + 1, y + 12, DIM);
		} else if (ClientRigState.photoBulbHolding) {
			float sec = (ClientRigState.ticks - ClientRigState.photoBulbStart) / 20.0f;
			float ev = Math.min(2.58f, sec * 1.2f);
			String label = String.format(Locale.ROOT, "LONG EXPOSURE  %.1fs  +%.1fEV", sec, ev);
			small(ctx, tr, label, cx - (int) (tr.getWidth(label) * 0.375f), y, CYAN);
		}
	}

	private static void drawReview(DrawContext ctx, MinecraftClient mc, int w, int h) {
		if (!PhotoCapture.reviewReady) {
			return;
		}
		float age = (System.nanoTime() - PhotoCapture.reviewStartNanos) / 1.0E9f;
		if (age > 3.4f) {
			return;
		}
		float alpha = age < 0.15f ? age / 0.15f : age > 2.8f ? 1.0f - (age - 2.8f) / 0.6f : 1.0f;
		int tw = Math.max(40, PhotoCapture.reviewWidth * 3 / 4);
		int th = Math.max(8, Math.round(tw / (float) FrameMath.ASPECT));
		int x = 8;
		int y = 8;
		ctx.fill(x - 1, y - 1, x + tw + 1, y + th + 1, argb(alpha, 0xF2F2F0));
		RenderSystem.enableBlend();
		RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, alpha);
		ctx.drawTexture(PhotoCapture.REVIEW_TEXTURE, x, y, tw, th, 0.0f, 0.0f, PhotoCapture.reviewWidth, PhotoCapture.reviewHeight,
				PhotoCapture.reviewWidth, PhotoCapture.reviewHeight);
		RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
		small(ctx, mc.textRenderer, PhotoCapture.reviewName, x, y + th + 4, argb(alpha * 0.9f, 0xC8CCD2));
	}

	// ------------------------------------------------------------------------------------------
	// 그리기 도우미

	private static int argb(float alpha, int rgb) {
		int a = MathHelper.clamp(Math.round(alpha * 255.0f), 0, 255);
		return (a << 24) | (rgb & 0xFFFFFF);
	}

	private static int lerpColor(float t, int a, int b) {
		int r = (int) MathHelper.lerp(t, (a >> 16) & 0xFF, (b >> 16) & 0xFF);
		int g = (int) MathHelper.lerp(t, (a >> 8) & 0xFF, (b >> 8) & 0xFF);
		int bl = (int) MathHelper.lerp(t, a & 0xFF, b & 0xFF);
		return 0xFF000000 | (r << 16) | (g << 8) | bl;
	}

	static void outline(DrawContext ctx, int x, int y, int w, int h, int color) {
		ctx.fill(x, y, x + w, y + 1, color);
		ctx.fill(x, y + h - 1, x + w, y + h, color);
		ctx.fill(x, y, x + 1, y + h, color);
		ctx.fill(x + w - 1, y, x + w, y + h, color);
	}

	static int text(DrawContext ctx, TextRenderer tr, String s, int x, int y, int color) {
		ctx.drawText(tr, s, x, y, color, false);
		return x + tr.getWidth(s);
	}

	static void small(DrawContext ctx, TextRenderer tr, String s, int x, int y, int color) {
		ctx.getMatrices().push();
		ctx.getMatrices().translate(x, y, 0.0f);
		ctx.getMatrices().scale(0.75f, 0.75f, 1.0f);
		ctx.drawText(tr, s, 0, 0, color, false);
		ctx.getMatrices().pop();
	}

	static int smallW(DrawContext ctx, TextRenderer tr, String s, int x, int y, int color) {
		small(ctx, tr, s, x, y, color);
		return x + (int) Math.ceil(tr.getWidth(s) * 0.75f);
	}
}
