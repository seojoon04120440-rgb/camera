package com.shutter_rig.bag;

import java.util.List;

import org.jetbrains.annotations.Nullable;

import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerFactory;
import net.minecraft.client.item.TooltipContext;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.collection.DefaultedList;
import net.minecraft.world.World;

import com.shutter_rig.ModSounds;
import com.shutter_rig.SdCardItem;

/** 카메라 가방 아이템. 들고 우클릭하거나 단축키(기본 B)로 열고, 인벤토리에 넣어 두면 크로스로 멘 모습이 됩니다. */
public class CameraBagItem extends Item {
	public CameraBagItem(Settings settings) {
		super(settings);
	}

	@Override
	public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
		ItemStack stack = user.getStackInHand(hand);
		if (!world.isClient && user instanceof ServerPlayerEntity sp) {
			open(sp, hand == Hand.MAIN_HAND ? user.getInventory().selectedSlot : PlayerInventory.OFF_HAND_SLOT);
		}
		return TypedActionResult.success(stack, world.isClient);
	}

	/** 인벤토리 invSlot 의 가방을 엽니다 (서버). */
	public static void open(ServerPlayerEntity player, int invSlot) {
		ItemStack bag = player.getInventory().getStack(invSlot);
		if (!(bag.getItem() instanceof CameraBagItem)) {
			return;
		}
		player.openHandledScreen(new ExtendedScreenHandlerFactory() {
			@Override
			public void writeScreenOpeningData(ServerPlayerEntity p, PacketByteBuf buf) {
				buf.writeVarInt(invSlot);
			}

			@Override
			public Text getDisplayName() {
				return bag.getName();
			}

			@Override
			public ScreenHandler createMenu(int syncId, PlayerInventory inv, PlayerEntity p) {
				return new CameraBagScreenHandler(syncId, inv, invSlot);
			}
		});
		player.getWorld().playSound(null, player.getX(), player.getY() + 1.0, player.getZ(), ModSounds.BAG_OPEN, SoundCategory.PLAYERS,
				0.7f, 0.95f + player.getRandom().nextFloat() * 0.1f);
	}

	@Override
	public boolean canBeNested() {
		return false;
	}

	@Override
	public void appendTooltip(ItemStack stack, @Nullable World world, List<Text> tooltip, TooltipContext context) {
		DefaultedList<ItemStack> items = CameraBag.read(stack);
		int[] n = new int[CameraBag.Pocket.values().length];
		int shots = 0;
		for (int i = 0; i < items.size(); i++) {
			ItemStack s = items.get(i);
			if (!s.isEmpty()) {
				n[CameraBag.pocketOf(i).ordinal()]++;
				if (s.getItem() instanceof SdCardItem) {
					shots += SdCardItem.free(s);
				}
			}
		}
		tooltip.add(Text.translatable("tooltip.shutter_rig.bag_counts", n[0], CameraBag.Pocket.CAMERA.count, n[1], CameraBag.Pocket.LENS.count,
				n[2], CameraBag.Pocket.CARD.count, n[3], CameraBag.Pocket.ACCESSORY.count).formatted(Formatting.GRAY));
		int listed = 0;
		for (ItemStack s : items) {
			if (!s.isEmpty() && listed < 6) {
				tooltip.add(Text.literal("  · ").append(s.getName()).formatted(Formatting.DARK_GRAY));
				listed++;
			}
		}
		if (n[2] > 0) {
			tooltip.add(Text.translatable("tooltip.shutter_rig.bag_shots", shots).formatted(Formatting.AQUA));
		}
		tooltip.add(Text.translatable("tooltip.shutter_rig.bag_hint").formatted(Formatting.DARK_GRAY));
	}
}
