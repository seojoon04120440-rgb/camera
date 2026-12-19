package com.shutter_rig.client;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.math.Vec3d;

import com.shutter_rig.ModPackets;
import com.shutter_rig.ShutterRigMod;
import com.shutter_rig.client.anim.CameraAnimations;

/** S2C capture_fx 연출: 초점 브라켓 파티클, 화이트 플래시 오버레이, 피격자 눈부심. */
public final class CaptureEffects {
	private CaptureEffects() {
	}

	public static void play(MinecraftClient client, ModPackets.CaptureFx fx) {
		ClientWorld world = client.world;
		if (world == null || client.player == null) {
			return;
		}
		int me = client.player.getId();
		boolean mine = fx.shooterId == me;
		boolean bulb = fx.has(ModPackets.CaptureFx.FLAG_BULB);
		boolean flash = fx.has(ModPackets.CaptureFx.FLAG_FLASH);

		for (ModPackets.CaptureFx.Hit hit : fx.hits) {
			double color = bulb ? 2.0 : (hit.center() ? 1.0 : 0.0);
			world.addParticle(ShutterRigMod.FOCUS_BRACKET, true, hit.x(), hit.y(), hit.z(), hit.size(), color, bulb ? 1.4 : 1.0);
			if (hit.center() && !bulb) {
				world.addParticle(ShutterRigMod.FOCUS_BRACKET, true, hit.x(), hit.y(), hit.z(), hit.size() * 0.45, 1.0, 0.7);
			}
			if (hit.entityId() == me && (flash || bulb)) {
				ClientRigState.flash(bulb ? 0.95f : 0.8f, bulb ? 520 : 380);   // 내가 찍힘: 눈부심
			}
		}

		if (!mine) {
			CameraAnimations.onShot(fx.shooterId);
		}
		if (mine) {
			if (bulb) {
				ClientRigState.flash(1.0f, 220);
				ClientRigState.lastShotNanos = System.nanoTime();
			}
			return;
		}
		// 다른 사람이 찍을 때: 플래시가 있으면 카메라 앞에 섬광 입자
		if (flash || bulb) {
			Vec3d o = fx.origin;
			world.addParticle(ParticleTypes.FLASH, o.x, o.y + 0.2, o.z, 0.0, 0.0, 0.0);
		}
		if (bulb && fx.radius > 0) {
			int n = 18;
			for (int i = 0; i < n; i++) {
				double a = Math.PI * 2 * i / n;
				world.addParticle(ShutterRigMod.FOCUS_BRACKET, true, fx.origin.x + Math.cos(a) * fx.radius * 0.5,
						fx.origin.y - 0.4, fx.origin.z + Math.sin(a) * fx.radius * 0.5, 0.5, 2.0, 0.8);
			}
		}
	}
}
