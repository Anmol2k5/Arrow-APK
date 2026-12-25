import { useEffect, useRef, useState } from 'react';
import { Text, TextInput, View } from 'react-native';
import { useArrowTheme } from './arrowTheme';
import { AssistantVoice } from './AssistantVoice';
import { DrawingBoard, DrawingDescription } from './DrawingBoard';
import { drawingDurationMs, type DrawingScene } from './drawingScene';
import { TeachButton } from './TeachingControls';
import { MAX_SKETCH_COMMAND, isCurrentSketchEdit, prepareSketchEdit, type SketchEditReview } from './SketchCore';
import { useSketchForeground } from './SketchForeground';
import { useAssistantStopParticipant } from './assistantStop';

export function SketchVoiceEditPanel({active,scene,selectedId,onApply}:{
  active:boolean;scene:DrawingScene;selectedId:string|null;onApply:(scene:DrawingScene,nextId:string|null)=>void;
}){
  const {colors:c}=useArrowTheme();
  const [draft,setDraft]=useState(''),latest=useRef('');
  const [review,setReview]=useState<SketchEditReview|null>(null),approved=useRef<SketchEditReview|null>(null);
  const [notice,setNotice]=useState('');
  const owner=useRef({scene,id:selectedId,revision:0});
  if(owner.current.scene!==scene||owner.current.id!==selectedId)owner.current={scene,id:selectedId,revision:owner.current.revision+1};
  const snapshot=owner.current;
  function revoke(){latest.current='';approved.current=null;setDraft('');setReview(null);setNotice('');}
  const fg=useSketchForeground(active,revoke);
  useAssistantStopParticipant(active,revoke);
  useEffect(()=>{revoke();},[scene,selectedId]);
  const selected=scene.elements.find(e=>e.id===selectedId);
  function edit(text:string){
    if(!fg.owns()||snapshot!==owner.current)return;
    approved.current=null;latest.current=text.slice(0,MAX_SKETCH_COMMAND).replace(/[\uD800-\uDBFF]$/u,'');
    setDraft(latest.current);setReview(null);setNotice('');
  }
  function prepare(){
    if(!fg.owns()||snapshot!==owner.current)return;
    try{
      const checked=prepareSketchEdit(scene,selectedId,latest.current);
      approved.current=checked;setReview(checked);setNotice('');
    }catch(e){setNotice(e instanceof Error?e.message:'Edit not available.');}
  }
  function apply(value:SketchEditReview){
    if(value!==approved.current||!isCurrentSketchEdit(value,owner.current.scene,owner.current.id,fg.owns()))return;
    revoke();onApply(value.result,value.nextId);
  }
  if(!active)return null;
  const currentReview=isCurrentSketchEdit(review,scene,selectedId,fg.ready)?review:null;
  return <View style={{gap:8}}>
    <Text accessibilityRole="header" style={{fontWeight:'700',color:c.text}}>Draw or edit by voice</Text>
    <Text style={{color:c.muted}}>Try “Draw a car”, “Add another wheel”, or “Draw a circle on the left then draw a box on the right”.</Text>
    <Text style={{color:c.muted}}>{selected?'Selected '+selected.kind+' · '+selected.id+'. ':''}Try “make it red” or “इसे बड़ा करो”. Arrows move independently.</Text>
      {!currentReview?<AssistantVoice key={snapshot.revision} active={fg.ready} reply="" dictationOnly onTranscript={text=>{
        if(!fg.owns()||snapshot!==owner.current||!text.trim())return;
        if(text.length>MAX_SKETCH_COMMAND){revoke();setNotice('Try a shorter drawing command.');return;}
        edit(text);
        prepare();
      }}/>:null}
      <TextInput accessibilityLabel="Sketch edit command" value={draft} onChangeText={edit} maxLength={MAX_SKETCH_COMMAND}
        placeholder="e.g. make it blue" placeholderTextColor={c.muted} style={{minHeight:44,paddingHorizontal:10,color:c.text,
          borderWidth:1,borderColor:c.border,borderRadius:10}}/>
      {currentReview?<>
        <Text accessibilityLiveRegion="polite" style={{color:c.text}}>{currentReview.summary} Preview only.</Text>
        <DrawingBoard scene={currentReview.result} timeMs={drawingDurationMs(currentReview.result)}/>
        <DrawingDescription scene={currentReview.result} timeMs={drawingDurationMs(currentReview.result)}/>
        <TeachButton label="Apply reviewed sketch edit" primary onPress={()=>apply(currentReview)}/>
        <TeachButton label="Cancel sketch edit" onPress={revoke}/>
      </>:<TeachButton label="Review sketch edit" disabled={!fg.ready||!draft.trim()} onPress={prepare}/>}
      {!!notice&&<Text accessibilityLiveRegion="polite" style={{color:c.error}}>{notice}</Text>}

  </View>;
}
