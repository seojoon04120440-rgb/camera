package com.shutter_rig.bag;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventories;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.collection.DefaultedList;

import com.shutter_rig.AttachmentItem;
import com.shutter_rig.AttachmentSlot;
import com.shutter_rig.CameraBodyItem;
import com.shutter_rig.SdCardItem;
import com.shutter_rig.ShutterRigMod;

/**
 * 카메라 가방: 칸 구성 · NBT 읽기/쓰기 · "메고 있음" 동기화.
 *
 * <p>칸 14개 = 카메라 2 · 렌즈 4 · SD 카드 4 · 액세서리(그 밖의 부품) 4. 내용물은 가방 아이템 NBT "Items" 에 들어갑니다.
 * 인벤토리(손 말고)에 가방이 있으면 몸에 크로스로 멘 모습이 보이고, 다른 플레이어도 볼 수 있게 서버가 알려 줍니다.
 */
public final class CameraBag {
	public enum Pocket {
		CAMERA(0, 2), LENS(2, 4), CARD(6, 4), ACCESSORY(10, 4);

		public final int start;
		public final int count;

		Pocket(int start, int count) {
			this.start = start;
			this.count = count;
		}

		public int end() {
			return this.start + this.count;
		}
	}

	public static final int SIZE = 14;
	/** EQUIP_ATTACHMENT 의 칸 번호가 이 값 이상이면 "가방의 (값 - BASE) 번 칸" 을 뜻합니다. */
	public static final int EQUIP_BASE = 1000;
	/** C2S: 인벤토리의 가방 열기 (단축키). */
	public static final Identifier OPEN = ShutterRigMod.id("open_bag");
	/** S2C: 어떤 플레이어가 가방을 메고 있는지 (UUID, boolean). */
	public static final Identifier WORN = ShutterRigMod.id("bag_worn");

	private static final Map<UUID, Boolean> WORN_STATE = new HashMap<>();

	private CameraBag() {
	}

	public static Pocket pocketOf(int index) {
		for (Pocket p : Pocket.values()) {
			if (index >= p.start && index < p.end()) {
				return p;
			}
		}
		return Pocket.ACCESSORY;
	}

	@Nullable
	public static Pocket pocketFor(ItemStack stack) {
		if (stack.isEmpty()) {
			return null;
		}
		if (stack.getItem() instanceof CameraBodyItem) {
			return Pocket.CAMERA;
		}
		if (stack.getItem() instanceof SdCardItem) {
			return Pocket.CARD;
		}
		if (stack.getItem() instanceof AttachmentItem att) {
			return att.getSlot() == AttachmentSlot.LENS ? Pocket.LENS : Pocket.ACCESSORY;
		}
		return null;
	}

	public static boolean accepts(Pocket pocket, ItemStack stack) {
		return pocketFor(stack) == pocket;
	}

	public static DefaultedList<ItemStack> read(ItemStack bag) {
		DefaultedList<ItemStack> items = DefaultedList.ofSize(SIZE, ItemStack.EMPTY);
		NbtCompound nbt = bag.getNbt();
		if (nbt != null && nbt.contains("Items", NbtElement.LIST_TYPE)) {
			Inventories.readNbt(nbt, items);
		}
		return items;
	}

	public static void write(ItemStack bag, DefaultedList<ItemStack> items) {
		NbtCompound nbt = bag.getOrCreateNbt();
		nbt.remove("Items");
		Inventories.writeNbt(nbt, items, false);
		if (nbt.isEmpty()) {
			bag.setNbt(null);
		}
	}

	/** 맞는 칸의 첫 빈자리에 넣음. 넣었으면 true (stack 은 그대로 리스트로 들어감). */
	public static boolean store(DefaultedList<ItemStack> items, ItemStack stack) {
		Pocket p = pocketFor(stack);
		if (p == null) {
			return false;
		}
		for (int i = p.start; i < p.end(); i++) {
			if (items.get(i).isEmpty()) {
				items.set(i, stack);
				return true;
			}
		}
		return false;
	}

	/** 플레이어 인벤토리에서 첫 가방 칸 (0~35, 그다음 왼손 40). 없으면 -1. 서버·클라이언트가 같은 순서를 씁니다. */
	public static int findBag(PlayerEntity player) {
		PlayerInventory inv = player.getInventory();
		for (int i = 0; i < PlayerInventory.MAIN_SIZE; i++) {
			if (inv.getStack(i).getItem() instanceof CameraBagItem) {
				return i;
			}
		}
		return inv.getStack(PlayerInventory.OFF_HAND_SLOT).getItem() instanceof CameraBagItem ? PlayerInventory.OFF_HAND_SLOT : -1;
	}

	/** 손에 들지 않은 가방이 인벤토리에 있으면 "메고 있음". */
	public static boolean isWorn(PlayerEntity player) {
		PlayerInventory inv = player.getInventory();
		for (int i = 0; i < PlayerInventory.MAIN_SIZE; i++) {
			if (i != inv.selectedSlot && inv.getStack(i).getItem() instanceof CameraBagItem) {
				return true;
			}
		}
		return false;
	}

	public static void init() {
		ServerPlayNetworking.registerGlobalReceiver(OPEN, (server, player, handler, buf, sender) -> server.execute(() -> {
			if (player.currentScreenHandler != player.playerScreenHandler || player.isSpectator()) {
				return;
			}
			int slot = findBag(player);
			if (slot < 0) {
				player.sendMessage(Text.translatable("message.shutter_rig.no_bag").formatted(Formatting.GRAY), true);
				return;
			}
			CameraBagItem.open(player, slot);
		}));
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (server.getTicks() % 10 != 0) {
				return;
			}
			for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
				boolean worn = isWorn(p);
				Boolean prev = WORN_STATE.put(p.getUuid(), worn);
				if (prev == null ? worn : prev != worn) {
					sendWorn(p, p, worn);
					for (ServerPlayerEntity other : PlayerLookup.tracking(p)) {
						if (other != p) {
							sendWorn(other, p, worn);
						}
					}
				}
			}
		});
		EntityTrackingEvents.START_TRACKING.register((entity, viewer) -> {
			if (entity instanceof ServerPlayerEntity p && Boolean.TRUE.equals(WORN_STATE.get(p.getUuid()))) {
				sendWorn(viewer, p, true);
			}
		});
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> WORN_STATE.remove(handler.player.getUuid()));
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> WORN_STATE.clear());
	}

	private static void sendWorn(ServerPlayerEntity to, ServerPlayerEntity who, boolean worn) {
		PacketByteBuf buf = PacketByteBufs.create();
		buf.writeUuid(who.getUuid());
		buf.writeBoolean(worn);
		ServerPlayNetworking.send(to, WORN, buf);
	}
}
