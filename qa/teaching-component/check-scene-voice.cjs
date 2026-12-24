// Exercise the real React entry. ASR, permission dialogs and app-lifecycle events are test doubles.
const assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs'),Module=require('node:module');
const React=require('react'),R=require('react-test-renderer');globalThis.IS_REACT_ACT_ENVIRONMENT=true;
const root=path.resolve(__dirname,'../..'),ts=require(root+'/mobile/node_modules/typescript');
for(const ext of ['.tsx','.ts'])require.extensions[ext]=(m,file)=>m._compile(ts.transpileModule(fs.readFileSync(file,'utf8'),{fileName:file,compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX,target:ts.ScriptTarget.ES2022}}).outputText,file);
const listeners=new Map(),calls=[],stops=[],edits=[];let stopped=0,permitted=false;
function on(name,fn){if(!listeners.has(name))listeners.set(name,new Set());listeners.get(name).add(fn);return{remove:()=>listeners.get(name).delete(fn)};}
function fire(name,data){for(const fn of listeners.get(name)||[])fn(data);}
const rn={Platform:{OS:'android',Version:35},AppState:{currentState:'active',addEventListener:on},View:'View',Text:'Text',Pressable:'Pressable'};
const voice={addListener:on,dictateScene:(lang,id)=>new Promise((resolve)=>calls.push({lang,id,resolve})),stopSceneRequest:async id=>{stops.push(id);}};
const load=Module._load;Module._load=function(r,...a){
 if(r==='react')return React;if(r==='react/jsx-runtime')return require(path.resolve(__dirname,'node_modules/react/jsx-runtime'));
 if(r==='react-native')return rn;if(r==='expo')return{requireOptionalNativeModule:n=>n==='ArrowLocalAssistantVoice'?voice:n==='ArrowPhoneGuide'?{addListener:on}:null};
 if(r==='expo-secure-store')return{};
 if(r==='expo-audio')return{getRecordingPermissionsAsync:async()=>({granted:permitted}),requestRecordingPermissionsAsync:async()=>({granted:permitted=true})};
 return load.call(this,r,...a);};
const {SceneVoiceSession}=require(root+'/mobile/src/SceneVoiceSession.tsx');
const all=x=>typeof x==='string'?x:(x.children||[]).map(all).join('');
(async()=>{let ui;const props={active:true,onCommand:t=>edits.push(t),onStop:()=>stopped++};
 await R.act(async()=>{ui=R.create(React.createElement(SceneVoiceSession,props));});
 const tap=async(name)=>R.act(async()=>{const b=ui.root.findAllByType('Pressable').find(p=>all(p)===name);assert(b,'missing '+name);b.props.onPress();});
 assert.equal(calls.length,0,'mount must never arm the microphone');
 await tap('Talk to model · 45s');assert.equal(calls.length,0,'initial permission grant does not start recognition');
 await tap('Language: English');await tap('Talk to model · 45s');assert.equal(calls.length,1);assert.equal(calls[0].lang,'hi-IN');
 await R.act(async()=>fire('onVoiceProgress',{phase:'listening',id:calls[0].id}));assert(all(ui.root).includes('Listening on device'));
 await R.act(async()=>calls[0].resolve('पंख नीले करो'));assert.deepEqual(edits,['पंख नीले करो']);
 await R.act(async()=>{await new Promise(r=>setTimeout(r,650));});assert.equal(calls.length,2);
 await R.act(async()=>calls[1].resolve('बंद करो'));assert.equal(stopped,1);assert.equal(edits.length,1);
 await tap('Talk to model · 45s');const late=calls.at(-1);
 await R.act(async()=>fire('blur'));assert(stops.includes(late.id));
 await R.act(async()=>{fire('focus');late.resolve('make it red');});assert.deepEqual(edits,['पंख नीले करो']);assert.equal(calls.length,3);
 await tap('Talk to model · 45s');const interrupted=calls.at(-1);
 await R.act(async()=>fire('onAssistantEmergencyStop'));assert(stops.includes(interrupted.id));assert.equal(stopped,2);
 await R.act(async()=>ui.unmount());assert(Array.from(listeners.values()).every(s=>!s.size));
 console.log('PASS real bounded 3D voice controls, consent, Hindi turn, follow-up Stop, blur/late transcript and emergency cancellation. Native ASR hardware is not exercised.');
})().catch(e=>{console.error(e);process.exitCode=1});
