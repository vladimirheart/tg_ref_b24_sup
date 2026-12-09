'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const source=fs.readFileSync(path.resolve(__dirname,'../../main/resources/static/js/dialogs-details-history-runtime.js'),'utf8');
const a=source.indexOf('    function historyMessagesToHtml('),b=source.indexOf('\n    function ',a+10);
function render(open=[]){return vm.runInNewContext('('+source.slice(a,b)+')',{elements:{detailsHistory:{querySelectorAll:()=>open.map(key=>({dataset:{questionnaireHistory:key}}))}},getActiveDialogState:()=>({ticketId:'A'}),escapeAttribute:value=>String(value).replaceAll('&','&amp;').replaceAll('"','&quot;').replaceAll('<','&lt;'),messageToHtml:m=>`<p>${m.message}</p>`});}
const text=(message,type='text',extra={})=>({message,messageType:type,sender:'client',telegramMessageId:message,...extra});
test('only explicit valid choice markers fold; bootstrap, unknown short text and files stay visible',()=>{
 const html=render()([text('before'),text('1','questionnaire_choice'),text('2','questionnaire_choice'),text('problem'),text('3','text',{questionnaireAnswer:true}),text('file','questionnaire_choice',{attachment:'private/key'}),text('edited','questionnaire_choice',{editedAt:'2026-12-09'})]);
 assert.equal((html.match(/<details/g)||[]).length,1);assert(html.includes('· 2'));assert(html.indexOf('before')<html.indexOf('<details'));assert(html.indexOf('</details>')<html.indexOf('<p>problem'));assert(html.indexOf('</details>')<html.indexOf('<p>3'));assert(html.indexOf('</details>')<html.indexOf('<p>file'));assert(html.indexOf('</details>')<html.indexOf('<p>edited'));
});
test('without questionnaire there is no disclosure or missing message',()=>{
 const html=render()([text('1'),text('hello'),text('file','photo',{attachment:'k'})]);assert(!html.includes('<details'));for(const value of ['1','hello','file'])assert(html.includes(`<p>${value}</p>`));
});
test('expanded group survives rendering and its owner differs across dialogs',()=>{
 const message=text('choice','questionnaire_choice'),html=render(['A|choice|choice'])([message]);assert(html.includes(' open>'));assert(!render(['B|choice|choice'])([message]).includes(' open>'));
});
