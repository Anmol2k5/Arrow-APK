import {useEffect, useRef, useState} from 'react';
import {AppState, Pressable, Text, TextInput, View} from 'react-native';
import {requireOptionalNativeModule} from 'expo';
import {streamAssistantChat, type AssistantProvider} from './assistantTransport';
import {parseSequence, sequencePrompt, type RouteDraft} from './appSequence';
import {useArrowTheme} from './arrowTheme';

type Relay={endpoint:string;token:string;provider:AssistantProvider};
type Native={
  reviewAppSequence(rows:string[]):Promise<boolean>;
  addListener(name:'onAssistantEmergencyStop',listener:()=>void):{remove():void};
};
const bridge=requireOptionalNativeModule<Native>('ArrowPhoneGuide');

export function AppSequencePanel({relay,close}:{relay:Relay;close:()=>void}){
  const {colors}=useArrowTheme();
  const [goal,setGoal]=useState(''), [draft,setDraft]=useState<RouteDraft|null>(null);
  const [message,setMessage]=useState(''), [busy,setBusy]=useState(false);
  const owner=useRef<AbortController|null>(null);
  const current=useRef<RouteDraft|null>(null);
  function reset(){
    owner.current?.abort();owner.current=null;current.current=null;
    setBusy(false);setDraft(null);setMessage('');
  }
  useEffect(()=>{
    const stop=()=>{reset();setGoal('');};
    stop();
    const sub=AppState.addEventListener('change',state=>{if(state!=='active')stop();});
    const blur=AppState.addEventListener('blur',stop);
    const emergency=bridge?.addListener?.('onAssistantEmergencyStop',stop);
    return ()=>{sub.remove();blur.remove();emergency?.remove();owner.current?.abort();owner.current=null;current.current=null;};
  },[relay.endpoint,relay.token,relay.provider]);
  async function plan(){
    if(owner.current||AppState.currentState!=='active')return;
    const request=new AbortController();
    owner.current=request;setBusy(true);setMessage('');
    try{
      const content=sequencePrompt(goal);
      if(content.includes(relay.token))throw Error();
      const text=await streamAssistantChat({...relay,messages:[{role:'user',content}],signal:request.signal,timeoutMs:18000});
      if(owner.current!==request||AppState.currentState!=='active')return;
      const result=parseSequence(goal,text);
      if(!result)throw Error();
      current.current=result;setDraft(result);
    }catch{
      if(owner.current===request)setMessage('No valid plan. Check your relay or try two named apps and a public topic.');
    }finally{if(owner.current===request){owner.current=null;setBusy(false);}}
  }
  async function review(route:RouteDraft){
    if(current.current!==route||AppState.currentState!=='active')return;
    reset();
    const accepted=await bridge?.reviewAppSequence?.(route.map(s=>s.app+':'+s.query)).catch(()=>false);
    setMessage(accepted?'Check Buddy for the final review or an unavailable app.':'Start Buddy with Phone Agent and local verification enabled.');
  }
  const action=(title:string,press:()=>void,disabled=false)=>
    <Pressable accessibilityRole="button" disabled={disabled} onPress={press}
      style={{backgroundColor:colors.accent,borderRadius:25,minHeight:50,alignItems:'center',justifyContent:'center',opacity:disabled?.58:1}}>
      <Text style={{color:colors.onAccent,fontWeight:'700',fontSize:16}}>{title}</Text>
    </Pressable>;
  return <View style={{gap:14,padding:18,borderRadius:22,backgroundColor:colors.paper}}>
    <Text accessibilityRole="header" style={{color:colors.text,fontWeight:'700',fontSize:23}}>Plan across apps</Text>
    <Text style={{color:colors.muted,lineHeight:21}}>Name two or three apps. Buddy will show you the steps before it starts.</Text>
    <TextInput accessibilityLabel="App sequence goal" style={{color:colors.text,borderWidth:1,borderColor:colors.border,
      backgroundColor:colors.surface,borderRadius:14,padding:14,minHeight:92,fontSize:16,textAlignVertical:'top'}}
      placeholder="Search YouTube for jazz then search Spotify for jazz" placeholderTextColor={colors.muted}
      maxLength={160} multiline value={goal} onChangeText={v=>{reset();setGoal(v);}}/>
    {draft?<>{draft.map(({app,query},i)=><View key={app} style={{backgroundColor:colors.soft,padding:14,borderRadius:14,gap:5}}>
      <Text style={{color:colors.accent,fontWeight:'700'}}>{i+1}  ·  {app}</Text>
      <Text style={{color:colors.text,fontSize:16}}>{query?'Search for '+query:'Open app'}</Text>
    </View>)}
      {action('Review on Buddy',()=>void review(draft))}</>:<>
      <Text style={{color:colors.muted,fontSize:13,lineHeight:19}}>Your goal and instructions go to {relay.provider} via {relay.endpoint}. Use public topics only.</Text>
      {action(busy?'Planning…':'Create AI plan',()=>void plan(),busy||!goal.trim())}</>}
    {!!message&&<Text accessibilityLiveRegion="polite" style={{color:colors.text}}>{message}</Text>}
    <Pressable accessibilityRole="button" style={{minHeight:48,justifyContent:'center',alignItems:'center'}} onPress={()=>{reset();close();}}>
      <Text style={{fontWeight:'600',color:colors.accent}}>{busy?'Cancel planning':'Close planner'}</Text>
    </Pressable>
  </View>;
}
