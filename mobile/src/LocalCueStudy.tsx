import {Text,View} from 'react-native';
import {useRef,useState} from 'react';
import {TeachButton} from './TeachingControls';
import {useArrowTheme} from './arrowTheme';
import {cueRange,cueRecallChoices,studyGap,type CueStudy} from './videoCueStudy';

/** In-picker recall only. The parent owns the source, focus/Stop and monotonic expiry. */
export function LocalCueStudy({sheet,owns,close}:{sheet:CueStudy;owns():boolean;close():void}){
  const [at,setAt]=useState(0),[quiz,setQuiz]=useState(false),[answer,setAnswer]=useState<number|null>(null);
  const revision=useRef(0),ticket=revision.current;
  const valid=()=>owns()&&ticket===revision.current;
  const step=sheet[at],{colors:c}=useArrowTheme();
  if(!step)return null;
  const gap=studyGap(sheet,at),choices=cueRecallChoices(sheet,at);
  function move(index:number){if(!valid()||index<0||index>=sheet.length)return;
    revision.current++;setAt(index);setQuiz(false);setAnswer(null);}
  return <View style={{gap:8}}>
    <Text accessibilityRole="header" style={{color:c.text}}>Local subtitle study · {at+1}/{sheet.length}</Text>
    <Text style={{color:c.muted}}>Only the cues you kept, ordered by their supplied timestamps. These are not a recording or an explanation of unseen footage.</Text>
    {quiz?<><Text selectable style={{color:c.text}}>When was this supplied line shown? “{step.text}”</Text>
      {choices.map(i=><TeachButton key={i} label={cueRange(sheet[i])} disabled={answer!==null}
        onPress={()=>{if(valid()&&answer===null){revision.current++;setAnswer(i);}}}/>)}
      {answer!==null&&<Text accessibilityLiveRegion="polite" style={{color:c.text}}>{answer===at?'Correct.':'Not that cue.'} The supplied subtitle pairs this line with {cueRange(step)}.</Text>}
      <TeachButton label="Back to cue timeline" onPress={()=>{if(valid()){revision.current++;setQuiz(false);setAnswer(null);}}}/>
    </>:<><Text selectable style={{color:c.text}}>{cueRange(step)}: {step.text}</Text>
      {gap!==null&&<Text style={{color:c.muted}}>{gap===0?'This cue starts when the previous kept cue ends.':
        (gap/1000)+' s between the kept cues. Content in that interval is unknown here.'}</Text>}
      {choices.length>0?<TeachButton label="Test my recall of this cue" onPress={()=>{if(valid()){revision.current++;setQuiz(true);setAnswer(null);}}}/>:
        <Text style={{color:c.muted}}>A time quiz needs two kept cues and a line with one distinct timestamp.</Text>}
    </>}
    <TeachButton label="Previous kept cue" disabled={at===0} onPress={()=>move(at-1)}/>
    <TeachButton label="Next kept cue" disabled={at===sheet.length-1} onPress={()=>move(at+1)}/>
    <TeachButton label="Close local study" onPress={()=>{if(valid()){revision.current++;close();}}}/>
  </View>;
}
