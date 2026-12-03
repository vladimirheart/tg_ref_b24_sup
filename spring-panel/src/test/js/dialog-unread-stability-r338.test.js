'use strict';
const fs = require('node:fs'), path = require('node:path'), vm = require('node:vm');
const assert = require('node:assert/strict'), { test } = require('node:test');
const source = fs.readFileSync(path.resolve(__dirname, '../../main/resources/static/js/dialogs-operator-collaboration.js'), 'utf8');
const start = source.indexOf('  function unreadOwnerKey('), end = source.indexOf('  async function acknowledge()', start);
assert(start >= 0 && end > start);
const pub = 'a'.repeat(32), other = 'b'.repeat(32);
const row = (id = pub, business = '11') => ({ dataset: { ticketPublicId: id, ticketId: 'raw-' + id, userId: '9007199254740993', scopeKind: 'BUSINESS', businessId: business } });
const item = (id = pub, count = '4') => ({ ticketPublicId: id, unreadCount: count, latestId: '9007199254740999' });
function boot(request, initial = [row()]) {
  let rows = initial, paints = 0;
  const context = vm.createContext({ document: { visibilityState: 'visible', querySelectorAll: () => rows },
    request, key: () => '', row: () => null, publicId: v => /^[a-f0-9]{32}$/.test(v), clean: v => String(v ?? ''),
    paintUnread: () => paints++, Map, JSON, Error });
  const app = vm.runInContext(`let unreadLoading=false, unreadAgain=false, unreadGeneration=0; const unread=new Map();
    ${source.slice(start, end)}
    ({pollUnread, unread, invalidate:()=>{unreadGeneration++;}, loading:()=>unreadLoading})`, context);
  return { ...app, rows: value => { rows = value; }, get paints() { return paints; } };
}
test('network and 502 errors retain the known count, then a confirmed zero clears it', async () => {
  let mode = 'ok';
  const app = boot(async () => { if (mode === 'network') throw new Error('offline'); if (mode === '502') throw { httpStatus: 502 }; return { items: [item(pub, mode === 'zero' ? '0' : '4')] }; });
  await app.pollUnread();
  for (mode of ['network', '502']) { await app.pollUnread(); assert.equal(app.unread.get(pub).unreadCount, '4'); }
  mode = 'zero'; await app.pollUnread(); assert.equal(app.unread.get(pub).unreadCount, '0');
});
for (const status of [401, 403]) test('explicit access failure clears cached counts: ' + status, async () => {
  let denied = false; const app = boot(async () => { if (denied) throw { httpStatus: status }; return { items: [item()] }; });
  await app.pollUnread(); denied = true; await app.pollUnread(); assert.equal(app.unread.size, 0);
});
test('successful scoped omission clears the entry', async () => {
  let omit = false; const app = boot(async () => ({ items: omit ? [] : [item()] }));
  await app.pollUnread(); omit = true; await app.pollUnread(); assert.equal(app.unread.size, 0);
});
test('a late response cannot restore a count after read acknowledgement', async () => {
  let release; const app = boot(() => new Promise(resolve => { release = resolve; }));
  const pending = app.pollUnread(); app.invalidate(); release({ items: [item()] }); await pending;
  assert.equal(app.unread.size, 0); assert.equal(app.paints, 0);
});
test('a late response cannot attach to the same public ID moved to another business', async () => {
  let release; const app = boot(() => new Promise(resolve => { release = resolve; }));
  const pending = app.pollUnread(); app.rows([row(pub, '22')]); release({ items: [item()] }); await pending;
  assert.equal(app.unread.size, 0);
});
test('a response for a previous page cannot populate its replacement rows', async () => {
  let release; const app = boot(() => new Promise(resolve => { release = resolve; }));
  const pending = app.pollUnread(); app.rows([row(other)]); release({ items: [item()] }); await pending;
  assert.equal(app.unread.size, 0);
});
test('invalid success payloads preserve known values without interpreting them as zero', async () => {
  let data = { items: [item()] }; const app = boot(async () => data); await app.pollUnread();
  for (data of [{}, { items: null }, { items: [item(other)] }, { items: [{ ...item(), unreadCount: 'NaN' }] }]) {
    await app.pollUnread(); assert.equal(app.unread.get(pub).unreadCount, '4');
  }
});
test('overlapping polls are serialized and coalesced', async () => {
  const releases = []; const app = boot(() => new Promise(resolve => releases.push(resolve)));
  const first = app.pollUnread(); await app.pollUnread(); await app.pollUnread();
  assert.equal(releases.length, 1); releases[0]({ items: [item()] }); await first;
  assert.equal(releases.length, 2); releases[1]({ items: [item(pub, '5')] });
  await new Promise(resolve => setImmediate(resolve)); assert.equal(app.loading(), false);
  assert.equal(app.unread.get(pub).unreadCount, '5');
});
test('the batch remains bounded to 100 public IDs', async () => {
  let submitted; const rows = Array.from({ length: 120 }, (_, i) => row(i.toString(16).padStart(32, '0')));
  const app = boot(async (_, body) => { submitted = body.ticketPublicIds; return { items: [] }; }, rows);
  await app.pollUnread(); assert.equal(submitted.length, 100); assert.equal(new Set(submitted).size, 100);
});
