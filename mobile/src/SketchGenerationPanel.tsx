import { useEffect, useRef, useState } from 'react';
import { AccessibilityInfo, Text, TextInput, View } from 'react-native';
import { useArrowTheme } from './arrowTheme';
import { ASSISTANT_PROVIDERS, ASSISTANT_PROVIDER_LABELS } from './assistantTransport';
import { DrawingBoard, DrawingDescription } from './DrawingBoard';
import { drawingDurationMs, type DrawingScene } from './drawingScene';
import { TeachButton } from './TeachingControls';
import { prepareSketchRequest, requestGeneratedSketch, type SketchForm, type SketchReview } from './SketchCore';
import { useSketchForeground } from './SketchForeground';

const initial:SketchForm={prompt:'',relay:'',token:'',provider:'openai'};
const row={flexDirection:'row' as const,flexWrap:'wrap' as const,gap:6};
export function SketchGenerationPanel({active,onScene,onClose}:{
  active:boolean;onScene:(scene:DrawingScene)=>void;onClose:()=>void;
}){
  const {colors:c}=useArrowTheme();
  const [form,setForm]=useState(initial), latest=useRef(initial);
  const [review,setReview]=useState<SketchReview|null>(null), approved=useRef<SketchReview|null>(null);
  const [scene,setScene]=useState<DrawingScene|null>(null), result=useRef<DrawingScene|null>(null);
  const [notice,setNotice]=useState(''), [busy,setBusy]=useState(false), [cursor,setCursor]=useState(0);
  const controller=useRef<AbortController|null>(null), play=useRef<ReturnType<typeof setInterval>|null>(null);
  const reduced=useRef(true);
  function cancelFlight(){
    const prior=controller.current;controller.current=null;prior?.abort();approved.current=null;
  }
  function stopPreview(){if(play.current!==null)clearInterval(play.current);play.current=null;}
  function revoke(){
    const next={...latest.current,token:''};
    cancelFlight();stopPreview();latest.current=next;result.current=null;
    setForm(next);setReview(null);setScene(null);setBusy(false);setCursor(0);setNotice('');
  }
  const fg=useSketchForeground(active,revoke);
  useEffect(()=>{
    let mounted=true;
    const handle=AccessibilityInfo.addEventListener('reduceMotionChanged',v=>{reduced.current=v;});
    void AccessibilityInfo.isReduceMotionEnabled().then(v=>{if(mounted)reduced.current=v;}).catch(()=>{});
    return ()=>{mounted=false;handle.remove();cancelFlight();stopPreview();result.current=null;latest.current=initial;};
  },[]);
  function edit(patch:Partial<SketchForm>) {
    if(!fg.owns())return;
    cancelFlight();stopPreview();result.current=null;setScene(null);setCursor(0);
    const next={...latest.current,...patch};latest.current=next;setForm(next);setReview(null);setBusy(false);setNotice('');
  }
  function prepare(){
    if(!fg.owns()||controller.current||result.current)return;
    try{
      const r=prepareSketchRequest(latest.current);
      approved.current=r;setReview(r);setNotice('');
    }catch(e){setNotice(e instanceof Error?e.message:'Check the sketch and relay settings.');}
  }
  function animate(value:DrawingScene){
    stopPreview();
    const end=drawingDurationMs(value);
    setCursor(reduced.current?end:0);
    if(reduced.current)return;
    const start=performance.now();
    play.current=setInterval(()=>{
      if(!fg.owns()||result.current!==value){stopPreview();return;}
      const time=Math.min(end,performance.now()-start);
      setCursor(reduced.current?end:time);
      if(reduced.current||time>=end)stopPreview();
    },34);
  }
  async function send(r:SketchReview){
    if(!fg.owns()||r!==approved.current||controller.current)return;
    approved.current=null;
    const lease=new AbortController();controller.current=lease;setBusy(true);setNotice('');
    try{
      const proposed=await requestGeneratedSketch(r,lease.signal);
      if(controller.current===lease&&fg.owns()){result.current=proposed;setScene(proposed);animate(proposed);}
    }catch{if(controller.current===lease&&fg.owns())setNotice('No usable sketch came back from your selected relay. Nothing on your board changed.');}
    finally{
      if(controller.current===lease&&fg.owns()){
        controller.current=null;setReview(null);setBusy(false);
        const next={...latest.current,token:''};latest.current=next;setForm(next);
      }
    }
  }
  if(!active)return null;
  const input={color:c.text,borderColor:c.border,borderWidth:1,borderRadius:10,minHeight:44,padding:10};
  return <View style={{gap:8}}>
    <Text accessibilityRole="header" style={{fontWeight:'700',fontSize:17,color:c.text}}>Create an AI sketch</Text>
    <Text style={{color:c.muted}}>Your reviewed description and drawing instructions go only to the selected relay and provider. No board, recording, camera, or chat history is included.</Text>
    {scene ? <>
      <DrawingBoard scene={scene} timeMs={cursor}/>
      <DrawingDescription scene={scene} timeMs={cursor}/>
      <View style={row}>
        <TeachButton label="Replay sketch preview" disabled={!fg.ready} onPress={()=>{if(fg.owns()&&result.current===scene)animate(scene);}}/>
        <TeachButton label="Use this sketch" primary disabled={!fg.ready} onPress={()=>{
          if(!fg.owns()||result.current!==scene)return;
          revoke();onScene(scene);
        }}/>
      </View>
      <TeachButton label="Discard preview and edit request" onPress={()=>edit({})}/>
    </>:review ? <>
      <Text selectable style={{color:c.text}}>To: {ASSISTANT_PROVIDER_LABELS[review.provider]} via {review.endpoint}{'\n'}Relay token included for this address only.</Text>
      <Text selectable style={{color:c.muted}}>{review.message}</Text>
      <TeachButton label={busy?'Generating sketch…':'Send reviewed sketch request'} primary disabled={busy||!fg.ready} onPress={()=>void send(review)}/>
      {!busy&&<TeachButton label="Back to sketch description" onPress={()=>edit({})}/>}
    </>:<>
      <TextInput style={input} accessibilityLabel="Sketch description" placeholder="e.g. A mountain reflected in a lake" placeholderTextColor={c.muted} multiline
        maxLength={400} value={form.prompt} onChangeText={prompt=>edit({prompt})}/>
      <TextInput style={input} accessibilityLabel="Sketch relay HTTPS address" placeholder="https://your-relay" placeholderTextColor={c.muted}
        autoCapitalize="none" autoCorrect={false} autoComplete="off" keyboardType="url" maxLength={512}
        value={form.relay} onChangeText={relay=>edit({relay,token:''})}/>
      <TextInput style={input} accessibilityLabel="Sketch relay access token" placeholder="Relay token, not a provider key"
        placeholderTextColor={c.muted} secureTextEntry autoComplete="off" autoCapitalize="none" autoCorrect={false}
        importantForAutofill="no" maxLength={128} value={form.token} onChangeText={token=>edit({token})}/>
      <Text style={{color:c.text}}>Model provider</Text><View style={row}>
        {ASSISTANT_PROVIDERS.map(provider=><TeachButton key={provider} label={ASSISTANT_PROVIDER_LABELS[provider]}
          selected={form.provider===provider} onPress={()=>edit({provider})}/>)}
      </View>
      <TeachButton label="Review sketch request" primary disabled={!fg.ready||!form.prompt.trim()||!form.relay.trim()||!form.token} onPress={prepare}/>
    </>}
    {!!notice&&<Text accessibilityLiveRegion="polite" style={{color:c.error}}>{notice}</Text>}
    <TeachButton label={busy?'Stop sketch request':'Return to my drawing'} onPress={()=>{revoke();onClose();}}/>
  </View>;
}
