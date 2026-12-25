import test from 'node:test';
import assert from 'node:assert/strict';
import { isCurrentSketchEdit, parseGeneratedSketch, parseSketchEditCommand, prepareSketchEdit, prepareSketchRequest, requestGeneratedSketch } from '../src/SketchCore.ts';
const head={startMs:0,durationMs:1000,color:'blue'};
const shape={...head,kind:'rect',id:'box',x:.1,y:.2,w:.3,h:.3};
const arrow={...head,kind:'arrow',id:'tip',x1:.4,y1:.45,x2:.7,y2:.5};
const label={...head,kind:'label',id:'caption',x:.1,y:.1,w:.3,text:'बल → गति'};
const scene={version:1,title:'A sketch without a quiz',elements:[shape,arrow,label]};
const raw=JSON.stringify(scene);
const form={prompt:'A lighthouse under clouds',relay:'https://relay.example/',token:'AbCdEf0123456789AbCdEf0123456789',provider:'anthropic'};
test('sketch request reviews the selected relay and exact independent prompt without history or tokens',()=>{
 const r=prepareSketchRequest(form);
 assert.ok(Object.isFrozen(r));
 assert.equal(r.endpoint,'https://relay.example/v1/chat');
 assert.equal(r.provider,'anthropic');
 assert.ok(r.message.includes(form.prompt));
 assert.ok(!r.message.includes(form.token));
 assert.match(r.message,/not code, markdown, a lesson, or a quiz/);
 assert.equal(r.token,form.token);
});
test('provider key, credential in the idea, invalid relay and implicit provider fallback are rejected',()=>{
 for(const change of [{relay:'http://relay.example'}, {relay:'https://username@relay.example'}, {relay:'https://relay.example/?q=x'}, {provider:'misspelled'},
  {token:'sk-'+form.token}, {prompt:'token '+form.token}, {prompt:'secret sk-'+form.token}, {prompt:'\u202E'},{prompt:' '},{prompt:'x'.repeat(401)}]){
  assert.throws(()=>prepareSketchRequest({...form,...change}));
 }
});
test('plain bounded sketch parses; code fences, commands, extra keys, bad Unicode and over-time scenes do not',()=>{
 assert.deepEqual(parseGeneratedSketch(raw),scene);
 for(const v of ['```json\n'+raw+'\n```',raw+' junk','x'.repeat(8001),
  JSON.stringify({...scene,caption:'not wanted'}),JSON.stringify({...scene,elements:[{...shape,onLaunch:'gallery'}]}),
  JSON.stringify({...scene,elements:[{...shape,startMs:15001,durationMs:1000}]}),
  JSON.stringify({...scene,elements:[{...label,text:'x'.repeat(81)}]}),
  JSON.stringify({...scene,title:'\uDFFF'}), JSON.stringify({...scene,elements:[]})]){
   assert.throws(()=>parseGeneratedSketch(v),/usable drawing/);
 }
});
test('exact reviewed transport gets one user message and no retry or fallback',async()=>{
 const review=prepareSketchRequest(form);
 let n=0;
 const send=async args=>{
  n++;
  assert.equal(args.endpoint,review.endpoint); assert.equal(args.token,review.token);assert.equal(args.provider,review.provider);
  assert.deepEqual(args.messages,[{role:'user',content:review.message}]);
  assert.equal('onDelta' in args,false);
  return raw;
 };
 assert.deepEqual(await requestGeneratedSketch(review,new AbortController().signal,send),scene);
 assert.equal(n,1);
 const abort=new AbortController();
 abort.abort();
 await assert.rejects(()=>requestGeneratedSketch(review,abort.signal,send),/stopped/);
 assert.equal(n,1);
 await assert.rejects(()=>requestGeneratedSketch(review,new AbortController().signal,async()=>{n++;throw Error('fixture');}),/fixture/);
 assert.equal(n,2);
});
test('late sketch completion cannot survive focus cancellation',async()=>{
 const abort=new AbortController();
 let complete;
 const pending=requestGeneratedSketch(prepareSketchRequest(form),abort.signal,()=>new Promise(r=>{complete=r;}));
 abort.abort();
 complete(raw);
 await assert.rejects(pending,/stopped/);
});
test('Hindi, Hinglish and English commands match the full phrase; ambiguous multi-actions never execute',()=>{
 assert.deepEqual(parseSketchEditCommand('इसे नीला कर दो।'),{kind:'recolor',color:'blue'});
 assert.deepEqual(parseSketchEditCommand('isko laal karo'),{kind:'recolor',color:'rose'});
 assert.deepEqual(parseSketchEditCommand('Move right more.'),{kind:'move',direction:'right',distance:.14});
 assert.deepEqual(parseSketchEditCommand('इसे ऊपर ले जाओ'),{kind:'move',direction:'up',distance:.06});
 assert.deepEqual(parseSketchEditCommand('इसे हटा दो'),{kind:'delete'});
 for(const s of ['make it blue or violet','move left and delete','please do not delete','send message','change everything','login','move right; red'])assert.equal(parseSketchEditCommand(s),null);
});
test('edit preview works only on the selected mark and does not mutate prior geometry',()=>{
 const before=JSON.stringify(scene);
 const review=prepareSketchEdit(scene,'tip','make it purple');
 assert.equal(review.id,'tip'); assert.equal(review.result.elements[1].color,'violet');
 assert.deepEqual(review.result.elements[0],shape);
 assert.equal(JSON.stringify(scene),before);
 assert.deepEqual(prepareSketchEdit(scene,'caption','delete').result.elements,[shape,arrow]);
 assert.throws(()=>prepareSketchEdit(scene,null,'delete'),/select a mark/i);
 assert.throws(()=>prepareSketchEdit({...scene,elements:[shape]},'box','delete'),/at least one/);
 assert.throws(()=>prepareSketchEdit(scene,'tip','make it blue'),/already/);
});
test('selected geometry translates without clipping and keeps its scale',()=>{
 const edge={...shape,x:.65,y:.65};
 const original={...scene,elements:[edge]};
 const changed=prepareSketchEdit(original,'box','move right more').result.elements[0];
 assert.ok(Math.abs(changed.x-.7)<1e-12);assert.equal(changed.w,.3);assert.equal(changed.y,.65);
 const free={...head,kind:'stroke',id:'curve',points:[[.02,.2],[.1,.23],[.05,.3]]};
 const moved=prepareSketchEdit({...scene,elements:[free]},'curve','move left').result.elements[0];
 assert.equal(moved.points[0][0],0);
 assert.ok(Math.abs(moved.points[1][0]-.08)<1e-12);
});
test('review binding fails for stale scene identity, changed selection, or background',()=>{
 const review=prepareSketchEdit(scene,'tip','make it purple');
 assert.ok(isCurrentSketchEdit(review,scene,'tip',true));
 assert.ok(!isCurrentSketchEdit(review,{...scene},'tip',true));
 assert.ok(!isCurrentSketchEdit(review,scene,'caption',true));
 assert.ok(!isCurrentSketchEdit(review,scene,'tip',false));
});
test('follow-ups bind to the named object, then the new copy, without touching unrelated marks',()=>{
 const review=prepareSketchEdit(scene,null,'make the first arrow red');
 assert.equal(review.nextId,'tip');
 assert.equal(review.result.elements[1].color,'rose');
 assert.ok(isCurrentSketchEdit(review,scene,null,true));
 assert.ok(!isCurrentSketchEdit(review,scene,'box',true));
 const copy=prepareSketchEdit(review.result,review.nextId,'duplicate the red arrow');
 assert.equal(copy.nextId,'copy1');
 const moved=prepareSketchEdit(copy.result,copy.nextId,'move it left');
 assert.deepEqual(moved.result.elements.slice(0,3),review.result.elements);
 assert.ok(moved.result.elements[3].x1<copy.result.elements[3].x1);
 assert.throws(()=>prepareSketchEdit(copy.result,'tip','delete the red arrow'),/Several/);
 assert.equal(prepareSketchEdit(copy.result,null,'delete the last arrow').result.elements.length,3);
});
test('quarter turns preserve physical length, size and shape limits fail closed',()=>{
 const rotated=prepareSketchEdit(scene,null,'rotate the arrow right').result.elements[1];
 const length=m=>Math.hypot((m.x2-m.x1)*640,(m.y2-m.y1)*360);
 assert.ok(Math.abs(length(rotated)-length(arrow))<1e-6);
 assert.equal(prepareSketchEdit(scene,'box','इसे बड़ा करो').result.elements[0].w,.375);
 assert.throws(()=>prepareSketchEdit(scene,null,'rotate the label right'),/upright/);
 assert.throws(()=>prepareSketchEdit(scene,'tip','move the circle left'),/matching/);
 assert.throws(()=>prepareSketchEdit(scene,'tip','make the arrow red then delete'));
 assert.throws(()=>prepareSketchEdit({...scene,elements:[{...shape,x:0}]},'box','make it bigger'),/fit/);
});

