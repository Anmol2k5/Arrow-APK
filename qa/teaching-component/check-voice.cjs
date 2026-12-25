// Real shipped controls and reducer; only Android speech/Intent, Expo microphone
// permissions, and the network transport are fixtures. No claim of acoustic QA.
const assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs'),Module=require('node:module');
const root=path.resolve(__dirname,'../..'),ts=require(root+'/mobile/node_modules/typescript');
const React=require('react'),R=require('react-test-renderer');globalThis.IS_REACT_ACT_ENVIRONMENT=true;
for(const ext of ['.tsx','.ts'])require.extensions[ext]=(m,file)=>m._compile(ts.transpileModule(fs.readFileSync(file,'utf8'),{fileName:file,compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX,target:ts.ScriptTarget.ES2022}}).outputText,file);
const load=Module._load,words=[],previews=[],launched=[],tasks=[],network=[],audio=[],nativeStop=new Set();
let nextResolve,epoch=0, agentAvailable=true;
const voice={dictateWithSilence:async(...args)=>{audio.push(args);return words.shift()??'stop';},speak:async()=>true,stopRequest:async()=>{},addListener:()=>({remove(){}})};
const guide={
  assistantWakeStatus:async()=>({available:false,state:'off'}),consumeWakeDetection:async()=>false,assistantStopEpoch:async()=>epoch,
  agentStatus:async()=>({available:agentAvailable,running:false,connected:true,message:''}),systemShortcutStatus:async()=>({available:agentAvailable,allowed:true,running:false}),
  pickLaunchApp:async()=>({id:'picked:ad64373c-956a-41e8-8348-c2bfb1fd18fa',label:'Catalog',packageName:'dev.arrow.catalog'}),
  startAgentMode:async(...args)=>{tasks.push(args);return true;},
  stopWake:async()=>true,addListener:(name,cb)=>{if(name==='onAssistantEmergencyStop')nativeStop.add(cb);return {remove(){nativeStop.delete(cb);}};},
  previewVoiceLaunch:async target=>{previews.push(target);return {token:'ad64373c-956a-41e8-8348-c2bfb1fd18fa',label:'Camera',packageName:'dev.arrow.camera'};},
  cancelVoiceLaunch:async()=>{},confirmVoiceLaunch:async token=>{launched.push(token);return true;},
};
Module._load=function(n,...a){
  if(n==='react')return React;
  if(n==='react/jsx-runtime')return require(path.resolve(__dirname,'node_modules/react/jsx-runtime'));
  if(n==='expo')return {requireOptionalNativeModule:name=>name==='ArrowLocalAssistantVoice'?voice:name==='ArrowPhoneGuide'?guide:null};
  if(n==='expo-audio')return {getRecordingPermissionsAsync:async()=>({granted:true}),requestRecordingPermissionsAsync:async()=>({granted:true})};
  if(n==='expo-secure-store')return {};
  if(n==='react-native')return {Platform:{OS:'android',Version:35},AppState:{currentState:'active',addEventListener:()=>({remove(){}})},Pressable:'Button',TextInput:'Input',Text:'Text',View:'View',StyleSheet:{create:s=>s}};
  if(n==='./assistantTransport')return {...load.call(this,n,...a),streamAssistantChat:async opt=>{network.push(opt);return new Promise(r=>nextResolve=r);}};
  return load.call(this,n,...a);
};
const {HandsFree}=require(root+'/mobile/src/HandsFree.tsx');
const {AssistantControls}=require(root+'/mobile/src/AssistantControls.tsx');
const txt=x=>typeof x==='string'?x:(x.children??[]).map(txt).join('');
const settle=()=>new Promise(r=>setImmediate(r));
(async()=>{
  let ui;const press=async name=>{const b=ui.root.findAllByType('Button').find(x=>txt(x)===name);assert.ok(b,'Missing '+name);await R.act(async()=>{await b.props.onPress();await settle();});};
  const mount=async relay=>R.act(async()=>{ui=R.create(React.createElement(HandsFree,{active:true,relay,beforeStart:()=>{}}));});
  try{
    await mount(null);await press('Hey Arrow · hands-free');
    words.push('हे एरो कैमरा खोलो');await press('Start hands-free phone commands');
    assert.equal(audio.length,1);assert.deepEqual(network,[]);assert.deepEqual(previews,[]);assert.deepEqual(launched,[]);
    const draft=ui.root.findAllByType('Input').find(n=>n.props.accessibilityLabel==='Local phone command');
    assert.equal(draft.props.value,'कैमरा खोलो');await press('Preview command');assert.deepEqual(previews,['camera']);assert.deepEqual(launched,[]);
    await press('Confirm and open');assert.equal(launched.length,1);
    await R.act(async()=>ui.unmount());
    await mount({provider:'openai',endpoint:'https://relay.example',token:'t'.repeat(32)});await press('Hey Arrow · hands-free');
    words.push('Hey Arrow what is gravity?');await press('Start hands-free with auto-send');
    assert.equal(network.length,1);assert.equal(network[0].signal.aborted,false);
    await R.act(async()=>{epoch++;for(const cb of nativeStop)cb({epoch});await settle();});
    assert.equal(network[0].signal.aborted,true);
    await R.act(async()=>{nextResolve('late answer');await settle();});
    assert.ok(!txt(ui.root).includes('late answer'));assert.match(txt(ui.root),/Emergency stop/);
    assert.equal(audio.length,2);assert.equal(launched.length,1);
    await R.act(async()=>ui.unmount());
    await mount(null);await press('Hey Arrow · hands-free');words.push('Hey Arrow neeche scroll karo');await press('Start hands-free phone commands');
    assert.equal(tasks.length,0);
    words.push('और search mein electric cars likho');await press('Add a spoken draft step');
    assert.equal(tasks.length,0);assert.equal(network.length,1);
    await press('Choose app for agent');
    const visible=txt(ui.root);assert.match(visible,/Scroll forward/);assert.match(visible,/electric cars/);
    assert.doesNotMatch(visible,/Add a spoken draft step/);
    await press('Review agent plan');assert.equal(tasks.length,0);
    await press('Open app and inspect controls');
    assert.equal(tasks.length,1);assert.equal(tasks[0][2],'guide');
    assert.deepEqual(JSON.parse(tasks[0][1]),[{verb:'forward',label:'',text:''},{verb:'type',label:'Search',text:'electric cars'}]);
    await R.act(async()=>ui.unmount());
    await mount({provider:'openai',endpoint:'https://relay.example',token:'r'.repeat(32)});
    await press('Hey Arrow · hands-free');
    await press('Time limit: 3 min · change');
    assert.match(txt(ui.root),/10 min or 20 questions/);
    words.push('Hey एरो explain gravity','why does it matter?');
    await press('Start hands-free with auto-send');
    const pending=network.at(-1);
    assert.ok(!pending.signal.aborted);
    assert.match(txt(ui.root),/1\/20 questions/);
    pending.signal.addEventListener('abort',()=>nextResolve('discarded reply'),{once:true});
    await press('Interrupt reply and listen');
    assert.ok(pending.signal.aborted);
    await R.act(async()=>{await new Promise(r=>setTimeout(r,600));});
    assert.doesNotMatch(txt(ui.root),/discarded reply/);
    assert.match(txt(ui.root),/2\/20 questions/);
    assert.deepEqual(network.at(-1).messages,[{role:'user',content:'why does it matter?'}]);
    await press('Stop hands-free');
    assert.ok(network.at(-1).signal.aborted);
    await R.act(async()=>{nextResolve('after stop');await settle();ui.unmount();});
    const ticket='ad64373c-956a-41e8-8348-c2bfb1fd18fa';
    const chrome=[],messages=[],beforeHandoff=launched.length,beforeNetwork=network.length;
    guide.previewYouTubeSearch=async()=>{throw Error('Wrong provider');};
    guide.previewChromeSearch=async query=>{
      chrome.push(query);
      return {token:ticket,label:'Chrome search',packageName:'com.android.chrome',query};
    };
    await mount(null);await press('Hey Arrow · hands-free');
    words.push('Hey Arrow Chrome mein Delhi ka weather search karo');
    await press('Start hands-free phone commands');await press('Preview command');
    assert.equal(chrome.length,0);
    await press('Preview Chrome search');
    assert.deepEqual(chrome,['Delhi ka weather']);assert.equal(launched.length,beforeHandoff);
    await press('Open search in Chrome');assert.equal(launched.length,beforeHandoff+1);
    await R.act(async()=>ui.unmount());
    const directChats=[];
    guide.reviewPickedContactHandoff=async(mode,text)=>{directChats.push([mode,text]);return 'CANCELLED';};
    let pkg='dev.fake.chat';
    guide.pickTextShareApp=async()=>({id:'share:'+ticket,label:'WhatsApp',packageName:pkg});
    guide.previewTextShare=async(id,text)=>{
      messages.push([id,text]);return {token:ticket,label:'WhatsApp',packageName:pkg,text};
    };
    await mount(null);await press('Hey Arrow · hands-free');
    words.push('Hey Arrow WhatsApp mein Rahul ko message draft karo ki main late hoon');
    await press('Start hands-free phone commands');await press('Preview command');
    assert.match(txt(ui.root),/select Rahul yourself/);
    assert.deepEqual(directChats,[]);await press('Choose a contact for WhatsApp draft');
    assert.deepEqual(directChats,[['whatsapp','main late hoon']]);assert.deepEqual(messages,[]);
    assert.match(txt(ui.root),/Contact handoff cancelled/);assert.equal(launched.length,beforeHandoff+1);
    await press('Choose an app for text');
    assert.match(txt(ui.root),/Nothing was shared/);assert.equal(messages.length,0);
    pkg='com.whatsapp';await press('Choose an app for text');
    await press('Review text handoff');assert.deepEqual(messages,[['share:'+ticket,'main late hoon']]);
    assert.equal(launched.length,beforeHandoff+1);
    await press('Hand text to app');assert.equal(launched.length,beforeHandoff+2);
    assert.equal(network.length,beforeNetwork);await R.act(async()=>ui.unmount());
    let opened=0;
    await R.act(async()=>{ui=R.create(React.createElement(AssistantControls,{active:true,onPhoneAgent:()=>opened++}));await settle();});
    assert.match(txt(ui.root),/Phone Agent accessibility · Allowed/);assert.equal(opened,0);
    await press('Review Phone Agent settings');assert.equal(opened,1);assert.equal(tasks.length,1);
    await R.act(async()=>ui.unmount());
    agentAvailable=false;
    await R.act(async()=>{ui=R.create(React.createElement(AssistantControls,{active:true,onPhoneAgent:()=>opened++}));await settle();});
    assert.doesNotMatch(txt(ui.root),/Review Phone Agent settings/);assert.match(txt(ui.root),/Phone Agent accessibility · Unavailable in this build/);
    await R.act(async()=>ui.unmount());
    const {JoyridePanel}=require(root+'/mobile/src/JoyridePanel.tsx');
    const external=[];let review='unavailable',closed=0;
    guide.reviewJoyride=async()=>review;
    guide.openJoyride=async(...args)=>{external.push(args);return true;};
    await R.act(async()=>{ui=R.create(React.createElement(JoyridePanel,{enabled:true,beforeOpen:()=>closed++}));});
    await press('Review Joyride handoff');
    assert.match(txt(ui.root),/View Joyride on GitHub/);
    assert.doesNotMatch(txt(ui.root),/Open Joyride app/);
    review='busy';await press('Review Joyride handoff');assert.match(txt(ui.root),/Try again in full screen/);
    review=ticket;await press('Review Joyride handoff');assert.match(txt(ui.root),/Arrow’s Stop cannot end it/);
    await press('Cancel handoff');assert.deepEqual(external,[]);assert.equal(closed,0);
    await press('Review Joyride handoff');await press('Open Joyride app');
    assert.deepEqual(external,[[ticket]]);assert.equal(closed,1);assert.equal(network.length,beforeNetwork);
    await R.act(async()=>ui.unmount());
    const histories=[],spoken=[];
    words.length=0;
    voice.speak=async text=>{spoken.push(text);return true;};
    const planChat={model:'test-model',stop:async()=>{},close:()=>{},
      askConversation:async(model,json)=>{assert.equal(model,'test-model');histories.push(JSON.parse(json));return 'An answer';}};
    await R.act(async()=>{ui=R.create(React.createElement(HandsFree,{active:true,relay:null,planChat,beforeStart:()=>{}}));});
    words.push('What is gravity?','Why does it matter?','stop');
    await press('Start voice chat with auto-send');
    await R.act(async()=>{await new Promise(r=>setTimeout(r,1200));});
    assert.deepEqual(histories.map(h=>h.map(m=>m.content)),[['What is gravity?'],['What is gravity?','An answer','Why does it matter?']]);
    assert.deepEqual(spoken,['An answer','An answer']);
    words.push('open camera');
    await press('Start voice chat with auto-send');
    assert.equal(histories.length,2);assert.equal(network.length,beforeNetwork);
    let lateAnswer,planStops=0;
    planChat.stop=async()=>{planStops++;};
    planChat.askConversation=async(_,json)=>{
      histories.push(JSON.parse(json));return new Promise(resolve=>{lateAnswer=resolve;});
    };
    words.push('What is light?');
    await press('Start voice chat with auto-send');
    assert.deepEqual(histories.at(-1),[{role:'user',content:'What is light?'}]);
    await press('Stop hands-free');
    await R.act(async()=>{lateAnswer('Stale reply');await settle();});
    assert.equal(planStops,1);
    assert.doesNotMatch(txt(ui.root),/Stale reply/);
    assert.equal(spoken.length,2);
    console.log('PASS ChatGPT voice context, readback, stop and no phone command forwarding.');
    console.log('PASS Joyride UI: absent, busy, cancel, explicit open and no chat request using a simulated Android boundary.');
    console.log('PASS real shipped controls: Chrome and WhatsApp review, camera draft → review; Emergency Stop abort; English/Hindi local two-step draft → chosen app → separate reviewed Guide start; permissions and profile gating.');
  }finally{if(ui)await R.act(async()=>ui.unmount());}
})().catch(e=>{console.error(e);process.exitCode=1;});
