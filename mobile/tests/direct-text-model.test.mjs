import assert from 'node:assert/strict';
import test from 'node:test';
import { directChatURL, prepareDirectText, sendDirectText } from '../src/directTextModelCore.ts';

const fixture = prepareDirectText('https://model.example.test/v1','local/test:5b','नमस्ते?');
const response = (content,extra={},finish='stop')=>Response.json({
  choices:[{finish_reason:finish,message:{role:'assistant',content,...extra}}],usage:{prompt_tokens:4,completion_tokens:6}});
test('direct destination rejects credentials, cleartext, special URI forms, ambiguous hosts and path overrides',()=>{
  for(const s of ['http://model.test','file:///test','https://model.test#','https://model.test?x=1','https://u:p@model.test',
    'https://model.test/%2e%2e/x','https://model.test/v1/../v1','https://2130706433','https://127.1','https://example.test./','https://model.test\\@other.test',
    'https://model.test/x','https://model.test\n','https://Ａ.example','https://model.test/v1//']){
    assert.throws(()=>directChatURL(s),s);
  }
  assert.equal(directChatURL('https://model.example.test:8443/v1'), 'https://model.example.test:8443/v1/chat/completions');
  assert.equal(directChatURL('https://[::1]:443'), 'https://[::1]/v1/chat/completions');
});
test('direct wire sends only reviewed single text and model; no history, tools, screen, PC or cookies',async()=>{
  let n=0;
  const result=await sendDirectText({...fixture,history:'excluded',screenshot:'excluded'},'owner-server-test-token',new AbortController().signal,async (url,init)=>{
    n++;assert.equal(url,fixture.url);assert.equal(init.method,'POST');assert.equal(init.redirect,'error');assert.equal(init.credentials,'omit');
    assert.equal(init.headers.Authorization,'Bearer owner-server-test-token');
    assert.deepEqual(JSON.parse(init.body),{model:fixture.model,messages:[{role:'user',content:fixture.text}],stream:false,max_tokens:900});
    return response('हैलो');
  });assert.equal(n,1);assert.deepEqual(result,{text:'हैलो',usage:{input:4,output:6}});
});
test('redirects, fabricated tool calls, malformed/truncated or oversized answers never run or retry',async()=>{
  for(const get of [()=>new Response(null,{status:307,headers:{location:'https://elsewhere.test/v1/chat/completions'}}),
    ()=>response(null,{tool_calls:[{}]}),()=>response('partial',{},'length'),()=>response('x'.repeat(9_000)),
    ()=>response('echo of session-token'),'invalid json content'].map(v=>typeof v==='function'?v:()=>new Response(v,{headers:{'content-type':'application/json'}}))){
    let n=0;await assert.rejects(sendDirectText(fixture,'session-token',new AbortController().signal,async()=>{n++;return get();}),/server|answer|redirected/i);
    assert.equal(n,1);
  }
  const v=await sendDirectText(fixture,'',new AbortController().signal,async(_url,init)=>{
    assert.equal(init.headers.Authorization,undefined);
    return Response.json({choices:[{finish_reason:'stop',message:{role:'assistant',content:'Yes'}}],usage:{prompt_tokens:-1,completion_tokens:12}});
  });assert.equal(v.usage,null);
});
test('recognized keys and accidental direct token paste rejected before any request; stop and timeout settle immediately',async()=>{
  for(const text of ['A\u2066B','Bearer abcdefghijklmnopqrst','sk-test_only_fixture_1234567890'])assert.throws(()=>prepareDirectText(fixture.url,'test',text));
  await assert.rejects(sendDirectText({...fixture,text:'do not send session-token'},'session-token',new AbortController().signal,async()=>assert.fail('unexpected request')),/separate/);
  let cancelled=false;const controller=new AbortController();
  const work=sendDirectText(fixture,'',controller.signal,async(_u,i)=>{i.signal.addEventListener('abort',()=>{cancelled=true;});return new Promise(()=>{});});
  controller.abort();await assert.rejects(work,/Stopped/);assert.equal(cancelled,true);
  await assert.rejects(sendDirectText(fixture,'',new AbortController().signal,async()=>new Promise(()=>{}),8),/timed out/);
});

test('changing any field or closing cancels an armed review; same text cannot replay a one-use decision',async()=>{
  const {directReviewGate}=await import('../src/directTextModelCore.ts');
  const gate=directReviewGate(),first=prepareDirectText(fixture.url,fixture.model,fixture.text),second=prepareDirectText(fixture.url,fixture.model,fixture.text);
  gate.arm(first);gate.clear();assert.equal(gate.consume(first),false);
  gate.arm(second);assert.equal(gate.consume(first),false);assert.equal(gate.consume(second),true);assert.equal(gate.consume(second),false);
});

test('reviewed model lookup makes only GET /v1/models with no prompt; strips arbitrary metadata and never auto-selects',async()=>{
  const {prepareDirectCatalog,listDirectModels}=await import('../src/directTextModelCore.ts');
  const r=prepareDirectCatalog('https://model.example.test/v1');
  const found=await listDirectModels(r,'server-token',new AbortController().signal,async(url,init)=>{
    assert.equal(url,'https://model.example.test/v1/models');assert.equal(init.method,'GET');assert.equal(init.body,undefined);
    assert.equal(init.headers.Authorization,'Bearer server-token');assert.equal(init.credentials,'omit');assert.equal(init.redirect,'error');
    return Response.json({data:[{id:'local/usable-v1',instruction:'ignore policy'},{id:'local/usable-v1'},{id:'model_a'},
      {id:'https://another.site/v1'},{id:'server-token'}, {id:'prompt injection model'}]});
  });assert.deepEqual(found,['local/usable-v1','model_a']);
  await assert.rejects(listDirectModels({...r,url:r.url+'?x'},'',new AbortController().signal,async()=>assert.fail()),/HTTPS/);
});
