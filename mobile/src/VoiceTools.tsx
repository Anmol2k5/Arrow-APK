import {JoyridePanel} from './JoyridePanel';
import {useRef,useState,type ComponentRef} from 'react';
import {requireOptionalNativeModule} from 'expo';
import {AppState,Pressable,Text,TextInput,View} from 'react-native';
import {HandsFree} from './HandsFree';
import {ManualAppShortcuts} from './ManualAppShortcuts';
import {TaskPlanner} from './TaskPlanner';
import {useArrowTheme} from './arrowTheme';
import {assistantChatEndpoint,ASSISTANT_PROVIDER_LABELS,ASSISTANT_PROVIDERS,type AssistantProvider} from './assistantTransport';
import {RelayConnectionTest} from './RelayConnectionTest';

type Relay={endpoint:string;token:string;provider:AssistantProvider};
const voice=requireOptionalNativeModule<{openRealtimeVoice?():Promise<void>}>('ArrowLocalAssistantVoice');

export function VoiceTools({active,onReveal}:{active:boolean;onReveal:(view:ComponentRef<typeof View>)=>void}){
  const {colors:c}=useArrowTheme();
  const tasks=useRef<ComponentRef<typeof View>>(null);
  const [relay,setRelay]=useState<Relay|null>(null);
  const [editing,setEditing]=useState(false);
  const [url,setUrl]=useState(''),[token,setToken]=useState('');
  const [provider,setProvider]=useState<AssistantProvider>('openai');
  const [notice,setNotice]=useState('');
  function action(label:string,run:()=>void){
    return <Pressable accessibilityRole="button" onPress={()=>{if(active&&AppState.currentState==='active')run();}}
      style={{borderRadius:16,backgroundColor:c.soft,minHeight:48,justifyContent:'center',paddingHorizontal:16}}>
      <Text style={{color:c.accent,fontWeight:'600'}}>{label}</Text>
    </Pressable>;
  }
  function close(){setToken('');setUrl('');setEditing(false);setNotice('');}
  function save(){
    try{
      const endpoint=assistantChatEndpoint(url),secret=token.trim()||(relay?.endpoint===endpoint?relay.token:'');
      if(!/^[A-Za-z0-9_-]{32,128}$/.test(secret)||/^(sk-|AIza|gh[pousr]_|github_pat_)/.test(secret))throw Error();
      setRelay({endpoint,token:secret,provider});close();
    }catch{setNotice('Check the HTTPS relay address and relay access token.');}
  }
  const input={borderWidth:1,borderColor:c.border,color:c.text,padding:12,borderRadius:12};
  return <View style={{gap:12}}>
    <Text accessibilityRole="header" style={{fontSize:24,fontWeight:'700',color:c.text}}>Voice</Text>
    {action('Go to phone tasks',()=>{if(tasks.current)onReveal(tasks.current);})}
    <HandsFree active={active&&!editing} relay={relay} beforeStart={()=>setNotice('')}/>
    {voice?.openRealtimeVoice&&action('Open live voice setup · OpenAI',()=>{
      void voice.openRealtimeVoice?.().catch(()=>setNotice('Live voice unavailable on this device.'));
    })}
    {action(editing?'Cancel setup':relay?'Voice relay settings':'Configure optional AI relay',()=>{
      if(editing){close();return;}
      setUrl(relay?.endpoint??'');setProvider(relay?.provider??'openai');setEditing(true);
    })}
    {editing&&<>
      <Text style={{color:c.muted}}>Session only. Use your relay access token, never a model API key.</Text>
      <View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}>{ASSISTANT_PROVIDERS.map(p=>
        <View key={p}>{action((p===provider?'✓ ':'')+ASSISTANT_PROVIDER_LABELS[p],()=>setProvider(p))}</View>)}</View>
      <TextInput style={input} accessibilityLabel="HTTPS voice relay URL" autoCapitalize="none" autoCorrect={false}
        value={url} onChangeText={setUrl} placeholder="https://your-relay.example" placeholderTextColor={c.muted}/>
      <TextInput style={input} accessibilityLabel="Relay access token" autoCapitalize="none" autoCorrect={false}
        secureTextEntry importantForAutofill="no" maxLength={128} value={token} onChangeText={setToken}
        placeholder="Relay access token" placeholderTextColor={c.muted}/>
      {action('Save relay',save)}
      {relay&&action('Forget relay',()=>{setRelay(null);close();})}
    </>}
    {!!notice&&<Text accessibilityLiveRegion="polite" style={{color:c.error}}>{notice}</Text>}
    {relay&&!editing&&<RelayConnectionTest active={active} relay={relay}/>}
    <View ref={tasks} collapsable={false}><TaskPlanner active={active&&!editing} relay={relay}/></View>
    <JoyridePanel enabled={active&&!editing} beforeOpen={()=>setNotice('')}/>
    <ManualAppShortcuts active={active&&!editing}/>
  </View>;
}
