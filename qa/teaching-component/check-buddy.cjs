const assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs'),Module=require('node:module');
const root=path.resolve(__dirname,'../..'), ts=require(root+'/mobile/node_modules/typescript');
const React=require('react'),R=require('react-test-renderer');globalThis.IS_REACT_ACT_ENVIRONMENT=true;
for(const ext of ['.tsx','.ts'])require.extensions[ext]=(m,file)=>m._compile(ts.transpileModule(fs.readFileSync(file,'utf8'),{fileName:file,compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX,target:ts.ScriptTarget.ES2022}}).outputText,file);
const rn={Platform:{OS:'android'},AppState:{currentState:'active'},StyleSheet:{create:x=>x},View:'View',Text:'Text',Pressable:'Pressable'};
// Native animation execution is platform-specific; exercise the state machine and stop/reduced-motion guards.
let animationStarts=0,animationStops=0,reduced=true,reduceListener;
rn.Easing={inOut:f=>f,sin:x=>x};
rn.AccessibilityInfo={isReduceMotionEnabled:async()=>reduced,addEventListener:(_,cb)=>{reduceListener=cb;return{remove(){reduceListener=null;}};}};
rn.Animated={Value:class{setValue(){} interpolate(){return 0;}},View:'AnimatedView',timing:()=>({}),delay:()=>({}),sequence:()=>({}),
  loop:()=>({start(){animationStarts++;},stop(){animationStops++;}})};
