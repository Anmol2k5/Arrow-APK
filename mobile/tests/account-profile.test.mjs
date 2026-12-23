import test from 'node:test';
import assert from 'node:assert/strict';
import {arrowAccountConfig,createArrowAccount} from '../src/arrowAccount.ts';
const cfg=arrowAccountConfig('https://sample.supabase.co','sb_publishable_abcdefghijklmnop');
function fixture(response){
  let refresh=null;const calls=[];
  const account=createArrowAccount(cfg,{getItemAsync:async()=>refresh,setItemAsync:async(_,v)=>{refresh=v},deleteItemAsync:async()=>{refresh=null}},async(url,init)=>{
    assert.equal(new URL(url).origin,cfg.origin);assert.equal(init.redirect,'error');
    if(url.includes('/auth/')) return Response.json({access_token:'access-id1',refresh_token:'refresh-id1',user:{email:'me@example.com'}});
    const body=JSON.parse(init.body);calls.push([new URL(url).pathname,body]);
    assert.equal(init.headers.Authorization,'Bearer access-id1');return response(url,body);
  });
  return {account,calls,getRefresh:()=>refresh,signIn:()=>account.exchangeOAuthCode('sample-code','v'.repeat(43))};
}
test('profile and export use session identity; no plaintext credential, device notes or provider keys in export',async()=>{
  const profile={display_name:'अनमोल',locale:'hi'};const f=fixture(()=>Response.json({...profile,unexpected:'not exported'}));
  await assert.rejects(f.account.exportProfile());assert.equal(f.calls.length,0);
  await f.signIn();assert.deepEqual(await f.account.loadProfile(),profile);
  assert.deepEqual(await f.account.saveProfile(profile),profile);
  assert.deepEqual(f.calls[1],['/rest/v1/rpc/arrow_edit_profile',{display_label:'अनमोल',preferred_locale:'hi'}]);
  assert.deepEqual(JSON.parse(await f.account.exportProfile()),{format:'arrow-account-profile-v1',email:'me@example.com',profile});
  await assert.rejects(f.account.saveProfile({...profile,display_name:'bad\nname'}));assert.equal(f.calls.length,3);
});
test('deletion requires matching typed email and explicit backend success; no silent retry',async()=>{
  let confirmed=false;const f=fixture(()=>Response.json(confirmed));
  await f.signIn();await assert.rejects(f.account.deleteAccount('other@example.com'));assert.equal(f.calls.length,0);
  await assert.rejects(f.account.deleteAccount('me@example.com'));assert.equal(f.calls.length,1);assert.ok(f.getRefresh());
  confirmed=true;assert.deepEqual(await f.account.deleteAccount('me@example.com'),{deleted:true,localCleared:true});
  assert.equal(f.getRefresh(),null);await assert.rejects(f.account.loadProfile());assert.equal(f.calls.length,2);
});
import {backupPayload,readBackupPayload} from '../src/memoryBackupCore.ts';
import {createAssistantLocalData} from '../src/assistantLocalDataCore.ts';
test('memory restore is reviewed, atomic, empty-only and blocked in privacy mode',async()=>{
  let raw=null;const repo=createAssistantLocalData({read:async()=>raw,write:async s=>{raw=s},erase:async()=>{raw=null}});
  const cards=readBackupPayload(backupPayload({fact_1:'घर'}));
  await assert.rejects(repo.mutate({kind:'restore_empty_cards',cards}));assert.equal(raw,null);
  await repo.mutate({kind:'privacy',enabled:false});await repo.mutate({kind:'memory',enabled:true});
  await repo.mutate({kind:'restore_empty_cards',cards});await assert.rejects(repo.mutate({kind:'restore_empty_cards',cards:{fact_1:'changed'}}));
  assert.deepEqual((await repo.load()).memoryCards,cards);
  assert.throws(()=>backupPayload({fact_1:'OTP: 123456'}));assert.throws(()=>backupPayload({screen:'secret'}));
});
test('only an explicitly sealed envelope is uploaded; revision guards deletion',async()=>{
 const rev='11111111-2222-3333-4444-555555555555';
 const f=fixture((url,body)=>url.endsWith('create')?Response.json(rev):url.endsWith('get')?Response.json({revision:rev,envelope:'A'.repeat(40)}):Response.json(false));
 await f.signIn();await assert.rejects(f.account.createBackup('arbitrary local text'));assert.equal(f.calls.length,0);
 assert.equal(await f.account.createBackup('A'.repeat(40)),rev);assert.deepEqual(f.calls[0][1],{sealed:'A'.repeat(40)});
 assert.equal((await f.account.readBackup()).revision,rev);await assert.rejects(f.account.deleteBackup(rev));
});
test('aging auth refreshes before profile mutation, never retries a mutation on network error',async()=>{
 const calls=[];let n=0;
 const client=createArrowAccount(cfg,{setItemAsync:async()=>{},getItemAsync:async()=>null,deleteItemAsync:async()=>{}},async(url,init)=>{
   calls.push(url);if(url.includes('/auth/'))return Response.json({access_token:'access-id'+(++n),refresh_token:'refresh-id',expires_in:n===1?1:3600,user:{email:'me@example.com'}});
   assert.equal(init.headers.Authorization,'Bearer access-id2');throw Error('uncertain request');
 });
 await client.exchangeOAuthCode('sample-code','v'.repeat(43));
 await assert.rejects(client.saveProfile({display_name:'Name',locale:'en'}));assert.equal(calls.length,3);
 assert.ok(calls[1].includes('grant_type=refresh_token'));assert.ok(calls[2].endsWith('arrow_edit_profile'));
});
