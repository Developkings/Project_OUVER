// Shared by the release checks that prove a debug-only feature stays out of an APK
// (check-release-recording.mjs, M03; check-release-bench.mjs, M09e).
//
// It reads every entry of the APK (a zip) and searches file names and contents, as UTF-8 and as
// UTF-16 (resources and the binary manifest store strings as UTF-16), for the given markers.
import { readFileSync } from 'node:fs';
import { inflateRawSync } from 'node:zlib';

/** The zip's entries, each with a lazy reader for its uncompressed bytes. */
export function entries(buf) {
  // End of central directory: signature 0x06054b50 within the last 64 KB + 22 bytes.
  let eocd = -1;
  for (let i = buf.length - 22; i >= Math.max(0, buf.length - 65557); i--) {
    if (buf.readUInt32LE(i) === 0x06054b50) { eocd = i; break; }
  }
  if (eocd < 0) throw new Error('not a zip file');
  const count = buf.readUInt16LE(eocd + 10);
  let p = buf.readUInt32LE(eocd + 16);
  const out = [];
  for (let n = 0; n < count; n++) {
    if (buf.readUInt32LE(p) !== 0x02014b50) throw new Error('damaged central directory');
    const method = buf.readUInt16LE(p + 10);
    const size = buf.readUInt32LE(p + 20);
    const nameLen = buf.readUInt16LE(p + 28);
    const extraLen = buf.readUInt16LE(p + 30);
    const commentLen = buf.readUInt16LE(p + 32);
    const local = buf.readUInt32LE(p + 42);
    const name = buf.toString('utf8', p + 46, p + 46 + nameLen);
    const dataAt = local + 30 + buf.readUInt16LE(local + 26) + buf.readUInt16LE(local + 28);
    const raw = buf.subarray(dataAt, dataAt + size);
    out.push({ name, data: () => (method === 0 ? raw : method === 8 ? inflateRawSync(raw) : Buffer.alloc(0)), method });
    p += 46 + nameLen + extraLen + commentLen;
  }
  return out;
}

/**
 * Checks one APK named on the command line for [markers] and prints the result. Returns the exit
 * code: 0 when clean, 1 when any marker is found (each one is printed), 2 on bad arguments or an
 * unreadable file. [what] names the feature in the messages, [script] the usage line.
 */
export function checkApk(argv, markers, what, script) {
  const file = argv[2];
  if (!file || argv.length > 3) {
    console.error(`usage: node ${script} <apk>`);
    return 2;
  }
  let buf;
  try {
    buf = readFileSync(file);
  } catch (e) {
    console.error(`cannot read ${file}: ${e.message}`);
    return 2;
  }
  let list;
  try {
    list = entries(buf);
  } catch (e) {
    console.error(`${file}: ${e.message}`);
    return 2;
  }
  const needles = markers.flatMap((m) => [
    { m, bytes: Buffer.from(m, 'utf8'), as: 'UTF-8' },
    { m, bytes: Buffer.from(m, 'utf16le'), as: 'UTF-16' },
  ]);
  const found = [];
  for (const e of list) {
    for (const m of markers) if (e.name.includes(m)) found.push(`${e.name}: file name holds "${m}"`);
    if (e.method !== 0 && e.method !== 8) {
      found.push(`${e.name}: unknown compression ${e.method}, cannot be checked`);
      continue;
    }
    const data = e.data();
    for (const n of needles) if (data.includes(n.bytes)) found.push(`${e.name}: holds "${n.m}" (${n.as})`);
  }
  if (found.length) {
    for (const f of found) console.log(`FAIL ${f}`);
    console.log(`FAIL ${found.length} ${what} marker(s) in ${file}`);
    return 1;
  }
  console.log(`OK no ${what} markers in ${list.length} entries of ${file}`);
  return 0;
}
