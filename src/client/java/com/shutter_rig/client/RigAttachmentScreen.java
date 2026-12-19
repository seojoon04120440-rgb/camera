package com.shutter_rig.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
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

import com.shutter_rig.AttachmentItem;
import com.shutter_rig.AttachmentSlot;
import com.shutter_rig.FrameMath;
import com.shutter_rig.ModPackets;
import com.shutter_rig.ModSounds;
import com.shutter_rig.PartPlacement;
import com.shutter_rig.RigState;

/**
 * 부착물 교체 화면 (C).
 *
 * <p>왼쪽: 드래그로 돌려 보는 3D 리그 + 소켓 노드와 지시선. 오른쪽: 선택한 소켓에 맞는 인벤토리 부품 목록.
 * 아래: 현재 조합 성능, 목록 위에 마우스를 올리면 바꿨을 때의 차이를 미리 보여 줍니다.
 * 실제 교체는 equip_attachment 패킷으로 서버가 검증 후 처리합니다.
 */
public class RigAttachmentScreen extends Screen {
	private static final int BG = 0xEE0E0F11;
	private static final int PANE = 0xFF15171A;
	private static final int LINE = 0xFF2A2D32;
	private static final int TEXT = 0xFFE6E8EB;
	private static final int DIM = 0xFF878D96;
	private static final int FAINT = 0xFF4B5058;
	private static final int ACCENT = 0xFFF2A93B;
	private static final int GOOD = 0xFF8FCB7E;
	private static final int BAD = 0xFFE0675C;
	private static final int ROW_H = 22;

	private AttachmentSlot selected = AttachmentSlot.LENS;
	private float yaw = 208.0f;
	private float pitch = 16.0f;
	private boolean dragging;
	private long lastInteract = System.currentTimeMillis();
	private int scroll;

	// 레이아웃 (init 에서 계산)
	private int x0, y0, pw, ph, splitX, bodyTop, bodyBottom;

	private final List<Row> rows = new ArrayList<>();
	private Row hovered;
	private boolean hoverDetach;

	private record Row(int invSlot, ItemStack stack, int y) {
	}

	public RigAttachmentScreen() {
		super(Text.translatable("screen.shutter_rig.configure"));
	}

	@Override
	protected void init() {
		this.pw = Math.min(this.width - 16, 430);
		this.ph = Math.min(this.height - 16, 240);
		this.x0 = (this.width - this.pw) / 2;
		this.y0 = (this.height - this.ph) / 2;
		this.splitX = this.x0 + (int) (this.pw * 0.58f);
		this.bodyTop = this.y0 + 20;
		this.bodyBottom = this.y0 + this.ph - 38;
	}

	@Override
	public boolean shouldPause() {
		return false;
	}

	private ItemStack camera() {
		return this.client == null ? ItemStack.EMPTY : ClientRigState.heldCamera(this.client.player);
	}

	@Override
	public void tick() {
		if (camera().isEmpty()) {
			this.close();
		}
	}

	// ------------------------------------------------------------------------------------------
	// 그리기

	@Override
	public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
		this.renderBackground(ctx);
		ItemStack cam = camera();
		if (cam.isEmpty()) {
			return;
		}
		TextRenderer tr = this.textRenderer;
		ctx.fill(this.x0, this.y0, this.x0 + this.pw, this.y0 + this.ph, BG);
		ClientRigHud.outline(ctx, this.x0, this.y0, this.pw, this.ph, LINE);

		// 헤더
		ClientRigHud.text(ctx, tr, "SHUTTERRIG", this.x0 + 8, this.y0 + 6, TEXT);
		ClientRigHud.small(ctx, tr, "/  " + Text.translatable("screen.shutter_rig.configure").getString().toUpperCase(Locale.ROOT),
				this.x0 + 8 + tr.getWidth("SHUTTERRIG") + 6, this.y0 + 7, DIM);
		RigState.Mode mode = RigState.getMode(cam);
		String sc = String.format(Locale.ROOT, "SC %04d", RigState.getShutterCount(cam) % 10000);
		String m = mode == RigState.Mode.ATTACK ? "ATK" : "PHOTO";
		int right = this.x0 + this.pw - 8;
		int scw = (int) (tr.getWidth(sc) * 0.75f);
		ClientRigHud.small(ctx, tr, sc, right - scw, this.y0 + 7, DIM);
		int mw = (int) (tr.getWidth(m) * 0.75f) + 6;
		int mx = right - scw - 8 - mw;
		ClientRigHud.outline(ctx, mx, this.y0 + 5, mw, 9, mode == RigState.Mode.ATTACK ? ACCENT : 0xFF86CFE0);
		ClientRigHud.small(ctx, tr, m, mx + 3, this.y0 + 7, mode == RigState.Mode.ATTACK ? ACCENT : 0xFF86CFE0);
		ctx.fill(this.x0 + 1, this.y0 + 18, this.x0 + this.pw - 1, this.y0 + 19, LINE);

