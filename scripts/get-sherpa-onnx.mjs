#!/usr/bin/env node
// Fetches sherpa-onnx's Android library for the debug-only captions model bench (docs/plan.md, M09e
// item 4) into app/debug-libs/, which git ignores. The file comes from the project's GitHub release
// (it is not on Maven Central) and is kept only when its SHA-256 matches the pinned one, which
// app/build.gradle.kts checks again before every debug build.
//
// Usage: node scripts/get-sherpa-onnx.mjs     exit 0 when the file is in place and matches, 1 otherwise
//
// Licence: Apache-2.0 (sherpa-onnx), with ONNX Runtime (MIT) inside. See THIRD_PARTY.md.
import { createHash } from 'node:crypto';
import { existsSync, mkdirSync, readFileSync, renameSync, rmSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const VERSION = '2.0.3';
const SHA256 = '4c766e2e74c9d33d595338c21fe3b305c73ba45d47e96a235675c33142a2ec50';
const URL_ = `https://github.com/k2-fsa/sherpa-onnx/releases/download/v${VERSION}/sherpa-onnx-${VERSION}.aar`;
const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..');
const OUT = join(ROOT, 'app', 'debug-libs', `sherpa-onnx-${VERSION}.aar`);

const sha = (buf) => createHash('sha256').update(buf).digest('hex');

async function main() {
  if (existsSync(OUT) && sha(readFileSync(OUT)) === SHA256) {
    console.log(`OK ${OUT} is in place`);
    return 0;
  }
  mkdirSync(dirname(OUT), { recursive: true });
  const res = await fetch(URL_);
  if (!res.ok) {
    console.error(`FAIL download ${URL_}: HTTP ${res.status}`);
    return 1;
  }
  const buf = Buffer.from(await res.arrayBuffer());
  const got = sha(buf);
  if (got !== SHA256) {
    console.error(`FAIL ${URL_} has SHA-256 ${got}, expected ${SHA256}; nothing kept`);
    return 1;
  }
  // Written beside the target and renamed, so a cut-off run never leaves a half file under the real name.
  const part = `${OUT}.part`;
  writeFileSync(part, buf);
  rmSync(OUT, { force: true });
  renameSync(part, OUT);
  console.log(`OK ${OUT} (${buf.length} bytes)`);
  return 0;
}

process.exit(await main());
