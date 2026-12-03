/* Actual MVC HTML and production scripts/styles; requests stay in a loopback fixture. */
'use strict';
const fs = require('node:fs'), path = require('node:path'), http = require('node:http'), assert = require('node:assert/strict');
const root = path.resolve(__dirname, '..'), assets = path.join(root, 'spring-panel/src/main/resources/static');
const out = path.join(root, 'spring-panel/target/ui-338-qa');
const pub = 'a'.repeat(32), raw = '3350bdc8-8a87-3b53-8047-bdc3eb89954a';
const item = { ticketId: raw, ticketPublicId: pub, businessId: 11, scopeKind: 'BUSINESS', requestNumber: '20261203-001',
  userId: 1234, clientName: 'Клиент', username: 'client', channelId: 3, channelName: 'Telegram', city: 'Москва',
  locationName: 'Кафе', business: 'Блинбери', status: 'open', statusKey: 'in_work', rawResponsible: 'operator',
  responsible: 'Оператор', problem: 'Тест', createdAt: '2026-12-03T08:00:00Z', createdDate: '2026-12-03', createdTime: '11:00' };
const frames = page => page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))));
async function main() {
  for (const name of ['dialogs', 'settings']) assert(fs.existsSync(path.join(out, name + '.html')), 'Run MVC captures first');
  const server = http.createServer((req, res) => {
    const url = new URL(req.url, 'http://fixture');
    const capture = ['/dialogs', '/settings'].includes(url.pathname);
    const file = capture ? path.join(out, url.pathname.slice(1) + '.html') : path.resolve(assets, url.pathname.slice(1));
    if ((!capture && !file.startsWith(assets + path.sep)) || !fs.existsSync(file) || !fs.statSync(file).isFile()) {
      res.writeHead(404); return res.end('{}');
    }
    res.setHeader('Content-Type', ({ '.html': 'text/html; charset=utf-8', '.js': 'application/javascript', '.css': 'text/css' })[path.extname(file)] || 'application/octet-stream');
    fs.createReadStream(file).pipe(res);
  });
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  const origin = 'http://127.0.0.1:' + server.address().port;
  const { chromium } = require(process.env.PLAYWRIGHT_MODULE || 'playwright');
  const browser = await chromium.launch({ headless: true, ...(process.env.CHROMIUM_PATH ? { executablePath: process.env.CHROMIUM_PATH } : {}) });
  const results = [];
  try {
    for (const [theme, width, height] of [['light', 1440, 900], ['dark', 1280, 540]]) {
      console.log('Checking', theme, width, height);
      const context = await browser.newContext({ viewport: { width, height }, colorScheme: theme, reducedMotion: 'reduce' });
      await context.addInitScript(({ theme, origin }) => {
        if (window.location.origin === origin) localStorage.setItem('iguana:theme', theme);
      }, { theme, origin });
      const errors = []; context.on('page', p => p.on('pageerror', e => errors.push(e.message)));
      let permissionReads = 0, releasePermissions;
      let permissions = null, permissionStatus = 200, holdPermissions = true;
      let unreadCount = '4', unreadStatus = 200, omitUnread = false, unreadReads = 0, readAcks = 0, listVersion = 0;
      await context.route('**/*', async route => {
        const request = route.request(), url = new URL(request.url());
        if (url.origin !== origin) return route.abort();
        if (url.pathname === '/api/auth/permissions') {
          permissionReads++;
          if (holdPermissions) await new Promise(resolve => { releasePermissions = resolve; });
          return route.fulfill({ status: permissionStatus, json: { success: permissionStatus === 200, ...permissions } });
        }
        if (url.pathname === '/api/operator-dialog-unread') {
          unreadReads++;
          return route.fulfill({ status: unreadStatus, json: unreadStatus === 200 ? { items: omitUnread ? [] : [{ ticketPublicId: pub, unreadCount, latestId: '4' }] } : { error: 'Fixture failure' } });
        }
        if (url.pathname === '/api/dialogs/query') return route.fulfill({ json: { success: true,
          dialogs: [{ ...item, problem: 'Тест ' + listVersion }], pagination: { page: 1, page_size: 20, total_items: 1, total_pages: 1 },
          summary: { totalTickets: 1 }, my_dialogs: { new: [], unanswered: [], in_work: [], counts: {} }, sla_orchestration: { tickets: {} } } });
        if (url.pathname === '/api/dialog-ticket') return route.fulfill({ json: { success: true, summary: item, history: [], categories: [] } });
        if (url.pathname.endsWith('/internal-messages/read')) {
          const command = request.postDataJSON(); assert.equal(command.ticketId, raw); assert.equal(command.ticketPublicId, pub);
          assert.equal(command.lastReadId, '4'); readAcks++; unreadCount = '0'; return route.fulfill({ json: { success: true } });
        }
        if (url.pathname.endsWith('/internal-messages')) return route.fulfill({ json: {
          owner: { ticketId: raw, ticketPublicId: pub, userId: '1234', scopeKind: 'BUSINESS', businessId: '11' }, canWrite: true,
          messages: [1, 2, 3, 4].map(id => ({ id: String(id), authorId: '2', author: 'employee', authorName: 'Сотрудник', body: 'Внутреннее ' + id, createdAt: '2026-12-03T08:00:00Z' })) } });
        if (!url.pathname.startsWith('/api/') && !url.pathname.startsWith('/profile/')) return route.continue();
        assert(request.method() === 'GET' || ['/api/dialogs/triage-preferences', '/api/dialogs/workspace-telemetry'].includes(url.pathname), 'Unexpected write ' + url.pathname);
        return route.fulfill({ json: { success: true, data: {}, settings: {}, preferences: {}, items: [], participants: [], operators: [], messages: [], dialogs: [], notes: [], available: false } });
      });
      const settings = await context.newPage(); settings.setDefaultTimeout(15000);
      await settings.addInitScript(() => {
        window.__tileHides = [];
        document.addEventListener('DOMContentLoaded', () => {
          const tile = document.querySelector('[data-settings-overview-target="categoriesModal"]')?.closest('.col');
          if (tile) new MutationObserver(() => { if (tile.hidden || tile.classList.contains('d-none')) window.__tileHides.push(true); })
            .observe(tile, { attributes: true, attributeFilter: ['class', 'hidden'] });
        }, { once: true });
      });
      await settings.goto(origin + '/settings', { waitUntil: 'domcontentloaded', timeout: 45000 });
      await settings.waitForFunction(() => Boolean(window.SettingsPermissions));
      permissions = await settings.evaluate(() => window.__SETTINGS_PERMISSIONS_BOOTSTRAP__);
      assert.equal(permissions.settings.dialogs, true, 'MVC must emit current actor rights');
      // Check the actual overview wrapper, including the pending-request phase.
      const overviewVisible = () => settings.evaluate(() => {
        const tile = document.querySelector('[data-settings-overview-target="categoriesModal"]').closest('.col');
        return !tile.hidden && !tile.classList.contains('d-none');
      });
      await frames(settings); assert.equal(await overviewVisible(), true);
      assert.equal(await settings.evaluate(() => window.SettingsPermissions.canEdit('dialogs')), true);
      assert.equal(permissionReads, 1);
      await settings.evaluate(() => { window.SettingsPermissions.refresh(); window.SettingsPermissions.refresh(); });
      assert.equal(permissionReads, 1, 'Refreshes must share the pending request');
      holdPermissions = false; releasePermissions();
      await settings.evaluate(() => window.SettingsPermissions.refresh()); await frames(settings);
      assert.equal(await overviewVisible(), true); assert.equal(await settings.evaluate(() => window.__tileHides.length), 0);
      permissionStatus = 502; await settings.evaluate(() => window.SettingsPermissions.refresh()); assert.equal(await overviewVisible(), true);
      permissionStatus = 200; permissions.settings.dialogs = false;
      await settings.evaluate(() => window.SettingsPermissions.refresh()); assert.equal(await overviewVisible(), false);
      permissions.settings.dialogs = true;
      await settings.evaluate(() => window.SettingsPermissions.refresh()); assert.equal(await overviewVisible(), true);
      await settings.screenshot({ path: path.join(out, theme + '-settings.png'), fullPage: true });
      permissionStatus = 403; await settings.evaluate(() => window.SettingsPermissions.refresh()); assert.equal(await overviewVisible(), false);
      await settings.close();

      const dialogs = await context.newPage(); dialogs.setDefaultTimeout(15000);
      await dialogs.goto(origin + '/dialogs', { waitUntil: 'domcontentloaded', timeout: 45000 });
      const badge = dialogs.locator('#dialogsTable [data-internal-list-unread]');
      await badge.waitFor({ state: 'visible' }); assert.equal(await badge.innerText(), 'Внутр. 4');
      assert.equal(readAcks, 0, 'A closed internal thread must not acknowledge messages');
      const poll = async () => {
        const previous = unreadReads;
        await dialogs.evaluate(() => document.dispatchEvent(new Event('visibilitychange')));
        const deadline = Date.now() + 15000;
        while (unreadReads === previous && Date.now() < deadline) await new Promise(resolve => setTimeout(resolve, 20));
        assert(unreadReads > previous); await frames(dialogs);
      };
      unreadStatus = 502; await poll(); assert.equal(await badge.isVisible(), true);
      unreadStatus = 200;
      const originalRow = await dialogs.locator('#dialogsTable tbody tr[data-ticket-id]').first().elementHandle();
      listVersion++;
      await dialogs.evaluate(() => window.dispatchEvent(new PageTransitionEvent('pageshow', { persisted: true })));
      await dialogs.waitForFunction(row => !row.isConnected, originalRow);
      await frames(dialogs); assert.equal(await badge.innerText(), 'Внутр. 4');
      omitUnread = true; await poll(); await badge.waitFor({ state: 'hidden' });
      omitUnread = false; await poll(); await badge.waitFor({ state: 'visible' });
      unreadStatus = 403; await poll(); await badge.waitFor({ state: 'hidden' });
      unreadStatus = 200; await poll(); await badge.waitFor({ state: 'visible' });
      await dialogs.locator('#dialogsTable .dialog-open-btn').click();
      await dialogs.locator('#dialogDetailsModal').waitFor({ state: 'visible' });
      const internal = dialogs.locator('#dialogInternalChat');
      await internal.locator('summary').click();
      await dialogs.waitForFunction(() => document.querySelectorAll('#dialogInternalChat article').length === 4);
      await dialogs.locator('[data-internal-unread]').waitFor({ state: 'hidden' });
      const deadline = Date.now() + 15000;
      while (!readAcks && Date.now() < deadline) await new Promise(resolve => setTimeout(resolve, 20));
      assert(readAcks > 0, 'Visible bottom of thread must acknowledge the shown ID');
      await badge.waitFor({ state: 'hidden' });
      await dialogs.screenshot({ path: path.join(out, theme + '-dialog.png'), fullPage: true });
      assert.deepEqual(errors, []);
      results.push({ theme, width, height, firstPaint: 'stable', permissions: 'bootstrap/coalesced/502/revoke/regrant/403', unread: '502/row-replacement/omission/403/read-ack', errors });
      await context.close();
    }
    fs.writeFileSync(path.join(out, 'browser-results.json'), JSON.stringify(results, null, 2));
    console.log('UI_STABILITY_338_GREEN=' + results.length);
  } finally { await browser.close(); await new Promise(resolve => server.close(resolve)); }
}
main().catch(error => { console.error(error); process.exitCode = 1; });
