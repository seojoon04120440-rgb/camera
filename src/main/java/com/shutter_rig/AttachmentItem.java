package com.shutter_rig;

import java.util.List;
import java.util.Locale;

import org.jetbrains.annotations.Nullable;

import net.minecraft.client.item.TooltipContext;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;

/**
 * 교체형 부착물 (렌즈 / 플래시 / 그립 / 뷰파인더).
 *
 * <p>각 부착물은 {@link Spec} 으로 성능을, {@link #getPartModel()} 으로 3D 파츠 모델을 가집니다.
 * 파츠 모델은 바디와 분리된 JSON 이고, 렌더러가 소켓 위치로 옮겨 그립니다.
 */
public class AttachmentItem extends Item {
	private final AttachmentSlot slot;
	private final Spec spec;
	private final Identifier partModel;

	public AttachmentItem(Settings settings, AttachmentSlot slot, Spec spec, String partName) {
		super(settings);
		this.slot = slot;
		this.spec = spec;
		this.partModel = ShutterRigMod.id("item/rig/" + partName);
	}

	public AttachmentSlot getSlot() {
		return this.slot;
	}

	public Spec getSpec() {
		return this.spec;
	}

	/** 바디 위에 그릴 3D 파츠 모델 id (ModelLoadingPlugin 으로 추가 로딩됨). */
	public Identifier getPartModel() {
		return this.partModel;
	}

	@Override
	public void appendTooltip(ItemStack stack, @Nullable World world, List<Text> tooltip, TooltipContext context) {
		tooltip.add(Text.translatable("tooltip.shutter_rig.slot", this.slot.socketName()).formatted(Formatting.DARK_GRAY));
		this.spec.describe(this.slot, tooltip);
	}

	private static String fmt(float v) {
		return (Math.abs(v - Math.round(v)) < 0.05f) ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.1f", v);
	}

	/**
	 * 부착물 성능 사양. 렌즈는 기본값을 정하고, 나머지 부착물은 더하기/곱하기 보정값을 가집니다.
	 * 체이닝 세터로 만들고, 만든 뒤에는 읽기 전용으로만 씁니다.
	 */
	public static final class Spec {
		// --- 렌즈 기본값 ----------------------------------------------------------------------
		public float focalMin = 18.0f;
		public float focalMax = 18.0f;
		public float apertureWide = 2.8f;
		public float apertureTele = 2.8f;
		public float rangeMin = 12.0f;
		public float rangeMax = 12.0f;
		/** 중앙 초점 반경 (수직 반화각 대비 비율). */
		public float centerRadius = 0.25f;
		public float centerMult = 1.8f;
		public float baseDamage = 7.0f;
		public float peripheralDamage = 2.5f;
		public float knockback = 0.45f;
		public int stunTicks = 30;
		public int cooldownTicks = 14;
		public float bulbRadius = 8.0f;
		public float bulbMult = 1.0f;
		/** 사진 모드 비네팅 세기 0~1. */
		public float vignette = 0.2f;
		/** 마운트 면에서 후드 끝까지 길이 (모델 픽셀). GUI 아이콘 크기 맞춤용. */
		public float lensLength = 13.6f;
		/** 마운트 면에서 앞 필터 나사산까지 (모델 픽셀) / 필터 지름 배율 (55mm = 1). */
		public float filterDepth = 9.9f;
		public float filterScale = 1.0f;
		/** 사진: 배경 흐림(0~1), 배럴 왜곡(피시아이). */
		public float photoBokeh = 0.0f;
		public float photoDistortion = 0.0f;

