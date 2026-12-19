package com.shutter_rig;

import net.minecraft.text.Text;

/**
 * 카메라 바디의 부착 슬롯과 3D 소켓.
 *
 * <p>소켓 좌표는 바디 모델(models/item/rig/camera_body_base.json) 좌표계의 픽셀 단위(16 = 1블록)이며
 * tools/gen_assets.py 의 SOCKETS 와 같은 값입니다. 바디 좌표계: 뒤(촬영자)에서 볼 때 +X 가 그립 쪽,
 * 렌즈는 -Z(north) 방향, 1 픽셀 = 7.5mm.
 */
public enum AttachmentSlot {
	/** 전면 E 마운트 (바요넷 플랜지 중심). */
	LENS("lens", "lens_mount", 7.2f, 8.9f, 5.48f),
	/** 상단 멀티 인터페이스 핫슈. */
	FLASH("flash", "flash_hotshoe", 7.2f, 12.75f, 8.0f),
	/** 하단 삼각대 소켓 (1/4"). */
	GRIP("grip", "grip_mount", 7.2f, 4.0f, 8.0f),
	/** 후면 EVF 접안부. */
	VIEWFINDER("viewfinder", "finder_mount", 2.25f, 11.56f, 11.27f),
	/** 렌즈 앞 필터 나사산 (실제 위치는 장착된 렌즈를 따라감, PartPlacement). */
	FILTER("filter", "filter_thread", 7.2f, 8.9f, 5.0f),
	/** 케이지 탑 플레이트 가운데 콜드슈 (탑 플레이트가 있는 케이지에서만 사용, HDMI 로 바디와 연결). */
	MONITOR("monitor", "cage_cold_shoe", 7.2f, 14.25f, 5.7f),
	/** SD 카드 덮개 (그립 쪽 옆면). 파츠 모델 없음, 사진 모드는 카드가 있어야 찍힘. */
	CARD("card", "card_door", 16.0f, 7.0f, 8.0f);

	public static final AttachmentSlot[] VALUES = values();

	public final String key;
	public final String socket;
	public final float socketX;
	public final float socketY;
	public final float socketZ;

	AttachmentSlot(String key, String socket, float x, float y, float z) {
		this.key = key;
		this.socket = socket;
		this.socketX = x;
		this.socketY = y;
		this.socketZ = z;
	}

	public Text displayName() {
		return Text.translatable("slot.shutter_rig." + this.key);
	}

	public Text socketName() {
		return Text.translatable("socket.shutter_rig." + this.socket);
	}

	public static AttachmentSlot byIndex(int index) {
		return index >= 0 && index < VALUES.length ? VALUES[index] : null;
	}
}
