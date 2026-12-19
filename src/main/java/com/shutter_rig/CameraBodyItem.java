package com.shutter_rig;

import java.util.List;
import java.util.Locale;

import org.jetbrains.annotations.Nullable;

import net.fabricmc.fabric.api.item.v1.FabricItem;
import net.minecraft.block.BlockState;
import net.minecraft.client.item.TooltipContext;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.UseAction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/**
 * 베이스 바디 (α6400 실루엣 미러리스). 내구도 없음 · 불에 타지 않음 · EPIC.
 *
 * <ul>
 *   <li>좌클릭 / R : 프레임 촬영 (클라이언트 믹스인이 가로채 shutter_capture 패킷 전송)</li>
 *   <li>우클릭 홀드 : 뷰파인더 줌 & 프레임 가이드 (3인칭 자세는 playerAnimator 레이어)</li>
 *   <li>Shift + 우클릭 홀드 → 떼기 : 벌브 장노출 (서버에서 바로 처리)</li>
 * </ul>
 */
public class CameraBodyItem extends Item implements FabricItem {
	private final BodySpec body;

	public CameraBodyItem(Settings settings, BodySpec body) {
		super(settings);
		this.body = body;
	}

	public BodySpec getBody() {
		return this.body;
	}

	@Override
	public boolean isDamageable() {
		return false;
	}

	@Override
	public boolean canMine(BlockState state, World world, BlockPos pos, PlayerEntity miner) {
		return false;
	}

	@Override
	public UseAction getUseAction(ItemStack stack) {
		return UseAction.NONE;   // 팔 자세는 playerAnimator 레이어(CameraPoseAnimation)가 담당
	}

	@Override
	public int getMaxUseTime(ItemStack stack) {
		return 72000;
	}

	@Override
	public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
		ItemStack stack = user.getStackInHand(hand);
		if (hand != Hand.MAIN_HAND) {
			return TypedActionResult.pass(stack);
		}
		if (user.isSneaking() && !world.isClient && user instanceof ServerPlayerEntity player
				&& RigState.getMode(stack) == RigState.Mode.ATTACK) {
			ShutterCaptureHandler.beginBulb(player, RigState.BulbSource.USE);
		}
		user.setCurrentHand(hand);
		return TypedActionResult.consume(stack);
	}

	@Override
	public void onStoppedUsing(ItemStack stack, World world, LivingEntity user, int remainingUseTicks) {
		if (!world.isClient && user instanceof ServerPlayerEntity player) {
			ShutterCaptureHandler.onUseReleased(player);
		}
	}

	@Override
	public void inventoryTick(ItemStack stack, World world, Entity entity, int slot, boolean selected) {
		if (!world.isClient) {
			RigState.ensureInitialized(stack);
			RigState.ensureId(stack);
		}
	}

	@Override
	public void onCraft(ItemStack stack, World world, PlayerEntity player) {
		RigState.ensureInitialized(stack);
		RigState.ensureId(stack);
	}

	/** 셔터 카운트·부착물 교체로 NBT 가 바뀌어도 손에 든 모델이 다시 올라오는 애니메이션을 막습니다. */
	@Override
	public boolean allowNbtUpdateAnimation(PlayerEntity player, Hand hand, ItemStack oldStack, ItemStack newStack) {
		return false;
	}

	@Override
	public boolean allowContinuingBlockBreaking(PlayerEntity player, ItemStack oldStack, ItemStack newStack) {
		return true;
	}

	@Override
	public void appendTooltip(ItemStack stack, @Nullable World world, List<Text> tooltip, TooltipContext context) {
		RigState.Mode mode = RigState.getMode(stack);
		tooltip.add(Text.translatable("body.shutter_rig." + this.body.id + ".desc").formatted(Formatting.GRAY));
		tooltip.add(Text.translatable("tooltip.shutter_rig.body_stats",
				Text.translatable(this.body.sensorScale > 1.2f ? "tooltip.shutter_rig.sensor_ff" : "tooltip.shutter_rig.sensor_apsc"),
				String.format(Locale.ROOT, "%.2f", this.body.damageMult),
				String.format(Locale.ROOT, "%.2f", this.body.cooldownMult),
				Text.translatable(this.body.burst ? "tooltip.shutter_rig.burst_yes" : "tooltip.shutter_rig.burst_no"))
				.formatted(Formatting.DARK_AQUA));
		tooltip.add(Text.translatable("tooltip.shutter_rig.mode",
				Text.translatable("mode.shutter_rig." + mode.name().toLowerCase(Locale.ROOT))
						.formatted(mode == RigState.Mode.ATTACK ? Formatting.GOLD : Formatting.AQUA))
				.formatted(Formatting.GRAY));
		for (AttachmentSlot slot : AttachmentSlot.VALUES) {
			if (!this.body.slotEnabled(slot)) {
				continue;
			}
			ItemStack att = RigState.get(stack, slot);
			MutableText line = Text.literal(" ").append(slot.displayName().copy().formatted(Formatting.DARK_GRAY)).append(" ");
			if (att.isEmpty()) {
				line.append(Text.translatable("tooltip.shutter_rig.empty").formatted(Formatting.DARK_GRAY, Formatting.ITALIC));
			} else {
				line.append(att.getName().copy().formatted(Formatting.WHITE));
			}
			tooltip.add(line);
		}
		RigState.Stats s = RigState.stats(stack);
		if (s.hasLens) {
			tooltip.add(Text.translatable("tooltip.shutter_rig.summary",
					String.format(Locale.ROOT, "%.0f", s.rangeAt(s.focalMax)),
					String.format(Locale.ROOT, "%.1f", s.centerMult),
					String.format(Locale.ROOT, "%.2f", s.cooldownTicks / 20f)).formatted(Formatting.DARK_AQUA));
		}
		tooltip.add(Text.translatable("tooltip.shutter_rig.shutter_count", RigState.getShutterCount(stack)).formatted(Formatting.DARK_GRAY));
		tooltip.add(Text.translatable("tooltip.shutter_rig.controls").formatted(Formatting.DARK_GRAY));
	}
}
