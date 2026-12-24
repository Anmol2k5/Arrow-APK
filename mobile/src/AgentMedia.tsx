import { requireOptionalNativeModule } from 'expo';
import { useState } from 'react';
import { AppState, Platform, Pressable, Text, View } from 'react-native';
import { useArrowTheme } from './arrowTheme';

const guide=Platform.OS==='android' && Number(Platform.Version)>=29
  ? requireOptionalNativeModule<{openAgentMedia():Promise<void>}>('ArrowPhoneGuide') : null;

export function AgentMedia({active}:{active:boolean}){
  const {colors:c}=useArrowTheme();
  const [error,setError]=useState(false);
  if(!active||!guide?.openAgentMedia)return null;
  return <View style={{backgroundColor:c.paper,borderColor:c.border,borderWidth:1,borderRadius:18,padding:16,gap:10}}>
    <Text accessibilityRole="header" style={{fontWeight:'700',fontSize:18,color:c.text}}>Camera &amp; photos</Text>
    <Text style={{color:c.muted}}>Use the front or rear camera, or choose one photo. Review a JPEG copy before saving or sharing it.</Text>
    <Pressable accessibilityRole="button" onPress={()=>{
      if(AppState.currentState!=='active')return;
      setError(false);
      void guide.openAgentMedia().catch(()=>setError(true));
    }} style={{backgroundColor:c.soft,padding:14,borderRadius:12}}>
      <Text style={{textAlign:'center',fontWeight:'700',color:c.navy}}>Open camera and photos</Text>
    </Pressable>
    {error&&<Text style={{color:c.error}}>Could not open the photo review. Try again with Arrow in focus.</Text>}
  </View>;
}
