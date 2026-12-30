/* Isolated browser checks: actual passport fragments/runtime, loopback fixture API only. */
const assert = require('node:assert/strict');
const fs = require('node:fs'), path = require('node:path'), http = require('node:http');
const root = path.resolve(__dirname, '..'), assets = path.join(root, 'spring-panel/src/main/resources/static');
const output = path.join(root, 'spring-panel/target/passport-overview-qa');
const fragment = name => fs.readFileSync(path.join(root, 'spring-panel/src/main/resources/templates/passports/fragments', name + '.html'), 'utf8').replace(/<\/?th:block[^>]*>/g, '');
const runtime = name => `<script src="/js/${name}.js"></script>`;
const fixture = `<!doctype html><html lang="ru"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<link rel="stylesheet" href="/vendor/bootstrap/5.3.3/bootstrap.min.css"><link rel="stylesheet" href="/vendor/bootstrap-icons/1.10.5/bootstrap-icons.css"><link rel="stylesheet" href="/css/style.css"><link rel="stylesheet" href="/css/app.css"><link rel="stylesheet" href="/css/passport-ui-polish.css"><link rel="stylesheet" href="/css/passport-documents.css"></head>
<body class="passport-detail-page" data-ui-page="passports"><main class="container-fluid passport-workspace-shell p-3"><button id="overviewTab">Обзор</button><button id="networkTab">IT и сеть</button>
${fragment('detail-overview')}${fragment('detail-network')}${fragment('detail-edit')}${fragment('detail-documents')}</main>
${['equipment-media-runtime','passport-status-presentation','passport-detail-core-runtime','passport-detail-editor-runtime','passport-detail-network-runtime','passport-documents-runtime'].map(runtime).join('')}
<script>
window.alert=window.confirm=window.prompt=()=>{throw Error('Native browser dialog is forbidden');};
let passport={id:17,department:'Объект',network:'192.0.2.0/24',network_provider:'Провайдер до изменения',network_contract_number:'123',network_connection_params:'Исходные параметры',equipment:[],photos:[],schedule:[]};
const core=PassportDetailCoreRuntime.mount({equipmentCatalog:[]});
const network=PassportDetailNetworkRuntime.mount({getPassport:()=>passport,coreRuntime:core});network.renderNetwork();
const editor=PassportDetailEditorRuntime.mount({getPassport:()=>passport,setPassport:value=>passport=value,getPassportId:()=>17,csrfToken:'fixture-token',coreRuntime:core,refreshWorkspace:()=>network.renderNetwork()});editor.bindEvents();
const documents=PassportDocumentsRuntime.mount({passportId:17,csrfToken:'fixture-token'});documents.loadNotes();
for(const name of ['overview','network'])document.getElementById(name+'Tab').onclick=()=>document.querySelectorAll('[data-passport-panel]').forEach(p=>p.classList.toggle('is-active',p.dataset.passportPanel===name));
</script></body></html>`;
const mime = { '.js':'application/javascript', '.css':'text/css', '.woff2':'font/woff2' };
async function main() {
  fs.mkdirSync(output, { recursive:true });
  const server = http.createServer((req,res) => {
    const url = new URL(req.url,'http://localhost');
    if(url.pathname==='/') {res.setHeader('Content-Type','text/html; charset=utf-8');res.end(fixture);return;}
    const file=path.resolve(assets,url.pathname.slice(1));
    if(!file.startsWith(assets+path.sep)||!fs.existsSync(file)||!fs.statSync(file).isFile()){res.writeHead(404);res.end();return;}
    res.setHeader('Content-Type',mime[path.extname(file)]||'application/octet-stream');fs.createReadStream(file).pipe(res);
  });
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
  const origin='http://127.0.0.1:'+server.address().port;
  const {chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright');
  const browser=await chromium.launch({headless:true,...(process.env.PLAYWRIGHT_BROWSER_EXECUTABLE?{executablePath:process.env.PLAYWRIGHT_BROWSER_EXECUTABLE}:{})});
  const report=[];
  try {
    for(const width of [320,1440,3440]) for(const theme of ['light','dark']) {
      const page=await browser.newPage({viewport:{width,height:1000}}), errors=[];
      page.on('pageerror',error=>errors.push(error.message));
      let documentLists=0, failNote=true, failProvider=true, providerWrites=0, sequence=20;
      const rows=Array.from({length:7},(_,i)=>({id:`00000000-0000-4000-8000-${String(i+1).padStart(12,'0')}`,revision:1,title:'Заметка '+i,
        category:'Заметка',description:'Две строки\n<script>window.xss=true</script>',fields:{},actor:'Автор заметки',changed_at:'2026-12-24T10:00:00Z',action:'create'}));
      await page.route('**/*',async route=>{
        const request=route.request(), url=new URL(request.url());
        assert.equal(url.origin,origin,'Fixture must never call the live panel or external services');
        if(!url.pathname.startsWith('/api/')) return route.continue();
        const base='/api/object_passports/17/documents';
        if(url.pathname===base+'/notes') {
          const before=url.searchParams.get('before'), start=before?rows.findIndex(x=>x.id===before)+1:0;
          const items=rows.slice(start,start+5), more=start+5<rows.length;
          return route.fulfill({json:{success:true,items,has_more:more,next_cursor:more?items.at(-1).id:'',can_edit:true}});
        }
        if(url.pathname===base&&request.method()==='GET'){documentLists++;return route.fulfill({json:{success:true,items:[],total:0,can_edit:true}});}
        if(url.pathname==='/api/object_passports/17'&&request.method()==='PUT') {
          providerWrites++;assert.equal(request.headers()['x-xsrf-token'],'fixture-token');
          if(failProvider){failProvider=false;return route.fulfill({status:503,json:{error:'Временная ошибка сохранения'}});}
          const patch=request.postDataJSON(); assert(!Object.hasOwn(patch,'network'),'Saving provider must preserve internal network');
          return route.fulfill({json:{success:true,passport:await page.evaluate(p=>({...passport,...p}),patch)}});
        }
        if(request.method()==='POST'&&url.pathname.endsWith('/archive')) {
          const id=url.pathname.split('/').at(-2), index=rows.findIndex(x=>x.id===id);assert(index>=0);rows.splice(index,1);
          return route.fulfill({json:{success:true}});
        }
        if(request.method()==='POST') {
          assert.equal(request.headers()['x-xsrf-token'],'fixture-token');
          const raw=request.postDataBuffer().toString('utf8'), match=raw.match(/name="metadata"\r\n\r\n([\s\S]*?)\r\n--/);assert(match);
          const data=JSON.parse(match[1]);assert.equal(data.category,'Заметка');
          if(failNote){failNote=false;return route.fulfill({status:500,json:{message:'Заметка не сохранена: проверка повторной попытки'}});}
          if(url.pathname.endsWith('/revisions')) {
            const id=url.pathname.split('/').at(-2), item=rows.find(x=>x.id===id);assert.equal(data.base_revision,item.revision);Object.assign(item,data,{revision:item.revision+1});
          } else rows.unshift({...data,id:`00000000-0000-4000-8000-${String(sequence++).padStart(12,'0')}`,revision:1,actor:'Автор',changed_at:'2026-12-24T10:01:00Z',action:'create'});
          return route.fulfill({json:{success:true}});
        }
        throw Error('Unexpected fixture request: '+request.method()+' '+url.pathname);
      });
      await page.goto(origin);await page.locator('.passport-note').first().waitFor();
      assert.equal(await page.locator('#passportEditLayer').evaluate(node=>getComputedStyle(node).position),'fixed','Use actual production passport styles');
      await page.evaluate(t=>document.documentElement.dataset.bsTheme=t,theme);
      assert.equal(await page.locator('.passport-note').count(),5);assert.equal(documentLists,0);
      await page.locator('[data-note-more]').click();await page.waitForFunction(()=>document.querySelectorAll('.passport-note').length===7);
      assert.equal(await page.evaluate(()=>window.xss),undefined);
      await page.locator('[data-note-create]').click();
      const form=page.locator('#passportDocumentForm');await form.locator('[name="title"]').fill('Новая заметка');await form.locator('[name="description"]').fill('Настроить резервный канал\nПозвонить провайдеру');
      await form.locator('[data-document-save]').click();await form.locator('[data-document-error]').filter({hasText:'не сохранена'}).waitFor();
      assert.equal(await form.locator('[name="title"]').inputValue(),'Новая заметка');
      await form.locator('[data-document-save]').click();await page.locator('#passportDocumentEditor').waitFor({state:'hidden'});
      await page.locator('.passport-note').filter({hasText:'Новая заметка'}).waitFor();assert.equal(documentLists,0);
      await page.reload();await page.locator('.passport-note').filter({hasText:'Новая заметка'}).waitFor();
      await page.locator('.passport-note').filter({hasText:'Новая заметка'}).getByRole('button',{name:'Изменить заметку',exact:true}).click();
      await form.locator('[name="description"]').fill('Обновлено');await form.locator('[data-document-save]').click();await page.locator('#passportDocumentEditor').waitFor({state:'hidden'});
      await page.locator('.passport-note').filter({hasText:'Обновлено'}).waitFor();
      if(width!==1440)await page.screenshot({path:path.join(output,`overview-${width}-${theme}.png`),fullPage:true});
      await page.locator('.passport-note').filter({hasText:'Новая заметка'}).getByRole('button',{name:'Убрать заметку в архив'}).click();await page.waitForFunction(()=>!document.querySelector('[data-note-list]').textContent.includes('Новая заметка'));
      await page.locator('#networkTab').click();await page.getByRole('button',{name:'Изменить подключение провайдера'}).click();
      await page.locator('[data-passport-edit-panel="provider"].is-active').waitFor();
      try {
        await page.waitForFunction(()=>{const r=document.querySelector('[data-passport-edit-tab="provider"]').getBoundingClientRect();return r.left>=0&&r.right<=innerWidth;},{},{timeout:3000});
      } catch(error) {
        console.error(JSON.stringify(await page.evaluate(()=>{const b=document.querySelector('[data-passport-edit-tab="provider"]'),n=b.parentElement;return{button:b.getBoundingClientRect().toJSON(),nav:n.getBoundingClientRect().toJSON(),scrollLeft:n.scrollLeft,scrollWidth:n.scrollWidth,innerWidth};})));
        throw error;
      }
      const provider=page.locator('#passportEditField-network_provider');await provider.fill('Новый провайдер');
      await page.locator('#passportEditField-network_connection_params').fill('Новые параметры');
      await page.locator('#passportEditSave').click();await page.locator('#passportEditStatus').filter({hasText:'Временная ошибка'}).waitFor();assert.equal(await provider.inputValue(),'Новый провайдер');
      if(width===320)await page.screenshot({path:path.join(output,`provider-${theme}.png`),fullPage:true});
      await page.locator('#passportEditSave').click();await page.locator('#passportEditLayer').waitFor({state:'hidden'});
      assert((await page.locator('#passportProviderNetwork').textContent()).includes('Новый провайдер'));
      assert.equal(await page.evaluate(()=>passport.network),'192.0.2.0/24');assert.equal(providerWrites,2);
      await page.getByRole('button',{name:'Изменить подключение провайдера'}).click();await page.locator('#passportEditField-network_connection_params').fill('');await page.locator('#passportEditSave').click();await page.locator('#passportEditLayer').waitFor({state:'hidden'});
      assert.equal(await page.locator('#passportNetworkTechnicalDetails').isVisible(),false);
      assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>innerWidth),false);assert.deepEqual(errors,[]);
      report.push({width,theme,notes:'create/reload/edit/archive/pagination/error-retry',provider:'direct-edit/save/clear/error-retry',errors});await page.close();
    }
    fs.writeFileSync(path.join(output,'report.json'),JSON.stringify(report,null,2));console.log(JSON.stringify({status:'GREEN',scenarios:report.length}));
  } finally {await browser.close();await new Promise(resolve=>server.close(resolve));}
}
main().catch(error=>{console.error(error);process.exitCode=1;});
