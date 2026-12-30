import assert from 'node:assert/strict';
import test from 'node:test';
import { DIAGRAM_FORMS, DIAGRAM_KINDS, generateDiagram } from '../src/diagramGeneration.ts';
import { drawingDurationMs, parseDrawingScene, visibleDrawingPaths, drawingPaths } from '../src/drawingScene.ts';
import { demoTeachingLesson, parseTeachingLesson } from '../src/teachingLesson.ts';
import { createTeachingPlayback } from '../src/teachingPlayback.ts';
import { MAX_SAVED_LESSONS, savedLessonRepository } from '../src/savedLessonCore.ts';

const near=(a,b)=>assert.ok(Math.abs(a-b)<1e-9,`${a} ≠ ${b}`);
const defaults=k=>DIAGRAM_FORMS[k].fields.map(f=>f.initial);
const sample=(kind,args)=>generateDiagram(kind,args).scene.elements.find(e=>e.kind==='stroke').points;
test('line, parabola and sine are numerically sampled, clipped to the labelled coordinate system, and progressively drawable',()=>{
 const linear=sample('linear',['2','0']), quadratic=sample('quadratic',['1','0','0']), sine=sample('sine',['1','1','0']);
 for(const p of [linear,quadratic,sine]){assert.equal(p.length,121);assert.deepEqual(p[60],[0.505,0.51]);near(p[0][0],0.13);near(p[120][0],0.88);}
 near(linear[0][1],0.84);near(linear[120][1],0.18);near(quadratic[0][1],quadratic[120][1]);near(quadratic[0][1],0.345);
 near((sine[48][1]+sine[72][1])/2,0.51);near(sine[72][1],0.51-0.33*Math.sin(1));
 const pen=generateDiagram('sine',['1','1','0']).scene.elements.at(-1),paths=drawingPaths(pen);
 assert.equal(visibleDrawingPaths(paths,0).length,0);assert.ok(visibleDrawingPaths(paths,0.5)[0].length<paths[0].length);
});
test('all diagram presets generate validated offline lessons with an actual drawable quiz scene',()=>{
 for(const kind of DIAGRAM_KINDS){
  const {scene,lesson}=generateDiagram(kind,defaults(kind));
  assert.deepEqual(parseDrawingScene(scene),scene);assert.deepEqual(parseTeachingLesson(lesson),lesson);
  assert.ok(drawingDurationMs(scene)>1000 && drawingDurationMs(scene)<6000);
 }
 const forces=generateDiagram('forces',['2','3']).scene.elements;
 assert.ok(forces.some(e=>e.text==='W = 19.62 N'));assert.ok(forces.some(e=>e.text==='N = 19.62 N'));assert.ok(forces.some(e=>e.text==='F = 6 N'));
 assert.equal(generateDiagram('forces',['2','0']).scene.elements.filter(e=>e.kind==='arrow').length,2);
 assert.ok(generateDiagram('circuit',['6','1000']).scene.elements.some(e=>e.text==='I = 6 mA'));
 assert.ok(generateDiagram('flow',['Check input','Count tokens','Display count']).scene.elements.some(e=>e.text==='Display count'));
});
test('formula code, markup, control characters, invalid fields and nonfinite/extreme inputs are rejected rather than rendered',()=>{
 for(const [k,v] of [['linear',['1;e','0']],['linear',['Infinity','1']],['sine',['1','4','1']],['quadratic',['21','0','0']],
 ['flow',['<svg>','Y','Z']],['flow',['A\u2066','Y','Z']],['circuit',['25','10']],['circuit',['5','0']],['forces',['0','3']],['linear',['1']],
 ['run',['1','2']],['__proto__',[]]]) assert.throws(()=>generateDiagram(k,v));
});
function storage(){
 const cache=new Map(),writes=[];
 return {cache,writes,adapter:{get:async id=>cache.get(id)??null,put:async(id,raw)=>{writes.push(id);cache.set(id,raw);},remove:async id=>{cache.delete(id);}}};
}
test('named AI and local lesson snapshots reopen in a fresh repository and replay drawing offline',async()=>{
 const backing=storage(),one=savedLessonRepository(backing.adapter);
 const ai=demoTeachingLesson();ai.title='Validated AI lesson fixture';const id=await one.save('Exam revision','ai','hi-IN',ai,100);
 const local=generateDiagram('linear',['1','5']).lesson;
 const j=await one.save('Straight line','diagram','en-IN',local,111);
 assert.deepEqual(backing.writes,[0,1]); assert.deepEqual((await one.list()).map(x=>x.name),['Straight line','Exam revision']);
 const two=savedLessonRepository(backing.adapter),fromDisk=await two.load(id);
 assert.equal(fromDisk.name,'Exam revision');assert.equal(fromDisk.locale,'hi-IN');assert.deepEqual(fromDisk.lesson,ai);
 const replayLesson=(await two.load(j)).lesson;assert.deepEqual(replayLesson,local);
 let now=0,narrations=0,frames=[];
 const player=createTeachingPlayback(replayLesson.steps.map(s=>({caption:s.caption,durationMs:drawingDurationMs(s.scene)})),{
  available:false,speak(){narrations++;throw Error('No network or voice');},stop(){},
 },f=>frames.push(f),()=>now);
 assert.equal(player.get().status,'ready');player.play(false);now=3000;player.tick();
 assert.equal(player.get().status,'finished');assert.equal(narrations,0);assert.ok(frames.some(f=>f.status==='playing'));
 await two.delete(id);assert.equal(backing.cache.has(id),false);await assert.rejects(two.load(id),/unavailable/);
 assert.deepEqual((await two.list()).map(x=>x.name),['Straight line']);
});
test('save is bounded, serial and explicit; failed or damaged slots are not loaded or overwritten',async()=>{
 const backing=storage(),repo=savedLessonRepository(backing.adapter);
 await assert.rejects(repo.save(' ','demo','en-IN',demoTeachingLesson(),0));
 await assert.rejects(repo.save('Label','unknown','en-IN',demoTeachingLesson(),0));assert.equal(backing.writes.length,0);
 backing.cache.set(0,'{"version":1,"origin":"remote","tool_calls":[]}');
 assert.deepEqual(await repo.list(),[{kind:'damaged',id:0}]);await assert.rejects(repo.load(0),/damaged/);
 const ids=await Promise.all(Array.from({length:MAX_SAVED_LESSONS-1},(_,i)=>repo.save('Copy '+i,'demo','en-IN',demoTeachingLesson(),i)));
 assert.deepEqual(ids,[1,2,3,4,5,6,7]); await assert.rejects(repo.save('overflow','demo','en-IN',demoTeachingLesson(),9),/full/);
 assert.equal(backing.writes.length,7);await assert.rejects(repo.delete(-1),/unavailable/);
 await repo.delete(0);assert.equal(await repo.save('Replacement','demo','en-IN',demoTeachingLesson(),9),0);
});
test('cosine and exponential samples follow the equations at x=0 and across negative/positive x',()=>{
 const cos=sample('cosine',['2','1','1']), growth=sample('exponential',['1','2','0']), decay=sample('exponential',['1','0.5','0']);
 near(cos[0][1],cos[120][1]);near(cos[60][1],0.51-3/5*0.33);
 assert.ok(growth[0][1]>growth[60][1]&&growth[60][1]>growth[120][1]);
 near(decay[0][1],growth[120][1]);near(decay[60][1],growth[60][1]);
 assert.throws(()=>generateDiagram('exponential',['2','0','1']));
 assert.throws(()=>generateDiagram('cosine',['1','9','0']));
});
test('decision carries entered text and distinctly rendered Yes/No edges',()=>{
 const d=generateDiagram('decision',['Is input valid?','Compute value','Show error']);
 const content=d.scene.elements.filter(e=>e.kind==='label').map(e=>e.text);
 assert.deepEqual(content,['Is input valid?','Yes','No','Compute value','Show error']);
 const edges=d.scene.elements.filter(e=>e.kind==='arrow');
 assert.deepEqual(edges.map(e=>[e.color,e.y1<e.y2]),[['teal',true],['rose',true]]);
 assert.match(d.lesson.steps[0].caption,/Is input valid\? If yes/);
 assert.throws(()=>generateDiagram('decision',['Open?','<script>','Return']));
});
test('same source, different circuit topology: series sums resistances and parallel sums branch currents',()=>{
 const series=generateDiagram('series',['6','1000','2000']), parallel=generateDiagram('parallel',['6','1000','2000']);
 const labels=v=>v.scene.elements.filter(e=>e.kind==='label').map(e=>e.text);
 assert.ok(labels(series).includes('Equivalent: 3000 Ω'));assert.ok(labels(series).includes('Same I: 2 mA'));
 assert.ok(labels(parallel).includes('Equivalent: 666.7 Ω'));assert.ok(labels(parallel).includes('Total 9 mA'));
 assert.ok(labels(parallel).includes('R1 1000 Ω · 6 mA'));assert.ok(labels(parallel).includes('R2 2000 Ω · 3 mA'));
 assert.notDeepEqual(series.scene.elements,parallel.scene.elements);
 assert.throws(()=>generateDiagram('series',['6','1','2000']));
});
test('only the chosen named slot is renamed, survives reopen, and changed names never rewrite lesson or locale',async()=>{
 const backing=storage(),one=savedLessonRepository(backing.adapter),l=demoTeachingLesson();
 const id=await one.save('Old name','ai','hi-IN',l,6),other=await one.save('Other','demo','en-IN',l,7);
 await assert.rejects(one.rename(id,'\u2066'),/visible/);
 await assert.rejects(one.rename(5,'Missing'),/unavailable/);
 assert.equal(await one.rename(id,'  New name  '),'New name');
 const two=savedLessonRepository(backing.adapter);
 assert.deepEqual(await two.load(id),{version:1,name:'New name',origin:'ai',locale:'hi-IN',savedAt:6,lesson:l});
 assert.equal((await two.load(other)).name,'Other');
});

