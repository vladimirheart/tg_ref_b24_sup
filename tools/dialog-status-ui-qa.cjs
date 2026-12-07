/* Real shared styles, status renderer and delegated tooltip. Loopback fixtures only. */
'use strict';
const fs=require('node:fs'),path=require('node:path'),http=require('node:http'),assert=require('node:assert/strict');
const root=path.resolve(__dirname,'..'),assets=path.join(root,'spring-panel/src/main/resources/static');
const out=path.join(root,'spring-panel/target/dialog-status-ui-qa');fs.mkdirSync(out,{recursive:true});
const states=[['new','Новый'],['waiting_operator','Ожидает ответа оператора'],['waiting_client','Ожидает ответа клиента'],['closed','Закрыт'],['auto_closed','Закрыт автоматически'],['auto_processing','В автоматической обработке'],['future_state','Нужна проверка']];
const html=`<!doctype html><html lang="ru"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<link rel="stylesheet" href="/vendor/bootstrap/5.3.3/bootstrap.min.css"><link rel="stylesheet" href="/vendor/bootstrap-icons/1.10.5/bootstrap-icons.css">
<link rel="stylesheet" href="/css/style.css"><link rel="stylesheet" href="/css/app.css"><script src="/js/ui-preferences.js"></script><script src="/js/theme.js"></script></head>
<body data-ui-page="dialogs" data-ui-visual="neutral-ops"><main style="padding:24px;max-width:1000px;margin:auto"><h1 class="page-title">Диалоги</h1>
<div class="card"><div class="card-body"><table class="table dialog-table"><thead><tr><th>Обращение</th><th>Клиент</th><th>Статус</th><th>Канал</th></tr></thead><tbody id="rows"></tbody></table></div></div><button id="outside" class="btn btn-outline-primary">Фильтры</button>
<span data-ui-ellipsis-reveal id="short">Текст</span><span data-ui-ellipsis-reveal id="long" tabindex="0" style="display:block;width:70px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">Полное описание проблемы клиента</span></main>
<script src="/js/common.js"></script><script src="/js/dialogs-presentation-runtime.js"></script><script src="/js/dialogs-actions-runtime.js"></script><script src="/js/ellipsis-reveal.js"></script>
<script>window.presentation=DialogsPresentationRuntime.createRuntime(); const states=${JSON.stringify(states)};
document.querySelector('#rows').innerHTML=states.map(([key,label],i)=>'<tr data-status-key="'+key+'"><td>20261207-00'+(i+1)+'</td><td>Клиент '+(i+1)+'</td><td><div class="dialog-status-line"><span class="badge dialog-unread-count">5</span>'+presentation.renderStatusIcon(key,label)+'</div></td><td>'+presentation.renderChannelBadge('Telegram')+'</td></tr>').join('');
window.actions=DialogsActionsRuntime.createRuntime({updateStatusIcon:presentation.updateStatusIcon});</script></body></html>`;
async function main(){
 const server=http.createServer((req,res)=>{const u=new URL(req.url,'http://local');if(u.pathname==='/fixture'){res.setHeader('Content-Type','text/html;charset=utf-8');return res.end(html);}const f=path.resolve(assets,u.pathname.slice(1));if(!f.startsWith(assets+path.sep)||!fs.existsSync(f)||!fs.statSync(f).isFile()){res.writeHead(404);return res.end();}res.setHeader('Content-Type',({'.css':'text/css','.js':'application/javascript','.woff2':'font/woff2'})[path.extname(f)]||'application/octet-stream');fs.createReadStream(f).pipe(res);});
 await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));const origin='http://127.0.0.1:'+server.address().port;
 const {chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright');const browser=await chromium.launch({headless:true,executablePath:process.env.CHROMIUM_PATH});const report=[];
 try{for(const theme of ['light','dark'])for(const width of [1440,390]){
  const context=await browser.newContext({viewport:{width,height:800},hasTouch:width===390,isMobile:width===390,reducedMotion:'reduce'});
  await context.route('**/*',r=>new URL(r.request().url()).origin===origin?r.continue():r.abort());const page=await context.newPage(),errors=[];
  page.on('pageerror',e=>errors.push(e.message));page.on('response',r=>{if(r.status()>=400)errors.push(r.url());});
  await page.goto(origin+'/fixture');await page.evaluate(theme=>{ThemeRuntime.setPalette('neo');ThemeRuntime.setTheme(theme);},theme);await page.evaluate(()=>document.fonts.ready);
  const badges=page.locator('.dialog-status-badge');assert.equal(await badges.count(),7);
  const styles=await badges.evaluateAll(nodes=>nodes.map(n=>({glyph:getComputedStyle(n,'::before').content,background:getComputedStyle(n).backgroundColor,border:getComputedStyle(n).borderTopWidth,width:n.getBoundingClientRect().width,hidden:n.firstElementChild.getBoundingClientRect().width,name:n.getAttribute('aria-label')})));
  assert.equal(new Set(styles.map(s=>s.glyph)).size,7,'Statuses remain distinct without color');
  for(const s of styles){assert.equal(s.background,'rgba(0, 0, 0, 0)');assert.equal(s.border,'0px');assert(s.hidden<=1);assert(s.width>=(width===390?44:30),JSON.stringify({theme,width,styles}));}
  assert(await page.evaluate(()=>document.fonts.check('18px bootstrap-icons')),'Icon font available');
  const badge=badges.first(),tip=page.locator('#uiEllipsisRevealTooltip');
  await badge.focus();await tip.waitFor({state:'visible'});assert.equal(await tip.innerText(),'Новый');
  await page.keyboard.press('Escape');assert(await tip.isHidden());
  await badge.evaluate(n=>n.blur());await badge.focus();
  await page.evaluate(()=>actions.updateRowStatus(document.querySelector('#rows tr'),'pending','Ожидает ответа оператора','waiting_operator',5));
  assert.equal(await badge.getAttribute('aria-label'),'Ожидает ответа оператора');assert.equal(await tip.innerText(),'Ожидает ответа оператора');
  assert(await badge.evaluate(n=>document.activeElement===n),'Status updates preserve keyboard focus');
  assert.equal(await page.locator('#rows tr').first().locator('.dialog-unread-count').innerText(),'5','Unread count is separate');
  await page.locator('#outside').focus();assert(await tip.isHidden());
  await page.locator('#short').hover();assert(await tip.isHidden(),'Short ellipsis text does not create noise');
  await page.locator('#long').focus();assert.equal(await tip.innerText(),'Полное описание проблемы клиента');
  await page.locator('#outside').focus();
  if(width===390){await badge.tap();assert(await tip.isVisible(),'Touch reveals status');await page.locator('#outside').tap();assert(await tip.isHidden());}
  else{await badge.hover();assert(await tip.isVisible());}
  const bounds=await tip.boundingBox();if(bounds)assert(bounds.x>=0&&bounds.x+bounds.width<=width,'Tooltip fits viewport');
  await page.screenshot({path:path.join(out,`${theme}-${width}.png`),fullPage:true});
  await page.evaluate(()=>{const n=document.querySelector('.dialog-status-badge');presentation.updateStatusIcon(n,'future_state','<img src=x onerror=alert(1)> "Проверка"');});
  assert.equal(await badge.locator('img').count(),0,'Labels are escaped');assert.equal(await badge.getAttribute('aria-label'),'<img src=x onerror=alert(1)> "Проверка"');
  const configured=await page.evaluate(()=>{
    const box=document.createElement('div');box.innerHTML=presentation.renderStatusIcon('closed','Закрыт',{background:'#334155',text:'#ffffff'});document.body.append(box);
    const n=box.firstElementChild,style=getComputedStyle(n),result={background:style.backgroundColor,color:style.color};box.remove();
    box.innerHTML=presentation.renderStatusIcon('closed','Закрыт',{background:'red; background-image:url(https://invalid.example/)',text:'white;display:none'});
    result.unsafeStyle=box.firstElementChild.getAttribute('style');return result;
  });
  assert.equal(configured.background,'rgb(51, 65, 85)');assert.equal(configured.color,'rgb(255, 255, 255)');assert.equal(configured.unsafeStyle,null);
  await page.evaluate(()=>showNotification('Настройки сохранены','success'));
  const popup=page.locator('.ui-notification-popup');await popup.waitFor();
  assert(await popup.evaluate(n=>getComputedStyle(n).fontFamily===getComputedStyle(document.body).fontFamily),'Root overlays use the same font as the panel');
  await popup.locator('.ui-notification-close').click();
  assert.deepEqual(errors,[]);report.push({theme,width,statuses:7,focus:true,touch:width===390,errors});await context.close();
 }fs.writeFileSync(path.join(out,'report.json'),JSON.stringify(report,null,2));console.log(JSON.stringify({scenarios:report.length,status:'GREEN'}));
 }finally{await browser.close();await new Promise(r=>server.close(r));}
}
main().catch(e=>{console.error(e);process.exitCode=1;});
