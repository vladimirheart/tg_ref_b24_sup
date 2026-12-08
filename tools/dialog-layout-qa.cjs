/* Actual MVC dialogs page, production Bootstrap/JS/SCSS. Loopback API fixtures; no live requests or messages. */
const fs = require('node:fs'), path = require('node:path'), http = require('node:http'), assert = require('node:assert/strict');
const root = path.resolve(__dirname, '..'), assets = path.join(root, 'spring-panel/src/main/resources/static');
const out = path.join(root, 'spring-panel/target/dialog-layout-qa'), capture = path.join(out, 'dialogs.html');
const raw = '3350bdc8-8a87-3b53-8047-bdc3eb89954a', publicId = 'a'.repeat(32), big = '9007199254740995';
const owner = { userId: '9007199254740993', ticketId: raw, ticketPublicId: publicId, businessId: '11' };
const item = { ticketId: raw, ticketPublicId: publicId, businessId: 11, scopeKind: 'BUSINESS', requestNumber: '20261126-001',
  userId: 1234, clientName: 'Клиент', username: 'client', city: 'Москва', locationName: 'Кафе Чуйкова', business: 'Блинбери',
  channelId: 3, channelName: 'Telegram', status: 'open', statusKey: 'in_work', statusLabel: 'в работе',
  createdAt: '2026-11-26T08:00:00Z', createdDate: '2026-11-26', createdTime: '11:00', rawResponsible: 'operator', responsible: 'Оператор',
  problem: 'Тестовая проблема. ' + 'Длинное описание обращения и сведения клиента. '.repeat(12), categories: 'Технические вопросы, Дополнительные сведения' };
