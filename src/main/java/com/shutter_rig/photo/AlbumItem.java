package com.shutter_rig.photo;

import java.util.List;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

import net.minecraft.client.item.TooltipContext;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.world.World;

import com.shutter_rig.SdCardItem;

/** 사진 앨범. 노트북에서 SD 카드 사진을 옮겨 담고, 들고 우클릭하면 책처럼 넘겨 봅니다. */
public class AlbumItem extends Item {
	public static final int CAPACITY = 160;
	/** 클라이언트가 등록 (앨범 화면 열기). 서버에선 null. */
	@Nullable
	public static Consumer<Hand> clientOpener;

	public AlbumItem(Settings settings) {
		super(settings);
	}

	@Override
	public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
		ItemStack stack = user.getStackInHand(hand);
		if (world.isClient && clientOpener != null) {
			clientOpener.accept(hand);
		}
		return TypedActionResult.success(stack, world.isClient);
	}

	@Override
	public void appendTooltip(ItemStack stack, @Nullable World world, List<Text> tooltip, TooltipContext context) {
		int n = SdCardItem.photos(stack).size();
		tooltip.add(Text.translatable("tooltip.shutter_rig.album_count", n, CAPACITY).formatted(Formatting.GRAY));
		tooltip.add(Text.translatable("tooltip.shutter_rig.album_hint").formatted(Formatting.DARK_GRAY));
	}
}
