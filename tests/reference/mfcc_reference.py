"""Reference values for core/src/test/.../signal tests, from an independent numpy version of the MFCC recipe.

Run: python tests/reference/mfcc_reference.py
It uses numpy only (np.fft for the transform, its own filter bank and DCT), so a fault in the Kotlin
FFT, filters or DCT shows up as a mismatch against these numbers. Test content, English only.
"""
import numpy as np

RATE, FLEN, STEP, NFFT, NFILT, NCEP, PRE, LIFT = 16000, 400, 160, 512, 26, 13, 0.97, 22


def signal():
    n = np.arange(1200)
    return 0.5 * np.sin(2 * np.pi * 440 * n / RATE) + 0.25 * np.sin(2 * np.pi * 1800 * n / RATE)


def hz2mel(h):
    return 2595 * np.log10(1 + h / 700.0)


def mel2hz(m):
    return 700 * (10 ** (m / 2595.0) - 1)


def fbank():
    mels = np.linspace(hz2mel(0), hz2mel(RATE / 2), NFILT + 2)
    bins = np.floor((NFFT + 1) * mel2hz(mels) / RATE).astype(int)
    fb = np.zeros((NFILT, NFFT // 2 + 1))
    for j in range(NFILT):
        for k in range(bins[j], bins[j + 1]):
            fb[j, k] = (k - bins[j]) / (bins[j + 1] - bins[j])
        for k in range(bins[j + 1], bins[j + 2]):
            fb[j, k] = (bins[j + 2] - k) / (bins[j + 2] - bins[j + 1])
    return fb, bins


def dct2_ortho(x, count):
    n = len(x)
    i = np.arange(n)
    out = []
    for k in range(count):
        s = np.sum(x * np.cos(np.pi * k * (2 * i + 1) / (2 * n)))
        out.append(s * (np.sqrt(1 / n) if k == 0 else np.sqrt(2 / n)))
    return np.array(out)


def mfcc(sig):
    emph = np.append(sig[0], sig[1:] - PRE * sig[:-1])
    count = 1 + (len(sig) - FLEN) // STEP
    win = np.hamming(FLEN)
    fb, _ = fbank()
    lift = 1 + LIFT / 2 * np.sin(np.pi * np.arange(NCEP) / LIFT)
    rows = []
    for f in range(count):
        frame = emph[f * STEP: f * STEP + FLEN] * win
        power = np.abs(np.fft.rfft(frame, NFFT)) ** 2 / NFFT
        energies = np.log(np.maximum(fb @ power, 1e-10))
        c = dct2_ortho(energies, NCEP) * lift
        c[0] = np.log(max(power.sum(), 1e-10))
        rows.append(c)
    return np.array(rows)


if __name__ == "__main__":
    np.set_printoptions(precision=10, suppress=False, linewidth=200)
    x = np.array([1, 2, 3, 4, 0, -1, -2, -3], dtype=float)
    print("fft", np.fft.fft(x))
    print("bins", fbank()[1])
    m = mfcc(signal())
    print("frames", len(m))
    for f in (0, len(m) - 1):
        print("frame", f, ", ".join(repr(float(v)) for v in m[f]))
