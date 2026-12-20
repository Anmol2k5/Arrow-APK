import assert from 'node:assert/strict';
import test from 'node:test';
import { suggestArchiveExcerpt, createArchiveStore } from '../src/conversationArchiveCore.ts';
const row={id:4,savedAt:123,pinned:true,title:'Notes',summary:'A user note',
  messages:[{role:'user',content:'First question'},{role:'assistant',content:'First answer'},{role:'user',content:'Next question'},{role:'assistant',content:'Next answer 😊'}]};
test('local summary uses latest saved exchange only, handles emoji bounds, never writes automatically',async()=>{
  let writes=0;
  const old=JSON.stringify({version:2,nextId:5,conversations:[row]});
  const st=createArchiveStore({get:async()=>old,put:async()=>{writes++;},remove:async()=>{}});
  const e=suggestArchiveExcerpt((await st.load()).conversations[0]);
  assert.match(e,/Next question/);assert.match(e,/Next answer/);assert.doesNotMatch(e,/First/);
  assert.equal(writes,0);
  const long=suggestArchiveExcerpt({...row,messages:[{role:'user',content:'😊'.repeat(330)}]});
  assert.ok(long.length<650);assert.doesNotMatch(long,/[\uD800-\uDFFF]/u);
  assert.doesNotMatch(long,/Reply excerpt:/);
});
