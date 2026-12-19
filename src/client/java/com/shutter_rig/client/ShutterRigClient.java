package com.shutter_rig.client;

import java.util.ArrayList;
import java.util.List;

import org.lwjgl.glfw.GLFW;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.particle.v1.ParticleFactoryRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.BuiltinItemRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.util.InputUtil;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

import com.shutter_rig.AttachmentItem;
import com.shutter_rig.AttachmentSlot;
import com.shutter_rig.SdCardItem;
import com.shutter_rig.CameraBodyItem;
import com.shutter_rig.ModItems;
import com.shutter_rig.ModPackets;
import com.shutter_rig.ModSounds;
import com.shutter_rig.RigState;
import com.shutter_rig.ShutterCaptureHandler;
import com.shutter_rig.ShutterRigMod;
import com.shutter_rig.client.anim.CameraAnimations;
import com.shutter_rig.ModBlocks;
import net.minecraft.client.gui.screen.ingame.HandledScreens;

/**
 * 클라이언트 진입점: 키 입력, 패킷 수신, 모델 로딩, 렌더러/HUD/파티클 등록.
 *
 * <p>키 (컨트롤 설정에서 변경 가능): R 촬영 · G 벌브(홀드) · C 부착물 GUI · J 공격/사진 모드.
 */
public final class ShutterRigClient implements ClientModInitializer {
	public static final String CATEGORY = "key.categories.shutter_rig";
	public static KeyBinding keyCapture;
	public static KeyBinding keyBulb;
	public static KeyBinding keyConfigure;
	public static KeyBinding keyMode;

	public static final Identifier BODY_MODEL = ShutterRigMod.id("item/rig/camera_body_base");

	private static boolean bulbKeyHeld;
	private static boolean wasAiming;
	private static boolean wasUsingCamera;

