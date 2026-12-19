# ShutterRig: Frame-Capture Arsenal (셔터리그)

전술 광학 카메라 무기 모드. 렌즈·플래시·그립·뷰파인더를 언제든 바꿔 끼우는 모듈형 카메라로
**프레임 안에 찍힌 대상**을 판정합니다 (투사체·레이저 없음, XP 소모·내구도 패널티 없음).
J 키로 **사진 모드**로 바꾸면 실제 스크린샷이 찍혀 저장됩니다.

| 항목 | 값 |
|---|---|
| Minecraft | 1.20.1 |
| Loader | Fabric Loader ≥ 0.15.11 + Fabric API 0.92.2+1.20.1 |
| Mappings | Yarn 1.20.1+build.10 |
| Java | 17 (Loom 1.5.4 / Gradle 8.5) |
| 포함 라이브러리 | playerAnimator 1.0.2-rc1+1.20 (jar 안에 포함, 따로 설치 불필요) |
| 모드 ID | `shutter_rig` (패키지 `com.shutter_rig`) |

## 조작

| 키 | 동작 |
|---|---|
| 좌클릭 / **R** | 프레임 촬영. 중앙 브라켓 `[ ]` 안 = 크리티컬 + 강경직, 프레임 외곽 = 넉백 (+플래시 있으면 눈부심) |
| 우클릭 홀드 | 뷰파인더 줌: 렌즈 초점거리 그대로의 화각, 레터박스·3분할·AF 박스·노출 정보. **휠 = 줌 링** |
| **G** 홀드 → 떼기 / Shift+우클릭 홀드 → 떼기 | 벌브 장노출 광역 촬영 (노출 게이지 소모, 앞쪽 반구) |
| **C** | 부착물 교체 화면 (드래그로 3D 회전, 1~4 소켓 선택, 마우스 올리면 성능 변화 미리보기) |
| **J** | 공격 / 사진 모드 전환 |

키는 *설정 → 조작 → ShutterRig* 에서 바꿀 수 있습니다. C 는 바닐라 "툴바 저장"(크리에이티브)과 겹칩니다.

### 3인칭 자세 (playerAnimator)
- 들고 있을 때: 양손으로 가슴 앞에 (오른손 그립, 왼손 바디 받침), 렌즈는 살짝 아래, 천천히 숨 고르기
- 우클릭 조준: 오른쪽 눈에 뷰파인더를 대고 양손으로 받침. 위·아래를 보면 그 각도대로, 고개를 돌리면 상체가 따라감
- 벌브: 가슴 높이로 팔을 뻗어 시선 방향으로 내밂
- 셔터를 누르면 짧은 반동 (다른 플레이어에게도 보임)
- 머리·다리는 바닐라 그대로라 걸으면서도 자연스럽고, 웅크려도 어깨가 뜨지 않음
- 자세는 `tools/gen_poses.py` 가 양팔 IK 로 풀어 `CameraPoses.java` 표를 만듭니다

### 사진 모드
- 셔터 = HUD 프레임 영역(렌즈 화각, 3:2)을 그대로 잘라 `.minecraft/screenshots/shutter_rig/SR_날짜_번호.png` 로 저장
- 손·HUD 가 그려지기 전 시점에 찍어 화면이 깨끗합니다. 렌즈별 비네팅, 플래시 장착 시 중앙 필 라이트
- G 또는 Shift+우클릭 홀드 = 장노출: 오래 누를수록 밝게(+최대 2.6EV)
- 찍은 직후 왼쪽 아래 리뷰 썸네일, 채팅의 파일 이름을 누르면 열림

## 부착물

| 슬롯 | 아이템 | 특징 |
|---|---|---|
| 렌즈 | 시그마 18-50mm F2.8 (기본) | 균형형 16→30m |
| | 70-350mm 망원 줌 | 36→72m, 좁은 화각, 중앙 ×2.4 |
| | 10-18mm 초광각 줌 | 넓은 화각, 외곽 넉백 강함, 벌브 반경 12m |
| | 30mm 매크로 | 6m 초근접, 중앙 ×3.0, 경직 3초 |
| 플래시 | 미니 스피드라이트 / 클립온 플래시 | 눈부심 2.5초 / 1.25초, 벌브 충전 가속 |
| 그립 | 슈팅 그립 / 리그 케이지 | 쿨다운 -20% · 중앙 영역 / 넉백·중앙 배율·벌브 반경 |
| 파인더 | 3배 LCD 루페 / 대형 아이컵 | 사거리 +8, 조준 ×1.2, AF 상시 / 사거리 +3, 노출 회복 |

부착물은 실측 비율 그대로면 바디보다 너무 커서, 붙는 지점을 기준으로 줄여 그립니다 (스피드라이트 55%, 미니 플래시 70%, 슈팅 그립 60%, 루페 80%, 아이컵 85%, 망원 80%, 표준·초광각 90%, 매크로 95%, `ModItems` 의 `.scale(...)`).

