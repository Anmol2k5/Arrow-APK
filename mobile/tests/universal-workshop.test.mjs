import assert from 'node:assert/strict';
import test from 'node:test';
import {proceduralSceneForPrompt as create} from '../src/universalPlanner.ts';
import {parseScene,validateScene} from '../src/universalScene.ts';

test('bounded civilian workshop routes requested forms to real, semantically distinct assemblies',()=>{
 const examples={
 helicopter:['mainRotor','tailRotor','skidLeft'],car:['roof','leftAxle1Tire'],bicycle:['topTube','pedal'],
 motorcycle:['tank','engine'],robot:['head','jointLeft'],house:['roof','window0'],motherboard:['cpu','pcie1'],
 'water molecule':['oxygen','hydrogenRight'],generator:['armature','coil','north'],'wind turbine':['rotor','nacelle'],
 camera:['instrumentLens','instrumentShutter'],telescope:['instrumentEye','instrumentLens'],'museum rocket':['exhibit','window']};
 const ids=new Set();
 for(const [prompt,parts] of Object.entries(examples)){
  const scene=create('Show me a 3D model of a '+prompt,96);assert.ok(scene,prompt);assert.equal(ids.has(scene.id),false);ids.add(scene.id);
  assert.deepEqual(parseScene(JSON.stringify(scene),96),scene);
  for(const id of parts)assert.ok(scene.nodes.some(n=>n.id===id),prompt+'/'+id);
  assert.ok(scene.steps.length);assert.ok(scene.nodes.every(n=>n.finish));
 }
});
test('assemblies compose payload geometry, stable parents, color and wheel count independently',()=>{
 const a=create('create a red six-wheeled rover with a telescope and a solar panel',96);
 const b=create('six wheeled red rover carrying the telescope and solar panel',96);
 assert.deepEqual(a,b);assert.equal(a.nodes.filter(n=>n.shape==='tire').length,6);assert.equal(a.nodes.find(n=>n.id==='chassis').color,'#DD514B');
 assert.equal(a.nodes.find(n=>n.id==='telescopeLens').parentId,'telescopeBarrel');
 assert.equal(a.nodes.find(n=>n.id==='telescope').parentId,'chassis');assert.equal(a.nodes.find(n=>n.id==='panel').parentId,'chassis');
 assert.equal(a.nodes.filter(n=>/^cell\d\d$/.test(n.id)).length,8);
 assert.notEqual(a.id,create('four-wheeled red rover with a telescope and a solar panel').id);
 const on=create('camera mounted on a tripod');assert.equal(on.nodes.find(n=>n.id==='camera').parentId,'tripodHead');assert.equal(on.nodes.filter(n=>/^leg\d$/.test(n.id)).length,3);
});
test('local composer does not quietly drop unknown goals or oversubscribe geometry budget',()=>{
 for(const p of ['house with a swimming pool','six-wheeled bicycle','rover with a camera and a camera','camera on a remote server','camera with four unknown sensors','robot with camera or telescope','constructor','car with novel attachments','telescope on a ten-legged tripod']){
  assert.equal(create(p),null,p);
 }
 const scene=create('blue rover with a camera');assert.equal(create('blue rover with a camera',scene.nodes.length-1),null);
 assert.deepEqual(create('blue rover with a camera',scene.nodes.length),scene);
});
test('native-compatible linkages use exact positions: bent water molecule and spinning hub vs its fixed mast',()=>{
 const water=create('water molecule');const [a,b]=water.nodes.filter(n=>n.id.startsWith('hydrogen')).map(n=>n.position);
 const angle=Math.acos(a.reduce((sum,x,i)=>sum+x*b[i],0)/(Math.hypot(...a)*Math.hypot(...b)))*180/Math.PI;
 assert.ok(Math.abs(angle-104.5)<1e-8);
 const h=create('helicopter');assert.deepEqual(h.nodes.find(n=>n.id==='mainRotor').spin,[0,65,0]);
 assert.equal(h.nodes.find(n=>n.id==='shaft').spin,undefined);assert.equal(h.nodes.filter(n=>n.parentId==='mainRotor').length,4);
});
test('editor metadata validates IDs, disjoint membership, bounds and detachability',()=>{
 const c=create('camera'),ids=c.nodes.map(n=>n.id);const group={id:'assembly',name:'Lens assembly',members:ids.slice(0,2)};
 const s=validateScene({...c,groups:[group],lockedIds:[ids[0]]});group.members.pop();assert.equal(s.groups[0].members.length,2);
 for(const data of [{groups:[group]},{groups:[{...group,members:[ids[0],ids[0]]}]},{groups:[{...group,members:ids.slice(0,2),id:ids[0]}]},
 {groups:[{...group,members:ids.slice(0,2)},{...group,id:'other',members:ids.slice(1,3)}]},{lockedIds:['missing']},{lockedIds:[ids[0],ids[0]]}]){
  assert.throws(()=>validateScene({...c,...data}));
 }
});

test('data-only AI lathe and extrusion sections create new profiles, with independent copy and hard bounds',async()=>{
 const {planSceneRequest,decodeScenePlan}=await import('../src/universalPlanner.ts');
 const request=planSceneRequest({idea:'Make a turned lamp base with an extruded foot'});
 const lathe=[[.45,-.5],[.40,-.28],[.17,0],[.26,.34],[.12,.5]],section=[[-.5,-.3],[.4,-.3],[.5,.3],[-.3,.45]];
 const raw=(shape,profile,id='body')=>({id,name:id,shape,profile,color:'#AABB99',p:[0,0,0],s:[2,3,2]});
 const decode=(parts)=>decodeScenePlan(JSON.stringify({title:'Turned lamp',parts}),request);
 const s=decode([raw('lathe',lathe),raw('extrusion',section,'foot')]).scene;assert.ok(s);
 assert.deepEqual(s.nodes[0].profile,lathe);assert.deepEqual(s.nodes[1].profile,section);
 for(const [shape,profile] of [['box',lathe],['lathe',undefined],['extrusion',[[0,0],[0,0],[.2,.2]]],
 ['extrusion',[[0,0],[.5,.5],[.5,0],[0,.5]]],['extrusion',[...section].reverse()],['lathe',[[.2,.4],[.3,-.1]]],
 ['lathe',[[.3,-.4],[0,0],[.2,.4]]],['lathe',[[.3,-.5],[.8,.5]]],['lathe',Array(17).fill([.3,0])]]){
  assert.throws(()=>decode([raw(shape,profile)]),String(shape));
 }
 const a=create('purple tall vase with a narrow neck'),b=create('purple tall vase with a wide neck');
 assert.equal(a.nodes[0].shape,'lathe');assert.notDeepEqual(a.nodes[0].profile,b.nodes[0].profile);
 assert.ok(a.nodes[0].scale[1]>a.nodes[0].scale[0]);assert.equal(create('vase with an unknown fixture'),null);
});
