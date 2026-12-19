package com.shutter_rig;

import java.util.List;

import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroup;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.text.Text;
import net.minecraft.util.Rarity;

/**
 * 아이템 등록 + 부착물 밸런스 표.
 *
 * <p>offset(...) 값 = 바디 소켓 좌표 - 파츠 모델 앵커 (모델 픽셀). tools/gen_assets.py 의 SOCKETS 와 각
 * build_* 함수의 앵커에서 계산됩니다. pivot = 바디에 붙는 지점(소켓), scale = 그 지점을 기준으로 줄인 크기
 * (실측 비율 그대로면 스피드라이트·그립·망원이 바디보다 너무 커 보여서 게임용으로 줄임).
 */
public final class ModItems {
	// --- 베이스 바디 ------------------------------------------------------------------------------
	/** 기본 APS-C 바디 (α6700 계열). 케이지·모니터 케이블 경로가 이 바디 기준. 균형형, 연사 가능. */
	public static final CameraBodyItem CAMERA_BODY = body("camera_body", new BodySpec("camera_body", "camera_body_base")
			.cage().cable(BodySpec.CAGE_CABLE).card(16.0f, 7.0f, 8.0f));

	/** 풀프레임: 같은 렌즈도 화각이 넓어지고 한 방이 셈, 대신 느림. EVF 가 가운데 혹 위. */
	public static final CameraBodyItem CAMERA_BODY_FF = body("camera_body_ff", new BodySpec("camera_body_ff", "camera_body_ff_base")
			.sensor(1.53f).damage(1.3f).cooldown(1.2f).shutterSound(1)
			.move(AttachmentSlot.FLASH, 0.0f, 2.4f, 0.55f).evf(4.95f, 2.19f, 0.15f).lcdMount(0.0f, 0.0f, 0.4f)
			.lcd(1.25f, 4.85f, 10.35f, 10.05f, 11.14f).card(16.4f, 7.9f, 8.3f));

	/** 브이로그 컴팩트: EVF 없음, 셔터가 빨라 한 방은 약하지만 연사가 빠름. */
	public static final CameraBodyItem CAMERA_BODY_VLOG = body("camera_body_vlog", new BodySpec("camera_body_vlog", "camera_body_vlog_base")
			.noEvf().damage(0.42f).cooldown(0.32f).bulb(0.8f, 0.0f, 0.0f)
			.move(AttachmentSlot.FLASH, 0.0f, -0.2f, 0.55f).lcdMount(0.0f, 0.0f, -0.45f)
			.lcd(1.15f, 4.6f, 10.45f, 10.4f, 10.29f).card(15.6f, 7.2f, 7.8f));

	/** 레트로 필름 감성: 단발(연사 없음), 한 방이 가장 셈, 사진에 필름 색감. */
	public static final CameraBodyItem CAMERA_BODY_FILM = body("camera_body_film", new BodySpec("camera_body_film", "camera_body_film_base")
			.sensor(1.53f).damage(1.6f).cooldown(1.45f).singleShot().film(1.0f).shutterSound(2)
			.move(AttachmentSlot.FLASH, 0.0f, 2.6f, 0.125f).evf(4.95f, 2.04f, -0.65f).lcdMount(0.0f, 0.0f, -0.1f)
			.lcd(1.35f, 5.05f, 10.05f, 10.25f, 10.64f).card(16.2f, 7.6f, 8.0f));

	/** 시네마 박스: EVF 없음, 탑 핸들 콜드슈에 모니터를 바로 올림, 벌브·광역 특화. */
	public static final CameraBodyItem CAMERA_BODY_CINE = body("camera_body_cine", new BodySpec("camera_body_cine", "camera_body_cine_base")
			.sensor(1.53f).noEvf().topHandle().shutterSound(1).damage(0.85f).cooldown(0.9f).peripheral(1.3f).bulb(1.6f, 0.4f, 3.0f)
			.move(AttachmentSlot.FLASH, 0.0f, 3.0f, -1.0f).move(AttachmentSlot.MONITOR, 0.0f, 1.5f, 1.3f)
			.lcdMount(0.0f, 0.0f, 0.85f).lcd(1.25f, 4.75f, 10.35f, 10.35f, 11.59f).card(16.3f, 7.0f, 8.4f)
			.cable(new float[][] {{-2.6f, 20.2f, 7.2f}, {-3.0f, 17.4f, 7.6f}, {-2.6f, 14.4f, 8.0f}, {-1.6f, 11.2f, 8.2f}, {-1.4f, 7.0f, 7.4f}}));

