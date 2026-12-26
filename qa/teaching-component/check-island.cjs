const assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs'),Module=require('node:module');
const root=path.resolve(__dirname,'../..'), ts=require(root+'/mobile/node_modules/typescript');
const React=require('react'),R=require('react-test-renderer');globalThis.IS_REACT_ACT_ENVIRONMENT=true;
for(const ext of ['.tsx','.ts'])require.extensions[ext]=(m,file)=>m._compile(ts.transpileModule(fs.readFileSync(file,'utf8'),{fileName:file,compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX,target:ts.ScriptTarget.ES2022}}).outputText,file);
const load=Module._load;
Module._load=function(name,...args){
  if(name==='react')return React;
  if(name==='react/jsx-runtime')return require(path.resolve(__dirname,'node_modules/react/jsx-runtime'));
  if(name==='react-native')return {ActivityIndicator:'Spinner',Pressable:'Button',StyleSheet:{create:s=>s},Text:'Text',View:'View'};
  return load.call(this,name,...args);
};
const {ActivityIsland,useIslandActivity,useAssistantStopParticipant,attachNativeAssistantStop,stopCurrentIslandActivity,requestAssistantEmergencyStop}=require(root+'/mobile/src/ActivityIsland.tsx');
let stops=0,finishes=0;
function Screen({phase,level,active}){
  useIslandActivity(phase,['listening','processing','waiting','replying','speaking'].includes(phase)?()=>stops++:undefined,level,()=>finishes++);
  return React.createElement(ActivityIsland,{active},'Header');
}
const text=x=>typeof x==='string'?x:(x.children||[]).map(text).join('');
(async()=>{
  let ui;
  const render=(phase,level,active=true)=>R.act(async()=>{
    const tree=React.createElement(Screen,{phase,level,active});
    if(ui)ui.update(tree);else ui=R.create(tree);
  });
  const buttons=()=>ui.root.findAllByType('Button');
  const press=i=>R.act(async()=>buttons()[i].props.onPress());
  await render(null);assert.equal(text(ui.root),'Header');
  await render('listening',0.2);await press(0);
  await render('listening',0.8);assert.equal(buttons()[0].props.accessibilityState.expanded,true);
  assert.equal(text(buttons()[1]),'Finish');await press(1);assert.equal(finishes,1);
  const stale=buttons()[2].props.onPress;
  await render('processing');assert.equal(buttons().length,2);
  await render('waiting');await render('replying');stale();assert.equal(stops,0);
  await press(1);assert.equal(stops,1);
  await render('done');assert.match(text(ui.root),/Reply ready/);
  await press(1);assert.equal(text(ui.root),'Header');
  await render('failed');assert.match(text(ui.root),/interrupted/);
  await render('speaking',undefined,false);assert.equal(text(ui.root),'Header');
  await R.act(async()=>ui.unmount());
  const stopped=[];
  function Producer({name,phase,canStop}){
    useIslandActivity(phase,canStop?()=>stopped.push(name):undefined);
    return null;
  }
  function Multi({second,canStop}){
    return React.createElement(React.Fragment,null,
      React.createElement(Producer,{name:'mic',phase:'listening',canStop:true}),
      React.createElement(Producer,{name:'other',phase:second,canStop}),
      React.createElement(ActivityIsland,{active:true},'Header'));
  }
  await R.act(async()=>{ui=R.create(React.createElement(Multi,{second:'done',canStop:false}));});
  assert.match(text(ui.root),/Listening/); // a transient reply doesn't cover the mic
  await R.act(async()=>{ui.update(React.createElement(Multi,{second:'waiting',canStop:true}));});
  assert.match(text(ui.root),/Thinking/);
  await R.act(async()=>{stopCurrentIslandActivity();});
  assert.deepEqual(stopped,['mic','other']); // emergency stop isn't limited to the most recent owner
  await R.act(async()=>{ui.update(React.createElement(Multi,{second:null,canStop:false}));});
  assert.match(text(ui.root),/Listening/); // removing one owner restores the other live one
  await R.act(async()=>ui.unmount());
  stopCurrentIslandActivity(); assert.equal(stopped.length,2); // teardown invalidates callbacks
  let pending=0,native=0;
  function HiddenReview(){useAssistantStopParticipant(true,()=>pending++);return null;}
  await R.act(async()=>{ui=R.create(React.createElement(React.Fragment,null,React.createElement(HiddenReview),React.createElement(ActivityIsland,{active:true},'Header')));});
  assert.equal(text(ui.root),'Header'); // pending review does not paint a fake activity
  const detach=attachNativeAssistantStop(async()=>{native++;return true;});
  await R.act(async()=>{await requestAssistantEmergencyStop();});
  assert.equal(pending,1);assert.equal(native,1);
  await R.act(async()=>stopCurrentIslandActivity()); // native event is not sent back
  assert.equal(pending,2);assert.equal(native,1);
  await R.act(async()=>ui.unmount());detach();
  stopCurrentIslandActivity();assert.equal(pending,2);
  assert.equal(await requestAssistantEmergencyStop(),false,'no native sink is not an Android Stop receipt');
  console.log('PASS Arrow Island real levels, expand, Finish, Stop, stale controls, completion/error, hidden state, concurrent owners and emergency Stop.');
})().catch(e=>{console.error(e);process.exitCode=1;});
