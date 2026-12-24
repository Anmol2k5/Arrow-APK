import test from 'node:test';
import assert from 'node:assert/strict';
import {playbookFor, previewShortcut, readShortcut, shortcutFrom} from '../src/phonePlaybooks.ts';
import {agentLaunch, reviewAgentPlan} from '../src/phoneAgentPlan.ts';
const packageName='com.google.android.youtube';
const app={id:'picked:ad64373c-956a-41e8-8348-c2bfb1fd18fa',packageName,label:'YouTube'};
test('approved package starter stores only shape and requires a freshly supplied query and a review',()=>{
 const previous=previewShortcut(packageName,'search-scroll','electric cars');
 const shape=shortcutFrom(previous);
 const stored='v1:'+shape;
 assert.equal(stored,'v1:search-scroll');
 const steps=previewShortcut(packageName,readShortcut(stored),'BMW');
 assert.deepEqual(steps,[{verb:'type',label:'Search',text:'BMW'},{verb:'forward',label:'',text:''}]);
 const review=reviewAgentPlan(app,steps,100,'assist');
 assert.equal(agentLaunch(review,null,101),null);
 assert.equal(agentLaunch(review,review,101).mode,'assist');
 assert.equal(agentLaunch(review,review,102),null);
});
test('unknown apps, stale formats, private slots and arbitrary steps fail closed',()=>{
 for(const name of ['constructor','com.google.android.youtube.fake','com.bank'])assert.equal(playbookFor(name),null);
 for(const key of ['v0:search','v1:search; old query','v1:send',null])assert.equal(readShortcut(key),null);
 for(const query of ['','OTP','my bank details','example.com','PIN ۱۲۳۴','foo@bar.com','ＰＡＳＳＷＯＲＤ'])assert.equal(previewShortcut(packageName,'search',query),null,query);
 assert.equal(shortcutFrom([{verb:'tap',label:'Buy',text:''}]),null);
 assert.equal(previewShortcut('com.bank','search','cars'),null);
});

import {playbookPackages,navigationDraft} from '../src/phonePlaybooks.ts';
import {draftRoute,learnedState} from '../src/learnedRouteCore.ts';
import {readFileSync} from 'node:fs';
test('each playbook maps to a reviewed draft and the native learning registry',()=>{
 const src=readFileSync(new URL('../modules/arrow-phone-guide/android/src/main/java/dev/arrow/apk/AgentLearnedRoutes.kt',import.meta.url),'utf8');
 assert.ok(playbookPackages.length>=40);
 for(const pkg of playbookPackages){
   assert.ok(src.includes('"'+pkg+'"'),pkg);
   assert.ok(navigationDraft(pkg)?.length,pkg);
   assert.ok(playbookFor(pkg).hint.length>20);
 }
});
test('learned sequences preserve order and need fresh words',()=>{
 const state={enabled:true,routes:['FQB']};
 assert.equal(draftRoute(packageName,state,'FQB',''),null);
 assert.deepEqual(draftRoute(packageName,state,'FQB','moon').map(x=>x.verb),['forward','type','backward']);
 assert.equal(learnedState({enabled:true,routes:['QQ']}),null);
 assert.equal(learnedState({enabled:false,routes:['FB']}),null);
 assert.equal(draftRoute(packageName,state,'FF',''),null);
});

import {browseDraft} from '../src/phonePlaybooks.ts';
test('each mapped app can review its own navigation followed by a fresh scroll',()=>{
 for(const pkg of playbookPackages){
   const draft=browseDraft(pkg);
   assert.deepEqual(draft.slice(0,-1).map(s=>s.label),playbookFor(pkg).route);
   assert.equal(draft.at(-1).verb,'forward');
   assert.ok(reviewAgentPlan({...app,packageName:pkg},draft,100,'guide'),pkg);
 }
 assert.equal(browseDraft('com.unknown'),null);
});
