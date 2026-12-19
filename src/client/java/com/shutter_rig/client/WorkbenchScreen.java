package com.shutter_rig.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.joml.Matrix4f;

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
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;

import com.shutter_rig.ModItems;
import com.shutter_rig.ModPackets;
import com.shutter_rig.ModSounds;
import com.shutter_rig.workbench.WorkbenchRecipes;
import com.shutter_rig.workbench.WorkbenchScreenHandler;

/**
 * 광학 작업대 화면 (TaCZ 제작대 방식).
 *
 * <p>왼쪽 카테고리 탭 → 가운데 제작 목록 → 오른쪽 3D 미리보기(드래그로 회전)·성능·재료(가진 수/필요 수)·제작 버튼.
 * Shift+클릭 = 4개 한꺼번에. 실제 제작은 서버가 재료를 다시 확인한 뒤 처리합니다.
 */
public class WorkbenchScreen extends HandledScreen<WorkbenchScreenHandler> {
	private static final int BG = 0xF00E0F11;
	private static final int PANE = 0xFF15171A;
	private static final int LINE = 0xFF2A2D32;
	private static final int TEXT = 0xFFE6E8EB;
	private static final int DIM = 0xFF878D96;
	private static final int FAINT = 0xFF4B5058;
	private static final int ACCENT = 0xFFF2A93B;
	private static final int GOOD = 0xFF8FCB7E;
	private static final int BAD = 0xFFE0675C;
	private static final int ROW = 20;

	private WorkbenchRecipes.Category category = WorkbenchRecipes.Category.BODY;
	private int selected;
	private int scroll;
	private float yaw = 200.0f;
	private float pitch = 18.0f;
	private boolean dragging;
	private long lastInteract = System.currentTimeMillis();

	private int listX, listY, listW, listH, detailX, detailW, previewH;
	private int craftX, craftY, craftW = 74, craftH = 16;
	private final List<int[]> tabRects = new ArrayList<>();
	private final List<int[]> ingredientRects = new ArrayList<>();

	public WorkbenchScreen(WorkbenchScreenHandler handler, PlayerInventory inventory, Text title) {
		super(handler, inventory, title);
	}

	@Override
	protected void init() {
		this.backgroundWidth = Math.min(this.width - 16, 430);
		this.backgroundHeight = Math.min(this.height - 16, 236);
		super.init();
		this.listX = this.x + 36;
		this.listY = this.y + 26;
		this.listW = 132;
		this.listH = this.backgroundHeight - 26 - 8;
		this.detailX = this.listX + this.listW + 8;
		this.detailW = this.x + this.backgroundWidth - 8 - this.detailX;
		this.previewH = Math.max(70, (this.backgroundHeight - 26) * 2 / 5);
		this.craftX = this.x + this.backgroundWidth - 8 - this.craftW;
		this.craftY = this.y + this.backgroundHeight - 8 - this.craftH;
	}

	private List<WorkbenchRecipes.Recipe> recipes() {
		return WorkbenchRecipes.of(this.category);
	}

	private WorkbenchRecipes.Recipe current() {
		List<WorkbenchRecipes.Recipe> list = recipes();
		if (list.isEmpty()) {
			return null;
		}
		this.selected = MathHelper.clamp(this.selected, 0, list.size() - 1);
		return list.get(this.selected);
	}

	private static ItemStack icon(WorkbenchRecipes.Category c) {
		return switch (c) {
			case BODY -> ModItems.kitStack();
			case LENS -> new ItemStack(ModItems.LENS_SIGMA_18_50);
			case FLASH -> new ItemStack(ModItems.FLASH_SPEEDLITE);
			case GRIP -> new ItemStack(ModItems.GRIP_SHOOTING);
			case FINDER -> new ItemStack(ModItems.FINDER_LOUPE);
			case PARTS -> new ItemStack(ModItems.LENS_ELEMENT);
		};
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
		// 바닐라 제목·인벤토리 글씨는 쓰지 않음
	}

