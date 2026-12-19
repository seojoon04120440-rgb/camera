#!/usr/bin/env python3
"""ShutterRig 사운드 합성 (mono OGG 44.1 kHz, numpy + ffmpeg).

1.8.0: 실제 카메라가 소리 나는 방식을 흉내 내도록 다시 만듦.
  - 셔터: 기계식 포컬플레인 셔터. 선막·후막이 부딪히는 짧은 금속 충격(수십 개의 비조화 고주파 모드가
    몇 ms 안에 사라짐) + 플라스틱 바디 울림(0.7~1.8 kHz) → 셔터 충전 모터의 짧은 기어 "지잉" →
    막이 다시 걸리는 "착". 저음 쿵 소리 없음. 변형 3개.
  - 초점 비프: 압전 버저(약 4 kHz, 홀수 배음) 두 번 "삑삑".
  - 줌: 줌 링 그리스 마찰 + 기어 톱니 틱 + 아주 작은 AF 모터 소리.
  - 플래시 충전: 축전기 충전 고음이 올라가다 준비 완료 "삑".
  - 벌브(광역): 셔터 열림 → 플래시 방전 "탁"(짧은 광대역 크랙 + 섬광관 울림) → 셔터 닫힘 → 재충전 고음.
  - 부착 소리: 금속 마운트 비트는 마찰 → 잠금 핀 "찰칵". 변형 3개.
모든 소리에 아주 짧은 근거리 잔향을 살짝 섞음.
"""
import sys, json, os, subprocess, tempfile, wave
import numpy as np

SR = 44100
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "src/main/resources/assets/shutter_rig/sounds")


def tt(sec):
    return np.arange(int(SR * sec)) / SR


def bandpass(x, lo, hi, order=4):
    """인과(causal) 버터워스 대역 통과. (예전 FFT 방식은 짧은 소리 끝이 앞으로 말려 와서 딸깍 잡음이 생겼음)"""
    from scipy.signal import butter, sosfilt
    hi = min(hi, SR * 0.45)
    lo = max(lo, 20.0)
    sos = butter(order, [lo, hi], btype="bandpass", fs=SR, output="sos")
    return sosfilt(sos, x)


def place(buf, sig, at):
    i = int(at * SR)
    if i >= len(buf):
        return
    end = min(len(buf), i + len(sig))
    buf[i:end] += sig[:end - i]


def modes(rng, n, fmin, fmax, dmin, dmax, dur, amp=1.0, tilt=0.5):
    """비조화 감쇠 사인 모드 묶음 (금속·플라스틱 충격음)."""
    t = tt(dur)
    out = np.zeros_like(t)
    fs = np.exp(rng.uniform(np.log(fmin), np.log(fmax), n))
    for f in fs:
        d = rng.uniform(dmin, dmax)
        a = rng.uniform(0.4, 1.0) * (fmin / f) ** tilt
        out += a * np.sin(2 * np.pi * f * t + rng.uniform(0, 2 * np.pi)) * np.exp(-t / d)
    return out / max(1e-9, np.max(np.abs(out))) * amp


def transient(rng, dur=0.004, lo=1500, hi=16000, decay=0.0012, amp=1.0):
    n = int(SR * dur)
    t = np.arange(n) / SR
    x = bandpass(rng.normal(0, 1, n), lo, hi) * np.exp(-t / decay)
    return x / max(1e-9, np.max(np.abs(x))) * amp


def impact(rng, strength=1.0, metal=(2200, 11000), body=(700, 1800), metal_decay=(0.002, 0.012), body_decay=(0.004, 0.014),
           micro=3):
    """막(셔터 커튼)이나 잠금 핀이 부딪히는 소리: 미세 충격 여러 개 + 금속 모드 + 바디 모드."""
    dur = 0.06
    out = np.zeros(int(SR * dur))
    at = 0.0
    for k in range(micro):
        s = strength * (1.0 if k == micro - 1 else rng.uniform(0.35, 0.6))
        place(out, transient(rng, amp=s), at)
        place(out, modes(rng, 26, *metal, *metal_decay, dur, amp=0.55 * s), at)
        place(out, modes(rng, 7, *body, *body_decay, dur, amp=0.35 * s, tilt=0.2), at)
        at += rng.uniform(0.0005, 0.0016)
    return out