	public static final List<CameraBodyItem> BODIES = List.of(CAMERA_BODY, CAMERA_BODY_FF, CAMERA_BODY_VLOG, CAMERA_BODY_FILM, CAMERA_BODY_CINE);

	// --- SD 카드 (사진 모드 저장 매체, 용량 등급) ------------------------------------------------
	public static final SdCardItem SD_CARD_16 = register("sd_card_16", new SdCardItem(new Item.Settings().maxCount(1), 24, "16GB"));
	public static final SdCardItem SD_CARD_64 = register("sd_card_64", new SdCardItem(new Item.Settings().maxCount(1).rarity(Rarity.UNCOMMON), 96, "64GB"));
	public static final SdCardItem SD_CARD_256 = register("sd_card_256", new SdCardItem(new Item.Settings().maxCount(1).rarity(Rarity.RARE), 384, "256GB"));
	public static final List<SdCardItem> CARDS = List.of(SD_CARD_16, SD_CARD_64, SD_CARD_256);
	public static final com.shutter_rig.photo.AlbumItem PHOTO_ALBUM = register("photo_album",
			new com.shutter_rig.photo.AlbumItem(new Item.Settings().maxCount(1)));
	/** 카메라 가방 (크로스백): 카메라 2 · 렌즈 4 · SD 카드 4 · 액세서리 4. */
	public static final com.shutter_rig.bag.CameraBagItem CAMERA_BAG = register("camera_bag",
			new com.shutter_rig.bag.CameraBagItem(new Item.Settings().maxCount(1)));
	public static final com.shutter_rig.photo.PhotoPrintItem PHOTO_PRINT = register("photo_print",
			new com.shutter_rig.photo.PhotoPrintItem(new Item.Settings().maxCount(16)));

	// --- 렌즈 (앵커 8,8,24 → E 마운트 7.2,8.9,5.48) ------------------------------------------
	/** 표준 줌 18-50mm F2.8 (기본 렌즈). 밸런스형. */
	public static final AttachmentItem LENS_SIGMA_18_50 = attachment("lens_sigma_18_50", AttachmentSlot.LENS, Rarity.RARE,
			AttachmentItem.Spec.lens(18, 50).aperture(2.8f, 2.8f).range(16, 30).center(0.26f, 1.8f).damage(7.0f, 2.5f)
					.knockback(0.45f).stun(30).cooldown(14).bulb(9.0f, 1.0f).vignette(0.18f).length(13.7f)
					.offset(-0.8f, 0.9f, -18.52f)
					.filter(9.93f, 1.0f)
					.pivot(7.2f, 8.9f, 5.48f).scale(0.9f));
	/** 망원 줌 70-350mm F4.5-6.3. 장거리 저격, 좁은 화각, 높은 중앙 배율. */
	public static final AttachmentItem LENS_TELEPHOTO = attachment("lens_telephoto", AttachmentSlot.LENS, Rarity.EPIC,
			AttachmentItem.Spec.lens(70, 350).aperture(4.5f, 6.3f).range(36, 72).center(0.30f, 2.4f).damage(8.0f, 1.5f)
					.knockback(0.30f).stun(40).cooldown(22).bulb(7.0f, 0.8f).vignette(0.12f).length(22.9f)
					.offset(-0.8f, 0.9f, -18.52f)
					.filter(18.93f, 1.31f)
					.pivot(7.2f, 8.9f, 5.48f).scale(0.8f));
	/** 초광각 줌 10-18mm F4. 넓은 화각으로 다수 제압, 외곽 넉백 강화. */
	public static final AttachmentItem LENS_WIDE = attachment("lens_wide", AttachmentSlot.LENS, Rarity.RARE,
			AttachmentItem.Spec.lens(10, 18).aperture(4.0f, 4.0f).range(10, 16).center(0.20f, 1.5f).damage(6.0f, 3.0f)
					.knockback(0.70f).stun(20).cooldown(12).bulb(12.0f, 1.1f).vignette(0.32f).length(11.1f)
					.offset(-0.8f, 0.9f, -18.52f)
					.filter(8.47f, 1.13f)
					.pivot(7.2f, 8.9f, 5.48f).scale(0.9f));
	/** 매크로 30mm F3.5 (단렌즈, 줌 없음). 초근접 일격, 최장 경직. */
	public static final AttachmentItem LENS_MACRO = attachment("lens_macro", AttachmentSlot.LENS, Rarity.RARE,
			AttachmentItem.Spec.lens(30, 30).aperture(3.5f, 3.5f).range(6, 6).center(0.34f, 3.0f).damage(9.0f, 2.0f)
					.knockback(0.35f).stun(60).cooldown(18).bulb(6.0f, 1.3f).vignette(0.22f).length(7.4f)
					.offset(-0.8f, 0.9f, -18.52f)
					.filter(7.4f, 0.89f)
					.pivot(7.2f, 8.9f, 5.48f).scale(0.95f));

