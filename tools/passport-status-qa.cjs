/* Real list/detail templates and runtimes; synthetic rows, loopback assets, no API access. */
'use strict';
const fs=require('node:fs'),path=require('node:path'),http=require('node:http'),assert=require('node:assert/strict');
const root=path.resolve(__dirname,'..'),resources=path.join(root,'spring-panel/src/main/resources'),assets=path.join(resources,'static');
const out=process.env.QA_OUTPUT||path.join(root,'spring-panel/target/passport-status-qa');fs.mkdirSync(out,{recursive:true});
const sources=Object.fromEntries(['list','detail'].map(name=>[name,fs.readFileSync(path.join(resources,`templates/passports/${name}.html`),'utf8')]));
const states=[['Active','ok'],['Приостановлен','warn'],['Удален','danger'],['Неизвестный статус','neutral'],['','neutral'],['<img src=x onerror=alert(1)>','neutral']];
const scripts=screen=>[...sources[screen].matchAll(/<script\b[^>]*(?:src|th:src)="([^"]+)"[^>]*>/g)].map(m=>m[1]);
const markup=screen=>sources[screen].replace(/<script\b[\s\S]*?<\/script>/g,'').replace(/th:href="@\{([^}]+)\}"/g,(_,p)=>`href="${p.replace(/\(.*$/,'')}"`)
 .replace('</head>','<link rel="stylesheet" href="/vendor/bootstrap-icons/1.10.5/bootstrap-icons.css"></head>');
const server=http.createServer((req,res)=>{const u=new URL(req.url,'http://fixture');if(sources[u.pathname.slice(1)]){res.setHeader('content-type','text/html;charset=utf-8');return res.end(markup(u.pathname.slice(1)));}
 const f=path.resolve(assets,'.'+u.pathname);if(!f.startsWith(assets+path.sep)||!fs.existsSync(f)||!fs.statSync(f).isFile()){res.writeHead(404);return res.end();}res.setHeader('content-type',({'.js':'text/javascript','.css':'text/css','.woff2':'font/woff2'})[path.extname(f)]||'application/octet-stream');res.end(fs.readFileSync(f));});
