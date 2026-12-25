const assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs'),Module=require('node:module');
const root=path.resolve(__dirname,'../..'),ts=require(root+'/mobile/node_modules/typescript');
const React=require('react'),R=require('react-test-renderer');globalThis.IS_REACT_ACT_ENVIRONMENT=true;
for(const ext of ['.tsx','.ts'])require.extensions[ext]=(m,file)=>m._compile(ts.transpileModule(fs.readFileSync(file,'utf8'),{fileName:file,compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX,target:ts.ScriptTarget.ES2022}}).outputText,file);
let music="",musicEpoch=0,musicWrites=[],storage=null,writes=0,alerts=[],network=0,handoffs=[],alarmWrites=[],alarmRows=new Map(),buddyDraft=null,discardedDrafts=0,stopEpoch=0;const listeners=new Set();
const rn={AppState:{currentState:'active',addEventListener:(_,f)=>{listeners.add(f);return {remove:()=>listeners.delete(f)};}},Platform:{OS:'android',Version:35},Text:'Text',TextInput:'TextInput',Pressable:'Pressable',View:'View',StyleSheet:{create:x=>x},Alert:{alert:(...a)=>alerts.push(a)},Share:{share:async()=>{throw Error('Organizer must not share');}}};
const load=Module._load;Module._load=function(r,...a){if(r==='react')return React;if(r==='react/jsx-runtime')return require(path.resolve(__dirname,'node_modules/react/jsx-runtime'));if(r==='react-native')return rn;
 if(r==='expo')return{requireOptionalNativeModule:name=>name==='ArrowOrganizerReminder'?{
 stopEpoch:async()=>stopEpoch,notificationsEnabled:async()=>true,status:async id=>alarmRows.get(id)??null,
 schedule:async(id,at,zone,repeat,token,epoch)=>{assert.equal(epoch,stopEpoch);assert.equal(token,alarmRows.get(id)?.token??'');const result={id,at,zone,repeat,handlePresent:true,token:(alarmWrites.length+1).toString().padStart(8,'0')+'-1234-1234-1234-123456789abc'};alarmRows.set(id,result);alarmWrites.push(['schedule',id,at,repeat]);return result;},
 scheduleTimer:async(seconds,token,epoch)=>{assert.equal(epoch,stopEpoch);assert.equal(token,alarmRows.get('timer')?.token??'');const result={id:'timer',token:'12345678-1234-1234-1234-123456789abc',remainingMs:seconds*1000,handlePresent:true};alarmRows.set('timer',result);alarmWrites.push(['timer',seconds]);return result;},
 cancel:async(id,token,epoch)=>{if(epoch!==null&&epoch!==stopEpoch)return false;if(token!==null&&token!==(alarmRows.get(id)?.token??''))return false;alarmRows.delete(id);alarmWrites.push(['cancel',id]);return true;},
 cancelAll:async()=>{alarmRows.clear();alarmWrites.push(['clear']);}
 }:name==='ArrowPhoneGuide'?{beginBuddyMusicPreference:async()=>{music='';return ++musicEpoch;},
 applyBuddyMusicPreference:async(epoch,value)=>{assert.equal(epoch,musicEpoch);music=value;musicWrites.push(value);return true;},
 revokeBuddyPersonalMemory:async()=>{music='';musicEpoch++;return true;},revokeBuddyMusicPreference:async()=>{music='';musicEpoch++;return true;},takeBuddyOrganizerDraft:async()=>{const d=buddyDraft;buddyDraft=null;return d;},discardBuddyOrganizerDraft:async()=>{buddyDraft=null;discardedDrafts++;},reviewCalendarReminder:async(title,day)=>{handoffs.push([title,day]);return 'EXECUTED_UNVERIFIED';},cancelCalendarReminder:async()=>{},addListener:()=>({remove(){}})}:null};
 if(r==='expo-secure-store')return{WHEN_UNLOCKED_THIS_DEVICE_ONLY:'local',isAvailableAsync:async()=>true,getItemAsync:async()=>storage,setItemAsync:async(_k,v)=>{storage=v;writes++;},deleteItemAsync:async()=>storage=null};
 if(r==='expo/fetch'){network++;throw Error('Unexpected network request');}return load.call(this,r,...a);};