카메라를 처음 만들면 기본 렌즈가 끼워져 있습니다. 렌즈를 빼면 촬영할 수 없습니다.

## 만들기

### 광학 작업대 (기본, Create 없어도 됨)
작업대(3x3)에서 **광학 작업대**를 만든 뒤 우클릭하면 TaCZ 제작대처럼 카테고리 → 목록 → 3D 미리보기·재료·제작 화면이 열립니다.
재료는 인벤토리에서 바로 빠지고, Shift+클릭이면 4개씩 만듭니다. 크리에이티브는 재료 없이 제작됩니다.

```
광학 작업대   C 구리 주괴 · A 자수정 조각 · I 철 주괴 · T 제작대 · R 레드스톤
C A C
I T I
I R I
```

| 분류 | 결과 | 재료 |
|---|---|---|
| 부품 | 광학 유리 원판 ×2 | 유리 2, 석영 1 |
| | 렌즈 엘리먼트 | 광학 유리 원판 1, 자수정 조각 1 |
| | 조리개 날 ×4 | 철 주괴 1, 석탄 1 |
| | 초점 헬리코이드 ×2 | 구리 주괴 2, 금 조각 3 |
| | 셔터 유닛 | 철 주괴 2, 조리개 날 4, 레드스톤 2 |
| | 이미지 센서 | 석영 2, 금 주괴 1, 레드스톤 1, 에메랄드 1, 청금석 1 (RGB 컬러 필터) |
| 바디 | 카메라 바디 (기본 렌즈 포함) | 철 6, 구리 2, 셔터 유닛, 이미지 센서, 착색 유리, 다이아몬드, 석탄 2 |
| 렌즈 | 18-50mm | 렌즈 엘리먼트 2, 헬리코이드 1, 조리개 날 2, 철 2, 석탄 1 |
| | 10-18mm 초광각 | 렌즈 엘리먼트 3, 헬리코이드 1, 조리개 날 2, 철 3, 석탄 1 |
| | 70-350mm 망원 | 렌즈 엘리먼트 4, 헬리코이드 2, 조리개 날 2, 철 4, 자수정 2, 석탄 2 |
| | 30mm 매크로 | 렌즈 엘리먼트 2, 헬리코이드 1, 조리개 날 2, 석영 4, 철 1 |
| 플래시 | 스피드라이트 | 발광석 가루 4, 레드스톤 4, 금 1, 구리 2, 철 2, 유리 1, 석탄 1 |
| | 클립온 플래시 | 발광석 가루 2, 레드스톤 2, 구리 1, 철 1, 유리 1 |
| 그립 | 슈팅 그립 | 철 3, 구리 2, 레드스톤 1, 가죽 2 |
| | 리그 케이지 | 철 8, 석탄 2 |
| 파인더 | 3배 LCD 루페 | 렌즈 엘리먼트 1, 철 3, 석탄 2, 가죽 1 |
| | 대형 아이컵 | 가죽 3, 석탄 1 |

레시피는 `src/main/java/com/shutter_rig/workbench/WorkbenchRecipes.java` 한 곳에 있습니다.

### Create 가공 라인 (Create 가 있으면 추가로)
Create 가 설치돼 있으면 아래 기계식 조합기·가공 레시피도 함께 쓸 수 있습니다 (`fabric:load_conditions`).

| 재료 | 만드는 법 |
|---|---|
| 광학 유리 원판 ×2 | 혼합기 (**가열**): 유리 2 + 석영 |
| 렌즈 엘리먼트 | 광학 유리 원판 → **사포 연마** |
| 조리개 날 ×4 | 철판 → **기계톱** |
| 초점 헬리코이드 ×2 | 황동 주괴 → **기계톱** |
| 포컬플레인 셔터 유닛 | **조립 라인** 황동판: [조리개 날 → 레드스톤 → 프레스] ×3 |
| 이미지 센서 | **조립 라인** 연마된 장밋빛 석영: [금판 → 자수정 조각(컬러 필터) → 프레스] ×2 |

기계식 조합기 (N 철판, B 황동판, L 렌즈 엘리먼트, H 헬리코이드, A 조리개 날, P 정밀 기계장치, E 진공관)

```
카메라 바디        표준 렌즈   망원 렌즈   초광각    매크로    스피드라이트  클립온
  . . D . .        N L N       N L N       L L L     Q L Q     G G G         G E G
  N N E N N        H A H       H L H       N L N     Q A Q     N E N         N T N
  G S I P N        N P N       N S N       H A H     H P H     N T N         . B .
  N N C N N        N L N       H A H       N P N     Q L Q     N R N
                   . B .       N P N       . B .     . B .     . B .
                               N L N
                               . B .
D 돌 버튼 · G 착색 유리 · S 셔터 유닛 · I 이미지 센서 · C 황동 케이스
망원 S 망원경 · 매크로 Q 석영 · 플래시 G 유리판, T 발광석(클립온은 발광석 가루), R 레드스톤

슈팅 그립     리그 케이지       LCD 루페          대형 아이컵
. B .         N N N N N         N N N N N         R R R
N C N         N . . . N         N . . . N         R . R
L E L         N . . . N         N N L N N         R G R
L N L         A A A A A         . H L H .
. L .                           . . R . .
C 톱니바퀴 · L 가죽 · A 안산암 합금 · R 가죽 · G 유리판
```

