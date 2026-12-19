package com.shutter_rig;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

/**
 * 서버 측 프레임 촬영 판정 / 벌브 장노출 / 부착물 교체 / 모드 전환.
 *
 * <p>투사체·레이저 없이 "프레임 안에 찍혔는가" 만으로 판정합니다. 경험치 소모·내구도 패널티 없음.
 * 모든 입력은 서버에서 다시 검증합니다(손에 든 카메라, 렌즈 유무, 쿨다운, 초점거리 범위, 시야 차단).
 */
public final class ShutterCaptureHandler {
	private static final Map<UUID, RigState.Runtime> RUNTIME = new HashMap<>();

	public static final int PHOTO_COOLDOWN = 8;
	public static final int BULB_COOLDOWN = 30;
	public static final int BULB_MAX_TICKS = 200;
	public static final float BULB_MIN_CHARGE = 12.0f;
	public static final float EXPOSURE_REGEN = 0.42f;
	public static final int MAX_TARGETS = 12;
	public static final int MAX_BULB_TARGETS = 24;

	private ShutterCaptureHandler() {
	}

	public static void init() {
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			int now = server.getTicks();
			for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
				tickPlayer(player, now);
			}
		});
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			RUNTIME.remove(handler.player.getUuid());
			com.shutter_rig.photo.PhotoStore.forget(handler.player);
		});
	}

	public static RigState.Runtime runtime(ServerPlayerEntity player) {
		return RUNTIME.computeIfAbsent(player.getUuid(), u -> new RigState.Runtime());
	}

	public static ItemStack heldCamera(PlayerEntity player) {
		ItemStack stack = player.getMainHandStack();
		return stack.getItem() instanceof CameraBodyItem ? stack : ItemStack.EMPTY;
	}

	private static int now(ServerPlayerEntity player) {
		return player.getServer() == null ? 0 : player.getServer().getTicks();
	}

	private static boolean isAiming(ServerPlayerEntity player) {
		return player.isUsingItem() && player.getActiveItem().getItem() instanceof CameraBodyItem && !player.isSneaking();
	}

	// ------------------------------------------------------------------------------------------
	// tick: 노출 회복, 벌브 충전, 상태 동기화

	private static void tickPlayer(ServerPlayerEntity player, int now) {
		RigState.Runtime rt = runtime(player);
		ItemStack camera = heldCamera(player);
		RigState.Stats stats = camera.isEmpty() ? null : RigState.stats(camera);

		if (rt.bulbActive) {
			if (camera.isEmpty() || stats == null || !stats.hasLens || RigState.getMode(camera) != RigState.Mode.ATTACK) {
				cancelBulb(player, rt, now);
			} else {
				float cap = Math.min(100.0f, rt.exposure);
				rt.bulbCharge = Math.min(cap, rt.bulbCharge + 1.7f * stats.bulbRateMult);
				if (now - rt.bulbStart >= BULB_MAX_TICKS) {
					releaseBulb(player, rt.bulbSource);
				}
			}
		} else {
			float regen = EXPOSURE_REGEN * (stats == null ? 1.0f : stats.regenMult);
			rt.exposure = Math.min(100.0f, rt.exposure + regen);
		}

		boolean holding = !camera.isEmpty();
		if (holding || rt.wasHolding) {
			// 남은 쿨다운 대신 종료 시각을 해시에 넣어, 쿨다운 동안 매 틱 패킷이 나가지 않게 함
			int hash = (Math.round(rt.exposure) * 31 + rt.cooldownUntil) * 31 + (rt.bulbActive ? Math.round(rt.bulbCharge) + 1 : 0);
			if (hash != rt.lastSyncHash || ++rt.syncTimer >= 20) {
				rt.lastSyncHash = hash;
				rt.syncTimer = 0;
				ModPackets.sendSyncState(player, rt, now);
			}
		}
		rt.wasHolding = holding;
	}

	// ------------------------------------------------------------------------------------------
	// 프레임 촬영

	private record Target(LivingEntity entity, FrameMath.Projection projection, Vec3d point) {
	}

	public static void capture(ServerPlayerEntity player, RigState.Mode requested, float focal) {
		ItemStack camera = heldCamera(player);
		if (camera.isEmpty() || player.isSpectator()) {
			return;
		}
		RigState.Stats stats = RigState.stats(camera);
		if (!stats.hasLens) {
			player.sendMessage(Text.translatable("message.shutter_rig.no_lens").formatted(Formatting.RED), true);
			return;
		}
		RigState.Runtime rt = runtime(player);
		int now = now(player);
		if (now < rt.cooldownUntil || rt.bulbActive) {
			return;
		}
		ServerWorld world = (ServerWorld) player.getWorld();
		RigState.Mode mode = RigState.getMode(camera);
		if (mode == RigState.Mode.PHOTO) {
			ItemStack card = RigState.get(camera, AttachmentSlot.CARD);
			if (card.isEmpty() || SdCardItem.free(card) <= 0) {
				player.sendMessage(Text.translatable(card.isEmpty() ? "message.shutter_rig.no_card" : "message.shutter_rig.card_full")
						.formatted(Formatting.RED), true);
				return;
			}
		}
		float f = stats.clampFocal(focal);
		boolean aiming = isAiming(player);
		Vec3d eye = player.getEyePos();
		RigState.incrementShutter(camera);

		// 촬영자 본인은 클라이언트에서 즉시 재생하므로 제외하고 주변에 셔터음
		world.playSound(player, eye.x, eye.y, eye.z, ModSounds.shutterFor(RigState.body(camera)), SoundCategory.PLAYERS, 0.9f,
				0.95f + world.random.nextFloat() * 0.1f);

		ModPackets.CaptureFx fx = new ModPackets.CaptureFx();
		fx.shooterId = player.getId();
		fx.origin = eye;
		fx.flags = (stats.hasFlash ? ModPackets.CaptureFx.FLAG_FLASH : 0);

		if (mode == RigState.Mode.PHOTO) {
			com.shutter_rig.photo.PhotoStore.grantTicket(player);
			fx.flags |= ModPackets.CaptureFx.FLAG_PHOTO;
			startCooldown(rt, now, PHOTO_COOLDOWN);
			if (stats.hasFlash) {
				flashPop(world, player, eye);
			}
			ModPackets.broadcastCaptureFx(player, fx);
			ModPackets.sendSyncState(player, rt, now);
			return;
		}

		// --- 공격 모드: 프레임 판정 ---------------------------------------------------------
		// 루페 등 조준 확대 배율은 디지털 텔레컨버터처럼 판정 화각도 좁힙니다 (HUD·사진과 일치)
		double halfTan = FrameMath.halfTanV(stats.frameFocal(f) * (aiming ? stats.aimMagnification : 1.0f));
		double range = stats.rangeAt(f);
		double centerR = stats.centerRadius(aiming);
		FrameMath.Basis basis = FrameMath.Basis.of(player.getPitch(), player.getYaw());
		List<Target> targets = new ArrayList<>();
		Box search = new Box(eye, eye).expand(range + 2.0);
		for (Entity e : world.getOtherEntities(player, search, e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator())) {
			LivingEntity living = (LivingEntity) e;
			if (isFriendly(player, living)) {
				continue;
			}
			Vec3d point = living.getBoundingBox().getCenter();
			FrameMath.Projection pr = FrameMath.project(eye, basis, point, halfTan);
			if (!pr.inFrame()) {
				point = living.getEyePos();
				pr = FrameMath.project(eye, basis, point, halfTan);
				if (!pr.inFrame()) {
					continue;
				}
			}
			if (pr.depth() > range || pr.depth() < 0.25) {
				continue;
			}
			if (!hasLineOfSight(player, eye, point)) {
				continue;
			}
			targets.add(new Target(living, pr, point));
		}
		targets.sort(Comparator.comparingDouble(t -> t.projection().radial()));
		if (targets.size() > MAX_TARGETS) {
			targets = targets.subList(0, MAX_TARGETS);
		}

		DamageSource source = player.getDamageSources().playerAttack(player);
		int centerHits = 0;
		for (Target t : targets) {
			LivingEntity target = t.entity();
			boolean center = t.projection().radial() <= centerR;
			if (center) {
				centerHits++;
				applyCenterFocus(world, player, target, stats, aiming, source);
			} else {
				applyPeripheral(player, target, stats, source);
			}
			float size = Math.max(target.getWidth(), target.getHeight()) * (center ? 0.75f : 0.55f);
			Vec3d c = target.getBoundingBox().getCenter();
			fx.hits.add(new ModPackets.CaptureFx.Hit(target.getId(), center, (float) c.x, (float) c.y, (float) c.z, size));
		}

		int cooldown = stats.cooldownTicks;
		startCooldown(rt, now, cooldown);
		if (stats.hasFlash) {
			flashPop(world, player, eye);
		}
		if (centerHits > 0) {
			world.playSound(null, eye.x, eye.y, eye.z, ModSounds.SHUTTER_FOCUS_BEEP, SoundCategory.PLAYERS, 0.5f, 1.25f);
		}
		ModPackets.broadcastCaptureFx(player, fx);
		ModPackets.sendSyncState(player, rt, now);
	}

	private static void applyCenterFocus(ServerWorld world, ServerPlayerEntity player, LivingEntity target, RigState.Stats stats,
			boolean aiming, DamageSource source) {
		target.damage(source, stats.centerDamage(aiming));
		if (!target.isAlive()) {
			return;
		}
		int stun = stats.stunTicks;
		target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, stun, 4, false, true, true), player);
		target.addStatusEffect(new StatusEffectInstance(StatusEffects.MINING_FATIGUE, stun, 2, false, false, true), player);
		target.addStatusEffect(new StatusEffectInstance(StatusEffects.WEAKNESS, stun, 0, false, false, true), player);
		target.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, stats.markTargets ? 120 : 60, 0, false, false, false), player);
		Vec3d v = target.getVelocity();
		target.setVelocity(0.0, Math.min(0.0, v.y), 0.0);
		target.velocityModified = true;
		if (target instanceof MobEntity mob) {
			mob.getNavigation().stop();
		}
		Vec3d c = target.getBoundingBox().getCenter();
		world.spawnParticles(ParticleTypes.CRIT, c.x, c.y, c.z, 14, target.getWidth() * 0.4, target.getHeight() * 0.3,
				target.getWidth() * 0.4, 0.2);
	}

	private static void applyPeripheral(ServerPlayerEntity player, LivingEntity target, RigState.Stats stats, DamageSource source) {
		target.damage(source, stats.peripheralDamageTotal());
		if (!target.isAlive()) {
			return;
		}
		if (stats.markTargets) {
			target.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, 120, 0, false, false, false), player);
		}
		if (stats.hasFlash && stats.dazzleTicks > 0) {
			target.addStatusEffect(new StatusEffectInstance(StatusEffects.BLINDNESS, stats.dazzleTicks, 0, false, false, true), player);
			if (!(target instanceof PlayerEntity)) {
				target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, stats.dazzleTicks / 2, 1, false, false, true), player);
			}
		}
		Vec3d away = target.getPos().subtract(player.getPos());
		if (away.horizontalLengthSquared() > 1.0E-4) {
			target.takeKnockback(stats.knockback, -away.x, -away.z);
			target.velocityModified = true;
		}
	}

	private static void flashPop(ServerWorld world, ServerPlayerEntity player, Vec3d eye) {
		Vec3d fwd = player.getRotationVec(1.0f);
		Vec3d p = eye.add(fwd.multiply(0.6)).add(0.0, 0.35, 0.0);
		world.spawnParticles(ParticleTypes.FLASH, p.x, p.y, p.z, 1, 0.0, 0.0, 0.0, 0.0);
		// 리사이클(재충전) 콘덴서 소리를 낮게 깔아 줌
		world.playSound(null, eye.x, eye.y, eye.z, ModSounds.FLASH_CAPACITOR_WHINE, SoundCategory.PLAYERS, 0.22f, 1.35f);
	}

	private static void startCooldown(RigState.Runtime rt, int now, int ticks) {
		rt.cooldownUntil = now + ticks;
		rt.cooldownTotal = Math.max(1, ticks);
	}

	private static boolean isFriendly(ServerPlayerEntity player, LivingEntity target) {
		if (target == player || target.isTeammate(player) || player.hasPassenger(target) || target.hasPassenger(player)) {
			return true;
		}
		if (target instanceof TameableEntity tame && tame.isTamed() && player.getUuid().equals(tame.getOwnerUuid())) {
			return true;
		}
		return target instanceof PlayerEntity other && !player.shouldDamagePlayer(other);
	}

	private static boolean hasLineOfSight(ServerPlayerEntity player, Vec3d from, Vec3d to) {
		HitResult hit = player.getWorld().raycast(new RaycastContext(from, to, RaycastContext.ShapeType.COLLIDER,
				RaycastContext.FluidHandling.NONE, player));
		return hit.getType() == HitResult.Type.MISS;
	}

	// ------------------------------------------------------------------------------------------
	// 벌브 장노출

	public static boolean beginBulb(ServerPlayerEntity player, RigState.BulbSource source) {
		ItemStack camera = heldCamera(player);
		if (camera.isEmpty() || RigState.getMode(camera) != RigState.Mode.ATTACK) {
			return false;
		}
		RigState.Stats stats = RigState.stats(camera);
		RigState.Runtime rt = runtime(player);
		int now = now(player);
		if (!stats.hasLens) {
			player.sendMessage(Text.translatable("message.shutter_rig.no_lens").formatted(Formatting.RED), true);
			return false;
		}
		if (rt.bulbActive || now < rt.cooldownUntil) {
			return false;
		}
		if (rt.exposure < BULB_MIN_CHARGE) {
			player.sendMessage(Text.translatable("message.shutter_rig.low_exposure").formatted(Formatting.YELLOW), true);
			return false;
		}
		rt.bulbActive = true;
		rt.bulbCharge = 0.0f;
		rt.bulbStart = now;
		rt.bulbSource = source;
		Vec3d eye = player.getEyePos();
		player.getWorld().playSound(null, eye.x, eye.y, eye.z,
				stats.hasFlash ? ModSounds.FLASH_CAPACITOR_WHINE : ModSounds.SHUTTER_FOCUS_BEEP, SoundCategory.PLAYERS,
				stats.hasFlash ? 0.7f : 0.5f, 1.0f);
		ModPackets.sendSyncState(player, rt, now);
		return true;
	}

	/** 우클릭(사용)을 놓았을 때: 사용으로 시작한 벌브만 방출합니다. */
	public static void onUseReleased(ServerPlayerEntity player) {
		RigState.Runtime rt = runtime(player);
		if (rt.bulbActive && rt.bulbSource == RigState.BulbSource.USE) {
			releaseBulb(player, RigState.BulbSource.USE);
		}
	}

	public static void releaseBulb(ServerPlayerEntity player, RigState.BulbSource source) {
		RigState.Runtime rt = runtime(player);
		if (!rt.bulbActive || (source != null && rt.bulbSource != null && rt.bulbSource != source)) {
			return;
		}
		int now = now(player);
		ItemStack camera = heldCamera(player);
		if (camera.isEmpty()) {
			cancelBulb(player, rt, now);
			return;
		}
		float charge = rt.bulbCharge;
		rt.bulbActive = false;
		rt.bulbSource = null;
		if (charge < BULB_MIN_CHARGE) {
			// 노출 부족: 게이지는 쓰지 않고 짧게 취소
			rt.bulbCharge = 0.0f;
			player.sendMessage(Text.translatable("message.shutter_rig.bulb_fizzle").formatted(Formatting.GRAY), true);
			ModPackets.sendSyncState(player, rt, now);
			return;
		}
		RigState.Stats stats = RigState.stats(camera);
		ServerWorld world = (ServerWorld) player.getWorld();
		float c = charge / 100.0f;
		rt.exposure = Math.max(0.0f, rt.exposure - charge);
		rt.bulbCharge = 0.0f;
		startCooldown(rt, now, BULB_COOLDOWN);
		RigState.incrementShutter(camera);

		Vec3d eye = player.getEyePos();
		Vec3d fwd = player.getRotationVec(1.0f);
		double radius = stats.bulbRadiusAt(c);
		DamageSource src = player.getDamageSources().playerAttack(player);
		ModPackets.CaptureFx fx = new ModPackets.CaptureFx();
		fx.shooterId = player.getId();
		fx.origin = eye;
		fx.radius = (float) radius;
		fx.flags = ModPackets.CaptureFx.FLAG_BULB | (stats.hasFlash ? ModPackets.CaptureFx.FLAG_FLASH : 0);

		List<LivingEntity> victims = new ArrayList<>();
		for (Entity e : world.getOtherEntities(player, new Box(eye, eye).expand(radius),
				e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator())) {
			LivingEntity living = (LivingEntity) e;
			Vec3d point = living.getBoundingBox().getCenter();
			Vec3d rel = point.subtract(eye);
			double dist = rel.length();
			if (dist > radius || isFriendly(player, living)) {
				continue;
			}
			if (dist > 1.5 && rel.normalize().dotProduct(fwd) < -0.1) {
				continue;   // 뒤쪽은 제외 (앞쪽 반구 + 옆)
			}
			if (!hasLineOfSight(player, eye, point)) {
				continue;
			}
			victims.add(living);
		}
		victims.sort(Comparator.comparingDouble(v -> v.squaredDistanceTo(eye)));
		if (victims.size() > MAX_BULB_TARGETS) {
			victims = victims.subList(0, MAX_BULB_TARGETS);
		}
		float dmg = stats.bulbDamage(c);
		int effectTicks = 40 + Math.round(40 * c);
		for (LivingEntity v : victims) {
			double falloff = 1.0 - 0.4 * MathHelper.clamp(v.getPos().distanceTo(eye) / radius, 0.0, 1.0);
			v.damage(src, (float) (dmg * falloff));
			if (v.isAlive()) {
				v.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, 100, 0, false, false, false), player);
				v.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, effectTicks, 1, false, true, true), player);
				if (stats.hasFlash) {
					v.addStatusEffect(new StatusEffectInstance(StatusEffects.BLINDNESS, effectTicks, 0, false, false, true), player);
				}
				Vec3d away = v.getPos().subtract(player.getPos());
				if (away.horizontalLengthSquared() > 1.0E-4) {
					v.takeKnockback(0.5 + 0.9 * c + stats.knockback * 0.5, -away.x, -away.z);
					v.velocityModified = true;
				}
			}
			Vec3d cc = v.getBoundingBox().getCenter();
			fx.hits.add(new ModPackets.CaptureFx.Hit(v.getId(), true, (float) cc.x, (float) cc.y, (float) cc.z,
					Math.max(v.getWidth(), v.getHeight()) * 0.7f));
		}

		world.playSound(null, eye.x, eye.y, eye.z, ModSounds.BULB_EXPOSURE_BURST, SoundCategory.PLAYERS, 1.0f + c * 0.4f, 1.0f);
		world.spawnParticles(ParticleTypes.FLASH, eye.x + fwd.x, eye.y + fwd.y, eye.z + fwd.z, 1, 0, 0, 0, 0);
		int ring = 24 + Math.round(24 * c);
		for (int i = 0; i < ring; i++) {
			double a = (Math.PI * 2 * i) / ring;
			world.spawnParticles(ParticleTypes.END_ROD, eye.x + Math.cos(a) * radius * 0.6, eye.y - 0.6,
					eye.z + Math.sin(a) * radius * 0.6, 1, 0.0, 0.05, 0.0, 0.02);
		}
		ModPackets.broadcastCaptureFx(player, fx);
		ModPackets.sendSyncState(player, rt, now);
	}

	private static void cancelBulb(ServerPlayerEntity player, RigState.Runtime rt, int now) {
		rt.bulbActive = false;
		rt.bulbCharge = 0.0f;
		rt.bulbSource = null;
		ModPackets.sendSyncState(player, rt, now);
	}

	// ------------------------------------------------------------------------------------------
	// 부착물 교체 / 모드 전환

	/**
	 * @param invSlot 플레이어 인벤토리 칸 번호 (0~35 = 메인, 40 = 왼손). -1 이면 해제.
	 */
	public static void equip(ServerPlayerEntity player, AttachmentSlot slot, int invSlot) {
		if (slot == null) {
			return;
		}
		ItemStack camera = heldCamera(player);
		if (camera.isEmpty()) {
			return;
		}
		RigState.Runtime rt = runtime(player);
		if (rt.bulbActive) {
			return;
		}
		PlayerInventory inv = player.getInventory();
		ItemStack old = RigState.get(camera, slot);
		if (invSlot < 0) {
			if (old.isEmpty()) {
				return;
			}
			RigState.set(camera, slot, ItemStack.EMPTY);
			inv.offerOrDrop(old);
		} else if (invSlot >= com.shutter_rig.bag.CameraBag.EQUIP_BASE) {
			// 메고 있는 카메라 가방에서 바로 교체: 빼낸 부품은 가방의 맞는 칸으로 (자리가 없으면 인벤토리)
			int bagInv = com.shutter_rig.bag.CameraBag.findBag(player);
			int bs = invSlot - com.shutter_rig.bag.CameraBag.EQUIP_BASE;
			if (bagInv < 0 || bs >= com.shutter_rig.bag.CameraBag.SIZE) {
				return;
			}
			ItemStack bag = inv.getStack(bagInv);
			net.minecraft.util.collection.DefaultedList<ItemStack> items = com.shutter_rig.bag.CameraBag.read(bag);
			ItemStack src = items.get(bs);
			if (!(src.getItem() instanceof AttachmentItem att) || att.getSlot() != slot) {
				return;
			}
			String reject = RigState.body(camera).rejectReason(slot, att.getSpec());
			if (reject != null) {
				player.sendMessage(Text.translatable(reject).formatted(Formatting.RED), true);
				return;
			}
			if (slot == AttachmentSlot.MONITOR && !RigState.hasTopPlate(camera)) {
				player.sendMessage(Text.translatable("message.shutter_rig.need_top_plate").formatted(Formatting.RED), true);
				return;
			}
			ItemStack incoming = src.split(1);
			items.set(bs, src.isEmpty() ? ItemStack.EMPTY : src);
			RigState.set(camera, slot, incoming);
			if (!old.isEmpty() && !com.shutter_rig.bag.CameraBag.store(items, old)) {
				inv.offerOrDrop(old);
			}
			com.shutter_rig.bag.CameraBag.write(bag, items);
		} else {
			boolean validSlot = (invSlot < PlayerInventory.MAIN_SIZE || invSlot == PlayerInventory.OFF_HAND_SLOT)
					&& invSlot != inv.selectedSlot;
			if (!validSlot || invSlot >= inv.size()) {
				return;
			}
			ItemStack src = inv.getStack(invSlot);
			if (!(src.getItem() instanceof AttachmentItem att) || att.getSlot() != slot) {
				return;
			}
			String reject = RigState.body(camera).rejectReason(slot, att.getSpec());
			if (reject != null) {
				player.sendMessage(Text.translatable(reject).formatted(Formatting.RED), true);
				return;
			}
			if (slot == AttachmentSlot.MONITOR && !RigState.hasTopPlate(camera)) {
				player.sendMessage(Text.translatable("message.shutter_rig.need_top_plate").formatted(Formatting.RED), true);
				return;
			}
			ItemStack incoming = src.split(1);
			RigState.set(camera, slot, incoming);
			if (!old.isEmpty()) {
				inv.offerOrDrop(old);
			}
		}
		resolveConflicts(player, camera, slot);
		inv.markDirty();
		Vec3d eye = player.getEyePos();
		player.getWorld().playSound(null, eye.x, eye.y, eye.z, ModSounds.ATTACHMENT_SNAP, SoundCategory.PLAYERS, 0.8f,
				slot == AttachmentSlot.LENS ? 0.9f : 1.1f);
		ModPackets.sendSyncState(player, rt, now(player));
	}

	/**
	 * 모니터는 핫슈 위 공간을 차지하므로 플래시와 함께 쓸 수 없고, 탑 플레이트가 없는 그립으로 바꾸면 내려옵니다.
	 * 방금 바꾼 슬롯이 우선이며, 밀려난 부품은 인벤토리로 돌려줍니다.
	 */
	private static void resolveConflicts(ServerPlayerEntity player, ItemStack camera, AttachmentSlot changed) {
		AttachmentSlot evict = null;
		String msg = null;
		if (changed == AttachmentSlot.MONITOR && !RigState.get(camera, AttachmentSlot.MONITOR).isEmpty()
				&& !RigState.get(camera, AttachmentSlot.FLASH).isEmpty()) {
			evict = AttachmentSlot.FLASH;
			msg = "message.shutter_rig.flash_removed";
		} else if (changed == AttachmentSlot.FLASH && !RigState.get(camera, AttachmentSlot.FLASH).isEmpty()
				&& !RigState.get(camera, AttachmentSlot.MONITOR).isEmpty()) {
			evict = AttachmentSlot.MONITOR;
			msg = "message.shutter_rig.monitor_removed_flash";
		} else if (changed == AttachmentSlot.GRIP && !RigState.hasTopPlate(camera)
				&& !RigState.get(camera, AttachmentSlot.MONITOR).isEmpty()) {
			evict = AttachmentSlot.MONITOR;
			msg = "message.shutter_rig.monitor_removed_grip";
		}
		if (evict == null) {
			return;
		}
		ItemStack out = RigState.get(camera, evict);
		RigState.set(camera, evict, ItemStack.EMPTY);
		player.getInventory().offerOrDrop(out);
		player.sendMessage(Text.translatable(msg).formatted(Formatting.YELLOW), true);
	}

	public static void toggleMode(ServerPlayerEntity player) {
		ItemStack camera = heldCamera(player);
		if (camera.isEmpty()) {
			return;
		}
		RigState.Runtime rt = runtime(player);
		if (rt.bulbActive) {
			cancelBulb(player, rt, now(player));
		}
		RigState.Mode next = RigState.getMode(camera).next();
		RigState.setMode(camera, next);
		player.playSound(ModSounds.SHUTTER_FOCUS_BEEP, SoundCategory.PLAYERS, 0.6f, next == RigState.Mode.PHOTO ? 1.2f : 0.9f);
		player.sendMessage(Text.translatable("message.shutter_rig.mode",
				Text.translatable("mode.shutter_rig." + (next == RigState.Mode.PHOTO ? "photo" : "attack"))
						.formatted(next == RigState.Mode.PHOTO ? Formatting.AQUA : Formatting.GOLD)), true);
	}
}
