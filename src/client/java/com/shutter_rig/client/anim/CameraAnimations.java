package com.shutter_rig.client.anim;

import java.util.HashMap;
import java.util.Map;

import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationAccess;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationFactory;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.util.Identifier;

import com.shutter_rig.ShutterRigMod;
import com.shutter_rig.client.ClientRigState;

/** playerAnimator 연결: 플레이어마다 {@link CameraPoseAnimation} 레이어 하나 (우선순위 1000). */
public final class CameraAnimations {
	public static final Identifier LAYER = ShutterRigMod.id("camera_pose");
	private static final Map<Integer, Long> SHOTS = new HashMap<>();

	private CameraAnimations() {
	}

	public static void init() {
		PlayerAnimationFactory.ANIMATION_DATA_FACTORY.registerFactory(LAYER, 1000, CameraPoseAnimation::new);
	}

	/** 활성 여부와 상관없이 모든 플레이어의 가중치를 갱신 (IAnimation.tick 은 활성일 때만 불리므로). */
	public static void tick(MinecraftClient mc) {
		if (mc.world == null) {
			SHOTS.clear();
			return;
		}
		for (AbstractClientPlayerEntity p : mc.world.getPlayers()) {
			CameraPoseAnimation anim = get(p);
			if (anim != null) {
				anim.update();
			}
		}
		if (mc.world.getTime() % 200 == 0) {
			long now = System.nanoTime();
			SHOTS.values().removeIf(t -> now - t > 2_000_000_000L);
		}
	}

	private static CameraPoseAnimation get(AbstractClientPlayerEntity p) {
		try {
			IAnimation a = PlayerAnimationAccess.getPlayerAssociatedData(p).get(LAYER);
			return a instanceof CameraPoseAnimation c ? c : null;
		} catch (RuntimeException e) {
			return null;
		}
	}

	/** capture_fx 를 받았을 때 (다른 플레이어의 셔터 반동). */
	public static void onShot(int entityId) {
		SHOTS.put(entityId, System.nanoTime());
	}

	/** 반동 세기 1 → 0 (0.22초). */
	static float recoil(AbstractClientPlayerEntity p) {
		long t = p == MinecraftClient.getInstance().player ? ClientRigState.lastShotNanos : SHOTS.getOrDefault(p.getId(), 0L);
		double dt = (System.nanoTime() - t) / 1.0E9;
		if (t == 0L || dt < 0.0 || dt > 0.22) {
			return 0.0f;
		}
		float k = (float) (1.0 - dt / 0.22);
		return k * k;
	}
}
