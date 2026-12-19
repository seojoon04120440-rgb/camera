package com.shutter_rig;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.util.math.MathHelper;

/**
 * 카메라 바디의 모듈 상태 (아이템 NBT 직렬화) + 조합 성능 계산 + 서버 런타임 상태.
 *
 * <pre>
 * camera_body NBT
 * └─ ShutterRig (compound)
 *    ├─ lens / flash / grip / viewfinder : 장착된 부착물 ItemStack NBT (없으면 키 없음)
 *    ├─ Mode    : byte  0 = 공격, 1 = 사진
 *    ├─ Shutter : int   셔터 카운트 (실제 카메라처럼 누적)
 *    └─ Init    : bool  기본 렌즈 장착 완료 여부
 * </pre>
 */
public final class RigState {
	public static final String ROOT = "ShutterRig";
	private static final String MODE = "Mode";
	private static final String SHUTTER = "Shutter";
	private static final String INIT = "Init";

	private RigState() {
	}

	public enum Mode {
		ATTACK, PHOTO;

		public Mode next() {
			return this == ATTACK ? PHOTO : ATTACK;
		}

		public static Mode byId(int id) {
			return id == 1 ? PHOTO : ATTACK;
		}
	}

	// ------------------------------------------------------------------------------------------
	// NBT

	@Nullable
	/** 카메라마다 줌 위치를 따로 기억하기 위한 고유 id (서버가 처음 인벤토리에 들어올 때 붙임). */
	public static void ensureId(ItemStack camera) {
		if (camera.isEmpty()) {
			return;
		}
		NbtCompound r = rootOrCreate(camera);
		if (!r.containsUuid("Id")) {
			r.putUuid("Id", UUID.randomUUID());
		}
	}

	@Nullable
	public static UUID cameraId(ItemStack camera) {
		NbtCompound r = root(camera);
		return r != null && r.containsUuid("Id") ? r.getUuid("Id") : null;
	}

	/** 저장된 초점거리 (그 렌즈일 때만). 없으면 NaN. */
	public static float savedFocal(ItemStack camera, Item lens) {
		NbtCompound r = root(camera);
		if (r == null || lens == null || !r.contains("Focal", NbtElement.FLOAT_TYPE)
				|| !Registries.ITEM.getId(lens).toString().equals(r.getString("FocalLens"))) {
			return Float.NaN;
		}
		return r.getFloat("Focal");
	}

	public static void saveFocal(ItemStack camera, Item lens, float focal) {
		NbtCompound r = rootOrCreate(camera);
		r.putFloat("Focal", focal);
		r.putString("FocalLens", Registries.ITEM.getId(lens).toString());
	}

	public static NbtCompound root(ItemStack camera) {
		return camera.getSubNbt(ROOT);
	}

	public static NbtCompound rootOrCreate(ItemStack camera) {
		return camera.getOrCreateSubNbt(ROOT);
	}

	/** 처음 만들어진 카메라에 기본 렌즈(시그마 18-50)를 장착합니다. 한 번만 동작합니다. */
	public static void ensureInitialized(ItemStack camera) {
		if (camera.isEmpty()) {
			return;
		}
		NbtCompound root = root(camera);
		if (root != null && root.getBoolean(INIT)) {
			return;
		}
		root = rootOrCreate(camera);
		root.putBoolean(INIT, true);
		if (!root.contains(AttachmentSlot.LENS.key, NbtElement.COMPOUND_TYPE)) {
			root.put(AttachmentSlot.LENS.key, new ItemStack(ModItems.LENS_SIGMA_18_50).writeNbt(new NbtCompound()));
		}
		if (!root.contains(AttachmentSlot.CARD.key, NbtElement.COMPOUND_TYPE)) {
			root.put(AttachmentSlot.CARD.key, new ItemStack(ModItems.SD_CARD_16).writeNbt(new NbtCompound()));   // 새 카메라는 16GB 카드 포함
		}
	}

	public static ItemStack get(ItemStack camera, AttachmentSlot slot) {
		NbtCompound root = root(camera);
		if (root == null || !root.contains(slot.key, NbtElement.COMPOUND_TYPE)) {
			return ItemStack.EMPTY;
		}
		ItemStack stack = ItemStack.fromNbt(root.getCompound(slot.key));
		return stack.getItem() instanceof AttachmentItem ? stack : ItemStack.EMPTY;
	}

	public static void set(ItemStack camera, AttachmentSlot slot, ItemStack attachment) {
		NbtCompound root = rootOrCreate(camera);
		root.putBoolean(INIT, true);
		if (attachment.isEmpty()) {
			root.remove(slot.key);
		} else {
			ItemStack one = attachment.copyWithCount(1);
			root.put(slot.key, one.writeNbt(new NbtCompound()));
		}
	}

	/** 장착된 그립에 모니터용 탑 플레이트가 있는지. */
	public static boolean hasTopPlate(ItemStack camera) {
		if (body(camera).builtinTopPlate) {
			return true;
		}
		AttachmentItem grip = attachment(camera, AttachmentSlot.GRIP);
		return grip != null && grip.getSpec().topPlate;
	}

