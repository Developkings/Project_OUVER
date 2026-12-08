#!/usr/bin/env node
// Checks every translation of the app against the English source (M12).
//
// Usage:
//   node scripts/check-strings.mjs              checks all five locales (pt de fr it es)
//   node scripts/check-strings.mjs pt de        checks only the locales named
//   node scripts/check-strings.mjs pt --list    also prints the English text of each missing string
// Exits 1 when anything fails. A locale whose folder does not exist yet is reported as missing, not
// as a crash, so the script can run while later locales are still to come.
//
// Per locale it reports:
//   - missing strings: each translatable English string (except trainer-language words) must exist;
//   - extra strings: a name English does not have, marks not translatable, or that is a trainer target;
//   - kind, item count, plural items and empty texts;
//   - placeholders: each text carries its English source's placeholders (a plural "one" may drop the
//     number, as "uma palavra" for "1 word");
//   - quotes: an apostrophe or quote aapt2 would reject;
//   - glossary: where the English source uses a term of docs/glossary.md, the translation uses the
//     glossary's term for that locale (exceptions are listed in the glossary itself).

import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { ROOT, RES, LOCALES, TARGETS, OPTIONAL, localeDir, readValues, placeholders, unescapedQuote } from './lib/strings.mjs';

const GLOSSARY = 'docs/glossary.md';
// Plural quantities Android uses for each locale (CLDR); "one" and "other" are required everywhere.
const QUANTITIES = { pt: ['one', 'many', 'other'], de: ['one', 'other'], fr: ['one', 'many', 'other'], it: ['one', 'many', 'other'], es: ['one', 'many', 'other'] };

