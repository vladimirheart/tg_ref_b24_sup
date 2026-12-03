'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),vm=require('node:vm'),fs=require('node:fs'),path=require('node:path');
const source=fs.readFileSync(path.resolve(__dirname,'../../main/resources/static/js/dialog-request-progress.js'),'utf8');
function fixture(){
  const timers=new Map();let sequence=0;
  class Node {
    constructor(){this.attributes={};this.children=[];this.isConnected=true;this.disabled=false;this.label='original';const classes=new Set();this.classList={contains:v=>classes.has(v),add:v=>classes.add(v),remove:v=>classes.delete(v)};}
    setAttribute(k,v){this.attributes[k]=v;} removeAttribute(k){delete this.attributes[k];}
    insertBefore(node){this.children.unshift(node);node.parent=this;node.parentNode=this;}
    remove(){if(this.parent)this.parent.children=this.parent.children.filter(child=>child!==this);}
  }
  const window={},button=new Node(),context={window,WeakMap,document:{createElement:()=>new Node()},
    setTimeout:fn=>{timers.set(++sequence,fn);return sequence;},clearTimeout:id=>timers.delete(id)};
  vm.runInNewContext(source,context);
  return {button,progress:window.DialogRequestProgress,timers,tick(){const entries=[...timers];timers.clear();for(const [,fn]of entries)fn();}};
}
test('pending action shows an accessible spinner without replacing label or restoring disabled state',()=>{
  const f=fixture(),finish=f.progress.begin(f.button);f.button.disabled=true;
  assert.equal(f.button.attributes['aria-busy'],'true');assert.match(f.button.children[0].className,/spinner-border/);
  assert.equal(f.button.label,'original');assert.equal(f.progress.begin(f.button),null,'No second mutation while pending');
  finish();assert.equal(f.button.children.length,0);assert.equal(f.button.attributes['aria-busy'],undefined);
  assert.equal(f.button.disabled,true);assert.equal(f.timers.size,0);
});
test('leaving a dialog removes its spinner; late cleanup cannot clear a new request',()=>{
  const f=fixture();let current=true;const old=f.progress.begin(f.button,()=>current);
  current=false;f.tick();assert.equal(f.button.children.length,0);
  const next=f.progress.begin(f.button);old();assert.equal(f.button.attributes['aria-busy'],'true');assert.equal(f.button.children.length,1);
  next();assert.equal(f.timers.size,0);
});
test('a detached button releases the pending watcher',()=>{
  const f=fixture();f.progress.begin(f.button);f.button.isConnected=false;f.tick();assert.equal(f.timers.size,0);assert.equal(f.button.children.length,0);
});
test('icon buttons keep their width and restore the original icon after completion',()=>{
  const f=fixture();f.button.classList.add('dialog-details-action-icon');
  const icon=f.button.constructor;const original=new icon();f.button.insertBefore(original);
  const finish=f.progress.begin(f.button);assert(original.classList.contains('d-none'));
  assert(!f.button.children[0].className.includes('me-1'));finish();assert(!original.classList.contains('d-none'));
});
