const assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs'),Module=require('node:module');
const root=path.resolve(__dirname,'../..'),ts=require(root+'/mobile/node_modules/typescript');
const React=require('react'),R=require('react-test-renderer');globalThis.IS_REACT_ACT_ENVIRONMENT=true;
for(const ext of ['.tsx','.ts'])require.extensions[ext]=(m,file)=>m._compile(ts.transpileModule(fs.readFileSync(file,'utf8'),{fileName:file,compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX,target:ts.ScriptTarget.ES2022}}).outputText,file);
const subscriptions=new Map(),pending=[];
const listen=(event,fn)=>{if(!subscriptions.has(event))subscriptions.set(event,new Set());subscriptions.get(event).add(fn);return{remove:()=>subscriptions.get(event).delete(fn)}};
const emit=(event,payload)=>{for(const fn of [...(subscriptions.get(event)||[])])fn(payload)};
const defer=kind=>new Promise(resolve=>pending.push({kind,resolve}));
const wrap=type=>props=>React.createElement(type,props,props.children);
let discarded=0,opened=0;
globalThis.requestAnimationFrame=fn=>setTimeout(fn,0);globalThis.cancelAnimationFrame=clearTimeout;
const rn={Platform:{OS:'android'},AppState:{currentState:'active',addEventListener:listen},BackHandler:{addEventListener:listen},Linking:{getInitialURL:async()=>null,addEventListener:listen},Keyboard:{dismiss(){},addListener:listen},Alert:{alert(){}},AccessibilityInfo:{announceForAccessibility(){}},StyleSheet:{create:o=>o,hairlineWidth:1,absoluteFill:{}}};
for(const k of ['View','Text','Pressable','ScrollView','TextInput','Image','ActivityIndicator','Switch','KeyboardAvoidingView'])rn[k]=k;
const stub={
 './connection':{loadDevice:async()=>null},
 './phoneGuide':{phoneGuideAvailable:false,deviceFixtureAvailable:false},
 './ActivityIsland':{ActivityIsland:wrap('Island'),useAssistantStopParticipant:(...args)=>require(root+'/mobile/src/assistantStop.ts').useAssistantStopParticipant(...args)},
 './AssistantControls':{AssistantControls:wrap('AssistantControls'),subscribeToAssistantStop:()=>()=>{},usePhoneAgentAvailable:()=>false},
 './SystemShortcutOverlay':{SystemShortcutOverlay:wrap('SystemShortcutOverlay'),takeShortcutDestination:async()=>null,takeBuddyScene:()=>defer('scene')},
 './BuddySkillWorkspace':{BuddySkillWorkspace:props=>{opened++;return React.createElement('SkillWorkspace',props);},takeBuddySkillDraft:()=>defer('skill')},
 './VoiceCanvas':{VoiceCanvas:wrap('SceneWorkspace')},
 './buddyOrganizerDraft':{hasBuddyOrganizerDraft:()=>defer('organizer'),discardBuddyOrganizerDraft:async()=>{discarded++},subscribeBuddyOrganizerStop:()=>()=>{}},
 './arrowTheme':{ArrowThemeProvider:wrap('Theme'),themeChoices:['system'],useArrowTheme:()=>({colors:new Proxy({}, {get:()=> '#000'}),dark:false,choice:'system',setChoice(){}})},
 './FloatingArrow':{FloatingArrowStage:wrap('FloatingStage')},
};
for(const name of ['PushToTalk','VoiceTools','OfflineCalculator','NanoLocalText','ProviderReadiness','ArrowAccountPanel','TeachingWhiteboard','SketchStudio','BluetoothInspector','AssistantLocalData','BuddyHome','HomeWorkspace'])stub['./'+name]={[name]:wrap(name)};
stub['./AssistantLocalData'].recordAssistantLocalActivity=async()=>{};
const load=Module._load;Module._load=function(r,parent,...args){
 if(r==='react')return React;if(r==='react/jsx-runtime')return require(path.resolve(__dirname,'node_modules/react/jsx-runtime'));
 if(r==='react-native')return rn;
 if(r==='react-native-safe-area-context')return {SafeAreaProvider:wrap('SafeAreaProvider'),SafeAreaView:'SafeAreaView'};
 if(r==='expo-camera')return {CameraView:'CameraView',useCameraPermissions:()=>[null,()=>{}]};
 if(r==='expo-status-bar')return {StatusBar:wrap('StatusBar')};
 if(parent?.filename===root+'/mobile/src/App.tsx'&&Object.hasOwn(stub,r))return stub[r];
 return load.call(this,r,parent,...args);
};
const App=require(root+'/mobile/src/App.tsx').default;
const skillUrl='arrow://buddy/skill/1234567890abcdef1234567890abcdef';
(async()=>{
 let ui;
 const act=fn=>R.act(async()=>fn());
 await act(()=>{ui=R.create(React.createElement(App));});
 const tap=async id=>act(()=>ui.root.findAllByType('Pressable').find(x=>x.props.testID===id).props.onPress());
 const find=type=>ui.root.findAllByType(type).length;
 const deliver=async (url,kind,action,value)=>{
  await act(()=>emit('url',{url}));assert.equal(pending.length,1);assert.equal(pending[0].kind,kind);
  await action();
  await act(()=>pending.shift().resolve(value));
  assert.equal(find('SkillWorkspace'),0);assert.equal(find('SceneWorkspace'),0);
 };
 const draw={skill:'drawing.review',topic:'car'};
 await deliver(skillUrl,'skill',()=>tap('arrow-scope-pc'),draw);
 assert.equal(ui.root.findByProps({testID:'arrow-scope-pc'}).props.accessibilityState.selected,true);
 await tap('arrow-scope-phone');await tap('arrow-tab-skills');
 await deliver(skillUrl,'skill',()=>act(()=>emit('hardwareBackPress')),draw);
 await deliver('arrow://buddy/3d','scene',()=>act(()=>ui.root.findByType('FloatingStage').props.onToggle()),'aeroplane');
 await act(()=>ui.root.findByType('FloatingStage').props.onMinimize());
 await deliver('arrow://buddy/organizer','organizer',()=>tap('arrow-scope-pc'),true);
 assert.ok(discarded>0);
 await tap('arrow-scope-phone');
 await deliver(skillUrl,'skill',()=>act(()=>emit('url',{url:'arrow://pair?fixture=1'})),draw);
 await tap('arrow-scope-phone');
 // Fresh explicitly supplied local receipt can still open the real app route
 // after the cancellations; this does not grant a native permission.
 await act(()=>emit('url',{url:skillUrl}));await act(()=>pending.shift().resolve(draw));
 assert.equal(find('SkillWorkspace'),1);assert.equal(opened,1);
 await act(()=>ui.unmount());
 console.log('PASS mounted App manual scope/Back/compact transitions reject delayed native skill, scene and organizer receipts; fresh receipt opens.');
})().catch(e=>{console.error(e);process.exitCode=1;});
