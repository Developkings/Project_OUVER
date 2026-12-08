// Builds docs/terapeuta/informacao-terapeuta-da-fala.pdf from its Markdown: a print HTML (a small
// Markdown subset: headings, paragraphs, lists, numbered lists, tables, bold, italics, code) with a
// contact sheet of the Portuguese mouth drawings, converted from the Android vector drawables to
// inline SVG, then printed to A4 with page numbers by Microsoft Edge in headless mode.
// Usage: node scripts/build-terapeuta-pdf.mjs [--html-only]
// The same builder prints the other pt-PT documents (M09d tester note and consent form):
//   node scripts/build-terapeuta-pdf.mjs --in <file.md> --footer "<footer text>" [--pages N]
// The PDF is written beside the Markdown with the same name. --pages N fails the build when the
// PDF has more than N pages (the tester note must fit on one page).
// The intermediate HTML goes to the system temp folder; only the PDF is kept in docs/.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const arg = (name) => { const k = process.argv.indexOf(name); return k > 0 ? process.argv[k + 1] : undefined; };
const mdFile = path.resolve(root, arg('--in') ?? 'docs/terapeuta/informacao-terapeuta-da-fala.md');
if (!fs.existsSync(mdFile) || !mdFile.endsWith('.md')) { console.error('no Markdown file at', mdFile); process.exit(1); }
const pdfFile = mdFile.replace(/\.md$/, '.pdf');
const footer = arg('--footer') ?? 'Ouver · informação para terapeutas da fala';
const maxPages = arg('--pages') ? Number(arg('--pages')) : 0;
const htmlFile = path.join(os.tmpdir(), `ouver-${path.basename(mdFile, '.md')}.html`);
const EDGE = [
  'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
  'C:/Program Files/Microsoft/Edge/Application/msedge.exe',
];

