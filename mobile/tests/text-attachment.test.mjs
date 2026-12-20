import assert from 'node:assert/strict';
import test from 'node:test';
import {currentSelection} from '../src/textAttachmentCore.ts';
test('a picker result belongs to exactly one route, account, chat revision and draft',()=>{
  const before={scope:true,relay:{},history:[],draft:'unsent'};
  assert.ok(currentSelection(3,3,before,{...before}));
  for(const changed of [{scope:false},{relay:{}},{history:[]},{draft:'updated'}])
    assert.equal(currentSelection(3,3,before,{...before,...changed}),false);
  assert.equal(currentSelection(3,4,before,before),false);
  assert.equal(currentSelection(3,3,{...before,scope:false},before),false);
});
