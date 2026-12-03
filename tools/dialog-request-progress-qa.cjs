/* Actual MVC HTML + production scripts; API mutations are isolated fixtures only. */
'use strict';
const fs=require('node:fs'),path=require('node:path'),http=require('node:http'),assert=require('node:assert/strict');
const root=path.resolve(__dirname,'..'),assets=path.join(root,'spring-panel/src/main/resources/static');
const out=path.join(root,'spring-panel/target/dialog-progress-339-qa');
const capture=path.join(root,'spring-panel/target/dialog-context-335-qa/dialogs.html');
const raw='3350bdc8-8a87-3b53-8047-bdc3eb89954a',publicId='a'.repeat(32),member='9007199254740995';
const owner={userId:'1234',ticketId:raw,ticketPublicId:publicId,businessId:'11'};
const item={ticketId:raw,ticketPublicId:publicId,businessId:11,scopeKind:'BUSINESS',requestNumber:'20261203-001',userId:1234,
 clientName:'Клиент',username:'client',city:'Москва',locationName:'Адлер',business:'СушиВёсла',channelId:2,channelName:'MAX',
 status:'open',statusKey:'in_work',statusLabel:'в работе',createdAt:'2026-12-03T08:00:00Z',createdDate:'2026-12-03',createdTime:'11:00',
 rawResponsible:'other',responsible:'Другой сотрудник',problem:'Проблема',categories:''};