const C=require(root+'/mobile/src/AssistantLocalData.tsx').AssistantLocalData;
const all=x=>typeof x==='string'?x:(x.children||[]).map(all).join('');
(async()=>{
 let ui;await R.act(async()=>{ui=R.create(React.createElement(C,{active:true,section:'settings',defaultOpen:true}));});
 const button=t=>ui.root.findAllByType('Pressable').find(b=>all(b)===t),tap=t=>R.act(async()=>{const b=button(t);assert.ok(b,t);assert.ok(!b.props.disabled,t);b.props.onPress();});
 const input=(l,v)=>R.act(async()=>{const f=ui.root.findAllByType('TextInput').find(x=>x.props.accessibilityLabel===l);assert.ok(f,l);f.props.onChangeText(v);});
 const wait=async f=>{const until=Date.now()+3000;while(!f()&&Date.now()<until)await R.act(async()=>new Promise(r=>setTimeout(r,5)));assert.ok(f(),'UI wait expired');};
 await wait(()=>button('Allow local opt-ins'));assert.equal(writes,0);await tap('Allow local opt-ins');await wait(()=>button('Enable saved preferences'));await tap('Enable saved preferences');await wait(()=>button('Enable local organizer'));await tap('Enable local organizer');await wait(()=>button('Review organizer item'));
 const confirmMusic=async(label)=>{await tap('Use '+label+' for music requests');assert.equal(alerts.at(-1)[0],'Remember music application?');
   await R.act(async()=>alerts.pop()[2].find(b=>b.text==='Save preference').onPress());await wait(()=>music===label.toLowerCase());};
 await tap('Use Spotify for music requests');assert.equal(music,'');assert.equal(JSON.parse(storage).preferences.musicApp,undefined);
 const oldSave=alerts.pop()[2].find(b=>b.text==='Save preference');assert.equal(oldSave.style,'default');
 await R.act(async()=>{rn.AppState.currentState='background';for(const f of [...listeners])f('background');});
 await R.act(async()=>{rn.AppState.currentState='active';for(const f of [...listeners])f('active');});
 await wait(()=>button('Use Spotify for music requests'));await R.act(async()=>oldSave.onPress());
 assert.equal(music,'');assert.equal(JSON.parse(storage).preferences.musicApp,undefined);
 await confirmMusic('Spotify');assert.equal(JSON.parse(storage).preferences.musicApp,'spotify');
 await confirmMusic('YouTube');assert.equal(JSON.parse(storage).preferences.musicApp,'youtube');await tap('Delete music application preference');
 await wait(()=>!button('Delete music application preference'));assert.equal(music,'');assert.deepEqual(musicWrites,['spotify','youtube']);
 await tap('routine');await input('Organizer title','Practice Hindi');const before=writes;await tap('Review organizer item');assert.equal(writes,before);await tap('Confirm organizer change');await wait(()=>all(ui.root).includes('Practice Hindi · Not done today'));await tap('Mark item done');await wait(()=>all(ui.root).includes('Practice Hindi · Done today'));
 assert.equal(JSON.parse(storage).organizer.items[0].title,'Practice Hindi');
 const future=new Date();future.setDate(future.getDate()+3);const futureDay=[future.getFullYear(),String(future.getMonth()+1).padStart(2,'0'),String(future.getDate()).padStart(2,'0')].join('-');await tap('reminder');await input('Organizer title','Check project');await input('Reminder date',futureDay);await tap('Review organizer item');await tap('Confirm organizer change');await wait(()=>button('Review in Calendar'));const savedWrites=writes;await tap('Review in Calendar');await wait(()=>all(ui.root).includes('no event or alert has been verified'));assert.deepEqual(handoffs,[['Check project',futureDay]]);assert.equal(writes,savedWrites);assert.equal(JSON.parse(storage).organizer.items[1].doneOn,null);
 await wait(()=>button('Review local alert'));await input('Reminder alert time','08:00');await tap('Review local alert');assert.equal(alarmWrites.length,0);await tap('Confirm local alert');await wait(()=>all(ui.root).includes('Scheduled (inexact)'));assert.equal(alarmWrites.length,1);assert.equal(alarmRows.size,1);assert.equal(alarmRows.get('2').repeat,'once');
 await input('Reminder alert time','09:30');await tap('weekly');await tap('Review changed alert');await tap('Confirm local alert');await wait(()=>alarmWrites.length===2&&all(ui.root).includes('Scheduled (inexact)'));assert.equal(alarmRows.get('2').repeat,'weekly');assert.equal(new Date(alarmRows.get('2').at).getHours(),9);
 await tap('Review changed alert');const beforeStop=alarmWrites.length;stopEpoch++;await tap('Confirm local alert');await wait(()=>all(ui.root).includes('Alert changed or could not be saved'));assert.equal(alarmWrites.length,beforeStop);
 await tap('Review alert cancellation');assert.equal(alarmRows.size,1);await tap('Confirm local alert');await wait(()=>alarmRows.size===0&&all(ui.root).includes('No local alert scheduled'));
 await tap('Review local alert');await tap('Confirm local alert');await wait(()=>alarmRows.size===1&&all(ui.root).includes('Scheduled (inexact)'));
 await tap('Local timer');await wait(()=>button('Review timer'));await input('Timer duration','1');await tap('seconds');await tap('Review timer');assert.ok(!alarmRows.has('timer'));await tap('Confirm timer review');await wait(()=>alarmRows.has('timer')&&all(ui.root).includes('0:01 remaining'));await tap('Review timer cancellation');await tap('Confirm timer review');await wait(()=>!alarmRows.has('timer'));await tap('Hide timer');
 const beforeBuddyWrites=writes,beforeBuddyAlerts=alarmWrites.length;buddyDraft={kind:'reminder',title:'Voice reminder',due:futureDay,time:'08:15'};
 await R.act(async()=>ui.update(React.createElement(C,{active:true,section:'settings',defaultOpen:true,buddyOrganizerRequest:1})));
 await wait(()=>ui.root.findAllByType('TextInput').find(x=>x.props.accessibilityLabel==='Organizer title')?.props.value==='Voice reminder');assert.equal(writes,beforeBuddyWrites);assert.equal(alarmWrites.length,beforeBuddyAlerts);assert.equal(buddyDraft,null);
 await tap('Review organizer item');await tap('Confirm organizer change');await wait(()=>JSON.parse(storage).organizer.items.length===3);assert.ok(ui.root.findAllByType('TextInput').some(x=>x.props.accessibilityLabel==='Reminder alert time'&&x.props.value==='08:15'));assert.equal(alarmWrites.length,beforeBuddyAlerts);
 await tap('note');await input('Organizer title','Do not replace');buddyDraft={kind:'note',title:'Late attempted overwrite',due:'',time:''};await R.act(async()=>ui.update(React.createElement(C,{active:true,section:'settings',defaultOpen:true,buddyOrganizerRequest:2})));await wait(()=>discardedDrafts===1);assert.equal(ui.root.findAllByType('TextInput').find(x=>x.props.accessibilityLabel==='Organizer title').props.value,'Do not replace');
 await tap('note');await input('Organizer title','Private unsaved note');await tap('Review organizer item');
 await R.act(async()=>{rn.AppState.currentState='background';for(const f of [...listeners])f('background');});assert.equal(button('Confirm organizer change'),undefined);
 await R.act(async()=>{rn.AppState.currentState='active';for(const f of [...listeners])f('active');});await wait(()=>button('Turn off and erase organizer'));assert.ok(!all(ui.root).includes('Private unsaved note'));
 await tap('Turn off and erase organizer');await tap('Confirm organizer change');await wait(()=>button('Enable local organizer'));assert.ok(!JSON.parse(storage).organizer);assert.equal(alarmRows.size,0);assert.equal(alarmWrites.at(-1)[0],'clear');assert.equal(network,0);
 await R.act(async()=>ui.unmount());console.log('PASS rendered privacy settings → organizer opt-in → routine review/write/complete → blur revocation → erase; local SecureStore and native alarm bridge simulated, schedule/modify/cancel/erase validated. No actual OS notification or network.');
})().catch(e=>{console.error(e);process.exitCode=1;});
