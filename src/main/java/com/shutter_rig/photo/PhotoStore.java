package com.shutter_rig.photo;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.jetbrains.annotations.Nullable;

import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.WorldSavePath;

import com.shutter_rig.AttachmentSlot;
import com.shutter_rig.CameraBodyItem;
import com.shutter_rig.RigState;
import com.shutter_rig.SdCardItem;
import com.shutter_rig.ShutterRigMod;

/**
 * 서버 쪽 사진 보관소.
 *
 * <p>사진 모드 셔터가 서버에서 통과하면 그 플레이어에게 "업로드 표" 를 한 장 줍니다. 클라이언트는 현상한
 * JPEG 을 조각내 올리고(C2S 한 패킷 32KB 제한), 다 모이면 서버가 그림인지·크기가 맞는지 확인한 뒤
 * 월드 폴더 shutter_rig_photos/&lt;uuid&gt;.jpg 에 쓰고 손에 든 카메라의 SD 카드에 id 를 적습니다.
 * 누구든 id 로 그림을 요청할 수 있어서 친구에게 카드·앨범·인화 사진을 건네면 같은 사진이 보입니다.
 */
public final class PhotoStore {
	public static final Identifier UPLOAD = ShutterRigMod.id("photo_upload");
	public static final Identifier REQUEST = ShutterRigMod.id("photo_request");
	public static final Identifier DATA = ShutterRigMod.id("photo_data");
	public static final Identifier SAVED = ShutterRigMod.id("photo_saved");

	public static final int CHUNK = 24_000;
	public static final int MAX_BYTES = 360_000;
	public static final int MAX_SIDE = 1024;
	private static final int TICKET_TICKS = 20 * 30;

