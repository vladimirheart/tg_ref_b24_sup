/* Real MVC captures + production assets; API responses stay inside the fixture server. */
'use strict';
const fs=require('node:fs'),path=require('node:path'),http=require('node:http'),assert=require('node:assert/strict');
const {chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright');
const root=path.resolve(__dirname,'..'),target=path.join(root,'spring-panel/target'),assets=path.join(root,'spring-panel/src/main/resources/static');
const queries=[],results=[],sockets=new Set();
const escape=value=>String(value).replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;');
const generic={success:true,authenticated:true,items:[],data:[],count:0,unreadCount:0,settings:{},permissions:{},stats:{},summary:{},available:false,policies:[],incidents:[]};
const server=http.createServer(async(req,res)=>{
 try{
  const url=new URL(req.url,'http://fixture');res.setHeader('Cache-Control','no-store');
  const json=data=>{res.setHeader('Content-Type','application/json; charset=utf-8');res.end(JSON.stringify(data));};
  if(url.pathname==='/api/events/stream'){res.writeHead(200,{'Content-Type':'text/event-stream'});res.write('event: connected\ndata: {}\n\n');return;}
  if(url.pathname==='/error/403'){res.setHeader('Content-Type','text/html; charset=utf-8');res.end('<!doctype html><h1>Доступ закрыт</h1>');return;}
  if(url.pathname==='/clients'){
   if(url.searchParams.get('q')==='denied'){res.writeHead(302,{Location:'/error/403'});res.end();return;}
   if(url.searchParams.get('q')==='failure'){res.writeHead(500);res.end('fixture failure');return;}
   queries.push(url.search);if(url.searchParams.get('q')==='slow')await new Promise(resolve=>setTimeout(resolve,700));
   let html=fs.readFileSync(path.join(target,'audit-377-rendered-clients.html'),'utf8');
   html=html.replace(/(<div id="clientsDirectory"[^>]*>)/,'$1<span id="fixtureSelection" class="visually-hidden">'+escape(url.search)+'</span>');
   res.setHeader('Content-Type','text/html; charset=utf-8');res.end(html);return;
  }
  if(url.pathname==='/client/55'){res.setHeader('Content-Type','text/html; charset=utf-8');res.end(fs.readFileSync(path.join(target,'298-rendered-profile.html')));return;}
  if(url.pathname==='/api/clients/55/analytics'){
   const filtered=url.searchParams.get('from')==='2026-12-02';
   return json({total:filtered?41:3,resolved:filtered?40:1,closed:1,active:filtered?0:1,averageMinutes:60,
    categories:[{label:'billing',count:filtered?41:3}],locations:[{label:'Адлер — Голубые дали',count:filtered?41:3}]});
  }
  if(url.pathname.startsWith('/api/'))return json(generic);
  const file=path.resolve(assets,'.'+decodeURIComponent(url.pathname));
  if(file.startsWith(assets+path.sep)&&fs.existsSync(file)&&fs.statSync(file).isFile()){
   const types={'.js':'text/javascript; charset=utf-8','.css':'text/css; charset=utf-8','.svg':'image/svg+xml','.woff2':'font/woff2'};
   res.setHeader('Content-Type',types[path.extname(file)]||'application/octet-stream');res.end(fs.readFileSync(file));return;
  }
  if(url.pathname.startsWith('/avatar')){res.setHeader('Content-Type','image/svg+xml');res.end('<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40"/>');return;}
  res.writeHead(404);res.end();
 }catch(error){res.writeHead(500);res.end(error.message);}
});
server.on('connection',socket=>{sockets.add(socket);socket.on('close',()=>sockets.delete(socket));});
(async()=>{
 for(const name of ['audit-377-rendered-clients.html','298-rendered-profile.html'])assert.ok(fs.existsSync(path.join(target,name)),name);
 await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));const base='http://127.0.0.1:'+server.address().port;
 try{
  for(const [browserName,executablePath] of [['chromium',process.env.CHROMIUM_PATH],['edge',process.env.EDGE_PATH]]){
   if(process.env.QA_BROWSER&&browserName!==process.env.QA_BROWSER)continue;
   const browser=await chromium.launch({headless:true,executablePath});
   try{for(const theme of ['light','dark'])for(const width of [320,1440,3440]){
    const context=await browser.newContext({viewport:{width,height:1000}});
    await context.addInitScript(theme=>{localStorage.setItem('iguana:theme',theme);localStorage.setItem('iguana:theme-palette','north');localStorage.setItem('sidebarPinned','0');},theme);
    const page=await context.newPage(),errors=[];page.on('pageerror',error=>errors.push(error.message));page.on('dialog',dialog=>{errors.push('Native dialog: '+dialog.type());void dialog.dismiss();});
    await page.goto(base+'/clients');await page.locator('#clientsSearchToggle').click();
    await page.locator('#searchClients').fill('slow');await page.waitForFunction(()=>document.querySelector('#clientsDirectory').getAttribute('aria-busy')==='true');
    await page.locator('#searchClients').fill('latest');await page.waitForFunction(()=>document.querySelector('#fixtureSelection')?.textContent.includes('q=latest'));
    await page.waitForFunction(()=>!document.querySelector('#clientsDirectory').hasAttribute('aria-busy'));
    assert.ok(new URL(page.url()).searchParams.get('q')==='latest');
    await page.locator('#clientsTable th[data-sort-index="4"]').click();await page.waitForFunction(()=>document.querySelector('#fixtureSelection')?.textContent.includes('sort=tickets'));
    assert.equal(await page.locator('#clientsTable tbody tr[data-search]').count(),20);
    await page.locator('#searchClients').fill('failure');await page.locator('#clientDirectoryError').waitFor({state:'visible'});
    assert.equal(await page.locator('#clientsTable tbody tr[data-search]').count(),20);
    await page.locator('#searchClients').fill('latest');await page.waitForFunction(()=>!document.querySelector('#clientsDirectory').hasAttribute('aria-busy')&&document.querySelector('#clientDirectoryError').classList.contains('d-none'));
    await page.locator('#searchClients').fill('denied');await page.waitForURL('**/error/403');

    assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+2),true);
    await page.goto(base+'/client/55');await page.locator('[data-bs-target="#clientAnalyticsCollapse"]').click();
    const metric=label=>page.locator('[data-client-analytics-metrics] article').filter({has:page.locator('span',{hasText:new RegExp('^'+label+'$')})}).locator('strong');
    await metric('Обращений').waitFor();assert.equal(await metric('Обращений').innerText(),'3');assert.equal(await metric('Закрыто').innerText(),'1');assert.equal(await metric('В работе').innerText(),'1');
    await page.locator('#clientAnalyticsFrom').fill('2026-12-02');await page.locator('#clientAnalyticsTo').fill('2026-12-02');
    await page.waitForFunction(()=>document.querySelector('[data-client-analytics-summary]').textContent.includes('41 обращений'));
    assert.equal(await metric('Обращений').innerText(),'41');assert.equal(await metric('Решено').innerText(),'40');assert.equal(await metric('В работе').innerText(),'0');
    await page.locator('#clientAnalyticsFrom').fill('2026-12-03');
    await page.waitForFunction(()=>document.querySelector('[data-client-analytics-summary]').textContent.includes('корректный период'));
    assert.equal(await page.locator('[data-client-analytics]').getAttribute('aria-busy'),null);
    assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+2),true);assert.deepEqual(errors,[]);
    results.push({browser:browserName,theme,width,directory:true,profile:true});await context.close();
   }}finally{await browser.close();}
  }
 }finally{for(const socket of sockets)socket.destroy();await new Promise(resolve=>server.close(resolve));}
 fs.writeFileSync(path.join(target,'audit-377-browser.json'),JSON.stringify({results},null,2)+'\n');console.log(JSON.stringify({cases:results.length,results}));
})().catch(error=>{console.error(error);process.exitCode=1;for(const socket of sockets)socket.destroy();server.close();});
