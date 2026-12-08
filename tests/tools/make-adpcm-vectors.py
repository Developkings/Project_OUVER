#!/usr/bin/env python3
"""
Writes tests/adpcm/vectors.tsv, the shared IMA ADPCM test vectors (M06).

The expected codes and decoded samples come from CPython's audioop module (the Intel/DVI reference
IMA ADPCM coder), not from Ouver's own code, so both sides are checked against an outside reference.
audioop is in Python up to 3.12; run it in WSL Ubuntu 24.04:

    wsl -d Ubuntu-24.04 -- python3 -W ignore tests/tools/make-adpcm-vectors.py

Block layout (docs/protocol.md 6.3): the first sample is sent as `predictor`, the other
`sampleCount` samples as 4-bit codes, two per byte, LOW nibble first. audioop packs the first code
into the HIGH nibble, so the nibbles are swapped here.
"""
import audioop
import math
import os
import random
import struct
import wave

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
OUT = os.path.join(ROOT, "tests", "adpcm", "vectors.tsv")
WAV = os.path.join(ROOT, "tests", "fixtures", "audio", "10001-90210-01803.wav")


def pack(samples):
    return struct.pack("<%dh" % len(samples), *samples)


def encode(samples, step_in):
    """Codes (one int per sample after the first) and the step index after the block."""
    rest = samples[1:]
    state = (samples[0], step_in)
    codes = []
    even = len(rest) - len(rest) % 2
    if even:
        data, state = audioop.lin2adpcm(pack(rest[:even]), 2, state)
        for b in data:
            codes += [b >> 4, b & 0x0F]
    if len(rest) % 2:
        # audioop writes only whole bytes; the last code is the high nibble of a padded pair.
        data, _ = audioop.lin2adpcm(pack([rest[-1], 0]), 2, state)
        codes.append(data[0] >> 4)
        _, state = audioop.lin2adpcm(pack([rest[-1]]), 2, state)
    return codes, state[1]


def to_bytes(codes):
    """Two codes per byte, low nibble first; an odd last code leaves the high nibble 0."""
    out = bytearray()
    for i in range(0, len(codes), 2):
        low = codes[i]
        high = codes[i + 1] if i + 1 < len(codes) else 0
        out.append(low | (high << 4))
    return bytes(out)


def decode(predictor, step_in, codes):
    """The samples a decoder gives, the predictor first."""
    # audioop reads the high nibble first. An odd count gets a padding code, whose sample is dropped:
    # a sample never depends on the codes after it.
    padded = list(codes) + ([0] if len(codes) % 2 else [])
    data = bytes((padded[i] << 4) | padded[i + 1] for i in range(0, len(padded), 2))
    pcm, _ = audioop.adpcm2lin(data, 2, (predictor, step_in))
    samples = list(struct.unpack("<%dh" % (len(pcm) // 2), pcm))[:len(codes)]
    return [predictor] + samples


def clip(v):
    return max(-32768, min(32767, int(round(v))))


def speech_frames():
    with wave.open(WAV, "rb") as w:
        assert w.getframerate() == 16000 and w.getnchannels() == 1 and w.getsampwidth() == 2
        pcm = w.readframes(w.getnframes())
    samples = list(struct.unpack("<%dh" % (len(pcm) // 2), pcm))
    # The loudest 320-sample frame: real speech, not the quiet lead-in.
    best = max(range(0, len(samples) - 320, 320), key=lambda i: sum(abs(s) for s in samples[i:i + 320]))
    return samples[best:best + 320]


def cases():
    rnd = random.Random(6)
    sine = [clip(8000 * math.sin(2 * math.pi * 440 * n / 16000)) for n in range(320)]
    yield "silence", 0, [0] * 320
    yield "sine440", 0, sine
    yield "sine440_step40", 40, sine
    yield "full_scale_square", 0, [32767 if (n // 8) % 2 == 0 else -32768 for n in range(320)]
    yield "step88_quiet", 88, [rnd.randint(-50, 50) for _ in range(320)]
    yield "jump_from_step0", 0, [0, 30000, -30000, 30000, -30000] + [0] * 60
    yield "noise", 20, [rnd.randint(-12000, 12000) for _ in range(320)]
    yield "speech_frame", 30, speech_frames()
    yield "predictor_only", 7, [-1234]
    yield "one_code", 7, [-1234, 4321]
    yield "odd_count", 12, [rnd.randint(-3000, 3000) for _ in range(6)]
    yield "max_block", 25, [clip(6000 * math.sin(n / 9.0)) for n in range(465)]


def main():
    lines = [
        "# Shared IMA ADPCM test vectors (M06; docs/protocol.md 6.3), made by tests/tools/make-adpcm-vectors.py",
        "# from CPython's audioop reference coder. The app (core AdpcmVectorsTest) and the firmware",
        "# (firmware/tests/adpcm) must pass every line: encoding `samples` from `stepIn` gives exactly `codes`",
        "# and `stepOut`; decoding `codes` from the first sample and `stepIn` gives exactly `decoded`.",
        "# Columns, tab-separated: name, stepIn, samples, codes (hex, low nibble first), stepOut, decoded.",
    ]
    for name, step, samples in cases():
        codes, step_out = encode(samples, step)
        decoded = decode(samples[0], step, codes)
        lines.append("\t".join([
            name, str(step), ",".join(map(str, samples)), to_bytes(codes).hex(), str(step_out),
            ",".join(map(str, decoded)),
        ]))
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", newline="\n") as f:
        f.write("\n".join(lines) + "\n")
    print("wrote", OUT, len(lines) - 5, "vectors")


if __name__ == "__main__":
    main()