	// --- 플래시 (앵커 8,2,8 → 핫슈 7.2,12.75,8) ------------------------------------------------
	/** 소형 스피드라이트 (TT350 급). 강한 눈부심. */
	public static final AttachmentItem FLASH_SPEEDLITE = attachment("flash_speedlite", AttachmentSlot.FLASH, Rarity.RARE,
			AttachmentItem.Spec.mod().flash(50, 1.5f).cooldownMult(1.1f).bulbMods(1.25f, 0.0f).regen(0.9f)
					.offset(-0.8f, 10.75f, 0.0f)
					.fill(0.55f).pivot(7.2f, 12.75f, 8.0f).scale(0.55f));
	/** 클립온 미니 플래시. 가볍고 빠른 리사이클. */
	public static final AttachmentItem FLASH_MINI = attachment("flash_mini", AttachmentSlot.FLASH, Rarity.UNCOMMON,
			AttachmentItem.Spec.mod().flash(25, 1.0f).bulbMods(1.1f, 0.0f)
					.offset(-0.8f, 10.75f, 0.0f)
					.fill(0.4f).pivot(7.2f, 12.75f, 8.0f).scale(0.7f));

	// --- 그립 (삼각대 소켓 7.2,4,8) ------------------------------------------------------------
	/** 슈팅 그립 (미니 삼각대 겸용). 안정성: 쿨다운 감소 + 중앙 영역 확대. */
	public static final AttachmentItem GRIP_SHOOTING = attachment("grip_shooting", AttachmentSlot.GRIP, Rarity.UNCOMMON,
			AttachmentItem.Spec.mod().cooldownMult(0.8f).centerBonus(0.04f, 0.0f).knockbackBonus(0.1f)
					.offset(-0.8f, -24.0f, 0.0f)
					.pivot(7.2f, 4.0f, 8.0f).scale(0.6f));
	/** 알루미늄 케이지 + 아르카 플레이트. 묵직함: 넉백·중앙 배율·벌브 반경 증가. */
	public static final AttachmentItem GRIP_CAGE = attachment("grip_cage", AttachmentSlot.GRIP, Rarity.UNCOMMON,
			AttachmentItem.Spec.mod().cageOnly().knockbackBonus(0.35f).centerBonus(0.0f, 0.2f).bulbMods(1.0f, 1.5f).cooldownMult(0.95f)
					.offset(0.0f, 0.0f, 0.0f)
					.pivot(7.2f, 4.0f, 8.0f).scale(1.0f));

	/** 풀 케이지: 왼쪽 판 케이블 클램프 + 앞쪽 탑 플레이트(콜드슈 3개). 외장 모니터를 올릴 수 있음. */
	public static final AttachmentItem GRIP_CAGE_FULL = attachment("grip_cage_full", AttachmentSlot.GRIP, Rarity.RARE,
			AttachmentItem.Spec.mod().cageOnly().knockbackBonus(0.4f).centerBonus(0.0f, 0.25f).bulbMods(1.0f, 2.0f).cooldownMult(0.95f).topPlate()
					.offset(0.0f, 0.0f, 0.0f)
					.pivot(7.2f, 4.0f, 8.0f).scale(1.0f));

	// --- 외장 모니터 (케이지 탑 플레이트 콜드슈 7.2,14.25,5.7) ---------------------------------
	/** 5.5" 필드 모니터 + 차양 + 틸트 마운트. HDMI 로 라이브 뷰 표시, 사거리·중앙 영역·AF 보조. */
	public static final AttachmentItem MONITOR_FIELD = attachment("monitor_field", AttachmentSlot.MONITOR, Rarity.EPIC,
			AttachmentItem.Spec.mod().rangeBonus(5.0f).centerBonus(0.06f, 0.0f).magnify(1.1f).afAssist().liveView()
					.offset(-0.8f, 12.25f, -2.3f)
					.pivot(7.2f, 14.25f, 5.7f).scale(0.8f));