	@Override
	protected void drawBackground(DrawContext ctx, float delta, int mouseX, int mouseY) {
		TextRenderer tr = this.textRenderer;
		int x0 = this.x, y0 = this.y, w = this.backgroundWidth, h = this.backgroundHeight;
		ctx.fill(x0, y0, x0 + w, y0 + h, BG);
		ClientRigHud.outline(ctx, x0, y0, w, h, LINE);
		ClientRigHud.text(ctx, tr, "OPTICS WORKBENCH", x0 + 8, y0 + 6, TEXT);
		ClientRigHud.small(ctx, tr, "/  " + this.title.getString(), x0 + 8 + tr.getWidth("OPTICS WORKBENCH") + 6, y0 + 7, DIM);
		ClientRigHud.small(ctx, tr, this.category.title().getString().toUpperCase(Locale.ROOT),
				x0 + w - 8 - (int) (tr.getWidth(this.category.title().getString().toUpperCase(Locale.ROOT)) * 0.75f), y0 + 7, ACCENT);
		ctx.fill(x0 + 1, y0 + 18, x0 + w - 1, y0 + 19, LINE);

		// 카테고리 탭
		this.tabRects.clear();
		int ty = y0 + 26;
		for (WorkbenchRecipes.Category c : WorkbenchRecipes.Category.values()) {
			boolean sel = c == this.category;
			boolean hov = mouseX >= x0 + 7 && mouseX < x0 + 29 && mouseY >= ty && mouseY < ty + 22;
			ctx.fill(x0 + 7, ty, x0 + 29, ty + 22, sel ? 0xFF221B10 : hov ? 0xFF1C1E22 : PANE);
			ClientRigHud.outline(ctx, x0 + 7, ty, 22, 22, sel ? ACCENT : LINE);
			if (sel) {
				ctx.fill(x0 + 4, ty + 2, x0 + 6, ty + 20, ACCENT);
			}
			ctx.drawItem(icon(c), x0 + 10, ty + 3);
			this.tabRects.add(new int[] {x0 + 7, ty, 22, 22, c.ordinal()});
			ty += 26;
		}
		ctx.fill(this.listX - 4, y0 + 22, this.listX - 3, y0 + h - 6, LINE);
		ctx.fill(this.detailX - 4, y0 + 22, this.detailX - 3, y0 + h - 6, LINE);

		// 제작 목록
		List<WorkbenchRecipes.Recipe> list = recipes();
		int visible = Math.max(1, this.listH / ROW);
		this.scroll = MathHelper.clamp(this.scroll, 0, Math.max(0, list.size() - visible));
		int ry = this.listY;
		for (int i = this.scroll; i < list.size() && i < this.scroll + visible; i++) {
			WorkbenchRecipes.Recipe r = list.get(i);
			boolean sel = i == this.selected;
			boolean hov = mouseX >= this.listX && mouseX < this.listX + this.listW && mouseY >= ry && mouseY < ry + ROW - 1;
			boolean ok = WorkbenchRecipes.canCraft(this.client.player, r);
			if (sel || hov) {
				ctx.fill(this.listX, ry, this.listX + this.listW, ry + ROW - 1, sel ? 0xFF1E1A12 : 0x14FFFFFF);
			}
			if (sel) {
				ctx.fill(this.listX, ry, this.listX + 1, ry + ROW - 1, ACCENT);
			}
			ItemStack st = r.resultStack();
			ctx.drawItem(st, this.listX + 3, ry + 1);
			String name = tr.trimToWidth(st.getName().getString(), this.listW - 32);
			ctx.drawText(tr, name, this.listX + 23, ry + 2, sel ? TEXT : 0xFFC4C8CE, false);
			ClientRigHud.small(ctx, tr, ok ? Text.translatable("workbench.shutter_rig.ready").getString()
					: Text.translatable("workbench.shutter_rig.missing").getString(), this.listX + 23, ry + 11, ok ? GOOD : FAINT);
			if (r.count() > 1) {
				String c = "×" + r.count();
				ClientRigHud.small(ctx, tr, c, this.listX + this.listW - 4 - (int) (tr.getWidth(c) * 0.75f), ry + 11, DIM);
			}
			ry += ROW;
		}
		if (list.size() > visible) {
			int barH = Math.max(8, this.listH * visible / list.size());
			int barY = this.listY + (this.listH - barH) * this.scroll / Math.max(1, list.size() - visible);
			ctx.fill(this.listX + this.listW + 1, barY, this.listX + this.listW + 2, barY + barH, DIM);
		}

		drawDetail(ctx, mouseX, mouseY);
	}

