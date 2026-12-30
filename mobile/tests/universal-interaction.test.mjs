import test from 'node:test';import assert from 'node:assert/strict';
import {applySceneEdit,applySceneCommand,createSceneHistory,replaceSceneInHistory,resolveSceneTargets} from '../src/universalEdits.ts';
import {validateScene} from '../src/universalScene.ts';
import {nodeSpace} from '../src/universalTransforms.ts';
const part=(id,p={})=>({id,name:id,shape:'box',color:'#AABBCC',position:[0,0,0],scale:[1,1,1],rotation:[0,0,0],visible:true,opacity:1,...p});
const make=(nodes,extra={})=>createSceneHistory({version:1,id:'device',title:'Assembly',nodes,...extra});
const basic=()=>make([part('shell',{name:'Shell',scale:[10,10,10]}),part('axle',{name:'Axle',parentId:'shell',position:[1,0,0]}),part('loose',{name:'Loose bolt',position:[12,0,0]}),part('spare',{visible:false})]);
const act=(h,a)=>{const r=applySceneEdit(h,a);assert.equal(r.kind,'edited',r.message);return r.history;};
const talk=(h,s)=>{const r=applySceneCommand(h,s);assert.equal(r.kind,'edited',r.message);return r.history;};
const get=(h,id)=>h.scene.nodes.find(n=>n.id===id),near=(v,w)=>assert.ok(v.every((x,i)=>Math.abs(x-w[i])<1e-7),JSON.stringify([v,w]));
test('explicit selection trail survives edit undo/redo; no selection never edits every component',()=>{
 let h=basic();for(const s of ['make it blue','delete this','spin that one','make previous object red'])assert.equal(applySceneCommand(h,s).kind,'clarify');
 h=applySceneEdit(h,{type:'select',id:'axle'}).history;h=applySceneEdit(h,{type:'select',id:'loose'}).history;
 h=talk(h,'paint previous object red');assert.equal(get(h,'axle').color,'#ED5860');assert.equal(get(h,'loose').color,'#AABBCC');
 const u=act(h,{type:'undo'});assert.equal(u.selection,'loose');assert.equal(get(u,'axle').color,'#AABBCC');
 const r=act(u,{type:'redo'});assert.equal(r.selection,'axle');assert.deepEqual(r.selectionTrail,h.selectionTrail);
 assert.equal(applySceneEdit(h,{type:'select',id:'absent'}).history,h);assert.equal(applySceneCommand(h,'hide it','absent').history,h);
});
test('group names address sets of stable IDs; grouping never alters geometry and membership survives JSON',()=>{
 let h=basic(),original=h.scene.nodes;h=talk(h,'group Axle and Loose bolt as Drive pair');
 assert.deepEqual(h.scene.nodes,original);assert.deepEqual(validateScene(JSON.parse(JSON.stringify(h.scene))).groups,[{id:'group-1',name:'drive pair',members:['axle','loose']}]);
 assert.equal(applySceneEdit(h,{type:'group',ids:['axle','shell'],name:'Other'}).history,h);assert.equal(applySceneCommand(h,'group Shell and Spare as Shell').history,h);
 h=talk(h,'give drive pair a copper finish');assert.equal(get(h,'axle').finish,'copper');assert.equal(get(h,'loose').finish,'copper');
 h=talk(h,'duplicate drive pair');assert.equal(h.scene.groups.length,2);assert.deepEqual(h.scene.groups[1].members,['axle-copy2','loose-copy2']);
 h=talk(h,'ungroup drive pair');assert.equal(h.scene.groups.length,1);h=talk(h,'delete drive pair copy');assert.equal(h.scene.groups.length,0);
 assert.equal(h.scene.nodes.length,4);assert.deepEqual(act(h,{type:'undo'}).scene.groups[0].members,['axle-copy2','loose-copy2']);
});
test('world-space transforms on different rotated parents; subgroup descendants follow exactly once',()=>{
 const start=make([part('frame',{rotation:[0,0,90]}),part('A',{position:[0,2,0],parentId:'frame'}),part('B',{position:[2,0,0]}),part('C',{position:[0,1,0],parentId:'B'})]);
 let h=act(start,{type:'translate',ids:['A','B','C'],value:[3,0,0]});
 let space=nodeSpace(h.scene.nodes);near(space.pose('A').p,[1,0,0]);near(space.pose('B').p,[5,0,0]);near(space.pose('C').p,[5,1,0]);
 h=act(start,{type:'rotate',ids:['A','B'],value:[0,0,90]});space=nodeSpace(h.scene.nodes);
 near(space.pose('A').p,[0,-2,0]);near(space.pose('B').p,[0,2,0]);near(space.pose('C').p,[-1,2,0]);
 h=act(start,{type:'scale',ids:['A','B','C'],value:[2,2,2]});space=nodeSpace(h.scene.nodes);
 near(space.pose('A').p,[-4,0,0]);near(space.pose('B').p,[4,0,0]);near(space.pose('C').p,[4,2,0]);near(get(h,'C').scale,[2,2,2]);
 assert.equal(applySceneEdit(start,{type:'scale',ids:['B'],value:[1,2,3]}).kind,'clarify');assert.deepEqual(act(h,{type:'undo'}).scene,start.scene);
});
test('persisted lock guards ancestry, deletion, provider replacement and changes requested by ordinary voice',()=>{
 const start=basic(),h=act(start,{type:'lock',ids:['axle']});
 for(const s of ['hide axle','make axle blue','move shell right','delete shell','group Shell and Axle as Internal','explode','rotate shell','spin shell','restore original model'])assert.equal(applySceneCommand(h,s).history,h,s);
 assert.throws(()=>replaceSceneInHistory(h,{...h.scene,lockedIds:[]}),/Unlock/);
 assert.throws(()=>replaceSceneInHistory(h,{...h.scene,nodes:h.scene.nodes.map(n=>n.id==='axle'?{...n,opacity:0}:n)}),/Unlock/);
 assert.equal(get(talk(h,'paint loose blue'),'loose').color,'#5B9BFF');
 assert.equal(validateScene(JSON.parse(JSON.stringify(h.scene))).lockedIds[0],'axle');
 const u=talk(h,'unlock axle');assert.deepEqual(u.scene.lockedIds,[]);assert.equal(get(talk(u,'hide axle'),'axle').visible,false);
});
test('multiple coincident objects separate and restore without dropping an intervening translation',()=>{
 const start=make([part('a'),part('b'),part('c')]);let h=act(start,{type:'explode'});
 assert.equal(new Set(h.scene.nodes.map(n=>JSON.stringify(n.position))).size,3);
 h=act(h,{type:'translate',ids:['b'],value:[1,2,3]});h=act(h,{type:'reassemble'});near(get(h,'b').position,[1,2,3]);near(get(h,'a').position,[0,0,0]);near(get(h,'c').position,[0,0,0]);
});
test('isolation restores exact prior visibility and internal inspection requires authored internal components',()=>{
 let h=basic();const orig=h.scene;
 h=act(h,{type:'isolate',ids:['axle']});assert.equal(get(h,'shell').visible,true);assert.equal(get(h,'spare').visible,false);assert.equal(get(h,'loose').visible,false);
 assert.equal(applySceneEdit(h,{type:'show',ids:['spare']}).history,h);h=act(h,{type:'isolate',ids:['loose']});h=talk(h,'exit isolation');assert.deepEqual(h.scene,orig);
 h=act(h,{type:'inside',ids:['shell']});assert.equal(get(h,'shell').opacity,.22);assert.equal(get(h,'axle').opacity,1);assert.equal(applySceneEdit(h,{type:'inside',ids:['loose']}).history,h);
 h=act(h,{type:'hide',ids:['shell']});h=act(h,{type:'show',ids:['axle']});assert.equal(get(h,'shell').visible,true);
});
test('structured invalid inputs, stale IDs, and duplicate or ambiguous names cannot edit a different part',()=>{
 const h=make([part('a',{name:'Pin'}),part('b',{name:'Pin'})]);
 assert.equal(resolveSceneTargets(h.scene,'Pin').ambiguous,true);
 for(const a of [{type:'opacity',ids:['a'],value:NaN},{type:'material',ids:['a'],finish:'javascript'},{type:'scale',ids:['a'],value:[1,-1,1]},{type:'rotate',ids:['a'],value:[0,Infinity,0]},{type:'hide',ids:['a','no']},{type:'delete',ids:['a','a']},{type:'group',ids:['a'],name:'one'}])assert.equal(applySceneEdit(h,a).history,h);
 assert.equal(get(act(h,{type:'opacity',ids:['b'],value:.37}),'b').opacity,.37);
});
test('brief phrases route deterministically, plural targets differ from ambiguous name collisions',()=>{
 const h=make([part('root'),part('left',{name:'Left wing'}),part('right',{name:'Right wing'})]);
 const bigger=talk(h,'Make the wings bigger.');assert.equal(get(bigger,'left').scale[0],1.25);assert.equal(get(bigger,'right').scale[0],1.25);
 const iso=talk(h,'Show only the left wing.');assert.equal(get(iso,'right').visible,false);assert.deepEqual(talk(iso,'Undo the last change.').scene,h.scene);
 assert.deepEqual(talk(talk(h,'Separate the parts.'),'Put everything back.').scene,h.scene);
 const ambiguous=make([part('pin'),part('pinB',{name:'pin'})]);assert.equal(applySceneCommand(ambiguous,'hide pin').history,ambiguous);
 assert.equal(get(act(ambiguous,{type:'hide',ids:['pin']}),'pin').visible,false);
});
test('inspector colors accept bounded hex, participate in selective undo and respect locks',()=>{
 let h=basic();h=act(h,{type:'color',ids:['axle'],value:'#012abc'});h=act(h,{type:'translate',ids:['axle'],value:[1,0,0]});
 assert.equal(get(h,'axle').color,'#012ABC');h=talk(h,'undo last color');assert.equal(get(h,'axle').color,'#AABBCC');near(get(h,'axle').position,[2,0,0]);
 assert.equal(applySceneEdit(h,{type:'color',ids:['axle'],value:'rgb(0,0,0)'}).history,h);
});
test('a grouped or plural selection is the only target for its follow-up; new tap supersedes it',()=>{
 let h=applySceneEdit(basic(),{type:'select',id:'shell'}).history;
 h=talk(h,'group axle and loose bolt as Moving parts');assert.equal(h.selection,undefined);assert.deepEqual(h.activeIds,['axle','loose']);
 h=talk(h,'make them red');assert.equal(get(h,'shell').color,'#AABBCC');assert.equal(get(h,'axle').color,'#ED5860');assert.equal(get(h,'loose').color,'#ED5860');
 h=applySceneEdit(h,{type:'select',id:'shell'}).history;assert.equal(h.activeIds,undefined);h=talk(h,'make it blue');assert.equal(get(h,'shell').color,'#5B9BFF');assert.equal(get(h,'axle').color,'#ED5860');
});
test('cross sections produce supported cut geometry, persist, then restore without weakening locks or changing scale',()=>{
 const original=make([part('shell',{scale:[4,3,2],finish:'copper'}),part('hub',{shape:'cylinder'}),part('nose',{shape:'sphere'}),part('spring',{shape:'spring'})]);
 let h=act(original,{type:'section',ids:['shell','hub','nose']});assert.deepEqual(h.scene.nodes.map(n=>n.shape),['cutBox','cutCylinder','cutSphere','spring']);
 assert.equal(validateScene(JSON.parse(JSON.stringify(h.scene))).nodes[0].shape,'cutBox');assert.equal(get(h,'shell').opacity,1);assert.deepEqual(get(h,'shell').scale,[4,3,2]);
 h=act(h,{type:'unsection',ids:['shell','hub','nose']});assert.deepEqual(h.scene,original.scene);
 assert.equal(talk(h,'cross section shell').scene.nodes[0].shape,'cutBox');assert.equal(applySceneCommand(h,'cross section spring').kind,'clarify');
 h=talk(h,'lock shell');assert.equal(applySceneCommand(h,'cross section shell').history,h);
});
test('off-origin concentric parts actually separate under explode',()=>{
 const h=make(['ring1','ring2','ring3'].map(id=>part(id,{position:[3,4,5]})));
 const e=act(h,{type:'explode'});assert.equal(new Set(e.scene.nodes.map(n=>JSON.stringify(n.position))).size,3);
 assert.deepEqual(act(e,{type:'reassemble'}).scene,h.scene);
});

