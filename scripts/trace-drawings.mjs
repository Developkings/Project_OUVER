#!/usr/bin/env node
// Traces the trainer's mouth drawings from the CC0 Wright & McCloy sagittal sections
// (docs/drawings-source/, kept out of the APK) into Android vector drawables in the app's style.
//
// Why a script: the set has one drawing per sound, and every drawing must share the same crop,
// line weights and colours. The script crops each source to the mouth and throat, simplifies its
// outlines, restyles them, and adds this project's own cue marks (air, contact, voice). Run it again
// after changing a cue or the style, never edit the generated XML by hand.
//
// Usage: node scripts/trace-drawings.mjs <outDir> [--svg <previewDir>] [--only id,id]

import { readFileSync, writeFileSync, mkdirSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..');
const SOURCE_DIR = join(ROOT, 'docs', 'drawings-source');

// Crop of the source (its units): nose to voice box, back of the throat to just past the lips.
const CROP = { x: 85, y: 76, w: 92, h: 138 };
const TOLERANCE = 0.25; // simplification, in source units

// Colours mirror the design tokens (ui/design/Tokens.kt); drawables cannot read Compose tokens.
const C = { teal: '#41D9C3', amber: '#FFB84D', text1: '#EDF8F6', text2: '#A9C6C1', text3: '#79A19C' };

// Source paths by id, and how each is drawn.
const PARTS = {
  path9: { name: 'head', fill: C.text2, fillAlpha: 0.10, stroke: C.text3, width: 0.55 },
  path7: { name: 'larynx', fill: C.text2, fillAlpha: 0.10, stroke: C.text3, width: 0.55 },
  path13: { name: 'palate', fill: C.text1, fillAlpha: 0.16, stroke: C.text2, width: 0.6 },
  path15: { name: 'tongue', fill: C.teal, fillAlpha: 0.26, stroke: C.teal, width: 0.75 },
  path11: { name: 'voice', fill: null, stroke: null, width: 0.8 }, // colour set by voicing
};

// One entry per drawing id. src: source file; voiced: voice box drawn in amber;
// air: points of the airflow line (dashed, with an arrow head at the end); nose: air through the
// nose; contact: points where the parts touch (amber dots).
// Sounds with no source of their own (w, l, ch, j, vowels e and o, Portuguese lh and the tap r) are adapted from the
// nearest traced sound: its outline with this sound's own cues and voicing.
const src = (name) => `IPA_${name}_Sagittal_Section.svg`;
// Shared cue paths.
const OPEN = [[106, 199], [96, 178], [95, 148], [104, 132], [128, 130], [148, 135], [160, 142], [173, 143]];
const HIGH_FRONT = [[106, 199], [96, 178], [94, 150], [98, 138], [110, 129], [125, 124], [140, 124], [149, 130], [156, 140], [173, 143]];
const HIGH_BACK = [[106, 199], [96, 178], [94, 150], [99, 140], [115, 133], [135, 132], [148, 137], [158, 143], [173, 144]];
const NOSE = [[97, 180], [94, 155], [93, 135], [96, 120], [106, 113], [125, 110], [150, 106], [171, 104]];
const LIPS = [[163, 134], [173, 134]];
const TIP_BURST = [[149, 133], [156, 139], [172, 141]];
const BACK_BURST = [[108, 129], [120, 127], [135, 127], [146, 131], [153, 138], [160, 141], [172, 142]];
const HISS = [[96, 172], [95, 150], [101, 137], [118, 130], [137, 126], [147, 131], [152, 138], [160, 141], [173, 142]];
const TEETH = [[153, 137], [160, 139], [172, 140]];
const SIDES = [[150, 137], [158, 141], [172, 142]];
const LIP_CLOSE = [[159.5, 134]];
const TIP_CLOSE = [[146, 129]];
const BACK_CLOSE = [[104, 129]];
const GROOVE = [[137, 125]];
const PALATE_CLOSE = [[126, 123]];
const UVULA_CLOSE = [[101, 135]];
const TEETH_CLOSE = [[150, 137]];

export const DRAWINGS = {
  mouth_vowel_a: { src: src('a'), voiced: true, air: OPEN },
  mouth_vowel_i: { src: src('i'), voiced: true, air: HIGH_FRONT },
  mouth_vowel_u: { src: src('u'), voiced: true, air: HIGH_BACK },
  mouth_vowel_e: { src: src('eh'), voiced: true, air: OPEN },
  mouth_vowel_o: { src: src('oo'), voiced: true, air: HIGH_BACK },
  mouth_p: { src: src('p'), voiced: false, air: LIPS, contact: LIP_CLOSE },
  mouth_b: { src: src('b'), voiced: true, air: LIPS, contact: LIP_CLOSE },
  mouth_m: { src: src('m'), voiced: true, nose: NOSE, contact: LIP_CLOSE },
  mouth_t: { src: src('t'), voiced: false, air: TIP_BURST, contact: TIP_CLOSE },
  mouth_d: { src: src('d'), voiced: true, air: TIP_BURST, contact: TIP_CLOSE },
  mouth_n: { src: src('n'), voiced: true, nose: NOSE, contact: TIP_CLOSE },
  mouth_k: { src: src('k'), voiced: false, air: BACK_BURST, contact: BACK_CLOSE },
  mouth_g: { src: src('g'), voiced: true, air: BACK_BURST, contact: BACK_CLOSE },
  mouth_ng: { src: src('ng'), voiced: true, nose: NOSE, contact: [[106, 131]] },
  mouth_f: { src: src('F'), voiced: false, air: [[118, 129], [140, 131], [150, 134.5], [158, 137], [173, 140]], contact: [[152, 136]] },
  mouth_v: { src: src('v'), voiced: true, air: [[118, 129], [140, 131], [150, 134.5], [158, 137], [173, 140]], contact: [[152, 136]] },
  mouth_s: { src: src('s_laminal'), voiced: false, air: HISS },
  mouth_z: { src: src('z_laminal'), voiced: true, air: HISS },
  mouth_sh: { src: src('sh_laminal'), voiced: false, air: HISS },
  mouth_zh: { src: src('zh_apical'), voiced: true, air: HISS },
  mouth_ch: { src: src('sh_laminal'), voiced: false, air: HISS, contact: GROOVE },
  mouth_j: { src: src('sh_laminal'), voiced: true, air: HISS, contact: GROOVE },
  mouth_th: { src: src('th'), voiced: false, air: TEETH, contact: TEETH_CLOSE },
  mouth_dh: { src: src('dh'), voiced: true, air: TEETH, contact: TEETH_CLOSE },
  mouth_h: { src: src('neutral'), voiced: false, air: OPEN },
  mouth_w: { src: src('u'), voiced: true, air: HIGH_BACK },
  mouth_y: { src: src('jj'), voiced: true, air: HIGH_FRONT },
  mouth_l: { src: src('d'), voiced: true, air: SIDES, contact: TIP_CLOSE },
  // English r: tongue tip curled up (the retroflex outline, M09c).
  mouth_r: { src: src('r_retroflex'), voiced: true, air: HIGH_FRONT },

  // European Portuguese (M09c). The stops share the English outlines but have their own ids,
  // because their cues differ: short lag for p t k, voice before the release for b d g
  // (research §10, Lousada et al. 2010).
  mouth_pt_p: { src: src('p'), voiced: false, air: LIPS, contact: LIP_CLOSE },
  mouth_pt_b: { src: src('b'), voiced: true, air: LIPS, contact: LIP_CLOSE },
  mouth_pt_t: { src: src('t'), voiced: false, air: TIP_BURST, contact: TIP_CLOSE },
  mouth_pt_d: { src: src('d'), voiced: true, air: TIP_BURST, contact: TIP_CLOSE },
  mouth_pt_k: { src: src('k'), voiced: false, air: BACK_BURST, contact: BACK_CLOSE },
  mouth_pt_g: { src: src('g'), voiced: true, air: BACK_BURST, contact: BACK_CLOSE },
  mouth_nh: { src: src('nh'), voiced: true, nose: NOSE, contact: PALATE_CLOSE },
  // No source for the palatal lateral ʎ: the ɲ outline (same tongue body) with air at the sides.
  mouth_lh: { src: src('nh'), voiced: true, air: SIDES, contact: PALATE_CLOSE },
  mouth_rr: { src: src('rr'), voiced: true, air: BACK_BURST, contact: UVULA_CLOSE },
  // No source for the tap ɾ: the d outline, one quick touch of the tongue tip.
  mouth_tap: { src: src('d'), voiced: true, air: TIP_BURST, contact: TIP_CLOSE },
};

// ---- Path parsing: SVG path data to absolute polylines (curves sampled). ----

function tokenize(d) {
  return d.match(/[a-zA-Z]|-?\d*\.?\d+(?:e[-+]?\d+)?/g) ?? [];
}

/** Returns a list of subpaths, each { pts: [[x,y]...], closed }. */
export function parsePath(d) {
  const t = tokenize(d);
  const subs = [];
  let i = 0, cmd = null, x = 0, y = 0, sx = 0, sy = 0, cur = null;
  const num = () => parseFloat(t[i++]);
  const isNum = () => i < t.length && !/[a-zA-Z]/.test(t[i]);
  const move = (nx, ny) => { cur = { pts: [[nx, ny]], closed: false }; subs.push(cur); x = sx = nx; y = sy = ny; };
  const line = (nx, ny) => { cur.pts.push([nx, ny]); x = nx; y = ny; };
  while (i < t.length) {
    if (/[a-zA-Z]/.test(t[i])) cmd = t[i++];
    const rel = cmd === cmd.toLowerCase();
    switch (cmd.toLowerCase()) {
      case 'm': { const nx = num() + (rel ? x : 0), ny = num() + (rel ? y : 0); move(nx, ny); cmd = rel ? 'l' : 'L'; break; }
      case 'l': line(num() + (rel ? x : 0), num() + (rel ? y : 0)); break;
      case 'h': line(num() + (rel ? x : 0), y); break;
      case 'v': line(x, num() + (rel ? y : 0)); break;
      case 'c': {
        const a = [num(), num(), num(), num(), num(), num()];
        if (rel) for (let k = 0; k < 6; k += 2) { a[k] += x; a[k + 1] += y; }
        const [x1, y1, x2, y2, ex, ey] = a, x0 = x, y0 = y;
        for (let s = 1; s <= 8; s++) {
          const u = s / 8, v = 1 - u;
          line(v * v * v * x0 + 3 * v * v * u * x1 + 3 * v * u * u * x2 + u * u * u * ex,
            v * v * v * y0 + 3 * v * v * u * y1 + 3 * v * u * u * y2 + u * u * u * ey);
        }
        break;
      }
      case 'z': cur.closed = true; x = sx; y = sy; if (isNum()) { /* implicit moveto after z */ } break;
      default: throw new Error(`Unsupported path command '${cmd}'`);
    }
    if (cmd.toLowerCase() === 'z' && isNum()) cmd = 'l';
  }
  return subs;
}

/** Ramer-Douglas-Peucker simplification. */
export function simplify(pts, tol) {
  if (pts.length < 3) return pts;
  const [ax, ay] = pts[0], [bx, by] = pts[pts.length - 1];
  const dx = bx - ax, dy = by - ay, len = Math.hypot(dx, dy) || 1;
  let max = -1, at = 0;
  for (let k = 1; k < pts.length - 1; k++) {
    const d = Math.abs(dy * pts[k][0] - dx * pts[k][1] + bx * ay - by * ax) / len;
    if (d > max) { max = d; at = k; }
  }
  if (max <= tol) return [pts[0], pts[pts.length - 1]];
  return [...simplify(pts.slice(0, at + 1), tol).slice(0, -1), ...simplify(pts.slice(at), tol)];
}

const f = (n) => (Math.round(n * 10) / 10).toString();
const shift = ([px, py]) => [px - CROP.x, py - CROP.y];

function pathData(subs) {
  return subs.map(({ pts, closed }) => {
    const s = simplify(pts, TOLERANCE).map(shift);
    return 'M' + s.map(([px, py]) => `${f(px)},${f(py)}`).join(' L') + (closed ? ' Z' : '');
  }).join(' ');
}

/** A dashed polyline as separate short segments (vector drawables have no dash support). */
function dashed(points, dash = 2.2, gap = 1.8) {
  const out = [];
  let on = true, left = dash, pen = null;
  for (let k = 1; k < points.length; k++) {
    let [x0, y0] = points[k - 1];
    const [x1, y1] = points[k];
    let seg = Math.hypot(x1 - x0, y1 - y0);
    const ux = (x1 - x0) / seg, uy = (y1 - y0) / seg;
    while (seg > 0) {
      const step = Math.min(seg, left);
      const nx = x0 + ux * step, ny = y0 + uy * step;
      if (on) { if (!pen) pen = [[x0, y0]]; pen.push([nx, ny]); }
      x0 = nx; y0 = ny; seg -= step; left -= step;
      if (left <= 1e-6) {
        if (on && pen) { out.push(pen); pen = null; }
        on = !on; left = on ? dash : gap;
      }
    }
  }
  if (pen) out.push(pen);
  return out.map((p) => 'M' + p.map(shift).map(([px, py]) => `${f(px)},${f(py)}`).join(' L')).join(' ');
}

function arrowHead(points, size = 2.6) {
  const [x1, y1] = points[points.length - 1], [x0, y0] = points[points.length - 2];
  const a = Math.atan2(y1 - y0, x1 - x0), s = 0.5;
  const p = (ang) => shift([x1 - size * Math.cos(a + ang), y1 - size * Math.sin(a + ang)]);
  const tip = shift([x1, y1]);
  return `M${f(p(s)[0])},${f(p(s)[1])} L${f(tip[0])},${f(tip[1])} L${f(p(-s)[0])},${f(p(-s)[1])}`;
}

function dot([cx, cy], r = 1.4) {
  const [x, y] = shift([cx, cy]);
  return `M${f(x - r)},${f(y)} A${r},${r} 0 1,0 ${f(x + r)},${f(y)} A${r},${r} 0 1,0 ${f(x - r)},${f(y)} Z`;
}

/** The drawing as a list of styled layers, shared by the vector drawable and the SVG preview. */
export function layers(spec) {
  const svg = readFileSync(join(SOURCE_DIR, spec.src), 'utf8');
  const out = [];
  const found = [];
  for (const m of svg.matchAll(/<path\b([\s\S]*?)\/>/g)) {
    const id = m[1].match(/\bid="([^"]+)"/)?.[1];
    const d = m[1].match(/\bd="([^"]+)"/)?.[1];
    if (PARTS[id] && d) found.push({ id, subs: parsePath(d) });
  }
  // Some sources (the laminal sibilants) swap the ids of palate and tongue. The tongue is the part
  // that runs down to the jaw and neck, so it is the one that reaches lowest.
  const low = (id) => Math.max(...(found.find((p) => p.id === id)?.subs.flatMap((s) => s.pts.map((q) => q[1])) ?? [-Infinity]));
  const swap = low('path13') > low('path15');
  for (const { id, subs } of found) {
    const part = PARTS[swap && id === 'path13' ? 'path15' : swap && id === 'path15' ? 'path13' : id];
    const data = pathData(subs);
    if (part.name === 'voice') {
      out.push({ name: 'voice', d: data, stroke: spec.voiced ? C.amber : C.text3, width: spec.voiced ? 0.9 : 0.6 });
    } else {
      out.push({ name: part.name, d: data, fill: part.fill, fillAlpha: part.fillAlpha, stroke: part.stroke, width: part.width });
    }
  }
  // Draw order: head and larynx, palate, tongue, voice box, then the cues on top.
  const order = ['head', 'larynx', 'palate', 'tongue', 'voice'];
  out.sort((a, b) => order.indexOf(a.name) - order.indexOf(b.name));
  for (const air of [spec.air, spec.nose].filter(Boolean)) {
    out.push({ name: 'air', d: dashed(air), stroke: C.amber, width: 0.8 });
    out.push({ name: 'air_head', d: arrowHead(air), stroke: C.amber, width: 0.8 });
  }
  for (const c of spec.contact ?? []) out.push({ name: 'contact', d: dot(c), fill: C.amber, fillAlpha: 1 });
  return out;
}

