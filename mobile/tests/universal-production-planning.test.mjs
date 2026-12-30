import assert from 'node:assert/strict';
import test from 'node:test';
import {proceduralSceneForPrompt as make} from '../src/universalPlanner.ts';
import {applySceneCommand as edit,createSceneHistory} from '../src/universalEdits.ts';
import {SceneToolSession,bindForeground3D,getActive3DSessionId,invoke3D} from '../src/universalCapability.ts';

test('structural and rotary component families compose distinct, bounded editable assemblies',()=>{
 const bridge=make('Create a miniature suspension railway bridge');
 assert.ok(bridge.nodes.length<96);assert.ok(bridge.nodes.some(n=>n.id==='leftRail'));assert.ok(bridge.nodes.some(n=>n.id==='rightCable3'));
 const span=make('Make a truss bridge');assert.ok(!span.nodes.some(n=>n.id==='leftRail'));assert.ok(span.nodes.some(n=>n.id==='leftWeb4'));
 for(const cmd of ['a mechanical clock','a bicycle gearbox','a working elevator','a counterweighted hoist','an ocean research submersible']){
   const v=make(cmd);assert.ok(v,cmd);assert.ok(v.nodes.length>=6);assert.ok(v.steps.length>=1);
   assert.equal(new Set(v.nodes.map(n=>n.id)).size,v.nodes.length);
 }
 assert.equal(make('a mechanical clock with arbitrary implants'),null);
 assert.equal(make('a truss bridge',2),null);
 assert.ok(make('a wind-powered water pump'));
});
test('targeted colour undo preserves a later geometry change, rejects deleted targets, supports ordinary redo',()=>{
 const base=createSceneHistory(make('a truss bridge'));
 const p=edit(base,'make the bridge deck red');assert.equal(p.kind,'edited');
 let r=edit(p.history,'move it up by 2');assert.equal(r.kind,'edited');
 const undo=edit(r.history,'undo the colour change');
 const deck=h=>h.scene.nodes.find(n=>n.id==='deck');
 assert.equal(deck(undo.history).color,deck(base).color);assert.equal(deck(undo.history).position[1],deck(r.history).position[1]);
 assert.equal(edit(undo.history,'undo the color change').kind,'clarify');
 assert.equal(deck(edit(undo.history,'undo').history).color,deck(p.history).color);
 const deleted=edit(p.history,'delete it');assert.equal(edit(deleted.history,'undo the colour change').kind,'clarify');
 const undone=edit(p.history,'undo').history;
 assert.equal(deck(edit(edit(undone,'redo').history,'undo the color change').history).color,deck(base).color);
 const separated=edit(base,'show all components separately');assert.equal(separated.kind,'edited');
 assert.deepEqual(edit(separated.history,'put everything back together').history.scene,base.scene);
});
const setup=()=>{
 let scene=make('build a suspension bridge'),live=true,presented,acalls=0,stops=0,currentHandler;
 const ops=[];
 const host={owns:()=>live,snapshot:()=>({scene,step:0,playing:false,presented}),
  perform:(r,s)=>{acalls++;ops.push(r);return currentHandler?currentHandler(r,s):{status:'accepted',viewOnly:true};},cancel:()=>{stops++;}};
 const session=new SceneToolSession(host);let counter=0;
 const req=(operation,x={})=>({sessionId:session.id,requestId:'request-'+(++counter),operation,...x});
 return {session,host,ops,req,inspect:()=>session.invoke(req('inspectScene')),get calls(){return acalls;},get stops(){return stops;},get scene(){return scene;},
  set(newScene){scene=newScene;presented=undefined;},render(mode='hardware'){presented=mode;},leave(){live=false;},run(f){currentHandler=f;}};
};
test('capability rejects stale IDs, arbitrary data and replay; rendered means a current native receipt, not dispatch',async()=>{
 const f=setup(),r=await f.inspect();assert.equal(r.status,'accepted');assert.ok(r.summary.components.length<=48);
 assert.equal(r.summary.truncated,r.summary.componentCount>48);assert.equal(r.summary.playing,false);
 const scope={sceneId:r.summary.sceneId,expectedRevision:r.summary.revision};
 assert.equal((await f.session.invoke(f.req('focusComponent',scope))).status,'needsClarification');
 const hit=f.req('focusComponent',{...scope,targetObjectId:'deck'});
 assert.equal((await f.session.invoke(hit)).status,'accepted');assert.equal(f.calls,1);
 assert.equal((await f.session.invoke(hit)).status,'failed');assert.equal(f.calls,1);
 assert.equal((await f.session.invoke({...f.req('inspectScene'),screen:'secret'})).status,'failed');
 assert.equal((await f.session.invoke(f.req('createScene',{instruction:'read my password xyz'}))).status,'failed');
 f.render('software');assert.equal((await f.inspect()).summary.renderer,'software');
 f.render('hardware');assert.equal((await f.inspect()).status,'rendered');
 f.set({...f.scene,title:'Different version'});assert.equal((await f.inspect()).status,'accepted');
 assert.equal((await f.session.invoke(f.req('editScene',{...scope,instruction:'make it blue'}))).status,'needsClarification');
 assert.equal(f.calls,1);
});
test('capability context from local review is one-time; foreground loss and AbortSignal stop stale completion',async()=>{
 const f=setup();const ctx=f.session.reviewSubject('Wind driven pump');assert.ok(ctx);
 assert.equal((await f.session.invoke(f.req('createScene',{subjectContextId:ctx}))).status,'accepted');assert.equal(f.ops[0].subject,'Wind driven pump');assert.ok(!('subjectContextId' in f.ops[0]));
 assert.equal((await f.session.invoke(f.req('createScene',{subjectContextId:ctx}))).status,'needsConsent');
 f.run(()=>new Promise(resolve=>{f.finish=resolve;}));const abort=new AbortController();
 const p=f.session.invoke(f.req('createScene',{instruction:'a wheel'}),abort.signal);
 assert.equal((await f.session.invoke(f.req('createScene',{instruction:'something else'}))).status,'unavailable');
 abort.abort();assert.equal(f.stops,1);f.finish({status:'accepted'});assert.equal((await p).status,'cancelled');
 f.leave();assert.equal((await f.inspect()).status,'unavailable');
});
test('foreground registration replaces old session and cannot accept old request IDs or create phantom rendered proof',async()=>{
 const a=setup(),b=setup(),unbind=bindForeground3D(a.host),old=getActive3DSessionId();
 const release=bindForeground3D(b.host);assert.notEqual(getActive3DSessionId(),old);unbind();
 assert.equal((await invoke3D({sessionId:old,requestId:'x',operation:'inspectScene'})).status,'unavailable');
 b.run(()=>({status:'rendered'}));
 assert.equal((await invoke3D({sessionId:getActive3DSessionId(),requestId:'y',operation:'createScene',instruction:'a pump'})).status,'failed');
 release();assert.equal(getActive3DSessionId(),null);
});

