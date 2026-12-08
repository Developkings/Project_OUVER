#!/usr/bin/env node
// M11 Done when 3: every dependency the app ships, as declared in the Gradle files, appears on the
// in-app attribution page, and the page's generated files match THIRD_PARTY.md.
//
// Usage: node scripts/check-attribution.mjs        exits 1 and lists each miss
//
// Runtime dependencies are the implementation, api and runtimeOnly lines (and their release
// variants) of app/ and core/, resolved through gradle/libs.versions.toml. Build-time, test and
// debug-only lines (ksp, test*, androidTest*, debugImplementation) never reach a release APK.
// A dependency is on the page when its group:name is one of a row's coordinates in
// AttributionData.kt ("// covers:" lines), which the generator takes from THIRD_PARTY.md.

import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { KT_OUT, generate } from './gen-attribution.mjs';

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..');
const read = (p) => readFileSync(join(ROOT, p), 'utf8');
const GRADLE = ['app/build.gradle.kts', 'core/build.gradle.kts'];
const RUNTIME = /^\s*(implementation|api|runtimeOnly|releaseImplementation|releaseApi|releaseRuntimeOnly)\s*\(\s*(?:platform\s*\(\s*)?libs\.([\w.]+)/gm;

/** The [libraries] table of the version catalog: alias → group:name. */
function catalog(toml) {
  const body = toml.split(/^\[libraries\]/m)[1]?.split(/^\[/m)[0];
  if (!body) throw new Error('gradle/libs.versions.toml has no [libraries] table');
  const out = new Map();
  for (const line of body.split('\n')) {
    const m = /^([\w-]+)\s*=\s*\{\s*module\s*=\s*"([^"]+)"/.exec(line.trim());
    if (m) out.set(m[1], m[2]);
  }
  return out;
}

const fails = [];
try {
  const libs = catalog(read('gradle/libs.versions.toml'));
  const deps = [];
  for (const file of GRADLE) {
    for (const m of read(file).matchAll(RUNTIME)) {
      const alias = m[2].replace(/\./g, '-');
      const module = libs.get(alias);
      if (!module) fails.push(`${file}: libs.${m[2]} is not in the version catalog`);
      else deps.push({ file, module });
    }
  }
  if (deps.length === 0) fails.push('no runtime dependencies found in the Gradle files; the pattern no longer matches them');

  const page = read(KT_OUT);
  const covered = new Set([...page.matchAll(/^\s*\/\/ covers: (.+)$/gm)].flatMap((m) => m[1].split(',').map((s) => s.trim())));
  for (const d of deps) {
    if (!covered.has(d.module)) fails.push(`${d.file}: ${d.module} is not on the attribution page (add it to THIRD_PARTY.md, then run node scripts/gen-attribution.mjs)`);
  }

  const { xml, kt } = generate();
  if (read('app/src/main/res/values/attribution.xml') !== xml || page !== kt) {
    fails.push('the attribution files are out of date with THIRD_PARTY.md; run node scripts/gen-attribution.mjs');
  }
  if (fails.length === 0) console.log(`OK ${deps.length} runtime dependencies, all on the attribution page; generated files up to date`);
} catch (e) {
  fails.push(e.message);
}
for (const f of fails) console.log(`FAIL ${f}`);
process.exit(fails.length ? 1 : 0);
