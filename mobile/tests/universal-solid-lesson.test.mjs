import test from 'node:test';import assert from 'node:assert/strict';
import {solidMeasure} from '../src/universalSolidLesson.ts';
import {answerTeachingQuestion as ask} from '../src/universalTeachingQuestions.ts';
import {validateScene} from '../src/universalScene.ts';
const node=(id,shape,scale=[2,3,4],profile)=>({id,name:id,shape,color:'#667788',position:[0,0,0],rotation:[20,31,0],scale,visible:true,opacity:1,...(profile?{profile}:{})});
const path=[[0,-.5],[.4,0],[.15,.5]];
const triangle=[[-.5,-.5],[.5,-.5],[-.5,.5]];
test('analytic local volumes depend on actual scaled shape and polygon/turned points',()=>{
 for(const [shape,k] of Object.entries({box:1,cylinder:Math.PI/4,cone:Math.PI/12,sphere:Math.PI/6,pyramid:1/3,cutBox:.75,cutSphere:Math.PI/8,cutCylinder:3*Math.PI/16,gable:.5})){
 const n=node('part',shape);assert(Math.abs(solidMeasure(n).volume-24*k)<1e-10);const scaled={...n,scale:[4,6,8]};assert(Math.abs(solidMeasure(scaled).volume-solidMeasure(n).volume*8)<1e-9);}
 assert.equal(solidMeasure(node('part','extrusion',[2,3,4],triangle)).volume,12);
 assert(Math.abs(solidMeasure(node('part','lathe',[2,3,4],path)).volume-Math.PI*24*(.16+.16+.06+.0225)/6/.64)<1e-10);
 assert.equal(solidMeasure(node('part','spring')),null);
});
test('scoped offline answers on arbitrary sources use edited geometry, reject ambiguous or unproven solids, never mutate',()=>{
 const s=validateScene({version:1,id:'doc',title:'New geometry',nodes:[node('wheel','cylinder'),node('plate','extrusion',[2,3,4],triangle),node('helix','spring')]});
 const raw=JSON.stringify(s);assert.match(ask(s,'what is its volume?',1).caption,/Choose one distinct/);
 assert.equal(ask(s,'what is the volume of plate?',1).caption,'plate: use the area of its drawn polygon × extrusion depth. Its ideal volume is about 12 cubic model units, not a measurement of a physical object.');
 assert.deepEqual(ask(s,'what is its volume?',0,'en','plate').targets,['plate']);assert.match(ask(s,'what if I double its depth?',0,'en','plate').caption,/12 → 24/);
 assert.match(ask(s,'सभी आयाम दोगुने हों तो क्या होगा?',0,'hi','plate').caption,/12 से 96/);assert.match(ask(s,'what is its volume?',0,'en','helix').caption,/no verified/);
 assert.match(ask(s,'quiz me about its volume',0,'en','plate').caption,/2 × 3 × 4/);
 assert.match(ask(s,'आयतन का मेरा उत्तर १२',0,'hi','plate').caption,/सही/);
 assert.match(ask(s,'my volume answer is 24',0,'en','plate').caption,/Try the shape formula/);assert.equal(JSON.stringify(s),raw);
});