	@Nullable
	public static AttachmentItem attachment(ItemStack camera, AttachmentSlot slot) {
		ItemStack s = get(camera, slot);
		return s.isEmpty() ? null : (AttachmentItem) s.getItem();
	}

	public static Map<AttachmentSlot, ItemStack> all(ItemStack camera) {
		Map<AttachmentSlot, ItemStack> map = new EnumMap<>(AttachmentSlot.class);
		for (AttachmentSlot slot : AttachmentSlot.VALUES) {
			map.put(slot, get(camera, slot));
		}
		return map;
	}

	public static Mode getMode(ItemStack camera) {
		NbtCompound root = root(camera);
		return root == null ? Mode.ATTACK : Mode.byId(root.getByte(MODE));
	}

	public static void setMode(ItemStack camera, Mode mode) {
		rootOrCreate(camera).putByte(MODE, (byte) mode.ordinal());
	}

	public static int getShutterCount(ItemStack camera) {
		NbtCompound root = root(camera);
		return root == null ? 0 : root.getInt(SHUTTER);
	}

	public static void incrementShutter(ItemStack camera) {
		NbtCompound root = rootOrCreate(camera);
		root.putInt(SHUTTER, root.getInt(SHUTTER) + 1);
	}

	// ------------------------------------------------------------------------------------------
	// 조합 성능

	/** 카메라 아이템의 바디 사양 (카메라가 아니면 기본 바디). */
	public static BodySpec body(ItemStack camera) {
		return camera.getItem() instanceof CameraBodyItem b ? b.getBody() : ModItems.CAMERA_BODY.getBody();
	}

	public static Stats stats(ItemStack camera) {
		Stats s = new Stats();
		BodySpec body = body(camera);
		s.body = body;
		s.sensorScale = body.sensorScale;
		AttachmentItem lens = attachment(camera, AttachmentSlot.LENS);
		if (lens != null) {
			AttachmentItem.Spec l = lens.getSpec();
			s.lens = lens;
			s.hasLens = true;
			s.focalMin = l.focalMin;
			s.focalMax = l.focalMax;
			s.apertureWide = l.apertureWide;
			s.apertureTele = l.apertureTele;
			s.rangeMin = l.rangeMin;
			s.rangeMax = l.rangeMax;
			s.centerRadius = l.centerRadius;
			s.centerMult = l.centerMult;
			s.baseDamage = l.baseDamage;
			s.peripheralDamage = l.peripheralDamage;
			s.knockback = l.knockback;
			s.stunTicks = l.stunTicks;
			s.cooldownTicks = l.cooldownTicks;
			s.bulbRadius = l.bulbRadius;
			s.bulbMult = l.bulbMult;
			s.vignette = l.vignette;
			s.lensLength = l.lensLength;
			s.photoBokeh = l.photoBokeh;
			s.photoTiltShift = l.photoTiltShift;
			s.photoAnamorphic = l.photoAnamorphic;
			s.photoDistortion = l.photoDistortion;
		}
		float cooldownMult = 1.0f;
		for (AttachmentSlot slot : new AttachmentSlot[] {AttachmentSlot.FLASH, AttachmentSlot.GRIP, AttachmentSlot.VIEWFINDER,
				AttachmentSlot.FILTER, AttachmentSlot.MONITOR}) {
			AttachmentItem item = attachment(camera, slot);
			if (item == null) {
				continue;
			}
			AttachmentItem.Spec m = item.getSpec();
			switch (slot) {
				case FLASH -> s.hasFlash = !m.noFlash;
				case GRIP -> s.hasGrip = true;
				case VIEWFINDER -> s.hasFinder = true;
				case FILTER -> s.hasFilter = true;
				case MONITOR -> s.hasMonitor = true;
				default -> { }
			}
			s.rangeMin += m.rangeBonus;
			s.rangeMax += m.rangeBonus;
			s.centerRadius += m.centerRadiusBonus;
			s.centerMult += m.centerMultBonus;
			cooldownMult *= m.cooldownMult;
			s.dazzleTicks += m.dazzleTicks;
			s.flashPower += m.flashPower;
			s.knockback += m.knockbackBonus;
			s.bulbRateMult *= m.bulbRateMult;
			s.bulbRadius += m.bulbRadiusBonus;
			s.regenMult *= m.regenMult;
			s.aimMagnification *= m.aimMagnification;
			s.afAssist |= m.afAssist;
			s.bulbMult += m.bulbMultBonus;
			s.markTargets |= m.markTargets;
			s.photoGain *= m.photoGain;
			s.photoSaturation += m.photoSaturation;
			s.photoIR |= m.photoIR;
			s.photoBloom = Math.max(s.photoBloom, m.photoBloom);
			s.photoMono = Math.max(s.photoMono, m.photoMono);
			s.photoFill = Math.max(s.photoFill, m.photoFill);
		}
		s.cooldownTicks = Math.max(4, Math.round(s.cooldownTicks * cooldownMult * body.cooldownMult));
		s.baseDamage *= body.damageMult;
		s.peripheralDamage *= body.damageMult * body.peripheralMult;
		s.bulbRateMult *= body.bulbRateMult;
		s.bulbMult += body.bulbMultBonus;
		s.bulbRadius += body.bulbRadiusBonus;
		s.photoFilm = body.filmLook;
		s.centerRadius = MathHelper.clamp(s.centerRadius, 0.05f, 0.9f);
		return s;
	}

