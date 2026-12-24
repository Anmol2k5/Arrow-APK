import test from 'node:test';
import assert from 'node:assert/strict';
import {advance3D,initial3D,modelFrame,orbit,speak3D} from '../src/scene3d.ts';
test('3D camera limits, reset, English and Hindi local commands',()=>{
 const piston=initial3D();
 const cube=speak3D(piston,'Show a cube.');
 assert.equal(cube.model,'cube');
 assert.equal(speak3D(piston,'पानी का अणु दिखाओ').model,'water');
 assert.equal(speak3D(cube,'बड़ा करो').zoom,1.25);
 assert.equal(speak3D(cube,'zoom in and open settings'),null);
 assert.equal(orbit(cube,0,0,500).zoom,2.3);
 assert.equal(orbit(cube,0,-90,.01).pitch,-1.5);
 assert.equal(orbit(cube,NaN,0),cube);
 assert.deepEqual(speak3D(orbit(cube,2,1),'reset view'),cube);
});
test('3D motion pauses, piston drives crank and other models orbit',()=>{
 for(const model of ['piston','water','cube']){
  const s=initial3D(model);
  const next=advance3D(speak3D(s,'play'),.1);
  assert.notEqual(modelFrame(next),modelFrame(s));
  assert.equal(next.yaw===s.yaw,model==='piston');
  const paused=speak3D(next,'रुको');
  assert.equal(advance3D(paused,1),paused);
 }
});
