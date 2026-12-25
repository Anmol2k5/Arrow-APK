import {useEffect,useRef,useState} from 'react';
import {AppState,Platform,Text,TextInput,View} from 'react-native';
import {TeachButton} from './TeachingControls';
import {useArrowTheme} from './arrowTheme';
import {cueAtTime,cueTime,parseVideoExcerpts,showCueTime,type VideoExcerpt} from './approvedVideoExcerpt';

export function VideoExcerptPicker({pick,close,seek,ownsDraft}:{pick(c:VideoExcerpt):void;close():void;seek?:'previous'|'current';ownsDraft?():boolean}){
  const {colors:c}=useArrowTheme(),[draft,setDraft]=useState(''),[stamp,setStamp]=useState(''),[notice,setNotice]=useState('');
  const [cues,setCues]=useState<readonly VideoExcerpt[]>([]),[selected,setSelected]=useState(-1);
  const live=useRef(true), latest=useRef<VideoExcerpt|null>(null);
  function wipe(){latest.current=null;setCues([]);setSelected(-1);setDraft('');setStamp('');setNotice('');}
  useEffect(()=>{
    const revoke=()=>{live.current=false;wipe();close();};
    const t=setTimeout(revoke,300_000);
    const a=AppState.addEventListener('change',s=>{if(s!=='active')revoke();});
    const b=Platform.OS==='android'?AppState.addEventListener('blur',revoke):null;
    return()=>{live.current=false;latest.current=null;clearTimeout(t);a.remove();b?.remove();};
  // close is only a parent state setter; don't restart the lease on parent renders.
  },[]);
  const active=()=>ownsDraft?.()!==false&&live.current&&AppState.currentState==='active';
  function select(items:readonly VideoExcerpt[],i:number){latest.current=items[i]??null;setSelected(i);}
  function locate(){
    if(!active())return;
    latest.current=null;setSelected(-1);setCues([]);
    try{const time=cueTime(stamp);if(time===null)throw Error('Enter the playback time you observed, e.g. 1:23.500.');
      const items=parseVideoExcerpts(draft);const i=cueAtTime(items,time);
      if(i<0)throw Error('No supplied cue covers that time. Check the time or paste the missing cue.');
      if(seek==='previous'&&i===0)throw Error('No earlier supplied cue. Include the preceding subtitle to explain that part.');
      setCues(items);select(items,seek==='previous'?i-1:i);setNotice('');
    }catch(e){setNotice(e instanceof Error?e.message:'No matching subtitle cue.');}
  }
  const cue=cues[selected];const style={color:c.text,borderWidth:1,borderColor:c.border,borderRadius:9,padding:9,minHeight:44};
  return <View style={{gap:7}}>
    <Text style={{color:c.text}}>Paste captions you’re allowed to use and enter the player time yourself. Arrow does not record or watch the video.</Text>
    <TextInput accessibilityLabel="Timed subtitle excerpt" multiline maxLength={16000} value={draft} style={style}
      autoComplete="off" autoCorrect={false} placeholder={'00:10.000 --> 00:14.000\nThe rotor turns.'}
      onChangeText={v=>{if(active()){setDraft(v);setCues([]);select([],-1);setNotice('');}}}/>
    <TextInput accessibilityLabel="Observed video time" placeholder="0:12" style={style} maxLength={16} value={stamp}
      onChangeText={v=>{if(active()){setStamp(v);setCues([]);select([],-1);setNotice('');}}}/>
    <TeachButton label={seek==='previous'?'Find the preceding supplied cue locally':'Read matching cue locally'} onPress={locate}/>
    {!!notice&&<Text accessibilityLiveRegion="polite" style={{color:c.muted}}>{notice}</Text>}
    {cue&&<><Text selectable accessibilityLiveRegion="polite" style={{color:c.text}}>
      {showCueTime(cue.startMs)} – {showCueTime(cue.endMs)}: {cue.text}</Text>
      <TeachButton label="Previous supplied cue" disabled={selected<=0} onPress={()=>{if(active()&&selected>0)select(cues,selected-1);}}/>
      <TeachButton label="Next supplied cue" disabled={selected+1>=cues.length} onPress={()=>{if(active()&&selected+1<cues.length)select(cues,selected+1);}}/>
      <TeachButton label="Use only this cue in lesson draft" onPress={()=>{if(active()&&latest.current===cue){live.current=false;wipe();pick(cue);}}}/></>}
    <TeachButton label="Discard transcript" onPress={()=>{live.current=false;wipe();close();}}/>
  </View>;
}
