#!/usr/bin/env node
// Makes the speech trainer's European Portuguese test audio (M09c) with Piper and the pt_PT "tugão"
// voice, offline. Test content only: Piper (GPL-3.0) is a test tool installed outside this repo and
// is never shipped. See tests/fixtures/README.md, section "trainer-pt", for the whole recipe.
//
//   node tests/tools/make-trainer-audio-pt.mjs <python> <model.onnx> tests/fixtures/audio/trainer-pt
//
// <python> is the Python of the venv Piper is installed in (pip install piper-tts==1.9.0).
// One synthetic speaker ("tugao"). Takes:
//   hiss   sassá chachá sisi xixi susu chuchu, medium and slow   (s against sh)
//   held   di pê vá pô du, at medium and fast speed              (vowels: medium calibrates, fast is held out)
//   stop   pá bá tá dá cá gá, at medium speed               (voicing, measured and reported only)
//   s1, o, carrier: review round 2 retries (see RETRY), slow and slower
// Output: 16 kHz mono 16-bit, 0.2 s of quiet before each take, the same seeded noise floor as the
// English takes (tests/tools/make-trainer-audio.ps1). Writes manifest.tsv: file, voice, role, target, text.

import { execFileSync } from 'node:child_process';
import { mkdirSync, mkdtempSync, readFileSync, writeFileSync, rmSync } from 'node:fs';
import { join } from 'node:path';
import { tmpdir } from 'node:os';

const [python, model, out] = process.argv.slice(2);
if (!python || !model || !out) {
  console.error('Usage: node tests/tools/make-trainer-audio-pt.mjs <python> <model.onnx> <outDir>');
  process.exit(2);
}

const SPEED = { medium: 1.0, slow: 1.25, fast: 0.8, slower: 1.6 }; // Piper length scale: larger is slower
// The prompts were chosen by measuring (M09c handout): in one-syllable "chá", "chi", "chu" the voice
// puts a burst before the hiss, so the takes read as a stop; said twice ("xixi") the hiss is plain.
// Its vowels change with the consonant before them, and some contexts give no measurable vowel
// ("vê" sits next to "vi", "vô" and "vu" said fast have none), so each vowel has the context where
// the voice says it clearly. This picks the words, not the rules: the analyser is unchanged.
const HISS = [['s', 'sassá', 'sa'], ['sh', 'chachá', 'cha'], ['s', 'sisi', 'si'], ['sh', 'xixi', 'chi'], ['s', 'susu', 'su'], ['sh', 'chuchu', 'chu']];
const HELD = [['i', 'di'], ['e', 'pê'], ['a', 'vá'], ['o', 'pô'], ['u', 'du']];
const STOPS = [['p', 'pá', 'pa'], ['b', 'bá', 'ba'], ['t', 'tá', 'ta'], ['d', 'dá', 'da'], ['k', 'cá', 'ka'], ['g', 'gá', 'ga']];
// Review round 2 (M09c): one more try at what the takes above cannot show. One-syllable and
// lengthened s, o alone and in words, and b d g after a vowel, each slow and slower.
const RETRY = [
  ['s1', 's', 'sá', 'sa'], ['s1', 's', 'si', 'si'], ['s1', 's', 'su', 'su'], ['s1', 's', 'ssá', 'ssa'], ['s1', 's', 'sssá', 'sssa'],
  ['o', 'o', 'ô', 'o-alone'], ['o', 'o', 'avô', 'avo'], ['o', 'o', 'bolo', 'bolo'], ['o', 'o', 'ovo', 'ovo'], ['o', 'oh', 'ó', 'oh-alone'], ['o', 'oh', 'avó', 'avoh'],
  ['carrier', 'b', 'uma bá', 'uma-ba'], ['carrier', 'd', 'uma dá', 'uma-da'], ['carrier', 'g', 'uma gá', 'uma-ga'],
];

const work = mkdtempSync(join(tmpdir(), 'ouver-piper-'));
let seed = 9091;

/**
 * Runs Piper on one line of text and returns 16 kHz mono int16 samples. Both noise scales are 0, so
 * the same text and speed always give the same take (with the defaults, each run differs).
 */
function speak(text, speed) {
  const txt = join(work, 'in.txt'), wav = join(work, 'out.wav');
  writeFileSync(txt, `${text}\n`, 'utf8');
  execFileSync(python, ['-I', '-m', 'piper', '-m', model, '-i', txt, '-f', wav, '--length-scale', String(speed), '--noise-scale', '0', '--noise-w-scale', '0'], { stdio: 'ignore' });
  return trimQuiet(toPcm16k(readFileSync(wav)));
}