	// --- 뷰파인더 (EVF 접안부 / LCD) ----------------------------------------------------------
	/** 3x LCD 루페. 사거리·중앙 영역 증가, 조준 확대 ×1.2, AF 보조 상시 표시. */
	public static final AttachmentItem FINDER_LOUPE = attachment("finder_loupe", AttachmentSlot.VIEWFINDER, Rarity.RARE,
			AttachmentItem.Spec.mod().lcdMount().rangeBonus(8.0f).centerBonus(0.05f, 0.0f).magnify(1.2f).afAssist()
					.offset(-2.2f, -0.55f, 2.74f)
					.pivot(5.8f, 7.45f, 10.74f).scale(0.8f));
	/** 대형 아이컵. 가벼운 사거리 보정 + 노출 회복 증가. */
	public static final AttachmentItem FINDER_EYECUP = attachment("finder_eyecup", AttachmentSlot.VIEWFINDER, Rarity.UNCOMMON,
			AttachmentItem.Spec.mod().rangeBonus(3.0f).centerBonus(0.02f, 0.0f).regen(1.15f)
					.offset(-5.75f, 3.56f, 3.27f)
					.pivot(2.25f, 11.56f, 11.27f).scale(0.85f));

	// --- 1.4.0 추가 렌즈 -------------------------------------------------------------------------
	/** 8mm F3.5 피시아이 (단렌즈). 초광각 화각 · 외곽 넉백 최강 · 사진 배럴 왜곡. */
	public static final AttachmentItem LENS_FISHEYE = attachment("lens_fisheye", AttachmentSlot.LENS, Rarity.RARE,
			AttachmentItem.Spec.lens(8, 8).aperture(3.5f, 3.5f).range(8, 8).center(0.16f, 1.4f).damage(5.0f, 3.5f)
					.knockback(0.9f).stun(15).cooldown(12).bulb(14.0f, 1.2f).vignette(0.45f).length(9.4f)
					.filter(9.4f, 1.4f).distortion(0.35f)
					.offset(-0.8f, 0.9f, -18.52f)
					.pivot(7.2f, 8.9f, 5.48f).scale(0.9f));
	/** 56mm F1.4 인물 단렌즈. 좁은 중앙 · 높은 크리티컬 · 사진 배경 흐림. */
	public static final AttachmentItem LENS_PORTRAIT = attachment("lens_portrait", AttachmentSlot.LENS, Rarity.RARE,
			AttachmentItem.Spec.lens(56, 56).aperture(1.4f, 1.4f).range(22, 22).center(0.22f, 2.8f).damage(8.0f, 1.5f)
					.knockback(0.3f).stun(35).cooldown(12).bulb(7.0f, 0.9f).vignette(0.25f).length(9.3f)
					.filter(7.93f, 1.0f).bokeh(0.85f)
					.offset(-0.8f, 0.9f, -18.52f)
					.pivot(7.2f, 8.9f, 5.48f).scale(0.9f));
	/** 20mm F2.8 팬케이크. 얇고 가벼움 · 가장 빠른 셔터 주기. */
	public static final AttachmentItem LENS_PANCAKE = attachment("lens_pancake", AttachmentSlot.LENS, Rarity.UNCOMMON,
			AttachmentItem.Spec.lens(20, 20).aperture(2.8f, 2.8f).range(12, 12).center(0.24f, 1.6f).damage(6.0f, 2.5f)
					.knockback(0.45f).stun(25).cooldown(9).bulb(8.0f, 0.9f).vignette(0.2f).length(2.7f)
					.filter(2.72f, 0.89f)
					.offset(-0.8f, 0.9f, -18.52f)
					.pivot(7.2f, 8.9f, 5.48f).scale(0.95f));
	/** 200-600mm F5.6-6.3 흰색 초망원 (삼각대 칼라). 사거리 60→110m, 가장 느린 주기. */
	public static final AttachmentItem LENS_SUPERZOOM = attachment("lens_superzoom", AttachmentSlot.LENS, Rarity.EPIC,
			AttachmentItem.Spec.lens(200, 600).aperture(5.6f, 6.3f).range(60, 110).center(0.32f, 2.8f).damage(9.0f, 1.2f)
					.knockback(0.25f).stun(45).cooldown(28).bulb(6.0f, 0.7f).vignette(0.1f).length(40.0f)
					.filter(40.0f, 1.73f)
					.offset(-0.8f, 0.9f, -18.52f)
					.pivot(7.2f, 8.9f, 5.48f).scale(0.8f));

