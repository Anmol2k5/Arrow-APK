// Real Studio, review panels, drawing compiler and local dictation UI with
// deterministic React Native, mic and relay fixtures. Never sends real HTTP.
const assert = require('node:assert/strict');
const path = require('node:path');
const fs = require('node:fs');
const Module = require('node:module');
const root = path.resolve(__dirname,'../..');
const ts = require(root+'/mobile/node_modules/typescript');
const React = require('react');
const Renderer = require('react-test-renderer');
globalThis.IS_REACT_ACT_ENVIRONMENT = true;
for(const ext of ['.tsx','.ts'])require.extensions[ext]=(m,file)=>m._compile(ts.transpileModule(fs.readFileSync(file,'utf8'),{fileName:file,
  compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX,target:ts.ScriptTarget.ES2022},
}).outputText,file);
const listeners=new Map();
const listen=(name,fn)=>{
  if(!listeners.has(name))listeners.set(name,new Set());
  listeners.get(name).add(fn);
  return{remove:()=>listeners.get(name).delete(fn)};
};
const emit=(name,value)=>{for(const fn of [...(listeners.get(name)??[])])fn(value);};
const rn={
  Platform:{OS:'android',Version:35}, AppState:{currentState:'active',addEventListener:listen},
  AccessibilityInfo:{isReduceMotionEnabled:async()=>false,addEventListener:listen},
  StyleSheet:{create:a=>a,absoluteFill:{}}, View:'View', Text:'Text', Pressable:'Pressable', TextInput:'TextInput', Alert:{alert:()=>{}},
};
const reply={
  version:1,title:'Relay lighthouse sketch',elements:[
    {id:'tower',kind:'rect',color:'blue',startMs:0,durationMs:600,x:.44,y:.28,w:.13,h:.55},
    {id:'beam',kind:'arrow',color:'amber',startMs:500,durationMs:600,x1:.54,y1:.4,x2:.86,y2:.22},
  ],
};
const modelRequests=[];
let modelStops=0;
const plan={available:async()=>true,login:async()=>['test-model','alternative'],
  ask:(model,text)=>new Promise(resolve=>modelRequests.push({model,text,resolve})),
  stop:async()=>{modelStops++},clear:async()=>{}};
