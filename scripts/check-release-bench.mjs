// Checks that an APK carries none of the captions model bench (docs/plan.md, M09e Done when 4):
// no sherpa-onnx or ONNX Runtime library, no bench screen, no bench clips.
//
// Usage: node scripts/check-release-bench.mjs <apk>
//   e.g. node scripts/check-release-bench.mjs app/build/outputs/apk/release/app-release-unsigned.apk
//        node scripts/check-release-bench.mjs app/build/outputs/apk/beta/app-beta.apk
// Exit 0 when clean, 1 when any marker is found (each one is printed), 2 on bad arguments or an
// unreadable file. It must fail on the debug APK, and on a release APK built with sherpa-onnx
// (./gradlew :app:assembleRelease -Pouver.plantBenchInRelease=true): that is how the check is checked.
import { checkApk } from './lib/apk-markers.mjs';

const MARKERS = [
  'libsherpa-onnx', // the native libraries (lib/<abi>/libsherpa-onnx-jni.so and others)
  'libonnxruntime', // ONNX Runtime, which comes with sherpa-onnx
  'com/k2fsa/sherpa', // sherpa-onnx's Kotlin classes (dex type names)
  'org/ouver/app/bench', // the bench's classes
  'org.ouver.app.bench', // the same, as the manifest names them
  'BenchActivity',
  'assets/bench/', // the bench's clips
  'Captions model bench', // the screen title
  'Ouver model bench', // the launcher label
];

process.exit(checkApk(process.argv, MARKERS, 'model bench', 'scripts/check-release-bench.mjs'));
