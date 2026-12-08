// Finds Chrome or Edge, starts it headless with a DevTools port and talks to a page over its WebSocket.
// No dependency: Node 22 has WebSocket and fetch. From Infinity Whisky Bottle (scripts/cdp.mjs).
import { spawn } from 'node:child_process';
import { existsSync, readFileSync, rmSync } from 'node:fs';
import { join } from 'node:path';
import { tmpdir } from 'node:os';

export const BROWSERS = [
  'C:/Program Files/Google/Chrome/Application/chrome.exe',
  'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
  '/usr/bin/google-chrome',
  '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
];

export const wait = (ms) => new Promise((r) => setTimeout(r, ms));

/** launchBrowser({ browser, profileName }) -> { port, close() } */
export async function launchBrowser({ browser = BROWSERS.find((p) => existsSync(p)), profileName = 'sk-cdp-profile' } = {}) {
  if (!browser) throw new Error('No Chrome or Edge found; pass --browser <path>');
  // One profile per launch: Chrome hands a second launch on the same profile to the browser already using
  // it and exits, so a browser left open by another run made every later launch time out (2026-11-12).
  const profile = join(tmpdir(), `${profileName}-${process.pid}-${Date.now()}`);
  const proc = spawn(browser, [
    '--headless=new', '--disable-gpu', '--hide-scrollbars', '--no-first-run', '--no-default-browser-check',
    `--user-data-dir=${profile}`, '--remote-debugging-port=0', 'about:blank',
  ], { stdio: 'ignore' });
  // The profile is only for this run. It is removed in close() itself, as callers often exit right after,
  // before an exit event could run; maxRetries waits out files the closing browser still holds.
  const close = () => {
    proc.kill();
    try { rmSync(profile, { recursive: true, force: true, maxRetries: 10, retryDelay: 200 }); } catch { /* left in temp */ }
  };
  const file = join(profile, 'DevToolsActivePort');
  for (let i = 0; i < 100; i++) {
    if (existsSync(file)) {
      // The browser may still be writing the file (EBUSY on Windows): try again on the next tick.
      let port = 0;
      try { port = parseInt(readFileSync(file, 'utf8'), 10); } catch { /* still being written */ } // first line: the port
      if (port > 0) return { port, close };
    }
    await wait(100);
  }
  close();
  throw new Error('The browser did not open a DevTools port within 10 s');
}

/** A minimal DevTools protocol client over one page's WebSocket. */
export function connect(wsUrl) {
  return new Promise((resolveConn, reject) => {
    const ws = new WebSocket(wsUrl);
    let id = 0;
    const pending = new Map();
    const listeners = new Map();
    ws.onmessage = (e) => {
      const msg = JSON.parse(e.data);
      if (msg.id && pending.has(msg.id)) {
        const { ok, fail } = pending.get(msg.id);
        pending.delete(msg.id);
        if (msg.error) fail(new Error(`${msg.error.message} (${msg.error.code})`));
        else ok(msg.result);
      } else if (msg.method) listeners.get(msg.method)?.forEach((fn) => fn(msg.params));
    };
    ws.onerror = () => reject(new Error(`DevTools connection failed: ${wsUrl}`));
    ws.onopen = () => resolveConn({
      send: (method, params = {}) => new Promise((ok, fail) => {
        pending.set(++id, { ok, fail });
        ws.send(JSON.stringify({ id, method, params }));
      }),
      once: (method) => new Promise((ok) => {
        const fns = listeners.get(method) ?? [];
        const fn = (p) => { listeners.set(method, fns.filter((f) => f !== fn)); ok(p); };
        listeners.set(method, [...fns, fn]);
      }),
      on: (method, fn) => listeners.set(method, [...(listeners.get(method) ?? []), fn]),
      close: () => ws.close(),
    });
  });
}

