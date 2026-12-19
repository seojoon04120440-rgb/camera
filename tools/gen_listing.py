#!/usr/bin/env python3
"""SOURCE_LISTING.md: 전체 소스를 요청 순서대로 한 문서에 모음."""
import os
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
os.chdir(ROOT)
J = "src/main/java/com/shutter_rig/"; C = "src/client/java/com/shutter_rig/client/"; M = "src/client/java/com/shutter_rig/mixin/client/"
R = "src/main/resources/assets/shutter_rig/"
order = ["gradle.properties", "build.gradle", "settings.gradle", "src/main/resources/fabric.mod.json", "src/client/resources/shutter_rig.client.mixins.json"]
order += [J + f + ".java" for f in ["ShutterRigMod", "ModSounds", "ModItems", "AttachmentSlot", "RigState", "ModPackets", "CameraBodyItem",
                                    "AttachmentItem", "ShutterCaptureHandler", "FrameMath", "PartPlacement", "ModBlocks", "workbench/OpticsWorkbenchBlock",
                                    "workbench/WorkbenchScreenHandler", "workbench/WorkbenchRecipes"]]
order += [C + f + ".java" for f in ["ShutterRigClient", "ClientRigHud", "RigAttachmentScreen", "ClientRigState", "CameraBodyRenderer",
                                    "WorkbenchScreen", "PhotoCapture", "CaptureEffects", "FocusBracketParticle", "anim/CameraAnimations",
                                    "anim/CameraPoseAnimation", "anim/CameraPoses"]]
order += [M + f + ".java" for f in ["GameRendererMixin", "MinecraftClientMixin", "MouseMixin"]]
order += [R + "sounds.json", R + "models/item/camera_body.json"]
order += [R + "models/item/" + n + ".json" for n in ["lens_sigma_18_50", "lens_telephoto", "lens_wide", "lens_macro", "flash_speedlite",
                                                     "flash_mini", "grip_shooting", "grip_cage", "finder_loupe", "finder_eyecup", "lens_element"]]
order += [R + "particles/focus_bracket.json"]
for d, _, fs in sorted(os.walk("src/main/resources/data/shutter_rig/recipes")):
    order += [os.path.join(d, f) for f in sorted(fs)]
order += [R + "lang/en_us.json", R + "lang/ko_kr.json", "tools/gen_poses.py", "tools/gen_recipes.py", "tools/gen_assets.py", "tools/gen_sounds.py"]
lang = {".java": "java", ".json": "json", ".gradle": "groovy", ".properties": "properties", ".py": "python"}
out = ["# ShutterRig 전체 소스 (요청한 출력 순서)\n",
       "형상 JSON(`models/item/rig/*.json`)은 수천 줄이라 펼치지 않고, 그것을 만드는 `tools/gen_assets.py` 를 실었습니다. "
       "재료 아이템 모델은 모두 `lens_element.json` 과 같은 형식(item/generated)입니다.\n"]
for p in order:
    out.append(f"\n## `{p}`\n\n```{lang.get(os.path.splitext(p)[1], '')}\n" + open(p, encoding="utf-8").read().rstrip() + "\n```\n")
open("SOURCE_LISTING.md", "w", encoding="utf-8").write("".join(out))
print(len(order), "files")
