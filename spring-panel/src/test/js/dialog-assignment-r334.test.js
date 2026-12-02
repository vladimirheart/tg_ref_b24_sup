'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const source=fs.readFileSync(path.resolve(__dirname,'../../main/resources/static/js/dialogs-participants-runtime.js'),'utf8');
const target='9007199254740995',pub='a'.repeat(32);
class Element {
  constructor(){this.children=[];this.value='';this.dataset={};this.disabled=false;this.textContent='';this.listeners={};
    const classes=new Set();this.classList={toggle(name,force){if(force)classes.add(name);else classes.delete(name);},add:name=>classes.add(name),remove:name=>classes.delete(name),contains:name=>classes.has(name)};this.isConnected=true;}
  replaceChildren(...children){this.children=children;this.value='';} append(...children){this.children.push(...children);} appendChild(child){this.append(child);}
  addEventListener(type,fn){this.listeners[type]=fn;} querySelector(){return null;} async click(){return this.listeners.click?.({target:this});}
}
class Option extends Element {constructor(label,value){super();this.textContent=label;this.value=value;}}
function fixture(config={}) {
  const names=['reassignSelect','reassignSubmit','reassignHint','reassignModalEl','reassignCurrent','reassignMeta'];
  const elements=Object.fromEntries(names.map(name=>[name,new Element()])),requests=[],notices=[],updates=[];
  let active=pub,responsible='old',revision='7';
  const owner=()=>({userId:'-9007199254740993',ticketId:active===pub?' raw/Ю?#+ ':'other',ticketPublicId:active,scopeKind:'BUSINESS',businessId:'11'});
  const response=(body,status=200)=>({ok:status<300,status,json:async()=>body});
  const fetch=async(url,init={})=>{
    requests.push({url,init});assert(!url.startsWith('/api/dialog-ticket/')&&!url.startsWith('/api/dialogs/operators'),'No legacy/global fallback');
    if(url.endsWith('/assignment')) {
      const current=owner();if(config.readDelay&&current.ticketPublicId===pub)await config.readDelay;
      if(config.readError)return response({},403);
      return response({owner:config.wrongOwner?{...current,businessId:'12'}:current,revision:config.badRevision?'bad':revision,
        canManage:!config.readonly,responsible,candidates:[{userId:config.numericCandidate?Number(target):target,username:'new-user'},{userId:'2',username:'old'}]});
    }
    if(url.endsWith('/assign')) {
      if(config.writeDelay)await config.writeDelay;
      if(config.conflict)return response({},409);
      responsible='new-user';revision='8';return response({success:true,responsible});
    }
    if(url.endsWith('/management'))return response({owner:owner(),revision:'1',canManage:true,candidates:[]});
    return response({owner:owner(),revision:'1',members:[]});
  };
  const window={},document={querySelector:()=>null,createElement:()=>new Element()};
  vm.runInNewContext(source,{window,document,fetch,Element,Option,console});
  const runtime=window.DialogsParticipantsRuntime.createRuntime({elements,
    getActiveDialogTicketId:()=>owner().ticketId,getActiveDialogContext:()=>owner(),
    getActiveDialogResponsibleRaw:()=>responsible,canRunAction:()=>true,isWorkspaceActionEnabled:()=>true,notifyActionBlocked:()=>false,
    showModalSafe(){},hideModalSafe(){updates.push('hidden');},updateDetailsResponsible:value=>updates.push(value),
    showNotification:(message,type)=>notices.push({message,type})});
  runtime.bindParticipantEvents();
  return {runtime,elements,requests,notices,updates,switchDialog:()=>{active='b'.repeat(32);}};
}
test('BUSINESS transfer uses scoped numeric candidate, complete owner and assignment revision once',async()=>{
  const f=fixture();await f.runtime.openReassignDialog();
  assert.equal(f.elements.reassignSelect.children[1].value,target);
  assert.equal(f.elements.reassignSelect.children.length,2,'current responsible excluded');
  f.elements.reassignSelect.value=target;f.runtime.syncReassignSelectOptions();assert.equal(f.elements.reassignSelect.value,target);
  await f.elements.reassignSubmit.click();const writes=f.requests.filter(r=>r.init.method);
  assert.equal(writes.length,1);assert.equal(writes[0].url,'/api/operator-dialogs/'+pub+'/assign');
  assert.deepEqual(JSON.parse(writes[0].init.body),{userId:'-9007199254740993',ticketId:' raw/Ю?#+ ',ticketPublicId:pub,
    scopeKind:'BUSINESS',businessId:'11',revision:'7',targetId:target});
  assert(f.updates.includes('new-user'));assert(f.updates.includes('hidden'));
});
for(const config of [{wrongOwner:true},{badRevision:true},{numericCandidate:true},{readonly:true},{readError:true}])
 test('invalid or revoked assignment read never enables writes: '+JSON.stringify(config),async()=>{
  const f=fixture(config);await f.runtime.openReassignDialog();assert(f.elements.reassignSelect.disabled);
  f.elements.reassignSelect.value=target;await f.elements.reassignSubmit.click();assert.equal(f.requests.filter(r=>r.init.method).length,0);
 });
