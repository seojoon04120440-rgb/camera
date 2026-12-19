package com.shutter_rig.client.photo;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;

import org.jetbrains.annotations.Nullable;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;

import com.shutter_rig.ShutterRigMod;
import com.shutter_rig.photo.PhotoStore;

/**
 * 클라이언트 사진 캐시: 서버에서 받은(또는 방금 찍은) JPEG 을 텍스처로 올려 두고 id 로 찾습니다.
 * 없는 사진은 처음 볼 때 서버에 한 번 요청하고, 오는 동안은 null (호출 쪽이 "불러오는 중" 그림을 씀).
 */
public final class PhotoCache {
	public static final Identifier LOADING = ShutterRigMod.id("textures/misc/photo_loading.png");
	public static final Identifier BACK = ShutterRigMod.id("textures/misc/photo_back.png");
	private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.ROOT);

	private static final class Entry {
		Identifier texture;
		int width;
		int height;
		byte[] bytes;
		long requestedAt;
		boolean missing;
	}

	private static final Map<UUID, Entry> ENTRIES = new HashMap<>();

	private PhotoCache() {
	}

	/** 그 사진의 텍스처 id (준비 안 됐으면 요청만 하고 null). 렌더 스레드에서 호출. */
	@Nullable
	public static Identifier texture(UUID id) {
		Entry e = ENTRIES.computeIfAbsent(id, k -> new Entry());
		if (e.texture != null) {
			return e.texture;
		}
		long now = System.currentTimeMillis();
		if (!e.missing && now - e.requestedAt > 8000 && MinecraftClient.getInstance().getNetworkHandler() != null) {
			e.requestedAt = now;
			PacketByteBuf buf = PacketByteBufs.create();
			buf.writeUuid(id);
			ClientPlayNetworking.send(PhotoStore.REQUEST, buf);
		}
		return null;
	}

	public static boolean isMissing(UUID id) {
		Entry e = ENTRIES.get(id);
		return e != null && e.missing;
	}

	/** 가로/세로 비 (모르면 3:2). */
	public static float aspect(UUID id) {
		Entry e = ENTRIES.get(id);
		return e == null || e.height == 0 ? 1.5f : e.width / (float) e.height;
	}

	/** S2C photo_data (네트워크 스레드). */
	public static void onData(MinecraftClient client, UUID id, boolean found, @Nullable byte[] bytes) {
		if (!found || bytes == null) {
			client.execute(() -> ENTRIES.computeIfAbsent(id, k -> new Entry()).missing = true);
			return;
		}
		Util.getIoWorkerExecutor().execute(() -> decodeAndUpload(client, id, bytes));
	}

	/** 방금 찍은 사진을 서버 응답 기다리지 않고 바로 넣음. */
	public static void putLocal(MinecraftClient client, UUID id, byte[] bytes) {
		Util.getIoWorkerExecutor().execute(() -> decodeAndUpload(client, id, bytes));
	}

	private static void decodeAndUpload(MinecraftClient client, UUID id, byte[] bytes) {
		try {
			BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
			if (img == null) {
				return;
			}
			int w = img.getWidth(), h = img.getHeight();
			NativeImage ni = new NativeImage(w, h, false);
			for (int y = 0; y < h; y++) {
				for (int x = 0; x < w; x++) {
					int argb = img.getRGB(x, y);
					int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
					ni.setColor(x, y, 0xFF000000 | (b << 16) | (g << 8) | r);
				}
			}
			client.execute(() -> {
				Entry e = ENTRIES.computeIfAbsent(id, k -> new Entry());
				Identifier tex = ShutterRigMod.id("photo/" + id);
				NativeImageBackedTexture t = new NativeImageBackedTexture(ni);
				t.setFilter(true, false);
				client.getTextureManager().registerTexture(tex, t);
				e.texture = tex;
				e.width = w;
				e.height = h;
				e.bytes = bytes;
				e.missing = false;
			});
		} catch (Exception ex) {
			ShutterRigMod.LOGGER.warn("[ShutterRig] photo decode failed", ex);
		}
	}

	/** RGB 픽셀(ABGR NativeImage) → JPEG 바이트. IO 스레드. */
	public static byte[] encodeJpeg(NativeImage img, float quality) throws Exception {
		int w = img.getWidth(), h = img.getHeight();
		BufferedImage bi = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int abgr = img.getColor(x, y);
				int r = abgr & 0xFF, g = (abgr >> 8) & 0xFF, b = (abgr >> 16) & 0xFF;
				bi.setRGB(x, y, (r << 16) | (g << 8) | b);
			}
		}
		ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (MemoryCacheImageOutputStream ios = new MemoryCacheImageOutputStream(out)) {
			writer.setOutput(ios);
			ImageWriteParam p = writer.getDefaultWriteParam();
			p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
			p.setCompressionQuality(quality);
			writer.write(null, new IIOImage(bi, null, null), p);
		} finally {
			writer.dispose();
		}
		return out.toByteArray();
	}

	/** 조각내서 서버로 (메인 스레드). */
	public static void upload(UUID id, byte[] bytes) {
		int total = (bytes.length + PhotoStore.CHUNK - 1) / PhotoStore.CHUNK;
		for (int i = 0; i < total; i++) {
			int off = i * PhotoStore.CHUNK;
			int len = Math.min(PhotoStore.CHUNK, bytes.length - off);
			byte[] part = new byte[len];
			System.arraycopy(bytes, off, part, 0, len);
			PacketByteBuf buf = PacketByteBufs.create();
			buf.writeUuid(id);
			buf.writeVarInt(i);
			buf.writeVarInt(total);
			buf.writeVarInt(bytes.length);
			buf.writeByteArray(part);
			ClientPlayNetworking.send(PhotoStore.UPLOAD, buf);
		}
	}

	/** 노트북 "PC 로 내보내기": screenshots/shutter_rig 에 저장. 받은 사진만 가능. 저장한 파일 또는 null. */
	@Nullable
	public static File exportToPc(UUID id) {
		Entry e = ENTRIES.get(id);
		if (e == null || e.bytes == null) {
			return null;
		}
		File dir = new File(MinecraftClient.getInstance().runDirectory, "screenshots/shutter_rig");
		File f = new File(dir, "SR_" + LocalDateTime.now().format(STAMP) + "_" + id.toString().substring(0, 6) + ".jpg");
		try {
			Files.createDirectories(dir.toPath());
			Files.write(f.toPath(), e.bytes);
			return f;
		} catch (Exception ex) {
			return null;
		}
	}

	public static void clear() {
		MinecraftClient mc = MinecraftClient.getInstance();
		for (Entry e : ENTRIES.values()) {
			if (e.texture != null) {
				mc.getTextureManager().destroyTexture(e.texture);
			}
		}
		ENTRIES.clear();
	}
}