test('offline dictation starts from a blank board and selects the new shape for a follow-up',()=>{
 const blank={version:1,title:'New',elements:[]};
 const one=prepareSketchEdit(blank,null,'Draw a red circle at the top left.');
 const c=one.result.elements[0];
 assert.equal(c.kind,'ellipse');assert.equal(c.color,'rose');assert.equal(c.id,one.nextId);
 assert.ok(Math.abs(c.w*640-c.h*360)<1e-8);assert.ok(c.x<.2&&c.y<.2);
 assert.equal(blank.elements.length,0);
 const two=prepareSketchEdit(one.result,one.nextId,'लाल तीर बनाओ।');
 assert.equal(two.result.elements[1].kind,'arrow');assert.notEqual(two.nextId,one.nextId);
 assert.equal(two.result.elements[1].startMs,c.durationMs);
 const three=prepareSketchEdit(two.result,two.nextId,'isko neela karo');
 assert.equal(three.result.elements[1].color,'blue');
 const triangle=prepareSketchEdit(blank,null,'add a triangle in the bottom right').result.elements[0];
 assert.deepEqual(triangle.points[0],triangle.points.at(-1));
 assert.ok(triangle.points.every(([x,y])=>x>.6&&y>.6));
 for(const bad of ['draw a circle and delete','draw violet red square','draw a secret','draw a circle on the right and left'])
   assert.throws(()=>prepareSketchEdit(blank,null,bad));
});

