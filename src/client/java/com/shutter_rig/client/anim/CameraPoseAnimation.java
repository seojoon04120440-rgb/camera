package com.shutter_rig.client.anim;

import dev.kosmx.playerAnim.api.TransformType;
import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.core.util.Vec3f;
import net.minecraft.item.ItemStack;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.entity.EntityPose;
import net.minecraft.util.math.MathHelper;

import com.shutter_rig.CameraBodyItem;
import com.shutter_rig.RigState;
import com.shutter_rig.ModItems;
import com.shutter_rig.AttachmentSlot;
import com.shutter_rig.AttachmentItem;
import com.shutter_rig.client.ClientRigState;

/**
 * 카메라를 든 플레이어의 상체 자세 (playerAnimator 커스텀 레이어).
 *
 * <p>키프레임 파일 대신 {@link CameraPoses} 표(tools/gen_poses.py 가 양팔 IK 로 푼 값)를 섞어 씁니다.
 * <ul>
 *   <li>들고 있기: 양손으로 배 앞에, 렌즈는 약간 아래. 천천히 숨 고르기</li>
 *   <li>조준(우클릭): 오른쪽 눈에 EVF, 오른손 그립, 왼손 받침. 시선 피치·고개 돌림을 따라감</li>
 *   <li>벌브(Shift+우클릭 / G): 가슴 높이로 팔을 뻗어 시선 방향으로</li>
 *   <li>셔터: 짧은 반동</li>
 * </ul>
 * 몸통·양팔·손 아이템만 바꾸고 머리·다리는 바닐라 그대로 둡니다(걷기 다리, 고개 따라보기 유지).
 * 팔 위치는 "바닐라 값 + (자세 - 서 있는 기본 어깨)" 로 더해서, 웅크려도 어깨가 튀어 오르지 않습니다.
 */
public class CameraPoseAnimation implements IAnimation {
	private static final int N = CameraPoses.PARTS * 6;

	private final AbstractClientPlayerEntity player;
	private float hold, prevHold, aim, prevAim, bulb, prevBulb;
	private int age;
	private final float[] cur = new float[N];
	private float curWeight;
	private boolean sneaking;
	/** 잡는 방식 (부품 조합으로 결정) 과 바뀔 때의 전환. */
	private int style, lastStyle;
	private float styleT = 1.0f, prevStyleT = 1.0f;

	public CameraPoseAnimation(AbstractClientPlayerEntity player) {
		this.player = player;
	}

	// ------------------------------------------------------------------------------------------
	// 매 틱 (CameraAnimations.tick 이 활성 여부와 무관하게 호출)

	public void update() {
		this.prevHold = this.hold;
		this.prevAim = this.aim;
		this.prevBulb = this.bulb;
		boolean holding = this.player.getMainHandStack().getItem() instanceof CameraBodyItem && allowed();
		boolean using = holding && this.player.isUsingItem() && this.player.getActiveItem().getItem() instanceof CameraBodyItem;
		boolean local = this.player == MinecraftClient.getInstance().player;
		boolean bulbing = holding && ((using && this.player.isSneaking()) || (local && ClientRigState.bulbCharge >= 0.0f));
		boolean aiming = using && !bulbing;
		this.hold = approach(this.hold, holding ? 1.0f : 0.0f, 0.2f);
		this.aim = approach(this.aim, aiming ? 1.0f : 0.0f, 0.25f);
		this.bulb = approach(this.bulb, bulbing ? 1.0f : 0.0f, 0.2f);
		this.prevStyleT = this.styleT;
		if (holding) {
			int next = styleOf(this.player.getMainHandStack());
			if (next != this.style) {
				this.lastStyle = this.style;
				this.style = next;
				this.styleT = 0.0f;
				this.prevStyleT = 0.0f;
			}
		}
		this.styleT = approach(this.styleT, 1.0f, 0.18f);
		this.age++;
	}

	private boolean allowed() {
		EntityPose pose = this.player.getPose();
		return !this.player.isSpectator() && !this.player.isSleeping() && !this.player.isFallFlying()
				&& !this.player.isInSwimmingPose() && (pose == EntityPose.STANDING || pose == EntityPose.CROUCHING);
	}

	private static float approach(float v, float target, float step) {
		return v < target ? Math.min(target, v + step) : Math.max(target, v - step);
	}

	@Override
	public boolean isActive() {
		return this.hold > 0.0f || this.prevHold > 0.0f;
	}

	// ------------------------------------------------------------------------------------------
	// 렌더 직전: 이번 프레임 자세 계산