		// --- 보정값 (플래시 / 그립 / 뷰파인더) -----------------------------------------------
		public float rangeBonus = 0.0f;
		public float centerRadiusBonus = 0.0f;
		public float centerMultBonus = 0.0f;
		public float cooldownMult = 1.0f;
		public int dazzleTicks = 0;
		public float flashPower = 0.0f;
		public float knockbackBonus = 0.0f;
		public float bulbRateMult = 1.0f;
		public float bulbRadiusBonus = 0.0f;
		public float regenMult = 1.0f;
		/** 조준(우클릭 홀드) 시 추가 확대 배율. */
		public float aimMagnification = 1.0f;
		/** 조준하지 않아도 AF 추적 박스를 표시. */
		public boolean afAssist = false;
		public float bulbMultBonus = 0.0f;
		/** 맞힌 대상 모두 발광 표시 (LED·적외선). */
		public boolean markTargets = false;
		/** 사진: 노출 배율 (ND = 0.45), 채도 더하기, 적외선 색, 보조광 세기. */
		public float photoGain = 1.0f;
		public float photoSaturation = 0.0f;
		public boolean photoIR = false;
		public float photoFill = 0.0f;
		/** 그립: 모니터를 올릴 수 있는 탑 플레이트(콜드슈)가 있는 케이지. */
		public boolean topPlate = false;
		/** 모니터: 촬영 화면을 HDMI 로 받아 띄움 (클라이언트 렌더). */
		public boolean liveView = false;
		/** 뷰파인더 슬롯: EVF 가 아니라 뒷면 LCD 에 붙는 부품 (루페·차양). EVF 없는 바디에도 끼울 수 있음. */
		public boolean lcdMount = false;
		/** 그립 슬롯: 기본 바디 치수 전용 케이지. */
		public boolean cageOnly = false;
		/** 사진 효과 (1.7): 틸트시프트 미니어처, 아나모픽 와이드+가로 플레어, 블랙미스트 빛 번짐, 흑백(빨강 필터). */
		public float photoTiltShift = 0.0f;
		public float photoAnamorphic = 0.0f;
		public float photoBloom = 0.0f;
		public float photoMono = 0.0f;
		/** 핫슈 부품이지만 플래시가 아님 (마이크). */
		public boolean noFlash = false;
		/** 모니터 화면 크기 (mm, 바깥 크기). */
		public float monW = 140.0f;
		public float monH = 88.0f;
		public float monD = 22.0f;

		// --- 3D 파츠 배치 (소켓 - 파츠 앵커, 모델 픽셀) --------------------------------------
		public float offsetX;
		public float offsetY;
		public float offsetZ;
		/** 바디에 붙는 지점(소켓, 바디 모델 픽셀). 크기 조절의 중심. */
		public float pivotX;
		public float pivotY;
		public float pivotZ;
		/** 파츠 표시 크기 (pivot 기준). */
		public float partScale = 1.0f;

		public static Spec lens(float focalMin, float focalMax) {
			Spec s = new Spec();
			s.focalMin = focalMin;
			s.focalMax = focalMax;
			return s;
		}

		public static Spec mod() {
			return new Spec();
		}

		public Spec aperture(float wide, float tele) { this.apertureWide = wide; this.apertureTele = tele; return this; }
		public Spec range(float min, float max) { this.rangeMin = min; this.rangeMax = max; return this; }
		public Spec center(float radius, float mult) { this.centerRadius = radius; this.centerMult = mult; return this; }
		public Spec damage(float base, float peripheral) { this.baseDamage = base; this.peripheralDamage = peripheral; return this; }
		public Spec knockback(float kb) { this.knockback = kb; return this; }
		public Spec stun(int ticks) { this.stunTicks = ticks; return this; }
		public Spec cooldown(int ticks) { this.cooldownTicks = ticks; return this; }
		public Spec bulb(float radius, float mult) { this.bulbRadius = radius; this.bulbMult = mult; return this; }
		public Spec vignette(float v) { this.vignette = v; return this; }
		public Spec length(float px) { this.lensLength = px; return this; }
		public Spec filter(float depthPx, float scale) { this.filterDepth = depthPx; this.filterScale = scale; return this; }
		public Spec bokeh(float v) { this.photoBokeh = v; return this; }
		public Spec distortion(float v) { this.photoDistortion = v; return this; }

