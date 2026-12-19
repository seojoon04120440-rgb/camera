package com.shutter_rig.photo;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

import com.shutter_rig.ModItems;
import com.shutter_rig.ModSounds;
import com.shutter_rig.SdCardItem;
import com.shutter_rig.ShutterRigMod;

/**
 * 노트북 동작 (C2S laptop_action: 동작, 원본(0 카드 / 1 앨범), 사진 번호).
 * 서버는 플레이어가 지금 노트북 화면을 열고 있는지 확인하고 그 칸의 물건으로만 처리합니다.
 */
public final class LaptopActions {
	public static final Identifier ACTION = ShutterRigMod.id("laptop_action");
	public static final int MOVE_ALL = 0;
	public static final int PRINT = 1;
	public static final int WIPE_CARD = 2;
	public static final int DELETE_ONE = 3;
	public static final int MOVE_ONE = 4;

	private LaptopActions() {
	}

	public static void init() {
		ServerPlayNetworking.registerGlobalReceiver(ACTION, (server, player, handler, buf, sender) -> {
			int action = buf.readVarInt();
			int source = buf.readVarInt();
			int index = buf.readVarInt();
			server.execute(() -> handle(player, action, source, index));
		});
	}

	private static void handle(ServerPlayerEntity player, int action, int source, int index) {
		if (!(player.currentScreenHandler instanceof LaptopScreenHandler h) || !h.canUse(player)) {
			return;
		}
		ItemStack card = h.card();
		ItemStack album = h.album();
		ItemStack src = source == 0 ? card : album;
		switch (action) {
			case MOVE_ALL, MOVE_ONE -> {
				if (card.isEmpty() || album.isEmpty()) {
					say(player, "message.shutter_rig.laptop_need_both", Formatting.RED);
					return;
				}
				List<UUID> from = SdCardItem.photos(card);
				List<UUID> to = SdCardItem.photos(album);
				List<UUID> keep = new ArrayList<>();
				int moved = 0;
				for (int i = 0; i < from.size(); i++) {
					UUID id = from.get(i);
					boolean pick = action == MOVE_ALL || i == index;
					if (pick && to.size() < AlbumItem.CAPACITY) {
						if (!to.contains(id)) {
							to.add(id);
						}
						moved++;
					} else {
						keep.add(id);
					}
				}
				SdCardItem.setPhotos(card, keep);
				SdCardItem.setPhotos(album, to);
				h.inv.markDirty();
				player.sendMessage(Text.translatable("message.shutter_rig.laptop_moved", moved, to.size(), AlbumItem.CAPACITY)
						.formatted(keep.isEmpty() ? Formatting.AQUA : Formatting.GOLD), true);
				player.playSound(ModSounds.ATTACHMENT_SNAP, SoundCategory.PLAYERS, 0.6f, 1.4f);
			}
			case PRINT -> {
				List<UUID> ids = src.isEmpty() ? List.of() : SdCardItem.photos(src);
				if (index < 0 || index >= ids.size()) {
					return;
				}
				ItemStack paper = h.paper();
				if (paper.isEmpty() && !player.getAbilities().creativeMode) {
					say(player, "message.shutter_rig.laptop_need_paper", Formatting.RED);
					return;
				}
				if (!player.getAbilities().creativeMode) {
					paper.decrement(1);
				}
				h.inv.markDirty();
				player.getInventory().offerOrDrop(PhotoPrintItem.of(ModItems.PHOTO_PRINT, ids.get(index)));
				player.playSound(SoundEvents.ITEM_BOOK_PAGE_TURN, SoundCategory.PLAYERS, 0.8f, 1.0f);
			}
			case WIPE_CARD -> {
				if (card.isEmpty()) {
					return;
				}
				SdCardItem.setPhotos(card, List.of());
				h.inv.markDirty();
				say(player, "message.shutter_rig.laptop_wiped", Formatting.YELLOW);
			}
			case DELETE_ONE -> {
				if (src.isEmpty()) {
					return;
				}
				List<UUID> ids = SdCardItem.photos(src);
				if (index >= 0 && index < ids.size()) {
					ids.remove(index);
					SdCardItem.setPhotos(src, ids);
					h.inv.markDirty();
				}
			}
			default -> { }
		}
	}

	private static void say(ServerPlayerEntity player, String key, Formatting color) {
		player.sendMessage(Text.translatable(key).formatted(color), true);
	}
}