	@Override
	public void setupAnim(float tickDelta) {
		this.curWeight = smooth(MathHelper.lerp(tickDelta, this.prevHold, this.hold));
		if (this.curWeight <= 0.0f) {
			return;
		}
		this.sneaking = this.player.isInSneakingPose();
		float a = smooth(MathHelper.lerp(tickDelta, this.prevAim, this.aim));
		float b = smooth(MathHelper.lerp(tickDelta, this.prevBulb, this.bulb));
		float pitch = MathHelper.clamp(this.player.getPitch(tickDelta), -75.0f, 75.0f);
		float breath = 0.5f - 0.5f * MathHelper.cos((this.age + tickDelta) / 80.0f * MathHelper.TAU);

		pose(this.style, pitch, breath, a, b, this.cur);
		float st = smooth(MathHelper.lerp(tickDelta, this.prevStyleT, this.styleT));
		if (st < 1.0f && this.lastStyle != this.style) {
			float[] from = new float[N];
			pose(this.lastStyle, pitch, breath, a, b, from);
			for (int i = 0; i < N; i++) {
				this.cur[i] = lerpComponent(i, from[i], this.cur[i], st);
			}
		}

		// 셔터 반동: 양팔을 살짝 들어 올렸다가 내려놓음
		float k = CameraAnimations.recoil(this.player);
		if (k > 0.0f) {
			this.cur[CameraPoses.RIGHT_ARM * 6 + 3] -= 0.16f * k;
			this.cur[CameraPoses.LEFT_ARM * 6 + 3] -= 0.16f * k;
		}

		// 조준·벌브는 고개 돌림(머리-몸 yaw 차이)을 따라 상체 전체를 돌림
		float follow = Math.max(a, b);
		if (follow > 0.0f) {
			float headYaw = MathHelper.lerpAngleDegrees(tickDelta, this.player.prevHeadYaw, this.player.headYaw);
			float bodyYaw = MathHelper.lerpAngleDegrees(tickDelta, this.player.prevBodyYaw, this.player.bodyYaw);
			float rel = MathHelper.clamp(MathHelper.wrapDegrees(headYaw - bodyYaw), -60.0f, 60.0f) * follow;
			if (Math.abs(rel) > 0.01f) {
				double r = Math.toRadians(rel);
				turnAroundNeck(CameraPoses.TORSO, r);
				turnAroundNeck(CameraPoses.RIGHT_ARM, r);
				turnAroundNeck(CameraPoses.LEFT_ARM, r);
			}
		}
	}

	/** 그 잡는 방식의 이번 프레임 자세 (들기 → 조준 → 벌브 순으로 섞음). */
	private static void pose(int st, float pitch, float breath, float a, float b, float[] out) {
		float[] holdA = CameraPoses.HOLD[st][0];
		float[] holdB = CameraPoses.HOLD[st][1];
		float[] aimRow = new float[N];
		float[] bulbRow = new float[N];
		sample(CameraPoses.AIM[st], pitch, aimRow);
		sample(CameraPoses.BULB[st], pitch, bulbRow);
		for (int i = 0; i < N; i++) {
			float v = MathHelper.lerp(breath, holdA[i], holdB[i]);
			v = lerpComponent(i, v, aimRow[i], a);
			v = lerpComponent(i, v, bulbRow[i], b);
			out[i] = v;
		}
	}

	/**
	 * 부품 조합 → 잡는 방식. 우선순위: 짐벌 > 슈팅 그립 > 모니터 > 케이지 > 뷰파인더 없는 바디 > 긴 렌즈 > 기본.
	 * 긴 렌즈는 (렌즈 길이 × 크기) 로 판단: 13px 이상 망원, 25px 이상 초망원.
	 */
	public static int styleOf(ItemStack cam) {
		AttachmentItem grip = RigState.attachment(cam, AttachmentSlot.GRIP);
		if (grip == ModItems.GRIP_GIMBAL) {
			return CameraPoses.STYLE_GIMBAL;
		}
		if (grip == ModItems.GRIP_SHOOTING) {
			return CameraPoses.STYLE_VGRIP;
		}
		if (RigState.attachment(cam, AttachmentSlot.MONITOR) != null) {
			return CameraPoses.STYLE_MONITOR;
		}
		if (grip != null && grip.getSpec().cageOnly) {
			return CameraPoses.STYLE_RIG;
		}
		if (!RigState.body(cam).hasEvf) {
			return CameraPoses.STYLE_LCD;
		}
		AttachmentItem lens = RigState.attachment(cam, AttachmentSlot.LENS);
		if (lens != null) {
			float len = lens.getSpec().lensLength * lens.getSpec().partScale;
			if (len >= 25.0f) {
				return CameraPoses.STYLE_SUPERTELE;
			}
			if (len >= 13.0f) {
				return CameraPoses.STYLE_TELE;
			}
		}
		return CameraPoses.STYLE_STANDARD;
	}

	private static float smooth(float t) {
		return t * t * (3.0f - 2.0f * t);
	}

	/** 위치 성분은 선형, 각도 성분은 최단 경로로 섞기. */
	private static float lerpComponent(int i, float from, float to, float t) {
		if (t <= 0.0f) {
			return from;
		}
		if (i % 6 < 3) {
			return MathHelper.lerp(t, from, to);
		}
		return from + wrap(to - from) * t;
	}

	private static float wrap(float rad) {
		while (rad > Math.PI) {
			rad -= (float) (Math.PI * 2);
		}
		while (rad < -Math.PI) {
			rad += (float) (Math.PI * 2);
		}
		return rad;
	}

