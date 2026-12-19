package com.shutter_rig;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import net.minecraft.client.item.TooltipContext;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.world.World;

/**
 * SD 카드. 카메라의 CARD 슬롯에 끼우면 사진 모드로 찍은 사진이 여기에 쌓입니다.
 *
 * <p>사진 그림 자체는 서버 월드 폴더(shutter_rig_photos/&lt;uuid&gt;.png)에 있고, 카드에는 사진 id 목록만
 * 들어갑니다. 그래서 카드를 친구에게 건네거나 노트북에서 앨범으로 옮기면 친구도 같은 사진을 봅니다.
 */
public class SdCardItem extends AttachmentItem {
	private static final String KEY = "Photos";
	private final int capacity;
	private final String label;

	public SdCardItem(Settings settings, int capacity, String label) {
		super(settings, AttachmentSlot.CARD, Spec.mod(), "sd_card");
		this.capacity = capacity;
		this.label = label;
	}

	public int getCapacity() {
		return this.capacity;
	}

	public static List<UUID> photos(ItemStack card) {
		List<UUID> out = new ArrayList<>();
		NbtCompound nbt = card.getNbt();
		if (nbt == null || !nbt.contains(KEY, NbtElement.LIST_TYPE)) {
			return out;
		}
		NbtList list = nbt.getList(KEY, NbtElement.STRING_TYPE);
		for (int i = 0; i < list.size(); i++) {
			try {
				out.add(UUID.fromString(list.getString(i)));
			} catch (IllegalArgumentException ignored) {
			}
		}
		return out;
	}

	public static void setPhotos(ItemStack card, List<UUID> ids) {
		NbtList list = new NbtList();
		for (UUID id : ids) {
			list.add(NbtString.of(id.toString()));
		}
		card.getOrCreateNbt().put(KEY, list);
	}

	public static int free(ItemStack card) {
		if (!(card.getItem() instanceof SdCardItem sd)) {
			return 0;
		}
		return Math.max(0, sd.capacity - photos(card).size());
	}

	public static boolean add(ItemStack card, UUID id) {
		if (free(card) <= 0) {
			return false;
		}
		List<UUID> ids = photos(card);
		ids.add(id);
		setPhotos(card, ids);
		return true;
	}

	@Override
	public void appendTooltip(ItemStack stack, @Nullable World world, List<Text> tooltip, TooltipContext context) {
		int used = photos(stack).size();
		tooltip.add(Text.translatable("tooltip.shutter_rig.card_size", this.label).formatted(Formatting.GRAY));
		tooltip.add(Text.translatable("tooltip.shutter_rig.card_used", used, this.capacity)
				.formatted(used >= this.capacity ? Formatting.RED : Formatting.AQUA));
		tooltip.add(Text.translatable("tooltip.shutter_rig.card_hint").formatted(Formatting.DARK_GRAY));
	}
}