		// 왼쪽: 3D 미리보기
		ctx.fill(this.splitX, this.bodyTop, this.splitX + 1, this.bodyBottom, LINE);
		renderPreview(ctx, cam, mouseX, mouseY);

		// 오른쪽: 부품 목록
		renderList(ctx, cam, mouseX, mouseY);

		// 아래: 성능
		ctx.fill(this.x0 + 1, this.bodyBottom, this.x0 + this.pw - 1, this.bodyBottom + 1, LINE);
		renderStats(ctx, cam);

		super.render(ctx, mouseX, mouseY, delta);
	}

	private float viewYaw() {
		long idle = System.currentTimeMillis() - this.lastInteract;
		if (this.dragging || idle < 2500) {
			return this.yaw;
		}
		return this.yaw + (float) Math.sin((idle - 2500) / 2600.0) * 22.0f;
	}

	private float previewScale() {
		int labelW = 92;
		int w = this.splitX - this.x0 - labelW;
		int h = this.bodyBottom - this.bodyTop;
		return Math.min(w * 0.78f, h * 1.05f);
	}

	private int previewCx() {
		return this.x0 + 92 + (this.splitX - this.x0 - 92) / 2;
	}

	private int previewCy() {
		return (this.bodyTop + this.bodyBottom) / 2 + 4;
	}

	private void renderPreview(DrawContext ctx, ItemStack cam, int mouseX, int mouseY) {
		MinecraftClient mc = this.client;
		float s = previewScale();
		int cx = previewCx();
		int cy = previewCy();
		float vy = viewYaw();

		// 바닥 그리드 (원근 없이 은은하게)
		for (int i = -3; i <= 3; i++) {
			ctx.fill(cx - (int) (s * 0.6f), cy + (int) (s * 0.42f) + i * 3, cx + (int) (s * 0.6f), cy + (int) (s * 0.42f) + i * 3 + 1,
					i == 0 ? 0x22FFFFFF : 0x0CFFFFFF);
		}

		MatrixStack ms = ctx.getMatrices();
		ms.push();
		ms.translate(cx, cy, 220.0f);
		ms.multiplyPositionMatrix(new Matrix4f().scaling(1.0f, -1.0f, 1.0f));
		ms.scale(s, s, s);
		ms.multiply(RotationAxis.POSITIVE_X.rotationDegrees(this.pitch));
		ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(vy));
		DiffuseLighting.enableGuiDepthLighting();
		mc.getItemRenderer().renderItem(cam, ModelTransformationMode.NONE, LightmapTextureManager.MAX_LIGHT_COORDINATE,
				OverlayTexture.DEFAULT_UV, ms, ctx.getVertexConsumers(), mc.world, 0);
		ctx.draw();
		ms.pop();

		// 소켓 라벨 + 지시선
		CameraBodyRenderer.Fit fit = CameraBodyRenderer.fit(mc, cam);
		TextRenderer tr = this.textRenderer;
		int lx = this.x0 + 8;
		int rowY = this.bodyTop + 8;
		int rowStep = Math.max(24, (this.bodyBottom - this.bodyTop - 16) / AttachmentSlot.VALUES.length);
		for (AttachmentSlot slot : AttachmentSlot.VALUES) {
			boolean sel = slot == this.selected;
			boolean hover = mouseX >= lx - 2 && mouseX < lx + 84 && mouseY >= rowY - 2 && mouseY < rowY + 20;
			ItemStack att = RigState.get(cam, slot);
			int labelCol = sel ? ACCENT : hover ? TEXT : DIM;
			if (sel) {
				ctx.fill(lx - 4, rowY - 1, lx - 2, rowY + 18, ACCENT);
			}
			ClientRigHud.small(ctx, tr, slot.socketName().getString().toUpperCase(Locale.ROOT), lx, rowY, labelCol);
			boolean enabled = RigState.body(cam).slotEnabled(slot);
			String name = !enabled ? Text.translatable("screen.shutter_rig.slot_none").getString() : att.isEmpty() ? "—" : att.getName().getString();
			name = tr.trimToWidth(name, 82);
			ctx.drawText(tr, name, lx, rowY + 8, att.isEmpty() ? FAINT : TEXT, false);

			float[] node = nodePoint(mc, cam, slot);
			float[] scr = project(node, fit, s, cx, cy, vy);
			int nx = Math.round(scr[0]);
			int ny = Math.round(scr[1]);
			int lineCol = sel ? 0xCCF2A93B : 0x55FFFFFF;
			int ex = lx + 86;
			int ey = rowY + 4;
			ctx.fill(ex, ey, Math.max(ex, nx - 0) + 1, ey + 1, lineCol);
			ctx.fill(nx, Math.min(ey, ny), nx + 1, Math.max(ey, ny) + 1, lineCol);
			ctx.fill(nx - 2, ny - 2, nx + 3, ny + 3, sel ? ACCENT : 0xFFFFFFFF);
			ctx.fill(nx - 1, ny - 1, nx + 2, ny + 2, sel ? 0xFF1A1206 : 0xFF202226);
			rowY += rowStep;
		}
		ClientRigHud.small(ctx, tr, Text.translatable("screen.shutter_rig.drag_hint").getString(), this.x0 + 8, this.bodyBottom - 9, FAINT);
	}

	/** 소켓 노드: 장착된 파츠는 파츠 경계 중심, 비어 있으면 소켓 좌표 (모델 픽셀). */
	private static float[] nodePoint(MinecraftClient mc, ItemStack cam, AttachmentSlot slot) {
		AttachmentItem att = RigState.attachment(cam, slot);
		PartPlacement s = att == null ? null : PartPlacement.of(cam, slot, att);
		if (s == null) {
			if (slot == AttachmentSlot.FILTER) {
				float[] f = PartPlacement.filterPivot(cam);
				if (f != null) {
					return f;
				}
			}
			return RigState.body(cam).socket(slot);
		}
		float[] b = CameraBodyRenderer.bounds(mc.getBakedModelManager().getModel(att.getPartModel()));
		return new float[] {s.placeX((b[0] + b[3]) * 0.5f), s.placeY((b[1] + b[4]) * 0.5f), s.placeZ((b[2] + b[5]) * 0.5f)};
	}

	/** 렌더러와 같은 변환으로 모델 픽셀 좌표를 화면 좌표로. */
	private float[] project(float[] p, CameraBodyRenderer.Fit fit, float scale, int cx, int cy, float viewYaw) {
		float[] c = CameraBodyRenderer.BODY_CENTRE;
		Vector3f v = new Vector3f(
				(c[0] + fit.scale() * (p[0] - fit.cx())) / 16.0f - 0.5f,
				(c[1] + fit.scale() * (p[1] - fit.cy())) / 16.0f - 0.5f,
				(c[2] + fit.scale() * (p[2] - fit.cz())) / 16.0f - 0.5f);
		new Quaternionf().rotateX((float) Math.toRadians(this.pitch)).rotateY((float) Math.toRadians(viewYaw)).transform(v);
		return new float[] {cx + v.x * scale, cy - v.y * scale};
	}

	private void renderList(DrawContext ctx, ItemStack cam, int mouseX, int mouseY) {
		TextRenderer tr = this.textRenderer;
		int lx = this.splitX + 8;
		int rx = this.x0 + this.pw - 8;
		int y = this.bodyTop + 6;
		ClientRigHud.small(ctx, tr, Text.translatable("screen.shutter_rig.mount").getString().toUpperCase(Locale.ROOT) + "  ·  "
				+ this.selected.socketName().getString().toUpperCase(Locale.ROOT), lx, y, DIM);
		y += 12;

		this.hovered = null;
		this.hoverDetach = false;
		ItemStack mounted = RigState.get(cam, this.selected);
		ctx.fill(lx - 2, y - 2, rx + 2, y + ROW_H - 2, PANE);
		if (mounted.isEmpty()) {
			ctx.drawText(tr, Text.translatable("screen.shutter_rig.empty_socket"), lx + 2, y + 5, FAINT, false);
		} else {
			ctx.drawItem(mounted, lx, y + 1);
			ctx.drawText(tr, tr.trimToWidth(mounted.getName().getString(), rx - lx - 70), lx + 20, y + 2, TEXT, false);
			ClientRigHud.small(ctx, tr, subtitle(mounted), lx + 20, y + 11, DIM);
			String detach = Text.translatable("screen.shutter_rig.detach").getString().toUpperCase(Locale.ROOT);
			int dw = (int) (tr.getWidth(detach) * 0.75f) + 8;
			int dx = rx - dw;
			boolean hov = mouseX >= dx && mouseX < rx && mouseY >= y + 3 && mouseY < y + 15;
			this.hoverDetach = hov;
			ClientRigHud.outline(ctx, dx, y + 3, dw, 12, hov ? BAD : LINE);
			ClientRigHud.small(ctx, tr, detach, dx + 4, y + 6, hov ? BAD : DIM);
		}
		y += ROW_H + 6;
		ClientRigHud.small(ctx, tr, Text.translatable("screen.shutter_rig.inventory").getString().toUpperCase(Locale.ROOT), lx, y, FAINT);
		y += 10;

		// 호환 부품 목록
		this.rows.clear();
		List<int[]> found = new ArrayList<>();
		PlayerInventory inv = this.client.player.getInventory();
		for (int i = 0; i < inv.size(); i++) {
			boolean allowed = (i < PlayerInventory.MAIN_SIZE || i == PlayerInventory.OFF_HAND_SLOT) && i != inv.selectedSlot;
			ItemStack st = inv.getStack(i);
			if (allowed && st.getItem() instanceof AttachmentItem att && att.getSlot() == this.selected
					&& RigState.body(cam).rejectReason(att.getSlot(), att.getSpec()) == null) {
				found.add(new int[] {i});
			}
		}
		// 메고 있는 카메라 가방 속 부품도 바로 교체 가능 (EQUIP_BASE + 가방 칸)
		int bagInv = com.shutter_rig.bag.CameraBag.findBag(this.client.player);
		net.minecraft.util.collection.DefaultedList<ItemStack> bagItems = bagInv < 0 ? null : com.shutter_rig.bag.CameraBag.read(inv.getStack(bagInv));
		if (bagItems != null) {
			for (int i = 0; i < bagItems.size(); i++) {
				ItemStack st = bagItems.get(i);
				if (st.getItem() instanceof AttachmentItem att && att.getSlot() == this.selected
						&& RigState.body(cam).rejectReason(att.getSlot(), att.getSpec()) == null) {
					found.add(new int[] {com.shutter_rig.bag.CameraBag.EQUIP_BASE + i});
				}
			}
		}
		int listTop = y;
		int listBottom = this.bodyBottom - 4;
		int visible = Math.max(1, (listBottom - listTop) / ROW_H);
		this.scroll = MathHelper.clamp(this.scroll, 0, Math.max(0, found.size() - visible));
		if (this.selected == AttachmentSlot.MONITOR && !RigState.hasTopPlate(cam)) {
			ClientRigHud.small(ctx, tr, Text.translatable("screen.shutter_rig.need_top_plate").getString(), lx, y + 4, BAD);
			y += 10;
			listTop = y;
			visible = Math.max(1, (listBottom - listTop) / ROW_H);
			this.scroll = MathHelper.clamp(this.scroll, 0, Math.max(0, found.size() - visible));
		} else if (this.selected == AttachmentSlot.MONITOR && !RigState.get(cam, AttachmentSlot.FLASH).isEmpty()) {
			ClientRigHud.small(ctx, tr, Text.translatable("screen.shutter_rig.monitor_flash_note").getString(), lx, y + 4, DIM);
			y += 10;
			listTop = y;
			visible = Math.max(1, (listBottom - listTop) / ROW_H);
			this.scroll = MathHelper.clamp(this.scroll, 0, Math.max(0, found.size() - visible));
		}
		if (found.isEmpty()) {
			ClientRigHud.small(ctx, tr, Text.translatable("screen.shutter_rig.none_found").getString(), lx, y + 4, FAINT);
		}
		for (int k = this.scroll; k < found.size() && k < this.scroll + visible; k++) {
			int invSlot = found.get(k)[0];
			boolean fromBag = invSlot >= com.shutter_rig.bag.CameraBag.EQUIP_BASE;
			ItemStack st = fromBag ? bagItems.get(invSlot - com.shutter_rig.bag.CameraBag.EQUIP_BASE) : inv.getStack(invSlot);
			boolean hov = mouseX >= lx - 2 && mouseX < rx + 2 && mouseY >= y - 1 && mouseY < y + ROW_H - 3;
			Row row = new Row(invSlot, st, y);
			this.rows.add(row);
			if (hov) {
				this.hovered = row;
				ctx.fill(lx - 2, y - 1, rx + 2, y + ROW_H - 3, 0x18FFFFFF);
				ctx.fill(lx - 2, y - 1, lx - 1, y + ROW_H - 3, ACCENT);
			}
			ctx.drawItem(st, lx, y + 1);
			ctx.drawText(tr, tr.trimToWidth(st.getName().getString(), rx - lx - 22), lx + 20, y + 1, hov ? TEXT : 0xFFC9CDD3, false);
			ClientRigHud.small(ctx, tr, subtitle(st), lx + 20, y + 10, DIM);
			if (fromBag) {
				String tag = Text.translatable("screen.shutter_rig.in_bag").getString();
				ClientRigHud.small(ctx, tr, tag, rx - (int) (tr.getWidth(tag) * 0.75f) - 2, y + 1, ACCENT);
			}
			y += ROW_H;
		}
		if (found.size() > visible) {
			int trackH = listBottom - listTop;
			int barH = Math.max(8, trackH * visible / found.size());
			int barY = listTop + (trackH - barH) * this.scroll / Math.max(1, found.size() - visible);
			ctx.fill(rx + 4, listTop, rx + 5, listBottom, LINE);
			ctx.fill(rx + 4, barY, rx + 5, barY + barH, DIM);
		}
	}

	private static String subtitle(ItemStack stack) {
		if (!(stack.getItem() instanceof AttachmentItem att)) {
			return "";
		}
		AttachmentItem.Spec s = att.getSpec();
		if (att.getSlot() == AttachmentSlot.LENS) {
			String focal = s.isZoom() ? String.format(Locale.ROOT, "%.0f–%.0fmm", s.focalMin, s.focalMax) : String.format(Locale.ROOT, "%.0fmm", s.focalMin);
			return String.format(Locale.ROOT, "%s  ·  F%.1f  ·  %.0f–%.0fm", focal, s.apertureWide, s.rangeMin, s.rangeMax);
		}
		List<String> parts = new ArrayList<>();
		if (s.dazzleTicks > 0) parts.add(String.format(Locale.ROOT, "dazzle %.1fs", s.dazzleTicks / 20f));
		if (s.cooldownMult != 1f) parts.add(String.format(Locale.ROOT, "cd %+d%%", Math.round((s.cooldownMult - 1f) * 100)));
		if (s.rangeBonus != 0) parts.add(String.format(Locale.ROOT, "range +%.0f", s.rangeBonus));
		if (s.centerRadiusBonus != 0) parts.add(String.format(Locale.ROOT, "focus +%.0f%%", s.centerRadiusBonus * 100));
		if (s.knockbackBonus != 0) parts.add(String.format(Locale.ROOT, "kb +%.2f", s.knockbackBonus));
		if (s.aimMagnification != 1f) parts.add(String.format(Locale.ROOT, "×%.1f", s.aimMagnification));
		return String.join("  ·  ", parts);
	}

	private void renderStats(DrawContext ctx, ItemStack cam) {
		RigState.Stats cur = RigState.stats(cam);
		RigState.Stats next = null;
		if (this.hovered != null || this.hoverDetach) {
			ItemStack copy = cam.copy();
			RigState.set(copy, this.selected, this.hoverDetach ? ItemStack.EMPTY : this.hovered.stack());
			next = RigState.stats(copy);
		}
		String[] labels = {"RANGE", "H-FOV", "FOCUS", "COOLDOWN", "BULB", "DAZZLE"};
		float[] a = values(cur);
		float[] b = next == null ? null : values(next);
		float[] max = {80f, 110f, 4.5f, 1.4f, 16f, 3f};
		boolean[] lowerBetter = {false, false, false, true, false, false};
		String[] fmt = {"%.0fm", "%.0f°", "×%.1f", "%.2fs", "%.1fm", "%.1fs"};
		TextRenderer tr = this.textRenderer;
		int cols = labels.length;
		int cw = (this.pw - 16) / cols;
		int y = this.bodyBottom + 6;
		for (int i = 0; i < cols; i++) {
			int x = this.x0 + 8 + i * cw;
			ClientRigHud.small(ctx, tr, labels[i], x, y, FAINT);
			String v = cur.hasLens || i >= 5 ? String.format(Locale.ROOT, fmt[i], a[i]) : "—";
			int vx = ClientRigHud.text(ctx, tr, v, x, y + 8, TEXT);
			float shown = a[i];
			if (b != null && Math.abs(b[i] - a[i]) > 0.005f) {
				boolean better = lowerBetter[i] ? b[i] < a[i] : b[i] > a[i];
				String nv = (next.hasLens || i >= 5) ? " → " + String.format(Locale.ROOT, fmt[i], b[i]) : " → —";
				ClientRigHud.small(ctx, tr, nv, vx, y + 10, better ? GOOD : BAD);
				shown = b[i];
			}
			int bw = cw - 10;
			float t = MathHelper.clamp((lowerBetter[i] ? (max[i] - shown) : shown) / max[i], 0.0f, 1.0f);
			float t0 = MathHelper.clamp((lowerBetter[i] ? (max[i] - a[i]) : a[i]) / max[i], 0.0f, 1.0f);
			ctx.fill(x, y + 20, x + bw, y + 21, LINE);
			ctx.fill(x, y + 20, x + (int) (bw * t0), y + 21, 0xFF9AA0A8);
			if (b != null && Math.abs(t - t0) > 0.002f) {
				int from = x + (int) (bw * Math.min(t, t0));
				int to = x + (int) (bw * Math.max(t, t0));
				ctx.fill(from, y + 19, to + 1, y + 22, t > t0 ? GOOD : BAD);
			}
		}
	}

	private static float[] values(RigState.Stats s) {
		return new float[] {
				s.rangeAt(s.focalMax),
				(float) FrameMath.horizontalFovDeg(s.frameFocal(s.focalMin)),
				s.centerMult,
				s.cooldownTicks / 20.0f,
				s.bulbRadius,
				s.hasFlash ? s.dazzleTicks / 20.0f : 0.0f};
	}

	// ------------------------------------------------------------------------------------------
	// 입력

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		ItemStack cam = camera();
		if (cam.isEmpty()) {
			return super.mouseClicked(mouseX, mouseY, button);
		}
		this.lastInteract = System.currentTimeMillis();
		// 소켓 라벨
		int lx = this.x0 + 8;
		int rowY = this.bodyTop + 8;
		int rowStep = Math.max(24, (this.bodyBottom - this.bodyTop - 16) / AttachmentSlot.VALUES.length);
		for (AttachmentSlot slot : AttachmentSlot.VALUES) {
			if (mouseX >= lx - 2 && mouseX < lx + 84 && mouseY >= rowY - 2 && mouseY < rowY + 20) {
				select(slot);
				return true;
			}
			rowY += rowStep;
		}
		if (button == 0 && this.hoverDetach) {
			send(this.selected, -1);
			return true;
		}
		if (button == 0 && this.hovered != null) {
			send(this.selected, this.hovered.invSlot());
			return true;
		}
		if (mouseX >= this.x0 && mouseX < this.splitX && mouseY >= this.bodyTop && mouseY < this.bodyBottom) {
			this.yaw = viewYaw();
			this.dragging = true;
			return true;
		}
		return super.mouseClicked(mouseX, mouseY, button);
	}

	@Override
	public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
		if (this.dragging) {
			this.yaw += (float) deltaX * 1.1f;
			this.pitch = MathHelper.clamp(this.pitch + (float) deltaY * 0.9f, -70.0f, 70.0f);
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
		if (mouseX >= this.splitX) {
			this.scroll -= (int) Math.signum(amount);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, amount);
	}

	@Override
	public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
		if (ShutterRigClient.keyConfigure.matchesKey(keyCode, scanCode)) {
			this.close();
			return true;
		}
		if (keyCode >= 49 && keyCode < 49 + AttachmentSlot.VALUES.length) {   // 1~6: 소켓 선택
			select(AttachmentSlot.byIndex(keyCode - 49));
			return true;
		}
		return super.keyPressed(keyCode, scanCode, modifiers);
	}

	private void select(AttachmentSlot slot) {
		if (slot != null && slot != this.selected) {
			this.selected = slot;
			this.scroll = 0;
			this.client.getSoundManager().play(PositionedSoundInstance.master(ModSounds.SHUTTER_FOCUS_BEEP, 1.7f, 0.18f));
		}
	}

	private void send(AttachmentSlot slot, int invSlot) {
		PacketByteBuf buf = PacketByteBufs.create();
		buf.writeByte(slot.ordinal());
		buf.writeVarInt(invSlot);
		ClientPlayNetworking.send(ModPackets.EQUIP_ATTACHMENT, buf);
	}
}