export function vectorDrawable(id, spec) {
  const paths = layers(spec).map((l) => {
    const a = [`        android:name="${l.name}"`, `        android:pathData="${l.d}"`];
    if (l.fill) a.push(`        android:fillColor="${l.fill}"`, `        android:fillAlpha="${l.fillAlpha}"`);
    if (l.stroke) {
      a.push(`        android:strokeColor="${l.stroke}"`, `        android:strokeWidth="${l.width}"`,
        '        android:strokeLineCap="round"', '        android:strokeLineJoin="round"');
    }
    return `    <path\n${a.join('\n')} />`;
  });
  return `<?xml version="1.0" encoding="utf-8"?>
<!-- Generated by scripts/trace-drawings.mjs from docs/drawings-source/${spec.src}
     (Richard Wright and Dan McCloy, CC0). Do not edit by hand. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="${CROP.w * 2}dp"
    android:height="${CROP.h * 2}dp"
    android:viewportWidth="${CROP.w}"
    android:viewportHeight="${CROP.h}">
${paths.join('\n')}
</vector>
`;
}

export function previewSvg(spec) {
  const body = layers(spec).map((l) => `<path d="${l.d}" fill="${l.fill ?? 'none'}" fill-opacity="${l.fillAlpha ?? 1}"`
    + ` stroke="${l.stroke ?? 'none'}" stroke-width="${l.width ?? 0}" stroke-linecap="round" stroke-linejoin="round"/>`).join('\n');
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${CROP.w} ${CROP.h}" width="${CROP.w * 4}" height="${CROP.h * 4}">\n${body}\n</svg>\n`;
}

function main(argv) {
  const outDir = argv[0];
  if (!outDir) { console.error('Usage: node scripts/trace-drawings.mjs <outDir> [--svg <previewDir>] [--only id,id]'); process.exit(2); }
  const svgDir = argv.includes('--svg') ? argv[argv.indexOf('--svg') + 1] : null;
  const only = argv.includes('--only') ? argv[argv.indexOf('--only') + 1].split(',') : null;
  mkdirSync(outDir, { recursive: true });
  if (svgDir) mkdirSync(svgDir, { recursive: true });
  for (const [id, spec] of Object.entries(DRAWINGS)) {
    if (only && !only.includes(id)) continue;
    writeFileSync(join(outDir, `${id}.xml`), vectorDrawable(id, spec));
    if (svgDir) writeFileSync(join(svgDir, `${id}.svg`), previewSvg(spec));
    console.log(`${id}.xml`);
  }
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) main(process.argv.slice(2));
