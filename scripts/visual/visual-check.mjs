// Visual checks on saved screenshots, with no dependency: the image work runs in headless Chrome or Edge
// (cdp.mjs), so nothing is installed.
//
//   sheet   One contact sheet per screen, with every size side by side and labelled. Shots are named
//           <screen>-<size>.png (home-phone.png, home-tablet.png ...). An overview of which sizes exist
//           only: never judge a screen from it. Each size is shrunk to a fraction, so cut or wrapped text
//           does not show; builders and reviewers open every shot at full size, one image at a time
//           (guides/ui-quality.md step 4, user rule 2026-11-11).
//   diff    Compares each shot with the approved one of the same name, pixel by pixel. Lists every shot
//           that changed, and fails when a screen that was not meant to change did (--changed names the
//           screens this work was meant to change). Catches a fix at one size that broke another screen
//           or size, with no model looking. Writes <name>.diff.png (changes in magenta) for each change.
//   approve Copies the shots to the approved folder, after the reviewer passes them.
//
//   node visual-check.mjs sheet <shots dir> [--out <dir>] [--scale <n>] [--sizes phone,tablet,desktop,phone-land]
//   node visual-check.mjs diff <approved dir> <shots dir> [--changed home,topup] [--out <dir>] [--min-pixels 24] [--partial]
//           --partial: only some screens were captured (those a fix can reach). Without it, an approved shot
//           that was not captured fails the diff.
//   node visual-check.mjs approve <shots dir> <approved dir>
//
// Screenshots must be steady for diff to mean anything: take them with reduced motion, a fixed clock and
// fixed seed data, so an animation frame or a timestamp is not reported as a change.
// A shot counts as changed when at least --min-pixels pixels changed (default 24). The threshold is a
// pixel count, not a share of the image: a share of 0.2% let a new 20 px icon on a 640x400 shot pass
// unseen (Infinity Whisky Bottle M6, 2026-11-11).
import { copyFileSync, existsSync, mkdirSync, readdirSync, readFileSync, writeFileSync } from 'node:fs';
import { basename, join, resolve } from 'node:path';
import { connect, launchBrowser } from './cdp.mjs';

const args = process.argv.slice(2);
const opt = (name, fallback) => {
  const i = args.indexOf(name);
  return i < 0 ? fallback : args.splice(i, 2)[1];
};
const flag = (name) => {
  const i = args.indexOf(name);
  return i >= 0 && args.splice(i, 1).length > 0;
};
// Options first, so what is left is the mode and its folders.
const OPTS = { partial: flag('--partial'), out: opt('--out', ''), scale: Number(opt('--scale', 0)) || 0, sizes: opt('--sizes', 'phone,tablet,desktop,phone-land'),
  changed: opt('--changed', ''), minPixels: Number(opt('--min-pixels', 24)) };
const [mode, ...rest] = args;
const fail = (msg) => { console.error(msg); process.exit(2); };

const pngs = (dir) => (existsSync(dir) ? readdirSync(dir).filter((f) => f.endsWith('.png') && !/\.(sheet|diff)\.png$/.test(f)) : []);
const dataUrl = (file) => `data:image/png;base64,${readFileSync(file).toString('base64')}`;
const savePng = (file, url) => writeFileSync(file, Buffer.from(url.slice(url.indexOf(',') + 1), 'base64'));

// Runs fn(arg) in a blank headless page and returns its result. fn is serialised, so it must not use
// anything from this file.
async function inPage(fn, arg) {
  const browser = await launchBrowser({ profileName: 'sk-visual-check' });
  try {
    const targets = await (await fetch(`http://127.0.0.1:${browser.port}/json/list`)).json();
    const page = targets.find((t) => t.type === 'page');
    const cdp = await connect(page.webSocketDebuggerUrl);
    const { result, exceptionDetails } = await cdp.send('Runtime.evaluate', {
      expression: `(${fn})(${JSON.stringify(arg)})`, awaitPromise: true, returnByValue: true,
    });
    cdp.close();
    if (exceptionDetails) throw new Error(exceptionDetails.exception?.description ?? exceptionDetails.text);
    return result.value;
  } finally {
    browser.close();
  }
}

