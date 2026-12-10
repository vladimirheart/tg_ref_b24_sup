const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');
const source = fs.readFileSync(path.resolve(__dirname, '../../main/resources/static/js/notification-sounds.js'), 'utf8');

function fixture({ enabled = true, storage = new Map(), deny = true } = {}) {
  if (!storage.has('iguana:notification-sound-enabled')) storage.set('iguana:notification-sound-enabled', enabled ? '1' : '0');
  const handlers = new Map();
  const controls = {};
  const icon = { setAttribute(name, value) { controls.icon = value; } };
  const button = {
    setAttribute(name, value) { controls[name] = value; },
    removeAttribute(name) { delete controls[name]; },
    querySelector() { return icon; },
    addEventListener(name, fn) { controls[name] = fn; },
  };
  const state = { resumes: 0, tones: 0, deny, now: 5000, requests: 0, timers: [], peaks: [] };
  class AudioContext {
    constructor() { this.state = 'suspended'; this.currentTime = 1; this.destination = {}; }
    addEventListener() {}
    async resume() { state.resumes++; if (state.deny) throw new Error('Browser denied autoplay'); this.state = 'running'; }
    createOscillator() { return { frequency: { setValueAtTime() {} }, connect: () => ({ connect() {} }), start() { state.tones++; }, stop() {} }; }
    createGain() { return { gain: { setValueAtTime() {}, exponentialRampToValueAtTime(value) { if (value > 0.0001) state.peaks.push(value); } }, connect() {} }; }
  }
  const window = {
    localStorage: { getItem(key) { return storage.get(key) ?? null; }, setItem(key, value) { storage.set(key, value); } },
    AudioContext, location: { origin: 'http://10.20.30.40:8080' },
    addEventListener(name, fn, options) { handlers.set(name, { fn, options }); },
    setTimeout(fn) { state.timers.push(fn); return state.timers.length; }, clearTimeout() {},
  };
  const document = { visibilityState: 'hidden', querySelectorAll() { return [button]; } };
  class ClockDate extends Date { static now() { return state.now; } }
  const fetch = async () => { state.requests++; return { ok: true, json: async () => ({ items: [] }) }; };
  vm.runInNewContext(source, { window, document, Date: ClockDate, Map, Set, URL, fetch });
  return { window, document, controls, handlers, state, storage };
}

test('a denied first gesture can be retried and messages sound in a background remote tab', async () => {
  const f = fixture();
  const event = { detail: { reason: 'incoming_client_message' } };
  f.handlers.get('panel:sse:dialogs_changed').fn(event);
  assert.equal(f.state.tones, 0);
  await f.handlers.get('pointerdown').fn();
  assert.equal(f.state.resumes, 2, 'startup probe and first gesture can both be denied');
  assert.equal(f.state.tones, 0);
  assert.notEqual(f.handlers.get('pointerdown').options?.once, true);
  f.state.deny = false;
  await f.handlers.get('pointerdown').fn();
  f.handlers.get('panel:sse:dialogs_changed').fn(event);
  assert.equal(f.state.tones, 2);
  f.handlers.get('panel:sse:dialogs_changed').fn(event);
  assert.equal(f.state.tones, 2, 'duplicate event is throttled');
  assert.match(f.controls['aria-label'], /Выключить/);
});

test('the sound control explicitly unlocks and previews audio without a provider request', async () => {
  const f = fixture({ enabled: false }); f.state.deny = false;
  f.controls.click();
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(f.state.tones, 2);
  assert.equal(f.state.resumes, 1);
  assert.equal(f.controls.icon, 'bi bi-volume-up');
});

test('a true toggle persists across page loads and sidebar gestures cannot enable muted sound', async () => {
  const first=fixture({enabled:false});first.state.deny=false;
  await first.handlers.get('pointerdown').fn();assert.equal(first.state.resumes,0);
  assert.equal(first.controls['aria-pressed'],'false');
  first.controls.click();await new Promise(resolve=>setImmediate(resolve));
  assert.equal(first.controls['aria-pressed'],'true');assert.equal(first.state.tones,2);
  const next=fixture({storage:first.storage});next.state.deny=false;
  assert.equal(next.controls['aria-pressed'],'true','navigation keeps the choice before a gesture');
  await next.handlers.get('pointerdown').fn();assert.equal(next.controls['aria-pressed'],'true');
  next.controls.click();await new Promise(resolve=>setImmediate(resolve));
  assert.equal(next.controls.icon,'bi bi-volume-mute');assert.equal(next.controls['aria-pressed'],'false');
  await next.handlers.get('pointerdown').fn();next.handlers.get('panel:sse:dialogs_changed').fn({detail:{reason:'incoming_client_message'}});
  assert.equal(next.state.tones,0,'mute blocks signals after ordinary clicks');
  assert.equal(fixture({storage:next.storage}).controls['aria-pressed'],'false');
});