test('opaque remote edit grounding promotes exact locally named and selected IDs then rejects unrelated provider edits',async()=>{
 const {planSceneRequest,decodeScenePlan}=await import('../src/universalPlanner.ts');
 const base=make('suspension bridge');
 const nodes=Array.from({length:60},(_,i)=>({...base.nodes[0],id:'n'+i,name:'Private label '+i}));
 const source={version:1,id:'example',title:'Private saved project',nodes};
 const r=planSceneRequest({idea:'make it green',source,selectedId:'n58'});
 assert.equal(r.visible[0],'n58');assert.deepEqual(r.permitted,[0]);assert.doesNotMatch(r.prompt,/Private|n58/);
 const d=decodeScenePlan('{"edits":[{"ref":0,"color":"#00FF00"}]}',r);assert.equal(d.scene.nodes[58].color,'#00FF00');
 assert.throws(()=>decodeScenePlan('{"edits":[{"ref":1,"color":"#00FF00"}]}',r));
 const named=planSceneRequest({idea:'paint private label 55 red',source});assert.equal(named.visible[0],'n55');assert.deepEqual(named.permitted,[0]);
 assert.throws(()=>planSceneRequest({idea:'rotate it',source,selectedId:'gone'}));
});
test('previously unseen multistage rotary chains use the same unit and shaft ports, without dropping unknown stages',()=>{
 const p=make('wind turbine driving a gearbox driving a water pump');
 assert.equal(p.id,'assembly-wind-gear-pump');
 assert.ok(p.nodes.find(n=>n.id==='stage2Hub'));assert.ok(p.nodes.find(n=>n.id==='outputBlade6'));
 assert.ok(p.nodes.find(n=>n.id==='frame').scale[0]>make('wind-driven pump').nodes.find(n=>n.id==='frame').scale[0]);
 assert.ok(p.steps.some(s=>s.targets.includes('stage2Hub')));
 assert.ok(make('motor connected to a gear train linked to a flywheel driving a fan',96));
 assert.equal(make('motor driving unknown module driving a fan'),null);
 assert.equal(make('motor driving gearbox driving windmill driving fan driving pump'),null);
 assert.equal(make('motor driving gearbox driving pump',2),null);
});
test('planner shares the renderer’s closed finish vocabulary and spring-only winding bounds',async()=>{
 const {planSceneRequest,decodeScenePlan}=await import('../src/universalPlanner.ts');
 const part={id:'coil',name:'Input coil',shape:'spring',color:'#aa7733',p:[0,0,0],s:[1,1,1],finish:'copper',turns:24};
 const req=planSceneRequest({idea:'A spring-shaped coil with 24 turns'});
 const parse=n=>decodeScenePlan(JSON.stringify({title:'Coil',parts:[n]}),req).scene;
 const scene=parse(part);assert.equal(scene.nodes[0].turns,24);assert.equal(scene.nodes[0].finish,'copper');
 for(const patch of [{finish:'unknown'},{turns:201},{turns:0},{turns:2.1},{shape:'box'}])assert.throws(()=>parse({...part,...patch}));
 const r=planSceneRequest({idea:'give it a matte finish',source:scene,selectedId:'coil'});
 const updated=decodeScenePlan('{"edits":[{"ref":0,"finish":"matte","turns":48}]}',r).scene;
 assert.equal(updated.nodes[0].finish,'matte');assert.equal(updated.nodes[0].turns,48);assert.doesNotMatch(r.prompt,/Input coil/i);
 const held=createSceneHistory(updated),repl=edit(held,'replace it with a gear');
 assert.equal(repl.history.scene.nodes[0].shape,'gear');assert.equal(repl.history.scene.nodes[0].turns,undefined);
 assert.equal(repl.history.scene.nodes[0].finish,'matte');assert.equal(edit(held,'set it to 12 turns').history.scene.nodes[0].turns,12);
 assert.equal(edit(repl.history,'set it to 12 turns').kind,'clarify');assert.equal(edit(held,'give it an alloy finish').history.scene.nodes[0].finish,'alloy');
});
test('two distinct edit requests cannot both use the same pre-React-commit revision',async()=>{
 const f=setup();f.run(()=>({status:'accepted'}));const x=(await f.inspect()).summary;
 const e=()=>f.req('editScene',{sceneId:x.sceneId,expectedRevision:x.revision,instruction:'make it blue'});
 assert.equal((await f.session.invoke(e())).status,'accepted');
 assert.equal((await f.session.invoke(e())).status,'unavailable');assert.equal(f.calls,1);
 const waiting=await f.inspect();assert.equal(waiting.status,'generating');assert.equal(waiting.summary,undefined);
 f.set({...f.scene,title:'Published'});const y=(await f.inspect()).summary;assert.notEqual(x.revision,y.revision);
 assert.equal((await f.session.invoke(e())).status,'needsClarification');
 assert.equal((await f.session.invoke(f.req('editScene',{sceneId:y.sceneId,expectedRevision:y.revision,instruction:'turn it red'}))).status,'accepted');
 await f.session.invoke(f.req('cancelGeneration'));assert.ok((await f.inspect()).summary);
});
test('trusted local asset routing is a closed exact identifier lookup, not an arbitrary network request',async()=>{
 const {localCatalogForSubject:find}=await import('../src/universalPlanner.ts');
 assert.equal(find('Hey Arrow, show me the coordinate axes.'),'rotation-axes');
 assert.equal(find('open the two-joint ribbon'),'joint-animation');
 for(const s of ['show a comparison of coordinate axes and other designs','simple skin from https://example.com','../../joint-animation','skin my character'])assert.equal(find(s),null);
});
test('an invisible AI-generated assembly triggers at most one repair and cannot replace the current scene',async()=>{
 const {SceneGeneration}=await import('../src/universalPlanner.ts');
 const req={idea:'Build an unfamiliar model'};
 const part={id:'hidden',name:'Hidden',shape:'box',color:'#111111',p:[0,0,0],s:[1,1,1],opacity:0};
 const child={...part,id:'child',name:'Child',opacity:1,parent:'hidden'};
 const blank=JSON.stringify({title:'Invisible hierarchy',parts:[part,child]});
 let calls=0;await assert.rejects(()=>new SceneGeneration().run({ask:async()=>{calls++;return blank},stop(){}},req,()=>true),/previous scene was kept/);assert.equal(calls,2);
});
test('replacing a mounted capability actually cancels the existing owner’s pending operation',async()=>{
 const f=setup();let finish,aborted=false;f.run((_,signal)=>{signal.addEventListener('abort',()=>aborted=true);return new Promise(r=>finish=r);});
 const p=f.session.invoke(f.req('createScene',{instruction:'a flow diagram'}));f.session.revoke();
 assert.equal(aborted,true);assert.equal(f.stops,1);finish({status:'accepted'});assert.equal((await p).status,'cancelled');
});


