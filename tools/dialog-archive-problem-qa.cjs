/* Isolated archive rendering with production JS/CSS; no application or customer writes. */
'use strict';
const fs = require('node:fs'), path = require('node:path'), vm = require('node:vm');
const assert = require('node:assert/strict');
const root = path.resolve(__dirname, '..');
const assets = path.join(root, 'spring-panel/src/main/resources/static');
const escape = value => String(value ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const window = {};
vm.runInNewContext(fs.readFileSync(path.join(assets, 'js/dialogs-details-history-runtime.js'), 'utf8'), {window});
const runtime = window.DialogsDetailsHistoryRuntime.createRuntime({escapeHtml: escape});
const id = 'fdf0bb8d-4e78-366a-9285-31a1d0132b3a';
const problem = 'Не печатает чек\n\nУточнение:\nПосле перезапуска <script>ошибка</script>';
const batch = {ticketId: id, requestNumber: '20261215-001', problem, sourceLabel: 'Telegram', channelName: 'tst', createdAt: '15.12.2026 10:37', status: 'resolved', messages: []};
const html = runtime.renderArchivedHistoryBatch(batch);
assert(html.includes('Предыдущее обращение №20261215-001'));
assert(!html.includes(id), 'Raw identity must not become a display number');
assert(!html.includes('<script>'), 'Problem content is escaped');
assert(html.includes(escape(problem)), 'Both problem paragraphs are preserved');
for (const requestNumber of [null, '', id, '<img src=x onerror=alert(1)>']) {
  const missing = runtime.renderArchivedHistoryBatch({...batch, requestNumber});
  assert(!missing.includes(id)); assert(!missing.includes('<img'));
  assert(missing.includes('номер не присвоен'));
}
assert(runtime.renderArchivedHistoryBatch({...batch, problem:'Обычное обращение без опросника'}).includes('Обычное обращение без опросника'));
console.log('Archive number, missing number, escaping and questionnaire-free description: GREEN');

async function browserQa() {
  const {chromium} = require(process.env.PLAYWRIGHT_MODULE || 'playwright');
  const browser = await chromium.launch({headless:true, executablePath:process.env.PLAYWRIGHT_BROWSER_EXECUTABLE});
  const out = process.env.QA_OUTPUT || path.join(root, 'spring-panel/target/dialog-archive-problem-qa');
  fs.mkdirSync(out, {recursive:true});
  const results = [];
  try {
    for (const theme of ['light', 'dark']) for (const width of [320, 1440, 3440]) {
      const page = await browser.newPage({viewport:{width,height:900}, colorScheme:theme});
      await page.route('**/*', route => route.abort());
      await page.setContent(`<html data-bs-theme="${theme}" data-theme="${theme}"><body data-ui-page="dialogs"><main>${html}<div class="dialog-details-problem"></div></main></body></html>`);
      assert.equal(await page.locator('script').count(), 0, 'Descriptions cannot inject executable markup');
      await page.addStyleTag({path:path.join(assets, 'css/style.css')});
      await page.addStyleTag({path:path.join(assets, 'css/app.css')});
      await page.addScriptTag({path:path.join(assets, 'js/dialogs-details-runtime.js')});
      await page.evaluate(async ({problem, id}) => {
        const active = {ticketId:id, context:{}};
        window.fetch = async () => ({ok:true, status:200, json:async () => ({summary:{problem}, history:[]})});
        const details = window.DialogsDetailsRuntime.createRuntime({
          elements:{detailsModalEl:document.createElement('div'), detailsProblem:document.querySelector('.dialog-details-problem')},
          getActiveDialogState:() => active,
          setActiveDialogTicketId:value => {active.ticketId=value;}
        });
        await details.openDialogDetails(id);
      }, {problem, id});
      assert.equal(await page.locator('.dialog-details-problem').textContent(), problem, 'Opening the card preserves the initial description and clarification');
      const layout = await page.evaluate(() => {
        const head = document.querySelector('.chat-history-archive-head');
        const text = head.querySelector('.dialog-problem-text');
        return {whiteSpace:text && getComputedStyle(text).whiteSpace, details:getComputedStyle(document.querySelector('.dialog-details-problem')).whiteSpace,
          overflow:document.documentElement.scrollWidth>innerWidth+1, heading:head.firstElementChild.textContent};
      });
      assert.equal(layout.whiteSpace, 'pre-line'); assert.equal(layout.details, 'pre-line');
      assert(!layout.overflow, 'Archive reflows at '+width);
      await page.screenshot({path:path.join(out, `${theme}-${width}.png`), fullPage:true});
      results.push({theme,width,...layout,passed:true}); await page.close();
    }
    fs.writeFileSync(path.join(out,'result.json'), JSON.stringify(results,null,2));
    console.log('Browser layout: GREEN '+results.length);
  } finally { await browser.close(); }
}
if (process.argv.includes('--browser')) browserQa().catch(error => {console.error(error);process.exitCode=1;});
