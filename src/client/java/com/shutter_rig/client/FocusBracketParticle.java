package com.shutter_rig.client;

import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleFactory;
import net.minecraft.client.particle.ParticleTextureSheet;
import net.minecraft.client.particle.SpriteBillboardParticle;
import net.minecraft.client.particle.SpriteProvider;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.particle.DefaultParticleType;
import net.minecraft.util.math.MathHelper;

/**
 * 초점 브라켓 "[ + ]" 파티클. 크게 나타났다가 AF 락처럼 수축하고 사라집니다.
 * 속도 인자 재활용: vx = 크기(블록), vy = 색(0 흰색 / 1 앰버 / 2 적색), vz = 수명 배율.
 */
public class FocusBracketParticle extends SpriteBillboardParticle {
	private final float baseScale;

	protected FocusBracketParticle(ClientWorld world, double x, double y, double z, double size, double color, double life,
			SpriteProvider sprites) {
		super(world, x, y, z, 0.0, 0.0, 0.0);
		this.velocityX = 0.0;
		this.velocityY = 0.0;
		this.velocityZ = 0.0;
		this.gravityStrength = 0.0f;
		this.collidesWithWorld = false;
		this.maxAge = Math.max(4, (int) (14 * (life <= 0 ? 1.0 : life)));
		this.baseScale = (float) MathHelper.clamp(size, 0.15, 4.0);
		this.scale = this.baseScale * 1.6f;
		int c = (int) Math.round(color);
		if (c == 1) {
			this.setColor(1.0f, 0.70f, 0.24f);
		} else if (c == 2) {
			this.setColor(1.0f, 0.36f, 0.30f);
		} else {
			this.setColor(1.0f, 1.0f, 1.0f);
		}
		this.alpha = 0.95f;
		this.setSprite(sprites);
	}

	@Override
	public void tick() {
		super.tick();
		float t = this.age / (float) this.maxAge;
		this.scale = this.baseScale * (t < 0.25f ? MathHelper.lerp(t / 0.25f, 1.6f, 1.0f) : 1.0f);
		this.alpha = t > 0.6f ? 0.95f * (1.0f - (t - 0.6f) / 0.4f) : 0.95f;
	}

	@Override
	public ParticleTextureSheet getType() {
		return ParticleTextureSheet.PARTICLE_SHEET_TRANSLUCENT;
	}

	@Override
	protected int getBrightness(float tint) {
		return LightmapTextureManager.MAX_LIGHT_COORDINATE;
	}

	public static final class Factory implements ParticleFactory<DefaultParticleType> {
		private final SpriteProvider sprites;

		public Factory(SpriteProvider sprites) {
			this.sprites = sprites;
		}

		@Override
		public Particle createParticle(DefaultParticleType type, ClientWorld world, double x, double y, double z,
				double vx, double vy, double vz) {
			return new FocusBracketParticle(world, x, y, z, vx, vy, vz, this.sprites);
		}
	}
}
