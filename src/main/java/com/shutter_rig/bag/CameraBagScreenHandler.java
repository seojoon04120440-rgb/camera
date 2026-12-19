package com.shutter_rig.bag;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.collection.DefaultedList;

import com.shutter_rig.ModBlocks;
import com.shutter_rig.ModSounds;

/**
 * 가방 화면: 가방 칸 14개 + 플레이어 인벤토리. 바뀔 때마다 가방 아이템 NBT 에 바로 저장합니다.
 * 열어 둔 가방 자체는 잠가서(집기 · 숫자키 · F 교체 금지) 복사나 분실이 생기지 않게 합니다.
 */
public class CameraBagScreenHandler extends ScreenHandler {
	/** 화면 좌표 (CameraBagScreen 과 같음). 주머니별 [x, y] 시작점과 칸 간격 18. */
	public static final int[][] POCKET_POS = {{8, 30}, {98, 30}, {8, 66}, {98, 66}};
	public static final int INV_X = 8;
	public static final int INV_Y = 108;

	final int bagSlot;
	final PlayerEntity owner;
	final ItemStack bag;
	final SimpleInventory inv;
	private boolean loading;
	/** 화면 슬롯 번호로 잠긴 칸 (가방 자체). 왼손이면 -1. */
	private int lockedIndex = -1;

	public CameraBagScreenHandler(int syncId, PlayerInventory playerInv, PacketByteBuf buf) {
		this(syncId, playerInv, buf.readVarInt());
	}

	public CameraBagScreenHandler(int syncId, PlayerInventory playerInv, int bagSlot) {
		super(ModBlocks.BAG_SCREEN, syncId);
		this.bagSlot = bagSlot;
		this.owner = playerInv.player;
		this.bag = bagSlot >= 0 && bagSlot < playerInv.size() ? playerInv.getStack(bagSlot) : ItemStack.EMPTY;
		this.inv = new SimpleInventory(CameraBag.SIZE) {
			@Override
			public void markDirty() {
				super.markDirty();
				CameraBagScreenHandler.this.save();
				CameraBagScreenHandler.this.onContentChanged(this);
			}
		};
		this.loading = true;
		DefaultedList<ItemStack> items = CameraBag.read(this.bag);
		for (int i = 0; i < CameraBag.SIZE; i++) {
			this.inv.setStack(i, items.get(i));
		}
		this.loading = false;

		for (CameraBag.Pocket pocket : CameraBag.Pocket.values()) {
			int[] pos = POCKET_POS[pocket.ordinal()];
			for (int k = 0; k < pocket.count; k++) {
				this.addSlot(new PocketSlot(this.inv, pocket.start + k, pos[0] + k * 18, pos[1], pocket));
			}
		}
		for (int row = 0; row < 3; row++) {
			for (int col = 0; col < 9; col++) {
				addPlayerSlot(playerInv, col + row * 9 + 9, INV_X + col * 18, INV_Y + row * 18);
			}
		}
		for (int col = 0; col < 9; col++) {
			addPlayerSlot(playerInv, col, INV_X + col * 18, INV_Y + 58);
		}
	}

	private void addPlayerSlot(PlayerInventory playerInv, int index, int x, int y) {
		if (index == this.bagSlot) {
			this.lockedIndex = this.slots.size();
			this.addSlot(new Slot(playerInv, index, x, y) {
				@Override
				public boolean canTakeItems(PlayerEntity player) {
					return false;
				}

				@Override
				public boolean canInsert(ItemStack stack) {
					return false;
				}
			});
		} else {
			this.addSlot(new Slot(playerInv, index, x, y));
		}
	}

	public int lockedIndex() {
		return this.lockedIndex;
	}

	private void save() {
		if (this.loading || this.bag.isEmpty() || this.owner.getInventory().getStack(this.bagSlot) != this.bag) {
			return;
		}
		DefaultedList<ItemStack> items = DefaultedList.ofSize(CameraBag.SIZE, ItemStack.EMPTY);
		for (int i = 0; i < CameraBag.SIZE; i++) {
			items.set(i, this.inv.getStack(i));
		}
		CameraBag.write(this.bag, items);
	}

	@Override
	public void onSlotClick(int slotIndex, int button, SlotActionType actionType, PlayerEntity player) {
		if (slotIndex >= 0 && slotIndex == this.lockedIndex) {
			return;
		}
		if (actionType == SlotActionType.SWAP && (button == this.bagSlot || button == 40 && this.bagSlot == PlayerInventory.OFF_HAND_SLOT)) {
			return;
		}
		super.onSlotClick(slotIndex, button, actionType, player);
	}

	@Override
	public ItemStack quickMove(PlayerEntity player, int index) {
		Slot slot = index >= 0 && index < this.slots.size() ? this.slots.get(index) : null;
		if (slot == null || !slot.hasStack() || index == this.lockedIndex) {
			return ItemStack.EMPTY;
		}
		ItemStack stack = slot.getStack();
		ItemStack copy = stack.copy();
		int size = CameraBag.SIZE;
		if (index < size) {
			if (!this.insertItem(stack, size, size + 36, true)) {
				return ItemStack.EMPTY;
			}
		} else {
			CameraBag.Pocket pocket = CameraBag.pocketFor(stack);
			if (pocket == null || !this.insertItem(stack, pocket.start, pocket.end(), false)) {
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
		return !this.bag.isEmpty() && player.getInventory().getStack(this.bagSlot) == this.bag && this.bag.getItem() instanceof CameraBagItem;
	}

	@Override
	public void onClosed(PlayerEntity player) {
		super.onClosed(player);
		this.save();
		if (!player.getWorld().isClient) {
			player.getWorld().playSound(null, player.getX(), player.getY() + 1.0, player.getZ(), ModSounds.BAG_CLOSE, SoundCategory.PLAYERS,
					0.6f, 0.95f + player.getRandom().nextFloat() * 0.1f);
		}
	}

	/** 주머니 칸: 맞는 종류만, 한 칸에 하나. */
	public static class PocketSlot extends Slot {
		public final CameraBag.Pocket pocket;

		PocketSlot(SimpleInventory inv, int index, int x, int y, CameraBag.Pocket pocket) {
			super(inv, index, x, y);
			this.pocket = pocket;
		}

		@Override
		public boolean canInsert(ItemStack stack) {
			return CameraBag.accepts(this.pocket, stack);
		}

		@Override
		public int getMaxItemCount() {
			return 1;
		}
	}
}
