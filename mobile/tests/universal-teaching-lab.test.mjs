import test from 'node:test';
import assert from 'node:assert/strict';
import {getUniversalLesson,localizedLessonCaption} from '../src/universalLessons.ts';
import {labLessonIds} from '../src/universalTeachingLab.ts';
import {validateScene} from '../src/universalScene.ts';
const near=(a,b)=>assert.ok(Math.abs(a-b)<1e-6,`${a} != ${b}`);
test('eleven new bilingual labs produce distinct editable low-tier scenes, references and localized narration',()=>{
 const scenes=new Set();
 for(const id of labLessonIds){
  const a=getUniversalLesson(id),b=getUniversalLesson(id,{language:'hi'});
  assert.deepEqual(a.nodes,b.nodes);assert.deepEqual(validateScene(a,96),a);
  assert.notEqual(a.title,b.title);scenes.add(JSON.stringify(a.nodes));assert.ok(a.steps.length>=2);
  for(let i=0;i<a.steps.length;i++){
   assert.ok(a.steps[i].caption.length<=320&&b.steps[i].caption.length<=320);
   assert.equal(localizedLessonCaption(a,i,'hi'),b.steps[i].caption);
   assert.equal(localizedLessonCaption(b,i,'en'),a.steps[i].caption);assert.ok(/[ऀ-ॿ]/u.test(b.steps[i].caption));
   assert.ok(a.steps[i].targets.length);for(const t of a.steps[i].targets)assert.ok(a.nodes.find(n=>n.id===t&&n.visible));
  }
 }
 assert.equal(scenes.size,11);
});
test('named scientific concepts route to the actual subject, not a similar-looking template',()=>{
 for(const [q,id] of [['H₂O','water'],['पानी का अणु दिखाओ','water'],['विमान की लिफ्ट','flightControls'],['electromagnetic induction','induction'],['electrical transformer','power'],['wind turbine','windTurbine'],['basic circuit','circuit'],['pulley','pulley'],['generator','generator'],['simple machines','simpleMachines']])
  assert.equal(getUniversalLesson(q)?.id,id,q);
 assert.equal(getUniversalLesson('fluid generator unknown'),null);
});
test('water bond angle, generator coil, pulley, gear ratio and ideal ramp geometry match the narrated models',()=>{
 const byId=id=>Object.fromEntries(getUniversalLesson(id).nodes.map(n=>[n.id,n]));
 const {h1,h2}=byId('water'),u=h1.position,v=h2.position;
 near(Math.acos(u.reduce((a,n,i)=>a+n*v[i],0)/(Math.hypot(...u)*Math.hypot(...v)))*180/Math.PI,104.5);
 const gen=byId('generator');assert.ok(gen.rotor.spin[1]>0);assert.equal(gen.loopL.parentId,'rotor');assert.equal(gen.ring1.parentId,'rotor');assert.equal(gen.brush1.parentId,undefined);
 const gears=byId('gears');near(gears.gear1.spin[2],-gears.gear2.spin[2]);assert.deepEqual(gears.gear1.scale,gears.gear2.scale);
 const {ramp,rise,run}=byId('inclinedPlane');near(ramp.scale[0],Math.hypot(rise.scale[1],run.scale[1]));near(Math.sin(ramp.rotation[2]*Math.PI/180),3/5);
 const ft=byId('flightControls');assert.equal(ft.leftElevatorTab.parentId,'leftElevator');assert.equal(ft.rightTab.parentId,'rightAileron');
 const pulley=byId('pulley');assert.equal(pulley.loadTail.parentId,'load');assert.equal(pulley.effortTail.parentId,'handle');assert.equal(pulley.pin.parentId,'wheel');
});
import {createUniversalNarration,narrationSegments} from '../src/universalNarrationCore.ts';
test('long bilingual scene captions segment on actual sentence or word boundaries and retain accurate UTF-16 word offsets',()=>{
 const hi='हर वस्तु के रंग और आकार को ध्यान से देखें। ';
 const text='  '+hi.repeat(11)+' Now rotate the wheel. ';
 const pieces=narrationSegments(text);assert.ok(pieces.length>=2);
 for(const part of pieces){assert.equal(part.text,text.slice(part.start,part.start+part.text.length));assert.ok(part.text.length<=320);assert.equal(part.text,part.text.trim());}
 assert.equal(pieces.map(p=>p.text).join(' '),text.trim());assert.equal(narrationSegments('x'.repeat(321)),null);assert.equal(narrationSegments(' '.repeat(600)),null);
});
test('matching native starts/ranges drive the sequencer; interruption cannot launch the next utterance or advance the lesson',async()=>{
 const calls=[],starts=[],ranges=[];
 const engine={stop(){},speak(text,lang,start,range){return new Promise(resolve=>calls.push({text,lang,start,range,resolve}));}};
 const n=createUniversalNarration(()=>engine);
 const input='Look at the primary winding. '.repeat(16);
 const sequence=n.narrate(input,'en-IN',1,()=>starts.push(true),(a,b)=>ranges.push([a,b]));
 assert.equal(starts.length,0);calls[0].start();calls[0].range(0,4);assert.equal(starts.length,1);
 calls[0].resolve('done');await Promise.resolve();assert.equal(calls.length,2);
 calls[1].start();calls[1].range(0,4);assert.equal(starts.length,1);
 assert.equal(input.slice(...ranges[1]),'Look');assert.ok(ranges[1][0]>0);
 n.stop();calls[1].range(5,7);calls[1].resolve('done');assert.equal(await sequence,'stopped');assert.equal(ranges.length,2);
 const second=n.narrate(input,'en-IN',1,()=>starts.push(true));n.stop();calls[2].start();calls[2].resolve('done');assert.equal(await second,'stopped');assert.equal(calls.length,3);assert.equal(starts.length,1);
});

test('six simple machines gallery has six distinct semantic target sets in Hindi and English',()=>{
 const a=getUniversalLesson('six simple machines'),b=getUniversalLesson('छह सरल मशीनें',{language:'hi'});
 assert.equal(a.id,b.id);assert.equal(a.steps.length,6);assert.equal(b.steps.length,6);
 for(const [i,id] of ['leverBeam','axle','pulleyWeight','incline','wedgeTop','screwThread'].entries())assert.ok(a.steps[i].targets.includes(id)&&b.steps[i].targets.includes(id));
});
