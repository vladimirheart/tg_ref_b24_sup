'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const assets=process.env.DIALOG_RESPONSIBLE_ASSETS||path.resolve(__dirname,'../../main/resources/static/js');
function runtime(name,extra={}){const window={},context={window,document:{body:{dataset:{}},getElementById:()=>null},...extra};vm.runInNewContext(fs.readFileSync(path.join(assets,name),'utf8'),context);return window;}
test('explicit null/empty raw assignment never falls back to the display label',()=>{
 const ui=runtime('dialogs-my-dialogs-runtime.js').DialogsMyDialogsRuntime.createRuntime();
 for(const value of [null,'',undefined])assert.equal(ui.resolveResponsibleRawFromItem({rawResponsible:value,responsible:'Авто-система'}),'');
 assert.equal(ui.resolveResponsibleRawFromItem({rawResponsible:'',raw_responsible:'other',responsible:'ФИО'}),'');
 assert.equal(ui.resolveResponsibleRawFromItem({rawResponsible:'operator',responsible:'Анна'}),'operator');
 assert.equal(ui.resolveResponsibleRawFromItem({responsible:'legacy'}),'legacy');
 assert.equal(ui.resolveRowResponsibleRaw({dataset:{responsibleRaw:'',responsible:'Авто-система'}}),'');
 assert.equal(ui.resolveRowResponsibleRaw({dataset:{responsibleRawKnown:'true',responsible:'Авто-система'}}),'');
 assert.equal(ui.resolveRowResponsibleRaw({dataset:{responsible:'legacy'}}),'legacy');
});
test('card keeps empty ownership and renders a display-only responsible without a profile lookup',()=>{
 const window=runtime('dialogs-details-runtime.js'),links=[];window.EmployeeProfiles={remember(){},refresh(){},link(name){links.push(name);return '<a>Сотрудник</a>';}};const value={innerHTML:''};let raw;
 const ui=window.DialogsDetailsRuntime.createRuntime({elements:{detailsSummary:{querySelector:()=>value}},getActiveDialogState:()=>({context:{}}),setActiveDialogResponsibleState:v=>raw=v});
 ui.updateDetailsResponsible('Авто-система',{rawResponsible:''});assert.equal(raw,'');assert.deepEqual(links,[]);assert.match(value.innerHTML,/Авто-система/);assert.doesNotMatch(value.innerHTML,/href=|data-employee-identity/);
 ui.updateDetailsResponsible('Анна',{rawResponsible:'operator'});assert.equal(raw,'operator');assert.deepEqual(links,['operator']);
});
test('row update preserves explicit empty raw assignment through re-render and active card update',()=>{
 const window=runtime('dialogs-actions-runtime.js'),calls=[],row={dataset:{ticketId:'t'},children:[{}],querySelector:()=>null};let card;
 const ui=window.DialogsActionsRuntime.createRuntime({getActiveDialogState:()=>({row}),getResponsibleColumnIndex:()=>0,renderResponsibleCell:(label,photo,raw)=>{calls.push(raw);return 'rendered';},updateDetailsResponsible:(label,options)=>card=options});
 ui.updateRowResponsible(row,'Авто-система',{rawResponsible:''});assert.equal(row.dataset.responsibleRaw,'');assert.deepEqual(calls,['']);assert.equal(card.rawResponsible,'');
 ui.updateRowResponsible(row,'Анна',{rawResponsible:'operator'});assert.equal(row.dataset.responsibleRaw,'operator');assert.equal(card.rawResponsible,'operator');
});