/** Any 16-bit PCM WAV to 16 kHz mono, resampled linearly. */
function toPcm16k(buf) {
  let i = 12, rate = 0, channels = 0, data = -1, size = 0;
  while (i < buf.length - 8) {
    const id = buf.toString('ascii', i, i + 4), len = buf.readInt32LE(i + 4);
    if (id === 'fmt ') { channels = buf.readInt16LE(i + 10); rate = buf.readInt32LE(i + 12); }
    if (id === 'data') { data = i + 8; size = Math.min(len, buf.length - data); break; }
    i += 8 + len + (len % 2);
  }
  if (data < 0) throw new Error('no data chunk');
  const frames = Math.floor(size / (2 * channels));
  const mono = new Float64Array(frames);
  for (let f = 0; f < frames; f++) {
    let sum = 0;
    for (let c = 0; c < channels; c++) sum += buf.readInt16LE(data + 2 * (f * channels + c));
    mono[f] = sum / channels;
  }
  const n = Math.floor(frames * 16000 / rate), res = new Int16Array(n);
  for (let k = 0; k < n; k++) {
    const x = k * rate / 16000, a = Math.floor(x), t = x - a, b = Math.min(a + 1, frames - 1);
    res[k] = Math.max(-32768, Math.min(32767, Math.round(mono[a] * (1 - t) + mono[b] * t)));
  }
  return res;
}

/** Cuts silence at both ends down to 0.2 s, padding the lead-in to a full 0.2 s. */
function trimQuiet(s) {
  let first = 0; while (first < s.length && Math.abs(s[first]) < 300) first++;
  let last = s.length - 1; while (last > first && Math.abs(s[last]) < 300) last--;
  const from = Math.max(0, first - 3200), to = Math.min(s.length - 1, last + 3200);
  const pad = Math.max(0, 3200 - (first - from));
  const res = new Int16Array(pad + to - from + 1);
  res.set(s.subarray(from, to + 1), pad);
  return res;
}

/** A low noise floor (a quiet room), deterministic from the seed. */
function addNoise(s, level) {
  const res = new Int16Array(s.length);
  for (let i = 0; i < s.length; i++) {
    seed = Number((BigInt(seed) * 1103515245n + 12345n) % 4294967296n);
    const n = Math.trunc((seed / 4294967296) * 2 * level) - level;
    res[i] = Math.max(-32768, Math.min(32767, s[i] + n));
  }
  return res;
}

function writeWav(path, s) {
  const bytes = s.length * 2, b = Buffer.alloc(44 + bytes);
  b.write('RIFF', 0, 'ascii'); b.writeInt32LE(36 + bytes, 4); b.write('WAVEfmt ', 8, 'ascii');
  b.writeInt32LE(16, 16); b.writeInt16LE(1, 20); b.writeInt16LE(1, 22); b.writeInt32LE(16000, 24);
  b.writeInt32LE(32000, 28); b.writeInt16LE(2, 32); b.writeInt16LE(16, 34); b.write('data', 36, 'ascii'); b.writeInt32LE(bytes, 40);
  for (let i = 0; i < s.length; i++) b.writeInt16LE(s[i], 44 + 2 * i);
  writeFileSync(path, b);
}

mkdirSync(out, { recursive: true });
const rows = ['file\tvoice\trole\ttarget\ttext'];
function take(role, target, text, speed, tag) {
  const file = `tugao-${role}-${tag}.wav`;
  writeWav(join(out, file), addNoise(speak(text, SPEED[speed]), 40));
  rows.push(`${file}\ttugao\t${role}\t${target}\t${text}`);
}
try {
  for (const speed of ['medium', 'slow']) for (const [t, text, tag] of HISS) take('hiss', t, text, speed, `${tag}-${speed}`);
  for (const speed of ['medium', 'fast']) for (const [t, text] of HELD) take('held', t, text, speed, `${t}-${speed}`);
  for (const [t, text, tag] of STOPS) take('stop', t, text, 'medium', `${tag}-medium`);
  for (const speed of ['slow', 'slower']) for (const [role, t, text, tag] of RETRY) take(role, t, text, speed, `${tag}-${speed}`);
} finally {
  rmSync(work, { recursive: true, force: true });
}
writeFileSync(join(out, 'manifest.tsv'), `${rows.join('\n')}\n`, 'utf8');
console.log(`Wrote ${rows.length - 1} files to ${out}`);
