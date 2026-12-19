package com.shutter_rig;

import org.jetbrains.annotations.Nullable;

import net.minecraft.item.ItemStack;

/**
 * 파츠 모델 좌표 → 바디 모델 좌표 배치 (모델 픽셀).
 * world = pivot + scale · (p + offset - pivot)
 *
 * <p>대부분은 부착물 Spec 의 고정값이고, 필터는 장착된 렌즈의 앞 나사산 위치·지름을 따라갑니다.
 */
public record PartPlacement(float ox, float oy, float oz, float px, float py, float pz, float scale) {
	/** 필터 파츠 모델의 앵커 (뒤쪽 면 중심). */
	public static final float FILTER_ANCHOR = 8.0f;

	public float placeX(float x) { return this.px + this.scale * (x + this.ox - this.px); }
	public float placeY(float y) { return this.py + this.scale * (y + this.oy - this.py); }
	public float placeZ(float z) { return this.pz + this.scale * (z + this.oz - this.pz); }

	public static PartPlacement of(AttachmentItem.Spec s) {
		return new PartPlacement(s.offsetX, s.offsetY, s.offsetZ, s.pivotX, s.pivotY, s.pivotZ, s.partScale);
	}

	/** null = 그리지 않음 (렌즈 없이 필터만 끼운 경우). */
	@Nullable
	public static PartPlacement of(ItemStack camera, AttachmentSlot slot, AttachmentItem att) {
		if (slot != AttachmentSlot.FILTER) {
			return of(att.getSpec());
		}
		float[] p = filterPivot(camera);
		if (p == null) {
			return null;
		}
		AttachmentItem.Spec ls = RigState.attachment(camera, AttachmentSlot.LENS).getSpec();
		return new PartPlacement(p[0] - FILTER_ANCHOR, p[1] - FILTER_ANCHOR, p[2] - FILTER_ANCHOR, p[0], p[1], p[2],
				ls.filterScale * ls.partScale);
	}

	/** 렌즈 앞 나사산 중심 (바디 좌표). 렌즈가 없으면 null. */
	@Nullable
	public static float[] filterPivot(ItemStack camera) {
		AttachmentItem lens = RigState.attachment(camera, AttachmentSlot.LENS);
		if (lens == null) {
			return null;
		}
		AttachmentItem.Spec ls = lens.getSpec();
		return new float[] {ls.pivotX, ls.pivotY, ls.pivotZ - ls.filterDepth * ls.partScale};
	}
}
