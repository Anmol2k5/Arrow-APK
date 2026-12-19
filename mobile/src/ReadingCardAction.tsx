import { useEffect, useRef, useState } from 'react';
import { AppState, Platform, Pressable, StyleSheet, Text, View } from 'react-native';
import { requireOptionalNativeModule } from 'expo';
import { useArrowTheme } from './arrowTheme';

const native = Platform.OS === 'android' ? requireOptionalNativeModule<{
  openReadingCard?: (text: string) => Promise<void>;
}>('ArrowChatClipboard') : null;
type Selection = { id: number; text: string; opened: number };
const stamp = () => performance.now();
const candidate = (text: string) => text.length <= 8_000 && !!text.trim();
function Button({ title, onPress }: { title: string; onPress(): void }) {
  const { colors } = useArrowTheme();
  return <Pressable accessibilityRole="button" onPress={onPress}
    style={({ pressed })=>[s.btn,{backgroundColor:colors.soft,opacity:pressed ? 0.8 : 1}]}>
    <Text style={[s.label,{color:colors.navy}]}>{title}</Text>
  </Pressable>;
}
/** Only mounted for the exact, finished assistant message selected by a foreground user. */
export function ReadingCardAction({ id, text, active }: { id: number; text: string; active: boolean }) {
  const {colors}=useArrowTheme();
  const [selection,setSelection]=useState<Selection|null>(null);
  const [error,setError]=useState('');
  const ticket=useRef<Selection|null>(null);
  const current=useRef({id,text,active});
  current.current={id,text,active};
  function clear(){ticket.current=null;setSelection(null);setError('');}
  useEffect(()=>{
    clear();
    const sub=AppState.addEventListener('change',s=>{if(s!=='active') clear();});
    const blur=Platform.OS==='android'?AppState.addEventListener('blur',clear):null;
    return ()=>{ticket.current=null;sub.remove();blur?.remove();};
  },[id,text,active]);
  useEffect(()=>{
    if(!selection)return;
    const timer=setTimeout(()=>{if(ticket.current===selection)clear();},30_000);
    return ()=>clearTimeout(timer);
  },[selection]);
  if(!active || !native?.openReadingCard || !candidate(text))return null;
  const live=()=>current.current.active && AppState.currentState==='active';
  const open=async()=>{
    const choice=ticket.current; ticket.current=null; setSelection(null);
    if(!choice || !live() || stamp()-choice.opened>=30_000 ||
      choice.id!==current.current.id || choice.text!==current.current.text) return;
    try{await native.openReadingCard!(choice.text);}
    catch{if(live())setError('Could not open this card. Return to Chat and try a non-sensitive answer.');}
  };
  return <View style={s.group}>
    {!selection?<Button title="Reading card…" onPress={()=>{
      if(!live())return;
      const choice={id,text,opened:stamp()}; ticket.current=choice; setSelection(choice); setError('');
    }}/>:<>
      <Text style={[s.notice,{color:colors.muted}]} accessibilityLiveRegion="polite">Open only this answer in a separate Android window? It stays on this phone for up to five minutes. No other app is read or controlled.</Text>
      <View style={s.row}><Button title="Open reading card" onPress={()=>{void open();}}/><Button title="Cancel card" onPress={clear}/></View>
    </>}
    {!!error && <Text style={[s.notice,{color:colors.error}]} accessibilityLiveRegion="polite">{error}</Text>}
  </View>;
}
const s=StyleSheet.create({group:{gap:6,flexShrink:1},row:{flexDirection:'row',flexWrap:'wrap',gap:8},
  btn:{minHeight:48,justifyContent:'center',alignItems:'center',paddingVertical:9,paddingHorizontal:12,borderRadius:12},
  label:{fontSize:14,fontWeight:'700'},notice:{fontSize:14,lineHeight:20}});
