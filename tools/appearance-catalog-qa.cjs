/* Genuine Thymeleaf captures + production assets; every mutation stays in loopback fixtures. */
'use strict';
const fs=require('node:fs'),path=require('node:path'),http=require('node:http'),assert=require('node:assert/strict');
const root=path.resolve(__dirname,'..'),resources=path.join(root,'spring-panel/src/main/resources/static'),out=path.join(root,'spring-panel/target/appearance-catalog-qa');
fs.mkdirSync(out,{recursive:true});
const settings=fs.readFileSync(path.join(root,'spring-panel/target/ui-338-qa/settings.html'),'utf8'),dialogs=fs.readFileSync(path.join(root,'spring-panel/target/ui-338-qa/dialogs.html'),'utf8');
const styles={'Блинбери':{background_color:'#123456',text_color:'#ffffff',icon:'data:image/svg+xml;base64,PHN2ZyB4bWxucz0iaHR0cDovL3d3dy53My5vcmcvMjAwMC9zdmciLz4='},'Поддержка':{background_color:'#123456',text_color:'#ffffff'}};
let state;
function html(page){
 if(page==='dialogs')return dialogs.replace(/const RAW_BUSINESS_CELL_STYLES = [^;]*;/,'const RAW_BUSINESS_CELL_STYLES = '+JSON.stringify(styles)+';');
 return settings.replace(/(<script[^>]+data-settings-page-init-payload[^>]*>)([\s\S]*?)(<\/script>)/,(_,a,data,b)=>{const parsed=JSON.parse(data);parsed.appearance={...parsed.appearance,...state};return a+JSON.stringify(parsed)+b;});
}
const server=http.createServer((req,res)=>{
 const u=new URL(req.url,'http://fixture');
 if(['/settings','/dialogs'].includes(u.pathname)){res.setHeader('content-type','text/html;charset=utf-8');return res.end(html(u.pathname.slice(1)));}
 const file=path.resolve(resources,'.'+u.pathname);if(!file.startsWith(resources+path.sep)||!fs.existsSync(file)){res.writeHead(404);return res.end('{}');}
 res.setHeader('content-type',({'.js':'text/javascript','.css':'text/css','.woff2':'font/woff2','.png':'image/png','.svg':'image/svg+xml'})[path.extname(file)]||'application/octet-stream');res.end(fs.readFileSync(file));
});
async function main(){
 await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));const origin='http://127.0.0.1:'+server.address().port;
 const {chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright'),report=[];
 try{for(const engine of ['edge','chromium']){
  const browser=await chromium.launch({headless:true,executablePath:engine==='edge'?'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe':process.env.CHROMIUM_PATH});
  try{for(const theme of ['light','dark'])for(const width of [1440,320]){
   console.log(`Checking ${engine} ${theme} ${width}`);
   state={clientStatuses:['VIP',...Array.from({length:35},(_,i)=>'Статус '+i)],clientStatusColors:{VIP:'#ff0000'},businessCellStyles:styles};
   const context=await browser.newContext({viewport:{width,height:900},reducedMotion:'reduce'}),page=await context.newPage(),errors=[];let fail=false,writes=0;
   page.on('pageerror',e=>errors.push(e.message));
   const item={ticketId:'fixture-dialog',requestNumber:'20261209-001',userId:1234,clientName:'Клиент',business:'Блинбери',channelId:3,channelName:'Telegram',status:'open',statusKey:'waiting_operator',statusLabel:'Ожидает оператора',problem:'Проверка',scopeKind:'BUSINESS',businessId:11};
   await context.route('**/*',async route=>{
    const req=route.request(),u=new URL(req.url());if(u.origin!==origin)return route.abort();
    if(u.pathname==='/settings'&&req.method()==='POST'){
     writes++;await new Promise(r=>setTimeout(r,150));if(fail)return route.fulfill({status:500,json:{success:false,error:'Тестовая ошибка сохранения'}});
     const data=req.postDataJSON();if(data.client_statuses){state.clientStatuses=data.client_statuses;state.clientStatusColors=data.client_status_colors;}if(data.business_cell_styles)state.businessCellStyles=data.business_cell_styles;
     return route.fulfill({json:{success:true}});
    }
    if(u.pathname==='/api/dialogs/query')return route.fulfill({json:{success:true,dialogs:[item],pagination:{page:1,page_size:20,total_items:1,total_pages:1},my_dialogs:{new:[],in_work:[],unanswered:[],counts:{}},summary:{totalTickets:1},sla_orchestration:{tickets:{}}}});
    if(u.pathname==='/api/dialog-ticket')return route.fulfill({json:{success:true,summary:item,history:[],categories:[]}});
    if(u.pathname==='/api/auth/permissions')return route.fulfill({json:{success:true,settings:Object.fromEntries('channels bot_templates auto_close reporting dialogs appearance parameters equipment it_connections legal_entities netbox organization workforce locations backup manager_bindings'.split(' ').map(k=>[k,true]))}});
    if(u.pathname.startsWith('/api/'))return route.fulfill({json:{success:true,items:[],participants:[],operators:[],data:{},preferences:{}}});
    return route.continue();
   });
   try{
    await page.goto(origin+'/settings',{waitUntil:'networkidle'});await page.evaluate(t=>{ThemeRuntime.setPalette('neo');ThemeRuntime.setTheme(t);},theme);
    await page.evaluate(()=>bootstrap.Modal.getOrCreateInstance(document.querySelector('#panelDesignSettingsModal')).show());
    await page.locator('#panelDesignStatusesTab').click();
    const pane=page.locator('#panelDesignStatusesPane'),row=pane.locator('.status-row').first(),preview=row.locator('.status-color-preview'),edit=page.locator('#editStatusesBtn'),save=page.locator('#saveStatusesBtn');
    await preview.waitFor();assert.equal(await row.locator('.status-count-link').innerText(),'2');
    assert.equal(await preview.evaluate(e=>getComputedStyle(e).backgroundColor),'rgb(255, 0, 0)');
    assert((await preview.boundingBox()).width>12);assert(await save.isDisabled());
    const position=await save.boundingBox();await edit.focus();await edit.hover();await page.locator('#uiEllipsisRevealTooltip').waitFor();await edit.press('Escape');assert(await page.locator('#uiEllipsisRevealTooltip').isHidden());
    await edit.click();const picker=row.locator('.status-color-input'),name=row.locator('.status-input');
    const a=await picker.boundingBox(),b=await name.boundingBox();assert(a.x<b.x&&Math.abs(a.y+a.height/2-b.y-b.height/2)<2,'Picker and name stay in one row');
    assert(Math.abs((await save.boundingBox()).x-position.x)<1,'Header actions do not move on edit');
    await picker.fill('#22cc88');await save.click();await page.waitForFunction(()=>document.querySelector('#saveStatusesBtn').disabled&&!document.querySelector('#saveStatusesBtn').hasAttribute('aria-busy'));
    assert.equal(writes,1);assert.equal(await preview.evaluate(e=>getComputedStyle(e).backgroundColor),'rgb(34, 204, 136)');
    await edit.click();await name.fill('Изменённый');await page.locator('#cancelStatusesBtn').click();assert.equal(await row.locator('.status-input').inputValue(),'VIP');
    await pane.locator('.status-row').last().scrollIntoViewIfNeeded();const bounds=await save.boundingBox();assert(bounds.y>0&&bounds.y<700,'Actions remain visible while scrolling');
    assert(await page.locator('#panelDesignSettingsModal').evaluate(e=>e.scrollWidth<=e.clientWidth+1),'Modal reflows at320px');
    await page.locator('#panelDesignBusinessStylesTab').click();const card=page.locator('.business-style-card').first();
    for(const input of await card.locator('input:not([type=file])').all())assert(await input.getAttribute('aria-label')||await input.getAttribute('id'),'Every form input has a label');
    const color=card.locator('[data-field=background_color]');await color.fill('#224466');await page.locator('#saveBusinessStylesBtn').click();await page.waitForFunction(()=>!document.querySelector('#saveBusinessStylesBtn').disabled);assert.equal(state.businessCellStyles['Блинбери'].background_color,'#224466');
    await page.reload({waitUntil:'networkidle'});await page.evaluate(()=>bootstrap.Modal.getOrCreateInstance(document.querySelector('#panelDesignSettingsModal')).show());await page.locator('#panelDesignStatusesTab').click();
    assert.equal(await preview.evaluate(e=>getComputedStyle(e).backgroundColor),'rgb(34, 204, 136)');assert.equal(await row.locator('.status-count-link').getAttribute('href'),'/clients?client_status=VIP');
    await edit.click();await picker.fill('#998877');fail=true;await save.click();await page.waitForFunction(()=>!document.querySelector('#saveStatusesBtn').hasAttribute('aria-busy'));assert.equal(await picker.inputValue(),'#998877');assert(await picker.isEnabled());
    await page.screenshot({path:path.join(out,`${engine}-${theme}-${width}-settings.png`)});
    await page.goto(origin+'/dialogs',{waitUntil:'networkidle'});await page.evaluate(t=>{ThemeRuntime.setPalette('neo');ThemeRuntime.setTheme(t);},theme);
    const pill=page.locator('tr[data-ticket-id="fixture-dialog"] .dialog-business-pill');await pill.waitFor();
    assert.equal(await pill.evaluate(e=>getComputedStyle(e).backgroundColor),'rgb(18, 52, 86)');await pill.hover();
    assert.equal(await pill.evaluate(e=>getComputedStyle(e).backgroundColor),'rgb(18, 52, 86)');assert.equal(await pill.evaluate(e=>getComputedStyle(e).color),'rgb(255, 255, 255)');
    await page.locator('tr[data-ticket-id="fixture-dialog"] [data-column-key=client]').dblclick();const header=page.locator('#dialogDetailsBusiness');await header.waitFor();
    assert.equal(await header.evaluate(e=>getComputedStyle(e).backgroundColor),'rgb(18, 52, 86)');assert.equal(await header.locator('img').count(),1);
    await page.evaluate(()=>BusinessBadgeRuntime.apply(document.querySelector('#dialogDetailsBusiness'),'Другой бизнес',{}));assert.equal(await header.locator('img').count(),0);assert.equal(await header.evaluate(e=>e.style.getPropertyValue('--business-bg')),'');
    await page.screenshot({path:path.join(out,`${engine}-${theme}-${width}-dialog.png`)});assert.deepEqual(errors,[]);report.push({engine,theme,width,errors,writes});
   }catch(error){await page.screenshot({path:path.join(out,`failure-${engine}-${theme}-${width}.png`)});throw error;}finally{await context.close();}
  }}finally{await browser.close();}
 }}finally{server.close();fs.writeFileSync(path.join(out,'report.json'),JSON.stringify(report,null,2));}
 assert.equal(report.length,8);console.log('Appearance catalog QA: GREEN,8cases');
}
main().catch(e=>{console.error(e);process.exitCode=1;});
