'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const base=process.env.DIALOG_CONTEXT_SOURCE_ROOT || path.resolve(__dirname,'../../main/resources/static/js');
const source=name=>fs.readFileSync(path.join(base,name),'utf8');
const tick=()=>new Promise(setImmediate);
class Element {
  constructor(){this.value='';this.dataset={};this.children=[];this.style={};this.listeners={};this.disabled=false;this.textContent='';this.innerHTML='';this.files=[];this.type='file';
    const classes=new Set();this.classList={add:(...names)=>names.forEach(n=>classes.add(n)),remove:(...names)=>names.forEach(n=>classes.delete(n)),contains:n=>classes.has(n),toggle(n,on){if(on)classes.add(n);else classes.delete(n);}};}
  addEventListener(name,fn){this.listeners[name]=fn;} setAttribute(){} removeAttribute(){} querySelector(){return null;} querySelectorAll(){return [];} dispatchEvent(){} focus(){} closest(){return null;}
  click(){return this.listeners.click?.();}
}
const row=id=>({dataset:{ticketId:id,requestNumber:'20261202-'+id,statusRaw:'open',statusKey:'in_work',responsible:'old'},children:[],querySelector:()=>null,querySelectorAll:()=>[]});
function actionsFixture(){
  const names=['detailsResolve','detailsReopen','detailsSpam','detailsTakeBtn','detailsReplySend','detailsReplyText','detailsReplyMedia','workspaceResolveBtn','workspaceReopenBtn','workspaceAssignBtn','workspaceSnoozeBtn','workspaceLegacyBtn'];
  const elements=Object.fromEntries(names.map(n=>[n,new Element()]));elements.detailsSpam.dataset.userId='123';
  let serial=1,active={ticketId:'A',row:row('A')},workspace={ticketId:'A',row:active.row,payload:{},readonlyMode:false},replyTarget=7;
  const requests=[],opened=[],refreshed=[],paints=[],notices=[];
  const token=()=>({serial,ticketId:active.ticketId}),current=t=>t.serial===serial&&t.ticketId===active.ticketId;
  const window={PanelDialogs:{confirm:async()=>true,prompt:async()=> 'reason'}},fetch=(url,init)=>new Promise(resolve=>requests.push({url,init,finish(status=200){resolve({ok:status<300,status,json:async()=>({success:status<300,responsible:'new',error:'denied'})});}}));
  vm.runInNewContext(source('dialogs-actions-runtime.js'),{window,fetch,HTMLElement:Element,Element,Set,console});
  const runtime=window.DialogsActionsRuntime.createRuntime({elements,getActiveDialogState:()=>active,getActiveWorkspaceState:()=>workspace,
    captureDetailsView:token,isDetailsViewCurrent:current,captureWorkspaceView:token,isWorkspaceViewCurrent:current,
    getSelectedCategories:()=>new Set(['billing']),canRunAction:()=>true,isWorkspaceActionEnabled:()=>true,
    openDialogDetails:async(...args)=>opened.push(args),refreshActiveWorkspaceContract:async opts=>refreshed.push(opts),
    updateDetailsResponsible:value=>paints.push(['responsible',value]),appendHistoryMessage:value=>paints.push(['message',value]),
    updateDetailsStatusSummary:value=>paints.push(['status',value]),resetReplyTarget:()=>paints.push(['quote']),
    getActiveReplyToTelegramId:()=>replyTarget,getPendingMediaFiles:()=>[],showNotification:(...args)=>notices.push(args),
    emitWorkspaceTelemetry:async()=>{},formatSnoozeDurationLabel:()=> '30 минут',quickSnoozeMinutes:30});
  runtime.bindDetailsQuickActions();runtime.bindWorkspaceQuickActions();runtime.bindDetailsReplyActions();
  function navigate(id){serial++;active={ticketId:id,row:row(id)};workspace={ticketId:id,row:active.row,payload:{},readonlyMode:true};elements.detailsReplyText.value='Новый черновик';elements.detailsReplySend.disabled=true;replyTarget=9;}
  return {runtime,elements,requests,opened,refreshed,paints,notices,navigate,token,dialogs:window.PanelDialogs,active:()=>active};
}
for(const name of ['detailsResolve','detailsReopen','detailsSpam']) for(const destination of ['B','A','']) for(const status of [200,403]){
  test(`late mutation ${name}, new view ${destination||'closed'}, HTTP ${status}`,async()=>{
    const f=actionsFixture(),task=f.elements[name].click();await tick();assert.equal(f.requests.length,1);
    f.navigate(destination);f.elements[name].disabled=true;f.requests[0].finish(status);await task;
    assert.equal(f.opened.length,0);assert.equal(f.refreshed.length,0);assert.equal(f.elements[name].disabled,true);
    assert.equal(f.elements.detailsReplyText.value,'Новый черновик');assert.equal(f.requests.length,1,'No mutation retry');
    assert.match(f.notices.at(-1)[0],/Диалог №20261202-A/);
  });
}
for(const name of ['detailsResolve','detailsReopen','detailsSpam']) test(`${name} refreshes its current view and preserves the composer`,async()=>{
  const f=actionsFixture(),task=f.elements[name].click();await tick();f.requests[0].finish();await task;
  assert.equal(f.opened.length,1);assert.equal(f.opened[0][0],'A');assert.equal(f.opened[0][2].preserveComposer,true);assert.equal(f.opened[0][2].expectedView.serial,1);
});
for(const name of ['workspaceResolveBtn','workspaceReopenBtn','workspaceAssignBtn']) test(`${name} late result cannot refresh another workspace`,async()=>{
  const f=actionsFixture(),task=f.elements[name].click();await tick();f.navigate('B');f.elements[name].disabled=true;f.requests[0].finish();await task;
  assert.equal(f.refreshed.length,0);assert.equal(f.elements[name].disabled,true);assert.deepEqual(f.paints,[]);assert.equal(f.requests.length,1);
});
test('late take cannot paint a different details responsible',async()=>{
  const f=actionsFixture(),task=f.elements.detailsTakeBtn.click();f.navigate('B');f.requests[0].finish();await task;assert.deepEqual(f.paints,[]);
});
for(const status of [200,403]) test(`late reply ${status} preserves a different view, quote and disabled controls`,async()=>{
  const f=actionsFixture();f.elements.detailsReplyText.value='Отправляемое';const task=f.elements.detailsReplySend.click();
  f.navigate('B');f.requests[0].finish(status);await task;
  assert.equal(f.elements.detailsReplyText.value,'Новый черновик');assert.equal(f.elements.detailsReplySend.disabled,true);assert.deepEqual(f.paints,[]);
});
test('reply keeps text edited during the same request and sends only the captured text',async()=>{
  const f=actionsFixture();f.elements.detailsReplyText.value='Первое';const task=f.elements.detailsReplySend.click();
  f.elements.detailsReplyText.value='Следующее';f.requests[0].finish();await task;
  assert.equal(JSON.parse(f.requests[0].init.body).message,'Первое');assert.equal(f.elements.detailsReplyText.value,'Следующее');assert(f.paints.some(p=>p[0]==='message'));
});
test('reply completion cannot re-enable a composer made readonly while sending',async()=>{
  const f=actionsFixture();f.elements.detailsReplyText.value='Первое';const task=f.elements.detailsReplySend.click();
  f.elements.detailsReplyText.disabled=true;f.requests[0].finish();await task;assert.equal(f.elements.detailsReplySend.disabled,true);
});
test('a new view can send while the old reply is pending; old cleanup cannot release the new request',async()=>{
  const f=actionsFixture();f.elements.detailsReplyText.value='Первое';const old=f.elements.detailsReplySend.click();await f.elements.detailsReplySend.click();assert.equal(f.requests.length,1);
  f.navigate('B');f.runtime.resetDetailsReplyState();assert.equal(f.elements.detailsReplySend.disabled,false);const next=f.elements.detailsReplySend.click();assert.equal(f.requests.length,2);
  f.requests[0].finish();await old;assert.equal(f.elements.detailsReplySend.disabled,true);await f.elements.detailsReplySend.click();assert.equal(f.requests.length,2);
  f.requests[1].finish();await next;assert.equal(f.elements.detailsReplyText.value,'');assert.equal(f.elements.detailsReplySend.disabled,false);
});
for (const name of ['detailsReopen','detailsSpam','workspaceReopenBtn']) test(`${name} cancels a stale action while the bubble is pending`,async()=>{
  const f=actionsFixture();let answer;
  f.runtime; // The fixture exposes its application dialog boundary below.
  f.dialogs.confirm=f.dialogs.prompt=()=>new Promise(resolve=>{answer=resolve;});
  const pending=f.elements[name].click();assert.equal(f.requests.length,0);
  f.navigate('B');answer(name==='detailsSpam'?'reason':true);await pending;
  assert.equal(f.requests.length,0);assert.deepEqual(f.paints,[]);
});
function detailsFixture(){
  let active={ticketId:'',row:null};const requests=[],paints=[],summary=new Element(),text=new Element();
  const window={},document={getElementById:()=>null};
  vm.runInNewContext(source('business-badge-runtime.js'),{window});
  const fetch=url=>{if(url.includes('/notes?'))return Promise.resolve({ok:true,json:async()=>[]});return new Promise(resolve=>requests.push({url,finish(id,status=200){resolve({ok:status<300,status,json:async()=>({summary:{ticketId:id,clientName:'Клиент '+id,status:'open',statusKey:'in_work'},history:[]})});}}));};
  vm.runInNewContext(source('dialogs-details-runtime.js'),{window,document,fetch,console,Set,HTMLElement:Element});
  const runtime=window.DialogsDetailsRuntime.createRuntime({elements:{detailsModalEl:new Element(),detailsSummary:summary,detailsReplyText:text},
    getActiveDialogState:()=>active,setActiveDialogTicketId:id=>{active.ticketId=id;},setActiveDialogRow:value=>{active.row=value;},
    updateRowStatus:(r,...rest)=>paints.push([r?.dataset.ticketId,...rest]),showModalSafe(){},startHistoryPolling(){}});
  return {runtime,requests,paints,summary,text,active:()=>active};
}
for(const status of [200,403]) test(`details loading rejects an overtaken response, HTTP ${status}`,async()=>{
  const f=detailsFixture(),old=f.runtime.openDialogDetails('A',row('A')),next=f.runtime.openDialogDetails('B',row('B'));
  f.requests[1].finish('B');await next;const rendered=f.summary.innerHTML;assert.match(rendered,/Клиент B/);
  f.text.value='Черновик Б';f.requests[0].finish('A',status);await old;
  assert.equal(f.summary.innerHTML,rendered);assert.equal(f.text.value,'Черновик Б');assert(f.paints.every(p=>p[0]==='B'));
});
test('details loading rejects the first A after navigation A to B to A',async()=>{
  const f=detailsFixture(),old=f.runtime.openDialogDetails('A',row('A')),middle=f.runtime.openDialogDetails('B',row('B')),next=f.runtime.openDialogDetails('A',row('A'));
  f.requests[2].finish('latest-A');await next;const rendered=f.summary.innerHTML;f.requests[0].finish('old-A');f.requests[1].finish('B');await Promise.all([old,middle]);assert.equal(f.summary.innerHTML,rendered);
});
test('current details refresh keeps text typed before and during the refresh',async()=>{
  const f=detailsFixture(),open=f.runtime.openDialogDetails('A',row('A'));f.requests[0].finish('A');await open;f.text.value='Черновик';
  const refresh=f.runtime.openDialogDetails('A',row('A'),{preserveComposer:true,expectedView:f.runtime.captureView()});assert.equal(f.text.value,'Черновик');
  f.text.value='Продолжение';f.requests[1].finish('A');await refresh;assert.equal(f.text.value,'Продолжение');
});
function workspaceFixture(withComposer=false){
  let active={ticketId:'A',composerTicketId:'A',row:row('A'),payload:{}},url='/dialogs/A';const requests=[],payloads=[];
  const localStorage={getItem:()=>null,setItem(){}},window={setTimeout,clearTimeout,localStorage,location:{pathname:'/dialogs/A',search:''},history:{pushState(_state,_title,value){url=value;}}};
  const fetch=(uri,init)=>{if(init?.method==='POST')return Promise.resolve({ok:true,json:async()=>({})});return new Promise(resolve=>requests.push({uri,finish(id){resolve({ok:true,status:200,json:async()=>({success:true,contract_version:'workspace.v1',conversation:{ticketId:id,statusKey:'new'},permissions:{can_reply:true},sla:{state:'ok'},messages:{items:[]}})});}}));};
  vm.runInNewContext(source('dialogs-workspace-runtime.js'),{window,localStorage,fetch,console,URL,URLSearchParams,AbortController,setTimeout,clearTimeout,performance});
  const text=new Element(),media=new Element();
  const runtime=window.DialogsWorkspaceRuntime.createRuntime({elements:withComposer?{workspaceShell:new Element(),workspaceComposerText:text,workspaceComposerMedia:media}:{},getActiveWorkspaceState:()=>active,workspaceEnabled:true,inlineNavigation:true,workspaceContractTimeoutMs:3000,
    setWorkspaceComposerTicketId:id=>{active.composerTicketId=id;},
    setActiveWorkspaceTicketId:id=>{active.ticketId=id;},setActiveWorkspaceChannelId(){},setActiveWorkspacePayload:p=>{active.payload=p;if(p)payloads.push(p);},withChannelParam:u=>u});
  return {runtime,requests,payloads,text,media,active:()=>active,url:()=>url};
}
test('workspace opening rejects an old navigation response and URL update',async()=>{
  const f=workspaceFixture(),old=f.runtime.openDialogWithWorkspaceFallback('A',row('A')),next=f.runtime.openDialogWithWorkspaceFallback('B',row('B'));
  f.requests[1].finish('B');await next;f.requests[0].finish('A');await old;
  assert.equal(f.active().ticketId,'B');assert.equal(f.payloads.length,1);assert.equal(f.payloads[0].conversation.ticketId,'B');assert.match(f.url(),/B/);
});
test('workspace refresh rejects an overtaken result',async()=>{
  const f=workspaceFixture(),old=f.runtime.refreshActiveWorkspaceContract(),next=f.runtime.openDialogWithWorkspaceFallback('B',row('B'));
  f.requests[1].finish('B');await next;f.requests[0].finish('A');await old;assert.equal(f.payloads.length,1);assert.equal(f.active().payload.conversation.ticketId,'B');
});
test('same workspace refresh retains unsaved text, files and a readonly draft',()=>{
  const f=workspaceFixture(true),payload={conversation:{ticketId:'A'},permissions:{can_reply:true},composer:{}};
  f.runtime.renderWorkspaceShell(payload);f.text.value='Набранный текст';const attachment={name:'pending.png'};f.media.__stagedMediaFiles=[attachment];
  f.runtime.renderWorkspaceShell({...payload,permissions:{can_reply:false}});
  assert.equal(f.text.value,'Набранный текст');assert.equal(f.media.__stagedMediaFiles[0],attachment);assert.equal(f.text.disabled,true);
});
class File {constructor(name){this.name=name;this.size=10;this.lastModified=1;this.type='image/png';}}
for(const leaveView of [true,false]) test(`media completion preserves additional files and newer text, changed view=${leaveView}`,async()=>{
  let active={ticketId:'A',row:row('A')},serial=1;const files=[new File('a.png'),new File('b.png')],other=new File('new.png'),media=new Element(),text=new Element(),button=new Element(),requests=[],paints=[];
  media.__stagedMediaFiles=files;text.value='Первое';
  const window={},document={getElementById:()=>null},fetch=(url,init)=>new Promise(resolve=>requests.push({url,init,finish(){resolve({ok:true,json:async()=>({success:true,responsible:'operator'})});}}));
  vm.runInNewContext(source('dialogs-details-history-runtime.js'),{window,document,fetch,console,File,Blob:File,HTMLInputElement:Element,HTMLElement:Element,Element,CustomEvent:class{},FormData:class{append(){}},setTimeout,clearTimeout});
  const runtime=window.DialogsDetailsHistoryRuntime.createRuntime({elements:{detailsReplyText:text},getActiveDialogState:()=>active,getActiveWorkspaceState:()=>({}),
    captureDetailsView:()=>({serial,ticketId:active.ticketId}),isDetailsViewCurrent:view=>view.serial===serial&&view.ticketId===active.ticketId,
    updateDetailsResponsible:()=>paints.push('responsible'),updateDetailsStatusSummary:()=>paints.push('status')});
  const task=runtime.sendMediaFiles(files,{sendButton:button,mediaInput:media,afterSuccess:()=>paints.push('clear')});
  if(leaveView){active={ticketId:'B',row:row('B')};serial++;media.__stagedMediaFiles=[other];}
  else media.__stagedMediaFiles=[...files,other];
  text.value='Черновик Б';button.disabled=true;
  requests[0].finish();await tick();assert.equal(requests.length,2);requests[1].finish();assert.equal(await task,true);
  assert(requests.every(r=>new URL(r.url,'http://fixture').searchParams.get('ticketId')==='A'));assert.equal(media.__stagedMediaFiles.length,1);assert.equal(media.__stagedMediaFiles[0],other);assert.equal(text.value,'Черновик Б');assert.equal(button.disabled,leaveView);
  if(leaveView) assert.deepEqual(paints,[]);else assert(paints.includes('clear'));
});
