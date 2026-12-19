package com.shutter_rig.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.entity.Entity;

import com.shutter_rig.client.ClientRigState;

/**
 * 바닐라는 몹을 대략 (크기 × 64)블록 밖에서 그리지 않아 좀비가 ~67m 에서 사라집니다.
 * 카메라를 든 동안에는 렌즈 최대 사거리까지 그려서 초망원으로 보이는 대상을 실제로 찍을 수 있게 합니다.
 */
@Mixin(Entity.class)
public abstract class EntityRenderRangeMixin {
	@Inject(method = "shouldRender(D)Z", at = @At("HEAD"), cancellable = true, require = 0)
	private void shutter_rig$lensRange(double distanceSq, CallbackInfoReturnable<Boolean> cir) {
		double r = ClientRigState.extendedRenderRange;
		if (r > 0.0 && distanceSq < r * r) {
			cir.setReturnValue(true);
		}
	}
}
