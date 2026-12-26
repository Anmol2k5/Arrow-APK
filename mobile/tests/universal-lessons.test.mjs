import test from 'node:test';
import assert from 'node:assert/strict';
import {getUniversalLesson,universalLessonIds,lessonIdFor,sampleFourStroke,idealTransformer,attentionWeights,resolveLessonContext,lessonDetail} from '../src/universalLessons.ts';
import {validateScene,sceneBudgets} from '../src/universalScene.ts';

test('eight editable offline lessons validate even on the low tier; no shared mutable state',()=>{
 assert.equal(universalLessonIds.length,8);
 for(const id of universalLessonIds){
  const en=getUniversalLesson(id),hi=getUniversalLesson(id,{language:'hi'});assert.ok(en.steps.length>=3);
  assert.deepEqual(validateScene(en,sceneBudgets.low),en);assert.deepEqual(validateScene(hi,sceneBudgets.low),hi);
  assert.deepEqual(en.nodes.map(n=>n.id),hi.nodes.map(n=>n.id));
  for(const step of en.steps)assert.ok(step.targets.length>0);
  assert.notEqual(hi.steps[0].caption,en.steps[0].caption);
  en.nodes[0].name='edited';assert.notEqual(getUniversalLesson(id).nodes[0].name,'edited');
 }
});
test('voice subjects include Hindi, Hinglish, synonyms; ambiguous transformers never selected by guess',()=>{
 for(const [in_,out] of [['Make a 3D aeroplane.','airplane'],['Ek 3D aeroplane banao','airplane'],['Show me a human heart','heart'],['सौर मंडल दिखाओ','solar'],['Create a realistic jet engine','jetEngine'],['explain AI transformers in 3D','attention'],['transformer',null],['fourStrokeP270000','fourStroke'],['fourStrokeP999999',null],['show a dragon',null]])assert.equal(lessonIdFor(in_),out,in_);
});
test('assembly anatomy and stable hierarchy support focused editing and real rotations',()=>{
 const a=getUniversalLesson('airplane');assert.ok(a.nodes.length>50);
 const indexed=Object.fromEntries(a.nodes.map(n=>[n.id,n]));
 assert.equal(indexed.rightBlade1.parentId,'rightFan');assert.equal(indexed.leftFan.parentId,'leftEngine');
 assert.equal(indexed.leftEngine.parentId,'leftPylon');assert.ok(indexed.leftFan.spin.some(v=>v!==0));
 assert.equal(indexed.leftWing.shape,'airfoil');assert.equal(indexed.rightWing.shape,'airfoil');
 assert.notDeepEqual(indexed.leftWing.position,indexed.rightWing.position);
 const heart=getUniversalLesson('heart');for(const id of ['leftAtrium','leftVentricle','rightAtrium','rightVentricle','tricuspid','pulmonic','mitral','aortic','bloodTracer'])assert.ok(heart.nodes.some(n=>n.id===id));
});
test('ideal transformer is parameterized and reports calculated values, not visual helix turns',()=>{
 assert.equal(idealTransformer(5,20,12).outputVoltage,48);assert.equal(idealTransformer(20,5,24).mode,'step-down');
 assert.equal(idealTransformer(15,15,0).mode,'one-to-one');
 for(const x of [0,-1,1.5,201,Infinity,NaN])assert.throws(()=>idealTransformer(x,1,2));
 assert.throws(()=>getUniversalLesson('power',{inputVoltage:250}));
 const s=getUniversalLesson('power',{primaryTurns:5,secondaryTurns:20,inputVoltage:12});assert.match(s.steps[2].caption,/48 V AC/);
});
test('attention softmax uses scaled dot product, remains stable, row weights sum to one',()=>{
 assert.deepEqual(attentionWeights([1,2],[[1,2],[1,2]]),[.5,.5]);
 const w=attentionWeights([1000,-999],[[999,-999],[-999,999],[1,1]]);assert.equal(w.length,3);assert.ok(w.every(Number.isFinite));assert.equal(w[0],1);
 const k=[[1,0],[0,1],[1,1]],s=getUniversalLesson('attention');
 for(let r=0;r<3;r++){
  const weights=attentionWeights(k[r],k);assert.ok(Math.abs(weights.reduce((x,y)=>x+y,0)-1)<1e-12);
  weights.forEach((v,c)=>assert.ok(Math.abs(s.nodes.find(n=>n.id==='w'+r+c).scale[2]-3.4*v)<1e-10));
 }
 assert.throws(()=>attentionWeights([NaN],[[1]]));assert.throws(()=>attentionWeights([1],[[1,2]]));
});
test('four strokes use one constant-length rod; valve phases and full cycle return to rest',()=>{
 for(let d=-720;d<=1440;d+=3){
  const p=sampleFourStroke(d);assert.ok(Math.abs(Math.hypot(p.pinX,p.wristY-p.pinY)-p.rodLength)<1e-12);
  assert.ok(!(p.intakeLift>0&&p.exhaustLift>0));
 }
 assert.equal(sampleFourStroke(270).stroke,'Compression');assert.equal(sampleFourStroke(450).stroke,'Power');
 assert.ok(sampleFourStroke(90).intakeLift>.39);assert.ok(sampleFourStroke(630).exhaustLift>.39);
 assert.deepEqual(sampleFourStroke(0),sampleFourStroke(720));assert.throws(()=>sampleFourStroke(NaN));
 const s=getUniversalLesson('fourStroke',{crankDegrees:450});assert.equal(s.id,'fourStrokeP450000');
 const p=sampleFourStroke(450);assert.deepEqual(s.nodes.find(n=>n.id==='crankpin').position,[p.pinX,p.pinY,0]);
});
test('all planets orbit distinct pivot nodes in scientific order, explicitly non-scale',()=>{
 const s=getUniversalLesson('solar');
 const ids=['mercury','venus','earth','mars','jupiter','saturn','uranus','neptune'];let radius=0,omega=Infinity;
 for(const id of ids){const p=s.nodes.find(n=>n.id===id),pivot=s.nodes.find(n=>n.id===p.parentId);assert.ok(p.position[0]>radius);assert.ok(pivot.spin[1]>0&&pivot.spin[1]<omega);radius=p.position[0];omega=pivot.spin[1];}
 assert.match(s.steps[0].caption,/illustrative scales/);
});
test('context requires opt-in, current player-title window and non-secure; returns IDs not raw titles',()=>{
 const base={source:'youtube-title',authorized:true,current:true,secure:false,packageName:'com.google.android.youtube',field:'player-title',text:'Why the voltage changes in a transformer'};
 assert.deepEqual(resolveLessonContext(base),{kind:'topic',id:'power',basis:'title-only'});
 for(const bad of [{authorized:false},{current:false},{secure:true},{field:'recommendation'},{packageName:'com.other'},{text:'A'.repeat(181)}])assert.deepEqual(resolveLessonContext({...base,...bad}),{kind:'none'});
 assert.deepEqual(resolveLessonContext({...base,text:'Transformers, explained'}),{kind:'clarify',choices:['power','attention']});
 assert.deepEqual(resolveLessonContext({...base,text:'AI vs electrical transformers'}).kind,'clarify');
 assert.deepEqual(resolveLessonContext({...base,text:'A heart anatomy and solar system lesson'}).kind,'clarify');
 assert.deepEqual(resolveLessonContext({...base,text:'Unrelated grocery list'}),{kind:'none'});
});
test('simpler, formula and worked example are addressable; engineering adds advanced step',()=>{
 for(const id of universalLessonIds){
  const s=getUniversalLesson(id),beginner=getUniversalLesson(id,{level:'beginner',language:'hi'}),advanced=getUniversalLesson(id,{level:'engineering'});
  assert.equal(beginner.steps.length,s.steps.length);assert.equal(advanced.steps.length,s.steps.length+2);
  for(let i=0;i<s.steps.length;i++)for(const k of ['simpler','formula','example'])assert.ok(lessonDetail(id,i,'hi',k));
  assert.equal(lessonDetail(id,-1),null);assert.equal(lessonDetail(id,s.steps.length+1),null);
 }
});
import {scienceLessonIds,sampleCurve,refractionAngle,segmentPose} from '../src/universalScience.ts';
test('reusable science lessons render editable bounded geometry in both languages',()=>{
 for(const id of scienceLessonIds){
  const scene=getUniversalLesson(id);assert.deepEqual(validateScene(scene,96),scene);assert.ok(scene.nodes.length>=3);
  assert.notEqual(scene.title,getUniversalLesson(id,{language:'hi'}).title);assert.equal(scene.id,id);
 }
 const gg=getUniversalLesson('crystal lattice').nodes;assert.equal(gg.filter(n=>n.shape==='sphere').length,27);assert.equal(gg.filter(n=>n.shape==='cylinder').length,54);
 assert.equal(getUniversalLesson('totally unknown'),null);
});
test('curves, segment transforms, Snell and tetrahedron use actual deterministic math',()=>{
 assert.throws(()=>sampleCurve(65,t=>[0,t,0]));assert.throws(()=>sampleCurve(8,t=>[Infinity,t,0]));
 assert.equal(sampleCurve(3,t=>[0,t,0]).length,4);assert.throws(()=>segmentPose([0,0,0],[0,0,0]));
 for(const b of [[2,-3,1],[-1,2,-.1],[0,-2,0],[0,0,1]]){
  const p=segmentPose([0,0,0],b),[rx,,rz]=p.rotation.map(x=>x*Math.PI/180),v=[-Math.sin(rz)*Math.cos(rx),Math.cos(rz)*Math.cos(rx),Math.sin(rx)];
  v.forEach((x,i)=>assert.ok(Math.abs(x*p.length-b[i])<1e-7));
 }
 assert.ok(Math.abs(refractionAngle(1,1.5,45)-28.1255)<.0001);assert.equal(refractionAngle(1.5,1,60),null);
 const h=getUniversalLesson('molecule').nodes.filter(n=>n.id.startsWith('hydrogen')).map(n=>n.position);
 for(let i=0;i<h.length;i++)for(let j=i+1;j<h.length;j++){
  const cos=h[i].reduce((s,v,k)=>s+v*h[j][k],0)/(Math.hypot(...h[i])*Math.hypot(...h[j]));
  assert.ok(Math.abs(cos+1/3)<1e-12);
 }
});
test('AC graph traces use the calculated amplitude ratio rather than identical geometry',()=>{
 const s=getUniversalLesson('power',{primaryTurns:8,secondaryTurns:2,inputVoltage:12});
 const amp=(pre,axis)=>Math.abs(s.nodes.find(n=>n.id===pre+'4').position[1]-s.nodes.find(n=>n.id===axis).position[1]);
 assert.ok(Math.abs(amp('secondaryWave','secondaryWaveAxis')/amp('primaryWave','primaryWaveAxis')-.25)<1e-12);
 assert.ok(!getUniversalLesson('power',{inputVoltage:0}).nodes.some(n=>n.id==='fluxSign'));
});
import {tuneUniversalLesson,transformerLessonOptions,localizedLessonCaption} from '../src/universalLessons.ts';
test('bounded voice parameter edits update voltage and traces without clobbering user edits',()=>{
 const s=getUniversalLesson('power');
 s.nodes.find(n=>n.id==='upperLayer2').color='#111222';
 const r=tuneUniversalLesson(s,'set secondary turns to 16');assert.equal(r.kind,'edited');assert.match(r.message,/24 V AC/);assert.match(r.scene.steps[2].caption,/24 V AC/);assert.equal(r.scene.nodes.find(n=>n.id==='upperLayer2').color,'#111222');
 assert.deepEqual(transformerLessonOptions(r.scene),{primaryTurns:8,secondaryTurns:16,inputVoltage:12});
 const blank=tuneUniversalLesson(r.scene,'set input voltage to 0 V');assert.equal(blank.kind,'edited');assert.ok(!blank.scene.nodes.some(n=>n.id==='fluxSign'));
 assert.equal(tuneUniversalLesson(blank.scene,'set input voltage to 12 V').scene.nodes.filter(n=>n.id==='fluxSign').length,1);
 assert.equal(tuneUniversalLesson(s,'set secondary turns to 0').kind,'clarify');
 const cut=structuredClone(s);cut.nodes=cut.nodes.filter(n=>n.id!=='primaryWave4');assert.equal(tuneUniversalLesson(cut,'set primary turns to 20').kind,'clarify');
 assert.equal(tuneUniversalLesson(s,'set lesson level to engineering').scene.steps.length,s.steps.length+2);
 assert.equal(tuneUniversalLesson(s,'set lesson level to beginner','hi').scene.steps[0].caption,lessonDetail('power',0,'hi'));
});

