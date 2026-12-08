// Checks that an APK carries none of the recording test (docs/plan.md, M03 Done when 3).
//
// Usage: node scripts/check-release-recording.mjs <apk>
//   e.g. node scripts/check-release-recording.mjs app/build/outputs/apk/release/app-release-unsigned.apk
// Exit 0 when clean, 1 when any marker is found (each one is printed), 2 on bad arguments or an
// unreadable file. Run on the debug APK it must fail: that is how the check itself is checked.
//
// It searches file names and contents (scripts/lib/apk-markers.mjs) for the recording test's
// classes, its file-format module, its prompt lists and its screen text.
import { checkApk } from './lib/apk-markers.mjs';

const MARKERS = [
  'org/ouver/app/recording', // the debug screen's classes (dex type names)
  'org.ouver.app.recording', // the same, as the manifest names them
  'org/ouver/recording', // the recording file format module
  'RecordingActivity',
  'recording-prompts', // the prompt list files
  'Recording test', // the screen title
  'ouver-recording-session', // the export file's app ID
];

process.exit(checkApk(process.argv, MARKERS, 'recording test', 'scripts/check-release-recording.mjs'));
