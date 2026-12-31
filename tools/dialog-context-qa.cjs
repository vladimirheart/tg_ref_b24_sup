/* Actual MVC page and production assets. All API traffic is isolated loopback fixtures. */
'use strict';
const fs=require('node:fs'),path=require('node:path'),http=require('node:http'),crypto=require('node:crypto'),assert=require('node:assert/strict');
const root=path.resolve(__dirname,'..'),assets=path.join(root,'spring-panel/src/main/resources/static'),out=path.join(root,'spring-panel/target/dialog-context-335-qa');
const capture=process.env.DIALOG_CONTEXT_CAPTURE || path.join(out,'dialogs.html');
const ids={A:'3350bdc8-8a87-3b53-8047-bdc3eb89954a',B:'c4925cf1-1a0e-33f7-babc-b7e623b0ae32'},publicIds={A:'a'.repeat(32),B:'b'.repeat(32)};
function item(key,closed=false){return {ticketId:ids[key],ticketPublicId:publicIds[key],businessId:11,scopeKind:'BUSINESS',requestNumber:'20261202-'+key,
 userId:1234,clientName:'Клиент '+key,username:'client'+key,city:'Москва',locationName:'Кафе '+key,business:'Блинбери',channelId:3,channelName:'Telegram',
 status:closed?'resolved':'open',statusKey:closed?'closed':'in_work',statusLabel:closed?'закрыто':'в работе',createdAt:'2026-12-02T08:00:00Z',createdDate:'2026-12-02',createdTime:'11:00',
 rawResponsible:'operator',responsible:'Оператор',problem:'Проблема '+key,categories:'Тест'};}
