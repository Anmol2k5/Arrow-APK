// Controlled host timing only. No Android, provider, IPC, ASR or OS gesture.
import assert from 'node:assert/strict';
import {performance} from 'node:perf_hooks';
import {createAssistantCancellation} from '../../mobile/src/assistantCancellation.ts';
import {createAssistantHandoffGate} from '../../mobile/src/assistantHandoffGate.ts';
const samples=[];let denied=0;
for(let i=0;i<5500;i++){
 const gate=createAssistantHandoffGate(),scope=createAssistantCancellation();
 const receipt=gate.capture();let count=0;
 for(let j=0;j<4;j++)scope.attach({},()=>{count++;});
 scope.attach({},gate.invalidate);
 const t=performance.now();scope.stopAll();
 assert.equal(count,4);assert.equal(gate.owns(receipt,true),false);
 if(i>=500){samples.push((performance.now()-t)*1000);denied++;}
}
samples.sort((a,b)=>a-b);
console.log(JSON.stringify({scope:"host JS synchronous dispatch to 5 participants plus stale-receipt check; no native/IPC or actual Android latency",
 samples:samples.length,staleRefusals:denied,p50Us:samples[Math.floor(samples.length*.50)],p95Us:samples[Math.floor(samples.length*.95)],maxUs:samples.at(-1)},null,2));
