const test=require('node:test'),assert=require('node:assert/strict'),vm=require('node:vm'),fs=require('node:fs'),path=require('node:path');
const root=path.resolve(__dirname,'../../main/resources/static/js');
function clock(context){
  let now=1000,serial=0;const timers=new Map(),events=new Map();
  const window={setTimeout(fn,delay){timers.set(++serial,{fn,at:now+delay,delay});return serial;},clearTimeout(id){timers.delete(id);},addEventListener(name,fn){events.set(name,fn);}};
  return {timers,events,window,Date:{now:()=>now},advance(ms){now+=ms;},next(){const [id,t]=[...timers].sort((a,b)=>a[1].at-b[1].at)[0];timers.delete(id);now=t.at;return t.fn();},...context};
}
function sidebar(fetch){
 const src=fs.readFileSync(path.join(root,'sidebar.js'),'utf8'),start=src.indexOf('  let botMiniRefresh ='),end=src.indexOf('  function setPanelEventsConnected',start);
 const c=clock({fetch,AbortSignal,document:{visibilityState:'visible'},botMiniIndicatorsEl:{},MAX_SIDEBAR_BOT_DOTS:8,
   normalizeSidebarChannelName:c=>c.name,renderSidebarBotMiniIndicators(){}});
 vm.createContext(c);vm.runInContext(src.slice(start,end)+'\nglobalThis.refresh=refreshSidebarBotMiniIndicators;',c);return c;
}
test('sidebar uses one batch request, one follow-up during a burst, and no overlapping polling',async()=>{
 let calls=0,release;const c=sidebar(()=>{calls++;return new Promise(resolve=>{release=()=>resolve({ok:true,json:async()=>({items:[{name:'One',status:'running'}],overflowCount:0})});});});
 const pending=c.refresh();for(let i=0;i<100;i++)void c.refresh();assert.equal(calls,1);assert.equal(c.timers.size,0);
 release();await pending;assert.equal(c.timers.size,1);assert.equal([...c.timers.values()][0].delay,100);
 const follow=c.next();assert.equal(calls,2);release();await follow;await new Promise(setImmediate);assert.equal([...c.timers.values()][0].delay,30000);
});
test('sidebar network failures back off and hidden pages do not issue status requests',async()=>{
 let calls=0;const c=sidebar(async()=>{calls++;throw Error('offline');});
 await c.refresh();assert.equal([...c.timers.values()][0].delay,60000);
 await c.next();await new Promise(setImmediate);assert.equal([...c.timers.values()][0].delay,120000);
 c.document.visibilityState='hidden';await c.next();assert.equal(calls,2);
});
function internal(){
 const src=fs.readFileSync(path.join(root,'dialogs-operator-collaboration.js'),'utf8');
 const start=src.indexOf('  function internalRefreshDelay()'),end=src.indexOf('  // Contain wheel/touch',start);
 const row={dataset:{scopeKind:'BUSINESS',ticketPublicId:'a'.repeat(32),ticketId:' exact-ticket ',businessId:'3'}};
 let reads=0,loads=0;
 const c=clock({document:{visibilityState:'visible',querySelectorAll:()=>[row],querySelector:()=>row,addEventListener(){}},
  publicId:x=>/^[a-f0-9]{32}$/.test(String(x)),clean:x=>String(x??''),syncContext(){},
  pollUnread:async()=>{reads++;},load:async()=>{loads++;},key:()=>row.dataset.ticketPublicId,panel:{open:true},busy:false});
 vm.createContext(c);vm.runInContext(`let unreadFailures=0,internalSseConnected=false,internalSseSeenAt=0;
 let internalRefreshTimer=null,internalRefreshDueAt=Infinity,internalRefreshRunning=false,internalRefreshAgain=false;\n`+src.slice(start,end)+
 '\nglobalThis.delay=internalRefreshDelay;globalThis.schedule=scheduleInternalRefresh;globalThis.failures=n=>unreadFailures=n;',c);
 return {c,row,reads:()=>reads,loads:()=>loads};
}
test('internal push reconciles every 30 seconds; GENERAL, lost or stale SSE retain the 5-second fallback',()=>{
 const {c,row}=internal();assert.equal(c.delay(),5000);
 c.events.get('panel:sse-status')({detail:{connected:true}});assert.equal(c.delay(),30000);
 row.dataset.scopeKind='GENERAL';assert.equal(c.delay(),5000);row.dataset.scopeKind='BUSINESS';
 c.advance(60001);assert.equal(c.delay(),5000);
 c.events.get('panel:sse:ping')();assert.equal(c.delay(),30000);
 c.events.get('panel:sse-status')({detail:{connected:false}});assert.equal(c.delay(),5000);
 c.failures(3);assert.equal(c.delay(),40000);
});
test('internal invalidations coalesce without postponing delivery and reject mismatched owner scopes',async()=>{
 const f=internal(),{c,row}=f,event=c.events.get('panel:sse:dialog_internal_changed');
 const detail={ticketPublicId:row.dataset.ticketPublicId,ticketId:row.dataset.ticketId,businessId:'3'};
 event({detail:{...detail,businessId:'4'}});assert.equal([...c.timers.values()][0].delay,5000);
 for(let i=0;i<100;i++){event({detail});c.advance(1);}
 assert.equal(c.timers.size,1);assert.equal([...c.timers.values()][0].delay,100);
 await c.next();assert.equal(f.reads(),1);assert.equal(f.loads(),1);
});
test('internal reconciliation has one in-flight request plus one coalesced follow-up',async()=>{
 const f=internal(),{c}=f;let release,calls=0;
 c.pollUnread=()=>{calls++;return new Promise(resolve=>{release=resolve;});};
 const pending=c.next();for(let i=0;i<100;i++)c.schedule(100);
 assert.equal(calls,1);assert.equal(c.timers.size,0);release();await pending;
 assert.equal(c.timers.size,1);assert.equal([...c.timers.values()][0].delay,100);
});
