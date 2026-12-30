'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const assets=path.resolve(__dirname,'../../main/resources/static/js');
function node(){return {dataset:{},textContent:'',disabled:false,innerHTML:'<i class="bi bi-check-lg" aria-hidden="true"></i>',attributes:{},classList:{add(){}},style:{values:{},setProperty(k,v){this.values[k]=v;},removeProperty(k){delete this.values[k];}},setAttribute(k,v){this.attributes[k]=v;},removeAttribute(k){delete this.attributes[k];}};}
test('configured client colors survive repeated updates and safely clear unknown values',()=>{
 const window={};vm.runInNewContext(fs.readFileSync(path.join(assets,'client-status-presentation.js'),'utf8'),{window});
 const ui=window.ClientStatusPresentation.create({VIP:'#16a085','Статус':'#aabbcc',bad:'url(https://example.test)',same:'#111111',SAME:'#222222'}),e=node();
 ui.apply(e,'VIP');assert.equal(e.style.values['--client-status-color'],'#16a085');ui.apply(e,'vip');assert.equal(e.style.values['--client-status-color'],'#16a085');
 ui.apply(e,'статус');assert.equal(e.style.values['--client-status-color'],'#aabbcc');
 for(const value of ['bad','Same','<img onerror=alert(1)>','']){ui.apply(e,value);assert.equal(e.style.values['--client-status-color'],undefined);assert.equal(e.textContent,value||'—');}
 assert.equal(Object.keys(e.dataset).join(','),'clientStatusLabel');assert(Object.isFrozen(ui));
});
// Execute the actual async handlers, with held network promises to inspect their busy/finally lifecycle.
for(const name of ['backup-readiness-monitoring.js','public-ingress-monitoring.js','smtp-notification-monitoring.js','bot-settings.js'])for(const fail of [false,true])test(`${name}: ${fail?'failed':'successful'} request restores the original icon`,async()=>{
 const source=fs.readFileSync(path.join(assets,name),'utf8'),fn=name==='bot-settings.js'?'saveBotSettings':'refreshAll';
 const start=source.indexOf('  async function '+fn+'() {');assert(start>=0);const end=source.indexOf('\n  }',start)+4;assert(end>start);
 const button=node(),idle=button.innerHTML;let settle,requests=0,hidden=0;const messages=[],pending=new Promise((resolve,reject)=>{settle=()=>fail?reject(Error('test transport error')):resolve({});});
 const context={saveButton:button,refreshAllBtn:button,collectPayload:()=>({}),validatePayload:()=>'',setStatus:(...v)=>messages.push(v),showMessage:(...v)=>messages.push(v),persistBotSettingsPayload:()=>{requests++;return pending;},requestJson:()=>{requests++;return pending;},refreshLinkedBotSettingsConsumers:async()=>{},hideSettingsModal:()=>hidden++,parentModalEl:{},loadMonitors:async()=>{},loadRouteHealth:async()=>{}};
 const run=vm.runInNewContext(source.slice(start,end)+';'+fn,context);const action=run();assert.equal(button.disabled,true);assert.equal(button.attributes['aria-busy'],'true');assert.match(button.innerHTML,/spinner-border/);
 if(fn==='refreshAll'){await run();assert.equal(requests,1);}
 settle();await action;assert.equal(button.disabled,false);assert.equal(button.innerHTML,idle);assert.equal(button.attributes['aria-busy'],undefined);assert.equal(requests,1);assert(messages.length>0);if(fn==='saveBotSettings')assert.equal(hidden,fail?0:1);
});