test('cubic samples honor all four coefficients and bound inputs',()=>{
 const curve=sample('cubic',['1','-2','-3','4']);
 const zero=curve[60][1],one=curve[72][1],minusOne=curve[48][1];
 near(one,.51);near((.51-minusOne)/(.51-zero),1);
 assert.throws(()=>sample('cubic',['1','2','3','30']));
});
test('projectile flight draws a continuous arc, with peak and range from constant gravity',()=>{
 const {scene,lesson}=generateDiagram('projectile',['20','45']);
 assert.equal(lesson.steps.length,3);assert.deepEqual(lesson.steps.at(-1).scene,scene);
 const [up,down]=scene.elements.filter(e=>e.kind==='stroke').map(e=>e.points);
 assert.deepEqual(up.at(-1),down[0]);near(up[0][1],down.at(-1)[1]);
 near(up.at(-1)[1],.33);near(up.at(-1)[0],.5075);
 assert.ok(scene.elements.some(e=>e.text==='Peak 10.19 m'));
 assert.ok(scene.elements.some(e=>e.text==='Range 40.77 m'));
 for(const angle of ['5','85'])assert.ok(generateDiagram('projectile',['100',angle]).lesson.steps[2].quiz);
 assert.throws(()=>generateDiagram('projectile',['20','90']));
});
test('RC circuit computes time constant and capacitor voltage for each intro and graph',()=>{
 const {scene,lesson}=generateDiagram('charging',['6','1000','100']);
 assert.equal(lesson.steps.length,2);
 assert.ok(lesson.steps[0].scene.elements.some(e=>e.text==='τ = RC = 100 ms'));
 const curve=scene.elements.find(e=>e.kind==='stroke'&&e.points.length===101).points;
 near(curve[0][1],.78);near(curve[20][1],.78-.5*(1-Math.exp(-1)));
 near(curve.at(-1)[1],.78-.5*(1-Math.exp(-5)));
 assert.ok(lesson.steps[1].caption.includes('3.793 volts'));
 assert.throws(()=>generateDiagram('charging',['6','1000','0']));
});
test('tangent line follows the derivative and passes through the selected point',()=>{
 for(const x of [-2,-1.25,0,1.5,2]){
   const scene=generateDiagram('tangent',[String(x)]).scene;
   const line=scene.elements.find(e=>e.kind==='line'&&e.color==='teal');
   assert.ok(Math.abs((line.y1-line.y2)/.11-2*x)<1e-9);
   assert.ok(Math.abs((line.y1+line.y2)/2-(.71-.055*x*x))<1e-9);
 }
 assert.throws(()=>generateDiagram('tangent',['2.1']));
});

