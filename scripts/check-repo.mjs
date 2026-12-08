#!/usr/bin/env node
// Repository checks of M01 (docs/plan.md, Done when 2 and 5):
//  - the merged app manifests ask for no storage permission and keep backup off;
//  - git tracks no APK or app bundle outside legacy/.
// Run after `./gradlew :app:assembleDebug`: node scripts/check-repo.mjs
// Exit code 0 only when every check ran and passed. Each check prints how much it covered.
import { execFileSync } from 'node:child_process';
import { existsSync, readdirSync, readFileSync, statSync } from 'node:fs';
import { join, relative } from 'node:path';

const root = new URL('..', import.meta.url).pathname.replace(/^\/([A-Za-z]:)/, '$1');
const FORBIDDEN = [
  'android.permission.MANAGE_EXTERNAL_STORAGE',
  'android.permission.WRITE_EXTERNAL_STORAGE',
  'android.permission.READ_EXTERNAL_STORAGE',
  'android.permission.READ_MEDIA_AUDIO',
  'android.permission.READ_MEDIA_IMAGES',
  'android.permission.READ_MEDIA_VIDEO',
];
let failures = 0;
const fail = (msg) => { failures++; console.log(`FAIL ${msg}`); };

// Merged manifests are what ships: libraries can add permissions the app's own manifest never names.
function findManifests(dir, out = []) {
  if (!existsSync(dir)) return out;
  for (const name of readdirSync(dir)) {
    const p = join(dir, name);
    if (statSync(p).isDirectory()) findManifests(p, out);
    else if (name === 'AndroidManifest.xml' && /merged_manifests?[\\/]/.test(p) && !/androidTest/i.test(p)) out.push(p);
  }
  return out;
}

const manifests = findManifests(join(root, 'app', 'build', 'intermediates'));
if (manifests.length === 0) fail('no merged manifest found: run ./gradlew :app:assembleDebug first');
for (const file of manifests) {
  const xml = readFileSync(file, 'utf8');
  const rel = relative(root, file);
  for (const permission of FORBIDDEN) {
    if (xml.includes(`"${permission}"`)) fail(`${rel} asks for ${permission}`);
  }
  if (!/android:allowBackup="false"/.test(xml)) fail(`${rel} does not set android:allowBackup="false"`);
}
console.log(`manifests: checked ${manifests.length} merged manifest(s) for ${FORBIDDEN.length} storage permissions and allowBackup`);

const tracked = execFileSync('git', ['ls-files', '-z'], { cwd: root, encoding: 'utf8' }).split('\0').filter(Boolean);
const packages = tracked.filter((f) => /\.(apk|aab)$/i.test(f));
const outside = packages.filter((f) => !f.startsWith('legacy/'));
outside.forEach((f) => fail(`APK tracked outside legacy/: ${f}`));
console.log(`git: checked ${tracked.length} tracked files; ${packages.length} APK/AAB, all inside legacy/: ${outside.length === 0}`);

console.log(failures === 0 ? 'PASS' : `${failures} failure(s)`);
process.exit(failures === 0 ? 0 : 1);
