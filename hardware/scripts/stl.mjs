// STL reading and mesh checks shared by the M10 hardware scripts.
// No dependencies: OpenSCAD writes ASCII STL, and binary STL is read too so a hand-edited or
// re-exported file can be checked the same way.

import { readFileSync } from 'node:fs';

/** Reads an ASCII or binary STL into a flat array of triangles: [[x,y,z],[x,y,z],[x,y,z]]. */
export function readStl(path) {
  const buf = readFileSync(path);
  const head = buf.subarray(0, Math.min(buf.length, 512)).toString('latin1');
  const asciiLike = /^\s*solid/.test(head) && /facet/.test(head);
  if (!asciiLike && buf.length >= 84) {
    const n = buf.readUInt32LE(80);
    if (84 + n * 50 === buf.length) return readBinary(buf, n);
  }
  if (!asciiLike && buf.length < 84) throw new Error(`${path}: too short to be an STL`);
  return readAscii(buf.toString('latin1'), path);
}

function readBinary(buf, n) {
  const tris = [];
  for (let i = 0; i < n; i++) {
    const o = 84 + i * 50 + 12;
    const t = [];
    for (let v = 0; v < 3; v++) {
      t.push([buf.readFloatLE(o + v * 12), buf.readFloatLE(o + v * 12 + 4), buf.readFloatLE(o + v * 12 + 8)]);
    }
    tris.push(t);
  }
  return tris;
}

function readAscii(text, path) {
  const tris = [];
  let cur = [];
  const re = /vertex\s+(\S+)\s+(\S+)\s+(\S+)/g;
  let m;
  while ((m = re.exec(text)) !== null) {
    const p = [Number(m[1]), Number(m[2]), Number(m[3])];
    if (p.some((c) => !Number.isFinite(c))) throw new Error(`${path}: vertex with a non-number coordinate`);
    cur.push(p);
    if (cur.length === 3) {
      tris.push(cur);
      cur = [];
    }
  }
  if (cur.length !== 0) throw new Error(`${path}: a facet does not have 3 vertices`);
  return tris;
}

/**
 * Checks that a triangle mesh is one closed, consistently oriented solid with positive volume.
 * Vertices are welded on a 1e-4 mm grid, so coordinates written with rounding still match.
 * Returns { ok, problems[], triangles, shells, volume, bbox }.
 */
export function checkSolid(tris) {
  const problems = [];
  const key = (p) => p.map((c) => Math.round(c * 1e4)).join(',');
  const ids = new Map();
  const idOf = (p) => {
    const k = key(p);
    let id = ids.get(k);
    if (id === undefined) {
      id = ids.size;
      ids.set(k, id);
    }
    return id;
  };
  const faces = tris.map((t) => t.map(idOf));
  if (faces.length === 0) problems.push('the file has no triangles');

  // Each directed edge must appear exactly once, and its reverse exactly once:
  // that is a closed (watertight), 2-manifold, consistently oriented surface.
  // Slivers that collapse when the written coordinates are welded have no area and are left out;
  // a real hole still shows as open edges, so leaving them out cannot hide one.
  const directed = new Map();
  let degenerate = 0;
  faces.forEach((f, i) => {
    if (f[0] === f[1] || f[1] === f[2] || f[0] === f[2]) {
      degenerate++;
      return;
    }
    for (let e = 0; e < 3; e++) {
      const k = `${f[e]}>${f[(e + 1) % 3]}`;
      const list = directed.get(k);
      if (list) list.push(i);
      else directed.set(k, [i]);
    }
  });
  if (degenerate === faces.length && faces.length) problems.push('every triangle is degenerate');
  let open = 0;
  let nonManifold = 0;
  for (const [k, list] of directed) {
    const [a, b] = k.split('>');
    const back = directed.get(`${b}>${a}`);
    if (list.length > 1) nonManifold++;
    else if (!back) open++;
    else if (back.length !== 1) nonManifold++;
  }
  if (open) problems.push(`${open} open (boundary) edges: the mesh has holes`);
  if (nonManifold) problems.push(`${nonManifold} edges shared by more than two triangles or flipped faces`);

  // Shells: triangles joined through shared undirected edges.
  const parent = faces.map((_, i) => i);
  const find = (i) => {
    while (parent[i] !== i) {
      parent[i] = parent[parent[i]];
      i = parent[i];
    }
    return i;
  };
  for (const [k, list] of directed) {
    const [a, b] = k.split('>');
    const back = directed.get(`${b}>${a}`) || [];
    for (const j of [...list.slice(1), ...back]) parent[find(list[0])] = find(j);
  }
  const roots = new Set();
  faces.forEach((f, i) => {
    if (!(f[0] === f[1] || f[1] === f[2] || f[0] === f[2])) roots.add(find(i));
  });
  const shells = roots.size;
  if (shells !== 1) problems.push(`${shells} separate shells, not one solid`);

  let volume = 0;
  const lo = [Infinity, Infinity, Infinity];
  const hi = [-Infinity, -Infinity, -Infinity];
  for (const [a, b, c] of tris) {
    volume += (a[0] * (b[1] * c[2] - b[2] * c[1]) - a[1] * (b[0] * c[2] - b[2] * c[0]) + a[2] * (b[0] * c[1] - b[1] * c[0])) / 6;
    for (const p of [a, b, c]) for (let i = 0; i < 3; i++) {
      lo[i] = Math.min(lo[i], p[i]);
      hi[i] = Math.max(hi[i], p[i]);
    }
  }
  if (!(volume > 0)) problems.push(`volume ${volume.toFixed(3)} mm³ is not positive (inside-out or empty)`);
  return { ok: problems.length === 0, problems, triangles: tris.length, degenerate, shells, volume, bbox: [lo, hi] };
}

/** Signed volume of a mesh in mm³ (0 for an empty file). */
export function volumeOf(tris) {
  let v = 0;
  for (const [a, b, c] of tris) {
    v += (a[0] * (b[1] * c[2] - b[2] * c[1]) - a[1] * (b[0] * c[2] - b[2] * c[0]) + a[2] * (b[0] * c[1] - b[1] * c[0])) / 6;
  }
  return v;
}