레시피 JSON 은 `tools/gen_recipes.py` 로 다시 만들 수 있습니다.

## 빌드

```
./gradlew build        # build/libs/shutter_rig-1.0.0.jar
```
GitHub 에 올리면 `.github/workflows/build.yml` 이 jar 를 빌드해 아티팩트로 올립니다.

## 구조

```
src/main/java/com/shutter_rig/      공통 (서버에서도 로딩) — 클라이언트 클래스 참조 금지 (Loom split source sets 로 강제)
  ModBlocks            광학 작업대 블록·아이템·화면 핸들러
  workbench/           OpticsWorkbenchBlock, WorkbenchScreenHandler, WorkbenchRecipes
  ShutterRigMod        진입점, 파티클 등록
  ModSounds            사운드 훅 6종
  ModItems             아이템 + 부착물 밸런스 표 + 크리에이티브 탭
  AttachmentSlot       4 슬롯 / 3D 소켓 좌표
  AttachmentItem       부착물 + Spec(성능)
  RigState             NBT 직렬화, 조합 성능 계산, 서버 런타임 상태
  FrameMath            초점거리 → 화각, 프레임 투영 (서버 판정 = 클라 HUD 같은 식)
  ModPackets           C2S 5종 / S2C 2종
  CameraBodyItem       바디 아이템
  ShutterCaptureHandler 서버 판정 (촬영 / 벌브 / 교체 / 모드)
src/client/java/com/shutter_rig/client/
  ShutterRigClient     키, 패킷 수신, 모델 로딩, 등록
  ClientRigState       동기화 값, 줌, AF, 연출 타이머
  ClientRigHud         HUD
  RigAttachmentScreen  부착물 교체 화면
  WorkbenchScreen      광학 작업대 제작 화면
  CameraBodyRenderer   바디 + 파츠 합성 렌더러 (BuiltinItemRenderer)
  PhotoCapture         사진 모드 스크린샷 현상·저장
  CaptureEffects       capture_fx 연출
  FocusBracketParticle "[ + ]" 파티클
  anim/CameraAnimations  playerAnimator 레이어 등록·갱신
  anim/CameraPoseAnimation 들기·조준·벌브·반동 자세 (머리·다리는 바닐라)
  anim/CameraPoses       IK 로 푼 자세표 (생성 파일)
src/client/java/com/shutter_rig/mixin/client/
  GameRendererMixin    렌즈 화각 줌
  MinecraftClientMixin 좌클릭 → 셔터, 블록 부수기 차단
  MouseMixin           휠 = 줌 링, 줌 배율만큼 감도 감소
tools/gen_assets.py    3D 모델(JSON)·텍스처·파티클·아이콘 생성 (--preview 로 미리보기 렌더)
tools/gen_sounds.py    사운드 합성 (numpy + ffmpeg)
tools/gen_recipes.py   레시피 (Create 기계식 조합·가공 라인 + 바닐라 대체)
tools/gen_poses.py     3인칭 자세표 (양팔 IK + rightItem 역산, 미리보기 build/preview/poses.png)
```

### 3D 모델 / 소켓 분리
- `models/item/camera_body.json` = `builtin/entity` + 디스플레이 변환만
- 형상: `models/item/rig/camera_body_base.json` (바디) + `models/item/rig/<부착물>.json` (파츠 10종)
- 렌더러가 장착된 파츠를 `소켓 좌표 - 파츠 앵커` 만큼 옮겨 합성. GUI·액자에서는 조합 크기에 맞춰 자동 축소
- 원통은 16각형(띠 8개 겹침), 후드·아이컵은 패널 16장으로 속이 빈 형태
- 실측 치수 기준 (1px = 7.5mm): 바디 120×66.9×59.7mm, 렌즈 Ø65×74.5mm + 꽃잎 후드, 플래시 62×140×38mm, 슈팅 그립 49.5×173×42mm
- 로고·상표 문자는 그리지 않았습니다

## 아직 게임에서 확인하지 않은 것
이 작업 환경에서는 Minecraft/Fabric Maven 에 접속할 수 없어 실제 컴파일·실행은 못 했습니다.
모든 Minecraft·Fabric API 이름은 Yarn 1.20.1 매핑과 Fabric API 1.20.1 소스에서 하나씩 확인했고,
자바 문법 검사와 모델 JSON 규칙 검사는 통과했습니다. 첫 빌드에서 오류가 나면 로그를 보내 주세요.
3인칭 손 위치, 1인칭 위치·크기, 밸런스 수치는 게임에서 보고 조정이 필요할 수 있습니다.
