import assert from 'node:assert/strict';
import test from 'node:test';
import { createAssistantLocalData, LOCAL_ACTIVITY_RETENTION_MINUTES } from '../src/assistantLocalDataCore.ts';
import { decodeSkills, encodeSkills, changeSkills } from '../src/promptSkillsCore.ts';

test('an existing prompt shelf can add/remove a favorite and keep it across edits', () => {
  const sample = { id: 1, title: 'First', prompt:'Example' };
  const original = decodeSkills(JSON.stringify({ version: 1, nextId: 2, skills:[sample] }));
  assert.deepEqual(original.skills, [sample]);
  const saved = changeSkills(original, {kind:'favorite',id:1,favorite:true});
  assert.deepEqual(decodeSkills(encodeSkills(saved)).skills, [{...sample,favorite:true}]);
  const edited = changeSkills(saved, {kind:'update',id:1,input:{title:'Edited',prompt:'New text'}});
  assert.equal(edited.skills[0].favorite, true);
  const removed = changeSkills(edited, {kind:'favorite',id:1,favorite:false});
  assert.deepEqual(decodeSkills(encodeSkills(removed)).skills, [{ id: 1, title:'Edited', prompt:'New text' }]);
  assert.throws(() => changeSkills(removed, {kind:'favorite',id:21,favorite:true}), /changed/);
});

test('redacted activity deletion is exact and rejects stale indices', async () => {
  let raw = null, minute = 300;
  const repo = createAssistantLocalData({
    async read(){return raw;}, async write(value){raw=value;}, async erase(){raw=null;},
  }, () => minute * 60_000);
  await repo.mutate({kind:'privacy',enabled:false});
  await repo.mutate({kind:'activity',enabled:true});
  await repo.record('chat','opened');
  ++minute;
  await repo.record('workflow','completed');
  const initial = (await repo.load()).activity;
  await assert.rejects(repo.mutate({kind:'delete_activity',index:0,expected:initial[1]}), /changed or expired/);
  assert.deepEqual((await repo.load()).activity, initial);
  const deleted = await repo.mutate({kind:'delete_activity',index:0,expected:initial[0]});
  assert.deepEqual(deleted.activity, [initial[1]]);
  await assert.rejects(repo.mutate({kind:'delete_activity',index:0,expected:initial[0]}), /changed or expired/);
  minute += LOCAL_ACTIVITY_RETENTION_MINUTES;
  await assert.rejects(repo.mutate({kind:'delete_activity',index:0,expected:initial[1]}), /changed or expired/);
  assert.deepEqual((await repo.load()).activity, []);
});
