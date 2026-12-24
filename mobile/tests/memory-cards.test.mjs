import assert from 'node:assert/strict';
import test from 'node:test';
import { createAssistantLocalData, searchMemory, memorySlots, formatRedactedActivity } from '../src/assistantLocalDataCore.ts';

function fixture(initial=null) { let value=initial;const store={read:async()=>value,write:async v=>{value=v;},erase:async()=>{value=null;}};
  return {repo:createAssistantLocalData(store),reload:()=>createAssistantLocalData(store).load(),raw:()=>value}; }
const card=(slot,value,expected=null)=>({kind:'memory_card',slot,value,expected});
async function allow(r){await r.mutate({kind:'privacy',enabled:false});await r.mutate({kind:'memory',enabled:true});}

test('original V1 opt-ins and preferences survive a first V2 write; no read-time migration write', async()=>{
  const old={version:1,privacyMode:false,memoryEnabled:true,activityEnabled:false,preferences:{language:'hindi',responseStyle:'brief'},activity:[]};
  const f=fixture(JSON.stringify(old));
  assert.deepEqual((await f.reload()).preferences,old.preferences);assert.equal(JSON.parse(f.raw()).version,1);
  await f.repo.mutate(card('preferred_app','Clock'));
  assert.equal(JSON.parse(f.raw()).version,2);
  const next=await f.reload();assert.deepEqual(next.preferences,old.preferences);
  assert.deepEqual(searchMemory(next,'application clock'),[{slot:'preferred_app',value:'Clock'}]);
});
test('memory CRUD, no silent overwrite/delete, local-only lookup and zero journal leakage',async()=>{
  const {repo,reload}=fixture();await allow(repo);await repo.mutate({kind:'activity',enabled:true});
  await repo.record('workflow','completed');
  await repo.mutate(card('name','Anmol'));await repo.mutate(card('fact_1','Learning animation'));
  assert.equal(searchMemory(await reload(),'animation').length,1);
  assert.equal(searchMemory(await reload(),'finance').length,0);
  assert.doesNotMatch(formatRedactedActivity(await reload()),/Anmol|animation/i);
  await assert.rejects(repo.mutate(card('fact_1','Learning C++','Stale text')),/changed/);
  await repo.mutate(card('fact_1','Learning C++','Learning animation'));
  await assert.rejects(repo.mutate(card('fact_1',null,'Learning animation')),/changed/);
  await repo.mutate(card('fact_1',null,'Learning C++'));
  assert.deepEqual(searchMemory(await reload(),''),[{slot:'name',value:'Anmol'}]);
});
test('cards cannot outlive opt-out, even with queued operations',async()=>{
  const {repo,raw}=fixture();await assert.rejects(repo.mutate(card('name','X')));await allow(repo);
  await repo.mutate(card('fact_1','example note'));
  await repo.mutate({kind:'memory',enabled:false});assert.doesNotMatch(raw(),/example note/);
  await repo.mutate({kind:'memory',enabled:true});const wipe=repo.mutate({kind:'privacy',enabled:true});
  const late=repo.mutate(card('name','X')); await wipe;await assert.rejects(late);
  assert.equal(searchMemory(await repo.load(),'').length,0);
});
test('stored cards strictly bounded, deny unrecognized properties, control sequences and recognizable keys',async()=>{
  const {repo,raw}=fixture();await allow(repo);
  for(const invalid of [card('unknown','X'),card('__proto__','X'),card('name','A\u202eB'),card('name','PIN: 1234'),
    card('summary','x'.repeat(161)),card('name','Bearer abcdefghijklmnop'),card('name','\nlabel')])
    await assert.rejects(repo.mutate(invalid));
  for(const s of memorySlots) await repo.mutate(card(s,'न'.repeat(160)));
  const obj=JSON.parse(raw());obj.memoryCards.bonus='injected';
  await assert.rejects(fixture(JSON.stringify(obj)).reload(),/could not be read/);
  delete obj.memoryCards.bonus;obj.memoryEnabled=false;
  await assert.rejects(fixture(JSON.stringify(obj)).reload(),/could not be read/);
});
test('reviewed personal preference and routine notes survive reload and can be forgotten',async()=>{
  const {repo,reload,raw}=fixture();
  await allow(repo);
  await repo.mutate(card('preferred_language','Hinglish'));
  await repo.mutate(card('preferred_voice','Soft'));
  await repo.mutate(card('learning_level','Beginner'));
  await repo.mutate(card('approved_routine','Review notes on Friday'));
  await repo.mutate(card('saved_shortcut','Open my drawing project'));
  assert.deepEqual(searchMemory(await reload(),'learning beginner'),[{slot:'learning_level',value:'Beginner'}]);
  await repo.mutate(card('approved_routine',null,'Review notes on Friday'));
  assert.doesNotMatch(raw(),/Friday/);
  assert.deepEqual(searchMemory(await reload(),'routine'),[]);
});
