#!/usr/bin/env node
// Token check for Ouver's Compose code (M13a-1). Colours, dp/sp sizes, corner radii, alphas and
// animation durations must come from the design system in `ui/design/` (Tokens.kt, Type.kt,
// Motion.kt); a number written anywhere else is a one-off that drifts from the design. This takes
// the intent of Shared knowledge `code/testing/check-tokens.mjs`, which reads CSS, not Kotlin.
//
// Usage:
//   node scripts/check-ui-tokens.mjs [dir ...]   default: app/src/main/kotlin and app/src/debug/kotlin
//   node scripts/check-ui-tokens.mjs --self-test planted bad and good examples; fails if a bad one passes
// Exit 0 when nothing is found outside the allow-list, 1 otherwise. Every scanned file is counted.
// Allow-list: scripts/ui-tokens-allow.json, entries { "file": "<path suffix>", "contains": "<text
// on the line>", "reason": "<why it must stay>" }. An entry that matches nothing is reported stale.
import fs from 'node:fs';
import path from 'node:path';
import os from 'node:os';
import { fileURLToPath } from 'node:url';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const DESIGN = /[\\/]ui[\\/]design[\\/]/;
const NUM = String.raw`-?\d[\d_]*(?:\.\d+)?f?`;

// Each rule: a kind and a pattern with {N} where a literal number (or a numeric constant's name) goes.
const RULES = [
  ['colour', String.raw`\bColor\(\s*0x[0-9A-Fa-f]+`],
  ['colour', String.raw`\bColor\(\s*{N}\s*,\s*{N}\s*,\s*{N}`],
  ['colour', String.raw`\bColor\.(?:Red|Black|White|Gray|LightGray|DarkGray|Blue|Green|Yellow|Cyan|Magenta)\b`],
  ['alpha', String.raw`\.copy\(\s*alpha\s*=\s*{N}\s*[,)]`],
  ['alpha', String.raw`\.alpha\(\s*{N}\s*\)`],
  ['size', String.raw`(?<![\w.])\(?{N}\)?\.(?:dp|sp)\b`],
  ['size', String.raw`\b(?:Dp|TextUnit)\(\s*{N}`],
  ['size', String.raw`\bRoundedCornerShape\(\s*(?:percent\s*=\s*)?{N}`],
  ['duration', String.raw`\b(?:tween|snap)\(\s*(?:durationMillis\s*=\s*)?{N}`],
  ['duration', String.raw`\b(?:durationMillis|delayMillis)\s*=\s*{N}`],
  ['duration', String.raw`\bspring\([^)]*stiffness\s*=\s*{N}`],
];

function compile(names) {
  const alt = names.length ? `(?:${NUM}|${names.map((n) => n.replace(/[$]/g, '\\$')).join('|')})` : NUM;
  return RULES.map(([kind, p]) => [kind, new RegExp(p.replaceAll('{N}', alt))]);
}

function walk(dir, out = []) {
  for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
    const p = path.join(dir, e.name);
    if (e.isDirectory()) walk(p, out);
    else if (e.name.endsWith('.kt')) out.push(p);
  }
  return out;
}

/** Finds literals outside ui/design in [dirs]; returns { files, findings }. */
export function scan(dirs, allow = []) {
  const files = dirs.flatMap((d) => walk(d)).filter((f) => !DESIGN.test(f));
  const findings = [];
  const used = new Set();
  for (const f of files) {
    const lines = fs.readFileSync(f, 'utf8').split(/\r?\n/);
    // Numeric constants of this file (private const val SELECTED_LINE = 0.4f) count as literals
    // where they are used as a size, alpha or duration.
    const names = lines.map((l) => l.match(/\bconst\s+val\s+([A-Z][A-Z0-9_]*)\s*=\s*-?\d[\d_]*(?:\.\d+)?[fL]?\s*$/)?.[1]).filter(Boolean);
    const rules = compile(names);
    lines.forEach((line, i) => {
      const code = line.replace(/\/\/.*$/, '');
      if (/^\s*(\*|\/\*)/.test(code)) return;
      for (const [kind, re] of rules) {
        if (!re.test(code)) continue;
        const rel = path.relative(ROOT, f).replaceAll('\\', '/');
        const a = allow.findIndex((e) => rel.endsWith(e.file) && line.includes(e.contains));
        if (a >= 0) { used.add(a); break; }
        findings.push({ kind, file: rel, line: i + 1, text: line.trim() });
        break;
      }
    });
  }
  const stale = allow.filter((_, i) => !used.has(i));
  return { files: files.length, findings, stale };
}

function report({ files, findings, stale }) {
  for (const f of findings) console.log(`FAIL ${f.kind} ${f.file}:${f.line}  ${f.text.slice(0, 140)}`);
  for (const s of stale) console.log(`FAIL stale allow-list entry: ${s.file} "${s.contains}"`);
  const by = {};
  for (const f of findings) by[f.kind] = (by[f.kind] ?? 0) + 1;
  console.log(`checked ${files} files outside ui/design: ${findings.length} literal(s) ${JSON.stringify(by)}, ${stale.length} stale allow entries`);
  return findings.length === 0 && stale.length === 0;
}

function selfTest() {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'tokens-'));
  const bad = {
    colour: 'val c = Color(0xFF112233)',
    alpha: 'Modifier.background(OuverColor.Teal.copy(alpha = 0.4f))',
    size: 'Modifier.padding(12.dp)',
    duration: 'animateFloatAsState(1f, tween(300))',
    'const alpha': 'private const val LINE = 0.4f\nval x = OuverColor.Teal.copy(alpha = LINE)',
  };
  const good = 'Modifier.padding(Space.S3).background(OuverColor.Teal.copy(alpha = OuverTint.Ring)).animate(motion.tween(MotionToken.Medium))';
  fs.mkdirSync(path.join(dir, 'ui', 'design'), { recursive: true });
  fs.writeFileSync(path.join(dir, 'ui', 'design', 'Tokens.kt'), 'val Ink = Color(0xFF04181A)\nval S3 = 12.dp\n');
  Object.entries(bad).forEach(([k, src], i) => fs.writeFileSync(path.join(dir, `Bad${i}.kt`), src + '\n'));
  fs.writeFileSync(path.join(dir, 'Good.kt'), good + '\n');
  const r = scan([dir]);
  const caught = Object.keys(bad).filter((_, i) => r.findings.some((f) => f.file.endsWith(`Bad${i}.kt`)));
  const falseHits = r.findings.filter((f) => /Good\.kt|Tokens\.kt/.test(f.file));
  fs.rmSync(dir, { recursive: true, force: true });
  const ok = caught.length === Object.keys(bad).length && falseHits.length === 0 && r.files === Object.keys(bad).length + 1;
  console.log(`self-test: ${caught.length}/${Object.keys(bad).length} planted literals caught, ${falseHits.length} false hits, ${r.files} files scanned (design folder skipped)`);
  console.log(ok ? 'OK self-test' : 'FAIL self-test');
  return ok;
}

const args = process.argv.slice(2);
if (args[0] === '--self-test') process.exit(selfTest() ? 0 : 1);
const dirs = (args.length ? args : ['app/src/main/kotlin', 'app/src/debug/kotlin']).map((d) => path.resolve(ROOT, d));
const allowFile = path.join(ROOT, 'scripts', 'ui-tokens-allow.json');
const allow = fs.existsSync(allowFile) ? JSON.parse(fs.readFileSync(allowFile, 'utf8')) : [];
process.exit(report(scan(dirs, allow)) ? 0 : 1);