async function main(){
 assert(fs.existsSync(capture),'MVC capture missing');fs.mkdirSync(out,{recursive:true});
 const names=['dialogs.js','dialogs-actions-runtime.js','dialogs-details-runtime.js','dialogs-details-history-runtime.js','dialogs-workspace-runtime.js'];
 const sources=names.map(name=>({file:'spring-panel/src/main/resources/static/js/'+name,sha256:crypto.createHash('sha256').update(fs.readFileSync(path.join(assets,'js',name))).digest('hex')}));
 const server=http.createServer((req,res)=>{const u=new URL(req.url,'http://fixture'),file=u.pathname==='/dialogs'?capture:path.resolve(assets,u.pathname.slice(1));
  if((file!==capture&&!file.startsWith(assets+path.sep))||!fs.existsSync(file)||!fs.statSync(file).isFile()){res.writeHead(404);return res.end('{}');}
  res.setHeader('Content-Type',({'.html':'text/html; charset=utf-8','.js':'application/javascript','.css':'text/css','.woff2':'font/woff2'})[path.extname(file)]||'application/octet-stream');fs.createReadStream(file).pipe(res);});
 await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));const origin='http://127.0.0.1:'+server.address().port;
 const {chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright'),browser=await chromium.launch({headless:true,...(process.env.CHROMIUM_PATH?{executablePath:process.env.CHROMIUM_PATH}:{})}),report=[];
 try{
  for(const theme of ['light','dark']){
   const context=await browser.newContext({viewport:{width:1280,height:540},colorScheme:theme,reducedMotion:'reduce'});
   await context.addInitScript(theme=>{localStorage.setItem('iguana:theme',theme);localStorage.setItem('iguana:theme-palette','north');},theme);
   let aClosed=false,pending=null,ready=null,hold=false;const writes=[],reads=[],errors=[],missing=[];
   await context.route('**/*',async route=>{
    const req=route.request(),u=new URL(req.url());if(u.origin!==origin)return route.abort();
    if(!u.pathname.startsWith('/api/')&&!u.pathname.startsWith('/profile/'))return route.continue();
    const key=u.searchParams.get('ticketId')===ids.B?'B':'A';
    if(['/api/dialog-ticket/resolve','/api/dialog-ticket/reopen','/api/dialog-ticket/spam','/api/dialog-ticket/reply'].includes(u.pathname)){
     assert.equal(req.method(),'POST');writes.push({path:u.pathname,ticketId:u.searchParams.get('ticketId'),body:req.postDataJSON()});assert.equal(u.searchParams.get('ticketId'),ids.A);
     if(hold){pending=route;ready?.();return;}return route.fulfill({json:{success:true,responsible:'operator'}});
    }
    if(u.pathname==='/api/dialog-ticket'){reads.push(key);return route.fulfill({json:{success:true,summary:item(key,key==='A'&&aClosed),history:[],categories:['Тест']}});}
    if(u.pathname==='/api/dialogs/query')return route.fulfill({json:{success:true,dialogs:[item('A',aClosed),item('B')],pagination:{page:1,page_size:20,total_items:2,total_pages:1},summary:{totalTickets:2},my_dialogs:{new:[],unanswered:[],in_work:[],counts:{}},sla_orchestration:{tickets:{}}}});
    if(u.pathname==='/api/operator-dialog-unread')return route.fulfill({json:{items:[]}});
    if(u.pathname.startsWith('/api/business-scope/tickets/')){const k=u.pathname.includes(publicIds.B)?'B':'A',owner={userId:'1234',ticketId:ids[k],ticketPublicId:publicIds[k],businessId:'11'};
     return route.fulfill({json:u.pathname.endsWith('/management')?{owner,revision:'1',canManage:true,candidates:[]}:{owner,revision:'1',members:[]}});}
    if(u.pathname==='/api/panel-users/profile')return route.fulfill({json:{userId:'1',username:u.searchParams.get('username')||'operator',fullName:'Оператор',phones:[],blocked:false,serverTime:new Date().toISOString()}});
    assert(req.method()==='GET'||['/api/dialogs/triage-preferences','/api/dialogs/workspace-telemetry'].includes(u.pathname),'Unexpected write '+u.pathname);
    return route.fulfill({json:{success:true,items:[],messages:[],dialogs:[],participants:[],operators:[],settings:{},preferences:{},available:false}});
   });
   const page=await context.newPage();page.setDefaultTimeout(15000);page.on('pageerror',e=>errors.push(e.message));page.on('dialog',d=>{if(d.type()==='beforeunload')return d.accept();errors.push('Unexpected native dialog: '+d.type());return d.dismiss();});
   page.on('response',r=>{if(r.status()===404&&/\.(js|css)(\?|$)/.test(r.url()))missing.push(r.url());});
   await page.goto(origin+'/dialogs',{waitUntil:'networkidle'});
   const modal=page.locator('#dialogDetailsModal');
   async function close(){if(await modal.isVisible()){await modal.locator('.modal-header .btn-close').click();await modal.waitFor({state:'hidden'});}}
   async function open(key){await close();await page.locator(`#dialogsTable tbody tr[data-ticket-id="${ids[key]}"] .dialog-open-btn`).click();await modal.waitFor({state:'visible'});
    await page.waitForFunction(key=>document.querySelector('#dialogDetailsSummary')?.textContent.includes('Клиент '+key),key);}
   async function confirmAction(action){if(action==='spam'){const bubble=page.locator('#promptActionModal');await bubble.waitFor({state:'visible'});await bubble.locator('[data-prompt-input]').fill('Тест');await bubble.locator('[data-prompt-accept]').click();}else if(action==='reopen'){await page.locator('#confirmActionModal [data-confirm-accept]').click();}}
   for(const action of ['resolve','reopen','spam'])for(const destination of ['B','A','closed'])for(const status of [200,403]){
    console.log('Checking',theme,action,destination,status);
    aClosed=action==='reopen';await open('A');hold=true;pending=null;const waiting=new Promise(resolve=>{ready=resolve;});
    const button={resolve:'#dialogDetailsResolve',reopen:'#dialogDetailsReopen',spam:'#dialogDetailsSpam'}[action];
    await page.locator(button).click();
    await confirmAction(action);
    await Promise.race([waiting,new Promise((_,reject)=>setTimeout(()=>reject(new Error('Action did not issue its request: '+action)),5000))]).catch(async e=>{await page.screenshot({path:path.join(out,'failure.png')});console.error(await modal.innerText());throw e;});
    if(destination==='closed')await close();else{await open('B');if(destination==='A')await open('A');await page.locator('#dialogReplyText').fill('Новый черновик '+destination);
     await page.locator('#dialogReplyMedia').setInputFiles({name:'new-'+destination+'.png',mimeType:'image/png',buffer:Buffer.from('fixture')});}
    const readCount=reads.length,writeCount=writes.length;hold=false;await pending.fulfill({status,json:{success:status<300,updated:true,responsible:'operator',error:'Тестовый отказ'}});await page.waitForTimeout(100);
    assert.equal(reads.length,readCount,'Late action must not fetch/reopen the old card');assert.equal(writes.length,writeCount,'No automatic retry');
    if(destination==='closed')assert(!(await modal.isVisible()));else{
     assert.equal(await page.locator('#dialogReplyText').inputValue(),'Новый черновик '+destination);
     assert.equal(await page.locator('#dialogReplyMedia').evaluate(input=>input.files[0]?.name),'new-'+destination+'.png');
     assert((await page.locator('#dialogDetailsSummary').textContent()).includes('Клиент '+destination));
    }
    report.push({theme,action,destination,status,passed:true});
   }
   // A pending send must not leave the next writable card disabled or clear its draft.
   aClosed=false;await open('A');await page.locator('#dialogReplyText').fill('Сообщение А');hold=true;const waiting=new Promise(resolve=>{ready=resolve;});
   await page.locator('#dialogReplySend').click();await Promise.race([waiting,new Promise((_,reject)=>setTimeout(()=>reject(new Error('Reply did not issue its request')),5000))]);await open('B');assert(await page.locator('#dialogReplySend').isEnabled());
   await page.locator('#dialogReplyText').fill('Черновик Б после переключения');hold=false;await pending.fulfill({json:{success:true,responsible:'operator'}});await page.waitForTimeout(100);
   assert.equal(await page.locator('#dialogReplyText').inputValue(),'Черновик Б после переключения');assert(await page.locator('#dialogReplySend').isEnabled());
   report.push({theme,action:'reply',destination:'B',status:200,passed:true});
   for(const action of ['resolve','reopen']){
    console.log('Checking',theme,action,'current draft');aClosed=action==='reopen';await open('A');hold=true;pending=null;
    const waiting=new Promise(resolve=>{ready=resolve;});await page.locator(action==='resolve'?'#dialogDetailsResolve':'#dialogDetailsReopen').click();await confirmAction(action);
    await Promise.race([waiting,new Promise((_,reject)=>setTimeout(()=>reject(new Error('Current action did not issue its request')),5000))]);
    await page.locator('#dialogReplyText').fill('Продолжение текущего черновика');await page.locator('#dialogReplyMedia').setInputFiles({name:'new-current.png',mimeType:'image/png',buffer:Buffer.from('fixture')});
    const before=reads.length;aClosed=action==='resolve';hold=false;await pending.fulfill({json:{success:true,updated:true,responsible:'operator'}});
    await page.waitForFunction(()=>!document.querySelector('#dialogDetailsSummary')?.textContent.includes('Загрузка'));
    await page.waitForTimeout(100);assert(reads.length>before);assert.equal(await page.locator('#dialogReplyText').inputValue(),'Продолжение текущего черновика');
    assert.equal(await page.locator('#dialogReplyMedia').evaluate(input=>input.files[0]?.name),'new-current.png');report.push({theme,action,destination:'current draft',status:200,passed:true});
   }
   assert.deepEqual(errors,[]);assert.deepEqual(missing,[]);await page.screenshot({path:path.join(out,'late-response-'+theme+'.png')});await context.close();
  }
  for(const entry of sources)assert.equal(crypto.createHash('sha256').update(fs.readFileSync(path.join(root,entry.file))).digest('hex'),entry.sha256,'Source changed during browser validation');
  fs.writeFileSync(path.join(out,'report.json'),JSON.stringify({passed:true,scenarios:report.length,sources,results:report},null,2));console.log('GREEN: '+report.length+' actual-page delayed-response scenarios.');
 }finally{await browser.close();await new Promise(resolve=>server.close(resolve));}
}
main().catch(e=>{console.error(e);process.exitCode=1;});
