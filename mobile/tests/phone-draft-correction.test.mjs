import test from 'node:test';
import assert from 'node:assert/strict';
import {proposePhoneCorrection,applyPhoneCorrection,revokePhoneCorrection} from '../src/phoneDraftCorrection.ts';
import {localAgentGoal} from '../src/phoneAgentLocalGoal.ts';
const steps=x=>{const p=localAgentGoal(x);assert.equal(p.kind,'draft');return p.steps;};
const draft=steps('Search for Jazz then scroll down');
const key='picked:example';
function preview(source,phrase){const p=proposePhoneCorrection(key,source,phrase,10);assert.equal(p.kind,'preview',phrase);return p.change;}
test('correct just the search goal across a multi-step draft in English/Hindi/Hinglish, preserve original query case',()=>{
 for (const phrase of ['Actually search for Electric Cars instead','nahi Electric Cars search karo','नहीं Electric Cars खोजो']){
   const p=preview(draft,phrase);
   assert.equal(p.removed,1);assert.equal(p.index,0);assert.equal(p.added,1);
   assert.deepEqual(applyPhoneCorrection(p,key,draft,12),steps('Search for Electric Cars then scroll down'));
   assert.equal(applyPhoneCorrection(p,key,draft,13),null);
 }
 assert.equal(draft[0].text,'Jazz');
});
test('replace, insert or remove exactly the referenced steps in a complete preview',()=>{
 const expected=steps('Search for Jazz then scroll up');
 for (const s of ['replace the second step with scroll up','step 2 ko badalkar upar scroll karo','कदम २ को बदलकर ऊपर स्क्रॉल करो'])
  assert.deepEqual(preview(draft,s).steps,expected);
 assert.deepEqual(preview(draft,'after step 1, add tap “Library”').steps,steps('Search for Jazz then tap “Library” then scroll down'));
 assert.deepEqual(preview(draft,'before step last add tap “Videos” then scroll up').steps,steps('Search for Jazz then tap “Videos” then scroll up then scroll down'));
 assert.deepEqual(preview(draft,'skip step 1').steps,steps('scroll down'));
 assert.deepEqual(preview(draft,'remove last step').steps,steps('Search for Jazz'));
 assert.deepEqual(preview(draft,'कदम आखिरी हटाओ').steps,steps('Search for Jazz'));
});
test('clarify rather than salvage a partial, duplicate, unsafe, ambiguous or out-of-budget correction',()=>{
 for(const phrase of ['replace step 2 with tap “Send”','actually search for OTP 9922','after step 2 add scroll down',
  'remove step 3','after step 3 add scroll up','remove step 0','change it','replace step 1 with search for Jazz',
  'after step 1 add scroll up then pay','replace step 2 with scroll up\u202E','replace step 1 with search for “OTP”',
  'after step 1 add tap “A” then tap “B” then tap “C” then tap “D” then tap “E”'])
   assert.equal(proposePhoneCorrection(key,draft,phrase,0).kind,'clarify',phrase);
 assert.equal(proposePhoneCorrection(key,steps('Search for jazz then search for Sky'),'actually search for fog',0).kind,'clarify');
 assert.equal(proposePhoneCorrection(key,steps('scroll down'),'remove last step',0).kind,'clarify');
});
test('correction never becomes an authority; reject forged, wrong-app, replaced draft, clock rollback and expired previews',()=>{
 const phrase='actually scroll up';
 const change=()=>preview(draft,phrase);
 assert.equal(applyPhoneCorrection({...change()},key,draft,20),null);
 assert.equal(applyPhoneCorrection(change(),'another',draft,20),null);
 assert.equal(applyPhoneCorrection(change(),key,[...draft],20),null);
 for(const t of [9,30010,NaN,Infinity])assert.equal(applyPhoneCorrection(change(),key,draft,t),null);
 const cancelled=change();revokePhoneCorrection(cancelled);assert.equal(applyPhoneCorrection(cancelled,key,draft,20),null);
 const mutable=draft.map(s=>({...s})), pending=preview(mutable,phrase);mutable[0].text='other';
 assert.equal(applyPhoneCorrection(pending,key,mutable,20),null);
});
