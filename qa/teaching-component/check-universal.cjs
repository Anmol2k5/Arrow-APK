// Real product React tree and serialized edits/narration. Native voice, storage and GPU are
// explicitly fixtures here; the separate Android instrumentation performs real pixel checks.
const assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs'),Module=require('node:module');
const root=path.resolve(__dirname,'../..'), ts=require(root+'/mobile/node_modules/typescript');
const React=require('react'),R=require('react-test-renderer');globalThis.IS_REACT_ACT_ENVIRONMENT=true;
for(const ext of ['.tsx','.ts'])require.extensions[ext]=(m,file)=>m._compile(ts.transpileModule(fs.readFileSync(file,'utf8'),{fileName:file,compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX,target:ts.ScriptTarget.ES2022}}).outputText,file);
const cameraMoves=[],listeners=new Map(),spoken=[],writes=[],exported=[];let closed=0,raw=null,restoredCamera=null;
const on=(name,fn)=>{if(!listeners.has(name))listeners.set(name,new Set());listeners.get(name).add(fn);return{remove:()=>listeners.get(name).delete(fn)}};
const rn={Platform:{OS:'android',Version:35},Alert:{alert(){}},AppState:{currentState:'active',addEventListener:on},AccessibilityInfo:{isReduceMotionEnabled:async()=>false,addEventListener:on},StyleSheet:{create:x=>x,absoluteFill:{}},View:'View',Text:'Text',TextInput:'TextInput',Image:'Image',Pressable:'Pressable'};
let stage=null,allowed=null,cueSequence=0;
const stageNative={addListener:on,stageBuddySceneCue:async id=>{stage=id;return true;},
 leaveBuddySceneCue:async id=>{if(id===stage)stage=null;},
 consumeBuddySceneCue:async(scope,id,cue)=>{const key=[scope,id,cue].join('/');if(scope!==stage||allowed!==key)return false;allowed=null;return true;}};
const fireSceneCue=async(cue,scope=stage,id='cue-'+(++cueSequence))=>{
 assert(scope,'voice scope only exists for a presented scene');allowed=[scope,id,cue].join('/');
 await R.act(async()=>{for(const f of listeners.get('onBuddySceneCue')??[])f({scope,id,cue});});
};
const modules={ArrowUniversalAsset:{pickAsset:async()=>({id:'fixture-import',title:'Imported object',bytes:4096}),listAssets:async()=>[]},ArrowPhoneGuide:stageNative,ArrowDrawingBoard:{universalNodeBudget:()=>96,moveUniversalCamera:async (raw,action)=>{cameraMoves.push([raw,action]);return true;},captureUniversalPreview:async()=>({bookmark:JSON.stringify({version:1,projection:'orthographic',view:[0,0,0,1,1,.6,.2]}),thumbnail:'/9j/AAAA'}),restoreUniversalCamera:async (_s,c)=>{restoredCamera=JSON.parse(c);return true;},shareUniversalScene:async(s,f)=>{exported.push([s,'share:'+f]);return true;},exportUniversalScene:async (s,f)=>{exported.push([s,f]);return true;}},
 ArrowUniversalShelf:{load:async()=>raw,save:async s=>{raw=s;writes.push(s);}},ArrowLocalAssistantVoice:{addListener:on,speak:(text,locale,rate,voice,id)=>new Promise(resolve=>spoken.push({text,resolve,id})),stopLessonSpeech:async()=>{},stopRequest:async()=>{}}};
