/* Actual MVC templates + production assets; every mutation is a loopback fixture. */
'use strict';
const fs=require('node:fs'),path=require('node:path'),http=require('node:http'),assert=require('node:assert/strict');
const root=path.resolve(__dirname,'..'),assets=path.join(root,'spring-panel/src/main/resources/static'),out=path.join(root,'spring-panel/target/dialog-note-337-qa');
const capture=path.join(root,'spring-panel/target/dialog-layout-qa/dialogs.html'),editor=path.join(out,'note-editor.html');
const raw='3350bdc8-8a87-3b53-8047-bdc3eb89954a',publicId='a'.repeat(32),big='9007199254740995',nonce='12345678-1234-1234-1234-123456789012';
const owner={userId:'9007199254740993',ticketId:raw,ticketPublicId:publicId,businessId:'11'};
const item={ticketId:raw,ticketPublicId:publicId,businessId:11,scopeKind:'BUSINESS',requestNumber:'20261202-001',userId:1234,clientName:'Клиент',
 username:'client',city:'Москва',locationName:'Адлер',business:'СушиВёсла',channelId:1,channelName:'Telegram',status:'open',statusKey:'in_work',
 statusLabel:'в работе',createdAt:'2026-12-02T08:00:00Z',createdDate:'2026-12-02',createdTime:'11:00',rawResponsible:'operator',responsible:'Оператор',problem:'Проблема',categories:''};