def motor_buzz(rng, dur=0.045, f0=300.0, amp=0.25, lo=900, hi=5200):
    """셔터 충전 / 줌 모터의 짧은 기어 소리 (배음 많은 버즈 + 톱니 노이즈)."""
    t = tt(dur)
    f = f0 * (1 + 0.06 * t / dur) * (1 + 0.01 * np.sin(2 * np.pi * 37 * t))
    ph = 2 * np.pi * np.cumsum(f) / SR
    tone = sum(np.sin(k * ph + rng.uniform(0, 6)) / k ** 0.8 for k in range(1, 22))
    teeth = (np.sin(2 * np.pi * f0 * 3.7 * t) > 0.6).astype(float)
    grit = bandpass(rng.normal(0, 1, len(t)), lo, hi) * (0.5 + teeth)
    e = np.clip(t / 0.004, 0, 1) * np.clip((dur - t) / 0.008, 0, 1)
    x = bandpass(tone, lo, hi) * 0.7 + grit * 0.5
    return x / max(1e-9, np.max(np.abs(x))) * e * amp


def room(x, rng, mix=0.10, decay=0.016, length=0.07):
    n = int(SR * length)
    t = np.arange(n) / SR
    ir = rng.normal(0, 1, n) * np.exp(-t / decay)
    ir = bandpass(ir, 300, 9000)
    ir /= np.sqrt(np.sum(ir ** 2)) + 1e-9
    wet = np.convolve(x, ir)[:len(x)]
    return x + wet * mix


def finish(x, peak=0.89, fade_ms=5):
    x = x - np.mean(x)
    x = x / (np.max(np.abs(x)) + 1e-9) * peak
    n = int(SR * fade_ms / 1000)
    x[-n:] *= np.linspace(1, 0, n)
    return x


def resonate(rng, strength=1.0, mid=(1200, 4500), mid_decay=(0.0015, 0.004), hi=(5000, 9000), hi_decay=(0.0005, 0.0015),
             body=(300, 700), body_decay=(0.004, 0.008), body_gain=0.35, tick=0.6, dur=0.05):
    """짧게 잦아드는 공진기 묶음을 노이즈 충격으로 때림: 음정이 들리지 않는 둔탁·바삭한 "착"."""
    from scipy.signal import lfilter
    n = int(SR * dur)
    t = np.arange(n) / SR
    exc = rng.normal(0, 1, n) * np.exp(-t / 0.0004)
    exc[0] += 3.0
    out = np.zeros(n)
    for (lo, hi_f), (dlo, dhi), cnt, gain in ((mid, mid_decay, 12, 1.0), (hi, hi_decay, 7, 0.6), (body, body_decay, 3, body_gain)):
        for f in np.exp(rng.uniform(np.log(lo), np.log(hi_f), cnt)):
            r = np.exp(-1.0 / (rng.uniform(dlo, dhi) * SR))
            w = 2 * np.pi * f / SR
            y = lfilter([1 - r], [1, -2 * r * np.cos(w), r * r], exc)
            out += y * gain * rng.uniform(0.6, 1.0)
    out = out / (np.max(np.abs(out)) + 1e-9)
    direct = bandpass(exc, 2000, 12000)
    out = out + direct / (np.max(np.abs(direct)) + 1e-9) * tick
    out = bandpass(out, 150, 11000)
    return out / (np.max(np.abs(out)) + 1e-9) * strength


def swish(rng, dur, amp, lo=1500, hi=6000):
    t = tt(dur)
    x = bandpass(rng.normal(0, 1, len(t)), lo, hi) * np.sin(np.pi * t / dur) ** 2
    return x / (np.max(np.abs(x)) + 1e-9) * amp


# ------------------------------------------------------------------------------------------------
def shutter_mirrorless(seed):
    """미러리스 기계식 셔터 "찰칵": 선막+후막(거의 한 번에 들리는 "찰") → 막 재장전 "칵"."""
    rng = np.random.default_rng(seed)
    j = rng.uniform(0.93, 1.07)
    b = np.zeros(int(SR * 0.14))
    place(b, resonate(rng, 0.65), 0.002)
    place(b, resonate(rng, 1.0), 0.002 + 0.009 * j)
    place(b, swish(rng, 0.035 * j, 0.06), 0.02)
    place(b, resonate(rng, 0.8, mid=(1500, 5200), body_gain=0.25), 0.064 * j)
    return finish(room(b, rng, 0.08))


