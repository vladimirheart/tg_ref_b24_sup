/* Actual task page and assets. All reads and writes are isolated API doubles. */
const fs=require('node:fs'),path=require('node:path'),http=require('node:http'),assert=require('node:assert/strict');
const root=path.resolve(__dirname,'..'),assets=path.join(root,'spring-panel/src/main/resources/static');
const capture=path.join(root,'spring-panel/target/task-card-rendered/tasks.html'),out=path.join(root,'spring-panel/target/task-chat-pagination-qa');
async function main(){
 fs.mkdirSync(out,{recursive:true});assert(fs.existsSync(capture));
 const server=http.createServer((req,res)=>{
  const url=new URL(req.url,'http://localhost'),file=url.pathname==='/tasks'?capture:path.resolve(assets,'.'+url.pathname);
  if((file!==capture&&!file.startsWith(assets+path.sep))||!fs.existsSync(file)||!fs.statSync(file).isFile()){res.writeHead(404);return res.end('{}');}
  res.setHeader('Content-Type',({'.html':'text/html; charset=utf-8','.css':'text/css','.js':'application/javascript','.svg':'image/svg+xml','.woff2':'font/woff2'})[path.extname(file)]||'application/octet-stream');fs.createReadStream(file).pipe(res);
 });
 await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));const origin='http://127.0.0.1:'+server.address().port;
 const {chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright');const browser=await chromium.launch({headless:true,executablePath:process.env.CHROMIUM_PATH}),report=[];
 try{
  for(const theme of ['light','dark'])for(const width of [390,1440])for(const administrator of [false,true]){
   console.log(`Checking ${theme} ${width} admin=${administrator}`);
   const context=await browser.newContext({viewport:{width,height:900},colorScheme:theme,reducedMotion:'reduce'});
   await context.addInitScript(theme=>{localStorage.setItem('iguana:theme',theme);localStorage.setItem('sidebarPinned','1');},theme);
   const messages=Array.from({length:65},(_,n)=>({id:n+1,author:(n+1)%2===0?'anna':'victor',html:`<p>Сообщение ${n+1}</p><p>Подробности проверки сообщения и согласования задачи.</p>`,created_at:'2026-12-08T08:00:00Z'}));
   const task={id:'41',title:'Проверить порционную загрузку чата',display_no:'DL_41',body_html:'<p>Описание задачи</p>',creator:'anna',assignee:'anna',co:['victor'],watchers:[],status:'В работе',projects:[],tags:[],history:[],events:[]};
   const visible=item=>({...item,can_edit:administrator||item.author==='anna'});
   let page,failNext=false,slow=false,olderCalls=[],patches=[],anchorY=null;
   const errors=[],missing=[];
   await context.route('**/*',async route=>{
    const req=route.request(),url=new URL(req.url());if(url.origin!==origin)return route.abort();
    if(!url.pathname.startsWith('/api/'))return route.continue();
    if(url.pathname==='/api/panel-users/profile')return route.fulfill({json:{userId:url.searchParams.get('userId')||'1',username:url.searchParams.get('username')||'anna',fullName:url.searchParams.get('username')==='victor'?'Виктор Крюков':'Анна Смирнова',serverTime:new Date().toISOString(),phones:[]}});
    if(url.pathname==='/api/shared-work/context')return route.fulfill({json:{canCreateTask:true,canCreateProject:true,systemAdmin:administrator}});
    if(/\/access$/.test(url.pathname))return route.fulfill({json:{kind:'TASK',id:url.pathname.includes('/42/')?'42':'41',canWrite:true,canManage:true,members:[]}});
    if(url.pathname==='/api/projects')return route.fulfill({json:{items:[]}});
    if(url.pathname==='/api/tasks')return route.fulfill({json:{items:[task],page:1,page_size:20,total:1}});
    if(url.pathname==='/api/tasks/41')return route.fulfill({json:{...task,comments:messages.slice(-20).map(visible),comments_has_more:messages.length>20,comments_before_id:String(messages.at(-20)?.id||messages[0].id)}});
    if(url.pathname==='/api/tasks/42')return route.fulfill({json:{...task,id:'42',title:'Другая задача',comments:[{id:901,author:'anna',html:'<p>Только другая задача</p>',created_at:'2026-12-08T09:00:00Z',can_edit:true}],comments_has_more:false}});
    if(url.pathname==='/api/tasks/41/comments'&&req.method()==='GET'){
     const cursor=Number(url.searchParams.get('before_id'));olderCalls.push(cursor);
     if(olderCalls.length===1)anchorY=(await page.locator('[data-comment-id="46"]').boundingBox()).y;
     await new Promise(resolve=>setTimeout(resolve,slow?1000:180));
     if(failNext){failNext=false;return route.fulfill({status:503,json:{error:'Временная ошибка'}});}
     const prior=messages.filter(item=>item.id<cursor),items=prior.slice(-20).map(visible);
     return route.fulfill({json:{items,hasMore:prior.length>20,beforeId:items.length?String(items[0].id):null}});
    }
    if(/\/api\/tasks\/41\/comments\/\d+$/.test(url.pathname)&&req.method()==='PATCH'){
     const id=Number(url.pathname.split('/').at(-1)),item=messages.find(item=>item.id===id),body=req.postDataJSON();
     assert(administrator||item.author==='anna');assert.equal(body.expectedHtml,item.html);item.html=body.html;patches.push(id);return route.fulfill({json:{ok:true,item:visible(item)}});
    }
    if(url.pathname==='/api/tasks/41/comments'&&req.method()==='POST'){
     const form=await new Request(req.url(),{method:'POST',headers:req.headers(),body:req.postDataBuffer()}).formData();
     const item={id:66,author:'anna',html:form.get('html'),created_at:'2026-12-08T09:00:00Z'};messages.push(item);return route.fulfill({json:{ok:true,item:visible(item)}});
    }
    assert.equal(req.method(),'GET','Unrelated mutation '+url.pathname);return route.fulfill({json:[]});
   });
   page=await context.newPage();page.setDefaultTimeout(10000);page.on('pageerror',error=>errors.push(error.message));
   page.on('response',response=>{if(response.status()===404&&/\.(js|css)(\?|$)/.test(response.url()))missing.push(response.url());});
   await page.goto(origin+'/tasks#task=41',{waitUntil:'networkidle'});await page.locator('#taskModal').waitFor({state:'visible'});await page.locator('#saveTaskBtn:enabled').waitFor();
   assert.equal(await page.locator('#taskAttachmentsDisclosure').getAttribute('open'),null);
   assert.equal(await page.locator('#attachTaskFileBtn').getAttribute('aria-label'),'Прикрепить файлы');
   assert(!await page.locator('#taskModal').innerText().then(text=>text.includes('Можно перетащить файл сюда')));
   if(width<1100)await page.locator('[data-task-pane-tab="chat"]').click();
   await page.waitForTimeout(100);assert.equal(olderCalls.length,0,'Opening the task never preloads history');
   assert.equal(await page.locator('#comments [data-comment-id]').count(),20);
   assert.equal(await page.locator('#comments [data-edit-task-comment]').count(),administrator?20:10);
   assert(await page.locator('#comments').evaluate(node=>node.scrollTop>=node.scrollHeight-node.clientHeight-2),'Initial page shows newest message');
   await page.locator('#commentEditor').fill('Черновик сохранён при подгрузке');
   const upward=async()=>{await page.locator('#comments').hover();await page.mouse.wheel(0,-5000);};
   await upward();await page.waitForFunction(()=>document.querySelectorAll('#comments [data-comment-id]').length===40);
   assert.equal(olderCalls.length,1);const after=(await page.locator('[data-comment-id="46"]').boundingBox()).y;assert(Math.abs(after-anchorY)<4,'Prepending preserves the reading anchor');
   assert.equal(await page.locator('#commentEditor').innerText(),'Черновик сохранён при подгрузке');
   failNext=true;await upward();await page.locator('[data-task-comments-retry]').waitFor();assert.equal(await page.locator('#comments [data-comment-id]').count(),40);
   await page.locator('[data-task-comments-retry]').click();await page.waitForFunction(()=>document.querySelectorAll('#comments [data-comment-id]').length===60);
   await upward();await page.waitForFunction(()=>document.querySelectorAll('#comments [data-comment-id]').length===65);
   const calls=olderCalls.length;await upward();await page.waitForTimeout(100);assert.equal(olderCalls.length,calls,'End of history makes no more requests');
   const ids=await page.locator('#comments [data-comment-id]').evaluateAll(nodes=>nodes.map(node=>Number(node.dataset.commentId)));assert.deepEqual(ids,Array.from({length:65},(_,n)=>n+1));
   await page.locator('#commentEditor').fill('');const editId=administrator?65:64;
   await page.locator(`[data-edit-task-comment="${editId}"]`).click();await page.locator('#commentEditor').fill('Исправленное сообщение');await page.locator('#sendCommentBtn').click();
   await page.waitForFunction(()=>document.getElementById('taskCommentEditState').hidden);await page.locator('#sendCommentBtn:enabled').waitFor();
   assert.deepEqual(patches,[editId]);assert.equal(await page.locator('#comments [data-comment-id]').count(),65,'Editing retains already loaded older pages');
   await page.locator('#commentEditor').fill('Новое сообщение');await page.locator('#sendCommentBtn').click();await page.locator('[data-comment-id="66"]').waitFor();await page.locator('#sendCommentBtn:enabled').waitFor();
   assert.equal(await page.locator('#comments [data-comment-id]').count(),66);
   await page.screenshot({path:path.join(out,`${theme}-${width}-${administrator?'admin':'author'}.png`)});
   await page.reload({waitUntil:'networkidle'});await page.waitForFunction(()=>document.querySelectorAll('#comments [data-comment-id]').length===20);
   if(width<1100)await page.locator('[data-task-pane-tab="chat"]').click();
   slow=true;const oldReads=olderCalls.length;await upward();
   const deadline=Date.now()+5000;while(olderCalls.length===oldReads&&Date.now()<deadline)await page.waitForTimeout(20);
   assert(olderCalls.length>oldReads,'Upward scrolling starts the pending history request');
   await page.evaluate(()=>{location.hash='#task=42';});await page.locator('[data-comment-id="901"]').waitFor({state:'attached'});
   if(width<1100)await page.locator('[data-task-pane-tab="chat"]').click();
   await page.locator('[data-comment-id="901"]').waitFor();await page.waitForTimeout(1100);
   assert.equal(await page.locator('#comments [data-comment-id]').count(),1,'Late previous-task responses are ignored');
   assert.deepEqual(errors,[]);assert.deepEqual(missing,[]);report.push({theme,width,administrator,olderCalls,patches,errors,missing});await context.close();
  }
  fs.writeFileSync(path.join(out,'report.json'),JSON.stringify(report,null,2));console.log('GREEN: '+report.length+' chat scenarios');
 }finally{await browser.close();await new Promise(resolve=>server.close(resolve));}
}
main().catch(error=>{console.error(error);process.exitCode=1;});
