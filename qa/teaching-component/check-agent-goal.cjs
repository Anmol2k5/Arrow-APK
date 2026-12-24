// Render the shipped Phone Agent screen and cross only the Expo native/relay
// boundaries with fixtures. Does not purport to be live LLM or device evidence.
const assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs'),Module=require('node:module');
const root=path.resolve(__dirname,'../..'), ts=require(root+'/mobile/node_modules/typescript');
const React=require('react'),R=require('react-test-renderer');globalThis.IS_REACT_ACT_ENVIRONMENT=true;
for(const ext of ['.tsx','.ts'])require.extensions[ext]=(m,file)=>m._compile(ts.transpileModule(fs.readFileSync(file,'utf8'),{
 fileName:file,compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX,target:ts.ScriptTarget.ES2022}}).outputText,file);
const chosen={id:'picked:ad64373c-956a-41e8-8348-c2bfb1fd18fa',packageName:'dev.arrow.catalog',label:'Catalog'};
const launches=[],requests=[];const token='r'+'2a'.repeat(16);
const row={verb:'type',label:'Search',text:'electric cars'};
let running=false,stopCount=0,clears=0;const grants=[],listeners=new Map();
const plan={available:async()=>true,login:async()=>['fixture-model','other-model'],navigation:async name=>{grants.push(name);return !!name;},clear:async()=>{clears++;}};
const guide={agentStatus:async()=>({available:true,connected:true,running,message:running?'Waiting for the selected app.':''}),
 stopAgent:async()=>{stopCount++;running=false;},
 systemShortcutStatus:async()=>({allowed:true,running:false}),pickLaunchApp:async()=>chosen,
 startAgentMode:async(...args)=>{launches.push(args);return true;}};
