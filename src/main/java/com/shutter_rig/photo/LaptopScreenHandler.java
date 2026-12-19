package com.shutter_rig.photo;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ScreenHandlerContext;
import net.minecraft.screen.slot.Slot;

import com.shutter_rig.ModBlocks;
import com.shutter_rig.SdCardItem;

/**
 * 노트북 화면 핸들러: 칸 3개 (카드 리더 / 앨범 / 인화지) + 플레이어 인벤토리.
 * 제작대처럼 닫으면 올려 둔 물건은 돌려줍니다.
 */
public class LaptopScreenHandler extends ScreenHandler {
	public static final int CARD = 0;
	public static final int ALBUM = 1;
	public static final int PAPER = 2;
	/** 화면 좌표 (LaptopScreen 과 같음). */
	public static final int SLOT_X = 214;
	public static final int[] SLOT_Y = {26, 54, 82};
	public static final int INV_X = 32;
	public static final int INV_Y = 170;

	final Inventory inv;
	final ScreenHandlerContext context;

	public LaptopScreenHandler(int syncId, PlayerInventory playerInv) {
		this(syncId, playerInv, ScreenHandlerContext.EMPTY);
	}

	public LaptopScreenHandler(int syncId, PlayerInventory playerInv, ScreenHandlerContext context) {
		super(ModBlocks.LAPTOP_SCREEN, syncId);
		this.context = context;
		this.inv = new SimpleInventory(3) {
			@Override
			public void markDirty() {
				super.markDirty();
				LaptopScreenHandler.this.onContentChanged(this);
			}
		};
		this.addSlot(new Slot(this.inv, CARD, SLOT_X, SLOT_Y[0]) {
			@Override
			public boolean canInsert(ItemStack stack) {
				return stack.getItem() instanceof SdCardItem;
			}

			@Override
			public int getMaxItemCount() {
				return 1;
			}
		});
		this.addSlot(new Slot(this.inv, ALBUM, SLOT_X, SLOT_Y[1]) {
			@Override
			public boolean canInsert(ItemStack stack) {
				return stack.getItem() instanceof AlbumItem;
			}

			@Override
			public int getMaxItemCount() {
				return 1;
			}
		});
		this.addSlot(new Slot(this.inv, PAPER, SLOT_X, SLOT_Y[2]) {
			@Override
			public boolean canInsert(ItemStack stack) {
				return stack.isOf(Items.PAPER);
			}
		});
		for (int row = 0; row < 3; row++) {
			for (int col = 0; col < 9; col++) {
				this.addSlot(new Slot(playerInv, col + row * 9 + 9, INV_X + col * 18, INV_Y + row * 18));
			}
		}
		for (int col = 0; col < 9; col++) {
			this.addSlot(new Slot(playerInv, col, INV_X + col * 18, INV_Y + 58));
		}
	}

	public ItemStack card() {
		return this.inv.getStack(CARD);
	}

	public ItemStack album() {
		return this.inv.getStack(ALBUM);
	}

	public ItemStack paper() {
		return this.inv.getStack(PAPER);
	}

	@Override
	public ItemStack quickMove(PlayerEntity player, int index) {
		Slot slot = index >= 0 && index < this.slots.size() ? this.slots.get(index) : null;
		if (slot == null || !slot.hasStack()) {
			return ItemStack.EMPTY;
		}
		ItemStack stack = slot.getStack();
		ItemStack copy = stack.copy();
		if (index < 3) {
			if (!this.insertItem(stack, 3, 39, true)) {
				return ItemStack.EMPTY;
			}
		} else {
			int target = stack.getItem() instanceof SdCardItem ? CARD : stack.getItem() instanceof AlbumItem ? ALBUM
					: stack.isOf(Items.PAPER) ? PAPER : -1;
			if (target < 0 || !this.insertItem(stack, target, target + 1, false)) {
				return ItemStack.EMPTY;
			}
		}
		if (stack.isEmpty()) {
			slot.setStack(ItemStack.EMPTY);
		} else {
			slot.markDirty();
		}
		return copy;
	}

	@Override
	public boolean canUse(PlayerEntity player) {
		return canUse(this.context, player, ModBlocks.PHOTO_LAPTOP);
	}

	@Override
	public void onClosed(PlayerEntity player) {
		super.onClosed(player);
		this.context.run((world, pos) -> this.dropInventory(player, this.inv));
	}
}
