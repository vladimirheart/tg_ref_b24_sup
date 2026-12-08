/* Actual Thymeleaf capture + production assets; API traffic stays on loopback fixtures. */
const fs=require('node:fs'),path=require('node:path'),http=require('node:http'),assert=require('node:assert/strict');
const root=path.resolve(__dirname,'..'),assets=path.join(root,'spring-panel/src/main/resources/static');
const capture=path.join(root,'spring-panel/target/dialog-layout-qa/dialogs.html'),out=path.join(root,'spring-panel/target/dialog-rail-controls-qa');
const raw='3350bdc8-8a87-3b53-8047-bdc3eb89954a',pub='a'.repeat(32);
async function main(){
 fs.mkdirSync(out,{recursive:true});assert(fs.existsSync(capture),'Render DialogsControllerWebMvcTest first');
 const server=http.createServer((req,res)=>{
  const url=new URL(req.url,'http://localhost'),file=url.pathname==='/dialogs'?capture:path.resolve(assets,'.'+url.pathname);
  if((file!==capture&&!file.startsWith(assets+path.sep))||!fs.existsSync(file)||!fs.statSync(file).isFile()){res.writeHead(404);return res.end('{}');}
  const ext=path.extname(file);res.setHeader('Content-Type',({'.html':'text/html; charset=utf-8','.js':'application/javascript','.css':'text/css','.svg':'image/svg+xml','.woff2':'font/woff2'})[ext]||'application/octet-stream');
  if(['.html','.js','.css'].includes(ext))res.end(fs.readFileSync(file,'utf8').replaceAll('\r\n','\n'));else fs.createReadStream(file).pipe(res);
 });
 await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));const origin='http://127.0.0.1:'+server.address().port;
 const {chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright');const report=[];
 try{
  for(const engine of ['edge','chromium']){
   if(process.env.QA_ENGINE&&process.env.QA_ENGINE!==engine)continue;
   const browser=await chromium.launch({headless:true,executablePath:engine==='edge'?'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe':process.env.CHROMIUM_PATH});
   try{for(const theme of ['light','dark'])for(const width of [1600,1100,768,390]){
    if((process.env.QA_THEME&&process.env.QA_THEME!==theme)||(process.env.QA_WIDTH&&Number(process.env.QA_WIDTH)!==width))continue;
    console.log(`Checking ${engine} ${theme} ${width}`);
    const height=900,context=await browser.newContext({viewport:{width,height},colorScheme:theme,hasTouch:width===390,reducedMotion:'reduce'}),page=await context.newPage();
    const errors=[],writes=[];page.on('pageerror',e=>errors.push(e.message));
    await context.addInitScript(theme=>{localStorage.setItem('iguana:theme',theme);localStorage.setItem('iguana:theme-palette','north');},theme);
    const owner={userId:'1234',ticketId:raw,ticketPublicId:pub,businessId:'11',scopeKind:'BUSINESS'};
    const item={ticketId:raw,ticketPublicId:pub,businessId:11,scopeKind:'BUSINESS',requestNumber:'20261208-001',userId:1234,
     clientName:'Клиент',username:'client',city:'Москва',locationName:'Кафе',business:'Блинбери',channelId:3,channelName:'Telegram',
     status:'open',statusKey:'waiting_operator',statusLabel:'Ожидает оператора',rawResponsible:'operator',responsible:'Оператор',problem:'Проверка разметки',
     createdAt:'2026-12-08T08:00:00Z',createdDate:'2026-12-08',createdTime:'11:00'};
    await context.route('**/*',route=>{
     const req=route.request(),url=new URL(req.url());if(url.origin!==origin)return route.abort();
     if(!url.pathname.startsWith('/api/'))return route.continue();
     if(url.pathname==='/api/dialogs/query')return route.fulfill({json:{success:true,dialogs:[item],pagination:{page:1,page_size:20,total_items:1,total_pages:1},
      summary:{totalTickets:1},my_dialogs:{new:[],unanswered:[],in_work:[item],counts:{in_work:1}},sla_orchestration:{tickets:{}}}});
     if(url.pathname==='/api/dialog-ticket')return route.fulfill({json:{success:true,summary:item,history:[{id:1,sender:'client',message:'Проверка',sentAt:item.createdAt}],categories:[]}});
     if(url.pathname==='/api/operator-dialog-unread')return route.fulfill({json:{items:[{ticketPublicId:pub,unreadCount:'2',latestId:'2'}]}});
     if(url.pathname==='/api/operator-dialogs/'+pub+'/internal-messages')return route.fulfill({json:{owner,canWrite:true,messages:[1,2].map(n=>({id:String(n),authorId:'2',author:'other',authorName:'Другой сотрудник',body:'Внутреннее сообщение '+n,createdAt:item.createdAt}))}});
     if(url.pathname==='/api/operator-dialogs/'+pub+'/internal-messages/read'){assert.equal(req.postDataJSON().ticketId,raw);return route.fulfill({json:{success:true}});}
     if(req.method()!=='GET'){writes.push(url.pathname);assert(['/api/dialogs/triage-preferences','/api/dialogs/workspace-telemetry'].includes(url.pathname),'Unexpected mutation '+url.pathname);}
     return route.fulfill({json:{success:true,items:[],participants:[],operators:[],preferences:{},available:false}});
    });
    try{
     await page.goto(origin+'/dialogs',{waitUntil:'networkidle'});
     await page.locator('#dialogsTable tbody tr[data-ticket-id="'+raw+'"] [data-column-key="client"]').dblclick();
     await page.locator('#dialogDetailsHistory .chat-message-body').first().waitFor();
     const trigger=page.locator('#dialogInternalToggle'),tip=page.locator('#uiEllipsisRevealTooltip'),chat=page.locator('#dialogInternalChat');
     const hoverTooltip=async icon=>{
      await icon.scrollIntoViewIfNeeded();await page.mouse.move(0,0);
      await page.evaluate(()=>new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve))));
      await icon.hover();await tip.waitFor();
     };
     await hoverTooltip(trigger);assert.equal(await tip.innerText(),'Внутренний чат');
     const colors=await tip.evaluate(el=>{const s=getComputedStyle(el);return [s.backgroundColor,s.color,s.borderColor];});
     await trigger.click();assert(await tip.isHidden(),'Click must dismiss the internal-chat tooltip');
     await chat.locator('textarea:enabled').waitFor();
     const accent=await chat.evaluate(el=>{const s=getComputedStyle(el);return {layers:(s.backgroundImage.match(/linear-gradient/g)||[]).length,left:s.borderLeftWidth,right:s.borderRightWidth,size:s.backgroundSize};});
     assert.equal(accent.layers,4);assert.equal(accent.left,'3px');assert.equal(accent.right,'3px');
     assert(accent.size.split(',').slice(0,4).every(s=>s.trim()==='25% 2px'),'Each gradient covers a quarter of its edge: '+JSON.stringify(accent));
     await chat.locator('[data-internal-close]').click();await page.waitForFunction(()=>!document.querySelector('#dialogInternalChat').open);
     for(const selector of ['#dialogReplyEmojiTrigger','[data-template-toggle="question"]','#dialogReplyMediaTrigger','#dialogReplySendModeControl [data-dialog-send-mode-toggle]']){
      const icon=page.locator(selector);await hoverTooltip(icon);
      assert.deepEqual(await tip.evaluate(el=>{const s=getComputedStyle(el);return [s.backgroundColor,s.color,s.borderColor];}),colors,'Composer tooltips share one palette');
      assert.equal(await icon.getAttribute('title'),null);assert.equal(await icon.getAttribute('data-tooltip'),null);
     }
     const emoji=page.locator('#dialogReplyEmojiTrigger');await emoji.click();assert(await tip.isHidden(),'Emoji click dismisses tooltip');
     await page.locator('#dialogEmojiList [data-emoji-value]').first().click();
     assert((await page.locator('#dialogReplyText').inputValue()).length>0,'Emoji insertion is retained');
     await emoji.click();
     const rail=page.locator('#dialogDetailsRail'),handle=page.locator('#dialogDetailsRailResizeHandle');
     const measure=()=>rail.evaluate(el=>({width:el.getBoundingClientRect().width,base:parseFloat(getComputedStyle(el).getPropertyValue('--dialog-rail-default-width')),layout:el.parentElement.clientWidth}));
     const initial=await measure();
     if(width>=992){
      await handle.waitFor();const bounds=await handle.boundingBox();
      assert(bounds.x>=(await rail.boundingBox()).x,'Resize hit area must not cover the history scrollbar');
      await page.mouse.move(bounds.x+bounds.width/2,bounds.y+bounds.height/2);await page.mouse.down();
      await page.mouse.move(12,bounds.y+bounds.height/2,{steps:10});await page.mouse.up();
      let state=await measure();assert(Math.abs(state.width-2*initial.base)<=1,'Drag must clamp at twice the default width');
      assert.equal(await page.locator('html').evaluate(el=>el.classList.contains('resizing')),false);
      await handle.focus();await handle.press('Home');
      const homeState=await rail.evaluate(el=>({width:el.getBoundingClientRect().width,style:el.style.cssText,flex:getComputedStyle(el).flex,transition:getComputedStyle(el).transition,min:getComputedStyle(el).minWidth,active:document.activeElement?.id,aria:document.getElementById('dialogDetailsRailResizeHandle').getAttribute('aria-valuenow')}));
      assert.equal(Math.round(homeState.width),Number(await handle.getAttribute('aria-valuemin')),JSON.stringify(homeState));
      await handle.press('End');assert.equal(Math.round((await measure()).width),Number(await handle.getAttribute('aria-valuemax')));
      await handle.press('ArrowRight');assert((await measure()).width<2*initial.base);
      await handle.press('ArrowLeft');assert((await measure()).width<=2*initial.base+1);
      await handle.dblclick();assert(Math.abs((await measure()).width-initial.base)<=1,'Double click restores default width');
      if(width===1600){
       await handle.focus();await handle.press('End');await page.setViewportSize({width:1100,height});
       await page.waitForFunction(()=>{const r=document.querySelector('#dialogDetailsRail'),h=document.querySelector('#dialogDetailsRailResizeHandle');return Number(h.getAttribute('aria-valuenow'))<=2*parseFloat(getComputedStyle(r).getPropertyValue('--dialog-rail-default-width'));});
       state=await measure();assert(state.width<=2*state.base+1);
       await page.setViewportSize({width,height});await handle.dblclick();
      }
     }else{
      assert(await handle.isHidden(),'Stacked mobile layout must not have a width drag handle');
      assert(Math.abs(initial.width-initial.layout)<=2,'Mobile rail keeps the full column width');
      if(width===390){
       await trigger.tap();assert(await tip.isHidden(),'Touch activation must not leave the tooltip open');
       await chat.locator('textarea:enabled').waitFor();await chat.locator('[data-internal-close]').tap();
      }
     }
     await page.screenshot({path:path.join(out,`${engine}-${theme}-${width}.png`)});
     assert.deepEqual(errors,[]);report.push({engine,theme,width,colors,initial,accent,errors,writes});
    }catch(error){await page.screenshot({path:path.join(out,`failure-${engine}-${theme}-${width}.png`)});throw error;}
    finally{await context.close();}
   }}finally{await browser.close();}
  }
  fs.writeFileSync(path.join(out,'report.json'),JSON.stringify(report,null,2));console.log('GREEN: '+report.length+' tooltip/rail scenarios');
 }finally{await new Promise(resolve=>server.close(resolve));}
}
main().catch(error=>{console.error(error);process.exitCode=1;});
