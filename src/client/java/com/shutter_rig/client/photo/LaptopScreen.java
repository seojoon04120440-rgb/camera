package com.shutter_rig.client.photo;

import java.io.File;
import java.util.List;
import java.util.UUID;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

import com.shutter_rig.SdCardItem;
import com.shutter_rig.photo.AlbumItem;
import com.shutter_rig.photo.LaptopActions;
import com.shutter_rig.photo.LaptopScreenHandler;

/**
 * 사진 작업 노트북 화면.
 *
 * <p>왼쪽은 노트북 화면처럼 그린 사진 보관함(SD 카드 / 앨범 탭, 한 쪽 12장, 넘기기),
 * 오른쪽은 카드 리더·앨범·인화지 칸과 동작 버튼. 사진을 누르면 고르고, 두 번 누르면 크게 봅니다.
 */
public class LaptopScreen extends HandledScreen<LaptopScreenHandler> {
	private static final int SHELL = 0xFF2E3136;
	private static final int SHELL_EDGE = 0xFF45494F;
	private static final int SCREEN = 0xFF0E1013;
	private static final int TEXT = 0xFFE6E8EB;
	private static final int DIM = 0xFF8C939C;
	private static final int ACCENT = 0xFFF2A93B;
	private static final int COLS = 4;
	private static final int ROWS = 3;
	private static final int PER_PAGE = COLS * ROWS;
	private static final int GX = 10, GY = 24, CW = 42, CH = 28, GAP_X = 3, GAP_Y = 12;

	private int source;       // 0 = SD 카드, 1 = 앨범
	private int page;
	private int selected = -1;
	private boolean zoom;
	private long wipeArmedUntil;
	private ButtonWidget wipeButton;
	private Text status = Text.empty();
	private long statusUntil;

	public LaptopScreen(LaptopScreenHandler handler, PlayerInventory inventory, Text title) {
		super(handler, inventory, title);
		this.backgroundWidth = 256;
		this.backgroundHeight = 252;
		this.playerInventoryTitleY = this.backgroundHeight - 94;
		this.playerInventoryTitleX = LaptopScreenHandler.INV_X;
	}