def shutter_heavy(seed):
    """풀프레임·시네마: 더 크고 무거운 셔터 "철컥" (막이 크고 바디 울림이 낮음)."""
    rng = np.random.default_rng(seed)
    j = rng.uniform(0.94, 1.06)
    b = np.zeros(int(SR * 0.17))
    place(b, resonate(rng, 0.8, mid=(900, 3600), body=(220, 520), body_gain=0.55), 0.002)
    place(b, resonate(rng, 1.0, mid=(900, 3600), body=(220, 520), body_gain=0.55), 0.002 + 0.011 * j)
    place(b, swish(rng, 0.05 * j, 0.07, 1000, 5000), 0.025)
    place(b, resonate(rng, 0.85, mid=(1100, 4200), body=(260, 600), body_gain=0.45), 0.085 * j)
    return finish(room(b, rng, 0.1))


def shutter_film(seed):
    """레트로 필름: 기계식 "찰-칵" 뒤에 필름 감는 레버 "드르륵-착"."""
    rng = np.random.default_rng(seed)
    b = np.zeros(int(SR * 0.7))
    place(b, resonate(rng, 1.0, mid=(1400, 4800), mid_decay=(0.002, 0.005), body_gain=0.3), 0.002)
    place(b, resonate(rng, 0.7, mid=(1600, 5200), body_gain=0.2), 0.05)
    at = 0.24
    while at < 0.56:                                                     # 레버 래칫
        place(b, resonate(rng, rng.uniform(0.18, 0.28), mid=(2500, 7000), hi=(6000, 10000), body_gain=0.1, tick=0.8, dur=0.02), at)
        at += rng.uniform(0.016, 0.024)
    place(b, swish(rng, 0.32, 0.05, 800, 4000), 0.24)
    place(b, resonate(rng, 0.6, mid=(1300, 4200), body_gain=0.3), 0.585)  # 레버 복귀
    return finish(room(b, rng, 0.1))


def shutter_click(seed):
    rng = np.random.default_rng(seed)
    b = np.zeros(int(SR * 0.17))
    j = rng.uniform(0.92, 1.08)
    place(b, impact(rng, 0.75, micro=2), 0.002)                         # 선막 출발
    place(b, impact(rng, 1.0, micro=3), 0.002 + 0.008 * j)              # 후막 닫힘 → "착"
    place(b, motor_buzz(rng, 0.05 * j, rng.uniform(280, 330), 0.22), 0.026 * j)   # 셔터 충전 "지잉"
    place(b, impact(rng, 0.55, metal=(2600, 12000), micro=2), 0.082 * j)          # 막 재장전 "착"
    return finish(room(b, rng))


def focus_beep(seed=11):
    rng = np.random.default_rng(seed)
    b = np.zeros(int(SR * 0.16))
    f = 3950.0
    for at in (0.0, 0.075):
        t = tt(0.042)
        tone = np.sin(2 * np.pi * f * t) + 0.28 * np.sin(2 * np.pi * 3 * f * t) + 0.1 * np.sin(2 * np.pi * 5 * f * t)
        tone = bandpass(tone, 2500, 15000)
        e = np.clip(t / 0.0015, 0, 1) * np.clip((0.042 - t) / 0.003, 0, 1)
        place(b, tone * e, at)
    return finish(room(b, rng, 0.06), 0.5)


def lens_zoom(seed=21):
    rng = np.random.default_rng(seed)
    d = 0.3
    t = tt(d)
    slow = np.interp(t, np.linspace(0, d, 9), rng.uniform(0.4, 1.0, 9))
    friction = bandpass(rng.normal(0, 1, len(t)), 700, 6000) * slow * 0.5
    b = friction.copy()
    at = 0.01
    while at < d - 0.02:                                                 # 줌 링 기어 톱니 틱
        place(b, transient(rng, 0.003, 2500, 12000, 0.0006, rng.uniform(0.05, 0.13)), at)
        at += rng.uniform(0.008, 0.032)
    whine_f = 1900 + 300 * t / d
    whine = np.sin(2 * np.pi * np.cumsum(whine_f) / SR) * 0.07
    e = np.clip(t / 0.03, 0, 1) * np.clip((d - t) / 0.05, 0, 1)
    return finish(room((b + whine) * e, rng), 0.42)


def capacitor_whine(seed=31):
    rng = np.random.default_rng(seed)
    d = 1.3
    t = tt(d)
    f = 2600 * (11500 / 2600) ** (np.clip(t / 1.1, 0, 1) ** 0.75)
    f = f * (1 + 0.003 * np.sin(2 * np.pi * 9 * t))
    ph = 2 * np.pi * np.cumsum(f) / SR
    tone = np.sin(ph) + 0.18 * np.sin(2 * ph) + 0.06 * np.sin(3 * ph)
    hiss = bandpass(rng.normal(0, 1, len(t)), 4000, 14000) * 0.04
    e = np.clip(t / 0.12, 0, 1) * (0.3 + 0.7 * np.clip(t / 0.9, 0, 1)) * np.clip((1.18 - t) / 0.06, 0, 1)
    b = (tone * 0.6 + hiss) * e
    pt = tt(0.06)                                                        # 준비 완료 "삑"
    pip = np.sin(2 * np.pi * 3950 * pt) + 0.25 * np.sin(2 * np.pi * 11850 * pt)
    place(b, pip * np.clip(pt / 0.002, 0, 1) * np.clip((0.06 - pt) / 0.004, 0, 1) * 0.45, 1.2)
    return finish(room(b, rng, 0.05), 0.45)