test('Hinglish and Hindi quarter turns match the same validated selection edit',()=>{
 const source={version:1,title:'Rotations',elements:[{kind:'arrow',color:'teal',id:'a',startMs:10,durationMs:150,x1:.2,y1:.45,x2:.5,y2:.45}]};
 const ref=prepareSketchEdit(source,'a','rotate clockwise').result;
 for(const phrase of ['daaye ghumao','right ghumao','दाएँ घुमाओ'])assert.deepEqual(prepareSketchEdit(source,'a',phrase).result,ref);
 const restored=prepareSketchEdit(ref,'a','baaye ghumao').result.elements[0];
 assert.ok(Math.abs(restored.x1-.2)<1e-9&&Math.abs(restored.x2-.5)<1e-9&&Math.abs(restored.y1-.45)<1e-9);
 assert.equal(restored.startMs,10);
});

test('spoken connectors clip to the outlines, support Hindi and keep a separate replay step',()=>{
 const blank={version:1,title:'Flow',elements:[]};
 const left=prepareSketchEdit(blank,null,'draw a blue circle on the left').result;
 const both=prepareSketchEdit(left,null,'draw a red box on the right').result;
 const [circle,box]=both.elements;
 const link=prepareSketchEdit(both,null,'connect the blue circle to the red box');
 const arrow=link.result.elements[2];
 assert.equal(arrow.kind,'arrow');assert.equal(link.nextId,arrow.id);
 assert.equal(arrow.startMs,box.startMs+box.durationMs);
 assert.equal(arrow.y1,arrow.y2);
 assert.ok(arrow.x1>circle.x+circle.w && arrow.x2<box.x && arrow.x1<arrow.x2);
 assert.equal(both.elements.length,2);
 assert.deepEqual(prepareSketchEdit(both,null,'गोले से आयत तक तीर बनाओ').result,link.result);
 const reverse=prepareSketchEdit(both,null,'draw an arrow from the box to the circle').result.elements[2];
 assert.ok(reverse.x1>reverse.x2);
 assert.throws(()=>prepareSketchEdit(both,null,'connect circle to circle'),/different/);
 assert.throws(()=>prepareSketchEdit(both,null,'connect circle to box and delete'));
 const duplicate=prepareSketchEdit(both,null,'draw a red circle at the top right').result;
 assert.throws(()=>prepareSketchEdit(duplicate,circle.id,'connect circle to box'),/Several/);
 const diagonal=prepareSketchEdit(duplicate,null,'connect first circle to last circle').result.elements[3];
 assert.ok(diagonal.x1<diagonal.x2 && diagonal.y1>diagonal.y2);
 const close=prepareSketchEdit(left,null,'draw a red box on the left').result;
 assert.throws(()=>prepareSketchEdit(close,null,'connect circle to box'),/apart/);
});