	/** 장착 조합으로 계산된 최종 성능. */
	public static final class Stats {
		public BodySpec body;
		/** 센서 크기 배율 (풀프레임 1.53). 화각 계산엔 frameFocal() 을 씁니다. */
		public float sensorScale = 1.0f;
		public float photoFilm;
		@Nullable
		public AttachmentItem lens;
		public boolean hasLens;
		public boolean hasFlash;
		public boolean hasGrip;
		public boolean hasFinder;
		public boolean hasFilter;
		public boolean hasMonitor;
		public boolean markTargets;
		public float photoBokeh;
		public float photoDistortion;
		public float photoGain = 1.0f;
		public float photoSaturation;
		public boolean photoIR;
		public float photoTiltShift;
		public float photoAnamorphic;
		public float photoBloom;
		public float photoMono;
		public float photoFill;
		public float focalMin = 18.0f;
		public float focalMax = 18.0f;
		public float apertureWide = 2.8f;
		public float apertureTele = 2.8f;
		public float rangeMin;
		public float rangeMax;
		public float centerRadius = 0.25f;
		public float centerMult = 1.0f;
		public float baseDamage;
		public float peripheralDamage;
		public float knockback;
		public int stunTicks;
		public int cooldownTicks = 20;
		public float bulbRadius;
		public float bulbMult = 1.0f;
		public float vignette;
		public float lensLength;
		public int dazzleTicks;
		public float flashPower;
		public float bulbRateMult = 1.0f;
		public float regenMult = 1.0f;
		public float aimMagnification = 1.0f;
		public boolean afAssist;

		public boolean isZoom() {
			return this.focalMax > this.focalMin + 0.01f;
		}

		public float clampFocal(float focal) {
			return MathHelper.clamp(focal, this.focalMin, this.focalMax);
		}

		private float zoomT(float focal) {
			return this.isZoom() ? MathHelper.clamp((focal - this.focalMin) / (this.focalMax - this.focalMin), 0.0f, 1.0f) : 1.0f;
		}

		/** 초점거리에 따른 사거리 (망원일수록 멀리). */
		public float rangeAt(float focal) {
			return MathHelper.lerp(this.zoomT(focal), this.rangeMin, this.rangeMax);
		}

		public float apertureAt(float focal) {
			return MathHelper.lerp(this.zoomT(focal), this.apertureWide, this.apertureTele);
		}

		/** 조준(우클릭 홀드) 중이면 중앙 초점 영역과 배율이 15% 커집니다. */
		public float centerRadius(boolean aiming) {
			return this.centerRadius * (aiming ? 1.15f : 1.0f);
		}

		/** 1.5.4 밸런스: 기본 렌즈 기준 좀비(20) 를 중앙 1방, 외곽 4방, 완충 벌브 1~2방. */
		public static final float CENTER_SCALE = 1.6f;
		public static final float PERIPHERAL_SCALE = 2.4f;
		public static final float BULB_SCALE = 1.5f;

		/** 화각 계산용 초점거리 (센서가 크면 같은 렌즈도 넓게 찍힘). */
		public float frameFocal(float focal) {
			return focal / this.sensorScale;
		}

		public float centerDamage(boolean aiming) {
			return this.baseDamage * this.centerMult * CENTER_SCALE * (aiming ? 1.15f : 1.0f);
		}

		public float peripheralDamageTotal() {
			return this.peripheralDamage * PERIPHERAL_SCALE + (this.hasFlash ? this.flashPower : 0.0f);
		}

		public float bulbDamage(float charge01) {
			return (3.0f + 9.0f * charge01) * this.bulbMult * BULB_SCALE;
		}

		public float bulbRadiusAt(float charge01) {
			return this.bulbRadius * (0.45f + 0.55f * charge01);
		}
	}

	// ------------------------------------------------------------------------------------------
	// 서버 런타임 (플레이어별, 저장하지 않음)

	public enum BulbSource { KEY, USE }

	public static final class Runtime {
		/** 노출 게이지 0~100. */
		public float exposure = 100.0f;
		public int cooldownUntil;
		public int cooldownTotal = 1;
		public boolean bulbActive;
		public float bulbCharge;
		public int bulbStart;
		@Nullable
		public BulbSource bulbSource;
		public int lastSyncHash = Integer.MIN_VALUE;
		public int syncTimer;
		public boolean wasHolding;
	}
}