def bulb_burst(seed=41):
    rng = np.random.default_rng(seed)
    d = 1.15
    b = np.zeros(int(SR * d))
    place(b, resonate(rng, 0.8), 0.0)                                    # 셔터 열림
    crack = transient(rng, 0.03, 600, 18000, 0.0035, 1.3)                # 플래시 방전 "탁"
    place(b, crack, 0.018)
    place(b, modes(rng, 18, 4500, 10500, 0.003, 0.012, 0.06, amp=0.2), 0.018)   # 섬광관 울림 (짧게)
    th = tt(0.06)
    place(b, np.sin(2 * np.pi * 115 * th) * np.exp(-th / 0.018) * 0.45, 0.018)   # 짧은 충격 (전투감)
    place(b, resonate(rng, 1.0), 0.3)                                    # 셔터 닫힘
    place(b, resonate(rng, 0.6, mid=(1500, 5200), body_gain=0.25), 0.36)
    t = tt(0.62)                                                         # 재충전 고음
    f = 3000 * (9000 / 3000) ** (t / 0.62)
    w = np.sin(2 * np.pi * np.cumsum(f) / SR) * np.clip(t / 0.05, 0, 1) * np.clip((0.62 - t) / 0.08, 0, 1) * 0.12
    place(b, w, 0.48)
    return finish(room(b, rng, 0.12))


def attachment_snap(seed):
    rng = np.random.default_rng(seed)
    b = np.zeros(int(SR * 0.2))
    d = rng.uniform(0.07, 0.1)
    t = tt(d)
    scrape = np.interp(t, np.linspace(0, d, 7), rng.uniform(0.3, 1.0, 7)) * np.clip(t / (d * 0.6), 0, 1)
    place(b, bandpass(rng.normal(0, 1, len(t)), 1800, 9000) * scrape * 0.28, 0.0)   # 마운트 비트는 금속 마찰
    place(b, resonate(rng, 1.0, mid=(1800, 6000), mid_decay=(0.002, 0.006), body=(500, 1000), body_gain=0.25), d)  # 잠금 "찰칵"
    place(b, resonate(rng, 0.35, mid=(2500, 7000), body_gain=0.1, dur=0.03), d + rng.uniform(0.012, 0.02))          # 핀 자리잡음
    return finish(room(b, rng), 0.8)


def zipper(rng, dur, r0, r1, amp=1.0):
    """지퍼 "지익": 이빨이 하나씩 물리는 미세 딸깍(초당 r0→r1개) + 슬라이더 마찰 노이즈."""
    n = int(SR * dur)
    t = np.arange(n) / SR
    shape = (t / dur) ** 0.7
    rate = r0 + (r1 - r0) * shape
    rate *= 1 + 0.12 * np.sin(2 * np.pi * rng.uniform(5, 9) * t + rng.uniform(0, 6))   # 손이 당기는 속도 흔들림
    ph = np.cumsum(rate) / SR
    ticks = np.flatnonzero(np.diff(np.floor(ph)) > 0)
    env = np.sin(np.pi * np.clip(t / dur, 0, 1)) ** 0.6
    imp = np.zeros(n)
    k = int(SR * 0.0012)
    kt = np.arange(k) / SR
    for i in ticks:
        click = rng.normal(0, 1, k) * np.exp(-kt / 0.00025)
        end = min(n, i + k)
        imp[i:end] += click[:end - i] * env[i] * rng.uniform(0.5, 1.0)
    imp = bandpass(imp, 2200, 11000)
    fric = bandpass(rng.normal(0, 1, n), 3500, 10000) * env
    x = imp / (np.max(np.abs(imp)) + 1e-9) + fric / (np.max(np.abs(fric)) + 1e-9) * 0.22
    return x / (np.max(np.abs(x)) + 1e-9) * amp