const load=Module._load;
Module._load=function(name,...args){
 if(name==='react')return React;
 if(name==='react/jsx-runtime')return require(path.resolve(__dirname,'node_modules/react/jsx-runtime'));
 if(name==='expo')return {requireOptionalNativeModule:n=>n==='ArrowChatGptPlan'?plan:guide};
 if(name==='./HandsFree'&&args[0]?.filename.endsWith('ChatGptPlanPanel.tsx'))return {HandsFree:()=>null};
 if(name==='expo-secure-store')return {};
 if(name==='react-native')return {Platform:{OS:'android',Version:35},AppState:{currentState:'active',addEventListener:(key,f)=>{if(!listeners.has(key))listeners.set(key,new Set());listeners.get(key).add(f);return {remove(){listeners.get(key).delete(f);}}}},
   Pressable:'Button',TextInput:'Input',View:'View',Text:'Text',StyleSheet:{create:s=>s}};
 if(name.includes('assistantTransport')&&name.endsWith('.ts')){
   const real=load.call(this,name,...args);return {...real,streamAssistantChat:async req=>{
      requests.push(req);return JSON.stringify({version:1,steps:[row]});
   }};
 }
 return load.call(this,name,...args);
};
const {PhoneAgentPanel}=require(root+'/mobile/src/PhoneAgentPanel.tsx');
const {ChatGptPlanPanel}=require(root+'/mobile/src/ChatGptPlanPanel.tsx');
const text=x=>typeof x==='string'?x:(x.children||[]).map(text).join('');
(async()=>{
 let ui;
 await R.act(async()=>{ui=R.create(React.createElement(PhoneAgentPanel,{active:true}));});
 const press=async name=>{const b=ui.root.findAllByType('Button').find(x=>text(x)===name);
   assert.ok(b,'Missing UI control: '+name);await R.act(async()=>{await b.props.onPress();});};
 const fill=async(name,s)=>{const field=ui.root.findAllByType('Input').find(x=>x.props.accessibilityLabel===name);
   assert.ok(field,name);await R.act(async()=>field.props.onChangeText(s));};
 try{
   await press('Open Phone Agent');await press('Choose app for agent');await press('Draft steps from a goal');
   await fill('Goal, e.g. Search for electric cars, then scroll','Scroll');
   await press('Preview offline draft');
   assert.match(text(ui.root),/Which way: scroll down or scroll up/);
   await fill('Goal, e.g. Search for electric cars, then scroll','Search for electric cars');
   await press('Preview offline draft');
   assert.equal(requests.length,0);assert.equal(launches.length,0);
   assert.match(text(ui.root),/Draft made on this phone/);
   await press('Use offline draft');assert.match(text(ui.root),/Enter “electric cars” in Search/);
   assert.equal(requests.length,0);assert.equal(launches.length,0);
   await press('Remove step 1');
   await press('Draft steps from a goal');
   await fill('Goal, e.g. Search for electric cars, then scroll','Search for electric cars');
   await fill('HTTPS relay address','https://relay.example');await fill('Relay access token',token);
   await press('Review goal request');
   assert.equal(requests.length,0);assert.equal(launches.length,0);assert.ok(!text(ui.root).includes(token));
   await press('Send goal for an editable draft');assert.equal(requests.length,1);assert.equal(launches.length,0);
   assert.match(text(ui.root),/Enter “electric cars” in Search/);assert.ok(!requests[0].messages[0].content.includes(chosen.packageName));
   await press('Review agent plan');assert.equal(launches.length,0);
   await press('Open app and inspect controls');
   assert.equal(launches.length,1);assert.equal(launches[0][0],chosen.id);assert.deepEqual(JSON.parse(launches[0][1]),[row]);assert.equal(launches[0][2],'guide');
   await press('Assist with approval');
   await press('Review agent plan');
   assert.match(text(ui.root),/Assist: each action needs a separate approval/);
   assert.equal(launches.length,1);
   await press('Open app and inspect controls');
   assert.equal(launches.length,2);assert.equal(launches[1][2],'assist');
   await press('Close and clear agent plan');await press('Open Phone Agent');await press('Choose app for agent');
   assert.match(text(ui.root),/Guide only: Arrow points out the region/);
   await press('Auto search and scroll');
   await press('Add scroll forward');
   await press('Review agent plan');
   assert.match(text(ui.root),/Allow automatic scrolling/);
   assert.equal(launches.length,2);
   await press('Allow this plan and start Auto');
   assert.equal(launches[2][2],'automatic');
   console.log('PASS Production Phone Agent panel: app picker → exact provider request → editable steps → separate reviewed native launch (simulated provider and native boundary).');
   await R.act(async()=>ui.unmount());
   await R.act(async()=>{ui=R.create(React.createElement(ChatGptPlanPanel,{active:true}));});
   const control=name=>ui.root.findAllByType('Button').find(x=>text(x)===name);
   const emit=async event=>R.act(async()=>{for(const f of listeners.get(event)||[])f();});
   const prior=launches.length;
   await press('ChatGPT plan · experimental');await press('Continue with ChatGPT');
   await press('Use for phone navigation');
   const staleGrant=control('Enable this model for reviewed navigation').props.onPress;
   await emit('blur');await R.act(async()=>staleGrant());
   assert.deepEqual(grants,[],'blur must revoke an unseen grant review');
   await emit('focus');await press('Use for phone navigation');await R.act(async()=>staleGrant());
   assert.equal(grants.length,0,'old model card cannot approve a new review');
   const now=performance.now.bind(performance);
   Object.defineProperty(performance,'now',{configurable:true,value:()=>now()+31_000});
   try{await press('Enable this model for reviewed navigation');assert.equal(grants.length,0,'expired model review');}
   finally{delete performance.now;}
   await press('Not now');
   assert.deepEqual(grants,[]);await press('Model · fixture-model');await press('Use for phone navigation');
   assert.match(text(ui.root),/Make other-model available/);
   await press('Enable this model for reviewed navigation');assert.deepEqual(grants,['other-model']);
   assert.equal(launches.length,prior,'enabling a model must not launch an app');
   await press('Choose app for discovery');assert.match(text(ui.root),/dev.arrow.catalog/);
   assert.ok(!control('Auto search and scroll'));assert.ok(!control('Draft steps from a goal'));
   await press('Review selected app');const staleStart=control('Start reviewed discovery').props.onPress;
   await press('Cancel discovery review');await R.act(async()=>staleStart());assert.equal(launches.length,prior);
   await press('Review selected app');const blurredStart=control('Start reviewed discovery').props.onPress;await emit('blur');await R.act(async()=>blurredStart());assert.equal(launches.length,prior);
   await emit('focus');await press('Review selected app');const launch=control('Start reviewed discovery').props.onPress;
   guide.startAgentMode=async(...args)=>{launches.push(args);running=true;return true;};
   await R.act(async()=>{launch();launch();});assert.deepEqual(launches.slice(prior),[[chosen.id,'[]','assist']]);
   assert.match(text(ui.root),/Opening the app does not verify a navigation result/);assert.equal(requests.length,1);
   await press('Stop Phone Agent');assert.equal(stopCount,1);assert.ok(control('Choose app for discovery'));
   await press('Turn off AI navigation');assert.deepEqual(grants,['other-model','']);assert.ok(!control('Choose app for discovery'));
   await press('Close and clear session');assert.equal(clears,1);
   console.log('PASS Settings → model disclosure and opt-in → app-scoped discovery review → single Assist launch → Stop/revoke/clear; blur/cancelled tickets rejected. Native calls and sign-in simulated.');
 }finally{await R.act(async()=>ui.unmount());}
})().catch(e=>{console.error(e);process.exitCode=1;});
