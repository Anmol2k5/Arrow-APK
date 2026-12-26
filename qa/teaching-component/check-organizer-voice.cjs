const assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs'),Module=require('node:module');
const root=path.resolve(process.argv[2]||path.join(__dirname,'../..')),ts=require(path.resolve(__dirname,'../../mobile/node_modules/typescript'));
const React=require('react'),R=require('react-test-renderer');globalThis.IS_REACT_ACT_ENVIRONMENT=true;
for(const ext of ['.tsx','.ts'])require.extensions[ext]=(m,file)=>m._compile(ts.transpileModule(fs.readFileSync(file,'utf8'),{fileName:file,compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX,target:ts.ScriptTarget.ES2022}}).outputText,file);
const listeners=new Map();
function listen(name,fn){if(!listeners.has(name))listeners.set(name,new Set());listeners.get(name).add(fn);return {remove:()=>listeners.get(name).delete(fn)};}
const rn={AppState:{currentState:'active',addEventListener:listen},Platform:{OS:'android',Version:35},Text:'Text',TextInput:'TextInput',Pressable:'Pressable',View:'View',Alert:{alert(){throw Error('unexpected prompt');}},Share:{async share(){throw Error('Do not share an organizer entry');}},StyleSheet:{create:x=>x}};
const emit=(n,arg)=>{for(const fn of listeners.get(n)||[])fn(arg);};
let starts=[],stops=[],pending,notes=[],store=null,writes=0,integrated=false;
const speech={addListener:listen,dictateOrganizerNote(locale,id){starts.push({locale,id});return new Promise((resolve,reject)=>{pending={resolve,reject,id};});},async stopOrganizerNote(id){stops.push(id);}};
const load=Module._load;Module._load=function(r,...a){if(r==='react')return React;if(r==='react/jsx-runtime')return require(path.resolve(__dirname,'node_modules/react/jsx-runtime'));if(r==='react-native')return rn;
 if(r==='expo')return{requireOptionalNativeModule:key=>key==='ArrowLocalAssistantVoice'?speech:{addListener:listen}};if(r==='./arrowTheme')return{useArrowTheme:()=>({colors:{}})};
 if(r==='expo-secure-store'&&integrated)return{WHEN_UNLOCKED_THIS_DEVICE_ONLY:'device-only',isAvailableAsync:async()=>true,getItemAsync:async()=>store,setItemAsync:async(_,v)=>{writes++;store=v;},deleteItemAsync:async()=>{store=null;}};
 if(['expo/fetch','expo-secure-store','expo-audio'].includes(r))throw Error('Unexpected network/storage/raw audio route');return load.call(this,r,...a);};
