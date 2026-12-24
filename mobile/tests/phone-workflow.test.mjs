import test from 'node:test';
import assert from 'node:assert/strict';
import https from 'node:https';
import tls from 'node:tls';
import {mkdtemp,readFile,rm} from 'node:fs/promises';
import {join} from 'node:path';
import {tmpdir} from 'node:os';
import {execFileSync} from 'node:child_process';
import {streamAssistantChat} from '../src/assistantTransport.ts';
import {parsePhoneWorkflow,newWorkflow,nextWorkflow,prepareWorkflowRequest,requestPhoneWorkflow} from '../src/phoneWorkflow.ts';

const fixture={version:1,title:'Prepare a photo and solve a question',steps:[
  {kind:'calculate',expression:'125 × 8'},{kind:'open_app',target:'camera'},
  {kind:'read_note',text:'Frame the subject yourself; Arrow has not captured anything.'},{kind:'open_app',target:'settings'},
]};
const token='abcfed0123456789_99630abc120foo0Xw';
const ticket={token:'ad64373c-956a-41e8-8348-c2bfb1fd18fa',label:'Camera',packageName:'org.foo.camera'};
const base=()=>newWorkflow(parsePhoneWorkflow(fixture),20);
const go=(s,type,more={})=>nextWorkflow(s,{type,revision:s.revision,...more});

test('strict registry accepts structured local computation, inert note and known app only, not arbitrary tooling',()=>{
  assert.ok(Object.isFrozen(base().workflow.steps));
  for(const step of [
    {kind:'shell',cmd:'am start'},{kind:'open_app',target:'https://example.com'},{kind:'open_app',target:'com.android.camera'},
    {kind:'open_app',target:'__proto__'},{kind:'open_app',target:'settings',action:'toggle wifi'},
    {kind:'open_app',target:'youtube',query:'search without review'},
    {kind:'open_chosen_app',target:'settings'},{kind:'open_chosen_app',label:'Fake camera'},{kind:'open_chosen_app',id:'picked:malicious'},{kind:'calculate',expression:'7/0'},{kind:'calculate',expression:'1+2+3'},
    {kind:'read_note',text:'hello',onPress:'open app'},{kind:'read_note',text:'a\u202Eb'},{kind:'send_message',text:'hi'},
  ]) assert.throws(()=>parsePhoneWorkflow({...fixture,steps:[step]}),/not return/);
  for(const value of [null, {...fixture,steps:[]},{...fixture,steps:Array(7).fill(fixture.steps[0])},{...fixture,reviewed:true}]) {
    assert.throws(()=>parsePhoneWorkflow(value),/not return/);
  }
});

test('each action earns independent review and user-confirmed result; returning never advances on its own',()=>{
  let s=base();
  assert.equal(go(s,'confirm',{now:100}),s);
  s=go(s,'local');assert.equal(s.result,'1000');assert.equal(s.phase,'local_result');
  s=go(s,'continue'); assert.equal(s.index,1);
  s=go(s,'prepare');assert.equal(go(s,'confirm',{now:100}),s);
  s=go(s,'resolved',{raw:ticket,now:100});assert.equal(s.phase,'review');
  const review=s;
  s=go(s,'confirm',{now:110});assert.equal(s.phase,'dispatching');assert.equal(s.preview,undefined);
  assert.equal(nextWorkflow(s,{type:'confirm',revision:review.revision,now:111}),s);
  assert.equal(go(s,'saw'),s);
  s=go(s,'dispatched',{accepted:true});assert.equal(s.phase,'return');
  assert.equal(go(s,'blur'),s);assert.equal(go(s,'prepare'),s);assert.equal(go(s,'confirm',{now:120}),s);
  s=go(s,'saw');assert.deepEqual(s.observed,['local','user_confirmed']);
  s=go(s,'local');assert.equal(s.index,3);assert.equal(go(s,'confirm',{now:130}),s);
});

test('OS failure, stale focus and wrong Android resolution never turn into completion',()=>{
  let s=go(go(base(),'local'),'continue');s=go(s,'prepare');
  const blurred=go(s,'blur');
  assert.equal(nextWorkflow(blurred,{type:'resolved',revision:s.revision,raw:ticket,now:40}),blurred);
  assert.equal(go(s,'resolved',{raw:{...ticket,label:'Settings'},now:40}).phase,'retry');
  s=go(s,'resolved',{raw:ticket,now:40});
  assert.equal(go(s,'confirm',{now:40+12_000}).phase,'retry');
  assert.equal(go(s,'confirm',{now:39}).phase,'retry');
  const opening=go(s,'confirm',{now:42});
  assert.equal(go(opening,'dispatched',{accepted:false}).phase,'retry');
  assert.equal(go(opening,'saw'),opening);
});

