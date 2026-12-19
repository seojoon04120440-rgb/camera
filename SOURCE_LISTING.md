# ShutterRig 전체 소스 (요청한 출력 순서)
형상 JSON(`models/item/rig/*.json`)은 수천 줄이라 펼치지 않고, 그것을 만드는 `tools/gen_assets.py` 를 실었습니다. 재료 아이템 모델은 모두 `lens_element.json` 과 같은 형식(item/generated)입니다.

## `gradle.properties`

```properties
# ShutterRig: Frame-Capture Arsenal
org.gradle.jvmargs=-Xmx2G
org.gradle.parallel=true

# Fabric Properties  (https://fabricmc.net/develop)
minecraft_version=1.20.1
yarn_mappings=1.20.1+build.10
loader_version=0.15.11
loom_version=1.5.4

# Mod Properties
mod_version=1.7.1
maven_group=com.shutter_rig
archives_base_name=shutter_rig

# Dependencies
fabric_version=0.92.2+1.20.1
# playerAnimator (KosmX) 1.20/1.20.1 — 모드 jar 안에 포함
player_animator_version=1.0.2-rc1+1.20
```

## `build.gradle`

```groovy
plugins {
	id 'fabric-loom' version "${loom_version}"
	id 'maven-publish'
}

version = project.mod_version
group = project.maven_group

base {
	archivesName = project.archives_base_name
}

repositories {
	// Fabric / Minecraft 저장소는 Loom 이 자동으로 추가합니다.
	maven {
		// playerAnimator (KosmX) — 3인칭 카메라 자세
		name = 'KosmX'
		url = 'https://maven.kosmx.dev/'
		content { includeGroup 'dev.kosmx.player-anim' }
	}
	mavenCentral()
}

loom {
	// 공통(main) 코드가 클라이언트 클래스를 참조하면 컴파일 단계에서 실패하도록 분리합니다.
	// → 전용 서버에서 클라이언트 클래스 로딩으로 인한 크래시를 원천 차단.
	splitEnvironmentSourceSets()

	mods {
		"shutter_rig" {
			sourceSet sourceSets.main
			sourceSet sourceSets.client
		}
	}
}

dependencies {
	minecraft "com.mojang:minecraft:${project.minecraft_version}"
	mappings "net.fabricmc:yarn:${project.yarn_mappings}:v2"
	modImplementation "net.fabricmc:fabric-loader:${project.loader_version}"
	modImplementation "net.fabricmc.fabric-api:fabric-api:${project.fabric_version}"

	// jar 안에 포함 (jar-in-jar): 따로 설치하지 않아도 됨
	include modImplementation("dev.kosmx.player-anim:player-animation-lib-fabric:${project.player_animator_version}")
}

processResources {
	inputs.property "version", project.version
	inputs.property "minecraft_version", project.minecraft_version
	inputs.property "loader_version", project.loader_version
	filteringCharset "UTF-8"

	filesMatching("fabric.mod.json") {
		expand "version": project.version,
				"minecraft_version": project.minecraft_version,
				"loader_version": project.loader_version
	}
}

def targetJavaVersion = 17
tasks.withType(JavaCompile).configureEach {
	it.options.encoding = "UTF-8"
	it.options.release.set(targetJavaVersion)
}

java {
	toolchain.languageVersion = JavaLanguageVersion.of(targetJavaVersion)
	withSourcesJar()
	sourceCompatibility = JavaVersion.VERSION_17
	targetCompatibility = JavaVersion.VERSION_17
}

jar {
	from("LICENSE") {
		rename { "${it}_${project.base.archivesName.get()}" }
	}
}
```

## `settings.gradle`

```groovy
pluginManagement {
	repositories {
		maven {
			name = 'Fabric'
			url = 'https://maven.fabricmc.net/'
		}
		mavenCentral()
		gradlePluginPortal()
	}
}

rootProject.name = 'shutter_rig'
```

## `src/main/resources/fabric.mod.json`

```json
{
  "schemaVersion": 1,
  "id": "shutter_rig",
  "version": "${version}",
  "name": "ShutterRig: Frame-Capture Arsenal",
  "description": "Tactical optical camera weapon. Modular lens / flash / grip / viewfinder rig with frame-capture judgement, bulb long-exposure and a real photo mode that saves screenshots.",
  "authors": ["shutter_rig"],
  "contact": {},
  "license": "MIT",
  "icon": "assets/shutter_rig/icon.png",
  "environment": "*",
  "entrypoints": {
    "main": ["com.shutter_rig.ShutterRigMod"],
    "client": ["com.shutter_rig.client.ShutterRigClient"]
  },
  "mixins": [
    {
      "config": "shutter_rig.client.mixins.json",
      "environment": "client"
    }
  ],
  "depends": {
    "fabricloader": ">=${loader_version}",
    "minecraft": "~${minecraft_version}",
    "java": ">=17",
    "fabric-api": "*",
    "player-animator": "*"
  },
  "recommends": {
    "create": "*"
  }
}
```

## `src/client/resources/shutter_rig.client.mixins.json`

```json
{
  "required": true,
  "minVersion": "0.8",
  "package": "com.shutter_rig.mixin.client",
  "compatibilityLevel": "JAVA_17",
  "client": [
    "EntityRenderRangeMixin",
    "GameRendererMixin",
    "InGameHudMixin",
    "MinecraftClientMixin",
    "MouseMixin"
  ],
  "injectors": {
    "defaultRequire": 1
  }
}
```

## `src/main/java/com/shutter_rig/ShutterRigMod.java`

```java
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
		LOGGER.info("[ShutterRig] frame-capture arsenal loaded: {} attachments", ModItems.ATTACHMENTS.size());
	}
}
```

## `src/main/java/com/shutter_rig/ModSounds.java`

```java
package com.shutter_rig;

import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;

/** 사운드 훅. 실제 파일은 assets/shutter_rig/sounds/*.ogg (tools/gen_sounds.py 로 합성). */
public final class ModSounds {
	/** 2단 기계식 셔터음 (선막·후막). */
	public static final SoundEvent SHUTTER_CLICK = register("shutter_click");
	/** AF 합초 확인음 (삑-삑). 초점 락, 모드 전환에도 사용. */
	public static final SoundEvent SHUTTER_FOCUS_BEEP = register("shutter_focus_beep");
	/** 줌 링 / 초점 모터 구동음. */
	public static final SoundEvent LENS_ZOOM = register("lens_zoom");
	/** 스트로보 콘덴서 충전음 (벌브 충전 시작, 플래시 발광 후 리사이클). */
	public static final SoundEvent FLASH_CAPACITOR_WHINE = register("flash_capacitor_whine");
	/** 벌브 장노출 광역 촬영 폭발음. */
	public static final SoundEvent BULB_EXPOSURE_BURST = register("bulb_exposure_burst");
	/** 바요넷 / 핫슈 부착물 체결음. */
	public static final SoundEvent ATTACHMENT_SNAP = register("attachment_snap");

	private ModSounds() {
	}

	private static SoundEvent register(String name) {
		Identifier id = ShutterRigMod.id(name);
		return Registry.register(Registries.SOUND_EVENT, id, SoundEvent.of(id));
	}

	/** 클래스 로딩(=정적 필드 등록)을 보장하기 위한 호출용 메서드. */
	public static void register() {
	}
}
```

## `src/main/java/com/shutter_rig/ModItems.java`

```java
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
			.sensor(1.53f).damage(1.3f).cooldown(1.2f)
			.move(AttachmentSlot.FLASH, 0.0f, 2.4f, 0.55f).evf(4.95f, 2.19f, 0.15f).lcdMount(0.0f, 0.0f, 0.4f)
			.lcd(1.25f, 4.85f, 10.35f, 10.05f, 11.14f).card(16.4f, 7.9f, 8.3f));

	/** 브이로그 컴팩트: EVF 없음, 셔터가 빨라 한 방은 약하지만 연사가 빠름. */
	public static final CameraBodyItem CAMERA_BODY_VLOG = body("camera_body_vlog", new BodySpec("camera_body_vlog", "camera_body_vlog_base")
			.noEvf().damage(0.42f).cooldown(0.32f).bulb(0.8f, 0.0f, 0.0f)
			.move(AttachmentSlot.FLASH, 0.0f, -0.2f, 0.55f).lcdMount(0.0f, 0.0f, -0.45f)
			.lcd(1.15f, 4.6f, 10.45f, 10.4f, 10.29f).card(15.6f, 7.2f, 7.8f));

	/** 레트로 필름 감성: 단발(연사 없음), 한 방이 가장 셈, 사진에 필름 색감. */
	public static final CameraBodyItem CAMERA_BODY_FILM = body("camera_body_film", new BodySpec("camera_body_film", "camera_body_film_base")
			.sensor(1.53f).damage(1.6f).cooldown(1.45f).singleShot().film(1.0f)
			.move(AttachmentSlot.FLASH, 0.0f, 2.6f, 0.125f).evf(4.95f, 2.04f, -0.65f).lcdMount(0.0f, 0.0f, -0.1f)
			.lcd(1.35f, 5.05f, 10.05f, 10.25f, 10.64f).card(16.2f, 7.6f, 8.0f));

	/** 시네마 박스: EVF 없음, 탑 핸들 콜드슈에 모니터를 바로 올림, 벌브·광역 특화. */
	public static final CameraBodyItem CAMERA_BODY_CINE = body("camera_body_cine", new BodySpec("camera_body_cine", "camera_body_cine_base")
			.sensor(1.53f).noEvf().topHandle().damage(0.85f).cooldown(0.9f).peripheral(1.3f).bulb(1.6f, 0.4f, 3.0f)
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
```

## `src/main/java/com/shutter_rig/AttachmentSlot.java`

```java
package com.shutter_rig;

import net.minecraft.text.Text;

/**
 * 카메라 바디의 부착 슬롯과 3D 소켓.
 *
 * <p>소켓 좌표는 바디 모델(models/item/rig/camera_body_base.json) 좌표계의 픽셀 단위(16 = 1블록)이며
 * tools/gen_assets.py 의 SOCKETS 와 같은 값입니다. 바디 좌표계: 뒤(촬영자)에서 볼 때 +X 가 그립 쪽,
 * 렌즈는 -Z(north) 방향, 1 픽셀 = 7.5mm.
 */
public enum AttachmentSlot {
	/** 전면 E 마운트 (바요넷 플랜지 중심). */
	LENS("lens", "lens_mount", 7.2f, 8.9f, 5.48f),
	/** 상단 멀티 인터페이스 핫슈. */
	FLASH("flash", "flash_hotshoe", 7.2f, 12.75f, 8.0f),
	/** 하단 삼각대 소켓 (1/4"). */
	GRIP("grip", "grip_mount", 7.2f, 4.0f, 8.0f),
	/** 후면 EVF 접안부. */
	VIEWFINDER("viewfinder", "finder_mount", 2.25f, 11.56f, 11.27f),
	/** 렌즈 앞 필터 나사산 (실제 위치는 장착된 렌즈를 따라감, PartPlacement). */
	FILTER("filter", "filter_thread", 7.2f, 8.9f, 5.0f),
	/** 케이지 탑 플레이트 가운데 콜드슈 (탑 플레이트가 있는 케이지에서만 사용, HDMI 로 바디와 연결). */
	MONITOR("monitor", "cage_cold_shoe", 7.2f, 14.25f, 5.7f),
	/** SD 카드 덮개 (그립 쪽 옆면). 파츠 모델 없음, 사진 모드는 카드가 있어야 찍힘. */
	CARD("card", "card_door", 16.0f, 7.0f, 8.0f);

	public static final AttachmentSlot[] VALUES = values();

	public final String key;
	public final String socket;
	public final float socketX;
	public final float socketY;
	public final float socketZ;

	AttachmentSlot(String key, String socket, float x, float y, float z) {
		this.key = key;
		this.socket = socket;
		this.socketX = x;
		this.socketY = y;
		this.socketZ = z;
	}

	public Text displayName() {
		return Text.translatable("slot.shutter_rig." + this.key);
	}

	public Text socketName() {
		return Text.translatable("socket.shutter_rig." + this.socket);
	}

	public static AttachmentSlot byIndex(int index) {
		return index >= 0 && index < VALUES.length ? VALUES[index] : null;
	}
}
```

## `src/main/java/com/shutter_rig/RigState.java`

```java
package com.shutter_rig;

import java.util.EnumMap;
import java.util.Map;

import org.jetbrains.annotations.Nullable;

import net.minecraft.item.ItemStack;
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
```

## `src/main/java/com/shutter_rig/ModPackets.java`

```java
package com.shutter_rig;

import java.util.ArrayList;
import java.util.List;

import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * 네트워크 패킷 정의 (Fabric Networking API v1, 1.20.1).
 *
 * <pre>
 * C2S shutter_capture   : mode(byte) focal(float)
 * C2S bulb_start        : (없음)
 * C2S bulb_release      : (없음)
 * C2S equip_attachment  : slot(byte) inventorySlot(varint, -1 = 해제)
 * C2S toggle_mode       : (없음)
 * C2S workbench_craft   : recipeId(string) times(byte)
 * S2C sync_state        : exposure(float) cooldownRemaining(varint) cooldownTotal(varint) bulbCharge(float, -1 = 아님)
 * S2C capture_fx        : CaptureFx (아래 참조)
 * </pre>
 * 페이로드 읽기는 네트워크 스레드에서, 게임 로직은 server.execute(...) 로 메인 스레드에서 처리합니다.
 */
public final class ModPackets {
	public static final Identifier SHUTTER_CAPTURE = ShutterRigMod.id("shutter_capture");
	public static final Identifier BULB_START = ShutterRigMod.id("bulb_start");
	public static final Identifier BULB_RELEASE = ShutterRigMod.id("bulb_release");
	public static final Identifier EQUIP_ATTACHMENT = ShutterRigMod.id("equip_attachment");
	public static final Identifier TOGGLE_MODE = ShutterRigMod.id("toggle_mode");
	public static final Identifier WORKBENCH_CRAFT = ShutterRigMod.id("workbench_craft");
	public static final Identifier SYNC_STATE = ShutterRigMod.id("sync_state");
	public static final Identifier CAPTURE_FX = ShutterRigMod.id("capture_fx");

	private ModPackets() {
	}

	public static void registerServerReceivers() {
		ServerPlayNetworking.registerGlobalReceiver(SHUTTER_CAPTURE, (server, player, handler, buf, sender) -> {
			int mode = buf.readByte();
			float focal = buf.readFloat();
			if (!Float.isFinite(focal)) {
				return;
			}
			server.execute(() -> ShutterCaptureHandler.capture(player, RigState.Mode.byId(mode), focal));
		});
		ServerPlayNetworking.registerGlobalReceiver(BULB_START, (server, player, handler, buf, sender) ->
				server.execute(() -> ShutterCaptureHandler.beginBulb(player, RigState.BulbSource.KEY)));
		ServerPlayNetworking.registerGlobalReceiver(BULB_RELEASE, (server, player, handler, buf, sender) ->
				server.execute(() -> ShutterCaptureHandler.releaseBulb(player, RigState.BulbSource.KEY)));
		ServerPlayNetworking.registerGlobalReceiver(EQUIP_ATTACHMENT, (server, player, handler, buf, sender) -> {
			int slot = buf.readByte();
			int invSlot = buf.readVarInt();
			server.execute(() -> ShutterCaptureHandler.equip(player, AttachmentSlot.byIndex(slot), invSlot));
		});
		ServerPlayNetworking.registerGlobalReceiver(TOGGLE_MODE, (server, player, handler, buf, sender) ->
				server.execute(() -> ShutterCaptureHandler.toggleMode(player)));
		ServerPlayNetworking.registerGlobalReceiver(WORKBENCH_CRAFT, (server, player, handler, buf, sender) -> {
			String id = buf.readString(64);
			int times = buf.readByte();
			server.execute(() -> com.shutter_rig.workbench.WorkbenchRecipes.craft(player, id, times));
		});
	}

	// ------------------------------------------------------------------------------------------
	// S2C

	public static void sendSyncState(ServerPlayerEntity player, RigState.Runtime rt, int now) {
		PacketByteBuf buf = PacketByteBufs.create();
		buf.writeFloat(rt.exposure);
		buf.writeVarInt(Math.max(0, rt.cooldownUntil - now));
		buf.writeVarInt(Math.max(1, rt.cooldownTotal));
		buf.writeFloat(rt.bulbActive ? rt.bulbCharge : -1.0f);
		ServerPlayNetworking.send(player, SYNC_STATE, buf);
	}

	/** 촬영 연출을 촬영자 + 주변 48블록 플레이어에게 보냅니다. */
	public static void broadcastCaptureFx(ServerPlayerEntity shooter, CaptureFx fx) {
		PacketByteBuf template = PacketByteBufs.create();
		fx.write(template);
		ServerWorld world = (ServerWorld) shooter.getWorld();
		boolean sentToShooter = false;
		for (ServerPlayerEntity p : PlayerLookup.around(world, fx.origin, 48.0)) {
			ServerPlayNetworking.send(p, CAPTURE_FX, PacketByteBufs.copy(template));
			sentToShooter |= p == shooter;
		}
		if (!sentToShooter) {
			ServerPlayNetworking.send(shooter, CAPTURE_FX, PacketByteBufs.copy(template));
		}
	}

	/** 촬영 연출 페이로드. 공통 코드라 서버·클라이언트가 같은 직렬화를 씁니다. */
	public static final class CaptureFx {
		public static final int FLAG_FLASH = 1;
		public static final int FLAG_BULB = 2;
		public static final int FLAG_PHOTO = 4;

		public int shooterId;
		public int flags;
		public Vec3d origin = Vec3d.ZERO;
		public float radius;
		public final List<Hit> hits = new ArrayList<>();

		public record Hit(int entityId, boolean center, float x, float y, float z, float size) {
		}

		public boolean has(int flag) {
			return (this.flags & flag) != 0;
		}

		public void write(PacketByteBuf buf) {
			buf.writeVarInt(this.shooterId);
			buf.writeByte(this.flags);
			buf.writeDouble(this.origin.x);
			buf.writeDouble(this.origin.y);
			buf.writeDouble(this.origin.z);
			buf.writeFloat(this.radius);
			buf.writeVarInt(this.hits.size());
			for (Hit h : this.hits) {
				buf.writeVarInt(h.entityId());
				buf.writeBoolean(h.center());
				buf.writeFloat(h.x());
				buf.writeFloat(h.y());
				buf.writeFloat(h.z());
				buf.writeFloat(h.size());
			}
		}

		public static CaptureFx read(PacketByteBuf buf) {
			CaptureFx fx = new CaptureFx();
			fx.shooterId = buf.readVarInt();
			fx.flags = buf.readByte();
			fx.origin = new Vec3d(buf.readDouble(), buf.readDouble(), buf.readDouble());
			fx.radius = buf.readFloat();
			int n = MathHelper.clamp(buf.readVarInt(), 0, 64);
			for (int i = 0; i < n; i++) {
				fx.hits.add(new Hit(buf.readVarInt(), buf.readBoolean(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat()));
			}
			return fx;
		}
	}
}
```

## `src/main/java/com/shutter_rig/CameraBodyItem.java`

```java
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
		}
	}

	@Override
	public void onCraft(ItemStack stack, World world, PlayerEntity player) {
		RigState.ensureInitialized(stack);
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
```

## `src/main/java/com/shutter_rig/AttachmentItem.java`

```java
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
```

## `src/main/java/com/shutter_rig/ShutterCaptureHandler.java`

```java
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
		world.playSound(player, eye.x, eye.y, eye.z, ModSounds.SHUTTER_CLICK, SoundCategory.PLAYERS, 0.9f,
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
```

## `src/main/java/com/shutter_rig/FrameMath.java`

```java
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
```

## `src/main/java/com/shutter_rig/PartPlacement.java`

```java
package com.shutter_rig;

import org.jetbrains.annotations.Nullable;

import net.minecraft.item.ItemStack;

/**
 * 파츠 모델 좌표 → 바디 모델 좌표 배치 (모델 픽셀).
 * world = pivot + scale · (p + offset - pivot)
 *
 * <p>대부분은 부착물 Spec 의 고정값이고, 필터는 장착된 렌즈의 앞 나사산 위치·지름을 따라갑니다.
 */
public record PartPlacement(float ox, float oy, float oz, float px, float py, float pz, float scale) {
	/** 필터 파츠 모델의 앵커 (뒤쪽 면 중심). */
	public static final float FILTER_ANCHOR = 8.0f;

	public float placeX(float x) { return this.px + this.scale * (x + this.ox - this.px); }
	public float placeY(float y) { return this.py + this.scale * (y + this.oy - this.py); }
	public float placeZ(float z) { return this.pz + this.scale * (z + this.oz - this.pz); }

	public static PartPlacement of(AttachmentItem.Spec s) {
		return new PartPlacement(s.offsetX, s.offsetY, s.offsetZ, s.pivotX, s.pivotY, s.pivotZ, s.partScale);
	}

	/** null = 그리지 않음 (렌즈 없이 필터만 끼운 경우). */
	/** 바디 차이만큼 통째로 옮긴 배치 (pivot 과 offset 을 같이 옮기면 결과가 delta 만큼 평행이동). */
	public PartPlacement shifted(float[] d) {
		if (d[0] == 0f && d[1] == 0f && d[2] == 0f) {
			return this;
		}
		return new PartPlacement(this.ox + d[0], this.oy + d[1], this.oz + d[2], this.px + d[0], this.py + d[1], this.pz + d[2], this.scale);
	}

	@Nullable
	public static PartPlacement of(ItemStack camera, AttachmentSlot slot, AttachmentItem att) {
		if (slot == AttachmentSlot.CARD) {
			return null;   // 카드는 바디 안에 들어가서 그리지 않음
		}
		if (slot != AttachmentSlot.FILTER) {
			return of(att.getSpec()).shifted(RigState.body(camera).delta(slot, att.getSpec()));
		}
		float[] p = filterPivot(camera);
		if (p == null) {
			return null;
		}
		AttachmentItem.Spec ls = RigState.attachment(camera, AttachmentSlot.LENS).getSpec();
		return new PartPlacement(p[0] - FILTER_ANCHOR, p[1] - FILTER_ANCHOR, p[2] - FILTER_ANCHOR, p[0], p[1], p[2],
				ls.filterScale * ls.partScale);
	}

	/** 렌즈 앞 나사산 중심 (바디 좌표). 렌즈가 없으면 null. */
	@Nullable
	public static float[] filterPivot(ItemStack camera) {
		AttachmentItem lens = RigState.attachment(camera, AttachmentSlot.LENS);
		if (lens == null) {
			return null;
		}
		AttachmentItem.Spec ls = lens.getSpec();
		float[] d = RigState.body(camera).delta(AttachmentSlot.LENS, ls);
		return new float[] {ls.pivotX + d[0], ls.pivotY + d[1], ls.pivotZ - ls.filterDepth * ls.partScale + d[2]};
	}
}
```

## `src/main/java/com/shutter_rig/ModBlocks.java`

```java
package com.shutter_rig;

import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.MapColor;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.resource.featuretoggle.FeatureFlags;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.sound.BlockSoundGroup;

import com.shutter_rig.workbench.OpticsWorkbenchBlock;
import com.shutter_rig.workbench.WorkbenchScreenHandler;

/** 블록 · 블록 아이템 · 화면 핸들러 등록. */
public final class ModBlocks {
	/** 광학 작업대: 카메라 바디·부착물·부품을 광물로 제작 (TaCZ 제작대 방식). */
	public static final OpticsWorkbenchBlock OPTICS_WORKBENCH = Registry.register(Registries.BLOCK, ShutterRigMod.id("optics_workbench"),
			new OpticsWorkbenchBlock(AbstractBlock.Settings.create().mapColor(MapColor.IRON_GRAY).strength(2.5f, 6.0f)
					.sounds(BlockSoundGroup.METAL).nonOpaque()));
	public static final Item OPTICS_WORKBENCH_ITEM = Registry.register(Registries.ITEM, ShutterRigMod.id("optics_workbench"),
			new BlockItem(OPTICS_WORKBENCH, new Item.Settings()));

	public static final ScreenHandlerType<WorkbenchScreenHandler> WORKBENCH_SCREEN = Registry.register(Registries.SCREEN_HANDLER,
			ShutterRigMod.id("optics_workbench"), new ScreenHandlerType<>(WorkbenchScreenHandler::new, FeatureFlags.VANILLA_FEATURES));

	/** 사진 작업 노트북: SD 카드 → 앨범 옮기기, 인화, 카드 비우기. */
	public static final com.shutter_rig.photo.LaptopBlock PHOTO_LAPTOP = Registry.register(Registries.BLOCK, ShutterRigMod.id("photo_laptop"),
			new com.shutter_rig.photo.LaptopBlock(AbstractBlock.Settings.create().mapColor(MapColor.GRAY).strength(1.5f, 4.0f)
					.sounds(BlockSoundGroup.METAL).nonOpaque()));
	public static final Item PHOTO_LAPTOP_ITEM = Registry.register(Registries.ITEM, ShutterRigMod.id("photo_laptop"),
			new BlockItem(PHOTO_LAPTOP, new Item.Settings()));
	public static final ScreenHandlerType<com.shutter_rig.photo.LaptopScreenHandler> LAPTOP_SCREEN = Registry.register(Registries.SCREEN_HANDLER,
			ShutterRigMod.id("photo_laptop"), new ScreenHandlerType<>(com.shutter_rig.photo.LaptopScreenHandler::new, FeatureFlags.VANILLA_FEATURES));

	private ModBlocks() {
	}

	public static void register() {
	}
}
```

## `src/main/java/com/shutter_rig/workbench/OpticsWorkbenchBlock.java`

```java
package com.shutter_rig.workbench;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.HorizontalFacingBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.screen.NamedScreenHandlerFactory;
import net.minecraft.screen.ScreenHandlerContext;
import net.minecraft.screen.SimpleNamedScreenHandlerFactory;
import net.minecraft.state.StateManager;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

/**
 * 광학 작업대. 우클릭하면 제작 화면이 열리고, 재료는 플레이어 인벤토리에서 바로 씁니다 (블록 안에 보관 없음).
 * 앞면(서랍)이 설치한 사람 쪽을 봅니다.
 */
public class OpticsWorkbenchBlock extends HorizontalFacingBlock {
	private static final Text TITLE = Text.translatable("container.shutter_rig.optics_workbench");
	private static final VoxelShape BASE = Block.createCuboidShape(0, 0, 0, 16, 12.6, 16);
	private static final VoxelShape NORTH = VoxelShapes.union(BASE, Block.createCuboidShape(0, 12.6, 14.4, 16, 16, 15.6));
	private static final VoxelShape SOUTH = VoxelShapes.union(BASE, Block.createCuboidShape(0, 12.6, 0.4, 16, 16, 1.6));
	private static final VoxelShape EAST = VoxelShapes.union(BASE, Block.createCuboidShape(0.4, 12.6, 0, 1.6, 16, 16));
	private static final VoxelShape WEST = VoxelShapes.union(BASE, Block.createCuboidShape(14.4, 12.6, 0, 15.6, 16, 16));

	public OpticsWorkbenchBlock(Settings settings) {
		super(settings);
		this.setDefaultState(this.stateManager.getDefaultState().with(FACING, Direction.NORTH));
	}

	@Override
	protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
		builder.add(FACING);
	}

	@Override
	public BlockState getPlacementState(ItemPlacementContext ctx) {
		return this.getDefaultState().with(FACING, ctx.getHorizontalPlayerFacing().getOpposite());
	}

	@Override
	public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
		return switch (state.get(FACING)) {
			case SOUTH -> SOUTH;
			case EAST -> EAST;
			case WEST -> WEST;
			default -> NORTH;
		};
	}

	@Override
	public ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, Hand hand, BlockHitResult hit) {
		if (!world.isClient) {
			player.openHandledScreen(state.createScreenHandlerFactory(world, pos));
		}
		return ActionResult.success(world.isClient);
	}

	@Override
	public NamedScreenHandlerFactory createScreenHandlerFactory(BlockState state, World world, BlockPos pos) {
		return new SimpleNamedScreenHandlerFactory((syncId, inventory, player) ->
				new WorkbenchScreenHandler(syncId, inventory, ScreenHandlerContext.create(world, pos)), TITLE);
	}
}
```

## `src/main/java/com/shutter_rig/workbench/WorkbenchScreenHandler.java`

```java
package com.shutter_rig.workbench;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ScreenHandlerContext;

import com.shutter_rig.ModBlocks;

/** 칸 없는 화면 핸들러: 서버가 "작업대 앞에 있는지"를 확인하는 용도. 제작은 workbench_craft 패킷으로. */
public class WorkbenchScreenHandler extends ScreenHandler {
	private final ScreenHandlerContext context;

	public WorkbenchScreenHandler(int syncId, PlayerInventory inventory) {
		this(syncId, inventory, ScreenHandlerContext.EMPTY);
	}

	public WorkbenchScreenHandler(int syncId, PlayerInventory inventory, ScreenHandlerContext context) {
		super(ModBlocks.WORKBENCH_SCREEN, syncId);
		this.context = context;
	}

	@Override
	public ItemStack quickMove(PlayerEntity player, int slot) {
		return ItemStack.EMPTY;
	}

	@Override
	public boolean canUse(PlayerEntity player) {
		return canUse(this.context, player, ModBlocks.OPTICS_WORKBENCH);
	}
}
```

## `src/main/java/com/shutter_rig/workbench/WorkbenchRecipes.java`

```java
package com.shutter_rig.workbench;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.text.Text;

import com.shutter_rig.ModItems;
import com.shutter_rig.ModSounds;
import com.shutter_rig.RigState;

/**
 * 광학 작업대 레시피 (서버·클라이언트 공용, 코드로 정의).
 *
 * <p>재료는 광물 위주: 철·구리·금 주괴, 석영, 자수정, 레드스톤, 청금석, 에메랄드, 발광석, 다이아몬드, 석탄.
 * 부품(렌즈 엘리먼트·셔터 유닛·이미지 센서 등)을 먼저 만들고, 그것으로 바디·부착물을 만드는 2단계 구조입니다.
 */
public final class WorkbenchRecipes {
	public enum Category {
		BODY("body"), LENS("lens"), FLASH("flash"), GRIP("grip"), FINDER("finder"), FILTER("filter"), PARTS("parts");

		public final String key;

		Category(String key) {
			this.key = key;
		}

		public Text title() {
			return Text.translatable("workbench.shutter_rig.category." + this.key);
		}
	}

	public record Ingredient(Item item, int count) {
	}

	public record Recipe(String id, Category category, Item result, int count, List<Ingredient> ingredients) {
		public ItemStack resultStack() {
			ItemStack s = new ItemStack(this.result, this.count);
			if (this.result instanceof com.shutter_rig.CameraBodyItem) {
				RigState.ensureInitialized(s);   // 바디에는 기본 렌즈(18-50)가 끼워져 나옴
			}
			return s;
		}
	}

	private static final Map<String, Recipe> BY_ID = new LinkedHashMap<>();
	private static List<Recipe> all;

	private WorkbenchRecipes() {
	}

	private static void add(Category cat, Item result, int count, Object... pairs) {
		List<Ingredient> list = new ArrayList<>();
		for (int i = 0; i < pairs.length; i += 2) {
			list.add(new Ingredient((Item) pairs[i], (Integer) pairs[i + 1]));
		}
		String id = net.minecraft.registry.Registries.ITEM.getId(result).getPath();
		BY_ID.put(id, new Recipe(id, cat, result, count, List.copyOf(list)));
	}

	private static synchronized void ensure() {
		if (all != null) {
			return;
		}
		// --- 부품 -----------------------------------------------------------------------------
		add(Category.PARTS, ModItems.OPTICAL_GLASS_BLANK, 2, Items.GLASS, 2, Items.QUARTZ, 1);
		add(Category.PARTS, ModItems.LENS_ELEMENT, 1, ModItems.OPTICAL_GLASS_BLANK, 1, Items.AMETHYST_SHARD, 1);
		add(Category.PARTS, ModItems.APERTURE_BLADE, 4, Items.IRON_INGOT, 1, Items.COAL, 1);
		add(Category.PARTS, ModItems.LENS_HELICOID, 2, Items.COPPER_INGOT, 2, Items.GOLD_NUGGET, 3);
		add(Category.PARTS, ModItems.SHUTTER_UNIT, 1, Items.IRON_INGOT, 2, ModItems.APERTURE_BLADE, 4, Items.REDSTONE, 2);
		add(Category.PARTS, ModItems.IMAGE_SENSOR, 1, Items.QUARTZ, 2, Items.GOLD_INGOT, 1, Items.REDSTONE, 1,
				Items.EMERALD, 1, Items.LAPIS_LAZULI, 1);   // 빨강·초록·파랑 컬러 필터
		// --- 바디 -----------------------------------------------------------------------------
		add(Category.BODY, ModItems.CAMERA_BODY, 1, Items.IRON_INGOT, 6, Items.COPPER_INGOT, 2, ModItems.SHUTTER_UNIT, 1,
				ModItems.IMAGE_SENSOR, 1, Items.TINTED_GLASS, 1, Items.DIAMOND, 1, Items.COAL, 2);
		add(Category.BODY, ModItems.CAMERA_BODY_FF, 1, Items.IRON_INGOT, 8, Items.COPPER_INGOT, 2, ModItems.SHUTTER_UNIT, 1,
				ModItems.IMAGE_SENSOR, 2, Items.TINTED_GLASS, 1, Items.DIAMOND, 2, Items.COAL, 2);
		add(Category.BODY, ModItems.CAMERA_BODY_VLOG, 1, Items.IRON_INGOT, 4, Items.COPPER_INGOT, 3, ModItems.SHUTTER_UNIT, 1,
				ModItems.IMAGE_SENSOR, 1, Items.REDSTONE, 4, Items.COAL, 2);
		add(Category.BODY, ModItems.CAMERA_BODY_FILM, 1, Items.IRON_INGOT, 6, Items.GOLD_INGOT, 2, ModItems.SHUTTER_UNIT, 2,
				ModItems.IMAGE_SENSOR, 2, Items.LEATHER, 2, Items.DIAMOND, 1);
		add(Category.BODY, ModItems.CAMERA_BODY_CINE, 1, Items.IRON_INGOT, 12, Items.COPPER_INGOT, 4, ModItems.SHUTTER_UNIT, 1,
				ModItems.IMAGE_SENSOR, 2, Items.DIAMOND, 2, Items.REDSTONE, 6, Items.COAL, 3);
		// --- 1.7.0 부품 ---------------------------------------------------------------------------
		add(Category.LENS, ModItems.LENS_24_70, 1, ModItems.LENS_ELEMENT, 5, ModItems.LENS_HELICOID, 2, ModItems.APERTURE_BLADE, 3,
				Items.IRON_INGOT, 4, Items.GOLD_INGOT, 1, Items.COAL, 2);
		add(Category.LENS, ModItems.LENS_135, 1, ModItems.LENS_ELEMENT, 5, ModItems.LENS_HELICOID, 1, ModItems.APERTURE_BLADE, 4,
				Items.IRON_INGOT, 4, Items.DIAMOND, 1, Items.COAL, 2);
		add(Category.LENS, ModItems.LENS_TILT_SHIFT, 1, ModItems.LENS_ELEMENT, 4, ModItems.LENS_HELICOID, 2, ModItems.APERTURE_BLADE, 2,
				Items.IRON_INGOT, 5, Items.REDSTONE, 2);
		add(Category.LENS, ModItems.LENS_ANAMORPHIC, 1, ModItems.LENS_ELEMENT, 4, ModItems.LENS_HELICOID, 1, ModItems.APERTURE_BLADE, 2,
				Items.IRON_INGOT, 4, Items.LAPIS_LAZULI, 4, Items.AMETHYST_SHARD, 2);
		add(Category.LENS, ModItems.LENS_HELIOS, 1, ModItems.LENS_ELEMENT, 2, ModItems.LENS_HELICOID, 1, ModItems.APERTURE_BLADE, 2,
				Items.IRON_INGOT, 2, Items.COPPER_INGOT, 1);
		add(Category.FLASH, ModItems.FLASH_SOFTBOX, 1, ModItems.FLASH_SPEEDLITE, 1, Items.WHITE_WOOL, 2, Items.STICK, 2);
		add(Category.FLASH, ModItems.MIC_SHOTGUN, 1, Items.IRON_INGOT, 2, Items.COPPER_INGOT, 2, Items.REDSTONE, 2, Items.GRAY_WOOL, 1);
		add(Category.GRIP, ModItems.GRIP_GIMBAL, 1, Items.IRON_INGOT, 6, Items.REDSTONE, 6, Items.COPPER_INGOT, 4, Items.GOLD_INGOT, 1);
		add(Category.GRIP, ModItems.GRIP_WOOD, 1, Items.DARK_OAK_PLANKS, 3, Items.IRON_INGOT, 1);
		add(Category.FINDER, ModItems.MONITOR_7IN, 1, ModItems.MONITOR_FIELD, 1, Items.GLASS_PANE, 2, Items.IRON_INGOT, 2, Items.REDSTONE, 2);
		add(Category.FILTER, ModItems.FILTER_MIST, 1, ModItems.OPTICAL_GLASS_BLANK, 1, Items.IRON_NUGGET, 4, Items.BONE_MEAL, 1);
		add(Category.FILTER, ModItems.FILTER_VND, 1, ModItems.OPTICAL_GLASS_BLANK, 2, Items.IRON_NUGGET, 6, Items.COAL, 2);
		add(Category.FILTER, ModItems.FILTER_RED, 1, ModItems.OPTICAL_GLASS_BLANK, 1, Items.IRON_NUGGET, 4, Items.RED_DYE, 2);
		// --- SD 카드 · 앨범 · 노트북 -------------------------------------------------------------
		add(Category.PARTS, ModItems.SD_CARD_16, 1, Items.COPPER_INGOT, 1, Items.REDSTONE, 2, Items.GOLD_NUGGET, 2);
		add(Category.PARTS, ModItems.SD_CARD_64, 1, Items.COPPER_INGOT, 1, Items.REDSTONE, 4, Items.GOLD_INGOT, 1, Items.LAPIS_LAZULI, 2);
		add(Category.PARTS, ModItems.SD_CARD_256, 1, Items.COPPER_INGOT, 2, Items.REDSTONE, 8, Items.GOLD_INGOT, 2, Items.DIAMOND, 1);
		add(Category.PARTS, ModItems.PHOTO_ALBUM, 1, Items.LEATHER, 2, Items.PAPER, 8, Items.STRING, 1);
		add(Category.PARTS, com.shutter_rig.ModBlocks.PHOTO_LAPTOP_ITEM, 1, Items.IRON_INGOT, 4, Items.GLASS_PANE, 2, Items.REDSTONE, 6,
				Items.COPPER_INGOT, 2, Items.QUARTZ, 2, Items.GLOWSTONE_DUST, 2);
		// --- 렌즈 -----------------------------------------------------------------------------
		add(Category.LENS, ModItems.LENS_SIGMA_18_50, 1, ModItems.LENS_ELEMENT, 2, ModItems.LENS_HELICOID, 1,
				ModItems.APERTURE_BLADE, 2, Items.IRON_INGOT, 2, Items.COAL, 1);
		add(Category.LENS, ModItems.LENS_WIDE, 1, ModItems.LENS_ELEMENT, 3, ModItems.LENS_HELICOID, 1,
				ModItems.APERTURE_BLADE, 2, Items.IRON_INGOT, 3, Items.COAL, 1);
		add(Category.LENS, ModItems.LENS_TELEPHOTO, 1, ModItems.LENS_ELEMENT, 4, ModItems.LENS_HELICOID, 2,
				ModItems.APERTURE_BLADE, 2, Items.IRON_INGOT, 4, Items.AMETHYST_SHARD, 2, Items.COAL, 2);
		add(Category.LENS, ModItems.LENS_MACRO, 1, ModItems.LENS_ELEMENT, 2, ModItems.LENS_HELICOID, 1,
				ModItems.APERTURE_BLADE, 2, Items.QUARTZ, 4, Items.IRON_INGOT, 1);
		// --- 플래시 ---------------------------------------------------------------------------
		add(Category.FLASH, ModItems.FLASH_SPEEDLITE, 1, Items.GLOWSTONE_DUST, 4, Items.REDSTONE, 4, Items.GOLD_INGOT, 1,
				Items.COPPER_INGOT, 2, Items.IRON_INGOT, 2, Items.GLASS, 1, Items.COAL, 1);
		add(Category.FLASH, ModItems.FLASH_MINI, 1, Items.GLOWSTONE_DUST, 2, Items.REDSTONE, 2, Items.COPPER_INGOT, 1,
				Items.IRON_INGOT, 1, Items.GLASS, 1);
		// --- 그립 -----------------------------------------------------------------------------
		add(Category.GRIP, ModItems.GRIP_SHOOTING, 1, Items.IRON_INGOT, 3, Items.COPPER_INGOT, 2, Items.REDSTONE, 1,
				Items.LEATHER, 2);
		add(Category.GRIP, ModItems.GRIP_CAGE, 1, Items.IRON_INGOT, 8, Items.COAL, 2);
		add(Category.GRIP, ModItems.GRIP_CAGE_FULL, 1, Items.IRON_INGOT, 12, Items.COPPER_INGOT, 2, Items.COAL, 2, Items.RED_DYE, 1);
		// --- 파인더 ---------------------------------------------------------------------------
		add(Category.FINDER, ModItems.FINDER_LOUPE, 1, ModItems.LENS_ELEMENT, 1, Items.IRON_INGOT, 3, Items.COAL, 2,
				Items.LEATHER, 1);
		add(Category.FINDER, ModItems.FINDER_EYECUP, 1, Items.LEATHER, 3, Items.COAL, 1);
		// --- 1.4.0 추가 -------------------------------------------------------------------------
		add(Category.LENS, ModItems.LENS_PANCAKE, 1, ModItems.LENS_ELEMENT, 1, ModItems.APERTURE_BLADE, 2, Items.IRON_INGOT, 1, Items.COAL, 1);
		add(Category.LENS, ModItems.LENS_PORTRAIT, 1, ModItems.LENS_ELEMENT, 3, ModItems.LENS_HELICOID, 1, ModItems.APERTURE_BLADE, 4,
				Items.GOLD_INGOT, 1, Items.IRON_INGOT, 2, Items.COAL, 1);
		add(Category.LENS, ModItems.LENS_FISHEYE, 1, ModItems.LENS_ELEMENT, 3, ModItems.LENS_HELICOID, 1, ModItems.APERTURE_BLADE, 2,
				Items.AMETHYST_SHARD, 2, Items.IRON_INGOT, 2, Items.COAL, 1);
		add(Category.LENS, ModItems.LENS_SUPERZOOM, 1, ModItems.LENS_ELEMENT, 5, ModItems.LENS_HELICOID, 3, ModItems.APERTURE_BLADE, 2,
				Items.IRON_INGOT, 6, Items.QUARTZ, 4, Items.DIAMOND, 1);
		add(Category.FLASH, ModItems.FLASH_LED, 1, Items.GLOWSTONE_DUST, 6, Items.REDSTONE, 2, Items.COPPER_INGOT, 2, Items.IRON_INGOT, 1,
				Items.QUARTZ, 1);
		add(Category.FLASH, ModItems.FLASH_TRIGGER, 1, Items.REDSTONE, 3, Items.COPPER_INGOT, 1, Items.IRON_INGOT, 1,
				Items.GOLD_NUGGET, 2, Items.AMETHYST_SHARD, 1);
		add(Category.GRIP, ModItems.GRIP_BATTERY, 1, Items.IRON_INGOT, 4, Items.COPPER_INGOT, 2, Items.REDSTONE, 2, Items.GOLD_INGOT, 1,
				Items.COAL, 1);
		add(Category.GRIP, ModItems.GRIP_L_BRACKET, 1, Items.IRON_INGOT, 3, Items.COAL, 1);
		add(Category.FINDER, ModItems.FINDER_ANGLE, 1, ModItems.LENS_ELEMENT, 1, Items.QUARTZ, 1, Items.IRON_INGOT, 2, Items.COPPER_INGOT, 1,
				Items.LEATHER, 1);
		add(Category.FINDER, ModItems.FINDER_HOOD, 1, Items.LEATHER, 2, Items.IRON_INGOT, 1, Items.COAL, 2);
		add(Category.FINDER, ModItems.MONITOR_FIELD, 1, ModItems.IMAGE_SENSOR, 1, Items.GLASS_PANE, 2, Items.COPPER_INGOT, 4,
				Items.REDSTONE, 4, Items.GLOWSTONE_DUST, 2, Items.IRON_INGOT, 3, Items.COAL, 2, Items.RED_DYE, 1);
		add(Category.FILTER, ModItems.FILTER_ND, 1, ModItems.OPTICAL_GLASS_BLANK, 1, Items.COAL, 2, Items.IRON_INGOT, 1);
		add(Category.FILTER, ModItems.FILTER_CPL, 1, ModItems.OPTICAL_GLASS_BLANK, 1, Items.AMETHYST_SHARD, 1, Items.LAPIS_LAZULI, 1,
				Items.IRON_INGOT, 1);
		add(Category.FILTER, ModItems.FILTER_STAR, 1, ModItems.OPTICAL_GLASS_BLANK, 1, Items.QUARTZ, 1, Items.GLOWSTONE_DUST, 1,
				Items.IRON_INGOT, 1);
		add(Category.FILTER, ModItems.FILTER_IR, 1, ModItems.OPTICAL_GLASS_BLANK, 1, Items.REDSTONE, 2, Items.COAL, 1, Items.IRON_INGOT, 1);
		all = Collections.unmodifiableList(new ArrayList<>(BY_ID.values()));
	}

	public static List<Recipe> all() {
		ensure();
		return all;
	}

	public static List<Recipe> of(Category category) {
		List<Recipe> out = new ArrayList<>();
		for (Recipe r : all()) {
			if (r.category() == category) {
				out.add(r);
			}
		}
		return out;
	}

	public static Recipe byId(String id) {
		ensure();
		return BY_ID.get(id);
	}

	// ------------------------------------------------------------------------------------------
	// 인벤토리 계산 (메인 36칸 + 왼손)

	public static int count(PlayerInventory inv, Item item) {
		int n = 0;
		for (int i = 0; i < PlayerInventory.MAIN_SIZE; i++) {
			ItemStack s = inv.getStack(i);
			if (s.isOf(item)) {
				n += s.getCount();
			}
		}
		ItemStack off = inv.getStack(PlayerInventory.OFF_HAND_SLOT);
		return off.isOf(item) ? n + off.getCount() : n;
	}

	public static boolean canCraft(PlayerEntity player, Recipe r) {
		if (player.getAbilities().creativeMode) {
			return true;
		}
		for (Ingredient ing : r.ingredients()) {
			if (count(player.getInventory(), ing.item()) < ing.count()) {
				return false;
			}
		}
		return true;
	}

	private static void consume(PlayerInventory inv, Item item, int amount) {
		int left = amount;
		for (int i = 0; i < PlayerInventory.MAIN_SIZE && left > 0; i++) {
			left -= take(inv, i, item, left);
		}
		if (left > 0) {
			take(inv, PlayerInventory.OFF_HAND_SLOT, item, left);
		}
	}

	private static int take(PlayerInventory inv, int slot, Item item, int max) {
		ItemStack s = inv.getStack(slot);
		if (!s.isOf(item)) {
			return 0;
		}
		int n = Math.min(max, s.getCount());
		s.decrement(n);
		return n;
	}

	/**
	 * 서버: 작업대 화면이 열려 있고 재료가 충분하면 times 번 제작. 크리에이티브는 재료 없이 제작.
	 * @return 실제로 만든 횟수
	 */
	public static int craft(ServerPlayerEntity player, String id, int times) {
		Recipe r = byId(id);
		if (r == null || !(player.currentScreenHandler instanceof WorkbenchScreenHandler h) || !h.canUse(player)) {
			return 0;
		}
		int made = 0;
		for (int t = 0; t < Math.max(1, Math.min(times, 16)); t++) {
			if (!canCraft(player, r)) {
				break;
			}
			if (!player.getAbilities().creativeMode) {
				for (Ingredient ing : r.ingredients()) {
					consume(player.getInventory(), ing.item(), ing.count());
				}
			}
			player.getInventory().offerOrDrop(r.resultStack());
			made++;
		}
		if (made > 0) {
			player.getInventory().markDirty();
			player.getWorld().playSound(null, player.getX(), player.getY(), player.getZ(), ModSounds.ATTACHMENT_SNAP,
					SoundCategory.BLOCKS, 0.8f, 0.9f + player.getRandom().nextFloat() * 0.2f);
		}
		return made;
	}
}
```

## `src/client/java/com/shutter_rig/client/ShutterRigClient.java`

```java
package com.shutter_rig.client;

import java.util.ArrayList;
import java.util.List;

import org.lwjgl.glfw.GLFW;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.particle.v1.ParticleFactoryRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.BuiltinItemRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.util.InputUtil;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

import com.shutter_rig.AttachmentItem;
import com.shutter_rig.AttachmentSlot;
import com.shutter_rig.SdCardItem;
import com.shutter_rig.CameraBodyItem;
import com.shutter_rig.ModItems;
import com.shutter_rig.ModPackets;
import com.shutter_rig.ModSounds;
import com.shutter_rig.RigState;
import com.shutter_rig.ShutterCaptureHandler;
import com.shutter_rig.ShutterRigMod;
import com.shutter_rig.client.anim.CameraAnimations;
import com.shutter_rig.ModBlocks;
import net.minecraft.client.gui.screen.ingame.HandledScreens;

/**
 * 클라이언트 진입점: 키 입력, 패킷 수신, 모델 로딩, 렌더러/HUD/파티클 등록.
 *
 * <p>키 (컨트롤 설정에서 변경 가능): R 촬영 · G 벌브(홀드) · C 부착물 GUI · J 공격/사진 모드.
 */
public final class ShutterRigClient implements ClientModInitializer {
	public static final String CATEGORY = "key.categories.shutter_rig";
	public static KeyBinding keyCapture;
	public static KeyBinding keyBulb;
	public static KeyBinding keyConfigure;
	public static KeyBinding keyMode;

	public static final Identifier BODY_MODEL = ShutterRigMod.id("item/rig/camera_body_base");

	private static boolean bulbKeyHeld;
	private static boolean wasAiming;
	private static boolean wasUsingCamera;

	@Override
	public void onInitializeClient() {
		keyCapture = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.shutter_rig.capture", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_R, CATEGORY));
		keyBulb = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.shutter_rig.bulb", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_G, CATEGORY));
		keyConfigure = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.shutter_rig.configure", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_C, CATEGORY));
		keyMode = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.shutter_rig.mode", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_J, CATEGORY));

		// 바디와 파츠를 별도 모델로 굽고, 렌더러가 소켓에 맞춰 조합합니다.
		ModelLoadingPlugin.register(context -> {
			List<Identifier> ids = new ArrayList<>();
			ids.add(BODY_MODEL);
			for (CameraBodyItem body : ModItems.BODIES) {
				ids.add(body.getBody().model);
			}
			for (AttachmentItem item : ModItems.ATTACHMENTS) {
				ids.add(item.getPartModel());
			}
			context.addModels(ids);
		});
		CameraBodyRenderer bodyRenderer = new CameraBodyRenderer();
		for (CameraBodyItem body : ModItems.BODIES) {
			BuiltinItemRendererRegistry.INSTANCE.register(body, bodyRenderer);
		}
		ParticleFactoryRegistry.getInstance().register(ShutterRigMod.FOCUS_BRACKET, FocusBracketParticle.Factory::new);

		HandledScreens.register(ModBlocks.WORKBENCH_SCREEN, WorkbenchScreen::new);
		// SD 카드 · 노트북 · 앨범 · 인화 사진
		HandledScreens.register(ModBlocks.LAPTOP_SCREEN, com.shutter_rig.client.photo.LaptopScreen::new);
		com.shutter_rig.photo.AlbumItem.clientOpener = hand -> net.minecraft.client.MinecraftClient.getInstance()
				.setScreen(new com.shutter_rig.client.photo.AlbumScreen(hand));
		BuiltinItemRendererRegistry.INSTANCE.register(ModItems.PHOTO_PRINT, new com.shutter_rig.client.photo.PhotoPrintRenderer());
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(com.shutter_rig.photo.PhotoStore.DATA,
				(client, handler, buf, sender) -> {
					java.util.UUID id = buf.readUuid();
					boolean found = buf.readBoolean();
					byte[] data = found ? buf.readByteArray(com.shutter_rig.photo.PhotoStore.MAX_BYTES) : null;
					com.shutter_rig.client.photo.PhotoCache.onData(client, id, found, data);
				});
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(com.shutter_rig.photo.PhotoStore.SAVED,
				(client, handler, buf, sender) -> buf.readUuid());
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((handler, client) ->
				client.execute(com.shutter_rig.client.photo.PhotoCache::clear));
		CameraAnimations.init();   // playerAnimator: 카메라 든 자세·조준·벌브·반동
		HudRenderCallback.EVENT.register(ClientRigHud::render);
		ClientTickEvents.END_CLIENT_TICK.register(ShutterRigClient::tick);
		// 바닐라는 아이템 사용(우클릭 홀드 = 줌) 중 좌클릭 입력을 그냥 버림 → 그 전에 가로채서 셔터로
		ClientTickEvents.START_CLIENT_TICK.register(client -> {
			if (client.player == null || client.currentScreen != null || !isHoldingCamera(client)) {
				return;
			}
			// 연사: 좌클릭을 누르고 있으면 쿨다운이 끝날 때마다 계속 촬영 (공격 모드, 연사 가능한 바디만)
			ItemStack held = ClientRigState.heldCamera(client.player);
			if (client.options.attackKey.isPressed() && !held.isEmpty() && !client.player.isSpectator() && RigState.body(held).burst
					&& RigState.getMode(held) == RigState.Mode.ATTACK && ClientRigState.cooldownRemaining() <= 0
					&& ClientRigState.bulbCharge < 0.0f && System.nanoTime() - ClientRigState.lastShotNanos > 120_000_000L) {
				onShutterPressed(client);
			}
			if (!client.player.isUsingItem()) {
				return;
			}
			if (client.options.attackKey.wasPressed()) {
				while (client.options.attackKey.wasPressed()) {
					// 한 틱에 여러 번 눌려도 셔터는 한 번 (쿨다운은 서버가 판정)
				}
				interceptAttack(client);
			}
		});
		WorldRenderEvents.END.register(context -> {
			MonitorFeed.capture(MinecraftClient.getInstance());
			PhotoCapture.onWorldRenderEnd();
		});
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ClientRigState.reset());

		ClientPlayNetworking.registerGlobalReceiver(ModPackets.SYNC_STATE, (client, handler, buf, sender) -> {
			float exposure = buf.readFloat();
			int remaining = buf.readVarInt();
			int total = buf.readVarInt();
			float bulb = buf.readFloat();
			client.execute(() -> {
				ClientRigState.exposure = exposure;
				ClientRigState.cooldownEnd = ClientRigState.ticks + remaining;
				ClientRigState.cooldownTotal = total;
				ClientRigState.bulbCharge = bulb;
			});
		});
		ClientPlayNetworking.registerGlobalReceiver(ModPackets.CAPTURE_FX, (client, handler, buf, sender) -> {
			ModPackets.CaptureFx fx = ModPackets.CaptureFx.read(buf);
			client.execute(() -> CaptureEffects.play(client, fx));
		});
	}

	// ------------------------------------------------------------------------------------------

	public static boolean isHoldingCamera(MinecraftClient client) {
		return client.player != null && client.player.getMainHandStack().getItem() instanceof CameraBodyItem;
	}

	/** MinecraftClientMixin 에서 호출: 좌클릭을 셔터로 바꿉니다. true 면 바닐라 공격 취소. */
	public static boolean interceptAttack(MinecraftClient client) {
		if (!isHoldingCamera(client) || client.player.isSpectator()) {
			return false;
		}
		onShutterPressed(client);
		return true;
	}

	private static void tick(MinecraftClient client) {
		ClientPlayerEntity player = client.player;
		ClientRigState.ticks++;
		CameraAnimations.tick(client);
		ClientRigState.updateRenderRange(client.player);
		if (player == null) {
			return;
		}
		ItemStack cam = ClientRigState.heldCamera(player);
		boolean holding = !cam.isEmpty();
		boolean free = client.currentScreen == null;

		while (keyCapture.wasPressed()) {
			if (holding && free) {
				onShutterPressed(client);
			}
		}
		while (keyMode.wasPressed()) {
			if (holding && free) {
				ClientPlayNetworking.send(ModPackets.TOGGLE_MODE, PacketByteBufs.empty());
			}
		}
		while (keyConfigure.wasPressed()) {
			if (holding && free) {
				client.setScreen(new RigAttachmentScreen());
			}
		}

		// G 벌브 (홀드 → 떼기)
		boolean gDown = holding && free && keyBulb.isPressed();
		if (gDown && !bulbKeyHeld) {
			bulbKeyHeld = true;
			onBulbPressed(client, cam);
		} else if (!gDown && bulbKeyHeld) {
			bulbKeyHeld = false;
			onBulbReleased(client, cam);
		}

		// 조준 (우클릭 홀드)
		boolean usingCam = holding && player.isUsingItem() && player.getActiveItem().getItem() instanceof CameraBodyItem;
		boolean aimNow = usingCam && !player.isSneaking() && client.options.getPerspective().isFirstPerson();
		ClientRigState.aimingNow = aimNow;
		ClientRigState.prevAim = ClientRigState.aim;
		ClientRigState.aim = Math.max(0.0f, Math.min(1.0f, ClientRigState.aim + (aimNow ? 0.25f : -0.34f)));
		if (aimNow && !wasAiming) {
			client.getSoundManager().play(PositionedSoundInstance.master(ModSounds.LENS_ZOOM, 1.15f, 0.3f));
		}
		wasAiming = aimNow;

		// 사진 모드: Shift + 우클릭 홀드 = 장노출 사진
		boolean photo = holding && RigState.getMode(cam) == RigState.Mode.PHOTO;
		if (usingCam && player.isSneaking() && photo && !wasUsingCamera && !ClientRigState.photoBulbHolding) {
			ClientRigState.photoBulbHolding = true;
			ClientRigState.photoBulbStart = ClientRigState.ticks;
			client.getSoundManager().play(PositionedSoundInstance.master(ModSounds.SHUTTER_FOCUS_BEEP, 0.8f, 0.4f));
		} else if (ClientRigState.photoBulbHolding && !usingCam && !bulbKeyHeld) {
			ClientRigState.photoBulbHolding = false;
			if (photo) {
				takePhoto(client, cam, (ClientRigState.ticks - ClientRigState.photoBulbStart) / 20.0f);
			}
		}
		wasUsingCamera = usingCam;

		if (holding) {
			ClientRigState.updateAf(client, cam, RigState.stats(cam));
		} else {
			ClientRigState.AF.clear();
			ClientRigState.centerLocked = false;
		}
	}

	// ------------------------------------------------------------------------------------------
	// 셔터

	public static void onShutterPressed(MinecraftClient client) {
		ClientPlayerEntity player = client.player;
		ItemStack cam = ClientRigState.heldCamera(player);
		if (cam.isEmpty()) {
			return;
		}
		RigState.Stats stats = RigState.stats(cam);
		if (!stats.hasLens) {
			player.sendMessage(Text.translatable("message.shutter_rig.no_lens").formatted(Formatting.RED), true);
			return;
		}
		if (ClientRigState.cooldownRemaining() > 0 || ClientRigState.bulbCharge >= 0.0f) {
			return;
		}
		RigState.Mode mode = RigState.getMode(cam);
		if (mode == RigState.Mode.PHOTO) {
			takePhoto(client, cam, 0.0f);
			return;
		}
		float focal = ClientRigState.focal(stats);
		client.getSoundManager().play(PositionedSoundInstance.master(ModSounds.SHUTTER_CLICK, 1.0f, 0.9f));
		ClientRigState.lastShotNanos = System.nanoTime();
		ClientRigState.flash(stats.hasFlash ? 0.85f : 0.42f, 80);
		ClientRigState.cooldownEnd = ClientRigState.ticks + stats.cooldownTicks;   // 예측 (서버 sync 로 보정)
		ClientRigState.cooldownTotal = stats.cooldownTicks;
		sendCapture(RigState.Mode.ATTACK, focal);
	}

	private static void takePhoto(MinecraftClient client, ItemStack cam, float longExposureSeconds) {
		RigState.Stats stats = RigState.stats(cam);
		if (!stats.hasLens) {
			return;
		}
		ItemStack card = RigState.get(cam, AttachmentSlot.CARD);
		if (card.isEmpty()) {
			client.player.sendMessage(Text.translatable("message.shutter_rig.no_card").formatted(Formatting.RED), true);
			return;
		}
		if (SdCardItem.free(card) <= 0) {
			client.player.sendMessage(Text.translatable("message.shutter_rig.card_full").formatted(Formatting.RED), true);
			return;
		}
		if (ClientRigState.cooldownRemaining() > 0) {
			return;
		}
		float focal = ClientRigState.focal(stats);
		client.getSoundManager().play(PositionedSoundInstance.master(ModSounds.SHUTTER_CLICK, 1.0f, 0.9f));
		ClientRigState.lastShotNanos = System.nanoTime();
		ClientRigState.cooldownEnd = ClientRigState.ticks + ShutterCaptureHandler.PHOTO_COOLDOWN;
		ClientRigState.cooldownTotal = ShutterCaptureHandler.PHOTO_COOLDOWN;
		PhotoCapture.request(stats, focal, longExposureSeconds, RigState.getShutterCount(cam) + 1);
		sendCapture(RigState.Mode.PHOTO, focal);
	}

	private static void sendCapture(RigState.Mode mode, float focal) {
		PacketByteBuf buf = PacketByteBufs.create();
		buf.writeByte(mode.ordinal());
		buf.writeFloat(focal);
		ClientPlayNetworking.send(ModPackets.SHUTTER_CAPTURE, buf);
	}

	private static void onBulbPressed(MinecraftClient client, ItemStack cam) {
		if (RigState.getMode(cam) == RigState.Mode.PHOTO) {
			ClientRigState.photoBulbHolding = true;
			ClientRigState.photoBulbStart = ClientRigState.ticks;
			client.getSoundManager().play(PositionedSoundInstance.master(ModSounds.SHUTTER_FOCUS_BEEP, 0.8f, 0.4f));
			return;
		}
		ClientPlayNetworking.send(ModPackets.BULB_START, PacketByteBufs.empty());
	}

	private static void onBulbReleased(MinecraftClient client, ItemStack cam) {
		if (ClientRigState.photoBulbHolding) {
			ClientRigState.photoBulbHolding = false;
			if (!cam.isEmpty() && RigState.getMode(cam) == RigState.Mode.PHOTO) {
				takePhoto(client, cam, (ClientRigState.ticks - ClientRigState.photoBulbStart) / 20.0f);
			}
			return;
		}
		ClientPlayNetworking.send(ModPackets.BULB_RELEASE, PacketByteBufs.empty());
	}
}
```

## `src/client/java/com/shutter_rig/client/ClientRigHud.java`

```java
package com.shutter_rig.client;

import java.util.Locale;

import com.mojang.blaze3d.systems.RenderSystem;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import com.shutter_rig.AttachmentSlot;
import com.shutter_rig.FrameMath;
import com.shutter_rig.RigState;

/**
 * 촬영 HUD.
 *
 * <ul>
 *   <li>캡처 프레임: 렌즈 화각(3:2)을 현재 화면 화각에 맞춰 그대로 그립니다. 프레임 안 = 판정 영역.</li>
 *   <li>중앙 초점 브라켓 [ ] : 크리티컬 영역. 대상이 들어오면 앰버색.</li>
 *   <li>AF 박스: 조준 중(또는 루페 장착 시) 프레임 안의 생물 추적.</li>
 *   <li>조준 중: 레터박스, 3분할선, EVF 상단 노출 정보.</li>
 *   <li>오른쪽 아래 정보 패널: 모드, 초점거리·줌 배율, 노출 게이지, 장착 조합, 셔터 카운트.</li>
 *   <li>십자선 아래 쿨다운 막대, 벌브 충전 막대, 화이트 플래시, 사진 리뷰 썸네일.</li>
 * </ul>
 */
public final class ClientRigHud {
	private static final int WHITE = 0xFFE8EAED;
	private static final int DIM = 0xFF8B9199;
	private static final int FAINT = 0xFF4A4F56;
	private static final int ACCENT = 0xFFF2A93B;
	private static final int RED = 0xFFE25A4E;
	private static final int CYAN = 0xFF86CFE0;
	private static final int PANEL = 0x9A0D0E10;
	private static final String[] SHUTTERS = {"1/15", "1/30", "1/60", "1/125", "1/250", "1/500", "1/1000", "1/2000"};

	/** 이번 프레임 중앙 브라켓 아래 끝 (cy 기준 픽셀). 프레임을 안 그리면 -1. */
	private static int bracketBottom = -1;

	private ClientRigHud() {
	}

	/** 1인칭 + 렌즈 장착 + 화면 없음 = 카메라 프레임이 중앙 표시를 대신함 → 바닐라 십자선 숨김. */
	public static boolean replacesCrosshair() {
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc.player == null || mc.options.hudHidden || mc.currentScreen != null
				|| !mc.options.getPerspective().isFirstPerson()) {
			return false;
		}
		ItemStack cam = ClientRigState.heldCamera(mc.player);
		return !cam.isEmpty() && RigState.attachment(cam, AttachmentSlot.LENS) != null;
	}

	public static void render(DrawContext ctx, float tickDelta) {
		MinecraftClient mc = MinecraftClient.getInstance();
		int w = ctx.getScaledWindowWidth();
		int h = ctx.getScaledWindowHeight();
		if (mc.player != null && !mc.options.hudHidden) {
			ItemStack cam = ClientRigState.heldCamera(mc.player);
			if (!cam.isEmpty()) {
				drawRig(ctx, mc, cam, w, h, tickDelta);
			}
			drawReview(ctx, mc, w, h);
		}
		float flash = ClientRigState.flashAlpha();
		if (flash > 0.003f) {
			ctx.fill(0, 0, w, h, argb(flash, 0xFFFFFF));
		}
	}

	private static void drawRig(DrawContext ctx, MinecraftClient mc, ItemStack cam, int w, int h, float tickDelta) {
		RigState.Stats st = RigState.stats(cam);
		RigState.Mode mode = RigState.getMode(cam);
		float focal = ClientRigState.focal(st);
		float aim = ClientRigState.aimDelta(tickDelta);
		boolean firstPerson = mc.options.getPerspective().isFirstPerson();
		bracketBottom = -1;
		if (st.hasLens && firstPerson && mc.currentScreen == null) {
			drawFrame(ctx, mc, st, mode, focal, aim, w, h, tickDelta);
		}
		drawPanel(ctx, mc, cam, st, mode, focal, w, h);
		drawCooldown(ctx, w, h, tickDelta);
		drawBulb(ctx, mc, st, w, h);
	}

	// ------------------------------------------------------------------------------------------
	// 프레임 / 브라켓 / AF

	private static void drawFrame(DrawContext ctx, MinecraftClient mc, RigState.Stats st, RigState.Mode mode, float focal, float aim,
			int w, int h, float tickDelta) {
		boolean aiming = aim > 0.5f;
		double screenHalf = Math.tan(Math.toRadians(ClientRigState.lastWorldFov * 0.5));
		double lensHalf = FrameMath.halfTanV(st.frameFocal(focal) * (aiming ? st.aimMagnification : 1.0f));
		int cx = w / 2;
		int cy = h / 2;
		int hh = (int) Math.min(h / 2.0 - 1, lensHalf / screenHalf * h / 2.0);
		int hw = (int) Math.min(w / 2.0 - 1, hh * FrameMath.ASPECT);
		float alpha = MathHelper.lerp(aim, 0.38f, 0.95f);
		int line = argb(alpha, 0xFFFFFF);

		if (aim > 0.02f) {
			int mask = argb(0.58f * aim, 0x000000);
			ctx.fill(0, 0, w, cy - hh, mask);
			ctx.fill(0, cy + hh, w, h, mask);
			ctx.fill(0, cy - hh, cx - hw, cy + hh, mask);
			ctx.fill(cx + hw, cy - hh, w, cy + hh, mask);
		}
		if (aim > 0.3f) {
			int third = argb(0.16f * aim, 0xFFFFFF);
			for (int i = 1; i <= 2; i++) {
				int x = cx - hw + (2 * hw * i) / 3;
				int y = cy - hh + (2 * hh * i) / 3;
				ctx.fill(x, cy - hh, x + 1, cy + hh, third);
				ctx.fill(cx - hw, y, cx + hw, y + 1, third);
			}
		}
		// 프레임 모서리 눈금
		int tick = Math.max(6, Math.min(14, hh / 5));
		corner(ctx, cx - hw, cy - hh, tick, 1, 1, line);
		corner(ctx, cx + hw - 1, cy - hh, tick, -1, 1, line);
		corner(ctx, cx - hw, cy + hh - 1, tick, 1, -1, line);
		corner(ctx, cx + hw - 1, cy + hh - 1, tick, -1, -1, line);

		// 중앙 초점 브라켓
		int rc = Math.max(6, (int) (st.centerRadius(ClientRigState.aimingNow) * hh));
		int bc = ClientRigState.centerLocked ? ACCENT : line;
		int arm = Math.max(3, rc / 3);
		int half = Math.max(4, (int) (rc * 0.7));
		ctx.fill(cx - rc, cy - half, cx - rc + 1, cy + half + 1, bc);
		ctx.fill(cx - rc, cy - half, cx - rc + arm, cy - half + 1, bc);
		ctx.fill(cx - rc, cy + half, cx - rc + arm, cy + half + 1, bc);
		ctx.fill(cx + rc, cy - half, cx + rc + 1, cy + half + 1, bc);
		ctx.fill(cx + rc - arm + 1, cy - half, cx + rc + 1, cy - half + 1, bc);
		ctx.fill(cx + rc - arm + 1, cy + half, cx + rc + 1, cy + half + 1, bc);
		bracketBottom = half;
		// 바닐라 십자선 대신 가운데 점 (가는 십자 + 가운데 비움: 겨냥 대상이 가려지지 않게)
		int dot = ClientRigState.centerLocked ? ACCENT : argb(Math.max(alpha, 0.7f), 0xFFFFFF);
		ctx.fill(cx, cy, cx + 1, cy + 1, dot);
		int g = argb(Math.max(alpha, 0.55f) * 0.6f, 0xFFFFFF);
		ctx.fill(cx - 3, cy, cx - 1, cy + 1, g);
		ctx.fill(cx + 2, cy, cx + 4, cy + 1, g);
		ctx.fill(cx, cy - 3, cx + 1, cy - 1, g);
		ctx.fill(cx, cy + 2, cx + 1, cy + 4, g);

		// AF 박스
		if (!ClientRigState.AF.isEmpty()) {
			Camera camera = mc.gameRenderer.getCamera();
			Vec3d eye = camera.getPos();
			FrameMath.Basis basis = FrameMath.Basis.of(camera.getPitch(), camera.getYaw());
			TextRenderer tr = mc.textRenderer;
			for (ClientRigState.AfTarget t : ClientRigState.AF) {
				Entity e = t.entity();
				if (e.isRemoved()) {
					continue;
				}
				Vec3d p = e.getLerpedPos(tickDelta).add(0.0, e.getHeight() * 0.5, 0.0);
				FrameMath.Projection pr = FrameMath.project(eye, basis, p, screenHalf);
				if (pr.depth() <= 0.1) {
					continue;
				}
				int sx = cx + (int) (pr.nx() * h / 2.0);
				int sy = cy - (int) (pr.ny() * h / 2.0);
				int size = (int) MathHelper.clamp(e.getHeight() / pr.depth() / screenHalf * h / 2.0 * 0.55, 5, 90);
				int col = t.center() ? ACCENT : argb(0.85f * Math.max(alpha, 0.6f), 0xFFFFFF);
				int len = Math.max(3, size / 3);
				corner(ctx, sx - size, sy - size, len, 1, 1, col);
				corner(ctx, sx + size, sy - size, len, -1, 1, col);
				corner(ctx, sx - size, sy + size, len, 1, -1, col);
				corner(ctx, sx + size, sy + size, len, -1, -1, col);
				if (aiming) {
					small(ctx, tr, String.format(Locale.ROOT, "%.0fm", pr.depth()), sx - size, sy + size + 3, t.center() ? ACCENT : DIM);
				}
			}
		}

		// EVF 노출 정보 (조준 중)
		if (aim > 0.6f) {
			TextRenderer tr = mc.textRenderer;
			int a = argb(aim, 0xFFFFFF);
			int d = argb(aim * 0.75f, 0x9AA0A8);
			int light = mc.world == null ? 15 : mc.world.getLightLevel(mc.player.getBlockPos());
			int sIndex = MathHelper.clamp(light / 2, 0, SHUTTERS.length - 1);
			int iso = light < 4 ? 3200 : light < 8 ? 800 : light < 12 ? 400 : 100;
			int top = cy - hh + 5;
			int left = cx - hw + 6;
			int x = left;
			x = text(ctx, tr, String.format(Locale.ROOT, "F%.1f", st.apertureAt(focal)), x, top, a) + 10;
			x = text(ctx, tr, SHUTTERS[sIndex], x, top, a) + 10;
			text(ctx, tr, "ISO " + iso, x, top, d);
			String fl = String.format(Locale.ROOT, "%.0fmm", focal * (aiming ? st.aimMagnification : 1.0f));
			String eq = String.format(Locale.ROOT, "%.0f eq", FrameMath.equivalent35(st.frameFocal(focal)));
			int right = cx + hw - 6;
			text(ctx, tr, fl, right - tr.getWidth(fl), top, a);
			small(ctx, tr, eq, right - (int) (tr.getWidth(eq) * 0.75f), top + 10, d);
			int bottom = cy + hh - 13;
			String m = mode == RigState.Mode.ATTACK ? "ATK" : "PHOTO";
			text(ctx, tr, m, left, bottom, mode == RigState.Mode.ATTACK ? argb(aim, ACCENT & 0xFFFFFF) : argb(aim, CYAN & 0xFFFFFF));
			String exp = String.format(Locale.ROOT, "EXP %d", Math.round(ClientRigState.exposure));
			text(ctx, tr, exp, right - tr.getWidth(exp), bottom, d);
			if (st.isZoom()) {
				// 줌 위치 눈금 (화면 아래 가운데)
				int zw = Math.min(90, hw);
				int zy = cy + hh - 8;
				ctx.fill(cx - zw / 2, zy, cx + zw / 2, zy + 1, d);
				float zt = (focal - st.focalMin) / Math.max(1.0f, st.focalMax - st.focalMin);
				int zx = cx - zw / 2 + (int) (zt * zw);
				ctx.fill(zx - 1, zy - 3, zx + 1, zy + 4, a);
			}
		}
	}

	private static void corner(DrawContext ctx, int x, int y, int len, int dx, int dy, int color) {
		int x2 = x + dx * len;
		int y2 = y + dy * len;
		ctx.fill(Math.min(x, x2), y, Math.max(x, x2) + 1, y + 1, color);
		ctx.fill(x, Math.min(y, y2), x + 1, Math.max(y, y2) + 1, color);
	}

	// ------------------------------------------------------------------------------------------
	// 정보 패널

	private static void drawPanel(DrawContext ctx, MinecraftClient mc, ItemStack cam, RigState.Stats st, RigState.Mode mode, float focal,
			int w, int h) {
		TextRenderer tr = mc.textRenderer;
		int pw = 124;
		int ph = 48;
		int x0 = w - pw - 6;
		int y0 = h - ph - 6;
		if (x0 < w / 2 + 91 + 6) {
			// 좁은 화면: 핫바·배고픔·방어구·공기 줄(아래에서 ~59px) 위로 올림
			y0 = h - 59 - ph - 4;
		}
		int modeColor = mode == RigState.Mode.ATTACK ? ACCENT : CYAN;
		ctx.fill(x0, y0, x0 + pw, y0 + ph, PANEL);
		ctx.fill(x0, y0, x0 + 1, y0 + ph, modeColor);

		int x = x0 + 6;
		int y = y0 + 5;
		String m = mode == RigState.Mode.ATTACK ? "ATK" : "PHOTO";
		int mw = (int) (tr.getWidth(m) * 0.75f) + 6;
		outline(ctx, x, y - 1, mw, 8, modeColor);
		small(ctx, tr, m, x + 3, y + 1, modeColor);
		String lens = st.lens == null ? "NO LENS" : st.lens.getName().getString();
		int maxW = (int) ((pw - mw - 16) / 0.75f);
		if (tr.getWidth(lens) > maxW) {
			lens = tr.trimToWidth(lens, maxW - tr.getWidth("…")) + "…";
		}
		small(ctx, tr, lens, x + mw + 4, y + 1, st.lens == null ? RED : DIM);

		y += 11;
		if (st.hasLens) {
			int nx = text(ctx, tr, String.format(Locale.ROOT, "%.0fmm", focal), x, y, WHITE);
			nx = smallW(ctx, tr, String.format(Locale.ROOT, " ×%.1f", ClientRigState.zoomFactor(st)), nx + 2, y + 2, DIM);
			smallW(ctx, tr, String.format(Locale.ROOT, "  F%.1f  %.0fm", st.apertureAt(focal), st.rangeAt(focal)), nx, y + 2, DIM);
		} else {
			text(ctx, tr, "— — —", x, y, FAINT);
		}

		y += 12;
		small(ctx, tr, "EXP", x, y, DIM);
		int bx = x + 18;
		int bw = 66;
		ctx.fill(bx, y + 2, bx + bw, y + 4, 0x40FFFFFF);
		int fill = (int) (bw * MathHelper.clamp(ClientRigState.exposure / 100.0f, 0.0f, 1.0f));
		ctx.fill(bx, y + 2, bx + fill, y + 4, WHITE);
		if (ClientRigState.bulbCharge >= 0.0f) {
			int c = (int) (bw * MathHelper.clamp(ClientRigState.bulbCharge / 100.0f, 0.0f, 1.0f));
			ctx.fill(bx + Math.max(0, fill - c), y + 1, bx + fill, y + 5, RED);
		}
		small(ctx, tr, String.valueOf(Math.round(ClientRigState.exposure)), bx + bw + 4, y, DIM);

		y += 10;
		int gx = x;
		for (AttachmentSlot slot : AttachmentSlot.VALUES) {
			boolean on = ClientRigState.slotFilled(cam, slot);
			String g = switch (slot) {
				case LENS -> "L";
				case FLASH -> "F";
				case GRIP -> "G";
				case VIEWFINDER -> "V";
				case FILTER -> "O";
				case MONITOR -> "M";
				case CARD -> "S";
			};
			if (on) {
				ctx.fill(gx, y - 1, gx + 9, y + 8, 0x30FFFFFF);
			}
			outline(ctx, gx, y - 1, 9, 9, on ? WHITE : FAINT);
			small(ctx, tr, g, gx + 3, y + 1, on ? WHITE : FAINT);
			gx += 12;
		}
		String sc = String.format(Locale.ROOT, "#%04d", RigState.getShutterCount(cam) % 10000);
		small(ctx, tr, sc, x0 + pw - 6 - (int) (tr.getWidth(sc) * 0.75f), y + 1, DIM);
	}

	private static void drawCooldown(DrawContext ctx, int w, int h, float tickDelta) {
		float p = ClientRigState.cooldownProgress(tickDelta);
		if (p <= 0.0f) {
			return;
		}
		int cx = w / 2;
		int y = h / 2 + (bracketBottom >= 0 ? bracketBottom + 4 : 9);
		int bw = 22;
		ctx.fill(cx - bw / 2, y, cx + bw / 2, y + 1, 0x40FFFFFF);
		ctx.fill(cx - bw / 2, y, cx - bw / 2 + (int) (bw * p), y + 1, 0xDDFFFFFF);
	}

	private static void drawBulb(DrawContext ctx, MinecraftClient mc, RigState.Stats st, int w, int h) {
		TextRenderer tr = mc.textRenderer;
		int cx = w / 2;
		int y = h / 2 + (bracketBottom >= 0 ? bracketBottom + 8 : 16);
		if (ClientRigState.bulbCharge >= 0.0f) {
			float c = MathHelper.clamp(ClientRigState.bulbCharge / 100.0f, 0.0f, 1.0f);
			String label = String.format(Locale.ROOT, "BULB  %.0f  r %.1fm", ClientRigState.bulbCharge, st.bulbRadiusAt(c));
			small(ctx, tr, label, cx - (int) (tr.getWidth(label) * 0.375f), y, c >= 0.12f ? WHITE : DIM);
			int bw = 80;
			ctx.fill(cx - bw / 2, y + 9, cx + bw / 2, y + 11, 0x40FFFFFF);
			ctx.fill(cx - bw / 2, y + 9, cx - bw / 2 + (int) (bw * c), y + 11, lerpColor(c, ACCENT, RED));
			int min = cx - bw / 2 + (int) (bw * 0.12f);
			ctx.fill(min, y + 8, min + 1, y + 12, DIM);
		} else if (ClientRigState.photoBulbHolding) {
			float sec = (ClientRigState.ticks - ClientRigState.photoBulbStart) / 20.0f;
			float ev = Math.min(2.58f, sec * 1.2f);
			String label = String.format(Locale.ROOT, "LONG EXPOSURE  %.1fs  +%.1fEV", sec, ev);
			small(ctx, tr, label, cx - (int) (tr.getWidth(label) * 0.375f), y, CYAN);
		}
	}

	private static void drawReview(DrawContext ctx, MinecraftClient mc, int w, int h) {
		if (!PhotoCapture.reviewReady) {
			return;
		}
		float age = (System.nanoTime() - PhotoCapture.reviewStartNanos) / 1.0E9f;
		if (age > 3.4f) {
			return;
		}
		float alpha = age < 0.15f ? age / 0.15f : age > 2.8f ? 1.0f - (age - 2.8f) / 0.6f : 1.0f;
		int tw = Math.max(40, PhotoCapture.reviewWidth * 3 / 4);
		int th = Math.max(8, Math.round(tw / (float) FrameMath.ASPECT));
		int x = 8;
		int y = 8;
		ctx.fill(x - 1, y - 1, x + tw + 1, y + th + 1, argb(alpha, 0xF2F2F0));
		RenderSystem.enableBlend();
		RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, alpha);
		ctx.drawTexture(PhotoCapture.REVIEW_TEXTURE, x, y, tw, th, 0.0f, 0.0f, PhotoCapture.reviewWidth, PhotoCapture.reviewHeight,
				PhotoCapture.reviewWidth, PhotoCapture.reviewHeight);
		RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
		small(ctx, mc.textRenderer, PhotoCapture.reviewName, x, y + th + 4, argb(alpha * 0.9f, 0xC8CCD2));
	}

	// ------------------------------------------------------------------------------------------
	// 그리기 도우미

	private static int argb(float alpha, int rgb) {
		int a = MathHelper.clamp(Math.round(alpha * 255.0f), 0, 255);
		return (a << 24) | (rgb & 0xFFFFFF);
	}

	private static int lerpColor(float t, int a, int b) {
		int r = (int) MathHelper.lerp(t, (a >> 16) & 0xFF, (b >> 16) & 0xFF);
		int g = (int) MathHelper.lerp(t, (a >> 8) & 0xFF, (b >> 8) & 0xFF);
		int bl = (int) MathHelper.lerp(t, a & 0xFF, b & 0xFF);
		return 0xFF000000 | (r << 16) | (g << 8) | bl;
	}

	static void outline(DrawContext ctx, int x, int y, int w, int h, int color) {
		ctx.fill(x, y, x + w, y + 1, color);
		ctx.fill(x, y + h - 1, x + w, y + h, color);
		ctx.fill(x, y, x + 1, y + h, color);
		ctx.fill(x + w - 1, y, x + w, y + h, color);
	}

	static int text(DrawContext ctx, TextRenderer tr, String s, int x, int y, int color) {
		ctx.drawText(tr, s, x, y, color, false);
		return x + tr.getWidth(s);
	}

	static void small(DrawContext ctx, TextRenderer tr, String s, int x, int y, int color) {
		ctx.getMatrices().push();
		ctx.getMatrices().translate(x, y, 0.0f);
		ctx.getMatrices().scale(0.75f, 0.75f, 1.0f);
		ctx.drawText(tr, s, 0, 0, color, false);
		ctx.getMatrices().pop();
	}

	static int smallW(DrawContext ctx, TextRenderer tr, String s, int x, int y, int color) {
		small(ctx, tr, s, x, y, color);
		return x + (int) Math.ceil(tr.getWidth(s) * 0.75f);
	}
}
```

## `src/client/java/com/shutter_rig/client/RigAttachmentScreen.java`

```java
package com.shutter_rig.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.render.DiffuseLighting;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;

import com.shutter_rig.AttachmentItem;
import com.shutter_rig.AttachmentSlot;
import com.shutter_rig.FrameMath;
import com.shutter_rig.ModPackets;
import com.shutter_rig.ModSounds;
import com.shutter_rig.PartPlacement;
import com.shutter_rig.RigState;

/**
 * 부착물 교체 화면 (C).
 *
 * <p>왼쪽: 드래그로 돌려 보는 3D 리그 + 소켓 노드와 지시선. 오른쪽: 선택한 소켓에 맞는 인벤토리 부품 목록.
 * 아래: 현재 조합 성능, 목록 위에 마우스를 올리면 바꿨을 때의 차이를 미리 보여 줍니다.
 * 실제 교체는 equip_attachment 패킷으로 서버가 검증 후 처리합니다.
 */
public class RigAttachmentScreen extends Screen {
	private static final int BG = 0xEE0E0F11;
	private static final int PANE = 0xFF15171A;
	private static final int LINE = 0xFF2A2D32;
	private static final int TEXT = 0xFFE6E8EB;
	private static final int DIM = 0xFF878D96;
	private static final int FAINT = 0xFF4B5058;
	private static final int ACCENT = 0xFFF2A93B;
	private static final int GOOD = 0xFF8FCB7E;
	private static final int BAD = 0xFFE0675C;
	private static final int ROW_H = 22;

	private AttachmentSlot selected = AttachmentSlot.LENS;
	private float yaw = 208.0f;
	private float pitch = 16.0f;
	private boolean dragging;
	private long lastInteract = System.currentTimeMillis();
	private int scroll;

	// 레이아웃 (init 에서 계산)
	private int x0, y0, pw, ph, splitX, bodyTop, bodyBottom;

	private final List<Row> rows = new ArrayList<>();
	private Row hovered;
	private boolean hoverDetach;

	private record Row(int invSlot, ItemStack stack, int y) {
	}

	public RigAttachmentScreen() {
		super(Text.translatable("screen.shutter_rig.configure"));
	}

	@Override
	protected void init() {
		this.pw = Math.min(this.width - 16, 430);
		this.ph = Math.min(this.height - 16, 240);
		this.x0 = (this.width - this.pw) / 2;
		this.y0 = (this.height - this.ph) / 2;
		this.splitX = this.x0 + (int) (this.pw * 0.58f);
		this.bodyTop = this.y0 + 20;
		this.bodyBottom = this.y0 + this.ph - 38;
	}

	@Override
	public boolean shouldPause() {
		return false;
	}

	private ItemStack camera() {
		return this.client == null ? ItemStack.EMPTY : ClientRigState.heldCamera(this.client.player);
	}

	@Override
	public void tick() {
		if (camera().isEmpty()) {
			this.close();
		}
	}

	// ------------------------------------------------------------------------------------------
	// 그리기

	@Override
	public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
		this.renderBackground(ctx);
		ItemStack cam = camera();
		if (cam.isEmpty()) {
			return;
		}
		TextRenderer tr = this.textRenderer;
		ctx.fill(this.x0, this.y0, this.x0 + this.pw, this.y0 + this.ph, BG);
		ClientRigHud.outline(ctx, this.x0, this.y0, this.pw, this.ph, LINE);

		// 헤더
		ClientRigHud.text(ctx, tr, "SHUTTERRIG", this.x0 + 8, this.y0 + 6, TEXT);
		ClientRigHud.small(ctx, tr, "/  " + Text.translatable("screen.shutter_rig.configure").getString().toUpperCase(Locale.ROOT),
				this.x0 + 8 + tr.getWidth("SHUTTERRIG") + 6, this.y0 + 7, DIM);
		RigState.Mode mode = RigState.getMode(cam);
		String sc = String.format(Locale.ROOT, "SC %04d", RigState.getShutterCount(cam) % 10000);
		String m = mode == RigState.Mode.ATTACK ? "ATK" : "PHOTO";
		int right = this.x0 + this.pw - 8;
		int scw = (int) (tr.getWidth(sc) * 0.75f);
		ClientRigHud.small(ctx, tr, sc, right - scw, this.y0 + 7, DIM);
		int mw = (int) (tr.getWidth(m) * 0.75f) + 6;
		int mx = right - scw - 8 - mw;
		ClientRigHud.outline(ctx, mx, this.y0 + 5, mw, 9, mode == RigState.Mode.ATTACK ? ACCENT : 0xFF86CFE0);
		ClientRigHud.small(ctx, tr, m, mx + 3, this.y0 + 7, mode == RigState.Mode.ATTACK ? ACCENT : 0xFF86CFE0);
		ctx.fill(this.x0 + 1, this.y0 + 18, this.x0 + this.pw - 1, this.y0 + 19, LINE);

		// 왼쪽: 3D 미리보기
		ctx.fill(this.splitX, this.bodyTop, this.splitX + 1, this.bodyBottom, LINE);
		renderPreview(ctx, cam, mouseX, mouseY);

		// 오른쪽: 부품 목록
		renderList(ctx, cam, mouseX, mouseY);

		// 아래: 성능
		ctx.fill(this.x0 + 1, this.bodyBottom, this.x0 + this.pw - 1, this.bodyBottom + 1, LINE);
		renderStats(ctx, cam);

		super.render(ctx, mouseX, mouseY, delta);
	}

	private float viewYaw() {
		long idle = System.currentTimeMillis() - this.lastInteract;
		if (this.dragging || idle < 2500) {
			return this.yaw;
		}
		return this.yaw + (float) Math.sin((idle - 2500) / 2600.0) * 22.0f;
	}

	private float previewScale() {
		int labelW = 92;
		int w = this.splitX - this.x0 - labelW;
		int h = this.bodyBottom - this.bodyTop;
		return Math.min(w * 0.78f, h * 1.05f);
	}

	private int previewCx() {
		return this.x0 + 92 + (this.splitX - this.x0 - 92) / 2;
	}

	private int previewCy() {
		return (this.bodyTop + this.bodyBottom) / 2 + 4;
	}

	private void renderPreview(DrawContext ctx, ItemStack cam, int mouseX, int mouseY) {
		MinecraftClient mc = this.client;
		float s = previewScale();
		int cx = previewCx();
		int cy = previewCy();
		float vy = viewYaw();

		// 바닥 그리드 (원근 없이 은은하게)
		for (int i = -3; i <= 3; i++) {
			ctx.fill(cx - (int) (s * 0.6f), cy + (int) (s * 0.42f) + i * 3, cx + (int) (s * 0.6f), cy + (int) (s * 0.42f) + i * 3 + 1,
					i == 0 ? 0x22FFFFFF : 0x0CFFFFFF);
		}

		MatrixStack ms = ctx.getMatrices();
		ms.push();
		ms.translate(cx, cy, 220.0f);
		ms.multiplyPositionMatrix(new Matrix4f().scaling(1.0f, -1.0f, 1.0f));
		ms.scale(s, s, s);
		ms.multiply(RotationAxis.POSITIVE_X.rotationDegrees(this.pitch));
		ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(vy));
		DiffuseLighting.enableGuiDepthLighting();
		mc.getItemRenderer().renderItem(cam, ModelTransformationMode.NONE, LightmapTextureManager.MAX_LIGHT_COORDINATE,
				OverlayTexture.DEFAULT_UV, ms, ctx.getVertexConsumers(), mc.world, 0);
		ctx.draw();
		ms.pop();

		// 소켓 라벨 + 지시선
		CameraBodyRenderer.Fit fit = CameraBodyRenderer.fit(mc, cam);
		TextRenderer tr = this.textRenderer;
		int lx = this.x0 + 8;
		int rowY = this.bodyTop + 8;
		int rowStep = Math.max(24, (this.bodyBottom - this.bodyTop - 16) / AttachmentSlot.VALUES.length);
		for (AttachmentSlot slot : AttachmentSlot.VALUES) {
			boolean sel = slot == this.selected;
			boolean hover = mouseX >= lx - 2 && mouseX < lx + 84 && mouseY >= rowY - 2 && mouseY < rowY + 20;
			ItemStack att = RigState.get(cam, slot);
			int labelCol = sel ? ACCENT : hover ? TEXT : DIM;
			if (sel) {
				ctx.fill(lx - 4, rowY - 1, lx - 2, rowY + 18, ACCENT);
			}
			ClientRigHud.small(ctx, tr, slot.socketName().getString().toUpperCase(Locale.ROOT), lx, rowY, labelCol);
			boolean enabled = RigState.body(cam).slotEnabled(slot);
			String name = !enabled ? Text.translatable("screen.shutter_rig.slot_none").getString() : att.isEmpty() ? "—" : att.getName().getString();
			name = tr.trimToWidth(name, 82);
			ctx.drawText(tr, name, lx, rowY + 8, att.isEmpty() ? FAINT : TEXT, false);

			float[] node = nodePoint(mc, cam, slot);
			float[] scr = project(node, fit, s, cx, cy, vy);
			int nx = Math.round(scr[0]);
			int ny = Math.round(scr[1]);
			int lineCol = sel ? 0xCCF2A93B : 0x55FFFFFF;
			int ex = lx + 86;
			int ey = rowY + 4;
			ctx.fill(ex, ey, Math.max(ex, nx - 0) + 1, ey + 1, lineCol);
			ctx.fill(nx, Math.min(ey, ny), nx + 1, Math.max(ey, ny) + 1, lineCol);
			ctx.fill(nx - 2, ny - 2, nx + 3, ny + 3, sel ? ACCENT : 0xFFFFFFFF);
			ctx.fill(nx - 1, ny - 1, nx + 2, ny + 2, sel ? 0xFF1A1206 : 0xFF202226);
			rowY += rowStep;
		}
		ClientRigHud.small(ctx, tr, Text.translatable("screen.shutter_rig.drag_hint").getString(), this.x0 + 8, this.bodyBottom - 9, FAINT);
	}

	/** 소켓 노드: 장착된 파츠는 파츠 경계 중심, 비어 있으면 소켓 좌표 (모델 픽셀). */
	private static float[] nodePoint(MinecraftClient mc, ItemStack cam, AttachmentSlot slot) {
		AttachmentItem att = RigState.attachment(cam, slot);
		PartPlacement s = att == null ? null : PartPlacement.of(cam, slot, att);
		if (s == null) {
			if (slot == AttachmentSlot.FILTER) {
				float[] f = PartPlacement.filterPivot(cam);
				if (f != null) {
					return f;
				}
			}
			return RigState.body(cam).socket(slot);
		}
		float[] b = CameraBodyRenderer.bounds(mc.getBakedModelManager().getModel(att.getPartModel()));
		return new float[] {s.placeX((b[0] + b[3]) * 0.5f), s.placeY((b[1] + b[4]) * 0.5f), s.placeZ((b[2] + b[5]) * 0.5f)};
	}

	/** 렌더러와 같은 변환으로 모델 픽셀 좌표를 화면 좌표로. */
	private float[] project(float[] p, CameraBodyRenderer.Fit fit, float scale, int cx, int cy, float viewYaw) {
		float[] c = CameraBodyRenderer.BODY_CENTRE;
		Vector3f v = new Vector3f(
				(c[0] + fit.scale() * (p[0] - fit.cx())) / 16.0f - 0.5f,
				(c[1] + fit.scale() * (p[1] - fit.cy())) / 16.0f - 0.5f,
				(c[2] + fit.scale() * (p[2] - fit.cz())) / 16.0f - 0.5f);
		new Quaternionf().rotateX((float) Math.toRadians(this.pitch)).rotateY((float) Math.toRadians(viewYaw)).transform(v);
		return new float[] {cx + v.x * scale, cy - v.y * scale};
	}

	private void renderList(DrawContext ctx, ItemStack cam, int mouseX, int mouseY) {
		TextRenderer tr = this.textRenderer;
		int lx = this.splitX + 8;
		int rx = this.x0 + this.pw - 8;
		int y = this.bodyTop + 6;
		ClientRigHud.small(ctx, tr, Text.translatable("screen.shutter_rig.mount").getString().toUpperCase(Locale.ROOT) + "  ·  "
				+ this.selected.socketName().getString().toUpperCase(Locale.ROOT), lx, y, DIM);
		y += 12;

		this.hovered = null;
		this.hoverDetach = false;
		ItemStack mounted = RigState.get(cam, this.selected);
		ctx.fill(lx - 2, y - 2, rx + 2, y + ROW_H - 2, PANE);
		if (mounted.isEmpty()) {
			ctx.drawText(tr, Text.translatable("screen.shutter_rig.empty_socket"), lx + 2, y + 5, FAINT, false);
		} else {
			ctx.drawItem(mounted, lx, y + 1);
			ctx.drawText(tr, tr.trimToWidth(mounted.getName().getString(), rx - lx - 70), lx + 20, y + 2, TEXT, false);
			ClientRigHud.small(ctx, tr, subtitle(mounted), lx + 20, y + 11, DIM);
			String detach = Text.translatable("screen.shutter_rig.detach").getString().toUpperCase(Locale.ROOT);
			int dw = (int) (tr.getWidth(detach) * 0.75f) + 8;
			int dx = rx - dw;
			boolean hov = mouseX >= dx && mouseX < rx && mouseY >= y + 3 && mouseY < y + 15;
			this.hoverDetach = hov;
			ClientRigHud.outline(ctx, dx, y + 3, dw, 12, hov ? BAD : LINE);
			ClientRigHud.small(ctx, tr, detach, dx + 4, y + 6, hov ? BAD : DIM);
		}
		y += ROW_H + 6;
		ClientRigHud.small(ctx, tr, Text.translatable("screen.shutter_rig.inventory").getString().toUpperCase(Locale.ROOT), lx, y, FAINT);
		y += 10;

		// 호환 부품 목록
		this.rows.clear();
		List<int[]> found = new ArrayList<>();
		PlayerInventory inv = this.client.player.getInventory();
		for (int i = 0; i < inv.size(); i++) {
			boolean allowed = (i < PlayerInventory.MAIN_SIZE || i == PlayerInventory.OFF_HAND_SLOT) && i != inv.selectedSlot;
			ItemStack st = inv.getStack(i);
			if (allowed && st.getItem() instanceof AttachmentItem att && att.getSlot() == this.selected
					&& RigState.body(cam).rejectReason(att.getSlot(), att.getSpec()) == null) {
				found.add(new int[] {i});
			}
		}
		int listTop = y;
		int listBottom = this.bodyBottom - 4;
		int visible = Math.max(1, (listBottom - listTop) / ROW_H);
		this.scroll = MathHelper.clamp(this.scroll, 0, Math.max(0, found.size() - visible));
		if (this.selected == AttachmentSlot.MONITOR && !RigState.hasTopPlate(cam)) {
			ClientRigHud.small(ctx, tr, Text.translatable("screen.shutter_rig.need_top_plate").getString(), lx, y + 4, BAD);
			y += 10;
			listTop = y;
			visible = Math.max(1, (listBottom - listTop) / ROW_H);
			this.scroll = MathHelper.clamp(this.scroll, 0, Math.max(0, found.size() - visible));
		} else if (this.selected == AttachmentSlot.MONITOR && !RigState.get(cam, AttachmentSlot.FLASH).isEmpty()) {
			ClientRigHud.small(ctx, tr, Text.translatable("screen.shutter_rig.monitor_flash_note").getString(), lx, y + 4, DIM);
			y += 10;
			listTop = y;
			visible = Math.max(1, (listBottom - listTop) / ROW_H);
			this.scroll = MathHelper.clamp(this.scroll, 0, Math.max(0, found.size() - visible));
		}
		if (found.isEmpty()) {
			ClientRigHud.small(ctx, tr, Text.translatable("screen.shutter_rig.none_found").getString(), lx, y + 4, FAINT);
		}
		for (int k = this.scroll; k < found.size() && k < this.scroll + visible; k++) {
			int invSlot = found.get(k)[0];
			ItemStack st = inv.getStack(invSlot);
			boolean hov = mouseX >= lx - 2 && mouseX < rx + 2 && mouseY >= y - 1 && mouseY < y + ROW_H - 3;
			Row row = new Row(invSlot, st, y);
			this.rows.add(row);
			if (hov) {
				this.hovered = row;
				ctx.fill(lx - 2, y - 1, rx + 2, y + ROW_H - 3, 0x18FFFFFF);
				ctx.fill(lx - 2, y - 1, lx - 1, y + ROW_H - 3, ACCENT);
			}
			ctx.drawItem(st, lx, y + 1);
			ctx.drawText(tr, tr.trimToWidth(st.getName().getString(), rx - lx - 22), lx + 20, y + 1, hov ? TEXT : 0xFFC9CDD3, false);
			ClientRigHud.small(ctx, tr, subtitle(st), lx + 20, y + 10, DIM);
			y += ROW_H;
		}
		if (found.size() > visible) {
			int trackH = listBottom - listTop;
			int barH = Math.max(8, trackH * visible / found.size());
			int barY = listTop + (trackH - barH) * this.scroll / Math.max(1, found.size() - visible);
			ctx.fill(rx + 4, listTop, rx + 5, listBottom, LINE);
			ctx.fill(rx + 4, barY, rx + 5, barY + barH, DIM);
		}
	}

	private static String subtitle(ItemStack stack) {
		if (!(stack.getItem() instanceof AttachmentItem att)) {
			return "";
		}
		AttachmentItem.Spec s = att.getSpec();
		if (att.getSlot() == AttachmentSlot.LENS) {
			String focal = s.isZoom() ? String.format(Locale.ROOT, "%.0f–%.0fmm", s.focalMin, s.focalMax) : String.format(Locale.ROOT, "%.0fmm", s.focalMin);
			return String.format(Locale.ROOT, "%s  ·  F%.1f  ·  %.0f–%.0fm", focal, s.apertureWide, s.rangeMin, s.rangeMax);
		}
		List<String> parts = new ArrayList<>();
		if (s.dazzleTicks > 0) parts.add(String.format(Locale.ROOT, "dazzle %.1fs", s.dazzleTicks / 20f));
		if (s.cooldownMult != 1f) parts.add(String.format(Locale.ROOT, "cd %+d%%", Math.round((s.cooldownMult - 1f) * 100)));
		if (s.rangeBonus != 0) parts.add(String.format(Locale.ROOT, "range +%.0f", s.rangeBonus));
		if (s.centerRadiusBonus != 0) parts.add(String.format(Locale.ROOT, "focus +%.0f%%", s.centerRadiusBonus * 100));
		if (s.knockbackBonus != 0) parts.add(String.format(Locale.ROOT, "kb +%.2f", s.knockbackBonus));
		if (s.aimMagnification != 1f) parts.add(String.format(Locale.ROOT, "×%.1f", s.aimMagnification));
		return String.join("  ·  ", parts);
	}

	private void renderStats(DrawContext ctx, ItemStack cam) {
		RigState.Stats cur = RigState.stats(cam);
		RigState.Stats next = null;
		if (this.hovered != null || this.hoverDetach) {
			ItemStack copy = cam.copy();
			RigState.set(copy, this.selected, this.hoverDetach ? ItemStack.EMPTY : this.hovered.stack());
			next = RigState.stats(copy);
		}
		String[] labels = {"RANGE", "H-FOV", "FOCUS", "COOLDOWN", "BULB", "DAZZLE"};
		float[] a = values(cur);
		float[] b = next == null ? null : values(next);
		float[] max = {80f, 110f, 4.5f, 1.4f, 16f, 3f};
		boolean[] lowerBetter = {false, false, false, true, false, false};
		String[] fmt = {"%.0fm", "%.0f°", "×%.1f", "%.2fs", "%.1fm", "%.1fs"};
		TextRenderer tr = this.textRenderer;
		int cols = labels.length;
		int cw = (this.pw - 16) / cols;
		int y = this.bodyBottom + 6;
		for (int i = 0; i < cols; i++) {
			int x = this.x0 + 8 + i * cw;
			ClientRigHud.small(ctx, tr, labels[i], x, y, FAINT);
			String v = cur.hasLens || i >= 5 ? String.format(Locale.ROOT, fmt[i], a[i]) : "—";
			int vx = ClientRigHud.text(ctx, tr, v, x, y + 8, TEXT);
			float shown = a[i];
			if (b != null && Math.abs(b[i] - a[i]) > 0.005f) {
				boolean better = lowerBetter[i] ? b[i] < a[i] : b[i] > a[i];
				String nv = (next.hasLens || i >= 5) ? " → " + String.format(Locale.ROOT, fmt[i], b[i]) : " → —";
				ClientRigHud.small(ctx, tr, nv, vx, y + 10, better ? GOOD : BAD);
				shown = b[i];
			}
			int bw = cw - 10;
			float t = MathHelper.clamp((lowerBetter[i] ? (max[i] - shown) : shown) / max[i], 0.0f, 1.0f);
			float t0 = MathHelper.clamp((lowerBetter[i] ? (max[i] - a[i]) : a[i]) / max[i], 0.0f, 1.0f);
			ctx.fill(x, y + 20, x + bw, y + 21, LINE);
			ctx.fill(x, y + 20, x + (int) (bw * t0), y + 21, 0xFF9AA0A8);
			if (b != null && Math.abs(t - t0) > 0.002f) {
				int from = x + (int) (bw * Math.min(t, t0));
				int to = x + (int) (bw * Math.max(t, t0));
				ctx.fill(from, y + 19, to + 1, y + 22, t > t0 ? GOOD : BAD);
			}
		}
	}

	private static float[] values(RigState.Stats s) {
		return new float[] {
				s.rangeAt(s.focalMax),
				(float) FrameMath.horizontalFovDeg(s.frameFocal(s.focalMin)),
				s.centerMult,
				s.cooldownTicks / 20.0f,
				s.bulbRadius,
				s.hasFlash ? s.dazzleTicks / 20.0f : 0.0f};
	}

	// ------------------------------------------------------------------------------------------
	// 입력

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		ItemStack cam = camera();
		if (cam.isEmpty()) {
			return super.mouseClicked(mouseX, mouseY, button);
		}
		this.lastInteract = System.currentTimeMillis();
		// 소켓 라벨
		int lx = this.x0 + 8;
		int rowY = this.bodyTop + 8;
		int rowStep = Math.max(24, (this.bodyBottom - this.bodyTop - 16) / AttachmentSlot.VALUES.length);
		for (AttachmentSlot slot : AttachmentSlot.VALUES) {
			if (mouseX >= lx - 2 && mouseX < lx + 84 && mouseY >= rowY - 2 && mouseY < rowY + 20) {
				select(slot);
				return true;
			}
			rowY += rowStep;
		}
		if (button == 0 && this.hoverDetach) {
			send(this.selected, -1);
			return true;
		}
		if (button == 0 && this.hovered != null) {
			send(this.selected, this.hovered.invSlot());
			return true;
		}
		if (mouseX >= this.x0 && mouseX < this.splitX && mouseY >= this.bodyTop && mouseY < this.bodyBottom) {
			this.yaw = viewYaw();
			this.dragging = true;
			return true;
		}
		return super.mouseClicked(mouseX, mouseY, button);
	}

	@Override
	public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
		if (this.dragging) {
			this.yaw += (float) deltaX * 1.1f;
			this.pitch = MathHelper.clamp(this.pitch + (float) deltaY * 0.9f, -70.0f, 70.0f);
			this.lastInteract = System.currentTimeMillis();
			return true;
		}
		return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
	}

	@Override
	public boolean mouseReleased(double mouseX, double mouseY, int button) {
		this.dragging = false;
		return super.mouseReleased(mouseX, mouseY, button);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
		if (mouseX >= this.splitX) {
			this.scroll -= (int) Math.signum(amount);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, amount);
	}

	@Override
	public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
		if (ShutterRigClient.keyConfigure.matchesKey(keyCode, scanCode)) {
			this.close();
			return true;
		}
		if (keyCode >= 49 && keyCode < 49 + AttachmentSlot.VALUES.length) {   // 1~6: 소켓 선택
			select(AttachmentSlot.byIndex(keyCode - 49));
			return true;
		}
		return super.keyPressed(keyCode, scanCode, modifiers);
	}

	private void select(AttachmentSlot slot) {
		if (slot != null && slot != this.selected) {
			this.selected = slot;
			this.scroll = 0;
			this.client.getSoundManager().play(PositionedSoundInstance.master(ModSounds.SHUTTER_FOCUS_BEEP, 1.7f, 0.18f));
		}
	}

	private void send(AttachmentSlot slot, int invSlot) {
		PacketByteBuf buf = PacketByteBufs.create();
		buf.writeByte(slot.ordinal());
		buf.writeVarInt(invSlot);
		ClientPlayNetworking.send(ModPackets.EQUIP_ATTACHMENT, buf);
	}
}
```

## `src/client/java/com/shutter_rig/client/ClientRigState.java`

```java
package com.shutter_rig.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.Camera;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import com.shutter_rig.AttachmentSlot;
import com.shutter_rig.CameraBodyItem;
import com.shutter_rig.FrameMath;
import com.shutter_rig.ModSounds;
import com.shutter_rig.RigState;

/** 클라이언트 전용 상태: 서버 동기화 값, 줌, 조준 보간, AF 추적, 화면 연출 타이머. */
public final class ClientRigState {
	// --- S2C sync_state ----------------------------------------------------------------------
	public static float exposure = 100.0f;
	public static int cooldownEnd;
	public static int cooldownTotal = 1;
	public static float bulbCharge = -1.0f;

	// --- 시간 ---------------------------------------------------------------------------------
	public static int ticks;
	/** 카메라를 든 동안 몹을 그릴 최대 거리 (렌즈 최대 사거리 + 여유). 0 = 바닐라. 매 틱 갱신. */
	public static volatile double extendedRenderRange;

	public static void updateRenderRange(net.minecraft.client.network.ClientPlayerEntity player) {
		ItemStack cam = heldCamera(player);
		if (cam.isEmpty() || com.shutter_rig.RigState.attachment(cam, com.shutter_rig.AttachmentSlot.LENS) == null) {
			extendedRenderRange = 0.0;
			return;
		}
		com.shutter_rig.RigState.Stats st = com.shutter_rig.RigState.stats(cam);
		extendedRenderRange = Math.max(st.rangeMin, st.rangeMax) + 12.0;
	}

	// --- 줌 / 조준 ----------------------------------------------------------------------------
	private static final Map<Item, Float> FOCAL = new HashMap<>();
	public static float aim;
	public static float prevAim;
	public static boolean aimingNow;
	public static float lastWorldFov = 70.0f;
	public static float lastVanillaFov = 70.0f;
	private static int lastZoomSoundTick;

	// --- 연출 ---------------------------------------------------------------------------------
	public static long flashStartNanos;
	public static float flashStrength;
	public static long flashDurationNanos = 80_000_000L;
	public static long lastShotNanos;

	// --- AF ----------------------------------------------------------------------------------
	public record AfTarget(Entity entity, boolean center) {
	}

	public static final List<AfTarget> AF = new ArrayList<>();
	public static boolean centerLocked;
	private static int lastBeepTick = -100;

	// --- 사진 모드 장노출 (클라이언트 전용) -----------------------------------------------------
	public static boolean photoBulbHolding;
	public static int photoBulbStart;

	private ClientRigState() {
	}

	public static void reset() {
		exposure = 100.0f;
		cooldownEnd = 0;
		cooldownTotal = 1;
		bulbCharge = -1.0f;
		aim = prevAim = 0.0f;
		aimingNow = false;
		AF.clear();
		centerLocked = false;
		photoBulbHolding = false;
	}

	public static ItemStack heldCamera(ClientPlayerEntity player) {
		if (player == null) {
			return ItemStack.EMPTY;
		}
		ItemStack stack = player.getMainHandStack();
		return stack.getItem() instanceof CameraBodyItem ? stack : ItemStack.EMPTY;
	}

	public static int cooldownRemaining() {
		return Math.max(0, cooldownEnd - ticks);
	}

	public static float cooldownProgress(float tickDelta) {
		float rem = Math.max(0.0f, cooldownEnd - ticks - tickDelta);
		return MathHelper.clamp(rem / Math.max(1, cooldownTotal), 0.0f, 1.0f);
	}

	// ------------------------------------------------------------------------------------------
	// 초점거리

	public static float focal(RigState.Stats stats) {
		if (stats.lens == null) {
			return 50.0f;
		}
		Float f = FOCAL.get(stats.lens);
		return stats.clampFocal(f == null ? stats.focalMin : f);
	}

	public static float zoomFactor(RigState.Stats stats) {
		return focal(stats) / Math.max(1.0f, stats.focalMin);
	}

	public static boolean handleScroll(long window, double amount) {
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc.player == null || mc.currentScreen != null || window != mc.getWindow().getHandle() || !aimingNow || amount == 0) {
			return false;
		}
		ItemStack cam = heldCamera(mc.player);
		if (cam.isEmpty()) {
			return false;
		}
		RigState.Stats stats = RigState.stats(cam);
		if (stats.lens == null || !stats.isZoom()) {
			return true;   // 단렌즈: 스크롤만 삼킴(핫바가 넘어가지 않도록)
		}
		float f = focal(stats);
		float next = stats.clampFocal((float) (f * Math.pow(1.07, amount)));
		if (Math.abs(next - f) > 0.01f) {
			FOCAL.put(stats.lens, next);
			if (ticks - lastZoomSoundTick >= 3) {
				lastZoomSoundTick = ticks;
				mc.getSoundManager().play(PositionedSoundInstance.master(ModSounds.LENS_ZOOM, 0.9f + (next - stats.focalMin)
						/ Math.max(1.0f, stats.focalMax - stats.focalMin) * 0.3f, 0.35f));
			}
		}
		return true;
	}

	// ------------------------------------------------------------------------------------------
	// FOV (GameRendererMixin 에서 호출)

	public static float aimDelta(float tickDelta) {
		float t = MathHelper.lerp(tickDelta, prevAim, aim);
		return t * t * (3.0f - 2.0f * t);
	}

	public static double modifyFov(double vanilla, float tickDelta) {
		lastVanillaFov = (float) vanilla;
		float t = aimDelta(tickDelta);
		if (t <= 0.001f) {
			return vanilla;
		}
		MinecraftClient mc = MinecraftClient.getInstance();
		ItemStack cam = heldCamera(mc.player);
		if (cam.isEmpty()) {
			return vanilla;
		}
		RigState.Stats stats = RigState.stats(cam);
		if (!stats.hasLens) {
			return vanilla;
		}
		double half = FrameMath.halfTanV(stats.frameFocal(focal(stats))) / stats.aimMagnification;
		double target = Math.toDegrees(2.0 * Math.atan(half));
		return vanilla + (target - vanilla) * t;
	}

	/** 줌 정도에 맞춰 마우스 감도를 낮춤 (망원 350mm 에서도 조준 가능하도록). */
	public static double sensitivityScale() {
		if (aim <= 0.001f) {
			return 1.0;
		}
		double a = Math.tan(Math.toRadians(lastWorldFov * 0.5));
		double b = Math.tan(Math.toRadians(lastVanillaFov * 0.5));
		return MathHelper.clamp(a / Math.max(1.0E-4, b), 0.02, 1.0);
	}

	public static boolean hideFirstPersonModel() {
		return aim > 0.55f;
	}

	// ------------------------------------------------------------------------------------------
	// 연출

	public static void flash(float strength, long durationMs) {
		flashStartNanos = System.nanoTime();
		flashStrength = strength;
		flashDurationNanos = durationMs * 1_000_000L;
	}

	public static float flashAlpha() {
		long dt = System.nanoTime() - flashStartNanos;
		if (dt < 0 || dt > flashDurationNanos || flashStrength <= 0) {
			return 0.0f;
		}
		float t = dt / (float) flashDurationNanos;
		return flashStrength * (1.0f - t) * (1.0f - t);
	}

	// ------------------------------------------------------------------------------------------
	// AF 추적 (매 틱)

	public static void updateAf(MinecraftClient mc, ItemStack cam, RigState.Stats stats) {
		AF.clear();
		boolean show = stats.hasLens && (aimingNow || stats.afAssist);
		if (!show || mc.world == null || mc.player == null) {
			centerLocked = false;
			return;
		}
		Camera camera = mc.gameRenderer.getCamera();
		Vec3d eye = camera.getPos();
		FrameMath.Basis basis = FrameMath.Basis.of(camera.getPitch(), camera.getYaw());
		float f = focal(stats);
		double halfTan = FrameMath.halfTanV(stats.frameFocal(f) * (aimingNow ? stats.aimMagnification : 1.0f));
		double range = stats.rangeAt(f);
		double centerR = stats.centerRadius(aimingNow);
		boolean anyCenter = false;
		for (Entity e : mc.world.getOtherEntities(mc.player, new Box(eye, eye).expand(range),
				e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator() && !e.isInvisible())) {
			FrameMath.Projection pr = FrameMath.project(eye, basis, e.getBoundingBox().getCenter(), halfTan);
			if (!pr.inFrame() || pr.depth() > range) {
				continue;
			}
			boolean center = pr.radial() <= centerR;
			anyCenter |= center;
			AF.add(new AfTarget(e, center));
			if (AF.size() >= 16) {
				break;
			}
		}
		if (anyCenter && !centerLocked && aimingNow && ticks - lastBeepTick > 10) {
			lastBeepTick = ticks;
			mc.getSoundManager().play(PositionedSoundInstance.master(ModSounds.SHUTTER_FOCUS_BEEP, 1.0f, 0.35f));
		}
		centerLocked = anyCenter;
	}

	public static boolean slotFilled(ItemStack cam, AttachmentSlot slot) {
		return !RigState.get(cam, slot).isEmpty();
	}
}
```

## `src/client/java/com/shutter_rig/client/CameraBodyRenderer.java`

```java
package com.shutter_rig.client;

import java.util.IdentityHashMap;
import java.util.Map;

import net.fabricmc.fabric.api.client.rendering.v1.BuiltinItemRendererRegistry;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.TexturedRenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.random.Random;

import com.shutter_rig.AttachmentItem;
import com.shutter_rig.BodySpec;
import com.shutter_rig.AttachmentSlot;
import com.shutter_rig.PartPlacement;
import com.shutter_rig.RigState;

/**
 * 모듈형 카메라 렌더러 (BuiltinItemRenderer).
 *
 * <p>camera_body.json 은 builtin/entity 로 디스플레이 변환만 정의하고, 실제 형상은
 * camera_body_base(바디) + 장착된 부착물 파츠 모델을 소켓 오프셋으로 옮겨 합성합니다.
 * GUI·액자·바닥 모드에서는 망원 렌즈·그립처럼 큰 조합도 칸 안에 들어오도록 자동으로 크기를 맞춥니다.
 */
public class CameraBodyRenderer implements BuiltinItemRendererRegistry.DynamicItemRenderer {
	private static final Direction[] FACES = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, null};
	private static final Random RANDOM = Random.create();
	private static final Map<BakedModel, float[]> BOUNDS = new IdentityHashMap<>();
	/** camera_body.json 디스플레이 변환이 기준으로 삼는 중심 (모델 픽셀). */
	public static final float[] BODY_CENTRE = {8.0f, 8.4f, 7.2f};
	/** 바디 + 기본 렌즈 조합의 최대 길이 (모델 픽셀). 이보다 크면 축소. */
	private static final float REFERENCE_EXTENT = 19.6f;
	private static BakedModel lastBody;

	@Override
	public void render(ItemStack stack, ModelTransformationMode mode, MatrixStack matrices, VertexConsumerProvider vertexConsumers,
			int light, int overlay) {
		if (mode.isFirstPerson() && ClientRigState.hideFirstPersonModel()) {
			return;   // 뷰파인더로 들여다보는 중에는 1인칭 모델 숨김
		}
		MinecraftClient mc = MinecraftClient.getInstance();
		BodySpec bodySpec = RigState.body(stack);
		BakedModel body = model(mc, bodySpec.model);
		checkReload(model(mc, ShutterRigClient.BODY_MODEL));
		VertexConsumer vc = vertexConsumers.getBuffer(TexturedRenderLayers.getEntityCutout());

		matrices.push();
		if (mode == ModelTransformationMode.GUI || mode == ModelTransformationMode.FIXED
				|| mode == ModelTransformationMode.GROUND || mode == ModelTransformationMode.NONE) {
			applyFit(fit(mc, stack), matrices);
		}
		if (mode.isFirstPerson()) {
			applyRecoil(matrices);
		}
		drawModel(body, matrices, vc, light, overlay);
		if (RigState.attachment(stack, AttachmentSlot.LENS) != null) {
			MonitorRig.drawLcd(matrices, vertexConsumers, MonitorFeed.isLiveFor(stack, mode), bodySpec);
		}
		for (AttachmentSlot slot : AttachmentSlot.VALUES) {
			AttachmentItem att = RigState.attachment(stack, slot);
			if (att == null) {
				continue;
			}
			PartPlacement s = PartPlacement.of(stack, slot, att);
			if (s == null) {
				continue;   // 렌즈 없이 필터만: 그리지 않음
			}
			matrices.push();
			applyPlacement(matrices, s);
			drawModel(model(mc, att.getPartModel()), matrices, vc, light, overlay);
			if (slot == AttachmentSlot.MONITOR && att.getSpec().liveView) {
				MonitorRig.drawScreen(matrices, vertexConsumers, MonitorFeed.isLiveFor(stack, mode), att.getSpec());
			}
			matrices.pop();
			if (slot == AttachmentSlot.MONITOR) {
				MonitorRig.drawCable(mc, matrices, vc, s, light, overlay, bodySpec, att.getSpec());
			}
		}
		matrices.pop();
	}

	/** pivot 기준으로 크기 조절: world = pivot + scale * (p + offset - pivot). */
	private static void applyPlacement(MatrixStack matrices, PartPlacement s) {
		matrices.translate(s.px() / 16.0f, s.py() / 16.0f, s.pz() / 16.0f);
		matrices.scale(s.scale(), s.scale(), s.scale());
		matrices.translate((s.ox() - s.px()) / 16.0f, (s.oy() - s.py()) / 16.0f, (s.oz() - s.pz()) / 16.0f);
	}

	private static BakedModel model(MinecraftClient mc, Identifier id) {
		return mc.getBakedModelManager().getModel(id);
	}

	/** 리소스 리로드로 모델 인스턴스가 바뀌면 경계 캐시를 비웁니다. */
	private static void checkReload(BakedModel body) {
		if (body != lastBody) {
			BOUNDS.clear();
			lastBody = body;
		}
	}

	private static void drawModel(BakedModel model, MatrixStack matrices, VertexConsumer vc, int light, int overlay) {
		MatrixStack.Entry entry = matrices.peek();
		for (Direction face : FACES) {
			RANDOM.setSeed(42L);
			for (BakedQuad quad : model.getQuads(null, face, RANDOM)) {
				vc.quad(entry, quad, 1.0f, 1.0f, 1.0f, light, overlay);
			}
		}
	}

	/** 셔터를 누른 직후 0.18초 동안 반동 (렌즈가 살짝 들리고 몸 쪽으로). */
	private static void applyRecoil(MatrixStack matrices) {
		double dt = (System.nanoTime() - ClientRigState.lastShotNanos) / 1.0E9;
		if (dt < 0.0 || dt > 0.18) {
			return;
		}
		float k = (float) ((1.0 - dt / 0.18) * (1.0 - dt / 0.18));
		float cx = BODY_CENTRE[0] / 16f, cy = BODY_CENTRE[1] / 16f, cz = BODY_CENTRE[2] / 16f;
		matrices.translate(0.0f, 0.0f, 0.035f * k);
		matrices.translate(cx, cy, cz);
		matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(5.5f * k));
		matrices.translate(-cx, -cy, -cz);
	}

	// ------------------------------------------------------------------------------------------
	// 자동 크기 맞춤

	/** scale + 조합 중심 (모델 픽셀). */
	public record Fit(float scale, float cx, float cy, float cz) {
	}

	public static Fit fit(MinecraftClient mc, ItemStack stack) {
		BakedModel body = model(mc, RigState.body(stack).model);
		checkReload(model(mc, ShutterRigClient.BODY_MODEL));
		float[] b = bounds(body).clone();
		for (AttachmentSlot slot : AttachmentSlot.VALUES) {
			AttachmentItem att = RigState.attachment(stack, slot);
			if (att == null) {
				continue;
			}
			PartPlacement s = PartPlacement.of(stack, slot, att);
			if (s == null) {
				continue;
			}
			float[] p = bounds(model(mc, att.getPartModel()));
			b[0] = Math.min(b[0], s.placeX(p[0]));
			b[1] = Math.min(b[1], s.placeY(p[1]));
			b[2] = Math.min(b[2], s.placeZ(p[2]));
			b[3] = Math.max(b[3], s.placeX(p[3]));
			b[4] = Math.max(b[4], s.placeY(p[4]));
			b[5] = Math.max(b[5], s.placeZ(p[5]));
		}
		float ext = Math.max(b[3] - b[0], Math.max(b[4] - b[1], b[5] - b[2]));
		float scale = ext <= 0.0f ? 1.0f : Math.min(1.0f, REFERENCE_EXTENT / ext);
		return new Fit(scale, (b[0] + b[3]) * 0.5f, (b[1] + b[4]) * 0.5f, (b[2] + b[5]) * 0.5f);
	}

	/** 조합 중심을 BODY_CENTRE 로 옮기고 scale 만큼 축소. */
	public static void applyFit(Fit fit, MatrixStack matrices) {
		matrices.translate(BODY_CENTRE[0] / 16f, BODY_CENTRE[1] / 16f, BODY_CENTRE[2] / 16f);
		matrices.scale(fit.scale(), fit.scale(), fit.scale());
		matrices.translate(-fit.cx() / 16f, -fit.cy() / 16f, -fit.cz() / 16f);
	}

	/** 모델 정점 경계 (모델 픽셀, minX minY minZ maxX maxY maxZ). 모델 인스턴스별로 캐시. */
	public static float[] bounds(BakedModel model) {
		return BOUNDS.computeIfAbsent(model, m -> {
			float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
			boolean any = false;
			for (Direction face : FACES) {
				RANDOM.setSeed(42L);
				for (BakedQuad quad : m.getQuads(null, face, RANDOM)) {
					int[] data = quad.getVertexData();
					int stride = data.length / 4;
					for (int v = 0; v < 4; v++) {
						for (int a = 0; a < 3; a++) {
							float c = Float.intBitsToFloat(data[v * stride + a]) * 16.0f;
							b[a] = Math.min(b[a], c);
							b[a + 3] = Math.max(b[a + 3], c);
						}
						any = true;
					}
				}
			}
			return any ? b : new float[] {0, 0, 0, 16, 16, 16};
		});
	}

	public static void clearCache() {
		BOUNDS.clear();
	}
}
```

## `src/client/java/com/shutter_rig/client/WorkbenchScreen.java`

```java
package com.shutter_rig.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.item.TooltipContext;
import net.minecraft.client.render.DiffuseLighting;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;

import com.shutter_rig.ModItems;
import com.shutter_rig.ModPackets;
import com.shutter_rig.ModSounds;
import com.shutter_rig.workbench.WorkbenchRecipes;
import com.shutter_rig.workbench.WorkbenchScreenHandler;

/**
 * 광학 작업대 = 펼친 부품 카탈로그 (책).
 *
 * <p>목록이 길어지면 화면이 커지는 대신 페이지가 늘어납니다. 한 펼침면 = 왼쪽(장 제목 + 부품 6개) / 오른쪽(고른 부품의
 * 3D 미리보기·성능·재료·제작 도장). 위쪽 책갈피 리본으로 장(목차·바디·렌즈·플래시·그립·파인더·필터·부품)을 바로 펼치고,
 * 아래 모서리 화살표 / 마우스 휠 / ← → 로 넘깁니다. 넘길 때 종이가 접혀 넘어가는 연출과 책장 소리가 납니다.
 */
public class WorkbenchScreen extends HandledScreen<WorkbenchScreenHandler> {
	// 종이·잉크 색
	private static final int COVER = 0xFF2B211B;
	private static final int COVER_EDGE = 0xFF3D2E25;
	private static final int PAPER = 0xFFEDE7DA;
	private static final int PAPER_DARK = 0xFFE2DACA;
	private static final int INK = 0xFF2A2724;
	private static final int INK_DIM = 0xFF7A7166;
	private static final int RULE = 0xFFCFC5B4;
	private static final int RED = 0xFFB4512E;
	private static final int GOOD = 0xFF3E7A43;
	private static final int BAD = 0xFFB23A2E;
	private static final int PER_PAGE = 6;
	private static final int ROW = 24;
	private static final String[] ROMAN = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII"};
	private static final int[] RIBBON = {0xFF6B2E2E, 0xFF4A6B8A, 0xFF8A5A3C, 0xFFC8A040, 0xFF5C7A4E, 0xFF7A4E6E, 0xFF3F7F86, 0xFF8A8478};

	/** 펼침면: category == null 이면 목차. */
	private record Spread(WorkbenchRecipes.Category category, List<WorkbenchRecipes.Recipe> items, int page, int pages) {
	}

	private final List<Spread> spreads = new ArrayList<>();
	private final Map<Integer, Integer> selection = new HashMap<>();
	private int spread;
	private long flipStart;
	private int flipDir;

	private int bx, by, bw, bh, mid, pageW;
	private float yaw = 200.0f, pitch = 16.0f;
	private boolean dragging;
	private long lastInteract = System.currentTimeMillis();
	private final List<int[]> ingredientRects = new ArrayList<>();
	private final List<int[]> contentsRects = new ArrayList<>();

	public WorkbenchScreen(WorkbenchScreenHandler handler, PlayerInventory inventory, Text title) {
		super(handler, inventory, title);
		this.spreads.add(new Spread(null, List.of(), 0, 1));
		for (WorkbenchRecipes.Category c : WorkbenchRecipes.Category.values()) {
			List<WorkbenchRecipes.Recipe> all = WorkbenchRecipes.of(c);
			int pages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE);
			for (int p = 0; p < pages; p++) {
				this.spreads.add(new Spread(c, all.subList(p * PER_PAGE, Math.min(all.size(), (p + 1) * PER_PAGE)), p, pages));
			}
		}
	}

	@Override
	protected void init() {
		this.bw = Math.min(this.width - 24, 412);
		this.bh = Math.min(this.height - 34, 232);
		this.backgroundWidth = this.bw;
		this.backgroundHeight = this.bh;
		super.init();
		this.bx = (this.width - this.bw) / 2;
		this.by = (this.height - this.bh) / 2 + 7;
		this.mid = this.bx + this.bw / 2;
		this.pageW = this.bw / 2 - 4;
	}

	private int firstSpreadOf(WorkbenchRecipes.Category c) {
		for (int i = 0; i < this.spreads.size(); i++) {
			if (this.spreads.get(i).category() == c) {
				return i;
			}
		}
		return 0;
	}

	private void turnTo(int target) {
		target = MathHelper.clamp(target, 0, this.spreads.size() - 1);
		if (target == this.spread) {
			return;
		}
		this.flipDir = target > this.spread ? 1 : -1;
		this.flipStart = System.currentTimeMillis();
		this.spread = target;
		this.client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.ITEM_BOOK_PAGE_TURN, 1.0f));
	}

	private WorkbenchRecipes.Recipe selected() {
		Spread s = this.spreads.get(this.spread);
		if (s.items().isEmpty()) {
			return null;
		}
		int i = MathHelper.clamp(this.selection.getOrDefault(this.spread, 0), 0, s.items().size() - 1);
		return s.items().get(i);
	}

	// ------------------------------------------------------------------------------------------
	// 그리기

	@Override
	public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
		this.renderBackground(ctx);
		super.render(ctx, mouseX, mouseY, delta);
		drawHovered(ctx, mouseX, mouseY);
	}

	@Override
	protected void drawForeground(DrawContext ctx, int mouseX, int mouseY) {
	}

	@Override
	protected void drawBackground(DrawContext ctx, float delta, int mouseX, int mouseY) {
		drawRibbons(ctx, mouseX, mouseY);
		// 표지 + 종이
		ctx.fill(this.bx - 6, this.by - 5, this.bx + this.bw + 6, this.by + this.bh + 6, COVER);
		ctx.fill(this.bx - 4, this.by - 3, this.bx + this.bw + 4, this.by + this.bh + 4, COVER_EDGE);
		for (int i = 0; i < 3; i++) {   // 아래로 겹친 종이 단면
			ctx.fill(this.bx - 2 + i, this.by + this.bh + 1 + i, this.mid - 2, this.by + this.bh + 2 + i, i % 2 == 0 ? PAPER_DARK : RULE);
			ctx.fill(this.mid + 2, this.by + this.bh + 1 + i, this.bx + this.bw + 2 - i, this.by + this.bh + 2 + i, i % 2 == 0 ? PAPER_DARK : RULE);
		}
		ctx.fill(this.bx, this.by, this.mid - 1, this.by + this.bh, PAPER);
		ctx.fill(this.mid + 1, this.by, this.bx + this.bw, this.by + this.bh, PAPER);
		for (int i = 0; i < 8; i++) {   // 제본 쪽 그늘
			int a = 34 - i * 4;
			ctx.fill(this.mid - 1 - i - 1, this.by, this.mid - 1 - i, this.by + this.bh, (a << 24) | 0x3A2A18);
			ctx.fill(this.mid + 1 + i, this.by, this.mid + 2 + i, this.by + this.bh, (a << 24) | 0x3A2A18);
		}
		ctx.fill(this.mid - 1, this.by, this.mid + 1, this.by + this.bh, 0xFF8C7C66);

		Spread s = this.spreads.get(this.spread);
		if (s.category() == null) {
			drawContents(ctx, mouseX, mouseY);
		} else {
			drawChapterPage(ctx, s, mouseX, mouseY);
			drawDetail(ctx, mouseX, mouseY);
		}
		drawFolio(ctx, mouseX, mouseY);
		drawFlip(ctx);
	}

	private void drawRibbons(DrawContext ctx, int mouseX, int mouseY) {
		Spread cur = this.spreads.get(this.spread);
		int x = this.bx + 12;
		for (int i = 0; i <= WorkbenchRecipes.Category.values().length; i++) {
			WorkbenchRecipes.Category c = i == 0 ? null : WorkbenchRecipes.Category.values()[i - 1];
			boolean active = cur.category() == c;
			boolean hov = mouseX >= x && mouseX < x + 20 && mouseY >= this.by - 22 && mouseY < this.by;
			int top = this.by - (active ? 22 : hov ? 19 : 16);
			ctx.fill(x, top, x + 20, this.by, RIBBON[i]);
			ctx.fill(x, top, x + 20, top + 1, 0x40FFFFFF);
			ctx.fill(x + 19, top, x + 20, this.by, 0x30000000);
			ctx.getMatrices().push();
			ctx.getMatrices().translate(x + 3, top + 2, 0);
			ctx.getMatrices().scale(0.875f, 0.875f, 1.0f);
			ctx.drawItem(ribbonIcon(c), 0, 0);
			ctx.getMatrices().pop();
			x += 23;
		}
	}

	private static ItemStack ribbonIcon(WorkbenchRecipes.Category c) {
		if (c == null) {
			return new ItemStack(Items.BOOK);
		}
		return switch (c) {
			case BODY -> ModItems.kitStack();
			case LENS -> new ItemStack(ModItems.LENS_SIGMA_18_50);
			case FLASH -> new ItemStack(ModItems.FLASH_SPEEDLITE);
			case GRIP -> new ItemStack(ModItems.GRIP_SHOOTING);
			case FINDER -> new ItemStack(ModItems.FINDER_LOUPE);
			case FILTER -> new ItemStack(ModItems.FILTER_CPL);
			case PARTS -> new ItemStack(ModItems.LENS_ELEMENT);
		};
	}

	private void heading(DrawContext ctx, String roman, String title, String sub, int x, int y) {
		TextRenderer tr = this.textRenderer;
		ctx.drawText(tr, roman, x, y, RED, false);
		ctx.drawText(tr, title, x + tr.getWidth(roman) + 6, y, INK, false);
		ClientRigHud.small(ctx, tr, sub, x, y + 11, INK_DIM);
		ctx.fill(x, y + 20, x + this.pageW - 20, y + 21, RULE);
	}

	private void drawContents(DrawContext ctx, int mouseX, int mouseY) {
		TextRenderer tr = this.textRenderer;
		int x = this.bx + 12, y = this.by + 12;
		ctx.getMatrices().push();
		ctx.getMatrices().translate(x, y, 0);
		ctx.getMatrices().scale(1.5f, 1.5f, 1.0f);
		ctx.drawText(tr, "SHUTTERRIG", 0, 0, INK, false);
		ctx.getMatrices().pop();
		ClientRigHud.small(ctx, tr, Text.translatable("workbench.shutter_rig.catalog").getString(), x, y + 15, RED);
		ctx.fill(x, y + 25, x + this.pageW - 20, y + 26, INK);
		y += 34;
		ClientRigHud.small(ctx, tr, Text.translatable("workbench.shutter_rig.contents").getString().toUpperCase(Locale.ROOT), x, y, INK_DIM);
		y += 11;
		this.contentsRects.clear();
		WorkbenchRecipes.Category[] cats = WorkbenchRecipes.Category.values();
		for (int i = 0; i < cats.length; i++) {
			WorkbenchRecipes.Category c = cats[i];
			int first = firstSpreadOf(c);
			boolean hov = mouseX >= x && mouseX < x + this.pageW - 20 && mouseY >= y - 1 && mouseY < y + 11;
			String left = ROMAN[i] + "   " + c.title().getString();
			String right = String.valueOf(first * 2 + 1);
			int col = hov ? RED : INK;
			ctx.drawText(tr, left, x, y, col, false);
			int lw = tr.getWidth(left), rw = tr.getWidth(right);
			int rx = x + this.pageW - 20 - rw;
			for (int dx = x + lw + 4; dx < rx - 4; dx += 3) {
				ctx.fill(dx, y + 6, dx + 1, y + 7, RULE);
			}
			ctx.drawText(tr, right, rx, y, col, false);
			ClientRigHud.small(ctx, tr, WorkbenchRecipes.of(c).size() + "", x + lw + 4, y - 4, INK_DIM);
			this.contentsRects.add(new int[] {x, y - 1, this.pageW - 20, 12, first});
			y += 13;
		}

		// 오른쪽: 표지 그림 + 사용법
		int rx0 = this.mid + 12;
		int cx = this.mid + this.pageW / 2 + 2, cy = this.by + 64;
		drawModel(ctx, ModItems.kitStack(), cx, cy, Math.min(this.pageW, 120) * 0.85f);
		int ty = this.by + 118;
		ctx.fill(rx0, ty - 4, rx0 + this.pageW - 20, ty - 3, RULE);
		for (String key : new String[] {"workbench.shutter_rig.guide1", "workbench.shutter_rig.guide2", "workbench.shutter_rig.guide3",
				"workbench.shutter_rig.guide4"}) {
			for (var line : tr.wrapLines(Text.translatable(key), (int) ((this.pageW - 22) / 0.75f))) {
				ctx.getMatrices().push();
				ctx.getMatrices().translate(rx0, ty, 0);
				ctx.getMatrices().scale(0.75f, 0.75f, 1.0f);
				ctx.drawText(tr, line, 0, 0, INK_DIM, false);
				ctx.getMatrices().pop();
				ty += 8;
			}
			ty += 4;
		}
	}

	private void drawChapterPage(DrawContext ctx, Spread s, int mouseX, int mouseY) {
		TextRenderer tr = this.textRenderer;
		int x = this.bx + 12, y = this.by + 10;
		int ci = s.category().ordinal();
		String sub = s.category().title().getString().toUpperCase(Locale.ROOT) + (s.pages() > 1 ? "  ·  " + (s.page() + 1) + " / " + s.pages() : "");
		heading(ctx, ROMAN[ci], s.category().title().getString(), sub, x, y);
		y += 27;
		int sel = MathHelper.clamp(this.selection.getOrDefault(this.spread, 0), 0, Math.max(0, s.items().size() - 1));
		for (int i = 0; i < s.items().size(); i++) {
			WorkbenchRecipes.Recipe r = s.items().get(i);
			int ry = y + i * ROW;
			boolean hov = mouseX >= x - 2 && mouseX < x + this.pageW - 18 && mouseY >= ry - 2 && mouseY < ry + ROW - 3;
			boolean isSel = i == sel;
			if (isSel) {
				ctx.fill(x - 4, ry - 2, x + this.pageW - 18, ry + ROW - 3, 0x22B4512E);
				ctx.fill(x - 4, ry - 2, x - 2, ry + ROW - 3, RED);
			} else if (hov) {
				ctx.fill(x - 4, ry - 2, x + this.pageW - 18, ry + ROW - 3, 0x12000000);
			}
			ItemStack st = r.resultStack();
			ctx.drawItem(st, x, ry + 1);
			ctx.drawText(tr, tr.trimToWidth(st.getName().getString(), this.pageW - 58), x + 21, ry + 2, INK, false);
			boolean ok = WorkbenchRecipes.canCraft(this.client.player, r);
			ClientRigHud.small(ctx, tr, Text.translatable(ok ? "workbench.shutter_rig.ready" : "workbench.shutter_rig.missing").getString(),
					x + 21, ry + 12, ok ? GOOD : INK_DIM);
			if (r.count() > 1) {
				String c = "×" + r.count();
				ClientRigHud.small(ctx, tr, c, x + this.pageW - 22 - (int) (tr.getWidth(c) * 0.75f), ry + 12, INK_DIM);
			}
			ctx.fill(x, ry + ROW - 4, x + this.pageW - 20, ry + ROW - 3, 0x30CFC5B4);
		}
	}

	private float viewYaw() {
		long idle = System.currentTimeMillis() - this.lastInteract;
		return this.dragging || idle < 1500 ? this.yaw : this.yaw + (idle - 1500) * 0.03f;
	}

	private void drawModel(DrawContext ctx, ItemStack stack, int cx, int cy, float s) {
		// 종이 위 그림자
		for (int i = 0; i < 5; i++) {
			int w = (int) (s * (0.42f - i * 0.06f));
			ctx.fill(cx - w, cy + (int) (s * 0.33f) + i % 2, cx + w, cy + (int) (s * 0.33f) + 1 + i % 2, 0x14000000);
		}
		MatrixStack ms = ctx.getMatrices();
		ms.push();
		ms.translate(cx, cy, 200.0f);
		ms.multiplyPositionMatrix(new Matrix4f().scaling(1.0f, -1.0f, 1.0f));
		ms.scale(s, s, s);
		ms.multiply(RotationAxis.POSITIVE_X.rotationDegrees(this.pitch));
		ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(viewYaw()));
		DiffuseLighting.enableGuiDepthLighting();
		this.client.getItemRenderer().renderItem(stack, ModelTransformationMode.FIXED, LightmapTextureManager.MAX_LIGHT_COORDINATE,
				OverlayTexture.DEFAULT_UV, ms, ctx.getVertexConsumers(), this.client.world, 0);
		ctx.draw();
		ms.pop();
	}

	private int[] previewBox() {
		int x = this.mid + 10, y = this.by + 8;
		return new int[] {x, y, this.pageW - 18, Math.max(60, this.bh * 2 / 5)};
	}

	private int[] craftButton() {
		int w = 62, h = 16;
		return new int[] {this.bx + this.bw - 12 - w, this.by + this.bh - 12 - h - 8, w, h};
	}

	private void drawDetail(DrawContext ctx, int mouseX, int mouseY) {
		WorkbenchRecipes.Recipe r = selected();
		if (r == null) {
			return;
		}
		TextRenderer tr = this.textRenderer;
		ItemStack result = r.resultStack();
		int[] pv = previewBox();
		drawModel(ctx, result, pv[0] + pv[2] / 2, pv[1] + pv[3] / 2, Math.min(pv[2], pv[3]) * 0.95f);
		int x = pv[0] + 2, ty = pv[1] + pv[3] + 4;
		String name = result.getName().getString() + (r.count() > 1 ? "  ×" + r.count() : "");
		ctx.drawText(tr, tr.trimToWidth(name, pv[2]), x, ty, INK, false);
		ctx.fill(x, ty + 10, x + pv[2] - 4, ty + 11, RULE);
		ty += 14;
		List<Text> lines = result.getTooltip(this.client.player, TooltipContext.BASIC);
		int shown = 0;
		for (int i = 1; i < lines.size() && shown < 3; i++) {
			String t = lines.get(i).getString();
			if (t.isBlank()) {
				continue;
			}
			ClientRigHud.small(ctx, tr, tr.trimToWidth(t, (int) ((pv[2] - 4) / 0.75f)), x, ty, INK_DIM);
			ty += 8;
			shown++;
		}

		// 재료 (두 줄 칸)
		int[] cb = craftButton();
		int rows = (r.ingredients().size() + 1) / 2;
		int my = Math.max(ty + 3, cb[1] - 6 - rows * 17 - 9);
		ClientRigHud.small(ctx, tr, Text.translatable("workbench.shutter_rig.materials").getString().toUpperCase(Locale.ROOT), x, my, RED);
		my += 9;
		this.ingredientRects.clear();
		int colW = (pv[2] - 4) / 2;
		boolean creative = this.client.player.getAbilities().creativeMode;
		for (int i = 0; i < r.ingredients().size(); i++) {
			WorkbenchRecipes.Ingredient ing = r.ingredients().get(i);
			int ix = x + (i % 2) * colW, iy = my + (i / 2) * 17;
			int have = WorkbenchRecipes.count(this.client.player.getInventory(), ing.item());
			boolean enough = creative || have >= ing.count();
			ItemStack st = new ItemStack(ing.item());
			ctx.drawItem(st, ix, iy);
			ClientRigHud.small(ctx, tr, tr.trimToWidth(st.getName().getString(), (int) ((colW - 20) / 0.75f)), ix + 18, iy + 1, INK_DIM);
			ClientRigHud.small(ctx, tr, have + " / " + ing.count(), ix + 18, iy + 9, enough ? GOOD : BAD);
			this.ingredientRects.add(new int[] {ix, iy, i});
		}

		// 제작 도장
		boolean ok = WorkbenchRecipes.canCraft(this.client.player, r);
		boolean hov = in(mouseX, mouseY, cb);
		int col = ok ? RED : RULE;
		if (ok && hov) {
			ctx.fill(cb[0], cb[1], cb[0] + cb[2], cb[1] + cb[3], 0x28B4512E);
		}
		ClientRigHud.outline(ctx, cb[0], cb[1], cb[2], cb[3], col);
		ClientRigHud.outline(ctx, cb[0] + 2, cb[1] + 2, cb[2] - 4, cb[3] - 4, col);
		String label = Text.translatable("workbench.shutter_rig.craft").getString().toUpperCase(Locale.ROOT) + (Screen.hasShiftDown() ? " ×4" : "");
		ctx.drawText(tr, label, cb[0] + (cb[2] - tr.getWidth(label)) / 2, cb[1] + 4, ok ? RED : INK_DIM, false);
	}

	/** 쪽 번호 + 넘김 화살표 (책장 모서리 접힘). */
	private void drawFolio(DrawContext ctx, int mouseX, int mouseY) {
		TextRenderer tr = this.textRenderer;
		int left = this.spread * 2 + 1, right = left + 1;
		int fy = this.by + this.bh - 11;
		ctx.drawText(tr, String.valueOf(left), this.bx + this.pageW / 2 - tr.getWidth(String.valueOf(left)) / 2, fy, INK_DIM, false);
		ctx.drawText(tr, String.valueOf(right), this.mid + this.pageW / 2 - tr.getWidth(String.valueOf(right)) / 2, fy, INK_DIM, false);
		if (this.spread > 0) {
			boolean hov = in(mouseX, mouseY, prevArea());
			corner(ctx, this.bx, this.by + this.bh, -1, hov);
			ctx.drawText(tr, "‹", this.bx + 4, this.by + this.bh - 12, hov ? RED : INK_DIM, false);
		}
		if (this.spread < this.spreads.size() - 1) {
			boolean hov = in(mouseX, mouseY, nextArea());
			corner(ctx, this.bx + this.bw, this.by + this.bh, 1, hov);
			ctx.drawText(tr, "›", this.bx + this.bw - 8, this.by + this.bh - 12, hov ? RED : INK_DIM, false);
		}
	}

	/** 아래 모서리 접힌 종이 삼각형. side -1 = 왼쪽 아래, +1 = 오른쪽 아래. */
	private void corner(DrawContext ctx, int cx, int cy, int side, boolean hov) {
		int size = hov ? 16 : 12;
		for (int i = 0; i < size; i++) {
			int x0 = side > 0 ? cx - size + i : cx;
			int x1 = side > 0 ? cx : cx + size - i;
			ctx.fill(x0, cy - size + i, x1, cy - size + i + 1, i == 0 ? RULE : PAPER_DARK);
		}
		for (int i = 0; i < size; i++) {   // 접힌 자국
			int x = side > 0 ? cx - size + i : cx + size - i - 1;
			ctx.fill(x, cy - size + i, x + 1, cy - size + i + 1, 0x40000000);
		}
	}

	/** 넘기는 중인 종이: 앞 절반은 오른쪽(또는 왼쪽) 쪽이 제본으로 접혀 들어가고, 뒤 절반은 반대쪽에서 펴짐. */
	private void drawFlip(DrawContext ctx) {
		float t = (System.currentTimeMillis() - this.flipStart) / 260.0f;
		if (t >= 1.0f || this.flipStart == 0) {
			return;
		}
		boolean fwd = this.flipDir > 0;
		float k = t < 0.5f ? (float) Math.cos(t * Math.PI) : (float) -Math.cos(t * Math.PI);
		int w = Math.max(1, (int) (this.pageW * Math.abs(k)));
		boolean onRight = (t < 0.5f) == fwd;
		int x0 = onRight ? this.mid + 1 : this.mid - 1 - w;
		int x1 = onRight ? this.mid + 1 + w : this.mid - 1;
		int shade = (int) (70 * (1.0f - Math.abs(k)));
		int alpha = t > 0.8f ? (int) (255 * (1.0f - (t - 0.8f) / 0.2f)) : 255;
		ctx.fill(x0, this.by - 1, x1, this.by + this.bh + 1, (alpha << 24) | (PAPER & 0xFFFFFF));
		ctx.fill(x0, this.by - 1, x1, this.by + this.bh + 1, (Math.min(alpha, shade) << 24) | 0x3A2A18);
		int edge = onRight ? x1 - 1 : x0;
		ctx.fill(edge, this.by - 1, edge + 1, this.by + this.bh + 1, (Math.min(alpha, 120) << 24) | 0x3A2A18);
	}

	private void drawHovered(DrawContext ctx, int mouseX, int mouseY) {
		WorkbenchRecipes.Recipe r = selected();
		if (r == null) {
			return;
		}
		for (int[] rect : this.ingredientRects) {
			if (mouseX >= rect[0] && mouseX < rect[0] + 16 && mouseY >= rect[1] && mouseY < rect[1] + 16) {
				ctx.drawTooltip(this.textRenderer, List.of(new ItemStack(r.ingredients().get(rect[2]).item()).getName()), mouseX, mouseY);
			}
		}
	}

	// ------------------------------------------------------------------------------------------
	// 입력

	private static boolean in(double mx, double my, int[] r) {
		return mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3];
	}

	private int[] prevArea() {
		return new int[] {this.bx - 4, this.by + this.bh - 20, 26, 24};
	}

	private int[] nextArea() {
		return new int[] {this.bx + this.bw - 22, this.by + this.bh - 20, 26, 24};
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		this.lastInteract = System.currentTimeMillis();
		// 책갈피 리본
		int x = this.bx + 12;
		for (int i = 0; i <= WorkbenchRecipes.Category.values().length; i++) {
			if (mouseX >= x && mouseX < x + 20 && mouseY >= this.by - 22 && mouseY < this.by) {
				turnTo(i == 0 ? 0 : firstSpreadOf(WorkbenchRecipes.Category.values()[i - 1]));
				return true;
			}
			x += 23;
		}
		if (this.spread > 0 && in(mouseX, mouseY, prevArea())) {
			turnTo(this.spread - 1);
			return true;
		}
		if (this.spread < this.spreads.size() - 1 && in(mouseX, mouseY, nextArea())) {
			turnTo(this.spread + 1);
			return true;
		}
		Spread s = this.spreads.get(this.spread);
		if (s.category() == null) {
			for (int[] r : this.contentsRects) {
				if (in(mouseX, mouseY, r)) {
					turnTo(r[4]);
					return true;
				}
			}
			return super.mouseClicked(mouseX, mouseY, button);
		}
		// 왼쪽 쪽 목록
		int lx = this.bx + 12, ly = this.by + 37;
		for (int i = 0; i < s.items().size(); i++) {
			int ry = ly + i * ROW;
			if (mouseX >= lx - 4 && mouseX < lx + this.pageW - 18 && mouseY >= ry - 2 && mouseY < ry + ROW - 3) {
				if (this.selection.getOrDefault(this.spread, 0) != i) {
					this.selection.put(this.spread, i);
					this.client.getSoundManager().play(PositionedSoundInstance.master(ModSounds.SHUTTER_FOCUS_BEEP, 1.8f, 0.12f));
				}
				return true;
			}
		}
		WorkbenchRecipes.Recipe r = selected();
		if (r != null && in(mouseX, mouseY, craftButton())) {
			if (WorkbenchRecipes.canCraft(this.client.player, r)) {
				PacketByteBuf buf = PacketByteBufs.create();
				buf.writeString(r.id(), 64);
				buf.writeByte(Screen.hasShiftDown() ? 4 : 1);
				ClientPlayNetworking.send(ModPackets.WORKBENCH_CRAFT, buf);
			}
			return true;
		}
		if (in(mouseX, mouseY, previewBox())) {
			this.yaw = viewYaw();
			this.dragging = true;
			return true;
		}
		return super.mouseClicked(mouseX, mouseY, button);
	}

	@Override
	public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
		if (this.dragging) {
			this.yaw += (float) deltaX * 1.2f;
			this.pitch = MathHelper.clamp(this.pitch + (float) deltaY, -70.0f, 70.0f);
			this.lastInteract = System.currentTimeMillis();
			return true;
		}
		return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
	}

	@Override
	public boolean mouseReleased(double mouseX, double mouseY, int button) {
		this.dragging = false;
		return super.mouseReleased(mouseX, mouseY, button);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
		turnTo(this.spread - (int) Math.signum(amount));
		return true;
	}

	@Override
	public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
		if (keyCode == GLFW.GLFW_KEY_RIGHT || keyCode == GLFW.GLFW_KEY_PAGE_DOWN) {
			turnTo(this.spread + 1);
			return true;
		}
		if (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_PAGE_UP) {
			turnTo(this.spread - 1);
			return true;
		}
		return super.keyPressed(keyCode, scanCode, modifiers);
	}
}
```

## `src/client/java/com/shutter_rig/client/PhotoCapture.java`

```java
package com.shutter_rig.client;

import java.io.File;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;
import net.minecraft.util.math.MathHelper;

import com.shutter_rig.FrameMath;
import com.shutter_rig.RigState;
import com.shutter_rig.ShutterRigMod;

/**
 * 사진 모드: 실제 스크린샷 촬영.
 *
 * <ol>
 *   <li>셔터를 누르면 요청만 걸어 두고</li>
 *   <li>WorldRenderEvents.END (월드는 다 그렸고 손·HUD 는 아직) 시점에 프레임버퍼를 읽어</li>
 *   <li>HUD 프레임과 똑같은 영역(렌즈 화각, 3:2)으로 자르고, 비네팅·플래시 필·장노출 게인을 입혀</li>
 *   <li>IO 스레드에서 .minecraft/screenshots/shutter_rig/ 에 PNG 로 저장, 화면 구석에 리뷰 썸네일 표시</li>
 * </ol>
 */
public final class PhotoCapture {
	public static final Identifier REVIEW_TEXTURE = ShutterRigMod.id("photo_review");
	private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.ROOT);

	private static Request pending;

	// HUD 리뷰 썸네일
	public static boolean reviewReady;
	public static int reviewWidth;
	public static int reviewHeight;
	public static long reviewStartNanos;
	public static String reviewName = "";

	private PhotoCapture() {
	}

	private record Request(float focal, float magnification, float vignette, float fill, float longExposure, int frameNo,
			float gain, float saturation, boolean infrared, float bokeh, float distortion, float film,
			float tiltShift, float anamorphic, float bloom, float mono) {
	}

	public static void request(RigState.Stats stats, float focal, float longExposureSeconds, int frameNo) {
		pending = new Request(stats.frameFocal(focal), ClientRigState.aim > 0.5f ? stats.aimMagnification : 1.0f, stats.vignette,
				stats.hasFlash ? Math.max(stats.photoFill, 0.2f) : 0.0f, longExposureSeconds, frameNo,
				stats.photoGain, stats.photoSaturation, stats.photoIR, stats.photoBokeh, stats.photoDistortion, stats.photoFilm,
				stats.photoTiltShift, stats.photoAnamorphic, stats.photoBloom, stats.photoMono);
		if (stats.hasFlash) {
			ClientRigState.flash(0.7f, 90);
		}
	}

	/** 렌더 스레드, 월드 렌더 직후. */
	public static void onWorldRenderEnd() {
		Request req = pending;
		if (req == null) {
			return;
		}
		pending = null;
		MinecraftClient mc = MinecraftClient.getInstance();
		NativeImage shot;
		try {
			shot = ScreenshotRecorder.takeScreenshot(mc.getFramebuffer());
		} catch (Exception e) {
			ShutterRigMod.LOGGER.error("[ShutterRig] framebuffer read failed", e);
			return;
		}
		float screenFov = ClientRigState.lastWorldFov;
		File dir = new File(mc.runDirectory, "screenshots/shutter_rig");
		Util.getIoWorkerExecutor().execute(() -> develop(mc, shot, req, screenFov, dir));
	}

	/** IO 스레드: 자르기 + 현상 + 저장 + 썸네일. */
	private static void develop(MinecraftClient mc, NativeImage shot, Request req, float screenFov, File dir) {
		NativeImage out = null;
		try {
			int w = shot.getWidth();
			int h = shot.getHeight();
			// HUD 프레임과 같은 영역: 렌즈 수직 화각 / 화면 수직 화각, 3:2
			double lensHalf = FrameMath.halfTanV(req.focal()) / req.magnification();
			double screenHalf = Math.tan(Math.toRadians(screenFov * 0.5));
			double frac = MathHelper.clamp(lensHalf / screenHalf, 0.08, 1.0);
			int ch = (int) Math.round(h * frac);
			int cw = (int) Math.round(ch * FrameMath.ASPECT);
			if (cw > w) {
				cw = w;
				ch = (int) Math.round(w / FrameMath.ASPECT);
			}
			cw = Math.max(16, cw);
			ch = Math.max(16, ch);
			int x0 = (w - cw) / 2;
			int y0 = (h - ch) / 2;

			float gain = (float) Math.min(6.0, Math.pow(2.0, req.longExposure() * 1.2)) * req.gain();
			float vig = req.vignette();
			float hx = cw * 0.5f, hy = ch * 0.5f;
			float invDiag = 1.0f / (float) Math.sqrt(hx * hx + hy * hy);
			float k = req.distortion();
			int n = cw * ch;
			float[] rr = new float[n], gg = new float[n], bb = new float[n], rad = new float[n];
			for (int y = 0; y < ch; y++) {
				float dy = y - hy;
				for (int x = 0; x < cw; x++) {
					float dx = x - hx;
					float r = (float) Math.sqrt(dx * dx + dy * dy) * invDiag;   // 0 중심 ~ 1 모서리
					int sx = x0 + x, sy = y0 + y;
					if (k > 0.0f) {
						// 배럴 왜곡: 바깥으로 갈수록 더 넓은 범위를 끌어옴 (피시아이)
						float f = (1.0f + k * r * r) / (1.0f + k);
						sx = MathHelper.clamp(Math.round(x0 + hx + dx * f), 0, w - 1);
						sy = MathHelper.clamp(Math.round(y0 + hy + dy * f), 0, h - 1);
					}
					int abgr = shot.getColor(sx, sy);
					float g = gain * (1.0f - vig * r * r * (0.6f + 0.4f * r));
					if (req.fill() > 0.0f) {
						g *= 1.0f + req.fill() * (float) Math.exp(-r * r * 2.2f);
					}
					int i = y * cw + x;
					float cr = (abgr & 0xFF), cg = ((abgr >> 8) & 0xFF), cb = ((abgr >> 16) & 0xFF);
					if (req.infrared()) {
						// 적외선 가색: 빨강·파랑 교환 + 초록 반사 강조
						float t = cr; cr = cb; cb = t;
						cr = Math.min(255.0f, cr + cg * 0.35f);
					}
					float sat = 1.0f + req.saturation() + (req.infrared() ? 0.25f : 0.0f);
					if (sat != 1.0f) {
						float lum = 0.299f * cr + 0.587f * cg + 0.114f * cb;
						cr = lum + (cr - lum) * sat; cg = lum + (cg - lum) * sat; cb = lum + (cb - lum) * sat;
					}
					rr[i] = cr * g; gg[i] = cg * g; bb[i] = cb * g;
					rad[i] = r;
				}
			}
			if (req.bokeh() > 0.0f) {
				int br = Math.max(2, cw / 140);
				float[] r2 = blur(rr, cw, ch, br), g2 = blur(gg, cw, ch, br), b2 = blur(bb, cw, ch, br);
				for (int i = 0; i < n; i++) {
					float t = smoothstep(0.22f, 0.62f, rad[i]) * req.bokeh();
					rr[i] += (r2[i] - rr[i]) * t; gg[i] += (g2[i] - gg[i]) * t; bb[i] += (b2[i] - bb[i]) * t;
				}
			}
			if (req.tiltShift() > 0.0f) {
				// 틸트시프트 미니어처: 가운데 가로 띠만 선명, 위아래로 갈수록 흐림
				int br = Math.max(2, cw / 110);
				float[] r2 = blur(rr, cw, ch, br), g2 = blur(gg, cw, ch, br), b2 = blur(bb, cw, ch, br);
				for (int y = 0; y < ch; y++) {
					float t = smoothstep(0.1f, 0.4f, Math.abs(y - hy) / ch) * req.tiltShift();
					for (int x = 0; x < cw; x++) {
						int i = y * cw + x;
						rr[i] += (r2[i] - rr[i]) * t; gg[i] += (g2[i] - gg[i]) * t; bb[i] += (b2[i] - bb[i]) * t;
					}
				}
				float sat = 1.0f + 0.3f * req.tiltShift();
				for (int i = 0; i < n; i++) {
					float lum = 0.299f * rr[i] + 0.587f * gg[i] + 0.114f * bb[i];
					rr[i] = lum + (rr[i] - lum) * sat; gg[i] = lum + (gg[i] - lum) * sat; bb[i] = lum + (bb[i] - lum) * sat;
				}
			}
			if (req.bloom() > 0.0f) {
				// 블랙 미스트: 밝은 곳이 넓게 번지고 검정이 살짝 뜸
				float[] br = new float[n], bg = new float[n], bbb = new float[n];
				for (int i = 0; i < n; i++) {
					br[i] = Math.max(0f, rr[i] - 165f); bg[i] = Math.max(0f, gg[i] - 165f); bbb[i] = Math.max(0f, bb[i] - 165f);
				}
				int gr = Math.max(3, cw / 36);
				br = blur(blur(br, cw, ch, gr), cw, ch, gr); bg = blur(blur(bg, cw, ch, gr), cw, ch, gr); bbb = blur(blur(bbb, cw, ch, gr), cw, ch, gr);
				float k2 = req.bloom();
				for (int i = 0; i < n; i++) {
					rr[i] = rr[i] * (1 - 0.06f * k2) + 10f * k2 + br[i] * 1.1f * k2;
					gg[i] = gg[i] * (1 - 0.06f * k2) + 10f * k2 + bg[i] * 1.1f * k2;
					bb[i] = bb[i] * (1 - 0.06f * k2) + 10f * k2 + bbb[i] * 1.1f * k2;
				}
			}
			if (req.anamorphic() > 0.0f) {
				// 아나모픽: 밝은 점에서 가로로 길게 뻗는 파란 플레어
				float[] streak = new float[n];
				for (int i = 0; i < n; i++) {
					float lum = 0.299f * rr[i] + 0.587f * gg[i] + 0.114f * bb[i];
					streak[i] = Math.max(0f, lum - 195f);
				}
				int sr = Math.max(4, cw / 6);
				streak = hblur(hblur(streak, cw, ch, sr), cw, ch, sr);
				float k3 = req.anamorphic() * 2.2f;
				for (int i = 0; i < n; i++) {
					rr[i] += streak[i] * 0.25f * k3; gg[i] += streak[i] * 0.55f * k3; bb[i] += streak[i] * 1.0f * k3;
				}
			}
			if (req.mono() > 0.0f) {
				// 빨강 필터 흑백: 빨강 많이·파랑 적게 → 하늘이 어둡고 대비 강함
				for (int i = 0; i < n; i++) {
					float lum = 0.62f * rr[i] + 0.34f * gg[i] + 0.04f * bb[i];
					lum = (lum - 118f) * 1.2f + 118f;
					rr[i] += (lum - rr[i]) * req.mono(); gg[i] += (lum - gg[i]) * req.mono(); bb[i] += (lum - bb[i]) * req.mono();
				}
			}
			if (req.film() > 0.0f) {
				// 필름 색감: 따뜻한 하이라이트, 살짝 빠진 채도, 들뜬 검정, 입자
				float fa = req.film();
				java.util.Random grain = new java.util.Random(req.frameNo() * 31L + 7L);
				for (int i = 0; i < n; i++) {
					float lum = 0.299f * rr[i] + 0.587f * gg[i] + 0.114f * bb[i];
					float cr = lum + (rr[i] - lum) * 0.82f, cg = lum + (gg[i] - lum) * 0.82f, cb = lum + (bb[i] - lum) * 0.82f;
					cr *= 1.06f; cg *= 1.01f; cb *= 0.88f;
					float lift = 18.0f, noise = (float) grain.nextGaussian() * 6.0f;
					cr = lift + cr * (1 - lift / 255f) + noise; cg = lift + cg * (1 - lift / 255f) + noise; cb = lift * 0.9f + cb * (1 - lift / 255f) + noise;
					rr[i] += (cr - rr[i]) * fa; gg[i] += (cg - gg[i]) * fa; bb[i] += (cb - bb[i]) * fa;
				}
			}
			// 아나모픽 2.39:1 레터박스
			int bar = req.anamorphic() > 0.0f ? Math.round(ch * (1.0f - (float) (FrameMath.ASPECT / 2.39)) * 0.5f) : 0;
			out = new NativeImage(cw, ch, false);
			for (int y = 0; y < ch; y++) {
				for (int x = 0; x < cw; x++) {
					int i = y * cw + x;
					if (y < bar || y >= ch - bar) {
						out.setColor(x, y, 0xFF000000);
						continue;
					}
					int r8 = tone(rr[i]), g8 = tone(gg[i]), b8 = tone(bb[i]);
					out.setColor(x, y, 0xFF000000 | (b8 << 16) | (g8 << 8) | r8);
				}
			}
			shot.close();

			// SD 카드로: 긴 변 480px JPEG 으로 줄여 서버에 올림 (월드에 저장, 카드에는 id)
			int ow = Math.min(480, cw);
			int oh = Math.max(1, Math.round(ow * ch / (float) cw));
			NativeImage small = new NativeImage(ow, oh, false);
			out.resizeSubRectTo(0, 0, cw, ch, small);
			byte[] jpeg = com.shutter_rig.client.photo.PhotoCache.encodeJpeg(small, 0.86f);
			small.close();
			java.util.UUID photoId = java.util.UUID.randomUUID();
			com.shutter_rig.client.photo.PhotoCache.putLocal(mc, photoId, jpeg);
			mc.execute(() -> com.shutter_rig.client.photo.PhotoCache.upload(photoId, jpeg));
			String name = String.format(Locale.ROOT, "#%04d", req.frameNo() % 10000);

			int tw = 132;
			int th = Math.max(8, Math.round(tw / (float) FrameMath.ASPECT));
			NativeImage thumb = new NativeImage(tw, th, false);
			out.resizeSubRectTo(0, 0, cw, ch, thumb);
			out.close();
			out = null;

			mc.execute(() -> {
				mc.getTextureManager().registerTexture(REVIEW_TEXTURE, new NativeImageBackedTexture(thumb));
				reviewReady = true;
				reviewWidth = tw;
				reviewHeight = th;
				reviewName = name;
				reviewStartNanos = System.nanoTime();
			});
		} catch (Exception e) {
			ShutterRigMod.LOGGER.error("[ShutterRig] photo develop failed", e);
			if (out != null) {
				out.close();
			}
		} finally {
			shot.close();   // NativeImage.close() 는 여러 번 불러도 안전
		}
	}

	private static float smoothstep(float a, float b, float x) {
		float t = MathHelper.clamp((x - a) / (b - a), 0.0f, 1.0f);
		return t * t * (3.0f - 2.0f * t);
	}

	/** 분리형 박스 블러 2회 (가우시안 근사). */
	private static float[] blur(float[] src, int w, int h, int r) {
		float[] a = src.clone(), b = new float[src.length];
		for (int pass = 0; pass < 2; pass++) {
			for (int y = 0; y < h; y++) {
				float acc = 0; int row = y * w;
				for (int x = -r; x <= r; x++) acc += a[row + MathHelper.clamp(x, 0, w - 1)];
				for (int x = 0; x < w; x++) {
					b[row + x] = acc / (2 * r + 1);
					acc += a[row + Math.min(w - 1, x + r + 1)] - a[row + Math.max(0, x - r)];
				}
			}
			for (int x = 0; x < w; x++) {
				float acc = 0;
				for (int y = -r; y <= r; y++) acc += b[MathHelper.clamp(y, 0, h - 1) * w + x];
				for (int y = 0; y < h; y++) {
					a[y * w + x] = acc / (2 * r + 1);
					acc += b[Math.min(h - 1, y + r + 1) * w + x] - b[Math.max(0, y - r) * w + x];
				}
			}
		}
		return a;
	}

	/** 부드러운 하이라이트 숄더가 있는 톤 커브 (입력은 게인 적용된 0~255+ 값). */
	/** 가로 방향 박스 블러 (아나모픽 플레어). */
	private static float[] hblur(float[] src, int w, int h, int r) {
		float[] out = new float[src.length];
		float inv = 1.0f / (2 * r + 1);
		for (int y = 0; y < h; y++) {
			int row = y * w;
			float acc = 0f;
			for (int x = -r; x <= r; x++) {
				acc += src[row + MathHelper.clamp(x, 0, w - 1)];
			}
			for (int x = 0; x < w; x++) {
				out[row + x] = acc * inv;
				acc += src[row + Math.min(w - 1, x + r + 1)] - src[row + Math.max(0, x - r)];
			}
		}
		return out;
	}

	private static int tone(float c) {
		float x = Math.max(0.0f, c) / 255.0f;
		float y = x <= 0.8f ? x : 0.8f + (1.0f - (float) Math.exp(-(x - 0.8f) * 5.0f)) * 0.2f;
		return MathHelper.clamp(Math.round(y * 255.0f), 0, 255);
	}
}
```

## `src/client/java/com/shutter_rig/client/CaptureEffects.java`

```java
package com.shutter_rig.client;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.math.Vec3d;

import com.shutter_rig.ModPackets;
import com.shutter_rig.ShutterRigMod;
import com.shutter_rig.client.anim.CameraAnimations;

/** S2C capture_fx 연출: 초점 브라켓 파티클, 화이트 플래시 오버레이, 피격자 눈부심. */
public final class CaptureEffects {
	private CaptureEffects() {
	}

	public static void play(MinecraftClient client, ModPackets.CaptureFx fx) {
		ClientWorld world = client.world;
		if (world == null || client.player == null) {
			return;
		}
		int me = client.player.getId();
		boolean mine = fx.shooterId == me;
		boolean bulb = fx.has(ModPackets.CaptureFx.FLAG_BULB);
		boolean flash = fx.has(ModPackets.CaptureFx.FLAG_FLASH);

		for (ModPackets.CaptureFx.Hit hit : fx.hits) {
			double color = bulb ? 2.0 : (hit.center() ? 1.0 : 0.0);
			world.addParticle(ShutterRigMod.FOCUS_BRACKET, true, hit.x(), hit.y(), hit.z(), hit.size(), color, bulb ? 1.4 : 1.0);
			if (hit.center() && !bulb) {
				world.addParticle(ShutterRigMod.FOCUS_BRACKET, true, hit.x(), hit.y(), hit.z(), hit.size() * 0.45, 1.0, 0.7);
			}
			if (hit.entityId() == me && (flash || bulb)) {
				ClientRigState.flash(bulb ? 0.95f : 0.8f, bulb ? 520 : 380);   // 내가 찍힘: 눈부심
			}
		}

		if (!mine) {
			CameraAnimations.onShot(fx.shooterId);
		}
		if (mine) {
			if (bulb) {
				ClientRigState.flash(1.0f, 220);
				ClientRigState.lastShotNanos = System.nanoTime();
			}
			return;
		}
		// 다른 사람이 찍을 때: 플래시가 있으면 카메라 앞에 섬광 입자
		if (flash || bulb) {
			Vec3d o = fx.origin;
			world.addParticle(ParticleTypes.FLASH, o.x, o.y + 0.2, o.z, 0.0, 0.0, 0.0);
		}
		if (bulb && fx.radius > 0) {
			int n = 18;
			for (int i = 0; i < n; i++) {
				double a = Math.PI * 2 * i / n;
				world.addParticle(ShutterRigMod.FOCUS_BRACKET, true, fx.origin.x + Math.cos(a) * fx.radius * 0.5,
						fx.origin.y - 0.4, fx.origin.z + Math.sin(a) * fx.radius * 0.5, 0.5, 2.0, 0.8);
			}
		}
	}
}
```

## `src/client/java/com/shutter_rig/client/FocusBracketParticle.java`

```java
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
```

## `src/client/java/com/shutter_rig/client/anim/CameraAnimations.java`

```java
package com.shutter_rig.client.anim;

import java.util.HashMap;
import java.util.Map;

import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationAccess;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationFactory;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.util.Identifier;

import com.shutter_rig.ShutterRigMod;
import com.shutter_rig.client.ClientRigState;

/** playerAnimator 연결: 플레이어마다 {@link CameraPoseAnimation} 레이어 하나 (우선순위 1000). */
public final class CameraAnimations {
	public static final Identifier LAYER = ShutterRigMod.id("camera_pose");
	private static final Map<Integer, Long> SHOTS = new HashMap<>();

	private CameraAnimations() {
	}

	public static void init() {
		PlayerAnimationFactory.ANIMATION_DATA_FACTORY.registerFactory(LAYER, 1000, CameraPoseAnimation::new);
	}

	/** 활성 여부와 상관없이 모든 플레이어의 가중치를 갱신 (IAnimation.tick 은 활성일 때만 불리므로). */
	public static void tick(MinecraftClient mc) {
		if (mc.world == null) {
			SHOTS.clear();
			return;
		}
		for (AbstractClientPlayerEntity p : mc.world.getPlayers()) {
			CameraPoseAnimation anim = get(p);
			if (anim != null) {
				anim.update();
			}
		}
		if (mc.world.getTime() % 200 == 0) {
			long now = System.nanoTime();
			SHOTS.values().removeIf(t -> now - t > 2_000_000_000L);
		}
	}

	private static CameraPoseAnimation get(AbstractClientPlayerEntity p) {
		try {
			IAnimation a = PlayerAnimationAccess.getPlayerAssociatedData(p).get(LAYER);
			return a instanceof CameraPoseAnimation c ? c : null;
		} catch (RuntimeException e) {
			return null;
		}
	}

	/** capture_fx 를 받았을 때 (다른 플레이어의 셔터 반동). */
	public static void onShot(int entityId) {
		SHOTS.put(entityId, System.nanoTime());
	}

	/** 반동 세기 1 → 0 (0.22초). */
	static float recoil(AbstractClientPlayerEntity p) {
		long t = p == MinecraftClient.getInstance().player ? ClientRigState.lastShotNanos : SHOTS.getOrDefault(p.getId(), 0L);
		double dt = (System.nanoTime() - t) / 1.0E9;
		if (t == 0L || dt < 0.0 || dt > 0.22) {
			return 0.0f;
		}
		float k = (float) (1.0 - dt / 0.22);
		return k * k;
	}
}
```

## `src/client/java/com/shutter_rig/client/anim/CameraPoseAnimation.java`

```java
package com.shutter_rig.client.anim;

import dev.kosmx.playerAnim.api.TransformType;
import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.core.util.Vec3f;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.entity.EntityPose;
import net.minecraft.util.math.MathHelper;

import com.shutter_rig.CameraBodyItem;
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

		float[] holdA = CameraPoses.HOLD[0];
		float[] holdB = CameraPoses.HOLD[1];
		float[] aimRow = new float[N];
		float[] bulbRow = new float[N];
		sample(CameraPoses.AIM, pitch, aimRow);
		sample(CameraPoses.BULB, pitch, bulbRow);
		for (int i = 0; i < N; i++) {
			float v = MathHelper.lerp(breath, holdA[i], holdB[i]);
			v = lerpComponent(i, v, aimRow[i], a);
			v = lerpComponent(i, v, bulbRow[i], b);
			this.cur[i] = v;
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
```

## `src/client/java/com/shutter_rig/client/anim/CameraPoses.java`

```java
package com.shutter_rig.client.anim;

/**
 * tools/gen_poses.py 가 IK 로 풀어 만든 자세표 (손으로 고치지 말고 생성기를 다시 돌리세요).
 *
 * <p>행 = {torso, rightArm, leftArm, rightItem} × {x, y, z, pitch, yaw, roll} (px, 라디안,
 * playerAnimator 모델 공간: Y 아래, 앞 -Z, 플레이어 오른쪽 -X). 팔 위치는 서 있을 때 기준 어깨 위치입니다.
 * 최대 손 어긋남: 0.66px
 */
public final class CameraPoses {
	public static final int PARTS = 4;
	public static final int TORSO = 0, RIGHT_ARM = 1, LEFT_ARM = 2, RIGHT_ITEM = 3;
	/** 서 있을 때 바닐라 어깨 위치 (오른팔, 왼팔). */
	public static final float[][] REST_ARM = {{-5.0f, 2.0f, 0.0f}, {5.0f, 2.0f, 0.0f}};
	/** 조준·벌브 표의 시선 피치 (도, 아래가 +). */
	public static final float PITCH_MIN = -75f, PITCH_STEP = 15f;

	/** 들고 있기: 숨 고르기 2키 (들숨/날숨). */
	public static final float[][] HOLD = {
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -5.03366f, 1.93131f, 0.13347f, -0.90373f, -0.38752f, 0.00000f, 4.67816f, 2.42149f, -0.55321f, -0.76475f, 0.68603f, 0.00000f, 0.67830f, -2.01813f, -1.12792f, -1.04050f, -0.30143f, -0.24735f},
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -4.98568f, 2.03154f, -0.05656f, -0.86426f, -0.39295f, -0.00000f, 4.59657f, 2.55986f, -0.68491f, -0.73079f, 0.69727f, -0.00000f, 0.66949f, -2.01206f, -1.13446f, -1.03435f, -0.29553f, -0.26287f}
	};

	/** 조준: 오른쪽 눈에 EVF, 오른손 그립, 왼손 렌즈 받침. */
	public static final float[][] AIM = {
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -5.28381f, 1.11235f, -0.02240f, -2.97171f, 0.91060f, -0.00000f, 2.80000f, 1.00000f, -1.28689f, -2.58602f, 1.71116f, 0.00002f, -0.97443f, -2.43244f, -0.98459f, -1.58816f, 0.13394f, -0.90357f},
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -5.26211f, 1.20912f, -0.27088f, -2.86643f, 0.38074f, -0.00000f, 2.80000f, 1.00000f, -1.65214f, -2.52008f, 1.42858f, 0.00000f, -0.62097f, -3.09594f, -0.86517f, -1.69842f, 0.10114f, -0.36770f},
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -5.20653f, 1.43619f, -0.39605f, -2.68462f, 0.23399f, 0.00000f, 3.11022f, 1.00000f, -1.27967f, -2.34385f, 1.12956f, 0.00000f, -0.46269f, -3.30882f, -0.76654f, -1.77044f, 0.10248f, -0.21072f},
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -5.12537f, 1.71215f, -0.33488f, -2.47767f, 0.17983f, -0.00000f, 3.48382f, 1.16093f, -1.27690f, -2.15922f, 1.00364f, -0.00000f, -0.39109f, -3.42530f, -0.68582f, -1.82232f, 0.11044f, -0.14221f},
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -5.02783f, 1.95111f, -0.09024f, -2.25598f, 0.15662f, -0.00000f, 3.72056f, 1.50691f, -1.21526f, -1.98515f, 0.93191f, 0.00000f, -0.34790f, -3.50282f, -0.62033f, -1.86059f, 0.12107f, -0.09960f},
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -4.91911f, 2.09355f, 0.29063f, -2.02497f, 0.14843f, -0.00000f, 3.96179f, 1.78397f, -1.03069f, -1.79898f, 0.90261f, 0.00000f, -0.31398f, -3.55964f, -0.56643f, -1.88971f, 0.13329f, -0.06551f},
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -4.26768f, 2.36320f, 0.50000f, -1.81836f, 0.21588f, 0.00000f, 4.19827f, 1.97309f, -0.77609f, -1.60869f, 0.91239f, -0.00000f, -0.40276f, -3.64471f, -0.42787f, -1.94617f, 0.20920f, -0.05369f},
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -2.94854f, 1.91984f, 0.50000f, -1.54242f, 0.36981f, -0.00000f, 4.42607f, 2.07279f, -0.50351f, -1.42201f, 0.96255f, 0.00000f, -0.54178f, -3.63671f, -0.36289f, -1.92433f, 0.36965f, 0.01100f},
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -2.80000f, 1.00000f, 0.50000f, -1.22007f, 0.42380f, -0.00000f, 4.64111f, 2.09441f, -0.26085f, -1.24778f, 1.05894f, 0.00000f, -0.42843f, -3.56877f, -0.36687f, -1.83490f, 0.39650f, 0.15378f},
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -2.80000f, 1.00000f, 0.50000f, -1.00220f, 0.50044f, -0.00000f, 4.83198f, 2.06167f, -0.08851f, -1.09810f, 1.21011f, 0.00000f, -0.25975f, -3.63753f, -0.08266f, -1.84889f, 0.41623f, 0.28637f},
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -2.80000f, 1.00000f, 0.50000f, -0.79848f, 0.63826f, -0.00000f, 4.97460f, 2.01101f, -0.00739f, -0.99018f, 1.41987f, -0.00000f, 0.00960f, -3.67659f, 0.18387f, -1.85883f, 0.44091f, 0.47767f}
	};

	/** 벌브 장노출: 가슴 높이로 팔을 뻗어 시선 방향으로. */
	public static final float[][] BULB = {
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -3.94399f, 1.00000f, -2.00000f, -2.85406f, -0.46138f, -0.00000f, 2.80000f, 1.00000f, -2.00000f, -2.64778f, 0.60137f, 0.00000f, 0.61362f, -2.53345f, -1.66884f, -1.43410f, -0.12659f, 0.44488f},
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -4.62396f, 1.00000f, -1.96376f, -2.57298f, -0.39268f, 0.00000f, 3.10020f, 1.00000f, -2.00000f, -2.37547f, 0.47638f, 0.00000f, 0.64736f, -2.50859f, -1.13305f, -1.42146f, -0.20754f, 0.33580f},
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -4.77037f, 1.20755f, -1.45866f, -2.27378f, -0.30077f, 0.00000f, 4.16587f, 1.21515f, -1.97933f, -2.09308f, 0.52633f, 0.00000f, 0.59626f, -2.47719f, -1.12993f, -1.37148f, -0.22799f, 0.19790f},
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -4.83539f, 1.63722f, -1.16028f, -2.02430f, -0.26391f, -0.00000f, 4.33501f, 1.67624f, -1.66947f, -1.84694f, 0.49402f, 0.00000f, 0.57377f, -2.52877f, -1.11459f, -1.37510f, -0.23669f, 0.11784f},
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -4.90098f, 1.90856f, -0.71937f, -1.76627f, -0.24957f, 0.00000f, 4.49617f, 1.98059f, -1.24805f, -1.59347f, 0.49437f, -0.00000f, 0.55236f, -2.55674f, -1.10480f, -1.37093f, -0.24472f, 0.04947f},
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -4.96862f, 2.00957f, -0.21920f, -1.50294f, -0.25308f, -0.00000f, 4.65146f, 2.13096f, -0.79289f, -1.33734f, 0.52788f, 0.00000f, 0.53105f, -2.57144f, -1.09872f, -1.36109f, -0.25249f, -0.01753f},
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -5.04313f, 1.93964f, 0.26876f, -1.23511f, -0.27626f, 0.00000f, 4.80647f, 2.14126f, -0.37110f, -1.08224f, 0.60587f, 0.00000f, 0.50768f, -2.57706f, -1.09546f, -1.34507f, -0.26047f, -0.09312f},
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -5.21846f, 1.51219f, 0.50000f, -0.93412f, -0.34882f, 0.00000f, 4.96296f, 2.03713f, -0.05295f, -0.83371f, 0.75934f, 0.00000f, 0.50360f, -2.52146f, -1.09622f, -1.28814f, -0.27840f, -0.21294f},
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -5.32267f, 1.08414f, 0.50000f, -0.63034f, -0.49487f, -0.00000f, 5.10584f, 1.87522f, 0.08935f, -0.60896f, 1.06155f, -0.00000f, 0.46976f, -2.47278f, -1.10817f, -1.21658f, -0.28372f, -0.41111f},
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -5.50000f, 1.00000f, 0.50000f, -0.37003f, -0.87018f, -0.00000f, 5.19007f, 1.76117f, 0.03825f, -0.46718f, 1.61409f, -0.00000f, 0.32159f, -2.52634f, -0.99333f, -1.15262f, -0.28010f, -0.83546f},
		{0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, 0.00000f, -5.50000f, 1.00000f, -1.79044f, 0.28194f, 1.12899f, 0.00000f, 5.16810f, 1.79190f, -0.07655f, 0.50567f, -1.36893f, -0.00000f, 0.11293f, -1.43636f, -1.04256f, -1.04615f, -0.25424f, 1.11322f}
	};

	private CameraPoses() {
	}
}
```

## `src/client/java/com/shutter_rig/mixin/client/GameRendererMixin.java`

```java
package com.shutter_rig.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.render.Camera;
import net.minecraft.client.render.GameRenderer;

import com.shutter_rig.client.ClientRigState;

/** 우클릭 홀드 시 렌즈 초점거리에 맞는 실제 화각으로 줌 (월드 렌더용 FOV 만, 손 렌더는 그대로). */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
	@Inject(method = "getFov", at = @At("RETURN"), cancellable = true)
	private void shutter_rig$lensFov(Camera camera, float tickDelta, boolean changingFov, CallbackInfoReturnable<Double> cir) {
		if (!changingFov) {
			return;
		}
		double vanilla = cir.getReturnValue();
		double fov = ClientRigState.modifyFov(vanilla, tickDelta);
		ClientRigState.lastWorldFov = (float) fov;
		if (fov != vanilla) {
			cir.setReturnValue(fov);
		}
	}
}
```

## `src/client/java/com/shutter_rig/mixin/client/MinecraftClientMixin.java`

```java
package com.shutter_rig.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.MinecraftClient;

import com.shutter_rig.client.ShutterRigClient;

/** 카메라를 들고 있으면 좌클릭 = 셔터, 블록 부수기 없음. */
@Mixin(MinecraftClient.class)
public abstract class MinecraftClientMixin {
	@Inject(method = "doAttack", at = @At("HEAD"), cancellable = true)
	private void shutter_rig$shutter(CallbackInfoReturnable<Boolean> cir) {
		if (ShutterRigClient.interceptAttack((MinecraftClient) (Object) this)) {
			cir.setReturnValue(false);
		}
	}

	@Inject(method = "handleBlockBreaking", at = @At("HEAD"), cancellable = true)
	private void shutter_rig$noBlockBreaking(boolean breaking, CallbackInfo ci) {
		if (ShutterRigClient.isHoldingCamera((MinecraftClient) (Object) this)) {
			ci.cancel();
		}
	}
}
```

## `src/client/java/com/shutter_rig/mixin/client/MouseMixin.java`

```java
package com.shutter_rig.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.Mouse;

import com.shutter_rig.client.ClientRigState;

/** 조준 중 마우스 휠 = 줌 링, 줌 배율만큼 시점 감도 감소. */
@Mixin(Mouse.class)
public abstract class MouseMixin {
	@Inject(method = "onMouseScroll", at = @At("HEAD"), cancellable = true)
	private void shutter_rig$zoomRing(long window, double horizontal, double vertical, CallbackInfo ci) {
		if (ClientRigState.handleScroll(window, vertical)) {
			ci.cancel();
		}
	}

	@ModifyArg(method = "updateMouse", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/network/ClientPlayerEntity;changeLookDirection(DD)V"), index = 0, require = 0)
	private double shutter_rig$sensX(double dx) {
		return dx * ClientRigState.sensitivityScale();
	}

	@ModifyArg(method = "updateMouse", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/network/ClientPlayerEntity;changeLookDirection(DD)V"), index = 1, require = 0)
	private double shutter_rig$sensY(double dy) {
		return dy * ClientRigState.sensitivityScale();
	}
}
```

## `src/main/resources/assets/shutter_rig/sounds.json`

```json
{
  "shutter_click": {
    "subtitle": "subtitles.shutter_rig.shutter_click",
    "sounds": [
      {
        "name": "shutter_rig:shutter_click",
        "stream": false
      }
    ]
  },
  "shutter_focus_beep": {
    "subtitle": "subtitles.shutter_rig.shutter_focus_beep",
    "sounds": [
      {
        "name": "shutter_rig:shutter_focus_beep",
        "stream": false
      }
    ]
  },
  "lens_zoom": {
    "subtitle": "subtitles.shutter_rig.lens_zoom",
    "sounds": [
      {
        "name": "shutter_rig:lens_zoom",
        "stream": false
      }
    ]
  },
  "flash_capacitor_whine": {
    "subtitle": "subtitles.shutter_rig.flash_capacitor_whine",
    "sounds": [
      {
        "name": "shutter_rig:flash_capacitor_whine",
        "stream": false
      }
    ]
  },
  "bulb_exposure_burst": {
    "subtitle": "subtitles.shutter_rig.bulb_exposure_burst",
    "sounds": [
      {
        "name": "shutter_rig:bulb_exposure_burst",
        "stream": false
      }
    ]
  },
  "attachment_snap": {
    "subtitle": "subtitles.shutter_rig.attachment_snap",
    "sounds": [
      {
        "name": "shutter_rig:attachment_snap",
        "stream": false
      }
    ]
  }
}
```

## `src/main/resources/assets/shutter_rig/models/item/camera_body.json`

```json
{
  "parent": "builtin/entity",
  "gui_light": "side",
  "textures": {
    "particle": "shutter_rig:item/rig/body_matte"
  },
  "display": {
    "gui": {
      "rotation": [
        24,
        152,
        0
      ],
      "translation": [
        0.833,
        -0.048,
        -0.501
      ],
      "scale": [
        0.62,
        0.62,
        0.62
      ]
    },
    "ground": {
      "rotation": [
        0,
        0,
        0
      ],
      "translation": [
        0.0,
        1.872,
        0.256
      ],
      "scale": [
        0.32,
        0.32,
        0.32
      ]
    },
    "fixed": {
      "rotation": [
        0,
        180,
        0
      ],
      "translation": [
        0.0,
        -0.248,
        -0.496
      ],
      "scale": [
        0.62,
        0.62,
        0.62
      ]
    },
    "head": {
      "rotation": [
        0,
        180,
        0
      ],
      "translation": [
        0.0,
        4.72,
        -0.56
      ],
      "scale": [
        0.7,
        0.7,
        0.7
      ]
    },
    "thirdperson_righthand": {
      "rotation": [
        82.0,
        0.0,
        0.0
      ],
      "translation": [
        -2.688,
        -3.254,
        1.431
      ],
      "scale": [
        0.42,
        0.42,
        0.42
      ]
    },
    "firstperson_righthand": {
      "rotation": [
        0,
        -6,
        0
      ],
      "translation": [
        -3.428,
        2.264,
        -1.329
      ],
      "scale": [
        0.34,
        0.34,
        0.34
      ]
    },
    "firstperson_lefthand": {
      "rotation": [
        0,
        -6,
        0
      ],
      "translation": [
        -3.428,
        2.264,
        -1.329
      ],
      "scale": [
        0.34,
        0.34,
        0.34
      ]
    }
  }
}
```

## `src/main/resources/assets/shutter_rig/models/item/lens_sigma_18_50.json`

```json
{
  "parent": "shutter_rig:item/rig/lens_sigma_18_50",
  "display": {
    "gui": {
      "rotation": [
        25,
        155,
        0
      ],
      "translation": [
        -3.684,
        -3.339,
        7.16
      ],
      "scale": [
        0.949,
        0.949,
        0.949
      ]
    },
    "ground": {
      "rotation": [
        0,
        0,
        0
      ],
      "translation": [
        0.0,
        2.0,
        -4.354
      ],
      "scale": [
        0.474,
        0.474,
        0.474
      ]
    },
    "fixed": {
      "rotation": [
        0,
        180,
        0
      ],
      "translation": [
        -0.0,
        0.0,
        7.844
      ],
      "scale": [
        0.854,
        0.854,
        0.854
      ]
    },
    "thirdperson_righthand": {
      "rotation": [
        75,
        45,
        0
      ],
      "translation": [
        -2.773,
        5.179,
        -0.718
      ],
      "scale": [
        0.427,
        0.427,
        0.427
      ]
    },
    "firstperson_righthand": {
      "rotation": [
        0,
        45,
        0
      ],
      "translation": [
        -3.079,
        1.0,
        -3.079
      ],
      "scale": [
        0.474,
        0.474,
        0.474
      ]
    },
    "firstperson_lefthand": {
      "rotation": [
        0,
        -45,
        0
      ],
      "translation": [
        3.079,
        1.0,
        -3.079
      ],
      "scale": [
        0.474,
        0.474,
        0.474
      ]
    },
    "head": {
      "rotation": [
        0,
        180,
        0
      ],
      "translation": [
        -0.0,
        6.0,
        6.972
      ],
      "scale": [
        0.759,
        0.759,
        0.759
      ]
    }
  }
}
```

## `src/main/resources/assets/shutter_rig/models/item/lens_telephoto.json`

```json
{
  "parent": "shutter_rig:item/rig/lens_telephoto",
  "display": {
    "gui": {
      "rotation": [
        25,
        155,
        0
      ],
      "translation": [
        -1.089,
        -0.987,
        2.116
      ],
      "scale": [
        0.566,
        0.566,
        0.566
      ]
    },
    "ground": {
      "rotation": [
        0,
        0,
        0
      ],
      "translation": [
        0.0,
        2.0,
        -1.288
      ],
      "scale": [
        0.283,
        0.283,
        0.283
      ]
    },
    "fixed": {
      "rotation": [
        0,
        180,
        0
      ],
      "translation": [
        -0.0,
        0.0,
        2.317
      ],
      "scale": [
        0.509,
        0.509,
        0.509
      ]
    },
    "thirdperson_righthand": {
      "rotation": [
        75,
        45,
        0
      ],
      "translation": [
        -0.821,
        3.293,
        -0.212
      ],
      "scale": [
        0.255,
        0.255,
        0.255
      ]
    },
    "firstperson_righthand": {
      "rotation": [
        0,
        45,
        0
      ],
      "translation": [
        -0.911,
        1.0,
        -0.911
      ],
      "scale": [
        0.283,
        0.283,
        0.283
      ]
    },
    "firstperson_lefthand": {
      "rotation": [
        0,
        -45,
        0
      ],
      "translation": [
        0.911,
        1.0,
        -0.911
      ],
      "scale": [
        0.283,
        0.283,
        0.283
      ]
    },
    "head": {
      "rotation": [
        0,
        180,
        0
      ],
      "translation": [
        -0.0,
        6.0,
        2.062
      ],
      "scale": [
        0.453,
        0.453,
        0.453
      ]
    }
  }
}
```

## `src/main/resources/assets/shutter_rig/models/item/lens_wide.json`

```json
{
  "parent": "shutter_rig:item/rig/lens_wide",
  "display": {
    "gui": {
      "rotation": [
        25,
        155,
        0
      ],
      "translation": [
        -4.431,
        -4.016,
        8.613
      ],
      "scale": [
        1.0,
        1.0,
        1.0
      ]
    },
    "ground": {
      "rotation": [
        0,
        0,
        0
      ],
      "translation": [
        0.0,
        2.0,
        -5.243
      ],
      "scale": [
        0.5,
        0.5,
        0.5
      ]
    },
    "fixed": {
      "rotation": [
        0,
        180,
        0
      ],
      "translation": [
        -0.0,
        0.0,
        9.437
      ],
      "scale": [
        0.9,
        0.9,
        0.9
      ]
    },
    "thirdperson_righthand": {
      "rotation": [
        75,
        45,
        0
      ],
      "translation": [
        -3.336,
        5.723,
        -0.864
      ],
      "scale": [
        0.45,
        0.45,
        0.45
      ]
    },
    "firstperson_righthand": {
      "rotation": [
        0,
        45,
        0
      ],
      "translation": [
        -3.707,
        1.0,
        -3.707
      ],
      "scale": [
        0.5,
        0.5,
        0.5
      ]
    },
    "firstperson_lefthand": {
      "rotation": [
        0,
        -45,
        0
      ],
      "translation": [
        3.707,
        1.0,
        -3.707
      ],
      "scale": [
        0.5,
        0.5,
        0.5
      ]
    },
    "head": {
      "rotation": [
        0,
        180,
        0
      ],
      "translation": [
        -0.0,
        6.0,
        8.388
      ],
      "scale": [
        0.8,
        0.8,
        0.8
      ]
    }
  }
}
```

## `src/main/resources/assets/shutter_rig/models/item/lens_macro.json`

```json
{
  "parent": "shutter_rig:item/rig/lens_macro",
  "display": {
    "gui": {
      "rotation": [
        25,
        155,
        0
      ],
      "translation": [
        -5.202,
        -4.715,
        10.111
      ],
      "scale": [
        1.0,
        1.0,
        1.0
      ]
    },
    "ground": {
      "rotation": [
        0,
        0,
        0
      ],
      "translation": [
        0.0,
        2.0,
        -6.155
      ],
      "scale": [
        0.5,
        0.5,
        0.5
      ]
    },
    "fixed": {
      "rotation": [
        0,
        180,
        0
      ],
      "translation": [
        -0.0,
        0.0,
        11.079
      ],
      "scale": [
        0.9,
        0.9,
        0.9
      ]
    },
    "thirdperson_righthand": {
      "rotation": [
        75,
        45,
        0
      ],
      "translation": [
        -3.917,
        6.284,
        -1.014
      ],
      "scale": [
        0.45,
        0.45,
        0.45
      ]
    },
    "firstperson_righthand": {
      "rotation": [
        0,
        45,
        0
      ],
      "translation": [
        -4.352,
        1.0,
        -4.352
      ],
      "scale": [
        0.5,
        0.5,
        0.5
      ]
    },
    "firstperson_lefthand": {
      "rotation": [
        0,
        -45,
        0
      ],
      "translation": [
        4.352,
        1.0,
        -4.352
      ],
      "scale": [
        0.5,
        0.5,
        0.5
      ]
    },
    "head": {
      "rotation": [
        0,
        180,
        0
      ],
      "translation": [
        -0.0,
        6.0,
        9.848
      ],
      "scale": [
        0.8,
        0.8,
        0.8
      ]
    }
  }
}
```

## `src/main/resources/assets/shutter_rig/models/item/flash_speedlite.json`

```json
{
  "parent": "shutter_rig:item/rig/flash_speedlite",
  "display": {
    "gui": {
      "rotation": [
        25,
        215,
        0
      ],
      "translation": [
        -0.256,
        -1.263,
        -0.969
      ],
      "scale": [
        0.825,
        0.825,
        0.825
      ]
    },
    "ground": {
      "rotation": [
        0,
        0,
        0
      ],
      "translation": [
        0.006,
        1.224,
        0.214
      ],
      "scale": [
        0.412,
        0.412,
        0.412
      ]
    },
    "fixed": {
      "rotation": [
        0,
        180,
        0
      ],
      "translation": [
        -0.011,
        -1.397,
        -0.386
      ],
      "scale": [
        0.742,
        0.742,
        0.742
      ]
    },
    "thirdperson_righthand": {
      "rotation": [
        75,
        45,
        0
      ],
      "translation": [
        0.14,
        2.191,
        -0.641
      ],
      "scale": [
        0.371,
        0.371,
        0.371
      ]
    },
    "firstperson_righthand": {
      "rotation": [
        0,
        45,
        0
      ],
      "translation": [
        0.156,
        0.224,
        0.147
      ],
      "scale": [
        0.412,
        0.412,
        0.412
      ]
    },
    "firstperson_lefthand": {
      "rotation": [
        0,
        -45,
        0
      ],
      "translation": [
        -0.147,
        0.224,
        0.156
      ],
      "scale": [
        0.412,
        0.412,
        0.412
      ]
    },
    "head": {
      "rotation": [
        0,
        180,
        0
      ],
      "translation": [
        -0.01,
        4.757,
        -0.343
      ],
      "scale": [
        0.66,
        0.66,
        0.66
      ]
    }
  }
}
```

## `src/main/resources/assets/shutter_rig/models/item/flash_mini.json`

```json
{
  "parent": "shutter_rig:item/rig/flash_mini",
  "display": {
    "gui": {
      "rotation": [
        25,
        215,
        0
      ],
      "translation": [
        -0.244,
        1.914,
        0.509
      ],
      "scale": [
        1.0,
        1.0,
        1.0
      ]
    },
    "ground": {
      "rotation": [
        0,
        0,
        0
      ],
      "translation": [
        0.0,
        2.975,
        0.212
      ],
      "scale": [
        0.5,
        0.5,
        0.5
      ]
    },
    "fixed": {
      "rotation": [
        0,
        180,
        0
      ],
      "translation": [
        0.0,
        1.755,
        -0.382
      ],
      "scale": [
        0.9,
        0.9,
        0.9
      ]
    },
    "thirdperson_righthand": {
      "rotation": [
        75,
        45,
        0
      ],
      "translation": [
        0.135,
        2.596,
        0.883
      ],
      "scale": [
        0.45,
        0.45,
        0.45
      ]
    },
    "firstperson_righthand": {
      "rotation": [
        0,
        45,
        0
      ],
      "translation": [
        0.15,
        1.975,
        0.15
      ],
      "scale": [
        0.5,
        0.5,
        0.5
      ]
    },
    "firstperson_lefthand": {
      "rotation": [
        0,
        -45,
        0
      ],
      "translation": [
        -0.15,
        1.975,
        0.15
      ],
      "scale": [
        0.5,
        0.5,
        0.5
      ]
    },
    "head": {
      "rotation": [
        0,
        180,
        0
      ],
      "translation": [
        0.0,
        7.56,
        -0.34
      ],
      "scale": [
        0.8,
        0.8,
        0.8
      ]
    }
  }
}
```

## `src/main/resources/assets/shutter_rig/models/item/grip_shooting.json`

```json
{
  "parent": "shutter_rig:item/rig/grip_shooting",
  "display": {
    "gui": {
      "rotation": [
        25,
        215,
        0
      ],
      "translation": [
        0.102,
        -4.287,
        -2.055
      ],
      "scale": [
        0.562,
        0.562,
        0.562
      ]
    },
    "ground": {
      "rotation": [
        0,
        0,
        0
      ],
      "translation": [
        -0.056,
        -0.377,
        -0.008
      ],
      "scale": [
        0.281,
        0.281,
        0.281
      ]
    },
    "fixed": {
      "rotation": [
        0,
        180,
        0
      ],
      "translation": [
        0.101,
        -4.28,
        0.015
      ],
      "scale": [
        0.506,
        0.506,
        0.506
      ]
    },
    "thirdperson_righthand": {
      "rotation": [
        75,
        45,
        0
      ],
      "translation": [
        -0.041,
        1.917,
        -2.059
      ],
      "scale": [
        0.253,
        0.253,
        0.253
      ]
    },
    "firstperson_righthand": {
      "rotation": [
        0,
        45,
        0
      ],
      "translation": [
        -0.046,
        -1.377,
        0.034
      ],
      "scale": [
        0.281,
        0.281,
        0.281
      ]
    },
    "firstperson_lefthand": {
      "rotation": [
        0,
        -45,
        0
      ],
      "translation": [
        -0.034,
        -1.377,
        -0.046
      ],
      "scale": [
        0.281,
        0.281,
        0.281
      ]
    },
    "head": {
      "rotation": [
        0,
        180,
        0
      ],
      "translation": [
        0.09,
        2.194,
        0.013
      ],
      "scale": [
        0.45,
        0.45,
        0.45
      ]
    }
  }
}
```

## `src/main/resources/assets/shutter_rig/models/item/grip_cage.json`

```json
{
  "parent": "shutter_rig:item/rig/grip_cage",
  "display": {
    "gui": {
      "rotation": [
        25,
        215,
        0
      ],
      "translation": [
        -0.73,
        0.138,
        -0.454
      ],
      "scale": [
        0.73,
        0.73,
        0.73
      ]
    },
    "ground": {
      "rotation": [
        0,
        0,
        0
      ],
      "translation": [
        0.164,
        1.967,
        0.402
      ],
      "scale": [
        0.365,
        0.365,
        0.365
      ]
    },
    "fixed": {
      "rotation": [
        0,
        180,
        0
      ],
      "translation": [
        -0.296,
        -0.06,
        -0.723
      ],
      "scale": [
        0.657,
        0.657,
        0.657
      ]
    },
    "thirdperson_righthand": {
      "rotation": [
        75,
        45,
        0
      ],
      "translation": [
        0.361,
        2.346,
        0.01
      ],
      "scale": [
        0.329,
        0.329,
        0.329
      ]
    },
    "firstperson_righthand": {
      "rotation": [
        0,
        45,
        0
      ],
      "translation": [
        0.4,
        0.967,
        0.168
      ],
      "scale": [
        0.365,
        0.365,
        0.365
      ]
    },
    "firstperson_lefthand": {
      "rotation": [
        0,
        -45,
        0
      ],
      "translation": [
        -0.168,
        0.967,
        0.4
      ],
      "scale": [
        0.365,
        0.365,
        0.365
      ]
    },
    "head": {
      "rotation": [
        0,
        180,
        0
      ],
      "translation": [
        -0.263,
        5.947,
        -0.642
      ],
      "scale": [
        0.584,
        0.584,
        0.584
      ]
    }
  }
}
```

## `src/main/resources/assets/shutter_rig/models/item/finder_loupe.json`

```json
{
  "parent": "shutter_rig:item/rig/finder_loupe",
  "display": {
    "gui": {
      "rotation": [
        25,
        35,
        0
      ],
      "translation": [
        -1.893,
        1.143,
        -2.451
      ],
      "scale": [
        1.0,
        1.0,
        1.0
      ]
    },
    "ground": {
      "rotation": [
        0,
        0,
        0
      ],
      "translation": [
        0.0,
        2.0,
        -1.651
      ],
      "scale": [
        0.5,
        0.5,
        0.5
      ]
    },
    "fixed": {
      "rotation": [
        0,
        180,
        0
      ],
      "translation": [
        -0.0,
        0.0,
        2.971
      ],
      "scale": [
        0.9,
        0.9,
        0.9
      ]
    },
    "thirdperson_righthand": {
      "rotation": [
        75,
        45,
        0
      ],
      "translation": [
        -1.05,
        3.515,
        -0.272
      ],
      "scale": [
        0.45,
        0.45,
        0.45
      ]
    },
    "firstperson_righthand": {
      "rotation": [
        0,
        45,
        0
      ],
      "translation": [
        -1.167,
        1.0,
        -1.167
      ],
      "scale": [
        0.5,
        0.5,
        0.5
      ]
    },
    "firstperson_lefthand": {
      "rotation": [
        0,
        -45,
        0
      ],
      "translation": [
        1.167,
        1.0,
        -1.167
      ],
      "scale": [
        0.5,
        0.5,
        0.5
      ]
    },
    "head": {
      "rotation": [
        0,
        180,
        0
      ],
      "translation": [
        -0.0,
        6.0,
        2.641
      ],
      "scale": [
        0.8,
        0.8,
        0.8
      ]
    }
  }
}
```

## `src/main/resources/assets/shutter_rig/models/item/finder_eyecup.json`

```json
{
  "parent": "shutter_rig:item/rig/finder_eyecup",
  "display": {
    "gui": {
      "rotation": [
        25,
        35,
        0
      ],
      "translation": [
        -0.295,
        0.538,
        -1.272
      ],
      "scale": [
        1.0,
        1.0,
        1.0
      ]
    },
    "ground": {
      "rotation": [
        0,
        0,
        0
      ],
      "translation": [
        0.275,
        1.975,
        -0.65
      ],
      "scale": [
        0.5,
        0.5,
        0.5
      ]
    },
    "fixed": {
      "rotation": [
        0,
        180,
        0
      ],
      "translation": [
        -0.495,
        -0.045,
        1.17
      ],
      "scale": [
        0.9,
        0.9,
        0.9
      ]
    },
    "thirdperson_righthand": {
      "rotation": [
        75,
        45,
        0
      ],
      "translation": [
        -0.239,
        3.063,
        -0.174
      ],
      "scale": [
        0.45,
        0.45,
        0.45
      ]
    },
    "firstperson_righthand": {
      "rotation": [
        0,
        45,
        0
      ],
      "translation": [
        -0.265,
        0.975,
        -0.654
      ],
      "scale": [
        0.5,
        0.5,
        0.5
      ]
    },
    "firstperson_lefthand": {
      "rotation": [
        0,
        -45,
        0
      ],
      "translation": [
        0.654,
        0.975,
        -0.265
      ],
      "scale": [
        0.5,
        0.5,
        0.5
      ]
    },
    "head": {
      "rotation": [
        0,
        180,
        0
      ],
      "translation": [
        -0.44,
        5.96,
        1.04
      ],
      "scale": [
        0.8,
        0.8,
        0.8
      ]
    }
  }
}
```

## `src/main/resources/assets/shutter_rig/models/item/lens_element.json`

```json
{
  "parent": "minecraft:item/generated",
  "textures": {
    "layer0": "shutter_rig:item/lens_element"
  }
}
```

## `src/main/resources/assets/shutter_rig/particles/focus_bracket.json`

```json
{
  "textures": [
    "shutter_rig:focus_bracket"
  ]
}
```

## `src/main/resources/data/shutter_rig/recipes/optics_workbench.json`

```json
{
  "type": "minecraft:crafting_shaped",
  "category": "misc",
  "pattern": [
    "CAC",
    "ITI",
    "IRI"
  ],
  "key": {
    "C": {
      "item": "minecraft:copper_ingot"
    },
    "A": {
      "item": "minecraft:amethyst_shard"
    },
    "I": {
      "item": "minecraft:iron_ingot"
    },
    "T": {
      "item": "minecraft:crafting_table"
    },
    "R": {
      "item": "minecraft:redstone"
    }
  },
  "result": {
    "item": "shutter_rig:optics_workbench",
    "count": 1
  }
}
```

## `src/main/resources/data/shutter_rig/recipes/create/cutting/aperture_blade.json`

```json
{
  "fabric:load_conditions": [
    {
      "condition": "fabric:all_mods_loaded",
      "values": [
        "create"
      ]
    }
  ],
  "type": "create:cutting",
  "ingredients": [
    {
      "tag": "c:iron_plates"
    }
  ],
  "processingTime": 100,
  "results": [
    {
      "count": 4,
      "item": "shutter_rig:aperture_blade"
    }
  ]
}
```

## `src/main/resources/data/shutter_rig/recipes/create/cutting/lens_helicoid.json`

```json
{
  "fabric:load_conditions": [
    {
      "condition": "fabric:all_mods_loaded",
      "values": [
        "create"
      ]
    }
  ],
  "type": "create:cutting",
  "ingredients": [
    {
      "tag": "c:brass_ingots"
    }
  ],
  "processingTime": 150,
  "results": [
    {
      "count": 2,
      "item": "shutter_rig:lens_helicoid"
    }
  ]
}
```

## `src/main/resources/data/shutter_rig/recipes/create/mechanical_crafting/camera_body.json`

```json
{
  "fabric:load_conditions": [
    {
      "condition": "fabric:all_mods_loaded",
      "values": [
        "create"
      ]
    }
  ],
  "type": "create:mechanical_crafting",
  "acceptMirrored": false,
  "key": {
    "C": {
      "item": "create:brass_casing"
    },
    "D": {
      "item": "minecraft:stone_button"
    },
    "E": {
      "item": "create:electron_tube"
    },
    "G": {
      "item": "minecraft:tinted_glass"
    },
    "I": {
      "item": "shutter_rig:image_sensor"
    },
    "N": {
      "item": "create:iron_sheet"
    },
    "P": {
      "item": "create:precision_mechanism"
    },
    "S": {
      "item": "shutter_rig:shutter_unit"
    }
  },
  "pattern": [
    "  D  ",
    "NNENN",
    "GSIPN",
    "NNCNN"
  ],
  "result": {
    "count": 1,
    "item": "shutter_rig:camera_body"
  }
}
```

## `src/main/resources/data/shutter_rig/recipes/create/mechanical_crafting/finder_eyecup.json`

```json
{
  "fabric:load_conditions": [
    {
      "condition": "fabric:all_mods_loaded",
      "values": [
        "create"
      ]
    }
  ],
  "type": "create:mechanical_crafting",
  "acceptMirrored": false,
  "key": {
    "G": {
      "item": "minecraft:glass_pane"
    },
    "R": {
      "item": "minecraft:leather"
    }
  },
  "pattern": [
    "RRR",
    "R R",
    "RGR"
  ],
  "result": {
    "count": 1,
    "item": "shutter_rig:finder_eyecup"
  }
}
```

## `src/main/resources/data/shutter_rig/recipes/create/mechanical_crafting/finder_loupe.json`

```json
{
  "fabric:load_conditions": [
    {
      "condition": "fabric:all_mods_loaded",
      "values": [
        "create"
      ]
    }
  ],
  "type": "create:mechanical_crafting",
  "acceptMirrored": false,
  "key": {
    "H": {
      "item": "shutter_rig:lens_helicoid"
    },
    "L": {
      "item": "shutter_rig:lens_element"
    },
    "N": {
      "item": "create:iron_sheet"
    },
    "R": {
      "item": "minecraft:leather"
    }
  },
  "pattern": [
    "NNNNN",
    "N   N",
    "NNLNN",
    " HLH ",
    "  R  "
  ],
  "result": {
    "count": 1,
    "item": "shutter_rig:finder_loupe"
  }
}
```

## `src/main/resources/data/shutter_rig/recipes/create/mechanical_crafting/flash_mini.json`

```json
{
  "fabric:load_conditions": [
    {
      "condition": "fabric:all_mods_loaded",
      "values": [
        "create"
      ]
    }
  ],
  "type": "create:mechanical_crafting",
  "acceptMirrored": false,
  "key": {
    "B": {
      "item": "create:brass_sheet"
    },
    "E": {
      "item": "create:electron_tube"
    },
    "G": {
      "item": "minecraft:glass_pane"
    },
    "N": {
      "item": "create:iron_sheet"
    },
    "T": {
      "item": "minecraft:glowstone_dust"
    }
  },
  "pattern": [
    "GEG",
    "NTN",
    " B "
  ],
  "result": {
    "count": 1,
    "item": "shutter_rig:flash_mini"
  }
}
```

## `src/main/resources/data/shutter_rig/recipes/create/mechanical_crafting/flash_speedlite.json`

```json
{
  "fabric:load_conditions": [
    {
      "condition": "fabric:all_mods_loaded",
      "values": [
        "create"
      ]
    }
  ],
  "type": "create:mechanical_crafting",
  "acceptMirrored": false,
  "key": {
    "B": {
      "item": "create:brass_sheet"
    },
    "E": {
      "item": "create:electron_tube"
    },
    "G": {
      "item": "minecraft:glass_pane"
    },
    "N": {
      "item": "create:iron_sheet"
    },
    "R": {
      "item": "minecraft:redstone"
    },
    "T": {
      "item": "minecraft:glowstone"
    }
  },
  "pattern": [
    "GGG",
    "NEN",
    "NTN",
    "NRN",
    " B "
  ],
  "result": {
    "count": 1,
    "item": "shutter_rig:flash_speedlite"
  }
}
```

## `src/main/resources/data/shutter_rig/recipes/create/mechanical_crafting/grip_cage.json`

```json
{
  "fabric:load_conditions": [
    {
      "condition": "fabric:all_mods_loaded",
      "values": [
        "create"
      ]
    }
  ],
  "type": "create:mechanical_crafting",
  "acceptMirrored": false,
  "key": {
    "A": {
      "item": "create:andesite_alloy"
    },
    "N": {
      "item": "create:iron_sheet"
    }
  },
  "pattern": [
    "NNNNN",
    "N   N",
    "N   N",
    "AAAAA"
  ],
  "result": {
    "count": 1,
    "item": "shutter_rig:grip_cage"
  }
}
```

## `src/main/resources/data/shutter_rig/recipes/create/mechanical_crafting/grip_shooting.json`

```json
{
  "fabric:load_conditions": [
    {
      "condition": "fabric:all_mods_loaded",
      "values": [
        "create"
      ]
    }
  ],
  "type": "create:mechanical_crafting",
  "acceptMirrored": false,
  "key": {
    "B": {
      "item": "create:brass_sheet"
    },
    "C": {
      "item": "create:cogwheel"
    },
    "E": {
      "item": "create:electron_tube"
    },
    "L": {
      "item": "minecraft:leather"
    },
    "N": {
      "item": "create:iron_sheet"
    }
  },
  "pattern": [
    " B ",
    "NCN",
    "LEL",
    "LNL",
    " L "
  ],
  "result": {
    "count": 1,
    "item": "shutter_rig:grip_shooting"
  }
}
```

## `src/main/resources/data/shutter_rig/recipes/create/mechanical_crafting/lens_macro.json`

```json
{
  "fabric:load_conditions": [
    {
      "condition": "fabric:all_mods_loaded",
      "values": [
        "create"
      ]
    }
  ],
  "type": "create:mechanical_crafting",
  "acceptMirrored": false,
  "key": {
    "A": {
      "item": "shutter_rig:aperture_blade"
    },
    "B": {
      "item": "create:brass_sheet"
    },
    "H": {
      "item": "shutter_rig:lens_helicoid"
    },
    "L": {
      "item": "shutter_rig:lens_element"
    },
    "P": {
      "item": "create:precision_mechanism"
    },
    "Q": {
      "item": "minecraft:quartz"
    }
  },
  "pattern": [
    "QLQ",
    "QAQ",
    "HPH",
    "QLQ",
    " B "
  ],
  "result": {
    "count": 1,
    "item": "shutter_rig:lens_macro"
  }
}
```

## `src/main/resources/data/shutter_rig/recipes/create/mechanical_crafting/lens_sigma_18_50.json`

```json
{
  "fabric:load_conditions": [
    {
      "condition": "fabric:all_mods_loaded",
      "values": [
        "create"
      ]
    }
  ],
  "type": "create:mechanical_crafting",
  "acceptMirrored": false,
  "key": {
    "A": {
      "item": "shutter_rig:aperture_blade"
    },
    "B": {
      "item": "create:brass_sheet"
    },
    "H": {
      "item": "shutter_rig:lens_helicoid"
    },
    "L": {
      "item": "shutter_rig:lens_element"
    },
    "N": {
      "item": "create:iron_sheet"
    },
    "P": {
      "item": "create:precision_mechanism"
    }
  },
  "pattern": [
    "NLN",
    "HAH",
    "NPN",
    "NLN",
    " B "
  ],
  "result": {
    "count": 1,
    "item": "shutter_rig:lens_sigma_18_50"
  }
}
```

## `src/main/resources/data/shutter_rig/recipes/create/mechanical_crafting/lens_telephoto.json`

```json
{
  "fabric:load_conditions": [
    {
      "condition": "fabric:all_mods_loaded",
      "values": [
        "create"
      ]
    }
  ],
  "type": "create:mechanical_crafting",
  "acceptMirrored": false,
  "key": {
    "A": {
      "item": "shutter_rig:aperture_blade"
    },
    "B": {
      "item": "create:brass_sheet"
    },
    "H": {
      "item": "shutter_rig:lens_helicoid"
    },
    "L": {
      "item": "shutter_rig:lens_element"
    },
    "N": {
      "item": "create:iron_sheet"
    },
    "P": {
      "item": "create:precision_mechanism"
    },
    "S": {
      "item": "minecraft:spyglass"
    }
  },
  "pattern": [
    "NLN",
    "HLH",
    "NSN",
    "HAH",
    "NPN",
    "NLN",
    " B "
  ],
  "result": {
    "count": 1,
    "item": "shutter_rig:lens_telephoto"
  }
}
```

## `src/main/resources/data/shutter_rig/recipes/create/mechanical_crafting/lens_wide.json`

```json
{
  "fabric:load_conditions": [
    {
      "condition": "fabric:all_mods_loaded",
      "values": [
        "create"
      ]
    }
  ],
  "type": "create:mechanical_crafting",
  "acceptMirrored": false,
  "key": {
    "A": {
      "item": "shutter_rig:aperture_blade"
    },
    "B": {
      "item": "create:brass_sheet"
    },
    "H": {
      "item": "shutter_rig:lens_helicoid"
    },
    "L": {
      "item": "shutter_rig:lens_element"
    },
    "N": {
      "item": "create:iron_sheet"
    },
    "P": {
      "item": "create:precision_mechanism"
    }
  },
  "pattern": [
    "LLL",
    "NLN",
    "HAH",
    "NPN",
    " B "
  ],
  "result": {
    "count": 1,
    "item": "shutter_rig:lens_wide"
  }
}
```

## `src/main/resources/data/shutter_rig/recipes/create/mixing/optical_glass_blank.json`

```json
{
  "fabric:load_conditions": [
    {
      "condition": "fabric:all_mods_loaded",
      "values": [
        "create"
      ]
    }
  ],
  "type": "create:mixing",
  "heatRequirement": "heated",
  "ingredients": [
    {
      "item": "minecraft:glass"
    },
    {
      "item": "minecraft:glass"
    },
    {
      "item": "minecraft:quartz"
    }
  ],
  "results": [
    {
      "count": 2,
      "item": "shutter_rig:optical_glass_blank"
    }
  ]
}
```

## `src/main/resources/data/shutter_rig/recipes/create/sandpaper_polishing/lens_element.json`

```json
{
  "fabric:load_conditions": [
    {
      "condition": "fabric:all_mods_loaded",
      "values": [
        "create"
      ]
    }
  ],
  "type": "create:sandpaper_polishing",
  "ingredients": [
    {
      "item": "shutter_rig:optical_glass_blank"
    }
  ],
  "results": [
    {
      "item": "shutter_rig:lens_element"
    }
  ]
}
```

## `src/main/resources/data/shutter_rig/recipes/create/sequenced_assembly/image_sensor.json`

```json
{
  "fabric:load_conditions": [
    {
      "condition": "fabric:all_mods_loaded",
      "values": [
        "create"
      ]
    }
  ],
  "type": "create:sequenced_assembly",
  "ingredient": {
    "item": "create:polished_rose_quartz"
  },
  "loops": 2,
  "results": [
    {
      "chance": 100.0,
      "item": "shutter_rig:image_sensor"
    },
    {
      "chance": 8.0,
      "item": "create:polished_rose_quartz"
    },
    {
      "chance": 4.0,
      "item": "minecraft:amethyst_shard"
    }
  ],
  "sequence": [
    {
      "type": "create:deploying",
      "ingredients": [
        {
          "item": "shutter_rig:incomplete_image_sensor"
        },
        {
          "tag": "c:gold_plates"
        }
      ],
      "results": [
        {
          "item": "shutter_rig:incomplete_image_sensor"
        }
      ]
    },
    {
      "type": "create:deploying",
      "ingredients": [
        {
          "item": "shutter_rig:incomplete_image_sensor"
        },
        {
          "item": "minecraft:amethyst_shard"
        }
      ],
      "results": [
        {
          "item": "shutter_rig:incomplete_image_sensor"
        }
      ]
    },
    {
      "type": "create:pressing",
      "ingredients": [
        {
          "item": "shutter_rig:incomplete_image_sensor"
        }
      ],
      "results": [
        {
          "item": "shutter_rig:incomplete_image_sensor"
        }
      ]
    }
  ],
  "transitionalItem": {
    "item": "shutter_rig:incomplete_image_sensor"
  }
}
```

## `src/main/resources/data/shutter_rig/recipes/create/sequenced_assembly/shutter_unit.json`

```json
{
  "fabric:load_conditions": [
    {
      "condition": "fabric:all_mods_loaded",
      "values": [
        "create"
      ]
    }
  ],
  "type": "create:sequenced_assembly",
  "ingredient": {
    "tag": "c:brass_plates"
  },
  "loops": 3,
  "results": [
    {
      "chance": 100.0,
      "item": "shutter_rig:shutter_unit"
    },
    {
      "chance": 6.0,
      "item": "create:brass_sheet"
    },
    {
      "chance": 4.0,
      "item": "shutter_rig:aperture_blade"
    }
  ],
  "sequence": [
    {
      "type": "create:deploying",
      "ingredients": [
        {
          "item": "shutter_rig:incomplete_shutter_unit"
        },
        {
          "item": "shutter_rig:aperture_blade"
        }
      ],
      "results": [
        {
          "item": "shutter_rig:incomplete_shutter_unit"
        }
      ]
    },
    {
      "type": "create:deploying",
      "ingredients": [
        {
          "item": "shutter_rig:incomplete_shutter_unit"
        },
        {
          "item": "minecraft:redstone"
        }
      ],
      "results": [
        {
          "item": "shutter_rig:incomplete_shutter_unit"
        }
      ]
    },
    {
      "type": "create:pressing",
      "ingredients": [
        {
          "item": "shutter_rig:incomplete_shutter_unit"
        }
      ],
      "results": [
        {
          "item": "shutter_rig:incomplete_shutter_unit"
        }
      ]
    }
  ],
  "transitionalItem": {
    "item": "shutter_rig:incomplete_shutter_unit"
  }
}
```

## `src/main/resources/assets/shutter_rig/lang/en_us.json`

```json
{
  "itemGroup.shutter_rig.main": "ShutterRig",
  "item.shutter_rig.camera_body": "ShutterRig Body (APS-C)",
  "item.shutter_rig.lens_sigma_18_50": "Sigma 18-50mm F2.8 DC DN",
  "item.shutter_rig.lens_telephoto": "70-350mm F4.5-6.3 Telephoto Zoom",
  "item.shutter_rig.lens_wide": "10-18mm F4 Ultra-Wide Zoom",
  "item.shutter_rig.lens_macro": "30mm F3.5 Macro",
  "item.shutter_rig.flash_speedlite": "Mini Speedlite",
  "item.shutter_rig.flash_mini": "Clip-on Flash",
  "item.shutter_rig.grip_shooting": "Shooting Grip",
  "item.shutter_rig.grip_cage": "Rig Cage",
  "item.shutter_rig.finder_loupe": "3x LCD Loupe",
  "item.shutter_rig.finder_eyecup": "Oversize Eyecup",
  "key.categories.shutter_rig": "ShutterRig",
  "key.shutter_rig.capture": "Shutter (frame capture)",
  "key.shutter_rig.bulb": "Bulb exposure (hold)",
  "key.shutter_rig.configure": "Attachments",
  "key.shutter_rig.mode": "Attack / Photo mode",
  "slot.shutter_rig.lens": "Lens",
  "slot.shutter_rig.flash": "Flash",
  "slot.shutter_rig.grip": "Grip",
  "slot.shutter_rig.viewfinder": "Finder",
  "socket.shutter_rig.lens_mount": "Lens mount",
  "socket.shutter_rig.flash_hotshoe": "Hot shoe",
  "socket.shutter_rig.grip_mount": "Grip mount",
  "socket.shutter_rig.finder_mount": "Finder mount",
  "mode.shutter_rig.attack": "Attack",
  "mode.shutter_rig.photo": "Photo",
  "tooltip.shutter_rig.slot": "Fits: %s",
  "tooltip.shutter_rig.empty": "empty",
  "tooltip.shutter_rig.mode": "Mode: %s",
  "tooltip.shutter_rig.summary": "Range %sm · Focus ×%s · Cooldown %ss",
  "tooltip.shutter_rig.shutter_count": "Shutter count %s",
  "tooltip.shutter_rig.controls": "LMB/R shoot · RMB zoom · G bulb · C parts · J mode",
  "tooltip.shutter_rig.af_assist": "AF tracking without aiming",
  "stat.shutter_rig.range": "Range",
  "stat.shutter_rig.center": "Focus crit",
  "stat.shutter_rig.cooldown": "Cooldown",
  "stat.shutter_rig.bulb": "Bulb",
  "stat.shutter_rig.center_radius": "Focus zone",
  "stat.shutter_rig.dazzle": "Dazzle",
  "stat.shutter_rig.flash_power": "Flash damage",
  "stat.shutter_rig.knockback": "Knockback",
  "stat.shutter_rig.bulb_rate": "Bulb charge",
  "stat.shutter_rig.bulb_radius": "Bulb radius",
  "stat.shutter_rig.regen": "Exposure regen",
  "stat.shutter_rig.magnify": "Aim magnify",
  "message.shutter_rig.no_lens": "No lens mounted — press C to attach one",
  "message.shutter_rig.low_exposure": "Exposure too low for a bulb shot",
  "message.shutter_rig.bulb_fizzle": "Exposure too short — bulb cancelled",
  "message.shutter_rig.mode": "Mode: %s",
  "message.shutter_rig.photo_saved": "Photo saved: %s",
  "screen.shutter_rig.configure": "Configurator",
  "screen.shutter_rig.drag_hint": "drag to rotate · 1-5 select socket",
  "screen.shutter_rig.mount": "Mount",
  "screen.shutter_rig.empty_socket": "Socket empty",
  "screen.shutter_rig.detach": "Detach",
  "screen.shutter_rig.inventory": "In inventory",
  "screen.shutter_rig.none_found": "No compatible parts in your inventory",
  "subtitles.shutter_rig.shutter_click": "Shutter clicks",
  "subtitles.shutter_rig.shutter_focus_beep": "Focus confirms",
  "subtitles.shutter_rig.lens_zoom": "Lens zooms",
  "subtitles.shutter_rig.flash_capacitor_whine": "Flash charges",
  "subtitles.shutter_rig.bulb_exposure_burst": "Bulb exposure bursts",
  "subtitles.shutter_rig.attachment_snap": "Attachment snaps on",
  "item.shutter_rig.optical_glass_blank": "Optical Glass Blank",
  "item.shutter_rig.lens_element": "Lens Element",
  "item.shutter_rig.aperture_blade": "Aperture Blade",
  "item.shutter_rig.lens_helicoid": "Focus Helicoid",
  "item.shutter_rig.incomplete_shutter_unit": "Incomplete Shutter Unit",
  "item.shutter_rig.shutter_unit": "Focal-Plane Shutter Unit",
  "item.shutter_rig.incomplete_image_sensor": "Incomplete Image Sensor",
  "item.shutter_rig.image_sensor": "Image Sensor",
  "block.shutter_rig.optics_workbench": "Optics Workbench",
  "container.shutter_rig.optics_workbench": "Optics Workbench",
  "workbench.shutter_rig.category.body": "Body",
  "workbench.shutter_rig.category.lens": "Lenses",
  "workbench.shutter_rig.category.flash": "Flash",
  "workbench.shutter_rig.category.grip": "Grips",
  "workbench.shutter_rig.category.finder": "Finders",
  "workbench.shutter_rig.category.parts": "Parts",
  "workbench.shutter_rig.ready": "ready to craft",
  "workbench.shutter_rig.missing": "missing materials",
  "workbench.shutter_rig.materials": "Materials",
  "workbench.shutter_rig.craft": "Craft",
  "item.shutter_rig.lens_fisheye": "8mm F3.5 Fisheye",
  "item.shutter_rig.lens_portrait": "56mm F1.4 Portrait Prime",
  "item.shutter_rig.lens_pancake": "20mm F2.8 Pancake",
  "item.shutter_rig.lens_superzoom": "200-600mm F5.6-6.3 Super Telephoto",
  "item.shutter_rig.flash_led": "LED Video Light",
  "item.shutter_rig.flash_trigger": "Wireless Flash Trigger",
  "item.shutter_rig.grip_battery": "Vertical Battery Grip",
  "item.shutter_rig.grip_l_bracket": "Arca L-Bracket",
  "item.shutter_rig.finder_angle": "Right-Angle Finder",
  "item.shutter_rig.finder_hood": "LCD Sun Hood",
  "item.shutter_rig.filter_nd": "ND Filter",
  "item.shutter_rig.filter_cpl": "Circular Polarizer (CPL)",
  "item.shutter_rig.filter_star": "Star Filter",
  "item.shutter_rig.filter_ir": "Infrared Filter",
  "slot.shutter_rig.filter": "Filter",
  "socket.shutter_rig.filter_thread": "Filter thread",
  "workbench.shutter_rig.category.filter": "Filters",
  "workbench.shutter_rig.catalog": "Optics parts catalog",
  "workbench.shutter_rig.contents": "Contents",
  "workbench.shutter_rig.guide1": "Pick a chapter from the bookmarks on top, or click a line in the contents.",
  "workbench.shutter_rig.guide2": "Turn pages with the corner arrows, the mouse wheel or the left / right keys.",
  "workbench.shutter_rig.guide3": "Materials are taken straight from your inventory. Shift-click the stamp to craft four.",
  "workbench.shutter_rig.guide4": "Make parts first (lens elements, shutter units, sensors), then bodies and attachments.",
  "stat.shutter_rig.bokeh": "Background blur",
  "stat.shutter_rig.distortion": "Distortion",
  "stat.shutter_rig.bulb_power": "Bulb power",
  "stat.shutter_rig.photo_gain": "Photo exposure",
  "stat.shutter_rig.saturation": "Photo colour",
  "stat.shutter_rig.fill": "Fill light",
  "tooltip.shutter_rig.mark": "Marks every target it hits (glowing)",
  "tooltip.shutter_rig.infrared": "Infrared false-colour photos",
  "item.shutter_rig.grip_cage_full": "Full Cage (Top Plate + Cable Clamp)",
  "item.shutter_rig.monitor_field": "5.5\" Field Monitor (HDMI)",
  "slot.shutter_rig.monitor": "Monitor",
  "socket.shutter_rig.cage_cold_shoe": "Cage Cold Shoe",
  "tooltip.shutter_rig.top_plate": "Top plate: accepts a field monitor",
  "tooltip.shutter_rig.live_view": "HDMI live view on the screen",
  "tooltip.shutter_rig.monitor_req": "Needs a top plate (cage or cinema handle) · covers the hot shoe (no flash/mic)",
  "message.shutter_rig.need_top_plate": "The monitor only mounts on a cage with a top plate",
  "message.shutter_rig.flash_removed": "The monitor covers the hot shoe, hot-shoe part removed",
  "message.shutter_rig.monitor_removed_flash": "Monitor removed to make room on the hot shoe",
  "message.shutter_rig.monitor_removed_grip": "No top plate, monitor removed",
  "screen.shutter_rig.need_top_plate": "Needs the full cage (or the cinema body)",
  "screen.shutter_rig.monitor_flash_note": "Mounting removes the hot-shoe part",
  "item.shutter_rig.camera_body_ff": "Full-Frame Body",
  "item.shutter_rig.camera_body_vlog": "Vlog Compact Body",
  "item.shutter_rig.camera_body_film": "Retro Film Body",
  "item.shutter_rig.camera_body_cine": "Cinema Box Body",
  "body.shutter_rig.camera_body.desc": "Balanced APS-C. Reference body for cage and monitor rigs",
  "body.shutter_rig.camera_body_ff.desc": "Big sensor: wider view and harder hits, but slower",
  "body.shutter_rig.camera_body_vlog.desc": "Fast shutter: weak hits, rapid burst when held. No viewfinder",
  "body.shutter_rig.camera_body_film.desc": "Strongest single shot, no burst. Film colour in photos",
  "body.shutter_rig.camera_body_cine.desc": "Monitor mounts on the top handle, bulb/area specialist. No viewfinder",
  "tooltip.shutter_rig.body_stats": "%s · damage ×%s · cooldown ×%s · %s",
  "tooltip.shutter_rig.sensor_ff": "Full frame",
  "tooltip.shutter_rig.sensor_apsc": "APS-C",
  "tooltip.shutter_rig.burst_yes": "burst",
  "tooltip.shutter_rig.burst_no": "single shot",
  "message.shutter_rig.body_no_slot": "This body has no mount for that",
  "message.shutter_rig.body_no_evf": "This body has no EVF for eyepiece parts",
  "message.shutter_rig.body_no_cage": "Cages only fit the ShutterRig APS-C body",
  "screen.shutter_rig.slot_none": "(none)",
  "slot.shutter_rig.card": "SD Card",
  "socket.shutter_rig.card_door": "Card Slot",
  "item.shutter_rig.sd_card_16": "SD Card 16GB",
  "item.shutter_rig.sd_card_64": "SD Card 64GB",
  "item.shutter_rig.sd_card_256": "SD Card 256GB",
  "tooltip.shutter_rig.card_size": "Capacity %s",
  "tooltip.shutter_rig.card_used": "%s / %s photos",
  "tooltip.shutter_rig.card_hint": "Insert in the SD slot (C screen); photo mode saves here",
  "message.shutter_rig.no_card": "No SD card (insert one on the C screen)",
  "message.shutter_rig.card_full": "SD card full. Move photos to an album on the laptop",
  "message.shutter_rig.photo_to_card": "Saved to SD card (%s/%s)",
  "item.shutter_rig.photo_album": "Photo Album",
  "item.shutter_rig.photo_print": "Photo Print",
  "tooltip.shutter_rig.album_count": "%s / %s photos",
  "tooltip.shutter_rig.album_hint": "Right-click to browse · fill it from an SD card on the laptop",
  "tooltip.shutter_rig.print_hint": "Hang it in an item frame",
  "tooltip.shutter_rig.print_blank": "Blank print",
  "screen.shutter_rig.album.empty": "No photos yet",
  "block.shutter_rig.photo_laptop": "Photo Laptop",
  "container.shutter_rig.laptop": "Photo Laptop",
  "screen.shutter_rig.laptop.move_all": "To album",
  "screen.shutter_rig.laptop.print": "Print",
  "screen.shutter_rig.laptop.export": "Save to PC",
  "screen.shutter_rig.laptop.delete": "Delete",
  "screen.shutter_rig.laptop.wipe": "Wipe card",
  "screen.shutter_rig.laptop.wipe_confirm": "Really wipe?",
  "screen.shutter_rig.laptop.tab_card": "SD card",
  "screen.shutter_rig.laptop.tab_album": "Album",
  "screen.shutter_rig.laptop.insert_card": "Put an SD card in the reader on the right",
  "screen.shutter_rig.laptop.insert_album": "Put an album in the slot on the right",
  "screen.shutter_rig.laptop.empty": "No photos",
  "screen.shutter_rig.laptop.slot_card": "Card",
  "screen.shutter_rig.laptop.slot_album": "Album",
  "screen.shutter_rig.laptop.slot_paper": "Paper",
  "screen.shutter_rig.laptop.export_wait": "Still downloading this photo",
  "screen.shutter_rig.laptop.exported": "Saved screenshots/shutter_rig/%s",
  "message.shutter_rig.laptop_need_both": "Insert both an SD card and an album",
  "message.shutter_rig.laptop_need_paper": "Printing needs paper",
  "message.shutter_rig.laptop_moved": "Moved %s photos to the album (%s/%s)",
  "message.shutter_rig.laptop_wiped": "SD card wiped",
  "item.shutter_rig.lens_24_70": "24-70mm F2.8 Standard Zoom (FF)",
  "item.shutter_rig.lens_135": "135mm F1.8 Telephoto Prime",
  "item.shutter_rig.lens_tilt_shift": "24mm Tilt-Shift Lens",
  "item.shutter_rig.lens_anamorphic": "50mm Anamorphic Cine Lens",
  "item.shutter_rig.lens_helios": "Vintage 58mm F2 Manual Lens",
  "item.shutter_rig.flash_softbox": "Speedlite + Mini Softbox",
  "item.shutter_rig.mic_shotgun": "Shotgun Mic",
  "item.shutter_rig.grip_gimbal": "3-Axis Handheld Gimbal",
  "item.shutter_rig.grip_wood": "Walnut Hand Grip",
  "item.shutter_rig.filter_mist": "Black Mist Filter",
  "item.shutter_rig.filter_vnd": "Variable ND Filter",
  "item.shutter_rig.filter_red": "Red Filter (B&W)",
  "item.shutter_rig.monitor_7in": "7\" Field Monitor (HDMI)",
  "stat.shutter_rig.tiltshift": "Photo miniature",
  "stat.shutter_rig.anamorphic": "Photo widescreen + flare",
  "stat.shutter_rig.bloom": "Photo glow",
  "stat.shutter_rig.mono": "Photo",
  "tooltip.shutter_rig.not_flash": "Hot-shoe accessory (not a flash)"
}
```

## `src/main/resources/assets/shutter_rig/lang/ko_kr.json`

```json
{
  "itemGroup.shutter_rig.main": "셔터리그",
  "item.shutter_rig.camera_body": "셔터리그 바디 (APS-C)",
  "item.shutter_rig.lens_sigma_18_50": "시그마 18-50mm F2.8 DC DN",
  "item.shutter_rig.lens_telephoto": "70-350mm F4.5-6.3 망원 줌",
  "item.shutter_rig.lens_wide": "10-18mm F4 초광각 줌",
  "item.shutter_rig.lens_macro": "30mm F3.5 매크로",
  "item.shutter_rig.flash_speedlite": "미니 스피드라이트",
  "item.shutter_rig.flash_mini": "클립온 플래시",
  "item.shutter_rig.grip_shooting": "슈팅 그립",
  "item.shutter_rig.grip_cage": "리그 케이지",
  "item.shutter_rig.finder_loupe": "3배 LCD 루페",
  "item.shutter_rig.finder_eyecup": "대형 아이컵",
  "key.categories.shutter_rig": "셔터리그",
  "key.shutter_rig.capture": "셔터 (프레임 촬영)",
  "key.shutter_rig.bulb": "벌브 장노출 (꾹)",
  "key.shutter_rig.configure": "부착물 교체",
  "key.shutter_rig.mode": "공격 / 사진 모드",
  "slot.shutter_rig.lens": "렌즈",
  "slot.shutter_rig.flash": "플래시",
  "slot.shutter_rig.grip": "그립",
  "slot.shutter_rig.viewfinder": "파인더",
  "socket.shutter_rig.lens_mount": "렌즈 마운트",
  "socket.shutter_rig.flash_hotshoe": "핫슈",
  "socket.shutter_rig.grip_mount": "그립 마운트",
  "socket.shutter_rig.finder_mount": "파인더 마운트",
  "mode.shutter_rig.attack": "공격",
  "mode.shutter_rig.photo": "사진",
  "tooltip.shutter_rig.slot": "장착 위치: %s",
  "tooltip.shutter_rig.empty": "비어 있음",
  "tooltip.shutter_rig.mode": "모드: %s",
  "tooltip.shutter_rig.summary": "사거리 %sm · 중앙 ×%s · 쿨다운 %s초",
  "tooltip.shutter_rig.shutter_count": "셔터 카운트 %s",
  "tooltip.shutter_rig.controls": "좌클릭/R 촬영 · 우클릭 줌 · G 벌브 · C 부착물 · J 모드",
  "tooltip.shutter_rig.af_assist": "조준하지 않아도 AF 추적 표시",
  "stat.shutter_rig.range": "사거리",
  "stat.shutter_rig.center": "중앙 크리티컬",
  "stat.shutter_rig.cooldown": "쿨다운",
  "stat.shutter_rig.bulb": "벌브",
  "stat.shutter_rig.center_radius": "중앙 영역",
  "stat.shutter_rig.dazzle": "눈부심",
  "stat.shutter_rig.flash_power": "플래시 피해",
  "stat.shutter_rig.knockback": "넉백",
  "stat.shutter_rig.bulb_rate": "벌브 충전",
  "stat.shutter_rig.bulb_radius": "벌브 반경",
  "stat.shutter_rig.regen": "노출 회복",
  "stat.shutter_rig.magnify": "조준 확대",
  "message.shutter_rig.no_lens": "렌즈가 없습니다 — C 키로 장착하세요",
  "message.shutter_rig.low_exposure": "노출 게이지가 부족해 벌브 촬영을 할 수 없습니다",
  "message.shutter_rig.bulb_fizzle": "노출 시간이 너무 짧아 벌브가 취소됐습니다",
  "message.shutter_rig.mode": "모드: %s",
  "message.shutter_rig.photo_saved": "사진 저장: %s",
  "screen.shutter_rig.configure": "구성",
  "screen.shutter_rig.drag_hint": "드래그로 회전 · 1-5 소켓 선택",
  "screen.shutter_rig.mount": "장착",
  "screen.shutter_rig.empty_socket": "소켓이 비어 있음",
  "screen.shutter_rig.detach": "해제",
  "screen.shutter_rig.inventory": "인벤토리",
  "screen.shutter_rig.none_found": "인벤토리에 맞는 부품이 없습니다",
  "subtitles.shutter_rig.shutter_click": "셔터 찰칵",
  "subtitles.shutter_rig.shutter_focus_beep": "초점 확인음",
  "subtitles.shutter_rig.lens_zoom": "렌즈 줌 구동",
  "subtitles.shutter_rig.flash_capacitor_whine": "플래시 충전",
  "subtitles.shutter_rig.bulb_exposure_burst": "벌브 노출 폭발",
  "subtitles.shutter_rig.attachment_snap": "부착물 체결",
  "item.shutter_rig.optical_glass_blank": "광학 유리 원판",
  "item.shutter_rig.lens_element": "렌즈 엘리먼트",
  "item.shutter_rig.aperture_blade": "조리개 날",
  "item.shutter_rig.lens_helicoid": "초점 헬리코이드",
  "item.shutter_rig.incomplete_shutter_unit": "미완성 셔터 유닛",
  "item.shutter_rig.shutter_unit": "포컬플레인 셔터 유닛",
  "item.shutter_rig.incomplete_image_sensor": "미완성 이미지 센서",
  "item.shutter_rig.image_sensor": "이미지 센서",
  "block.shutter_rig.optics_workbench": "광학 작업대",
  "container.shutter_rig.optics_workbench": "광학 작업대",
  "workbench.shutter_rig.category.body": "바디",
  "workbench.shutter_rig.category.lens": "렌즈",
  "workbench.shutter_rig.category.flash": "플래시",
  "workbench.shutter_rig.category.grip": "그립",
  "workbench.shutter_rig.category.finder": "파인더",
  "workbench.shutter_rig.category.parts": "부품",
  "workbench.shutter_rig.ready": "제작 가능",
  "workbench.shutter_rig.missing": "재료 부족",
  "workbench.shutter_rig.materials": "재료",
  "workbench.shutter_rig.craft": "제작",
  "item.shutter_rig.lens_fisheye": "8mm F3.5 피시아이",
  "item.shutter_rig.lens_portrait": "56mm F1.4 인물 단렌즈",
  "item.shutter_rig.lens_pancake": "20mm F2.8 팬케이크",
  "item.shutter_rig.lens_superzoom": "200-600mm F5.6-6.3 초망원",
  "item.shutter_rig.flash_led": "LED 비디오 라이트",
  "item.shutter_rig.flash_trigger": "무선 플래시 트리거",
  "item.shutter_rig.grip_battery": "세로 배터리 그립",
  "item.shutter_rig.grip_l_bracket": "아르카 L 브래킷",
  "item.shutter_rig.finder_angle": "앵글 파인더",
  "item.shutter_rig.finder_hood": "LCD 차양 후드",
  "item.shutter_rig.filter_nd": "ND 필터",
  "item.shutter_rig.filter_cpl": "CPL 편광 필터",
  "item.shutter_rig.filter_star": "스타 필터",
  "item.shutter_rig.filter_ir": "적외선 필터",
  "slot.shutter_rig.filter": "필터",
  "socket.shutter_rig.filter_thread": "필터 나사산",
  "workbench.shutter_rig.category.filter": "필터",
  "workbench.shutter_rig.catalog": "광학 부품 카탈로그",
  "workbench.shutter_rig.contents": "목차",
  "workbench.shutter_rig.guide1": "위쪽 책갈피로 장을 고르거나, 목차의 줄을 눌러 바로 펼치세요.",
  "workbench.shutter_rig.guide2": "아래 모서리 화살표, 마우스 휠, 좌우 방향키로 페이지를 넘깁니다.",
  "workbench.shutter_rig.guide3": "재료는 인벤토리에서 바로 빠집니다. 도장을 Shift+클릭하면 4개를 만듭니다.",
  "workbench.shutter_rig.guide4": "먼저 부품(렌즈 엘리먼트·셔터 유닛·센서)을 만들고, 그다음 바디와 부착물을 만드세요.",
  "stat.shutter_rig.bokeh": "배경 흐림",
  "stat.shutter_rig.distortion": "왜곡",
  "stat.shutter_rig.bulb_power": "벌브 위력",
  "stat.shutter_rig.photo_gain": "사진 노출",
  "stat.shutter_rig.saturation": "사진 채도",
  "stat.shutter_rig.fill": "보조광",
  "tooltip.shutter_rig.mark": "맞힌 대상을 모두 발광 표시",
  "tooltip.shutter_rig.infrared": "적외선 가색 사진",
  "item.shutter_rig.grip_cage_full": "풀 케이지 (탑 플레이트·케이블 클램프)",
  "item.shutter_rig.monitor_field": "5.5\" 외장 모니터 (HDMI)",
  "slot.shutter_rig.monitor": "모니터",
  "socket.shutter_rig.cage_cold_shoe": "케이지 콜드슈",
  "tooltip.shutter_rig.top_plate": "탑 플레이트: 외장 모니터 장착 가능",
  "tooltip.shutter_rig.live_view": "HDMI 라이브 뷰: 화면에 촬영 장면 표시",
  "tooltip.shutter_rig.monitor_req": "탑 플레이트(케이지·시네마 핸들) 필요 · 핫슈 위 공간을 차지 (플래시·마이크와 동시 장착 불가)",
  "message.shutter_rig.need_top_plate": "모니터는 탑 플레이트가 있는 케이지에만 올릴 수 있습니다",
  "message.shutter_rig.flash_removed": "모니터가 핫슈 위를 덮어서 핫슈 부품(플래시·마이크)을 뺐습니다",
  "message.shutter_rig.monitor_removed_flash": "핫슈 부품을 달기 위해 모니터를 내렸습니다",
  "message.shutter_rig.monitor_removed_grip": "탑 플레이트가 없어 모니터를 내렸습니다",
  "screen.shutter_rig.need_top_plate": "풀 케이지(또는 시네마 바디)가 필요합니다",
  "screen.shutter_rig.monitor_flash_note": "장착하면 핫슈 부품이 빠집니다",
  "item.shutter_rig.camera_body_ff": "풀프레임 바디",
  "item.shutter_rig.camera_body_vlog": "브이로그 컴팩트 바디",
  "item.shutter_rig.camera_body_film": "레트로 필름 바디",
  "item.shutter_rig.camera_body_cine": "시네마 박스 바디",
  "body.shutter_rig.camera_body.desc": "균형형 APS-C. 케이지·외장 모니터 리그의 기준 바디",
  "body.shutter_rig.camera_body_ff.desc": "큰 센서: 같은 렌즈도 넓게 찍히고 한 방이 셈, 대신 느림",
  "body.shutter_rig.camera_body_vlog.desc": "빠른 셔터: 한 방은 약하지만 꾹 누르면 빠르게 연사. 뷰파인더 없음",
  "body.shutter_rig.camera_body_film.desc": "단발 한 방이 가장 강함, 연사 없음. 사진에 필름 색감",
  "body.shutter_rig.camera_body_cine.desc": "탑 핸들에 모니터 바로 장착, 벌브·광역 특화. 뷰파인더 없음",
  "tooltip.shutter_rig.body_stats": "%s · 피해 ×%s · 쿨다운 ×%s · %s",
  "tooltip.shutter_rig.sensor_ff": "풀프레임",
  "tooltip.shutter_rig.sensor_apsc": "APS-C",
  "tooltip.shutter_rig.burst_yes": "연사 가능",
  "tooltip.shutter_rig.burst_no": "단발",
  "message.shutter_rig.body_no_slot": "이 바디에는 그 자리가 없습니다",
  "message.shutter_rig.body_no_evf": "이 바디는 뷰파인더(EVF)가 없어 접안부 부품을 달 수 없습니다",
  "message.shutter_rig.body_no_cage": "케이지는 기본 셔터리그 바디 전용입니다",
  "screen.shutter_rig.slot_none": "(없음)",
  "slot.shutter_rig.card": "SD 카드",
  "socket.shutter_rig.card_door": "카드 슬롯",
  "item.shutter_rig.sd_card_16": "SD 카드 16GB",
  "item.shutter_rig.sd_card_64": "SD 카드 64GB",
  "item.shutter_rig.sd_card_256": "SD 카드 256GB",
  "tooltip.shutter_rig.card_size": "용량 %s",
  "tooltip.shutter_rig.card_used": "사진 %s / %s 장",
  "tooltip.shutter_rig.card_hint": "카메라 부착물 화면(C)의 SD 칸에 끼우면 사진 모드로 찍은 사진이 저장됨",
  "message.shutter_rig.no_card": "SD 카드가 없습니다 (C 화면에서 끼우세요)",
  "message.shutter_rig.card_full": "SD 카드가 가득 찼습니다. 노트북에서 앨범으로 옮기세요",
  "message.shutter_rig.photo_to_card": "SD 카드에 저장 (%s/%s)",
  "item.shutter_rig.photo_album": "사진 앨범",
  "item.shutter_rig.photo_print": "인화 사진",
  "tooltip.shutter_rig.album_count": "사진 %s / %s 장",
  "tooltip.shutter_rig.album_hint": "우클릭으로 펼쳐 보기 · 노트북에서 SD 카드 사진을 옮겨 담음",
  "tooltip.shutter_rig.print_hint": "아이템 액자에 걸면 사진이 보임",
  "tooltip.shutter_rig.print_blank": "빈 인화지",
  "screen.shutter_rig.album.empty": "아직 사진이 없습니다",
  "block.shutter_rig.photo_laptop": "사진 작업 노트북",
  "container.shutter_rig.laptop": "사진 작업 노트북",
  "screen.shutter_rig.laptop.move_all": "앨범으로",
  "screen.shutter_rig.laptop.print": "인화",
  "screen.shutter_rig.laptop.export": "PC 저장",
  "screen.shutter_rig.laptop.delete": "선택 삭제",
  "screen.shutter_rig.laptop.wipe": "카드 비우기",
  "screen.shutter_rig.laptop.wipe_confirm": "정말 비울까요?",
  "screen.shutter_rig.laptop.tab_card": "SD 카드",
  "screen.shutter_rig.laptop.tab_album": "앨범",
  "screen.shutter_rig.laptop.insert_card": "오른쪽 카드 리더에 SD 카드를 넣으세요",
  "screen.shutter_rig.laptop.insert_album": "오른쪽 칸에 앨범을 넣으세요",
  "screen.shutter_rig.laptop.empty": "사진이 없습니다",
  "screen.shutter_rig.laptop.slot_card": "카드",
  "screen.shutter_rig.laptop.slot_album": "앨범",
  "screen.shutter_rig.laptop.slot_paper": "종이",
  "screen.shutter_rig.laptop.export_wait": "사진을 아직 받는 중입니다",
  "screen.shutter_rig.laptop.exported": "screenshots/shutter_rig/%s 에 저장",
  "message.shutter_rig.laptop_need_both": "SD 카드와 앨범을 모두 넣어야 합니다",
  "message.shutter_rig.laptop_need_paper": "인화하려면 종이가 필요합니다",
  "message.shutter_rig.laptop_moved": "%s장을 앨범으로 옮겼습니다 (앨범 %s/%s)",
  "message.shutter_rig.laptop_wiped": "SD 카드를 비웠습니다",
  "item.shutter_rig.lens_24_70": "24-70mm F2.8 표준 줌 (풀프레임)",
  "item.shutter_rig.lens_135": "135mm F1.8 망원 단렌즈",
  "item.shutter_rig.lens_tilt_shift": "24mm 틸트·시프트 렌즈",
  "item.shutter_rig.lens_anamorphic": "50mm 아나모픽 시네 렌즈",
  "item.shutter_rig.lens_helios": "빈티지 58mm F2 수동 렌즈",
  "item.shutter_rig.flash_softbox": "스피드라이트 + 미니 소프트박스",
  "item.shutter_rig.mic_shotgun": "샷건 마이크",
  "item.shutter_rig.grip_gimbal": "3축 핸드헬드 짐벌",
  "item.shutter_rig.grip_wood": "호두나무 핸드 그립",
  "item.shutter_rig.filter_mist": "블랙 미스트 필터",
  "item.shutter_rig.filter_vnd": "가변 ND 필터",
  "item.shutter_rig.filter_red": "빨강 필터 (흑백)",
  "item.shutter_rig.monitor_7in": "7\" 대형 외장 모니터 (HDMI)",
  "stat.shutter_rig.tiltshift": "사진 미니어처",
  "stat.shutter_rig.anamorphic": "사진 와이드·플레어",
  "stat.shutter_rig.bloom": "사진 빛 번짐",
  "stat.shutter_rig.mono": "사진",
  "tooltip.shutter_rig.not_flash": "핫슈 부품 (플래시 아님)"
}
```

## `tools/gen_poses.py`

```python
#!/usr/bin/env python3
"""
ShutterRig 플레이어 자세 생성기 (playerAnimator 1.0.2 / emotecraft 좌표계).

  python3 tools/gen_poses.py            # CameraPoses.java + build/preview/pose_*.png

키프레임을 손으로 찍는 대신, 카메라를 어디에 둘지(눈·가슴·배)만 정하고
  1) 오른손 주먹이 그립을, 왼손 주먹이 렌즈 아래를 받치도록 양팔을 IK 로 풀고
  2) 카메라가 정확히 그 자리·방향에 오도록 playerAnimator "rightItem" 변환을 역산합니다.
조준·벌브 자세는 시선 피치(-75°~75°)마다 따로 풀어 표로 만들고, Java 의 CameraPoseAnimation 이
현재 시선에 맞춰 보간합니다. 그래서 위·아래를 봐도 카메라가 오른쪽 눈(EVF)에 붙어 따라옵니다.

좌표 (playerAnimator 모델 공간, px): Y 아래, 앞 = -Z, 플레이어 오른쪽 = -X, 목 = 원점.
아이템 변환 체인 (playerAnimator HeldItemMixin + 바닐라 HeldItemFeatureRenderer):
  arm pivot · Rz Ry Rx(arm) · Rx(-90) · Ry(180) · T(1,2,-10) · T(rightItem) · Rz Ry Rx(rightItem)
  · T(display) · Rx Ry Rz(display) · S(display) · T(-8,-8,-8)
"""
import json, math, os, sys
import numpy as np
from scipy.optimize import least_squares

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
D2R = math.pi / 180.0
MODEL = os.path.join(ROOT, "src/main/resources/assets/shutter_rig/models/item/camera_body.json")
JAVA = os.path.join(ROOT, "src/client/java/com/shutter_rig/client/anim/CameraPoses.java")


def Rx(a):
    c, s = math.cos(a), math.sin(a)
    return np.array([[1, 0, 0, 0], [0, c, -s, 0], [0, s, c, 0], [0, 0, 0, 1]], float)


def Ry(a):
    c, s = math.cos(a), math.sin(a)
    return np.array([[c, 0, s, 0], [0, 1, 0, 0], [-s, 0, c, 0], [0, 0, 0, 1]], float)


def Rz(a):
    c, s = math.cos(a), math.sin(a)
    return np.array([[c, -s, 0, 0], [s, c, 0, 0], [0, 0, 1, 0], [0, 0, 0, 1]], float)


def T(x, y, z):
    m = np.eye(4); m[:3, 3] = (x, y, z); return m


def S(s):
    return np.diag([s, s, s, 1.0])


def zyx(p, y, r):
    return Rz(r) @ Ry(y) @ Rx(p)


def euler_zyx(R):
    R = R[:3, :3]
    sy = max(-1.0, min(1.0, -R[2, 0]))
    yaw = math.asin(sy)
    if abs(sy) < 0.9999:
        return math.atan2(R[2, 1], R[2, 2]), yaw, math.atan2(R[1, 0], R[0, 0])
    return math.atan2(-R[1, 2], R[1, 1]), yaw, 0.0


def euler_xyz(R):
    R = R[:3, :3]
    b = math.asin(max(-1.0, min(1.0, R[0, 2])))
    return math.atan2(-R[1, 2], R[2, 2]), b, math.atan2(-R[0, 1], R[0, 0])


REST = {"rightArm": np.array([-5.0, 2.0, 0.0]), "leftArm": np.array([5.0, 2.0, 0.0])}
FIST = {"rightArm": np.array([-1.0, 9.0, 0.0]), "leftArm": np.array([1.0, 9.0, 0.0])}
EYE_R = np.array([-2.0, -3.6, -4.0])                       # 오른쪽 눈 (머리 앞면)

# 카메라 모델 좌표 (px, Y 위, 렌즈 -Z, 그립 +X) 의 기준점
CAM_CENTRE = np.array([8.0, 8.4, 7.2])
CAM_EVF = np.array([2.25, 11.56, 11.7])                  # 접안부 뒤
CAM_GRIP = np.array([14.4, 7.4, 4.9])                    # 오른손이 감싸는 그립 가운데
CAM_LENS_SUPPORT = np.array([3.0, 3.6, 5.6])             # 바디 왼쪽 아래 (왼손으로 받침)
B = np.diag([-1.0, -1.0, 1.0, 1.0])                      # 카메라 → 모델 공간 (Y·X 뒤집힘, 렌즈는 앞 -Z)

TP_SCALE = 0.42


def load_display():
    d = json.load(open(MODEL))["display"]["thirdperson_righthand"]
    return d["rotation"], d["translation"], d["scale"][0]


def display_matrix(rot, trans, scale):
    return T(*trans) @ Rx(rot[0] * D2R) @ Ry(rot[1] * D2R) @ Rz(rot[2] * D2R) @ S(scale) @ T(-8, -8, -8)


def arm_matrix(pivot, ang):
    return T(*pivot) @ zyx(*ang)


def item_frame(pivot, ang):
    return arm_matrix(pivot, ang) @ Rx(-90 * D2R) @ Ry(180 * D2R) @ T(1, 2, -10)


def fist(arm, pivot, ang):
    return (arm_matrix(pivot, ang) @ np.append(FIST[arm], 1))[:3]


def cam_matrix(anchor_cam, target, R):
    """camera model px -> player model px; anchor_cam lands on target."""
    return T(*target) @ R @ S(TP_SCALE) @ T(*(-anchor_cam))


def ik(arm, pivot, target, guess, prefer_roll=0.0):
    """주먹을 target 에. 어깨(피벗)도 조금 움직일 수 있게 함: 안쪽 2.2px, 앞 2px, 위아래 1px 까지 (벌칙 있음)."""
    inward = 1.0 if arm == "rightArm" else -1.0     # 오른팔은 +X 가 안쪽, 왼팔은 -X 가 안쪽

    def unpack(a):
        piv = np.array(pivot) + np.array([inward * a[3], a[4], a[5]])
        return piv, a[:3]

    def err(a):
        piv, ang = unpack(a)
        f = fist(arm, piv, ang)
        return np.concatenate([f - target, [(a[2] - prefer_roll) * 0.25, a[3] * 0.12, a[4] * 0.15, a[5] * 0.12]])
    best = None
    seeds = [guess, (-1.4, 0.3, 0.0), (-2.0, -0.4, 0.2), (-1.0, 0.8, -0.2), (-2.6, 0.2, 0.0), (-0.6, -0.6, 0.3)]
    for g in seeds:
        r = least_squares(err, list(g) + [0.0, 0.0, 0.0],
                          bounds=([-3.6, -2.2, -1.6, -0.5, -1.0, -2.0], [1.0, 2.2, 1.6, 2.2, 1.0, 0.5]))
        if best is None or r.cost < best.cost:
            best = r
    piv, ang = unpack(best.x)
    miss = float(np.linalg.norm(fist(arm, piv, ang) - target))
    return piv, ang, miss


def solve(kind, pitch_deg, breath=0.0):
    th = pitch_deg * D2R
    P = Rx(th)
    if kind == "hold":
        torso = (0.0, 0.0, 0.0)
        R = Rx((18 + breath * 2.0) * D2R) @ B
        target = np.array([-0.6, 6.8 + breath * 0.35, -6.0])
        anchor = CAM_CENTRE
    elif kind == "aim":
        torso = (0.0, 0.0, 0.0)
        R = P @ B
        target = (P @ np.append(EYE_R + np.array([0.0, 0.0, -0.7]), 1))[:3]
        anchor = CAM_EVF
    else:  # bulb: 가슴 높이에서 팔을 뻗어 시선 방향으로 내밀기
        torso = (0.0, 0.0, 0.0)
        R = P @ B
        target = (P @ np.array([-1.0, 2.2, -8.2, 1]))[:3]
        anchor = CAM_CENTRE
    C = cam_matrix(anchor, target, R)
    grip = (C @ np.append(CAM_GRIP, 1))[:3]
    support = (C @ np.append(CAM_LENS_SUPPORT, 1))[:3]
    rp, ra, rmiss = ik("rightArm", REST["rightArm"], grip, (-1.5, -0.2, 0.1))
    lp, la, lmiss = ik("leftArm", REST["leftArm"], support, (-1.5, 0.4, -0.1))
    disp = display_matrix(*load_display())
    RI = np.linalg.inv(item_frame(rp, ra)) @ C @ np.linalg.inv(disp)
    ip, iy, ir = euler_zyx(RI)
    item_pos = RI[:3, 3]
    # 강체인지 확인 (스케일이 남으면 표시 스케일과 TP_SCALE 이 다른 것)
    sv = np.linalg.svd(RI[:3, :3], compute_uv=False)
    assert np.allclose(sv, 1.0, atol=1e-3), sv
    pose = {
        "torso": (0.0, 0.0, 0.0, *[a * D2R for a in torso]),
        "rightArm": (*rp, *ra),
        "leftArm": (*lp, *la),
        "rightItem": (*item_pos, ip, iy, ir),
    }
    return pose, rmiss, lmiss, C


PARTS = ("torso", "rightArm", "leftArm", "rightItem")
PITCHES = list(range(-75, 76, 15))


def unwrap_rows(rows):
    """인접 행의 각도가 2π 건너뛰지 않게."""
    for i in range(1, len(rows)):
        for j in range(len(rows[i])):
            if j % 6 >= 3:
                while rows[i][j] - rows[i - 1][j] > math.pi:
                    rows[i][j] -= 2 * math.pi
                while rows[i][j] - rows[i - 1][j] < -math.pi:
                    rows[i][j] += 2 * math.pi
    return rows


def flat(pose):
    return [float(v) for p in PARTS for v in pose[p]]


def fallback_display():
    """애니메이션이 꺼졌을 때(헤엄·겉날개 등) 바닐라 '아이템 든 팔' 자세에서 그립이 주먹에, 렌즈가 앞을 보게."""
    pivot = REST["rightArm"]
    ang = (-18 * D2R, 0.0, 0.0)
    F = item_frame(pivot, ang)
    f = fist("rightArm", pivot, ang)
    C = cam_matrix(CAM_GRIP, f, Rx(-10 * D2R) @ B)
    D = np.linalg.inv(F) @ C               # = T(t) R S T(-8)
    Rm = D[:3, :3] / TP_SCALE
    rx, ry, rz = [round(a / D2R, 3) for a in euler_xyz(Rm)]
    Rr = (Rx(rx * D2R) @ Ry(ry * D2R) @ Rz(rz * D2R))[:3, :3]
    t = D[:3, 3] + Rr @ (np.array([8.0, 8.0, 8.0]) * TP_SCALE)
    return [rx, ry, rz], [round(float(v), 3) for v in t], TP_SCALE


def write_java(hold, aim, bulb, misses):
    def arr(rows, indent="\t\t"):
        return (",\n" + indent).join("{" + ", ".join(f"{v:.5f}f" for v in r) + "}" for r in rows)
    src = f"""package com.shutter_rig.client.anim;

/**
 * tools/gen_poses.py 가 IK 로 풀어 만든 자세표 (손으로 고치지 말고 생성기를 다시 돌리세요).
 *
 * <p>행 = {{torso, rightArm, leftArm, rightItem}} × {{x, y, z, pitch, yaw, roll}} (px, 라디안,
 * playerAnimator 모델 공간: Y 아래, 앞 -Z, 플레이어 오른쪽 -X). 팔 위치는 서 있을 때 기준 어깨 위치입니다.
 * 최대 손 어긋남: {misses}
 */
public final class CameraPoses {{
	public static final int PARTS = 4;
	public static final int TORSO = 0, RIGHT_ARM = 1, LEFT_ARM = 2, RIGHT_ITEM = 3;
	/** 서 있을 때 바닐라 어깨 위치 (오른팔, 왼팔). */
	public static final float[][] REST_ARM = {{{{-5.0f, 2.0f, 0.0f}}, {{5.0f, 2.0f, 0.0f}}}};
	/** 조준·벌브 표의 시선 피치 (도, 아래가 +). */
	public static final float PITCH_MIN = {PITCHES[0]}f, PITCH_STEP = {PITCHES[1] - PITCHES[0]}f;

	/** 들고 있기: 숨 고르기 2키 (들숨/날숨). */
	public static final float[][] HOLD = {{
		{arr(hold)}
	}};

	/** 조준: 오른쪽 눈에 EVF, 오른손 그립, 왼손 렌즈 받침. */
	public static final float[][] AIM = {{
		{arr(aim)}
	}};

	/** 벌브 장노출: 가슴 높이로 팔을 뻗어 시선 방향으로. */
	public static final float[][] BULB = {{
		{arr(bulb)}
	}};

	private CameraPoses() {{
	}}
}}
"""
    os.makedirs(os.path.dirname(JAVA), exist_ok=True)
    with open(JAVA, "w") as f:
        f.write(src)


# ---------------------------------------------------------------------------------------------
# 미리보기 (플레이어 상자 + 카메라 면 평균색, 정사영)
def preview(path, poses, titles):
    import cv2
    sys.path.insert(0, os.path.dirname(__file__))
    import gen_assets as G
    G.make_textures()
    body = G.build_body()
    lens = G.build_lens_std()
    lens_off = np.array(G.offset("lens", G.LA))
    cam_faces = []
    for m, off in ((body, np.zeros(3)), (lens, lens_off)):
        for el in m.elements:
            for fn, pts, face in G.element_faces(el):
                key = m.textures[face["texture"][1:]].split("/")[-1]
                col = np.asarray(G.TEXTURES[key], float)[..., :3].mean((0, 1))
                cam_faces.append((pts + off, col))
    cubes = {"head": ((-4, -8, -4), (4, 0, 4), (200, 170, 140)), "torso": ((-4, 0, -2), (4, 12, 2), (70, 110, 160)),
             "rightArm": ((-3, -2, -2), (1, 10, 2), (200, 170, 140)), "leftArm": ((-1, -2, -2), (3, 10, 2), (200, 170, 140)),
             "rightLeg": ((-2, 0, -2), (2, 12, 2), (60, 60, 90)), "leftLeg": ((-2, 0, -2), (2, 12, 2), (60, 60, 90))}

    def box_faces(a, b):
        x0, y0, z0 = a; x1, y1, z1 = b
        v = lambda x, y, z: np.array([x, y, z], float)
        return [[v(x0, y0, z0), v(x1, y0, z0), v(x1, y1, z0), v(x0, y1, z0)], [v(x0, y0, z1), v(x0, y1, z1), v(x1, y1, z1), v(x1, y0, z1)],
                [v(x0, y0, z0), v(x0, y1, z0), v(x0, y1, z1), v(x0, y0, z1)], [v(x1, y0, z0), v(x1, y0, z1), v(x1, y1, z1), v(x1, y1, z0)],
                [v(x0, y0, z0), v(x0, y0, z1), v(x1, y0, z1), v(x1, y0, z0)], [v(x0, y1, z0), v(x1, y1, z0), v(x1, y1, z1), v(x0, y1, z1)]]

    tiles = []
    for (pose, pitch, C), title in zip(poses, titles):
        row = []
        for view_yaw in (200, 270, 135):
            img = np.full((300, 240, 3), (34, 36, 42), np.uint8)
            V = Rx(-10 * D2R) @ Ry(view_yaw * D2R) @ np.diag([-1.0, -1.0, 1.0, 1.0])   # 모델(Y 아래) → 화면(Y 위)
            polys = []

            def add(pts, col, M):
                w = [(M @ np.append(p, 1))[:3] for p in pts]
                s = [(V @ np.append(p, 1))[:3] for p in w]
                n = np.cross(s[1] - s[0], s[3] - s[0])
                if np.linalg.norm(n) < 1e-9:
                    return
                n /= np.linalg.norm(n)
                sh = 0.5 + 0.5 * abs(n[2])
                polys.append((np.mean([q[2] for q in s]), [(int(120 + q[0] * 7), int(170 - q[1] * 7)) for q in s],
                              tuple(int(c * sh) for c in col)))
            parts = {k: dict(zip(("x", "y", "z", "pitch", "yaw", "roll"), v)) for k, v in pose.items()}
            mats = {"head": Rx(pitch * D2R), "torso": np.eye(4),
                    "rightArm": arm_matrix(pose["rightArm"][:3], pose["rightArm"][3:]),
                    "leftArm": arm_matrix(pose["leftArm"][:3], pose["leftArm"][3:]),
                    "rightLeg": T(-1.9, 12, 0.1), "leftLeg": T(1.9, 12, 0.1)}
            for k, (a, b, col) in cubes.items():
                for f in box_faces(a, b):
                    add(f, col, mats[k])
            for pts, col in cam_faces:
                add(pts, col, C)
            for _, pp, col in sorted(polys, key=lambda q: q[0]):
                cv2.fillPoly(img, [np.array(pp, np.int32)], col[::-1])
            row.append(img)
        tile = np.concatenate(row, 1)
        cv2.putText(tile, title, (6, 16), cv2.FONT_HERSHEY_SIMPLEX, 0.45, (230, 230, 230), 1, cv2.LINE_AA)
        tiles.append(tile)
    cv2.imwrite(path, np.concatenate(tiles, 0))


def main():
    hold, aim, bulb, misses, prev = [], [], [], [], []
    for b in (0.0, 1.0):
        p, rm, lm, C = solve("hold", 0.0, b)
        hold.append(flat(p)); misses.append(max(rm, lm))
        if b == 0.0:
            prev.append(((p, 10, C), "hold"))
    for kind, table in (("aim", aim), ("bulb", bulb)):
        for pitch in PITCHES:
            p, rm, lm, C = solve(kind, pitch)
            table.append(flat(p)); misses.append(max(rm, lm))
            if pitch in (-45, 0, 45):
                prev.append(((p, pitch, C), f"{kind} pitch {pitch}"))
            if max(rm, lm) > 1.0:
                print(f"  ! {kind} {pitch}: hand miss R {rm:.2f}px L {lm:.2f}px")
    unwrap_rows(aim); unwrap_rows(bulb); unwrap_rows(hold)
    write_java(hold, aim, bulb, f"{max(misses):.2f}px")
    print("max hand miss", round(max(misses), 3), "px ->", os.path.relpath(JAVA, ROOT))
    if "--no-preview" not in sys.argv:
        out = os.path.join(ROOT, "build/preview"); os.makedirs(out, exist_ok=True)
        preview(os.path.join(out, "poses.png"), [q[0] for q in prev], [q[1] for q in prev])
    if "--fallback" in sys.argv:
        print("fallback thirdperson_righthand:", fallback_display())


if __name__ == "__main__":
    main()
```

## `tools/gen_recipes.py`

```python
#!/usr/bin/env python3
"""
ShutterRig 레시피 생성기.

Create 가 설치돼 있으면  → data/shutter_rig/recipes/create/**  (기계식 조합 + 가공 라인)
광학 작업대 (항상)       → data/shutter_rig/recipes/optics_workbench.json, 작업대 화면 레시피는 WorkbenchRecipes.java
둘 중 하나만 로딩되도록 fabric:load_conditions 로 나눕니다 (형식은 Create Fabric mc1.20.1 생성 레시피 기준).

가공 라인
  유리 2 + 석영 ──혼합(가열)──▶ 광학 유리 원판 ×2 ──사포 연마──▶ 렌즈 엘리먼트
  철판 ──기계톱──▶ 조리개 날 ×4          황동 주괴 ──기계톱──▶ 헬리코이드 ×2
  황동판 ──조립 라인 [조리개 날 → 레드스톤 → 프레스] ×3──▶ 셔터 유닛
  연마된 장밋빛 석영 ──조립 라인 [금판 → 자수정 조각(컬러 필터) → 프레스] ×2──▶ 이미지 센서
  ──기계식 조합기──▶ 카메라 바디 / 렌즈 / 플래시 / 그립 / 파인더
"""
import json, os, shutil

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
R = os.path.join(ROOT, "src/main/resources/data/shutter_rig/recipes")
NS = "shutter_rig"

WITH_CREATE = [{"condition": "fabric:all_mods_loaded", "values": ["create"]}]
WITHOUT_CREATE = [{"condition": "fabric:not", "value": {"condition": "fabric:all_mods_loaded", "values": ["create"]}}]


def write(path, data):
    full = os.path.join(R, path + ".json")
    os.makedirs(os.path.dirname(full), exist_ok=True)
    with open(full, "w") as f:
        json.dump(data, f, indent=2)


def ing(s):
    return {"tag": s[1:]} if s.startswith("#") else {"item": s}


def sr(n):
    return f"{NS}:{n}"


# --- 바닐라 대체 (Create 없을 때) --------------------------------------------------------------
VANILLA = {
    "camera_body": (["IBI", "GOG", "IDI"], {"I": "minecraft:iron_ingot", "B": "minecraft:stone_button", "G": "minecraft:tinted_glass",
                                             "O": "minecraft:observer", "D": "minecraft:diamond"}),
    "lens_sigma_18_50": (["CGC", "CGC", "III"], {"C": "minecraft:black_dye", "G": "minecraft:glass", "I": "minecraft:iron_ingot"}),
    "lens_telephoto": (["CGC", "CSC", "IGI"], {"C": "minecraft:black_dye", "G": "minecraft:glass", "S": "minecraft:spyglass", "I": "minecraft:iron_ingot"}),
    "lens_wide": (["CGC", "GAG", "III"], {"C": "minecraft:black_dye", "G": "minecraft:glass", "A": "minecraft:amethyst_shard", "I": "minecraft:iron_ingot"}),
    "lens_macro": (["QGQ", "QAQ", "QIQ"], {"Q": "minecraft:quartz", "G": "minecraft:glass", "A": "minecraft:amethyst_shard", "I": "minecraft:iron_ingot"}),
    "flash_speedlite": (["CGC", "CTC", "IRI"], {"C": "minecraft:black_dye", "G": "minecraft:glass_pane", "T": "minecraft:glowstone",
                                               "I": "minecraft:iron_ingot", "R": "minecraft:redstone"}),
    "flash_mini": (["CGC", "ITI"], {"C": "minecraft:black_dye", "G": "minecraft:glass_pane", "T": "minecraft:glowstone_dust", "I": "minecraft:iron_ingot"}),
    "grip_shooting": ([" I ", "CLC", " L "], {"I": "minecraft:iron_ingot", "C": "minecraft:black_dye", "L": "minecraft:leather"}),
    "grip_cage": (["III", "ICI", "III"], {"I": "minecraft:iron_ingot", "C": "minecraft:black_dye"}),
    "finder_loupe": (["CGC", "C C", "IGI"], {"C": "minecraft:black_dye", "G": "minecraft:glass_pane", "I": "minecraft:iron_ingot"}),
    "finder_eyecup": ([" L ", "LGL", " L "], {"L": "minecraft:leather", "G": "minecraft:glass_pane"}),
}

# --- 기계식 조합기 (Create) ----------------------------------------------------------------------
# 공통 키: N 철판, B 황동판, L 렌즈 엘리먼트, H 헬리코이드, A 조리개 날, P 정밀 기계장치, E 진공관
K = {"N": "create:iron_sheet", "B": "create:brass_sheet", "L": sr("lens_element"), "H": sr("lens_helicoid"),
     "A": sr("aperture_blade"), "P": "create:precision_mechanism", "E": "create:electron_tube"}
MECH = {
    # 셔터 버튼 / 상판(진공관 = 프로세서) / EVF·LCD 유리, 셔터, 센서, AF 기계장치 / 삼각대 소켓(황동 케이스)
    "camera_body": (["  D  ",
                     "NNENN",
                     "GSIPN",
                     "NNCNN"], {"D": "minecraft:stone_button", "G": "minecraft:tinted_glass", "S": sr("shutter_unit"),
                                "I": sr("image_sensor"), "C": "create:brass_casing"}),
    # 앞 렌즈 / 헬리코이드·조리개 / AF 모터 / 뒤 렌즈 / 황동 마운트
    "lens_sigma_18_50": (["NLN",
                          "HAH",
                          "NPN",
                          "NLN",
                          " B "], {}),
    "lens_telephoto": (["NLN",
                        "HLH",
                        "NSN",
                        "HAH",
                        "NPN",
                        "NLN",
                        " B "], {"S": "minecraft:spyglass"}),
    "lens_wide": (["LLL",
                   "NLN",
                   "HAH",
                   "NPN",
                   " B "], {}),
    "lens_macro": (["QLQ",
                    "QAQ",
                    "HPH",
                    "QLQ",
                    " B "], {"Q": "minecraft:quartz"}),
    # 프레넬 창 / 진공관(섬광관) / 발광석(충전) / 레드스톤 / 황동 핫슈 발
    "flash_speedlite": (["GGG",
                         "NEN",
                         "NTN",
                         "NRN",
                         " B "], {"G": "minecraft:glass_pane", "T": "minecraft:glowstone", "R": "minecraft:redstone"}),
    "flash_mini": (["GEG",
                    "NTN",
                    " B "], {"G": "minecraft:glass_pane", "T": "minecraft:glowstone_dust"}),
    # 황동 상판 / 틸트 헤드(톱니) / 무선 리모컨(진공관) / 손잡이
    "grip_shooting": ([" B ",
                       "NCN",
                       "LEL",
                       "LNL",
                       " L "], {"C": "create:cogwheel", "L": "minecraft:leather"}),
    "grip_cage": (["NNNNN",
                   "N   N",
                   "N   N",
                   "AAAAA"], {"A": "create:andesite_alloy"}),
    "finder_loupe": (["NNNNN",
                      "N   N",
                      "NNLNN",
                      " HLH ",
                      "  R  "], {"R": "minecraft:leather"}),
    "finder_eyecup": (["RRR",
                       "R R",
                       "RGR"], {"R": "minecraft:leather", "G": "minecraft:glass_pane"}),
}


def main():
    # 이전에 만든 바닐라 레시피 / create 폴더를 지우고 다시 생성
    for f in os.listdir(R):
        p = os.path.join(R, f)
        if f.endswith(".json"):
            os.remove(p)
        elif f == "create":
            shutil.rmtree(p)

    # 광학 작업대 (항상): 바디·부착물·부품은 작업대 화면에서 광물로 제작 (WorkbenchRecipes.java).
    # 예전 작업대(3x3) 대체 레시피 VANILLA 는 1.3.0 부터 쓰지 않음.
    write("optics_workbench", {"type": "minecraft:crafting_shaped", "category": "misc",
                               "pattern": ["CAC", "ITI", "IRI"],
                               "key": {"C": ing("minecraft:copper_ingot"), "A": ing("minecraft:amethyst_shard"),
                                       "I": ing("minecraft:iron_ingot"), "T": ing("minecraft:crafting_table"),
                                       "R": ing("minecraft:redstone")},
                               "result": {"item": sr("optics_workbench"), "count": 1}})

    for name, (pattern, extra) in MECH.items():
        keys = {}
        for row in pattern:
            for ch in row:
                if ch != " ":
                    keys[ch] = extra.get(ch, K.get(ch))
        assert all(keys.values()), (name, keys)
        assert len({len(r) for r in pattern}) == 1, name
        write("create/mechanical_crafting/" + name, {
            "fabric:load_conditions": WITH_CREATE, "type": "create:mechanical_crafting", "acceptMirrored": False,
            "key": {k: ing(v) for k, v in sorted(keys.items())}, "pattern": pattern, "result": {"count": 1, "item": sr(name)}})

    write("create/mixing/optical_glass_blank", {
        "fabric:load_conditions": WITH_CREATE, "type": "create:mixing", "heatRequirement": "heated",
        "ingredients": [ing("minecraft:glass"), ing("minecraft:glass"), ing("minecraft:quartz")],
        "results": [{"count": 2, "item": sr("optical_glass_blank")}]})
    write("create/sandpaper_polishing/lens_element", {
        "fabric:load_conditions": WITH_CREATE, "type": "create:sandpaper_polishing",
        "ingredients": [ing(sr("optical_glass_blank"))], "results": [{"item": sr("lens_element")}]})
    write("create/cutting/aperture_blade", {
        "fabric:load_conditions": WITH_CREATE, "type": "create:cutting", "ingredients": [ing("#c:iron_plates")],
        "processingTime": 100, "results": [{"count": 4, "item": sr("aperture_blade")}]})
    write("create/cutting/lens_helicoid", {
        "fabric:load_conditions": WITH_CREATE, "type": "create:cutting", "ingredients": [ing("#c:brass_ingots")],
        "processingTime": 150, "results": [{"count": 2, "item": sr("lens_helicoid")}]})

    def deploy(tr, item):
        return {"type": "create:deploying", "ingredients": [ing(tr), ing(item)], "results": [ing(tr)]}

    def press(tr):
        return {"type": "create:pressing", "ingredients": [ing(tr)], "results": [ing(tr)]}

    tr = sr("incomplete_shutter_unit")
    write("create/sequenced_assembly/shutter_unit", {
        "fabric:load_conditions": WITH_CREATE, "type": "create:sequenced_assembly", "ingredient": ing("#c:brass_plates"),
        "loops": 3,
        "results": [{"chance": 100.0, "item": sr("shutter_unit")}, {"chance": 6.0, "item": "create:brass_sheet"},
                    {"chance": 4.0, "item": sr("aperture_blade")}],
        "sequence": [deploy(tr, sr("aperture_blade")), deploy(tr, "minecraft:redstone"), press(tr)],
        "transitionalItem": ing(tr)})
    tr = sr("incomplete_image_sensor")
    write("create/sequenced_assembly/image_sensor", {
        "fabric:load_conditions": WITH_CREATE, "type": "create:sequenced_assembly", "ingredient": ing("create:polished_rose_quartz"),
        "loops": 2,
        "results": [{"chance": 100.0, "item": sr("image_sensor")}, {"chance": 8.0, "item": "create:polished_rose_quartz"},
                    {"chance": 4.0, "item": "minecraft:amethyst_shard"}],
        "sequence": [deploy(tr, "#c:gold_plates"), deploy(tr, "minecraft:amethyst_shard"), press(tr)],
        "transitionalItem": ing(tr)})
    n = sum(len(fs) for _, _, fs in os.walk(R))
    print("recipes:", n)


if __name__ == "__main__":
    main()
```

## `tools/gen_assets.py`

```python
#!/usr/bin/env python3
"""
ShutterRig asset generator.

  python3 tools/gen_assets.py            # textures + models + particle + lang-free json
  python3 tools/gen_assets.py --preview  # also renders preview PNGs into build/preview/

All geometry is authored in millimetres and converted with MM (1 model unit = 7.5 mm),
using the measured sizes of the reference gear:
  - body   : a6400-class APS-C mirrorless, 120 x 66.9 x 59.7 mm, rangefinder layout
  - lens   : 18-50 F2.8 DC DN class standard zoom, dia ~65 x 74.5 mm + petal hood
  - flash  : TT350-class mini speedlite, 62 x 140 x 38 mm (W x H x D)
  - grip   : shooting-grip / mini tripod class, 49.5 x 173 x 42 mm
  - finder : oversize semi-oval eyecup, 3" LCD loupe
Cylinders are built from 8 overlapping strips (16-gon), hoods/eyecups from 16 thin panels so
they stay hollow. No brand marks are painted anywhere.
"""
import json, math, os, sys
import numpy as np
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, "src/main/resources/assets/shutter_rig")
TEX_DIR = os.path.join(ASSETS, "textures/item/rig")
MODEL_DIR = os.path.join(ASSETS, "models/item")
NS = "shutter_rig"
MM = 1.0 / 7.5
T16 = math.tan(math.radians(11.25))
T8 = math.tan(math.radians(22.5))

TEXTURES = {}   # name -> PIL image


def rnd(seed):
    return np.random.default_rng(seed)


# ----------------------------------------------------------------------------------------------
# tiny 3x5 pixel font for printed markings
FONT = {
    "0": ["111", "101", "101", "101", "111"], "1": ["010", "110", "010", "010", "111"],
    "2": ["111", "001", "111", "100", "111"], "3": ["111", "001", "011", "001", "111"],
    "4": ["101", "101", "111", "001", "001"], "5": ["111", "100", "111", "001", "111"],
    "6": ["111", "100", "111", "101", "111"], "7": ["111", "001", "010", "010", "010"],
    "8": ["111", "101", "111", "101", "111"], "9": ["111", "101", "111", "001", "111"],
    "M": ["101", "111", "111", "101", "101"], "F": ["111", "100", "110", "100", "100"],
    "A": ["010", "101", "111", "101", "101"], "O": ["111", "101", "101", "101", "111"],
    "N": ["101", "111", "111", "111", "101"], "T": ["111", "010", "010", "010", "010"],
    "W": ["101", "101", "111", "111", "101"], "X": ["101", "101", "010", "101", "101"],
    "C": ["111", "100", "100", "100", "111"], "-": ["000", "000", "111", "000", "000"],
    ".": ["000", "000", "000", "000", "010"], ":": ["000", "010", "000", "010", "000"],
    " ": ["000", "000", "000", "000", "000"],
    "S": ["111", "100", "111", "001", "111"], "B": ["110", "101", "110", "101", "110"],
    "Y": ["101", "101", "010", "010", "010"], "K": ["101", "110", "100", "110", "101"],
    "P": ["111", "101", "111", "100", "100"], "H": ["101", "101", "111", "101", "101"],
    "I": ["111", "010", "010", "010", "111"], "/": ["001", "001", "010", "100", "100"],
    "E": ["111", "100", "110", "100", "111"], "R": ["110", "101", "110", "101", "101"],
    "L": ["100", "100", "100", "100", "111"], "V": ["101", "101", "101", "101", "010"],
    "D": ["110", "101", "101", "101", "110"],
}


def draw_text(arr, x, y, text, color):
    cx = x
    for ch in text:
        g = FONT.get(ch, FONT[" "])
        for j, row in enumerate(g):
            for i, c in enumerate(row):
                if c == "1" and 0 <= y + j < arr.shape[0] and 0 <= cx + i < arr.shape[1]:
                    arr[y + j, cx + i] = color
        cx += 4


def text_width(text):
    return len(text) * 4 - 1


# ----------------------------------------------------------------------------------------------
# texture helpers (RGBA uint8 arrays)
def solid(w, h, rgb, noise=0, seed=0, alpha=255):
    a = np.zeros((h, w, 4), np.float32)
    a[..., :3] = rgb
    if noise:
        n = rnd(seed).normal(0, noise, (h, w, 1))
        a[..., :3] += n
    a[..., 3] = alpha
    return a


def finish(a):
    return np.clip(a, 0, 255).astype(np.uint8)


def save_tex(name, a):
    img = Image.fromarray(finish(a), "RGBA")
    TEXTURES[name] = img
    os.makedirs(TEX_DIR, exist_ok=True)
    img.save(os.path.join(TEX_DIR, name + ".png"))


def radial_tex(name, size, fn, ss=4):
    """fn(r, theta) -> (r,g,b,a) arrays; r normalised so 1.0 = edge of the disc (inscribed)."""
    n = size * ss
    yy, xx = np.mgrid[0:n, 0:n].astype(np.float32)
    cx = (n - 1) / 2.0
    dx, dy = (xx - cx) / (n / 2.0), (yy - cx) / (n / 2.0)
    r = np.sqrt(dx * dx + dy * dy)
    th = np.arctan2(dy, dx)
    rgba = fn(r, th)
    img = np.stack(rgba, -1).astype(np.float32)
    img = img.reshape(size, ss, size, ss, 4).mean(axis=(1, 3))
    save_tex(name, img)


def band(r, a, b):
    return ((r >= a) & (r < b)).astype(np.float32)


def mix(*pairs, base=(0, 0, 0)):
    """pairs: (mask, (r,g,b)) painted in order."""
    out = [np.full_like(pairs[0][0], base[i]) for i in range(3)]
    for m, col in pairs:
        for i in range(3):
            c = col[i] if np.isscalar(col[i]) else col[i]
            out[i] = out[i] * (1 - m) + m * c
    return out


def make_textures():
    # --- body shell & trim --------------------------------------------------------------------
    a = solid(32, 32, (40, 41, 45), noise=3.0, seed=1)
    a[..., :3] += rnd(2).normal(0, 1.5, (32, 32, 1)) * (rnd(3).random((32, 32, 1)) > 0.85)
    save_tex("body_matte", a)

    # pebbled grip leather: voronoi edges
    pts = rnd(4).random((40, 2)) * 32
    yy, xx = np.mgrid[0:32, 0:32]
    d = np.full((32, 32), 1e9); d2 = np.full((32, 32), 1e9)
    for ox in (-32, 0, 32):
        for oy in (-32, 0, 32):
            for p in pts:
                dd = (xx - p[0] - ox) ** 2 + (yy - p[1] - oy) ** 2
                m = dd < d
                d2 = np.where(m, d, np.minimum(d2, dd)); d = np.where(m, dd, d)
    edge = np.clip((np.sqrt(d2) - np.sqrt(d)) / 2.2, 0, 1)
    a = solid(32, 32, (24, 24, 26))
    a[..., :3] += (edge[..., None] * 13.0) - 4 + rnd(5).normal(0, 1.2, (32, 32, 1))
    save_tex("leather", a)

    save_tex("rubber", solid(32, 32, (24, 23, 23), noise=1.6, seed=6))

    a = solid(32, 32, (176, 180, 186))
    a[..., :3] += rnd(7).normal(0, 9, (32, 1, 1)) + rnd(8).normal(0, 3, (32, 32, 1))
    save_tex("metal_silver", a)
    a = solid(32, 32, (58, 61, 66), noise=3, seed=9)
    a[..., :3] += rnd(10).normal(0, 4, (32, 1, 1))
    save_tex("metal_dark", a)
    a = solid(32, 32, (40, 41, 45), noise=2, seed=11)
    a[0, :, :3] += 18; a[:, 0, :3] += 10; a[-1, :, :3] -= 8
    save_tex("button", a)

    # knurl: vertical ridges (u = circumferential, ridges run along v)
    a = solid(16, 16, (22, 23, 25))
    for x in range(16):
        a[:, x, :3] += [16, 7, -3, 7][x % 4]
    save_tex("knurl", a)

    # sensor: iridescent dichroic stack
    yy, xx = np.mgrid[0:32, 0:48].astype(np.float32)
    t = (xx / 47 + yy / 31) / 2
    a = np.zeros((32, 48, 4), np.float32)
    a[..., 0] = 70 + 60 * np.sin(t * 5.0 + 0.5) ** 2
    a[..., 1] = 40 + 90 * np.sin(t * 4.0 + 2.1) ** 2
    a[..., 2] = 110 + 90 * np.sin(t * 3.0 + 1.0) ** 2
    a[..., :3] *= 0.85
    a[(xx.astype(int) % 2 == 0) & (yy.astype(int) % 2 == 0), :3] *= 0.92
    a[..., 3] = 255
    a[:1, :, :3] = 18; a[-1:, :, :3] = 18; a[:, :1, :3] = 18; a[:, -1:, :3] = 18
    save_tex("sensor", a)

    # LCD: dark gloss with a diagonal reflection + faint guide lines
    yy, xx = np.mgrid[0:40, 0:64].astype(np.float32)
    a = solid(64, 40, (13, 15, 17))
    refl = np.clip(1.0 - np.abs((xx * 0.55 + yy) - 26) / 14.0, 0, 1) ** 2
    a[..., :3] += refl[..., None] * np.array([22, 25, 30])
    a[..., :3] += (1 - yy[..., None] / 40.0) * 6
    a[0, :, :3] = 34; a[-1, :, :3] = 34; a[:, 0, :3] = 34; a[:, -1, :3] = 34
    save_tex("lcd", a)

    yy, xx = np.mgrid[0:16, 0:16].astype(np.float32)
    a = solid(16, 16, (9, 11, 16))
    a[..., :3] += np.clip(1 - np.hypot(xx - 5, yy - 4) / 5, 0, 1)[..., None] * np.array([30, 48, 70])
    save_tex("evf_glass", a)

    a = solid(16, 16, (30, 31, 34), noise=1.5, seed=12)
    for y in range(2, 15, 3):
        for x in range(2, 15, 3):
            a[y, x, :3] = 8
    save_tex("grille", a)

    a = solid(32, 16, (20, 21, 23), noise=1.5, seed=13)
    for x in range(4, 29, 3):
        a[5:11, x, :3] = (196, 158, 74)
    save_tex("shoe_contacts", a)

    a = solid(32, 32, (25, 24, 24), noise=1.4, seed=14)
    a[3, 3:29, :3] -= 10; a[28, 3:29, :3] -= 10; a[3:29, 3, :3] -= 10; a[3:29, 28, :3] -= 10
    save_tex("port_door", a)

    a = solid(64, 32, (30, 31, 34), noise=2.5, seed=15)
    yy, xx = np.mgrid[0:32, 0:64].astype(np.float32)
    ring = np.abs(np.hypot(xx - 29, yy - 16) - 3.2) < 0.9
    a[ring, :3] = (120, 124, 130)
    a[np.hypot(xx - 29, yy - 16) < 2.2, :3] = (14, 14, 15)
    a[4, 44:62, :3] -= 12; a[27, 44:62, :3] -= 12; a[4:28, 44, :3] -= 12; a[4:28, 61, :3] -= 12
    save_tex("body_bottom", a)

    yy, xx = np.mgrid[0:16, 0:16].astype(np.float32)
    a = solid(16, 16, (120, 70, 20))
    a[..., :3] += np.clip(1 - np.hypot(xx - 6, yy - 6) / 8, 0, 1)[..., None] * np.array([110, 90, 40])
    save_tex("af_lamp", a)

    # --- radial caps (16-fold symmetric so the 8 rotated strips line up) --------------------
    def mount_face(r, th):
        c = mix((band(r, 0.0, 0.74), (11, 11, 13)),
                (band(r, 0.74, 0.79), (34, 35, 38)),
                (band(r, 0.79, 0.97), (186, 190, 196)),
                (band(r, 0.97, 9), (60, 62, 66)), base=(0, 0, 0))
        chrome = band(r, 0.79, 0.97) * (20 * np.sin((r - 0.79) / 0.18 * math.pi * 2))
        c = [c[0] + chrome, c[1] + chrome, c[2] + chrome]
        deep = band(r, 0, 0.74) * (r / 0.74) * 10
        c = [c[i] + deep for i in range(3)]
        return c + [np.full_like(r, 255)]
    radial_tex("mount_face", 64, mount_face)

    def dial_cap(r, th):
        lathe = np.sin(r * 90) * 5
        c = mix((band(r, 0, 0.92), (44, 45, 49)), (band(r, 0.92, 9), (64, 66, 70)))
        return [c[0] + lathe, c[1] + lathe, c[2] + lathe, np.full_like(r, 255)]
    radial_tex("dial_cap", 32, dial_cap)

    def wheel_face(r, th):
        ridges = (np.sin(th * 48) > 0).astype(np.float32)
        c = mix((band(r, 0, 0.55), (128, 131, 136)), (band(r, 0.55, 0.62), (14, 14, 16)),
                (band(r, 0.62, 9), (30, 31, 34)))
        k = band(r, 0.62, 9) * ridges * 16 + band(r, 0, 0.55) * np.sin(r * 70) * 6
        return [c[0] + k, c[1] + k, c[2] + k, np.full_like(r, 255)]
    radial_tex("wheel_face", 32, wheel_face)

    def movie_btn(r, th):
        c = mix((band(r, 0, 0.5), (36, 37, 40)), (band(r, 0.5, 0.82), (196, 36, 38)),
                (band(r, 0.82, 9), (36, 37, 40)))
        return c + [np.full_like(r, 255)]
    radial_tex("movie_btn", 16, movie_btn)

    def glass(r, core, rings, rim_r):
        g = np.clip(1 - r / rim_r, 0, 1)
        out = [np.full_like(r, core[i]) + g * 8 for i in range(3)]
        for rr, w, col in rings:
            m = np.exp(-((r - rr) / w) ** 2)
            for i in range(3):
                out[i] = out[i] + m * col[i]
        return out

    def lens_front_factory(glass_r, ring_cols, rim=(18, 18, 19), extra=None):
        def fn(r, th):
            gl = glass(r, (9, 12, 20), ring_cols, glass_r)
            ridges = (np.sin(th * 96) > 0).astype(np.float32)
            outer = [np.full_like(r, rim[i]) for i in range(3)]
            knurl = band(r, 0.90, 0.97) * ridges * 10
            outer = [outer[i] + knurl for i in range(3)]
            thread = band(r, glass_r, glass_r + 0.06)
            m_g = band(r, 0, glass_r)
            out = [outer[i] * (1 - m_g) + gl[i] * m_g for i in range(3)]
            out = [out[i] * (1 - thread) + thread * (26 + 10 * np.sin(r * 400)) for i in range(3)]
            edge = band(r, 0.97, 9)
            out = [out[i] * (1 - edge) + edge * 42 for i in range(3)]
            if extra:
                out = extra(r, th, out)
            return out + [np.full_like(r, 255)]
        return fn

    radial_tex("lens_front", 64, lens_front_factory(0.72, [(0.58, 0.05, (30, 70, 55)), (0.36, 0.06, (70, 30, 80)),
                                                         (0.12, 0.05, (60, 70, 90))]))
    radial_tex("wide_front", 64, lens_front_factory(0.84, [(0.72, 0.05, (40, 80, 60)), (0.48, 0.07, (80, 40, 90)),
                                                         (0.22, 0.06, (40, 60, 95))]))
    radial_tex("tele_front", 64, lens_front_factory(0.86, [(0.70, 0.04, (30, 55, 80)), (0.45, 0.05, (55, 85, 60)),
                                                         (0.18, 0.05, (90, 50, 80))]))

    def macro_extra(r, th, out):
        # deep recessed front: matte black well with a small glass core
        well = band(r, 0.38, 0.90)
        depth = 6 + (r - 0.38) * 18
        return [out[i] * (1 - well) + well * depth for i in range(3)]
    radial_tex("macro_front", 64, lens_front_factory(0.38, [(0.26, 0.04, (40, 80, 70)), (0.12, 0.04, (80, 40, 70))],
                                                     rim=(150, 154, 160), extra=macro_extra))

    def lens_rear(r, th):
        c = mix((band(r, 0, 0.62), (10, 22, 18)), (band(r, 0.62, 0.8), (16, 16, 17)),
                (band(r, 0.8, 9), (188, 192, 198)))
        sh = band(r, 0, 0.62) * (np.exp(-((r - 0.35) / 0.06) ** 2) * 40)
        return [c[0] + sh * 0.6, c[1] + sh, c[2] + sh * 0.8, np.full_like(r, 255)]
    radial_tex("lens_rear", 32, lens_rear)

    def loupe_glass(r, th):
        c = glass(r, (8, 12, 18), [(0.5, 0.08, (30, 60, 90)), (0.2, 0.06, (40, 80, 60))], 1.0)
        return c + [np.full_like(r, 255)]
    radial_tex("loupe_glass", 32, loupe_glass)

    def rubber_pad(r, th):
        rings = (np.sin(r * 60) > 0.3).astype(np.float32) * 6
        c = mix((band(r, 0, 0.22), (150, 154, 160)), (band(r, 0.22, 9), (26, 25, 25)))
        return [c[0] + rings * band(r, 0.22, 9), c[1] + rings * band(r, 0.22, 9),
                c[2] + rings * band(r, 0.22, 9), np.full_like(r, 255)]
    radial_tex("rubber_pad", 32, rubber_pad)

    # --- lens barrels ------------------------------------------------------------------------
    save_tex("lens_barrel", solid(32, 32, (28, 28, 30), noise=1.4, seed=20))
    a = solid(32, 32, (17, 17, 18))
    for x in range(32):  # coarse ribs, vertical (run along the lens axis)
        a[:, x, :3] += [20, 14, 2, -4][x % 4]
    a[..., :3] += rnd(21).normal(0, 1, (32, 32, 1))
    save_tex("lens_rib_coarse", a)
    a = solid(32, 32, (17, 17, 18))
    for x in range(32):
        a[:, x, :3] += [14, -3][x % 2]
    save_tex("lens_rib_fine", a)
    a = solid(32, 32, (150, 154, 161))
    a[..., :3] += rnd(22).normal(0, 6, (1, 32, 1)) + rnd(23).normal(0, 2, (32, 32, 1))
    save_tex("macro_silver", a)
    save_tex("hood_outer", solid(32, 32, (30, 30, 32), noise=1.2, seed=24))
    save_tex("hood_inner", solid(32, 32, (9, 9, 10), noise=2.2, seed=25))
    save_tex("badge_silver", solid(8, 8, (200, 204, 210), noise=6, seed=26))
    save_tex("index_white", solid(8, 8, (236, 236, 232)))
    save_tex("accent_orange", solid(8, 8, (232, 120, 32)))

    def scale_tex(name, labels, rgb=(19, 19, 20)):
        a = solid(16 * len(labels), 8, rgb, noise=1.2, seed=27)
        for i, lab in enumerate(labels):
            x0 = i * 16 + (16 - text_width(lab)) // 2
            draw_text(a, x0, 1, lab, (225, 225, 220, 255))
            a[7, i * 16 + 7: i * 16 + 9, :3] = 225
        save_tex(name, a)
    scale_tex("scale_std", ["18", "24", "35", "50"])
    scale_tex("scale_tele", ["70", "135", "200", "350"])
    scale_tex("scale_wide", ["10", "12", "14", "18"])

    a = solid(32, 32, (20, 20, 21), noise=1.2, seed=28)
    for k, y0 in enumerate((5, 18)):
        a[y0:y0 + 9, 9:23, :3] = 10
        a[y0 + 1:y0 + 8, (10 if k == 0 else 16):(16 if k == 0 else 22), :3] = (110, 112, 118)
    draw_text(a, 2, 1, "AF", (210, 210, 205, 255))
    draw_text(a, 2, 14, "ON", (210, 210, 205, 255))
    save_tex("tele_switch", a)

    # --- flash ---------------------------------------------------------------------------------
    save_tex("flash_body", solid(32, 32, (27, 27, 29), noise=1.6, seed=30))
    a = solid(32, 20, (228, 228, 222))
    for y in range(20):
        a[y, :, :3] -= (y % 3 == 0) * 16
    a[:, :2, :3] -= 18; a[:, -2:, :3] -= 18
    save_tex("flash_fresnel", a)
    a = solid(16, 16, (110, 16, 18))
    a[..., :3] += np.clip(1 - np.hypot(*(np.mgrid[0:16, 0:16] - 6)) / 9, 0, 1)[..., None] * np.array([80, 20, 20])
    save_tex("flash_sensor", a)
    a = solid(64, 64, (26, 26, 28), noise=1.2, seed=31)
    a[4:22, 6:58, :3] = (12, 12, 13)
    a[6:20, 8:56, :3] = (176, 120, 38)               # amber back-lit LCD
    draw_text(a, 10, 8, "M 1-16", (60, 36, 8, 255))
    draw_text(a, 10, 14, "24MM", (60, 36, 8, 255))
    for i, x in enumerate((8, 22, 36, 50)):
        a[27:33, x:x + 8, :3] = (48, 49, 53)
    yy, xx = np.mgrid[0:64, 0:64]
    dial = np.hypot(xx - 32, yy - 46)
    a[dial < 10, :3] = (40, 41, 45)
    a[(dial < 10) & (np.sin(np.arctan2(yy - 46, xx - 32) * 24) > 0), :3] += 10
    a[dial < 4.5, :3] = (62, 64, 68)
    a[42:50, 6:14, :3] = (168, 30, 30)              # test / power
    save_tex("flash_panel", a)
    a = solid(32, 32, (26, 26, 28), noise=1.2, seed=32)
    a[5:12, 6:26, :3] = (170, 116, 36)
    for x in (6, 14, 22):
        a[18:23, x:x + 5, :3] = (50, 51, 55)
    save_tex("flash_mini_panel", a)
    a = solid(32, 32, (70, 73, 78), noise=2, seed=33)
    for x in range(6, 27, 4):
        a[10:22, x, :3] = (190, 150, 70)
    save_tex("flash_foot", a)

    # --- grip / cage / finder ------------------------------------------------------------------
    a = solid(32, 32, (25, 25, 27), noise=1.4, seed=40)
    a[:, 10, :3] -= 9; a[:, 21, :3] -= 9                # tripod leg seams
    save_tex("grip_body", a)
    a = solid(32, 32, (25, 25, 27), noise=1.2, seed=41)
    a[3:9, 6:26, :3] = (46, 47, 51); draw_text(a, 8, 4, "T  W", (200, 200, 196, 255))
    yy, xx = np.mgrid[0:32, 0:32]
    a[np.hypot(xx - 10, yy - 17) < 3.4, :3] = (50, 51, 55)
    a[np.hypot(xx - 22, yy - 17) < 3.4, :3] = (178, 34, 36)
    a[np.hypot(xx - 16, yy - 26) < 2.4, :3] = (50, 51, 55)
    save_tex("grip_panel", a)
    a = solid(32, 32, (34, 35, 39), noise=2, seed=42)
    for y in range(4, 32, 8):
        for x in range(4, 32, 8):
            d = np.hypot(xx - x, yy - y)
            a[d < 2.0, :3] = 10
            a[(d >= 2.0) & (d < 2.6), :3] += 18
    save_tex("cage", a)
    a = solid(32, 32, (34, 35, 39), noise=2, seed=43)
    a[10:13, :, :3] = 14; a[20:23, :, :3] = 14; a[9, :, :3] += 22; a[19, :, :3] += 22
    save_tex("cage_rail", a)
    save_tex("loupe_body", solid(32, 32, (28, 28, 30), noise=1.5, seed=44))


# ----------------------------------------------------------------------------------------------
# model building
FACE_DIRS = ("north", "south", "east", "west", "up", "down")


class Model:
    def __init__(self, name):
        self.name = name
        self.elements = []
        self.textures = {}

    def t(self, key):
        self.textures[key] = f"{NS}:block/{key}" if key.startswith(("wb_", "lt_")) else f"{NS}:item/rig/{key}"
        return "#" + key

    def box(self, frm, to, mat, faces=None, skip=(), uv_scale=1.0, rot=None, over=None, name=None):
        """mat: texture key for all faces; over: {face: key | (key, uv) | (key, uv, rotation)}"""
        frm = [round(v, 4) for v in frm]; to = [round(v, 4) for v in to]
        el = {"from": frm, "to": to, "faces": {}}
        if name:
            el["name"] = name
        if rot:
            el["rotation"] = rot
        dims = {"north": (to[0] - frm[0], to[1] - frm[1]), "south": (to[0] - frm[0], to[1] - frm[1]),
                "east": (to[2] - frm[2], to[1] - frm[1]), "west": (to[2] - frm[2], to[1] - frm[1]),
                "up": (to[0] - frm[0], to[2] - frm[2]), "down": (to[0] - frm[0], to[2] - frm[2])}
        use = faces if faces else FACE_DIRS
        for f in use:
            if f in skip:
                continue
            key, uv, frot = mat, None, 0
            if over and f in over:
                o = over[f]
                if o is None:
                    continue
                if isinstance(o, str):
                    key = o
                else:
                    key = o[0]; uv = o[1] if len(o) > 1 else None; frot = o[2] if len(o) > 2 else 0
            if uv is None:
                w, h = dims[f]
                uv = [0, 0, round(min(16, max(0.01, w * uv_scale)), 3), round(min(16, max(0.01, h * uv_scale)), 3)]
            face = {"uv": uv, "texture": self.t(key)}
            if frot:
                face["rotation"] = frot
            el["faces"][f] = face
        self.elements.append(el)
        return el

    def rbox(self, frm, to, b, mat, axis="z", over=None, skip=()):
        """box with chamfered edges parallel to `axis` (union of two slabs)."""
        x0, y0, z0 = frm; x1, y1, z1 = to
        if axis == "z":
            self.box([x0 + b, y0, z0], [x1 - b, y1, z1], mat, over=over, skip=skip)
            self.box([x0, y0 + b, z0 + 0.002], [x1, y1 - b, z1 - 0.002], mat, over=over,
                     skip=tuple(skip) + ("up", "down"))
        elif axis == "y":
            self.box([x0 + b, y0, z0], [x1 - b, y1, z1], mat, over=over, skip=skip)
            self.box([x0, y0 + 0.002, z0 + b], [x1, y1 - 0.002, z1 - b], mat, over=over,
                     skip=tuple(skip) + ("north", "south"))
        else:
            self.box([x0, y0 + b, z0], [x1, y1 - b, z1], mat, over=over, skip=skip)
            self.box([x0 + 0.002, y0, z0 + b], [x1 - 0.002, y1, z1 - b], mat, over=over,
                     skip=tuple(skip) + ("east", "west"))

    # 16-gon solid cylinder along an axis, built from 8 strips
    def cyl(self, axis, c1, c2, r, a0, a1, side, cap_lo=None, cap_hi=None, side_scale=(1.0, 1.0),
            side_over=None, segs=16):
        """axis 'z': c1=x c2=y, extent a0..a1 along z.  cap_lo = face at a0 side, cap_hi at a1 side.
        side_over: {angle_deg: (key, uv)} overrides individual outer faces (angle measured from +first-axis
        toward +second-axis, right-hand about the cylinder axis)."""
        w = r * (T16 if segs == 16 else T8)
        if segs == 16:
            strips = [("A", 0), ("A", 22.5), ("A", 45), ("B", -22.5), ("B", 0), ("B", 22.5), ("B", 45), ("A", -22.5)]
        else:
            strips = [("A", 0), ("A", 45), ("B", 0), ("B", 45)]
        su, sa = side_scale
        circ = round(min(16, 2 * w * su * 2), 3)
        ax_len = round(min(16, abs(a1 - a0) * sa), 3)
        for k, (base, ang) in enumerate(strips):
            e = k * 0.0025
            lo, hi = a0 - e, a1 + e
            if axis == "z":
                if base == "A":
                    frm, to = [c1 - r, c2 - w, lo], [c1 + r, c2 + w, hi]
                    pos, neg, lo_f, hi_f, rot_side = "east", "west", "north", "south", 90
                else:
                    frm, to = [c1 - w, c2 - r, lo], [c1 + w, c2 + r, hi]
                    pos, neg, lo_f, hi_f, rot_side = "up", "down", "north", "south", 0
                origin = [c1, c2, (a0 + a1) / 2]
            elif axis == "y":
                # first axis x, second axis z.  rotation about +y maps +z -> +x, so angle sign flips
                if base == "A":
                    frm, to = [c1 - r, lo, c2 - w], [c1 + r, hi, c2 + w]
                    pos, neg, lo_f, hi_f, rot_side = "east", "west", "down", "up", 0
                else:
                    frm, to = [c1 - w, lo, c2 - r], [c1 + w, hi, c2 + r]
                    pos, neg, lo_f, hi_f, rot_side = "south", "north", "down", "up", 0
                origin = [c1, (a0 + a1) / 2, c2]
            else:  # axis x: first axis y, second axis z
                if base == "A":
                    frm, to = [lo, c1 - r, c2 - w], [hi, c1 + r, c2 + w]
                    pos, neg, lo_f, hi_f, rot_side = "up", "down", "west", "east", 90
                else:
                    frm, to = [lo, c1 - w, c2 - r], [hi, c1 + w, c2 + r]
                    pos, neg, lo_f, hi_f, rot_side = "south", "north", "west", "east", 0
                origin = [(a0 + a1) / 2, c1, c2]
            over = {}
            base_ang = 0 if base == "A" else 90
            for face, face_ang in ((pos, base_ang + ang), (neg, base_ang + ang + 180)):
                fa = face_ang % 360
                if side_over and round(fa, 1) in side_over:
                    key, uv = side_over[round(fa, 1)]
                    over[face] = (key, uv, 0)
                else:
                    over[face] = (side, [0, 0, circ, ax_len], rot_side)
            capw = 8 * w / r
            cap_uv = [0, 8 - capw, 16, 8 + capw] if base == "A" else [8 - capw, 0, 8 + capw, 16]
            if axis == "x":
                cap_uv = [8 - capw, 0, 8 + capw, 16] if base == "A" else [0, 8 - capw, 16, 8 + capw]
            over[lo_f] = (cap_lo, cap_uv) if cap_lo else None
            over[hi_f] = (cap_hi, cap_uv) if cap_hi else None
            rot = None
            if ang != 0:
                rot = {"origin": [round(v, 4) for v in origin], "axis": axis, "angle": ang}
            self.box(frm, to, side, faces=(pos, neg, lo_f, hi_f), over=over, rot=rot)

    # hollow 16-panel tube along z
    def tube_z(self, cx, cy, r, t, z_back, z_front_fn, outer, inner, edge, back_edge=None):
        """z_front_fn(angle_deg) -> front z (smaller z = further forward). z_back = rear edge."""
        hw = r * T16
        table = {0: ("R", 0), 22.5: ("R", 22.5), 45: ("R", 45), 67.5: ("T", -22.5), 90: ("T", 0),
                 112.5: ("T", 22.5), 135: ("T", 45), 157.5: ("L", -22.5), 180: ("L", 0), 202.5: ("L", 22.5),
                 225: ("L", 45), 247.5: ("D", -22.5), 270: ("D", 0), 292.5: ("D", 22.5), 315: ("D", 45),
                 337.5: ("R", -22.5)}
        for k, (angle, (base, rot)) in enumerate(sorted(table.items())):
            zf = z_front_fn(angle) - (k % 2) * 0.002
            zb = z_back + (k % 2) * 0.002
            if base == "R":
                frm, to = [cx + r - t, cy - hw, zf], [cx + r, cy + hw, zb]; of, inf = "east", "west"
            elif base == "L":
                frm, to = [cx - r, cy - hw, zf], [cx - r + t, cy + hw, zb]; of, inf = "west", "east"
            elif base == "T":
                frm, to = [cx - hw, cy + r - t, zf], [cx + hw, cy + r, zb]; of, inf = "up", "down"
            else:
                frm, to = [cx - hw, cy - r, zf], [cx + hw, cy - r + t, zb]; of, inf = "down", "up"
            over = {of: outer, inf: inner, "north": edge, "south": back_edge or edge}
            r_ = None
            if rot:
                r_ = {"origin": [cx, cy, round((zf + zb) / 2, 4)], "axis": "z", "angle": rot}
            self.box(frm, to, outer, faces=(of, inf, "north", "south"), over=over, rot=r_)

    def bounds(self):
        lo = np.array([1e9] * 3); hi = -lo
        for el in self.elements:
            lo = np.minimum(lo, el["from"]); hi = np.maximum(hi, el["to"])
        return lo, hi

    def json(self, parent=None, display=None, particle=None):
        d = {}
        if parent:
            d["parent"] = parent
        tex = dict(self.textures)
        tex["particle"] = particle or next(iter(tex.values()))
        d["textures"] = tex
        if display:
            d["display"] = display
        d["elements"] = self.elements
        return d

    def save(self, path, **kw):
        full = os.path.join(MODEL_DIR, path + ".json")
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, "w") as f:
            json.dump(self.json(**kw), f, indent=1)


def zc(anchor_z, d_mm):
    """distance in front of an anchor plane (lens mounts face -z)"""
    return anchor_z - d_mm * MM


# ----------------------------------------------------------------------------------------------
# camera body (a6400-class)   x: 0..16 (grip at +x, viewed from behind)  y: 4..12.6  z: front 6 / back 10
MOUNT_C = (7.2, 8.9)
MOUNT_Z = 5.5


def build_body():
    m = Model("camera_body_base")
    # shell
    m.rbox([0.0, 4.0, 6.0], [16.0, 12.6, 10.0], 0.35, "body_matte", axis="z",
           over={"down": ("body_bottom", [0, 0, 16, 16])})
    m.box([0.35, 12.6, 6.25], [15.65, 12.68, 9.75], "body_matte", skip=("down",))           # top plate lip
    # grip (leather) protruding forward
    m.rbox([12.15, 4.3, 3.45], [15.7, 11.75, 6.0], 0.4, "leather", axis="y")
    m.rbox([12.45, 4.55, 3.04], [15.4, 11.45, 3.45], 0.35, "leather", axis="y", skip=("south",))
    m.box([11.8, 4.6, 3.9], [12.15, 11.4, 6.0], "leather", skip=("east",))                   # finger curve
    m.box([12.3, 11.75, 3.6], [15.55, 12.15, 6.0], "body_matte", skip=("down",))            # grip top
    # shutter release + power collar
    m.cyl("y", 13.9, 4.55, 0.85, 12.15, 12.32, "knurl", cap_hi="dial_cap", cap_lo="dial_cap")
    m.cyl("y", 13.9, 4.55, 0.55, 12.32, 12.58, "metal_silver", cap_hi="dial_cap")
    m.box([13.55, 12.15, 3.25], [14.25, 12.3, 3.75], "metal_dark")                          # power lever
    # top controls: C1, movie, mode dial, control dial
    m.cyl("y", 12.3, 8.0, 0.38, 12.6, 12.78, "button", cap_hi="dial_cap", segs=8)
    m.cyl("y", 11.0, 8.9, 0.34, 12.6, 12.74, "button", cap_hi="movie_btn", segs=8)
    m.cyl("y", 13.65, 8.55, 1.15, 12.62, 13.38, "knurl", cap_hi="dial_cap")
    m.cyl("y", 13.65, 9.45, 1.25, 12.1, 12.6, "knurl", cap_hi="dial_cap", cap_lo="dial_cap")
    # multi-interface hot shoe
    m.box([6.05, 12.6, 6.6], [8.35, 12.75, 9.45], "metal_dark", skip=("down",))
    m.box([6.5, 12.75, 6.9], [7.9, 12.77, 8.1], "shoe_contacts", faces=("up",), over={"up": ("shoe_contacts", [0, 0, 16, 16])})
    m.box([5.95, 12.75, 6.6], [6.3, 12.98, 9.45], "metal_silver")
    m.box([8.1, 12.75, 6.6], [8.45, 12.98, 9.45], "metal_silver")
    m.box([5.95, 12.98, 6.6], [6.6, 13.06, 9.45], "metal_silver")
    m.box([7.8, 12.98, 6.6], [8.45, 13.06, 9.45], "metal_silver")
    # mic / speaker grilles
    m.box([4.0, 12.68, 6.7], [5.1, 12.7, 7.4], "grille", faces=("up",), over={"up": ("grille", [0, 0, 16, 16])})
    m.box([9.3, 12.68, 6.7], [10.4, 12.7, 7.4], "grille", faces=("up",), over={"up": ("grille", [0, 0, 16, 16])})
    m.box([1.2, 12.68, 8.6], [3.2, 12.7, 9.4], "grille", faces=("up",), over={"up": ("grille", [0, 0, 16, 16])})
    # E-mount
    mx, my = MOUNT_C
    m.cyl("z", mx, my, 3.75, 5.86, 6.0, "body_matte", cap_lo="body_matte")
    m.cyl("z", mx, my, 3.5, MOUNT_Z, 5.86, "metal_silver", cap_lo="mount_face")
    m.box([mx - 1.8, my - 1.25, MOUNT_Z - 0.014], [mx + 1.8, my + 1.25, MOUNT_Z - 0.006], "body_matte",
          faces=("north",), over={"north": ("rubber", [0, 0, 4, 4])})
    m.box([mx - 1.565, my - 1.04, MOUNT_Z - 0.022], [mx + 1.565, my + 1.04, MOUNT_Z - 0.016], "sensor",
          faces=("north",), over={"north": ("sensor", [0, 0, 16, 16])})
    m.cyl("z", 11.15, 6.05, 0.42, 5.62, 6.0, "metal_silver", cap_lo="dial_cap", segs=8)       # lens release
    m.box([10.9, 11.3, 5.94], [11.6, 11.95, 6.0], "af_lamp", faces=("north",), over={"north": ("af_lamp", [0, 0, 16, 16])})
    # strap lugs + left port door
    m.box([-0.32, 11.05, 7.6], [0.0, 11.75, 8.45], "metal_silver", skip=("east",))
    m.box([16.0, 11.05, 7.6], [16.32, 11.75, 8.45], "metal_silver", skip=("west",))
    m.box([-0.03, 5.3, 6.7], [0.0, 10.6, 9.3], "port_door", faces=("west",), over={"west": ("port_door", [0, 0, 16, 16])})
    # rear: tilting LCD
    m.box([0.85, 4.45, 10.0], [10.75, 10.45, 10.6], "body_matte", skip=("north",))
    m.box([1.1, 4.7, 10.6], [10.5, 10.2, 10.74], "lcd", faces=("south", "east", "west", "up", "down"),
          over={"south": ("lcd", [0, 0, 16, 16])})
    m.box([1.3, 10.45, 10.0], [10.3, 10.72, 10.38], "metal_dark", skip=("north",))
    # rear: EVF + eyecup
    m.box([0.55, 10.72, 10.0], [3.95, 12.45, 10.55], "body_matte", skip=("north",))
    m.rbox([0.45, 10.62, 10.55], [4.05, 12.52, 11.25], 0.25, "rubber", axis="z")
    m.box([1.1, 11.0, 11.25], [3.4, 12.15, 11.27], "evf_glass", faces=("south",), over={"south": ("evf_glass", [0, 0, 16, 16])})
    # rear: thumb rest, wheel and buttons
    m.rbox([11.0, 10.3, 10.0], [15.65, 12.3, 10.45], 0.2, "leather", axis="z", skip=("north",))
    m.cyl("z", 13.55, 6.75, 1.18, 10.0, 10.3, "knurl", cap_hi="wheel_face")
    for (bx, by, r) in ((12.25, 4.95, 0.34), (14.85, 4.95, 0.34), (14.9, 8.75, 0.36), (12.2, 8.75, 0.36),
                        (5.4, 11.75, 0.3), (14.95, 11.3, 0.32)):
        m.cyl("z", bx, by, r, 10.0, 10.16, "button", cap_hi="dial_cap", segs=8)
    m.box([11.6, 9.7, 10.0], [12.6, 10.1, 10.22], "metal_dark", skip=("north",))            # AF/MF lever
    return m


# ----------------------------------------------------------------------------------------------
# lenses.  Local anchor = (8, 8, 24): flange plane centre, lens extends toward -z.
LA = (8.0, 8.0, 24.0)


def lens_common(m, mount_r=26.0):
    cx, cy, az = LA
    m.cyl("z", cx, cy, mount_r * MM, zc(az, 2.5), zc(az, -0.15), "metal_silver", cap_hi="lens_rear")


def build_lens_std():
    m = Model("lens_sigma_18_50")
    cx, cy, az = LA
    lens_common(m)
    seg = lambda d0, d1, rmm, tex, **kw: m.cyl("z", cx, cy, rmm * MM, zc(az, d1), zc(az, d0), tex, **kw)
    seg(2.5, 5.0, 30.0, "lens_barrel", cap_hi="lens_barrel")
    seg(5.0, 20.0, 32.4, "lens_barrel", cap_hi="lens_barrel")
    scale = {135.0: ("scale_std", [0, 0, 4, 16]), 112.5: ("scale_std", [4, 0, 8, 16]),
             90.0: ("scale_std", [8, 0, 12, 16]), 67.5: ("scale_std", [12, 0, 16, 16])}
    seg(20.0, 24.0, 32.6, "lens_barrel", side_over=scale)
    seg(24.0, 42.0, 33.0, "lens_rib_coarse", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(42.0, 47.0, 32.2, "lens_barrel")
    seg(47.0, 62.0, 32.8, "lens_rib_fine", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(62.0, 74.5, 31.6, "lens_barrel", cap_lo="lens_front")
    # badge + index marks
    r = 32.4 * MM; zb = zc(az, 12)
    m.box([cx + r - 0.02, cy - 0.26, zb - 0.26], [cx + r + 0.05, cy + 0.26, zb + 0.26], "badge_silver", skip=("west",))
    zi = zc(az, 17)
    m.box([cx - 0.07, cy + r - 0.02, zi - 0.07], [cx + 0.07, cy + r + 0.03, zi + 0.07], "index_white", skip=("down",))
    # petal hood
    hz = lambda d: zc(az, d)
    m.tube_z(cx, cy, 35.0 * MM, 2.4 * MM, hz(63), lambda a: hz(80), "hood_outer", "hood_inner", "hood_outer")
    m.tube_z(cx, cy, 40.0 * MM, 7.4 * MM, hz(79), lambda a: hz(81.2), "hood_outer", "hood_inner", "hood_outer")
    petal = {0: 92, 22.5: 94, 45: 98, 67.5: 101, 90: 102.5}

    def pf(a):
        a = a % 180
        a = 180 - a if a > 90 else a
        return hz(petal[min(petal, key=lambda k: abs(k - a))])
    m.tube_z(cx, cy, 41.2 * MM, 1.6 * MM, hz(81), pf, "hood_outer", "hood_inner", "hood_outer")
    zt = hz(70)
    m.box([cx - 0.08, cy + 35.0 * MM - 0.02, zt - 0.3], [cx + 0.08, cy + 35.0 * MM + 0.03, zt + 0.3], "index_white", skip=("down",))
    return m


def build_lens_tele():
    m = Model("lens_telephoto")
    cx, cy, az = LA
    lens_common(m)
    seg = lambda d0, d1, rmm, tex, **kw: m.cyl("z", cx, cy, rmm * MM, zc(az, d1), zc(az, d0), tex, **kw)
    seg(2.5, 10.0, 34.0, "lens_barrel", cap_hi="lens_barrel")
    seg(10.0, 40.0, 38.5, "lens_barrel", cap_hi="lens_barrel")
    scale = {135.0: ("scale_tele", [0, 0, 4, 16]), 112.5: ("scale_tele", [4, 0, 8, 16]),
             90.0: ("scale_tele", [8, 0, 12, 16]), 67.5: ("scale_tele", [12, 0, 16, 16])}
    seg(40.0, 45.0, 38.7, "lens_barrel", side_over=scale)
    seg(45.0, 80.0, 39.0, "lens_rib_coarse", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(80.0, 94.0, 38.2, "lens_barrel")
    seg(94.0, 114.0, 38.8, "lens_rib_fine", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(114.0, 142.0, 39.2, "lens_barrel", cap_lo="tele_front", cap_hi="lens_barrel")
    # switch panel on the left side (-x)
    r = 38.5 * MM
    m.box([cx - r - 0.12, cy - 1.15, zc(az, 34)], [cx - r + 0.02, cy + 1.05, zc(az, 16)], "lens_barrel",
          over={"west": ("tele_switch", [0, 0, 16, 16])}, skip=("east",))
    # accent ring + index
    m.cyl("z", cx, cy, 39.3 * MM, zc(az, 81.5), zc(az, 80.5), "accent_orange")
    zi = zc(az, 86)
    m.box([cx - 0.08, cy + 38.2 * MM - 0.02, zi - 0.08], [cx + 0.08, cy + 38.2 * MM + 0.03, zi + 0.08], "index_white", skip=("down",))
    # round hood
    hz = lambda d: zc(az, d)
    m.tube_z(cx, cy, 42.6 * MM, 3.2 * MM, hz(130), lambda a: hz(134), "hood_outer", "hood_inner", "hood_outer")
    m.tube_z(cx, cy, 43.4 * MM, 1.6 * MM, hz(133.5), lambda a: hz(172), "hood_outer", "hood_inner", "hood_outer")
    return m


def build_lens_wide():
    m = Model("lens_wide")
    cx, cy, az = LA
    lens_common(m)
    seg = lambda d0, d1, rmm, tex, **kw: m.cyl("z", cx, cy, rmm * MM, zc(az, d1), zc(az, d0), tex, **kw)
    seg(2.5, 8.0, 31.0, "lens_barrel", cap_hi="lens_barrel")
    scale = {135.0: ("scale_wide", [0, 0, 4, 16]), 112.5: ("scale_wide", [4, 0, 8, 16]),
             90.0: ("scale_wide", [8, 0, 12, 16]), 67.5: ("scale_wide", [12, 0, 16, 16])}
    seg(8.0, 12.0, 34.6, "lens_barrel", side_over=scale, cap_hi="lens_barrel")
    seg(12.0, 28.0, 35.0, "lens_rib_coarse", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(28.0, 34.0, 34.4, "lens_barrel")
    seg(34.0, 50.0, 35.0, "lens_rib_fine", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(50.0, 63.5, 35.0, "lens_barrel", cap_lo="wide_front")
    hz = lambda d: zc(az, d)
    m.tube_z(cx, cy, 37.6 * MM, 2.2 * MM, hz(52), lambda a: hz(64.5), "hood_outer", "hood_inner", "hood_outer")
    m.tube_z(cx, cy, 44.0 * MM, 8.6 * MM, hz(64), lambda a: hz(66), "hood_outer", "hood_inner", "hood_outer")
    petal = {0: 70, 22.5: 72, 45: 77.5, 67.5: 81.5, 90: 83}

    def pf(a):
        a = a % 180
        a = 180 - a if a > 90 else a
        return hz(petal[min(petal, key=lambda k: abs(k - a))])
    m.tube_z(cx, cy, 45.2 * MM, 1.6 * MM, hz(65.8), pf, "hood_outer", "hood_inner", "hood_outer")
    zi = zc(az, 6)
    m.box([cx - 0.08, cy + 31 * MM - 0.02, zi - 0.08], [cx + 0.08, cy + 31 * MM + 0.03, zi + 0.08], "index_white", skip=("down",))
    return m


def build_lens_macro():
    m = Model("lens_macro")
    cx, cy, az = LA
    lens_common(m)
    seg = lambda d0, d1, rmm, tex, **kw: m.cyl("z", cx, cy, rmm * MM, zc(az, d1), zc(az, d0), tex, **kw)
    seg(2.5, 10.0, 29.5, "macro_silver", cap_hi="macro_silver")
    seg(10.0, 34.0, 31.0, "macro_silver", cap_hi="macro_silver")
    seg(34.0, 48.0, 31.4, "lens_rib_fine", cap_hi="macro_silver", cap_lo="macro_silver", side_scale=(2.0, 1.0))
    seg(48.0, 55.5, 30.6, "macro_silver", cap_lo="macro_front")
    m.cyl("z", cx, cy, 31.2 * MM, zc(az, 20.6), zc(az, 20.0), "lens_barrel")
    zi = zc(az, 30)
    m.box([cx - 0.08, cy + 31 * MM - 0.02, zi - 0.08], [cx + 0.08, cy + 31 * MM + 0.03, zi + 0.08], "lens_barrel", skip=("down",))
    return m


# ----------------------------------------------------------------------------------------------
# flashes.  Local anchor = (8, 2, 8): bottom centre of the hot-shoe foot.
FA = (8.0, 2.0, 8.0)


def flash_foot(m):
    cx, y0, cz = FA
    m.box([cx - 1.2, y0, cz - 1.3], [cx + 1.2, y0 + 0.27, cz + 1.3], "flash_foot",
          over={"down": ("flash_foot", [0, 0, 16, 16])})
    m.box([cx - 1.0, y0 + 0.27, cz - 1.1], [cx + 1.0, y0 + 0.6, cz + 1.1], "metal_dark")
    m.cyl("y", cx, cz, 1.45, y0 + 0.6, y0 + 1.0, "knurl", cap_hi="dial_cap", cap_lo="dial_cap")


def build_flash_speedlite():
    m = Model("flash_speedlite")
    cx, y0, cz = FA
    flash_foot(m)
    W, D = 62 * MM / 2, 38 * MM / 2
    yb0, yb1 = y0 + 1.0, y0 + 1.0 + 66 * MM
    m.rbox([cx - W, yb0, cz - D], [cx + W, yb1, cz + D], 0.35, "flash_body", axis="y")
    m.box([cx - 1.3, yb1 - 2.1, cz - D - 0.02], [cx + 1.3, yb1 - 1.0, cz - D], "flash_sensor",
          faces=("north",), over={"north": ("flash_sensor", [0, 0, 16, 16])})
    m.box([cx - W + 0.5, yb0 + 0.55, cz + D], [cx + W - 0.5, yb1 - 0.55, cz + D + 0.06], "flash_body",
          over={"south": ("flash_panel", [0, 0, 16, 16])}, skip=("north",))
    # swivel neck
    m.box([cx - 2.4, yb1, cz - 1.6], [cx + 2.4, yb1 + 0.6, cz + 1.6], "metal_dark")
    m.cyl("y", cx, cz, 1.9, yb1 + 0.6, yb1 + 0.9, "flash_body", cap_hi="flash_body", cap_lo="flash_body")
    # head
    hy0, hy1 = yb1 + 0.9, yb1 + 0.9 + 38 * MM
    hz0, hz1 = cz - 3.9, cz + 2.9
    m.rbox([cx - W, hy0, hz0], [cx + W, hy1, hz1], 0.45, "flash_body", axis="x")
    m.box([cx - W + 0.55, hy0 + 0.5, hz0 - 0.04], [cx + W - 0.55, hy1 - 0.5, hz0], "flash_fresnel",
          faces=("north",), over={"north": ("flash_fresnel", [0, 0, 16, 16])})
    m.box([cx - W - 0.03, hy0 + 1.2, cz - 1.5], [cx - W, hy0 + 2.4, cz + 1.5], "metal_dark", faces=("west",))
    return m


def build_flash_mini():
    m = Model("flash_mini")
    cx, y0, cz = FA
    flash_foot(m)
    W = 56 * MM / 2
    yb0, yb1 = y0 + 1.0, y0 + 1.0 + 4.0
    m.rbox([cx - W, yb0, cz - 3.4], [cx + W, yb1, cz + 2.5], 0.4, "flash_body", axis="y")
    m.box([cx - W + 0.6, yb0 + 0.5, cz + 2.5], [cx + W - 0.6, yb1 - 0.5, cz + 2.55], "flash_body",
          over={"south": ("flash_mini_panel", [0, 0, 16, 16])}, skip=("north",))
    # bounce head tilted up 22.5 deg around its rear edge
    rot = {"origin": [cx, yb1, cz + 1.6], "axis": "x", "angle": 22.5}
    m.rbox([cx - W + 0.15, yb1, cz - 3.3], [cx + W - 0.15, yb1 + 3.1, cz + 1.6], 0.35, "flash_body", axis="x")
    for el in m.elements[-2:]:
        el["rotation"] = rot
    m.box([cx - W + 0.6, yb1 + 0.45, cz - 3.34], [cx + W - 0.6, yb1 + 2.65, cz - 3.3], "flash_fresnel",
          faces=("north",), over={"north": ("flash_fresnel", [0, 0, 16, 16])}, rot=rot)
    m.cyl("x", yb1 - 0.3, cz + 1.6, 0.45, cx - W - 0.05, cx + W + 0.05, "metal_dark", cap_lo="dial_cap", cap_hi="dial_cap", segs=8)
    return m


# ----------------------------------------------------------------------------------------------
# grips.  Shooting grip anchor = (8, 28, 8) top centre.  Cage is authored in body space.
GA = (8.0, 28.0, 8.0)


def build_grip_shooting():
    m = Model("grip_shooting")
    cx, ty, cz = GA
    m.cyl("y", cx, cz, 2.6, ty - 0.4, ty, "rubber", cap_hi="rubber_pad", cap_lo="rubber")
    m.box([cx - 1.6, ty - 2.2, cz - 1.6], [cx + 1.6, ty - 0.4, cz + 1.6], "metal_dark")
    m.cyl("x", ty - 1.3, cz, 0.9, cx + 1.6, cx + 2.5, "knurl", cap_hi="dial_cap")
    m.box([cx - 2.2, ty - 3.4, cz - 1.9], [cx + 2.2, ty - 2.2, cz + 1.9], "grip_body")
    m.rbox([cx - 3.3, ty - 7.6, cz - 2.8], [cx + 3.3, ty - 3.4, cz + 2.8], 0.6, "grip_body", axis="y")
    m.box([cx - 2.6, ty - 7.1, cz + 2.8], [cx + 2.6, ty - 3.9, cz + 2.86], "grip_panel",
          faces=("south",), over={"south": ("grip_panel", [0, 0, 16, 16])})
    m.rbox([cx - 3.0, ty - 16.0, cz - 2.6], [cx + 3.0, ty - 7.6, cz + 2.6], 0.75, "grip_body", axis="y")
    m.rbox([cx - 3.25, ty - 22.8, cz - 2.78], [cx + 3.25, ty - 16.0, cz + 2.78], 0.8, "grip_body", axis="y")
    m.rbox([cx - 3.0, ty - 23.1, cz - 2.55], [cx + 3.0, ty - 22.8, cz + 2.55], 0.6, "rubber", axis="y")
    for k in range(3):   # finger ridges on the front
        y = ty - 9.2 - k * 2.1
        m.box([cx - 2.3, y - 0.35, cz - 2.72], [cx + 2.3, y + 0.35, cz - 2.6], "rubber", skip=("south",))
    m.box([cx + 3.25, ty - 22.4, cz - 0.4], [cx + 3.7, ty - 21.2, cz + 0.4], "metal_dark")
    return m


CAGE_ANCHOR = (7.2, 4.0, 8.0)


def build_grip_cage():
    m = Model("grip_cage")
    m.box([-0.45, 3.0, 5.2], [16.45, 4.0, 10.7], "cage",
          over={"east": ("cage_rail", [0, 0, 16, 2]), "west": ("cage_rail", [0, 0, 16, 2])})
    m.box([12.0, 3.0, 3.1], [15.8, 4.0, 5.2], "cage", skip=("south",))
    m.box([-1.35, 3.0, 5.6], [-0.45, 8.2, 10.3], "cage")
    m.box([-1.35, 10.6, 5.6], [-0.45, 12.0, 10.3], "cage")
    m.box([-1.35, 8.2, 5.6], [-0.45, 10.6, 6.6], "cage")
    m.box([-1.35, 8.2, 9.6], [-0.45, 10.6, 10.3], "cage")
    m.box([-1.35, 12.0, 6.2], [-0.45, 12.7, 9.8], "cage")
    m.box([-1.35, 12.7, 6.2], [4.6, 13.55, 9.8], "cage", over={"up": ("cage_rail", [0, 0, 16, 8], 90)})
    m.box([1.0, 13.55, 6.7], [3.2, 13.75, 9.3], "metal_dark")
    m.cyl("y", 7.2, 8.0, 0.95, 2.45, 3.0, "knurl", cap_lo="dial_cap")
    return m


# ----------------------------------------------------------------------------------------------
# finders.  Eyecup anchor = (8,8,8) at rear face of the built-in eyepiece; loupe anchor = LCD centre.
def build_finder_eyecup():
    m = Model("finder_eyecup")
    cx, cy, z0 = 7.4, 8.0, 8.0
    d = 2.6
    m.box([cx - 2.8, cy + 1.3, z0], [cx + 3.0, cy + 2.5, z0 + d], "rubber")
    m.box([cx - 2.8, cy - 2.4, z0], [cx + 3.0, cy - 1.3, z0 + d], "rubber")
    m.box([cx - 3.4, cy - 1.8, z0], [cx - 2.0, cy + 1.9, z0 + d], "rubber")
    m.box([cx + 2.0, cy - 1.8, z0], [cx + 3.5, cy + 1.9, z0 + d], "rubber")
    for sx in (-1, 1):   # rounded corners
        for sy in (-1, 1):
            x0 = cx + (2.8 if sx > 0 else -3.15); y0c = cy + (1.75 if sy > 0 else -2.15)
            m.box([x0 - 0.05, y0c - 0.2, z0 + 0.003], [x0 + 0.4, y0c + 0.6, z0 + d - 0.003], "rubber")
    # soft rear lip: thin rings slightly larger than the cup
    m.box([cx - 3.0, cy + 2.5, z0 + d - 0.4], [cx + 3.2, cy + 2.7, z0 + d], "rubber")
    m.box([cx - 3.0, cy - 2.6, z0 + d - 0.4], [cx + 3.2, cy - 2.4, z0 + d], "rubber")
    m.box([cx - 3.6, cy - 1.9, z0 + d - 0.4], [cx - 3.4, cy + 2.0, z0 + d], "rubber")
    m.box([cx + 3.5, cy - 1.9, z0 + d - 0.4], [cx + 3.7, cy + 2.0, z0 + d], "rubber")
    m.box([cx - 2.0, cy - 1.3, z0 + 0.02], [cx + 2.0, cy + 1.3, z0 + 0.1], "evf_glass",
          faces=("south",), over={"south": ("evf_glass", [0, 0, 16, 16])})
    return m


def build_finder_loupe():
    m = Model("finder_loupe")
    cx, cy, z0 = 8.0, 8.0, 8.0
    m.box([cx - 5.15, cy - 3.35, z0], [cx + 5.15, cy + 3.35, z0 + 0.4], "metal_dark")
    m.rbox([cx - 4.8, cy - 3.0, z0 + 0.4], [cx + 4.8, cy + 3.0, z0 + 2.6], 0.4, "loupe_body", axis="z")
    m.rbox([cx - 3.6, cy - 2.4, z0 + 2.6], [cx + 3.6, cy + 2.4, z0 + 3.8], 0.5, "loupe_body", axis="z")
    m.cyl("z", cx, cy, 2.0, z0 + 3.8, z0 + 5.4, "loupe_body", cap_hi="loupe_glass")
    m.cyl("z", cx, cy, 2.18, z0 + 4.2, z0 + 4.9, "knurl")
    m.tube_z(cx, cy, 2.45, 0.42, z0 + 6.6, lambda a: z0 + 5.3, "rubber", "rubber", "rubber")
    m.box([cx + 4.8, cy - 0.5, z0 + 1.0], [cx + 4.86, cy + 0.5, z0 + 2.0], "accent_orange", faces=("east",))
    return m


# ----------------------------------------------------------------------------------------------
# display transforms
def rot_xyz(deg):
    x, y, z = [math.radians(v) for v in deg]
    rx = np.array([[1, 0, 0], [0, math.cos(x), -math.sin(x)], [0, math.sin(x), math.cos(x)]])
    ry = np.array([[math.cos(y), 0, math.sin(y)], [0, 1, 0], [-math.sin(y), 0, math.cos(y)]])
    rz = np.array([[math.cos(z), -math.sin(z), 0], [math.sin(z), math.cos(z), 0], [0, 0, 1]])
    return rx @ ry @ rz


def centred(rotation, scale, centre, extra=(0, 0, 0)):
    """translation (in 1/16 block) that puts model point `centre` at the origin after rotate+scale."""
    c = (np.array(centre) - 8.0)
    t = -(rot_xyz(rotation) @ (c * scale)) + np.array(extra)
    t = np.clip(t, -80, 80)
    return [round(float(v), 3) for v in t]


def disp(rotation, scale, centre, extra=(0, 0, 0)):
    return {"rotation": rotation, "translation": centred(rotation, scale, centre, extra), "scale": [scale] * 3}


def part_display(m, gui_rot=(25, 150, 0), size=13.0):
    lo, hi = m.bounds()
    c = (lo + hi) / 2
    ext = float(np.max(hi - lo))
    s = round(min(1.0, size / ext), 3)
    return {
        "gui": disp(list(gui_rot), s, c),
        "ground": disp([0, 0, 0], round(s * 0.5, 3), c, (0, 2, 0)),
        "fixed": disp([0, 180, 0], round(s * 0.9, 3), c),
        "thirdperson_righthand": disp([75, 45, 0], round(s * 0.45, 3), c, (0, 2.5, 0)),
        "firstperson_righthand": disp([0, 45, 0], round(s * 0.5, 3), c, (0, 1, 0)),
        "firstperson_lefthand": disp([0, -45, 0], round(s * 0.5, 3), c, (0, 1, 0)),
        "head": disp([0, 180, 0], round(s * 0.8, 3), c, (0, 6, 0)),
    }


BODY_CENTRE = (8.0, 8.4, 7.2)


def camera_display():
    c = BODY_CENTRE
    return {
        "gui": disp([24, 152, 0], 0.62, c, (0.6, 0, 0)),
        "ground": disp([0, 0, 0], 0.32, c, (0, 2, 0)),
        "fixed": disp([0, 180, 0], 0.62, c),
        "head": disp([0, 180, 0], 0.7, c, (0, 5, 0)),
        # 애니메이션이 꺼졌을 때의 기본값 (tools/gen_poses.py --fallback 로 계산: 그립이 주먹에, 렌즈는 앞).
        # 평소엔 CameraPoseAnimation 이 rightItem 으로 카메라를 양손 자세에 맞춰 옮깁니다.
        "thirdperson_righthand": {"rotation": [82.0, 0.0, 0.0], "translation": [-2.688, -3.254, 1.431], "scale": [0.42] * 3},
        "firstperson_righthand": disp([0, -6, 0], 0.34, c, (-3.4, 2.4, -1.6)),
        "firstperson_lefthand": disp([0, -6, 0], 0.34, c, (-3.4, 2.4, -1.6)),
    }


# ----------------------------------------------------------------------------------------------
# tiny software renderer for previews
def element_faces(el):
    f, t = np.array(el["from"], float), np.array(el["to"], float)
    x0, y0, z0 = f; x1, y1, z1 = t
    corners = {   # TL, TR, BR, BL as seen from outside, matching MC uv orientation
        "north": [(x1, y1, z0), (x0, y1, z0), (x0, y0, z0), (x1, y0, z0)],
        "south": [(x0, y1, z1), (x1, y1, z1), (x1, y0, z1), (x0, y0, z1)],
        "east": [(x1, y1, z1), (x1, y1, z0), (x1, y0, z0), (x1, y0, z1)],
        "west": [(x0, y1, z0), (x0, y1, z1), (x0, y0, z1), (x0, y0, z0)],
        "up": [(x0, y1, z0), (x1, y1, z0), (x1, y1, z1), (x0, y1, z1)],
        "down": [(x0, y0, z1), (x1, y0, z1), (x1, y0, z0), (x0, y0, z0)],
    }
    R = None
    if "rotation" in el:
        r = el["rotation"]; a = math.radians(r["angle"]); o = np.array(r["origin"], float)
        c, s = math.cos(a), math.sin(a)
        if r["axis"] == "x":
            R = np.array([[1, 0, 0], [0, c, -s], [0, s, c]])
        elif r["axis"] == "y":
            R = np.array([[c, 0, s], [0, 1, 0], [-s, 0, c]])
        else:
            R = np.array([[c, -s, 0], [s, c, 0], [0, 0, 1]])
    out = []
    for name, face in el["faces"].items():
        pts = np.array(corners[name], float)
        if R is not None:
            pts = (pts - o) @ R.T + o
        out.append((name, pts, face))
    return out


def render(models, rotation, size=512, scale=None, centre=(8, 8, 8), bg=(238, 238, 236, 255)):
    """models: list of (Model, offset(dx,dy,dz)).  Orthographic, like the GUI."""
    Rv = rot_xyz(rotation)
    tris = []
    for item in models:
        m, off = item[0], item[1]
        piv, sc = (np.array(item[2]), item[3]) if len(item) > 2 else (np.zeros(3), 1.0)
        for el in m.elements:
            for name, pts, face in element_faces(el):
                key = m.textures[face["texture"][1:]].split("/")[-1]
                tex = TEXTURES[key]
                q = piv + sc * (pts + np.array(off) - piv)
                p = (q - np.array(centre)) @ Rv.T
                tris.append((p, face, tex))
    allp = np.concatenate([t[0] for t in tris])
    if scale is None:
        ext = max(np.ptp(allp[:, 0]), np.ptp(allp[:, 1]))
        scale = size * 0.86 / ext
        mid = (allp.min(0) + allp.max(0)) / 2
    else:
        mid = np.zeros(3)
    img = np.zeros((size, size, 3), np.float32); img[:] = bg[:3]
    zbuf = np.full((size, size), -1e9, np.float32)
    L = np.array([-0.35, 0.8, 0.55]); L /= np.linalg.norm(L)
    for p, face, tex in tris:
        s = (p - mid) * scale
        sx = s[:, 0] + size / 2; sy = -s[:, 1] + size / 2; sz = s[:, 2]
        n = np.cross(p[3] - p[0], p[1] - p[0])
        nl = np.linalg.norm(n)
        if nl < 1e-9:
            continue
        n /= nl
        if n[2] <= 0:      # back-face culled (viewer at +z)
            continue
        shade = 0.42 + 0.58 * max(0.0, float(n @ L)) + 0.12 * max(0.0, n[2])
        uv = face["uv"]; tw, th = tex.size
        u0, v0, u1, v1 = [c / 16.0 for c in uv]
        quv = [(u0, v0), (u1, v0), (u1, v1), (u0, v1)]
        rot = face.get("rotation", 0) // 90
        quv = quv[-rot:] + quv[:-rot] if rot else quv
        tarr = np.asarray(tex, np.float32)
        for tri in ((0, 1, 2), (0, 2, 3)):
            ax, ay = sx[list(tri)], sy[list(tri)]
            xmin, xmax = int(max(0, math.floor(ax.min()))), int(min(size - 1, math.ceil(ax.max())))
            ymin, ymax = int(max(0, math.floor(ay.min()))), int(min(size - 1, math.ceil(ay.max())))
            if xmin > xmax or ymin > ymax:
                continue
            yy, xx = np.mgrid[ymin:ymax + 1, xmin:xmax + 1].astype(np.float32) + 0.5
            (x0, x1, x2), (y0, y1, y2) = ax, ay
            den = (y1 - y2) * (x0 - x2) + (x2 - x1) * (y0 - y2)
            if abs(den) < 1e-9:
                continue
            w0 = ((y1 - y2) * (xx - x2) + (x2 - x1) * (yy - y2)) / den
            w1 = ((y2 - y0) * (xx - x2) + (x0 - x2) * (yy - y2)) / den
            w2 = 1 - w0 - w1
            inside = (w0 >= -1e-4) & (w1 >= -1e-4) & (w2 >= -1e-4)
            if not inside.any():
                continue
            zz = w0 * sz[tri[0]] + w1 * sz[tri[1]] + w2 * sz[tri[2]]
            uu = w0 * quv[tri[0]][0] + w1 * quv[tri[1]][0] + w2 * quv[tri[2]][0]
            vv = w0 * quv[tri[0]][1] + w1 * quv[tri[1]][1] + w2 * quv[tri[2]][1]
            ti = np.clip((uu * tw).astype(int), 0, tw - 1); tj = np.clip((vv * th).astype(int), 0, th - 1)
            col = tarr[tj, ti]
            sub = zbuf[ymin:ymax + 1, xmin:xmax + 1]
            m = inside & (zz > sub) & (col[..., 3] > 127)
            sub[m] = zz[m]
            img[ymin:ymax + 1, xmin:xmax + 1][m] = col[..., :3][m] * shade
    return Image.fromarray(np.clip(img, 0, 255).astype(np.uint8))


# ----------------------------------------------------------------------------------------------
SOCKETS = {   # body-space socket anchors (must match AttachmentSlot.java)
    "lens": (MOUNT_C[0], MOUNT_C[1], MOUNT_Z - 0.02),
    "flash": (7.2, 12.75, 8.0),
    "grip": (7.2, 4.0, 8.0),
    "viewfinder": (2.25, 11.56, 11.27),
    "viewfinder_loupe": (5.8, 7.45, 10.74),
}


def offset(socket, anchor):
    return tuple(np.array(SOCKETS[socket]) - np.array(anchor))


def main():
    make_textures()
    body = build_body()
    parts = {
        "lens_sigma_18_50": (build_lens_std(), "lens", LA, "lens"),
        "lens_telephoto": (build_lens_tele(), "lens", LA, "lens"),
        "lens_wide": (build_lens_wide(), "lens", LA, "lens"),
        "lens_macro": (build_lens_macro(), "lens", LA, "lens"),
        "flash_speedlite": (build_flash_speedlite(), "flash", FA, "flash"),
        "flash_mini": (build_flash_mini(), "flash", FA, "flash"),
        "grip_shooting": (build_grip_shooting(), "grip", GA, "grip"),
        "grip_cage": (build_grip_cage(), "grip", CAGE_ANCHOR, "grip"),
        "finder_eyecup": (build_finder_eyecup(), "viewfinder", (8.0, 8.0, 8.0), "viewfinder"),
        "finder_loupe": (build_finder_loupe(), "viewfinder", (8.0, 8.0, 8.0), "viewfinder_loupe"),
    }
    body.save("rig/camera_body_base", particle=f"{NS}:item/rig/body_matte")
    for name, (m, slot, anchor, sock) in parts.items():
        m.save("rig/" + name)
        gui_rot = {"lens": (25, 155, 0), "viewfinder": (25, 35, 0)}.get(slot, (25, 215, 0))
        item = {"parent": f"{NS}:item/rig/{name}", "display": part_display(m, gui_rot=gui_rot)}
        with open(os.path.join(MODEL_DIR, name + ".json"), "w") as f:
            json.dump(item, f, indent=2)
    cam = {"parent": "builtin/entity", "gui_light": "side",
           "textures": {"particle": f"{NS}:item/rig/body_matte"}, "display": camera_display()}
    with open(os.path.join(MODEL_DIR, "camera_body.json"), "w") as f:
        json.dump(cam, f, indent=2)

    # particle texture: focus bracket "[ + ]"
    a = np.zeros((32, 32, 4), np.float32)
    w = (255, 255, 255, 255)
    for (x0, y0, dx, dy) in ((2, 2, 1, 1), (29, 2, -1, 1), (2, 29, 1, -1), (29, 29, -1, -1)):
        for i in range(8):
            for t in range(2):
                a[y0 + t * dy, x0 + i * dx] = w; a[y0 + i * dy, x0 + t * dx] = w
    a[15:17, 11:21] = w; a[11:21, 15:17] = w
    pdir = os.path.join(ASSETS, "textures/particle"); os.makedirs(pdir, exist_ok=True)
    Image.fromarray(finish(a), "RGBA").save(os.path.join(pdir, "focus_bracket.png"))
    with open(os.path.join(ASSETS, "particles/focus_bracket.json") if os.path.isdir(os.path.join(ASSETS, "particles"))
              else (os.makedirs(os.path.join(ASSETS, "particles")) or os.path.join(ASSETS, "particles/focus_bracket.json")), "w") as f:
        json.dump({"textures": [f"{NS}:focus_bracket"]}, f, indent=2)

    print("elements:", "body", len(body.elements), {k: len(v[0].elements) for k, v in parts.items()})

    if "--preview" in sys.argv or "--icon" in sys.argv:
        out = os.path.join(ROOT, "build/preview"); os.makedirs(out, exist_ok=True)
        full = [(body, (0, 0, 0)), (parts["lens_sigma_18_50"][0], offset("lens", LA))]
        icon = render(full, [24, 152, 0], size=128)
        icon.save(os.path.join(ASSETS, "icon.png"))
        if "--preview" in sys.argv:
            render([(body, (0, 0, 0))], [20, 150, 0]).save(os.path.join(out, "body_front.png"))
            render([(body, (0, 0, 0))], [20, -30, 0]).save(os.path.join(out, "body_back.png"))
            render(full, [24, 152, 0]).save(os.path.join(out, "rig_std.png"))
            render(full, [10, 90, 0]).save(os.path.join(out, "rig_side.png"))
            loaded = [(body, (0, 0, 0)), (parts["lens_telephoto"][0], offset("lens", LA)),
                      (parts["flash_speedlite"][0], offset("flash", FA)),
                      (parts["grip_shooting"][0], offset("grip", GA)),
                      (parts["finder_loupe"][0], offset("viewfinder_loupe", (8, 8, 8)))]
            render(loaded, [18, 140, 0]).save(os.path.join(out, "rig_full_front.png"))
            render(loaded, [18, -40, 0]).save(os.path.join(out, "rig_full_back.png"))
            alt = [(body, (0, 0, 0)), (parts["lens_wide"][0], offset("lens", LA)),
                   (parts["flash_mini"][0], offset("flash", FA)),
                   (parts["grip_cage"][0], offset("grip", CAGE_ANCHOR)),
                   (parts["finder_eyecup"][0], offset("viewfinder", (8, 8, 8)))]
            render(alt, [22, 145, 0]).save(os.path.join(out, "rig_alt_front.png"))
            render(alt, [22, -35, 0]).save(os.path.join(out, "rig_alt_back.png"))
            render([(body, (0, 0, 0)), (parts["lens_macro"][0], offset("lens", LA))], [24, 152, 0]).save(
                os.path.join(out, "rig_macro.png"))
            for name, (m, *_r) in parts.items():
                render([(m, (0, 0, 0))], [25, 155, 0] if "lens" in name else [25, 215, 0], size=256).save(
                    os.path.join(out, "part_" + name + ".png"))


if __name__ == "__main__":
    main()


# ----------------------------------------------------------------------------------------------
# Create 가공 재료 스프라이트 (16x16, 평면 아이템)
MAT_DIR = os.path.join(ASSETS, "textures/item")


def _sprite():
    return np.zeros((16, 16, 4), np.float32)


def _px(a, x, y, rgb, alpha=255):
    if 0 <= x < 16 and 0 <= y < 16:
        a[y, x, :3] = rgb
        a[y, x, 3] = alpha


def _disc(a, cx, cy, r, fn):
    for y in range(16):
        for x in range(16):
            d = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
            if d <= r:
                c = fn(x, y, d / r)
                if c is not None:
                    _px(a, x, y, c[:3], c[3] if len(c) > 3 else 255)


def _outline(a, rgb):
    """1px 어두운 외곽선 (바닐라 아이템 느낌)."""
    m = a[..., 3] > 0
    out = a.copy()
    for y in range(16):
        for x in range(16):
            if m[y, x]:
                continue
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                xx, yy = x + dx, y + dy
                if 0 <= xx < 16 and 0 <= yy < 16 and m[yy, xx]:
                    out[y, x, :3] = rgb
                    out[y, x, 3] = 255
                    break
    return out


def save_sprite(name, a):
    os.makedirs(MAT_DIR, exist_ok=True)
    Image.fromarray(finish(a), "RGBA").save(os.path.join(MAT_DIR, name + ".png"))
    with open(os.path.join(MODEL_DIR, name + ".json"), "w") as f:
        json.dump({"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/{name}"}}, f, indent=2)


def make_material_sprites():
    # 광학 유리 원판: 두꺼운 반투명 청록 원판, 연마 전이라 서리 낀 표면
    a = _sprite()
    rng = rnd(101)
    _disc(a, 8, 8.5, 6.6, lambda x, y, r: (
        [150 + rng.integers(-10, 10), 205 + rng.integers(-10, 8), 205 + rng.integers(-8, 10), 235] if r < 0.8
        else [110, 165, 170, 245]))
    for x in range(3, 13):            # 두께(아래 옆면)
        _px(a, x, 15, (80, 125, 130))
    a = _outline(a, (40, 66, 72))
    save_sprite("optical_glass_blank", a)

    # 렌즈 엘리먼트: 양볼록 렌즈, 코팅 반사(보라/초록) + 하이라이트
    a = _sprite()

    def lens(x, y, r):
        base = np.array([196, 226, 236]) * (1 - 0.25 * r)
        if 0.55 < r < 0.72 and x < 8:
            base = np.array([170, 120, 220])
        if 0.55 < r < 0.72 and x >= 8 and y >= 8:
            base = np.array([110, 210, 150])
        if r > 0.86:
            base = np.array([150, 170, 182])
        return list(base) + [235]
    _disc(a, 8, 8, 6.9, lens)
    for (x, y) in ((5, 4), (6, 4), (4, 5), (4, 6), (5, 5)):
        _px(a, x, y, (250, 252, 255))
    a = _outline(a, (52, 64, 76))
    save_sprite("lens_element", a)

    # 조리개 날: 둥근 띠 모양 금속 날(초승달) + 양 끝 피벗 핀 / 구동 핀
    a = _sprite()
    for y in range(16):
        for x in range(16):
            d1 = math.hypot(x + 0.5 - 8.0, y + 0.5 - 15.0)
            d2 = math.hypot(x + 0.5 - 8.0, y + 0.5 - 19.0)
            if d1 < 12.0 and d2 > 11.2 and y < 14:
                edge = d1 > 11.0
                shade = 74 + int(26 * (x / 15))
                _px(a, x, y, (170, 174, 182) if edge else (shade, shade + 3, shade + 9))
    for (x, y, c) in ((2, 9, (196, 156, 72)), (13, 9, (20, 20, 22)), (8, 4, (120, 124, 132))):
        if a[y, x, 3] > 0:
            _px(a, x, y, c)
    a = _outline(a, (24, 25, 28))
    save_sprite("aperture_blade", a)

    # 헬리코이드: 비스듬히 본 황동 통 (위 입구 타원 + 대각 나사산)
    a = _sprite()
    for y in range(4, 14):
        for x in range(3, 13):
            ex = (x + 0.5 - 8) / 5.0
            if abs(ex) > 1:
                continue
            thread = (x + 2 * y) % 4
            c = (222, 180, 92) if thread == 0 else (182, 138, 62) if thread in (1, 3) else (138, 98, 42)
            if x in (3, 12):
                c = (120, 86, 36)
            _px(a, x, y, c)
    for y in range(1, 8):
        for x in range(3, 13):
            e = ((x + 0.5 - 8) / 5.0) ** 2 + ((y + 0.5 - 4.2) / 2.6) ** 2
            if e <= 1.0:
                inner = ((x + 0.5 - 8) / 3.4) ** 2 + ((y + 0.5 - 4.4) / 1.5) ** 2
                _px(a, x, y, (34, 26, 16) if inner <= 1.0 else (236, 204, 128))
    a = _outline(a, (64, 44, 18))
    save_sprite("lens_helicoid", a)

    # 셔터 유닛: 황동 프레임 + 검은 막(슬랫) + 작은 톱니
    def shutter(done):
        a = _sprite()
        for y in range(2, 14):
            for x in range(2, 14):
                if x in (2, 13) or y in (2, 13):
                    _px(a, x, y, (206, 162, 76) if (x + y) % 2 else (176, 134, 60))
                else:
                    slat = (y - 3) // 2
                    if done or slat < 2:
                        _px(a, x, y, (30, 30, 33) if y % 2 else (52, 53, 58))
                    else:
                        _px(a, x, y, (120, 92, 46))
        for (x, y) in ((12, 1), (13, 1), (14, 1), (14, 2), (14, 3), (12, 3), (13, 3)):
            _px(a, x, y, (150, 154, 160))
        _px(a, 13, 2, (60, 62, 66))
        return _outline(a, (60, 42, 16))
    save_sprite("shutter_unit", shutter(True))
    save_sprite("incomplete_shutter_unit", shutter(False))

    # 이미지 센서: 세라믹 패키지 + 무지갯빛 다이 + 금 핀
    def sensor(done):
        a = _sprite()
        body = (48, 46, 52) if done else (214, 150, 170)
        for y in range(3, 13):
            for x in range(2, 14):
                _px(a, x, y, body)
        for y in range(5, 11):
            for x in range(4, 12):
                if done:
                    t = (x - 4) / 7 + (y - 5) / 5
                    _px(a, x, y, (int(90 + 70 * math.sin(t * 2.2) ** 2), int(60 + 120 * math.sin(t * 1.7 + 1.2) ** 2),
                                  int(140 + 90 * math.sin(t * 1.3 + 0.4) ** 2)))
                elif (x + y) % 3 == 0:
                    _px(a, x, y, (200, 170, 90))
        for x in range(3, 13, 2):
            _px(a, x, 2, (214, 176, 80)); _px(a, x, 13, (214, 176, 80))
        return _outline(a, (26, 24, 28) if done else (110, 60, 80))
    save_sprite("image_sensor", sensor(True))
    save_sprite("incomplete_image_sensor", sensor(False))


if __name__ == "__main__" and "--materials" in sys.argv:
    make_material_sprites()


# ----------------------------------------------------------------------------------------------
# 광학 작업대 블록 (앞 = north, 서랍이 설치한 사람 쪽)
BLOCK_TEX_DIR = os.path.join(ASSETS, "textures/block")


def save_block_tex(name, a):
    img = Image.fromarray(finish(a), "RGBA")
    TEXTURES[name] = img
    os.makedirs(BLOCK_TEX_DIR, exist_ok=True)
    img.save(os.path.join(BLOCK_TEX_DIR, name + ".png"))


def make_workbench_textures():
    a = solid(16, 16, (58, 62, 68), noise=2.5, seed=201)          # 강철 캐비닛 옆면
    a[0, :, :3] += 16; a[-1, :, :3] -= 12; a[:, 0, :3] += 8; a[:, -1, :3] -= 8
    save_block_tex("wb_side", a)
    a = solid(16, 16, (58, 62, 68), noise=2.0, seed=202)          # 앞면: 서랍 3단 + 손잡이
    for y0 in (1, 6, 11):
        a[y0, 1:15, :3] = 30; a[y0 + 4, 1:15, :3] = 30; a[y0:y0 + 5, 1, :3] = 30; a[y0:y0 + 5, 14, :3] = 30
        a[y0 + 1, 2:14, :3] += 12
        a[y0 + 2, 6:10, :3] = (176, 180, 186)
        a[y0 + 3, 6:10, :3] = (120, 124, 130)
    a[1:4, 11:13, :3] = (232, 120, 32)                             # 주황 라벨
    save_block_tex("wb_front", a)
    a = solid(16, 16, (44, 47, 52), noise=2.0, seed=203)          # 상판
    a[0, :, :3] += 20; a[:, 0, :3] += 12
    save_block_tex("wb_top", a)
    a = solid(16, 16, (46, 92, 70), noise=1.5, seed=204)          # 커팅 매트 (격자)
    for i in range(0, 16, 4):
        a[i, :, :3] = (88, 140, 112); a[:, i, :3] = (88, 140, 112)
    a[8, :, :3] = (150, 196, 170); a[:, 8, :3] = (150, 196, 170)
    save_block_tex("wb_mat", a)
    a = solid(16, 16, (132, 98, 62), noise=3.0, seed=205)         # 타공판
    for y in range(2, 16, 3):
        for x in range(2, 16, 3):
            a[y, x, :3] = (52, 36, 22)
    save_block_tex("wb_pegboard", a)
    a = solid(16, 16, (250, 236, 196))                             # 스탠드 불빛
    yy, xx = np.mgrid[0:16, 0:16]
    a[..., :3] -= (np.hypot(xx - 7.5, yy - 7.5)[..., None] * 3.0)
    save_block_tex("wb_lamp", a)
    save_block_tex("wb_red", solid(16, 16, (178, 38, 40), noise=4, seed=206))
    save_block_tex("wb_yellow", solid(16, 16, (220, 176, 52), noise=4, seed=207))


def build_workbench():
    m = Model("optics_workbench")
    S = "wb_side"
    m.box([0.5, 0.0, 1.0], [15.5, 11.0, 15.5], S, over={"north": ("wb_front", [0, 0, 16, 16]),
                                                      "down": ("wb_top", [0, 0, 16, 16])})
    m.box([0.0, 11.0, 0.0], [16.0, 12.5, 16.0], "wb_top", over={"up": ("wb_top", [0, 0, 16, 16])})
    m.box([1.0, 12.5, 1.0], [11.0, 12.6, 9.5], "wb_mat", faces=("up", "north", "east", "west", "south"),
          over={"up": ("wb_mat", [0, 0, 16, 16])})
    # 뒤 타공판 + 공구
    m.box([0.5, 12.5, 14.5], [15.5, 16.0, 15.5], "wb_pegboard", over={"north": ("wb_pegboard", [0, 0, 16, 7])})
    for x, tex, h in ((2.2, "wb_red", 2.2), (3.6, "wb_yellow", 1.8), (5.0, "wb_red", 2.6)):
        m.box([x, 15.2 - h, 14.0], [x + 0.6, 15.2, 14.5], tex)                       # 드라이버 손잡이
        m.box([x + 0.2, 13.2 - h + 0.6, 14.1], [x + 0.4, 15.2 - h, 14.3], "metal_silver")  # 날
    m.cyl("z", 9.0, 14.3, 1.1, 14.0, 14.5, "metal_dark", cap_lo="lens_rear", segs=8)    # 걸어 둔 렌즈 캡
    # 스탠드 조명 (오른쪽 뒤)
    m.cyl("y", 13.6, 12.0, 1.2, 12.5, 12.95, "metal_dark", cap_hi="dial_cap")
    m.box([13.3, 12.95, 11.7], [13.9, 15.6, 12.3], "metal_dark")
    m.box([10.4, 15.1, 11.7], [13.9, 15.7, 12.3], "metal_dark")
    m.box([9.2, 14.3, 10.8], [11.4, 15.4, 13.2], "lens_barrel", over={"down": ("wb_lamp", [0, 0, 16, 16])})
    # 매트 위: 렌즈 하나 + 조리개 날 + 미니 정밀 드라이버
    m.cyl("z", 4.4, 13.65, 1.05, 3.4, 5.6, "lens_rib_coarse", cap_lo="lens_front", cap_hi="lens_rear")
    m.box([6.6, 12.6, 6.2], [9.2, 12.8, 6.7], "metal_silver")
    m.box([7.2, 12.6, 3.2], [9.8, 12.85, 3.55], "wb_yellow")
    m.box([9.8, 12.65, 3.3], [10.9, 12.8, 3.45], "metal_silver")
    return m


def save_workbench():
    make_workbench_textures()
    m = build_workbench()
    bdir = os.path.join(ASSETS, "models/block")
    os.makedirs(bdir, exist_ok=True)
    d = m.json(particle=f"{NS}:block/wb_side")
    d["display"] = {
        "gui": {"rotation": [30, 225, 0], "translation": [0, 0, 0], "scale": [0.625] * 3},
        "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.25] * 3},
        "fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [0.5] * 3},
        "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [0.375] * 3},
        "firstperson_righthand": {"rotation": [0, 45, 0], "translation": [0, 0, 0], "scale": [0.4] * 3},
        "firstperson_lefthand": {"rotation": [0, 225, 0], "translation": [0, 0, 0], "scale": [0.4] * 3},
    }
    with open(os.path.join(bdir, "optics_workbench.json"), "w") as f:
        json.dump(d, f, indent=1)
    with open(os.path.join(MODEL_DIR, "optics_workbench.json"), "w") as f:
        json.dump({"parent": f"{NS}:block/optics_workbench"}, f, indent=2)
    bs = os.path.join(ASSETS, "blockstates"); os.makedirs(bs, exist_ok=True)
    with open(os.path.join(bs, "optics_workbench.json"), "w") as f:
        json.dump({"variants": {f"facing={k}": ({"model": f"{NS}:block/optics_workbench", "y": v} if v else
                                              {"model": f"{NS}:block/optics_workbench"})
                                for k, v in (("north", 0), ("east", 90), ("south", 180), ("west", 270))}}, f, indent=2)
    return m


if __name__ == "__main__" and "--workbench" in sys.argv:
    make_textures()
    wb = save_workbench()
    out = os.path.join(ROOT, "build/preview"); os.makedirs(out, exist_ok=True)
    render([(wb, (0, 0, 0))], [25, 200, 0], size=360).save(os.path.join(out, "workbench.png"))
    render([(wb, (0, 0, 0))], [35, 135, 0], size=360).save(os.path.join(out, "workbench2.png"))


# ==============================================================================================
# 1.4.0 추가 부착물 (렌즈 4 · 플래시 2 · 그립 2 · 파인더 2 · 필터 4)
def glass(r, core, rings, rim_r):
    g = np.clip(1 - r / rim_r, 0, 1)
    out = [np.full_like(r, core[i]) + g * 8 for i in range(3)]
    for rr, w, col in rings:
        mm = np.exp(-((r - rr) / w) ** 2)
        for i in range(3):
            out[i] = out[i] + mm * col[i]
    return out


def make_extra_textures():
    a = solid(32, 32, (226, 222, 210), noise=2.0, seed=301)      # 흰색 망원 (G 렌즈 계열 크림 화이트)
    save_tex("lens_white", a)
    a = solid(32, 32, (226, 222, 210))
    for x in range(32):
        a[:, x, :3] += [6, 2, -6, -10][x % 4]
    save_tex("lens_white_rib", a)
    radial_tex("fisheye_front", 64, lambda r, th: glass(r, (8, 12, 22), [(0.78, 0.05, (60, 40, 90)), (0.55, 0.07, (30, 80, 60)),
                                                                        (0.3, 0.06, (70, 60, 110)), (0.1, 0.05, (90, 100, 120))], 1.0)
               + [np.full_like(r, 255)])
    a = solid(32, 32, (24, 24, 26), noise=1.0, seed=302)          # LED 패널: 6x6 LED + 확산판 테두리
    for y in range(3, 29, 4):
        for x in range(3, 29, 4):
            a[y:y + 2, x:x + 2, :3] = (250, 244, 218)
            a[y - 1:y + 3, x - 1:x + 3, :3] = np.maximum(a[y - 1:y + 3, x - 1:x + 3, :3], 70)
            a[y:y + 2, x:x + 2, :3] = (252, 248, 226)
    save_tex("led_panel", a)
    a = solid(32, 32, (28, 28, 30), noise=1.0, seed=303)          # 트리거 뒷면 LCD + 버튼
    a[4:14, 4:28, :3] = (60, 120, 170); draw_text(a, 6, 6, "CH 1", (220, 236, 250, 255))
    for x in (5, 13, 21):
        a[18:22, x:x + 6, :3] = (52, 53, 58)
    a[25:28, 12:20, :3] = (170, 30, 30)
    save_tex("trigger_panel", a)
    a = solid(32, 32, (40, 41, 45), noise=2.0, seed=304)          # 배터리 그립 뒷면 (버튼·다이얼)
    for (x, y) in ((22, 8), (26, 14), (22, 20)):
        a[y:y + 3, x:x + 3, :3] = (24, 24, 26)
    yy, xx = np.mgrid[0:32, 0:32]
    a[np.hypot(xx - 25, yy - 25) < 3.2, :3] = (70, 72, 76)
    save_tex("battery_panel", a)
    # 흰 바탕 위 검은 글씨로 다시 그리기
    a = solid(64, 8, (226, 222, 210))
    for i, lab in enumerate(["200", "300", "400", "600"]):
        draw_text(a, i * 16 + (16 - text_width(lab)) // 2, 1, lab, (30, 30, 30, 255))
        a[7, i * 16 + 7:i * 16 + 9, :3] = 30
    save_tex("scale_super", a)

    def filt(name, base, rings, alpha=255, rays=False):
        def fn(r, th):
            c = glass(r, base, rings, 1.0)
            if rays:
                ray = (np.abs(np.sin(th * 8)) < 0.05).astype(np.float32) * band(r, 0.05, 0.95) * 90
                c = [c[i] + ray for i in range(3)]
            return c + [np.full_like(r, alpha)]
        radial_tex(name, 64, fn)
    filt("filter_nd", (22, 22, 24), [(0.6, 0.12, (20, 20, 22)), (0.25, 0.08, (14, 14, 16))])
    filt("filter_cpl", (18, 26, 26), [(0.7, 0.06, (40, 70, 60)), (0.35, 0.08, (60, 40, 70))])
    filt("filter_star", (40, 60, 80), [(0.7, 0.05, (60, 90, 120)), (0.35, 0.05, (50, 70, 110))], rays=True)
    filt("filter_ir", (40, 4, 8), [(0.6, 0.1, (60, 6, 12)), (0.2, 0.08, (30, 2, 6))])


def build_lens_fisheye():
    m = Model("lens_fisheye")
    cx, cy, az = LA
    lens_common(m)
    seg = lambda d0, d1, rmm, tex, **kw: m.cyl("z", cx, cy, rmm * MM, zc(az, d1), zc(az, d0), tex, **kw)
    seg(2.5, 10.0, 30.0, "lens_barrel", cap_hi="lens_barrel")
    seg(10.0, 38.0, 36.0, "lens_rib_fine", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(38.0, 55.0, 37.0, "lens_barrel", cap_lo="lens_barrel")
    seg(55.0, 60.0, 30.0, "lens_barrel", cap_lo="fisheye_front")       # 볼록 돔 (계단)
    seg(60.0, 63.5, 25.0, "lens_barrel", cap_lo="fisheye_front")
    seg(63.5, 65.5, 18.0, "lens_barrel", cap_lo="fisheye_front")
    hz = lambda d: zc(az, d)
    petal = {0: 58, 22.5: 60, 45: 66, 67.5: 69.5, 90: 70.5}

    def pf(a):
        a = a % 180
        a = 180 - a if a > 90 else a
        return hz(petal[min(petal, key=lambda k: abs(k - a))])
    m.tube_z(cx, cy, 38.6 * MM, 1.6 * MM, hz(50), pf, "hood_outer", "hood_inner", "hood_outer")
    m.box([cx - 0.08, cy + 36 * MM - 0.02, zc(az, 30) - 0.08], [cx + 0.08, cy + 36 * MM + 0.03, zc(az, 30) + 0.08],
          "accent_orange", skip=("down",))
    return m


def build_lens_portrait():
    m = Model("lens_portrait")
    cx, cy, az = LA
    lens_common(m)
    seg = lambda d0, d1, rmm, tex, **kw: m.cyl("z", cx, cy, rmm * MM, zc(az, d1), zc(az, d0), tex, **kw)
    seg(2.5, 8.0, 30.0, "lens_barrel", cap_hi="lens_barrel")
    seg(8.0, 18.0, 33.0, "lens_barrel", cap_hi="lens_barrel")
    seg(18.0, 44.0, 33.4, "lens_rib_fine", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(44.0, 59.5, 33.0, "lens_barrel", cap_lo="wide_front")
    m.tube_z(cx, cy, 35.6 * MM, 1.5 * MM, zc(az, 50), lambda a: zc(az, 70), "hood_outer", "hood_inner", "hood_outer")
    m.box([cx + 33.0 * MM - 0.02, cy - 0.22, zc(az, 12) - 0.22], [cx + 33.0 * MM + 0.05, cy + 0.22, zc(az, 12) + 0.22],
          "badge_silver", skip=("west",))
    return m


def build_lens_pancake():
    m = Model("lens_pancake")
    cx, cy, az = LA
    lens_common(m)
    seg = lambda d0, d1, rmm, tex, **kw: m.cyl("z", cx, cy, rmm * MM, zc(az, d1), zc(az, d0), tex, **kw)
    seg(2.5, 13.0, 31.3, "macro_silver", cap_hi="macro_silver")
    seg(13.0, 18.0, 31.0, "lens_rib_fine", cap_hi="macro_silver", side_scale=(2.0, 1.0))
    seg(18.0, 20.4, 29.5, "macro_silver", cap_lo="lens_front")
    return m


def build_lens_superzoom():
    """200-600mm F5.6-6.3 급 흰색 초망원 (삼각대 칼라·발). 300mm 까지 (모델 범위 한계)."""
    m = Model("lens_superzoom")
    cx, cy, az = LA
    lens_common(m, mount_r=26.0)
    seg = lambda d0, d1, rmm, tex, **kw: m.cyl("z", cx, cy, rmm * MM, zc(az, d1), zc(az, d0), tex, **kw)
    seg(2.5, 14.0, 34.0, "lens_barrel", cap_hi="lens_barrel")
    seg(14.0, 40.0, 41.0, "lens_white", cap_hi="lens_white")
    scale = {135.0: ("scale_super", [0, 0, 4, 16]), 112.5: ("scale_super", [4, 0, 8, 16]),
             90.0: ("scale_super", [8, 0, 12, 16]), 67.5: ("scale_super", [12, 0, 16, 16])}
    seg(40.0, 46.0, 43.0, "lens_white", side_over=scale, cap_hi="lens_white")
    seg(46.0, 100.0, 44.0, "lens_rib_coarse", cap_lo="lens_white", side_scale=(2.0, 1.0))
    seg(100.0, 116.0, 43.0, "lens_white")
    seg(116.0, 132.0, 46.0, "lens_barrel", cap_hi="lens_white", cap_lo="lens_white")           # 삼각대 칼라
    zf0, zf1 = zc(az, 130), zc(az, 118)
    m.box([cx - 0.7, cy - 46 * MM - 2.2, zf0], [cx + 0.7, cy - 46 * MM + 0.2, zf1], "lens_barrel")  # 칼라 다리
    m.box([cx - 1.5, cy - 46 * MM - 2.9, zc(az, 150)], [cx + 1.5, cy - 46 * MM - 2.2, zc(az, 104)], "cage_rail",
          over={"down": ("cage", [0, 0, 16, 16])})                                                    # 아르카 발
    seg(132.0, 170.0, 47.0, "lens_white")
    seg(170.0, 205.0, 52.0, "lens_rib_fine", cap_hi="lens_white", cap_lo="lens_white", side_scale=(2.0, 1.0))
    seg(205.0, 262.0, 52.5, "lens_white", cap_hi="lens_white")
    seg(262.0, 268.0, 53.0, "lens_barrel")
    seg(268.0, 299.5, 56.0, "lens_white", cap_lo="tele_front", cap_hi="lens_white")
    r = 47.0 * MM
    m.box([cx - r - 0.12, cy - 1.2, zc(az, 165)], [cx - r + 0.02, cy + 1.1, zc(az, 140)], "lens_white",
          over={"west": ("tele_switch", [0, 0, 16, 16])}, skip=("east",))
    m.cyl("z", cx, cy, 52.8 * MM, zc(az, 207.5), zc(az, 205.5), "accent_orange")
    return m


def build_flash_led():
    m = Model("flash_led")
    cx, y0, cz = FA
    m.box([cx - 1.2, y0, cz - 1.3], [cx + 1.2, y0 + 0.27, cz + 1.3], "flash_foot", over={"down": ("flash_foot", [0, 0, 16, 16])})
    m.cyl("y", cx, cz, 0.7, y0 + 0.27, y0 + 1.6, "metal_dark", cap_hi="dial_cap", segs=8)
    m.cyl("x", y0 + 2.0, cz, 0.75, cx - 0.75, cx + 0.75, "metal_silver", cap_lo="dial_cap", cap_hi="dial_cap", segs=8)  # 볼헤드
    W, H, D = 80 * MM / 2, 55 * MM, 16 * MM
    py0 = y0 + 2.4
    m.rbox([cx - W, py0, cz - D / 2], [cx + W, py0 + H, cz + D / 2], 0.3, "flash_body", axis="z",
           over={"north": ("led_panel", [0, 0, 16, 16]), "south": ("trigger_panel", [0, 0, 16, 16])})
    return m


def build_flash_trigger():
    m = Model("flash_trigger")
    cx, y0, cz = FA
    flash_foot(m)
    W, D = 60 * MM / 2, 46 * MM / 2
    yb0, yb1 = y0 + 1.0, y0 + 1.0 + 40 * MM
    m.rbox([cx - W, yb0, cz - D], [cx + W, yb1, cz + D], 0.35, "flash_body", axis="y",
           over={"south": ("trigger_panel", [0, 0, 16, 16])})
    m.box([cx - W + 0.6, yb1, cz - D + 0.4], [cx + W - 0.6, yb1 + 0.9, cz + D - 1.2], "flash_body")       # 윗 혹
    m.box([cx - 1.6, yb1 - 1.4, cz - D - 0.04], [cx + 1.6, yb1 - 0.4, cz - D], "flash_sensor", faces=("north",),
          over={"north": ("flash_sensor", [0, 0, 16, 16])})
    m.cyl("y", cx + W - 0.9, cz + D - 0.7, 0.35, yb1, yb1 + 3.4, "flash_body", cap_hi="dial_cap", segs=8)   # 안테나
    return m


BODY_ANCHOR = CAGE_ANCHOR


def build_grip_battery():
    m = Model("grip_battery")
    m.rbox([0.3, -2.7, 6.1], [15.7, 4.0, 9.9], 0.35, "body_matte", axis="z",
           over={"south": ("battery_panel", [0, 0, 16, 16]), "down": ("body_bottom", [0, 0, 16, 16])})
    m.rbox([12.15, -2.4, 3.45], [15.7, 3.8, 6.1], 0.4, "leather", axis="y")              # 세로 그립
    m.rbox([12.45, -2.2, 3.04], [15.4, 3.4, 3.45], 0.35, "leather", axis="y", skip=("south",))
    m.cyl("x", -1.6, 4.6, 0.55, 15.7, 16.05, "metal_silver", cap_hi="dial_cap", segs=8)   # 세로 셔터 버튼 (옆)
    m.box([0.6, -2.72, 7.2], [3.6, -2.69, 8.8], "metal_dark", faces=("down",))
    return m


def build_grip_l_bracket():
    m = Model("grip_l_bracket")
    m.box([-0.2, 3.2, 5.6], [16.2, 4.0, 10.2], "cage", over={"east": ("cage_rail", [0, 0, 16, 2]), "west": ("cage_rail", [0, 0, 16, 2]),
                                                           "north": ("cage_rail", [0, 0, 16, 2])})
    m.box([-1.0, 3.2, 5.9], [-0.2, 10.6, 9.9], "cage", over={"west": ("cage_rail", [0, 0, 4, 16], 90)})
    m.box([-1.0, 10.6, 6.6], [-0.2, 11.4, 9.2], "cage")
    m.cyl("y", 7.2, 8.0, 0.8, 2.75, 3.2, "knurl", cap_lo="dial_cap")
    return m


def build_finder_angle():
    m = Model("finder_angle")
    cx, cy, z0 = 7.4, 8.0, 8.0
    m.rbox([cx - 1.9, cy - 1.4, z0], [cx + 1.9, cy + 1.4, z0 + 2.2], 0.3, "loupe_body", axis="z")      # 접안부 어댑터
    m.rbox([cx - 1.6, cy - 1.2, z0 + 2.2], [cx + 1.6, cy + 1.6, z0 + 4.4], 0.4, "loupe_body", axis="z")  # 프리즘 상자
    m.cyl("y", cx, z0 + 3.3, 1.35, cy + 1.6, cy + 3.4, "loupe_body", cap_hi="loupe_glass")              # 위로 꺾인 접안
    m.cyl("y", cx, z0 + 3.3, 1.45, cy + 2.2, cy + 2.8, "knurl")
    m.box([cx - 1.6, cy + 3.4, z0 + 1.9], [cx + 1.6, cy + 3.9, z0 + 4.7], "rubber", skip=("down",))   # 아이컵 테
    m.box([cx + 1.6, cy - 0.2, z0 + 3.0], [cx + 1.7, cy + 0.6, z0 + 3.6], "accent_orange", faces=("east",))
    return m


def build_finder_hood():
    m = Model("finder_hood")
    cx, cy, z0 = 8.0, 8.0, 8.0
    m.box([cx - 5.0, cy - 3.0, z0], [cx + 5.0, cy + 3.0, z0 + 0.25], "metal_dark", skip=("south",))      # 프레임 (LCD 둘레)
    m.box([cx - 5.0, cy + 2.75, z0 + 0.25], [cx + 5.0, cy + 3.0, z0 + 4.2], "rubber",
          over={"down": ("hood_inner", [0, 0, 16, 16])})                                                  # 위 덮개
    m.box([cx - 5.0, cy - 3.0, z0 + 0.25], [cx - 4.75, cy + 2.75, z0 + 3.4], "rubber", over={"east": ("hood_inner", [0, 0, 16, 16])})
    m.box([cx + 4.75, cy - 3.0, z0 + 0.25], [cx + 5.0, cy + 2.75, z0 + 3.4], "rubber", over={"west": ("hood_inner", [0, 0, 16, 16])})
    return m


def build_filter(name, tex, cpl=False):
    m = Model(name)
    cx, cy, z0 = 8.0, 8.0, 8.0
    r = 27.5 * MM
    m.cyl("z", cx, cy, r, z0 - 0.55, z0, "metal_dark", cap_lo=tex, cap_hi=tex)
    m.cyl("z", cx, cy, r + 0.08, z0 - 0.5, z0 - 0.15, "knurl")
    if cpl:
        m.cyl("z", cx, cy, r + 0.2, z0 - 0.95, z0 - 0.55, "knurl", cap_lo="metal_dark")
        m.box([cx - 0.06, cy + r + 0.18, z0 - 0.9], [cx + 0.06, cy + r + 0.24, z0 - 0.6], "index_white", faces=("up",))
    return m


# 소켓 (미리보기용): 필터는 렌즈 앞 나사산
EXTRA_LENS_FILTER = {   # 렌즈: (마운트→필터 나사산 거리 px, 필터 크기 배율)
    "lens_sigma_18_50": (74.5 * MM, 1.0), "lens_telephoto": (142 * MM, 1.31), "lens_wide": (63.5 * MM, 1.13),
    "lens_macro": (55.5 * MM, 0.89), "lens_fisheye": (70.5 * MM, 1.4), "lens_portrait": (59.5 * MM, 1.0),
    "lens_pancake": (20.4 * MM, 0.89), "lens_superzoom": (300 * MM, 1.73),
}


def extra_parts():
    make_extra_textures()
    return {
        "lens_fisheye": (build_lens_fisheye(), "lens", LA, "lens"),
        "lens_portrait": (build_lens_portrait(), "lens", LA, "lens"),
        "lens_pancake": (build_lens_pancake(), "lens", LA, "lens"),
        "lens_superzoom": (build_lens_superzoom(), "lens", LA, "lens"),
        "flash_led": (build_flash_led(), "flash", FA, "flash"),
        "flash_trigger": (build_flash_trigger(), "flash", FA, "flash"),
        "grip_battery": (build_grip_battery(), "grip", BODY_ANCHOR, "grip"),
        "grip_l_bracket": (build_grip_l_bracket(), "grip", BODY_ANCHOR, "grip"),
        "finder_angle": (build_finder_angle(), "viewfinder", (8.0, 8.0, 8.0), "viewfinder"),
        "finder_hood": (build_finder_hood(), "viewfinder", (8.0, 8.0, 8.0), "viewfinder_loupe"),
        "filter_nd": (build_filter("filter_nd", "filter_nd"), "filter", (8.0, 8.0, 8.0), None),
        "filter_cpl": (build_filter("filter_cpl", "filter_cpl", cpl=True), "filter", (8.0, 8.0, 8.0), None),
        "filter_star": (build_filter("filter_star", "filter_star"), "filter", (8.0, 8.0, 8.0), None),
        "filter_ir": (build_filter("filter_ir", "filter_ir"), "filter", (8.0, 8.0, 8.0), None),
    }


def save_extra_parts():
    parts = extra_parts()
    for name, (m, slot, anchor, sock) in parts.items():
        m.save("rig/" + name)
        gui_rot = {"lens": (25, 155, 0), "viewfinder": (25, 35, 0), "filter": (20, 160, 0)}.get(slot, (25, 215, 0))
        item = {"parent": f"{NS}:item/rig/{name}", "display": part_display(m, gui_rot=gui_rot)}
        with open(os.path.join(MODEL_DIR, name + ".json"), "w") as f:
            json.dump(item, f, indent=2)
    return parts


if __name__ == "__main__" and "--extra" in sys.argv:
    make_textures()
    parts = save_extra_parts()
    out = os.path.join(ROOT, "build/preview"); os.makedirs(out, exist_ok=True)
    body = build_body()
    for name, (m, *_r) in parts.items():
        render([(m, (0, 0, 0))], [25, 155, 0] if "lens" in name or "filter" in name else [25, 215, 0], size=256).save(
            os.path.join(out, "part_" + name + ".png"))
    sup = parts["lens_superzoom"][0]
    render([(body, (0, 0, 0)), (sup, offset("lens", LA), SOCKETS["lens"], 0.8),
            (parts["grip_battery"][0], (0, 0, 0)), (parts["flash_led"][0], offset("flash", FA), SOCKETS["flash"], 0.7),
            (parts["finder_angle"][0], offset("viewfinder", (8, 8, 8)), SOCKETS["viewfinder"], 0.9)],
           [18, 140, 0], size=512).save(os.path.join(out, "rig_extra1.png"))
    fe = parts["lens_fisheye"][0]
    dz, fs = EXTRA_LENS_FILTER["lens_portrait"]
    lens_p = parts["lens_portrait"][0]
    lpiv = SOCKETS["lens"]
    fpiv = (lpiv[0], lpiv[1], lpiv[2] - dz * 0.9)
    render([(body, (0, 0, 0)), (lens_p, offset("lens", LA), lpiv, 0.9),
            (parts["filter_cpl"][0], tuple(np.array(fpiv) - np.array((8, 8, 8))), fpiv, fs * 0.9),
            (parts["flash_trigger"][0], offset("flash", FA), SOCKETS["flash"], 0.8),
            (parts["grip_l_bracket"][0], (0, 0, 0)),
            (parts["finder_hood"][0], offset("viewfinder_loupe", (8, 8, 8)), SOCKETS["viewfinder_loupe"], 1.0)],
           [20, 150, 0], size=512).save(os.path.join(out, "rig_extra2.png"))
    render([(body, (0, 0, 0)), (fe, offset("lens", LA), lpiv, 0.9)], [20, 150, 0], size=512).save(os.path.join(out, "rig_extra3.png"))
    render([(body, (0, 0, 0)), (parts["lens_pancake"][0], offset("lens", LA), lpiv, 0.95),
            (parts["finder_hood"][0], offset("viewfinder_loupe", (8, 8, 8)), SOCKETS["viewfinder_loupe"], 1.0)],
           [18, -35, 0], size=512).save(os.path.join(out, "rig_extra4.png"))


# ==============================================================================================
# 1.5.0: 풀 케이지 (탑 플레이트 + 케이블 클램프) · 5.5" 외장 모니터 (차양, 콜드슈 틸트 마운트) · HDMI 선
def make_monitor_textures():
    a = solid(32, 32, (34, 35, 38), noise=1.5, seed=401)
    for y in range(4, 28, 3):
        a[y, 6:26, :3] -= 10                                  # 뒷면 방열 홈
    save_tex("monitor_back", a)
    a = solid(64, 64, (24, 25, 27), noise=1.0, seed=402)      # 앞 베젤 (화면 자리는 렌더러가 덮음)
    a[3:59, 3:61, :3] = 8
    for x in (6, 10, 14):
        a[61:63, x:x + 2, :3] = (90, 92, 96)                  # 아래 버튼
    save_tex("monitor_bezel", a)
    save_tex("knob_red", solid(16, 16, (196, 34, 52), noise=6, seed=403))
    a = solid(16, 16, (18, 18, 19))
    for y in range(16):
        a[y, :, :3] += [10, 4, 0, 4][y % 4]
    save_tex("cable", a)
    # 대기 화면 (다른 플레이어 / 인벤토리 아이콘): 숲길 느낌의 흐린 장면 (아틀라스가 아닌 직접 텍스처)
    W, H = 256, 156
    yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
    a = np.zeros((H, W, 4), np.float32); a[..., 3] = 255
    sky = np.array([150, 178, 196], np.float32); leaf = np.array([46, 78, 40], np.float32); road = np.array([92, 92, 86], np.float32)
    rng = np.random.default_rng(7)
    blob = np.zeros((H, W), np.float32)
    for octv, amp in ((6, 0.55), (12, 0.25), (24, 0.13), (48, 0.07)):
        g = rng.random((int(H * octv / W) + 2, octv + 2)).astype(np.float32)
        blob += amp * np.array(Image.fromarray((g * 255).astype(np.uint8)).resize((W, H), Image.BICUBIC), np.float32) / 255
    blob = np.clip((blob - 0.35) * 2.2, 0, 1)
    horizon = 0.62 * H
    t = np.clip((yy - horizon) / (H - horizon), 0, 1)[..., None]
    base = sky * (1 - t) + road * t
    canopy = np.clip(blob * 1.5 - (yy / H) * 1.1 + 0.25, 0, 1)[..., None]
    a[..., :3] = base * (1 - canopy) + leaf * (0.7 + 0.5 * blob[..., None]) * canopy
    a[..., :3] *= (1 - 0.35 * ((xx - W / 2) ** 2 / (W / 2) ** 2 + (yy - H / 2) ** 2 / (H / 2) ** 2))[..., None]
    a[..., :3] *= 0.82
    mdir = os.path.join(ASSETS, "textures/misc"); os.makedirs(mdir, exist_ok=True)
    Image.fromarray(finish(a), "RGBA").save(os.path.join(mdir, "monitor_standby.png"))
    # OSD 오버레이 (투명): 위·아래 정보 막대, 3분할선, AF 프레임, 히스토그램 — 상표 없음
    o = np.zeros((H, W, 4), np.float32)
    o[0:11, :, :] = (0, 0, 0, 120); o[H - 11:H, :, :] = (0, 0, 0, 120)
    wht, dim, red = (235, 238, 242, 255), (170, 176, 184, 255), (232, 60, 60, 255)
    draw_text(o, 4, 3, "STBY", wht)
    draw_text(o, 30, 3, "4K 60P", dim)
    draw_text(o, 70, 3, "1H27M", dim)
    draw_text(o, W - 46, 3, "HDMI", dim)
    o[3:8, W - 22:W - 7, :] = (235, 238, 242, 255); o[4:7, W - 21:W - 8, :] = (0, 0, 0, 200); o[4:7, W - 21:W - 12, :] = wht; o[4:7, W - 7:W - 5, :] = wht
    draw_text(o, 4, H - 8, "F2.8", wht)
    draw_text(o, 28, H - 8, "1/125", wht)
    draw_text(o, 58, H - 8, "ISO 800", wht)
    draw_text(o, 98, H - 8, "AWB", dim)
    o[H - 7:H - 4, W - 10:W - 7, :] = red
    for fx in (W // 3, 2 * W // 3):
        o[11:H - 11, fx, :] = (255, 255, 255, 46)
    for fy in (H // 3, 2 * H // 3):
        o[fy, :, :] = (255, 255, 255, 46)
    cxo, cyo, bw, bh = W // 2, H // 2, 18, 12
    for sx in (-1, 1):
        for sy in (-1, 1):
            x0_, y0_ = cxo + sx * bw, cyo + sy * bh
            o[min(y0_, y0_ - sy * 4):max(y0_, y0_ - sy * 4) + 1, x0_, :] = wht
            o[y0_, min(x0_, x0_ - sx * 6):max(x0_, x0_ - sx * 6) + 1, :] = wht
    hx, hy = W - 52, H - 30
    o[hy:hy + 17, hx:hx + 44, :] = (0, 0, 0, 90)
    hist = np.exp(-((np.arange(42) - 15) ** 2) / 60.0) * 0.8 + np.exp(-((np.arange(42) - 31) ** 2) / 30.0) * 0.5
    for i, v in enumerate(hist):
        hgt = int(v * 15)
        if hgt:
            o[hy + 16 - hgt:hy + 16, hx + 1 + i, :] = (230, 232, 236, 170)
    Image.fromarray(np.clip(o, 0, 255).astype(np.uint8), "RGBA").save(os.path.join(mdir, "monitor_osd.png"))
    # 바디 뒷면 LCD 용: HDMI 대신 AF-C
    o[2:10, W - 48:W - 26, :] = (0, 0, 0, 120)
    draw_text(o, W - 46, 3, "AF-C", dim)
    Image.fromarray(np.clip(o, 0, 255).astype(np.uint8), "RGBA").save(os.path.join(mdir, "lcd_osd.png"))


def build_grip_cage_full():
    m = Model("grip_cage_full")
    m.box([-0.45, 3.0, 5.2], [16.45, 4.0, 10.7], "cage",
          over={"east": ("cage_rail", [0, 0, 16, 2]), "west": ("cage_rail", [0, 0, 16, 2])})
    m.box([12.0, 3.0, 3.1], [15.8, 4.0, 5.2], "cage", skip=("south",))
    # 왼쪽 판: 포트 창(가운데 비움)
    m.box([-1.35, 3.0, 5.6], [-0.45, 8.2, 10.3], "cage")
    m.box([-1.35, 10.6, 5.6], [-0.45, 13.2, 10.3], "cage")
    m.box([-1.35, 8.2, 5.6], [-0.45, 10.6, 6.6], "cage")
    m.box([-1.35, 8.2, 9.6], [-0.45, 10.6, 10.3], "cage")
    # 케이블 클램프 (왼쪽 판 바깥)
    m.box([-2.25, 10.9, 7.1], [-1.35, 12.2, 8.5], "metal_dark")
    m.box([-2.35, 11.2, 7.3], [-2.25, 11.9, 8.3], "knob_red", faces=("west",))
    # 앞 탑 플레이트 (핫슈 앞을 가로질러 카메라에 닿지 않게)
    m.box([-1.35, 13.2, 4.6], [16.45, 14.0, 6.6], "cage", over={"up": ("cage_rail", [0, 0, 16, 4], 90)})
    m.box([15.75, 11.9, 4.6], [16.45, 13.2, 6.6], "cage")                       # 오른쪽 기둥 (그립 바깥)
    for cx in (1.0, 7.2, 13.4):                                                  # 콜드슈 3개
        m.box([cx - 1.0, 14.0, 4.85], [cx + 1.0, 14.25, 6.35], "metal_dark")
        m.box([cx - 1.1, 14.25, 4.85], [cx - 0.75, 14.45, 6.35], "metal_silver")
        m.box([cx + 0.75, 14.25, 4.85], [cx + 1.1, 14.45, 6.35], "metal_silver")
    m.cyl("y", 7.2, 8.0, 0.95, 2.45, 3.0, "knurl", cap_lo="dial_cap")
    return m


MON_A = (8.0, 2.0, 8.0)       # 모니터 앵커: 콜드슈 발 바닥
MON_W, MON_H, MON_D = 140 * MM, 88 * MM, 22 * MM


def build_monitor_field(name="monitor_field", MW=None, MH=None, MD=None, hood=5.5):
    MW = MW or MON_W; MH = MH or MON_H; MD = MD or MON_D
    m = Model(name)
    cx, y0, cz = MON_A
    m.box([cx - 1.1, y0, cz - 1.1], [cx + 1.1, y0 + 0.3, cz + 1.1], "metal_dark", over={"down": ("flash_foot", [0, 0, 16, 16])})
    m.cyl("y", cx, cz, 1.2, y0 + 0.3, y0 + 0.8, "knurl", cap_hi="dial_cap", cap_lo="dial_cap")
    m.box([cx - 0.7, y0 + 0.8, cz - 0.6], [cx + 0.7, y0 + 3.0, cz + 0.6], "metal_dark")          # 브래킷 기둥
    m.cyl("x", y0 + 3.4, cz, 0.8, cx - 1.0, cx + 1.0, "metal_dark", cap_lo="dial_cap", cap_hi="dial_cap", segs=8)
    m.cyl("x", y0 + 3.4, cz, 0.9, cx + 1.0, cx + 1.6, "knob_red", cap_hi="knob_red", segs=8)       # 빨간 잠금 손잡이
    m.box([cx + 1.6, y0 + 2.7, cz - 0.55], [cx + 2.0, y0 + 4.1, cz + 0.55], "knob_red")
    m.box([cx - 0.6, y0 + 3.6, cz - 0.6], [cx + 0.6, y0 + 4.5, cz + 0.6], "metal_dark")
    by0 = y0 + 4.5
    bz0, bz1 = cz - MD / 2, cz + MD / 2
    m.rbox([cx - MW / 2, by0, bz0], [cx + MW / 2, by0 + MH, bz1], 0.45, "monitor_back", axis="z",
           over={"south": ("monitor_bezel", [0, 0, 16, 16])})
    m.box([cx - MW / 2 - 0.5, by0 + 1.3, cz - 0.62], [cx - MW / 2, by0 + 2.3, cz + 0.62], "metal_dark")   # HDMI 플러그 쉘
    m.box([cx - MW / 2 - 1.4, by0 + 1.38, cz - 0.55], [cx - MW / 2 - 0.5, by0 + 2.22, cz + 0.55], "cable")     # 플러그 부트
    # 차양 (위·양옆 덮개, 촬영자 쪽으로)
    hz1 = bz1 + hood
    m.box([cx - MW / 2 - 0.25, by0 + MH, bz1 - 0.2], [cx + MW / 2 + 0.25, by0 + MH + 0.25, hz1], "rubber",
          over={"down": ("hood_inner", [0, 0, 16, 16])})
    m.box([cx - MW / 2 - 0.25, by0 + 0.4, bz1 - 0.2], [cx - MW / 2, by0 + MH, hz1 - 1.0], "rubber",
          over={"east": ("hood_inner", [0, 0, 16, 16])})
    m.box([cx + MW / 2, by0 + 0.4, bz1 - 0.2], [cx + MW / 2 + 0.25, by0 + MH, hz1 - 1.0], "rubber",
          over={"west": ("hood_inner", [0, 0, 16, 16])})
    return m


def monitor_parts():
    make_monitor_textures()
    return {
        "grip_cage_full": (build_grip_cage_full(), "grip", CAGE_ANCHOR, "grip"),
        "monitor_field": (build_monitor_field(), "monitor", MON_A, None),
    }


if __name__ == "__main__" and "--monitor" in sys.argv:
    make_textures()
    make_extra_textures()
    parts = monitor_parts()
    for name, (m, slot, anchor, sock) in parts.items():
        m.save("rig/" + name)
        gui_rot = (25, 35, 0) if slot == "monitor" else (25, 215, 0)
        with open(os.path.join(MODEL_DIR, name + ".json"), "w") as f:
            json.dump({"parent": f"{NS}:item/rig/{name}", "display": part_display(m, gui_rot=gui_rot)}, f, indent=2)
    # 낡은 케이지에도 포트 창
    cage = build_grip_cage()
    cage.save("rig/grip_cage")
    out = os.path.join(ROOT, "build/preview"); os.makedirs(out, exist_ok=True)
    body = build_body()
    lens = build_lens_std()
    top = (7.2, 14.0, 5.7)
    mon = parts["monitor_field"][0]
    rig = [(body, (0, 0, 0)), (lens, offset("lens", LA), SOCKETS["lens"], 0.9), (parts["grip_cage_full"][0], (0, 0, 0)),
           (mon, tuple(np.array(top) - np.array(MON_A)), top, 0.72)]
    render(rig, [16, -30, 0], size=512).save(os.path.join(out, "monitor_back.png"))
    render(rig, [16, 150, 0], size=512).save(os.path.join(out, "monitor_front.png"))
    render([(m, (0, 0, 0)) for m in [parts["monitor_field"][0]]], [20, 30, 0], size=256).save(os.path.join(out, "part_monitor.png"))


# ==============================================================================================
# 1.6.0: 새 바디 4종 (상표·로고 없음). 렌즈 마운트 중심은 모두 (7.2, 8.9), 앞면 z 6.0 → 렌즈 소켓 그대로.
def _emount(m, front=6.0, ring="metal_silver", collar=3.75):
    mx, my = MOUNT_C
    m.cyl("z", mx, my, collar, front - 0.14, front, "body_matte", cap_lo="body_matte")
    m.cyl("z", mx, my, 3.5, MOUNT_Z, front - 0.14, ring, cap_lo="mount_face")
    m.box([mx - 1.8, my - 1.25, MOUNT_Z - 0.014], [mx + 1.8, my + 1.25, MOUNT_Z - 0.006], "body_matte",
          faces=("north",), over={"north": ("rubber", [0, 0, 4, 4])})
    m.box([mx - 1.565, my - 1.04, MOUNT_Z - 0.022], [mx + 1.565, my + 1.04, MOUNT_Z - 0.016], "sensor",
          faces=("north",), over={"north": ("sensor", [0, 0, 16, 16])})
    m.cyl("z", 11.15, 6.05, 0.42, front - 0.38, front, "metal_silver", cap_lo="dial_cap", segs=8)


def _shoe(m, cx, y, z0, z1):
    m.box([cx - 1.15, y, z0], [cx + 1.15, y + 0.15, z1], "metal_dark", skip=("down",))
    m.box([cx - 0.7, y + 0.15, z0 + 0.3], [cx + 0.7, y + 0.17, z0 + 1.5], "shoe_contacts", faces=("up",),
          over={"up": ("shoe_contacts", [0, 0, 16, 16])})
    for sx in (-1, 1):
        m.box([cx + sx * 1.25 - 0.18, y + 0.15, z0], [cx + sx * 1.25 + 0.18, y + 0.38, z1], "metal_silver")
        x0, x1 = (cx - 1.25, cx - 0.6) if sx < 0 else (cx + 0.6, cx + 1.25)
        m.box([x0, y + 0.38, z0], [x1, y + 0.46, z1], "metal_silver")


def _lcd(m, x0, y0, x1, y1, zb, depth=0.6, hinge=True):
    m.box([x0 - 0.25, y0 - 0.25, zb], [x1 + 0.25, y1 + 0.25, zb + depth], "body_matte", skip=("north",))
    m.box([x0, y0, zb + depth], [x1, y1, zb + depth + 0.14], "lcd", faces=("south", "east", "west", "up", "down"),
          over={"south": ("lcd", [0, 0, 16, 16])})
    if hinge:
        m.box([x0 + 0.2, y1 + 0.25, zb], [x1 - 0.2, y1 + 0.52, zb + 0.38], "metal_dark", skip=("north",))


def _buttons(m, z, pts):
    for (bx, by, r) in pts:
        m.cyl("z", bx, by, r, z, z + 0.16, "button", cap_hi="dial_cap", segs=8)


def build_body_ff():
    """풀프레임 미러리스 (α7 계열 비율 126×67(+EVF 혹)×59mm). EVF 가 가운데 혹 위, 핫슈는 혹 꼭대기."""
    m = Model("camera_body_ff_base")
    m.rbox([-0.4, 4.0, 6.0], [16.4, 12.9, 10.4], 0.4, "body_matte", axis="z", over={"down": ("body_bottom", [0, 0, 16, 16])})
    m.rbox([12.0, 4.2, 2.7], [16.2, 12.0, 6.0], 0.5, "leather", axis="y")
    m.rbox([12.3, 4.5, 2.25], [15.9, 11.7, 2.7], 0.4, "leather", axis="y", skip=("south",))
    m.box([11.6, 4.6, 3.3], [12.0, 11.6, 6.0], "leather", skip=("east",))
    m.box([12.2, 12.0, 2.9], [16.0, 12.45, 6.0], "body_matte", skip=("down",))
    # EVF 혹 (계단식 프리즘)
    m.box([4.2, 12.9, 6.3], [10.2, 14.1, 10.4], "body_matte", skip=("down",))
    m.box([4.6, 14.1, 6.8], [9.8, 14.8, 10.2], "body_matte", skip=("down",))
    m.box([5.0, 14.8, 7.2], [9.4, 15.0, 10.0], "body_matte", skip=("down",))
    m.box([4.6, 12.9, 6.0], [9.8, 13.6, 6.3], "body_matte", skip=("south", "down"))
    _shoe(m, 7.2, 15.0, 7.25, 9.85)
    # EVF 아이컵
    m.rbox([5.3, 12.75, 10.4], [9.1, 14.75, 11.4], 0.3, "rubber", axis="z")
    m.box([5.85, 13.15, 11.4], [8.55, 14.35, 11.42], "evf_glass", faces=("south",), over={"south": ("evf_glass", [0, 0, 16, 16])})
    # 셔터·전면 다이얼·후면 다이얼·모드 다이얼·노출 보정
    m.cyl("y", 13.9, 4.1, 0.9, 12.45, 12.62, "knurl", cap_hi="dial_cap", cap_lo="dial_cap")
    m.cyl("y", 13.9, 4.1, 0.55, 12.62, 12.9, "metal_silver", cap_hi="dial_cap")
    m.cyl("z", 13.3, 11.6, 0.95, 2.55, 2.9, "knurl", cap_lo="dial_cap")
    m.cyl("y", 13.8, 8.4, 1.25, 12.9, 13.7, "knurl", cap_hi="dial_cap")
    m.cyl("y", 11.4, 9.3, 0.95, 12.9, 13.5, "knurl", cap_hi="dial_cap")
    m.cyl("y", 2.4, 8.6, 1.05, 12.9, 13.55, "knurl", cap_hi="dial_cap")
    m.cyl("y", 10.9, 7.4, 0.36, 12.9, 13.08, "button", cap_hi="movie_btn", segs=8)
    _emount(m)
    m.box([10.9, 11.3, 5.94], [11.6, 11.95, 6.0], "af_lamp", faces=("north",), over={"north": ("af_lamp", [0, 0, 16, 16])})
    m.box([-0.72, 11.2, 7.6], [-0.4, 11.9, 8.45], "metal_silver", skip=("east",))
    m.box([16.4, 11.2, 7.6], [16.72, 11.9, 8.45], "metal_silver", skip=("west",))
    m.box([-0.43, 5.2, 6.7], [-0.4, 10.8, 9.6], "port_door", faces=("west",), over={"west": ("port_door", [0, 0, 16, 16])})
    m.box([16.4, 5.6, 7.0], [16.43, 10.2, 9.6], "port_door", faces=("east",), over={"east": ("port_door", [0, 0, 16, 16])})
    _lcd(m, 1.1, 4.7, 10.5, 10.2, 10.4)
    m.rbox([11.0, 10.4, 10.4], [16.0, 12.5, 10.85], 0.2, "leather", axis="z", skip=("north",))
    m.cyl("z", 13.6, 6.9, 1.2, 10.4, 10.7, "knurl", cap_hi="wheel_face")
    m.box([12.4, 9.0, 10.4], [13.4, 10.0, 10.75], "rubber", skip=("north",))                 # 조이스틱
    _buttons(m, 10.4, ((12.3, 4.9, 0.34), (14.9, 4.9, 0.34), (15.0, 9.4, 0.36), (11.8, 11.6, 0.3), (3.4, 11.4, 0.3)))
    return m


def build_body_vlog():
    """브이로그 컴팩트 (ZV-E10 계열 115×63×45mm). EVF 없음, 큰 3캡슐 마이크, 녹화 버튼, 줌 레버."""
    m = Model("camera_body_vlog_base")
    m.rbox([0.4, 4.0, 6.0], [15.6, 12.4, 9.6], 0.35, "body_matte", axis="z", over={"down": ("body_bottom", [0, 0, 16, 16])})
    m.rbox([12.3, 4.3, 3.7], [15.4, 11.5, 6.0], 0.45, "leather", axis="y")
    m.box([12.4, 11.5, 3.9], [15.3, 11.9, 6.0], "body_matte", skip=("down",))
    # 마이크 (윈드스크린 받침 + 망)
    m.rbox([4.6, 12.4, 6.15], [9.8, 12.95, 7.6], 0.2, "body_matte", axis="y")
    m.box([4.9, 12.95, 6.35], [9.5, 12.97, 7.4], "grille", faces=("up",), over={"up": ("grille", [0, 0, 16, 16])})
    _shoe(m, 7.2, 12.4, 7.75, 9.35)
    # 셔터 + 줌 레버, 큰 녹화 버튼, 전원
    m.cyl("y", 13.9, 4.8, 0.95, 11.9, 12.05, "metal_dark", cap_hi="dial_cap", cap_lo="dial_cap")
    m.box([12.8, 11.92, 3.75], [15.0, 12.05, 4.3], "metal_dark")
    m.cyl("y", 13.9, 4.8, 0.55, 12.05, 12.3, "metal_silver", cap_hi="dial_cap")
    m.cyl("y", 13.6, 7.6, 0.62, 12.4, 12.62, "button", cap_hi="movie_btn")
    m.cyl("y", 11.6, 8.6, 0.38, 12.4, 12.55, "button", cap_hi="dial_cap", segs=8)
    m.cyl("y", 10.7, 8.6, 0.38, 12.4, 12.55, "button", cap_hi="dial_cap", segs=8)
    _emount(m, collar=3.6)
    m.box([2.0, 11.3, 5.95], [2.6, 11.9, 6.0], "movie_btn", faces=("north",), over={"north": ("movie_btn", [0, 0, 16, 16])})  # 탈리 램프
    m.box([0.08, 11.0, 7.0], [0.4, 11.7, 7.8], "metal_silver", skip=("east",))
    m.box([15.6, 11.0, 7.0], [15.92, 11.7, 7.8], "metal_silver", skip=("west",))
    # 옆으로 펼치는 LCD (닫힌 상태로 뒤를 봄) + 왼쪽 힌지
    _lcd(m, 1.0, 4.45, 10.6, 10.55, 9.6, depth=0.55, hinge=False)
    m.box([0.4, 4.6, 9.6], [0.75, 10.4, 10.15], "metal_dark", skip=("north",))
    m.box([0.0, 5.6, 6.6], [0.4, 10.4, 9.2], "port_door", faces=("west",), over={"west": ("port_door", [0, 0, 16, 16])})
    m.cyl("z", 13.5, 7.0, 1.05, 9.6, 9.85, "knurl", cap_hi="wheel_face")
    _buttons(m, 9.6, ((12.3, 4.95, 0.32), (14.8, 4.95, 0.32), (14.8, 9.6, 0.34), (12.3, 9.6, 0.34)))
    return m


def build_body_film():
    """레트로 필름 감성 바디 (FM2 / Zf 계열 144×103×49mm). 은색 윗판·아랫판, 가죽 몸통, 프리즘 혹, 다이얼."""
    m = Model("camera_body_film_base")
    m.box([-0.2, 4.0, 6.0], [16.2, 4.8, 10.0], "metal_silver")
    m.box([0.0, 4.8, 6.05], [16.0, 11.2, 9.95], "leather", over={"north": ("leather", [0, 0, 16, 8]), "south": ("leather", [0, 0, 16, 8])})
    m.box([-0.2, 11.2, 6.0], [16.2, 12.6, 10.0], "metal_silver")
    m.rbox([13.4, 5.0, 5.3], [15.7, 10.9, 6.05], 0.3, "leather", axis="y")             # 작은 그립 혹
    # 프리즘 혹
    m.box([4.4, 12.6, 6.3], [10.0, 14.3, 9.8], "metal_silver", skip=("down",))
    m.box([4.8, 14.3, 6.8], [9.6, 15.2, 9.5], "metal_silver", skip=("down",))
    m.box([5.4, 13.0, 6.22], [9.0, 14.1, 6.3], "body_matte", faces=("north",))          # 앞 명판 (빈칸)
    _shoe(m, 7.2, 15.2, 6.95, 9.3)
    # 둥근 접안부
    m.cyl("z", 7.2, 13.6, 0.95, 9.8, 10.6, "rubber", cap_hi="evf_glass")
    # 셔터 다이얼 + 셔터 버튼(가운데), 노출 보정, ISO/되감기 다이얼
    m.cyl("y", 12.6, 8.2, 1.45, 12.6, 13.55, "knurl", cap_hi="dial_cap")
    m.cyl("y", 12.6, 8.2, 0.42, 13.55, 13.85, "metal_silver", cap_hi="dial_cap")
    m.cyl("y", 15.0, 7.2, 0.8, 12.6, 13.25, "knurl", cap_hi="dial_cap")
    m.cyl("y", 3.0, 8.0, 1.45, 12.6, 13.5, "knurl", cap_hi="dial_cap")
    m.box([2.2, 13.5, 7.85], [3.8, 13.62, 8.15], "metal_silver")                          # 되감기 크랭크
    m.box([10.5, 12.6, 9.0], [13.0, 12.8, 9.4], "metal_silver")                           # 와인딩 레버
    m.cyl("y", 10.6, 9.2, 0.3, 12.6, 12.9, "metal_silver", cap_hi="dial_cap", segs=8)
    _emount(m, ring="metal_silver", collar=3.95)
    m.cyl("z", 2.0, 7.6, 0.45, 5.7, 6.05, "metal_silver", cap_lo="dial_cap", segs=8)       # 셀프타이머 레버
    m.box([1.75, 7.0, 5.62], [2.25, 7.6, 5.75], "metal_silver")
    m.box([-0.52, 10.4, 7.6], [-0.2, 11.1, 8.4], "metal_silver", skip=("east",))
    m.box([16.2, 10.4, 7.6], [16.52, 11.1, 8.4], "metal_silver", skip=("west",))
    m.box([-0.03, 5.4, 6.8], [0.0, 10.4, 9.2], "port_door", faces=("west",), over={"west": ("port_door", [0, 0, 16, 16])})
    _lcd(m, 1.2, 4.9, 10.2, 10.4, 10.0, depth=0.5)
    _buttons(m, 10.0, ((12.0, 5.2, 0.32), (14.6, 5.2, 0.32), (14.6, 9.8, 0.34), (12.0, 9.8, 0.34), (13.3, 7.5, 0.5)))
    return m


def build_body_cine():
    """시네마 박스 (FX3 계열 130×78×84mm). 위쪽 방열 핀, 측면 통풍구, 일체형 탑 핸들(콜드슈), EVF 없음."""
    m = Model("camera_body_cine_base")
    m.rbox([-0.3, 4.0, 5.8], [16.3, 12.4, 10.9], 0.35, "body_matte", axis="z", over={"down": ("body_bottom", [0, 0, 16, 16])})
    m.rbox([12.2, 4.2, 2.9], [16.1, 11.8, 5.8], 0.5, "leather", axis="y")
    m.box([12.3, 11.8, 3.1], [16.0, 12.2, 5.8], "body_matte", skip=("down",))
    # 방열 핀 (위 뒤쪽) + 옆 통풍구
    for i in range(9):
        x = 0.8 + i * 1.2
        m.box([x, 12.4, 8.3], [x + 0.55, 12.95, 10.7], "body_matte", skip=("down",))
    for side, x in (("west", -0.33), ("east", 16.3)):
        xx = [x, x + 0.03] if side == "east" else [x, x + 0.03]
        m.box([xx[0], 9.4, 8.4], [xx[1], 11.8, 10.6], "grille", faces=(side,), over={side: ("grille", [0, 0, 16, 16])})
    # 1/4" 나사 구멍
    for (x, z) in ((3.0, 6.6), (11.4, 6.6), (14.2, 8.8)):
        m.cyl("y", x, z, 0.32, 12.4, 12.45, "metal_dark", cap_hi="dial_cap", segs=8)
    # 탑 핸들 (기둥 2 + 손잡이 + 콜드슈 + XLR 2구)
    for x0 in (1.0, 11.8):
        m.box([x0, 12.4, 6.2], [x0 + 1.3, 14.6, 7.8], "body_matte")
    m.rbox([0.5, 14.6, 5.9], [13.6, 15.6, 8.1], 0.3, "rubber", axis="x")
    _shoe(m, 7.2, 15.6, 6.0, 8.0)
    for x in (2.2, 4.4):
        m.cyl("z", x, 15.1, 0.42, 5.7, 5.9, "metal_silver", cap_lo="dial_cap", segs=8)
    # 셔터·녹화(빨강)·줌 레버
    m.cyl("y", 13.9, 4.3, 0.9, 12.2, 12.35, "metal_dark", cap_hi="dial_cap", cap_lo="dial_cap")
    m.cyl("y", 13.9, 4.3, 0.55, 12.35, 12.6, "metal_silver", cap_hi="dial_cap")
    m.cyl("y", 14.6, 7.0, 0.62, 12.4, 12.62, "button", cap_hi="movie_btn")
    m.cyl("y", 13.6, 9.6, 1.1, 12.4, 12.9, "knurl", cap_hi="dial_cap")
    _emount(m, front=5.8)
    m.box([1.6, 11.2, 5.75], [2.2, 11.8, 5.8], "movie_btn", faces=("north",), over={"north": ("movie_btn", [0, 0, 16, 16])})  # 탈리
    m.box([-0.33, 5.0, 6.4], [-0.3, 9.0, 8.4], "port_door", faces=("west",), over={"west": ("port_door", [0, 0, 16, 16])})
    _lcd(m, 1.0, 4.5, 10.6, 10.6, 10.9, depth=0.55)
    m.cyl("z", 13.6, 7.2, 1.2, 10.9, 11.2, "knurl", cap_hi="wheel_face")
    _buttons(m, 10.9, ((12.3, 4.9, 0.34), (14.9, 4.9, 0.34), (14.9, 9.6, 0.36), (12.3, 9.6, 0.36), (14.9, 11.6, 0.32)))
    return m


NEW_BODIES = {"ff": build_body_ff, "vlog": build_body_vlog, "film": build_body_film, "cine": build_body_cine}


if __name__ == "__main__" and "--bodies" in sys.argv:
    make_textures()
    make_extra_textures()
    make_monitor_textures()
    base = json.load(open(os.path.join(MODEL_DIR, "camera_body.json")))
    out = os.path.join(ROOT, "build/preview"); os.makedirs(out, exist_ok=True)
    sheet = Image.new("RGB", (1024, 256 * len(NEW_BODIES)))
    lens = build_lens_std()
    for i, (key, fn) in enumerate(NEW_BODIES.items()):
        m = fn()
        m.save("rig/camera_body_%s_base" % key)
        item = dict(base)
        item["textures"] = {"particle": base["textures"]["particle"]}
        with open(os.path.join(MODEL_DIR, "camera_body_%s.json" % key), "w") as f:
            json.dump(item, f, indent=2)
        rig = [(m, (0, 0, 0)), (lens, offset("lens", LA), SOCKETS["lens"], 0.9)]
        for j, ang in enumerate(([20, 30, 0], [15, 150, 0], [20, -60, 0], [70, 30, 0])):
            sheet.paste(render(rig if j != 1 else [(m, (0, 0, 0))], ang, size=256), (j * 256, i * 256))
    sheet.save(os.path.join(out, "bodies.png"))



# ==============================================================================================
# 1.6.0: SD 카드 · 앨범 스프라이트, 노트북 블록, 인화 사진 모델, 사진 보조 텍스처
def make_photo_assets():
    # SD 카드 3종: 모서리 잘린 카드 + 금속 단자 + 색 라벨
    for name, body, label, stripe in (("sd_card_16", (40, 44, 52), (60, 120, 210), (230, 232, 236)),
                                      ("sd_card_64", (24, 24, 28), (200, 50, 50), (240, 240, 240)),
                                      ("sd_card_256", (30, 28, 24), (214, 170, 60), (250, 236, 190))):
        a = _sprite()
        for y in range(2, 15):
            for x in range(4, 13):
                if y < 4 and x > 10 - (y - 2):
                    continue
                _px(a, x, y, body)
        for x in (5, 6, 7, 8, 9):
            for y in (2, 3):
                if not (y < 4 and x > 10 - (y - 2)):
                    _px(a, x, y, (205, 175, 80))
        for y in range(6, 13):
            for x in range(5, 12):
                _px(a, x, y, label)
        for x in range(5, 12):
            _px(a, x, 9, stripe)
        _px(a, 12, 7, (150, 150, 150)); _px(a, 12, 8, (150, 150, 150))
        _outline(a, (12, 12, 14))
        save_sprite(name, a)
    # 앨범: 갈색 가죽 표지 + 꽂힌 사진 + 실 제본
    a = _sprite()
    for y in range(2, 14):
        for x in range(3, 14):
            _px(a, x, y, (112 - (x == 3) * 30, 72 - (x == 3) * 20, 46 - (x == 3) * 12))
    for y in range(5, 10):
        for x in range(6, 12):
            _px(a, x, y, (240, 240, 236))
    for y in range(6, 9):
        for x in range(7, 11):
            _px(a, x, y, (90 + (y - 6) * 30, 150 - (y - 6) * 20, 190 - (y - 6) * 50))
    for y in range(3, 13, 2):
        _px(a, 4, y, (220, 210, 190))
    _outline(a, (40, 24, 16))
    save_sprite("photo_album", a)

    mdir = os.path.join(ASSETS, "textures/misc"); os.makedirs(mdir, exist_ok=True)
    p = solid(32, 32, (238, 236, 230), noise=2.0, seed=601)
    Image.fromarray(finish(p), "RGBA").save(os.path.join(mdir, "photo_back.png"))
    l = solid(48, 32, (34, 37, 42), noise=1.0, seed=602)
    for i, x in enumerate((18, 23, 28)):
        l[15:18, x:x + 3, :3] = 120 + i * 30
    Image.fromarray(finish(l), "RGBA").save(os.path.join(mdir, "photo_loading.png"))

    # 인화 사진 아이템 모델 (builtin, 앞면 +Z)
    with open(os.path.join(MODEL_DIR, "photo_print.json"), "w") as f:
        json.dump({"parent": "builtin/entity", "gui_light": "front",
                   "textures": {"particle": f"{NS}:item/photo_album"},
                   "display": {
                       "gui": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]},
                       "ground": {"rotation": [0, 0, 0], "translation": [0, 2, 0], "scale": [0.5, 0.5, 0.5]},
                       "fixed": {"rotation": [0, 180, 0], "translation": [0, 0, 0], "scale": [1.5, 1.5, 1.5]},
                       "head": {"rotation": [0, 180, 0], "translation": [0, 13, 7], "scale": [1, 1, 1]},
                       "thirdperson_righthand": {"rotation": [0, 0, 0], "translation": [0, 3, 1], "scale": [0.55, 0.55, 0.55]},
                       "thirdperson_lefthand": {"rotation": [0, 0, 0], "translation": [0, 3, 1], "scale": [0.55, 0.55, 0.55]},
                       "firstperson_righthand": {"rotation": [0, -90, 25], "translation": [1.13, 3.2, 1.13], "scale": [0.68, 0.68, 0.68]},
                       "firstperson_lefthand": {"rotation": [0, 90, -25], "translation": [1.13, 3.2, 1.13], "scale": [0.68, 0.68, 0.68]}}},
                  f, indent=2)

    # 노트북 블록 텍스처
    save_block_tex("lt_shell", solid(16, 16, (150, 154, 160), noise=2.0, seed=610))
    k = solid(16, 16, (150, 154, 160), noise=1.5, seed=611)
    for ry in range(1, 8, 2):
        for rx in range(1, 15, 2):
            k[ry, rx, :3] = (34, 36, 40)
    k[2:3, 4:12:1, :3] = (34, 36, 40) if False else k[2:3, 4:12, :3]
    k[7, 4:12, :3] = (34, 36, 40)
    k[10:15, 5:11, :3] = (128, 132, 138)                                # 트랙패드
    save_block_tex("lt_keys", k)
    sc = solid(32, 32, (14, 16, 20), noise=0.5, seed=612)
    sc[0:3, :, :3] = (30, 34, 40)
    rng = np.random.default_rng(9)
    for r in range(3):
        for c in range(4):
            x0, y0 = 2 + c * 7, 5 + r * 8
            col = rng.integers(60, 200, 3)
            sc[y0:y0 + 5, x0:x0 + 6, :3] = col
            sc[y0 + 3:y0 + 5, x0:x0 + 6, :3] = col * 0.6
    sc[29:31, 2:30, :3] = (60, 66, 74)
    save_block_tex("lt_screen", sc)
    save_block_tex("lt_lid", solid(16, 16, (138, 142, 148), noise=1.5, seed=613))


def build_laptop():
    m = Model("photo_laptop")
    m.box([1.0, 0.0, 2.0], [15.0, 1.2, 13.0], "lt_shell", over={"up": ("lt_keys", [0, 0, 16, 16])})
    lid_rot = {"origin": [8, 1.2, 12.5], "axis": "x", "angle": 22.5}
    m.box([1.0, 1.2, 12.0], [15.0, 10.6, 12.9], "lt_lid", rot=lid_rot, over={"north": ("lt_screen", [0, 0, 16, 16])})
    m.box([1.4, 1.2, 12.9], [14.6, 1.6, 13.0], "lt_shell")
    return m


def save_photo_assets():
    make_textures()
    make_photo_assets()
    m = build_laptop()
    bdir = os.path.join(ASSETS, "models/block"); os.makedirs(bdir, exist_ok=True)
    d = m.json(particle=f"{NS}:block/lt_shell")
    d["display"] = {
        "gui": {"rotation": [30, 225, 0], "translation": [0, 0, 0], "scale": [0.625] * 3},
        "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.25] * 3},
        "fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [0.5] * 3},
        "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [0.375] * 3},
        "firstperson_righthand": {"rotation": [0, 45, 0], "translation": [0, 0, 0], "scale": [0.4] * 3},
        "firstperson_lefthand": {"rotation": [0, 225, 0], "translation": [0, 0, 0], "scale": [0.4] * 3},
    }
    with open(os.path.join(bdir, "photo_laptop.json"), "w") as f:
        json.dump(d, f, indent=1)
    with open(os.path.join(MODEL_DIR, "photo_laptop.json"), "w") as f:
        json.dump({"parent": f"{NS}:block/photo_laptop"}, f, indent=2)
    bs = os.path.join(ASSETS, "blockstates"); os.makedirs(bs, exist_ok=True)
    with open(os.path.join(bs, "photo_laptop.json"), "w") as f:
        json.dump({"variants": {f"facing={k}": ({"model": f"{NS}:block/photo_laptop", "y": v} if v else
                                              {"model": f"{NS}:block/photo_laptop"})
                                for k, v in (("north", 0), ("east", 90), ("south", 180), ("west", 270))}}, f, indent=2)
    out = os.path.join(ROOT, "build/preview"); os.makedirs(out, exist_ok=True)
    render([(m, (0, 0, 0))], [25, 200, 0], size=256).save(os.path.join(out, "laptop.png"))


if __name__ == "__main__" and "--photo" in sys.argv:
    save_photo_assets()


# ==============================================================================================
# 1.7.0: 부품 13종 추가 (렌즈 5 · 플래시/마이크 2 · 그립 2 · 필터 3 · 7" 모니터)
def make_more_textures():
    a = solid(32, 32, (128, 84, 50), noise=4.0, seed=701)                  # 호두나무 그립
    yy, xx = np.mgrid[0:32, 0:32].astype(np.float32)
    a[..., :3] += (np.sin(xx * 0.55 + np.sin(yy * 0.21) * 2.4) * 14)[..., None] * np.array([1.0, 0.7, 0.45])
    save_tex("wood", a)
    save_tex("softbox", solid(16, 16, (236, 236, 232), noise=1.5, seed=702))
    f = solid(16, 16, (70, 72, 76), noise=10.0, seed=703)                  # 마이크 폼 윈드스크린
    save_tex("foam", f)
    save_tex("mic_body", solid(16, 16, (38, 39, 42), noise=1.2, seed=704))
    save_tex("gimbal", solid(16, 16, (30, 31, 34), noise=1.5, seed=705))
    a = solid(32, 16, (30, 31, 34), noise=1.0, seed=706)                   # 짐벌 손잡이 버튼판
    a[4:12, 10:22, :3] = (52, 54, 58); a[6:10, 14:18, :3] = (200, 40, 40)
    save_tex("gimbal_panel", a)

    def filt(name, base, rings, alpha=255, dots=False):
        def fn(r, th):
            c = glass(r, base, rings, 1.0)
            if dots:
                d = ((np.sin(r * 90) * np.sin(th * 23)) > 0.92).astype(np.float32) * 40
                c = [c[i] + d for i in range(3)]
            return c + [np.full_like(r, alpha)]
        radial_tex(name, 64, fn)
    filt("filter_mist", (54, 56, 60), [(0.6, 0.12, (80, 82, 88)), (0.25, 0.1, (66, 68, 72))], dots=True)
    filt("filter_vnd", (16, 16, 18), [(0.75, 0.1, (34, 30, 40)), (0.3, 0.12, (10, 10, 12))])
    filt("filter_red", (150, 18, 20), [(0.6, 0.1, (190, 40, 40)), (0.25, 0.08, (120, 10, 14))])
    filt("anamorphic_front", (12, 16, 30), [(0.75, 0.06, (40, 60, 120)), (0.4, 0.08, (70, 46, 110))])


def _lens_seg(m):
    cx, cy, az = LA
    return lambda d0, d1, rmm, tex, **kw: m.cyl("z", cx, cy, rmm * MM, zc(az, d1), zc(az, d0), tex, **kw)


def build_lens_24_70():
    """풀프레임 표준 줌 24-70mm F2.8 (87.6×136mm, 82mm 필터) + 꽃잎 후드."""
    m = Model("lens_24_70")
    cx, cy, az = LA
    lens_common(m)
    seg = _lens_seg(m)
    seg(2.5, 12.0, 38.0, "lens_barrel", cap_hi="lens_barrel")
    seg(12.0, 46.0, 43.8, "lens_rib_coarse", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(46.0, 70.0, 43.4, "lens_barrel", cap_lo="lens_barrel")
    seg(70.0, 100.0, 43.8, "lens_rib_fine", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(100.0, 126.0, 43.0, "lens_barrel", cap_lo="lens_front")
    hz = lambda d: zc(az, d)
    petal = {0: 142, 22.5: 144, 45: 150, 67.5: 156, 90: 158}

    def pf(a):
        a = a % 180
        a = 180 - a if a > 90 else a
        return hz(petal[min(petal, key=lambda k: abs(k - a))])
    m.tube_z(cx, cy, 46.0 * MM, 1.6 * MM, hz(116), pf, "hood_outer", "hood_inner", "hood_outer")
    m.box([cx + 43.4 * MM - 0.02, cy - 0.25, zc(az, 58) - 0.3], [cx + 43.4 * MM + 0.05, cy + 0.25, zc(az, 58) + 0.3],
          "accent_orange", skip=("west",))
    return m


def build_lens_135():
    """135mm F1.8 망원 단렌즈 (89.5×127mm, 82mm 필터) + 둥근 후드."""
    m = Model("lens_135")
    cx, cy, az = LA
    lens_common(m)
    seg = _lens_seg(m)
    seg(2.5, 14.0, 38.0, "lens_barrel", cap_hi="lens_barrel")
    seg(14.0, 40.0, 44.7, "lens_barrel", cap_hi="lens_barrel")
    seg(40.0, 88.0, 44.9, "lens_rib_fine", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(88.0, 127.0, 44.2, "lens_barrel", cap_lo="lens_front")
    m.tube_z(cx, cy, 47.0 * MM, 1.6 * MM, zc(az, 118), lambda a: zc(az, 170), "hood_outer", "hood_inner", "hood_outer")
    m.box([cx + 44.7 * MM - 0.02, cy - 0.3, zc(az, 26) - 0.3], [cx + 44.7 * MM + 0.06, cy + 0.3, zc(az, 26) + 0.3],
          "badge_silver", skip=("west",))
    return m


def build_lens_tilt_shift():
    """24mm 틸트·시프트 (틸트 손잡이·시프트 레일, 큰 볼록 앞알)."""
    m = Model("lens_tilt_shift")
    cx, cy, az = LA
    lens_common(m)
    seg = _lens_seg(m)
    seg(2.5, 14.0, 34.0, "lens_barrel", cap_hi="lens_barrel")
    m.box([cx - 36 * MM, cy - 40 * MM, zc(az, 30)], [cx + 36 * MM, cy + 40 * MM, zc(az, 14)], "metal_dark")    # 틸트 블록
    m.cyl("x", cy, zc(az, 22), 0.75, cx + 36 * MM, cx + 36 * MM + 1.0, "knurl", cap_hi="dial_cap", segs=8)    # 틸트 손잡이
    m.cyl("y", cx, zc(az, 22), 0.6, cy + 40 * MM, cy + 40 * MM + 0.9, "knurl", cap_hi="dial_cap", segs=8)     # 시프트 손잡이
    m.box([cx - 0.3, cy - 40 * MM - 0.2, zc(az, 29)], [cx + 0.3, cy - 40 * MM, zc(az, 15)], "metal_silver")   # 레일 눈금
    seg(30.0, 70.0, 41.0, "lens_rib_fine", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(70.0, 88.0, 41.0, "lens_barrel", cap_lo="lens_barrel")
    seg(88.0, 96.0, 38.0, "lens_barrel", cap_lo="lens_front")
    seg(96.0, 101.0, 32.0, "lens_barrel", cap_lo="lens_front")
    return m


def build_lens_anamorphic():
    """50mm 아나모픽 시네 렌즈 (기어 링 하우징 + 가로로 긴 앞 유리)."""
    m = Model("lens_anamorphic")
    cx, cy, az = LA
    lens_common(m)
    seg = _lens_seg(m)
    seg(2.5, 10.0, 36.0, "lens_barrel", cap_hi="lens_barrel")
    seg(10.0, 34.0, 41.0, "lens_rib_coarse", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(3.0, 1.0))
    seg(34.0, 44.0, 39.0, "lens_barrel", cap_lo="lens_barrel")
    seg(44.0, 66.0, 41.0, "lens_rib_coarse", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(3.0, 1.0))
    m.rbox([cx - 40 * MM, cy - 26 * MM, zc(az, 88)], [cx + 40 * MM, cy + 26 * MM, zc(az, 66)], 0.4, "lens_barrel", axis="z",
           over={"north": ("anamorphic_front", [0, 0, 16, 16])})
    m.box([cx - 40 * MM - 0.04, cy - 0.25, zc(az, 80)], [cx - 40 * MM, cy + 0.25, zc(az, 72)], "accent_orange", faces=("west",))
    return m


def build_lens_helios():
    """빈티지 58mm F2 수동 렌즈 + 어댑터 (은색 조리개 링)."""
    m = Model("lens_helios")
    lens_common(m)
    seg = _lens_seg(m)
    seg(2.5, 9.0, 30.0, "metal_silver", cap_hi="metal_silver")
    seg(9.0, 40.0, 30.5, "lens_rib_fine", cap_hi="metal_silver", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(40.0, 50.0, 31.0, "metal_silver", cap_lo="metal_silver")
    seg(50.0, 58.0, 30.0, "knurl", cap_lo="lens_barrel")
    seg(58.0, 64.0, 28.5, "lens_barrel", cap_lo="lens_front")
    return m


def build_flash_softbox():
    """스피드라이트 + 접이식 미니 소프트박스 (헤드 앞을 흰 천 상자로 덮음)."""
    m = build_flash_speedlite()
    m.name = "flash_softbox"
    cx, y0, cz = FA
    W = 62 * MM / 2
    yb1 = y0 + 1.0 + 66 * MM
    hy0, hy1 = yb1 + 0.9, yb1 + 0.9 + 38 * MM
    hz0 = cz - 3.9
    m.box([cx - W - 1.4, hy0 - 1.0, hz0 - 3.2], [cx + W + 1.4, hy1 + 1.0, hz0 - 0.1], "softbox",
          over={"south": ("hood_inner", [0, 0, 16, 16])})
    m.box([cx - W - 0.1, hy0 - 0.1, hz0 - 0.1], [cx + W + 0.1, hy1 + 0.1, hz0 + 0.6], "rubber")
    return m


def build_mic_shotgun():
    """샷건 마이크 (쇼크 마운트 + 폼 윈드스크린), 핫슈. 앞(-Z)을 향함."""
    m = Model("mic_shotgun")
    cx, y0, cz = FA
    flash_foot(m)
    m.box([cx - 0.35, y0 + 1.0, cz - 0.35], [cx + 0.35, y0 + 2.0, cz + 0.35], "metal_dark")
    yc = y0 + 3.0
    for z in (cz - 1.4, cz + 1.6):                                                   # 쇼크 마운트 링 2개
        m.cyl("z", cx, yc, 1.45, z - 0.25, z + 0.25, "rubber", cap_lo="rubber", cap_hi="rubber")
    m.box([cx - 0.3, y0 + 1.9, cz - 1.6], [cx + 0.3, yc - 1.2, cz + 1.8], "metal_dark")
    m.cyl("z", cx, yc, 0.85, cz - 3.5, cz + 3.6, "mic_body", cap_hi="metal_dark")
    m.cyl("z", cx, yc, 1.25, cz - 13.0, cz - 3.5, "foam", cap_lo="foam", cap_hi="foam")
    return m


def build_grip_gimbal():
    """3축 핸드헬드 짐벌 (바디 아래 퀵릴리즈 → 틸트·롤 모터 → 세로 손잡이). 바디 좌표, 크게 줄여 씀."""
    m = Model("grip_gimbal")
    m.box([2.0, 3.1, 6.2], [13.5, 4.0, 9.8], "metal_dark")                          # 퀵릴리즈 판
    m.box([13.5, 3.1, 7.0], [16.8, 4.0, 9.0], "gimbal")                             # 판 → 틸트 모터 팔
    m.cyl("x", 8.0, 8.0, 1.6, 16.8, 18.0, "gimbal", cap_lo="dial_cap", cap_hi="dial_cap")   # 틸트 모터 (오른쪽)
    m.box([16.9, -2.0, 7.2], [17.9, 8.0, 8.8], "gimbal")                            # 세로 팔
    m.box([7.0, -3.0, 7.2], [17.9, -2.0, 8.8], "gimbal")                            # 아래 가로 팔
    m.cyl("z", 7.8, -2.5, 1.7, 8.8, 10.2, "gimbal", cap_lo="dial_cap", cap_hi="dial_cap")   # 롤 모터 (뒤)
    m.cyl("y", 7.8, 9.5, 1.5, -6.0, -3.6, "gimbal", cap_hi="dial_cap", cap_lo="dial_cap")    # 팬 모터
    m.rbox([6.4, -15.5, 8.1], [9.2, -6.0, 10.9], 0.5, "rubber", axis="y", over={"south": ("gimbal_panel", [0, 0, 16, 16])})
    m.cyl("y", 7.8, 9.5, 1.6, -15.9, -15.5, "metal_dark", cap_lo="dial_cap")
    return m


def build_grip_wood():
    """호두나무 핸드 그립 (아래 판 + 오른쪽 그립을 감싸는 나무)."""
    m = Model("grip_wood")
    m.box([0.8, 3.35, 6.3], [16.2, 4.0, 9.7], "metal_dark")
    m.rbox([11.7, 3.35, 2.6], [16.5, 11.2, 6.25], 0.6, "wood", axis="y")
    m.rbox([12.0, 3.35, 2.2], [16.2, 10.9, 2.6], 0.5, "wood", axis="y", skip=("south",))
    m.box([16.2, 3.35, 6.25], [16.5, 9.0, 9.7], "wood")
    m.cyl("y", 8.0, 8.0, 0.8, 3.05, 3.35, "knurl", cap_lo="dial_cap")
    return m


MORE_LENS_FILTER = {   # 마운트 → 필터 나사산 (px), 필터 배율 (55mm 기준)
    "lens_24_70": (126 * MM, 1.49), "lens_135": (127 * MM, 1.49), "lens_tilt_shift": (101 * MM, 1.45),
    "lens_anamorphic": (88 * MM, 1.0), "lens_helios": (64 * MM, 0.89),
}


def more_parts():
    make_more_textures()
    make_monitor_textures()
    return {
        "lens_24_70": (build_lens_24_70(), "lens"),
        "lens_135": (build_lens_135(), "lens"),
        "lens_tilt_shift": (build_lens_tilt_shift(), "lens"),
        "lens_anamorphic": (build_lens_anamorphic(), "lens"),
        "lens_helios": (build_lens_helios(), "lens"),
        "flash_softbox": (build_flash_softbox(), "flash"),
        "mic_shotgun": (build_mic_shotgun(), "flash"),
        "grip_gimbal": (build_grip_gimbal(), "grip"),
        "grip_wood": (build_grip_wood(), "grip"),
        "filter_mist": (build_filter("filter_mist", "filter_mist"), "filter"),
        "filter_vnd": (build_filter("filter_vnd", "filter_vnd", cpl=True), "filter"),
        "filter_red": (build_filter("filter_red", "filter_red"), "filter"),
        "monitor_7in": (build_monitor_field("monitor_7in", 178 * MM, 118 * MM, 24 * MM, hood=6.5), "monitor"),
    }


if __name__ == "__main__" and "--more" in sys.argv:
    make_textures()
    make_extra_textures()
    parts = more_parts()
    out = os.path.join(ROOT, "build/preview"); os.makedirs(out, exist_ok=True)
    sheet = Image.new("RGB", (5 * 200, 3 * 200), (240, 240, 240))
    for i, (name, (m, slot)) in enumerate(parts.items()):
        m.save("rig/" + name)
        gui_rot = {"lens": (25, 155, 0), "filter": (20, 160, 0), "monitor": (25, 35, 0)}.get(slot, (25, 215, 0))
        with open(os.path.join(MODEL_DIR, name + ".json"), "w") as f:
            json.dump({"parent": f"{NS}:item/rig/{name}", "display": part_display(m, gui_rot=gui_rot)}, f, indent=2)
        ang = [25, 155, 0] if slot in ("lens", "filter") else [25, 215, 0] if slot != "monitor" else [20, 30, 0]
        sheet.paste(render([(m, (0, 0, 0))], ang, size=200), ((i % 5) * 200, (i // 5) * 200))
    sheet.save(os.path.join(out, "more_parts.png"))
    body = build_body()
    rig = [(body, (0, 0, 0)), (parts["lens_24_70"][0], offset("lens", LA), SOCKETS["lens"], 0.8),
           (parts["mic_shotgun"][0], offset("flash", FA), SOCKETS["flash"], 0.7),
           (parts["grip_gimbal"][0], (0, 0, 0), (7.2, 4.0, 8.0), 0.8)]
    rig2 = [(body, (0, 0, 0)), (parts["lens_anamorphic"][0], offset("lens", LA), SOCKETS["lens"], 0.85),
            (parts["flash_softbox"][0], offset("flash", FA), SOCKETS["flash"], 0.55),
            (parts["grip_wood"][0], (0, 0, 0))]
    W = Image.new("RGB", (1024, 512))
    W.paste(render(rig, [15, 140, 0], size=512), (0, 0)); W.paste(render(rig2, [15, 140, 0], size=512), (512, 0))
    W.save(os.path.join(out, "more_rigs.png"))
```

## `tools/gen_sounds.py`

```python
#!/usr/bin/env python3
"""Synthesises the six ShutterRig sound events (mono OGG, 44.1 kHz) with numpy + ffmpeg."""
import os, subprocess, tempfile, wave
import numpy as np

SR = 44100
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "src/main/resources/assets/shutter_rig/sounds")
rng = np.random.default_rng(7)


def t(sec):
    return np.arange(int(SR * sec)) / SR


def bandpass(x, lo, hi):
    X = np.fft.rfft(x)
    f = np.fft.rfftfreq(len(x), 1 / SR)
    X[(f < lo) | (f > hi)] = 0
    return np.fft.irfft(X, len(x))


def env(n, attack, decay):
    tt = np.arange(n) / SR
    a = np.clip(tt / max(attack, 1e-4), 0, 1)
    return a * np.exp(-tt / decay)


def place(buf, sig, at):
    i = int(at * SR)
    end = min(len(buf), i + len(sig))
    buf[i:end] += sig[:end - i]


def click(strength=1.0, ring=3400, body=180):
    n = int(SR * 0.09)
    tt = np.arange(n) / SR
    noise = bandpass(rng.normal(0, 1, n), 1800, 9000) * env(n, 0.0004, 0.006)
    thump = np.sin(2 * np.pi * body * tt) * env(n, 0.0008, 0.018) * 0.8
    metal = (np.sin(2 * np.pi * ring * tt) + 0.5 * np.sin(2 * np.pi * ring * 1.47 * tt)) * env(n, 0.0005, 0.025) * 0.18
    return (noise * 1.2 + thump + metal) * strength


def normalise(x, peak=0.89):
    x = x - np.mean(x)
    return x / (np.max(np.abs(x)) + 1e-9) * peak


def fade(x, ms=6):
    n = int(SR * ms / 1000)
    x[-n:] *= np.linspace(1, 0, n)
    return x


def shutter_click():
    b = np.zeros(int(SR * 0.22))
    place(b, click(0.8, 3300, 170), 0.004)
    place(b, click(1.0, 3600, 150), 0.052)
    place(b, bandpass(rng.normal(0, 1, int(SR * 0.05)), 400, 2500) * env(int(SR * 0.05), 0.002, 0.012) * 0.25, 0.05)
    return fade(normalise(b))


def focus_beep():
    b = np.zeros(int(SR * 0.2))
    for at in (0.0, 0.09):
        tt = t(0.055)
        tone = np.sin(2 * np.pi * 2730 * tt) + 0.18 * np.sin(2 * np.pi * 8190 * tt)
        e = np.clip(tt / 0.003, 0, 1) * np.clip((0.055 - tt) / 0.006, 0, 1)
        place(b, tone * e, at)
    return fade(normalise(b, 0.6))


def lens_zoom():
    d = 0.36
    tt = t(d)
    f = 210 + 60 * tt / d
    ph = 2 * np.pi * np.cumsum(f) / SR
    saw = sum(np.sin(k * ph) / k for k in range(1, 9))
    gear = 0.6 + 0.4 * (np.sin(2 * np.pi * 58 * tt) > 0)
    hiss = bandpass(rng.normal(0, 1, len(tt)), 2500, 7000) * 0.25
    e = np.clip(tt / 0.04, 0, 1) * np.clip((d - tt) / 0.06, 0, 1)
    return fade(normalise((saw * 0.5 * gear + hiss) * e, 0.55))


def capacitor_whine():
    d = 1.35
    tt = t(d)
    f = 1800 * (9600 / 1800) ** (np.clip(tt / 1.15, 0, 1) ** 0.8)
    f = f * (1 + 0.004 * np.sin(2 * np.pi * 7 * tt))
    ph = 2 * np.pi * np.cumsum(f) / SR
    tone = np.sin(ph) + 0.12 * np.sin(2 * ph)
    e = np.clip(tt / 0.15, 0, 1) * (0.35 + 0.65 * np.clip(tt / 0.9, 0, 1)) * np.clip((d - tt) / 0.08, 0, 1)
    b = tone * e * 0.7
    pip = np.zeros_like(b)
    for at, fr in ((1.16, 3200), (1.24, 4300)):
        ptt = t(0.05)
        place(pip, np.sin(2 * np.pi * fr * ptt) * np.clip((0.05 - ptt) / 0.01, 0, 1) * 0.5, at)
    return fade(normalise(b + pip, 0.5))


def bulb_burst():
    d = 1.15
    n = int(SR * d)
    b = np.zeros(n)
    place(b, click(0.9, 3100, 160), 0.0)
    tt = t(0.7)
    f = 72 * np.exp(-tt * 1.2)
    whomp = np.sin(2 * np.pi * np.cumsum(f) / SR) * env(len(tt), 0.006, 0.22) * 1.1
    place(b, whomp, 0.03)
    pop = bandpass(rng.normal(0, 1, int(SR * 0.4)), 3000, 16000) * env(int(SR * 0.4), 0.001, 0.07) * 0.9
    place(b, pop, 0.03)
    tt = t(0.9)
    shimmer = sum(np.sin(2 * np.pi * fr * tt + rng.random() * 6) for fr in (5200, 6630, 7810, 9400, 11050))
    place(b, shimmer * env(len(tt), 0.02, 0.25) * 0.08, 0.05)
    place(b, click(1.0, 3700, 140), 0.92)
    return fade(normalise(b))


def attachment_snap():
    b = np.zeros(int(SR * 0.24))
    tt = t(0.07)
    rub = bandpass(rng.normal(0, 1, len(tt)), 900, 3200) * np.clip(tt / 0.05, 0, 1) * 0.35
    place(b, rub, 0.0)
    n = int(SR * 0.12)
    tt = np.arange(n) / SR
    snap = bandpass(rng.normal(0, 1, n), 2500, 12000) * env(n, 0.0003, 0.003) * 1.4
    ring = (np.sin(2 * np.pi * 4200 * tt) + 0.6 * np.sin(2 * np.pi * 6120 * tt)) * env(n, 0.0004, 0.035) * 0.3
    body = np.sin(2 * np.pi * 240 * tt) * env(n, 0.0005, 0.02) * 0.5
    place(b, snap + ring + body, 0.075)
    return fade(normalise(b, 0.8))


SOUNDS = {
    "shutter_click": shutter_click, "shutter_focus_beep": focus_beep, "lens_zoom": lens_zoom,
    "flash_capacitor_whine": capacitor_whine, "bulb_exposure_burst": bulb_burst, "attachment_snap": attachment_snap,
}


def main():
    os.makedirs(OUT, exist_ok=True)
    for name, fn in SOUNDS.items():
        x = fn()
        pcm = (np.clip(x, -1, 1) * 32767).astype(np.int16)
        with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as tmp:
            with wave.open(tmp.name, "wb") as w:
                w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR); w.writeframes(pcm.tobytes())
            subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", tmp.name, "-ac", "1", "-c:a", "libvorbis",
                            "-q:a", "6", os.path.join(OUT, name + ".ogg")], check=True)
            os.unlink(tmp.name)
        print(name, f"{len(x) / SR:.2f}s")


if __name__ == "__main__":
    main()
```
