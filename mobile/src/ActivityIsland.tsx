import { useEffect, useRef, useState, useSyncExternalStore, type ReactNode } from 'react';
import { ActivityIndicator, Pressable, StyleSheet, Text, View } from 'react-native';
import { createIslandActivityStore, type IslandActivity } from './islandActivityState';
import type { VoicePhase } from './assistantVoiceState';
import { requestAssistantEmergencyStop,useAssistantStopParticipant } from './assistantStop';
export { attachNativeAssistantStop,requestAssistantEmergencyStop,stopCurrentIslandActivity,useAssistantStopParticipant } from './assistantStop';

type Phase = Exclude<VoicePhase,'idle'> | 'waiting' | 'replying' | 'done' | 'failed' | 'stopped' | 'drawing' | 'teaching';
type Activity = IslandActivity<Phase>;
const info: Record<Phase,[string,string]> = {
  starting:['Preparing','Starting the on-device voice engine.'],
  listening:['Listening','The microphone is receiving your voice.'],
  processing:['Processing','Converting speech to text on this phone.'],
  speaking:['Reading aloud','Playing the reply with your installed voice.'],
  waiting:['Thinking','Waiting for the first words from your relay.'],
  replying:['Replying','New text is appearing in the conversation.'],
  done:['Reply ready','Return to Voice for your next command.'],
  failed:['Reply interrupted','Check the connection and relay settings in Voice.'],
  stopped:['Stopped','Voice activity stopped.'],
  drawing:['Drawing','Arrow is editing or generating your sketch. Stop cancels pending work.'],
  teaching:['Teaching','Arrow is preparing or playing your lesson. Stop pauses the lesson.'],
};

// Only activity metadata goes into the top bar. Never publish transcript or reply text.
const island = createIslandActivityStore<Phase>();
export function useIslandActivity(phase:Phase|null,stop?:()=>void,level?:number,finish?:()=>void,armed=!!phase){
  const controls=useRef({stop,finish});
  controls.current={stop,finish};
  const canStop=!!stop,canFinish=!!finish;
  useAssistantStopParticipant(armed&&canStop,()=>controls.current.stop?.());
  const owner=useRef({});
  useEffect(()=>{
    if(!phase)return;
    const key=owner.current;
    const value:Activity={phase};
    if(canStop)value.stop=()=>{if(island.ownsStop(key,value.stop))controls.current.stop?.();};
    if(phase==='listening'&&canFinish)value.finish=()=>{if(island.snapshot()?.finish===value.finish)controls.current.finish?.();};
    island.set(key,value);
    const clear=()=>island.remove(key);
    const timer=value.stop?undefined:setTimeout(clear,phase==='failed'?6000:3000);
    return ()=>{clearTimeout(timer);clear();};
  },[phase,canStop,canFinish]);
  useEffect(()=>{island.setLevel(owner.current,level);},[phase,level,canStop,canFinish]);
}

export function ActivityIsland({active,children}:{active:boolean;children:ReactNode}){
  const item=useSyncExternalStore(island.subscribe,island.snapshot);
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
          <Pressable accessibilityRole="button" style={s.action} onPress={()=>{if(item.stop&&island.snapshot()?.stop===item.stop)void requestAssistantEmergencyStop();else island.dismiss(item);}}>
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
