package com.shutter_rig.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.item.TooltipContext;
import net.minecraft.client.render.DiffuseLighting;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;

import com.shutter_rig.ModItems;
import com.shutter_rig.ModPackets;
import com.shutter_rig.ModSounds;
import com.shutter_rig.workbench.WorkbenchRecipes;
import com.shutter_rig.workbench.WorkbenchScreenHandler;

/**
 * 광학 작업대 = 펼친 부품 카탈로그 (책).
 *
 * <p>목록이 길어지면 화면이 커지는 대신 페이지가 늘어납니다. 한 펼침면 = 왼쪽(장 제목 + 부품 6개) / 오른쪽(고른 부품의
 * 3D 미리보기·성능·재료·제작 도장). 위쪽 책갈피 리본으로 장(목차·바디·렌즈·플래시·그립·파인더·필터·부품)을 바로 펼치고,
 * 아래 모서리 화살표 / 마우스 휠 / ← → 로 넘깁니다. 넘길 때 종이가 접혀 넘어가는 연출과 책장 소리가 납니다.
 */
public class WorkbenchScreen extends HandledScreen<WorkbenchScreenHandler> {
	// 종이·잉크 색
	private static final int COVER = 0xFF2B211B;
	private static final int COVER_EDGE = 0xFF3D2E25;
	private static final int PAPER = 0xFFEDE7DA;
	private static final int PAPER_DARK = 0xFFE2DACA;
	private static final int INK = 0xFF2A2724;
	private static final int INK_DIM = 0xFF7A7166;
	private static final int RULE = 0xFFCFC5B4;
	private static final int RED = 0xFFB4512E;
	private static final int GOOD = 0xFF3E7A43;
	private static final int BAD = 0xFFB23A2E;
	private static final int PER_PAGE = 6;
	private static final int ROW = 24;
	private static final String[] ROMAN = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII"};
	private static final int[] RIBBON = {0xFF6B2E2E, 0xFF4A6B8A, 0xFF8A5A3C, 0xFFC8A040, 0xFF5C7A4E, 0xFF7A4E6E, 0xFF3F7F86, 0xFF8A8478};

	/** 펼침면: category == null 이면 목차. */
	private record Spread(WorkbenchRecipes.Category category, List<WorkbenchRecipes.Recipe> items, int page, int pages) {
	}

	private final List<Spread> spreads = new ArrayList<>();
	private final Map<Integer, Integer> selection = new HashMap<>();
	private int spread;
	private long flipStart;
	private int flipDir;

	private int bx, by, bw, bh, mid, pageW;
	private float yaw = 200.0f, pitch = 16.0f;
	private boolean dragging;
	private long lastInteract = System.currentTimeMillis();
	private final List<int[]> ingredientRects = new ArrayList<>();
	private final List<int[]> contentsRects = new ArrayList<>();