let settings=0,starts=0,stops=0,tools=0,setup=0,chats=0,reviews=0;
let status={manualVoice:true,supported:true,canVerify:true,speech:true,running:false,state:'off'};
// Never settling encrypted-read setup cannot stall a legitimate Start or become
// a second/replacement start after this component receives Stop.
let attemptedReads=0;
const guide={
  async setManualVoice(enabled){assert(!status.running);status.manualVoice=enabled;return true;},
  beginBuddyMusicPreference:()=>{attemptedReads++;return new Promise(()=>{});},applyBuddyMusicPreference:async()=>false,
  async openBuddySystemSpeechSetup(verify){assert.equal(verify,false);reviews++;return 'setup';},
  async openAgentSettings(){settings++;},
  async setBuddyFollowUp(enabled){status.followUp=enabled;return true;},
  async buddyStatus(){return {...status};},
  async startBuddySession(verify,follow,wake){
    starts++;
    assert.equal(verify,starts===2);assert.equal(follow,starts===2);assert.equal(wake,starts===2);
    status.running=true;status.state=wake?'listening':'ready';status.handsFree=wake;return 'started';
  },
  async stopWake(){stops++;status.running=false;status.state='off';},
  async openAssistantWakeSettings(){setup++;}
};
const load=Module._load;
Module._load=function(r,...args){
  if(r==='react')return React;
  if(r==='react/jsx-runtime')return require(path.resolve(__dirname,'node_modules/react/jsx-runtime'));
  if(r==='react-native')return rn;
  if(r==='expo')return {requireOptionalNativeModule:()=>guide};
  if(r==='./arrowTheme')return {useArrowTheme:()=>({colors:{}})};
  return load.call(this,r,...args);
};
const C=require(root+'/mobile/src/BuddyHome.tsx').BuddyHome;
(async()=>{
 let ui;
 const render=async()=>R.act(async()=>{ui=R.create(React.createElement(C,{active:true,toggle:()=>tools++,voice:()=>chats++}));});
 const press=async label=>R.act(async()=>{
   const b=ui.root.findAllByType('Pressable').find(b=>b.findAllByType('Text').some(t=>t.children.join('')===label));
   assert(b&&!b.props.disabled,label);b.props.onPress();
 });
 try{
   await render();assert.equal(starts,0);assert.equal(animationStarts,0);
   await R.act(async()=>reduceListener(false));assert.equal(animationStarts,2);
   await R.act(async()=>reduceListener(true));assert.equal(animationStops,2);
   await press('Screen help');assert.equal(settings,0);await press('Enable Arrow Phone Agent');assert.equal(settings,1);
   await press('Phone tools');assert.equal(tools,1);
   await press('Start');assert.equal(starts,1);assert.equal(attemptedReads,1);
   assert(ui.root.findAllByType('Text').some(t=>t.children.join('').includes('microphone is off while Buddy waits')));
   await press('Voice options');
   const follow=()=>ui.root.findByProps({accessibilityRole:'switch'});
   assert.equal(follow().props.accessibilityState.checked,false);
   await R.act(async()=>follow().props.onPress());
   assert.equal(follow().props.accessibilityState.checked,true);
   await R.act(async()=>follow().props.onPress());
   assert.equal(follow().props.accessibilityState.checked,false);
   await press('Stop');assert.equal(stops,1);
   await press("Mode A · One step at a time · On");assert.equal(status.manualVoice,false);
   assert(ui.root.findAllByType("Text").some(t=>t.children.join("").includes("V12 navigation")), "Show the active V12 mode");
   await press("Mode A · One step at a time · Off");assert.equal(status.manualVoice,true);assert.equal(starts,1);
   await press('Keep talking · Off');
   await press('Hands-free · Off');
   await press('Verify launches and searches locally · Off');
   assert(!ui.root.findAllByType("Text").some(t=>t.children.join("").includes("Run plan")), "Mode A cannot run plans");
   assert(ui.root.findAllByType("Text").some(t=>t.children.join("").includes("Tap Reviews")));
   await press('Start');assert.equal(starts,2);
   await press('Stop');
   await press('Start');assert.equal(starts,3);
   await press('Stop');
   await R.act(async()=>ui.unmount());
   status.speech=false;status.systemSpeech=true;await render();
   assert(!ui.root.findAllByType('Text').some(t=>/Chat|Type instead/.test(t.children.join(''))));
   await press('Set up speech');
   assert.equal(chats,0);assert.equal(setup,0);assert.equal(starts,3);

   assert.equal(reviews,1);assert.equal(starts,3,'opening disclosure must not start a session or microphone');
   await R.act(async()=>ui.unmount());
   status={supported:true,speech:true,running:true,state:'mic_idle',handsFree:false,followUp:true,message:'Headset changed · microphone paused'};
   await render();
   assert(ui.root.findAllByType('Text').some(t=>t.children.join('')==='Microphone paused'));
   assert(ui.root.findAllByType('Text').some(t=>t.children.join('').includes('The headset changed.')));
   assert(ui.root.findAllByType('Text').some(t=>t.children.join('').includes('one turn')));
   await press('Stop');assert.equal(stops,4);
   await R.act(async()=>ui.unmount());
   const originalSet=global.setTimeout,originalClear=global.clearTimeout;
   const timers=new Map();let tid=0,pending=[],scans=0;
   global.setTimeout=(fn,ms,...args)=>ms===9000||ms===1800?(timers.set(++tid,{fn,ms}),tid):originalSet(fn,ms,...args);
   global.clearTimeout=id=>{if(!timers.delete(id))originalClear(id);};
   const originalStatus=guide.buddyStatus;
   guide.buddyStatus=()=>{scans++;return new Promise(resolve=>pending.push(resolve));};
   try{
     await render();assert.equal(scans,1);
     assert.equal(timers.size,0,'a slow native poll cannot overlap an interval');
     await R.act(async()=>pending.shift()({supported:true,speech:true,running:false,state:'off'}));
     assert.deepEqual([...timers.values()].map(x=>x.ms),[9000]);
     const tick=[...timers.values()][0];timers.clear();
     await R.act(async()=>tick.fn());assert.equal(scans,2);assert.equal(timers.size,0);
     // The real App passes active=false on blur/background. Old callbacks
     // cannot animate the portrait, arm a poll or change the status after that.
     await R.act(async()=>ui.update(React.createElement(C,{active:false})));
     await R.act(async()=>pending.shift()({supported:true,speech:true,running:true,state:'command'}));
     assert.equal(timers.size,0);assert.equal(scans,2);
     await R.act(async()=>ui.update(React.createElement(C,{active:true})));assert.equal(scans,3);
     await R.act(async()=>pending.shift()({supported:true,speech:true,running:true,state:'mic_idle'}));
     assert.deepEqual([...timers.values()].map(x=>x.ms),[1800]);
     await R.act(async()=>ui.unmount());assert.equal(timers.size,0);ui=null;
   }finally{guide.buddyStatus=originalStatus;global.setTimeout=originalSet;global.clearTimeout=originalClear;}
   console.log('PASS Buddy Home controls with simulated Android bridge, including unavailable offline speech.');
 }finally{if(ui)await R.act(async()=>ui.unmount());}
})().catch(e=>{console.error(e);process.exitCode=1;});
