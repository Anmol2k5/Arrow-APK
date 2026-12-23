const assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs'),Module=require('node:module');
const root=path.resolve(__dirname,'../..'),ts=require(root+'/mobile/node_modules/typescript');
const React=require('react'),R=require('react-test-renderer');globalThis.IS_REACT_ACT_ENVIRONMENT=true;
for(const ext of ['.tsx','.ts'])require.extensions[ext]=(m,file)=>m._compile(ts.transpileModule(fs.readFileSync(file,'utf8'),{fileName:file,compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX,target:ts.ScriptTarget.ES2022}}).outputText,file);
let shares=[],localCards={fact_1:"नमस्ते"};
const rn={AppState:{currentState:'active',addEventListener:()=>({remove(){}})},Platform:{OS:'android'},Text:'Text',TextInput:'TextInput',Button:'Button',View:'View',Share:{share:async({message})=>shares.push(message)}};
const load=Module._load;Module._load=function(r,...a){
 if(r==='react')return React;if(r==='react/jsx-runtime')return require(path.resolve(__dirname,'node_modules/react/jsx-runtime'));
 if(r==='react-native')return rn;if(r==='expo')return{requireOptionalNativeModule:()=>null,NativeModule:class{},CodedError:Error,registerWebModule:K=>new K()};
 // Use Expo's shipped WebCrypto backend to exercise the wrapper on this host.
 if(r==='expo-crypto')return require(root+'/mobile/node_modules/expo-crypto/src/aes/index.ts');
 if(r==='./ExpoCryptoAES')return require(root+'/mobile/node_modules/expo-crypto/src/aes/ExpoCryptoAES.web.ts');
 if(r==='./AssistantLocalData')return{loadAssistantLocalPreferences:async()=>({language:'hindi'}),previewMemoryBackup:async()=>({...localCards}),restoreEmptyMemory:async c=>{assert.equal(Object.keys(localCards).length,0);localCards=c;}};
 return load.call(this,r,...a);
};
const profile=require(root+'/mobile/src/AccountProfileControls.tsx').AccountProfileControls;
(async()=>{
 const {sealMemory,openMemory}=require(root+'/mobile/src/sealedMemory.ts');
 const original={fact_1:'अच्छा दिन'};
 const sealed=await sealMemory(original);assert.deepEqual(await openMemory(sealed.envelope,sealed.key),original);
 await assert.rejects(openMemory(sealed.envelope,'0'.repeat(64)));assert.equal(sealed.key.length,64);
 let ui;
 const press=title=>R.act(async()=>{const b=ui.root.findAllByType('Button').find(c=>c.props.title===title);assert.ok(b,title);assert.ok(!b.props.disabled,title);b.props.onPress();});
 const edit=(label,text)=>R.act(async()=>ui.root.findAllByType('TextInput').find(c=>c.props.accessibilityLabel===label).props.onChangeText(text));
 const words=()=>JSON.stringify(ui.toJSON());
 const until=async fn=>{const until=Date.now()+3000;while(!fn()&&Date.now()<until)await R.act(()=>new Promise(r=>setTimeout(r,5)));assert.ok(fn(),'Timed out waiting for UI');};
 let saved,deleted=false,cloud=null;
 const mock={createBackup:async(envelope)=>{assert.equal(cloud,null);cloud={revision:'version-1',envelope};},
  readBackup:async()=>cloud,deleteBackup:async(revision)=>{assert.equal(revision,cloud.revision);cloud=null;},loadProfile:async()=>({display_name:'A',locale:'en'}),saveProfile:async(p)=>(saved=p),
 exportProfile:async()=>JSON.stringify({profile:saved}),deleteAccount:async()=>({deleted:true,localCleared:true})};
 await R.act(async()=>{ui=R.create(React.createElement(profile,{account:mock,email:'me@example.com',color:'black',disabled:false,onDeleted:()=>deleted=true}));});
 await press('Load my cloud profile');await edit('Profile display name','Asha');await press('Preview language from guest preferences');assert.equal(saved,undefined);await press('Save profile to my account');assert.deepEqual(saved,{display_name:'Asha',locale:'hi'});
 await press('Preview account data export');assert.equal(shares.length,0);await press('Share this profile JSON…');assert.equal(shares.length,1);
 await press('Preview my local memory cards');await press('Encrypt these cards on this phone');assert.equal(cloud,null);
 await until(()=>words().includes('Reveal recovery key'));await press('Reveal recovery key');const key=ui.root.findAllByType('Text').find(x=>x.props.accessibilityLabel==='Private recovery key').props.children;assert.equal(key.length,64);
 await press('I saved the key · upload encrypted cards');assert.ok(cloud.envelope);assert.doesNotMatch(cloud.envelope,/नमस्ते/);assert.ok(!JSON.stringify(cloud).includes(key));
 localCards={};await press('Check for my encrypted cloud snapshot');await edit('Private backup recovery key',key);await press('Decrypt and preview locally');assert.deepEqual(localCards,{});await until(()=>words().includes('Restore these cards into empty local memory'));
 await press('Restore these cards into empty local memory');assert.deepEqual(localCards,{fact_1:'नमस्ते'});
 await press('Check for my encrypted cloud snapshot');await press('Review cloud backup deletion');assert.ok(cloud);
 await press('Confirm deletion of cloud backup');assert.equal(cloud,null);
 await press('Review account deletion');const del=ui.root.findAllByType('Button').find(b=>b.props.title==='Permanently delete my Arrow account');assert.equal(del.props.disabled,true);
 await edit('Email confirming account deletion','me@example.com');await press('Permanently delete my Arrow account');assert.equal(deleted,true);await R.act(async()=>ui.unmount());
 console.log('Account profile and manual memory transfer UI contracts passed (mock transport, no external account).');
})().catch(e=>{console.error(e);process.exitCode=1});
