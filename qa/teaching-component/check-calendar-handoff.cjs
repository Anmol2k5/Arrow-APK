const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),Module=require('node:module');
const root=path.resolve(__dirname,'../..'),ts=require(root+'/mobile/node_modules/typescript');
const React=require('react'),R=require('react-test-renderer');globalThis.IS_REACT_ACT_ENVIRONMENT=true;
for(const ext of ['.tsx','.ts'])require.extensions[ext]=(m,f)=>m._compile(ts.transpileModule(fs.readFileSync(f,'utf8'),{
fileName:f,compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX,target:ts.ScriptTarget.ES2022}}).outputText,f);
const calls=[];let finish,stop,cancellations=0;
const bridge={reviewCalendarReminder:(title,day)=>{calls.push({title,day});return new Promise(res=>{finish=res;})},
  cancelCalendarReminder:async()=>{cancellations++;},
  addListener:(event,fn)=>{assert.equal(event,'onAssistantEmergencyStop');stop=fn;return{remove:()=>{stop=null}}}};
const rn={Platform:{OS:'android',Version:34},AppState:{currentState:'active'},View:'View',Text:'Text',Pressable:'Button'};
const load=Module._load;Module._load=function(n,...a){
if(n==='react')return React;if(n==='react/jsx-runtime')return require(path.resolve(__dirname,'node_modules/react/jsx-runtime'));
if(n==='react-native')return rn;if(n==='expo')return{requireOptionalNativeModule:()=>bridge};
if(n==='./arrowTheme')return{useArrowTheme:()=>({colors:{}})};return load.call(this,n,...a);};
const {CalendarReminderHandoff:C}=require(root+'/mobile/src/CalendarReminderHandoff.tsx');
const text=x=>typeof x==='string'?x:(x.children||[]).map(text).join('');
(async()=>{
 let ui;const props={title:'Synthetic project',day:'2028-02-29'};
 await R.act(async()=>{ui=R.create(React.createElement(C,props));});
 const button=()=>ui.root.findByType('Button');
 try{
  assert.deepEqual(calls,[]);await R.act(async()=>button().props.onPress());assert.deepEqual(calls,[props]);
  assert.equal(button().props.disabled,true);
  await R.act(async()=>stop());await R.act(async()=>finish('EXECUTED_UNVERIFIED'));
  assert.match(text(ui.root),/previously saved events remain/i);assert.equal(calls.length,1);assert.doesNotMatch(text(ui.root),/accepted the Calendar editor/);
  await R.act(async()=>button().props.onPress());const previous=finish;
  await R.act(async()=>ui.update(React.createElement(C,{...props,day:'2028-03-01'})));
  assert.equal(cancellations,1);await R.act(async()=>previous('EXECUTED_UNVERIFIED'));assert.doesNotMatch(text(ui.root),/accepted the Calendar editor/);
  const click=button().props.onPress;await R.act(async()=>{click();click();});
  assert.deepEqual(calls[2],{...props,day:'2028-03-01'});assert.equal(calls.length,3);
  await R.act(async()=>finish('EXECUTED_UNVERIFIED'));assert.match(text(ui.root),/no event or alert has been verified/);
 }finally{await R.act(async()=>ui.unmount());}
 console.log('PASS production CalendarReminderHandoff: exact reviewed title/day, one request, changed item/Stop invalidate callback, no claimed save.');
})().catch(e=>{console.error(e);process.exitCode=1});
