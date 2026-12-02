/* Real DOM regression: background UI updates between pointerdown and pointerup must preserve the option node. */
'use strict';
const fs = require('node:fs'), path = require('node:path'), assert = require('node:assert/strict');
const root = path.resolve(__dirname, '..');
const sourceRoot = process.env.PICKER_BASELINE_ROOT || root;
const source = fs.readFileSync(path.join(sourceRoot, 'spring-panel/src/main/resources/static/js/employee-picker.js'), 'utf8');
async function main() {
  const { chromium } = require(process.env.PLAYWRIGHT_MODULE || 'playwright');
  const browser = await chromium.launch({ headless: true, executablePath: process.env.CHROMIUM_PATH });
  const results = [];
  try {
    for (const id of ['dialogParticipantsSelect', 'dialogReassignSelect']) {
      const page = await browser.newPage({ viewport: { width: 900, height: 600 } });
      const errors = []; page.on('pageerror', error => errors.push(error.message));
      await page.setContent(`<form><label for="${id}">Сотрудник</label><select required name="member" id="${id}"><option value="">Выберите сотрудника</option><option value="9007199254740993">Анна Смирнова</option><option value="9007199254740995">Виктор Крюков</option></select></form><div id="updates"></div>`);
      await page.addStyleTag({ content: '.employee-picker{position:relative;width:400px}.employee-picker__list{display:grid}.employee-picker__option{padding:10px}' });
      await page.addScriptTag({ content: source });
      await page.locator('.employee-picker__trigger').click();
      await page.locator('input[type="search"]').fill('смирнова');
      const option = page.locator('[data-employee-value="9007199254740993"]');
      await option.evaluate(node => { window.savedOption = node; node.focus(); });
      const box = await option.boundingBox(); await page.mouse.move(box.x + 20, box.y + 10); await page.mouse.down();
      await page.evaluate(() => {
        for (let n = 0; n < 4; n++) {
          document.getElementById('updates').append(document.createElement('span'));
          window.EmployeePicker.refresh();
        }
        document.querySelector('option[value="9007199254740993"]').label = 'Анна Смирнова · Поддержка';
      });
      await page.waitForTimeout(100);
      assert(await page.evaluate(() => window.savedOption.isConnected), id + ': refresh replaced the option between pointerdown and click');
      assert(await page.evaluate(() => document.activeElement === window.savedOption), id + ': background refresh stole keyboard focus');
      await page.mouse.up();
      assert.equal(await page.locator('select').inputValue(), '9007199254740993');
      assert.equal(await page.evaluate(() => new FormData(document.querySelector('form')).get('member')), '9007199254740993');
      await page.locator('.employee-picker__trigger').click(); await page.locator('input[type="search"]').fill('крюков');
      await page.keyboard.press('Enter'); assert.equal(await page.locator('select').inputValue(), '9007199254740995');
      await page.locator('.employee-picker__trigger').click(); await page.keyboard.press('Escape');
      assert.equal(await page.locator('.employee-picker__menu').isVisible(), false);
      await page.evaluate(() => { document.querySelector('select').disabled = true; window.EmployeePicker.refresh(); });
      assert(await page.locator('.employee-picker__trigger').isDisabled());
      assert.deepEqual(errors, []); results.push({ id, pointerAndFocusStable: true, exactBigint: true, keyboard: true, readonly: true });
      await page.close();
    }
    for (const kind of ['multiple-select', 'scoped-datalist', 'typed-usernames']) {
      const page = await browser.newPage();
      const field = kind === 'multiple-select'
        ? '<select name="members" multiple required data-employee-picker><option value="9007199254740993">Анна</option><option value="9007199254740995">Виктор</option></select>'
        : kind === 'scoped-datalist'
          ? '<input name="assignee" required data-employee-picker list="scoped"><datalist id="scoped"><option value=" agent,+/ Ю " label="Анна"></datalist>'
          : '<textarea name="recipients" id="channelEditorPanelNotifEmployees" data-employee-value-format="username-json">[]</textarea>';
      await page.setContent('<form>' + field + '</form>');
      await page.evaluate(() => { window.fetch = async url => {
        if (url !== '/api/panel-users/options') throw new Error('Unexpected directory request');
        return { ok: true, json: async () => [{ value: 'alpha', label: 'Анна' }, { value: ' beta,ю ', label: 'Бета' }] };
      }; });
      await page.addScriptTag({ content: source }); await page.locator('.employee-picker__trigger').click();
      const value = kind === 'multiple-select' ? '9007199254740993' : kind === 'scoped-datalist' ? ' agent,+/ Ю ' : ' beta,ю ';
      await page.locator('[data-employee-value]').filter({ hasText: kind === 'typed-usernames' ? 'Бета' : 'Анна' }).click();
      await page.evaluate(() => EmployeePicker.refresh());
      if (kind === 'multiple-select') {
        await page.locator('[data-employee-value="9007199254740995"]').click();
        assert.deepEqual(await page.evaluate(() => new FormData(document.querySelector('form')).getAll('members')), ['9007199254740993', '9007199254740995']);
        await page.locator('[data-employee-value="9007199254740993"]').click();
        assert.deepEqual(await page.evaluate(() => new FormData(document.querySelector('form')).getAll('members')), ['9007199254740995']);
      } else if (kind === 'scoped-datalist') {
        assert.equal(await page.locator('input[name="assignee"]').inputValue(), value);
        assert.equal(await page.locator('[data-employee-value]').count(), 1, 'Scoped datalist must not expand to the global directory');
      } else {
        assert.deepEqual(JSON.parse(await page.locator('textarea').inputValue()), [value]);
        assert.equal(await page.evaluate(() => new FormData(document.querySelector('form')).get('recipients')), JSON.stringify([value]));
      }
      results.push({ kind, nativeContractPreserved: true }); await page.close();
    }
    const output = path.join(root, 'spring-panel/target/employee-picker-stability-qa'); fs.mkdirSync(output, { recursive: true });
    fs.writeFileSync(path.join(output, 'report.json'), JSON.stringify({ passed: true, results }, null, 2));
    console.log('GREEN: 5 browser cases; stable pointer/focus and dialog values, keyboard, disabled, native multiple/datalist and typed username contracts.');
  } finally { await browser.close(); }
}
main().catch(error => { console.error(error); process.exitCode = 1; });