async function main(){await new Promise(r=>server.listen(0,'127.0.0.1',r));const origin='http://127.0.0.1:'+server.address().port;
 const {chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright'),browser=await chromium.launch({headless:true,executablePath:process.env.PLAYWRIGHT_BROWSER_EXECUTABLE}),report=[];
 try{for(const theme of ['light','dark'])for(const width of [320,1440,3440]){
  const context=await browser.newContext({viewport:{width,height:900},colorScheme:theme,reducedMotion:'reduce'}),pages={},errors=[],missing=[];
  await context.route('**/*',route=>{const u=new URL(route.request().url());assert.equal(u.origin,origin);assert(!u.pathname.startsWith('/api/'),'No live or fixture API needed');return route.continue();});
  for(const screen of ['list','detail']){
   const page=await context.newPage();pages[screen]=page;page.on('pageerror',e=>errors.push(e.message));page.on('dialog',async d=>{errors.push('Native dialog');await d.dismiss();});page.on('response',r=>{if(r.status()===404)missing.push(r.url());});
   await page.goto(origin+'/'+screen,{waitUntil:'networkidle'});
   for(const name of ['ui-preferences','theme','ui-config'])await page.addScriptTag({url:origin+'/js/'+name+'.js'});
   await page.evaluate(t=>{ThemeRuntime.setPalette('neo');ThemeRuntime.setTheme(t);},theme);
   if(screen==='list'){
    await page.evaluate(states=>{const body=document.getElementById('passportsTableBody'),template=body.querySelector('[data-passport-row]').cloneNode(true);body.replaceChildren();states.forEach(([status,tone],i)=>{const row=template.cloneNode(true);row.id='sample-'+i;Object.assign(row.dataset,{department:'Объект '+i,city:'Город',business:'Бизнес',status,deleted:String(tone==='danger'),appealsCount:'0'});row.classList.toggle('passport-row--deleted',tone==='danger');row.querySelector('.passport-status-badge').textContent=status||'—';row.querySelector('.passport-department-name').textContent='Объект '+i;body.append(row);});},states);
    for(const src of scripts(screen).filter(p=>p.startsWith('/js/passport-status-')||p.startsWith('/vendor/bootstrap/')))await page.addScriptTag({url:origin+src});
    for(const m of sources.list.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script>/g))if(!/src=/.test(m[1]))await page.addScriptTag({content:m[2]});
   }else{
    for(const src of scripts(screen).filter(p=>/^\/js\/(equipment-media-runtime|passport-status-presentation|passport-detail-core-runtime|passport-detail-header-runtime)\.js/.test(p)))await page.addScriptTag({url:origin+src});
    await page.evaluate(()=>{window.fixturePassport={status:'Active',department:'Объект',photos:[]};window.fixtureCore=PassportDetailCoreRuntime.mount({equipmentCatalog:[]});window.fixtureHeader=PassportDetailHeaderRuntime.mount({coreRuntime:fixtureCore,getPassport:()=>fixturePassport,getPassportId:()=>1});fixtureHeader.renderHeader();document.getElementById('passportWorkspaceLoading').classList.add('d-none');document.getElementById('passportWorkspace').classList.remove('d-none');});
   }
  }
  const style=el=>{const s=getComputedStyle(el);return Object.fromEntries(['backgroundColor','color','borderTopColor','borderRadius','fontSize','fontWeight','lineHeight','paddingTop','paddingRight','minHeight'].map(p=>[p,s[p]]));};
  const comparisons=[];
  for(let i=0;i<states.length;i++){
   const [status,tone]=states[i];await pages.detail.evaluate(status=>{fixturePassport.status=status;fixtureHeader.renderHeader();},status);
   for(const p of Object.values(pages))await p.evaluate(async()=>{await document.fonts.ready;await Promise.all(document.getAnimations().filter(a=>a.effect.getTiming().iterations!==Infinity).map(a=>a.finished.catch(()=>{})));});
   const list=pages.list.locator(`#sample-${i} .passport-status-badge`),detail=pages.detail.locator('#passportWorkspaceStatus');
   assert(await detail.isVisible(),'Compare a visible workspace badge');
   if(tone!=='danger'){assert(await list.isVisible());assert(Math.abs((await list.boundingBox()).height-(await detail.boundingBox()).height)<1,'Visible badge heights match');}
   const a=await list.evaluate(style),b=await detail.evaluate(style);comparisons.push({status,tone,list:a,detail:b});
   if(i===0){await pages.list.screenshot({path:path.join(out,`list-${theme}-${width}.png`)});await pages.detail.screenshot({path:path.join(out,`detail-${theme}-${width}.png`)});}
   assert.deepEqual(a,b,`Same passport status in list and detail: ${status}`);
   assert.equal(await list.getAttribute('data-tone'),tone);assert.equal(await detail.getAttribute('data-tone'),tone);
   assert.equal(await list.textContent(),status.trim()||'—');assert.equal(await list.locator('img,script').count(),0);
   assert.equal(await pages.list.locator('#sample-'+i).getAttribute('data-status'),status,'Raw status used by filters/sorting is preserved');
  }
  await pages.list.locator('#passportsFiltersBtn').click();await pages.list.locator('#passportsFiltersPanel').waitFor({state:'visible'});
  await pages.list.locator('#showDeletedFilter').check();await pages.list.locator('#passportsApplyFiltersBtn').click();
  await pages.list.locator('#sample-0').hover();assert.deepEqual(await pages.list.locator('#sample-0 .passport-status-badge').evaluate(style),comparisons[0].list,'Row hover preserves semantic colors');
  await pages.list.locator('#statusFilter').selectOption({label:'Active'});await pages.list.locator('#passportsApplyFiltersBtn').click();assert.equal(await pages.list.locator('[data-passport-row]:not(.d-none)').count(),1);
  assert.deepEqual(errors,[]);assert.deepEqual(missing,[]);assert(await pages.list.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1));
  report.push({theme,width,comparisons,passed:true});await context.close();
 }}finally{fs.writeFileSync(path.join(out,'result.json'),JSON.stringify(report,null,2));await browser.close();await new Promise(r=>server.close(r));}
 console.log('Passport status list/detail: GREEN '+report.length);
}
main().catch(e=>{console.error(e);process.exitCode=1;});