def cloth(rng, amp, dur=0.08):
    """천 덮개가 넘어가며 나는 "퍽" (낮게 거른 노이즈)."""
    t = tt(dur)
    x = bandpass(rng.normal(0, 1, len(t)), 120, 1400) * np.exp(-t / 0.022) * np.clip(t / 0.004, 0, 1)
    return x / (np.max(np.abs(x)) + 1e-9) * amp


def bag_open(seed=901):
    """가방 열기: 버클 "딸깍" → 덮개 "퍽" → 지퍼 "지이익"."""
    rng = np.random.default_rng(seed)
    b = np.zeros(int(SR * 0.75))
    place(b, resonate(rng, 0.55, mid=(1400, 3800), mid_decay=(0.001, 0.003), hi=(4000, 7500), body=(400, 900), body_gain=0.2,
                      tick=0.4, dur=0.035), 0.0)
    place(b, cloth(rng, 0.45), 0.05)
    place(b, zipper(rng, 0.42, 160, 420, 0.75), 0.16)
    return finish(room(b, rng, 0.08), 0.75)


def bag_close(seed=902):
    """가방 닫기: 지퍼 "지익"(조금 짧고 빠르게) → 덮개 "퍽" → 버클 "딸깍"."""
    rng = np.random.default_rng(seed)
    b = np.zeros(int(SR * 0.7))
    place(b, zipper(rng, 0.34, 220, 480, 0.75), 0.0)
    place(b, cloth(rng, 0.5), 0.38)
    place(b, resonate(rng, 0.65, mid=(1400, 3800), mid_decay=(0.001, 0.003), hi=(4000, 7500), body=(400, 900), body_gain=0.25,
                      tick=0.45, dur=0.035), 0.45)
    return finish(room(b, rng, 0.08), 0.75)


SOUNDS = {
    "shutter_click": [lambda: shutter_mirrorless(101), lambda: shutter_mirrorless(202), lambda: shutter_mirrorless(303)],
    "shutter_click_heavy": [lambda: shutter_heavy(111), lambda: shutter_heavy(212), lambda: shutter_heavy(313)],
    "shutter_click_film": [lambda: shutter_film(121), lambda: shutter_film(222)],
    "shutter_focus_beep": [focus_beep],
    "lens_zoom": [lens_zoom],
    "flash_capacitor_whine": [capacitor_whine],
    "bulb_exposure_burst": [bulb_burst],
    "attachment_snap": [lambda: attachment_snap(501), lambda: attachment_snap(602), lambda: attachment_snap(703)],
    "bag_open": [bag_open],
    "bag_close": [bag_close],
}


def write_ogg(x, path):
    pcm = (np.clip(x, -1, 1) * 32767).astype(np.int16)
    with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as tmp:
        with wave.open(tmp.name, "wb") as w:
            w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR); w.writeframes(pcm.tobytes())
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", tmp.name, "-ac", "1", "-c:a", "libvorbis",
                        "-q:a", "6", path], check=True)
        os.unlink(tmp.name)


def main():
    os.makedirs(OUT, exist_ok=True)
    manifest = {}
    demo = []
    only = [a for a in sys.argv[1:] if not a.startswith("-")]   # 이름을 주면 그 소리 파일만 다시 만듦
    for name, fns in SOUNDS.items():
        entries = []
        for i, fn in enumerate(fns):
            file = name if i == 0 else f"{name}_{i + 1}"
            if only and name not in only:
                entries.append({"name": f"shutter_rig:{file}", "stream": False})
                continue
            x = fn()
            write_ogg(x, os.path.join(OUT, file + ".ogg"))
            entries.append({"name": f"shutter_rig:{file}", "stream": False})
            demo += [x, np.zeros(int(SR * 0.35))]
            print(file, f"{len(x) / SR:.2f}s")
        manifest[name] = {"subtitle": f"subtitles.shutter_rig.{name}", "sounds": entries}
        demo.append(np.zeros(int(SR * 0.4)))
    with open(os.path.join(ROOT, "src/main/resources/assets/shutter_rig/sounds.json"), "w") as f:
        json.dump(manifest, f, indent=2)
    # 연사 데모: 브이로그 바디 쿨다운(0.2초) 간격으로 셔터 5번
    burst = np.zeros(int(SR * 1.1))
    for k in range(5):
        place(burst, SOUNDS["shutter_click"][k % 3](), 0.2 * k)   # 브이로그 바디
    demo.append(burst * 0.9)
    os.makedirs(os.path.join(ROOT, "build/preview"), exist_ok=True)
    write_ogg(np.concatenate(demo), os.path.join(ROOT, "build/preview/sound_demo.ogg"))


if __name__ == "__main__":
    main()
