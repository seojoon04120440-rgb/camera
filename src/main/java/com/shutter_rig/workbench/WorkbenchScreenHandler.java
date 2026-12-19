package com.shutter_rig.workbench;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ScreenHandlerContext;

import com.shutter_rig.ModBlocks;

/** 칸 없는 화면 핸들러: 서버가 "작업대 앞에 있는지"를 확인하는 용도. 제작은 workbench_craft 패킷으로. */
public class WorkbenchScreenHandler extends ScreenHandler {
	private final ScreenHandlerContext context;

	public WorkbenchScreenHandler(int syncId, PlayerInventory inventory) {
		this(syncId, inventory, ScreenHandlerContext.EMPTY);
	}

	public WorkbenchScreenHandler(int syncId, PlayerInventory inventory, ScreenHandlerContext context) {
		super(ModBlocks.WORKBENCH_SCREEN, syncId);
		this.context = context;
	}

	@Override
	public ItemStack quickMove(PlayerEntity player, int slot) {
		return ItemStack.EMPTY;
	}

	@Override
	public boolean canUse(PlayerEntity player) {
		return canUse(this.context, player, ModBlocks.OPTICS_WORKBENCH);
	}
}