		public Spec rangeBonus(float v) { this.rangeBonus = v; return this; }
		public Spec centerBonus(float radius, float mult) { this.centerRadiusBonus = radius; this.centerMultBonus = mult; return this; }
		public Spec cooldownMult(float v) { this.cooldownMult = v; return this; }
		public Spec flash(int dazzle, float power) { this.dazzleTicks = dazzle; this.flashPower = power; return this; }
		public Spec knockbackBonus(float v) { this.knockbackBonus = v; return this; }
		public Spec bulbMods(float rateMult, float radiusBonus) { this.bulbRateMult = rateMult; this.bulbRadiusBonus = radiusBonus; return this; }
		public Spec regen(float mult) { this.regenMult = mult; return this; }
		public Spec magnify(float mult) { this.aimMagnification = mult; return this; }
		public Spec afAssist() { this.afAssist = true; return this; }
		public Spec bulbPower(float v) { this.bulbMultBonus = v; return this; }
		public Spec mark() { this.markTargets = true; return this; }
		public Spec photoGain(float v) { this.photoGain = v; return this; }
		public Spec saturation(float v) { this.photoSaturation = v; return this; }
		public Spec infrared() { this.photoIR = true; return this; }
		public Spec fill(float v) { this.photoFill = v; return this; }
		public Spec topPlate() { this.topPlate = true; return this; }
		public Spec liveView() { this.liveView = true; return this; }
		public Spec lcdMount() { this.lcdMount = true; return this; }
		public Spec cageOnly() { this.cageOnly = true; return this; }
		public Spec tiltShift(float v) { this.photoTiltShift = v; return this; }
		public Spec anamorphic(float v) { this.photoAnamorphic = v; return this; }
		public Spec bloom(float v) { this.photoBloom = v; return this; }
		public Spec mono(float v) { this.photoMono = v; return this; }
		public Spec noFlash() { this.noFlash = true; return this; }
		public Spec monitorSize(float wMm, float hMm, float dMm) { this.monW = wMm; this.monH = hMm; this.monD = dMm; return this; }
		public Spec offset(float x, float y, float z) { this.offsetX = x; this.offsetY = y; this.offsetZ = z; return this; }
		public Spec pivot(float x, float y, float z) { this.pivotX = x; this.pivotY = y; this.pivotZ = z; return this; }
		public Spec scale(float s) { this.partScale = s; return this; }

		/** 파츠 모델 좌표 → 바디 모델 좌표 (오프셋 + pivot 기준 크기). */
		public float placeX(float x) { return this.pivotX + this.partScale * (x + this.offsetX - this.pivotX); }
		public float placeY(float y) { return this.pivotY + this.partScale * (y + this.offsetY - this.pivotY); }
		public float placeZ(float z) { return this.pivotZ + this.partScale * (z + this.offsetZ - this.pivotZ); }

		public boolean isZoom() {
			return this.focalMax > this.focalMin + 0.01f;
		}