	@Override
	public void onInitializeClient() {
		keyCapture = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.shutter_rig.capture", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_R, CATEGORY));
		keyBulb = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.shutter_rig.bulb", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_G, CATEGORY));
		keyConfigure = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.shutter_rig.configure", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_C, CATEGORY));
		keyMode = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.shutter_rig.mode", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_J, CATEGORY));

		// 바디와 파츠를 별도 모델로 굽고, 렌더러가 소켓에 맞춰 조합합니다.
		ModelLoadingPlugin.register(context -> {
			List<Identifier> ids = new ArrayList<>();
			ids.add(BODY_MODEL);
			for (CameraBodyItem body : ModItems.BODIES) {
				ids.add(body.getBody().model);
			}
			for (AttachmentItem item : ModItems.ATTACHMENTS) {
				ids.add(item.getPartModel());
			}
			ids.add(com.shutter_rig.client.bag.CameraBagFeatureRenderer.WORN_MODEL);
			context.addModels(ids);
		});
		CameraBodyRenderer bodyRenderer = new CameraBodyRenderer();
		for (CameraBodyItem body : ModItems.BODIES) {
			BuiltinItemRendererRegistry.INSTANCE.register(body, bodyRenderer);
		}
		ParticleFactoryRegistry.getInstance().register(ShutterRigMod.FOCUS_BRACKET, FocusBracketParticle.Factory::new);

		HandledScreens.register(ModBlocks.WORKBENCH_SCREEN, WorkbenchScreen::new);
		// SD 카드 · 노트북 · 앨범 · 인화 사진
		HandledScreens.register(ModBlocks.LAPTOP_SCREEN, com.shutter_rig.client.photo.LaptopScreen::new);
		com.shutter_rig.photo.AlbumItem.clientOpener = hand -> net.minecraft.client.MinecraftClient.getInstance()
				.setScreen(new com.shutter_rig.client.photo.AlbumScreen(hand));
		BuiltinItemRendererRegistry.INSTANCE.register(ModItems.PHOTO_PRINT, new com.shutter_rig.client.photo.PhotoPrintRenderer());
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(com.shutter_rig.photo.PhotoStore.DATA,
				(client, handler, buf, sender) -> {
					java.util.UUID id = buf.readUuid();
					boolean found = buf.readBoolean();
					byte[] data = found ? buf.readByteArray(com.shutter_rig.photo.PhotoStore.MAX_BYTES) : null;
					com.shutter_rig.client.photo.PhotoCache.onData(client, id, found, data);
				});
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(com.shutter_rig.photo.PhotoStore.SAVED,
				(client, handler, buf, sender) -> buf.readUuid());
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((handler, client) ->
				client.execute(com.shutter_rig.client.photo.PhotoCache::clear));
		com.shutter_rig.client.bag.ClientBag.init();   // 카메라 가방: 화면 · B 키 · 크로스로 멘 모습
		CameraAnimations.init();   // playerAnimator: 카메라 든 자세·조준·벌브·반동
		HudRenderCallback.EVENT.register(ClientRigHud::render);
		ClientTickEvents.END_CLIENT_TICK.register(ShutterRigClient::tick);
		// 바닐라는 아이템 사용(우클릭 홀드 = 줌) 중 좌클릭 입력을 그냥 버림 → 그 전에 가로채서 셔터로
		ClientTickEvents.START_CLIENT_TICK.register(client -> {
			if (client.player == null || client.currentScreen != null || !isHoldingCamera(client)) {
				return;
			}
			// 연사: 좌클릭을 누르고 있으면 쿨다운이 끝날 때마다 계속 촬영 (공격 모드, 연사 가능한 바디만)
			ItemStack held = ClientRigState.heldCamera(client.player);
			if (client.options.attackKey.isPressed() && !held.isEmpty() && !client.player.isSpectator() && RigState.body(held).burst
					&& RigState.getMode(held) == RigState.Mode.ATTACK && ClientRigState.cooldownRemaining() <= 0
					&& ClientRigState.bulbCharge < 0.0f && System.nanoTime() - ClientRigState.lastShotNanos > 120_000_000L) {
				onShutterPressed(client);
			}
			if (!client.player.isUsingItem()) {
				return;
			}
			if (client.options.attackKey.wasPressed()) {
				while (client.options.attackKey.wasPressed()) {
					// 한 틱에 여러 번 눌려도 셔터는 한 번 (쿨다운은 서버가 판정)
				}
				interceptAttack(client);
			}
		});
		WorldRenderEvents.END.register(context -> {
			MonitorFeed.capture(MinecraftClient.getInstance());
			PhotoCapture.onWorldRenderEnd();
		});
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ClientRigState.reset());