	private float viewYaw() {
		long idle = System.currentTimeMillis() - this.lastInteract;
		return this.dragging || idle < 1500 ? this.yaw : this.yaw + (idle - 1500) * 0.03f;
	}

	private void drawDetail(DrawContext ctx, int mouseX, int mouseY) {
		WorkbenchRecipes.Recipe r = current();
		if (r == null) {
			return;
		}
		TextRenderer tr = this.textRenderer;
		ItemStack result = r.resultStack();
		int dx = this.detailX, dy = this.y + 24;

		// 3D 미리보기
		ctx.fill(dx, dy, dx + this.detailW, dy + this.previewH, PANE);
		int cx = dx + this.detailW / 2, cy = dy + this.previewH / 2 + 2;
		for (int i = -2; i <= 2; i++) {
			ctx.fill(dx + 10, cy + this.previewH / 3 + i * 3, dx + this.detailW - 10, cy + this.previewH / 3 + i * 3 + 1,
					i == 0 ? 0x1EFFFFFF : 0x0AFFFFFF);
		}
		float s = Math.min(this.detailW, this.previewH) * 0.95f;
		MatrixStack ms = ctx.getMatrices();
		ms.push();
		ms.translate(cx, cy, 200.0f);
		ms.multiplyPositionMatrix(new Matrix4f().scaling(1.0f, -1.0f, 1.0f));
		ms.scale(s, s, s);
		ms.multiply(RotationAxis.POSITIVE_X.rotationDegrees(this.pitch));
		ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(viewYaw()));
		DiffuseLighting.enableGuiDepthLighting();
		this.client.getItemRenderer().renderItem(result, ModelTransformationMode.FIXED, LightmapTextureManager.MAX_LIGHT_COORDINATE,
				OverlayTexture.DEFAULT_UV, ms, ctx.getVertexConsumers(), this.client.world, 0);
		ctx.draw();
		ms.pop();
		ClientRigHud.small(ctx, tr, Text.translatable("screen.shutter_rig.drag_hint").getString().split("·")[0].trim(), dx + 4,
				dy + this.previewH - 9, FAINT);

		// 이름 + 성능
		int ty = dy + this.previewH + 5;
		String name = result.getName().getString() + (r.count() > 1 ? "  ×" + r.count() : "");
		ctx.drawText(tr, tr.trimToWidth(name, this.detailW), dx, ty, TEXT, false);
		ty += 11;
		List<Text> lines = result.getTooltip(this.client.player, TooltipContext.BASIC);
		int shown = 0;
		for (int i = 1; i < lines.size() && shown < 4; i++) {
			String t = lines.get(i).getString();
			if (t.isBlank()) {
				continue;
			}
			ClientRigHud.small(ctx, tr, tr.trimToWidth(t, (int) (this.detailW / 0.75f)), dx, ty, DIM);
			ty += 8;
			shown++;
		}

		// 재료
		ty = Math.max(ty + 3, this.craftY - 4 - ((r.ingredients().size() + 1) / 2) * 18 - 10);
		ClientRigHud.small(ctx, tr, Text.translatable("workbench.shutter_rig.materials").getString().toUpperCase(Locale.ROOT), dx, ty, FAINT);
		ty += 9;
		this.ingredientRects.clear();
		int colW = this.detailW / 2;
		for (int i = 0; i < r.ingredients().size(); i++) {
			WorkbenchRecipes.Ingredient ing = r.ingredients().get(i);
			int ix = dx + (i % 2) * colW;
			int iy = ty + (i / 2) * 18;
			int have = WorkbenchRecipes.count(this.client.player.getInventory(), ing.item());
			boolean enough = have >= ing.count() || this.client.player.getAbilities().creativeMode;
			ItemStack st = new ItemStack(ing.item());
			ctx.drawItem(st, ix, iy);
			String n = tr.trimToWidth(st.getName().getString(), (int) ((colW - 52) / 0.75f));
			ClientRigHud.small(ctx, tr, n, ix + 18, iy + 1, DIM);
			ClientRigHud.small(ctx, tr, have + " / " + ing.count(), ix + 18, iy + 9, enough ? GOOD : BAD);
			this.ingredientRects.add(new int[] {ix, iy, colW - 4, 16, i});
		}