// In the page: packs the shots of one screen on shelves, scales the sheet to the pixel budget and labels
// each shot with its size name.
const pageSheet = async ({ shots, budget, scale }) => {
  const load = (src) => new Promise((ok, no) => { const i = new Image(); i.onload = () => ok(i); i.onerror = () => no(new Error('bad image')); i.src = src; });
  const imgs = await Promise.all(shots.map(async (s) => ({ ...s, img: await load(s.src) })));
  const area = imgs.reduce((a, s) => a + s.img.width * s.img.height, 0);
  const k = scale || Math.min(1, Math.sqrt(budget / area));
  const gap = 10, labelH = 16;
  const items = imgs.map((s) => ({ ...s, w: Math.round(s.img.width * k), h: Math.round(s.img.height * k) }))
    .sort((a, b) => b.h - a.h);
  const rowWidth = Math.max(...items.map((i) => i.w), Math.round(Math.sqrt(area * k * k * 2)));
  let x = gap, y = gap, shelf = 0;
  for (const it of items) {
    if (x > gap && x + it.w + gap > rowWidth + gap * 2) { x = gap; y += shelf + labelH + gap; shelf = 0; }
    Object.assign(it, { x, y: y + labelH });
    x += it.w + gap;
    shelf = Math.max(shelf, it.h);
  }
  const canvas = document.createElement('canvas');
  canvas.width = Math.max(...items.map((i) => i.x + i.w)) + gap;
  canvas.height = y + shelf + labelH + gap;
  const g = canvas.getContext('2d');
  g.fillStyle = '#808080';
  g.fillRect(0, 0, canvas.width, canvas.height);
  g.font = '12px sans-serif';
  for (const it of items) {
    g.fillStyle = '#000';
    g.fillText(`${it.size} (${it.img.width}x${it.img.height})`, it.x, it.y - 4);
    g.drawImage(it.img, it.x, it.y, it.w, it.h);
  }
  return { url: canvas.toDataURL('image/png'), width: canvas.width, height: canvas.height, scale: k };
};

// In the page: compares pairs of shots. A pixel counts as changed when any channel moved by more than
// 24 of 255, which ignores anti-aliasing noise.
const pageDiff = async (pairs) => {
  const load = (src) => new Promise((ok, no) => { const i = new Image(); i.onload = () => ok(i); i.onerror = () => no(new Error('bad image')); i.src = src; });
  const pixels = (img) => {
    const c = document.createElement('canvas');
    c.width = img.width; c.height = img.height;
    const g = c.getContext('2d');
    g.drawImage(img, 0, 0);
    return { c, g, data: g.getImageData(0, 0, img.width, img.height) };
  };
  const out = [];
  for (const p of pairs) {
    const [a, b] = await Promise.all([load(p.before), load(p.after)]);
    // A new size counts every pixel as changed. The count is a plain number: the result comes back as
    // JSON, where Infinity turns into null, and null >= --min-pixels is false, so resized shots
    // passed as unchanged (Infinity Whisky Bottle M7, 52 "unchanged" pairs that had all changed size).
    if (a.width !== b.width || a.height !== b.height) { out.push({ name: p.name, share: 1, count: b.width * b.height, note: `size ${a.width}x${a.height} -> ${b.width}x${b.height}` }); continue; }
    const A = pixels(a).data.data, B = pixels(b);
    const d = B.data.data;
    let changed = 0, x0 = b.width, y0 = b.height, x1 = -1, y1 = -1;
    for (let i = 0; i < d.length; i += 4) {
      const hit = Math.abs(A[i] - d[i]) > 24 || Math.abs(A[i + 1] - d[i + 1]) > 24 || Math.abs(A[i + 2] - d[i + 2]) > 24;
      const px = (i / 4) % b.width, py = Math.floor(i / 4 / b.width);
      if (hit) {
        changed++;
        x0 = Math.min(x0, px); y0 = Math.min(y0, py); x1 = Math.max(x1, px); y1 = Math.max(y1, py);
        d[i] = 255; d[i + 1] = 0; d[i + 2] = 255;
      } else {
        d[i] = d[i] * 0.35; d[i + 1] = d[i + 1] * 0.35; d[i + 2] = d[i + 2] * 0.35;
      }
    }
    const share = changed / (b.width * b.height);
    let url = null;
    if (changed) { B.g.putImageData(B.data, 0, 0); url = B.c.toDataURL('image/png'); }
    out.push({ name: p.name, share, count: changed, box: changed ? `${x0},${y0} to ${x1},${y1}` : '', url });
  }
  return out;
};

