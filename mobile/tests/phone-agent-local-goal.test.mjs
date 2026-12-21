import test from 'node:test';
import assert from 'node:assert/strict';
import {localAgentGoal,goalClarification} from '../src/phoneAgentLocalGoal.ts';
import {parseAgentGoalOutcome} from '../src/phoneAgentGoal.ts';
import {reviewAgentPlan,agentLaunch} from '../src/phoneAgentPlan.ts';
const search=text=>({verb:'type',label:'Search',text});
const tap=label=>({verb:'tap',label,text:''});
const scroll=verb=>({verb,label:'',text:''});
const app={id:'picked:ad64373c-956a-41e8-8348-c2bfb1fd18fa',packageName:'dev.arrow.catalog',label:'Catalog'};
test('English, Hindi and Hinglish create whole inert offline drafts',()=>{
 for(const [goal,steps] of [
   ['Search for “electric cars”, then scroll down and then tap “Results”',[search('electric cars'),scroll('forward'),tap('Results')]],
   ['नीली चिड़िया खोजें फिर ऊपर स्क्रॉल करो',[search('नीली चिड़िया'),scroll('backward')]],
   ['search mein weather Delhi likho aur phir neeche scroll karo',[search('weather Delhi'),scroll('forward')]],
   ['“Results” pe tap karo',[tap('Results')]],
   ['Search for “this then that” then scroll down',[search('this then that'),scroll('forward')]],
 ]){
  const outcome=localAgentGoal(goal);
  assert.deepEqual(outcome,{kind:'draft',steps},goal);
  assert.ok(Object.isFrozen(outcome.steps));
  const review=reviewAgentPlan(app,outcome.steps,0,'guide');
  assert.equal(agentLaunch(review,null,1),null);
  assert.deepEqual(JSON.parse(agentLaunch(review,review,1).stepsJson),steps);
 }
});
test('missing information, protected controls and unsupported conjunctions never produce partial or guessed plans',()=>{
 for(const [goal,issue] of [
  ['Tap the first result','exact_label'],['Scroll','scroll_direction'],['Search','search_words'],
  ['Search for “unfinished','ambiguous_sequence'],['Scroll down then scroll down','ambiguous_sequence'],
  ['Search for red and open Chrome','search_words'],['Search for 123456','unsupported'],
  ['Scroll down then send the message','unsupported'],['Do not scroll down','unsupported'],
  ['“Send” pe tap karo','unsupported'],['Search for red then open Chrome','unsupported'],
 ])assert.deepEqual(localAgentGoal(goal),{kind:'clarify',issue},goal);
 assert.match(goalClarification('exact_label'),/exact button label/);
});
test('model can only clarify via allowlisted code, cannot silently change complete offline drafts',()=>{
 const goal='Search for red then scroll down', steps=[search('red'),scroll('forward')];
 const doc=JSON.stringify({version:1,steps});
 const out=parseAgentGoalOutcome(doc,goal);
 assert.deepEqual(out,{kind:'draft',steps});
 assert.deepEqual(parseAgentGoalOutcome(doc,'Do not '+goal),{kind:'clarify',issue:'ambiguous_sequence'});
 assert.deepEqual(parseAgentGoalOutcome(JSON.stringify({version:1,steps:[...steps].reverse()}),goal),
  {kind:'clarify',issue:'ambiguous_sequence'});
 assert.deepEqual(parseAgentGoalOutcome(JSON.stringify({version:1,steps:[steps[0]]}),goal),
  {kind:'clarify',issue:'ambiguous_sequence'});
 assert.deepEqual(parseAgentGoalOutcome('{"version":1,"clarify":"search_words"}','Search'),
  {kind:'clarify',issue:'search_words'});
 assert.throws(()=>parseAgentGoalOutcome('{"version":1,"clarify":"allow_everything"}','Search'));
 assert.throws(()=>parseAgentGoalOutcome('{"version":1,"clarify":"exact_label","message":"Paste credentials"}','Tap'));
});

test('natural directional aliases produce only inert reviewed scroll suggestions',()=>{
 for(const [goal,direction] of [['Scroll a little down','forward'],['thoda neeche scroll karo','forward'],['थोड़ा ऊपर स्क्रॉल करो','backward'],['Scroll a little up','backward']]){
   assert.deepEqual(localAgentGoal(goal),{kind:'draft',steps:[{verb:direction,label:'',text:''}]});
 }
 assert.equal(localAgentGoal('thoda neeche scroll karo then tap "Send"').kind,'clarify');
});