		// 제작 버튼
		boolean ok = WorkbenchRecipes.canCraft(this.client.player, r);
		boolean hov = mouseX >= this.craftX && mouseX < this.craftX + this.craftW && mouseY >= this.craftY && mouseY < this.craftY + this.craftH;
		if (ok) {
			ctx.fill(this.craftX, this.craftY, this.craftX + this.craftW, this.craftY + this.craftH, hov ? 0xFFFFBE55 : ACCENT);
		} else {
			ClientRigHud.outline(ctx, this.craftX, this.craftY, this.craftW, this.craftH, LINE);
		}
		String label = Text.translatable("workbench.shutter_rig.craft").getString().toUpperCase(Locale.ROOT)
				+ (Screen.hasShiftDown() ? "  ×4" : "");
		ctx.drawText(tr, label, this.craftX + (this.craftW - tr.getWidth(label)) / 2, this.craftY + 4, ok ? 0xFF15110A : FAINT, false);
	}

	private void drawHovered(DrawContext ctx, int mouseX, int mouseY) {
		WorkbenchRecipes.Recipe r = current();
		if (r == null) {
			return;
		}
		for (int[] rect : this.ingredientRects) {
			if (mouseX >= rect[0] && mouseX < rect[0] + 16 && mouseY >= rect[1] && mouseY < rect[1] + 16) {
				ItemStack st = new ItemStack(r.ingredients().get(rect[4]).item());
				ctx.drawTooltip(this.textRenderer, List.of(st.getName()), mouseX, mouseY);
			}
		}
	}

	// ------------------------------------------------------------------------------------------
	// 입력

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		this.lastInteract = System.currentTimeMillis();
		for (int[] t : this.tabRects) {
			if (mouseX >= t[0] && mouseX < t[0] + t[2] && mouseY >= t[1] && mouseY < t[1] + t[3]) {
				WorkbenchRecipes.Category c = WorkbenchRecipes.Category.values()[t[4]];
				if (c != this.category) {
					this.category = c;
					this.selected = 0;
					this.scroll = 0;
					click(1.5f);
				}
				return true;
			}
		}
		int visible = Math.max(1, this.listH / ROW);
		if (mouseX >= this.listX && mouseX < this.listX + this.listW && mouseY >= this.listY && mouseY < this.listY + visible * ROW) {
			int idx = this.scroll + (int) ((mouseY - this.listY) / ROW);
			if (idx < recipes().size() && idx != this.selected) {
				this.selected = idx;
				click(1.8f);
			}
			return true;
		}
		WorkbenchRecipes.Recipe r = current();
		if (r != null && mouseX >= this.craftX && mouseX < this.craftX + this.craftW && mouseY >= this.craftY && mouseY < this.craftY + this.craftH) {
			if (WorkbenchRecipes.canCraft(this.client.player, r)) {
				PacketByteBuf buf = PacketByteBufs.create();
				buf.writeString(r.id(), 64);
				buf.writeByte(Screen.hasShiftDown() ? 4 : 1);
				ClientPlayNetworking.send(ModPackets.WORKBENCH_CRAFT, buf);
			}
			return true;
		}
		if (mouseX >= this.detailX && mouseX < this.detailX + this.detailW && mouseY >= this.y + 24 && mouseY < this.y + 24 + this.previewH) {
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
		if (mouseX >= this.listX && mouseX < this.listX + this.listW) {
			this.scroll -= (int) Math.signum(amount);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, amount);
	}

	private void click(float pitch) {
		this.client.getSoundManager().play(PositionedSoundInstance.master(ModSounds.SHUTTER_FOCUS_BEEP, pitch, 0.15f));
	}
}