		void describe(AttachmentSlot slot, List<Text> out) {
			if (slot == AttachmentSlot.LENS) {
				String focal = this.isZoom() ? fmt(this.focalMin) + "–" + fmt(this.focalMax) + "mm" : fmt(this.focalMin) + "mm";
				String ap = this.apertureWide == this.apertureTele ? "F" + fmt(this.apertureWide)
						: "F" + fmt(this.apertureWide) + "–" + fmt(this.apertureTele);
				out.add(Text.literal(focal + "  " + ap + "  (" + fmt((float) FrameMath.equivalent35(this.focalMin))
						+ (this.isZoom() ? "–" + fmt((float) FrameMath.equivalent35(this.focalMax)) : "") + "mm eq)").formatted(Formatting.GRAY));
				out.add(stat("range", (this.rangeMin == this.rangeMax ? fmt(this.rangeMin) : fmt(this.rangeMin) + "–" + fmt(this.rangeMax)) + "m"));
				out.add(stat("center", "×" + fmt(this.centerMult) + " / " + Math.round(this.centerRadius * 100) + "%"));
				out.add(stat("cooldown", String.format(Locale.ROOT, "%.2fs", this.cooldownTicks / 20f)));
				out.add(stat("bulb", fmt(this.bulbRadius) + "m ×" + fmt(this.bulbMult)));
				if (this.photoBokeh > 0) out.add(bonus("bokeh", Math.round(this.photoBokeh * 100) + "%"));
				if (this.photoDistortion > 0) out.add(bonus("distortion", "fisheye"));
				if (this.photoTiltShift > 0) out.add(bonus("tiltshift", Math.round(this.photoTiltShift * 100) + "%"));
				if (this.photoAnamorphic > 0) out.add(bonus("anamorphic", "2.39:1"));
				return;
			}
			if (this.rangeBonus != 0) out.add(bonus("range", "+" + fmt(this.rangeBonus) + "m"));
			if (this.centerRadiusBonus != 0) out.add(bonus("center_radius", "+" + Math.round(this.centerRadiusBonus * 100) + "%"));
			if (this.centerMultBonus != 0) out.add(bonus("center", "+" + fmt(this.centerMultBonus)));
			if (this.cooldownMult != 1f) out.add(bonus("cooldown", (this.cooldownMult < 1 ? "-" : "+") + Math.round(Math.abs(1 - this.cooldownMult) * 100) + "%"));
			if (this.dazzleTicks > 0) out.add(bonus("dazzle", String.format(Locale.ROOT, "%.1fs", this.dazzleTicks / 20f)));
			if (this.flashPower != 0) out.add(bonus("flash_power", "+" + fmt(this.flashPower)));
			if (this.knockbackBonus != 0) out.add(bonus("knockback", "+" + fmt(this.knockbackBonus)));
			if (this.bulbRateMult != 1f) out.add(bonus("bulb_rate", "×" + fmt(this.bulbRateMult)));
			if (this.bulbRadiusBonus != 0) out.add(bonus("bulb_radius", "+" + fmt(this.bulbRadiusBonus) + "m"));
			if (this.regenMult != 1f) out.add(bonus("regen", "×" + fmt(this.regenMult)));
			if (this.aimMagnification != 1f) out.add(bonus("magnify", "×" + fmt(this.aimMagnification)));
			if (this.afAssist) out.add(Text.translatable("tooltip.shutter_rig.af_assist").formatted(Formatting.GRAY));
			if (this.bulbMultBonus != 0) out.add(bonus("bulb_power", "+" + Math.round(this.bulbMultBonus * 100) + "%"));
			if (this.markTargets) out.add(Text.translatable("tooltip.shutter_rig.mark").formatted(Formatting.GRAY));
			if (this.photoGain != 1f) out.add(bonus("photo_gain", String.format(Locale.ROOT, "%+.1fEV", Math.log(this.photoGain) / Math.log(2))));
			if (this.photoSaturation != 0) out.add(bonus("saturation", "+" + Math.round(this.photoSaturation * 100) + "%"));
			if (this.photoIR) out.add(Text.translatable("tooltip.shutter_rig.infrared").formatted(Formatting.GRAY));
			if (this.photoFill > 0) out.add(bonus("fill", Math.round(this.photoFill * 100) + "%"));
			if (this.photoBloom > 0) out.add(bonus("bloom", Math.round(this.photoBloom * 100) + "%"));
			if (this.photoMono > 0) out.add(bonus("mono", "B&W"));
			if (this.noFlash) out.add(Text.translatable("tooltip.shutter_rig.not_flash").formatted(Formatting.GRAY));
			if (this.topPlate) out.add(Text.translatable("tooltip.shutter_rig.top_plate").formatted(Formatting.GRAY));
			if (this.liveView) {
				out.add(Text.translatable("tooltip.shutter_rig.live_view").formatted(Formatting.GRAY));
				out.add(Text.translatable("tooltip.shutter_rig.monitor_req").formatted(Formatting.DARK_GRAY));
			}
		}

		private static Text stat(String key, String value) {
			MutableText t = Text.translatable("stat.shutter_rig." + key).formatted(Formatting.DARK_GRAY);
			return t.append(Text.literal("  " + value).formatted(Formatting.GRAY));
		}

		private static Text bonus(String key, String value) {
			MutableText t = Text.translatable("stat.shutter_rig." + key).formatted(Formatting.DARK_GRAY);
			return t.append(Text.literal("  " + value).formatted(Formatting.GOLD));
		}
	}
}