test('fallback polling sounds for a new client message but not initial history, filters or live SSE duplicates', async () => {
  const f = fixture(); f.state.deny = false; await f.handlers.get('pointerdown').fn();
  const poll = (count, stamp, queryKey = 'all', sender = 'client') =>
    f.handlers.get('panel:dialogs-polled').fn({ detail: { queryKey, dialogs: [{
      ticketId: ' T-1 ', ticketPublicId: 'a'.repeat(32), unreadCount: count,
      lastMessageTimestamp: stamp, lastMessageSender: sender,
    }] } });
  poll(10, '2026-11-25T15:20:00Z');
  assert.equal(f.state.tones, 0);
  poll(11, '2026-11-25T15:20:01Z');
  assert.equal(f.state.tones, 2);
  f.state.now += 1000;
  poll(11, '2026-11-25T15:20:01Z');
  assert.equal(f.state.tones, 2);
  poll(40, '2026-11-24T15:20:00Z', 'other-filter');
  assert.equal(f.state.tones, 2);
  f.handlers.get('panel:sse-status').fn({ detail: { connected: true } });
  poll(40, '2026-11-25T15:20:02Z', 'other-filter');
  poll(41, '2026-11-25T15:20:03Z', 'other-filter');
  assert.equal(f.state.tones, 2);
  f.handlers.get('panel:sse-status').fn({ detail: { connected: false } });
  poll(41, '2026-11-25T15:20:03Z', 'other-filter');
  assert.equal(f.state.tones, 2);
  poll(0, '2026-11-25T15:20:04Z', 'other-filter', 'operator');
  assert.equal(f.state.tones, 2);
  poll(0, '2026-11-25T15:20:05Z', 'other-filter');
  assert.equal(f.state.tones, 4, 'active-dialog client message also sounds after read count resets');
});

test('push supplies the incident sound category without hidden notification requests', async () => {
  const f=fixture();f.state.deny=false;await f.handlers.get('pointerdown').fn();
  f.handlers.get('iguana:notification-count').fn({detail:{count:1}});
  f.handlers.get('iguana:notification-snapshot').fn({detail:{items:[{id:11,url:'/incidents'}]}});
  f.handlers.get('iguana:notification-count').fn({detail:{count:2}});
  for(const callback of f.state.timers.splice(0))await callback();
  assert.equal(f.state.tones,2,'incident uses its specific two-tone pattern');
  f.state.now+=3000;
  f.handlers.get('panel:sse:dialogs_changed').fn({detail:{reason:'dialog_feedback_created'}});
  for(const callback of f.state.timers.splice(0))await callback();
  assert.equal(f.state.requests,0,'initial count, push, generic sound and rating must not load the inbox');
});

test('all signal categories have an audible boost with headroom below clipping', async () => {
  const f=fixture();f.state.deny=false;await f.handlers.get('pointerdown').fn();
  for(const category of ['message','system','incident','rating','unblock']) {
    f.window.IguanaNotificationSounds.preview(category);
    f.state.now+=3000;
  }
  assert.equal(f.state.peaks.length,10);
  assert(Math.abs(f.state.peaks[0]-0.135)<0.00001);
  assert(f.state.peaks.every(value=>value>=0.105&&value<=0.21+0.00001));
  assert.equal(f.state.requests,0);
});

test('a saved enabled choice resumes on navigation when autoplay is permitted without playing a preview', async () => {
  const f=fixture({enabled:true,deny:false});await new Promise(resolve=>setImmediate(resolve));
  assert.equal(f.controls['aria-pressed'],'true');assert.equal(f.state.tones,0);assert.equal(f.state.resumes,1);
  f.handlers.get('panel:sse:dialogs_changed').fn({detail:{reason:'incoming_client_message'}});assert.equal(f.state.tones,2);
});