test('typed central operation requests reject invalid axes, stale scopes and duplicate edits',async()=>{
 const f=setup(),view=await f.inspect(),scope={sceneId:view.summary.sceneId,expectedRevision:view.summary.revision};
 assert.equal((await f.session.invoke(f.req('rotateObject',{...scope,targetObjectId:'deck',vector:[0,Infinity,0]}))).status,'failed');
 assert.equal((await f.session.invoke(f.req('scaleObject',{...scope,targetObjectId:'deck',vector:[1,0,1]}))).status,'failed');
 assert.equal((await f.session.invoke(f.req('changeMaterial',{...scope,targetObjectId:'deck',finish:'arbitraryShader'}))).status,'failed');
 const req=f.req('rotateObject',{...scope,targetObjectId:'deck',vector:[0,90,0]});const receipt=await f.session.invoke(req);assert.equal(receipt.status,'accepted');assert.equal(receipt.completed,false);assert.equal(f.calls,1);
 assert.equal((await f.session.invoke(req)).status,'failed');
 assert.equal((await f.session.invoke(f.req('exportProject',{...scope,format:'glb'}))).status,'accepted');
 f.set({...f.scene,title:'new revision'});assert.equal((await f.session.invoke(f.req('removeObject',{...scope,targetObjectId:'deck'}))).status,'needsClarification');
});

