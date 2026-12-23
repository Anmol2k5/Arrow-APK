import {test} from 'node:test';
import assert from 'node:assert/strict';
import {parseSequence,sequencePrompt} from '../src/appSequence.ts';
const goal='Search YouTube for jazz then search Spotify for jazz';
const youtube={app:'YOUTUBE',query:'jazz'}, spotify={app:'SPOTIFY',query:'jazz'};
const parse=(...steps)=>parseSequence(goal,JSON.stringify(steps));
test('AI plan reaches review only with named apps and verbatim public queries',()=>{
 assert.deepEqual(parse(youtube,spotify),[youtube,spotify]);
 assert.equal(parse(youtube,{...spotify,query:'metal'}),null);
 assert.equal(parse(youtube,{app:'MAPS',query:''}),null);
 assert.equal(parse(youtube,{...spotify,uri:'https://example.org'}),null);
 assert.equal(parse(youtube,youtube),null);
 assert.equal(parse(youtube),null);
 assert.equal(parse({...spotify,query:''},youtube),null);
 assert.equal(parseSequence(goal,'malformed'),null);
 assert.equal(parseSequence(goal+' then open Maps',JSON.stringify([youtube,spotify])),null);
});
test('AI planner rejects sensitive goal text before calling the relay',()=>{
 for(const goal of ['my OTP','my पासवर्ड','bob@example.com','verify 123456','a\u202eb'])assert.throws(()=>sequencePrompt(goal));
});
