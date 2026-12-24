// Real React component with a simulated native account transport. No credentials or network.
const assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs'),Module=require('node:module');
const root=path.resolve(__dirname,'../..'),ts=require(root+'/mobile/node_modules/typescript');
const React=require('react'),R=require('react-test-renderer');globalThis.IS_REACT_ACT_ENVIRONMENT=true;
for(const ext of ['.tsx','.ts'])require.extensions[ext]=(m,file)=>m._compile(ts.transpileModule(fs.readFileSync(file,'utf8'),{fileName:file,compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX,target:ts.ScriptTarget.ES2022}}).outputText,file);
const listeners=new Map(),wrapped=(k,f)=>{if(!listeners.has(k))listeners.set(k,new Set());listeners.get(k).add(f);return{remove:()=>listeners.get(k).delete(f)}};let requests=[],grants=0,stops=0,current='',pending=null,wait=false,oversized=false;
const json=JSON.stringify({title:'Model',parts:[{id:'housing',name:'Housing',shape:'tube',color:'#0077EE',s:[4,3,4],p:[0,0,0]}]});
const bridge={async available(){return true;},async sceneModels(){return ['model-fixture'];},async sceneConsent(m){assert.equal(m,'model-fixture');return current='grant-'+ ++grants;},
 async sceneConsentValid(handle){return !!current&&handle===current;},async revokeScene(handle){if(handle===current)current='';},
 async askScene(handle,q){assert.equal(handle,current);requests.push(q);if(wait)await new Promise(r=>pending=r);if(oversized){const data=JSON.parse(json);data.parts.push({...data.parts[0],id:'second'});return JSON.stringify(data);}return json;},
 async stopScene(handle){assert.equal(handle,current);stops++;}};
const rn={Platform:{OS:'android',Version:35},AppState:{currentState:'active',addEventListener:wrapped},StyleSheet:{create:a=>a,absoluteFill:{}},View:'View',Text:'Text',TextInput:'TextInput',Pressable:'Pressable'};
const load=Module._load;Module._load=function(r,...a){if(r==='react')return React;if(r==='react/jsx-runtime')return load.call(this,require.resolve('react/jsx-runtime'),...a);
 if(r==='react-native')return rn;if(r==='expo')return {requireOptionalNativeModule:k=>k==='ArrowChatGptPlan'?bridge:null};if(r==='expo-secure-store')return{};return load.call(this,r,...a);};
const api=require(root+'/mobile/src/UniversalAIRequest.tsx');const text=x=>typeof x==='string'?x:(x.children||[]).map(text).join('');
(async()=>{
 let tree,accepted=[];async function render(subject,budget){await R.act(async()=>{tree=R.create(React.createElement(api.UniversalAIRequest,{active:true,initial:subject,budget,accept:s=>accepted.push(s),close(){} }));});}
 async function tap(label){await R.act(async()=>{const button=tree.root.findAllByType('Pressable').find(x=>text(x)===label);assert(button,'Missing button: '+label);assert(!button.props.disabled);button.props.onPress();});}
 async function leave(){await R.act(async()=>tree.unmount());}
 await render('wind-powered water pump');assert.equal(accepted[0].id,'assembly-wind-pump');assert.equal(requests.length,0);await leave();
 await render('submarine observatory');assert.equal(requests.length,0);await tap('Review AI generation');assert.equal(requests.length,0);
 assert.match(text(tree.root),/No screen, audio or private media/);await tap('Enable automatic AI 3D');assert.equal(requests.length,1);assert.equal(grants,1);assert.equal(accepted[1].nodes[0].id,'housing');await leave();
 wait=true;await render('a paper lantern');assert.equal(requests.length,2);assert.equal(grants,1);await tap('Stop generation');assert.equal(stops,1);
 await R.act(async()=>pending());assert.equal(accepted.length,2,'late result after stop');await leave();
 await render('a three-part lantern');assert.equal(requests.length,3);current='';
 await R.act(async()=>pending());assert.equal(accepted.length,2,'late result after native grant changed');assert.match(text(tree.root),/consent changed/);await leave();
 wait=false;await render('a lantern with three handles');assert.equal(requests.length,3,'stale account grant must not autosend');await tap('Review AI generation');await tap('Not now');assert.equal(requests.length,3);
 await leave();oversized=true;await render('a botanical glasshouse',1);
 await tap('Review AI generation');await tap('Enable automatic AI 3D');
 assert.equal(accepted.length,2,'must not publish over device budget');assert.equal(requests.length,5,'one bounded device-budget repair');assert.match(requests.at(-1),/at most 1 instances/);
 await leave();console.log('Universal 3D UI passed: local offline composition, informed account consent, automatic foreground request, scoped stop, and stale account rejection (simulated bridge).');
})().catch(e=>{console.error(e);process.exitCode=1;});
