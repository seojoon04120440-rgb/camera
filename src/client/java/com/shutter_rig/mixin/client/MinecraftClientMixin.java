package com.shutter_rig.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.MinecraftClient;

import com.shutter_rig.client.ShutterRigClient;

/** 카메라를 들고 있으면 좌클릭 = 셔터, 블록 부수기 없음. */
@Mixin(MinecraftClient.class)
public abstract class MinecraftClientMixin {
	@Inject(method = "doAttack", at = @At("HEAD"), cancellable = true)
	private void shutter_rig$shutter(CallbackInfoReturnable<Boolean> cir) {
		if (ShutterRigClient.interceptAttack((MinecraftClient) (Object) this)) {
			cir.setReturnValue(false);
		}
	}

	@Inject(method = "handleBlockBreaking", at = @At("HEAD"), cancellable = true)
	private void shutter_rig$noBlockBreaking(boolean breaking, CallbackInfo ci) {
		if (ShutterRigClient.isHoldingCamera((MinecraftClient) (Object) this)) {
			ci.cancel();
		}
	}
}
