/* Проверки настоящих Thymeleaf страниц и production JS/CSS с изолированными API. */
const fs=require('node:fs'),path=require('node:path'),http=require('node:http'),assert=require('node:assert/strict');
const root=path.resolve(__dirname,'..'),target=path.join(root,'spring-panel/target'),assets=path.join(root,'spring-panel/src/main/resources/static'),out=path.join(target,'workspace-polish-366-qa');
const pages={tasks:['/tasks','polish-366-mvc/tasks/index.html'],settings:['/settings','polish-366-mvc/settings/index.html'],incidents:['/incidents','quiet-screens-rendered/incidents.html'],passports:['/object-passports','wide-ui-rendered/passports/list.html'],client:['/client/55','polish-366-rendered/clients/profile.html'],note:['/knowledge-base/notes/42','polish-366-rendered/knowledge/note-editor.html'],cert:['/analytics/certificates','polish-366-rendered/analytics/certificates.html'],rms:['/analytics/rms-control','polish-366-rendered/analytics/rms-control.html']};
const generic={success:true,items:[],data:[],count:0,unreadCount:0,settings:{},permissions:{},stats:{},summary:{},available:false,policies:[],incidents:[]};
let noteFailure=true,refreshDelay=0,slowSettings=false;const writes=[],queries=[],report=[];
async function main(){
 fs.mkdirSync(out,{recursive:true});for(const [,file]of Object.values(pages))assert(fs.existsSync(path.join(target,file)),file);
 const server=http.createServer(async(req,res)=>{
  const url=new URL(req.url,'http://fixture');res.setHeader('Cache-Control','no-store');
  if(slowSettings&&url.pathname==='/js/settings-page-shell.js')await new Promise(resolve=>setTimeout(resolve,300));
  const json=value=>{res.setHeader('Content-Type','application/json');res.end(JSON.stringify(value));};
  if(req.method!=='GET'){let body='';for await(const chunk of req)body+=chunk;writes.push({path:url.pathname,method:req.method,body});}
  if(url.pathname==='/api/events/stream'){res.writeHead(200,{'Content-Type':'text/event-stream'});res.write('event: connected\ndata: {}\n\n');req.on('close',()=>res.end());return;}
  if(url.pathname==='/dialogs'){res.setHeader('Content-Type','text/html');return res.end('<!doctype html><head><link rel="stylesheet" href="/css/app.css"><script src="/js/dialog-embedded-runtime.js"></script></head><body data-ui-page="dialogs"><main>Список диалогов</main><div id="dialogDetailsModal" class="modal show" style="display:block"><div class="modal-dialog"><div class="modal-content"><button id="cardOnly">Карточка обращения</button></div></div></div><script>document.getElementById("cardOnly").onclick=()=>DialogEmbeddedRuntime.onDialogClosed();document.addEventListener("keydown",e=>{if(e.key==="Escape")DialogEmbeddedRuntime.onDialogClosed()});</script>');}
  if(url.pathname==='/knowledge-base/notes/embedded/new'){
   let html=fs.readFileSync(path.join(target,'polish-366-rendered/knowledge/embedded-note-editor.html'),'utf8').replaceAll('a'.repeat(32),url.searchParams.get('context'));
   res.setHeader('Content-Type','text/html; charset=utf-8');return res.end(html);
  }
  if(url.pathname==='/knowledge-base/notes/embedded'){
   if(noteFailure){res.statusCode=500;return json({success:false,error:'Тестовая ошибка сохранения'});}return json({success:true,noteId:42});
  }
  const entry=Object.values(pages).find(([pathname])=>url.pathname===pathname);
  if(entry){res.setHeader('Content-Type','text/html; charset=utf-8');return res.end(fs.readFileSync(path.join(target,entry[1])));}
  if(url.pathname==='/api/tasks/1')return json({id:1,title:'Проверка',display_no:'DL_1',status:'Новая',body_html:'<p><a href="/dialogs?ticketId=T-1&channelId=7">Обращение №42</a></p>',comments:[],projects:[],events:[],history:[],co:[],watchers:[],permissions:{can_edit:true,can_read:true}});
  if(url.pathname==='/api/tasks')return json({...generic,tasks:[],total:0});
  if(url.pathname==='/api/task-analytics'){queries.push(url.search);return json({metrics:{tasks_total:4,done:2},period:{from:'2026-12-01',to:'2026-12-10'},status_breakdown:[{key:'Новая',count:2}],notes:['Пояснение метрики']});}
  if(url.pathname==='/api/monitoring/certificates/refresh'){if(refreshDelay)await new Promise(r=>setTimeout(r,refreshDelay));return json(generic);}
  if(url.pathname==='/api/monitoring/certificates/sites')return json({...generic,items:[{id:1,site:'example.test',host:'example.test',endpoint:'https://example.test',enabled:true,status:'ok',availability_status:'up',days_left:20}]});
  if(url.pathname==='/api/attachments/knowledge-base/a.png'){res.setHeader('Content-Type','image/svg+xml');return res.end('<svg xmlns="http://www.w3.org/2000/svg" width="120" height="80"><rect width="120" height="80" fill="#567"/></svg>');}
  if(url.pathname.startsWith('/api/')||url.pathname.startsWith('/profile/'))return json(generic);
  if(url.pathname==='/knowledge-base/notes'){res.setHeader('Content-Type','text/html');return res.end('<h1>Заметки</h1>');}
  const file=path.resolve(assets,'.'+url.pathname);if(!file.startsWith(assets+path.sep)||!fs.existsSync(file)||!fs.statSync(file).isFile()){res.writeHead(404);return res.end('{}');}
  res.setHeader('Content-Type',({'.js':'text/javascript','.css':'text/css','.woff2':'font/woff2','.woff':'font/woff','.png':'image/png','.svg':'image/svg+xml','.ico':'image/x-icon'})[path.extname(file)]||'application/octet-stream');res.end(fs.readFileSync(file));
 });
 await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));const origin='http://127.0.0.1:'+server.address().port;
 const {chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright');let browser;
 try{
  for(const [browserName,executablePath]of [['chromium',process.env.CHROMIUM_PATH],['edge',process.env.EDGE_PATH]]){
   if(process.env.QA_BROWSER&&browserName!==process.env.QA_BROWSER)continue;
   browser=await chromium.launch({headless:true,executablePath,args:['--autoplay-policy=user-gesture-required']});
   for(const theme of ['light','dark'])for(const width of (process.env.QA_WIDTH?[Number(process.env.QA_WIDTH)]:[320,1440,3440])){
    const context=await browser.newContext({viewport:{width,height:1000},colorScheme:theme,reducedMotion:'reduce'});
    await context.addInitScript(theme=>{localStorage.setItem('iguana:theme',theme);localStorage.setItem('iguana:theme-palette','north');localStorage.setItem('sidebarPinned','0');},theme);
    await context.addInitScript(()=>{window.__qaTones=0;const Native=window.AudioContext;window.AudioContext=class extends Native{createOscillator(){const oscillator=super.createOscillator(),start=oscillator.start.bind(oscillator);oscillator.start=(...args)=>{window.__qaTones++;return start(...args);};return oscillator;}};});
    const page=await context.newPage(),errors=[];page.on('pageerror',e=>errors.push(e.message));page.on('dialog',d=>{if(d.type()==='beforeunload')d.dismiss();else{errors.push('Native dialog '+d.type());d.dismiss();}});
    await context.route('**/*',route=>new URL(route.request().url()).origin===origin?route.continue():route.abort());
    for(const [screen,[url]]of Object.entries(pages)){
     if(screen==='settings'){
      slowSettings=true;await page.goto(origin+url,{waitUntil:'commit'});await page.locator('body').waitFor({state:'attached'});
      assert.equal(await page.locator('body').getAttribute('data-ui-density'),'compact','Preset must exist while the runtime script is still loading');
      await page.waitForLoadState('load');slowSettings=false;
     }else await page.goto(origin+url);
     await page.waitForFunction(()=>window.IguanaNotificationSounds);
     assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),`${screen} horizontal overflow ${width}`);
     if(screen==='settings')assert.equal(await page.locator('body').getAttribute('data-ui-density'),'compact');
     if(screen==='incidents'){
      assert(await page.locator('.incident-grid').evaluate(n=>parseFloat(getComputedStyle(n).gap)>=parseFloat(getComputedStyle(document.documentElement).fontSize)));
      assert.equal(await page.locator('.incident-detail-shell > .card-header').evaluate(n=>getComputedStyle(n).borderTopWidth),'3px');
     }
     if(screen==='client'){
      await page.locator('[data-bs-target="#clientAnalyticsCollapse"]').click();
      const values=()=>page.locator('[data-client-analytics-metrics] strong').allTextContents();
      assert.deepEqual((await values()).slice(0,3),['3','1','2']);
      await page.locator('#clientAnalyticsFrom').fill('2026-12-02');await page.locator('#clientAnalyticsTo').fill('2026-12-02');assert.equal((await values())[0],'1');assert.equal((await values())[4],'60 мин');
      await page.locator('[data-client-analytics-reset]').click();assert.equal((await values())[0],'3');assert.equal(await page.locator('.client-analytics img').count(),0);
     }
     if(screen==='passports'){
      assert(await page.locator('#passportsFiltersBtn i.bi-funnel').count());await page.locator('#passportsFiltersBtn').click();
      await page.locator('#cityFilter').selectOption(['Москва','Адлер']);assert.equal(await page.locator('[data-passport-row]:visible').count(),2);
      assert(await page.locator('#passportsFiltersBtn').evaluate(n=>n.classList.contains('has-active-filter')));
      await page.locator('#passportsResetFiltersBtn').click();assert(!await page.locator('#passportsFiltersBtn').evaluate(n=>n.classList.contains('has-active-filter')));await page.locator('#passportsApplyFiltersBtn').click();
     }
     if(screen==='rms'){
      assert(!await page.locator('#rmsLocationCoverageCard').isVisible());await page.locator('#openRmsCoverageBtn').click();await page.locator('#rmsCoverageModal.show').waitFor();assert(await page.locator('#rmsLocationCoverageCard').isVisible());
      await page.locator('#openRmsCoverageSettingsBtn').click();await page.locator('#rmsCoverageSettingsModal.show').waitFor();assert(!await page.locator('#rmsCoverageModal').isVisible());await page.locator('#rmsCoverageSettingsModal .btn-close').click();
      for(const id of ['refreshRmsLicensesBtn','refreshRmsNetworkBtn'])assert.equal((await page.locator('#'+id).innerText()).trim(),'');
     }
     if(screen==='cert'){
      await page.locator('[data-action="edit"]').first().waitFor();assert.equal(await page.locator('[data-action="edit"]').first().innerText(),'');
      refreshDelay=150;await page.locator('#refreshAllCertificatesBtn').click();await page.waitForFunction(()=>!document.getElementById('refreshAllCertificatesBtn').disabled);refreshDelay=0;assert.equal((await page.locator('#refreshAllCertificatesBtn').innerText()).trim(),'');
     }
     if(screen==='tasks'){
      await page.locator('[data-task-view="analytics"]').click();await page.locator('.tasks-analytics-metric').first().waitFor();assert(!await page.locator('#taskAnalyticsFilters').isVisible());await page.locator('#taskAnalyticsFiltersBtn').click();await page.locator('#taskAnalyticsFilters.show').waitFor();await page.locator('#taskAnalyticsFrom').fill('2026-12-01');await page.locator('#taskAnalyticsFilters [type="submit"]').click();
      await page.waitForFunction(()=>!document.getElementById('taskAnalyticsAlert').textContent);assert(queries.some(q=>q.includes('from=2026-12-01')));
      await page.goto(origin+'/tasks#task=1');await page.locator('#taskModal.show').waitFor();const before=page.url();await page.locator('#bodyEditor a').click();await page.locator('#passportDialogPreview[open]').waitFor();const preview=page.frameLocator('#passportDialogPreview iframe');await preview.locator('#cardOnly').waitFor();assert.equal(await preview.locator('html').getAttribute('data-passport-dialog'),'legacy');assert(!await preview.locator('main').isVisible());assert.equal(page.url(),before);await preview.locator('#cardOnly').click();await page.locator('#passportDialogPreview:not([open])').waitFor({state:'attached'});assert(await page.locator('#taskModal.show').count());
     }
     if(screen==='note'){
      assert(!await page.locator('#noteBody').isVisible());assert(!((await page.locator('#noteText').inputValue()).includes('/api/')));assert.equal(await page.locator('.note-attachment-row').count(),2);
      await page.locator('#noteText').fill('Изменённый текст');assert.equal(await page.locator('[data-knowledge-note-form]').getAttribute('data-note-dirty'),'true');
      const source=await page.locator('#noteBody').inputValue();assert(source.includes('Изменённый текст')&&source.includes('/a.pdf')&&source.includes('/a.png'));
      await page.locator('.note-attachment-row button.ui-icon-button').first().click();assert.equal(await page.locator('.note-attachment-row').count(),1);
      await page.locator('a[href="/knowledge-base/notes"]').last().click();await page.locator('.ui-notification-popup').waitFor();await page.keyboard.press('Escape');assert.equal(await page.locator('[data-knowledge-note-form]').getAttribute('data-note-dirty'),'true');
      await page.evaluate(()=>IguanaNoteEditorState.markSaved());
     }
     if(width===1440)await page.screenshot({path:path.join(out,`${browserName}-${theme}-${screen}.png`),fullPage:false});
    }
    if(width===1440){
      await page.goto(origin+'/client/55');await page.addScriptTag({url:origin+'/js/dialog-note-editor.js'});await page.addStyleTag({url:origin+'/css/dialog-note-editor.css'});
      await page.evaluate(()=>DialogNoteEditor.open({view:{id:1},isCurrentView:()=>true,onSaved:id=>{window.savedNoteId=id;}}));
      const editor=page.frameLocator('#dialogNoteEditor iframe');await editor.locator('#noteText').fill('Изменение перед сохранением');
      await page.locator('#dialogNoteEditor > header button').click();await page.locator('.ui-notification-popup').waitFor();await page.keyboard.press('Escape');assert(await page.locator('#dialogNoteEditor[open]').count());
      noteFailure=true;await editor.locator('form[data-knowledge-note-form] [type="submit"]').click();await editor.locator('[data-note-save-state]').filter({hasText:'Тестовая ошибка'}).waitFor();assert.equal(await editor.locator('[data-knowledge-note-form]').getAttribute('data-note-dirty'),'true');
      noteFailure=false;await editor.locator('form[data-knowledge-note-form] [type="submit"]').click();await page.waitForFunction(()=>window.savedNoteId==='42');assert(!await page.locator('#dialogNoteEditor').evaluate(node=>node.open));
    }
    // Preference survives navigation and unrelated sidebar gestures; an active button really mutes.
    await page.goto(origin+'/client/55');const sound=page.locator('[data-notification-sound-enable]');if(width<992)await page.locator('#sidebarMobileToggle').click();assert.equal(await sound.getAttribute('aria-pressed'),'false');await sound.click();assert.equal(await sound.getAttribute('aria-pressed'),'true');
    await page.goto(origin+'/object-passports');if(width<992)await page.locator('#sidebarMobileToggle').click();assert.equal(await sound.getAttribute('aria-pressed'),'true');if(width>991)await page.locator('#sidebarCollapseToggle').click();assert.equal(await sound.getAttribute('aria-pressed'),'true');await page.waitForTimeout(100);
    await page.evaluate(()=>window.dispatchEvent(new CustomEvent('panel:sse:dialogs_changed',{detail:{reason:'incoming_client_message'}})));await page.waitForFunction(()=>window.__qaTones===2);
    await sound.click();assert.equal(await sound.getAttribute('aria-pressed'),'false');await page.waitForTimeout(750);await page.evaluate(()=>window.dispatchEvent(new CustomEvent('panel:sse:dialogs_changed',{detail:{reason:'incoming_client_message'}})));assert.equal(await page.evaluate(()=>window.__qaTones),2);
    await page.reload();assert.equal(await sound.getAttribute('aria-pressed'),'false');
    assert.deepEqual(errors,[],JSON.stringify({browserName,theme,width,errors}));report.push({browserName,theme,width,checks:10,errors});await context.close();console.log('GREEN',browserName,theme,width);
   }
   await browser.close();browser=null;
  }
 }finally{fs.writeFileSync(path.join(out,'report'+(process.env.QA_REPORT_SUFFIX||'')+'.json'),JSON.stringify(report,null,2));await browser?.close();server.closeAllConnections();await new Promise(resolve=>server.close(resolve));}
 console.log('Browser GREEN:',report.length,'scenarios');
}
main().catch(error=>{console.error(error);process.exitCode=1;});
