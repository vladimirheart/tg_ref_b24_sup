'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
function runtime(zone='Europe/Moscow'){
 const window={iguanaUiPreferences:{get:()=>zone}},document={documentElement:{dataset:{}},readyState:'complete',getElementById:()=>null};
 vm.runInNewContext(fs.readFileSync(path.resolve(__dirname,'../../main/resources/static/js/ui-time.js'),'utf8'),{window,document,Intl});return window.iguanaUiTime;
}
test('table time keeps the instant, displays the profile timezone and separates the date',()=>{
 const ui=runtime(),html=ui.renderDateTime('2026-12-30T22:30:00Z');
 assert(html.includes('datetime="2026-12-30T22:30:00.000Z"'));assert(html.includes('<span>31.12.2026</span>'));assert(html.includes('<small>01:30</small>'));
 assert.equal(ui.formatDateTime('2026-12-30T22:30:00Z'),'31.12.2026 01:30','Plain text contract remains unchanged');
});
test('calendar dates have no invented time and do not move to the previous day',()=>{
 const html=runtime('America/Los_Angeles').renderDateTime('2026-12-30');assert(html.includes('30.12.2026'));assert(!html.includes('<small>'));
});
test('invalid input keeps an escaped legacy fallback',()=>{
 const ui=runtime();assert.equal(ui.renderDateTime('invalid',{fallback:'<img src=x onerror=alert(1)>'}),'&lt;img src=x onerror=alert(1)&gt;');assert.equal(ui.renderDateTime(null),'—');
});
