package com.shutter_rig.client.bag;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.slot.Slot;
import net.minecraft.text.Text;

import com.shutter_rig.ModItems;
import com.shutter_rig.SdCardItem;
import com.shutter_rig.bag.CameraBag;
import com.shutter_rig.bag.CameraBagScreenHandler;

/** 카메라 가방 화면: 캔버스 천 + 가죽 덮개 느낌. 주머니마다 이름표와 흐린 예시 아이콘. */
public class CameraBagScreen extends HandledScreen<CameraBagScreenHandler> {
	private static final int LEATHER = 0xFF5E3B24;
	private static final int LEATHER_DARK = 0xFF3E2716;
	private static final int CANVAS = 0xFF3B3E38;
	private static final int POCKET = 0xFF2C2E2A;
	private static final int STITCH = 0xFF9C8462;
	private static final int SLOT_EDGE = 0xFF5A5D55;
	private static final int SLOT_IN = 0xFF1C1D1B;
	private static final int CREAM = 0xFFEDE3CF;
	private static final int DIM = 0xFFA9A28F;
	private static final int ACCENT = 0xFFE2602A;
	private static final String[] LABELS = {"camera", "lens", "card", "accessory"};
	private ItemStack[] ghosts;

	public CameraBagScreen(CameraBagScreenHandler handler, PlayerInventory inventory, Text title) {
		super(handler, inventory, title);
		this.backgroundWidth = 176;
		this.backgroundHeight = 190;
	}

	@Override
	protected void init() {
		super.init();
		this.ghosts = new ItemStack[] {new ItemStack(ModItems.CAMERA_BODY), new ItemStack(ModItems.LENS_SIGMA_18_50),
				new ItemStack(ModItems.SD_CARD_16), new ItemStack(ModItems.FLASH_MINI)};
	}

	@Override
	public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
		this.renderBackground(ctx);
		super.render(ctx, mouseX, mouseY, delta);
		this.drawMouseoverTooltip(ctx, mouseX, mouseY);
	}

	@Override
	protected void drawBackground(DrawContext ctx, float delta, int mouseX, int mouseY) {
		int x = this.x, y = this.y, w = this.backgroundWidth, h = this.backgroundHeight;
		ctx.fill(x, y, x + w, y + h, LEATHER_DARK);
		ctx.fill(x + 1, y + 1, x + w - 1, y + h - 1, CANVAS);
		// 캔버스 짜임
		for (int yy = y + 16; yy < y + h - 2; yy += 2) {
			ctx.fill(x + 2, yy, x + w - 2, yy + 1, 0x0AFFFFFF);
		}
		// 가죽 덮개 띠 + 스티치
		ctx.fill(x + 1, y + 1, x + w - 1, y + 15, LEATHER);
		ctx.fill(x + 1, y + 15, x + w - 1, y + 16, LEATHER_DARK);
		for (int sx = x + 4; sx < x + w - 4; sx += 4) {
			ctx.fill(sx, y + 12, sx + 2, y + 13, STITCH);
			ctx.fill(sx, y + h - 4, sx + 2, y + h - 3, STITCH);
		}
		for (int sy = y + 18; sy < y + h - 4; sy += 4) {
			ctx.fill(x + 3, sy, x + 4, sy + 2, STITCH);
			ctx.fill(x + w - 4, sy, x + w - 3, sy + 2, STITCH);
		}
		ctx.fill(x + w - 14, y + 4, x + w - 8, y + 11, ACCENT);               // 주황 탭
		// 주머니 판
		for (CameraBag.Pocket p : CameraBag.Pocket.values()) {
			int[] pos = CameraBagScreenHandler.POCKET_POS[p.ordinal()];
			int px = x + pos[0] - 3, py = y + pos[1] - 13;
			ctx.fill(px, py, px + p.count * 18 + 6, py + 34, POCKET);
			ctx.fill(px, py + 33, px + p.count * 18 + 6, py + 34, LEATHER_DARK);
		}
		// 칸
		for (Slot slot : this.handler.slots) {
			int sx = x + slot.x, sy = y + slot.y;
			ctx.fill(sx - 1, sy - 1, sx + 17, sy + 17, SLOT_EDGE);
			ctx.fill(sx, sy, sx + 16, sy + 16, SLOT_IN);
		}
		// 빈 주머니 칸엔 흐린 예시 아이콘
		for (Slot slot : this.handler.slots) {
			if (slot instanceof CameraBagScreenHandler.PocketSlot ps && !slot.hasStack()) {
				int sx = x + slot.x, sy = y + slot.y;
				ctx.drawItem(this.ghosts[ps.pocket.ordinal()], sx, sy);
				ctx.getMatrices().push();
				ctx.getMatrices().translate(0.0f, 0.0f, 250.0f);
				ctx.fill(sx, sy, sx + 16, sy + 16, 0xC81C1D1B);
				ctx.getMatrices().pop();
			}
		}
		int locked = this.handler.lockedIndex();
		if (locked >= 0 && locked < this.handler.slots.size()) {
			Slot s = this.handler.slots.get(locked);
			ctx.fill(x + s.x - 1, y + s.y - 1, x + s.x + 17, y + s.y + 17, 0x60E2602A);
		}
	}

	@Override
	protected void drawForeground(DrawContext ctx, int mouseX, int mouseY) {
		ctx.drawText(this.textRenderer, this.title, 7, 4, CREAM, false);
		int shots = 0, cards = 0;
		for (int i = CameraBag.Pocket.CARD.start; i < CameraBag.Pocket.CARD.end(); i++) {
			ItemStack s = this.handler.getSlot(i).getStack();
			if (s.getItem() instanceof SdCardItem) {
				shots += SdCardItem.free(s);
				cards++;
			}
		}
		if (cards > 0) {
			Text t = Text.translatable("screen.shutter_rig.bag.shots", shots);
			ctx.drawText(this.textRenderer, t, this.backgroundWidth - 18 - this.textRenderer.getWidth(t), 4, DIM, false);
		}
		for (CameraBag.Pocket p : CameraBag.Pocket.values()) {
			int[] pos = CameraBagScreenHandler.POCKET_POS[p.ordinal()];
			ctx.getMatrices().push();
			ctx.getMatrices().translate(pos[0] - 1, pos[1] - 10, 0.0f);
			ctx.getMatrices().scale(0.75f, 0.75f, 1.0f);
			int used = 0;
			for (int i = p.start; i < p.end(); i++) {
				if (this.handler.getSlot(i).hasStack()) {
					used++;
				}
			}
			Text label = Text.translatable("screen.shutter_rig.bag." + LABELS[p.ordinal()]).append(Text.literal("  " + used + "/" + p.count));
			ctx.drawText(this.textRenderer, label, 0, 0, CREAM, false);
			ctx.getMatrices().pop();
		}
		ctx.drawText(this.textRenderer, this.playerInventoryTitle, CameraBagScreenHandler.INV_X, CameraBagScreenHandler.INV_Y - 11, DIM, false);
	}
}
