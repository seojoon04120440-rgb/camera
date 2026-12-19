package com.shutter_rig;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import net.minecraft.util.Identifier;

/**
 * 카메라 바디별 성격.
 *
 * <p>부착물 파츠는 기본 바디(APS-C, camera_body_base) 좌표로 만들어져 있고, 다른 바디는 소켓마다
 * 옮길 양(delta)만 가집니다. 뷰파인더 슬롯은 EVF 접안부에 붙는 것(아이컵·앵글 파인더)과
 * LCD 에 붙는 것(루페·차양)의 위치가 달라서 따로 둡니다.
 *
 * <p>sensorScale: 같은 렌즈를 끼웠을 때 화각을 넓히는 배율 (풀프레임 = 1.53). 판정·HUD·FOV·사진 자르기에
 * 모두 {@code focal / sensorScale} 를 씁니다.
 */
public final class BodySpec {
	public final String id;
	public final Identifier model;
	public float sensorScale = 1.0f;
	public float damageMult = 1.0f;
	public float cooldownMult = 1.0f;
	/** 좌클릭을 누르고 있으면 쿨다운마다 계속 찍힘 (연사). */
	public boolean burst = true;
	public float bulbRateMult = 1.0f;
	public float bulbMultBonus = 0.0f;
	public float bulbRadiusBonus = 0.0f;
	public float peripheralMult = 1.0f;
	public boolean hasEvf = true;
	/** 리그 케이지(이 바디 치수 전용)를 끼울 수 있는지. */
	public boolean cageFit = false;
	/** 바디에 모니터용 콜드슈(탑 핸들)가 붙어 있는지. */
	public boolean builtinTopPlate = false;
	/** 사진 색감: 0 = 디지털, 1 = 필름 (따뜻한 색, 들뜬 검정, 입자). */
	public float filmLook = 0.0f;
	/** 셔터 소리: 0 = 미러리스 "찰칵", 1 = 큰 셔터 "철컥", 2 = 필름(레버 감기 포함). */
	public int shutterSound = 0;
	/** 뒷면 LCD 유리 (바디 좌표 px): x0, y0, x1, y1, 앞면 z. */
	public float[] lcd = {1.25f, 4.85f, 10.35f, 10.05f, 10.74f};
	/** SD 카드 덮개 (바디 좌표, 구성 화면 노드). */
	public float[] cardSocket = {16.0f, 7.0f, 8.0f};
	/** HDMI 케이블 경유점 (바디 좌표). null = 케이블 안 그림. */
	public float[][] cableVia;
	private final Map<AttachmentSlot, float[]> deltas = new EnumMap<>(AttachmentSlot.class);
	private float[] evfDelta = {0f, 0f, 0f};
	private float[] lcdDelta = {0f, 0f, 0f};
	private final Set<AttachmentSlot> disabled = EnumSet.noneOf(AttachmentSlot.class);

	public BodySpec(String id, String modelPath) {
		this.id = id;
		this.model = ShutterRigMod.id("item/rig/" + modelPath);
	}

	public BodySpec sensor(float scale) { this.sensorScale = scale; return this; }
	public BodySpec damage(float mult) { this.damageMult = mult; return this; }
	public BodySpec cooldown(float mult) { this.cooldownMult = mult; return this; }
	public BodySpec singleShot() { this.burst = false; return this; }
	public BodySpec peripheral(float mult) { this.peripheralMult = mult; return this; }
	public BodySpec bulb(float rateMult, float multBonus, float radiusBonus) {
		this.bulbRateMult = rateMult; this.bulbMultBonus = multBonus; this.bulbRadiusBonus = radiusBonus; return this;
	}
	public BodySpec noEvf() { this.hasEvf = false; return this; }
	public BodySpec cage() { this.cageFit = true; return this; }
	public BodySpec topHandle() { this.builtinTopPlate = true; return this; }
	public BodySpec film(float amount) { this.filmLook = amount; return this; }
	public BodySpec shutterSound(int kind) { this.shutterSound = kind; return this; }
	public BodySpec lcd(float x0, float y0, float x1, float y1, float z) { this.lcd = new float[] {x0, y0, x1, y1, z}; return this; }
	public BodySpec card(float x, float y, float z) { this.cardSocket = new float[] {x, y, z}; return this; }
	public BodySpec cable(float[][] via) { this.cableVia = via; return this; }
	public BodySpec move(AttachmentSlot slot, float dx, float dy, float dz) { this.deltas.put(slot, new float[] {dx, dy, dz}); return this; }
	public BodySpec evf(float dx, float dy, float dz) { this.evfDelta = new float[] {dx, dy, dz}; return this; }
	public BodySpec lcdMount(float dx, float dy, float dz) { this.lcdDelta = new float[] {dx, dy, dz}; return this; }
	public BodySpec disable(AttachmentSlot slot) { this.disabled.add(slot); return this; }

	public boolean slotEnabled(AttachmentSlot slot) {
		return !this.disabled.contains(slot);
	}

	/** 이 바디에서 그 부품을 쓸 수 없으면 이유(번역 키), 쓸 수 있으면 null. */
	public String rejectReason(AttachmentSlot slot, AttachmentItem.Spec spec) {
		if (!this.slotEnabled(slot)) {
			return "message.shutter_rig.body_no_slot";
		}
		if (slot == AttachmentSlot.VIEWFINDER && !spec.lcdMount && !this.hasEvf) {
			return "message.shutter_rig.body_no_evf";
		}
		if (slot == AttachmentSlot.GRIP && spec.cageOnly && !this.cageFit) {
			return "message.shutter_rig.body_no_cage";
		}
		return null;
	}

	/** 그 슬롯 부품을 이 바디에 맞게 옮길 양 (바디 좌표 px). */
	public float[] delta(AttachmentSlot slot, AttachmentItem.Spec spec) {
		if (slot == AttachmentSlot.VIEWFINDER) {
			return spec.lcdMount ? this.lcdDelta : this.evfDelta;
		}
		if (slot == AttachmentSlot.FILTER) {
			slot = AttachmentSlot.LENS;
		}
		float[] d = this.deltas.get(slot);
		return d == null ? ZERO : d;
	}

	/** 빈 소켓 위치 (구성 화면). */
	public float[] socket(AttachmentSlot slot) {
		if (slot == AttachmentSlot.CARD) {
			return this.cardSocket;
		}
		if (slot == AttachmentSlot.VIEWFINDER && !this.hasEvf) {
			return new float[] {(this.lcd[0] + this.lcd[2]) * 0.5f, (this.lcd[1] + this.lcd[3]) * 0.5f, this.lcd[4]};
		}
		float[] d = slot == AttachmentSlot.VIEWFINDER ? this.evfDelta : this.deltas.getOrDefault(
				slot == AttachmentSlot.FILTER ? AttachmentSlot.LENS : slot, ZERO);
		return new float[] {slot.socketX + d[0], slot.socketY + d[1], slot.socketZ + d[2]};
	}

	private static final float[] ZERO = {0f, 0f, 0f};

	/** 기본 바디 (기존 camera_body, 케이지·모니터 케이블 경로 포함). */
	public static final float[][] CAGE_CABLE = {
			{-2.6f, 18.6f, 5.9f}, {-3.3f, 16.2f, 6.6f}, {-2.9f, 13.3f, 7.4f}, {-1.8f, 11.55f, 7.8f}, {-2.3f, 10.1f, 8.1f}, {-1.6f, 9.4f, 8.1f},
	};
}
