#!/usr/bin/env node
// Generates the in-app attribution page's data from THIRD_PARTY.md (M11), so the page and the
// record of every library and asset cannot drift apart.
//
// Usage:
//   node scripts/gen-attribution.mjs          writes the two generated files below
//   node scripts/gen-attribution.mjs --check  writes nothing; exits 1 if either file is out of date
//
// Output:
//   app/src/main/res/values/attribution.xml                    names, uses and licences as strings
//   app/src/main/kotlin/org/ouver/app/settings/AttributionData.kt  the rows, in page order
//
// Only what ships or is downloaded by the app is listed: "Libraries in the app", "Fonts in the app",
// "Word lists in the app", the speech models and the CC0 drawing sources the trainer's drawings are
// traced from, and the supporter logo used with permission (M09d-b). Build, test and test-only tools (Piper, the tugão voice) are never shown as shipped.
// scripts/check-attribution.mjs uses build() to compare the Gradle files with the page.

import { readFileSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..');
export const XML_OUT = 'app/src/main/res/values/attribution.xml';
export const KT_OUT = 'app/src/main/kotlin/org/ouver/app/settings/AttributionData.kt';

// Licence texts shipped in app/src/main/assets/licenses/, by the licence a row names.
const LICENCE_FILES = {
  'Apache-2.0': 'licenses/Apache-2.0.txt',
  MIT: 'licenses/MIT-usb-serial-for-android.txt',
};

/** The body of one "## <title>" section, up to the next "## ". */
function section(md, title) {
  const start = md.indexOf(`\n## ${title}`);
  if (start < 0) throw new Error(`THIRD_PARTY.md has no section "${title}"`);
  const rest = md.slice(start + 4 + title.length);
  const end = rest.search(/\n#{1,2} /);
  return end < 0 ? rest : rest.slice(0, end);
}

/** The first table in a section, as objects keyed by header. */
function table(body, title) {
  const lines = body.split('\n').filter((l) => l.startsWith('|'));
  if (lines.length < 3) throw new Error(`section "${title}" has no table`);
  const cells = (l) => l.slice(1, -1).split('|').map((c) => c.trim());
  const head = cells(lines[0]);
  return lines.slice(2).map((l) => {
    const row = cells(l);
    if (row.length !== head.length) throw new Error(`section "${title}": a row has ${row.length} cells, not ${head.length}`);
    return Object.fromEntries(head.map((h, i) => [h, row[i]]));
  });
}

const firstUrl = (text, where) => {
  const m = /https?:\/\/[^\s,)]+/.exec(text);
  if (!m) throw new Error(`${where}: no source link`);
  return m[0].replace(/\.$/, '');
};
const nameOf = (cell) => cell.split(' (')[0].replace(/`/g, '').trim();
const licenceOf = (cell) => cell.split(' (')[0].trim();
const coversOf = (cell) => [...cell.matchAll(/`([\w.-]+:[\w.-]+)`/g)].map((m) => m[1]);
const slug = (s) => s.toLowerCase().normalize('NFD').replace(/[^a-z0-9]+/g, '_').replace(/^_|_$/g, '');

function need(row, key, where) {
  const v = row[key];
  if (!v) throw new Error(`${where}: column "${key}" is empty`);
  return v;
}

/** Every row of the page, in order: group, id, name, use, licence, link, licence text or link, coordinates. */
export function build(md) {
  const rows = [];
  for (const r of table(section(md, 'Libraries in the app'), 'Libraries in the app')) {
    const where = `Libraries in the app: ${r.Library}`;
    const licence = licenceOf(need(r, 'Licence', where));
    const file = LICENCE_FILES[licence];
    if (!file) throw new Error(`${where}: no licence text for "${licence}" in LICENCE_FILES`);
    rows.push({
      group: 'CODE', name: nameOf(need(r, 'Library', where)), use: need(r, 'Used for', where), licence,
      url: firstUrl(r.Source, where), licenceFile: file, licenceUrl: null, covers: coversOf(r.Library),
    });
  }
  for (const r of table(section(md, 'Fonts in the app'), 'Fonts in the app')) {
    const where = `Fonts in the app: ${r.Font}`;
    const lic = need(r, 'Licence', where);
    const file = /`([^`]+\.txt)`/.exec(lic);
    if (!file) throw new Error(`${where}: the licence names no text file`);
    rows.push({
      group: 'FONTS', name: nameOf(need(r, 'Font', where)), use: need(r, 'Used for', where), licence: licenceOf(lic),
      url: firstUrl(r.Source, where), licenceFile: `licenses/${file[1]}`, licenceUrl: null, covers: [],
    });
  }
  // The data rows are prose sections; their licence and link are read from the text, and a change
  // there that loses either one fails here.
  const words = section(md, 'Word lists in the app');
  const wordsLicence = /CC BY-SA 4\.0 \((https:\/\/creativecommons\.org\/licenses\/by-sa\/4\.0\/)\)/.exec(words);
  if (!wordsLicence || !words.includes('Hermit Dave')) throw new Error('Word lists in the app: author or CC BY-SA 4.0 link missing');
  rows.push({
    group: 'DATA', name: 'FrequencyWords by Hermit Dave', use: 'Word suggestions, unchanged lists from OpenSubtitles 2018',
    licence: 'CC BY-SA 4.0', url: firstUrl(words.slice(words.indexOf('Source:')), 'Word lists'), licenceFile: null, licenceUrl: wordsLicence[1], covers: [],
  });
  const models = section(md, 'Speech models (downloaded by the user, not shipped in the APK)');
  if (!/Vosk small models, Apache-2\.0/.test(models)) throw new Error('Speech models: "Vosk small models, Apache-2.0" missing');
  rows.push({
    group: 'DATA', name: 'Vosk speech models', use: 'Speech models you download in the app',
    licence: 'Apache-2.0', url: firstUrl(models, 'Speech models'), licenceFile: LICENCE_FILES['Apache-2.0'], licenceUrl: null, covers: [],
  });
  // M12d: the Dutch accurate model is not Apache-2.0, so it gets a row of its own with its licence.
  const nc = /\| Dutch \| (vosk-model-nl-[^ |]+) \|[^\n]*CC BY-NC-SA 4\.0 \((https:\/\/creativecommons\.org\/licenses\/by-nc-sa\/4\.0\/)\)/.exec(models);
  if (!nc) throw new Error('Speech models: the Dutch accurate model row with its CC BY-NC-SA 4.0 link is missing');
  rows.push({
    group: 'DATA', name: 'Vosk Dutch accurate model', use: 'The more accurate Dutch model, if you download it; non-commercial use only',
    licence: 'CC BY-NC-SA 4.0', url: firstUrl(models, 'Speech models'), licenceFile: null, licenceUrl: nc[2], covers: [],
  });
  const drawings = section(md, 'Drawing sources (not shipped)');
  const cc0 = /CC0 1\.0 \(public domain dedication, (https:\/\/creativecommons\.org\/publicdomain\/zero\/1\.0\/)\)/.exec(drawings);
  if (!cc0 || !drawings.includes('Richard Wright and Dan McCloy')) throw new Error('Drawing sources: authors or CC0 link missing');
  rows.push({
    group: 'DATA', name: 'Mouth diagrams by Richard Wright and Dan McCloy', use: 'Traced and restyled for the speech trainer',
    licence: 'CC0 1.0', url: firstUrl(table(drawings, 'Drawing sources')[0].Source, 'Drawing sources'), licenceFile: null, licenceUrl: cc0[1], covers: [],
  });
  // Content used with its owner's written permission, not under an open licence: no licence text, no
  // licence page, and its "licence" is a translated phrase rather than a proper name.
  const logo = section(md, 'Supporter logo in the app (used with permission)');
  if (!/not under an open licence/.test(logo) || !/written permission/.test(logo) || !logo.includes('OUVIR')) {
    throw new Error('Supporter logo: "OUVIR", "not under an open licence" or "written permission" missing');
  }
  rows.push({
    group: 'PERMISSION', name: 'OUVIR logo', use: 'Shown on About, to name the association that supports the project',
    licence: 'Used with written permission', licenceTranslatable: true, url: null, licenceFile: null, licenceUrl: null, covers: [],
  });
  const ids = new Set();
  for (const r of rows) {
    r.id = slug(r.name);
    if (ids.has(r.id)) throw new Error(`two rows share the id ${r.id}`);
    ids.add(r.id);
  }
  return rows;
}

const xmlText = (s) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/\\/g, '\\\\').replace(/'/g, "\\'").replace(/"/g, '\\"').replace(/^([@?])/, '\\$1');
const ktText = (s) => s.replace(/\\/g, '\\\\').replace(/"/g, '\\"').replace(/\$/g, '\\$');

export function render(rows) {
  const xml = [
    '<?xml version="1.0" encoding="utf-8"?>',
    '<!-- Generated by scripts/gen-attribution.mjs from THIRD_PARTY.md. Do not edit; run the script. -->',
    '<!-- Names and licences are proper names and stay as they are; each use is translated. -->',
    '<resources>',
    ...rows.flatMap((r) => [
      `    <string name="attr_${r.id}_name" translatable="false">${xmlText(r.name)}</string>`,
      `    <string name="attr_${r.id}_use">${xmlText(r.use)}</string>`,
      `    <string name="attr_${r.id}_licence"${r.licenceTranslatable ? '' : ' translatable="false"'}>${xmlText(r.licence)}</string>`,
    ]),
    '</resources>',
    '',
  ].join('\n');
  const kt = [
    '// Generated by scripts/gen-attribution.mjs from THIRD_PARTY.md. Do not edit; run the script.',
    'package org.ouver.app.settings',
    '',
    'import org.ouver.app.R',
    '',
    '/** The attribution page\'s rows, in page order (M11). */',
    'internal object AttributionData {',
    '    val credits: List<Credit> = listOf(',
    ...rows.flatMap((r) => [
      ...(r.covers.length ? [`        // covers: ${r.covers.join(', ')}`] : []),
      `        Credit(CreditGroup.${r.group}, R.string.attr_${r.id}_name, R.string.attr_${r.id}_use, R.string.attr_${r.id}_licence, ${r.url ? `"${ktText(r.url)}"` : 'null'}, ${r.licenceFile ? `"${ktText(r.licenceFile)}"` : 'null'}, ${r.licenceUrl ? `"${ktText(r.licenceUrl)}"` : 'null'}),`,
    ]),
    '    )',
    '}',
    '',
  ].join('\n');
  return { xml, kt };
}

export function generate() {
  return render(build(readFileSync(join(ROOT, 'THIRD_PARTY.md'), 'utf8')));
}

// Run as a script, not imported by the check.
const isMain = process.argv[1] && fileURLToPath(import.meta.url).replace(/\\/g, '/').toLowerCase() === process.argv[1].replace(/\\/g, '/').toLowerCase();
if (isMain) {
  try {
    const { xml, kt } = generate();
    if (process.argv.includes('--check')) {
      const stale = [[XML_OUT, xml], [KT_OUT, kt]].filter(([p, want]) => {
        try { return readFileSync(join(ROOT, p), 'utf8') !== want; } catch { return true; }
      });
      if (stale.length) {
        console.log(`FAIL out of date: ${stale.map(([p]) => p).join(', ')}. Run node scripts/gen-attribution.mjs`);
        process.exit(1);
      }
      console.log('OK attribution files match THIRD_PARTY.md');
    } else {
      writeFileSync(join(ROOT, XML_OUT), xml);
      writeFileSync(join(ROOT, KT_OUT), kt);
      console.log(`wrote ${XML_OUT} and ${KT_OUT}`);
    }
  } catch (e) {
    console.log(`FAIL ${e.message}`);
    process.exit(1);
  }
}
