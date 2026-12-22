/* Real sidebar fragment, JS and CSS. All API/SSE responses are isolated fixtures. */
const fs = require('node:fs'), path = require('node:path'), http = require('node:http');
const assert = require('node:assert/strict');
const root = path.resolve(__dirname, '..');
const assets = path.join(root, 'spring-panel/src/main/resources/static');
const fragment = fs.readFileSync(path.join(root, 'spring-panel/src/main/resources/templates/fragments/navbar.html'), 'utf8').split('<script')[0];
const out = process.env.UI_QA_OUTPUT || path.join(root, 'spring-panel/target/notification-geometry-qa');
const expectRed = process.argv.includes('--expect-red');
const reports = [];
const items = (start = 30, read = false) => Array.from({length: 10}, (_, i) => ({
  id: start - i, text: `Критичный инцидент ${start - i}. Требуется проверка оборудования и связь с ответственным сотрудником.`,
  url: '/incidents', is_read: read, created_at: '2026-12-22T08:00:00Z', source: 'incidents',
}));
function rect(page) {
  return page.locator('#notify-dropdown').evaluate(el => {
    const r = el.getBoundingClientRect();
    return {x: r.x, y: r.y, width: r.width, height: r.height, viewportWidth: innerWidth, viewportHeight: innerHeight};
  });
}
function stable(before, after, phase) {
  for (const key of ['x', 'y', 'width', 'height']) assert(Math.abs(before[key] - after[key]) <= 1, `${phase}: ${key} changed from ${before[key]} to ${after[key]}`);
  assert(after.x >= 0 && after.y >= 0 && after.x + after.width <= after.viewportWidth + 1 && after.y + after.height <= after.viewportHeight + 1, `${phase}: popup outside viewport`);
}
async function main() {
  fs.mkdirSync(out, {recursive: true});
  const server = http.createServer((req, res) => {
    const url = new URL(req.url, 'http://fixture');
    if (url.pathname === '/') {
      res.setHeader('Content-Type', 'text/html; charset=utf-8');
      return res.end(`<!doctype html><html lang="ru" data-theme="${url.searchParams.get('theme') || 'light'}"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">` +
        ['/vendor/bootstrap/5.3.3/bootstrap.min.css', '/vendor/bootstrap-icons/1.10.0/bootstrap-icons.css', '/css/style.css', '/css/app.css', '/css/sidebar.css'].map(href => `<link rel="stylesheet" href="${href}">`).join('') +
        `</head><body class="with-sidebar" data-ui-page="home">${fragment}<main class="main-content" style="min-height:240vh">Проверка оповещений</main><script src="/js/sidebar.js"></script></body></html>`);
    }
    const file = path.resolve(assets, '.' + url.pathname);
    if (!file.startsWith(assets + path.sep) || !fs.existsSync(file) || !fs.statSync(file).isFile()) {res.writeHead(404); return res.end();}
    res.setHeader('Content-Type', ({'.css': 'text/css', '.js': 'application/javascript', '.woff2': 'font/woff2'})[path.extname(file)] || 'application/octet-stream');
    fs.createReadStream(file).pipe(res);
  });
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  const origin = `http://127.0.0.1:${server.address().port}`;
  const {chromium} = require(process.env.PLAYWRIGHT_MODULE || 'playwright');
  try {
    for (const engine of expectRed ? ['edge'] : ['edge', 'chromium']) {
      const browser = await chromium.launch({headless: true, ...(engine === 'edge' ? {executablePath: 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe'} : {})});
      try {
        const viewports = [[1440, 900, 'light', true], [1440, 900, 'dark', false], [320, 700, 'light', true], [390, 844, 'dark', true], [1280, 360, 'light', false], [2560, 1080, 'dark', true]];
        const cases = expectRed ? [[1440, 900, 'light', true, 'sse']] : viewports.flatMap(v => ['http', 'sse'].map(feed => [...v, feed]));
        for (const [width, height, theme, pinned, feed] of cases) {
          const context = await browser.newContext({viewport: {width, height}}), page = await context.newPage();
          const errors = [], reads = [], lists = [];
          let unread = 10, active = 0, maxActive = 0;
          await context.addInitScript(pinned => {
            localStorage.setItem('sidebarPinned', pinned ? '1' : '0');
            const streams = [];
            window.EventSource = class {
              static CLOSED = 2;
              readyState = 1;
              constructor(url) {this.url = url; this.listeners = {}; streams.push(this);}
              addEventListener(type, fn) {(this.listeners[type] ||= []).push(fn);}
              close() {this.readyState = 2;}
            };
            window.emitFixtureEvent = (type, data) => streams.filter(s => s.url === '/api/events/stream' && s.readyState !== 2)
              .forEach(s => (s.listeners[type] || []).forEach(fn => fn({data: JSON.stringify(data)})));
          }, pinned);
          page.on('pageerror', e => errors.push(e.message));
          await context.route('**/*', async route => {
            const url = new URL(route.request().url());
            if (url.origin !== origin) return route.abort();
            if (!url.pathname.startsWith('/api/')) return route.continue();
            if (url.pathname === '/api/notifications') {
              lists.push({limit: url.searchParams.get('limit'), cursor: url.searchParams.get('cursor')});
              active++; maxActive = Math.max(active, maxActive);
              try {
                await new Promise(resolve => setTimeout(resolve, 600));
                return await route.fulfill({json: {items: items(url.searchParams.has('cursor') ? 20 : 30), nextCursor: 'page2', hasMore: !url.searchParams.has('cursor')}});
              } finally {active--;}
            }
            if (/\/api\/notifications\/\d+\/read$/.test(url.pathname)) {reads.push(url.pathname); unread--; return route.fulfill({json: {success: true}});}
            if (url.pathname === '/api/notifications/unread_count') return route.fulfill({json: {unread}});
            return route.fulfill({json: {success: true, items: [], channels: [], count: 0}});
          });
          await page.goto(`${origin}/?theme=${theme}`, {waitUntil: 'networkidle'});
          if (width < 992) await page.locator('#sidebarMobileToggle').click();
          if (feed === 'sse') await page.evaluate(page => {
            window.emitFixtureEvent('connected', {});
            window.emitFixtureEvent('notifications_snapshot', {instance: 'fixture', sequence: 1, unread: 10, page});
          }, {items: items(), nextCursor: 'page2', hasMore: true});
          await page.locator('#bellBtn').click();
          if (feed === 'http') await page.waitForFunction(() => document.querySelector('#notify-dropdown')?.textContent.includes('Загрузка'));
          const loading = await rect(page);
          await page.waitForFunction(() => document.querySelectorAll('#notify-dropdown .notif-item[data-id]').length === 10);
          const loaded = await rect(page);
          await page.locator('#notify-dropdown').hover();
          await page.mouse.wheel(0, 120);
          await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))));
          const wheeled = await rect(page);
          if (expectRed) {
            assert(Math.abs(loaded.y - wheeled.y) > 5, 'Baseline must reproduce the SSE/wheel position jump');
            reports.push({engine, width, theme, feed, loaded, wheeled, baselineRed: true});
            await context.close(); continue;
          }
          stable(loading, loaded, 'delayed page');
          stable(loaded, wheeled, 'real wheel');
          assert.equal(lists.length, feed === 'sse' ? 0 : 1, 'Use the pushed first ten without a duplicate GET');
          await page.waitForFunction(() => document.querySelector('#notify-dropdown .notif-item-read[data-id]'));
          assert(reads.length > 0, 'Use the actual two-second read timer');
          stable(loaded, await rect(page), 'automatic read');
          await page.locator('#notify-dropdown').evaluate(el => {el.scrollTop = el.scrollHeight; el.dispatchEvent(new Event('scroll'));});
          await page.waitForFunction(() => document.querySelectorAll('#notify-dropdown .notif-item[data-id]').length === 20);
          stable(loaded, await rect(page), 'scroll pagination');
          assert.equal(maxActive, 1); assert(lists.every(r => r.limit === '10'));
          if (width >= 992) {
            await page.mouse.move(width - 20, height / 2);
            await page.mouse.wheel(0, 320);
            await page.waitForFunction(() => scrollY > 0);
            stable(loaded, await rect(page), 'page wheel');
          }
          await page.keyboard.press('Escape');
          await page.waitForFunction(() => document.querySelector('#notify-dropdown').hidden && document.activeElement.id === 'bellBtn');
          await page.locator('#bellBtn').click();
          stable(loaded, await rect(page), 'reopen');
          await page.waitForFunction(() => document.querySelector('#notify-dropdown .notif-item[data-id]'));
          stable(loaded, await rect(page), 'reloaded page');
          assert.deepEqual(errors, []);
          await page.screenshot({path: path.join(out, `${engine}-${width}-${theme}-${feed}.png`)});
          reports.push({engine, width, height, theme, pinned, feed, loading, loaded, wheeled, reads: reads.length, pages: lists.length, errors});
          console.log(`GREEN ${engine} ${width}x${height} ${theme} ${feed}`);
          await context.close();
        }
      } finally {await browser.close();}
    }
  } finally {
    fs.writeFileSync(path.join(out, 'report.json'), JSON.stringify({expectRed, cases: reports}, null, 2));
    await new Promise(resolve => server.close(resolve));
  }
  console.log(expectRed ? 'Baseline RED reproduced' : `GREEN: ${reports.length} geometry/read/pagination/keyboard scenarios`);
}
main().catch(error => {console.error(error); process.exitCode = 1;});
