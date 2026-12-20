import { useEffect, useRef, useState, useSyncExternalStore, type ReactNode } from 'react';
import { ActivityIndicator, Pressable, StyleSheet, Text, View } from 'react-native';
import type { VoicePhase } from './assistantVoiceState';

type Phase = Exclude<VoicePhase,'idle'> | 'waiting' | 'replying' | 'done' | 'failed' | 'stopped';
type Activity = { phase:Phase; level?:number; stop?:()=>void; finish?:()=>void };
const info: Record<Phase,[string,string]> = {
  starting:['Preparing','Starting the on-device voice engine.'],
  listening:['Listening','The microphone is receiving your voice.'],
  processing:['Processing','Converting speech to text on this phone.'],
  speaking:['Reading aloud','Playing the reply with your installed voice.'],
  waiting:['Thinking','Waiting for the first words from your relay.'],
  replying:['Replying','New text is appearing in the conversation.'],
  done:['Reply ready','The full reply is available in Chat.'],
  failed:['Reply interrupted','Check the connection and relay settings in Chat.'],
  stopped:['Stopped','Any partial reply remains in Chat.'],
};

// Only activity metadata goes into the top bar. Never publish transcript or reply text.
let current:Activity|null=null;
const owners = new Set<Activity>();
const listeners=new Set<()=>void>();
const subscribe=(notify:()=>void)=>{listeners.add(notify);return ()=>{listeners.delete(notify);};};
function refresh(){
  const entries=[...owners];
  // A newly finished reply must not cover a still-listening microphone's Stop.
  const next=entries.filter(value=>value.stop).at(-1)??entries.at(-1)??null;
  if(current===next)return;
  current=next;listeners.forEach(f=>f());
}
function remove(value:Activity){owners.delete(value);refresh();}
/** Emergency Stop targets every live in-app producer, not merely the topmost pill. */
export function stopCurrentIslandActivity(){
  for(const value of [...owners]){
    try{value.stop?.();}catch{/* Continue stopping the other independent owners. */}
  }
}
export function useIslandActivity(phase:Phase|null,stop?:()=>void,level?:number,finish?:()=>void){
  const controls=useRef({stop,finish});
  controls.current={stop,finish};
  const canStop=!!stop,canFinish=!!finish;
  useEffect(()=>{
    if(!phase)return;
    const value:Activity={phase,level:Number.isFinite(level)?Math.max(0,Math.min(1,level!)):undefined};
    if(canStop)value.stop=()=>{if(owners.has(value))controls.current.stop?.();};
    if(phase==='listening'&&canFinish)value.finish=()=>{if(current===value)controls.current.finish?.();};
    owners.add(value);refresh();
    const clear=()=>remove(value);
    const timer=value.stop?undefined:setTimeout(clear,phase==='failed'?6000:3000);
    return ()=>{clearTimeout(timer);clear();};
  },[phase,level,canStop,canFinish]);
}

export function ActivityIsland({active,children}:{active:boolean;children:ReactNode}){
  const item=useSyncExternalStore(subscribe,()=>current);
  const [open,setOpen]=useState(false);
  useEffect(()=>{if(!active||!item)setOpen(false);},[active,!!item]);
  if(!active||!item)return <>{children}</>;
  const [title,detail]=info[item.phase];
  const tint=item.phase==='failed'?'#FFB761':item.phase==='done'?'#65EBBC':'#76DFFF';
  return <View style={{alignItems:'center'}}>
    <View style={[s.shell,open&&s.expanded]}>
      <Pressable testID="arrow-island" accessibilityRole="button" accessibilityLabel={'Arrow, '+title}
        accessibilityState={{expanded:open}} onPress={()=>setOpen(!open)} style={s.row}>
        <Text style={{color:tint,fontSize:21,fontWeight:'900'}}>↗</Text>
        <Text style={s.title} accessibilityLiveRegion="polite">{title}</Text>
        {item.phase==='listening'?<View style={{flexDirection:'row',alignItems:'center',gap:3}}>
          {[.4,.75,1,.75,.4].map((n,i)=><View key={i} style={{width:3,borderRadius:2,backgroundColor:tint,height:4+18*n*(item.level??0)}}/>)}
        </View>:item.stop?<ActivityIndicator size="small" color={tint}/>:<Text style={{color:tint,fontWeight:'800'}}>{item.phase==='failed'?'!':item.phase==='done'?'✓':'■'}</Text>}
      </Pressable>
      {open&&<>
        <Text style={s.detail}>{detail}</Text>
        <View style={s.row}>
          {item.finish&&<Pressable accessibilityRole="button" onPress={item.finish} style={s.action}><Text style={s.title}>Finish</Text></Pressable>}
          <Pressable accessibilityRole="button" style={s.action} onPress={()=>{if(current===item){if(item.stop)item.stop();else remove(item);}}}>
            <Text style={[s.title,{color:item.stop?'#FFACAB':tint}]}>{item.stop?'Stop':'Dismiss'}</Text>
          </Pressable>
        </View>
      </>}
    </View>
  </View>;
}
const s=StyleSheet.create({
  shell:{borderRadius:26,backgroundColor:'#080B12',paddingHorizontal:18,maxWidth:'100%'},
  expanded:{width:'100%',paddingBottom:6},
  row:{minHeight:48,flexDirection:'row',gap:12,alignItems:'center',justifyContent:'center'},
  title:{color:'white',fontSize:15,fontWeight:'700',flexShrink:1},
  detail:{color:'#CBD2DF',textAlign:'center',fontSize:14,lineHeight:19},
  action:{minHeight:48,justifyContent:'center',paddingHorizontal:18},
});