test('spoken sequences resolve against a private draft and fail atomically',()=>{
 const blank={version:1,title:'Diagram',elements:[]};
 const review=prepareSketchEdit(blank,null,'Draw a circle on the left, then draw a square on the right and then connect the circle to the square.');
 assert.deepEqual(review.result.elements.map(x=>x.kind),['ellipse','rect','arrow']);
 assert.equal(review.nextId,review.result.elements[2].id);
 assert.equal(isCurrentSketchEdit(review,blank,null,true),true);
 assert.equal(isCurrentSketchEdit(review,{...blank},null,true),false);
 const hindi=prepareSketchEdit(blank,null,'बाईं ओर गोला बनाओ फिर दाईं ओर वर्ग बनाओ फिर गोले से वर्ग तक तीर बनाओ');
 assert.deepEqual(hindi.result,review.result);
 for(const cmd of ['draw a box then delete it','draw a circle then connect circle to square',
   'draw a circle then open YouTube', Array(7).fill('draw a box').join(' then ')])
   assert.throws(()=>prepareSketchEdit(blank,null,cmd));
 assert.equal(blank.elements.length,0);
});

test('offline car composition yields editable sequential vector marks and a reviewed contextual third wheel',()=>{
 const blank={version:1,title:'New',elements:[]};
 const car=prepareSketchEdit(blank,null,'Draw a car');
 assert.equal(car.nextId,'car1-body');assert.equal(car.result.elements.length,10);assert.equal(blank.elements.length,0);
 assert.ok(car.result.elements.every((x,i,a)=>!i||x.startMs>=a[i-1].startMs+a[i-1].durationMs));
 const red=prepareSketchEdit(car.result,car.nextId,'make it red');
 assert.equal(red.result.elements[0].color,'rose');assert.deepEqual(red.result.elements.slice(1),car.result.elements.slice(1));
 const wheel=prepareSketchEdit(red.result,red.nextId,'add another wheel');
 assert.equal(wheel.nextId,'car1-wheel-3');assert.equal(wheel.result.elements.length,12);
 const e=wheel.result.elements.find(e=>e.id===wheel.nextId);
 assert.ok(Math.abs(e.w*640-e.h*360)<1e-9);assert.deepEqual(wheel.result.elements.slice(0,10),red.result.elements);
 assert.throws(()=>prepareSketchEdit(wheel.result,wheel.nextId,'add another wheel'),/third wheel/);
 const shift=prepareSketchEdit(wheel.result,'car1-body','move it left');
 assert.equal(shift.nextId,'car1-body');
 assert.ok(Math.abs(shift.result.elements[0].points[0][0]-(wheel.result.elements[0].points[0][0]-.06))<1e-8);
 assert.ok(Math.abs(shift.result.elements[6].x-(wheel.result.elements[6].x-.06))<1e-8);
 assert.equal(shift.result.elements[6].w,wheel.result.elements[6].w);
 const onlyWheel=prepareSketchEdit(wheel.result,wheel.nextId,'move it up');
 assert.deepEqual(onlyWheel.result.elements[0],wheel.result.elements[0]);

 const second=prepareSketchEdit(car.result,'car1-body','draw a car on the right');
 assert.throws(()=>prepareSketchEdit(second.result,null,'add another wheel'),/Select the car/);
 assert.equal(prepareSketchEdit(second.result,'car2-body','add another wheel').nextId,'car2-wheel-3');
 assert.throws(()=>prepareSketchEdit(scene,'tip','add another wheel'),/Draw a car first/);
 assert.throws(()=>prepareSketchEdit(car.result,'car1-body','draw a car'),/Choose a location/);
});
