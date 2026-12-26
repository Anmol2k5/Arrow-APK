const assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs'),Module=require('node:module');
const root=path.resolve(__dirname,'../..'), ts=require(root+'/mobile/node_modules/typescript');
const React=require('react'),R=require('react-test-renderer');globalThis.IS_REACT_ACT_ENVIRONMENT=true;
for(const ext of ['.tsx','.ts'])require.extensions[ext]=(m,file)=>m._compile(ts.transpileModule(fs.readFileSync(file,'utf8'),{
 fileName:file,compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX,target:ts.ScriptTarget.ES2022}}).outputText,file);

const calls=[],revoked=[];
let stop,transportSignal,finishTransport;

const guide={
 addListener:(event,fn)=>{assert.equal(event,'onAssistantEmergencyStop');stop=fn;return {remove:()=>{stop=null}};},
 draftLocalSearch:goal=>goal==='Search Maps for India Gate'?{kind:'maps_search',query:'India Gate'}:null,
 previewPublicSearch:async(kind,query)=>{calls.push([kind,query]);return {query,label:'Google Maps search',
    packageName:'com.google.android.apps.maps',token:'ad64373c-956a-41e8-8348-c2bfb1fd18fa'};},
 previewVoiceLaunch:async()=>{throw Error('Unexpected generic launch')},cancelVoiceLaunch:async t=>{revoked.push(t)},
 confirmVoiceLaunch:async token=>{calls.push(['open',token]);return true;},
};
const load=Module._load;
Module._load=function(name,...args){
 if(name==='react')return React;
 if(name==='react/jsx-runtime')return require(path.resolve(__dirname,'node_modules/react/jsx-runtime'));
 if(name==='expo')return {requireOptionalNativeModule:()=>guide};
 if(name==='expo-secure-store')return {};
 if(name==='react-native')return {Platform:{OS:'android'},AppState:{currentState:'active',addEventListener:()=>({remove(){}})},
   Pressable:'Button',TextInput:'Input',View:'View',Text:'Text',StyleSheet:{create:s=>s}};
 if(name==='./arrowTheme')return {useArrowTheme:()=>({colors:{}})};
 return load.call(this,name,...args);
};
// Keep the production prompt/parser/state machine, substituting only a controllable offline transport.
 const transport=require(root+'/mobile/src/assistantTransport.ts');
 transport.streamAssistantChat=({signal})=>{transportSignal=signal;return new Promise(r=>{finishTransport=r});};
const {PhoneWorkflowPanel}=require(root+'/mobile/src/PhoneWorkflowPanel.tsx');
const text=x=>typeof x==='string'?x:(x.children||[]).map(text).join('');
(async()=>{
 let ui;
 await R.act(async()=>{ui=R.create(React.createElement(PhoneWorkflowPanel,{active:true}));});
 const press=async label=>{
   const b=ui.root.findAllByType('Button').find(x=>text(x)===label);assert.ok(b,'Missing '+label);
   assert.ok(!b.props.disabled);await R.act(async()=>{await b.props.onPress();await new Promise(r=>setImmediate(r));});
 };
 const fillInput=async(label,v)=>R.act(async()=>ui.root.findByProps({accessibilityLabel:label}).props.onChangeText(v));
 const fill=async v=>R.act(async()=>ui.root.findAllByType('Input').find(x=>x.props.accessibilityLabel==='Phone workflow goal').props.onChangeText(v));
 try {
   await press('Open phone workflow planner');
   await fill('not a supported command');await press('Prepare app search on this phone');
   assert.match(text(ui.root),/Nothing opened/);assert.deepEqual(calls,[]);
   await fill('Search Maps for India Gate');await press('Prepare app search on this phone');
   assert.match(text(ui.root),/Google Maps search for “India Gate”/);assert.deepEqual(calls,[]);
   await press('Preview Android step');assert.deepEqual(calls,[['maps_search','India Gate']]);
   assert.match(text(ui.root),/Exact destination: Google Maps search \(com.google.android.apps.maps\)/);
   await press('Approve and open this step');assert.equal(calls.length,2);
   assert.match(text(ui.root),/Android accepted|Return to Arrow|Did the|Did you|on return|check the result/i);
   assert.doesNotMatch(text(ui.root),/Workflow complete/);
   await R.act(async()=>stop());assert.match(text(ui.root),/Any action already completed is unchanged/);
   // Cancel an already issued ticket before native dispatch. A retained old UI handler cannot use it.
   await fill('Search Maps for India Gate');await press('Prepare app search on this phone');await press('Preview Android step');
   const old=ui.root.findAllByType('Button').find(x=>text(x)==='Approve and open this step').props.onPress;
   await R.act(async()=>stop());await R.act(async()=>old());assert.equal(calls.filter(v=>v[0]==='open').length,1);
   assert.equal(revoked.at(-1),'ad64373c-956a-41e8-8348-c2bfb1fd18fa');
   // Stop while waiting for a provider. Even a misbehaving transport that returns after abort cannot revive the plan.
   await fill('Open the calculator');await fillInput('Phone planner relay HTTPS address','https://relay.example.test');
   await fillInput('Phone planner relay access token','unit_test_example_'.repeat(2));await press('Review planner request');
   await press('Send reviewed planner request');assert.equal(transportSignal.aborted,false);
   await R.act(async()=>stop());assert.equal(transportSignal.aborted,true);
   await R.act(async()=>finishTransport(JSON.stringify({version:1,title:'Late plan',steps:[{kind:'open_app',target:'calculator'}]})));
   assert.doesNotMatch(text(ui.root),/Late plan|Proposed workflow|Approve and open this step/);
   assert.equal(ui.root.findByProps({accessibilityLabel:'Phone planner relay access token'}).props.value,'');
 } finally{await R.act(async()=>ui.unmount());}
 assert.equal(stop,null);console.log('Global native Stop aborted a pending provider, ignored late response, revoked preview and blocked stale handlers. Local typed search rendered, rejected unknown goal, required package/words review and explicit native approval; dispatch alone did not complete.');
})().catch(e=>{console.error(e);process.exitCode=1});
