package com.shutter_rig;

import net.minecraft.util.math.Vec3d;

/**
 * 프레임 촬영 판정용 광학 수학 (서버 판정과 클라이언트 HUD 가 똑같은 식을 씁니다).
 *
 * <p>APS-C 센서(23.5 x 15.6mm, 3:2)를 기준으로 초점거리 → 화각을 계산하고, 대상 점을 카메라 기준
 * 정규화 좌표로 투영합니다. 정규화 좌표는 "수직 반화각의 탄젠트" 단위라서
 * 프레임 안 = |nx| ≤ 1.506 && |ny| ≤ 1, 중심에서의 거리(radial)가 중앙 초점 판정에 쓰입니다.
 */
public final class FrameMath {
	public static final double SENSOR_W_MM = 23.5;
	public static final double SENSOR_H_MM = 15.6;
	public static final double ASPECT = SENSOR_W_MM / SENSOR_H_MM;
	/** 35mm 환산 배율. */
	public static final double CROP = 1.53;

	private static final Vec3d UP = new Vec3d(0.0, 1.0, 0.0);

	private FrameMath() {
	}

	/** 수직 반화각의 탄젠트. */
	public static double halfTanV(double focalMm) {
		return (SENSOR_H_MM * 0.5) / Math.max(1.0, focalMm);
	}

	public static double verticalFovDeg(double focalMm) {
		return Math.toDegrees(2.0 * Math.atan(halfTanV(focalMm)));
	}

	public static double horizontalFovDeg(double focalMm) {
		return Math.toDegrees(2.0 * Math.atan(halfTanV(focalMm) * ASPECT));
	}

	public static double equivalent35(double focalMm) {
		return focalMm * CROP;
	}

	/** 카메라 정규 직교 기저 (앞 / 오른쪽 / 위). */
	public record Basis(Vec3d forward, Vec3d right, Vec3d up) {
		public static Basis of(float pitch, float yaw) {
			Vec3d f = Vec3d.fromPolar(pitch, yaw);
			Vec3d r = f.crossProduct(UP);
			if (r.lengthSquared() < 1.0E-6) {
				r = Vec3d.fromPolar(0.0F, yaw).crossProduct(UP);
			}
			r = r.normalize();
			Vec3d u = r.crossProduct(f).normalize();
			return new Basis(f, r, u);
		}
	}

	/** 투영 결과. depth = 카메라 앞쪽 거리(블록). */
	public record Projection(double nx, double ny, double depth) {
		public boolean inFrame() {
			return this.depth > 0.05 && Math.abs(this.nx) <= ASPECT && Math.abs(this.ny) <= 1.0;
		}

		public double radial() {
			return Math.sqrt(this.nx * this.nx + this.ny * this.ny);
		}
	}

	public static Projection project(Vec3d eye, Basis basis, Vec3d point, double halfTanV) {
		Vec3d rel = point.subtract(eye);
		double d = rel.dotProduct(basis.forward());
		if (d <= 1.0E-4) {
			return new Projection(99.0, 99.0, d);
		}
		double x = rel.dotProduct(basis.right()) / d / halfTanV;
		double y = rel.dotProduct(basis.up()) / d / halfTanV;
		return new Projection(x, y, d);
	}
}
