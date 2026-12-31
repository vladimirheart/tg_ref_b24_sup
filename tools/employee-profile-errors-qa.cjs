/* Real employee runtime and actor-fragment contract, isolated loopback API only. */
'use strict';
const fs=require('node:fs'),path=require('node:path'),http=require('node:http'),assert=require('node:assert/strict');
const root=path.resolve(__dirname,'..'),sourceRoot=process.env.EMPLOYEE_SOURCE_ROOT||root,resources=path.join(sourceRoot,'spring-panel/src/main/resources');
const out=process.env.QA_OUTPUT||path.join(root,'spring-panel/target/employee-profile-errors-qa');fs.mkdirSync(out,{recursive:true});
const actorMarker=/\bdata-employee-actor="true"/.test(fs.readFileSync(path.join(resources,'templates/fragments/employee-identity.html'),'utf8'));
const server=http.createServer((req,res)=>{const file=path.resolve(resources,'static','.'+new URL(req.url,'http://fixture').pathname);if(!file.startsWith(path.join(resources,'static')+path.sep)||!fs.existsSync(file)){res.writeHead(404);return res.end();}res.setHeader('content-type','text/javascript;charset=utf-8');res.end(fs.readFileSync(file));});
async function main(){await new Promise(r=>server.listen(0,'127.0.0.1',r));const origin='http://127.0.0.1:'+server.address().port,{chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright');const browser=await chromium.launch({headless:true,executablePath:process.env.CHROMIUM_PATH});const results=[];
try{for(const theme of ['light','dark']){
 const context=await browser.newContext({colorScheme:theme,viewport:{width:1000,height:800}}),page=await context.newPage(),requests=[],errors=[];let transient=true,created=false;
 page.on('pageerror',e=>errors.push(e.message));await page.clock.install();
 await context.route('**/*',async route=>{const u=new URL(route.request().url());assert.equal(u.origin,origin);if(u.pathname!=='/api/panel-users/profile')return route.continue();const key=u.searchParams.get('userId')||u.searchParams.get('username');requests.push(key);
  if(key==='transient'&&transient)return route.fulfill({status:503,json:{error:'Временно недоступно'}});
  if(key==='missing'&&!created||['SYSTEM','scheduler','auto_close','Авто-система'].includes(key))return route.fulfill({status:404,json:{error:'Сотрудник не найден'}});
  return route.fulfill({json:{userId:u.searchParams.get('userId')||'7',username:u.searchParams.get('username')||'system',fullName:'Анна Сотрудник',phones:[],serverTime:new Date().toISOString()}});
 });
 await page.goto(origin+'/js/employee-profiles.js');await page.setContent('<main id="actors"></main><main id="required"></main><main id="unknown"></main><main id="transient"></main>');await page.addScriptTag({url:origin+'/js/employee-profiles.js'});
 await page.evaluate(marker=>{document.querySelector('#actors').innerHTML=['SYSTEM','scheduler','auto_close','Авто-система'].map(v=>EmployeeProfiles.actor(v)).join(' ');const e=document.createElement('span');e.dataset.employeeIdentity='Авто-система';e.dataset.employeeOptional='true';if(marker)e.dataset.employeeActor='true';e.textContent='Авто-система';document.querySelector('#actors').append(e);},actorMarker);
 await page.clock.runFor(100);assert.equal(requests.length,0,'Service actors must not generate employee API lookups');assert.equal(await page.locator('#actors [data-employee-identity], #actors [role=button], #actors a').count(),0);
 // Explicit identities may legitimately share a system actor name; numeric IDs take precedence.
 await page.evaluate(()=>document.querySelector('#required').innerHTML=EmployeeProfiles.link('system')+' '+EmployeeProfiles.actor({userId:'9007199254740993',username:'SYSTEM'}));
 await page.locator('#required [data-employee-verified=true]').first().waitFor();await page.locator('#required [data-employee-verified=true]').nth(1).waitFor();assert(requests.includes('system'));assert(requests.includes('9007199254740993'));assert.equal(requests.filter(v=>v==='SYSTEM').length,0);
 const render=async(name,target=name)=>{await page.evaluate(({name,target})=>{document.querySelector('#'+target).innerHTML=EmployeeProfiles.actor(name);},{name,target});await page.clock.runFor(50);};
 // Recreated historical authors share a bounded 404 result, instead of one request per redraw.
 await render('missing','unknown');await page.waitForResponse(()=>false,{timeout:30}).catch(()=>{});
 for(let n=0;n<8;n++)await render('missing','unknown');assert.equal(requests.filter(v=>v==='missing').length,1,'Repeated missing author generated repeated 404s');
 await page.clock.runFor(61000);await render('missing','unknown');await page.waitForResponse(()=>false,{timeout:30}).catch(()=>{});assert.equal(requests.filter(v=>v==='missing').length,2,'Missing result must expire');
 // Temporary errors back off but explicit opening and retry always perform a fresh lookup.
 await render('transient');await page.waitForResponse(()=>false,{timeout:30}).catch(()=>{});for(let n=0;n<5;n++)await render('transient');assert.equal(requests.filter(v=>v==='transient').length,1);
 transient=false;await page.evaluate(()=>void EmployeeProfiles.open('transient'));await page.locator('#employeeProfileTitle').filter({hasText:'Анна Сотрудник'}).waitFor();assert.equal(requests.filter(v=>v==='transient').length,2);await page.keyboard.press('Escape');
 await page.evaluate(()=>void EmployeeProfiles.open('missing'));await page.locator('#employeeProfileDialog [role=alert]').waitFor();created=true;await page.getByRole('button',{name:'Повторить'}).click();await page.locator('#employeeProfileTitle').filter({hasText:'Анна Сотрудник'}).waitFor();assert.equal(requests.filter(v=>v==='missing').length,4);await page.keyboard.press('Escape');
 assert.deepEqual(errors,[]);results.push({theme,serviceRequests:0,missingRequests:4,transientRequests:2,numericIdentityPreserved:true,explicitSystemAccountPreserved:true});await context.close();
}}finally{fs.writeFileSync(path.join(out,'result.json'),JSON.stringify(results,null,2));await browser.close();await new Promise(r=>server.close(r));}console.log('Employee profile error scenarios: GREEN '+results.length);}
main().catch(e=>{console.error(e);process.exitCode=1;});
