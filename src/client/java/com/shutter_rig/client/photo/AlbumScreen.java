package com.shutter_rig.client.photo;

import java.util.List;
import java.util.UUID;

import org.lwjgl.glfw.GLFW;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.item.ItemStack;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;

import com.shutter_rig.SdCardItem;
import com.shutter_rig.photo.AlbumItem;

/** 앨범 보기: 펼친 책 한 면에 사진 두 장 (왼쪽·오른쪽), ←/→·휠·모서리 클릭으로 넘김. */
public class AlbumScreen extends Screen {
	private static final int COVER = 0xFF3A2A22;
	private static final int PAPER = 0xFFEFE9DC;
	private static final int PAPER_SHADE = 0xFFE0D8C7;
	private static final int INK = 0xFF4A443D;
	private final Hand hand;
	private int spread;

	public AlbumScreen(Hand hand) {
		super(Text.translatable("item.shutter_rig.photo_album"));
		this.hand = hand;
	}

	private List<UUID> photos() {
		ItemStack s = this.client.player.getStackInHand(this.hand);
		return s.getItem() instanceof AlbumItem ? SdCardItem.photos(s) : List.of();
	}

	private int spreads() {
		return Math.max(1, (photos().size() + 1) / 2);
	}

	private void flip(int d) {
		int n = this.spreads();
		int next = Math.max(0, Math.min(n - 1, this.spread + d));
		if (next != this.spread) {
			this.spread = next;
			this.client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.ITEM_BOOK_PAGE_TURN, 1.0f));
		}
	}

	@Override
	public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
		this.renderBackground(ctx);
		int pw = Math.min(150, (this.width - 40) / 2);
		int ph = Math.round(pw * 1.15f);
		int cx = this.width / 2, cy = this.height / 2;
		int x0 = cx - pw, y0 = cy - ph / 2;
		ctx.fill(x0 - 8, y0 - 8, cx + pw + 8, y0 + ph + 8, COVER);
		ctx.fill(x0, y0, cx - 1, y0 + ph, PAPER);
		ctx.fill(cx + 1, y0, cx + pw, y0 + ph, PAPER);
		ctx.fill(cx - 6, y0, cx - 1, y0 + ph, PAPER_SHADE);
		ctx.fill(cx + 1, y0, cx + 6, y0 + ph, PAPER_SHADE);
		List<UUID> ids = photos();
		if (ids.isEmpty()) {
			ctx.drawCenteredTextWithShadow(this.textRenderer, Text.translatable("screen.shutter_rig.album.empty"), cx, cy - 4, 0xFFFFFFFF);
		}
		for (int side = 0; side < 2; side++) {
			int idx = this.spread * 2 + side;
			if (idx >= ids.size()) {
				break;
			}
			int px = side == 0 ? x0 + 12 : cx + 12;
			int w = pw - 24;
			int h = Math.round(w / 1.5f);
			int py = y0 + (ph - h) / 2 - 6;
			// 사진 모서리 꽂이 + 흰 테두리
			ctx.fill(px - 3, py - 3, px + w + 3, py + h + 3, 0xFFFFFFFF);
			Identifier tex = PhotoCache.texture(ids.get(idx));
			if (tex != null) {
				ctx.drawTexture(tex, px, py, 0, 0, w, h, w, h);
			} else {
				ctx.fill(px, py, px + w, py + h, 0xFF2A2E33);
				ctx.drawCenteredTextWithShadow(this.textRenderer, PhotoCache.isMissing(ids.get(idx)) ? "?" : "...", px + w / 2, py + h / 2 - 4, 0xFF9AA0A8);
			}
			for (int[] c : new int[][] {{px - 4, py - 4}, {px + w - 2, py - 4}, {px - 4, py + h - 2}, {px + w - 2, py + h - 2}}) {
				ctx.fill(c[0], c[1], c[0] + 6, c[1] + 6, 0xFF2B2B2B);
			}
			String n = String.valueOf(idx + 1);
			ctx.drawText(this.textRenderer, n, side == 0 ? x0 + 8 : cx + pw - 8 - this.textRenderer.getWidth(n), y0 + ph - 12, INK, false);
		}
		String pg = (this.spread + 1) + " / " + this.spreads();
		ctx.drawCenteredTextWithShadow(this.textRenderer, pg, cx, y0 + ph + 12, 0xFFFFFFFF);
		if (this.spread > 0) {
			ctx.drawText(this.textRenderer, "<", x0 + 4, y0 + ph - 12, INK, false);
		}
		if (this.spread < this.spreads() - 1) {
			ctx.drawText(this.textRenderer, ">", cx + pw - 10, y0 + 4, INK, false);
		}
		super.render(ctx, mouseX, mouseY, delta);
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		flip(mouseX < this.width / 2.0 ? -1 : 1);
		return true;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
		flip(amount > 0 ? -1 : 1);
		return true;
	}

	@Override
	public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
		if (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_A) {
			flip(-1);
			return true;
		}
		if (keyCode == GLFW.GLFW_KEY_RIGHT || keyCode == GLFW.GLFW_KEY_D) {
			flip(1);
			return true;
		}
		return super.keyPressed(keyCode, scanCode, modifiers);
	}

	@Override
	public boolean shouldPause() {
		return false;
	}
}
