// M10 Done when 1: exports every printable part with OpenSCAD and checks each STL is one closed solid.
//
//   node hardware/scripts/export-parts.mjs [--out <dir>] [--only <part>] [-D name=value ...]
//
// Parts and their files are listed in hardware/parts.json. STL files go to hardware/stl/ unless
// --out is given. Exit code 0 only when every part exports with no warning or error and passes
// the mesh check (closed, one shell, consistently oriented, positive volume).

import { mkdirSync, readFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { exportScad } from './openscad.mjs';
import { checkSolid, readStl } from './stl.mjs';

const HW = resolve(dirname(fileURLToPath(import.meta.url)), '..');

function parseArgs(argv) {
  const opts = { out: join(HW, 'stl'), only: null, vars: {} };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === '--out') opts.out = resolve(argv[++i]);
    else if (a === '--only') opts.only = argv[++i];
    else if (a === '-D') {
      const [k, ...rest] = argv[++i].split('=');
      const raw = rest.join('=');
      opts.vars[k] = /^-?[\d.]+$/.test(raw) ? Number(raw) : raw === 'true' || raw === 'false' ? raw === 'true' : raw;
    } else throw new Error(`unknown argument ${a}`);
  }
  return opts;
}

const opts = parseArgs(process.argv.slice(2));
const manifest = JSON.parse(readFileSync(join(HW, 'parts.json'), 'utf8'));
mkdirSync(opts.out, { recursive: true });

let failed = 0;
const parts = manifest.parts.filter((p) => !opts.only || p.name === opts.only);
if (parts.length === 0) {
  console.error(`no part named ${opts.only}`);
  process.exit(2);
}
for (const p of parts) {
  const out = join(opts.out, `${p.name}.stl`);
  const r = exportScad(join(HW, 'scad', p.scad), out, { ...(p.vars || {}), ...opts.vars });
  if (!r.ok || r.empty) {
    failed++;
    console.log(`FAIL ${p.name}: export ${r.empty ? 'is empty' : `exit ${r.status}`}`);
    for (const l of r.bad) console.log(`     ${l.trim()}`);
    continue;
  }
  const c = checkSolid(readStl(out));
  const [lo, hi] = c.bbox;
  const size = hi.map((v, i) => (v - lo[i]).toFixed(1)).join(' x ');
  if (c.ok) console.log(`OK   ${p.name}: ${c.triangles} triangles, 1 closed solid${c.degenerate ? ` (${c.degenerate} zero-area slivers)` : ""}, ${(c.volume / 1000).toFixed(2)} cm³, ${size} mm`);
  else {
    failed++;
    console.log(`FAIL ${p.name}: ${c.problems.join('; ')}`);
  }
}
console.log(failed ? `${failed} of ${parts.length} parts failed` : `all ${parts.length} parts pass`);
process.exit(failed ? 1 : 0);