if (mode === 'sheet') {
  const dir = resolve(rest[0] ?? fail('Give the screenshots folder.'));
  const out = resolve(OPTS.out || join(dir, 'sheets'));
  const { scale } = OPTS;
  const order = OPTS.sizes.split(',');
  // Shots are <screen>-<size>.png, where size is one of --sizes (longest match first, as phone-land
  // also ends in a size name).
  const bySize = [...order].sort((a, b) => b.length - a.length);
  const screens = new Map();
  for (const f of pngs(dir)) {
    const stem = basename(f, '.png');
    const size = bySize.find((s) => stem.endsWith(`-${s}`));
    if (!size) continue;
    const screen = stem.slice(0, -size.length - 1);
    screens.set(screen, [...(screens.get(screen) ?? []), { size, file: join(dir, f) }]);
  }
  if (!screens.size) fail(`No <screen>-<size>.png shots in ${dir} for sizes ${order.join(', ')}.`);
  mkdirSync(out, { recursive: true });
  for (const [screen, shots] of screens) {
    shots.sort((a, b) => order.indexOf(a.size) - order.indexOf(b.size));
    // Budget: the phone and tablet shots' own pixels, so a sheet costs what opening those two did.
    const dims = (f) => { const b = readFileSync(f); return b.readUInt32BE(16) * b.readUInt32BE(20); };
    const budget = shots.filter((s) => s.size === 'phone' || s.size === 'tablet').reduce((a, s) => a + dims(s.file), 0) || dims(shots[0].file);
    const r = await inPage(pageSheet, { shots: shots.map((s) => ({ size: s.size, src: dataUrl(s.file) })), budget, scale });
    savePng(join(out, `${screen}.sheet.png`), r.url);
    console.log(`${screen}.sheet.png ${r.width}x${r.height} (${shots.length} sizes, scale ${r.scale.toFixed(2)})`);
  }
} else if (mode === 'diff') {
  const [approved, current] = rest.map((d) => resolve(d ?? fail('Give the approved and the current folders.')));
  if (!approved || !current) fail('Give the approved and the current folders.');
  const changedOk = OPTS.changed.split(',').filter(Boolean);
  const { minPixels } = OPTS;
  const hit = (r) => r.count >= minPixels;
  const out = resolve(OPTS.out || join(current, 'diffs'));
  const before = new Set(pngs(approved));
  const after = pngs(current);
  // Byte-identical files have identical pixels, so they skip the browser. With steady captures that is
  // most shots, and decoding them all was most of the diff's own time.
  let identical = 0;
  const pairs = [];
  for (const f of after.filter((x) => before.has(x))) {
    const [old, now] = [readFileSync(join(approved, f)), readFileSync(join(current, f))];
    if (old.equals(now)) identical++;
    else pairs.push({ name: f, before: `data:image/png;base64,${old.toString('base64')}`, after: `data:image/png;base64,${now.toString('base64')}` });
  }
  // The pairs go to the page in batches of about BATCH_BYTES of image data: all at once, 156 pairs or
  // more overflowed the expression string with a RangeError (Ouver M13a-4).
  const BATCH_BYTES = 48 * 1024 * 1024;
  const results = [];
  for (let i = 0; i < pairs.length;) {
    const batch = [];
    let bytes = 0;
    while (i < pairs.length && (!batch.length || bytes + pairs[i].before.length + pairs[i].after.length <= BATCH_BYTES)) {
      bytes += pairs[i].before.length + pairs[i].after.length;
      batch.push(pairs[i++]);
    }
    results.push(...await inPage(pageDiff, batch));
  }
  const meant = (name) => changedOk.some((s) => name.startsWith(`${s}-`));
  let bad = 0;
  mkdirSync(out, { recursive: true });
  for (const r of results.filter(hit)) {
    if (r.url) savePng(join(out, r.name.replace(/\.png$/, '.diff.png')), r.url);
    const unexpected = !meant(r.name);
    if (unexpected) bad++;
    console.log(`${unexpected ? 'UNEXPECTED' : 'changed'} ${r.name}: ${r.count === Infinity ? 'all' : r.count} px (${(r.share * 100).toFixed(2)}%)${r.box ? `, area ${r.box}` : ''}${r.note ? `, ${r.note}` : ''}`);
  }
  for (const f of after.filter((x) => !before.has(x))) console.log(`new ${f} (no approved shot yet)`);
  // A partial run captures only the screens a fix can reach, so the others are missing on purpose. In a
  // full run a missing shot fails: an uncaptured screen would otherwise pass unchecked.
  const missing = [...before].filter((x) => !after.includes(x));
  if (OPTS.partial) {
    if (missing.length) console.log(`partial run: ${missing.length} approved shots not captured, so not checked`);
  } else {
    for (const f of missing) console.log(`missing ${f} (approved but not taken now)`);
  }
  const failMissing = !OPTS.partial && missing.length > 0;
  console.log(`${results.length + identical} compared (${identical} byte-identical), ${results.filter(hit).length} changed, ${bad} unexpected${failMissing ? `, ${missing.length} missing` : ''}`);
  process.exit(bad || failMissing ? 1 : 0);
} else if (mode === 'approve') {
  const [current, approved] = rest.map((d) => resolve(d ?? fail('Give the shots and the approved folders.')));
  if (!current || !approved) fail('Give the shots and the approved folders.');
  mkdirSync(approved, { recursive: true });
  const files = pngs(current);
  for (const f of files) copyFileSync(join(current, f), join(approved, f));
  console.log(`${files.length} shots approved into ${approved}`);
} else {
  fail('Use: visual-check.mjs sheet <dir> | diff <approved> <current> [--changed a,b] | approve <current> <approved>');
}
