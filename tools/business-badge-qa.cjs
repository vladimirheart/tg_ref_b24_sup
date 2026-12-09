/* Actual dialog HTML/production scripts; initial/fetched names intentionally differ from saved settings. */
'use strict';
const fs=require('node:fs'),path=require('node:path'),http=require('node:http'),cp=require('node:child_process'),assert=require('node:assert/strict');
const root=path.resolve(__dirname,'..'),assets=path.join(root,'spring-panel/src/main/resources/static'),out=path.join(root,'spring-panel/target/business-badge-qa');fs.mkdirSync(out,{recursive:true});
const baseline=process.env.QA_BASELINE_REF;
const css='#faf2dc',ink='#fc9494',expected=['rgb(250, 242, 220)','rgb(252, 148, 148)'];
const styles={'БлинБери':{background_color:css,text_color:ink,icon:'data:image/svg+xml;base64,PHN2ZyB4bWxucz0iaHR0cDovL3d3dy53My5vcmcvMjAwMC9zdmciLz4='}};
let html=fs.readFileSync(path.join(root,'spring-panel/target/ui-338-qa/dialogs.html'),'utf8').replace(/const RAW_BUSINESS_CELL_STYLES = [^;]*;/,'const RAW_BUSINESS_CELL_STYLES = '+JSON.stringify(styles)+';').replaceAll('data-business="Поддержка"','data-business="Блинбери"').replaceAll('>Поддержка</span>','>Блинбери</span>');
const changed=new Set(['js/business-badge-runtime.js','js/dialogs.js','js/dialogs-details-runtime.js']);
const server=http.createServer((req,res)=>{
 const u=new URL(req.url,'http://fixture');if(u.pathname==='/dialogs'){res.setHeader('content-type','text/html;charset=utf-8');return res.end(html);}
 const name=u.pathname.slice(1),file=path.resolve(assets,name);if(!file.startsWith(assets+path.sep)||!fs.existsSync(file)){res.writeHead(404);return res.end('{}');}
 res.setHeader('content-type',({'.js':'text/javascript','.css':'text/css','.woff2':'font/woff2'})[path.extname(file)]||'application/octet-stream');
 const bytes=baseline&&changed.has(name)?cp.execFileSync('git',['show',baseline+':spring-panel/src/main/resources/static/'+name],{cwd:root,maxBuffer:2e6}):fs.readFileSync(file);res.end(bytes);
});
async function main(){
 await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));const origin='http://127.0.0.1:'+server.address().port;
 const {chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright'),report=[];
 try{for(const engine of (baseline?['chromium']:['edge','chromium'])){
  const browser=await chromium.launch({headless:true,executablePath:engine==='edge'?'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe':process.env.CHROMIUM_PATH});
  try{for(const theme of (baseline?['light']:['light','dark']))for(const width of (baseline?[1440]:[1440,320])){
   console.log(`Checking ${engine} ${theme} ${width}`);
   const context=await browser.newContext({viewport:{width,height:900},reducedMotion:'reduce'}),page=await context.newPage(),errors=[];let releaseQuery;
   const pendingQuery=new Promise(resolve=>{releaseQuery=resolve;});page.on('pageerror',e=>errors.push(e.message));
   const item={ticketId:'fixture-dialog',requestNumber:'20261209-001',userId:1234,clientName:'Клиент',business:'Блинбери',channelId:3,channelName:'Telegram',status:'open',statusKey:'waiting_operator',statusLabel:'Ожидает оператора',problem:'Проверка',scopeKind:'BUSINESS',businessId:2};
   await context.route('**/*',async route=>{
    const req=route.request(),u=new URL(req.url());if(u.origin!==origin)return route.abort();
    if(u.pathname==='/api/dialogs/query'){await pendingQuery;return route.fulfill({json:{success:true,dialogs:[item],pagination:{page:1,page_size:20,total_items:1,total_pages:1},my_dialogs:{new:[],in_work:[],unanswered:[],counts:{}},summary:{totalTickets:1},sla_orchestration:{tickets:{}}}});}
    if(u.pathname==='/api/dialog-ticket')return route.fulfill({json:{success:true,summary:{...item,business:'БлинБери'},history:[],categories:[]}});
    if(u.pathname.startsWith('/api/'))return route.fulfill({json:{success:true,items:[],participants:[],operators:[],data:{},preferences:{}}});return route.continue();
   });
   const colors=locator=>locator.evaluate(e=>[getComputedStyle(e).backgroundColor,getComputedStyle(e.querySelector('.dialog-business-text')).color]);
   try{
    await page.goto(origin+'/dialogs',{waitUntil:'domcontentloaded'});await page.waitForFunction(()=>typeof window.openDialogDetailsByTicketId==='function');
    await page.evaluate(t=>{ThemeRuntime.setPalette('neo');ThemeRuntime.setTheme(t);},theme);
    if(!baseline)await page.waitForFunction(expected=>getComputedStyle(document.querySelector('#dialogsTable .dialog-business-pill')).backgroundColor===expected,expected[0]);
    const initial=await colors(page.locator('#dialogsTable .dialog-business-pill').first());
    releaseQuery();const pill=page.locator('tr[data-ticket-id="fixture-dialog"] .dialog-business-pill');await pill.waitFor();
    const fetched=await colors(pill);await pill.hover();const hovered=await colors(pill);
    await page.screenshot({path:path.join(out,`${engine}-${theme}-${width}-list.png`)});
    await page.locator('tr[data-ticket-id="fixture-dialog"] [data-column-key=client]').dblclick();const header=page.locator('#dialogDetailsBusiness');await header.waitFor();
    await page.waitForFunction(()=>document.querySelector('#dialogDetailsBusiness')?.textContent==='БлинБери');
    await page.waitForFunction(expected=>getComputedStyle(document.querySelector('#dialogDetailsBusiness')).backgroundColor===expected,expected[0]);
    const card=await colors(header);
    report.push({engine,theme,width,initial,fetched,hovered,card,errors});fs.writeFileSync(path.join(out,baseline?'baseline-red.json':'report.json'),JSON.stringify(report,null,2));
    assert.deepEqual(card,expected,'Header matches the saved spelling');
    assert.deepEqual(initial,expected,'Initial list must match Блинбери to the saved БлинБери style');assert.deepEqual(fetched,expected,'Fetched list uses the same style');assert.deepEqual(hovered,expected);
    assert.equal(await pill.locator('img').count(),1);assert.equal(await header.locator('img').count(),1);assert.deepEqual(errors,[]);
    await page.screenshot({path:path.join(out,`${engine}-${theme}-${width}-card.png`)});
   }catch(error){releaseQuery();await page.screenshot({path:path.join(out,`failure-${engine}-${theme}-${width}.png`)});throw error;}finally{await context.close();}
  }}finally{await browser.close();}
 }}finally{server.close();}
 assert.equal(report.length,8);console.log('Business badge regression: GREEN,8cases');
}
main().catch(e=>{console.error(e);process.exitCode=1;});
