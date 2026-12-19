import assert from 'node:assert/strict';
import test from 'node:test';
import https from 'node:https';
import tls from 'node:tls';
import { mkdtemp, readFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { execFileSync } from 'node:child_process';
import { prepareDirectText, sendDirectText } from '../src/directTextModelCore.ts';

// One-time isolated fixture CA on loopback; no certificate verification is disabled.
// Node's standard fetch is injected for a real HTTPS wire test; Android uses expo/fetch.
test('compatible model request and reply traverse an authenticated localhost HTTPS connection',async()=>{
  const dir=await mkdtemp(join(tmpdir(),'arrow-model-tls-'));let server;let oldCas;
  try{
    const cert=join(dir,'cert.pem'),key=join(dir,'key.pem');
    execFileSync('openssl',['req','-x509','-newkey','rsa:2048','-days','1','-nodes','-keyout',key,'-out',cert,'-subj','/CN=localhost',
      '-addext','subjectAltName=IP:127.0.0.1'],{stdio:'ignore'});
    const ca=await readFile(cert,'utf8');oldCas=tls.getCACertificates('default');tls.setDefaultCACertificates([...oldCas,ca]);
    let seen;
    server=https.createServer({cert:ca,key:await readFile(key)},async(req,res)=>{
      let bytes='';for await(const chunk of req)bytes+=chunk;
      seen={path:req.url,authorization:req.headers.authorization,body:JSON.parse(bytes)};
      res.writeHead(200,{'Content-Type':'application/json; charset=utf-8'});
      res.end(JSON.stringify({choices:[{finish_reason:'stop',message:{role:'assistant',content:'Fixture answer'}}]}));
    });
    await new Promise((resolve,reject)=>{server.once('error',reject);server.listen(0,'127.0.0.1',resolve);});
    const r=prepareDirectText('https://127.0.0.1:'+server.address().port,'fixture/text','Public test question');
    const out=await sendDirectText(r,'fixture-token',new AbortController().signal,fetch);
    assert.equal(out.text,'Fixture answer');assert.equal(out.usage,null);
    assert.equal(seen.path,'/v1/chat/completions');assert.equal(seen.authorization,'Bearer fixture-token');
    assert.deepEqual(seen.body.messages,[{role:'user',content:'Public test question'}]);
  }finally{
    if(server?.listening){server.closeAllConnections();await new Promise(resolve=>server.close(resolve));}
    if(oldCas)tls.setDefaultCACertificates(oldCas);
    await rm(dir,{recursive:true,force:true});
  }
});
