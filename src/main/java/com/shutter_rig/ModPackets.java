package com.shutter_rig;

import java.util.ArrayList;
import java.util.List;

import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * 네트워크 패킷 정의 (Fabric Networking API v1, 1.20.1).
 *
 * <pre>
 * C2S shutter_capture   : mode(byte) focal(float)
 * C2S bulb_start        : (없음)
 * C2S bulb_release      : (없음)
 * C2S equip_attachment  : slot(byte) inventorySlot(varint, -1 = 해제)
 * C2S toggle_mode       : (없음)
 * C2S workbench_craft   : recipeId(string) times(byte)
 * S2C sync_state        : exposure(float) cooldownRemaining(varint) cooldownTotal(varint) bulbCharge(float, -1 = 아님)
 * S2C capture_fx        : CaptureFx (아래 참조)
 * </pre>
 * 페이로드 읽기는 네트워크 스레드에서, 게임 로직은 server.execute(...) 로 메인 스레드에서 처리합니다.
 */
public final class ModPackets {
	public static final Identifier SHUTTER_CAPTURE = ShutterRigMod.id("shutter_capture");
	public static final Identifier BULB_START = ShutterRigMod.id("bulb_start");
	public static final Identifier BULB_RELEASE = ShutterRigMod.id("bulb_release");
	public static final Identifier EQUIP_ATTACHMENT = ShutterRigMod.id("equip_attachment");
	public static final Identifier TOGGLE_MODE = ShutterRigMod.id("toggle_mode");
	public static final Identifier WORKBENCH_CRAFT = ShutterRigMod.id("workbench_craft");
	/** C2S: 손에 든 카메라의 줌 위치 저장 (카메라마다 따로). */
	public static final Identifier SET_FOCAL = ShutterRigMod.id("set_focal");
	public static final Identifier SYNC_STATE = ShutterRigMod.id("sync_state");
	public static final Identifier CAPTURE_FX = ShutterRigMod.id("capture_fx");

	private ModPackets() {
	}

	public static void registerServerReceivers() {
		ServerPlayNetworking.registerGlobalReceiver(SHUTTER_CAPTURE, (server, player, handler, buf, sender) -> {
			int mode = buf.readByte();
			float focal = buf.readFloat();
			if (!Float.isFinite(focal)) {
				return;
			}
			server.execute(() -> ShutterCaptureHandler.capture(player, RigState.Mode.byId(mode), focal));
		});
		ServerPlayNetworking.registerGlobalReceiver(BULB_START, (server, player, handler, buf, sender) ->
				server.execute(() -> ShutterCaptureHandler.beginBulb(player, RigState.BulbSource.KEY)));
		ServerPlayNetworking.registerGlobalReceiver(BULB_RELEASE, (server, player, handler, buf, sender) ->
				server.execute(() -> ShutterCaptureHandler.releaseBulb(player, RigState.BulbSource.KEY)));
		ServerPlayNetworking.registerGlobalReceiver(EQUIP_ATTACHMENT, (server, player, handler, buf, sender) -> {
			int slot = buf.readByte();
			int invSlot = buf.readVarInt();
			server.execute(() -> ShutterCaptureHandler.equip(player, AttachmentSlot.byIndex(slot), invSlot));
		});
		ServerPlayNetworking.registerGlobalReceiver(TOGGLE_MODE, (server, player, handler, buf, sender) ->
				server.execute(() -> ShutterCaptureHandler.toggleMode(player)));
		ServerPlayNetworking.registerGlobalReceiver(SET_FOCAL, (server, player, handler, buf, sender) -> {
			float focal = buf.readFloat();
			server.execute(() -> {
				ItemStack camera = ShutterCaptureHandler.heldCamera(player);
				RigState.Stats stats = RigState.stats(camera);
				if (!camera.isEmpty() && stats.lens != null && Float.isFinite(focal)) {
					RigState.saveFocal(camera, stats.lens, stats.clampFocal(focal));
				}
			});
		});
		ServerPlayNetworking.registerGlobalReceiver(WORKBENCH_CRAFT, (server, player, handler, buf, sender) -> {
			String id = buf.readString(64);
			int times = buf.readByte();
			server.execute(() -> com.shutter_rig.workbench.WorkbenchRecipes.craft(player, id, times));
		});
	}

	// ------------------------------------------------------------------------------------------
	// S2C

	public static void sendSyncState(ServerPlayerEntity player, RigState.Runtime rt, int now) {
		PacketByteBuf buf = PacketByteBufs.create();
		buf.writeFloat(rt.exposure);
		buf.writeVarInt(Math.max(0, rt.cooldownUntil - now));
		buf.writeVarInt(Math.max(1, rt.cooldownTotal));
		buf.writeFloat(rt.bulbActive ? rt.bulbCharge : -1.0f);
		ServerPlayNetworking.send(player, SYNC_STATE, buf);
	}

	/** 촬영 연출을 촬영자 + 주변 48블록 플레이어에게 보냅니다. */
	public static void broadcastCaptureFx(ServerPlayerEntity shooter, CaptureFx fx) {
		PacketByteBuf template = PacketByteBufs.create();
		fx.write(template);
		ServerWorld world = (ServerWorld) shooter.getWorld();
		boolean sentToShooter = false;
		for (ServerPlayerEntity p : PlayerLookup.around(world, fx.origin, 48.0)) {
			ServerPlayNetworking.send(p, CAPTURE_FX, PacketByteBufs.copy(template));
			sentToShooter |= p == shooter;
		}
		if (!sentToShooter) {
			ServerPlayNetworking.send(shooter, CAPTURE_FX, PacketByteBufs.copy(template));
		}
	}

	/** 촬영 연출 페이로드. 공통 코드라 서버·클라이언트가 같은 직렬화를 씁니다. */
	public static final class CaptureFx {
		public static final int FLAG_FLASH = 1;
		public static final int FLAG_BULB = 2;
		public static final int FLAG_PHOTO = 4;

		public int shooterId;
		public int flags;
		public Vec3d origin = Vec3d.ZERO;
		public float radius;
		public final List<Hit> hits = new ArrayList<>();

		public record Hit(int entityId, boolean center, float x, float y, float z, float size) {
		}

		public boolean has(int flag) {
			return (this.flags & flag) != 0;
		}

		public void write(PacketByteBuf buf) {
			buf.writeVarInt(this.shooterId);
			buf.writeByte(this.flags);
			buf.writeDouble(this.origin.x);
			buf.writeDouble(this.origin.y);
			buf.writeDouble(this.origin.z);
			buf.writeFloat(this.radius);
			buf.writeVarInt(this.hits.size());
			for (Hit h : this.hits) {
				buf.writeVarInt(h.entityId());
				buf.writeBoolean(h.center());
				buf.writeFloat(h.x());
				buf.writeFloat(h.y());
				buf.writeFloat(h.z());
				buf.writeFloat(h.size());
			}
		}

		public static CaptureFx read(PacketByteBuf buf) {
			CaptureFx fx = new CaptureFx();
			fx.shooterId = buf.readVarInt();
			fx.flags = buf.readByte();
			fx.origin = new Vec3d(buf.readDouble(), buf.readDouble(), buf.readDouble());
			fx.radius = buf.readFloat();
			int n = MathHelper.clamp(buf.readVarInt(), 0, 64);
			for (int i = 0; i < n; i++) {
				fx.hits.add(new Hit(buf.readVarInt(), buf.readBoolean(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat()));
			}
			return fx;
		}
	}
}
