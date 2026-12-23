import test from 'node:test';
import assert from 'node:assert/strict';
import { favoritePreviews, recentTitles, homeDraft, buddyDestination, launcherDestination } from '../src/homeWorkspaceCore.ts';
import { decodeDock, decodeCard, placementPreference } from '../src/placementPreferences.ts';

test('launcher destinations select screens only; externally supplied commands and data are never imported', () => {
  assert.equal(launcherDestination('arrow://open/chat'), 'chat');
  assert.equal(launcherDestination('arrow://open/skills'), 'skills');
  for (const raw of ['arrow://open/chat?send=1','arrow://open/chat#prompt','arrow://open/%63hat','arrow://open/tap',
    'arrow://user@open/chat','arrow://pair?token=sample','arrow://open/chat/','https://open/chat']) {
    assert.equal(launcherDestination(raw), null);
  }
});
test('Home only prepares an explicitly bounded, nonblank draft preserving internal whitespace', () => {
  assert.equal(homeDraft('   '), null); assert.equal(homeDraft('x'.repeat(4001)), null);
  assert.equal(homeDraft(' हेलो\nदो '), 'हेलो\nदो'); assert.equal(homeDraft('a'.repeat(4000)).length, 4000);
});
test('Home exposes bounded favorite and recent metadata only, never messages/prompt bodies or summaries', () => {
  const rows = Array.from({length:9}, (_,i)=>({id:i+1,title:String(i),savedAt:i%2,favorite:i!==0,prompt:'private',messages:['private'],summary:'private'}));
  assert.deepEqual(favoritePreviews(rows).map(x => x.id), [2,3,4,5,6]);
  assert.deepEqual(recentTitles(rows), [{id:8,title:'7'},{id:6,title:'5'},{id:4,title:'3'}]);
  assert.deepEqual(Object.keys(favoritePreviews(rows)[0]).sort(), ['id','title']); assert.equal(rows[0].id,1);
});
test('floating display layout rejects invalid, unbounded, unknown or content-bearing preferences', () => {
  for (const s of [null,'oops','{}','{"side":"left","height":1.1}','{"side":"top","height":0}','{"side":"right","height":1,"extra":"text"}']) assert.equal(decodeDock(s),null);
  for (const s of ['{"x":0,"y":2}', '{"x":"0","y":0}', '{"x":0,"y":1,"token":"x"}', 'a'.repeat(2000)]) assert.equal(decodeCard(s), null);
  assert.deepEqual(decodeDock('{"side":"left","height":0.3}'),{side:'left',height:0.3});
  assert.deepEqual(decodeCard('{"x":0,"y":1}'),{x:0,y:1});
});
test('restoring launcher position cannot undo a new drag during the initial storage read', async () => {
  let release; const positions=[]; const writes=[];
  const store={get:()=>new Promise(r=>{release=r;}),put: async(k,v)=>{writes.push([k,JSON.parse(v)]);}};
  const layout=placementPreference(store,'dock',decodeDock);
  const restore=layout.restore(v=>positions.push(v));
  await Promise.resolve(); // allow the read to start before the new drop
  const right={side:'right',height:0.1};
  assert.equal(await layout.save(right),true); release('{"side":"left","height":0.5}'); await restore;
  assert.deepEqual(positions,[]); assert.deepEqual(writes,[['dock',right]]);
});
test('layout writes remain ordered and recover after storage failure; malformed values never written', async () => {
  const writes=[]; const store={get: async()=>null, put: async(k,v)=>{writes.push(JSON.parse(v)); if(writes.length===1) throw Error('busy');}};
  const layout=placementPreference(store,'card',decodeCard);
  assert.deepEqual(await Promise.all([layout.save({x:0,y:0}),layout.save({x:1,y:1}),layout.save({x:22,y:1})]),[false,true,false]);
  assert.deepEqual(writes,[{x:0,y:0},{x:1,y:1}]);
});
test('a remount waits for an in-flight dock save before restoring the preference',async()=>{
  let raw=null; let release;
  const store={get:async()=>raw,put:async(_k,v)=>{await new Promise(r=>{release=r;});raw=v;}};
  const layout=placementPreference(store,'dock',decodeDock); const value={side:'right',height:0.3};
  const saved=layout.save(value); let restored;
  const read=layout.restore(x=>{restored=x;}); await Promise.resolve(); release();
  await Promise.all([saved,read]); assert.deepEqual(restored,value);
});

test('Buddy fixed entry points only navigate; extra text, goals, arbitrary routes or autoplay are rejected',()=>{
  for(const [url,route] of [['arrow://buddy/chat','chat'],['arrow://buddy/settings','settings'],['arrow://lesson/solar-system','solar']]){
    assert.equal(buddyDestination(url),route);
    for(const suffix of ['?play=true','?send=1','#text','/'])assert.equal(buddyDestination(url+suffix),null);
  }
  assert.equal(buddyDestination('arrow://buddy/command'),null);
});
