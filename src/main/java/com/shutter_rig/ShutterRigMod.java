package com.shutter_rig;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.particle.v1.FabricParticleTypes;
import net.minecraft.particle.DefaultParticleType;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * ShutterRig: Frame-Capture Arsenal — 공통(서버+클라이언트) 진입점.
 *
 * <p>이 패키지(src/main)는 클라이언트 클래스를 절대 참조하지 않습니다. Loom 의
 * splitEnvironmentSourceSets 로 컴파일 단계에서 강제되므로 전용 서버에서도 안전합니다.
 */
public class ShutterRigMod implements ModInitializer {
	public static final String MOD_ID = "shutter_rig";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	/** 초점 브라켓 "[ + ]" 파티클. 속도 인자: vx = 크기, vy = 색(0 흰색 / 1 앰버 / 2 적색), vz = 수명 배율. */
	public static final DefaultParticleType FOCUS_BRACKET = FabricParticleTypes.simple(true);

	public static Identifier id(String path) {
		return new Identifier(MOD_ID, path);
	}

	@Override
	public void onInitialize() {
		ModSounds.register();
		ModBlocks.register();
		ModItems.register();
		Registry.register(Registries.PARTICLE_TYPE, id("focus_bracket"), FOCUS_BRACKET);
		ModPackets.registerServerReceivers();
		ShutterCaptureHandler.init();
		com.shutter_rig.photo.PhotoStore.init();
		com.shutter_rig.photo.LaptopActions.init();
		com.shutter_rig.bag.CameraBag.init();
		LOGGER.info("[ShutterRig] frame-capture arsenal loaded: {} attachments", ModItems.ATTACHMENTS.size());
	}
}
