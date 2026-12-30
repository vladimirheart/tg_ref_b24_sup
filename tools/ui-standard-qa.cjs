/* Production templates/assets; all interaction uses isolated loopback API fixtures. */
'use strict';
const fs=require('node:fs'),path=require('node:path'),http=require('node:http'),assert=require('node:assert/strict'),cp=require('node:child_process');
const root=path.resolve(__dirname,'..'),resources=path.join(root,'spring-panel/src/main/resources'),assets=path.join(resources,'static');
const baseline=process.env.UI_BASELINE_REF||'f3be3998fb6be5f47f6d907128fd791157668677';
const output=process.env.QA_OUTPUT||path.join(root,'spring-panel/target/ui-standard-qa');fs.mkdirSync(output,{recursive:true});
const templates={tasks:'tasks/index.html',passports:'passports/list.html',kit:'ui-kit/index.html',reports:'dashboard/index.html'};
const read=name=>fs.readFileSync(path.join(resources,'templates',name),'utf8');
const source=Object.fromEntries(Object.entries(templates).map(([name,file])=>[name,read(file)]));
function markup(raw){return raw.replace(/<script\b[\s\S]*?<\/script>/gi,'')
 .replace(/th:href="@\{([^}]+)\}"/g,(_,p)=>'href="'+p.replace(/\(.*$/,'')+'"')
 .replace('</head>','<link rel="stylesheet" href="/vendor/bootstrap-icons/1.10.5/bootstrap-icons.css"><link rel="stylesheet" href="/css/employee-profiles.css"></head>');}
const server=http.createServer((req,res)=>{const u=new URL(req.url,'http://fixture');if(templates[u.pathname.slice(1)]){res.setHeader('content-type','text/html;charset=utf-8');return res.end(markup(source[u.pathname.slice(1)]));}
 const file=path.resolve(assets,'.'+u.pathname);if(!file.startsWith(assets+path.sep)||!fs.existsSync(file)||!fs.statSync(file).isFile()){res.writeHead(404);return res.end('{}');}
 res.setHeader('content-type',({'.js':'text/javascript','.css':'text/css','.woff2':'font/woff2','.svg':'image/svg+xml','.png':'image/png'})[path.extname(file)]||'application/octet-stream');res.end(fs.readFileSync(file));});
async function main(){await new Promise(r=>server.listen(0,'127.0.0.1',r));const origin='http://127.0.0.1:'+server.address().port;
 const {chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright'),browser=await chromium.launch({headless:true,executablePath:process.env.PLAYWRIGHT_BROWSER_EXECUTABLE});const report=[];
 try{
  // Compare successful form data, submitter identity and server bindings before/after icon conversion.
  const context=await browser.newContext(),page=await context.newPage();
  const changed=cp.execFileSync('git',['-c','core.autocrlf=false','diff','--name-only',baseline],{cwd:root,encoding:'utf8'}).trim().split('\n').filter(f=>f.startsWith('spring-panel/src/main/resources/templates/')&&f.endsWith('.html'));
  async function signature(raw){await page.setContent(raw.replace(/<script\b[\s\S]*?<\/script>/gi,'').replace(/<link\b[^>]*>/gi,''));return page.evaluate(()=>({
   forms:[...document.forms].map(f=>({id:f.id,action:f.getAttribute('th:action')||f.getAttribute('action'),method:f.method,entries:[...new FormData(f)].map(([k,v])=>[k,v instanceof File?v.name:v])})),
   submitters:[...document.querySelectorAll('button[name],input[type=submit][name]')].map(b=>({id:b.id,name:b.name,value:b.value,type:b.type,form:b.form?.id,disabled:b.disabled})),
   hooks:[...document.querySelectorAll('button[id],a[id]')].map(b=>({id:b.id,type:b.type,href:b.getAttribute('th:href')||b.getAttribute('href'),name:b.name,value:b.value})),
   named:[...document.querySelectorAll('button[id],a[id],input[id],select[id],textarea[id]')].map(b=>({id:b.id,name:b.getAttribute('aria-label')||b.labels?.[0]?.textContent.trim()||b.textContent.trim()||b.getAttribute('title')||''}))
  }));}
  for(const file of changed){const old=cp.execFileSync('git',['show',baseline+':'+file],{cwd:root,encoding:'utf8',maxBuffer:4*1024*1024});const before=await signature(old),after=await signature(fs.readFileSync(path.join(root,file),'utf8'));
   assert.deepEqual(after.forms,before.forms,'FormData and form destinations: '+file);assert.deepEqual(after.submitters,before.submitters,'Submitter identity: '+file);
   const byId=new Map(after.hooks.map(h=>[h.id,h]));for(const hook of before.hooks)assert.deepEqual(byId.get(hook.id),hook,'Action identity: '+file+' '+hook.id);
   const names=new Map(after.named.map(n=>[n.id,n.name]));for(const entry of before.named)if(entry.name)assert(names.get(entry.id),'Accessible name retained: '+file+' '+entry.id);
  }await context.close();report.push({kind:'form-contracts',templates:changed.length,passed:true});
  for(const theme of process.env.QA_THEME?[process.env.QA_THEME]:['light','dark'])for(const width of process.env.QA_WIDTH?[Number(process.env.QA_WIDTH)]:[320,1440,3440])for(const screen of process.env.QA_SCREEN?[process.env.QA_SCREEN]:['tasks','passports','kit','reports']){
   const context=await browser.newContext({viewport:{width,height:1000},colorScheme:theme,reducedMotion:'reduce'}),page=await context.newPage();page.setDefaultTimeout(15000);
   const errors=[],calls=[],missing=[];let fail=false,delay=0;
   page.on('pageerror',e=>errors.push(e.message));page.on('dialog',async d=>{errors.push('Native dialog '+d.type());await d.dismiss();});
   page.on('response',r=>{if(r.status()===404&&/\.(css|js|woff2?)(\?|$)/.test(r.url()))missing.push(r.url());});
   await context.route('**/*',async route=>{const req=route.request(),u=new URL(req.url());if(u.origin!==origin)return route.abort();if(!u.pathname.startsWith('/api/'))return route.continue();
    calls.push({path:u.pathname,query:u.searchParams.toString(),body:req.postData()});
    if(u.pathname==='/api/panel-users/profile')return route.fulfill({json:{userId:1,username:'anna',fullName:'Анна Смирнова'}});
    if(u.pathname==='/api/qa/settings-save'){await new Promise(r=>setTimeout(r,120));return route.fulfill({status:fail?503:200,json:fail?{success:false,error:'Временная ошибка'}:{success:true}});}
    if(u.pathname==='/api/tasks'){
     if(delay)await new Promise(r=>setTimeout(r,delay));if(fail){fail=false;return route.fulfill({status:503,json:{error:'Временная ошибка'}});}
     const current=Number(u.searchParams.get('page')||1),items=Array.from({length:current===3?5:20},(_,i)=>({id:current*20+i,title:'Задача '+i,display_no:'DL_'+i,creator:'anna',assignee:'anna',status:'Новая',projects:[],tags:[]}));
     return route.fulfill({json:{success:true,items,total:45,page:current,page_size:20}});
    }
    if(u.pathname==='/api/dashboard/data'){if(delay)await new Promise(r=>setTimeout(r,delay));return route.fulfill({status:fail?503:200,json:fail?{error:'Временная ошибка'}:{success:true,available_restaurants:['Москва, Центральная','Адлер, Голубые дали'],stats:{current:{total:0},previous:{}},time_stats:{},activity_stats:{},staff_time_stats:[],charts:{}}});}
    if(u.pathname==='/api/dashboard/restaurant-options')return route.fulfill({json:{success:true,restaurants:['Москва, Центральная','Адлер, Голубые дали']}});
    return route.fulfill({json:{success:true,items:[],projects:[],managers:[],supervisors:{},types:[],total:0}});
   });
   await page.goto(origin+'/'+screen,{waitUntil:'networkidle'});
   for(const name of ['ui-preferences','theme','ui-config','ui-time','modal-helpers','ellipsis-reveal','ui-disclosure'])await page.addScriptTag({url:origin+'/js/'+name+'.js'});
   await page.evaluate(t=>{ThemeRuntime.setPalette('neo');ThemeRuntime.setTheme(t);},theme);
   await page.addScriptTag({url:origin+'/vendor/bootstrap/5.3.3/bootstrap.bundle.min.js'});
   if(screen==='tasks'){
    await page.addScriptTag({url:origin+'/js/tasks.js'});await page.addScriptTag({url:origin+'/js/tasks-board.js'});const ready=()=>page.waitForFunction(()=>document.querySelector('#tasksBody').getAttribute('aria-busy')==='false');await ready();await page.waitForLoadState('networkidle');
    await page.locator('#filtersBtn .bi').click();await page.locator('#taskFiltersPanel').waitFor({state:'visible'});
    const listCalls=()=>calls.filter(c=>c.path==='/api/tasks');const count=listCalls().length;
    await page.locator('#taskFilter-title').fill('Черновик');assert.equal(listCalls().length,count);assert((await page.locator('#taskFilterStatus').innerText()).includes('неприменённые'));
    await page.locator('#pagination button').last().click();await ready();assert.equal(new URLSearchParams(listCalls().at(-1).query).get('title'),'');
    delay=120;const before=await page.locator('#applyFiltersBtn').boundingBox();await page.locator('#applyFiltersBtn .bi').click();assert(await page.locator('#applyFiltersBtn').isDisabled());await ready();await page.waitForFunction(()=>!document.querySelector('#applyFiltersBtn').disabled);delay=0;
    const after=await page.locator('#applyFiltersBtn').boundingBox();assert(Math.abs(before.width-after.width)<1);assert.equal(new URLSearchParams(listCalls().at(-1).query).get('title'),'Черновик');
    assert.equal(new URLSearchParams(listCalls().at(-1).query).get('page'),'1');assert(await page.locator('#filtersBtn').evaluate(e=>e.classList.contains('has-active-filter')));
    fail=true;await page.locator('#taskFilter-title').fill('Сохранить после ошибки');await page.locator('#applyFiltersBtn').click();await ready();await page.waitForFunction(()=>!document.querySelector('#applyFiltersBtn').disabled);
    assert.equal(await page.locator('#taskFilter-title').inputValue(),'Сохранить после ошибки');assert((await page.locator('#taskFilterStatus').innerText()).includes('Не удалось'));
    const bubble=page.locator('#appMessageModal .ui-notification-close');if(await bubble.count())await bubble.click();
    await page.locator('#resetFiltersBtn .bi').click();await ready();assert.equal(new URLSearchParams(listCalls().at(-1).query).get('title'),'');
    assert(!(await page.locator('#filtersBtn').evaluate(e=>e.classList.contains('has-active-filter'))));
    for(const view of ['board','analytics']){await page.locator(`[data-task-view="${view}"]`).click();assert(!(await page.locator('#taskFiltersPanel').isVisible()),'List filters hidden in '+view);await page.locator('[data-task-view="list"]').click();assert(await page.locator('#taskFiltersPanel').isVisible(),'Expanded filters retained on return to list');}
   }else if(screen==='passports'){
    await page.addScriptTag({url:origin+'/js/passport-status-presentation.js'});
    await page.evaluate(()=>{document.getElementById('passportsTableBody').innerHTML=[['Первый','Москва','Нет'],['Второй','Адлер','Нет'],['Удалённый','Москва','Да']].map(([name,city,deleted])=>`<tr data-passport-row data-department="${name}" data-city="${city}" data-business="Бизнес" data-status="Работает" data-location-address="Адрес" data-appeals-count="2" data-deleted="${deleted==='Да'}"><td>${name}</td></tr>`).join('');});
    for(const match of source.passports.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script>/gi))if(!/\bsrc=|th:src=/.test(match[1]))await page.addScriptTag({content:match[2]});
    const visible=()=>page.locator('[data-passport-row]:not(.d-none)').count();assert.equal(await visible(),2);
    await page.locator('#passportsFiltersBtn .bi').click();await page.locator('#passportsFiltersPanel').waitFor({state:'visible'});
    await page.locator('#cityFilter').selectOption({label:'Москва'});assert.equal(await visible(),2);
    await page.locator('#passportsApplyFiltersBtn .bi').click();assert.equal(await visible(),1);assert(await page.locator('#passportsFiltersBtn').evaluate(e=>e.classList.contains('has-active-filter')));
    await page.locator('#cityFilter').selectOption({label:'Адлер'});await page.locator('#passportsSearchInput').fill('Первый');assert.equal(await visible(),1,'Quick search must not apply other draft fields');
    await page.locator('#passportsApplyFiltersBtn').click();assert.equal(await visible(),0);
    await page.locator('#passportsResetFiltersBtn').click();assert.equal(await visible(),2);assert(!(await page.locator('#passportsFiltersBtn').evaluate(e=>e.classList.contains('has-active-filter'))));
   }else if(screen==='kit'){
    await page.addScriptTag({url:origin+'/js/ui-kit.js'});
    const save=page.locator('#uiKitSaveExample'),before=await save.boundingBox();await save.locator('.bi').click();assert(await save.isDisabled());assert.equal(await save.getAttribute('aria-busy'),'true');
    await page.waitForFunction(()=>!document.querySelector('#uiKitSaveExample').disabled);assert(Math.abs(before.width-(await save.boundingBox()).width)<1);assert(await save.locator('.bi-check-lg').count());
    await page.locator('[aria-controls="uiKitFilterExample"]').click();await page.locator('#uiKitFilterValue').fill('Значение');await page.locator('#uiKitApplyFilter .bi').click();assert(await page.locator('[aria-controls="uiKitFilterExample"]').evaluate(e=>e.classList.contains('has-active-filter')));
    await page.locator('[data-ui-kit-page-step="1"] .bi').click();assert.equal(await page.locator('#uiKitPageNumber').innerText(),'3 / 5');
    await save.focus();await page.keyboard.press('Tab');assert.notEqual(await page.evaluate(()=>document.activeElement?.id),'uiKitSaveExample');
    await page.addScriptTag({url:origin+'/js/settings-save-runtime.js'});
    await page.evaluate(()=>{window.saveMessages=[];window.realSave=SettingsSaveRuntime.mount({getSaveUrl:()=>'/api/qa/settings-save',showPopup:(message,type)=>saveMessages.push({message,type}),templatesRuntime:{collectAutoCloseConfig:()=>({templates:[{id:'one'}],active_template_id:'one',errors:[]})}});document.querySelector('#uiKitSaveExample').dataset.settingsSaveScope='auto-close';});
    const idle=await save.innerHTML();
    for(const rejected of [false,true]){fail=rejected;await page.evaluate(()=>{window.saveResult=null;realSave.saveSettings(document.querySelector('#uiKitSaveExample')).then(value=>{window.saveResult=value;});});assert(await save.isDisabled());assert.equal(await save.getAttribute('aria-busy'),'true');await page.waitForFunction(()=>window.saveResult!==null);assert.equal(await page.evaluate(()=>saveResult),!rejected);assert.equal(await save.innerHTML(),idle);assert(!(await save.isDisabled()));assert.equal(await save.getAttribute('aria-busy'),null);}
    fail=false;
    await save.hover();await page.locator('.ui-ellipsis-tooltip:not([hidden])').waitFor();await page.keyboard.press('Escape');assert(!(await page.locator('.ui-ellipsis-tooltip').isVisible()),'Escape dismisses the shared tooltip');
    await page.addScriptTag({url:origin+'/js/employee-profiles.js'});
    await page.evaluate(()=>{const sample=document.createElement('div');sample.id='employeeSample';sample.innerHTML=EmployeeProfiles.link('anna')+EmployeeProfiles.link('anna',{avatarOnly:true});document.querySelector('#uiKitSharedComponents').append(sample);});
    await page.waitForFunction(()=>[...document.querySelectorAll('#employeeSample [data-employee-verified]')].length===2);
    assert((await page.locator('#employeeSample').innerText()).includes('Анна Смирнова'));assert.equal(await page.locator('#employeeSample [data-employee-avatar-only]').getAttribute('data-ui-tooltip'),'Анна Смирнова');assert.equal(await page.locator('#employeeSample [title]').count(),0,'Employee identities have one shared tooltip');await page.locator('#employeeSample').evaluate(e=>e.remove());
   }else{
    const scripts=[...source.reports.matchAll(/<script\b[^>]*(?:\bsrc|th:src)="([^"]+)"[^>]*>/gi)].map(m=>m[1].replace(/^@\{/,'').replace(/[({?].*$/,'').replace(/\}$/,''));
    for(const url of scripts.filter(p=>p.startsWith('/')&&!p.includes('bootstrap.bundle')))await page.addScriptTag({url:origin+url});
    for(const match of source.reports.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script>/gi))if(!/\bsrc=|th:src=/.test(match[1]))await page.addScriptTag({content:match[2]});
    await page.evaluate(()=>document.dispatchEvent(new Event('DOMContentLoaded')));
    await page.waitForFunction(()=>typeof appliedDashboardFilters!=='undefined'&&appliedDashboardFilters!==null);await page.waitForLoadState('networkidle');
    await page.locator('#dashboardFiltersToggle').click();await page.locator('#dashboardFilters').waitFor({state:'visible'});
    await page.evaluate(()=>window.jQuery('#restaurantFilter').val(['Москва, Центральная']).trigger('change'));
    assert((await page.locator('#dashboardFilterStatus').innerText()).includes('неприменённые'));
    delay=120;await page.locator('#applyFilters .bi').click();assert(await page.locator('#applyFilters').isDisabled());await page.waitForFunction(()=>!document.querySelector('#applyFilters').disabled);delay=0;
    assert.deepEqual(JSON.parse(calls.filter(c=>c.path==='/api/dashboard/data').at(-1).body).restaurants,['Москва, Центральная']);
    assert.equal(await page.locator('#dashboardFilterStatus').getAttribute('data-state'),'success','Both report requests completed successfully');
    assert(await page.locator('#dashboardFiltersToggle').evaluate(e=>e.classList.contains('has-active-filter')));
   }
   assert.deepEqual(errors,[],screen+' runtime errors');assert.deepEqual(missing,[],screen+' missing assets');
   const icons=await page.locator('main .ui-icon-button').evaluateAll(nodes=>nodes.filter(n=>n.getClientRects().length).map(n=>({name:n.getAttribute('aria-label')||n.textContent.trim(),title:n.getAttribute('title'),width:n.getBoundingClientRect().width,height:n.getBoundingClientRect().height})));
   assert(icons.every(i=>i.name&&!i.title),screen+' names and shared tooltips');assert(icons.every(i=>i.width>=24&&i.height>=24),screen+' action hit areas');
   assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),screen+' page reflow');
   await page.screenshot({path:path.join(output,`${screen}-${theme}-${width}.png`),fullPage:true});report.push({screen,theme,width,passed:true,apiCalls:calls.length});await context.close();
  }
 }finally{await browser.close();await new Promise(r=>server.close(r));}
 fs.writeFileSync(path.join(output,'result.json'),JSON.stringify(report,null,2));console.log('UI standard browser scenarios: GREEN '+report.length);
}
main().catch(e=>{console.error(e);process.exitCode=1;});
