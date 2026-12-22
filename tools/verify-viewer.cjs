// Run after installing web dependencies. Optionally set PIANO_PREVIEW_BROWSER.
const { chromium } = require('../web/node_modules/playwright');
const http = require('node:http');
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const root = path.resolve(__dirname, '..');
const server = http.createServer((request, response) => {
  const file = path.resolve(root, '.' + decodeURIComponent(request.url.split('?')[0]));
  if (!file.startsWith(root + path.sep) || !fs.existsSync(file)) {
    response.writeHead(404).end(); return;
  }
  response.setHeader('Content-Type', file.endsWith('.js') ? 'text/javascript' : file.endsWith('.html') ? 'text/html' : 'application/octet-stream');
  fs.createReadStream(file).pipe(response);
});

(async () => {
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  const browser = await chromium.launch({ headless: true, ...(process.env.PIANO_PREVIEW_BROWSER ? { executablePath: process.env.PIANO_PREVIEW_BROWSER } : {}) });
  const out = path.join(root, 'output', 'viewer');
  fs.mkdirSync(out, { recursive: true });
  const report = [];
  try {
    for (const width of [390, 1280]) {
      for (const fixture of ['ode-to-joy', 'polyphonic-ties']) {
        console.log(`Verify ${fixture} at ${width}`);
        const page = await browser.newPage({ viewport: { width, height: 900 } });
        const errors = [];
        page.on('pageerror', e => errors.push(e.message));
        await page.addInitScript(() => {
          window.readyCount = 0;
          window.AndroidBridge = {
            onScoreLoading() {},
            onScoreReady(count) { window.readyCount++; window.measureCount = count; },
            onScoreError(message) { window.renderError = message; },
          };
        });
        await page.goto(`http://127.0.0.1:${server.address().port}/android/app/src/main/assets/osmd/viewer.html`);
        const xml = fs.readFileSync(path.join(root, 'tools', 'fixture', fixture + '.musicxml'), 'utf8');
        await page.evaluate(xml => window.loadScoreXml(xml), xml);
        await page.waitForFunction(() => window.readyCount > 0 || window.renderError);
        assert.equal(await page.evaluate(() => window.renderError), undefined);
        const count = await page.evaluate(() => window.getMeasureCount());
        assert.equal(count, fixture === 'ode-to-joy' ? 16 : 2);
        for (let index = 0; index < count; index++) {
          const box = await page.evaluate(index => {
            window.highlightMeasure(index);
            const el = document.getElementById('seek');
            const rect = el.getBoundingClientRect();
            return { display: el.style.display, x: rect.x, width: rect.width, height: rect.height };
          }, index);
          assert.equal(box.display, 'block', `missing highlight ${fixture}/${width}/${index}`);
          assert.ok(box.width > 10 && box.height > 10);
          assert.ok(box.x >= -1 && box.x + box.width <= width + 10, JSON.stringify(box));
        }
        await page.screenshot({ path: path.join(out, `${fixture}-${width}.png`), fullPage: true });
        const before = await page.locator('g.vf-stavenote').count();
        const ready = await page.evaluate(() => window.readyCount);
        await page.evaluate(() => { window.setHandMode('left'); window.setDoublePage(true); window.setZoom(0.8); });
        await page.waitForFunction(ready => window.readyCount > ready || window.renderError, ready);
        assert.equal(await page.evaluate(() => window.renderError), undefined);
        const layout = await page.evaluate(() => ({ width: document.documentElement.scrollWidth, viewport: innerWidth,
          svgs: [...document.querySelectorAll('#score svg')].map(el => ({ width: el.getBoundingClientRect().width, x: el.getBoundingClientRect().x })) }));
        assert.ok(layout.width <= width + 1, JSON.stringify(layout));
        assert.equal(errors.length, 0, errors.join('\n'));
        report.push({ fixture, width, measures: count, notesBefore: before, doublePage: layout });
        await page.screenshot({ path: path.join(out, `${fixture}-${width}-double-left.png`), fullPage: true });
        await page.close();
      }
    }
    fs.writeFileSync(path.join(out, 'report.json'), JSON.stringify(report, null, 2));
    console.log(JSON.stringify(report, null, 2));
  } finally { await browser.close(); server.close(); }
})().catch(error => { console.error(error); server.close(); process.exitCode = 1; });
