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
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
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
                          bounds=([-3.6, -2.2, -1.6, -0.5, -1.0, -3.5], [1.0, 2.2, 1.6, 2.2, 1.0, 0.5]))
        if best is None or r.cost < best.cost:
            best = r
    piv, ang = unpack(best.x)
    miss = float(np.linalg.norm(fist(arm, piv, ang) - target))
    return piv, ang, miss


# 잡는 방식 (CameraPoses.STYLE_* 와 같은 순서). 점은 카메라 모델 좌표 (px, Y 위, 렌즈 -Z, 그립 +X).
#   grip: 오른손 주먹 자리, support: 왼손 주먹 자리 (None = 왼팔은 자연스럽게 내림)
#   hold: (기울기°, 목표 위치, 기준점), aim: "evf" 오른눈 접안 / "lcd" 얼굴 앞으로 내밀기 / "chest" 가슴 높이 모니터 보기 / "front" 팔 뻗기
SIDE_PLATE = np.array([-2.0, 7.0, 8.0])
STYLES = [
    ("standard", dict(grip=CAM_GRIP, support=CAM_LENS_SUPPORT, hold=(18, (-0.6, 6.8, -6.0), "centre"), aim="evf")),
    ("tele", dict(grip=CAM_GRIP, support=np.array([6.6, 4.0, 1.2]), hold=(14, (-0.6, 7.0, -6.4), "centre"), aim="evf")),
    ("supertele", dict(grip=CAM_GRIP, support=np.array([6.8, 3.4, -0.2]), hold=(9, (-0.4, 7.8, -7.0), "centre"), aim="evf", aim_dy=0.6)),
    ("lcd", dict(grip=CAM_GRIP, support=CAM_LENS_SUPPORT, hold=(18, (-0.6, 6.8, -6.0), "centre"), aim="lcd")),
    ("vgrip", dict(grip=np.array([7.2, -2.9, 8.0]), support=np.array([4.6, 3.6, 4.2]), hold=(12, (-0.8, 5.6, -6.6), "centre"), aim="evf", aim_off=2.6)),
    ("gimbal", dict(grip=np.array([7.7, -7.8, 9.2]), support=None, hold=(4, (-1.6, 4.4, -8.4), "centre"), aim="front")),
    ("rig", dict(grip=CAM_GRIP, support=SIDE_PLATE, hold=(16, (-0.6, 6.4, -6.4), "centre"), aim="evf")),
    ("monitor", dict(grip=CAM_GRIP, support=SIDE_PLATE, hold=(10, (-0.6, 5.8, -7.0), "centre"), aim="chest")),
]
LEFT_RELAXED = (np.array([5.0, 2.0, 0.0]), np.array([-0.18, 0.0, -0.1]))


def solve(kind, pitch_deg, breath=0.0, style=STYLES[0][1]):
    th = pitch_deg * D2R
    P = Rx(th)
    torso = (0.0, 0.0, 0.0)
    if kind == "hold":
        tilt, tgt, _ = style["hold"]
        R = Rx((tilt + breath * 2.0) * D2R) @ B
        target = np.array(tgt) + np.array([0.0, breath * 0.35, 0.0])
        anchor = CAM_CENTRE
    elif kind == "aim":
        mode = style["aim"]
        if mode == "evf":
            R = P @ B
            target = (P @ np.append(EYE_R + np.array([0.0, style.get("aim_dy", 0.0), -0.7 - style.get("aim_off", 0.0)]), 1))[:3]
            anchor = CAM_EVF
        elif mode == "lcd":            # 뷰파인더 없는 바디: 얼굴 앞으로 내밀어 뒷면 화면을 봄
            R = P @ Rx(-6 * D2R) @ B
            target = (P @ np.array([-1.0, -0.8, -8.8, 1]))[:3]
            anchor = CAM_CENTRE
        elif mode == "chest":          # 모니터: 가슴 높이로 내리고 위쪽 모니터를 봄
            R = P @ Rx(-4 * D2R) @ B
            target = (P @ np.array([-0.8, 1.6, -8.6, 1]))[:3]
            anchor = CAM_CENTRE
        else:                          # 짐벌: 한 팔로 앞으로 뻗기
            R = P @ B
            target = (P @ np.array([-1.6, 1.0, -10.6, 1]))[:3]
            anchor = CAM_CENTRE
    else:  # bulb: 가슴 높이에서 팔을 뻗어 시선 방향으로 내밀기
        R = P @ B
        target = (P @ np.array([-1.0, 2.2, -8.2, 1]))[:3]
        anchor = CAM_CENTRE
    C = cam_matrix(anchor, target, R)
    grip = (C @ np.append(style["grip"], 1))[:3]
    rp, ra, rmiss = ik("rightArm", REST["rightArm"], grip, (-1.5, -0.2, 0.1))
    if style["support"] is not None:
        support = (C @ np.append(style["support"], 1))[:3]
        lp, la, lmiss = ik("leftArm", REST["leftArm"], support, (-1.5, 0.4, -0.1))
    else:
        lp, la = LEFT_RELAXED
        lmiss = 0.0
    disp = display_matrix(*load_display())
    RI = np.linalg.inv(item_frame(rp, ra)) @ C @ np.linalg.inv(disp)
    ip, iy, ir = euler_zyx(RI)
    item_pos = RI[:3, 3]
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


