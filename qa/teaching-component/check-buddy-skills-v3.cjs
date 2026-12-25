const assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs'),Module=require('node:module');
const root=path.resolve(__dirname,'../..'), ts=require(root+'/mobile/node_modules/typescript');
const React=require('react'),R=require('react-test-renderer');globalThis.IS_REACT_ACT_ENVIRONMENT=true;
for(const ext of ['.tsx','.ts'])require.extensions[ext]=(m,file)=>m._compile(ts.transpileModule(fs.readFileSync(file,'utf8'),{fileName:file,compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX,target:ts.ScriptTarget.ES2022}}).outputText,file);
const listeners=new Map();let sent=0;const wrapped=(name,fn)=>{if(!listeners.has(name))listeners.set(name,new Set());listeners.get(name).add(fn);return{remove:()=>listeners.get(name).delete(fn)}};
let storage=null,draft=null,alertButtons=[];const exported=[];
const sketchModule={async loadSketchDraft(){return draft},async storeSketchDraft(value){draft=value},async deleteSketchDraft(){draft=null},async loadSketchShelf(){return storage;},async storeSketchShelf(value){storage=value;},async exportSketch(scene,format){exported.push([scene,format]);return true;}};
const rn={Alert:{alert(_title,_body,buttons){alertButtons=buttons;}},Platform:{OS:'android',Version:35},AppState:{currentState:'active',addEventListener:wrapped},AccessibilityInfo:{isReduceMotionEnabled:async()=>false,addEventListener:wrapped},StyleSheet:{create:a=>a,absoluteFill:{}},View:'View',Text:'Text',Pressable:'Pressable',TextInput:'TextInput'};
let key=null, reads=0;let mockInk=null;
const spoken=[];
const speaker={addListener:()=>({remove(){}}),stopRequest:async()=>{},speak:text=>new Promise(resolve=>spoken.push({text,resolve}))};
let sealed=null,noteReads=0,noteWrites=0,delayRead=null;
const secureStore={WHEN_UNLOCKED_THIS_DEVICE_ONLY:0,async getItemAsync(){noteReads++;return delayRead?await delayRead():sealed;},
 async setItemAsync(_key,v){noteWrites++;sealed=v;},async deleteItemAsync(){noteWrites++;sealed=null;}};
const load=Module._load;Module._load=function(r,...a){if(r==='react')return React;if(r==='react/jsx-runtime')return require(path.resolve(__dirname,'node_modules/react/jsx-runtime'));
 if(r==='react-native')return rn;if(r==='expo')return{requireOptionalNativeModule:name=>name==='ArrowPhoneGuide'?{takeBuddySkillDraft:async input=>{reads++;if(input!==key)return null;key=null;return {skill:'drawing.review',topic:'car'}}}:name==='ArrowDrawingBoard'?sketchModule:name==='ArrowLocalAssistantVoice'?speaker:null,requireNativeView:()=>'SceneCanvas'};if(r==='expo-audio')return{};if(r==='expo-secure-store')return secureStore;if(r==='expo/fetch'){sent++;if(mockInk)return {fetch:mockInk};throw Error('Unexpected network fetch');}return load.call(this,r,...a);};