	// --- 1.4.0 추가 플래시 / 그립 / 파인더 ---------------------------------------------------------
	/** LED 비디오 라이트. 약한 눈부심 대신 맞힌 대상 모두 발광 표시. */
	public static final AttachmentItem FLASH_LED = attachment("flash_led", AttachmentSlot.FLASH, Rarity.UNCOMMON,
			AttachmentItem.Spec.mod().flash(15, 0.5f).mark().regen(1.1f).fill(0.35f)
					.offset(-0.8f, 10.75f, 0.0f)
					.pivot(7.2f, 12.75f, 8.0f).scale(0.7f));
	/** 무선 트리거 (원격 스트로브). 눈부심 없음 · 벌브 충전 ×1.5 · 반경 +2m. */
	public static final AttachmentItem FLASH_TRIGGER = attachment("flash_trigger", AttachmentSlot.FLASH, Rarity.RARE,
			AttachmentItem.Spec.mod().bulbMods(1.5f, 2.0f).cooldownMult(0.95f).fill(0.7f)
					.offset(-0.8f, 10.75f, 0.0f)
					.pivot(7.2f, 12.75f, 8.0f).scale(0.7f));
	/** 세로 배터리 그립. 노출 회복 ×1.4 · 쿨다운 -10%. */
	public static final AttachmentItem GRIP_BATTERY = attachment("grip_battery", AttachmentSlot.GRIP, Rarity.UNCOMMON,
			AttachmentItem.Spec.mod().regen(1.4f).cooldownMult(0.9f).knockbackBonus(0.15f)
					.offset(0.0f, 0.0f, 0.0f)
					.pivot(7.2f, 4.0f, 8.0f).scale(1.0f));
	/** 아르카 L 브래킷. 가볍게 안정성 보정. */
	public static final AttachmentItem GRIP_L_BRACKET = attachment("grip_l_bracket", AttachmentSlot.GRIP, Rarity.UNCOMMON,
			AttachmentItem.Spec.mod().centerBonus(0.03f, 0.0f).cooldownMult(0.92f)
					.offset(0.0f, 0.0f, 0.0f)
					.pivot(7.2f, 4.0f, 8.0f).scale(1.0f));
	/** 앵글 파인더 (직각 접안). 조준 확대 ×1.5 · 중앙 영역 증가. */
	public static final AttachmentItem FINDER_ANGLE = attachment("finder_angle", AttachmentSlot.VIEWFINDER, Rarity.RARE,
			AttachmentItem.Spec.mod().magnify(1.5f).centerBonus(0.06f, 0.0f).rangeBonus(5.0f)
					.offset(-5.75f, 3.56f, 3.27f)
					.pivot(2.25f, 11.56f, 11.27f).scale(0.9f));
	/** LCD 차양 후드. AF 상시 표시 · 노출 회복 ×1.1. */
	public static final AttachmentItem FINDER_HOOD = attachment("finder_hood", AttachmentSlot.VIEWFINDER, Rarity.UNCOMMON,
			AttachmentItem.Spec.mod().lcdMount().afAssist().regen(1.1f).rangeBonus(2.0f)
					.offset(-2.2f, -0.55f, 2.74f)
					.pivot(5.8f, 7.45f, 10.74f).scale(1.0f));

	// --- 1.4.0 필터 (렌즈 앞, 위치·지름은 장착 렌즈를 따라감) ----------------------------------------
	/** ND 필터: 사진 -1.2EV (장노출용) · 벌브 위력 +35% · 반경 +2.5m · 충전 느림. */
	public static final AttachmentItem FILTER_ND = attachment("filter_nd", AttachmentSlot.FILTER, Rarity.UNCOMMON,
			AttachmentItem.Spec.mod().photoGain(0.45f).bulbPower(0.35f).bulbMods(0.75f, 2.5f));
	/** CPL 편광 필터: 반사광 제거 → 사거리 +4 · 중앙 배율 +0.2 · 사진 채도 +35%. */
	public static final AttachmentItem FILTER_CPL = attachment("filter_cpl", AttachmentSlot.FILTER, Rarity.UNCOMMON,
			AttachmentItem.Spec.mod().rangeBonus(4.0f).centerBonus(0.0f, 0.2f).saturation(0.35f));
	/** 스타 필터: 플래시 눈부심 +1초 · 플래시 피해 +1.5. */
	public static final AttachmentItem FILTER_STAR = attachment("filter_star", AttachmentSlot.FILTER, Rarity.UNCOMMON,
			AttachmentItem.Spec.mod().flash(20, 1.5f).saturation(0.1f));
	/** 적외선 필터: 맞힌 대상 발광 · 사진 적외선 색감. */
	public static final AttachmentItem FILTER_IR = attachment("filter_ir", AttachmentSlot.FILTER, Rarity.RARE,
			AttachmentItem.Spec.mod().mark().rangeBonus(2.0f).infrared());

