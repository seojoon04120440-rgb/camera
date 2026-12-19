package com.shutter_rig.photo;

import java.util.List;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import net.minecraft.client.item.TooltipContext;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.world.World;

/** 인화한 사진 한 장. 손에 들거나 아이템 액자에 걸면 사진이 보입니다. */
public class PhotoPrintItem extends Item {
	private static final String KEY = "Photo";

	public PhotoPrintItem(Settings settings) {
		super(settings);
	}

	@Nullable
	public static UUID photo(ItemStack stack) {
		if (stack.getNbt() == null || !stack.getNbt().containsUuid(KEY)) {
			return null;
		}
		return stack.getNbt().getUuid(KEY);
	}

	public static ItemStack of(Item item, UUID id) {
		ItemStack s = new ItemStack(item);
		s.getOrCreateNbt().putUuid(KEY, id);
		return s;
	}

	@Override
	public void appendTooltip(ItemStack stack, @Nullable World world, List<Text> tooltip, TooltipContext context) {
		UUID id = photo(stack);
		tooltip.add(Text.translatable(id == null ? "tooltip.shutter_rig.print_blank" : "tooltip.shutter_rig.print_hint").formatted(Formatting.GRAY));
		if (id != null) {
			tooltip.add(Text.literal("#" + id.toString().substring(0, 8).toUpperCase()).formatted(Formatting.DARK_GRAY));
		}
	}
}