test('a stale assignment response cannot replace the next dialog',async()=>{
  let release;const delay=new Promise(resolve=>{release=resolve;});const f=fixture({readDelay:delay});
  const old=f.runtime.openReassignDialog();f.switchDialog();await f.runtime.openReassignDialog();
  f.elements.reassignSelect.value=target;release();await old;await f.elements.reassignSubmit.click();
  const write=f.requests.find(r=>r.init.method);assert(write.url.includes('b'.repeat(32)));assert.equal(JSON.parse(write.init.body).ticketId,'other');
});
test('conflict does not retry and requires a fresh scoped read',async()=>{
  const f=fixture({conflict:true});await f.runtime.openReassignDialog();f.elements.reassignSelect.value=target;
  await f.elements.reassignSubmit.click();await f.elements.reassignSubmit.click();
  assert.equal(f.requests.filter(r=>r.init.method).length,1);assert(f.elements.reassignSubmit.disabled);
  assert.match(f.elements.reassignHint.textContent,/заново/);
});
test('double submit stays one request and a late success does not paint another dialog',async()=>{
  let release;const delay=new Promise(resolve=>{release=resolve;});const f=fixture({writeDelay:delay});
  await f.runtime.openReassignDialog();f.elements.reassignSelect.value=target;
  const first=f.elements.reassignSubmit.click();await f.elements.reassignSubmit.click();f.switchDialog();release();await first;
  assert.equal(f.requests.filter(r=>r.init.method).length,1);assert.deepEqual(f.updates,[]);
});

test('after reopening, action controls observe the refreshed row status rather than its old closed key',async()=>{
  const runtimeSource=fs.readFileSync(path.resolve(__dirname,'../../main/resources/static/js/dialogs-details-runtime.js'),'utf8');
  const window={},row={dataset:{statusRaw:'resolved',statusKey:'closed'}},observed=[],errors=[];
  const state={ticketId:' exact ',row};
  vm.runInNewContext(runtimeSource,{window,HTMLElement:Element,document:{getElementById:()=>null},
    fetch:async()=>({ok:true,json:async()=>({summary:{status:'pending',statusKey:'new'},categories:[],history:[]})})});
  const runtime=window.DialogsDetailsRuntime.createRuntime({elements:{detailsModalEl:new Element()},
    getActiveDialogState:()=>state,setActiveDialogTicketId:id=>{state.ticketId=id;},
    updateRowStatus:(target,raw,label,key)=>{target.dataset.statusRaw=raw;target.dataset.statusKey=key;},
    updateResolveButton:raw=>observed.push({raw,key:row.dataset.statusKey}),
    debugLog:(name,detail)=>{if(name==='openDialogDetails.catch')errors.push(detail);}});
  await runtime.openDialogDetails(' exact ',row);
  assert.deepEqual(errors,[]);assert.deepEqual(observed,[{raw:'pending',key:'new'}]);
});
