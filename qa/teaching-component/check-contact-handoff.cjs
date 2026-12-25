const assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs'),Module=require('node:module');
const root=path.resolve(__dirname,'../..'),ts=require(root+'/mobile/node_modules/typescript');
const React=require('react'),R=require('react-test-renderer');globalThis.IS_REACT_ACT_ENVIRONMENT=true;
for(const ext of ['.tsx','.ts'])require.extensions[ext]=(m,file)=>m._compile(ts.transpileModule(fs.readFileSync(file,'utf8'),{
 fileName:file,compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX,target:ts.ScriptTarget.ES2022}}).outputText,file);
const calls=[],subs=new Map(),dictations=[];
let finishDictation=null,stop;
const speech={addListener:()=>({remove(){}}),stopRequest:async()=>{},dictate:(language,id)=>{
  dictations.push({language,id});return new Promise(resolve=>{finishDictation=resolve;});
}};

const guide={openAgentMediaEntry:async entry=>{calls.push({entry});return true},addListener:(e,fn)=>{assert.equal(e,"onAssistantEmergencyStop");stop=fn;return {remove:()=>{stop=null}}},reviewDeviceIntent:async(kind,pkg,args)=>{calls.push({kind,pkg,args});return {status:"EXECUTED_UNVERIFIED"}},confirmVoiceLaunch:async()=>{throw Error('no generic launch')},previewVoiceLaunch:async()=>{throw Error('no generic launch')},
 cancelVoiceLaunch:async()=>{},reviewPickedContactHandoff:async(mode,text)=>{calls.push({mode,text});return 'CANCELLED'}};
