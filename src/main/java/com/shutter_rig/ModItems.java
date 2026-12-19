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
	public static final CameraBodyItem CAMERA_BODY = register("camera_body",
			new CameraBodyItem(new Item.Settings().maxCount(1).fireproof().rarity(Rarity.EPIC)));

	// --- 렌즈 (앵커 8,8,24 → E 마운트 7.2,8.9,5.48) ------------------------------------------
	/** 표준 줌 18-50mm F2.8 (기본 렌즈). 밸런스형. */
	public static final AttachmentItem LENS_SIGMA_18_50 = attachment("lens_sigma_18_50", AttachmentSlot.LENS, Rarity.RARE,
			AttachmentItem.Spec.lens(18, 50).aperture(2.8f, 2.8f).range(16, 30).center(0.26f, 1.8f).damage(7.0f, 2.5f)
					.knockback(0.45f).stun(30).cooldown(14).bulb(9.0f, 1.0f).vignette(0.18f).length(13.7f)
					.offset(-0.8f, 0.9f, -18.52f)
					.pivot(7.2f, 8.9f, 5.48f).scale(0.9f));
	/** 망원 줌 70-350mm F4.5-6.3. 장거리 저격, 좁은 화각, 높은 중앙 배율. */
	public static final AttachmentItem LENS_TELEPHOTO = attachment("lens_telephoto", AttachmentSlot.LENS, Rarity.EPIC,
			AttachmentItem.Spec.lens(70, 350).aperture(4.5f, 6.3f).range(36, 72).center(0.30f, 2.4f).damage(8.0f, 1.5f)
					.knockback(0.30f).stun(40).cooldown(22).bulb(7.0f, 0.8f).vignette(0.12f).length(22.9f)
					.offset(-0.8f, 0.9f, -18.52f)
					.pivot(7.2f, 8.9f, 5.48f).scale(0.8f));
	/** 초광각 줌 10-18mm F4. 넓은 화각으로 다수 제압, 외곽 넉백 강화. */
	public static final AttachmentItem LENS_WIDE = attachment("lens_wide", AttachmentSlot.LENS, Rarity.RARE,
			AttachmentItem.Spec.lens(10, 18).aperture(4.0f, 4.0f).range(10, 16).center(0.20f, 1.5f).damage(6.0f, 3.0f)
					.knockback(0.70f).stun(20).cooldown(12).bulb(12.0f, 1.1f).vignette(0.32f).length(11.1f)
					.offset(-0.8f, 0.9f, -18.52f)
					.pivot(7.2f, 8.9f, 5.48f).scale(0.9f));
	/** 매크로 30mm F3.5 (단렌즈, 줌 없음). 초근접 일격, 최장 경직. */
	public static final AttachmentItem LENS_MACRO = attachment("lens_macro", AttachmentSlot.LENS, Rarity.RARE,
			AttachmentItem.Spec.lens(30, 30).aperture(3.5f, 3.5f).range(6, 6).center(0.34f, 3.0f).damage(9.0f, 2.0f)
					.knockback(0.35f).stun(60).cooldown(18).bulb(6.0f, 1.3f).vignette(0.22f).length(7.4f)
					.offset(-0.8f, 0.9f, -18.52f)
					.pivot(7.2f, 8.9f, 5.48f).scale(0.95f));

	// --- 플래시 (앵커 8,2,8 → 핫슈 7.2,12.75,8) ------------------------------------------------
	/** 소형 스피드라이트 (TT350 급). 강한 눈부심. */
	public static final AttachmentItem FLASH_SPEEDLITE = attachment("flash_speedlite", AttachmentSlot.FLASH, Rarity.RARE,
			AttachmentItem.Spec.mod().flash(50, 1.5f).cooldownMult(1.1f).bulbMods(1.25f, 0.0f).regen(0.9f)
					.offset(-0.8f, 10.75f, 0.0f)
					.pivot(7.2f, 12.75f, 8.0f).scale(0.55f));
	/** 클립온 미니 플래시. 가볍고 빠른 리사이클. */
	public static final AttachmentItem FLASH_MINI = attachment("flash_mini", AttachmentSlot.FLASH, Rarity.UNCOMMON,
			AttachmentItem.Spec.mod().flash(25, 1.0f).bulbMods(1.1f, 0.0f)
					.offset(-0.8f, 10.75f, 0.0f)
					.pivot(7.2f, 12.75f, 8.0f).scale(0.7f));

	// --- 그립 (삼각대 소켓 7.2,4,8) ------------------------------------------------------------
	/** 슈팅 그립 (미니 삼각대 겸용). 안정성: 쿨다운 감소 + 중앙 영역 확대. */
	public static final AttachmentItem GRIP_SHOOTING = attachment("grip_shooting", AttachmentSlot.GRIP, Rarity.UNCOMMON,
			AttachmentItem.Spec.mod().cooldownMult(0.8f).centerBonus(0.04f, 0.0f).knockbackBonus(0.1f)
					.offset(-0.8f, -24.0f, 0.0f)
					.pivot(7.2f, 4.0f, 8.0f).scale(0.6f));
	/** 알루미늄 케이지 + 아르카 플레이트. 묵직함: 넉백·중앙 배율·벌브 반경 증가. */
	public static final AttachmentItem GRIP_CAGE = attachment("grip_cage", AttachmentSlot.GRIP, Rarity.UNCOMMON,
			AttachmentItem.Spec.mod().knockbackBonus(0.35f).centerBonus(0.0f, 0.2f).bulbMods(1.0f, 1.5f).cooldownMult(0.95f)
					.offset(0.0f, 0.0f, 0.0f)
					.pivot(7.2f, 4.0f, 8.0f).scale(1.0f));

	// --- 뷰파인더 (EVF 접안부 / LCD) ----------------------------------------------------------
	/** 3x LCD 루페. 사거리·중앙 영역 증가, 조준 확대 ×1.2, AF 보조 상시 표시. */
	public static final AttachmentItem FINDER_LOUPE = attachment("finder_loupe", AttachmentSlot.VIEWFINDER, Rarity.RARE,
			AttachmentItem.Spec.mod().rangeBonus(8.0f).centerBonus(0.05f, 0.0f).magnify(1.2f).afAssist()
					.offset(-2.2f, -0.55f, 2.74f)
					.pivot(5.8f, 7.45f, 10.74f).scale(0.8f));
	/** 대형 아이컵. 가벼운 사거리 보정 + 노출 회복 증가. */
	public static final AttachmentItem FINDER_EYECUP = attachment("finder_eyecup", AttachmentSlot.VIEWFINDER, Rarity.UNCOMMON,
			AttachmentItem.Spec.mod().rangeBonus(3.0f).centerBonus(0.02f, 0.0f).regen(1.15f)
					.offset(-5.75f, 3.56f, 3.27f)
					.pivot(2.25f, 11.56f, 11.27f).scale(0.85f));

	public static final List<AttachmentItem> ATTACHMENTS = List.of(
			LENS_SIGMA_18_50, LENS_TELEPHOTO, LENS_WIDE, LENS_MACRO,
			FLASH_SPEEDLITE, FLASH_MINI,
			GRIP_SHOOTING, GRIP_CAGE,
			FINDER_LOUPE, FINDER_EYECUP);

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
						entries.add(kitStack());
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
		ItemStack stack = new ItemStack(CAMERA_BODY);
		RigState.ensureInitialized(stack);
		return stack;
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
