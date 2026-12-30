/* Genuine incident template and runtimes, isolated API fixtures, loopback assets only. */
'use strict';
const fs=require('node:fs'),path=require('node:path'),http=require('node:http'),assert=require('node:assert/strict');
const root=path.resolve(__dirname,'..'),assets=path.join(root,'spring-panel/src/main/resources/static');
const vendorRoot=path.resolve(process.env.QA_VENDOR_ROOT||assets);
const out=process.env.QA_OUTPUT||path.join(root,'spring-panel/target/incident-pagination-qa');fs.mkdirSync(out,{recursive:true});
let html=fs.readFileSync(path.join(root,'spring-panel/src/main/resources/templates/incidents/index.html'),'utf8').replace(/<script\b[\s\S]*?<\/script>/g,'');
html=html.replace('</head>','<link rel="stylesheet" href="/css/style.css"><link rel="stylesheet" href="/css/app.css"><link rel="stylesheet" href="/vendor/bootstrap-icons/1.10.5/bootstrap-icons.css"></head>');
const server=http.createServer((req,res)=>{const u=new URL(req.url,'http://fixture');if(u.pathname==='/incidents'){res.setHeader('content-type','text/html;charset=utf-8');return res.end(html);}
 const base=u.pathname.startsWith('/vendor/')?vendorRoot:assets,f=path.resolve(base,'.'+u.pathname);if(!f.startsWith(base+path.sep)||!fs.existsSync(f)){res.writeHead(404);return res.end('{}');}
 res.setHeader('content-type',({'.js':'text/javascript','.css':'text/css','.woff2':'font/woff2'})[path.extname(f)]||'application/octet-stream');res.end(fs.readFileSync(f));});
