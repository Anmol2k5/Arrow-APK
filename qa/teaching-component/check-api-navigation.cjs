const assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs'),Module=require('node:module');
const root=path.resolve(__dirname,'../..'),ts=require(root+'/mobile/node_modules/typescript');
const React=require('react'),R=require('react-test-renderer');globalThis.IS_REACT_ACT_ENVIRONMENT=true;
for(const ext of ['.tsx','.ts'])require.extensions[ext]=(m,file)=>m._compile(ts.transpileModule(fs.readFileSync(file,'utf8'),{fileName:file,compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX,target:ts.ScriptTarget.ES2022}}).outputText,file);
// Render the actual Settings entry with a simulated native dialog. No credentials cross the bridge.
let label='',calls=0;
const bridge={
  apiNavigationStatus:async()=>label,
  configureApiNavigation:async(...args)=>{
    assert.deepEqual(args,[]);
    calls++;
    return label=label?'':'Gemini · fixture-model';
  }
};
const load=Module._load;
Module._load=function(r,...a){
  if(r==='react')return React;
  if(r==='react/jsx-runtime')return require(path.resolve(__dirname,'node_modules/react/jsx-runtime'));
  if(r==='react-native')return {Text:'Text',View:'View',Platform:{OS:'android'}};
  if(r==='expo')return {requireOptionalNativeModule:name=>{assert.equal(name,'ArrowChatGptPlan');return bridge;}};
  if(r==='./ChatGptPlanPanel')return {ChatGptPlanPanel:()=>null};
  if(r==='./TeachingControls')return {TeachButton:'Button'};
  if(r==='./PhoneAgentPanel')return {PhoneAgentPanel:'Discovery'};
  return load.call(this,r,...a);
};
const {ProviderReadiness}=require(root+'/mobile/src/ProviderReadiness.tsx');
(async()=>{
  let ui;
  await R.act(async()=>{ui=R.create(React.createElement(ProviderReadiness,{active:true}));});
  const button=()=>ui.root.findByType('Button').props;
  assert.equal(calls,0);
  assert.match(button().label,/API key/);
  await R.act(async()=>button().onPress());
  assert.equal(ui.root.findByType('Discovery').props.discoveryModel,'Gemini · fixture-model');
  await R.act(async()=>button().onPress());
  assert.equal(calls,2);
  assert.equal(ui.root.findAllByType('Discovery').length,0);
  await R.act(async()=>ui.unmount());
  console.log('PASS guest navigation setup, selection and deactivation without ChatGPT or a JS key.');
})().catch(e=>{console.error(e);process.exitCode=1});