	private static final Map<UUID, Upload> UPLOADS = new HashMap<>();
	private static final Map<UUID, Tickets> TICKETS = new HashMap<>();
	private static final Map<UUID, int[]> RATE = new HashMap<>();
	private static final Map<UUID, byte[]> CACHE = new LinkedHashMap<>(64, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<UUID, byte[]> e) {
			return this.size() > 96;
		}
	};

	private PhotoStore() {
	}

	private static final class Upload {
		UUID photo;
		byte[] buf;
		int total;
		int received;
		int length;
		long started;
	}

	private static final class Tickets {
		int count;
		int expires;
	}

	public static void init() {
		ServerPlayNetworking.registerGlobalReceiver(UPLOAD, (server, player, handler, buf, sender) -> {
			UUID photo = buf.readUuid();
			int index = buf.readVarInt();
			int total = buf.readVarInt();
			int length = buf.readVarInt();
			byte[] data = buf.readByteArray(CHUNK);
			server.execute(() -> receiveChunk(server, player, photo, index, total, length, data));
		});
		ServerPlayNetworking.registerGlobalReceiver(REQUEST, (server, player, handler, buf, sender) -> {
			UUID photo = buf.readUuid();
			server.execute(() -> serve(server, player, photo));
		});
	}

	/** 사진 모드 셔터가 통과할 때 (서버 스레드). */
	public static void grantTicket(ServerPlayerEntity player) {
		Tickets t = TICKETS.computeIfAbsent(player.getUuid(), k -> new Tickets());
		int now = player.getServer().getTicks();
		if (now > t.expires) {
			t.count = 0;
		}
		t.count = Math.min(4, t.count + 1);
		t.expires = now + TICKET_TICKS;
	}

	public static void forget(ServerPlayerEntity player) {
		UPLOADS.remove(player.getUuid());
		TICKETS.remove(player.getUuid());
		RATE.remove(player.getUuid());
	}

	public static Path dir(MinecraftServer server) {
		return server.getSavePath(WorldSavePath.ROOT).resolve("shutter_rig_photos");
	}

	private static Path file(MinecraftServer server, UUID id) {
		return dir(server).resolve(id + ".jpg");
	}

	private static void receiveChunk(MinecraftServer server, ServerPlayerEntity player, UUID photo, int index, int total, int length,
			byte[] data) {
		if (length <= 0 || length > MAX_BYTES || total <= 0 || total > (MAX_BYTES / CHUNK) + 1 || index < 0 || index >= total) {
			return;
		}
		Upload up = UPLOADS.get(player.getUuid());
		if (index == 0 || up == null || !up.photo.equals(photo)) {
			up = new Upload();
			up.photo = photo;
			up.buf = new byte[length];
			up.total = total;
			up.length = length;
			up.started = System.currentTimeMillis();
			UPLOADS.put(player.getUuid(), up);
		}
		int off = index * CHUNK;
		if (up.total != total || up.length != length || off + data.length > up.length) {
			UPLOADS.remove(player.getUuid());
			return;
		}
		System.arraycopy(data, 0, up.buf, off, data.length);
		up.received++;
		if (up.received < up.total) {
			return;
		}
		UPLOADS.remove(player.getUuid());
		finish(server, player, up);
	}

	private static void finish(MinecraftServer server, ServerPlayerEntity player, Upload up) {
		Tickets t = TICKETS.get(player.getUuid());
		if (t == null || t.count <= 0 || server.getTicks() > t.expires) {
			return;   // 서버에서 통과한 셔터 없이 올라온 그림은 버림
		}
		ItemStack camera = com.shutter_rig.ShutterCaptureHandler.heldCamera(player);
		if (!(camera.getItem() instanceof CameraBodyItem)) {
			return;
		}
		ItemStack card = RigState.get(camera, AttachmentSlot.CARD);
		if (card.isEmpty() || SdCardItem.free(card) <= 0) {
			player.sendMessage(Text.translatable("message.shutter_rig.card_full").formatted(Formatting.RED), true);
			return;
		}
		Path path = file(server, up.photo);
		try {
			BufferedImage img = ImageIO.read(new ByteArrayInputStream(up.buf));
			if (img == null || img.getWidth() > MAX_SIDE || img.getHeight() > MAX_SIDE || Files.exists(path)) {
				return;
			}
			Files.createDirectories(path.getParent());
			Files.write(path, up.buf);
		} catch (IOException e) {
			ShutterRigMod.LOGGER.warn("[ShutterRig] photo save failed", e);
			return;
		}
		t.count--;
		CACHE.put(up.photo, up.buf);
		SdCardItem.add(card, up.photo);
		RigState.set(camera, AttachmentSlot.CARD, card);
		player.getInventory().markDirty();
		int used = SdCardItem.photos(card).size();
		int cap = ((SdCardItem) card.getItem()).getCapacity();
		player.sendMessage(Text.translatable("message.shutter_rig.photo_to_card", used, cap)
				.formatted(used >= cap ? Formatting.GOLD : Formatting.AQUA), true);
		PacketByteBuf out = PacketByteBufs.create();
		out.writeUuid(up.photo);
		ServerPlayNetworking.send(player, SAVED, out);
	}

	@Nullable
	private static byte[] load(MinecraftServer server, UUID id) {
		byte[] b = CACHE.get(id);
		if (b != null) {
			return b;
		}
		Path path = file(server, id);
		try {
			if (!Files.isRegularFile(path) || Files.size(path) > MAX_BYTES) {
				return null;
			}
			b = Files.readAllBytes(path);
			CACHE.put(id, b);
			return b;
		} catch (IOException e) {
			return null;
		}
	}

	private static void serve(MinecraftServer server, ServerPlayerEntity player, UUID id) {
		int now = server.getTicks();
		int[] r = RATE.computeIfAbsent(player.getUuid(), k -> new int[] {now, 0});
		if (now - r[0] >= 20) {
			r[0] = now;
			r[1] = 0;
		}
		if (++r[1] > 12) {
			return;   // 초당 12장까지
		}
		byte[] data = load(server, id);
		PacketByteBuf out = PacketByteBufs.create();
		out.writeUuid(id);
		out.writeBoolean(data != null);
		if (data != null) {
			out.writeByteArray(data);
		}
		ServerPlayNetworking.send(player, DATA, out);
	}

	/** 노트북 "PC 로 내보내기" 등 서버가 그림을 다시 보낼 때. */
	public static boolean exists(MinecraftServer server, UUID id) {
		return CACHE.containsKey(id) || Files.isRegularFile(file(server, id));
	}
}