test('planner request token stays in authorization, rejects credentials and does not try other providers',async()=>{
  for (const goal of [token,'show sk-AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA','first\nsecond','abc\u202E']) {
    assert.throws(()=>prepareWorkflowRequest({goal,endpoint:'https://relay.example',token,provider:'gemini'}));
  }
  const review=prepareWorkflowRequest({goal:'Open the camera',endpoint:'https://relay.example',token,provider:'gemini'});
  assert.ok(!review.prompt.includes(token));let count=0;const a=new AbortController();
  await assert.rejects(requestPhoneWorkflow(review,a.signal,async options=>{count++;assert.equal(options.provider,'gemini');
    assert.deepEqual(options.messages,[{role:'user',content:review.prompt}]);a.abort();return JSON.stringify(fixture);
  }),/stopped/);
  assert.equal(count,1);
});

test('dynamic plan traverses real localhost HTTPS /v1/chat stream of the explicitly selected provider',async()=>{
  const dir=await mkdtemp(join(tmpdir(),'arrow-workflow-tls-'));let server,oldCas;
  try {
    const cert=join(dir,'cert.pem'),key=join(dir,'key.pem');
    execFileSync('openssl',['req','-x509','-newkey','rsa:2048','-days','1','-nodes','-keyout',key,'-out',cert,'-subj','/CN=localhost',
      '-addext','subjectAltName=IP:127.0.0.1'],{stdio:'ignore'});
    const ca=await readFile(cert,'utf8');oldCas=tls.getCACertificates('default');tls.setDefaultCACertificates([...oldCas,ca]);
    const seen=[];
    server=https.createServer({cert:ca,key:await readFile(key)},async(req,res)=>{
      let raw='';for await(const b of req)raw+=b;const body=JSON.parse(raw);
      seen.push({path:req.url,authorization:req.headers.authorization,body});
      const dynamic = body.messages[0].content.includes('"Open Camera"')?
        {version:1,title:'Open Camera',steps:[{kind:'open_app',target:'camera'}]} : fixture;
      const m=JSON.stringify(dynamic);
      res.writeHead(200,{'Content-Type':'application/x-ndjson; charset=utf-8'});
      res.write(JSON.stringify({type:'delta',text:m.slice(0,30)})+'\n');
      res.end(JSON.stringify({type:'delta',text:m.slice(30)})+'\n'+JSON.stringify({type:'done'})+'\n');
    });
    await new Promise((resolve,reject)=>{server.once('error',reject);server.listen(0,'127.0.0.1',resolve);});
    const endpoint='https://127.0.0.1:'+server.address().port, provider='anthropic', signal=new AbortController().signal;
    const transport=o=>streamAssistantChat({...o,fetchImpl:fetch});
    const photo=prepareWorkflowRequest({goal:'Open Camera',endpoint,token,provider});
    const combined=prepareWorkflowRequest({goal:'Calculate 125 × 8, open Camera, pause for a checklist, then open settings',endpoint,token,provider});
    assert.equal((await requestPhoneWorkflow(photo,signal,transport)).steps.length,1);
    assert.deepEqual((await requestPhoneWorkflow(combined,signal,transport)).steps,fixture.steps);
    for(const [i,r] of [photo,combined].entries()){
      assert.equal(seen[i].path,'/v1/chat');assert.equal(seen[i].authorization,'Bearer '+token);
      assert.deepEqual(seen[i].body,{provider,messages:[{role:'user',content:r.prompt}]});
    }
  } finally {
    if(server?.listening){server.closeAllConnections();await new Promise(resolve=>server.close(resolve));}
    if(oldCas)tls.setDefaultCACertificates(oldCas);
    await rm(dir,{recursive:true,force:true});
  }
});

