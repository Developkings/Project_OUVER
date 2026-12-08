// Self-test for visual-check.mjs diff: draws a 640x400 base image and a copy with a new 20 px square
// (the size of the rail icon a 0.2% share threshold once missed), then checks that diff flags the copy
// as UNEXPECTED (exit 1) and accepts it when the screen is listed in --changed (exit 0). Identical images
// must pass. Run after any change to visual-check.mjs:
//   node visual-check-test.mjs
import { execFileSync } from 'node:child_process';
import { mkdtempSync, mkdirSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { connect, launchBrowser } from './cdp.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const root = mkdtempSync(join(tmpdir(), 'vc-test-'));
const [a, b] = [join(root, 'approved'), join(root, 'current')];
mkdirSync(a);
mkdirSync(b);

// Draw both images in a headless page, so the test needs no image library.
const browser = await launchBrowser({ profileName: 'sk-visual-check-test' });
let pngs;
try {
  const page = (await (await fetch(`http://127.0.0.1:${browser.port}/json/list`)).json()).find((t) => t.type === 'page');
  const cdp = await connect(page.webSocketDebuggerUrl);
  const { result } = await cdp.send('Runtime.evaluate', {
    returnByValue: true,
    expression: `(() => {
      const draw = (icon, w = 640) => {
        const c = document.createElement('canvas'); c.width = w; c.height = 400;
        const g = c.getContext('2d'); g.fillStyle = '#202024'; g.fillRect(0, 0, w, 400);
        g.fillStyle = '#c8a060'; g.fillRect(40, 40, 200, 120);
        if (icon) { g.fillStyle = '#f0f0f0'; g.fillRect(300, 60, 20, 20); }
        return c.toDataURL('image/png').split(',')[1];
      };
      return { base: draw(false), icon: draw(true), wider: draw(false, 720) };
    })()`,
  });
  cdp.close();
  pngs = result.value;
} finally {
  browser.close();
}
const put = (dir, name, data) => writeFileSync(join(dir, name), Buffer.from(data, 'base64'));
put(a, 'home-desktop.png', pngs.base);
put(b, 'home-desktop.png', pngs.icon);
put(a, 'setup-phone.png', pngs.base);
put(b, 'setup-phone.png', pngs.base);
// A shot that changed size: the diff once counted it as unchanged (Infinity came back from the page as null).
put(a, 'pour-tablet.png', pngs.base);
put(b, 'pour-tablet.png', pngs.wider);

let output = '';
const run = (changed, ...extra) => {
  try {
    output = execFileSync('node', [join(here, 'visual-check.mjs'), 'diff', a, b, '--changed', changed, '--out', join(root, 'out'), ...extra], { encoding: 'utf8', stdio: 'pipe' });
    return 0;
  } catch (e) {
    output = e.stdout;
    return e.status;
  }
};
const cases = [
  ['a new 20 px icon on a screen outside --changed fails', run('share,pour'), 1],
  ['the same change passes when the screen is in --changed', run('home,pour'), 0],
];
cases.push(['an identical file is skipped as byte-identical', output.includes('3 compared (1 byte-identical)') ? 0 : 1, 0]);
cases.push(
  ['a shot that changed size, outside --changed, fails', run('home'), 1],
);
// An approved shot that was not captured fails a full run, and passes a partial one.
put(a, 'about-phone.png', pngs.base);
cases.push(['a full run with an uncaptured shot fails', run('home,pour'), 1]);
cases.push(['a partial run with an uncaptured shot passes', run('home,pour', '--partial'), 0]);
cases.push(['a partial run still fails on an unexpected change', run('pour', '--partial'), 1]);
rmSync(root, { recursive: true, force: true });
let ok = true;
for (const [name, got, want] of cases) {
  const pass = got === want;
  ok &&= pass;
  console.log(`${pass ? 'ok  ' : 'FAIL'} ${name} (exit ${got}, expected ${want})`);
  if (!pass) console.log(output);
}
process.exit(ok ? 0 : 1);