const {BuddySkillWorkspace:C,takeBuddySkillDraft}=require(root+'/mobile/src/BuddySkillWorkspace.tsx');
const {stopCurrentIslandActivity}=require(root+'/mobile/src/assistantStop.ts');
const allText=x=>typeof x==='string'?x:(x.children||[]).map(allText).join('');
(async()=>{
 let ui,claims=0;
 assert.equal(await takeBuddySkillDraft('bad'),null);assert.equal(reads,0);
 key='1234567890abcdef1234567890abcdef';
 const first=await takeBuddySkillDraft(key);assert.equal(first.topic,'car');assert.equal(await takeBuddySkillDraft('1234567890abcdef1234567890abcdef'),null);
 async function mount(d,ownsDraft){await R.act(async()=>{ui=R.create(React.createElement(C,{active:true,draft:d,close(){},ownsDraft,onDocument(){claims++;}}));});}
 const buttons=()=>ui.root.findAllByType('Pressable');
 async function tap(label){const b=buttons().find(b=>allText(b)===label);assert.ok(b,'Missing '+label);await R.act(async()=>b.props.onPress());}
 await mount(first);assert.equal(claims,0);await tap('Open editable sketch offline');assert.equal(claims,1);
 assert.ok(allText(ui.root).includes('Car'));assert.ok(ui.root.findByType('SceneCanvas'));assert.equal(sent,0);assert.equal(storage,null);
 await R.act(async()=>ui.unmount());
 await mount({skill:'teaching.review',topic:'y = 2x + 3'});await tap('Open interactive lesson offline');assert.equal(claims,2);
 const renderer=ui.root.findByType('SceneCanvas');assert.ok(renderer);await tap('Show completed drawing');assert.ok(ui.root.findByType('SceneCanvas').props.cursorMs>0);
 assert.equal(spoken.length,0);assert.equal(sent,0);await R.act(async()=>ui.unmount());
 await mount({skill:'teaching.review',topic:'latent space interpolation'});assert.ok(!buttons().some(b=>allText(b)==='Open interactive lesson offline'));await tap('Review a model request instead');
 assert.equal(ui.root.findAllByType('TextInput').find(t=>t.props.accessibilityLabel==='Teaching topic or question').props.value,'latent space interpolation');
 assert.equal(sent,0);await R.act(async()=>ui.unmount());
 await mount(first);const late=buttons().find(b=>allText(b)==='Open editable sketch offline').props.onPress;
 await R.act(async()=>{stopCurrentIslandActivity();late();late();});assert.equal(claims,2);
 assert.ok(allText(ui.root).includes('Skill request stopped'));assert.equal(sent,0);await R.act(async()=>ui.unmount());
 await mount(first);await tap('Open editable sketch offline');assert.equal(claims,3);await R.act(async()=>stopCurrentIslandActivity());
 assert.ok(ui.root.findByType('SceneCanvas'));assert.equal(claims,3);assert.equal(sent,0);await R.act(async()=>ui.unmount());
 // A voice request about an unknown video moment must start with evidence,
 // not the title, active player's audio or an automatic provider invocation.
 await mount({skill:'teaching.excerpt',topic:'previous-hi'});await tap('Choose the previous supplied subtitle');
 async function fillCue(label,value){const field=ui.root.findAllByType('TextInput').find(t=>t.props.accessibilityLabel===label);assert.ok(field);await R.act(async()=>field.props.onChangeText(value));}
 await fillCue('Timed subtitle excerpt','00:00.000 --> 00:05.000\ny = 2x² + 3x - 1\n\n00:05.000 --> 00:10.000\nThe next topic.');
 await fillCue('Observed video time','0:01');await tap('Find the preceding supplied cue locally');assert.ok(allText(ui.root).includes('No earlier supplied cue'));
 await fillCue('Observed video time','0:07');await tap('Find the preceding supplied cue locally');await tap('Use only this cue in lesson draft');
 assert.ok(allText(ui.root).includes('y = 2x² + 3x - 1'));assert.ok(!allText(ui.root).includes('The next topic.'));
 await tap('Plot this equation offline');assert.equal(claims,4);assert.ok(ui.root.findByType('SceneCanvas'));assert.ok(allText(ui.root).includes('वीडियो के समीकरण का ग्राफ'));assert.equal(sent,0);
 await R.act(async()=>ui.unmount());await mount({skill:'teaching.excerpt',topic:'current-en'});await tap('Choose the current supplied subtitle');
 await tap('Discard transcript');await fillCue('Teaching relay HTTPS address','https://fixture.example/v1/chat');await fillCue('Teaching relay access token','r'+'ab'.repeat(16));await tap('Review lesson request');assert.ok(allText(ui.root).includes('Select a timed subtitle first'));
 assert.equal(sent,0);await R.act(async()=>ui.unmount());
 // Blur with AppState still "active" (Android window focus lost) and a
 // parent receipt invalidated in the same turn both win over a queued click.
 await mount(first);let buttonAfterBlur=buttons().find(b=>allText(b)==='Open editable sketch offline').props.onPress;
 await R.act(async()=>{for(const f of [...listeners.get('blur')])f();buttonAfterBlur();});
 assert.equal(claims,4);assert.equal(sent,0);await R.act(async()=>ui.unmount());
 let owner=true;await mount(first,()=>owner);const buttonAfterRoute=buttons().find(b=>allText(b)==='Open editable sketch offline').props.onPress;
 await R.act(async()=>{owner=false;buttonAfterRoute();});assert.equal(claims,4);await R.act(async()=>ui.unmount());
 // Real repository and production note-search view over disposable
 // synthetic encrypted-store boundary. Search requires a review tap, filters
 // out reminders/private siblings, writes nothing and never uses voice/network.
 const {repository}=require(root+'/mobile/src/assistantLocalRepository.ts');
 await repository.mutate({kind:'privacy',enabled:false});
 await repository.mutate({kind:'memory',enabled:true});await repository.mutate({kind:'organizer',operation:'enable'});
 await repository.mutate({kind:'organizer_add',entry:{kind:'note',title:'Calculus project ideas',due:null}});
 await repository.mutate({kind:'organizer_add',entry:{kind:'note',title:'Unrelated fixture',due:null}});
 await repository.mutate({kind:'organizer_add',entry:{kind:'reminder',title:'Calculus project tomorrow',due:'2026-12-26'}});
 const beforeNoteReads=noteReads,beforeNoteWrites=noteWrites;
 const note={skill:'organizer.find-note',topic:'calculus'};
 await mount(note);assert.equal(noteReads,beforeNoteReads);assert.ok(!allText(ui.root).includes('Calculus project ideas'));
 await tap('Search saved notes once locally');assert.equal(noteReads,beforeNoteReads+1);
 assert.ok(allText(ui.root).includes('Calculus project ideas'));assert.ok(!allText(ui.root).includes('Unrelated fixture'));
 assert.ok(!allText(ui.root).includes('Calculus project tomorrow'));assert.equal(noteWrites,beforeNoteWrites);
 const oldSearch=buttons().find(b=>allText(b)==='Search saved notes once locally').props.onPress;
 await R.act(async()=>oldSearch());assert.equal(noteReads,beforeNoteReads+1);
 await R.act(async()=>stopCurrentIslandActivity());assert.ok(!allText(ui.root).includes('Calculus project ideas'));
 await R.act(async()=>oldSearch());assert.equal(noteReads,beforeNoteReads+1);await R.act(async()=>ui.unmount());
 // A pending secure-store read returning after Stop must not expose results.
 let releaseRead;delayRead=()=>new Promise(resolve=>releaseRead=resolve);
 await mount(note);await tap('Search saved notes once locally');assert.equal(typeof releaseRead,'function');
 await R.act(async()=>{stopCurrentIslandActivity();releaseRead(sealed);});delayRead=null;
 assert.ok(!allText(ui.root).includes('Calculus project ideas'));await R.act(async()=>ui.unmount());
 // A privacy change invalidates a displayed result and clears the underlying owner.
 await mount(note);await tap('Search saved notes once locally');assert.ok(allText(ui.root).includes('Calculus project ideas'));
 await R.act(async()=>{await repository.mutate({kind:'privacy',enabled:true});});
 assert.ok(!allText(ui.root).includes('Calculus project ideas'));await R.act(async()=>ui.unmount());
 await mount(note);await tap('Search saved notes once locally');assert.ok(allText(ui.root).includes('Saved notes are unavailable'));
 assert.equal(spoken.length,0);assert.equal(sent,0);await R.act(async()=>ui.unmount());
 console.log('Reviewed local note lookup: actual storage query, note-only result selection, one-use read, no write/upload/speech, late Stop and privacy invalidation.');
 // Use a real foreground PhoneAgentGoalComposer; only the Expo fetch transport
 // is simulated. A Stop and stale React callback share the same JS turn.
 const {PhoneAgentGoalComposer:G}=require(root+'/mobile/src/PhoneAgentGoalComposer.tsx');
 let applied=0;
 let end;
 const input=(label)=>ui.root.findAllByType('TextInput').find(t=>t.props.accessibilityLabel===label);
 const press=(label)=>buttons().find(b=>allText(b)===label).props.onPress;
 async function openGoal(){
   await tap('Draft steps from a goal');
   await R.act(async()=>input('Goal, e.g. Search for electric cars, then scroll').props.onChangeText('scroll down'));
 }
 await R.act(async()=>{ui=R.create(React.createElement(G,{onDraft:steps=>{assert.equal(steps[0].verb,'forward');applied++;}}));});
 await openGoal();await tap('Preview offline draft');const staleApply=press('Use offline draft');
 await R.act(async()=>{stopCurrentIslandActivity();staleApply();});assert.equal(applied,0);
 await openGoal();await tap('Preview offline draft');const oneUse=press('Use offline draft');
 await R.act(async()=>{oneUse();oneUse();});assert.equal(applied,1);assert.equal(sent,0);
 await openGoal();
 await R.act(async()=>{input('HTTPS relay address').props.onChangeText('https://fixture.example/v1/chat');input('Relay access token').props.onChangeText('r'+'ab'.repeat(16));});
 await tap('Review goal request');assert.equal(sent,0);let fixtureSignal;
 mockInk=(_url,opts)=>{fixtureSignal=opts.signal;return new Promise(resolve=>end=resolve);};
 await tap('Send goal for an editable draft');assert.equal(typeof end,'function');assert.equal(fixtureSignal.aborted,false);
 await R.act(async()=>{stopCurrentIslandActivity();assert.equal(fixtureSignal.aborted,true);
   end(new Response('{"type":"delta","text":"{\"version\":1,\"steps\":[{\"verb\":\"forward\",\"label\":\"\",\"text\":\"\"}]}"}\n{"type":"done"}\n',
       {headers:{'Content-Type':'application/x-ndjson'}}));});
 assert.equal(applied,1);assert.equal(sent,1);mockInk=null;await R.act(async()=>ui.unmount());
 // Actual reviewed product UIs expose fixed transport failure reasons.
 // No extra request, automatic provider substitution, returned document or raw body.
 let failureCalls=0;
 mockInk=(_url,opts)=>{failureCalls++;assert.equal(JSON.parse(opts.body).messages.length,1);return Promise.resolve(new Response('private upstream fixture body',{status:429}));};
 await R.act(async()=>{ui=R.create(React.createElement(G,{onDraft:()=>{applied++;}}));});
 await openGoal();
 await R.act(async()=>{input('HTTPS relay address').props.onChangeText('https://fixture.example/v1/chat');input('Relay access token').props.onChangeText('r'+'ab'.repeat(16));});
 await tap('Review goal request');assert.equal(failureCalls,0);
 await tap('Send goal for an editable draft');assert.ok(allText(ui.root).includes('rate limited'));assert.ok(allText(ui.root).includes('Nothing ran'));
 assert.ok(!allText(ui.root).includes('private upstream'));assert.equal(applied,1);assert.equal(failureCalls,1);await R.act(async()=>ui.unmount());
 mockInk=()=>{failureCalls++;return Promise.resolve(new Response('provider token leaked fixture',{status:503}));};
 await mount({skill:'teaching.review',topic:'latent space interpolation'});await tap('Review a model request instead');
 await fillCue('Teaching relay HTTPS address','https://fixture.example/v1/chat');await fillCue('Teaching relay access token','r'+'ab'.repeat(16));
 await tap('Review lesson request');assert.equal(failureCalls,1);
 await tap('Send reviewed lesson request');assert.ok(allText(ui.root).includes('selected provider is unavailable'));assert.ok(!allText(ui.root).includes('provider token leaked'));
 assert.equal(claims,4);assert.equal(failureCalls,2);await R.act(async()=>ui.unmount());
 mockInk=()=>{failureCalls++;return Promise.resolve(new Response('private denied fixture',{status:401}));};
 await mount({skill:'drawing.review',topic:'abstract landscape'});await tap('Review a model request instead');
 await fillCue('Sketch relay HTTPS address','https://fixture.example/v1/chat');await fillCue('Sketch relay access token','r'+'ab'.repeat(16));
 await tap('Review sketch request');assert.equal(failureCalls,2);
 await tap('Send reviewed sketch request');assert.ok(allText(ui.root).includes('relay denied access'));assert.ok(!allText(ui.root).includes('private denied'));
 assert.equal(claims,4);assert.equal(failureCalls,3);mockInk=null;await R.act(async()=>ui.unmount());
 console.log('Actual reviewed skill/goal product: typed fixed HTTP failures; no silent provider switch, dispatch, drawing or lesson from failure.');
 console.log('Goal composer: single-use offline preview, emergency Stop wins over captured callbacks and aborts in-flight mock, no stale model draft.');
 console.log('Mounted genuine Buddy sketch, whiteboard and provider review: exact consented input, editable geometry, teaching progress; zero live model calls or writes. Native transport mocked.');
})().catch(e=>{console.error(e);process.exitCode=1;});