test('symbolic open chosen app waits through the native chooser blur; picker result and exact receiver are separate from approval',()=>{
  const flow=parsePhoneWorkflow({version:1,title:'Open user-chosen app',steps:[{kind:'open_chosen_app'}]});
  const select={id:'picked:ad64373c-956a-41e8-8348-c2bfb1fd18fa',label:'Example app',packageName:'dev.example.launcher'};
  const bound={...ticket,label:select.label,packageName:select.packageName};
  const start=newWorkflow(flow,35);assert.equal(go(start,'prepare'),start);
  const picking=go(start,'pick');assert.equal(picking.phase,'picking');assert.equal(go(picking,'blur'),picking);
  assert.equal(go(picking,'confirm',{now:100}),picking);
  const gone=go(picking,'background');
  assert.equal(gone.phase,'ready');
  assert.equal(nextWorkflow(gone,{type:'chosen',revision:picking.revision,raw:select}),gone);
  assert.equal(go(picking,'chosen',{raw:null}).phase,'ready');
  const chosen=go(picking,'chosen',{raw:select});assert.equal(chosen.phase,'chosen');assert.equal(go(chosen,'confirm',{now:100}),chosen);
  const previewing=go(chosen,'prepare');
  assert.equal(go(previewing,'resolved',{raw:{...bound,packageName:'dev.example.wrong'},now:100}).phase,'retry');
  assert.equal(go(previewing,'resolved',{raw:{...bound,label:'Wrong name'},now:100}).phase,'retry');
  const reviewed=go(previewing,'resolved',{raw:bound,now:100});assert.equal(reviewed.phase,'review');
  assert.equal(go(reviewed,'blur').phase,'ready');assert.equal(go(reviewed,'confirm',{now:101}).phase,'dispatching');
});

test('pairing inspection blocks self-report, stale observations, false positives and step replay',()=>{
 const plan=parsePhoneWorkflow({...fixture,steps:[{kind:'find_pairing_control'},fixture.steps[1]]});
 const start=newWorkflow(plan,10);
 const opening=go(start,'inspect');
 assert.equal(go(opening,'background'),opening);
 assert.equal(go(opening,'started',{id:'bad'}).phase,'retry');
 const id=ticket.token, waiting=go(opening,'started',{id});
 for(const event of ['local','saw','continue','inspect','confirm'])assert.equal(go(waiting,event),waiting);
 assert.equal(go(waiting,'checked',{id:'other',position:'middle'}),waiting);
 for(const position of [undefined,null,'paired','success',false,{}])
   assert.equal(go(waiting,'checked',{id,position}).phase,'retry');
 const result=go(waiting,'checked',{id,position:'bottom'});
 assert.equal(result.phase,'verified');assert.match(result.result,/bottom/);assert.equal(result.index,0);
 const next=go(result,'continue');
 assert.deepEqual(next.observed,['verified']);assert.equal(next.index,1);assert.equal(next.phase,'ready');
 assert.equal(go(next,'checked',{id,position:'top'}),next);
 assert.throws(()=>parsePhoneWorkflow({...fixture,steps:[{kind:'find_pairing_control',id}]}));
});
test('search handoff binds the reviewed query to the official YouTube package and cannot claim success',()=>{
 const query='paper plane tutorial';
 const plan=parsePhoneWorkflow({...fixture,steps:[{kind:'youtube_search',query}]});
 const checking=go(newWorkflow(plan,1),'prepare');
 const raw={...ticket,packageName:'com.google.android.youtube',label:'YouTube search',query};
 for(const change of [{query:'other'},{packageName:'example.app'},{label:'YouTube'}])
   assert.equal(go(checking,'resolved',{raw:{...raw,...change},now:0}).phase,'retry');
 const review=go(checking,'resolved',{raw,now:10});
 assert.equal(review.phase,'review');
 const launched=go(go(review,'confirm',{now:11}),'dispatched',{accepted:true});
 assert.equal(launched.phase,'return');assert.deepEqual(launched.observed,[]);
 assert.deepEqual(go(launched,'saw').observed,['user_confirmed']);
 for(const q of ['https://example.com','me@example.org','a\nb','', 'a'.repeat(101)])
   assert.throws(()=>parsePhoneWorkflow({...fixture,steps:[{kind:'youtube_search',query:q}]}));
});