	@Override
	protected void init() {
		super.init();
		this.y = Math.max(0, this.y);   // 작은 화면에서 위가 잘리지 않게
		int rx = this.x + 192;
		this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.shutter_rig.laptop.move_all"), b -> send(LaptopActions.MOVE_ALL, 0, 0))
				.dimensions(rx, this.y + 104, 58, 16).build());
		this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.shutter_rig.laptop.print"), b -> {
			if (this.selected >= 0) {
				send(LaptopActions.PRINT, this.source, this.selected);
			}
		}).dimensions(rx, this.y + 122, 58, 16).build());
		this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.shutter_rig.laptop.export"), b -> exportSelected())
				.dimensions(rx, this.y + 140, 58, 16).build());
		this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.shutter_rig.laptop.delete"), b -> {
			if (this.selected >= 0) {
				send(LaptopActions.DELETE_ONE, this.source, this.selected);
				this.selected = -1;
				this.zoom = false;
			}
		}).dimensions(this.x + 8, this.y + 152, 56, 14).build());
		this.wipeButton = this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.shutter_rig.laptop.wipe"), b -> {
			long now = System.currentTimeMillis();
			if (now < this.wipeArmedUntil) {
				send(LaptopActions.WIPE_CARD, 0, 0);
				this.wipeArmedUntil = 0;
				this.selected = -1;
			} else {
				this.wipeArmedUntil = now + 3000;
			}
		}).dimensions(this.x + 66, this.y + 152, 70, 14).build());
		this.addDrawableChild(ButtonWidget.builder(Text.literal("<"), b -> flip(-1)).dimensions(this.x + 146, this.y + 152, 18, 14).build());
		this.addDrawableChild(ButtonWidget.builder(Text.literal(">"), b -> flip(1)).dimensions(this.x + 166, this.y + 152, 18, 14).build());
	}

	private void send(int action, int src, int index) {
		PacketByteBuf buf = PacketByteBufs.create();
		buf.writeVarInt(action);
		buf.writeVarInt(src);
		buf.writeVarInt(index);
		ClientPlayNetworking.send(LaptopActions.ACTION, buf);
	}

	private List<UUID> photos() {
		ItemStack s = this.source == 0 ? this.handler.card() : this.handler.album();
		return s.isEmpty() ? List.of() : SdCardItem.photos(s);
	}

	private void flip(int d) {
		int pages = Math.max(1, (photos().size() + PER_PAGE - 1) / PER_PAGE);
		this.page = Math.floorMod(this.page + d, pages);
		this.zoom = false;
	}

	private void exportSelected() {
		List<UUID> ids = photos();
		if (this.selected < 0 || this.selected >= ids.size()) {
			return;
		}
		File f = PhotoCache.exportToPc(ids.get(this.selected));
		this.status = f == null ? Text.translatable("screen.shutter_rig.laptop.export_wait").formatted(Formatting.RED)
				: Text.translatable("screen.shutter_rig.laptop.exported", f.getName()).formatted(Formatting.GREEN);
		this.statusUntil = System.currentTimeMillis() + 4000;
	}

	@Override
	protected void drawBackground(DrawContext ctx, float delta, int mouseX, int mouseY) {
		int x = this.x, y = this.y;
		// 노트북 몸체 + 화면 베젤
		ctx.fill(x, y, x + this.backgroundWidth, y + this.backgroundHeight, SHELL_EDGE);
		ctx.fill(x + 1, y + 1, x + this.backgroundWidth - 1, y + this.backgroundHeight - 1, SHELL);
		ctx.fill(x + 4, y + 4, x + 188, y + 150, 0xFF050607);
		ctx.fill(x + 6, y + 6, x + 186, y + 148, SCREEN);
		ctx.fill(x + 94, y + 4, x + 98, y + 5, 0xFF30343A);                       // 카메라 구멍
		// 오른쪽 칸 라벨 받침
		for (int i = 0; i < 3; i++) {
			int sy = y + LaptopScreenHandler.SLOT_Y[i];
			ctx.fill(x + LaptopScreenHandler.SLOT_X - 1, sy - 1, x + LaptopScreenHandler.SLOT_X + 17, sy + 17, 0xFF8B8B8B);
			ctx.fill(x + LaptopScreenHandler.SLOT_X, sy, x + LaptopScreenHandler.SLOT_X + 16, sy + 16, 0xFF373737);
		}
		// 인벤토리 칸
		for (int r = 0; r < 4; r++) {
			for (int c = 0; c < 9; c++) {
				int sx = x + LaptopScreenHandler.INV_X + c * 18;
				int sy = y + LaptopScreenHandler.INV_Y + r * 18 + (r == 3 ? 4 : 0);
				ctx.fill(sx - 1, sy - 1, sx + 17, sy + 17, 0xFF8B8B8B);
				ctx.fill(sx, sy, sx + 16, sy + 16, 0xFF373737);
			}
		}
		drawGallery(ctx, mouseX, mouseY);
	}

	private void drawGallery(DrawContext ctx, int mouseX, int mouseY) {
		int x = this.x, y = this.y;
		// 탭
		String[] tabs = {Text.translatable("screen.shutter_rig.laptop.tab_card").getString(), Text.translatable("screen.shutter_rig.laptop.tab_album").getString()};
		int tx = x + 10;
		for (int i = 0; i < 2; i++) {
			int w = this.textRenderer.getWidth(tabs[i]) + 10;
			boolean on = i == this.source;
			ctx.fill(tx, y + 9, tx + w, y + 20, on ? 0xFF2A2F37 : 0xFF15181C);
			if (on) {
				ctx.fill(tx, y + 19, tx + w, y + 20, ACCENT);
			}
			ctx.drawText(this.textRenderer, tabs[i], tx + 5, y + 11, on ? TEXT : DIM, false);
			tx += w + 3;
		}
		List<UUID> ids = photos();
		if (this.selected >= ids.size()) {
			this.selected = -1;
			this.zoom = false;
		}
		ItemStack holder = this.source == 0 ? this.handler.card() : this.handler.album();
		int cap = holder.getItem() instanceof SdCardItem sd ? sd.getCapacity() : holder.getItem() instanceof AlbumItem ? AlbumItem.CAPACITY : 0;
		int pages = Math.max(1, (ids.size() + PER_PAGE - 1) / PER_PAGE);
		this.page = Math.min(this.page, pages - 1);
		String count = holder.isEmpty() ? "" : ids.size() + "/" + cap + "   " + (this.page + 1) + "/" + pages;
		ctx.drawText(this.textRenderer, count, x + 184 - this.textRenderer.getWidth(count), y + 11, DIM, false);

		if (holder.isEmpty()) {
			Text hint = Text.translatable(this.source == 0 ? "screen.shutter_rig.laptop.insert_card" : "screen.shutter_rig.laptop.insert_album");
			ctx.drawCenteredTextWithShadow(this.textRenderer, hint, x + 96, y + 78, DIM);
			return;
		}
		if (ids.isEmpty()) {
			ctx.drawCenteredTextWithShadow(this.textRenderer, Text.translatable("screen.shutter_rig.laptop.empty"), x + 96, y + 78, DIM);
			return;
		}
		if (this.zoom && this.selected >= 0 && this.selected < ids.size()) {
			UUID id = ids.get(this.selected);
			int bw = 172, bh = 114;
			drawPhoto(ctx, id, x + 10, y + 26, bw, bh);
			ctx.drawText(this.textRenderer, "#" + (this.selected + 1), x + 12, y + 28, TEXT, true);
			return;
		}
		for (int i = 0; i < PER_PAGE; i++) {
			int idx = this.page * PER_PAGE + i;
			if (idx >= ids.size()) {
				break;
			}
			int cx = x + GX + (i % COLS) * (CW + GAP_X);
			int cy = y + GY + (i / COLS) * (CH + GAP_Y) + 4;
			boolean sel = idx == this.selected;
			boolean hov = mouseX >= cx && mouseX < cx + CW && mouseY >= cy && mouseY < cy + CH;
			ctx.fill(cx - 1, cy - 1, cx + CW + 1, cy + CH + 1, sel ? ACCENT : hov ? 0xFF5A6068 : 0xFF23272D);
			drawPhoto(ctx, ids.get(idx), cx, cy, CW, CH);
			ctx.drawText(this.textRenderer, String.valueOf(idx + 1), cx, cy + CH + 2, sel ? ACCENT : DIM, false);
		}
	}

	private static void drawPhoto(DrawContext ctx, UUID id, int x, int y, int w, int h) {
		Identifier tex = PhotoCache.texture(id);
		if (tex == null) {
			ctx.fill(x, y, x + w, y + h, 0xFF1B1F24);
			String s = PhotoCache.isMissing(id) ? "?" : "...";
			net.minecraft.client.font.TextRenderer tr = net.minecraft.client.MinecraftClient.getInstance().textRenderer;
			ctx.drawText(tr, s, x + (w - tr.getWidth(s)) / 2, y + (h - 8) / 2, DIM, false);
			return;
		}
		ctx.drawTexture(tex, x, y, 0, 0, w, h, w, h);
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		int x = this.x, y = this.y;
		// 탭
		int tx = x + 10;
		for (int i = 0; i < 2; i++) {
			String t = Text.translatable(i == 0 ? "screen.shutter_rig.laptop.tab_card" : "screen.shutter_rig.laptop.tab_album").getString();
			int w = this.textRenderer.getWidth(t) + 10;
			if (mouseX >= tx && mouseX < tx + w && mouseY >= y + 9 && mouseY < y + 20) {
				this.source = i;
				this.page = 0;
				this.selected = -1;
				this.zoom = false;
				return true;
			}
			tx += w + 3;
		}
		if (this.zoom && mouseX >= x + 10 && mouseX < x + 182 && mouseY >= y + 26 && mouseY < y + 140) {
			this.zoom = false;
			return true;
		}
		List<UUID> ids = photos();
		for (int i = 0; i < PER_PAGE && !this.zoom; i++) {
			int idx = this.page * PER_PAGE + i;
			if (idx >= ids.size()) {
				break;
			}
			int cx = x + GX + (i % COLS) * (CW + GAP_X);
			int cy = y + GY + (i / COLS) * (CH + GAP_Y) + 4;
			if (mouseX >= cx && mouseX < cx + CW && mouseY >= cy && mouseY < cy + CH) {
				if (this.selected == idx) {
					this.zoom = true;
				}
				this.selected = idx;
				return true;
			}
		}
		return super.mouseClicked(mouseX, mouseY, button);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
		if (mouseX < this.x + 188 && mouseY < this.y + 150) {
			flip(amount > 0 ? -1 : 1);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, amount);
	}

	@Override
	public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
		this.renderBackground(ctx);
		if (this.wipeButton != null) {
			this.wipeButton.setMessage(Text.translatable(System.currentTimeMillis() < this.wipeArmedUntil
					? "screen.shutter_rig.laptop.wipe_confirm" : "screen.shutter_rig.laptop.wipe"));
			this.wipeButton.active = !this.handler.card().isEmpty();
		}
		super.render(ctx, mouseX, mouseY, delta);
		int lx = this.x + LaptopScreenHandler.SLOT_X + 20;
		String[] labels = {"screen.shutter_rig.laptop.slot_card", "screen.shutter_rig.laptop.slot_album", "screen.shutter_rig.laptop.slot_paper"};
		for (int i = 0; i < 3; i++) {
			if (this.handler.slots.get(i).getStack().isEmpty()) {
				ctx.drawText(this.textRenderer, Text.translatable(labels[i]), this.x + LaptopScreenHandler.SLOT_X - 22 + 0,
						this.y + LaptopScreenHandler.SLOT_Y[i] - 9, DIM, false);
			}
		}
		if (System.currentTimeMillis() < this.statusUntil) {
			ctx.drawText(this.textRenderer, this.status, this.x + 8, this.y + this.backgroundHeight + 4, TEXT, true);
		}
		this.drawMouseoverTooltip(ctx, mouseX, mouseY);
	}

	@Override
	protected void drawForeground(DrawContext ctx, int mouseX, int mouseY) {
		// 제목·인벤토리 글자는 그리지 않음 (노트북 화면이 대신함)
	}
}
