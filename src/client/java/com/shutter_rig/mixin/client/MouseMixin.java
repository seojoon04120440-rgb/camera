package com.shutter_rig.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.Mouse;

import com.shutter_rig.client.ClientRigState;

/** 조준 중 마우스 휠 = 줌 링, 줌 배율만큼 시점 감도 감소. */
@Mixin(Mouse.class)
public abstract class MouseMixin {
	@Inject(method = "onMouseScroll", at = @At("HEAD"), cancellable = true)
	private void shutter_rig$zoomRing(long window, double horizontal, double vertical, CallbackInfo ci) {
		if (ClientRigState.handleScroll(window, vertical)) {
			ci.cancel();
		}
	}

	@ModifyArg(method = "updateMouse", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/network/ClientPlayerEntity;changeLookDirection(DD)V"), index = 0, require = 0)
	private double shutter_rig$sensX(double dx) {
		return dx * ClientRigState.sensitivityScale();
	}

	@ModifyArg(method = "updateMouse", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/network/ClientPlayerEntity;changeLookDirection(DD)V"), index = 1, require = 0)
	private double shutter_rig$sensY(double dy) {
		return dy * ClientRigState.sensitivityScale();
	}
}
