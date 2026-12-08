// M10 Done when 2: the parameter test. For each battery size, every assembly is regenerated and
// checked: no two bodies (printed parts and the bought parts they hold) overlap, and every bought
// part lies inside the closed housing.
//
//   node hardware/scripts/check-overlap.mjs [--assembly <name>] [--battery <name>] [-D name=value ...]
//
// Assemblies, their bodies and the battery sizes to sweep are listed in hardware/parts.json.
// OpenSCAD renders the intersection of each pair; an empty result means no overlap (faces that
// only touch give an empty result too). Exit code 0 only when every case is clean.

import { mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { exportScad } from './openscad.mjs';
import { readStl, volumeOf } from './stl.mjs';

const HW = resolve(dirname(fileURLToPath(import.meta.url)), '..');
// Faces that only touch can leave zero-thickness slivers in the result; anything above this is a
// real overlap (0.01 mm³ is a cube of about 0.2 mm).
const MIN_OVERLAP = 0.01;

const argv = process.argv.slice(2);
let onlyAssembly = null;
let onlyBattery = null;
const extra = {};
for (let i = 0; i < argv.length; i++) {
  if (argv[i] === '--assembly') onlyAssembly = argv[++i];
  else if (argv[i] === '--battery') onlyBattery = argv[++i];
  else if (argv[i] === '-D') {
    const [k, ...rest] = argv[++i].split('=');
    const raw = rest.join('=');
    extra[k] = /^-?[\d.]+$/.test(raw) ? Number(raw) : raw === 'true' || raw === 'false' ? raw === 'true' : raw;
  } else throw new Error(`unknown argument ${argv[i]}`);
}

const manifest = JSON.parse(readFileSync(join(HW, 'parts.json'), 'utf8'));
const tmp = mkdtempSync(join(tmpdir(), 'ouver-m10-'));
let failures = 0;
let cases = 0;

/** Renders one boolean case; returns the overlap volume in mm³ (0 when empty), or null on an error. */
function render(scad, vars, label) {
  const out = join(tmp, `case-${cases}.stl`);
  const r = exportScad(scad, out, vars);
  if (!r.ok) {
    console.log(`FAIL ${label}: OpenSCAD exit ${r.status}`);
    for (const l of r.bad) console.log(`     ${l.trim()}`);
    return null;
  }
  return r.empty ? 0 : Math.abs(volumeOf(readStl(out)));
}

const batteries = manifest.batteries.filter((b) => !onlyBattery || b.name === onlyBattery);
for (const asm of manifest.assemblies.filter((a) => !onlyAssembly || a.name === onlyAssembly)) {
  const scad = join(HW, 'scad', asm.scad);
  for (const bat of batteries) {
    const base = { ...(asm.vars || {}), [asm.batteryVar]: bat.size, ...extra };
    let bad = 0;
    const bodies = asm.bodies;
    for (let i = 0; i < bodies.length; i++) {
      for (let j = i + 1; j < bodies.length; j++) {
        cases++;
        const label = `${asm.name} ${bat.name}: ${bodies[i]} × ${bodies[j]}`;
        const v = render(scad, { ...base, op: 'intersect', a: bodies[i], b: bodies[j] }, label);
        if (v === null) bad++;
        else if (v > MIN_OVERLAP) {
          bad++;
          console.log(`FAIL ${label}: overlap ${v.toFixed(3)} mm³`);
        }
      }
    }
    for (const c of asm.inside) {
      cases++;
      const label = `${asm.name} ${bat.name}: ${c} outside the housing`;
      const v = render(scad, { ...base, op: 'outside', a: c }, label);
      if (v === null) bad++;
      else if (v > MIN_OVERLAP) {
        bad++;
        console.log(`FAIL ${label}: ${v.toFixed(3)} mm³ sticks out`);
      }
    }
    const pairs = (bodies.length * (bodies.length - 1)) / 2;
    console.log(`${bad ? 'FAIL' : 'OK  '} ${asm.name} with battery ${bat.name} (${bat.size.join(' x ')} mm): ${pairs} pairs, ${asm.inside.length} containment checks${bad ? `, ${bad} failed` : ', no overlap'}`);
    failures += bad;
  }
}
rmSync(tmp, { recursive: true, force: true });
console.log(failures ? `${failures} of ${cases} cases failed` : `all ${cases} cases pass`);
process.exit(failures ? 1 : 0);
