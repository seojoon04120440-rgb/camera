package com.shutter_rig.client.bag;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import org.lwjgl.glfw.GLFW;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.gui.screen.ingame.HandledScreens;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.util.InputUtil;

import com.shutter_rig.ModBlocks;
import com.shutter_rig.bag.CameraBag;
import com.shutter_rig.client.ShutterRigClient;

/** 카메라 가방 클라이언트: 화면 · 단축키(B) · 멘 모습 렌더러 · 누가 메고 있는지. */
public final class ClientBag {
	private static final Set<UUID> WORN = new HashSet<>();
	public static KeyBinding keyBag;

	private ClientBag() {
	}

	public static boolean isWorn(UUID id) {
		return WORN.contains(id);
	}

	public static void init() {
		keyBag = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.shutter_rig.bag", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_B,
				ShutterRigClient.CATEGORY));
		HandledScreens.register(ModBlocks.BAG_SCREEN, CameraBagScreen::new);
		LivingEntityFeatureRendererRegistrationCallback.EVENT.register((type, renderer, helper, context) -> {
			if (renderer instanceof PlayerEntityRenderer player) {
				helper.register(new CameraBagFeatureRenderer(player));
			}
		});
		ClientPlayNetworking.registerGlobalReceiver(CameraBag.WORN, (client, handler, buf, sender) -> {
			UUID id = buf.readUuid();
			boolean worn = buf.readBoolean();
			client.execute(() -> {
				if (worn) {
					WORN.add(id);
				} else {
					WORN.remove(id);
				}
			});
		});
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(WORN::clear));
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (keyBag.wasPressed()) {
				if (client.player != null && client.currentScreen == null) {
					ClientPlayNetworking.send(CameraBag.OPEN, PacketByteBufs.empty());
				}
			}
		});
	}
}
