package com.shutter_rig.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.InGameHud;

import com.shutter_rig.client.ClientRigHud;

/** 카메라 프레임 HUD 가 그려지는 동안에는 바닐라 십자선(+공격 쿨다운 표시)을 숨깁니다. 중앙 표시는 HUD 가 대신 그림. */
@Mixin(InGameHud.class)
public abstract class InGameHudMixin {
	@Inject(method = "renderCrosshair", at = @At("HEAD"), cancellable = true, require = 0)
	private void shutter_rig$hideCrosshair(DrawContext context, CallbackInfo ci) {
		if (ClientRigHud.replacesCrosshair()) {
			ci.cancel();
		}
	}
}
