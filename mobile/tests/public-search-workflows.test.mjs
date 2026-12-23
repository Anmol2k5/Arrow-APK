import {test} from 'node:test';
import assert from 'node:assert/strict';
import {newWorkflow,nextWorkflow,parsePhoneWorkflow,describeWorkflowStep} from '../src/phoneWorkflow.ts';
const plan=step=>parsePhoneWorkflow({version:1,title:'Public search',steps:[step]});
const move=(s,type,data={})=>nextWorkflow(s,{type,revision:s.revision,...data});
for(const [kind,label,packageName,query] of [
 ['maps_search','Google Maps search','com.google.android.apps.maps','India Gate'],
 ['spotify_search','Spotify search','com.spotify.music','अरिजीत सिंह']
]){
  test(kind+' sends only an exact reviewed topic to a single approved package; dispatch is not result evidence',()=>{
    const step={kind,query},start=newWorkflow(plan(step),1);
    const review={token:'ad64373c-956a-41e8-8348-c2bfb1fd18fa',label,packageName,query};
    assert.ok(describeWorkflowStep(step).title.includes(query));
    assert.equal(move(start,'confirm',{now:15}),start);
    const checking=move(start,'prepare');
    for (const key of ['label','packageName','query']) {
      assert.equal(move(checking,'resolved',{now:20,raw:{...review,[key]:'wrong'}}).phase,'retry');
    }
    const shown=move(checking,'resolved',{now:20,raw:review});
    assert.equal(shown.phase,'review');assert.equal(move(shown,'confirm',{now:20+12000}).phase,'retry');
    const away=move(shown,'background');
    assert.equal(nextWorkflow(away,{type:'confirm',revision:shown.revision,now:21}),away);
    const open=move(shown,'confirm',{now:21});
    assert.equal(move(open,'confirm',{now:22}),open);
    const returned=move(open,'dispatched',{accepted:true});
    assert.equal(returned.phase,'return');assert.deepEqual(returned.observed,[]);
    assert.deepEqual(move(returned,'saw').observed,['user_confirmed']);
  });
  test(kind+' rejects private/URI/compound inputs and arbitrary destinations before review',()=>{
    for(const query of ['','  Eiffel Tower','test@example.com','https://test','हिंदी\u202E hi','my password','pin','PIN 1234','India Gate and send message','street\nname','गेट और फिर भेजो']){
      assert.throws(()=>plan({kind,query}),undefined,query);
    }
    assert.throws(()=>plan({kind,query,target:'other'}));
  });
}
