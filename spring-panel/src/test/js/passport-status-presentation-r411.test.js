'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const assets=path.resolve(__dirname,'../../main/resources/static/js');
function runtime(){const window={},context=vm.createContext({window});vm.runInContext(fs.readFileSync(path.join(assets,'passport-status-presentation.js'),'utf8'),context);return{window,context,ui:window.PassportStatusPresentation};}

test('catalogue and workspace share the existing status color semantics',()=>{
 const {ui}=runtime();for(const [value,tone] of [[' Active ','ok'],['Работает','ok'],['Online','ok'],['Приостановлен','warn'],['На ремонте repair','warn'],['Удалён','danger'],['Закрыт','danger'],['retired','danger'],['Свой статус','neutral'],['','neutral'],[null,'neutral']])assert.equal(ui.statusTone(value),tone,value);
 assert(Object.isFrozen(ui));
});

test('status updates preserve raw data, display text safely and replace an earlier tone',()=>{
 const {ui}=runtime(),node={dataset:{status:'server-original'},textContent:''};
 Object.defineProperty(node,'innerHTML',{set(){throw Error('Status must never interpret HTML');}});
 ui.setStatus(node,'Active');assert.equal(node.dataset.tone,'ok');ui.setStatus(node,'<img src=x onerror=alert(1)>');assert.equal(node.textContent,'<img src=x onerror=alert(1)>');assert.equal(node.dataset.tone,'neutral');assert.equal(node.dataset.status,'server-original');
 ui.setStatus(node,null);assert.equal(node.textContent,'—');assert.doesNotThrow(()=>ui.setStatus(null,'Active'));
});

test('detail core delegates to the same functions rather than a second mapping',()=>{
 const {window,context,ui}=runtime();window.EquipmentMediaRuntime={parse:()=>({}),coverUrl:()=>''};vm.runInContext(fs.readFileSync(path.join(assets,'passport-detail-core-runtime.js'),'utf8'),context);
 const core=window.PassportDetailCoreRuntime.mount();assert.equal(core.statusTone,ui.statusTone);assert.equal(core.setStatus,ui.setStatus);
 assert.throws(()=>window.PassportDetailCoreRuntime.mount({statusPresentation:{}}),/requires PassportStatusPresentation/);
});