test('calculus computes slopes at both signed extrema and keeps a horizontal tangent at zero',()=>{
 for(const [a,h] of [[-2,1],[2,.1],[0,.5]]){
  const {scene,lesson}=generateDiagram('secant',[String(a),String(h)]);
  assert.equal(lesson.steps.length,3);assert.ok(scene.elements.some(m=>m.text==='Tangent slope: '+String(2*a)));
  assert.ok(scene.elements.some(m=>m.text==='Secant slope: '+String(2*a+h)));
  const line=scene.elements.find(e=>e.color==='teal'&&e.kind==='line');
  near(-(line.y2-line.y1)/.062/((line.x2-line.x1)/.135),2*a);
 }
 assert.throws(()=>generateDiagram('secant',['1','0']));
});
test('editable stack lesson displays the supplied items, then actually removes the latest on pop',()=>{
 const {lesson}=generateDiagram('stack',['red','blue','green']);
 const words=lesson.steps.map(s=>s.scene.elements.filter(e=>e.kind==='label').map(e=>e.text));
 assert.ok(!words[0].includes('blue'));assert.ok(words[1].includes('green'));
 assert.ok(!words[2].includes('green'));assert.ok(words[2].includes('TOP → blue'));
 assert.throws(()=>generateDiagram('stack',['<script>','B','C']));
});