async function main(){await new Promise(r=>server.listen(0,'127.0.0.1',r));const origin='http://127.0.0.1:'+server.address().port;
 const {chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright');const browser=await chromium.launch({headless:true,executablePath:process.env.PLAYWRIGHT_BROWSER_EXECUTABLE}),report=[];
 try{for(const theme of ['light','dark'])for(const width of [320,1440,3440]){
  const context=await browser.newContext({viewport:{width,height:1000},colorScheme:theme,reducedMotion:'reduce'}),page=await context.newPage();page.setDefaultTimeout(20000);
  const errors=[],calls=[],missing=[];let fail=false,held=null,release=null;
  const item=id=>({id,incident_key:'INC-'+id,title:id===1?'first':id===2?'second':'Incident '+id,description:'Описание '+id,status:'open',severity:'high',severity_mode:'manual',updated_at:'2026-01-01T00:00:00Z',events:[],routes:[],relations:[],watchers:[]});
  await context.route('**/*',async route=>{const u=new URL(route.request().url());if(u.origin!==origin)return route.abort();if(!u.pathname.startsWith('/api/'))return route.continue();
   assert.equal(route.request().method(),'GET','Fixture must never mutate application data');calls.push(u.pathname+u.search);
   if(u.pathname==='/api/incidents'){
    assert.equal(u.searchParams.get('page_size'),'20');const requested=Number(u.searchParams.get('page'));assert(requested>=1);
    if(fail){fail=false;return route.fulfill({status:500,json:{error:'Тестовый сбой'}});}
    const query=u.searchParams.get('query');if(query==='first'){held=true;await new Promise(resolve=>{release=resolve;});}
    const all=Array.from({length:83},(_,i)=>item(83-i)).filter(i=>!query||i.title===query),pages=Math.max(1,Math.ceil(all.length/20)),current=Math.min(requested,pages);
    return route.fulfill({json:{success:true,items:all.slice((current-1)*20,current*20),total:all.length,pagination:{page:current,page_size:20,total_pages:pages}}});
   }
   if(/^\/api\/incidents\/\d+$/.test(u.pathname))return route.fulfill({json:{success:true,incident:item(Number(u.pathname.split('/').at(-1)))}});
   return route.fulfill({json:{success:true,items:[],tasks:[],generated_at:'2026-01-01T00:00:00Z'}});
  });
  page.on('pageerror',e=>errors.push(e.message));page.on('dialog',async d=>{errors.push('Native '+d.type());await d.dismiss();});
  page.on('response',response=>{if(response.status()===404&&/\.(css|js|woff2?)(\?|$)/.test(response.url()))missing.push(response.url());});
  const rows=page.locator('#incidentWorkbenchList [data-incident-id]'),info=page.locator('#incidentWorkbenchPageInfo');
  const ready=()=>page.waitForFunction(()=>document.querySelector('#incidentWorkbenchList').getAttribute('aria-busy')==='false');
  const run=async suffix=>{await page.goto(origin+'/incidents'+suffix,{waitUntil:'networkidle'});await page.evaluate(theme=>{document.documentElement.dataset.theme=theme;document.documentElement.dataset.bsTheme=theme;},theme);
   for(const name of ['incident-workbench-ui.js','incident-descriptions.js','incidents-workbench.js'])await page.addScriptTag({url:origin+'/js/'+name});await ready();await page.locator('#incidentDetailTitle').waitFor();};
  await run('');assert.equal(await rows.count(),20);assert.equal(await info.innerText(),'1 / 5');assert(await page.locator('#incidentWorkbenchPreviousPage').isDisabled());
  // Compare offsets within cards as well as a shared row: the priority hint wraps on narrow screens.
  const layout=await page.evaluate(()=>{
   const field=id=>{const el=document.getElementById(id),card=el.closest('.incident-kpi-card'),label=document.querySelector(`label[for="${id}"]`),box=el.getBoundingClientRect(),outer=card.getBoundingClientRect();return {top:box.top-outer.top,labelTop:label.getBoundingClientRect().top-outer.top,overflow:box.right>outer.right||box.left<outer.left,labelled:el.labels[0]===label};};
   const cards=[...document.querySelectorAll('#incidentWorkbenchDetail section.card')].map(card=>{const style=getComputedStyle(card),header=card.querySelector(':scope > .card-header');return {border:style.borderTopWidth,color:style.borderTopColor,surface:style.backgroundColor,header:header?getComputedStyle(header).backgroundColor:null};});
   return {status:field('incidentQuickStatus'),priority:field('incidentQuickSeverity'),cards};
  });
  fs.writeFileSync(path.join(out,`${theme}-${width}-layout.json`),JSON.stringify(layout,null,2));
  assert(Math.abs(layout.status.top-layout.priority.top)<=1,'Status and priority controls must align within their cards');
  assert(Math.abs(layout.status.labelTop-layout.priority.labelTop)<=1,'Status and priority labels must align');
  assert(layout.status.labelled&&layout.priority.labelled,'Quick controls keep their visible labels');
  assert(!layout.status.overflow&&!layout.priority.overflow,'Quick controls fit narrow cards');
  assert(layout.cards.length>=3&&layout.cards.every(c=>c.border==='1px'&&c.color!==c.surface),'Sections have visible boundaries');
  assert(layout.cards.filter(c=>c.header).every(c=>c.header!==c.surface&&c.header!=='rgba(0, 0, 0, 0)'),'Section headers have a distinct surface');
  await page.locator('#incidentQuickSeverity').focus();assert(await page.locator('#incidentQuickSeverity').evaluate(e=>e===document.activeElement));
  await page.locator('#incidentWorkbenchSaveIncident').focus();assert(await page.locator('#incidentWorkbenchSaveIncident').evaluate(e=>e===document.activeElement));
  await page.screenshot({path:path.join(out,`${theme}-${width}-card.png`),fullPage:true});
  assert(!calls.includes('/api/analytics/integration-transport'),'Hidden transport does not load on entry');
  await page.locator('#incidentDetailTitle').fill('Несохранённый черновик');const initialDetails=calls.filter(u=>/^\/api\/incidents\/\d+$/.test(u)).length,initialOps=calls.filter(u=>u==='/api/incidents/ops-summary').length;
  fail=true;await page.locator('#incidentWorkbenchNextPage').click();await ready();assert.equal(await info.innerText(),'1 / 5');assert(await page.locator('#incidentWorkbenchNextPage').isEnabled());
  for(let current=2;current<=5;current++){await page.locator('#incidentWorkbenchNextPage').click();await ready();assert.equal(await info.innerText(),current+' / 5');}
  assert.equal(await rows.count(),3);assert(await page.locator('#incidentWorkbenchNextPage').isDisabled());assert.equal(await page.locator('#incidentDetailTitle').inputValue(),'Несохранённый черновик');
  assert.equal(calls.filter(u=>/^\/api\/incidents\/\d+$/.test(u)).length,initialDetails);assert.equal(calls.filter(u=>u==='/api/incidents/ops-summary').length,initialOps);
  await page.locator('#incidentFilters').evaluate(e=>e.classList.add('show'));await page.locator('#incidentWorkbenchQuery').fill('first');await page.locator('#incidentWorkbenchApplyFilters').click();
  await page.waitForFunction(()=>document.querySelector('#incidentWorkbenchList').getAttribute('aria-busy')==='true');while(!held)await new Promise(r=>setTimeout(r,5));
  await page.locator('#incidentWorkbenchQuery').fill('second');await page.locator('#incidentWorkbenchApplyFilters').click();await ready();release();await page.waitForTimeout(100);
  assert.equal(await info.innerText(),'1 / 1');assert.equal(await rows.count(),1);assert.equal(await rows.first().getAttribute('data-incident-id'),'2');assert.equal(await page.locator('#incidentDetailTitle').inputValue(),'Несохранённый черновик');
  await page.screenshot({path:path.join(out,`${theme}-${width}.png`),fullPage:true});
  const bounds=await page.locator('[aria-label="Страницы инцидентов"]').boundingBox();assert(bounds.width<=width,'Paging controls reflow');
  const transportResponse=page.waitForResponse(r=>r.url().endsWith('/api/analytics/integration-transport'));await page.evaluate(()=>document.querySelector('#incidentWorkbenchTransportTab').dispatchEvent(new Event('shown.bs.tab')));await transportResponse;
  assert(calls.includes('/api/analytics/integration-transport'));
  await run('?incidentId=1');await page.waitForFunction(()=>document.querySelector('#incidentDetailTitle').value==='first');assert.equal(await rows.count(),20,'Deep link can open a card outside the current page');
  assert.deepEqual(errors,[]);assert.deepEqual(missing,[]);report.push({theme,width,passed:true,requests:calls.length});await context.close();
 }}finally{await browser.close();await new Promise(r=>server.close(r));}
 fs.writeFileSync(path.join(out,'result.json'),JSON.stringify(report,null,2));console.log('Incident paging browser scenarios: GREEN '+report.length);
}
main().catch(e=>{console.error(e);process.exitCode=1;});