async function main() {
  assert(fs.existsSync(capture), 'Run DialogsControllerWebMvcTest capture first');
  const server = http.createServer((req, res) => {
    const url = new URL(req.url, 'http://localhost'), file = url.pathname === '/dialogs' ? capture : path.resolve(assets, url.pathname.slice(1));
    if ((file !== capture && !file.startsWith(assets + path.sep)) || !fs.existsSync(file) || !fs.statSync(file).isFile()) { res.writeHead(404); return res.end('{}'); }
    const ext = path.extname(file); res.setHeader('Content-Type', ({ '.html': 'text/html; charset=utf-8', '.js': 'application/javascript', '.css': 'text/css', '.woff2': 'font/woff2' })[ext] || 'application/octet-stream');
    if (['.html', '.js', '.css'].includes(ext)) res.end(fs.readFileSync(file, 'utf8').replaceAll('\r\n', '\n')); else fs.createReadStream(file).pipe(res);
  });
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve)); const origin = 'http://127.0.0.1:' + server.address().port;
  const { chromium } = require(process.env.PLAYWRIGHT_MODULE || 'playwright');
  const browser = await chromium.launch({ headless: true, ...(process.env.CHROMIUM_PATH ? { executablePath: process.env.CHROMIUM_PATH } : {}) });
  const report = [];
  try {
    for (const theme of ['light', 'dark']) for (const [width, height] of [[1280, 360], [1280, 540], [1920, 700], [768, 480], [390, 640], [1440, 1000]]) {
      console.log(`Checking ${theme} ${width}x${height}`);
      const context = await browser.newContext({ viewport: { width, height }, colorScheme: theme, reducedMotion: 'reduce' });
      await context.addInitScript(theme => { localStorage.setItem('iguana:theme', theme); localStorage.setItem('iguana:theme-palette', 'north'); }, theme);
      let revision = 7, canManage = true, conflict = false, detailReads = 0, legacyReads = 0;
      let assignmentRevision = 7, assignmentConflict = false, reopenConflict = false, legacyAssign = 0;
      const currentItem = { ...item }, assignmentWrites = [], reopenWrites = [];
      let members = Array.from({ length: 12 }, (_, n) => ({ id: String(n + 2), username: 'member' + (n + 2), snapshot: 'Участник ' + (n + 2), eligible: true }));
      const candidates = [{ userId: big, username: 'new-employee' }, ...Array.from({ length: 30 }, (_, n) => ({ userId: String(n + 100), username: 'employee' + (n + 100) }))];
      const writes = [], errors = [], missing = [];
      await context.route('**/*', async route => {
        const req = route.request(), url = new URL(req.url());
        if (url.origin !== origin) return route.abort();
        if (!url.pathname.startsWith('/api/') && !url.pathname.startsWith('/profile/')) return route.continue();
        if (url.pathname === '/api/operator-dialog-unread') {
          assert.equal(req.method(), 'POST');
          return route.fulfill({ json: { items: [{ ticketPublicId: publicId, unreadCount: '0', latestId: '0' }] } });
        }
        if (url.pathname === `/api/operator-dialogs/${publicId}/assignment`) return route.fulfill({ json: {
          owner: { ...owner, scopeKind: 'BUSINESS' }, revision: String(assignmentRevision), canManage: true,
          responsible: currentItem.rawResponsible, candidates,
        } });
        if (url.pathname === `/api/operator-dialogs/${publicId}/assign`) {
          const body = req.postDataJSON(); assignmentWrites.push(body);
          assert.equal(body.targetId, assignmentConflict ? '100' : big); assert.equal(body.revision, String(assignmentRevision));
          assert.equal(body.userId, owner.userId); assert.equal(body.ticketId, raw); assert.equal(body.ticketPublicId, publicId);
          assert.equal(body.businessId, '11'); assert.equal(body.scopeKind, 'BUSINESS');
          if (assignmentConflict) return route.fulfill({ status: 409, json: {} });
          assignmentRevision++; currentItem.rawResponsible = 'new-employee'; currentItem.responsible = 'new-employee';
          return route.fulfill({ json: { success: true, responsible: 'new-employee' } });
        }
        if (url.pathname === '/api/dialog-ticket/reassign') { legacyAssign++; return route.fulfill({ status: 404, json: {} }); }
        if (url.pathname === '/api/dialog-ticket/reopen') {
          assert.equal(req.method(), 'POST'); assert.equal(url.searchParams.get('ticketId'), raw); reopenWrites.push(url.searchParams.get('ticketId'));
          if (reopenConflict) return route.fulfill({ status: 409, json: { success: false, error: 'Обращение изменилось. Обновите карточку.' } });
          currentItem.status = 'pending'; currentItem.statusKey = 'new'; currentItem.statusLabel = 'новое';
          return route.fulfill({ json: { success: true, updated: true } });
        }
        const rosterPath = `/api/business-scope/tickets/${publicId}/participants`;
        if (url.pathname === rosterPath + '/management') return route.fulfill({ json: { owner, revision: String(revision), canManage, candidates: canManage ? candidates : [] } });
        if (url.pathname === rosterPath && req.method() === 'GET') return route.fulfill({ json: { owner, revision: String(revision), members } });
        if (url.pathname === rosterPath) {
          const body = req.postDataJSON(); writes.push({ method: req.method(), body });
          assert.deepEqual(Object.fromEntries(Object.keys(owner).map(key => [key, body[key]])), owner);
          assert.equal(typeof body.memberId, 'string'); assert.equal(body.revision, String(revision));
          assert(canManage); if (conflict) return route.fulfill({ status: 409, json: {} });
          if (req.method() === 'POST') members.push({ id: body.memberId, username: 'new-employee', snapshot: 'Новый сотрудник', eligible: true });
          else if (req.method() === 'DELETE') members = members.filter(member => member.id !== body.memberId);
          else throw new Error('Unexpected participant mutation');
          revision++; return route.fulfill({ status: 204 });
        }
        if (url.pathname === '/api/dialog-ticket/participants') { legacyReads++; return route.fulfill({ status: 404, json: { success: false, error: 'Диалог не найден' } }); }
        if (url.pathname === '/api/dialog-ticket') {
          detailReads++;
          return route.fulfill({ json: { success: true, summary: currentItem, history: Array.from({ length: 15 }, (_, n) => ({ id: n + 1, sender: 'client', message: 'Сообщение ' + (n + 1), sentAt: '2026-11-26T08:00:00Z' })), categories: [] } });
        }
        if (url.pathname === '/api/dialogs/query') return route.fulfill({ json: { success: true, dialogs: [currentItem], pagination: { page: 1, page_size: 20, total_items: 1, total_pages: 1 }, summary: { totalTickets: 1 }, my_dialogs: { new: [], unanswered: [], in_work: [], counts: {} }, sla_orchestration: { tickets: {} } } });
        if (url.pathname === '/api/panel-users/profile') {
          // Keep the mock profile username consistent with the numeric candidate identity.
          const userId = url.searchParams.get('userId') || '1', username = url.searchParams.get('username') || (userId === big ? 'new-employee' : Number(userId) >= 100 ? 'employee' + userId : 'member' + userId);
          return route.fulfill({ json: { userId, username, fullName: userId === big ? 'Новый сотрудник' : 'Сотрудник ' + userId, department: 'Поддержка', phones: [], blocked: false, serverTime: new Date().toISOString() } });
        }
        if (url.pathname.endsWith('/notes')) return route.fulfill({ json: { success: true, items: [{ id: '1', title: 'Заметка', content: '<p>' + 'Полезная заметка. '.repeat(40) + '</p>' }], total: 1 } });
        assert(req.method() === 'GET' || ['/api/dialogs/triage-preferences', '/api/dialogs/workspace-telemetry'].includes(url.pathname), 'Unrelated mutation ' + url.pathname);
        return route.fulfill({ json: { success: true, items: [], dialogs: [], participants: [], operators: [], settings: {}, available: false, preferences: {} } });
      });
      const page = await context.newPage(); page.setDefaultTimeout(12000);
      page.on('dialog', async dialog => { assert.equal(dialog.type(), 'confirm'); assert.match(dialog.message(), /Переоткрыть закрытое обращение/); await dialog.accept(); });
      page.on('pageerror', error => errors.push(error.message));
      page.on('response', response => { if (response.status() === 404 && /\.(js|css)(\?|$)/.test(response.url())) missing.push(response.url()); });
      await page.goto(origin + '/dialogs', { waitUntil: 'networkidle' });
      const row = page.locator(`#dialogsTable tbody tr[data-ticket-id="${raw}"]`);
      await row.waitFor();
      await row.locator('[data-column-key="client"]').dblclick();
      const details = page.locator('#dialogDetailsModal'); await details.waitFor({ state: 'visible' });
      await page.waitForFunction(() => document.querySelector('#dialogDetailsSummary').textContent.includes('Блинбери')).catch(async error => { console.log({ detailReads, errors, summary: await page.locator('#dialogDetailsSummary').innerText() }); await page.screenshot({path: path.join(out, 'failure.png')}); throw error; });
      assert.equal(detailReads, 1, 'Double click opens once through the same dialog entry');
      const status = details.locator('details').filter({ has: page.locator('#dialogDetailsSummary') });
      await status.locator('summary').click();
      const metrics = await page.locator('#dialogDetailsSummary').evaluate(el => {
        const section = el.closest('details'), next = section.nextElementSibling, bounds = section.getBoundingClientRect();
        return { contentBottom: el.getBoundingClientRect().bottom, bottom: bounds.bottom, nextTop: next.getBoundingClientRect().top, height: bounds.height };
      });
      assert(metrics.contentBottom <= metrics.bottom + 1, 'Status content is inside the expanded section');
      assert(metrics.nextTop >= metrics.bottom - 1, 'The problem section does not overlap status');
      assert(metrics.height > 300, 'Long status content expands instead of being compressed');
      await page.screenshot({ path: path.join(out, `status-${theme}-${width}-${height}.png`) });
      const avatars = page.locator('#dialogDetailsParticipantsList [data-employee-id]');
      await avatars.nth(1).waitFor({ state: 'visible' });
      assert.equal(await avatars.count(), 2, 'Header shows at most two participant avatars');
      assert.equal(await page.locator('#dialogDetailsParticipantsList [data-dialog-participants-expand]').count(), 1);
      await page.waitForFunction(() => document.querySelector('#dialogDetailsParticipantsList [data-employee-id]')?.dataset.uiTooltip?.includes('Сотрудник'));
      assert(await avatars.first().locator('.employee-identity__name').evaluate(node => node.classList.contains('visually-hidden')), 'Names belong in accessible tooltips');
      await page.locator('#dialogDetailsParticipantsList [data-dialog-participants-expand]').click();
      const manager = page.locator('#dialogParticipantsModal'); await manager.waitFor({ state: 'visible' });
      await page.locator('#dialogParticipantsCurrentList .dialog-details-participant-card').nth(11).waitFor({ state: 'attached' });
      const picker = page.locator('#dialogParticipantsSelect').locator('..');
      await picker.locator('.employee-picker__trigger').click();
      assert(await picker.locator('.employee-picker__scroll-hint').isVisible(), 'Long employee list must explain scrolling');
      assert(await picker.locator('[data-employee-value]').first().evaluate(node => {
        const bounds = node.getBoundingClientRect(), viewport = node.closest('.modal-body').getBoundingClientRect();
        return bounds.top >= viewport.top && bounds.bottom <= viewport.bottom;
      }), 'Opening the picker must reveal an employee even in a short modal');
      await page.screenshot({ path: path.join(out, `participants-picker-${theme}-${width}-${height}.png`) });
      const option = picker.locator(`[data-employee-value="${big}"]`); await option.scrollIntoViewIfNeeded();
      await option.evaluate(node => { window.pressedEmployeeOption = node; });
      const pressedBox = await option.boundingBox(); await page.mouse.move(pressedBox.x + 8, pressedBox.y + 8); await page.mouse.down();
      await page.evaluate(() => EmployeePicker.refresh()); await page.waitForTimeout(80);
      assert(await page.evaluate(() => window.pressedEmployeeOption.isConnected), 'Background profile refresh lost the pressed participant option');
      await page.mouse.up(); assert.equal(await page.locator('#dialogParticipantsSelect').inputValue(), big);
      await page.locator('#dialogParticipantsAddBtn').scrollIntoViewIfNeeded(); await page.locator('#dialogParticipantsAddBtn').click();
      await page.locator(`[data-remove-participant-id="${big}"]`).waitFor({ state: 'attached' });
      await page.locator('#notification-container .ui-notification-close').click();
      assert.equal(writes[0].body.memberId, big); assert.equal(legacyReads, 0, 'BUSINESS never falls back to raw legacy participants');
      await page.screenshot({ path: path.join(out, `participants-${theme}-${width}-${height}.png`) });
      const remove = page.locator(`[data-remove-participant-id="${big}"]`); await remove.scrollIntoViewIfNeeded(); await remove.click();
      await page.waitForFunction(id => !document.querySelector(`[data-remove-participant-id="${id}"]`), big);
      assert.equal(writes[1].method, 'DELETE'); await page.locator('#notification-container .ui-notification-close').click();
      await picker.locator('.employee-picker__trigger').scrollIntoViewIfNeeded(); await picker.locator('.employee-picker__trigger').click();
      await picker.locator(`[data-employee-value="${big}"]`).click(); conflict = true;
      await page.locator('#dialogParticipantsAddBtn').scrollIntoViewIfNeeded(); await page.locator('#dialogParticipantsAddBtn').click();
      await page.waitForFunction(() => document.documentElement.textContent.includes('Список или права изменились.')).catch(async error => { console.log({writes,errors,body: await page.locator('#dialogParticipantsModal').innerText()}); throw error; });
      await page.locator('#notification-container .ui-notification-close').click();
      assert.equal(writes.length, 3, 'Conflict is not retried automatically'); conflict = false; canManage = false;
      await manager.locator('[data-dialog-participants-refresh]').click();
      await page.locator('#dialogParticipantsSelect:disabled').waitFor({state:'attached'}); assert(await page.locator('#dialogParticipantsAddBtn').isDisabled());
      assert.equal(await page.locator('#dialogParticipantsCurrentList [data-remove-participant-id]').count(), 0, 'Read-only roster has no mutation actions');
      const bounds = await manager.locator('.modal-content').boundingBox(); assert(bounds.y >= -1 && bounds.y + bounds.height <= height + 1, 'Manager fits viewport');
      await manager.locator('.modal-footer [data-bs-dismiss]').click(); assert(await details.isVisible());
      await details.locator('.modal-header .btn-close').click(); await details.waitFor({state:'hidden'});
      await row.locator('.dialog-open-btn').click(); await details.waitFor({ state: 'visible' });
      assert.equal(detailReads, 2, 'Original open button remains supported');
      await details.locator('.modal-header .btn-close').click(); await details.waitFor({state:'hidden'});
      await row.locator('[data-column-key="client"]').dispatchEvent('dblclick', { button: 0, ctrlKey: true });
      assert.equal(detailReads, 2, 'Modifier gestures do not open a dialog');
      await row.locator('.dialog-open-btn').dispatchEvent('dblclick', { button: 0 });
      assert.equal(detailReads, 2, 'Interactive child double click is ignored by the row handler');
      canManage = true;
      await row.locator('.dialog-open-btn').click(); await details.waitFor({ state: 'visible' });
      await details.locator('#dialogDetailsReassignBtn').click();
      const transfer = page.locator('#dialogReassignModal'); await transfer.waitFor({ state: 'visible' });
      await page.waitForFunction(() => document.getElementById('dialogReassignSelect').options.length > 1);
      const transferPicker = page.locator('#dialogReassignSelect').locator('..');
      await transferPicker.locator('.employee-picker__trigger').click();
      assert.equal(await transferPicker.locator('.employee-picker__menu').evaluate(node => getComputedStyle(node).position), 'static');
      assert(await transferPicker.locator('.employee-picker__scroll-hint').isVisible());
      assert(await transferPicker.locator('[data-employee-value]').first().evaluate(node => {
        const bounds = node.getBoundingClientRect(), viewport = node.closest('.modal-body').getBoundingClientRect();
        return bounds.top >= viewport.top && bounds.bottom <= viewport.bottom;
      }), 'Opening transfer must reveal an employee without scrolling the whole modal first');
      await page.screenshot({ path: path.join(out, `assignment-picker-${theme}-${width}-${height}.png`) });
      await transferPicker.locator('input[type="search"]').fill('new-employee');
      const transferOption = transferPicker.locator(`[data-employee-value="${big}"]`); await transferOption.scrollIntoViewIfNeeded();
      await transferOption.evaluate(node => { window.pressedEmployeeOption = node; });
      const transferBox = await transferOption.boundingBox(); await page.mouse.move(transferBox.x + 8, transferBox.y + 8); await page.mouse.down();
      await page.evaluate(() => EmployeePicker.refresh()); await page.waitForTimeout(80);
      assert(await page.evaluate(() => window.pressedEmployeeOption.isConnected), 'Background profile refresh lost the pressed assignee');
      await page.mouse.up(); assert.equal(await page.locator('#dialogReassignSelect').inputValue(), big);
      await transfer.locator('#dialogReassignSubmit').click(); await transfer.waitFor({ state: 'hidden' });
      assert.equal(assignmentWrites.length, 1); assert.equal(legacyAssign, 0);
      await page.screenshot({ path: path.join(out, `assignment-${theme}-${width}-${height}.png`) });
      assignmentConflict = true;
      await details.locator('#dialogDetailsReassignBtn').click(); await transfer.waitFor({ state: 'visible' });
      await page.waitForFunction(() => document.getElementById('dialogReassignSelect').options.length > 1);
      await transferPicker.locator('.employee-picker__trigger').click();
      // The hydrated picker searches the visible employee name, not a replaced login label.
      await transferPicker.locator('input[type="search"]').fill('Сотрудник 100');
      await transferPicker.locator('[data-employee-value="100"]').click();
      await transfer.locator('#dialogReassignSubmit').click();
      await page.waitForFunction(() => document.getElementById('dialogReassignHint').textContent.includes('заново'));
      assert.equal(assignmentWrites.length, 2); assert(await transfer.locator('#dialogReassignSubmit').isDisabled());
      await transfer.locator('.modal-footer [data-bs-dismiss]').click(); await transfer.waitFor({ state: 'hidden' });
      await details.locator('.modal-header .btn-close').click(); await details.waitFor({ state: 'hidden' });
      currentItem.status = 'resolved'; currentItem.statusKey = 'closed'; currentItem.statusLabel = 'закрыто';
      await row.locator('.dialog-open-btn').click(); await details.waitFor({ state: 'visible' });
      await details.locator('#dialogDetailsReopen').click();
      await page.waitForFunction(() => document.getElementById('dialogDetailsReopen').disabled || document.getElementById('dialogDetailsReopen').classList.contains('d-none'));
      await page.waitForFunction(() => document.getElementById('dialogDetailsStatusLabel')?.textContent?.includes('нов') || document.getElementById('dialogDetailsReopen').classList.contains('d-none'));
      assert.equal(reopenWrites.length, 1);
      await details.locator('.modal-header .btn-close').click(); await details.waitFor({ state: 'hidden' });
      currentItem.status = 'resolved'; currentItem.statusKey = 'closed'; currentItem.statusLabel = 'закрыто'; reopenConflict = true;
      await row.locator('.dialog-open-btn').click(); await details.waitFor({ state: 'visible' }); await details.locator('#dialogDetailsReopen').click();
      await page.waitForFunction(() => document.documentElement.textContent.includes('Обращение изменилось. Обновите карточку.'));
      assert.equal(reopenWrites.length, 2); assert.equal(currentItem.status, 'resolved');
      assert.deepEqual(errors, []); assert.deepEqual(missing, []);
      report.push({ theme, width, height, metrics, detailReads, legacyReads, legacyAssign, writes, assignmentWrites, reopenWrites, errors, missing }); await context.close();
    }
    fs.writeFileSync(path.join(out, 'report.json'), JSON.stringify(report, null, 2)); console.log(`GREEN: ${report.length} viewport/theme scenarios.`);
  } finally { await browser.close(); await new Promise(resolve => server.close(resolve)); }
}
main().catch(error => { console.error(error); process.exitCode = 1; });
