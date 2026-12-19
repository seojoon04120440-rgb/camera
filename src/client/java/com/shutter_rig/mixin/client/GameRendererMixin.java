package com.shutter_rig.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.render.Camera;
import net.minecraft.client.render.GameRenderer;

import com.shutter_rig.client.ClientRigState;

/** 우클릭 홀드 시 렌즈 초점거리에 맞는 실제 화각으로 줌 (월드 렌더용 FOV 만, 손 렌더는 그대로). */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
	@Inject(method = "getFov", at = @At("RETURN"), cancellable = true)
	private void shutter_rig$lensFov(Camera camera, float tickDelta, boolean changingFov, CallbackInfoReturnable<Double> cir) {
		if (!changingFov) {
			return;
		}
		double vanilla = cir.getReturnValue();
		double fov = ClientRigState.modifyFov(vanilla, tickDelta);
		ClientRigState.lastWorldFov = (float) fov;
		if (fov != vanilla) {
			cir.setReturnValue(fov);
		}
	}
}