test('dimension speech edits stretch selected leaves in local coordinates, independently of pose and siblings',()=>{
 const h=make([part('fixture',{rotation:[0,0,70]}),part('A',{name:'left rail',rotation:[14,28,32],scale:[4,1,1],parentId:'fixture',spin:[0,5,0]}),part('B',{name:'right rail',scale:[1,1,5],position:[0,0,4],parentId:'fixture'}),part('untouched')]);
 const grown=talk(h,'make both rails longer by 25 percent');
 near(get(grown,'A').scale,[5,1,1]);near(get(grown,'B').scale,[1,1,6.25]);
 for (const n of h.scene.nodes){const next=get(grown,n.id);assert.deepEqual({...next,scale:n.scale},n);}
 assert.deepEqual(act(grown,{type:'undo'}).scene,h.scene);
 const narrowed=talk(grown,'make left rail narrower by 10%');near(get(narrowed,'A').scale,[4.5,1,1]);
 assert.deepEqual(validateScene(JSON.parse(JSON.stringify(narrowed.scene))),narrowed.scene);
 const pinned=applySceneEdit(narrowed,{type:'select',id:'B'}).history;
 near(get(talk(pinned,'make it taller'),'B').scale,[1,1.2,6.25]);
});
test('dimension operation refuses tied axes, assemblies, ambiguous names, locks and out-of-bounds without partial edits',()=>{
 const h=make([part('A',{name:'first rod',scale:[3,1,1]}),part('B',{name:'second rod',scale:[1,1,1]}),part('mount'),part('child',{parentId:'mount'}),part('maxed',{scale:[1000,1,1]})]);
 for(const s of ['make both rods longer','make rod wider','make mount taller','make maxed longer','make first rod shorter by 100%','make first rod wider by 0%']){
  const result=applySceneCommand(h,s);assert.equal(result.kind,'clarify',s);assert.equal(result.history,h);
 }
 const frozen=act(h,{type:'lock',ids:['B']});
 assert.equal(applySceneCommand(frozen,'make both rods wider').history,frozen);
 const saved=JSON.stringify(h.scene);for(const factor of [Infinity,NaN,-.4,0,4.5,1]){
   assert.equal(applySceneEdit(h,{type:'dimension',ids:['A'],dimension:'width',factor}).history,h);
 }assert.equal(JSON.stringify(h.scene),saved);
});
