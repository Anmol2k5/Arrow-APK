import {editParts,encodeParts,localParts,type Assembly} from './parts3d';
import {ModelRequest,useCanvasPlan} from './ModelRequest';
import {useEffect,useMemo,useRef,useState} from 'react';
import {Text,View,type GestureResponderEvent} from 'react-native';
import {Surface} from './DrawingBoard';
import {UniversalCanvas,universalCanvasAvailable} from './UniversalCanvas';
import {useArrowTheme} from './arrowTheme';
import {TeachButton} from './TeachingControls';
import {highlight,type Lesson} from './voiceScenes';
import {AssistantVoice,type VoiceControls} from './AssistantVoice';
import {useSketchForeground} from './SketchForeground';
import {useIslandActivity} from './ActivityIsland';
import {advance3D,initial3D,mechanism,step3D,modelFrame,orbit,speak3D} from './scene3d';

const subjects={
  piston:['Piston','The crank turns. The connecting rod keeps its length as the piston slides up and down.'],
  gears:['Gears','Follow the white dots. The gold gear has 12 teeth. The blue one has 24 and turns half as fast in the opposite direction.'],
  spring:['Spring','The top plate compresses the spring. Watch the gaps between the six coils shrink and expand.'],
  water:['Water','Two hydrogen atoms flank the red oxygen atom at an angle of 104.5°.'],
  cube:['Cube','Six square faces meet along twelve edges. Three faces share each corner.']
} as const;
const row={flexDirection:'row' as const,flexWrap:'wrap' as const,gap:6};
type Touch={x:number;y:number;span:number};
type Start={scene:ReturnType<typeof initial3D>;assembly:Assembly|null;lesson:Lesson|null;explain:boolean};
export function Canvas3D({active,reduced,close,draft,start}:{start?:Start;draft?:string;active:boolean;reduced:boolean;close():void}){
  const {colors:c}=useArrowTheme();
  const [advanced,openAdvanced]=useState(false);
  const [scene,set]=useState(()=>start?{...start.scene,playing:!reduced&&(!start.explain||mechanism(start.scene.model))}:initial3D());
  const narrator=useRef<VoiceControls>(null);
  const [step,selectStep]=useState(0);
  const [reading,read]=useState(!!start?.explain);
  const lesson=start?.lesson;
  const lines=lesson?.steps.length??1;
  const session=useCanvasPlan();
  const [request,ask]=useState<{text:string;source?:Assembly}|null>(draft?{text:draft}:null);
  const [list,expand]=useState(false);
  const [saved,remember]=useState<Assembly|null>(null);
  const [assembly,store]=useState<Assembly|null>(start?.assembly??null);
  const packet=useMemo(()=>{
    if(!assembly)return;
    return encodeParts(lesson&&start?.explain?{...assembly,parts:highlight(lesson,step)}:assembly);
  },[assembly,lesson,start?.explain,step]);
  const custom=scene.model==='custom'&&assembly;
  const [notice,say]=useState('');
  const last=useRef<Touch|null>(null);
  const pause=()=>{read(false);narrator.current?.stop();set(s=>({...s,playing:false}));};
  const fg=useSketchForeground(active,pause);
  const running=scene.playing&&fg.ready&&!reduced;
  useIslandActivity(reading&&fg.ready?'teaching':running?'drawing':null,pause);
  useEffect(()=>{
    if(reduced){set(s=>({...s,playing:false}));return;}
    if(!running)return;
    let previous=performance.now();
    const timer=setInterval(()=>{
      const now=performance.now(),elapsed=Math.min(.1,(now-previous)/1000);
      previous=now;
      if(fg.owns())set(s=>advance3D(s,elapsed));
    },40);
    return ()=>clearInterval(timer);
  },[running,reduced]);
  function touch(event:GestureResponderEvent){
    const [a,b]=event.nativeEvent.touches;
    if(!a||!fg.owns())return;
    const next={x:a.pageX,y:a.pageY,span:b?Math.hypot(a.pageX-b.pageX,a.pageY-b.pageY):0};
    const prev=last.current;
    last.current=next;
    if(!prev)return;
    if(next.span>1&&prev.span>1)set(s=>orbit(s,0,0,next.span/prev.span));
    else if(!next.span&&!prev.span)set(s=>orbit(s,(next.x-prev.x)*.012,(next.y-prev.y)*.012));
  }
  const end=()=>{last.current=null;};
  function load(a:Assembly){
    if(assembly)remember(assembly);
    expand(false);store(a);ask(null);say('');set(initial3D('custom'));
  }
  function update(text:string){
    const changed=assembly&&editParts(assembly,text);
    if(changed){store(changed);say('');}
    else say('Choose a part number. Keep at least one part visible.');
  }
  const [title,description]=scene.model==='custom'?['Your model',
    (assembly?.parts.length===1?'One part · Try “make part one red”.':assembly?.parts.length+' parts · Try “make part one blue”.')]:subjects[scene.model];
  const caption=lesson?.steps[step]?.[0]??description;
  useEffect(()=>{
    if(!fg.ready||!reading||!Surface)return;
    let live=true;
    let timer:ReturnType<typeof setTimeout>;
    const voice=narrator.current;
    function advance(){
      if(!live||!fg.owns())return;
      if(step+1<lines)selectStep(step+1);
      else read(false);
    }
    void Promise.resolve(voice?.narrate?.(caption)).then(ok=>{
      if(!live)return;
      if(ok)advance();
      else timer=setTimeout(advance,Math.max(6000,caption.length*65));
    });
    return ()=>{live=false;clearTimeout(timer);voice?.stop();};
  },[fg.ready,reading,caption,step,lines]);
  if(advanced)return <UniversalCanvas request="make|airplane" active={active} close={()=>openAdvanced(false)}/>;
  if(request!==null)return <ModelRequest session={session} initial={request.text} source={request.source} active={active}
    close={()=>draft&&!assembly?close():ask(null)} accept={load}/>;
  if(!Surface)return <TeachButton label={start?'Close 3D':'Back to sketch'} onPress={close}/>;
  return <View style={{gap:10}}>
    {start?<Text accessibilityRole="header" style={{color:c.text,fontSize:22,fontWeight:'700'}}>{lesson?.title??(custom?'3D model':title)}</Text>:<>
    <View style={row}>
      <TeachButton label={draft?'Close 3D':'Back to sketch'} onPress={close}/>
      {universalCanvasAvailable&&<TeachButton label="Interactive 3D" onPress={()=>{pause();openAdvanced(true);}}/>}
      {session.available&&<TeachButton label="Build with AI" primary onPress={()=>{pause();ask({text:''});}}/>}
      {session.available&&custom&&<TeachButton label="Edit with AI" onPress={()=>{pause();ask({text:'',source:custom});}}/>}
      <TeachButton label="Reset view" onPress={()=>set(initial3D(scene.model))}/>
    </View>
    <View style={row}>
      {(['piston','gears','spring','water','cube'] as const).map(id=><TeachButton key={id} label={subjects[id][0]}
        selected={scene.model===id} onPress={()=>{set(initial3D(id));say('');}}/>)}
      <TeachButton label="Rocket" onPress={()=>load(localParts('show rocket')!)}/>
      {saved&&<TeachButton label="Previous model" onPress={()=>load(saved)}/>}
      {assembly&&!custom&&<TeachButton label="My model" onPress={()=>set(initial3D('custom'))}/>}
    </View>
    </>}
    <View style={{width:'100%',aspectRatio:1,borderRadius:18,overflow:'hidden',backgroundColor:'#101A30'}}
      accessible accessibilityRole="image" accessibilityLabel={(lesson?.title??title)+'. '+(start?.explain?caption:description)}
      onResponderTerminationRequest={()=>false} onStartShouldSetResponder={()=>true} onResponderGrant={e=>{end();touch(e);}}
      onResponderMove={touch} onResponderRelease={end} onResponderTerminate={end}>
      <Surface pointerEvents="none" style={{width:'100%',height:'100%'}} modelFrame={modelFrame(scene,packet)}/>
    </View>
    {start?<>

      {start.explain&&<Text style={{color:c.text,fontSize:17,lineHeight:24}}>{lines>1?(step+1)+' / '+lines+'  ·  ':''}{caption}</Text>}
      <View style={row}>
        {(reading||running)&&<TeachButton label="Stop" onPress={pause}/>}
        {start.explain&&!reading&&<TeachButton label="Replay" onPress={()=>{selectStep(0);read(true);}}/>}
        {lines>1&&start.explain&&step+1<lines&&<TeachButton label="Next" onPress={()=>selectStep(step+1)}/>}
        {!reduced&&!running&&!reading&&<TeachButton label="Play" onPress={()=>set(s=>({...s,playing:true}))}/>}
        <TeachButton label="Close" onPress={close}/>
      </View>
      <AssistantVoice ref={narrator} active={fg.ready} hidden dictationOnly reply="" onTranscript={()=>{}}/>
    </>:<>
    <Text style={{color:c.text}}>{description}</Text>
    {!!session.verified&&<Text style={{color:c.muted}}>Last valid ChatGPT reply · {session.verified}</Text>}
    {custom&&custom.parts.length>1&&<View style={row}>
      <TeachButton label={custom.spread?'Assemble':'Separate parts'} onPress={()=>update(custom.spread?'assemble':'explode')}/>
      <TeachButton label={list?'Close parts':'Inspect parts'} onPress={()=>expand(!list)}/>
      {!!custom.hidden.length&&<TeachButton label="Show all" onPress={()=>update('show all')}/>}
      {list&&custom.parts.map(([kind],i)=><TeachButton key={i} label={(custom.hidden.includes(i)?'Show ':'Hide ')+(i+1)+' '+kind}
        selected={!custom.hidden.includes(i)} onPress={()=>update((custom.hidden.includes(i)?'show':'hide')+' part '+(i+1))}/>)}
    </View>}
    <Text style={{color:c.muted}}>Drag to rotate · Pinch to zoom</Text>
    <View style={row}>
      {!reduced&&<TeachButton primary label={running?'Pause':'Play'} onPress={()=>set(s=>({...s,playing:!s.playing}))}/>}
      {mechanism(scene.model)&&<TeachButton label="Next step" onPress={()=>set(step3D)}/>}
      <TeachButton label="Rotate left" onPress={()=>set(s=>orbit(s,-Math.PI/4,0))}/>
      <TeachButton label="Rotate right" onPress={()=>set(s=>orbit(s,Math.PI/4,0))}/>
      <TeachButton label="Zoom in" onPress={()=>set(s=>orbit(s,0,0,1.25))}/>
      <TeachButton label="Zoom out" onPress={()=>set(s=>orbit(s,0,0,.8))}/>
    </View>
    <Text style={{color:c.muted}}>Try “show telescope”, “draw a gold torus” or “रॉकेट दिखाओ”.</Text>
    <AssistantVoice active={fg.ready} reply="" dictationOnly onTranscript={text=>{
      if(!fg.owns())return;
      const next=speak3D(scene,text);
      if(!next){
        if(custom&&(editParts(custom,text)||/^(?:hide |show part |make part )/i.test(text.trim()))){
          update(text);return;
        }
        const local=localParts(text);
        if(local){load(local);return;}
        if(session.available&&custom&&text.length<=320&&/^(?:add|change|edit|replace|attach|extend|remove) /i.test(text.trim())){
          pause();ask({text,source:custom});return;
        }
        if(session.available&&text.length<=320&&/^(?:draw|build|create|show|make) /i.test(text.trim())){
          pause();ask({text});return;
        }
        say('Try “show rocket”, “rotate right” or “reset view”.');return;
      }
      if(reduced&&next.playing){say('Playback is off with reduced motion.');return;}
      set(s=>speak3D(s,text)??s);say('');
    }}/>
    {!!notice&&<Text accessibilityLiveRegion="polite" style={{color:c.muted}}>{notice}</Text>}
    </>}
  </View>;
}