const md = fs.readFileSync(mdFile, 'utf8');
const esc = (s) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
const inline = (s) => esc(s)
  .replace(/`([^`]+)`/g, '<code>$1</code>')
  .replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>')
  .replace(/\*([^*]+)\*/g, '<em>$1</em>');

// Drawings in the order of annex B, with their Portuguese label.
const DRAWINGS = [
  ['mouth_vowel_a', 'a'], ['mouth_vowel_i', 'i'], ['mouth_vowel_u', 'u'], ['mouth_vowel_e', 'ê'], ['mouth_vowel_o', 'ô'],
  ['mouth_pt_p', 'p'], ['mouth_pt_b', 'b'], ['mouth_m', 'm'], ['mouth_pt_t', 't'], ['mouth_pt_d', 'd'], ['mouth_n', 'n'],
  ['mouth_pt_k', 'c (k)'], ['mouth_pt_g', 'g'], ['mouth_f', 'f'], ['mouth_v', 'v'], ['mouth_nh', 'nh'], ['mouth_rr', 'r forte'],
  ['mouth_s', 's'], ['mouth_z', 'z'], ['mouth_sh', 'ch'], ['mouth_zh', 'j'], ['mouth_l', 'l'], ['mouth_lh', 'lh'], ['mouth_tap', 'r simples'],
];

const attr = (tag, name) => (tag.match(new RegExp(`android:${name}="([^"]*)"`)) || [])[1];
// #AARRGGBB: the alpha is carried by fillAlpha in these drawables, so only the colour is kept.
const color = (c) => (!c ? 'none' : /^#[0-9a-f]{8}$/i.test(c) ? '#' + c.slice(3) : c);
function toSvg(file) {
  const xml = fs.readFileSync(file, 'utf8');
  const vw = attr(xml, 'viewportWidth'), vh = attr(xml, 'viewportHeight');
  const paths = [...xml.matchAll(/<path\b[^>]*\/>/g)].map(([p]) =>
    `<path d="${attr(p, 'pathData')}" fill="${color(attr(p, 'fillColor'))}" fill-opacity="${attr(p, 'fillAlpha') ?? '1'}" ` +
    `stroke="${color(attr(p, 'strokeColor'))}" stroke-width="${attr(p, 'strokeWidth') ?? '0'}" ` +
    `stroke-linecap="${attr(p, 'strokeLineCap') ?? 'butt'}" stroke-linejoin="${attr(p, 'strokeLineJoin') ?? 'miter'}"/>`);
  if (!paths.length) throw new Error('no paths in ' + file);
  return `<svg viewBox="0 0 ${vw} ${vh}" xmlns="http://www.w3.org/2000/svg">${paths.join('')}</svg>`;
}
// Built only for a document that asks for the sheet.
const sheet = () => '<div class="sheet">' + DRAWINGS.map(([name, label]) =>
  `<figure>${toSvg(path.join(root, 'app/src/main/res/drawable', name + '.xml'))}<figcaption>${esc(label)}</figcaption></figure>`).join('') + '</div>';

// Minimal Markdown to HTML.
const lines = md.split(/\r?\n/);
let html = '', i = 0;
while (i < lines.length) {
  const l = lines[i];
  if (!l.trim()) { i++; continue; }
  if (l.trim() === '<!-- folha-de-desenhos -->') { html += sheet(); i++; continue; }
  let m;
  if ((m = l.match(/^(#{1,3}) (.*)$/))) {
    const lvl = m[1].length;
    const cls = lvl === 2 && /^Anexo A/.test(m[2]) ? ' class="annex"' : '';
    html += `<h${lvl}${cls}>${inline(m[2])}</h${lvl}>`; i++; continue;
  }
  if (l.startsWith('|')) {
    const rows = [];
    while (i < lines.length && lines[i].startsWith('|')) rows.push(lines[i++]);
    const cells = (r) => r.replace(/^\||\|$/g, '').split('|').map((c) => c.trim());
    html += '<table><thead><tr>' + cells(rows[0]).map((c) => `<th>${inline(c)}</th>`).join('') + '</tr></thead><tbody>' +
      rows.slice(2).map((r) => '<tr>' + cells(r).map((c) => `<td>${inline(c)}</td>`).join('') + '</tr>').join('') + '</tbody></table>';
    continue;
  }
  if (/^(\s*)(- |\d+\. )/.test(l)) {
    // One level of nesting is enough for this document.
    const ordered = /^\d+\. /.test(l);
    const items = [];
    while (i < lines.length && /^(\s*)(- |\d+\. )/.test(lines[i])) {
      const sub = /^\s+/.test(lines[i]);
      const text = lines[i].replace(/^\s*(- |\d+\. )/, '');
      if (sub && items.length) items[items.length - 1].sub.push(text); else items.push({ text, sub: [] });
      i++;
    }
    const tag = ordered ? 'ol' : 'ul';
    html += `<${tag}>` + items.map((it) => `<li>${inline(it.text)}${it.sub.length ? '<ul>' + it.sub.map((s) => `<li>${inline(s)}</li>`).join('') + '</ul>' : ''}</li>`).join('') + `</${tag}>`;
    continue;
  }
  const para = [];
  while (i < lines.length && lines[i].trim() && !/^(#|\||- |\d+\. |<!--)/.test(lines[i])) para.push(lines[i++]);
  html += `<p>${inline(para.join(' '))}</p>`;
}
// The first paragraph after the title is the subtitle.
html = html.replace(/<\/h1><p>/, '</h1><p class="sub">');

const css = `
@page { size: A4; margin: 15mm 16mm 16mm 16mm;
  @bottom-center { content: "${footer.replace(/["\\]/g, '')} · página " counter(page) " de " counter(pages); font-family: "Segoe UI", Arial, sans-serif; font-size: 8pt; color: #7a8499; } }
body { font-family: "Segoe UI", Calibri, Arial, sans-serif; font-size: 10pt; line-height: 1.4; color: #1d2433; margin: 0; background: #fff; }
h1 { font-size: 20pt; margin: 0 0 2mm; color: #0f3d3a; }
p.sub { color: #55607a; margin-top: 0; }
h2 { font-size: 13.5pt; color: #0f3d3a; margin: 6mm 0 2mm; border-bottom: 1px solid #cfdcda; padding-bottom: 1mm; }
h2.annex { break-before: page; }
p, li { margin: 0 0 2mm; }
ul, ol { margin: 0 0 3mm; padding-left: 6mm; }
code { font-family: Consolas, monospace; font-size: 9pt; background: #f1f4f4; padding: 0 1mm; }
table { border-collapse: collapse; width: 100%; font-size: 9pt; margin: 2mm 0 4mm; }
th, td { border: 1px solid #cfdcda; padding: 1.2mm 1.8mm; text-align: left; vertical-align: top; }
th { background: #e8f0ef; }
tr { break-inside: avoid; }
.sheet { display: grid; grid-template-columns: repeat(8, 1fr); gap: 3mm; margin: 4mm 0; }
figure { margin: 0; border: 1px solid #cfdcda; border-radius: 2mm; padding: 1.5mm; text-align: center; break-inside: avoid; }
figure svg { width: 100%; height: 30mm; }
figcaption { font-size: 9pt; font-weight: 600; }
`;
const title = esc((md.match(/^# (.*)$/m) || [, 'Ouver'])[1]);
fs.writeFileSync(htmlFile, `<!doctype html><html lang="pt-PT"><head><meta charset="utf-8"><title>${title}</title><style>${css}</style></head><body>${html}</body></html>`);
console.log('HTML', htmlFile);
if (process.argv.includes('--html-only')) process.exit(0);

const edge = EDGE.find((p) => fs.existsSync(p));
if (!edge) { console.error('Microsoft Edge not found in', EDGE.join(' or ')); process.exit(1); }
const before = fs.existsSync(pdfFile) ? fs.statSync(pdfFile).mtimeMs : 0;
// A profile of its own, so an Edge already open on this PC does not take the job over.
const profile = fs.mkdtempSync(path.join(os.tmpdir(), 'ouver-edge-'));
// Edge's own header and footer are off: the page numbers come from the @page rule above.
// The launcher often exits (code 2) before its headless child has written the PDF, so the exit
// code is ignored and the file is awaited instead.
try {
  execFileSync(edge, ['--headless=new', '--disable-gpu', '--no-pdf-header-footer', `--user-data-dir=${profile}`,
    `--print-to-pdf=${pdfFile}`, 'file:///' + htmlFile.replace(/\\/g, '/')], { stdio: 'ignore', timeout: 120_000 });
} catch { /* awaited below */ }
const sleep = (ms) => Atomics.wait(new Int32Array(new SharedArrayBuffer(4)), 0, 0, ms);
let size = -1;
for (let t = 0; t < 120; t++) {
  const s = fs.existsSync(pdfFile) ? fs.statSync(pdfFile) : null;
  // Done when the new file has kept the same size for one second.
  if (s && s.mtimeMs !== before && s.size > 0 && s.size === size) break;
  size = s && s.mtimeMs !== before ? s.size : -1;
  sleep(1000);
}
// Edge's child may still hold the temp profile; a leftover temp folder must not fail the build.
try { fs.rmSync(profile, { recursive: true, force: true, maxRetries: 5, retryDelay: 500 }); } catch { /* temp only */ }
if (!fs.existsSync(pdfFile) || fs.statSync(pdfFile).mtimeMs === before) { console.error('Edge wrote no new PDF'); process.exit(1); }
const head = fs.readFileSync(pdfFile).subarray(0, 5).toString();
if (head !== '%PDF-') { console.error('not a PDF:', pdfFile); process.exit(1); }
// Edge writes one /Type /Page object per page (uncompressed object headers).
const pages = (fs.readFileSync(pdfFile, 'latin1').match(/\/Type\s*\/Page\b/g) || []).length;
console.log('PDF', pdfFile, fs.statSync(pdfFile).size, 'bytes,', pages, 'pages');
if (maxPages && pages > maxPages) { console.error(`too long: ${pages} pages, at most ${maxPages}`); process.exit(1); }
