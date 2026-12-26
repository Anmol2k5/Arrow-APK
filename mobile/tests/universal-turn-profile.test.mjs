import test from 'node:test';import assert from 'node:assert/strict';
import {revolveSketchProfile} from '../src/sketchRelief.ts';import {localizedLessonCaption} from '../src/universalLessons.ts';
import {solidMeasure} from '../src/universalSolidLesson.ts';
const page=(points,extra={})=>({version:1,title:'Private drawing',elements:[{id:'userMark07',kind:'stroke',color:'rose',points,startMs:0,durationMs:100,...extra}]});
const turn=points=>revolveSketchProfile(page(points),96,'userMark07');
test('drawn silhouette revolves from real board-centred radii, exact profile height/depth, independent of direction/side',()=>{
 const pts=[[.55,.8],[.75,.6],[.62,.4],[.65,.2]],s=turn(pts),n=s.nodes[0];assert.equal(n.shape,'lathe');assert.equal(n.profile.length,4);
 assert.deepEqual(n.scale.map(x=>+x.toFixed(4)),[5,3.375,5]);assert.equal(n.position[0],0);assert.equal(n.position[1],0);
 const expected=[[.5,-1.6875],[2.5,-.5625],[1.2,.5625],[1.5,1.6875]];n.profile.forEach(([r,h],i)=>{assert(Math.abs(r*n.scale[0]-expected[i][0])<1e-9);assert(Math.abs(h*n.scale[1]-expected[i][1])<1e-9);});
 assert.deepEqual(turn(pts.toReversed()),s);const reflected=turn(pts.map(([x,y])=>[1-x,y]));assert.equal(reflected.nodes[0].shape,'lathe');
 assert(Math.abs(solidMeasure(n).volume-solidMeasure(reflected.nodes[0]).volume)<1e-9);
 assert(!JSON.stringify(s).includes('userMark07'));assert.match(localizedLessonCaption(s,0,'hi'),/घूर्णन/);
});
test('axis crossings, internal touches, doubled-back height, horizontal and stale marks cannot create invented geometry',()=>{
 for(const pts of [[[.45,.8],[.8,.2]],[[.8,.8],[.5,.5],[.7,.2]],[[.7,.8],[.69,.4],[.8,.6],[.7,.2]],[[.5,.8],[.5,.2]],[[.6,.5],[.8,.5]]])assert.throws(()=>turn(pts));
 const rect={version:1,title:'Box',elements:[{id:'q',kind:'rect',color:'blue',x:.1,y:.1,w:.6,h:.6,startMs:0,durationMs:100}]};
 assert.throws(()=>revolveSketchProfile(rect,96,'q'),/open pen/);assert.throws(()=>revolveSketchProfile(page([[.6,.1],[.6,.8]]),256,'stale'),/Select/);
 const tip=turn([[.5,.8],[.7,.4],[.5,.2]]);assert.deepEqual(tip.nodes[0].profile.map(p=>p[0]),[0,.5,0]);
});
