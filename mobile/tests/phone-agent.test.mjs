import test from 'node:test';
import assert from 'node:assert/strict';
import {agentStep,reviewAgentPlan,agentLaunch} from '../src/phoneAgentPlan.ts';
const app={id:'picked:ad64373c-956a-41e8-8348-c2bfb1fd18fa',packageName:'dev.arrow.catalog',label:'Library'};
const tap={verb:'tap',label:'Browse books',text:''};
const type={verb:'type',label:'Search',text:'Moon'};
const scroll={verb:'forward',label:'',text:''};
test('agent launch requires the reviewed picker handle, same plan and fresh approval',()=>{
 const r=reviewAgentPlan(app,[tap,type,scroll],1);
 assert.deepEqual(JSON.parse(agentLaunch(r,r,2).stepsJson),[tap,type,scroll]);
 assert.equal(agentLaunch(r,{...r},3),null);
 assert.equal(agentLaunch(r,r,30001),null);
 assert.equal(agentLaunch(r,r,0),null);
 assert.equal(reviewAgentPlan({...app,id:app.packageName},[],1),null);
 assert.equal(reviewAgentPlan(app,Array(7).fill(scroll),1),null);
 assert.equal(reviewAgentPlan(app,[],1).steps.length,0);
});
test('agent drafts reject credentials, extra actions and arbitrary typing',()=>{
 for(const row of [{...tap,action:'send'},{...tap,label:'a\nb'},{...type,label:'Message'},{...type,text:'123456'},{...type,text:'password'},{...scroll,text:'abc'}])assert.equal(agentStep(row),null);
});

test('guide vs assist is bound to the launch review; unrecognized mode cannot be launched',()=>{
  for (const mode of ['guide','assist','automatic']) {
    const reviewed=reviewAgentPlan(app,[tap],1,mode);
    assert.equal(agentLaunch(reviewed,reviewed,2).mode,mode);
    assert.equal(agentLaunch(reviewed,{...reviewed,mode:mode==='guide'?'assist':'guide'},2),null);
  }
  assert.equal(reviewAgentPlan(app,[],0,'automatic'),null);
  assert.equal(reviewAgentPlan(app,[],0,'auto'),null);
  assert.equal(reviewAgentPlan(app,[],0,null),null);
});

test('only an issued, fresh review can launch and the same approval cannot replay',()=>{
 const review=reviewAgentPlan(app,[tap],100);
 const copied={...review};
 assert.equal(agentLaunch(copied,copied,101),null);
 assert.equal(agentLaunch(review,null,101),null);
 assert.ok(agentLaunch(review,review,102));
 assert.equal(agentLaunch(review,review,103),null);
 const second=reviewAgentPlan(app,[tap],104);
 assert.ok(agentLaunch(second,second,105));
});