		ClientPlayNetworking.registerGlobalReceiver(ModPackets.SYNC_STATE, (client, handler, buf, sender) -> {
			float exposure = buf.readFloat();
			int remaining = buf.readVarInt();
			int total = buf.readVarInt();
			float bulb = buf.readFloat();
			client.execute(() -> {
				ClientRigState.exposure = exposure;
				ClientRigState.cooldownEnd = ClientRigState.ticks + remaining;
				ClientRigState.cooldownTotal = total;
				ClientRigState.bulbCharge = bulb;
			});
		});
		ClientPlayNetworking.registerGlobalReceiver(ModPackets.CAPTURE_FX, (client, handler, buf, sender) -> {
			ModPackets.CaptureFx fx = ModPackets.CaptureFx.read(buf);
			client.execute(() -> CaptureEffects.play(client, fx));
		});
	}

	// ------------------------------------------------------------------------------------------

	public static boolean isHoldingCamera(MinecraftClient client) {
		return client.player != null && client.player.getMainHandStack().getItem() instanceof CameraBodyItem;
	}

	/** MinecraftClientMixin 에서 호출: 좌클릭을 셔터로 바꿉니다. true 면 바닐라 공격 취소. */
	public static boolean interceptAttack(MinecraftClient client) {
		if (!isHoldingCamera(client) || client.player.isSpectator()) {
			return false;
		}
		onShutterPressed(client);
		return true;
	}

	private static void tick(MinecraftClient client) {
		ClientPlayerEntity player = client.player;
		ClientRigState.ticks++;
		CameraAnimations.tick(client);
		ClientRigState.updateRenderRange(client.player);
		if (player == null) {
			return;
		}
		ItemStack cam = ClientRigState.heldCamera(player);
		boolean holding = !cam.isEmpty();
		if (!Float.isNaN(ClientRigState.pendingFocal) && ClientRigState.ticks >= ClientRigState.pendingFocalAt) {
			if (holding) {
				PacketByteBuf fb = PacketByteBufs.create();
				fb.writeFloat(ClientRigState.pendingFocal);
				ClientPlayNetworking.send(ModPackets.SET_FOCAL, fb);
			}
			ClientRigState.pendingFocal = Float.NaN;
		}
		boolean free = client.currentScreen == null;

		while (keyCapture.wasPressed()) {
			if (holding && free) {
				onShutterPressed(client);
			}
		}
		while (keyMode.wasPressed()) {
			if (holding && free) {
				ClientPlayNetworking.send(ModPackets.TOGGLE_MODE, PacketByteBufs.empty());
			}
		}
		while (keyConfigure.wasPressed()) {
			if (holding && free) {
				client.setScreen(new RigAttachmentScreen());
			}
		}

		// G 벌브 (홀드 → 떼기)
		boolean gDown = holding && free && keyBulb.isPressed();
		if (gDown && !bulbKeyHeld) {
			bulbKeyHeld = true;
			onBulbPressed(client, cam);
		} else if (!gDown && bulbKeyHeld) {
			bulbKeyHeld = false;
			onBulbReleased(client, cam);
		}

		// 조준 (우클릭 홀드)
		boolean usingCam = holding && player.isUsingItem() && player.getActiveItem().getItem() instanceof CameraBodyItem;
		boolean aimNow = usingCam && !player.isSneaking() && client.options.getPerspective().isFirstPerson();
		ClientRigState.aimingNow = aimNow;
		ClientRigState.prevAim = ClientRigState.aim;
		ClientRigState.aim = Math.max(0.0f, Math.min(1.0f, ClientRigState.aim + (aimNow ? 0.25f : -0.34f)));
		if (aimNow && !wasAiming) {
			client.getSoundManager().play(PositionedSoundInstance.master(ModSounds.LENS_ZOOM, 1.15f, 0.3f));
		}
		wasAiming = aimNow;

		// 사진 모드: Shift + 우클릭 홀드 = 장노출 사진
		boolean photo = holding && RigState.getMode(cam) == RigState.Mode.PHOTO;
		if (usingCam && player.isSneaking() && photo && !wasUsingCamera && !ClientRigState.photoBulbHolding) {
			ClientRigState.photoBulbHolding = true;
			ClientRigState.photoBulbStart = ClientRigState.ticks;
			client.getSoundManager().play(PositionedSoundInstance.master(ModSounds.SHUTTER_FOCUS_BEEP, 0.8f, 0.4f));
		} else if (ClientRigState.photoBulbHolding && !usingCam && !bulbKeyHeld) {
			ClientRigState.photoBulbHolding = false;
			if (photo) {
				takePhoto(client, cam, (ClientRigState.ticks - ClientRigState.photoBulbStart) / 20.0f);
			}
		}
		wasUsingCamera = usingCam;

		if (holding) {
			ClientRigState.updateAf(client, cam, RigState.stats(cam));
		} else {
			ClientRigState.AF.clear();
			ClientRigState.centerLocked = false;
		}
	}

	// ------------------------------------------------------------------------------------------
	// 셔터

	public static void onShutterPressed(MinecraftClient client) {
		ClientPlayerEntity player = client.player;
		ItemStack cam = ClientRigState.heldCamera(player);
		if (cam.isEmpty()) {
			return;
		}
		RigState.Stats stats = RigState.stats(cam);
		if (!stats.hasLens) {
			player.sendMessage(Text.translatable("message.shutter_rig.no_lens").formatted(Formatting.RED), true);
			return;
		}
		if (ClientRigState.cooldownRemaining() > 0 || ClientRigState.bulbCharge >= 0.0f) {
			return;
		}
		RigState.Mode mode = RigState.getMode(cam);
		if (mode == RigState.Mode.PHOTO) {
			takePhoto(client, cam, 0.0f);
			return;
		}
		float focal = ClientRigState.focal(stats);
		client.getSoundManager().play(PositionedSoundInstance.master(ModSounds.shutterFor(RigState.body(cam)), 1.0f, 0.9f));
		ClientRigState.lastShotNanos = System.nanoTime();
		ClientRigState.flash(stats.hasFlash ? 0.85f : 0.42f, 80);
		ClientRigState.cooldownEnd = ClientRigState.ticks + stats.cooldownTicks;   // 예측 (서버 sync 로 보정)
		ClientRigState.cooldownTotal = stats.cooldownTicks;
		sendCapture(RigState.Mode.ATTACK, focal);
	}

	private static void takePhoto(MinecraftClient client, ItemStack cam, float longExposureSeconds) {
		RigState.Stats stats = RigState.stats(cam);
		if (!stats.hasLens) {
			return;
		}
		ItemStack card = RigState.get(cam, AttachmentSlot.CARD);
		if (card.isEmpty()) {
			client.player.sendMessage(Text.translatable("message.shutter_rig.no_card").formatted(Formatting.RED), true);
			return;
		}
		if (SdCardItem.free(card) <= 0) {
			client.player.sendMessage(Text.translatable("message.shutter_rig.card_full").formatted(Formatting.RED), true);
			return;
		}
		if (ClientRigState.cooldownRemaining() > 0) {
			return;
		}
		float focal = ClientRigState.focal(stats);
		client.getSoundManager().play(PositionedSoundInstance.master(ModSounds.shutterFor(RigState.body(cam)), 1.0f, 0.9f));
		ClientRigState.lastShotNanos = System.nanoTime();
		ClientRigState.cooldownEnd = ClientRigState.ticks + ShutterCaptureHandler.PHOTO_COOLDOWN;
		ClientRigState.cooldownTotal = ShutterCaptureHandler.PHOTO_COOLDOWN;
		PhotoCapture.request(stats, focal, longExposureSeconds, RigState.getShutterCount(cam) + 1);
		sendCapture(RigState.Mode.PHOTO, focal);
	}

	private static void sendCapture(RigState.Mode mode, float focal) {
		PacketByteBuf buf = PacketByteBufs.create();
		buf.writeByte(mode.ordinal());
		buf.writeFloat(focal);
		ClientPlayNetworking.send(ModPackets.SHUTTER_CAPTURE, buf);
	}

	private static void onBulbPressed(MinecraftClient client, ItemStack cam) {
		if (RigState.getMode(cam) == RigState.Mode.PHOTO) {
			ClientRigState.photoBulbHolding = true;
			ClientRigState.photoBulbStart = ClientRigState.ticks;
			client.getSoundManager().play(PositionedSoundInstance.master(ModSounds.SHUTTER_FOCUS_BEEP, 0.8f, 0.4f));
			return;
		}
		ClientPlayNetworking.send(ModPackets.BULB_START, PacketByteBufs.empty());
	}

	private static void onBulbReleased(MinecraftClient client, ItemStack cam) {
		if (ClientRigState.photoBulbHolding) {
			ClientRigState.photoBulbHolding = false;
			if (!cam.isEmpty() && RigState.getMode(cam) == RigState.Mode.PHOTO) {
				takePhoto(client, cam, (ClientRigState.ticks - ClientRigState.photoBulbStart) / 20.0f);
			}
			return;
		}
		ClientPlayNetworking.send(ModPackets.BULB_RELEASE, PacketByteBufs.empty());
	}
}