	// --- 1.7.0 추가 부품 --------------------------------------------------------------------------
	/** 풀프레임 표준 줌 24-70mm F2.8: 표준 줌의 상위판, 무겁고 길다. */
	public static final AttachmentItem LENS_24_70 = attachment("lens_24_70", AttachmentSlot.LENS, Rarity.EPIC,
			AttachmentItem.Spec.lens(24, 70).aperture(2.8f, 2.8f).range(18, 34).center(0.28f, 1.9f).damage(8.0f, 2.8f)
					.knockback(0.45f).stun(32).cooldown(15).bulb(9.5f, 1.05f).vignette(0.12f).length(16.8f)
					.filter(16.8f, 1.49f)
					.offset(-0.8f, 0.9f, -18.52f)
					.pivot(7.2f, 8.9f, 5.48f).scale(0.8f));
	/** 135mm F1.8: 좁은 중앙 영역에 아주 큰 크리티컬, 배경 흐림 최강. */
	public static final AttachmentItem LENS_135 = attachment("lens_135", AttachmentSlot.LENS, Rarity.EPIC,
			AttachmentItem.Spec.lens(135, 135).aperture(1.8f, 1.8f).range(36, 36).center(0.18f, 3.0f).damage(10.0f, 1.2f)
					.knockback(0.25f).stun(42).cooldown(18).bulb(6.5f, 0.8f).vignette(0.2f).length(16.93f)
					.filter(16.93f, 1.49f).bokeh(0.95f)
					.offset(-0.8f, 0.9f, -18.52f)
					.pivot(7.2f, 8.9f, 5.48f).scale(0.8f));
	/** 24mm 틸트·시프트: 사진이 미니어처처럼 (위아래 흐림). 넓은 중앙 영역. */
	public static final AttachmentItem LENS_TILT_SHIFT = attachment("lens_tilt_shift", AttachmentSlot.LENS, Rarity.RARE,
			AttachmentItem.Spec.lens(24, 24).aperture(3.5f, 3.5f).range(16, 16).center(0.3f, 1.7f).damage(7.0f, 3.0f)
					.knockback(0.4f).stun(30).cooldown(15).bulb(10.0f, 1.0f).vignette(0.15f).length(13.47f)
					.filter(13.47f, 1.45f).tiltShift(0.9f)
					.offset(-0.8f, 0.9f, -18.52f)
					.pivot(7.2f, 8.9f, 5.48f).scale(0.85f));
	/** 50mm 아나모픽: 사진이 2.39:1 와이드 + 파란 가로 플레어. 외곽 피해가 강함. */
	public static final AttachmentItem LENS_ANAMORPHIC = attachment("lens_anamorphic", AttachmentSlot.LENS, Rarity.EPIC,
			AttachmentItem.Spec.lens(50, 50).aperture(2.0f, 2.0f).range(22, 22).center(0.24f, 2.2f).damage(7.5f, 3.2f)
					.knockback(0.4f).stun(32).cooldown(14).bulb(9.0f, 1.1f).vignette(0.3f).length(11.73f)
					.filter(11.73f, 1.0f).anamorphic(1.0f)
					.offset(-0.8f, 0.9f, -18.52f)
					.pivot(7.2f, 8.9f, 5.48f).scale(0.85f));
	/** 빈티지 58mm F2 수동 렌즈: 값싸고 무난, 비네팅 진하고 배경이 소용돌이처럼 흐림. */
	public static final AttachmentItem LENS_HELIOS = attachment("lens_helios", AttachmentSlot.LENS, Rarity.UNCOMMON,
			AttachmentItem.Spec.lens(58, 58).aperture(2.0f, 2.0f).range(22, 22).center(0.22f, 2.4f).damage(7.5f, 1.8f)
					.knockback(0.3f).stun(30).cooldown(13).bulb(7.0f, 0.9f).vignette(0.35f).length(8.53f)
					.filter(8.53f, 0.89f).bokeh(0.7f)
					.offset(-0.8f, 0.9f, -18.52f)
					.pivot(7.2f, 8.9f, 5.48f).scale(0.9f));
	/** 스피드라이트 + 미니 소프트박스: 눈부심은 짧지만 사진 보조광이 아주 부드럽고 밝음. */
	public static final AttachmentItem FLASH_SOFTBOX = attachment("flash_softbox", AttachmentSlot.FLASH, Rarity.RARE,
			AttachmentItem.Spec.mod().flash(30, 1.0f).cooldownMult(1.15f).bulbMods(1.1f, 0.0f).regen(0.95f).fill(0.85f)
					.offset(-0.8f, 10.75f, 0.0f).pivot(7.2f, 12.75f, 8.0f).scale(0.55f));
	/** 샷건 마이크 (핫슈, 플래시 아님): 소리로 대상을 찾아 맞힌 대상 발광 · 사거리 +3 · 게이지 회복 +15%. */
	public static final AttachmentItem MIC_SHOTGUN = attachment("mic_shotgun", AttachmentSlot.FLASH, Rarity.UNCOMMON,
			AttachmentItem.Spec.mod().noFlash().mark().rangeBonus(3.0f).regen(1.15f)
					.offset(-0.8f, 10.75f, 0.0f).pivot(7.2f, 12.75f, 8.0f).scale(0.7f));
	/** 3축 짐벌: 흔들림 보정 → 중앙 영역 +6% · 중앙 배율 +0.15 · 조준 ×1.05, 약간 느림. */
	public static final AttachmentItem GRIP_GIMBAL = attachment("grip_gimbal", AttachmentSlot.GRIP, Rarity.EPIC,
			AttachmentItem.Spec.mod().centerBonus(0.06f, 0.15f).magnify(1.05f).cooldownMult(1.05f)
					.offset(0.0f, 0.0f, 0.0f).pivot(7.2f, 4.0f, 8.0f).scale(0.8f));
	/** 호두나무 핸드 그립: 가볍게 손에 붙음 → 넉백 +0.15 · 쿨다운 -5%. */
	public static final AttachmentItem GRIP_WOOD = attachment("grip_wood", AttachmentSlot.GRIP, Rarity.UNCOMMON,
			AttachmentItem.Spec.mod().knockbackBonus(0.15f).cooldownMult(0.95f).centerBonus(0.02f, 0.05f)
					.offset(0.0f, 0.0f, 0.0f).pivot(7.2f, 4.0f, 8.0f).scale(1.0f));
	/** 블랙 미스트 필터: 사진 하이라이트가 은은하게 번짐 · 중앙 영역 +3%. */
	public static final AttachmentItem FILTER_MIST = attachment("filter_mist", AttachmentSlot.FILTER, Rarity.UNCOMMON,
			AttachmentItem.Spec.mod().bloom(0.8f).centerBonus(0.03f, 0.0f));
	/** 가변 ND: ND 보다 약하지만 벌브 충전이 빠름. */
	public static final AttachmentItem FILTER_VND = attachment("filter_vnd", AttachmentSlot.FILTER, Rarity.RARE,
			AttachmentItem.Spec.mod().photoGain(0.6f).bulbPower(0.25f).bulbMods(1.2f, 1.0f));
	/** 빨강 필터: 흑백 사진(하늘이 어둡고 극적인 톤) · 연무를 뚫어 사거리 +3. */
	public static final AttachmentItem FILTER_RED = attachment("filter_red", AttachmentSlot.FILTER, Rarity.UNCOMMON,
			AttachmentItem.Spec.mod().mono(1.0f).rangeBonus(3.0f).centerBonus(0.0f, 0.1f));
	/** 7" 대형 모니터: 5.5" 보다 크고 성능도 높음. */
	public static final AttachmentItem MONITOR_7IN = attachment("monitor_7in", AttachmentSlot.MONITOR, Rarity.EPIC,
			AttachmentItem.Spec.mod().rangeBonus(7.0f).centerBonus(0.08f, 0.0f).magnify(1.15f).afAssist().liveView()
					.monitorSize(178.0f, 118.0f, 24.0f)
					.offset(-0.8f, 12.25f, -2.3f).pivot(7.2f, 14.25f, 5.7f).scale(0.8f));

