import { useEffect, useRef, useState } from 'react';
import { AppState, Linking, Platform, Pressable, StyleSheet, Text, View } from 'react-native';
import { requireOptionalNativeModule } from 'expo';

type Joyride = {
  reviewJoyride():Promise<string>;
  openJoyride(ticket:string):Promise<boolean>;
};
const native = Platform.OS==='android' && Number(Platform.Version)>=33
  ? requireOptionalNativeModule<Joyride>('ArrowPhoneGuide') : null;
const project = 'https://github.com/fundotinc/joyride';
const ticketPattern = /^[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}$/;
type Stage='idle'|'checking'|'ready'|'busy'|'missing'|'failed'|'expired';

export function JoyridePanel({enabled,beforeOpen}:{enabled:boolean;beforeOpen:()=>void}){
  const [stage,setStage]=useState<Stage>('idle');
  const [error,setError]=useState(false);
  const pending=useRef(''), epoch=useRef(0);
  const current=useRef(enabled);
  current.current=enabled;

  function reset(next:Stage='idle'){
    ++epoch.current;
    pending.current='';
    setStage(next);
    setError(false);
  }
  useEffect(()=>{
    if(!enabled)reset();
    const blur=AppState.addEventListener('blur',()=>reset());
    const state=AppState.addEventListener('change',s=>{if(s!=='active')reset();});
    return ()=>{++epoch.current;pending.current='';blur.remove();state.remove();};
  },[enabled]);
  useEffect(()=>{
    if(stage!=='ready')return;
    const id=setTimeout(()=>reset('expired'),30000);
    return ()=>clearTimeout(id);
  },[stage]);

  if(!native?.reviewJoyride || !native.openJoyride)return null;
  const available=()=>current.current && AppState.currentState==='active';
  async function review(){
    if(!available() || stage==='checking')return;
    reset('checking');
    const id=epoch.current;
    try {
      const ticket=await native!.reviewJoyride();
      if(!available() || epoch.current!==id)return;
      if(ticketPattern.test(ticket)){pending.current=ticket;setStage('ready');}
      else reset(ticket==='busy'?'busy':ticket==='unavailable'?'missing':'failed');
    }catch{if(id===epoch.current)reset('failed');}
  }
  async function open(){
    const ticket=pending.current;
    if(!available() || !ticket)return;
    reset('checking');
    const id=epoch.current;
    try {
      beforeOpen();
      const accepted=await native!.openJoyride(ticket);
      if(id===epoch.current)reset(accepted?'idle':'failed');
    }catch{if(id===epoch.current)reset('failed');}
  }
  const button=(label:string,action:()=>void)=>
    <Pressable accessibilityRole="button" disabled={!enabled} onPress={action} style={styles.action}>
      <Text style={styles.title}>{label}</Text>
    </Pressable>;
  return <View style={styles.card}>
    <Text style={styles.body}>Live screen and voice in Joyride · separate Android app</Text>
    {stage==='ready'?<>
      <Text style={styles.body}>Open Joyride (inc.fun.joyride)? Arrow sends no account, chat, screen or audio. Sign in separately with an eligible Skydive account. Joyride can share your screen, microphone and control your phone after you grant access there. Use Joyride to stop its session. Arrow’s Stop cannot end it.</Text>
      {button('Open Joyride app',open)}
      {button('Cancel handoff',()=>reset())}
    </>:<>
      {stage==='busy'&&<Text style={styles.body}>Stop Arrow’s wake word, voice, phone tasks and floating shortcut. Try again in full screen.</Text>}
      {stage==='missing'&&<>
        <Text style={styles.body}>A verified Joyride release (v0.1.27 or later with the same signing key) is unavailable. Check the project for requirements.</Text>
        {button('View Joyride on GitHub',()=>{
          if(available())void Linking.openURL(project).catch(()=>setError(true));
        })}
        {error&&<Text selectable style={styles.body}>{project}</Text>}
      </>}
      {(stage==='expired'||stage==='failed')&&<Text style={styles.body}>Handoff expired or unavailable. Check Joyride again.</Text>}
      {stage==='checking'?<Text style={styles.body}>Checking Joyride…</Text>:button('Review Joyride handoff',review)}
    </>}
  </View>;
}
const styles=StyleSheet.create({
  card:{gap:8,padding:10,borderWidth:1,borderColor:'#dcdbe5',borderRadius:12,backgroundColor:'#faf9ff'},
  action:{minHeight:48,paddingHorizontal:12,paddingVertical:9,borderRadius:12,justifyContent:'center',alignItems:'center',backgroundColor:'#ece8fd'},
  title:{fontWeight:'700',color:'#332973',fontSize:14},
  body:{color:'#424457',fontSize:14,lineHeight:21},
});
