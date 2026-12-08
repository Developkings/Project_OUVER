// Runs the OpenSCAD command line for the M10 scripts.
// OpenSCAD is a build tool only (GPL-2.0, never shipped). Set OPENSCAD to use another copy.

import { spawnSync } from 'node:child_process';
import { existsSync } from 'node:fs';

const CANDIDATES = [
  process.env.OPENSCAD,
  'C:/Program Files/OpenSCAD (Nightly)/openscad.com',
  'C:/Program Files/OpenSCAD/openscad.com',
  '/usr/bin/openscad',
  '/usr/local/bin/openscad',
].filter(Boolean);

export function openscadPath() {
  const found = CANDIDATES.find((p) => existsSync(p));
  if (!found) throw new Error('OpenSCAD not found. Install it (docs: hardware/README.md) or set OPENSCAD.');
  return found;
}

/** Turns { name: value } into -D arguments; strings are quoted for OpenSCAD. */
export function defines(vars = {}) {
  return Object.entries(vars).flatMap(([k, v]) => ['-D', `${k}=${typeof v === 'string' ? JSON.stringify(v) : JSON.stringify(v)}`]);
}

/**
 * Exports one .scad file. Returns { ok, empty, log }. ok is false on a non-zero exit code or on
 * any WARNING or ERROR line, so a warning fails the export as Done when 1 requires.
 * empty is true when OpenSCAD reported an empty top-level object (used by the overlap check).
 */
export function exportScad(scad, out, vars = {}) {
  const args = ['--backend=manifold', '--export-format=asciistl', '-o', out, ...defines(vars), scad];
  const r = spawnSync(openscadPath(), args, { encoding: 'utf8' });
  const log = `${r.stdout || ''}${r.stderr || ''}`;
  const empty = /top level object is empty/i.test(log);
  const bad = log.split(/\r?\n/).filter((l) => /^(WARNING|ERROR)/.test(l.trim()));
  const ignorable = empty ? bad.filter((l) => !/top level object is empty/i.test(l)) : bad;
  // An empty result makes OpenSCAD exit with 1 and write no file; that is a valid answer here.
  return { ok: (r.status === 0 || empty) && ignorable.length === 0 && !r.error, empty, status: r.status, log, bad: ignorable };
}
