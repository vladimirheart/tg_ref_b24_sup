/* Real Thymeleaf captures and production assets, loopback API fixtures only. */
const fs = require('node:fs'), path = require('node:path'), http = require('node:http'), assert = require('node:assert/strict');
const root = path.resolve(__dirname, '..'), assets = path.join(root, 'spring-panel/src/main/resources/static');
const captures = path.join(root, 'spring-panel/target/quiet-screens-rendered'), out = path.join(root, 'spring-panel/target/quiet-screens-qa');
async function main() {
  fs.mkdirSync(out, { recursive: true });
  const server = http.createServer((req, res) => {
    const url = new URL(req.url, 'http://localhost'), page = /^\/(clients|incidents|dashboard)$/.exec(url.pathname);
    const file = page ? path.join(captures, page[1] + '.html') : path.resolve(assets, '.' + url.pathname);
    if ((!page && !file.startsWith(assets + path.sep)) || !fs.existsSync(file) || !fs.statSync(file).isFile()) { res.writeHead(404); return res.end('{}'); }
    res.setHeader('Content-Type', ({ '.html': 'text/html; charset=utf-8', '.js': 'application/javascript', '.css': 'text/css', '.svg': 'image/svg+xml', '.woff2': 'font/woff2' })[path.extname(file)] || 'application/octet-stream');
    fs.createReadStream(file).pipe(res);
  });
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  const origin = 'http://127.0.0.1:' + server.address().port;
  const { chromium } = require(process.env.PLAYWRIGHT_MODULE || 'playwright');
  const browser = await chromium.launch({ headless: true, executablePath: process.env.CHROMIUM_PATH }), report = [];
  try {
    for (const screen of (process.env.QA_SCREEN ? [process.env.QA_SCREEN] : ['clients', 'incidents', 'dashboard'])) for (const theme of (process.env.QA_THEME ? [process.env.QA_THEME] : ['light', 'dark'])) for (const width of (process.env.QA_WIDTH ? [Number(process.env.QA_WIDTH)] : [390, 1440])) {
      console.log(`Checking ${screen} ${theme} ${width}`);
      const context = await browser.newContext({ viewport: { width, height: 1000 }, colorScheme: theme, hasTouch: width < 500, isMobile: width < 500, reducedMotion: 'reduce' });
      await context.addInitScript(theme => { localStorage.setItem('iguana:theme', theme); localStorage.setItem('iguana:theme-palette', 'north'); }, theme);
      const calls = [], errors = [], missing = [];
      let dashboardDelay = 0, dashboardFailure = false;
      await context.route('**/*', async route => {
        const request = route.request(), url = new URL(request.url());
        if (url.origin !== origin) return route.abort();
        if (!url.pathname.startsWith('/api/')) return route.continue();
        calls.push({ path: url.pathname, method: request.method(), body: request.postData() });
        if (url.pathname === '/api/dashboard/data') {
          if (dashboardDelay) await new Promise(resolve => setTimeout(resolve, dashboardDelay));
          if (dashboardFailure) return route.fulfill({ status: 503, json: { error: 'Временная ошибка отчёта' } });
          return route.fulfill({ json: {
          success: true, available_restaurants: ['Москва, Центральная', 'Адлер, Голубые дали'],
          stats: { current: { total: 0 }, previous: {} }, time_stats: {}, activity_stats: {}, staff_time_stats: [], charts: {},
          } });
        }
        if (url.pathname === '/api/dashboard/restaurant-options') return route.fulfill({ json: { success: true, restaurants: ['Москва, Центральная', 'Адлер, Голубые дали'] } });
        if (url.pathname === '/api/incidents') return route.fulfill({ json: { success: true, items: [], incidents: [], total: 0, can_create: true } });
        if (url.pathname.startsWith('/api/incidents/monitoring')) return route.fulfill({ json: { items: [], can_edit: true } });
        return route.fulfill({ json: { success: true, items: [], policies: [], incidents: [], permissions: {}, stats: {}, summary: {}, can_edit: true, managers: [], supervisors: {}, types: [], total: 0 } });
      });
      const page = await context.newPage(); page.setDefaultTimeout(10000);
      page.on('pageerror', error => errors.push(error.message));
      page.on('response', response => { if (response.status() === 404 && /\.(css|js|woff2)(\?|$)/.test(response.url())) missing.push(response.url()); });
      page.on('dialog', dialog => dialog.accept());
      await page.goto(origin + '/' + screen + (screen === 'clients' ? '?client_status=VIP' : ''), { waitUntil: 'networkidle' });
      if (width >= 1000) {
        const collapse = page.locator('#sidebarCollapseToggle');
        if (await collapse.getAttribute('aria-expanded') === 'true') await collapse.click();
        const links = page.locator('.sidebar-nav .nav-link'); assert(await links.count() >= 10);
        for (const link of await links.all()) {
          const label = await link.getAttribute('aria-label'); assert(label);
          assert((await link.getAttribute('data-ui-tooltip')).includes(label));
          await link.hover(); await page.locator('#uiEllipsisRevealTooltip').waitFor({ state: 'visible' });
          assert((await page.locator('#uiEllipsisRevealTooltip').innerText()).includes(label));
        }
        await collapse.click(); assert.equal(await page.locator('.sidebar-nav [data-ui-tooltip]').count(), 0, 'Expanded navigation has no redundant hover labels');
        await collapse.click();
      }
      for (const button of await page.locator('.ui-icon-button:visible').all()) {
        assert(await button.getAttribute('aria-label'), 'Icon has an accessible name');
        assert(await button.getAttribute('data-ui-tooltip'), 'Icon has a tooltip');
        const box = await button.boundingBox(); assert(box.width >= (width < 500 ? 44 : 34) - 1 && box.height >= (width < 500 ? 44 : 34) - 1, 'Icon target is large enough');
        assert(await button.locator('.bi').evaluate(node => !['none', 'normal', '""'].includes(getComputedStyle(node, '::before').content)), 'Icon glyph exists');
      }
      if (screen === 'clients') {
        assert.equal(await page.locator('#clientsTotalCount').innerText(), '3'); assert.equal(await page.locator('#clientsBlacklistCount').innerText(), '1');
        assert(!await page.locator('#searchClients').isVisible()); assert(!await page.locator('#clientBlacklistFilter').isVisible());
        await page.locator('#clientsSearchToggle').click(); await page.locator('#searchClients').fill('Владимир');
        assert.equal(await page.locator('#clientsTable tbody tr[data-search]:visible').count(), 1);
        await page.locator('#searchClients').fill(''); await page.locator('#clientsSearchToggle').click();
        await page.locator('#searchClients').waitFor({ state: 'hidden' });
        const dateCell = page.locator('#clientsTable tbody tr[data-search]').first().locator('.client-contact-date').first();
        const day = await dateCell.locator('.client-contact-date__day').boundingBox(), time = await dateCell.locator('.client-contact-date__time').boundingBox();
        assert(time.y >= day.y + day.height - 1, 'Time is below the date');
        await page.locator('th[data-sort-index="6"]').click();
        assert.deepEqual(await page.locator('#clientsTable tbody tr[data-search] td:first-child code').allTextContents(), ['57', '56', '55']);
        await page.locator('th[data-sort-index="6"]').click();
        assert.deepEqual(await page.locator('#clientsTable tbody tr[data-search] td:first-child code').allTextContents(), ['55', '56', '57']);
        await page.locator('#clientsBlacklistToggle').click(); await page.locator('#clientBlacklistFilter').selectOption('1');
        await page.waitForURL(/blacklist=1/); assert.equal(new URL(page.url()).searchParams.get('client_status'), 'VIP', 'Existing status filter survives blacklist change');
      } else if (screen === 'incidents') {
        for (const id of ['incidentCreateModal', 'incidentMonitoringModal', 'incidentExternalObjectsModal']) {
          await page.locator(`.ui-icon-button[data-bs-target="#${id}"]`).click(); const modal = page.locator('#' + id); await modal.waitFor({ state: 'visible' });
          await modal.locator('[data-bs-dismiss="modal"]').last().click(); await modal.waitFor({ state: 'hidden' });
        }
        const filters = page.locator('#incidentFilters'); assert(!await filters.isVisible());
        await page.locator('[data-bs-target="#incidentFilters"]').click(); await page.locator('#incidentWorkbenchQuery').fill('тест');
        await page.locator('#incidentWorkbenchApplyFilters').click();
        await page.locator('[data-bs-target="#incidentFilters"]').click(); await filters.waitFor({ state: 'hidden' });
        const before = calls.filter(x => x.path === '/api/incidents').length;
        await page.locator('#incidentWorkbenchRefresh').click(); await page.waitForFunction(() => document.getElementById('incidentWorkbenchRefresh').disabled === false);
        assert(calls.filter(x => x.path === '/api/incidents').length > before, 'Refresh still reloads incidents');
      } else {
        const filter = page.locator('#dashboardFilters'), toggle = page.locator('#customizeDashboardLayout'), reset = page.locator('#resetDashboardLayout');
        assert(!await filter.isVisible());
        const before = await toggle.boundingBox(); await toggle.click();
        assert.equal(await toggle.getAttribute('aria-label'), 'Готово');
        const after = await toggle.boundingBox(), resetBox = await reset.boundingBox();
        assert(Math.abs(before.x - after.x) < 1 && Math.abs(before.y - after.y) < 1, 'Done stays in the same position');
        assert(Math.abs(after.y - resetBox.y) < 1 && resetBox.x > after.x && resetBox.x - after.x - after.width < 12, 'Reset sits beside Done');
        await toggle.click(); assert.equal(await toggle.getAttribute('aria-label'), 'Настроить виджеты');
        await page.locator('#dashboardFiltersToggle').click(); await page.locator('#dateRange').waitFor({ state: 'visible' });
        assert(await page.locator('#dashboardFilters .select2-container').isVisible());
        await page.locator('#dashboardFilters .select2-selection').click();
        await page.getByRole('option', { name: 'Москва, Центральная', exact: true }).click();
        await page.getByRole('option', { name: 'Адлер, Голубые дали', exact: true }).click();
        await page.locator('.reports-title-actions h1').click();
        for (const chip of await page.locator('#dashboardFilters .select2-selection__choice').all()) {
          const text = await chip.locator('.select2-selection__choice__display').boundingBox();
          const remove = await chip.locator('.select2-selection__choice__remove').boundingBox();
          assert(remove.x >= text.x + text.width - 1, 'Remove control sits beside the label without overlap');
          assert(remove.width >= 24 && remove.height >= 24, 'Remove has its own click target');
        }
        const reads = calls.filter(x => x.path === '/api/dashboard/data').length;
        dashboardDelay = 400;
        await page.locator('#applyFilters').click();
        assert(await page.locator('#applyFilters').isDisabled()); assert.equal(await page.locator('#dashboardFilterStatus').getAttribute('data-state'), 'loading');
        await page.locator('#applyFilters').dispatchEvent('click');
        await page.waitForFunction(() => document.getElementById('dashboardFilterStatus').dataset.state === 'success');
        assert.equal(calls.filter(x => x.path === '/api/dashboard/data').length, reads + 1, 'Repeated clicks do not duplicate apply');
        assert((await page.locator('#dashboardFilterStatus').innerText()).includes('Фильтры применены'));
        assert.deepEqual(JSON.parse(calls.filter(x => x.path === '/api/dashboard/data').at(-1).body).restaurants.sort(), ['Адлер, Голубые дали', 'Москва, Центральная'].sort());
        dashboardFailure = true; await page.locator('#applyFilters').click();
        await page.waitForFunction(() => document.getElementById('dashboardFilterStatus').dataset.state === 'error');
        assert(await page.locator('#applyFilters').isEnabled());
        dashboardFailure = false; await page.locator('#applyFilters').click();
        await page.waitForFunction(() => document.getElementById('dashboardFilterStatus').dataset.state === 'success');
        await page.screenshot({ path: path.join(out, `filters-${theme}-${width}.png`), fullPage: true });
        await page.locator('#dashboardFilters .select2-selection__choice__remove').first().click();
        assert.equal(await page.locator('#dashboardFilters .select2-selection__choice').count(), 1, 'Remove affects one location');
        await page.keyboard.press('Escape');
        await page.locator('#dashboardFiltersToggle').click(); await filter.waitFor({ state: 'hidden' });
        const metrics = await page.locator('.metrics-panel').boundingBox(), overview = await page.locator('.dashboard-overview-grid').boundingBox();
        if (Math.abs(metrics.width - overview.width) >= 3) {
          console.log(await page.locator('.dashboard-overview-grid').evaluate(node => ({
            outer: node.outerHTML.slice(0, 400), style: getComputedStyle(node).cssText,
            display: getComputedStyle(node).display, columns: getComputedStyle(node).gridTemplateColumns,
            padding: getComputedStyle(node).padding, metrics: getComputedStyle(node.querySelector('.metrics-panel')).width,
            metricsMargin: getComputedStyle(node.querySelector('.metrics-panel')).margin,
            areas: getComputedStyle(node).gridTemplateAreas,
            children: [...node.children].map(child => ({ cls: child.className, grid: getComputedStyle(child).gridArea, display: getComputedStyle(child).display })),
            before: getComputedStyle(node, '::before').content, after: getComputedStyle(node, '::after').content,
          })));
          console.log({ metrics, overview });
          await page.screenshot({ path: path.join(out, 'dashboard-failure.png'), fullPage: true });
        }
        assert(Math.abs(metrics.width - overview.width) < 3, 'Metrics fill the released filter column');
      }
      assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), 'Page has no horizontal overflow');
      assert.deepEqual(errors, []); assert.deepEqual(missing, []);
      await page.screenshot({ path: path.join(out, `${screen}-${theme}-${width}.png`), fullPage: true });
      report.push({ screen, theme, width, calls, errors, missing }); await context.close();
    }
    fs.writeFileSync(path.join(out, 'report.json'), JSON.stringify(report, null, 2)); console.log(`GREEN: ${report.length} screen scenarios`);
  } finally { await browser.close(); await new Promise(resolve => server.close(resolve)); }
}
main().catch(error => { console.error(error); process.exitCode = 1; });
