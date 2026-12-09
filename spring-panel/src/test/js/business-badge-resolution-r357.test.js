'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),vm=require('node:vm'),fs=require('node:fs'),path=require('node:path');
const context={window:{}};vm.runInNewContext(fs.readFileSync(path.join(__dirname,'../../main/resources/static/js/business-badge-runtime.js'),'utf8'),context);
const runtime=context.window.BusinessBadgeRuntime;
test('visual settings match the canonical list name without changing the displayed name',()=>{
 const styles=runtime.normalize({'БлинБери':{background_color:'#faf2dc',text_color:'#fc9494'}});
 assert.equal(runtime.resolve(styles,'Блинбери').background,'#faf2dc');assert.equal(runtime.resolve(styles,' БЛИНБЕРИ ').text,'#fc9494');
 assert.equal(runtime.resolve(styles,'БлинБери'),styles['БлинБери']);
});
test('exact configuration wins and ambiguous case aliases do not select a different setting',()=>{
 const styles=runtime.normalize({'БлинБери':{background_color:'#111111'},'БЛИНБЕРИ':{background_color:'#222222'}});
 assert.equal(runtime.resolve(styles,'БлинБери').background,'#111111');assert.equal(runtime.resolve(styles,'БЛИНБЕРИ').background,'#222222');
 assert.equal(Object.keys(runtime.resolve(styles,'Блинбери')).length,0);
});
test('missing and inherited names use defaults; distinct letters are not aliases',()=>{
 const styles=runtime.normalize({'СушиВёсла':{text_color:'#123456'}});
 for(const label of ['СушиВесла','Нет бизнеса','constructor','toString',''])assert.equal(Object.keys(runtime.resolve(styles,label)).length,0);
 assert.equal(Object.keys(runtime.resolve(null,'СушиВёсла')).length,0);
 assert.equal(runtime.resolve(styles,'СУШИВЁСЛА').text,'#123456');
});