const C=require(root+'/mobile/src/OrganizerVoiceDraft.tsx').OrganizerVoiceDraft;
const text=x=>typeof x==='string'?x:(x.children||[]).map(text).join('');
(async()=>{
 let ui;const props=disabled=>({disabled,onDraft:t=>notes.push(t)}),act=fn=>R.act(async()=>{fn();});
 const tap=async label=>act(()=>{const b=ui.root.findAllByType('Pressable').find(n=>text(n)===label);assert(b&&!b.props.disabled,label);b.props.onPress();});
 const dispatch=(name,v)=>act(()=>{if(name==='change')rn.AppState.currentState=v;emit(name,v);});
 try{
  await act(()=>ui=R.create(React.createElement(C,props(false))));assert.equal(starts.length,0);
  await tap('Dictate note · English');assert.equal(starts[0].locale,'en-IN');
  await dispatch('onVoiceProgress',{id:pending.id,phase:'listening',preview:'never render raw partial'});
  assert(text(ui.root).includes('Speak now.')&&!text(ui.root).includes('never render'));
  await act(()=>pending.resolve('Bring sketchbook'));assert.deepEqual(notes,['Bring sketchbook']);assert.equal(starts.length,1);
  await tap('नोट बोलें · हिन्दी');assert.equal(starts[1].locale,'hi-IN');await act(()=>pending.resolve('नोट लिखना है'));assert.equal(notes[1],'नोट लिखना है');
  for(const value of ['my OTP is 830023','पासवर्ड मेरा है', 'x'.repeat(102)]){
   await tap('Dictate note · English');await act(()=>pending.resolve(value));assert.equal(notes.length,2);
  }
  for(const [event,arg] of [['blur'],['change','background'],['onAssistantEmergencyStop']]){
   await tap('Dictate note · English');const id=pending.id;
   await dispatch(event,arg);assert.equal(stops.at(-1),id);
   await act(()=>pending.resolve('stale secret'));await dispatch('change','active');await dispatch('focus');
   assert.equal(notes.length,2);assert(!text(ui.root).includes('stale secret'));
  }
  await tap('Dictate note · English');await tap('Cancel note dictation');await act(()=>pending.resolve('too late'));assert.equal(notes.length,2);
  await tap('Dictate note · English');await act(()=>ui.update(React.createElement(C,props(true))));await act(()=>pending.resolve('disabled'));assert.equal(notes.length,2);
  await act(()=>ui.update(React.createElement(C,props(false))));await tap('Dictate note · English');await act(()=>pending.reject({code:'VOICE_BUSY'}));assert(text(ui.root).includes('Stop other Arrow voice sessions first'));
  await tap('Dictate note · English');let tail=pending;await act(()=>ui.unmount());ui=null;await act(()=>tail.resolve('owner gone'));assert.equal(stops.at(-1),tail.id);assert.equal(notes.length,2);
  const beforeEntry=starts.length;integrated=true;
  const Settings=require(root+'/mobile/src/AssistantLocalData.tsx').AssistantLocalData;
  await act(()=>ui=R.create(React.createElement(Settings,{active:true,section:'settings',defaultOpen:true})));
  const button=name=>ui.root.findAllByType('Pressable').find(n=>text(n)===name);
  const field=()=>ui.root.findAllByType('TextInput').find(n=>n.props.accessibilityLabel==='Organizer title');
  const wait=async fn=>{for(let i=0;i<100&&!fn();i++)await R.act(async()=>new Promise(r=>setTimeout(r,10)));assert(fn());};
  await wait(()=>button('Allow local opt-ins'));assert(!button('Dictate note · English'));assert.equal(writes,0);
  await tap('Allow local opt-ins');await wait(()=>button('Enable saved preferences'));await tap('Enable saved preferences');
  await wait(()=>button('Enable local organizer'));assert(!button('Dictate note · English'));await tap('Enable local organizer');
  await wait(()=>button('Dictate note · English'));assert.equal(starts.length,beforeEntry);
  const startWrites=writes;
  await tap('Dictate note · English');await act(()=>pending.resolve('Inspect the project'));assert.equal(field().props.value,'Inspect the project');
  assert.equal(writes,startWrites);await act(()=>field().props.onChangeText('Inspect the project on Monday'));
  await tap('Review organizer item');assert.equal(writes,startWrites);assert.equal(JSON.parse(store).organizer.items.length,0);
  await tap('Confirm organizer change');await wait(()=>JSON.parse(store).organizer.items.length===1);
  assert.equal(JSON.parse(store).organizer.items[0].title,'Inspect the project on Monday');
  await wait(()=>button('Find notes'));await tap('Find notes');const searchWrites=writes;await tap('Search notes by voice · English');await act(()=>pending.resolve('project'));assert(text(ui.root).includes('Inspect the project on Monday'));assert.equal(writes,searchWrites);await tap('Close note search');
  await wait(()=>button('नोट बोलें · हिन्दी'));const afterEnglish=writes;
  await tap('नोट बोलें · हिन्दी');await act(()=>pending.resolve('आज पुस्तक पढ़ना'));assert.equal(field().props.value,'आज पुस्तक पढ़ना');
  await dispatch('change','background');await dispatch('change','active');await wait(()=>button('नोट बोलें · हिन्दी'));
  assert.equal(writes,afterEnglish);assert.equal(field().props.value,'');assert(!JSON.stringify(store).includes('पुस्तक'));
  // Typing a title while dictation is pending unmounts the recorder. A late
  // final can neither overwrite that typed draft nor populate another field.
  await tap('Dictate note · English');const late=pending;
  await act(()=>field().props.onChangeText('Typed myself'));await act(()=>late.resolve('Late result'));assert.equal(field().props.value,'Typed myself');
  assert.equal(stops.at(-1),late.id);assert.equal(writes,afterEnglish);
  await act(()=>ui.unmount());ui=null;
  assert.equal(new Set(starts.map(s=>s.id)).size,starts.length);console.log('PASS rendered optional private-note dictation: English/Hindi, final editable draft only, ownership, cancellation and late rejection. Production Settings → privacy/memory/organizer opt-ins → one local draft → edit → separate review/confirm write; background/typing preserve privacy; no network.');
 }finally{if(ui)await act(()=>ui.unmount());}
})().catch(e=>{console.error(e);process.exitCode=1;});
