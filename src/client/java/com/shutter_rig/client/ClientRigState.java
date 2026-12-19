package com.shutter_rig.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.Camera;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import com.shutter_rig.AttachmentSlot;
import com.shutter_rig.CameraBodyItem;
import com.shutter_rig.FrameMath;
import com.shutter_rig.ModSounds;
import com.shutter_rig.RigState;

/** 클라이언트 전용 상태: 서버 동기화 값, 줌, 조준 보간, AF 추적, 화면 연출 타이머. */
public final class ClientRigState {
	// --- S2C sync_state ----------------------------------------------------------------------
	public static float exposure = 100.0f;
	public static int cooldownEnd;
	public static int cooldownTotal = 1;
	public static float bulbCharge = -1.0f;

	// --- 시간 ---------------------------------------------------------------------------------
	public static int ticks;
	/** 카메라를 든 동안 몹을 그릴 최대 거리 (렌즈 최대 사거리 + 여유). 0 = 바닐라. 매 틱 갱신. */
	public static volatile double extendedRenderRange;

	public static void updateRenderRange(net.minecraft.client.network.ClientPlayerEntity player) {
		ItemStack cam = heldCamera(player);
		if (cam.isEmpty() || com.shutter_rig.RigState.attachment(cam, com.shutter_rig.AttachmentSlot.LENS) == null) {
			extendedRenderRange = 0.0;
			return;
		}
		com.shutter_rig.RigState.Stats st = com.shutter_rig.RigState.stats(cam);
		extendedRenderRange = Math.max(st.rangeMin, st.rangeMax) + 12.0;
	}

	// --- 줌 / 조준 ----------------------------------------------------------------------------
	/** 카메라 id + 렌즈 → 초점거리. 처음 볼 때는 카메라 NBT 에 저장된 값으로 시작. */
	private static final Map<String, Float> FOCAL = new HashMap<>();
	/** 서버에 저장할 줌 값 (스크롤이 멈추고 0.5초 뒤 전송). */
	public static float pendingFocal = Float.NaN;
	public static int pendingFocalAt;
	public static float aim;
	public static float prevAim;
	public static boolean aimingNow;
	public static float lastWorldFov = 70.0f;
	public static float lastVanillaFov = 70.0f;
	private static int lastZoomSoundTick;

	// --- 연출 ---------------------------------------------------------------------------------
	public static long flashStartNanos;
	public static float flashStrength;
	public static long flashDurationNanos = 80_000_000L;
	public static long lastShotNanos;

	// --- AF ----------------------------------------------------------------------------------
	public record AfTarget(Entity entity, boolean center) {
	}

	public static final List<AfTarget> AF = new ArrayList<>();
	public static boolean centerLocked;
	private static int lastBeepTick = -100;

	// --- 사진 모드 장노출 (클라이언트 전용) -----------------------------------------------------
	public static boolean photoBulbHolding;
	public static int photoBulbStart;

	private ClientRigState() {
	}

	public static void reset() {
		exposure = 100.0f;
		cooldownEnd = 0;
		cooldownTotal = 1;
		bulbCharge = -1.0f;
		aim = prevAim = 0.0f;
		aimingNow = false;
		AF.clear();
		centerLocked = false;
		photoBulbHolding = false;
	}

	public static ItemStack heldCamera(ClientPlayerEntity player) {
		if (player == null) {
			return ItemStack.EMPTY;
		}
		ItemStack stack = player.getMainHandStack();
		return stack.getItem() instanceof CameraBodyItem ? stack : ItemStack.EMPTY;
	}

	public static int cooldownRemaining() {
		return Math.max(0, cooldownEnd - ticks);
	}

	public static float cooldownProgress(float tickDelta) {
		float rem = Math.max(0.0f, cooldownEnd - ticks - tickDelta);
		return MathHelper.clamp(rem / Math.max(1, cooldownTotal), 0.0f, 1.0f);
	}

	// ------------------------------------------------------------------------------------------
	// 초점거리

	public static float focal(RigState.Stats stats) {
		if (stats.lens == null) {
			return 50.0f;
		}
		ItemStack cam = heldCamera(MinecraftClient.getInstance().player);
		String key = focalKey(cam, stats);
		Float f = FOCAL.get(key);
		if (f == null) {
			float saved = cam.isEmpty() ? Float.NaN : RigState.savedFocal(cam, stats.lens);
			f = Float.isNaN(saved) ? stats.focalMin : saved;
			FOCAL.put(key, f);
		}
		return stats.clampFocal(f);
	}

	private static String focalKey(ItemStack cam, RigState.Stats stats) {
		java.util.UUID id = cam.isEmpty() ? null : RigState.cameraId(cam);
		return (id == null ? "?" : id.toString()) + "|" + net.minecraft.registry.Registries.ITEM.getId(stats.lens);
	}

	public static float zoomFactor(RigState.Stats stats) {
		return focal(stats) / Math.max(1.0f, stats.focalMin);
	}

