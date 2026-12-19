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