const fixtureSends=[],dictations=[],stopped=[];
const speech={
  dictate:(language,id)=>new Promise(resolve=>dictations.push({language,id,resolve})),
  finishDictation:async()=>{},
  stopRequest:async id=>{stopped.push(id);},
  addListener:()=>({remove(){}}),
};
const stream=()=>new Response(
  JSON.stringify({type:'delta',text:JSON.stringify(reply)})+'\n{"type":"done"}\n',
  {headers:{'content-type':'application/x-ndjson'}},
);
const load=Module._load;
Module._load=function(r,...args) {
  if(r==='react')return React;
  if(r==='react/jsx-runtime')return require(path.resolve(__dirname,'node_modules/react/jsx-runtime'));
  if(r==='react-native')return rn;
  if(r==='expo')return{requireOptionalNativeModule:name=>name==='ArrowLocalAssistantVoice'?speech:name==='ArrowChatGptPlan'?plan:null,requireNativeView:()=>'SceneCanvas'};
  if(r==='expo-audio')return{getRecordingPermissionsAsync:async()=>({granted:true})};
  if(r==='expo-secure-store')return{};
  if(r==='expo/fetch')return{fetch:(url,opts)=>new Promise(resolve=>fixtureSends.push({url,opts,resolve}))};
  return load.call(this,r,...args);
};
const {SketchStudio}=require(root+'/mobile/src/SketchStudio.tsx');
const allText=x=>typeof x==='string'?x:(x.children||[]).map(allText).join('');
(async()=>{
  let ui;
  await Renderer.act(async()=>{ui=Renderer.create(React.createElement(SketchStudio,{active:true}));});
  const buttons=()=>ui.root.findAllByType('Pressable');
  const button=label=>{
    const el=buttons().find(b=>allText(b)===label);assert.ok(el,'no button '+label);return el;
  };
  async function tap(label){const b=button(label);assert.ok(!b.props.disabled,label+' disabled');await Renderer.act(async()=>{b.props.onPress();});}
  const field=label=>{
    const el=ui.root.findAllByType('TextInput').find(f=>f.props.accessibilityLabel===label);
    assert.ok(el,'no field '+label);return el;
  };
  const input=async(label,value)=>Renderer.act(async()=>{field(label).props.onChangeText(value);});
  const canvas=()=>ui.root.findAllByType('SceneCanvas');
  const packet=(i=0)=>JSON.parse(canvas()[i].props.scenePacket);
  const drawingTarget=()=>ui.root.findAllByType('View').find(v=>v.props.onResponderGrant);
  const tapAt=(locationX,locationY)=>({nativeEvent:{locationX,locationY}});

  await tap('Open Sketch Studio');
  assert.match(allText(ui.root),/Blank sketch/);
  await tap('Canvas 3D');await tap('Rocket');
  const frame=()=>canvas()[0].props.modelFrame;
  const rocket=frame();assert.match(rocket,/^parts;/);
  await tap('Separate parts');assert.notEqual(frame(),rocket);
  await tap('Assemble');assert.equal(frame(),rocket);
  await tap('Inspect parts');await tap('Hide 2 cone');assert.notEqual(frame(),rocket);
  await tap('Show all');assert.equal(frame(),rocket);
  await tap('Build with AI');await tap('Connect ChatGPT');
  await input('3D description','a tower');await tap('Review 3D request');
  assert.equal(modelRequests.length,0);
  await tap('Send and build');assert.equal(modelRequests[0].model,'test-model');
  assert.match(modelRequests[0].text,/a tower/);
  const reply3d='[["cone","red",0,0,0,60,90,60,0,0,0]]';
  await tap('Stop building');
  await Renderer.act(async()=>modelRequests[0].resolve(reply3d));
  assert.equal(modelStops,1);assert.ok(field('3D description'));
  await tap('Review 3D request');await tap('Send and build');
  await Renderer.act(async()=>emit('blur'));
  await Renderer.act(async()=>{modelRequests[1].resolve(reply3d);emit('focus')});
  assert.equal(modelStops,2);assert.ok(field('3D description'));
  await tap('Review 3D request');await tap('Send and build');
  await Renderer.act(async()=>modelRequests[2].resolve(reply3d));
  assert.match(frame(),/^parts;3:1:/);
  await tap('Previous model');assert.equal(frame(),rocket);
  await tap('Inspect parts');await tap('Hide 2 cone');
  await tap('Edit with AI');
  await input('3D description','Add a fin');
  await tap('Model · test-model');
  await tap('Test 3D connection');
  assert.equal(modelRequests[3].model,'alternative');
  assert.ok(!modelRequests[3].text.includes('Add a fin'));
  assert.ok(!modelRequests[3].text.includes('cylinder'));
  await Renderer.act(async()=>modelRequests[3].resolve(reply3d));
  assert.match(allText(ui.root),/test shape did not match/);
  await tap('Test 3D connection');
  await Renderer.act(async()=>modelRequests[4].resolve('[["sphere","red",0,0,0,60,60,60,0,0,0]]'));
  assert.match(allText(ui.root),/Live check passed/);
  assert.match(frame(),/^parts;1:1:/);
  await tap('Review 3D request');
  assert.match(allText(ui.root),/7 visible parts/);
  await tap('Send and build');
  assert.ok(modelRequests[5].text.includes('Existing parts'));
  assert.ok(!modelRequests[5].text.split('Existing parts: ')[1].includes('"cone","red"'));
  await Renderer.act(async()=>modelRequests[5].resolve('invalid response'));
  assert.match(allText(ui.root),/3D data was invalid/);
  await tap('Back to model');await tap('Show all');assert.equal(frame(),rocket);
  await tap('Back to sketch');
  await tap('Arrow');
  await Renderer.act(async()=>drawingTarget().props.onLayout({nativeEvent:{layout:{width:320,height:180}}}));
  await Renderer.act(async()=>{
    drawingTarget().props.onResponderGrant(tapAt(20,20));
    drawingTarget().props.onResponderMove(tapAt(220,135));
    drawingTarget().props.onResponderRelease(tapAt(235,145));
  });
  assert.equal(packet().length,1);assert.equal(packet()[0].paths.length,3);

  await tap('Generate an animated sketch');
  const describe=async()=>{await tap('Shapes and labels');await input('Sketch description','A lighthouse under clouds');};
  const relay=()=>input('Sketch relay HTTPS address','https://relay.example');
  const token=()=>input('Sketch relay access token','A'.repeat(35));
  await describe();await relay();await token();await tap('Anthropic');
  await tap('Review sketch request');
  assert.equal(fixtureSends.length,0);
  assert.match(allText(ui.root),/Anthropic via https:\/\/relay.example\/v1\/chat/);
  const staleSend=button('Send reviewed sketch request').props.onPress;
  await tap('Send reviewed sketch request');
  assert.equal(fixtureSends[0].url,'https://relay.example/v1/chat');
  assert.equal(JSON.parse(fixtureSends[0].opts.body).provider,'anthropic');
  await Renderer.act(async()=>emit('blur'));
  assert.ok(fixtureSends[0].opts.signal.aborted);
  await Renderer.act(async()=>{fixtureSends[0].resolve(stream());staleSend();});
  assert.equal(fixtureSends.length,1);
  await Renderer.act(async()=>emit('focus'));
  assert.equal(packet().length,1,'backgrounded request left original board unchanged');

  await tap('Generate an animated sketch');
  await describe();await relay();await token();await tap('Review sketch request');await tap('Send reviewed sketch request');
  await Renderer.act(async()=>{fixtureSends[1].resolve(stream());});
  assert.equal(packet().length,2);button('Use this sketch');
  await Renderer.act(async()=>new Promise(r=>setTimeout(r,100)));
  assert.ok(canvas()[0].props.cursorMs>0,'creative sketch actually animates');
  await tap('Use this sketch');
  assert.match(allText(ui.root),/Replace the current board/);
  await tap('Replace current sketch');
  assert.deepEqual(packet().map(m=>m.id),['tower','beam']);

  await tap('Select object');
  await Renderer.act(async()=>{drawingTarget().props.onResponderGrant(tapAt(160,80));drawingTarget().props.onResponderRelease(tapAt(160,80));});
  assert.match(allText(ui.root),/Selected: tower/);
  const beforeTurn=packet();await tap('Rotate right 90°');
  assert.notDeepEqual(packet()[0].paths,beforeTurn[0].paths);assert.deepEqual(packet()[1],beforeTurn[1]);
  await tap('Undo sketch edit');assert.deepEqual(packet(),beforeTurn);await tap('Redo sketch edit');
  assert.notDeepEqual(packet()[0].paths,beforeTurn[0].paths);await tap('Undo sketch edit');
  await tap('Bring to front');assert.deepEqual(packet().map(x=>x.id),['beam','tower']);
  const towerX=packet()[1].paths[0][0][0];await tap('Right');assert.ok(packet()[1].paths[0][0][0]>towerX);
  await tap('Undo sketch edit');await tap('Undo sketch edit');
  assert.deepEqual(packet().map(x=>x.id),['tower','beam']);
  await tap('Edit sketch by voice');
  await tap('Mark 1: rect');
  await tap('हिन्दी (भारत)');await tap('Dictate');
  assert.equal(dictations[0].language,'hi-IN');
  await Renderer.act(async()=>{dictations[0].resolve('इसे लाल कर दो');});
  assert.equal(field('Sketch edit command').props.value,'इसे लाल कर दो');
  assert.equal(packet(1)[0].color,'#B42352','dictation previews the selected object immediately');
  assert.equal(packet()[0].color,'#1D4ED8','spoken words did not edit the board');
  await input('Sketch edit command','make it purple');await tap('Review sketch edit');
  assert.equal(packet(1)[0].color,'#6D28D9','color changed only in preview');
  assert.equal(packet()[0].color,'#1D4ED8');
  const staleApply=button('Apply reviewed sketch edit').props.onPress;
  await tap('Mark 2: arrow');
  await Renderer.act(async()=>staleApply());
  assert.equal(packet()[0].color,'#1D4ED8','changing the selected mark revoked the old edit');
  await input('Sketch edit command','make it purple');await tap('Review sketch edit');await tap('Apply reviewed sketch edit');
  assert.equal(packet()[1].color,'#6D28D9','only the selected arrow changed');
  assert.equal(packet()[0].color,'#1D4ED8');
  await tap('Undo sketch edit');assert.equal(packet()[1].color,'#92400E');
  await tap('Undo sketch edit');assert.equal(packet().length,1);

  await tap('Mark 1: arrow');await tap('Dictate');
  const mic=dictations[1];assert.ok(mic);
  await Renderer.act(async()=>emit('blur'));assert.ok(stopped.includes(mic.id));
  await Renderer.act(async()=>{mic.resolve('delete');emit('focus');});
  assert.equal(packet().length,1,'blur cancelled speech; no command auto-applied');
  await tap('Edit sketch by voice');
  await tap('Dictate');
  await Renderer.act(async()=>dictations[2].resolve('Draw a blue circle on the left then draw a red box on the right then connect the circle to the box'));
  assert.equal(packet().length,1,'draft is not applied before approval');
  assert.equal(packet(1).length,4);
  await tap('Apply reviewed sketch edit');
  assert.equal(packet().length,4);
  await tap('Stop sketch replay');
  await tap('Undo sketch edit');assert.equal(packet().length,1,'one undo removes all three marks');
  await tap('Redo sketch edit');assert.equal(packet().length,4);
  // User-visible reviewed local composition and contextual third wheel. Existing
  // marks stay intact; actual production renderer receives separate vector paths.
  const originalCount=packet().length;
  await tap('Edit sketch by voice');
  await input('Sketch edit command','draw a car on the center');await tap('Review sketch edit');
  assert.equal(packet().length,originalCount);assert.equal(packet(1).length,originalCount+10);
  await tap('Apply reviewed sketch edit');assert.ok(packet().some(m=>m.id==='car1-body'));
  await tap('Stop sketch replay');await tap('Edit sketch by voice');
  await input('Sketch edit command','make it red');await tap('Review sketch edit');await tap('Apply reviewed sketch edit');
  assert.equal(packet().find(m=>m.id==='car1-body').color,'#B42352');
  const priorWheel=packet().find(m=>m.id==='car1-wheel-1').paths[0][0][0];
  await input('Sketch edit command','move it left');await tap('Review sketch edit');await tap('Apply reviewed sketch edit');
  assert.ok(packet().find(m=>m.id==='car1-wheel-1').paths[0][0][0]<priorWheel);

  await input('Sketch edit command','add another wheel');await tap('Review sketch edit');await tap('Apply reviewed sketch edit');
  assert.ok(packet().some(m=>m.id==='car1-wheel-3'));assert.equal(packet().length,originalCount+12);
  await tap('Stop sketch replay');await tap('Undo sketch edit');assert.ok(!packet().some(m=>m.id==='car1-wheel-3'));
  assert.equal(fixtureSends.length,2,'no local voice command was uploaded');
  await Renderer.act(async()=>{ui.unmount();});
  console.log('PASS: sketch drawing, reviewed provider request/abort, animated generation, confirmed replacement, offline Hindi dictation, edit preview, stale target rejection, undo and focus cancellation (mocked Android + relay).');
})().catch(error=>{console.error(error);process.exitCode=1;});
