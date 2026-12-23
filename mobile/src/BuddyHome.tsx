import {useEffect,useRef,useState} from 'react';
import {AppState,Platform,Pressable,StyleSheet,Text,View} from 'react-native';
import {requireOptionalNativeModule} from 'expo';
import {useArrowTheme} from './arrowTheme';

type Status={supported:boolean;speech:boolean;running:boolean;state:string;message?:string;followUp?:boolean;canVerify?:boolean;screenReady?:boolean};
type Bridge={openAgentSettings():Promise<void>;setBuddyFollowUp(enabled:boolean):Promise<boolean>;buddyStatus():Promise<Status>;startBuddy(verify:boolean,followUp:boolean):Promise<string>;stopWake():Promise<void>;openAssistantWakeSettings():Promise<void>};
const bridge=Platform.OS==='android'?requireOptionalNativeModule<Bridge>('ArrowPhoneGuide'):null;

export function BuddyHome({active,chat,tools,toggle}:{active:boolean;chat:()=>void;tools:boolean;toggle:()=>void}){
  const {colors:c}=useArrowTheme();
  const [info,setInfo]=useState<Status>(),[error,setError]=useState(''),[busy,setBusy]=useState(false);
  const [help,setHelp]=useState(false);
  const [verify,setVerify]=useState(false),[nextTurn,setNextTurn]=useState(false);
  const epoch=useRef(0),lock=useRef(false);
  async function refresh(){
    if(!bridge?.buddyStatus||AppState.currentState!=='active')return;
    const ticket=++epoch.current;
    try{const state=await bridge.buddyStatus();if(ticket===epoch.current)setInfo(state);}
    catch{if(ticket===epoch.current)setError('Could not check Buddy. Try again.');}
  }
  useEffect(()=>{
    if(!active)return;
    void refresh();
    const id=setInterval(()=>void refresh(),1800);
    return ()=>{epoch.current++;clearInterval(id);};
  },[active]);
  const supported=info?.supported, running=info?.running;
  const other=info&&!running&&['listening','interrupted','detected'].includes(info.state);
  const starting=info?.state==='starting';
  async function toggleFollowUp(){
    if(!active||!running||!bridge||lock.current||AppState.currentState!=='active')return;
    lock.current=true;setBusy(true);setError('');
    try{
      if(!await bridge.setBuddyFollowUp(!info?.followUp))throw Error();
      await refresh();
    }catch{setError('Could not change follow-up listening. Check Buddy and try again.');}
    finally{lock.current=false;setBusy(false);}
  }
  async function press(){
    if(!active||lock.current||AppState.currentState!=='active')return;
    if(!bridge||!supported){chat();return;}
    lock.current=true;setBusy(true);setError('');
    try{
      if(running||other)await bridge.stopWake();
      else if(!info.speech)await bridge.openAssistantWakeSettings();
      else {
        const result=await bridge.startBuddy(!!info.canVerify&&verify,nextTurn);
        if(result==='blocked')setError('Check microphone access and turn off Bluetooth-only mode in voice settings.');
        else {setVerify(false);setNextTurn(false);}
      }
      await refresh();
    }catch{setError('Could not start Buddy. Check permissions and try again.');}
    finally{lock.current=false;setBusy(false);}
  }
  const title=info?.state==='command'?'Arrow is on':info?.state==='interrupted'?'Mic paused':starting?'Starting…':running?'Arrow is on':other?'Wake word is on':supported?'Hey Arrow':'How can I help?';
  const caption=error||(info?.state==='error'?'Mic interrupted. Check permissions and try again.':
    info?.state==='command'?'Tap Buddy to cancel this command.':running?info.message||'Tap Buddy or say “Hey Arrow”. Drag the face to move it.':
    other?'Stop the current listener to start Buddy.':
    !supported?'Ask a question or explore phone tools.':
    !info.speech?'Offline speech is unavailable. You can still set up wake alerts.':
    'When Buddy says “Speak now”, say “Open YouTube”. Listening stays on until Stop.');
  return <View style={s.center}>
    <View accessible={false} style={[s.halo,{backgroundColor:c.soft}]}>
      <View style={[s.face,{backgroundColor:running?c.success:c.accent}]}>
        {[0,1].map(i=><View key={i} style={[s.eye,{backgroundColor:running?'white':c.onAccent}]}/>)}
      </View>
    </View>
    <Text accessibilityRole="header" style={[s.title,{color:c.text}]}>{title}</Text>
    <Text accessibilityLiveRegion="polite" style={[s.hint,{color:error?c.error:c.muted}]}>{caption}</Text>
    <Pressable accessibilityRole="button" testID="buddy-primary" disabled={busy||starting||!!bridge?.buddyStatus&&!info&&!error}
      onPress={()=>void press()} style={({pressed})=>[s.main,{backgroundColor:running||other?c.hero:c.accent,opacity:pressed||busy?.7:1}]}>
      <Text style={{fontSize:18,fontWeight:'700',color:running||other?c.heroText:c.onAccent}}>
        {running||other?'Stop':!supported?'Start a chat':info.speech?'Start':'Set up wake word'}
      </Text>
    </Pressable>
    {supported&&info?.speech&&!running&&!other&&!starting&&<>
      <Pressable accessibilityRole="switch" accessibilityState={{checked:nextTurn}} disabled={busy}
        onPress={()=>setNextTurn(!nextTurn)} style={s.link}>
        <Text style={{color:c.accent}}>Keep talking · {nextTurn?'On':'Off'}</Text>
        {nextTurn&&<Text style={[s.hint,{color:c.muted}]}>Up to 6 turns or 3 minutes. Silence returns to wake mode. Say “Stop” to turn Buddy off.</Text>}
      </Pressable>
      {info.canVerify&&<Pressable accessibilityRole="switch" accessibilityState={{checked:verify}} disabled={busy}
        onPress={()=>setVerify(!verify)} style={s.link}>
        <Text style={[s.hint,{color:c.accent}]}>Check YouTube results locally · {verify?'On':'Off'}</Text>
        {verify&&<Text style={[s.hint,{color:c.muted}]}>Phone Agent reads visible YouTube controls after each search until Stop.</Text>}
      </Pressable>}
    </>}
    {running&&<Pressable accessibilityRole="switch" accessibilityState={{checked:!!info.followUp}}
      disabled={busy} onPress={()=>void toggleFollowUp()} style={s.link}>
      <Text style={[s.hint,{color:c.text}]}>{info.followUp?'Keep talking · On':'Keep talking · Off'}</Text>
      <Text style={{color:c.accent,fontWeight:'600',textAlign:'center'}}>{info.followUp?'Turn off':'Turn on for this session'}</Text>
    </Pressable>}
    {!!supported&&info?.speech&&<>
      <Pressable accessibilityRole="button" accessibilityState={{expanded:help}} style={s.link} onPress={()=>setHelp(!help)}>
        <Text style={{color:c.accent,fontWeight:'600'}}>Screen help</Text>
      </Pressable>
      {help&&<>
        <Text style={[s.hint,{color:c.muted}]}>In a supported app, ask Buddy “Where is Search?” or “Describe this screen”. Tap the prompt to allow 10 seconds of on-device reading. Tap the face to cancel.</Text>
        {!info.screenReady&&<Pressable style={s.link} accessibilityRole="button"
          onPress={()=>void bridge?.openAgentSettings().catch(()=>setError('Open Accessibility settings and enable Arrow Phone Agent.'))}>
          <Text style={{color:c.accent}}>Enable Arrow Phone Agent</Text>
        </Pressable>}
      </>}
    </>}
    <View style={s.actions}>
      {!!supported&&<Pressable accessibilityRole="button" style={s.link} onPress={chat}><Text style={{color:c.accent,fontWeight:'600'}}>Chat</Text></Pressable>}
      <Pressable accessibilityRole="button" accessibilityState={{expanded:tools}} style={s.link} onPress={toggle}>
        <Text style={{color:c.accent,fontWeight:'600'}}>{tools?'Hide tools':'Phone tools'}</Text>
      </Pressable>
    </View>
  </View>;
}
const s=StyleSheet.create({
  center:{alignItems:'center',paddingTop:28,gap:14},
  halo:{width:156,height:156,borderRadius:78,alignItems:'center',justifyContent:'center',marginBottom:8},
  face:{width:100,height:78,borderRadius:35,alignItems:'center',justifyContent:'center',flexDirection:'row',gap:16,transform:[{rotate:'-7deg'}]},
  eye:{width:10,height:24,borderRadius:6},
  title:{fontSize:30,fontWeight:'700',letterSpacing:-1},
  hint:{textAlign:'center',lineHeight:21,fontSize:15,maxWidth:315},
  main:{minHeight:60,marginTop:10,borderRadius:30,width:'100%',maxWidth:320,alignItems:'center',justifyContent:'center'},
  actions:{flexDirection:'row',gap:10},link:{minHeight:48,justifyContent:'center',paddingHorizontal:15},
});
