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