const load=Module._load;Module._load=function(r,...a){
 if(r==='react')return React;if(r==='react/jsx-runtime')return require(path.resolve(__dirname,'node_modules/react/jsx-runtime'));
 if(r==='react-native')return rn;if(r==='expo')return{requireOptionalNativeModule:n=>modules[n]??null,requireNativeView:()=>'NativeSurfaceFixture'};
 if(r==='expo-audio'||r==='expo-secure-store')return{};if(r==='expo/fetch')throw Error('unexpected provider request');return load.call(this,r,...a);
};
const {VoiceCanvas}=require(root+'/mobile/src/VoiceCanvas.tsx');
const {getActive3DSessionId,invoke3D}=require(root+'/mobile/src/universalCapability.ts');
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
 // Exercise the exact initial selection, typed command, stable camera, edit receipt,
 // and undo used by the device pixel check. This is not a hardware render test.
 await command('make it blue');
 assert.equal(surf().props.universalScene,first,'an unselected pronoun must not recolor a multi-part scene');
 assert(all(ui.root).includes('Which component? Choose its name in the parts list.'));
 await command('remove left wing');assert(!packet().nodes.some(n=>n.id==='leftWing'));
 await command('put it back');assert.equal(surf().props.universalScene,first,'restore must preserve original lesson references, material and node order');
 const initialView=state();
 await command('paint whole model blue');
 assert(all(ui.root).includes('Updated colour.'));assert(packet().nodes.every(n=>n.color==='#5B9BFF'));
 assert.deepEqual(state().highlight,initialView.highlight);assert.equal(state().focus,initialView.focus);
 await command('undo');assert(all(ui.root).includes('Undone.'));assert.equal(surf().props.universalScene,first);
 await command('make it more realistic');
 assert.equal(packet().nodes.filter(n=>n.shape==='tire').length,5,'actual edit command must refine current airliner, not route to new generation');
 await command('undo');assert.equal(surf().props.universalScene,first);
 await R.act(async()=>surf().props.onUniversalStatus({nativeEvent:{status:'ready',revision:revision()^1}}));
 assert(!all(ui.root).includes('Hardware 3D'),'stale ready from previous scene');
 await R.act(async()=>surf().props.onUniversalStatus({nativeEvent:{status:'software',revision:revision()}}));
 assert(all(ui.root).includes('Software 3D fallback'));assert(!all(ui.root).includes('Hardware 3D'));
 // Simulate ONLY the native recognized-cue boundary. Selection and edits execute
 // through the rendered product's exact foreground tool session. No microphone claim.
 const before=stage;
 await fireSceneCue('RED');assert.equal(surf().props.universalScene,first,'ambiguous selection must not recolor the scene');
 await fireSceneCue('FOCUS_ENGINE');assert.equal(state().focus,undefined,'two engines must require clarification');
 await fireSceneCue('FOCUS_RIGHT_ENGINE');assert.equal(state().focus,'rightEngine','full scene resolver must see truncated components');
 assert(stage!==before,'selection must replace the native utterance scope');
 await fireSceneCue('RED',before);assert.equal(surf().props.universalScene,first,'stale utterance targeted a new selection');
 const priorPick=surf().props.onUniversalPick,priorStatus=surf().props.onUniversalStatus,priorRevision=revision();
 await fireSceneCue('RED');const afterRed=packet();
 // Same document, older React props. Even its correct old hash cannot become the latest
 // presented frame or select an old part (selection also carries edit history).
 await R.act(async()=>priorPick({nativeEvent:{id:'leftEngine',revision:priorRevision}}));
 assert.deepEqual(packet(),afterRed);assert.equal(state().focus,'rightEngine');
 await R.act(async()=>priorStatus({nativeEvent:{status:'unavailable',revision:priorRevision}}));
 assert(!all(ui.root).includes('3D renderer unavailable'));
 await R.act(async()=>surf().props.onUniversalStatus({nativeEvent:{status:'ready'}}));
 assert(!all(ui.root).includes('Hardware 3D'),'untagged callback admitted');
 await R.act(async()=>surf().props.onUniversalPick({nativeEvent:{id:'leftEngine',revision:revision()}}));
 assert.equal(state().focus,'rightEngine','unpresented replacement accepted a pick');

 const changedNodes=afterRed.nodes.filter((n,i)=>n.color!==JSON.parse(first).nodes[i].color);
 assert.deepEqual(changedNodes.map(n=>n.id),['rightEngine'],'must not recolor sibling nodes');
 await R.act(async()=>surf().props.onUniversalStatus({nativeEvent:{status:'software',revision:revision()}}));
 await fireSceneCue('UNDO');assert.equal(surf().props.universalScene,first,'undo through same voice path');
 await R.act(async()=>priorStatus({nativeEvent:{status:'ready',revision:priorRevision}}));
 assert(!all(ui.root).includes('Hardware 3D'),'same-object Undo must not inherit an old native presentation callback');
 await R.act(async()=>surf().props.onUniversalStatus({nativeEvent:{status:'software',revision:revision()}}));
 const sessionId=getActive3DSessionId();assert(sessionId);
 const observed=await invoke3D({sessionId,requestId:'view1',operation:'inspectScene'});
 assert.equal(observed.status,'rendered');assert.equal(observed.summary.renderer,'software');
 const target=observed.summary.components.find(n=>n.visible);assert(target);
 await R.act(async()=>{const receipt=await invoke3D({sessionId,requestId:'focus1',operation:'focusComponent',sceneId:observed.summary.sceneId,expectedRevision:observed.summary.revision,targetObjectId:target.id});assert.equal(receipt.status,'accepted');});
 assert.equal(state().focus,target.id);
 await tap('More');await tap('Orthographic');assert.equal(state().projection,'orthographic');
 const focus=packet().nodes.find(n=>n.shape==='airfoil');assert(focus,'missing actual airfoil');
 await R.act(async()=>surf().props.onUniversalPick({nativeEvent:{id:focus.id,revision:revision()^1}}));assert.notEqual(state().focus,focus.id,'stale pick changed focus');
 await R.act(async()=>surf().props.onUniversalPick({nativeEvent:{id:focus.id,revision:revision()}}));assert.equal(state().focus,focus.id);
 await command('make it blue');assert.notEqual(surf().props.universalScene,first);
 // Same literal command and receipt as the Android Files test. All 87
 // parts must fit the lowest supported native quality budget (96).
 await tap('Undo');
 await command('add a blue box');
 assert(all(ui.root).includes('Added blue box 1.'));
 assert.equal(packet().title,'Passenger aeroplane');
 assert.equal(packet().nodes.length,JSON.parse(first).nodes.length+1);assert(packet().nodes.length<=96);
 assert.deepEqual(packet().nodes.filter(n=>n.id==='box-new1').map(({id,name,shape,color})=>({id,name,shape,color})),
  [{id:'box-new1',name:'blue box 1',shape:'box',color:'#5B9BFF'}]);
 await R.act(async()=>surf().props.onUniversalStatus({nativeEvent:{status:'ready',revision:revision()}}));
 assert(all(ui.root).includes('Hardware 3D · blue box 1'));
 await tap('Undo');assert.equal(surf().props.universalScene,first);
 await command('make it blue');
 const changed=surf().props.universalScene;assert.equal(state().projection,'orthographic');
 await tap('Undo');assert.equal(surf().props.universalScene,first);
 await tap('Redo');assert.equal(surf().props.universalScene,changed);
 await command('show me inside the engine');
 assert.equal(surf().props.universalScene,changed,'ambiguous engine must not be edited');
 assert(ui.root.findAllByType('Pressable').some(p=>all(p).includes('left engine')),'missing actionable choices');
 await command('the left engine');
 assert.equal(state().focus,'leftEngine');assert(packet().nodes.find(n=>n.id==='leftEngine').opacity<1);
 const inside=surf().props.universalScene;
 await command('slow down');assert.equal(state().speed,.5);
 await command('explain how it works');assert(spoken.length,'did not narrate');assert(spoken.at(-1).text.length>0);assert(state().highlight.length>0);assert.equal(state().playing,false,'no animation before native speech starts');await R.act(async()=>{for(const f of listeners.get('onVoiceProgress')??[])f({phase:'speaking',id:spoken.at(-1).id});});assert.equal(state().playing,true,'matching speech started must animate');
 const firstSpeech=spoken.at(-1);
 const nativeEvent=async(id,extra={})=>R.act(async()=>{for(const f of listeners.get('onVoiceProgress')??[])f({phase:'speaking',id,...extra});});
 await nativeEvent(firstSpeech.id,{wordStart:0,wordEnd:1});
 assert.equal(all(ui.root.findByProps({testID:'spoken-caption-token'})),firstSpeech.text.split(' ')[0]);
 await command('next step');
 await command('repeat the previous step');
 const repeated=spoken.at(-1);assert.notEqual(repeated.id,firstSpeech.id);assert.equal(repeated.text,firstSpeech.text);
 await nativeEvent(firstSpeech.id,{wordStart:5,wordEnd:12});assert.equal(state().playing,false);
 await nativeEvent(repeated.id,{wordStart:0,wordEnd:1});assert.equal(state().playing,true);
 await R.act(async()=>repeated.resolve(true));assert.equal(state().playing,false);assert.equal(spoken.at(-1).id,repeated.id,'single-step replay should stop after this caption');
 await command('switch to Hindi');assert.match(spoken.at(-1).text,/[\u0900-\u097F]/);
 await command('switch to English');assert.doesNotMatch(spoken.at(-1).text,/[\u0900-\u097F]/);
 const stale=spoken.at(-1),speechCountAtStop=spoken.length,writesAtStop=writes.length;
 await tap('Stop');await R.act(async()=>stale.resolve(true));assert.equal(state().playing,false);
 assert(all(ui.root).includes('Stopped pending work. Completed model edits are kept.'));
 assert.equal(spoken.length,speechCountAtStop,'late TTS completion must not start the next caption');
 assert.equal(writes.length,writesAtStop,'stopping review is not approval to save');
 assert.equal(surf().props.universalScene,inside,'completed model edits stay exactly intact after Stop');
 // Source state is actually serialized and reread by the UI, not an assertion that
 // Android's system picker or SAF was operated by this host test.
 await tap('Saved scenes');await tap('Save project');assert(writes.length>0,'save missing');
 const saved=JSON.parse(raw).projects[0];assert.equal(saved.scene.id,packet().id);
 assert.equal(saved.thumbnail,'/9j/AAAA');assert.equal(saved.bookmarks.length,1);
 assert(ui.root.findAllByType('Image').some(x=>x.props.accessibilityLabel.startsWith('Saved preview')));
 await tap('Camera 1');assert.equal(restoredCamera.projection,'orthographic');
 assert.equal(saved.scene.nodes.find(n=>n.id==='leftEngine').opacity,packet().nodes.find(n=>n.id==='leftEngine').opacity);
 await tap('Export JSON');assert.equal(exported.at(-1)[1],'json');
 assert.deepEqual(JSON.parse(exported.at(-1)[0]),saved.scene);
 // A GLB/glTF in view-only mode obscures the previous editable project.
 // Replaying accessibility callbacks from that former surface must not pass its
 // private scene to ANY export writer or the share chooser.
 const outputButtons=()=>ui.root.findAllByType('Pressable').filter(b=>/^(Export|Share) (JSON|GLB|PNG)$/.test(all(b)));
 const oldOutput=outputButtons().map(b=>b.props.onPress);assert.equal(oldOutput.length,6);
 const count=exported.length;await tap('Import GLB / glTF');
 assert.equal(outputButtons().length,0,'editable output controls shown for an unrelated imported asset');
 await R.act(async()=>{for(const op of oldOutput)await op();});
 assert.equal(exported.length,count,'stale callback exported the hidden editable project');
 await tap('Return to editable scene');await R.act(async()=>{for(const op of oldOutput)await op();});
 assert.equal(exported.length,count,'returning to an identical project revived an obsolete control');
 await tap('Share JSON');assert.equal(exported.at(-1)[1],'share:json');assert.deepEqual(JSON.parse(exported.at(-1)[0]),saved.scene);

 await command('make a 3D wind-powered water pump');
 assert.equal(packet().id,'assembly-wind-pump','novel composed mechanical scene not opened');
 assert(packet().nodes.some(n=>n.spin?.some(v=>v!==0)),'missing animated component');
 await tap('Open');assert.deepEqual(packet(),saved.scene,'reopen lost editable components');
 // Opening byte-identical JSON is still an explicit new document ownership. A late
 // native event for the old mount has the same revision but must not mark it ready.
 const oldSurface=surf(),oldStatus=oldSurface.props.onUniversalStatus,rev=revision();
 await tap('Open');assert.deepEqual(packet(),saved.scene);assert.notEqual(surf(),oldSurface);
 await R.act(async()=>oldStatus({nativeEvent:{status:'ready',revision:rev}}));
 assert(!all(ui.root).includes('Hardware 3D'),'late same-revision receipt crossed document ownership');
 await R.act(async()=>surf().props.onUniversalStatus({nativeEvent:{status:'ready',revision:rev}}));
 assert(all(ui.root).includes('Hardware 3D · '+packet().nodes.find(n=>n.id===saved.editor.selectedId).name));
 await command('orbit view right');assert.deepEqual(cameraMoves.at(-1),[surf().props.universalScene,'right']);
 const assembled=surf().props.universalScene;await command('separate its parts');assert.notEqual(surf().props.universalScene,assembled);
 await command('save it');assert.equal(JSON.parse(raw).version,3);assert(JSON.parse(raw).projects[0].editor.recovery.exploded.length);
 await tap('Open');await command('put everything back');assert.equal(surf().props.universalScene,assembled,'named reopen lost original assembly positions');
 await tap('Close 3D');assert.equal(closed,1);
 await R.act(async()=>ui.unmount());
 await R.act(async()=>{ui=R.create(React.createElement(VoiceCanvas,{active:true,request:'topic|airplane',close:()=>{}}));});
 assert.equal(packet().title,'Passenger aeroplane');
 assert(all(ui.root).includes('Topic-based explanation from the visible video title; not the current video frame.'),'missing topic provenance');
 await R.act(async()=>ui.unmount());
 await R.act(async()=>{ui=R.create(React.createElement(VoiceCanvas,{active:true,request:'explain|power',close:()=>{}}));});
 const circuit=surf().props.universalScene, turns=packet().nodes.find(n=>n.id==='secondaryCoil').turns;assert.equal(turns,4);
 await command('what if I double the secondary turns?');assert.match(spoken.at(-1).text,/12 × 8 \/ 8 = 12 V AC, compared with 6 V AC/);
 assert.equal(surf().props.universalScene,circuit,'hypothetical must not modify a model');assert(state().highlight.includes('primaryCoil'));
 await command('quiz me');assert.match(spoken.at(-1).text,/8 primary turns and 4 secondary turns/);
 await command('my answer is 24 volts');assert.match(spoken.at(-1).text,/turns ratio is inverted/);
 await command('my answer is 6 volts');assert.match(spoken.at(-1).text,/Correct/);
 await command('switch to Hindi');await command('मेरा उत्तर ६ वोल्ट है');assert.match(spoken.at(-1).text,/सही/);
 await command('make a 3D stack of a large red block, two small blue spheres and a silver cone');
 assert.deepEqual(packet().nodes.map(n=>n.shape),['box','sphere','sphere','cone']);
 await command('start lesson');assert.match(spoken.at(-1).text,/रचना/);
 await R.act(async()=>ui.unmount());
 // Native module handoff carries only a one-shot user utterance in memory; this UI
 // test exercises the receiving side and persisted library, not real ASR/Android launch.
 await R.act(async()=>{ui=R.create(React.createElement(VoiceCanvas,{active:true,request:'library|open my previous 3d project and highlight its right engine',close:()=>{}}));});
 assert.equal(packet().id,'airplane');assert.equal(state().focus,'rightEngine');assert.deepEqual(state().highlight,['rightEngine']);
 const beforeLocal=surf().props.universalScene;await command('make it red');const dirty=surf().props.universalScene;assert.notEqual(dirty,beforeLocal);
 await command('open project named passenger aeroplane');assert.equal(surf().props.universalScene,dirty);assert(all(ui.root).includes('unsaved edits'));
 await R.act(async()=>ui.unmount());
 const Studio=require(root+'/mobile/src/SketchStudio.tsx').SketchStudio;
 await R.act(async()=>{ui=R.create(React.createElement(Studio,{active:true}));});
 await tap('Open Sketch Studio');await tap('Box');await tap('blue');
 const board=()=>ui.root.findAllByType('View').find(v=>v.props.onResponderGrant);
 const touch=(locationX,locationY)=>({nativeEvent:{locationX,locationY}});
 await R.act(async()=>board().props.onLayout({nativeEvent:{layout:{width:320,height:180}}}));
 await R.act(async()=>{board().props.onResponderGrant(touch(36,30));board().props.onResponderRelease(touch(156,95));});
 const sourcePacket=surf().props.scenePacket;assert(sourcePacket);
 await tap('Lift sketch to 3D');assert.equal(packet().title,'Editable sketch relief');
 assert.equal(packet().nodes.length,1);assert.equal(packet().nodes[0].shape,'box');assert.equal(packet().nodes[0].color,'#1D4ED8');
 const beforeMeasure=surf().props.universalScene;
 await command('what is its volume?');assert.match(spoken.at(-1).text,/cubic model units/);
 assert.deepEqual(state().highlight,[packet().nodes[0].id]);
 await command('what if I double its depth?');assert.match(spoken.at(-1).text,/multiplies volume by 2/);assert.equal(surf().props.universalScene,beforeMeasure);
 const oldExplanation=spoken.at(-1);
 await command('make it red');assert.equal(packet().nodes[0].color,'#ED5860');
 assert(!all(ui.root).includes('multiplies volume by 2'),'old geometry answer outlived its source edit');
 await R.act(async()=>oldExplanation.resolve(true));assert.equal(state().playing,false);
 await tap('Close 3D');assert.equal(surf().props.scenePacket,sourcePacket,'3D materials must not replace original drawing');
 await tap('Show turning axis');assert(ui.root.findByProps({testID:'sketch-turn-axis'}));await tap('Pen');
 await R.act(async()=>board().props.onLayout({nativeEvent:{layout:{width:320,height:180}}}));
 await R.act(async()=>{board().props.onResponderGrant(touch(182,150));board().props.onResponderMove(touch(238,110));board().props.onResponderMove(touch(200,60));board().props.onResponderRelease(touch(216,25));});
 const ink=surf().props.scenePacket;await tap('Revolve selected profile');assert.equal(packet().nodes[0].shape,'lathe');assert.equal(packet().nodes[0].profile.length,4);
 await command('what is its volume');assert.match(spoken.at(-1).text,/turned profile/);await tap('Close 3D');assert.equal(surf().props.scenePacket,ink);
 await R.act(async()=>ui.unmount());
 // Only opening the review below cannot read/mutate past projects or mount the surface.
 const {BuddySkillWorkspace}=require(root+'/mobile/src/BuddySkillWorkspace.tsx');
 let claimed=0;const written=writes.length;
 await R.act(async()=>{ui=R.create(React.createElement(BuddySkillWorkspace,{draft:{skill:'skill.match',topic:'airplane'},active:true,close:()=>{},onDocument:()=>claimed++}));});
 await tap('Editable 3D workspace');await tap('Open this tool for review');assert.equal(claimed,0);assert.equal(ui.root.findAllByType('NativeSurfaceFixture').length,0);
 await tap('Open editable 3D workspace');assert.equal(claimed,1);assert.equal(packet().title,'Passenger aeroplane');assert(packet().nodes.length>18);
 await command('paint whole model blue');assert(packet().nodes.every(n=>n.color==='#5B9BFF'),'requested edit changes each serialized material');
 assert.equal(writes.length,written);await R.act(async()=>ui.unmount());console.log('PASS reviewed first-party skill to editable 3D scene packet. No GPU or provider claim.');
 console.log('PASS real VoiceCanvas → airliner >18 nodes → native pick → material edit → ambiguous engine rejection → inside left engine → slow down → synchronized highlights → Stop rejecting late speech → explicit save → offline composed pump → reopen editable scene. Native services are simulated; no speech recognition or GPU claims here.');
})().catch(e=>{console.error(e);process.exitCode=1;});
