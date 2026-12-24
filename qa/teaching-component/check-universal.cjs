// Real product React tree and serialized edits/narration. Native voice, storage and GPU are
// explicitly fixtures here; the separate Android instrumentation performs real pixel checks.
const assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs'),Module=require('node:module');
const root=path.resolve(__dirname,'../..'), ts=require(root+'/mobile/node_modules/typescript');
const React=require('react'),R=require('react-test-renderer');globalThis.IS_REACT_ACT_ENVIRONMENT=true;
for(const ext of ['.tsx','.ts'])require.extensions[ext]=(m,file)=>m._compile(ts.transpileModule(fs.readFileSync(file,'utf8'),{fileName:file,compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX,target:ts.ScriptTarget.ES2022}}).outputText,file);
const listeners=new Map(),spoken=[],writes=[],exported=[];let closed=0,raw=null;
const on=(name,fn)=>{if(!listeners.has(name))listeners.set(name,new Set());listeners.get(name).add(fn);return{remove:()=>listeners.get(name).delete(fn)}};
const rn={Platform:{OS:'android',Version:35},Alert:{alert(){}},AppState:{currentState:'active',addEventListener:on},AccessibilityInfo:{isReduceMotionEnabled:async()=>false,addEventListener:on},StyleSheet:{create:x=>x,absoluteFill:{}},View:'View',Text:'Text',TextInput:'TextInput',Pressable:'Pressable'};
const modules={ArrowDrawingBoard:{exportUniversalScene:async (s,f)=>{exported.push([s,f]);return true;}},
 ArrowUniversalShelf:{load:async()=>raw,save:async s=>{raw=s;writes.push(s);}},ArrowLocalAssistantVoice:{addListener:on,speak:(text)=>new Promise(resolve=>spoken.push({text,resolve})),stopRequest:async()=>{}}};
const load=Module._load;Module._load=function(r,...a){
 if(r==='react')return React;if(r==='react/jsx-runtime')return require(path.resolve(__dirname,'node_modules/react/jsx-runtime'));
 if(r==='react-native')return rn;if(r==='expo')return{requireOptionalNativeModule:n=>modules[n]??null,requireNativeView:()=>'NativeSurfaceFixture'};
 if(r==='expo-audio'||r==='expo-secure-store')return{};if(r==='expo/fetch')throw Error('unexpected provider request');return load.call(this,r,...a);
};
const {VoiceCanvas}=require(root+'/mobile/src/VoiceCanvas.tsx');
const all=x=>typeof x==='string'?x:(x.children||[]).map(all).join('');
(async()=>{
 let ui;await R.act(async()=>{ui=R.create(React.createElement(VoiceCanvas,{active:true,request:'make|airplane',close:()=>{closed++;}}));});
 const surf=()=>ui.root.findByType('NativeSurfaceFixture');
 const tap=async(name)=>R.act(async()=>{let b=ui.root.findAllByType('Pressable').find(p=>all(p)===name);assert(b,'missing '+name);assert(!b.props.disabled,'disabled '+name);b.props.onPress();});
 const command=async text=>{let f=ui.root.findAllByType('TextInput').find(x=>x.props.accessibilityLabel==='3D command');await R.act(async()=>f.props.onChangeText(text));await tap('Apply');};
 const packet=()=>JSON.parse(surf().props.universalScene),state=()=>JSON.parse(surf().props.universalState);
 const revision=()=>{let h=0;for(const c of surf().props.universalScene.split(''))h=(Math.imul(h,31)+c.charCodeAt(0))|0;return h;};
 const first=surf().props.universalScene;
 assert.equal(packet().title,'Passenger aeroplane');assert(packet().nodes.length>18);
 assert.equal(writes.length,0,'default is private ephemeral scene');
 await R.act(async()=>surf().props.onUniversalStatus({nativeEvent:{status:'ready',revision:revision()^1}}));
 assert(!all(ui.root).includes('Hardware 3D'),'stale ready from previous scene');
 await R.act(async()=>surf().props.onUniversalStatus({nativeEvent:{status:'software',revision:revision()}}));
 assert(all(ui.root).includes('Software 3D fallback'));assert(!all(ui.root).includes('Hardware 3D'));
 await tap('More');await tap('Orthographic');assert.equal(state().projection,'orthographic');
 const focus=packet().nodes.find(n=>n.shape==='airfoil');assert(focus,'missing actual airfoil');
 await R.act(async()=>surf().props.onUniversalPick({nativeEvent:{id:focus.id,revision:revision()^1}}));assert.notEqual(state().focus,focus.id,'stale pick changed focus');
 await R.act(async()=>surf().props.onUniversalPick({nativeEvent:{id:focus.id,revision:revision()}}));assert.equal(state().focus,focus.id);
 await command('make it blue');assert.notEqual(surf().props.universalScene,first);
 const changed=surf().props.universalScene;assert.equal(state().projection,'orthographic');
 await tap('Undo');assert.equal(surf().props.universalScene,first);
 await tap('Redo');assert.equal(surf().props.universalScene,changed);
 await tap('Explain');assert(spoken.length,'did not narrate');assert(spoken.at(-1).text.length>0);assert(state().highlight.length>0);
 const stale=spoken.at(-1);await tap('Stop');await R.act(async()=>stale.resolve(true));assert.equal(state().playing,false);
 assert(all(ui.root).includes('Stopped. Your model is unchanged.'));assert.equal(surf().props.universalScene,changed);
 await tap('Close 3D');assert.equal(closed,1);
 await R.act(async()=>ui.unmount());
 await R.act(async()=>{ui=R.create(React.createElement(VoiceCanvas,{active:true,request:'topic|airplane',close:()=>{}}));});
 assert.equal(packet().title,'Passenger aeroplane');
 assert(all(ui.root).includes('Topic-based explanation from the visible video title; not the current video frame.'),'missing topic provenance');
 await R.act(async()=>ui.unmount());console.log('PASS real VoiceCanvas → airliner >18 nodes → native pick → material edit → camera preservation/undo/redo → narration highlights → Stop rejecting late speech. Native services are simulated; no speech recognition or GPU claims here.');
})().catch(e=>{console.error(e);process.exitCode=1;});
