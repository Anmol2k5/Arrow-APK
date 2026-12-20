import assert from 'node:assert/strict';
import test from 'node:test';
import {
  cleanSkill, decodeSkills, eraseSkills, loadSkills, MAX_SKILLS, saveSkillChange, skillTemplates,
} from '../src/promptSkillsCore.ts';

function memory(initial = null) {
  let raw = initial;
  let writes = 0;
  let deletes = 0;
  return {
    get writes() { return writes; }, get deletes() { return deletes; },
    async getItem() { return raw; },
    async setItem(next) { writes++; raw = next; },
    async deleteItem() { deletes++; raw = null; },
  };
}
const sample = (title = 'Study') => ({ title, prompt: 'यह क्या है? 🧪' });

test('built-in templates are not saved until an explicit create', async () => {
  const store = memory();
  assert.deepEqual((await loadSkills(store)).skills, []);
  assert.equal(store.writes, 0);
  assert.equal(skillTemplates.length, 3);
  for (const template of skillTemplates) assert.match(template.prompt, /\[[^\]]+\]/);
  const saved = await saveSkillChange(store, { kind: 'create', input: skillTemplates[0] });
  assert.equal(store.writes, 1);
  assert.equal(saved.skills[0].title, 'Study coach');
});

test('create, edit, reload, delete one, and erase all with no implicit writes', async () => {
  const store = memory();
  const input = sample(' पहले ');
  let value = await saveSkillChange(store, { kind: 'create', input });
  assert.equal(value.skills[0].id, 1);
  assert.equal(value.skills[0].title, 'पहले');
  value = await saveSkillChange(store, { kind: 'create', input: sample('Second') });
  assert.equal(value.skills[1].id, 2);
  value = await saveSkillChange(store, { kind: 'update', id: 1, input: sample('Edited') });
  assert.deepEqual(await loadSkills(store), value);
  assert.equal(value.skills[0].title, 'Edited');
  value = await saveSkillChange(store, { kind: 'delete', id: 1 });
  assert.deepEqual(value.skills.map((item) => item.id), [2]);
  assert.equal(store.writes, 4);
  assert.deepEqual((await eraseSkills(store)).skills, []);
  assert.equal(store.deletes, 1);
  assert.deepEqual((await loadSkills(store)).skills, []);
});

test('reject invalid fields, recognizable credentials, and oversized data without writing', async () => {
  const store = memory();
  for (const input of [
    { title: '', prompt: 'x' }, { title: 'foo\nbar', prompt: 'x' },
    { title: 'x'.repeat(61), prompt: 'x' }, { title: 'x', prompt: 'a'.repeat(1201) },
    { title: 'x', prompt: 'bad\u0000 data' },
    { title: 'secret', prompt: 'Authorization: Bearer ~!' + '\u0001' },
    { title: 'key', prompt: 'sk-proj-' + 'a'.repeat(26) },
    { title: 'key', prompt: '-----BEGIN RSA PRIVATE KEY-----' },
  ]) await assert.rejects(saveSkillChange(store, { kind: 'create', input }), /title|prompt|credential/);
  assert.equal(store.writes, 0);
  const hindi = { title: 'जांच', prompt: 'न'.repeat(1200) };
  assert.equal(cleanSkill(hindi).prompt.length, 1200);
  for (let i = 0; i < 3; i++) await saveSkillChange(store, { kind: 'create', input: hindi });
  await assert.rejects(saveSkillChange(store, { kind: 'create', input: hindi }), /full/);
  assert.equal(store.writes, 3);
});

test('maximum shelf size and stale IDs cannot mutate storage', async () => {
  const store = memory();
  for (let i = 0; i < MAX_SKILLS; i++) await saveSkillChange(store, { kind: 'create', input: sample('Prompt ' + i) });
  await assert.rejects(saveSkillChange(store, { kind: 'create', input: sample() }), /full/);
  await assert.rejects(saveSkillChange(store, { kind: 'update', id: 100, input: sample() }), /changed/);
  await assert.rejects(saveSkillChange(store, { kind: 'delete', id: 100 }), /changed/);
  assert.equal(store.writes, MAX_SKILLS);
});

test('corrupt or version-incompatible storage fails closed and Delete all can reset it', async () => {
  const skill = { id: 1, ...sample() };
  for (const raw of ['junk', '{"version":2}', JSON.stringify({ version: 1, nextId: 2, skills: [skill, skill] }),
    JSON.stringify({ version: 1, nextId: 2, skills: [{ ...skill, relayToken: 'x' }] })]) {
    const store = memory(raw);
    await assert.rejects(loadSkills(store), /couldn’t be read/);
    await assert.rejects(saveSkillChange(store, { kind: 'create', input: sample() }), /couldn’t be read/);
    assert.equal(store.writes, 0);
    assert.deepEqual((await eraseSkills(store)).skills, []);
  }
  assert.throws(() => decodeSkills('x'.repeat(14_001)), /couldn’t be read/);
});

test('native read and write errors are recoverable without disclosing raw error text', async () => {
  const deviceError = new Error('private credential appeared in device error');
  const failing = {
    async getItem() { throw deviceError; },
    async setItem() { throw deviceError; },
    async deleteItem() { throw deviceError; },
  };
  await assert.rejects(loadSkills(failing), /Couldn’t open saved prompts/);
  await assert.rejects(eraseSkills(failing), /couldn’t be deleted/);
  await assert.rejects(saveSkillChange({ ...failing, async getItem() { return null; } },
    { kind: 'create', input: sample() }), /couldn’t be saved/);
});