	public static boolean handleScroll(long window, double amount) {
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc.player == null || mc.currentScreen != null || window != mc.getWindow().getHandle() || !aimingNow || amount == 0) {
			return false;
		}
		ItemStack cam = heldCamera(mc.player);
		if (cam.isEmpty()) {
			return false;
		}
		RigState.Stats stats = RigState.stats(cam);
		if (stats.lens == null || !stats.isZoom()) {
			return true;   // 단렌즈: 스크롤만 삼킴(핫바가 넘어가지 않도록)
		}
		float f = focal(stats);
		float next = stats.clampFocal((float) (f * Math.pow(1.07, amount)));
		if (Math.abs(next - f) > 0.01f) {
			FOCAL.put(focalKey(cam, stats), next);
			pendingFocal = next;
			pendingFocalAt = ticks + 10;
			if (ticks - lastZoomSoundTick >= 3) {
				lastZoomSoundTick = ticks;
				mc.getSoundManager().play(PositionedSoundInstance.master(ModSounds.LENS_ZOOM, 0.9f + (next - stats.focalMin)
						/ Math.max(1.0f, stats.focalMax - stats.focalMin) * 0.3f, 0.35f));
			}
		}
		return true;
	}

	// ------------------------------------------------------------------------------------------
	// FOV (GameRendererMixin 에서 호출)

	public static float aimDelta(float tickDelta) {
		float t = MathHelper.lerp(tickDelta, prevAim, aim);
		return t * t * (3.0f - 2.0f * t);
	}

	public static double modifyFov(double vanilla, float tickDelta) {
		lastVanillaFov = (float) vanilla;
		float t = aimDelta(tickDelta);
		if (t <= 0.001f) {
			return vanilla;
		}
		MinecraftClient mc = MinecraftClient.getInstance();
		ItemStack cam = heldCamera(mc.player);
		if (cam.isEmpty()) {
			return vanilla;
		}
		RigState.Stats stats = RigState.stats(cam);
		if (!stats.hasLens) {
			return vanilla;
		}
		double half = FrameMath.halfTanV(stats.frameFocal(focal(stats))) / stats.aimMagnification;
		double target = Math.toDegrees(2.0 * Math.atan(half));
		return vanilla + (target - vanilla) * t;
	}

	/** 줌 정도에 맞춰 마우스 감도를 낮춤 (망원 350mm 에서도 조준 가능하도록). */
	public static double sensitivityScale() {
		if (aim <= 0.001f) {
			return 1.0;
		}
		double a = Math.tan(Math.toRadians(lastWorldFov * 0.5));
		double b = Math.tan(Math.toRadians(lastVanillaFov * 0.5));
		return MathHelper.clamp(a / Math.max(1.0E-4, b), 0.02, 1.0);
	}

	public static boolean hideFirstPersonModel() {
		return aim > 0.55f;
	}

	// ------------------------------------------------------------------------------------------
	// 연출

	public static void flash(float strength, long durationMs) {
		flashStartNanos = System.nanoTime();
		flashStrength = strength;
		flashDurationNanos = durationMs * 1_000_000L;
	}

	public static float flashAlpha() {
		long dt = System.nanoTime() - flashStartNanos;
		if (dt < 0 || dt > flashDurationNanos || flashStrength <= 0) {
			return 0.0f;
		}
		float t = dt / (float) flashDurationNanos;
		return flashStrength * (1.0f - t) * (1.0f - t);
	}

	// ------------------------------------------------------------------------------------------
	// AF 추적 (매 틱)

	public static void updateAf(MinecraftClient mc, ItemStack cam, RigState.Stats stats) {
		AF.clear();
		boolean show = stats.hasLens && (aimingNow || stats.afAssist);
		if (!show || mc.world == null || mc.player == null) {
			centerLocked = false;
			return;
		}
		Camera camera = mc.gameRenderer.getCamera();
		Vec3d eye = camera.getPos();
		FrameMath.Basis basis = FrameMath.Basis.of(camera.getPitch(), camera.getYaw());
		float f = focal(stats);
		double halfTan = FrameMath.halfTanV(stats.frameFocal(f) * (aimingNow ? stats.aimMagnification : 1.0f));
		double range = stats.rangeAt(f);
		double centerR = stats.centerRadius(aimingNow);
		boolean anyCenter = false;
		for (Entity e : mc.world.getOtherEntities(mc.player, new Box(eye, eye).expand(range),
				e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator() && !e.isInvisible())) {
			FrameMath.Projection pr = FrameMath.project(eye, basis, e.getBoundingBox().getCenter(), halfTan);
			if (!pr.inFrame() || pr.depth() > range) {
				continue;
			}
			boolean center = pr.radial() <= centerR;
			anyCenter |= center;
			AF.add(new AfTarget(e, center));
			if (AF.size() >= 16) {
				break;
			}
		}
		if (anyCenter && !centerLocked && aimingNow && ticks - lastBeepTick > 10) {
			lastBeepTick = ticks;
			mc.getSoundManager().play(PositionedSoundInstance.master(ModSounds.SHUTTER_FOCUS_BEEP, 1.0f, 0.35f));
		}
		centerLocked = anyCenter;
	}

	public static boolean slotFilled(ItemStack cam, AttachmentSlot slot) {
		return !RigState.get(cam, slot).isEmpty();
	}
}