test('global Stop interrupts foreground 3D operations and context but does not undo a dispatched document mutation',async()=>{
 const f=setup(),ctx=f.session.reviewSubject('reviewed bridge');let finish,aborted=false;
 f.run((_,signal)=>{signal.addEventListener('abort',()=>aborted=true);return new Promise(r=>finish=r);});
 const req=f.req('createScene',{instruction:'a water wheel'});
 const pending=f.session.invoke(req);f.session.interrupt();f.session.interrupt();
 assert.equal(aborted,true);assert.equal(f.stops,1);finish({status:'accepted'});
 assert.equal((await pending).status,'cancelled');assert.equal((await f.session.invoke(req)).status,'failed');
 assert.equal((await f.session.invoke(f.req('createScene',{subjectContextId:ctx}))).status,'needsConsent');
 f.run(()=>({status:'accepted'}));const v=(await f.inspect()).summary;
 const edit=()=>f.req('editScene',{sceneId:v.sceneId,expectedRevision:v.revision,instruction:'make it blue'});
 assert.equal((await f.session.invoke(edit())).status,'accepted');f.session.interrupt();
 assert.equal((await f.session.invoke(edit())).status,'unavailable');
 f.set({...f.scene,title:'Published'});assert.equal((await f.inspect()).summary.subject,'Published');
});

test('unresolved component pronouns never give the provider a blanket edit; one visibly unique part can be grounded',async()=>{
 const {planSceneRequest,SceneGeneration}=await import('../src/universalPlanner.ts');
 const node=id=>({id,name:id,shape:'box',color:'#44AA99',position:[0,0,0],scale:[1,1,1],rotation:[0,0,0],visible:true,opacity:1});
 const source={version:1,id:'scope',title:'Unnamed pair',nodes:['upright','axle'].map(node)};
 let requests=0;const runner=new SceneGeneration(),provider={ask:async()=>{requests++;return '{"edits":[{"ref":0,"finish":"glass"}]}';},stop(){}};
 for(const idea of ['give it a glass finish','rotate the selected part','isko blue karo']){
  const result=await runner.run(provider,{source,idea},()=>true);
  assert.equal(result.kind,'clarify');assert.match(result.message,/Select or name/i);
 }
 assert.equal(requests,0);assert.equal(source.nodes[0].finish,undefined);
 assert.deepEqual(planSceneRequest({idea:'make this whole model blue',source}).permitted,[]);
 assert.deepEqual(planSceneRequest({idea:'make this whole model blue',source,selectedId:'axle'}).permitted,[0]);
 const only={...source,nodes:[source.nodes[0],{...source.nodes[1],visible:false}]};
 assert.deepEqual(planSceneRequest({idea:'give it a glass finish',source:only}).permitted,[0]);
 const r=await runner.run(provider,{source:only,idea:'give it a glass finish'},()=>true);assert.equal(requests,1);
 assert.equal(r.scene.nodes[0].finish,'glass');assert.equal(r.scene.nodes[1].finish,undefined);
});