	/** 피치 표 보간 (행 사이 선형). */
	private static void sample(float[][] table, float pitch, float[] out) {
		float f = (pitch - CameraPoses.PITCH_MIN) / CameraPoses.PITCH_STEP;
		int i0 = MathHelper.clamp((int) Math.floor(f), 0, table.length - 1);
		int i1 = Math.min(table.length - 1, i0 + 1);
		float t = MathHelper.clamp(f - i0, 0.0f, 1.0f);
		for (int i = 0; i < N; i++) {
			out[i] = lerpComponent(i, table[i0][i], table[i1][i], t);
		}
	}

	/** 목(원점)을 축으로 부위를 yaw 만큼 돌림: 위치 = Ry·p, 회전 = Ry·R(zyx). */
	private void turnAroundNeck(int part, double yaw) {
		int o = part * 6;
		double c = Math.cos(yaw), s = Math.sin(yaw);
		double x = this.cur[o], z = this.cur[o + 2];
		this.cur[o] = (float) (c * x + s * z);
		this.cur[o + 2] = (float) (-s * x + c * z);
		double[][] r = zyx(this.cur[o + 3], this.cur[o + 4], this.cur[o + 5]);
		double[][] ry = {{c, 0, s}, {0, 1, 0}, {-s, 0, c}};
		double[] e = eulerZyx(mul(ry, r));
		this.cur[o + 3] = (float) e[0];
		this.cur[o + 4] = (float) e[1];
		this.cur[o + 5] = (float) e[2];
	}

	/** ModelPart 회전 = Rz(roll)·Ry(yaw)·Rx(pitch). */
	private static double[][] zyx(double p, double y, double r) {
		double cp = Math.cos(p), sp = Math.sin(p), cy = Math.cos(y), sy = Math.sin(y), cr = Math.cos(r), sr = Math.sin(r);
		double[][] rx = {{1, 0, 0}, {0, cp, -sp}, {0, sp, cp}};
		double[][] ryM = {{cy, 0, sy}, {0, 1, 0}, {-sy, 0, cy}};
		double[][] rz = {{cr, -sr, 0}, {sr, cr, 0}, {0, 0, 1}};
		return mul(rz, mul(ryM, rx));
	}

	private static double[] eulerZyx(double[][] m) {
		double sy = MathHelper.clamp(-m[2][0], -1.0, 1.0);
		double yaw = Math.asin(sy);
		if (Math.abs(sy) < 0.9999) {
			return new double[] {Math.atan2(m[2][1], m[2][2]), yaw, Math.atan2(m[1][0], m[0][0])};
		}
		return new double[] {Math.atan2(-m[1][2], m[1][1]), yaw, 0.0};
	}

	private static double[][] mul(double[][] a, double[][] b) {
		double[][] o = new double[3][3];
		for (int i = 0; i < 3; i++) {
			for (int j = 0; j < 3; j++) {
				o[i][j] = a[i][0] * b[0][j] + a[i][1] * b[1][j] + a[i][2] * b[2][j];
			}
		}
		return o;
	}

	// ------------------------------------------------------------------------------------------
	// 부위별 적용

	@Override
	public Vec3f get3DTransform(String modelName, TransformType type, float tickDelta, Vec3f value0) {
		float w = this.curWeight;
		if (w <= 0.0f || type == TransformType.BEND) {
			return value0;
		}
		int part;
		switch (modelName) {
			case "torso" -> part = CameraPoses.TORSO;
			case "rightArm" -> part = CameraPoses.RIGHT_ARM;
			case "leftArm" -> part = CameraPoses.LEFT_ARM;
			case "rightItem" -> part = CameraPoses.RIGHT_ITEM;
			default -> {
				return value0;
			}
		}
		if (part == CameraPoses.TORSO && this.sneaking) {
			return value0;   // 웅크리기: 바닐라 몸통 숙임 유지
		}
		int o = part * 6;
		float x0 = value0.getX(), y0 = value0.getY(), z0 = value0.getZ();
		if (type == TransformType.POSITION) {
			if (part == CameraPoses.RIGHT_ARM || part == CameraPoses.LEFT_ARM) {
				float[] rest = CameraPoses.REST_ARM[part == CameraPoses.RIGHT_ARM ? 0 : 1];
				return new Vec3f(x0 + (this.cur[o] - rest[0]) * w, y0 + (this.cur[o + 1] - rest[1]) * w, z0 + (this.cur[o + 2] - rest[2]) * w);
			}
			return new Vec3f(MathHelper.lerp(w, x0, this.cur[o]), MathHelper.lerp(w, y0, this.cur[o + 1]), MathHelper.lerp(w, z0, this.cur[o + 2]));
		}
		return new Vec3f(x0 + wrap(this.cur[o + 3] - x0) * w, y0 + wrap(this.cur[o + 4] - y0) * w, z0 + wrap(this.cur[o + 5] - z0) * w);
	}
}