	public WorkbenchScreen(WorkbenchScreenHandler handler, PlayerInventory inventory, Text title) {
		super(handler, inventory, title);
		this.spreads.add(new Spread(null, List.of(), 0, 1));
		for (WorkbenchRecipes.Category c : WorkbenchRecipes.Category.values()) {
			List<WorkbenchRecipes.Recipe> all = WorkbenchRecipes.of(c);
			int pages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE);
			for (int p = 0; p < pages; p++) {
				this.spreads.add(new Spread(c, all.subList(p * PER_PAGE, Math.min(all.size(), (p + 1) * PER_PAGE)), p, pages));
			}
		}
	}

	@Override
	protected void init() {
		this.bw = Math.min(this.width - 24, 412);
		this.bh = Math.min(this.height - 34, 232);
		this.backgroundWidth = this.bw;
		this.backgroundHeight = this.bh;
		super.init();
		this.bx = (this.width - this.bw) / 2;
		this.by = (this.height - this.bh) / 2 + 7;
		this.mid = this.bx + this.bw / 2;
		this.pageW = this.bw / 2 - 4;
	}

	private int firstSpreadOf(WorkbenchRecipes.Category c) {
		for (int i = 0; i < this.spreads.size(); i++) {
			if (this.spreads.get(i).category() == c) {
				return i;
			}
		}
		return 0;
	}

	private void turnTo(int target) {
		target = MathHelper.clamp(target, 0, this.spreads.size() - 1);
		if (target == this.spread) {
			return;
		}
		this.flipDir = target > this.spread ? 1 : -1;
		this.flipStart = System.currentTimeMillis();
		this.spread = target;
		this.client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.ITEM_BOOK_PAGE_TURN, 1.0f));
	}

	private WorkbenchRecipes.Recipe selected() {
		Spread s = this.spreads.get(this.spread);
		if (s.items().isEmpty()) {
			return null;
		}
		int i = MathHelper.clamp(this.selection.getOrDefault(this.spread, 0), 0, s.items().size() - 1);
		return s.items().get(i);
	}

	// ------------------------------------------------------------------------------------------
	// 그리기

	@Override
	public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
		this.renderBackground(ctx);
		super.render(ctx, mouseX, mouseY, delta);
		drawHovered(ctx, mouseX, mouseY);
	}

	@Override
	protected void drawForeground(DrawContext ctx, int mouseX, int mouseY) {
	}

	@Override
	protected void drawBackground(DrawContext ctx, float delta, int mouseX, int mouseY) {
		drawRibbons(ctx, mouseX, mouseY);
		// 표지 + 종이
		ctx.fill(this.bx - 6, this.by - 5, this.bx + this.bw + 6, this.by + this.bh + 6, COVER);
		ctx.fill(this.bx - 4, this.by - 3, this.bx + this.bw + 4, this.by + this.bh + 4, COVER_EDGE);
		for (int i = 0; i < 3; i++) {   // 아래로 겹친 종이 단면
			ctx.fill(this.bx - 2 + i, this.by + this.bh + 1 + i, this.mid - 2, this.by + this.bh + 2 + i, i % 2 == 0 ? PAPER_DARK : RULE);
			ctx.fill(this.mid + 2, this.by + this.bh + 1 + i, this.bx + this.bw + 2 - i, this.by + this.bh + 2 + i, i % 2 == 0 ? PAPER_DARK : RULE);
		}
		ctx.fill(this.bx, this.by, this.mid - 1, this.by + this.bh, PAPER);
		ctx.fill(this.mid + 1, this.by, this.bx + this.bw, this.by + this.bh, PAPER);
		for (int i = 0; i < 8; i++) {   // 제본 쪽 그늘
			int a = 34 - i * 4;
			ctx.fill(this.mid - 1 - i - 1, this.by, this.mid - 1 - i, this.by + this.bh, (a << 24) | 0x3A2A18);
			ctx.fill(this.mid + 1 + i, this.by, this.mid + 2 + i, this.by + this.bh, (a << 24) | 0x3A2A18);
		}
		ctx.fill(this.mid - 1, this.by, this.mid + 1, this.by + this.bh, 0xFF8C7C66);

		Spread s = this.spreads.get(this.spread);
		if (s.category() == null) {
			drawContents(ctx, mouseX, mouseY);
		} else {
			drawChapterPage(ctx, s, mouseX, mouseY);
			drawDetail(ctx, mouseX, mouseY);
		}
		drawFolio(ctx, mouseX, mouseY);
		drawFlip(ctx);
	}

	private void drawRibbons(DrawContext ctx, int mouseX, int mouseY) {
		Spread cur = this.spreads.get(this.spread);
		int x = this.bx + 12;
		for (int i = 0; i <= WorkbenchRecipes.Category.values().length; i++) {
			WorkbenchRecipes.Category c = i == 0 ? null : WorkbenchRecipes.Category.values()[i - 1];
			boolean active = cur.category() == c;
			boolean hov = mouseX >= x && mouseX < x + 20 && mouseY >= this.by - 22 && mouseY < this.by;
			int top = this.by - (active ? 22 : hov ? 19 : 16);
			ctx.fill(x, top, x + 20, this.by, RIBBON[i]);
			ctx.fill(x, top, x + 20, top + 1, 0x40FFFFFF);
			ctx.fill(x + 19, top, x + 20, this.by, 0x30000000);
			ctx.getMatrices().push();
			ctx.getMatrices().translate(x + 3, top + 2, 0);
			ctx.getMatrices().scale(0.875f, 0.875f, 1.0f);
			ctx.drawItem(ribbonIcon(c), 0, 0);
			ctx.getMatrices().pop();
			x += 23;
		}
	}

	private static ItemStack ribbonIcon(WorkbenchRecipes.Category c) {
		if (c == null) {
			return new ItemStack(Items.BOOK);
		}
		return switch (c) {
			case BODY -> ModItems.kitStack();
			case LENS -> new ItemStack(ModItems.LENS_SIGMA_18_50);
			case FLASH -> new ItemStack(ModItems.FLASH_SPEEDLITE);
			case GRIP -> new ItemStack(ModItems.GRIP_SHOOTING);
			case FINDER -> new ItemStack(ModItems.FINDER_LOUPE);
			case FILTER -> new ItemStack(ModItems.FILTER_CPL);
			case PARTS -> new ItemStack(ModItems.LENS_ELEMENT);
		};
	}

	private void heading(DrawContext ctx, String roman, String title, String sub, int x, int y) {
		TextRenderer tr = this.textRenderer;
		ctx.drawText(tr, roman, x, y, RED, false);
		ctx.drawText(tr, title, x + tr.getWidth(roman) + 6, y, INK, false);
		ClientRigHud.small(ctx, tr, sub, x, y + 11, INK_DIM);
		ctx.fill(x, y + 20, x + this.pageW - 20, y + 21, RULE);
	}

	private void drawContents(DrawContext ctx, int mouseX, int mouseY) {
		TextRenderer tr = this.textRenderer;
		int x = this.bx + 12, y = this.by + 12;
		ctx.getMatrices().push();
		ctx.getMatrices().translate(x, y, 0);
		ctx.getMatrices().scale(1.5f, 1.5f, 1.0f);
		ctx.drawText(tr, "SHUTTERRIG", 0, 0, INK, false);
		ctx.getMatrices().pop();
		ClientRigHud.small(ctx, tr, Text.translatable("workbench.shutter_rig.catalog").getString(), x, y + 15, RED);
		ctx.fill(x, y + 25, x + this.pageW - 20, y + 26, INK);
		y += 34;
		ClientRigHud.small(ctx, tr, Text.translatable("workbench.shutter_rig.contents").getString().toUpperCase(Locale.ROOT), x, y, INK_DIM);
		y += 11;
		this.contentsRects.clear();
		WorkbenchRecipes.Category[] cats = WorkbenchRecipes.Category.values();
		for (int i = 0; i < cats.length; i++) {
			WorkbenchRecipes.Category c = cats[i];
			int first = firstSpreadOf(c);
			boolean hov = mouseX >= x && mouseX < x + this.pageW - 20 && mouseY >= y - 1 && mouseY < y + 11;
			String left = ROMAN[i] + "   " + c.title().getString();
			String right = String.valueOf(first * 2 + 1);
			int col = hov ? RED : INK;
			ctx.drawText(tr, left, x, y, col, false);
			int lw = tr.getWidth(left), rw = tr.getWidth(right);
			int rx = x + this.pageW - 20 - rw;
			for (int dx = x + lw + 4; dx < rx - 4; dx += 3) {
				ctx.fill(dx, y + 6, dx + 1, y + 7, RULE);
			}
			ctx.drawText(tr, right, rx, y, col, false);
			ClientRigHud.small(ctx, tr, WorkbenchRecipes.of(c).size() + "", x + lw + 4, y - 4, INK_DIM);
			this.contentsRects.add(new int[] {x, y - 1, this.pageW - 20, 12, first});
			y += 13;
		}

		// 오른쪽: 표지 그림 + 사용법
		int rx0 = this.mid + 12;
		int cx = this.mid + this.pageW / 2 + 2, cy = this.by + 64;
		drawModel(ctx, ModItems.kitStack(), cx, cy, Math.min(this.pageW, 120) * 0.85f);
		int ty = this.by + 118;
		ctx.fill(rx0, ty - 4, rx0 + this.pageW - 20, ty - 3, RULE);
		for (String key : new String[] {"workbench.shutter_rig.guide1", "workbench.shutter_rig.guide2", "workbench.shutter_rig.guide3",
				"workbench.shutter_rig.guide4"}) {
			for (var line : tr.wrapLines(Text.translatable(key), (int) ((this.pageW - 22) / 0.75f))) {
				ctx.getMatrices().push();
				ctx.getMatrices().translate(rx0, ty, 0);
				ctx.getMatrices().scale(0.75f, 0.75f, 1.0f);
				ctx.drawText(tr, line, 0, 0, INK_DIM, false);
				ctx.getMatrices().pop();
				ty += 8;
			}
			ty += 4;
		}
	}

	private void drawChapterPage(DrawContext ctx, Spread s, int mouseX, int mouseY) {
		TextRenderer tr = this.textRenderer;
		int x = this.bx + 12, y = this.by + 10;
		int ci = s.category().ordinal();
		String sub = s.category().title().getString().toUpperCase(Locale.ROOT) + (s.pages() > 1 ? "  ·  " + (s.page() + 1) + " / " + s.pages() : "");
		heading(ctx, ROMAN[ci], s.category().title().getString(), sub, x, y);
		y += 27;
		int sel = MathHelper.clamp(this.selection.getOrDefault(this.spread, 0), 0, Math.max(0, s.items().size() - 1));
		for (int i = 0; i < s.items().size(); i++) {
			WorkbenchRecipes.Recipe r = s.items().get(i);
			int ry = y + i * ROW;
			boolean hov = mouseX >= x - 2 && mouseX < x + this.pageW - 18 && mouseY >= ry - 2 && mouseY < ry + ROW - 3;
			boolean isSel = i == sel;
			if (isSel) {
				ctx.fill(x - 4, ry - 2, x + this.pageW - 18, ry + ROW - 3, 0x22B4512E);
				ctx.fill(x - 4, ry - 2, x - 2, ry + ROW - 3, RED);
			} else if (hov) {
				ctx.fill(x - 4, ry - 2, x + this.pageW - 18, ry + ROW - 3, 0x12000000);
			}
			ItemStack st = r.resultStack();
			ctx.drawItem(st, x, ry + 1);
			ctx.drawText(tr, tr.trimToWidth(st.getName().getString(), this.pageW - 58), x + 21, ry + 2, INK, false);
			boolean ok = WorkbenchRecipes.canCraft(this.client.player, r);
			ClientRigHud.small(ctx, tr, Text.translatable(ok ? "workbench.shutter_rig.ready" : "workbench.shutter_rig.missing").getString(),
					x + 21, ry + 12, ok ? GOOD : INK_DIM);
			if (r.count() > 1) {
				String c = "×" + r.count();
				ClientRigHud.small(ctx, tr, c, x + this.pageW - 22 - (int) (tr.getWidth(c) * 0.75f), ry + 12, INK_DIM);
			}
			ctx.fill(x, ry + ROW - 4, x + this.pageW - 20, ry + ROW - 3, 0x30CFC5B4);
		}
	}

	private float viewYaw() {
		long idle = System.currentTimeMillis() - this.lastInteract;
		return this.dragging || idle < 1500 ? this.yaw : this.yaw + (idle - 1500) * 0.03f;
	}

	private void drawModel(DrawContext ctx, ItemStack stack, int cx, int cy, float s) {
		// 종이 위 그림자
		for (int i = 0; i < 5; i++) {
			int w = (int) (s * (0.42f - i * 0.06f));
			ctx.fill(cx - w, cy + (int) (s * 0.33f) + i % 2, cx + w, cy + (int) (s * 0.33f) + 1 + i % 2, 0x14000000);
		}
		MatrixStack ms = ctx.getMatrices();
		ms.push();
		ms.translate(cx, cy, 200.0f);
		ms.multiplyPositionMatrix(new Matrix4f().scaling(1.0f, -1.0f, 1.0f));
		ms.scale(s, s, s);
		ms.multiply(RotationAxis.POSITIVE_X.rotationDegrees(this.pitch));
		ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(viewYaw()));
		DiffuseLighting.enableGuiDepthLighting();
		this.client.getItemRenderer().renderItem(stack, ModelTransformationMode.FIXED, LightmapTextureManager.MAX_LIGHT_COORDINATE,
				OverlayTexture.DEFAULT_UV, ms, ctx.getVertexConsumers(), this.client.world, 0);
		ctx.draw();
		ms.pop();
	}

	private int[] previewBox() {
		int x = this.mid + 10, y = this.by + 8;
		return new int[] {x, y, this.pageW - 18, Math.max(60, this.bh * 2 / 5)};
	}

	private int[] craftButton() {
		int w = 62, h = 16;
		return new int[] {this.bx + this.bw - 12 - w, this.by + this.bh - 12 - h - 8, w, h};
	}

	private void drawDetail(DrawContext ctx, int mouseX, int mouseY) {
		WorkbenchRecipes.Recipe r = selected();
		if (r == null) {
			return;
		}
		TextRenderer tr = this.textRenderer;
		ItemStack result = r.resultStack();
		int[] pv = previewBox();
		drawModel(ctx, result, pv[0] + pv[2] / 2, pv[1] + pv[3] / 2, Math.min(pv[2], pv[3]) * 0.95f);
		int x = pv[0] + 2, ty = pv[1] + pv[3] + 4;
		String name = result.getName().getString() + (r.count() > 1 ? "  ×" + r.count() : "");
		ctx.drawText(tr, tr.trimToWidth(name, pv[2]), x, ty, INK, false);
		ctx.fill(x, ty + 10, x + pv[2] - 4, ty + 11, RULE);
		ty += 14;
		List<Text> lines = result.getTooltip(this.client.player, TooltipContext.BASIC);
		int shown = 0;
		for (int i = 1; i < lines.size() && shown < 3; i++) {
			String t = lines.get(i).getString();
			if (t.isBlank()) {
				continue;
			}
			ClientRigHud.small(ctx, tr, tr.trimToWidth(t, (int) ((pv[2] - 4) / 0.75f)), x, ty, INK_DIM);
			ty += 8;
			shown++;
		}

		// 재료 (두 줄 칸)
		int[] cb = craftButton();
		int rows = (r.ingredients().size() + 1) / 2;
		int my = Math.max(ty + 3, cb[1] - 6 - rows * 17 - 9);
		ClientRigHud.small(ctx, tr, Text.translatable("workbench.shutter_rig.materials").getString().toUpperCase(Locale.ROOT), x, my, RED);
		my += 9;
		this.ingredientRects.clear();
		int colW = (pv[2] - 4) / 2;
		boolean creative = this.client.player.getAbilities().creativeMode;
		for (int i = 0; i < r.ingredients().size(); i++) {
			WorkbenchRecipes.Ingredient ing = r.ingredients().get(i);
			int ix = x + (i % 2) * colW, iy = my + (i / 2) * 17;
			int have = WorkbenchRecipes.count(this.client.player.getInventory(), ing.item());
			boolean enough = creative || have >= ing.count();
			ItemStack st = new ItemStack(ing.item());
			ctx.drawItem(st, ix, iy);
			ClientRigHud.small(ctx, tr, tr.trimToWidth(st.getName().getString(), (int) ((colW - 20) / 0.75f)), ix + 18, iy + 1, INK_DIM);
			ClientRigHud.small(ctx, tr, have + " / " + ing.count(), ix + 18, iy + 9, enough ? GOOD : BAD);
			this.ingredientRects.add(new int[] {ix, iy, i});
		}

		// 제작 도장
		boolean ok = WorkbenchRecipes.canCraft(this.client.player, r);
		boolean hov = in(mouseX, mouseY, cb);
		int col = ok ? RED : RULE;
		if (ok && hov) {
			ctx.fill(cb[0], cb[1], cb[0] + cb[2], cb[1] + cb[3], 0x28B4512E);
		}
		ClientRigHud.outline(ctx, cb[0], cb[1], cb[2], cb[3], col);
		ClientRigHud.outline(ctx, cb[0] + 2, cb[1] + 2, cb[2] - 4, cb[3] - 4, col);
		String label = Text.translatable("workbench.shutter_rig.craft").getString().toUpperCase(Locale.ROOT) + (Screen.hasShiftDown() ? " ×4" : "");
		ctx.drawText(tr, label, cb[0] + (cb[2] - tr.getWidth(label)) / 2, cb[1] + 4, ok ? RED : INK_DIM, false);
	}

	/** 쪽 번호 + 넘김 화살표 (책장 모서리 접힘). */
	private void drawFolio(DrawContext ctx, int mouseX, int mouseY) {
		TextRenderer tr = this.textRenderer;
		int left = this.spread * 2 + 1, right = left + 1;
		int fy = this.by + this.bh - 11;
		ctx.drawText(tr, String.valueOf(left), this.bx + this.pageW / 2 - tr.getWidth(String.valueOf(left)) / 2, fy, INK_DIM, false);
		ctx.drawText(tr, String.valueOf(right), this.mid + this.pageW / 2 - tr.getWidth(String.valueOf(right)) / 2, fy, INK_DIM, false);
		if (this.spread > 0) {
			boolean hov = in(mouseX, mouseY, prevArea());
			corner(ctx, this.bx, this.by + this.bh, -1, hov);
			ctx.drawText(tr, "‹", this.bx + 4, this.by + this.bh - 12, hov ? RED : INK_DIM, false);
		}
		if (this.spread < this.spreads.size() - 1) {
			boolean hov = in(mouseX, mouseY, nextArea());
			corner(ctx, this.bx + this.bw, this.by + this.bh, 1, hov);
			ctx.drawText(tr, "›", this.bx + this.bw - 8, this.by + this.bh - 12, hov ? RED : INK_DIM, false);
		}
	}

	/** 아래 모서리 접힌 종이 삼각형. side -1 = 왼쪽 아래, +1 = 오른쪽 아래. */
	private void corner(DrawContext ctx, int cx, int cy, int side, boolean hov) {
		int size = hov ? 16 : 12;
		for (int i = 0; i < size; i++) {
			int x0 = side > 0 ? cx - size + i : cx;
			int x1 = side > 0 ? cx : cx + size - i;
			ctx.fill(x0, cy - size + i, x1, cy - size + i + 1, i == 0 ? RULE : PAPER_DARK);
		}
		for (int i = 0; i < size; i++) {   // 접힌 자국
			int x = side > 0 ? cx - size + i : cx + size - i - 1;
			ctx.fill(x, cy - size + i, x + 1, cy - size + i + 1, 0x40000000);
		}
	}

	/** 넘기는 중인 종이: 앞 절반은 오른쪽(또는 왼쪽) 쪽이 제본으로 접혀 들어가고, 뒤 절반은 반대쪽에서 펴짐. */
	private void drawFlip(DrawContext ctx) {
		float t = (System.currentTimeMillis() - this.flipStart) / 260.0f;
		if (t >= 1.0f || this.flipStart == 0) {
			return;
		}
		boolean fwd = this.flipDir > 0;
		float k = t < 0.5f ? (float) Math.cos(t * Math.PI) : (float) -Math.cos(t * Math.PI);
		int w = Math.max(1, (int) (this.pageW * Math.abs(k)));
		boolean onRight = (t < 0.5f) == fwd;
		int x0 = onRight ? this.mid + 1 : this.mid - 1 - w;
		int x1 = onRight ? this.mid + 1 + w : this.mid - 1;
		int shade = (int) (70 * (1.0f - Math.abs(k)));
		int alpha = t > 0.8f ? (int) (255 * (1.0f - (t - 0.8f) / 0.2f)) : 255;
		ctx.fill(x0, this.by - 1, x1, this.by + this.bh + 1, (alpha << 24) | (PAPER & 0xFFFFFF));
		ctx.fill(x0, this.by - 1, x1, this.by + this.bh + 1, (Math.min(alpha, shade) << 24) | 0x3A2A18);
		int edge = onRight ? x1 - 1 : x0;
		ctx.fill(edge, this.by - 1, edge + 1, this.by + this.bh + 1, (Math.min(alpha, 120) << 24) | 0x3A2A18);
	}

	private void drawHovered(DrawContext ctx, int mouseX, int mouseY) {
		WorkbenchRecipes.Recipe r = selected();
		if (r == null) {
			return;
		}
		for (int[] rect : this.ingredientRects) {
			if (mouseX >= rect[0] && mouseX < rect[0] + 16 && mouseY >= rect[1] && mouseY < rect[1] + 16) {
				ctx.drawTooltip(this.textRenderer, List.of(new ItemStack(r.ingredients().get(rect[2]).item()).getName()), mouseX, mouseY);
			}
		}
	}

	// ------------------------------------------------------------------------------------------
	// 입력

	private static boolean in(double mx, double my, int[] r) {
		return mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3];
	}

	private int[] prevArea() {
		return new int[] {this.bx - 4, this.by + this.bh - 20, 26, 24};
	}

	private int[] nextArea() {
		return new int[] {this.bx + this.bw - 22, this.by + this.bh - 20, 26, 24};
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		this.lastInteract = System.currentTimeMillis();
		// 책갈피 리본
		int x = this.bx + 12;
		for (int i = 0; i <= WorkbenchRecipes.Category.values().length; i++) {
			if (mouseX >= x && mouseX < x + 20 && mouseY >= this.by - 22 && mouseY < this.by) {
				turnTo(i == 0 ? 0 : firstSpreadOf(WorkbenchRecipes.Category.values()[i - 1]));
				return true;
			}
			x += 23;
		}
		if (this.spread > 0 && in(mouseX, mouseY, prevArea())) {
			turnTo(this.spread - 1);
			return true;
		}
		if (this.spread < this.spreads.size() - 1 && in(mouseX, mouseY, nextArea())) {
			turnTo(this.spread + 1);
			return true;
		}
		Spread s = this.spreads.get(this.spread);
		if (s.category() == null) {
			for (int[] r : this.contentsRects) {
				if (in(mouseX, mouseY, r)) {
					turnTo(r[4]);
					return true;
				}
			}
			return super.mouseClicked(mouseX, mouseY, button);
		}
		// 왼쪽 쪽 목록
		int lx = this.bx + 12, ly = this.by + 37;
		for (int i = 0; i < s.items().size(); i++) {
			int ry = ly + i * ROW;
			if (mouseX >= lx - 4 && mouseX < lx + this.pageW - 18 && mouseY >= ry - 2 && mouseY < ry + ROW - 3) {
				if (this.selection.getOrDefault(this.spread, 0) != i) {
					this.selection.put(this.spread, i);
					this.client.getSoundManager().play(PositionedSoundInstance.master(ModSounds.SHUTTER_FOCUS_BEEP, 1.8f, 0.12f));
				}
				return true;
			}
		}
		WorkbenchRecipes.Recipe r = selected();
		if (r != null && in(mouseX, mouseY, craftButton())) {
			if (WorkbenchRecipes.canCraft(this.client.player, r)) {
				PacketByteBuf buf = PacketByteBufs.create();
				buf.writeString(r.id(), 64);
				buf.writeByte(Screen.hasShiftDown() ? 4 : 1);
				ClientPlayNetworking.send(ModPackets.WORKBENCH_CRAFT, buf);
			}
			return true;
		}
		if (in(mouseX, mouseY, previewBox())) {
			this.yaw = viewYaw();
			this.dragging = true;
			return true;
		}
		return super.mouseClicked(mouseX, mouseY, button);
	}

	@Override
	public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
		if (this.dragging) {
			this.yaw += (float) deltaX * 1.2f;
			this.pitch = MathHelper.clamp(this.pitch + (float) deltaY, -70.0f, 70.0f);
			this.lastInteract = System.currentTimeMillis();
			return true;
		}
		return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
	}

	@Override
	public boolean mouseReleased(double mouseX, double mouseY, int button) {
		this.dragging = false;
		return super.mouseReleased(mouseX, mouseY, button);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
		turnTo(this.spread - (int) Math.signum(amount));
		return true;
	}

	@Override
	public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
		if (keyCode == GLFW.GLFW_KEY_RIGHT || keyCode == GLFW.GLFW_KEY_PAGE_DOWN) {
			turnTo(this.spread + 1);
			return true;
		}
		if (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_PAGE_UP) {
			turnTo(this.spread - 1);
			return true;
		}
		return super.keyPressed(keyCode, scanCode, modifiers);
	}
}