def write_java(tables, misses):
    def arr(rows, indent="\t\t\t"):
        return (",\n" + indent).join("{" + ", ".join(f"{v:.5f}f" for v in r) + "}" for r in rows)

    def block(key):
        return ",\n\t\t".join("{ // " + name + "\n\t\t\t" + arr(t[key]) + "\n\t\t}" for name, t in tables)
    names = ", ".join(f"STYLE_{name.upper()} = {i}" for i, (name, _) in enumerate(tables))
    src = f"""package com.shutter_rig.client.anim;

/**
 * tools/gen_poses.py 가 IK 로 풀어 만든 자세표 (손으로 고치지 말고 생성기를 다시 돌리세요).
 *
 * <p>잡는 방식(STYLE_*)마다 표가 따로 있습니다. 행 = {{torso, rightArm, leftArm, rightItem}} × {{x, y, z, pitch, yaw, roll}}
 * (px, 라디안, playerAnimator 모델 공간: Y 아래, 앞 -Z, 플레이어 오른쪽 -X). 팔 위치는 서 있을 때 기준 어깨 위치입니다.
 * 최대 손 어긋남: {misses}
 */
public final class CameraPoses {{
	public static final int PARTS = 4;
	public static final int TORSO = 0, RIGHT_ARM = 1, LEFT_ARM = 2, RIGHT_ITEM = 3;
	public static final int {names};
	public static final int STYLES = {len(tables)};
	/** 서 있을 때 바닐라 어깨 위치 (오른팔, 왼팔). */
	public static final float[][] REST_ARM = {{{{-5.0f, 2.0f, 0.0f}}, {{5.0f, 2.0f, 0.0f}}}};
	/** 조준·벌브 표의 시선 피치 (도, 아래가 +). */
	public static final float PITCH_MIN = {PITCHES[0]}f, PITCH_STEP = {PITCHES[1] - PITCHES[0]}f;

	/** 들고 있기: 잡는 방식별 숨 고르기 2키 (들숨/날숨). */
	public static final float[][][] HOLD = {{
		{block("hold")}
	}};

	/** 조준: 잡는 방식별 (EVF 접안 / 얼굴 앞 LCD / 가슴 높이 모니터 / 짐벌 팔 뻗기). */
	public static final float[][][] AIM = {{
		{block("aim")}
	}};

	/** 벌브 장노출: 가슴 높이로 팔을 뻗어 시선 방향으로. */
	public static final float[][][] BULB = {{
		{block("bulb")}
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
def preview(path, poses, titles, extras=None):
    import cv2
    sys.path.insert(0, os.path.dirname(__file__))
    import gen_assets as G
    G.make_textures()
    G.make_extra_textures()
    G.make_monitor_textures()
    G.make_more_textures()
    body = G.build_body()
    lens = G.build_lens_std()
    lens_off = np.array(G.offset("lens", G.LA))
    def faces_of(m, off, pivot=None, scale=1.0):
        out = []
        for el in m.elements:
            for fn, pts, face in G.element_faces(el):
                key = m.textures[face["texture"][1:]].split("/")[-1]
                col = np.asarray(G.TEXTURES[key], float)[..., :3].mean((0, 1))
                q = pts + off
                if pivot is not None:
                    q = np.array(pivot) + scale * (q - np.array(pivot))
                out.append((q, col))
        return out
    base_faces = faces_of(body, np.zeros(3))
    std_lens = faces_of(lens, lens_off)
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
    for ti, ((pose, pitch, C), title) in enumerate(zip(poses, titles)):
        cam_faces = base_faces + (extras[ti](faces_of, G) if extras else std_lens)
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
    tables, misses, prev, extras = [], [], [], []
    import gen_assets as G0

    def part(name, builder, off, pivot, scale):
        return lambda faces_of, G: faces_of(builder(), np.array(off), pivot, scale)

    def lens_part(builder, scale):
        return lambda faces_of, G: faces_of(builder(), np.array(G.offset("lens", G.LA)), G.SOCKETS["lens"], scale)
    look = {
        "standard": [lens_part(lambda: G0.build_lens_std(), 0.9)],
        "tele": [lens_part(lambda: G0.build_lens_tele(), 0.8)],
        "supertele": [lens_part(lambda: G0.build_lens_superzoom(), 0.8)],
        "lcd": [lens_part(lambda: G0.build_lens_std(), 0.9)],
        "vgrip": [lens_part(lambda: G0.build_lens_std(), 0.9), part("grip", lambda: G0.build_grip_shooting(), (-0.8, -24.0, 0.0), (7.2, 4.0, 8.0), 0.6)],
        "gimbal": [lens_part(lambda: G0.build_lens_std(), 0.9), part("gimbal", lambda: G0.build_grip_gimbal(), (0, 0, 0), (7.2, 4.0, 8.0), 0.8)],
        "rig": [lens_part(lambda: G0.build_lens_std(), 0.9), part("cage", lambda: G0.build_grip_cage(), (0, 0, 0), (7.2, 4.0, 8.0), 1.0)],
        "monitor": [lens_part(lambda: G0.build_lens_std(), 0.9), part("cage", lambda: G0.build_grip_cage_full(), (0, 0, 0), (7.2, 4.0, 8.0), 1.0),
                    part("mon", lambda: G0.build_monitor_field(), (-0.8, 12.25, -2.3), (7.2, 14.25, 5.7), 0.8)],
    }
    for name, style in STYLES:
        t = {"hold": [], "aim": [], "bulb": []}
        for b in (0.0, 1.0):
            p, rm, lm, C = solve("hold", 0.0, b, style)
            t["hold"].append(flat(p)); misses.append(max(rm, lm))
            if b == 0.0:
                prev.append(((p, 10, C), f"{name} hold")); extras.append(look[name])
        for kind in ("aim", "bulb"):
            for pitch in PITCHES:
                p, rm, lm, C = solve(kind, pitch, 0.0, style)
                t[kind].append(flat(p)); misses.append(max(rm, lm))
                if kind == "aim" and pitch == 0:
                    prev.append(((p, pitch, C), f"{name} aim")); extras.append(look[name])
                if max(rm, lm) > 1.0:
                    print(f"  ! {name} {kind} {pitch}: hand miss R {rm:.2f}px L {lm:.2f}px")
        for k in t:
            unwrap_rows(t[k])
        tables.append((name, t))
    write_java(tables, f"{max(misses):.2f}px")
    print("max hand miss", round(max(misses), 3), "px ->", os.path.relpath(JAVA, ROOT))
    if "--no-preview" not in sys.argv:
        out = os.path.join(ROOT, "build/preview"); os.makedirs(out, exist_ok=True)

        def mk(ex):
            return lambda faces_of, G: sum((f(faces_of, G) for f in ex), [])
        preview(os.path.join(out, "poses.png"), [q[0] for q in prev], [q[1] for q in prev], [mk(e) for e in extras])
    if "--fallback" in sys.argv:
        print("fallback thirdperson_righthand:", fallback_display())


if __name__ == "__main__":
    main()