import {parseSettingGoal,evaluateSetting} from '../src/settingGoals.ts';
const saver={kind:'battery_saver',enabled:true};
const timeout={kind:'screen_timeout',seconds:120};
const guided=()=>newWorkflow(parsePhoneWorkflow({...fixture,steps:[timeout,saver]}),0);
const read=(s,raw)=>go(go(s,'read_setting'),'setting_read',{raw});
test('typed and spoken setting proposals are bounded whole phrases in English, Hindi or Hinglish',()=>{
  for(const text of ['Turn on battery saver!','battery saver on kar do','बैटरी सेवर चालू करो।'])
    assert.deepEqual(parseSettingGoal(text),saver);
  assert.equal(parseSettingGoal('बैटरी सेवर बंद कर दो').enabled,false);
  for(const text of ['set screen timeout to 120 seconds','screen time out 2 mins karo','स्क्रीन टाइमआउट २ मिनट करो'])
    assert.deepEqual(parseSettingGoal(text),timeout);
  for(const text of ['turn on battery saver and open settings','battery saver','screen timeout 5','screen timeout 31 seconds','screen timeout 2\nminutes','screen timeout 2 minutes\u202e'])
    assert.equal(parseSettingGoal(text),null);
  for(const step of [{...timeout,matched:true},{...timeout,seconds:120000},{...timeout,seconds:'120'},{...saver,enabled:1},{...saver,approved:true}])
    assert.throws(()=>parsePhoneWorkflow({...fixture,steps:[step]}));
});
test('a settings handoff needs approval and fresh evidence before the next step',()=>{
  let s=guided();
  for(const type of ['saw','continue','prepare','local','setting_read'])assert.equal(go(s,type,{raw:120000}),s);
  s=read(s,30000);assert.equal(s.phase,'adjust');assert.match(s.result,/30 seconds.*2 minutes/);
  s=go(s,'prepare');
  assert.equal(go(s,'resolved',{raw:ticket,now:1}).phase,'retry');
  s=go(s,'resolved',{raw:{...ticket,label:'Display settings',packageName:'com.android.settings'},now:1});
  assert.equal(go(s,'confirm',{now:12001}).phase,'retry');
  s=go(go(s,'confirm',{now:10}),'dispatched',{accepted:true});assert.equal(s.phase,'return');
  for(const type of ['saw','continue','prepare','confirm'])assert.equal(go(s,type),s);
  s=read(s,120);assert.equal(s.phase,'adjust');
  s=read(s,120000);assert.equal(s.phase,'verified');assert.equal(s.index,0);
  assert.equal(go(s,'prepare'),s);assert.equal(go(s,'blur').phase,'ready');
  s=go(s,'continue');assert.equal(s.index,1);
  s=read(s,false);assert.equal(s.phase,'adjust');
  s=read(s,true);assert.equal(s.phase,'verified');
  s=go(s,'continue');assert.equal(s.phase,'done');assert.deepEqual(s.observed,['verified','verified']);
});
test('no proof from an unavailable value, interrupted read or stale callback',()=>{
  for(const raw of [-1,null,true,NaN,Infinity,0,2147483648,'120000',{}])assert.equal(read(guided(),raw).phase,'unavailable');
  for(const raw of [1,null,'true',{}])assert.equal(evaluateSetting(saver,raw),null);
  const pending=go(guided(),'read_setting'),fresh=go(go(pending,'background'),'read_setting');
  assert.equal(nextWorkflow(fresh,{type:'setting_read',revision:pending.revision,raw:120000}),fresh);
});

test('Chrome planner requests preserve exact terms, package and review before accepting a handoff',()=>{
  const query='Delhi weather';
  const plan=parsePhoneWorkflow({...fixture,steps:[{kind:'chrome_search',query}]});
  const checking=go(newWorkflow(plan,1),'prepare');
  const raw={...ticket,packageName:'com.android.chrome',label:'Chrome search',query};
  for(const change of [{query:'other'},{packageName:'example.app'},{label:'YouTube search'}])
    assert.equal(go(checking,'resolved',{raw:{...raw,...change},now:0}).phase,'retry');
  const review=go(checking,'resolved',{raw,now:10});
  assert.equal(review.phase,'review');
  const launched=go(go(review,'confirm',{now:11}),'dispatched',{accepted:true});
  assert.equal(launched.phase,'return');assert.deepEqual(launched.observed,[]);
  assert.deepEqual(go(launched,'saw').observed,['user_confirmed']);
  for(const q of ['https://example.com','me@example.org','a\nb','', 'a'.repeat(101)])
    assert.throws(()=>parsePhoneWorkflow({...fixture,steps:[{kind:'chrome_search',query:q}]}));
});