const cells = (line) => line.trim().replace(/^\||\|$/g, '').split('|').map((c) => c.trim());
const terms = (cell) => cell.split(' / ').map((t) => t.replace(/`/g, '').trim()).filter((t) => t && t !== '—');

/**
 * Reads the two tables of the glossary: "Checked terms" (English pattern, then one column per locale,
 * each a list of patterns separated by " / ") and "Exceptions" (string name, locale, English pattern).
 */
export function readGlossary(md) {
  const section = (title) => {
    const start = md.indexOf(`## ${title}`);
    if (start < 0) throw new Error(`${GLOSSARY} has no "## ${title}" section`);
    const rest = md.slice(start).split('\n').slice(1);
    const end = rest.findIndex((l) => l.startsWith('## '));
    return (end < 0 ? rest : rest.slice(0, end)).filter((l) => l.trim().startsWith('|'));
  };
  const [head, , ...rows] = section('Checked terms');
  const cols = cells(head).map((c) => c.toLowerCase());
  const entries = rows.map((r) => {
    const c = cells(r);
    const english = terms(c[0])[0];
    const byLocale = {};
    for (const loc of LOCALES) {
      const i = cols.indexOf(loc);
      if (i < 0) throw new Error(`${GLOSSARY}: no "${loc}" column in Checked terms`);
      byLocale[loc] = terms(c[i] ?? '').map((t) => new RegExp(t, 'iu'));
    }
    return { english, match: new RegExp(`\\b${english}`, 'i'), byLocale };
  });
  const exceptions = section('Exceptions').slice(2).map((r) => {
    const [name, locale, english] = cells(r).map((c) => c.replace(/`/g, ''));
    return `${name}|${locale}|${english}`;
  });
  return { entries, exceptions: new Set(exceptions) };
}

const sourceFor = (e, l, i) => (e.kind === 'plurals' ? (e.texts[e.quantities.indexOf(l.quantities[i])] ?? e.texts[e.quantities.indexOf('other')]) : e.texts[i]);

/** Checks one locale; returns { missing[], fails[] }, or null when the locale's folder does not exist. */
export function checkLocale(locale, en, glossary) {
  const tr = readValues(localeDir(locale));
  if (!tr) return null;
  const missing = [];
  const fails = [];
  const required = [...en].filter(([n, e]) => e.translatable && ![...TARGETS, ...OPTIONAL].some((r) => r.test(n)));
  for (const [n, e] of required) {
    const t = tr.get(n);
    if (!t) { missing.push(n); continue; }
    if (t.kind !== e.kind) { fails.push(`${n}: is a ${t.kind} in ${locale}, a ${e.kind} in English`); continue; }
    if (e.kind === 'string-array' && t.texts.length !== e.texts.length) fails.push(`${n}: ${t.texts.length} items in ${locale}, ${e.texts.length} in English`);
    if (e.kind === 'plurals') {
      for (const q of ['one', 'other']) if (!t.quantities.includes(q)) fails.push(`${n}: no "${q}" item in ${locale}`);
      for (const q of t.quantities) if (!QUANTITIES[locale].includes(q)) fails.push(`${n}: "${q}" is not a plural quantity of ${locale}`);
    }
    if (t.texts.some((x) => !x.trim())) fails.push(`${n}: an empty text in ${locale}`);
  }
  for (const [n, t] of tr) {
    const e = en.get(n);
    if (!e) { fails.push(`${n}: in ${locale} but not in English (renamed or removed?)`); continue; }
    if (!e.translatable) { fails.push(`${n}: marked not translatable in English, but in ${locale}`); continue; }
    if (TARGETS.some((r) => r.test(n))) { fails.push(`${n}: a trainer target, never translated, but in ${locale}`); continue; }
    if (t.kind !== e.kind) continue;
    t.texts.forEach((text, i) => {
      const label = `${n}${t.kind === 'string' ? '' : `[${t.quantities[i] ?? i}]`}`;
      if (unescapedQuote(t.raws[i])) fails.push(`${label}: an apostrophe or quote without a backslash in ${locale}`);
      const source = sourceFor(e, t, i);
      if (source === undefined) return;
      const want = placeholders(source);
      const got = placeholders(text);
      const optional = e.kind === 'plurals' && t.quantities[i] === 'one';
      if (want.join() !== got.join() && !(optional && got.every((g) => want.includes(g)))) {
        fails.push(`${label}: placeholders ${got.join(' ') || '(none)'} in ${locale}, ${want.join(' ') || '(none)'} in English`);
      }
    });
    if (OPTIONAL.some((r) => r.test(n))) continue;
    const english = e.texts.join('\n');
    const translated = t.texts.join('\n');
    for (const g of glossary.entries) {
      const want = g.byLocale[locale];
      if (!want.length || !g.match.test(english) || glossary.exceptions.has(`${n}|${locale}|${g.english}`)) continue;
      if (!want.some((r) => r.test(translated))) fails.push(`${n}: English uses "${g.english}", but ${locale} has none of ${want.map((r) => `"${r.source}"`).join(', ')}`);
    }
  }
  return { missing, fails };
}

export function check(locales = LOCALES) {
  const en = readValues(`${RES}/values`);
  const glossary = readGlossary(readFileSync(join(ROOT, GLOSSARY), 'utf8'));
  return { en, results: locales.map((locale) => ({ locale, result: checkLocale(locale, en, glossary) })) };
}

const isMain = process.argv[1] && fileURLToPath(import.meta.url).replace(/\\/g, '/').toLowerCase() === process.argv[1].replace(/\\/g, '/').toLowerCase();
if (isMain) {
  const args = process.argv.slice(2);
  const asked = args.filter((a) => !a.startsWith('--'));
  const unknown = asked.filter((a) => !LOCALES.includes(a));
  if (unknown.length) { console.log(`Unknown locale ${unknown.join(', ')}. Known: ${LOCALES.join(' ')}`); process.exit(2); }
  const { en, results } = check(asked.length ? asked : LOCALES);
  let failed = false;
  for (const { locale, result } of results) {
    if (!result) { console.log(`MISSING LOCALE ${locale}: ${localeDir(locale)}/ does not exist yet`); failed = true; continue; }
    const { missing, fails } = result;
    for (const n of missing) {
      console.log(`MISSING ${locale} ${n}`);
      if (args.includes('--list')) for (const t of en.get(n).texts) console.log(`    ${t}`);
    }
    for (const f of fails) console.log(`FAIL ${locale} ${f}`);
    if (missing.length || fails.length) failed = true;
    console.log(`${missing.length || fails.length ? 'FAIL' : 'OK  '} ${locale}: ${missing.length} missing, ${fails.length} other faults`);
  }
  process.exit(failed ? 1 : 0);
}
