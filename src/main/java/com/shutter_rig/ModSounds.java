package com.shutter_rig;

import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;

/** 사운드 훅. 실제 파일은 assets/shutter_rig/sounds/*.ogg (tools/gen_sounds.py 로 합성). */
public final class ModSounds {
	/** 2단 기계식 셔터음 (선막·후막). */
	public static final SoundEvent SHUTTER_CLICK = register("shutter_click");
	/** 풀프레임·시네마: 큰 셔터 "철컥". */
	public static final SoundEvent SHUTTER_CLICK_HEAVY = register("shutter_click_heavy");
	/** 레트로 필름: 셔터 + 필름 감는 레버. */
	public static final SoundEvent SHUTTER_CLICK_FILM = register("shutter_click_film");
	/** AF 합초 확인음 (삑-삑). 초점 락, 모드 전환에도 사용. */
	public static final SoundEvent SHUTTER_FOCUS_BEEP = register("shutter_focus_beep");
	/** 줌 링 / 초점 모터 구동음. */
	public static final SoundEvent LENS_ZOOM = register("lens_zoom");
	/** 스트로보 콘덴서 충전음 (벌브 충전 시작, 플래시 발광 후 리사이클). */
	public static final SoundEvent FLASH_CAPACITOR_WHINE = register("flash_capacitor_whine");
	/** 벌브 장노출 광역 촬영 폭발음. */
	public static final SoundEvent BULB_EXPOSURE_BURST = register("bulb_exposure_burst");
	/** 바요넷 / 핫슈 부착물 체결음. */
	public static final SoundEvent ATTACHMENT_SNAP = register("attachment_snap");
	/** 카메라 가방 지퍼 열기 / 닫기. */
	public static final SoundEvent BAG_OPEN = register("bag_open");
	public static final SoundEvent BAG_CLOSE = register("bag_close");

	private ModSounds() {
	}

	public static SoundEvent shutterFor(BodySpec body) {
		return switch (body.shutterSound) {
			case 1 -> SHUTTER_CLICK_HEAVY;
			case 2 -> SHUTTER_CLICK_FILM;
			default -> SHUTTER_CLICK;
		};
	}

	private static SoundEvent register(String name) {
		Identifier id = ShutterRigMod.id(name);
		return Registry.register(Registries.SOUND_EVENT, id, SoundEvent.of(id));
	}

	/** 클래스 로딩(=정적 필드 등록)을 보장하기 위한 호출용 메서드. */
	public static void register() {
	}
}
