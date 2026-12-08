// Shared reading of Android string resources for the translation checks (M12).
// One parser for every script that compares a locale with the English source, so the rules for
// what counts as a string, a plural item or a placeholder live in one place.

import { readFileSync, existsSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

export const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..', '..');
export const RES = 'app/src/main/res';
// trainer_words.xml holds only practice words (never translated), so it is not read here.
export const STRING_FILES = ['strings.xml', 'attribution.xml'];
// The app's locales besides English, and the folder each one lives in.
export const LOCALES = ['pt', 'de', 'fr', 'it', 'es'];
export const localeDir = (locale) => `${RES}/values-${locale}`;
// Exercise targets and practice words are words of the trainer language, never app text: they must
// not appear in a locale at all.
export const TARGETS = [/^trainer_ex_/, /^trainer_pw_/];
// Calibration words are also trainer-language words. A locale may copy them (pt does, from M09d), but
// they are not required, since Android falls back to the English file, which holds the same words.
export const OPTIONAL = [/^trainer_word_/];

const unescape = (s) => s.replace(/\\'/g, "'").replace(/\\"/g, '"');

/** Every resource in one values file: name -> { kind, translatable, texts[], raws[], quantities[] }. */
export function parseValues(xml) {
  const out = new Map();
  const body = xml.replace(/<!--[\s\S]*?-->/g, '');
  for (const m of body.matchAll(/<(string|plurals|string-array)\s+name="([^"]+)"([^>]*)>([\s\S]*?)<\/\1>/g)) {
    const [, kind, name, attrs, inner] = m;
    const translatable = !/translatable="false"/.test(attrs);
    let raws;
    let quantities = [];
    if (kind === 'string') raws = [inner];
    else {
      const items = [...inner.matchAll(/<item(?:\s+quantity="([^"]+)")?\s*>([\s\S]*?)<\/item>/g)];
      raws = items.map((i) => i[2]);
      quantities = items.map((i) => i[1]);
    }
    out.set(name, { kind, translatable, texts: raws.map(unescape), raws, quantities });
  }
  return out;
}

/** All string resources of one values folder, or null when the folder does not exist. */
export function readValues(dir) {
  if (!existsSync(join(ROOT, dir))) return null;
  const all = new Map();
  for (const f of STRING_FILES) {
    const p = join(ROOT, dir, f);
    if (existsSync(p)) for (const [k, v] of parseValues(readFileSync(p, 'utf8'))) all.set(k, v);
  }
  return all;
}

/** Placeholders of a text, sorted, so "%1$s ... %2$d" compares regardless of word order. */
export const placeholders = (t) => [...t.matchAll(/%(\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[sdfxXc%]/g)].map((m) => m[0]).filter((p) => p !== '%%').sort();

/** An apostrophe or double quote that aapt2 would reject or drop: not escaped, in a text not wrapped in quotes. */
export const unescapedQuote = (raw) => !/^".*"$/s.test(raw.trim()) && /(^|[^\\])['"]/.test(raw);