test('Hindi offline narration and quiz follow the chosen parameters without changing geometry or timing',async()=>{
 const {buildSpokenDiagram}=await import('../src/teachingDiagramLocale.ts');
 for(const k of ['forces','charging','secant','stack']){
  const fields=defaults(k);const hi=buildSpokenDiagram(k,fields,'hi-IN'),en=generateDiagram(k,fields);
  assert.deepEqual(hi.scene,en.scene);
  assert.deepEqual(hi.lesson.steps.map(s=>s.scene),en.lesson.steps.map(s=>s.scene));
  assert.ok(hi.lesson.steps.every(s=>/[\u0900-\u097F]/u.test(s.caption)));
  assert.ok(hi.lesson.steps.at(-1).quiz.choices.every(s=>/[\u0900-\u097F]/u.test(s)));
 }
 assert.match(buildSpokenDiagram('forces',['4','3'],'hi-IN').lesson.steps[0].caption,/12 न्यूटन/);
 assert.throws(()=>buildSpokenDiagram('sine',['1','1','0'],'hi-IN'),/English/);
});

test('solar lesson builds selected editable planet geometry in order, localized without a provider',async()=>{
 const {solarLesson}=await import('../src/solarLesson.ts');
 for(let count=1;count<=8;count++)for(const locale of ['en-IN','hi-IN']){
   const {lesson,scene}=solarLesson(String(count),locale);
   assert.equal(lesson.steps.length,count>4?3:2);
   const bodies=scene.elements.filter(e=>e.kind==='ellipse');
   assert.equal(bodies.length,count+1);
   assert.ok(bodies.every((b,i)=>b.id==='body'+i&&b.startMs===i*500));
   assert.equal(scene.elements.filter(e=>e.kind==='label').length,bodies.length);
   assert.deepEqual(parseTeachingLesson(lesson),lesson);
   assert.ok(lesson.steps.at(-1).quiz.choices.length>=2);
 }
 assert.ok(solarLesson('8').scene.elements.some(e=>e.text==='Neptune'));
 assert.ok(!solarLesson('4').scene.elements.some(e=>e.text==='Jupiter'));
 for(const invalid of ['0','9','4.5','1;','-1','1e1','8 '])assert.throws(()=>solarLesson(invalid));
});

test('an explicitly saved playback bookmark reopens without carrying voice, marks, quiz state or grants',async()=>{
 const backing=storage(),one=savedLessonRepository(backing.adapter),lesson=demoTeachingLesson();
 const marker={step:1,timeMs:802,speed:0.85},id=await one.save('Resume vectors','demo','hi-IN',lesson,12,marker);
 const two=savedLessonRepository(backing.adapter);await two.rename(id,'My revision');
 assert.deepEqual((await two.load(id)).bookmark,marker);
 assert.deepEqual(Object.keys(JSON.parse(backing.cache.get(id))).sort(),['bookmark','lesson','locale','name','origin','savedAt','version']);
 assert.equal((await two.load(id)).version,2);
 const key=await two.save('Old format','demo','en-IN',lesson,10);
 assert.equal((await two.load(key)).version,1);assert.equal((await two.load(key)).bookmark,undefined);
 for(const bad of [{...marker,step:lesson.steps.length},{...marker,timeMs:9000000000},{...marker,speed:3},{...marker,autoPlay:true}]){
  await assert.rejects(two.save('bad','demo','en-IN',lesson,10,bad));assert.equal(backing.cache.size,2);
 }
 const record=JSON.parse(backing.cache.get(id));record.bookmark.step=-1;backing.cache.set(id,JSON.stringify(record));
 await assert.rejects(two.load(id),/damaged/);assert.ok((await two.list()).some(x=>x.kind==='damaged'&&x.id===id));
});
