const assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs'),Module=require('node:module');
const root=path.resolve(__dirname,'../..'), ts=require(root+'/mobile/node_modules/typescript');
const React=require('react'),R=require('react-test-renderer');globalThis.IS_REACT_ACT_ENVIRONMENT=true;
for(const ext of ['.tsx','.ts'])require.extensions[ext]=(m,file)=>m._compile(ts.transpileModule(fs.readFileSync(file,'utf8'),{fileName:file,compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX,target:ts.ScriptTarget.ES2022}}).outputText,file);
const listeners=new Map();let sent=0;const wrapped=(name,fn)=>{if(!listeners.has(name))listeners.set(name,new Set());listeners.get(name).add(fn);return{remove:()=>listeners.get(name).delete(fn)}};
let value=30000,reads=0,opens=0;
const ticket={token:'ad64373c-956a-41e8-8348-c2bfb1fd18fa',label:'Display settings',packageName:'com.android.settings'};
const guide={
  async readScreenTimeoutMs(){reads++;return value;},
  async previewVoiceLaunch(target){assert.equal(target,'display-settings');return ticket;},
  async confirmVoiceLaunch(token){assert.equal(token,ticket.token);opens++;return true;},
  async cancelVoiceLaunch(){},
};
const rn={Alert:{alert(_title,_body,buttons){alertButtons=buttons;}},Platform:{OS:'android',Version:35},AppState:{currentState:'active',addEventListener:wrapped},AccessibilityInfo:{isReduceMotionEnabled:async()=>false,addEventListener:wrapped},StyleSheet:{create:a=>a,absoluteFill:{}},View:'View',Text:'Text',Pressable:'Pressable',TextInput:'TextInput'};
const load=Module._load;Module._load=function(r,...a){if(r==='react')return React;if(r==='react/jsx-runtime')return require(path.resolve(__dirname,'node_modules/react/jsx-runtime'));
 if(r==='react-native')return rn;if(r==='expo')return{requireOptionalNativeModule:name=>name==='ArrowPhoneGuide'?guide:null,requireNativeView:()=>'SceneCanvas'};if(r==='expo-audio')return{};if(r==='expo-secure-store')return{};if(r==='expo/fetch'){sent++;throw Error('Unexpected network fetch');}return load.call(this,r,...a);};
const C=require(root+'/mobile/src/PhoneCommands.tsx').PhoneCommands;
const allText=x=>typeof x==='string'?x:(x.children||[]).map(allText).join('');
(async()=>{
 let ui;
 await R.act(async()=>{ui=R.create(React.createElement(C,{active:true}));});
 const tap=label=>R.act(async()=>{
   const button=ui.root.findAllByType('Pressable').find(b=>allText(b)===label);
   assert(button,'Missing '+label);assert(!button.props.disabled);button.props.onPress();
 });
 const emit=(name,state)=>R.act(async()=>{
   if(name==='change')rn.AppState.currentState=state;
   for(const f of listeners.get(name))f(state);
 });
 async function propose(){
   await R.act(async()=>ui.root.findAllByType('TextInput').find(t=>t.props.accessibilityLabel==='Local phone command').props.onChangeText('screen timeout 2 minutes'));
   await tap('Preview command');
 }
 await tap('Open phone commands');
 await propose();assert.equal(reads,0);
 await tap('Check current setting');assert.equal(reads,1);
 await tap('Preview Settings page');assert.equal(opens,0);
 await tap('Open and verify on return');assert.equal(opens,1);
 await emit('blur');await emit('focus');assert.equal(reads,1);
 await emit('blur');await emit('change','background');
 value=120000;await emit('change','active');assert.equal(reads,1);
 await emit('focus');await emit('focus');assert.equal(reads,2);
 assert.match(allText(ui.root),/Verified on this phone/);
 await tap('Continue after verified check');await tap('Back to phone commands');
 value=30000;await propose();await tap('Check current setting');await tap('Preview Settings page');
 await tap('Open and verify on return');await tap('Stop and return to commands');
 await emit('change','background');await emit('focus');await emit('change','active');assert.equal(reads,3);
 let finish;value=new Promise(resolve=>{finish=resolve;});
 await propose();await tap('Check current setting');await tap('Stop and return to commands');
 await R.act(async()=>finish(120000));assert(!allText(ui.root).includes('Verified on this phone'));
 assert.equal(sent,0);assert.equal(opens,2);
 await R.act(async()=>ui.unmount());
 console.log('Guided settings passed with one focused return check and no network requests.');
})().catch(e=>{console.error(e);process.exitCode=1;});
