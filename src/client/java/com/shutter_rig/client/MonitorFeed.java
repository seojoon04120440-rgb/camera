package com.shutter_rig.client;

import com.mojang.blaze3d.platform.GlStateManager;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gl.SimpleFramebuffer;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.texture.AbstractTexture;
import net.minecraft.client.texture.TextureManager;
import net.minecraft.item.ItemStack;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;

import com.shutter_rig.AttachmentItem;
import com.shutter_rig.AttachmentSlot;
import com.shutter_rig.CameraBodyItem;
import com.shutter_rig.RigState;
import com.shutter_rig.ShutterRigMod;

/**
 * 라이브 뷰 피드 (바디 뒷면 LCD + 외장 모니터 HDMI).
 *
 * <p>로컬 플레이어가 모니터 달린 카메라를 들고 있으면, 매 프레임 월드 렌더가 끝난 직후(손·HUD 전)
 * 메인 프레임버퍼를 모니터 화면 비율로 잘라 작은 프레임버퍼에 복사합니다. 그 컬러 텍스처를
 * 텍스처 매니저에 {@link #LIVE} 로 등록해 두고, 카메라 렌더러가 모니터 화면 사각형에 붙입니다.
 * 다른 플레이어의 카메라와 인벤토리 아이콘에는 대기 화면을 씁니다.
 */
public final class MonitorFeed {
	public static final Identifier LIVE = ShutterRigMod.id("dynamic/monitor_live");
	public static final Identifier STANDBY = ShutterRigMod.id("textures/misc/monitor_standby.png");
	public static final Identifier OSD = ShutterRigMod.id("textures/misc/monitor_osd.png");
	public static final Identifier LCD_OSD = ShutterRigMod.id("textures/misc/lcd_osd.png");
	/** 모니터 화면 사각형의 가로/세로 (모델 기준, 5.5" 패널). */
	public static final float SCREEN_ASPECT = 16.9167f / 10.2667f;
	private static final int FEED_W = 352;
	private static final int FEED_H = Math.round(FEED_W / SCREEN_ASPECT);

	private static final int GL_READ_FRAMEBUFFER = 0x8CA8;
	private static final int GL_DRAW_FRAMEBUFFER = 0x8CA9;
	private static final int GL_COLOR_BUFFER_BIT = 0x4000;
	private static final int GL_LINEAR = 0x2601;

	private static SimpleFramebuffer feed;
	private static final LiveTexture TEXTURE = new LiveTexture();
	private static boolean fresh;

	private MonitorFeed() {
	}

	/** WorldRenderEvents.END (렌더 스레드). */
	public static void capture(MinecraftClient mc) {
		fresh = false;
		if (mc.player == null || ClientRigState.hideFirstPersonModel()) {
			return;
		}
		ItemStack main = mc.player.getMainHandStack();
		if (!(main.getItem() instanceof CameraBodyItem)) {
			return;
		}
		// 렌즈가 있으면 바디 뒷면 LCD 가, 모니터가 있으면 모니터가 이 피드를 씀
		AttachmentItem mon = RigState.attachment(main, AttachmentSlot.MONITOR);
		boolean monitor = mon != null && mon.getSpec().liveView;
		if (!monitor && RigState.attachment(main, AttachmentSlot.LENS) == null) {
			return;
		}
		Framebuffer src = mc.getFramebuffer();
		if (feed == null) {
			feed = new SimpleFramebuffer(FEED_W, FEED_H, false, MinecraftClient.IS_SYSTEM_MAC);
			feed.setClearColor(0.0f, 0.0f, 0.0f, 1.0f);
		}
		TextureManager tm = mc.getTextureManager();
		if (tm.getOrDefault(LIVE, null) != TEXTURE) {
			tm.registerTexture(LIVE, TEXTURE);
		}
		int sw = src.textureWidth;
		int sh = src.textureHeight;
		int cw = sw;
		int ch = sh;
		if ((float) sw / sh > SCREEN_ASPECT) {
			cw = Math.round(sh * SCREEN_ASPECT);
		} else {
			ch = Math.round(sw / SCREEN_ASPECT);
		}
		int x0 = (sw - cw) / 2;
		int y0 = (sh - ch) / 2;
		GlStateManager._glBindFramebuffer(GL_READ_FRAMEBUFFER, src.fbo);
		GlStateManager._glBindFramebuffer(GL_DRAW_FRAMEBUFFER, feed.fbo);
		GlStateManager._glBlitFrameBuffer(x0, y0, x0 + cw, y0 + ch, 0, 0, FEED_W, FEED_H, GL_COLOR_BUFFER_BIT, GL_LINEAR);
		src.beginWrite(false);
		fresh = true;
	}

	/** 이 렌더 호출이 로컬 플레이어 손에 든 카메라(1·3인칭)이고 이번 프레임 피드가 있으면 true. */
	public static boolean isLiveFor(ItemStack stack, ModelTransformationMode mode) {
		if (!fresh || feed == null) {
			return false;
		}
		if (!(mode.isFirstPerson() || mode == ModelTransformationMode.THIRD_PERSON_RIGHT_HAND
				|| mode == ModelTransformationMode.THIRD_PERSON_LEFT_HAND)) {
			return false;
		}
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc.player == null) {
			return false;
		}
		ItemStack main = mc.player.getMainHandStack();
		return stack == main || ItemStack.areEqual(stack, main);
	}

	/** 프레임버퍼 컬러 첨부를 그대로 내보내는 텍스처 (소유권은 프레임버퍼). */
	private static final class LiveTexture extends AbstractTexture {
		@Override
		public void load(ResourceManager manager) {
		}

		@Override
		public int getGlId() {
			return feed != null ? feed.getColorAttachment() : super.getGlId();
		}

		@Override
		public void setFilter(boolean bilinear, boolean mipmap) {
			super.setFilter(true, false);
		}

		@Override
		public void clearGlId() {
		}

		@Override
		public void close() {
		}
	}
}