	public static final List<AttachmentItem> ATTACHMENTS = List.of(
			LENS_SIGMA_18_50, LENS_TELEPHOTO, LENS_WIDE, LENS_MACRO, LENS_FISHEYE, LENS_PORTRAIT, LENS_PANCAKE, LENS_SUPERZOOM,
			LENS_24_70, LENS_135, LENS_TILT_SHIFT, LENS_ANAMORPHIC, LENS_HELIOS,
			FLASH_SPEEDLITE, FLASH_MINI, FLASH_LED, FLASH_TRIGGER, FLASH_SOFTBOX, MIC_SHOTGUN,
			GRIP_SHOOTING, GRIP_CAGE, GRIP_CAGE_FULL, GRIP_BATTERY, GRIP_L_BRACKET, GRIP_GIMBAL, GRIP_WOOD,
			FINDER_LOUPE, FINDER_EYECUP, FINDER_ANGLE, FINDER_HOOD, MONITOR_FIELD, MONITOR_7IN,
			FILTER_ND, FILTER_CPL, FILTER_STAR, FILTER_IR, FILTER_MIST, FILTER_VND, FILTER_RED);

	// --- Create 가공 재료 (레시피는 Create 가 있을 때만 로딩, data/shutter_rig/recipes/create/) -------
	/** 광학 유리 원판: 유리 2 + 석영, 가열 혼합. */
	public static final Item OPTICAL_GLASS_BLANK = material("optical_glass_blank");
	/** 렌즈 엘리먼트: 광학 유리 원판을 사포 연마. */
	public static final Item LENS_ELEMENT = material("lens_element");
	/** 조리개 날: 철판을 기계톱으로 절단. */
	public static final Item APERTURE_BLADE = material("aperture_blade");
	/** 줌·초점 헬리코이드: 황동 주괴를 기계톱으로 나사 가공. */
	public static final Item LENS_HELICOID = material("lens_helicoid");
	/** 포컬플레인 셔터 유닛 (조립 라인 중간 단계 / 완성). */
	public static final Item INCOMPLETE_SHUTTER_UNIT = material("incomplete_shutter_unit");
	public static final Item SHUTTER_UNIT = material("shutter_unit");
	/** 이미지 센서 (조립 라인 중간 단계 / 완성). */
	public static final Item INCOMPLETE_IMAGE_SENSOR = material("incomplete_image_sensor");
	public static final Item IMAGE_SENSOR = material("image_sensor");