async function main(){
 assert(fs.existsSync(capture),'Run MVC capture first');fs.mkdirSync(out,{recursive:true});
 const server=http.createServer((req,res)=>{
  const u=new URL(req.url,'http://fixture'),file=u.pathname==='/dialogs'?capture:path.resolve(assets,u.pathname.slice(1));
  if((file!==capture&&!file.startsWith(assets+path.sep))||!fs.existsSync(file)||!fs.statSync(file).isFile()){res.writeHead(404);return res.end('{}');}
  res.setHeader('Content-Type',({'.html':'text/html; charset=utf-8','.css':'text/css','.js':'application/javascript','.woff2':'font/woff2'})[path.extname(file)]||'application/octet-stream');
  fs.createReadStream(file).pipe(res);
 });
 await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));const origin='http://127.0.0.1:'+server.address().port;
 const {chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright');
 const browser=await chromium.launch({headless:true,...(process.env.CHROMIUM_PATH?{executablePath:process.env.CHROMIUM_PATH}:{})}),results=[];
 try{
  for(const [theme,width,height]of[['light',1280,720],['dark',1280,720],['light',390,640],['dark',390,640]]){
   const context=await browser.newContext({viewport:{width,height},colorScheme:theme});
   await context.addInitScript(theme=>{try{localStorage.setItem('iguana:theme',theme);}catch{}},theme);
   const errors=[],pending=[],writes=[];const base='/api/business-scope/tickets/'+publicId+'/participants';
   await context.route('**/*',async route=>{
    const req=route.request(),u=new URL(req.url());if(u.origin!==origin)return route.abort();
    if(!u.pathname.startsWith('/api/')&&!u.pathname.startsWith('/profile/'))return route.continue();
    if(req.method()==='POST'&&(u.pathname.endsWith('/take')||u.pathname===base)){
     const body=req.postDataJSON();writes.push({path:u.pathname,body});pending.push(route);return;
    }
    if(u.pathname==='/api/dialog-ticket')return route.fulfill({json:{success:true,summary:item,history:[],categories:[]}});
    if(u.pathname==='/api/dialogs/query')return route.fulfill({json:{success:true,dialogs:[item],pagination:{page:1,page_size:20,total_items:1,total_pages:1},summary:{totalTickets:1},my_dialogs:{new:[],unanswered:[],in_work:[],counts:{}},sla_orchestration:{tickets:{}}}});
    const candidates=[{userId:member,username:'candidate'}];
    if(u.pathname===base+'/management')return route.fulfill({json:{owner,revision:'1',canManage:true,candidates}});
    if(u.pathname===base)return route.fulfill({json:{owner,revision:'1',members:[]}});
    if(u.pathname.endsWith('/assignment'))return route.fulfill({json:{owner:{...owner,scopeKind:'BUSINESS'},revision:'1',canManage:true,responsible:'other',candidates}});
    if(u.pathname==='/api/panel-users/profile')return route.fulfill({json:{userId:u.searchParams.get('userId')||'1',username:u.searchParams.get('username')||'operator',fullName:'Сотрудник',phones:[],blocked:false,serverTime:new Date().toISOString()}});
    assert(req.method()==='GET'||['/api/dialogs/triage-preferences','/api/dialogs/workspace-telemetry','/api/operator-dialog-unread'].includes(u.pathname),'Unexpected mutation '+u.pathname);
    return route.fulfill({json:{success:true,items:[],messages:[],dialogs:[],participants:[],operators:[],settings:{},preferences:{},available:false}});
   });
   const page=await context.newPage();page.setDefaultTimeout(20000);page.on('pageerror',error=>errors.push(error.message));
   await page.goto(origin+'/dialogs',{waitUntil:'networkidle'});
   await page.locator('#dialogsTable tbody tr[data-ticket-id="'+raw+'"] .dialog-open-btn').click();
   await page.locator('#dialogDetailsModal').waitFor({state:'visible'});
   await page.waitForFunction(()=>document.querySelector('#dialogDetailsSummary')?.textContent.includes('СушиВёсла'));
   await page.locator('#dialogReplyText').fill('Сохранить черновик');
   const take=page.locator('#dialogDetailsTakeBtn');await take.click();
   await take.locator('.spinner-border').waitFor();assert.equal(await take.getAttribute('aria-busy'),'true');assert(await take.isDisabled());
   for(let n=0;pending.length<1&&n<500;n++)await new Promise(resolve=>setTimeout(resolve,20));
   assert.equal(pending.length,1);
   await page.screenshot({path:path.join(out,'take-'+theme+'-'+width+'.png')});
   await take.evaluate(button=>button.click());assert.equal(writes.length,1);
   assert.equal(writes[0].body.ticketId,raw);
   await pending.shift().fulfill({json:{success:true,responsible:'operator'}});
   await page.waitForFunction(()=>!document.querySelector('#dialogDetailsTakeBtn')?.hasAttribute('aria-busy'));
   await page.locator('#dialogDetailsParticipantsBtn').click();
   const modal=page.locator('#dialogParticipantsModal');await modal.waitFor({state:'visible'});
   await modal.locator('.employee-picker__trigger').click();await modal.locator('[data-employee-value="'+member+'"]').click();
   const add=page.locator('#dialogParticipantsAddBtn');await add.click();await add.locator('.spinner-border').waitFor();
   assert.equal(await add.getAttribute('aria-busy'),'true');assert(await add.isDisabled());
   for(let n=0;pending.length<1&&n<500;n++)await new Promise(resolve=>setTimeout(resolve,20));
   assert.equal(pending.length,1);
   await page.screenshot({path:path.join(out,'add-'+theme+'-'+width+'.png')});
   assert.equal(writes.length,2);assert.equal(writes[1].body.memberId,member);
   await pending.shift().fulfill({status:504,json:{error:'fixture gateway timeout'}});
   await page.waitForFunction(()=>!document.querySelector('#dialogParticipantsAddBtn')?.hasAttribute('aria-busy'));
   assert.equal(writes.length,2,'Ambiguous mutations are never retried automatically');
   assert.equal(await page.locator('#dialogReplyText').inputValue(),'Сохранить черновик');
   assert.deepEqual(errors,[]);results.push({theme,width,height,passed:true,writes:2,duplicateRequests:0});
   await context.close();
  }
  fs.writeFileSync(path.join(out,'report.json'),JSON.stringify({passed:true,results},null,2));
  console.log('GREEN: four actual-page progress groups; pending/success/504/no-retry/draft');
 }finally{await browser.close();await new Promise(resolve=>server.close(resolve));}
}
main().catch(error=>{console.error(error);process.exit(1);});