const load=Module._load;
Module._load=function(n,...a){
 if(n==='react')return React;if(n==='react/jsx-runtime')return require(path.resolve(__dirname,'node_modules/react/jsx-runtime'));
 if(n==='expo')return {requireOptionalNativeModule:name=>name==='ArrowPhoneGuide'?guide:name==='ArrowLocalAssistantVoice'?speech:null};
 if(n==='expo-audio')return {getRecordingPermissionsAsync:async()=>({granted:true})};
 if(n==='expo/fetch'||n==='expo-secure-store')return {};
 if(n==='react-native')return {Platform:{OS:'android',Version:34},AppState:{currentState:'active',addEventListener:(ev,fn)=>{subs.set(ev,fn);return {remove(){}}}},
   Pressable:'Button',TextInput:'Input',View:'View',Text:'Text',StyleSheet:{create:s=>s}};
 if(n==='./arrowTheme')return {useArrowTheme:()=>({colors:{}})};
 return load.call(this,n,...a);
};
const {PhoneCommands}=require(root+'/mobile/src/PhoneCommands.tsx'), text=x=>typeof x==='string'?x:(x.children||[]).map(text).join('');
(async()=>{
 let ui;await R.act(async()=>{ui=R.create(React.createElement(PhoneCommands,{active:true}));});
 const button=label=>{const b=ui.root.findAllByType('Button').find(x=>text(x)===label);assert.ok(b,'Missing '+label);return b;};
 const press=async label=>R.act(async()=>button(label).props.onPress());
 const type=async line=>R.act(async()=>ui.root.findByProps({accessibilityLabel:'Local phone command'}).props.onChangeText(line));
 try{
   await press('Open phone commands');
   await type('Draft an SMS to Rahul saying I am late');await press('Preview command');
   assert.match(text(ui.root),/Choose Rahul yourself/);assert.deepEqual(calls,[]);
   const stale=button('Choose one contact').props.onPress;
   await press('Discard draft');await R.act(async()=>stale());assert.deepEqual(calls,[]);
   await type('Rahul ko SMS draft karo ki main late hoon');await press('Preview command');
   await press('Choose one contact');assert.deepEqual(calls,[{mode:'sms',text:'main late hoon'}]);
   assert.match(text(ui.root),/Cancelled. Nothing was sent or dialed/);
   await type('Open the dialer for Rahul');await press('Preview command');
   const blurred=button('Choose one contact').props.onPress;await R.act(async()=>subs.get('blur')());
   await R.act(async()=>blurred());assert.equal(calls.length,1);
   await type('Open the dialer for Rahul');await press('Preview command');await press('Choose one contact');
   assert.deepEqual(calls[1],{mode:'dial',text:''});
   await type('Show directions from India Gate to Lotus Temple');await press('Preview command');
   assert.equal(calls.length,2);assert.match(text(ui.root),/From: India Gate/);
   const oldRoute=button('Review route with Google Maps').props.onPress;await press('Discard route');
   await R.act(async()=>oldRoute());assert.equal(calls.length,2);
   await type('India Gate se Lotus Temple tak rasta dikhao');await press('Preview command');
   const once=button('Review route with Google Maps').props.onPress;await R.act(async()=>{await once();await once();});
   assert.deepEqual(calls.slice(2),[{kind:'OPEN_MAPS',pkg:'com.google.android.apps.maps',args:{origin:'India Gate',destination:'Lotus Temple'}}]);
   assert.match(text(ui.root),/Android accepted the route preview request. Check the route in Maps/);
   await press('Voice language: English • switch to Hindi');await press('Speak command');
   assert.equal(dictations.at(-1).language,'hi-IN');assert.ok(finishDictation);
   await R.act(async()=>finishDictation('India Gate se Lotus Temple tak rasta dikhao'));
   assert.match(text(ui.root),/Google Maps route preview/);assert.equal(calls.length,3);
   await press('Discard route');await press('Speak command');assert.equal(dictations.length,2);
   const late=finishDictation;await press('Cancel recording');await R.act(async()=>late('Draft an SMS to Rahul saying I am late'));
   assert.doesNotMatch(text(ui.root),/Choose one contact/);assert.equal(calls.length,3);
   let finishPicker;guide.reviewPickedContactHandoff=async()=>new Promise(resolve=>{finishPicker=resolve});
   await type('Open the dialer for Rahul');await press('Preview command');
   let pending;await R.act(async()=>{pending=button('Choose one contact').props.onPress();});
   assert.equal(button('Speak command').props.disabled,true);
   await R.act(async()=>button('Speak command').props.onPress());assert.equal(dictations.length,2);
   await R.act(async()=>stop());assert.match(text(ui.root),/Phone commands stopped/);
   await R.act(async()=>{finishPicker('EXECUTED_UNVERIFIED');await pending;});
   assert.doesNotMatch(text(ui.root),/Android accepted the handoff/);
   assert.equal(button('Speak command').props.disabled,false);
   await type('take a selfie');await press('Preview command');
   assert.match(text(ui.root),/Front camera/);assert.equal(calls.length,3);
   const oldPhoto=button('Open photo review').props.onPress;await press('Discard photo command');
   await R.act(async()=>oldPhoto());assert.equal(calls.length,3);
   await type('photo chuno');await press('Preview command');await press('Open photo review');
   assert.deepEqual(calls.at(-1),{entry:'pick'});assert.match(text(ui.root),/No picture was taken/);
   await press('Speak command');await R.act(async()=>finishDictation('Front camera se meri photo lo'));
   assert.match(text(ui.root),/Front camera/);const selfie=button('Open photo review').props.onPress;
   await R.act(async()=>{await selfie();await selfie()});assert.deepEqual(calls.at(-1),{entry:'front-camera'});
   assert.deepEqual(calls.slice(3),[{entry:'pick'},{entry:'front-camera'}]);

 }finally{await R.act(async()=>ui.unmount());}
 console.log('PASS actual PhoneCommands: bilingual contact drafts, no action on speech/preview, stale/blur/discard guarded, explicit native picker request, honest cancellation. Maps route preview is explicit and one-use. Offline dictated finals and stale cancellation exercised; microphone, native picker and Maps responses are mocked here.');
})().catch(e=>{console.error(e);process.exitCode=1});
