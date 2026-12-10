/* Behavioral regression for the actual production analytics loader. */
'use strict';
const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm'),assert=require('node:assert/strict');
const root=path.resolve(__dirname,'..'),results=[];
const tick=()=>new Promise(setImmediate);
async function waitFor(test){for(let i=0;i<30&&!test();i++)await tick();assert.ok(test(),'Expected queued request');}
function harness(dependencies){
 const source=fs.readFileSync(path.join(root,'spring-panel/src/main/resources/static/js/tasks-analytics.js'),'utf8');
 const start=source.indexOf('  async function loadAnalytics() {'),end=source.indexOf("  form.addEventListener('submit'",start);
 assert.ok(start>0&&end>start);
 const state=source.match(/  let (?:loading|requestedGeneration|pendingReload) = [^;]+;/g).join('\n');
 let selected='old';const requests=[],rendered=[],errors=[];
 const context={view:{hidden:false},clearError(){},ensureDefaultPeriod(){},loadProjects:()=>dependencies||Promise.resolve(),loadSavedViews:async()=>{},
 currentQuery:()=>new URLSearchParams({project:selected}),httpJson:url=>new Promise((resolve,reject)=>requests.push({url,resolve,reject})),
 render:data=>rendered.push(data),showError:error=>errors.push(error.message)};
 vm.createContext(context);vm.runInContext(state+'\n'+source.slice(start,end)+'\nglobalThis.run=loadAnalytics;',context);
 return{context,requests,rendered,errors,select:value=>selected=value};
}
(async()=>{
 for(const failOld of[false,true]){
  const h=harness();const first=h.context.run();await waitFor(()=>h.requests.length===1);
  h.select('new');await h.context.run();h.select('newest');await h.context.run();
  if(failOld)h.requests[0].reject(new Error('stale failure'));else h.requests[0].resolve({project:'old'});
  await first;await waitFor(()=>h.requests.length===2);assert.match(h.requests[1].url,/project=newest/);
  assert.equal(h.rendered.length,0);assert.equal(h.errors.length,0);
  h.requests[1].resolve({project:'newest'});await tick();assert.deepEqual(h.rendered,[{project:'newest'}]);assert.equal(h.requests.length,2);
  results.push({test:failOld?'stale failure ignored':'stale result ignored',passed:true});
 }
 let ready;const lookup=new Promise(resolve=>ready=resolve);const h=harness(lookup);
 const first=h.context.run();h.select('new');await h.context.run();ready();await first;await waitFor(()=>h.requests.length===1);
 assert.match(h.requests[0].url,/project=new/);h.requests[0].resolve({project:'new'});await tick();assert.deepEqual(h.rendered,[{project:'new'}]);
 results.push({test:'changes during dependency lookup coalesced',passed:true});
 const out=path.join(root,'spring-panel/target/audit-377-node.json');fs.mkdirSync(path.dirname(out),{recursive:true});fs.writeFileSync(out,JSON.stringify({results},null,2)+'\n');console.log(JSON.stringify({passed:results.length,results}));
})().catch(error=>{console.error(error);process.exitCode=1;});
