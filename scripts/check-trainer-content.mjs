#!/usr/bin/env node
// Lists every speech-trainer exercise that has no drawing or no string, for every language file in
// app/src/main/assets/trainer/ (M09 Done when 3). The app looks these up by name at run time and
// falls back to the exercise id, so a missing one would not fail the build; this script does.
//
// Checked per exercise row: res/drawable/<drawing>.xml, the string <string>, for a syllable also
// <string>_hint (its "as in" word), and the cue list trainer_cue_<drawing> (a string-array).
// Practice word files (practice-<lang>.tsv, M09d Done when 3) get the same checks, and each row
// must be a word whose sound (its consonant) is one the exercise file of that language already
// practises, with an id the exercise file does not use. Strings are read from every values/*.xml.
// Exits 1 when anything is missing or no exercise file exists.
//
// Usage: node scripts/check-trainer-content.mjs [projectRoot]

import { readFileSync, readdirSync, existsSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = process.argv[2] ?? join(dirname(fileURLToPath(import.meta.url)), '..');
const main = join(root, 'app', 'src', 'main');
const assetDir = join(main, 'assets', 'trainer');
const drawableDir = join(main, 'res', 'drawable');
const valuesDir = join(main, 'res', 'values');

const HEADER = 'id\tkind\tconsonant\tvowel\tscored\tdrawing\tstring';

/** Names of the <string> and <string-array> resources in the English (source) values files. */
function resources(dir) {
  const xml = readdirSync(dir).filter((f) => f.endsWith('.xml')).map((f) => readFileSync(join(dir, f), 'utf8')).join('\n');
  const strings = new Set([...xml.matchAll(/<string\s+name="([^"]+)"/g)].map((m) => m[1]));
  const arrays = new Set([...xml.matchAll(/<string-array\s+name="([^"]+)"/g)].map((m) => m[1]));
  return { strings, arrays };
}

/** The exercise rows of one file: data rows after the format, language and header lines. */
function rows(file) {
  const lines = readFileSync(file, 'utf8').replace(/^﻿/, '').split(/\r?\n/)
    .map((text, i) => ({ n: i + 1, text })).filter(({ text }) => text.trim() !== '' && !text.startsWith('#'));
  const header = lines.findIndex(({ text }) => text === HEADER);
  if (header < 0) throw new Error(`${file}: no header line '${HEADER.replaceAll('\t', '\\t')}'`);
  return lines.slice(header + 1).map(({ n, text }) => {
    const [id, kind, consonant, , , drawing, key] = text.split('\t');
    return { n, id, kind, consonant, drawing, key };
  });
}

function check() {
  if (!existsSync(assetDir)) return { files: 0, missing: [`no folder ${assetDir}`] };
  const files = readdirSync(assetDir).filter((f) => /^exercises-[a-z]+\.tsv$/.test(f)).sort();
  if (files.length === 0) return { files: 0, missing: [`no exercises-<lang>.tsv in ${assetDir}`] };
  const { strings, arrays } = resources(valuesDir);
  const missing = [];
  let count = 0;
  const checkRow = (f, r) => {
    count++;
    const where = `${f}:${r.n} ${r.id}`;
    if (!r.drawing || !existsSync(join(drawableDir, `${r.drawing}.xml`))) missing.push(`${where}: no drawing res/drawable/${r.drawing}.xml`);
    if (!r.key || !strings.has(r.key)) missing.push(`${where}: no string ${r.key}`);
    if (r.kind === 'syllable' && !strings.has(`${r.key}_hint`)) missing.push(`${where}: no string ${r.key}_hint`);
    if (r.drawing && !arrays.has(`trainer_cue_${r.drawing}`)) missing.push(`${where}: no string-array trainer_cue_${r.drawing}`);
    return where;
  };
  let practiceFiles = 0;
  for (const f of files) {
    const exercises = rows(join(assetDir, f));
    exercises.forEach((r) => checkRow(f, r));
    const practice = f.replace(/^exercises-/, 'practice-');
    if (!existsSync(join(assetDir, practice))) continue;
    practiceFiles++;
    const ids = new Set(exercises.map((r) => r.id));
    const sounds = new Set(exercises.map((r) => r.consonant).filter((c) => c && c !== '-'));
    for (const r of rows(join(assetDir, practice))) {
      const where = checkRow(practice, r);
      if (r.kind !== 'word') missing.push(`${where}: not a word`);
      if (!r.consonant || r.consonant === '-' || !sounds.has(r.consonant)) missing.push(`${where}: no sounds (consonant '${r.consonant}' is not in ${f})`);
      if (ids.has(r.id)) missing.push(`${where}: id also used in ${f}`);
    }
  }
  if (practiceFiles !== files.length) missing.push(`practice files for ${practiceFiles} of ${files.length} languages`);
  return { files: files.length, count, missing };
}

try {
  const { files, count, missing } = check();
  for (const m of missing) console.log(`MISSING ${m}`);
  if (missing.length > 0) {
    console.log(`FAIL ${missing.length} missing`);
    process.exit(1);
  }
  console.log(`OK ${count} exercises and practice words in ${files} language(s): every one has a drawing, its strings and its sounds`);
} catch (e) {
  console.log(`FAIL ${e.message}`);
  process.exit(1);
}
