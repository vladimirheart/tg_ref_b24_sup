/* Настоящие MVC/Thymeleaf captures и production assets; только изолированные API/SSE fixtures. */
const fs=require('node:fs'),path=require('node:path'),http=require('node:http'),assert=require('node:assert/strict'),cp=require('node:child_process');
const root=path.resolve(__dirname,'..'),assets=path.join(root,'spring-panel/src/main/resources/static'),target=path.join(root,'spring-panel/target');
const out=path.join(target,'wide-workspace-sound-363-qa'),baseline=process.env.UI_BASELINE_REF;
assert(baseline&&/^[a-f0-9]{40}$/.test(baseline),'Pin UI_BASELINE_REF');
const pages={dialogs:['/dialogs','ui-338-qa/dialogs.html'],clients:['/clients','quiet-screens-rendered/clients.html'],incidents:['/incidents','quiet-screens-rendered/incidents.html'],dashboard:['/dashboard','quiet-screens-rendered/dashboard.html'],tasks:['/tasks','wide-ui-mvc/tasks/index.html'],projects:['/projects','wide-ui-mvc/projects/index.html'],settings:['/settings','wide-ui-mvc/settings/index.html'],passportList:['/object-passports','wide-ui-rendered/passports/list.html'],passportDetail:['/object-passports/42','wide-ui-rendered/passports/detail.html']};
const passport={id:42,department:'Центральная',city:'Москва',business:'БлинБери',status:'Активен',location_address:'улица Центральная, 15',equipment:[],photos:[],schedule:[]};
const fixture={success:true,items:[],data:[],settings:{},permissions:{},stats:{},summary:{},available:false,enabled:false,count:0,unreadCount:0,can_edit:true,managers:[],supervisors:[],policies:[],incidents:[]};
const streams=new Map(),oldAssets=new Map(),report={baseline,layout:[],baselineRed:[],audio:[],errors:[]};
function send(res,json){res.setHeader('Content-Type','application/json');res.end(JSON.stringify(json));}
function metric(){const main=document.querySelector('main.main-content'),r=main.getBoundingClientRect(),body=getComputedStyle(document.body);return {x:r.x,width:r.width,available:innerWidth-parseFloat(body.paddingLeft)-parseFloat(body.paddingRight),overflow:document.documentElement.scrollWidth-innerWidth,mainScroll:main.scrollWidth-main.clientWidth};}
function instrumentAudio(){
  const Native=window.AudioContext||window.webkitAudioContext;
  window.__qaAudio={tones:0,peaks:[],contexts:[],signalPeak:0};
  if(!Native)return;
  window.AudioContext=class extends Native {
    constructor(...args){super(...args);window.__qaAudio.contexts.push(this);}
    createOscillator(){const oscillator=super.createOscillator(),start=oscillator.start.bind(oscillator);oscillator.start=(...args)=>{window.__qaAudio.tones++;return start(...args);};return oscillator;}
    createGain(){const gain=super.createGain(),ramp=gain.gain.exponentialRampToValueAtTime.bind(gain.gain);
      gain.gain.exponentialRampToValueAtTime=(value,...args)=>{if(value>0.0001)window.__qaAudio.peaks.push(value);return ramp(value,...args);};
      const analyser=this.createAnalyser();analyser.fftSize=2048;gain.connect(analyser);
      const data=new Float32Array(analyser.fftSize);let remaining=60;
      const timer=setInterval(()=>{analyser.getFloatTimeDomainData(data);window.__qaAudio.signalPeak=Math.max(window.__qaAudio.signalPeak,...data.map(Math.abs));if(--remaining<=0)clearInterval(timer);},10);
      return gain;
    }
  };
}
async function main(){
  fs.mkdirSync(out,{recursive:true});
  for(const [,file]of Object.values(pages))assert(fs.existsSync(path.join(target,file)),file);
  const server=http.createServer((req,res)=>{
    const url=new URL(req.url,'http://fixture'),entry=Object.values(pages).find(([urlPath])=>url.pathname===urlPath);
    if(url.pathname==='/api/events/stream'){
      res.writeHead(200,{'Content-Type':'text/event-stream','Cache-Control':'no-cache','Connection':'keep-alive'});
      res.write('event: connected\ndata: {}\n\n');const id=req.headers['x-qa-session']||'';streams.set(id,res);req.on('close',()=>{if(streams.get(id)===res)streams.delete(id);});return;
    }
    if(entry){let html=fs.readFileSync(path.join(target,entry[1]),'utf8');if(url.searchParams.has('baseline'))html=html.replaceAll('/css/','/baseline/css/');res.setHeader('Content-Type','text/html; charset=utf-8');return res.end(html);}
    if(url.pathname==='/api/object_passports/42')return send(res,{success:true,passport});
    if(url.pathname==='/api/dashboard/data')return send(res,{...fixture,available_restaurants:['Москва, Центральная'],stats:{current:{total:0},previous:{}},time_stats:{},activity_stats:{},staff_time_stats:[],charts:{}});
    if(url.pathname==='/api/dashboard/restaurant-options')return send(res,{success:true,restaurants:['Москва, Центральная']});
    if(url.pathname==='/api/dialogs')return send(res,{...fixture,dialogs:[],total:0,page:1,pageSize:20});
    if(url.pathname.startsWith('/api/')||url.pathname.startsWith('/profile/'))return send(res,fixture);
    let relative=url.pathname.slice(1),bytes;
    if(relative.startsWith('baseline/')){
      relative=relative.slice(9);if(!oldAssets.has(relative))oldAssets.set(relative,cp.execFileSync('git',['show',baseline+':spring-panel/src/main/resources/static/'+relative],{cwd:root,maxBuffer:8*1024*1024}));bytes=oldAssets.get(relative);
    }else {const file=path.resolve(assets,relative);if(!file.startsWith(assets+path.sep)||!fs.existsSync(file)||!fs.statSync(file).isFile()){res.writeHead(404);return res.end('{}');}bytes=fs.readFileSync(file);}
    res.setHeader('Content-Type',({'.css':'text/css','.js':'application/javascript','.html':'text/html; charset=utf-8','.woff2':'font/woff2','.woff':'font/woff','.png':'image/png','.ico':'image/x-icon'})[path.extname(relative)]||'application/octet-stream');res.end(bytes);
  });
  await new Promise(resolve=>server.listen(0,'0.0.0.0',resolve));
  const port=server.address().port,origin='http://127.0.0.1:'+port,remote='http://'+(process.env.QA_LAN_IP||'10.3.44.53')+':'+port;
  const {chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright');
  let browser;
  try{
    if(!process.env.QA_AUDIO_ONLY){
      browser=await chromium.launch({headless:true,executablePath:process.env.CHROMIUM_PATH});
      const widths=process.env.QA_WIDTH?[Number(process.env.QA_WIDTH)]:[320,1440,1920,2560,3440,3840];
      const screens=process.env.QA_PAGE?[process.env.QA_PAGE]:Object.keys(pages);
      for(const screen of screens)for(const theme of ['light','dark']){
        const context=await browser.newContext({viewport:{width:3440,height:1000},colorScheme:theme,reducedMotion:'reduce'});
        await context.addInitScript(theme=>{localStorage.setItem('iguana:theme',theme);localStorage.setItem('iguana:theme-palette','north');localStorage.setItem('sidebarPinned','1');},theme);
        const page=await context.newPage(),errors=[];page.on('pageerror',e=>errors.push(e.message));
        await page.goto(origin+pages[screen][0]+(screen==='dialogs'?'?baseline':''));
        await page.addStyleTag({content:'*,*::before,*::after{transition:none!important;animation:none!important}'});
        if(screen==='dialogs'){
          const before=await page.evaluate(metric);assert(before.width<=1781&&before.available-before.width>1000,'Baseline must reproduce wide-screen gutter');report.baselineRed.push({screen,theme,...before});
          await page.goto(origin+pages[screen][0]);
        }
        if(screen==='passportDetail')await page.locator('#passportWorkspace:not(.d-none)').waitFor();
        for(const width of widths){
          await page.setViewportSize({width,height:1000});await page.addStyleTag({content:'*,*::before,*::after{transition:none!important;animation:none!important}'});
          for(const collapsed of width>991?[false,true]:[true]){
            if(width>991&&await page.evaluate(()=>document.body.classList.contains('sidebar-collapsed'))!==collapsed)await page.locator('#sidebarCollapseToggle').click();
            await page.mouse.move(width-5,5);
            await page.evaluate(()=>new Promise(r=>requestAnimationFrame(()=>requestAnimationFrame(r))));
            const m=await page.evaluate(metric);assert(Math.abs(m.width-m.available)<2,JSON.stringify({screen,theme,width,collapsed,...m}));
            assert(m.overflow<=1,JSON.stringify({screen,theme,width,...m}));
            if(width>991){const sidebar=await page.locator('#app-sidebar').boundingBox();assert(sidebar.width<=m.x+1,'Sidebar must not obscure content');}
            report.layout.push({screen,theme,width,collapsed,...m});
          }
          if([320,3440].includes(width))await page.screenshot({path:path.join(out,`${screen}-${theme}-${width}.png`),fullPage:width===320});
        }
        if(screen==='passportList'){
          await page.setViewportSize({width:1440,height:1000});await page.locator('#passportsSearchInput').fill('Адлер');assert.equal(await page.locator('[data-passport-row]:visible').count(),1);
          await page.locator('#passportsSearchInput').fill('');assert.equal(await page.locator('[data-passport-row]:visible').count(),2);
          const filter=page.locator('#passportsFiltersBtn');assert.equal(await filter.getAttribute('data-ui-tooltip'),'Фильтры');assert.equal(await filter.getAttribute('title'),null);
          await filter.click();await page.locator('#passportsFiltersModal.show').waitFor();await page.locator('#cityFilter').selectOption('Адлер');assert.equal(await page.locator('[data-passport-row]:visible').count(),1);await page.locator('#passportsApplyFiltersBtn').click();
          const button=await filter.boundingBox();assert(Math.abs(button.width-34)<1,'Canonical icon size');
        }
        if(screen==='passportDetail'){
          assert.equal(await page.locator('#passportEditLink').getAttribute('data-ui-tooltip'),'Редактировать паспорт');
          await page.locator('#passportEditLink').click();await page.locator('#passportEditLayer:not([hidden])').waitFor();
        }
        assert.deepEqual(errors,[],JSON.stringify({screen,theme,errors}));await context.close();console.log('Layout GREEN',screen,theme);
      }
      await browser.close();browser=null;
    }
    if(!process.env.QA_LAYOUT_ONLY){
      for(const [name,executablePath]of [['chromium',process.env.CHROMIUM_PATH],['edge',process.env.EDGE_PATH]]){
        if(process.env.QA_BROWSER&&process.env.QA_BROWSER!==name)continue;
        browser=await chromium.launch({headless:true,executablePath,args:['--autoplay-policy=user-gesture-required','--disable-features=PreloadMediaEngagementData,MediaEngagementBypassAutoplayPolicies']});
        for(const [originName,urlOrigin]of [['loopback',origin],['lan',remote]]){
          const context=await browser.newContext({viewport:{width:1440,height:900},reducedMotion:'reduce',extraHTTPHeaders:{'X-QA-Session':name+originName}});
          await context.addInitScript(instrumentAudio);const page=await context.newPage();
          for(const screen of ['dialogs','passportList','passportDetail','tasks','projects','dashboard','clients','settings','incidents']){
            await page.goto(urlOrigin+pages[screen][0]);await page.waitForFunction(()=>window.IguanaNotificationSounds&&window.__IGUANA_SIDEBAR_RUNTIME_READY__);
            const deadline=Date.now()+5000;while(!streams.has(name+originName)&&Date.now()<deadline)await new Promise(r=>setTimeout(r,25));assert(streams.has(name+originName),'Native SSE connection must be established');
            const emit=()=>streams.get(name+originName).write('event: dialogs_changed\ndata: {"reason":"incoming_client_message"}\n\n');
            emit();await page.waitForTimeout(100);assert.equal(await page.evaluate(()=>__qaAudio.tones),0,'No sound before a gesture or for initial history');
            await page.mouse.click(1000,800);await page.waitForFunction(()=>__qaAudio.contexts[0]?.state==='running');
            emit();await page.waitForFunction(()=>__qaAudio.tones===2);await page.waitForFunction(()=>__qaAudio.signalPeak>0.01);
            const sound=await page.evaluate(()=>({state:__qaAudio.contexts[0].state,peaks:__qaAudio.peaks,signalPeak:__qaAudio.signalPeak,secure:isSecureContext,tones:__qaAudio.tones}));
            assert(sound.peaks.every(v=>Math.abs(v-0.135)<0.00001));assert.equal(sound.tones,2);
            if(originName==='lan')assert.equal(sound.secure,false,'LAN HTTP must not inherit localhost secure-context exemption');
            const bg=await context.newPage();await bg.goto('about:blank');await bg.bringToFront();await page.waitForTimeout(750);emit();await page.waitForFunction(()=>__qaAudio.tones===4);const visibility=await page.evaluate(()=>document.visibilityState);await bg.close();
            report.audio.push({browser:name,origin:originName,screen,...sound,secondTab:true,visibility});
          }
          await context.close();console.log('Audio GREEN',name,originName);
        }
        await browser.close();browser=null;
      }
    }
  }finally{
    fs.writeFileSync(path.join(out,'report'+(process.env.QA_AUDIO_ONLY?'-audio':process.env.QA_LAYOUT_ONLY?'-layout':'')+'.json'),JSON.stringify(report,null,2));
    await browser?.close();for(const res of streams.values())res.end();await new Promise(resolve=>server.close(resolve));
  }
  console.log('GREEN',report.layout.length,'layout,',report.audio.length,'audio,',report.baselineRed.length,'baseline RED');
}
main().catch(e=>{console.error(e);process.exitCode=1;});
