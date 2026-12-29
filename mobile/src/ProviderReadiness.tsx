import { ChatGptPlanPanel } from './ChatGptPlanPanel';
import React, {useEffect, useState} from 'react';
import {Platform} from 'react-native';
import {requireOptionalNativeModule} from 'expo';
import {TeachButton} from './TeachingControls';
import {PhoneAgentPanel} from './PhoneAgentPanel';
import { Text, View } from 'react-native';

const bridge=Platform.OS==='android'?requireOptionalNativeModule<{
  apiNavigationStatus?():Promise<string>;
  configureApiNavigation?():Promise<string>;
}>('ArrowChatGptPlan'):null;

function ApiNavigation({active,color}:{active:boolean;color:string}){
  const [label,setLabel]=useState(''),[busy,setBusy]=useState(false),[error,setError]=useState(false);
  useEffect(()=>{
    let current=true;
    if(active&&!busy)void bridge?.apiNavigationStatus?.().then(value=>{if(current)setLabel(value);}).catch(()=>{if(current)setLabel('');});
    return ()=>{current=false;};
  },[active,busy]);
  if(!bridge?.configureApiNavigation)return null;
  async function configure(){
    if(!active||busy||!bridge?.configureApiNavigation)return;
    setBusy(true);setError(false);
    try{setLabel(await bridge.configureApiNavigation());}
    catch{setError(true);}
    finally{setBusy(false);}
  }
  return <View style={{gap:6}}>
    <TeachButton label={label?'Manage navigation key':'Use an API key for phone navigation'} disabled={busy} onPress={()=>void configure()}/>
    {error&&<Text style={{color}}>Close any active sign-in and try again.</Text>}
    {!!label&&<PhoneAgentPanel key={label} active={active} discoveryModel={label}/>}
  </View>;
}

export function ProviderReadiness({ active, color = '#9da7b7' }: { active:boolean; color?: string }) {
  return (
    <View accessibilityLabel="Account and model access">
      <Text style={{ color }}>
        Arrow works as a guest. Drawing and saved local content do not require an account.
      </Text>
      <Text style={{ color }}>
        Cloud replies require a configured model connection. Local Gemini Nano requires a supported device.
      </Text>
      <Text style={{ color }}>
        Arrow account sign-in is separate from model access. A relay does not connect your ChatGPT subscription.
      </Text>
      <ApiNavigation active={active} color={color} />
      <ChatGptPlanPanel active={active} />
    </View>
  );
}
