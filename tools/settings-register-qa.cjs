/* Genuine Thymeleaf page and production scripts; loopback API fixtures only. */
'use strict';
const fs=require('node:fs'),path=require('node:path'),http=require('node:http'),assert=require('node:assert/strict');
const root=path.resolve(__dirname,'..'),resources=path.join(root,'spring-panel/src/main/resources');
const output=path.join(root,'spring-panel/target/settings-register-qa');fs.mkdirSync(output,{recursive:true});
const source=fs.readFileSync(path.join(root,'spring-panel/target/ui-338-qa/settings.html'),'utf8');
const modules=process.env.PLAYWRIGHT_MODULE||'playwright';const {chromium}=require(modules);
const engines={edge:process.env.EDGE_EXECUTABLE||'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
  chromium:process.env.CHROMIUM_EXECUTABLE||'C:/Users/SinicinVV/AppData/Local/ms-playwright/chromium-1223/chrome-win64/chrome.exe'};
const permissionKeys='channels bot_templates auto_close network_profiles reporting input_formatting dialogs appearance parameters equipment it_connections legal_entities netbox organization workforce locations backup manager_bindings'.split(' ');
const base={format:'appeal_register_v1',enabled:false,period_days:7,frequency:'weekly',send_at:'09:00',weekday:1,monthday:1,channel_id:2,business_id:11,status:'',recipient_user:'-100123'};
let state={...base};
function html(){return source.replace(/(<script[^>]+data-settings-page-init-payload[^>]*>)([\s\S]*?)(<\/script>)/,(_,a,data,b)=>{
  const parsed=JSON.parse(data);parsed.admin.reportingConfig=state;return a+JSON.stringify(parsed)+b;
});}
const server=http.createServer((request,response)=>{
  const url=new URL(request.url,'http://fixture');
  if(url.pathname==='/settings'){response.setHeader('content-type','text/html;charset=utf-8');return response.end(html());}
  const file=path.resolve(resources,'static','.'+url.pathname);
  if(!file.startsWith(path.join(resources,'static')+path.sep)){response.writeHead(400);return response.end();}
  try{const ext=path.extname(file);response.setHeader('content-type',({'.js':'text/javascript','.css':'text/css','.woff2':'font/woff2','.woff':'font/woff','.png':'image/png','.svg':'image/svg+xml'})[ext]||'application/octet-stream');
    let bytes=fs.readFileSync(file);if(['.css','.js'].includes(ext))bytes=bytes.toString('utf8').replace(/\r\n/g,'\n');response.end(bytes);
  }catch{response.writeHead(404);response.end();}
});
async function main(){
 await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));const origin='http://127.0.0.1:'+server.address().port;
 const results=[];
 try{for(const [engine,executablePath] of Object.entries(engines)){
  const browser=await chromium.launch({executablePath,headless:true});
  try{for(const theme of ['light','dark'])for(const width of [1440,390]){
   state={...base};let failSave=false,postCount=0,readCount=0;const requests=[],errors=[];
   const context=await browser.newContext({viewport:{width,height:1000},reducedMotion:'reduce'});
   const page=await context.newPage();page.on('pageerror',error=>errors.push(error.message));
   const report={engine,theme,width,errors,checks:[]};
   await context.route('**/*',async route=>{
    const request=route.request(),url=new URL(request.url());
    if(url.origin!==origin)return route.abort();
    if(url.pathname==='/api/auth/permissions')return route.fulfill({json:{success:true,accounts:true,settings:Object.fromEntries(permissionKeys.map(k=>[k,true]))}});
    if(url.pathname==='/api/business-scope/businesses')return route.fulfill({json:[{id:11,displayName:'Тестовый бизнес'}]});
    if(url.pathname==='/api/settings/page-data/admin')return route.fulfill({json:{success:true,data:{notificationChannels:[{id:2,channel_name:'Telegram-бот',active:true,platform:'telegram'}],reportingConfig:state}}});
    if(url.pathname==='/api/settings/report-register/status')return route.fulfill({json:{configured:true,enabled:state.enabled,last:[]}});
    if(url.pathname==='/settings'&&request.method()==='POST'){
     postCount++;requests.push(request.postDataJSON());await new Promise(resolve=>setTimeout(resolve,200));
     if(failSave)return route.fulfill({status:500,contentType:'text/html',body:'<h1>Gateway failed</h1>'});
     state={...request.postDataJSON().reporting_config,owner_id:700,owner_username:'fixture-user',revision:'server-owned'};
     return route.fulfill({json:{success:true,reporting_config:state}});
    }
    if(url.pathname.startsWith('/api/settings/report-register/')){
     readCount++;requests.push(request.postDataJSON());
     if(url.pathname.endsWith('/export'))return route.fulfill({contentType:'text/csv;charset=UTF-8',headers:{'Content-Disposition':'attachment; filename=appeals.csv'},body:'\uFEFFНомер обращения;Бизнес\r\n"20261208-001";"Тест"\r\n'});
     return route.fulfill({json:{rows:[{number:'20261208-001',business:'Тест',location:'Локация',client:'<img src=x onerror=alert(1)>',status:'open',createdAt:'2026-12-08T09:00:00+03:00'}],total:1,maximumRows:1000,from:'2026-12-02',through:'2026-12-08'}});
    }
    if(url.pathname.startsWith('/api/'))return route.fulfill({json:{success:true,data:{},items:[],total:0}});
    return route.continue();
   });
   try{
    await page.goto(origin+'/settings');await page.waitForFunction(()=>window.__settingsPageInitRuntime);
    await page.evaluate(theme=>ThemeRuntime.setTheme(theme),theme);
    assert.equal(await page.locator('[data-settings-overview-target="inputFormattingModal"]').count(),0);
    assert.equal(await page.locator('#inputFormattingModal').count(),0);
    assert.equal(await page.locator('#statusesList .status-row').count(),1,'Saved statuses initialized on the first load');
    assert.equal(await page.locator('#businessStylesContainer > *').count(),1,'Business styles initialized on the first load');
    report.checks.push('first-load catalogs');
    await page.locator('[data-settings-overview-target="panelDesignSettingsModal"]').click();
    await page.locator('#panelDesignStatusesTab').click();assert.equal(await page.locator('#panelDesignStatusesPane').isVisible(),true);
    await page.locator('#panelDesignBusinessStylesTab').click();assert.equal(await page.locator('#panelDesignBusinessStylesPane').isVisible(),true);
    await page.locator('#panelDesignSettingsModal [data-bs-dismiss="modal"]').click();await page.locator('#panelDesignSettingsModal').waitFor({state:'hidden'});
    await page.locator('[data-settings-overview-target="reportingModal"]').click();
    await page.waitForFunction(()=>document.querySelector('#reportingChannel').options.length===2);
    assert.equal(await page.locator('#reportingChannel').inputValue(),'2','Async catalog must preserve the saved bot');
    assert.equal(await page.locator('#reportingBusiness').inputValue(),'11');
    await page.locator('[data-report-register-preview]').click();await page.waitForFunction(()=>document.querySelector('[data-report-register-rows]').children.length===1);
    assert.equal(await page.locator('[data-report-register-rows] img').count(),0,'Preview escapes client text');
    const downloadEvent=page.waitForEvent('download');await page.locator('[data-report-register-export]').click();
    const downloaded=await downloadEvent;const file=path.join(output,`${engine}-${theme}-${width}.csv`);await downloaded.saveAs(file);assert(fs.readFileSync(file,'utf8').startsWith('\uFEFFНомер обращения;'));
    await page.locator('#reportingPeriod').fill('14');await page.locator('#reportingEnabled').check();
    await page.locator('#reportingFrequency').selectOption('monthly');await page.locator('#reportingMonthday').fill('28');
    await page.locator('#reportingRecipientUser').fill('-100987');
    await page.locator('[data-reporting-save]').click();
    assert.equal(await page.locator('[data-reporting-save]').getAttribute('aria-busy'),'true');
    await page.locator('[data-reporting-save]').dispatchEvent('click');
    await page.waitForFunction(()=>document.querySelector('[data-reporting-feedback]').textContent==='Настройки сохранены');
    assert.equal(postCount,1,'One save handler and one in-flight request');assert.equal(state.period_days,14);assert.equal(state.monthday,28);assert.equal(state.channel_id,'2');assert.equal(state.business_id,11);
    report.checks.push('save busy/single request','CSV/preview','persisted scope/schedule');
    await page.reload();await page.locator('[data-settings-overview-target="reportingModal"]').click();
    await page.waitForFunction(()=>document.querySelector('#reportingChannel').options.length===2);
    assert.equal(await page.locator('#reportingPeriod').inputValue(),'14');assert.equal(await page.locator('#reportingFrequency').inputValue(),'monthly');
    assert.equal(await page.locator('#reportingMonthday').inputValue(),'28');assert.equal(await page.locator('#reportingEnabled').isChecked(),true);
    await page.locator('#reportingPeriod').fill('15');failSave=true;await page.locator('[data-reporting-save]').click();
    await page.waitForFunction(()=>document.querySelector('[data-reporting-feedback]').classList.contains('alert-danger'));
    assert.equal(await page.locator('#reportingPeriod').inputValue(),'15');assert.equal(await page.locator('[data-reporting-save]').isDisabled(),false);
    assert((await page.locator('[data-reporting-feedback]').textContent()).includes('HTTP 500'));
    assert.equal(state.period_days,14,'Failed save preserves persisted config');
    assert.equal(readCount,2);report.checks.push('reload round trip','HTTP error preserves draft');
    await page.screenshot({path:path.join(output,`${engine}-${theme}-${width}.png`)});
   }catch(error){errors.push(error.stack);await page.screenshot({path:path.join(output,`failure-${engine}-${theme}-${width}.png`)}).catch(()=>{});}
   finally{results.push(report);await context.close();console.log(`${errors.length?'FAIL':'PASS'} ${engine} ${theme} ${width}`);}
  }}finally{await browser.close();}
 }}finally{await new Promise(resolve=>server.close(resolve));}
 fs.writeFileSync(path.join(output,'report.json'),JSON.stringify(results,null,2));assert(results.length===8&&results.every(row=>!row.errors.length),'Settings register regression');
}
main().catch(error=>{console.error(error);process.exitCode=1;});
