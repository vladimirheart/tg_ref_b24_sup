'use strict';
const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm'),assert=require('node:assert/strict'),{test}=require('node:test');
const source=fs.readFileSync(path.resolve(__dirname,'../../main/resources/static/js/dialogs-operator-collaboration.js'),'utf8');
const start=source.indexOf('  function addFiles(files) {'),end=source.indexOf("  attach.addEventListener",start);
assert(start>=0&&end>start);
function boot(write=true){
 const drafts=new Map(),notices=[];let paints=0;
 const add=vm.runInNewContext('('+source.slice(start,end).trim()+')',{
  busy:false,context:{canWrite:write},stagedFiles:()=>drafts.get('ticket')||[],fileDrafts:drafts,key:()=>'ticket',fileSerial:0,
  notice:t=>notices.push(t),paintFiles:()=>paints++,Array
 });
 return{add,drafts,notices,get paints(){return paints;}};
}
test('internal files above fifty MiB and a combined batch above fifty MiB remain selectable',()=>{
 const app=boot();app.add([{name:'large.bin',size:61*1024*1024}]);app.add([{name:'another.bin',size:61*1024*1024}]);
 assert.equal(app.drafts.get('ticket').length,2);assert.equal(app.paints,2);assert.deepEqual(app.notices,['','']);
});
test('count, emptiness and write capability still protect selection',()=>{
 for(const files of [[{size:0}],Array.from({length:11},()=>({size:1}))]){
  const app=boot();app.add(files);assert.equal(app.drafts.size,0);assert.match(app.notices[0],/10 непустых/);
 }
 const denied=boot(false);denied.add([{size:61*1024*1024}]);assert.equal(denied.drafts.size,0);
});
