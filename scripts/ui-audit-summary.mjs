#!/usr/bin/env node
// Summarises the findings of e2e/ui-audit.sh (M13a-1), so fixes can be planned and checked by cause.
//
//   node scripts/ui-audit-summary.mjs <findings dir> [more dirs]   e.g. build/ui-audit/findings
//   node scripts/ui-audit-summary.mjs --tsv <dirs>                  every kept finding, one per line
//
// Reads findings-<size>-f<font>.tsv (kind, scene, size, locale, font, detail). A later directory
// replaces an earlier one's file of the same name (a re-run of one size).
// Overflow lines from before the line-width fix ("a..b of w px" with b-a <= w) were centred text, not
// overflow, and are dropped; the test no longer reports them.
import fs from 'node:fs';
import path from 'node:path';

const args = process.argv.slice(2);
const asTsv = args[0] === '--tsv' && args.shift();
if (!args.length) { console.error('usage: ui-audit-summary.mjs [--tsv] <findings dir> ...'); process.exit(2); }

const files = new Map();
for (const dir of args) {
  for (const f of fs.readdirSync(dir)) if (/^findings-.*\.tsv$/.test(f)) files.set(f, path.join(dir, f));
}
const rows = [];
let dropped = 0;
for (const file of files.values()) {
  for (const line of fs.readFileSync(file, 'utf8').split('\n')) {
    if (!line.trim()) continue;
    const [kind, scene, size, locale, font, detail] = line.split('\t');
    const m = kind === 'overflow' && detail.match(/\((-?\d+)\.\.(-?\d+) of (\d+) px\)/);
    if (m && Number(m[2]) - Number(m[1]) <= Number(m[3]) + 1) { dropped++; continue; }
    const text = (detail.match(/^«(.*?)»/) || [])[1] ?? '';
    const dp = (detail.match(/(\d+)x(\d+) dp$/) || []).slice(1).join('x');
    rows.push({ kind, scene, size, locale, font, detail, text, dp });
  }
}
if (asTsv) {
  for (const r of rows) console.log([r.kind, r.scene, r.size, r.locale, r.font, r.detail].join('\t'));
  process.exit(0);
}

const count = (list, key) => {
  const m = new Map();
  for (const r of list) m.set(key(r), (m.get(key(r)) ?? 0) + 1);
  return [...m].sort((a, b) => b[1] - a[1]);
};
const show = (title, pairs, n = 40) => {
  console.log(`\n## ${title}`);
  for (const [k, v] of pairs.slice(0, n)) console.log(`${String(v).padStart(6)}  ${k}`);
};
console.log(`${rows.length} findings from ${files.size} runs (${dropped} centred-text overflow lines dropped)`);
show('by kind', count(rows, (r) => r.kind));
show('by kind, size and font', count(rows, (r) => `${r.kind} ${r.size} ${r.font}`));
show('by kind and locale', count(rows, (r) => `${r.kind} ${r.locale}`));
const targets = rows.filter((r) => r.kind === 'target');
const labels = new Map();
for (const r of targets) labels.set(r.dp, new Set([...(labels.get(r.dp) ?? []), r.text]));
show('targets by size in dp (with labels)', count(targets, (r) => r.dp).map(([dp, n]) => [`${dp}  ${[...labels.get(dp)].slice(0, 6).join(' | ')}`, n]));
show('text findings by scene', count(rows.filter((r) => r.kind !== 'target'), (r) => r.scene), 80);
show('English text findings at font 1.0 by text', count(rows.filter((r) => r.kind !== 'target' && r.locale === 'en' && r.font === 'f1.0'), (r) => `${r.kind} «${r.text}» (${r.scene})`), 80);