async function main(){
 const photo=fs.readFileSync(path.join(assets,'favicon-32x32.png'));
 assert(fs.existsSync(capture)&&fs.existsSync(editor),'Run actual MVC captures first');fs.mkdirSync(out,{recursive:true});
 const server=http.createServer((req,res)=>{const u=new URL(req.url,'http://fixture');
  if(u.pathname==='/avatar.svg'){res.setHeader('Content-Type','image/svg+xml');return res.end('<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32"><circle cx="16" cy="16" r="16" fill="green"/></svg>');}
  const embedded=u.pathname==='/knowledge-base/notes/embedded/new';
  const file=embedded?editor:u.pathname==='/dialogs'?capture:path.resolve(assets,u.pathname.slice(1));
  if((file!==editor&&file!==capture&&!file.startsWith(assets+path.sep))||!fs.existsSync(file)){res.writeHead(404);return res.end('{}');}
  res.setHeader('Content-Type',({'.html':'text/html; charset=utf-8','.css':'text/css','.js':'application/javascript'})[path.extname(file)]||'application/octet-stream');
  if(embedded){res.setHeader('X-Frame-Options','SAMEORIGIN');return res.end(fs.readFileSync(file,'utf8').replaceAll(nonce,u.searchParams.get('context')));}
  fs.createReadStream(file).pipe(res);
 });
 await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));const origin='http://panel-test.local:'+server.address().port;
 const {chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright'),browser=await chromium.launch({headless:true,args:['--host-resolver-rules=MAP panel-test.local 127.0.0.1'],...(process.env.CHROMIUM_PATH?{executablePath:process.env.CHROMIUM_PATH}:{})}),results=[];
 try{
 for(const [theme,width,height]of[['light',1280,720],['dark',1280,720],['light',390,640],['dark',390,640]]){
  console.log('Checking',theme,width,height);
  const context=await browser.newContext({viewport:{width,height},colorScheme:theme,reducedMotion:'reduce'});
  await context.addInitScript(theme=>{localStorage.setItem('iguana:theme',theme);localStorage.setItem('iguana:theme-palette','north');},theme);
  const errors=[],profileReads=[],saved=[];let allowSave=false,notesReads=0;
  await context.route('**/*',async route=>{
   const req=route.request(),u=new URL(req.url());if(u.origin!==origin)return route.abort();
   if(u.pathname==='/knowledge-base/notes/embedded'&&req.method()==='POST'){
    assert(req.headers()['x-csrf-token']||req.headers()['x-xsrf-token']);saved.push(req.postDataBuffer().toString());
    return route.fulfill({status:allowSave?200:403,json:allowSave?{success:true,noteId:'42'}:{success:false,error:'Доступ отозван'}});
   }
   if(!u.pathname.startsWith('/api/')&&!u.pathname.startsWith('/profile/'))return route.continue();
   if(u.pathname==='/api/dialog-ticket')return route.fulfill({json:{success:true,summary:item,history:[],categories:[]}});
   if(u.pathname==='/api/dialogs/query')return route.fulfill({json:{success:true,dialogs:[item],pagination:{page:1,page_size:20,total_items:1,total_pages:1},summary:{totalTickets:1},my_dialogs:{new:[],unanswered:[],in_work:[],counts:{}},sla_orchestration:{tickets:{}}}});
   if(u.pathname==='/api/panel-users/profile'){
    const id=u.searchParams.get('userId'),username=u.searchParams.get('username')||'employee';profileReads.push({id,username});
    return route.fulfill({json:{userId:id||'1',username,fullName:id===big?'Новый сотрудник':'Оператор',photo:origin+'/avatar.svg',phones:[],blocked:false,serverTime:new Date().toISOString()}});
   }
   const candidates=[{userId:big,username:'new-employee'},{userId:'3',username:'third'}],base='/api/business-scope/tickets/'+publicId+'/participants';
   if(u.pathname===base+'/management')return route.fulfill({json:{owner,revision:'1',canManage:true,candidates}});
   if(u.pathname===base)return route.fulfill({json:{owner,revision:'1',members:[]}});
   if(u.pathname==='/api/operator-dialogs/'+publicId+'/assignment')return route.fulfill({json:{owner:{...owner,scopeKind:'BUSINESS'},revision:'1',canManage:true,responsible:'operator',candidates}});
   if(u.pathname==='/api/dialog-ticket/notes'){notesReads++;return route.fulfill({json:{success:true,notes:[]}});}
   if(u.pathname==='/api/attachments/knowledge-base/fixture-note.png')return route.fulfill({contentType:'image/png',body:photo});
   if(u.pathname==='/api/attachments/knowledge-base/note-files')return route.fulfill({json:{storedName:'fixture-note.png',originalName:'photo.png'}});
   assert(req.method()==='GET'||['/api/dialogs/triage-preferences','/api/dialogs/workspace-telemetry','/api/operator-dialog-unread'].includes(u.pathname),'Unexpected mutation '+u.pathname);
   return route.fulfill({json:{success:true,items:[],messages:[],dialogs:[],participants:[],operators:[],settings:{},preferences:{},available:false}});
  });
  const page=await context.newPage();page.setDefaultTimeout(15000);page.on('pageerror',e=>errors.push(e.message));
  await page.goto(origin+'/dialogs',{waitUntil:'networkidle'});
  assert.equal(await page.evaluate(()=>window.isSecureContext),false,'Fixture must cover LAN HTTP, not trusted loopback');
  await page.locator('#dialogsTable tbody tr[data-ticket-id="'+raw+'"] .dialog-open-btn').click();
  const client=page.locator('#dialogDetailsModal');await client.waitFor({state:'visible'});
  await page.waitForFunction(()=>document.querySelector('#dialogDetailsSummary')?.textContent.includes('СушиВёсла'));
  for(const [trigger,modal,source]of[['#dialogDetailsParticipantsBtn','#dialogParticipantsModal','#dialogParticipantsSelect'],['#dialogDetailsReassignBtn','#dialogReassignModal','#dialogReassignSelect']]){
   await page.locator(trigger).click();await page.locator(modal).waitFor({state:'visible'});
   await page.locator(modal+' .employee-picker__trigger').click().catch(async error=>{
    console.log({modal,errors,text:await page.locator(modal).innerText(),reads:profileReads,row:await page.locator('#dialogsTable tbody tr').first().evaluate(el=>({...el.dataset}))});
    await page.screenshot({path:path.join(out,'failure.png')});throw error;
   });
   const option=page.locator(modal+' [data-employee-value="'+big+'"]');await option.waitFor();
   await page.waitForFunction(({modal,big})=>Boolean(document.querySelector(modal+' [data-employee-value="'+big+'"] img')?.naturalWidth),{modal,big});
   await page.locator(modal+' input[type=search]').fill('Новый сотрудник');await option.click();
   assert.equal(await page.locator(source).inputValue(),big);
   assert(profileReads.some(r=>r.id===big));assert(!profileReads.some(r=>r.username===big));
   await page.locator(modal+' .modal-header .btn-close').click();await page.locator(modal).waitFor({state:'hidden'});
  }
  await page.locator('#dialogReplyText').fill('Новый ответ клиенту — сохранить');
  await page.locator('#dialogReplyMedia').setInputFiles({name:'client.png',mimeType:'image/png',buffer:Buffer.from('client')});
  await page.locator('#dialogDetailsNotesSection').evaluate(el=>el.open=true);
  const address=page.url();await page.locator('#dialogDetailsCreateNote').click();
  const dialog=page.locator('#dialogNoteEditor');await dialog.waitFor({state:'visible'});
  const form=page.frameLocator('#dialogNoteEditor iframe');await form.locator('[name=title]').fill('Заметка из диалога');
  await form.locator('[name=body]').fill('Сохранить текст и вложение');
  await form.locator('[data-note-add-field]').click();
  await form.locator('[name=customFieldKey]').last().fill('Причина');await form.locator('[name=customFieldValue]').last().fill('Проверка');
  await form.locator('[data-note-photo-input]').setInputFiles({name:'photo.png',mimeType:'image/png',buffer:photo});
  await form.locator('[data-note-photo-state]').filter({hasText:'Добавлено файлов: 1'}).waitFor();
  await form.locator('[data-note-body-preview] img').evaluate(img=>img.decode());
  await page.evaluate(()=>window.dispatchEvent(new MessageEvent('message',{origin:'https://evil.test',source:window,data:{type:'iguana-note-editor-saved',noteId:'999'}})));
  assert(await dialog.isVisible());
  await page.screenshot({path:path.join(out,'editor-'+theme+'-'+width+'.png')});
  await form.locator('[type=submit]').click();await form.locator('[data-note-save-state]').filter({hasText:'Доступ отозван'}).waitFor();
  assert.equal(await form.locator('[name=title]').inputValue(),'Заметка из диалога');assert.equal(page.url(),address);assert(await client.isVisible());
  const before=notesReads;allowSave=true;await form.locator('[type=submit]').click();await dialog.waitFor({state:'hidden'});
  await page.waitForFunction(()=>!document.querySelector('#dialogNoteEditor')?.open);
  assert.equal(page.url(),address);assert(await client.isVisible());assert.equal(await page.locator('#dialogReplyText').inputValue(),'Новый ответ клиенту — сохранить');
  assert.equal(await page.locator('#dialogReplyMedia').evaluate(el=>el.files[0]?.name),'client.png');
  assert(saved.length===2&&saved.every(body=>body.includes('Заметка из диалога')&&body.includes('Причина')&&body.includes('fixture-note.png')));
  assert(notesReads>before);assert.deepEqual(errors,[]);
  await page.screenshot({path:path.join(out,'notes-'+theme+'-'+width+'.png')});results.push({theme,width,height,passed:true,profileReads,saved:2,notesReads});
  await context.close();
 }
 fs.writeFileSync(path.join(out,'report.json'),JSON.stringify({passed:true,results},null,2));console.log('GREEN: '+results.length+' actual-page avatars/editor groups.');
 }finally{await browser.close();await new Promise(resolve=>server.close(resolve));}
}
main().catch(e=>{console.error(e);process.exitCode=1;});