	public static final List<Item> MATERIALS = List.of(
			OPTICAL_GLASS_BLANK, LENS_ELEMENT, APERTURE_BLADE, LENS_HELICOID, SHUTTER_UNIT, IMAGE_SENSOR);

	public static final ItemGroup GROUP = Registry.register(Registries.ITEM_GROUP, ShutterRigMod.id("main"),
			FabricItemGroup.builder()
					.icon(ModItems::kitStack)
					.displayName(Text.translatable("itemGroup.shutter_rig.main"))
					.entries((context, entries) -> {
						entries.add(new ItemStack(ModBlocks.OPTICS_WORKBENCH_ITEM));
						for (CameraBodyItem body : BODIES) {
							entries.add(kitStack(body));
						}
						entries.add(new ItemStack(ModBlocks.PHOTO_LAPTOP_ITEM));
						for (SdCardItem card : CARDS) {
							entries.add(new ItemStack(card));
						}
						entries.add(new ItemStack(PHOTO_ALBUM));
						entries.add(new ItemStack(CAMERA_BAG));
						for (AttachmentItem item : ATTACHMENTS) {
							entries.add(new ItemStack(item));
						}
						for (Item item : MATERIALS) {
							entries.add(new ItemStack(item));
						}
					})
					.build());

	private ModItems() {
	}

	/** 기본 렌즈가 장착된 카메라. */
	public static ItemStack kitStack() {
		return kitStack(CAMERA_BODY);
	}

	public static ItemStack kitStack(CameraBodyItem body) {
		ItemStack stack = new ItemStack(body);
		RigState.ensureInitialized(stack);
		return stack;
	}

	private static CameraBodyItem body(String name, BodySpec spec) {
		return register(name, new CameraBodyItem(new Item.Settings().maxCount(1).fireproof().rarity(Rarity.EPIC), spec));
	}

	private static AttachmentItem attachment(String name, AttachmentSlot slot, Rarity rarity, AttachmentItem.Spec spec) {
		return register(name, new AttachmentItem(new Item.Settings().maxCount(1).rarity(rarity), slot, spec, name));
	}

	private static Item material(String name) {
		return register(name, new Item(new Item.Settings()));
	}

	private static <T extends Item> T register(String name, T item) {
		return Registry.register(Registries.ITEM, ShutterRigMod.id(name), item);
	}

	public static void register() {
	}
}