test('localized captions honour original level and parameter or preserve a custom caption',()=>{
 const a=getUniversalLesson('power',{language:'en',level:'engineering',secondaryTurns:18});assert.match(localizedLessonCaption(a,2,'hi'),/27/);
 assert.match(localizedLessonCaption(a,4,'hi'),/Vs \/ Vp/);assert.equal(localizedLessonCaption(a,4,'en'),a.steps[4].caption);
 const b=getUniversalLesson('power',{level:'beginner'});assert.equal(localizedLessonCaption(b,1,'hi'),lessonDetail('power',1,'hi'));
 b.steps[2].caption='I drew this waveform myself.';assert.equal(localizedLessonCaption(b,2,'hi'),b.steps[2].caption);
 assert.equal(tuneUniversalLesson(b,'set primary turns to 2').scene.steps[2].caption,b.steps[2].caption);
 assert.equal(tuneUniversalLesson(a,'प्राथमिक चक्कर १२ करो','hi').scene.nodes.find(n=>n.id==='primaryCoil').name,'primary winding (12 turns)');
 assert.equal(tuneUniversalLesson(a,'set input voltage to -5').kind,'clarify');
});

test('production showcases retain real internal detail, explicit finishes and semantic assembly references',()=>{
 const named=(subject)=>Object.fromEntries(getUniversalLesson(subject).nodes.map(n=>[n.id,n]));
 const a=named('airplane');assert.equal(a.fuselage.shape,'fairing');assert.equal(a.cabinFloor.parentId,'fuselage');
 assert.equal(a.leftCoreShaft.parentId,'leftEngine');assert.equal(a.rightWheel0.finish,'rubber');assert.equal(a.cockpit.finish,'glass');
 const jet=named('jetEngine');assert.equal(jet.stator0Vane0.spin,undefined);assert.ok(jet.compressor0.spin);assert.equal(jet.inletCowl.finish,'alloy');
 const p=named('power');assert.equal(p.primaryLead0.finish,'copper');assert.equal(p.secondaryBushing1.finish,'matte');
 const t=named('attention');assert.ok(t.dataPulse);const weights=attentionWeights([1,0],[[1,0],[0,1],[1,1]]);
 assert.ok(Math.abs(t.mix0.scale[2]/1.52-weights[0]-weights[2])<1e-9);
 const so=named('solar');assert.equal(so.moon.parentId,'lunarPivot');assert.equal(so.lunarPivot.parentId,'earthOrbit');
 const f=named('fourStroke');assert.equal(f.oilRing.parentId,'piston');assert.ok(f.inletPort);
 const h=named('heart');assert.ok(h.septum&&h.archBranch0&&h.coronaryDist);
 const m=named('motor');assert.equal(m.contact0.shape,'splitCollar');assert.equal(m.contact1.finish,'copper');assert.equal(m.contact0.parentId,'commutator');
 const bad=getUniversalLesson('motor');bad.nodes[0].finish='custom-shader';assert.throws(()=>validateScene(bad));
});

test('turn-count parameter updates geometric helix and survives round-trip, retaining legacy default',async()=>{
 const {tuneUniversalLesson}=await import('../src/universalLessons.ts');
 const s=getUniversalLesson('power',{primaryTurns:8,secondaryTurns:3});
 const r=tuneUniversalLesson(s,'set secondary turns to 200');assert.equal(r.kind,'edited');
 assert.equal(r.scene.nodes.find(n=>n.id==='secondaryCoil').turns,200);
 assert.equal(r.scene.nodes.find(n=>n.id==='primaryCoil').turns,8);
 assert.deepEqual(validateScene(JSON.parse(JSON.stringify(r.scene)),sceneBudgets.low),r.scene);
 const wrong=getUniversalLesson('motor');wrong.nodes[0].turns=3;assert.throws(()=>validateScene(wrong));
 for(const t of [0,201,1.2]){const n=getUniversalLesson('power');n.nodes.find(n=>n.id==='primaryCoil').turns=t;assert.throws(()=>validateScene(n));}
});
