import {editParts,encodeParts,localParts,type Assembly} from './parts3d';
import {ModelRequest,useCanvasPlan} from './ModelRequest';
import {useEffect,useMemo,useRef,useState} from 'react';
import {Text,View,type GestureResponderEvent} from 'react-native';
import {Surface} from './DrawingBoard';
import {useArrowTheme} from './arrowTheme';
import {TeachButton} from './TeachingControls';
import {AssistantVoice} from './AssistantVoice';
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
export function Canvas3D({active,reduced,close}:{active:boolean;reduced:boolean;close():void}){
  const {colors:c}=useArrowTheme();
  const [scene,set]=useState(()=>initial3D());
  const session=useCanvasPlan();
  const [request,ask]=useState<{text:string;source?:Assembly}|null>(null);
  const [list,expand]=useState(false);
  const [saved,remember]=useState<Assembly|null>(null);
  const [assembly,store]=useState<Assembly|null>(null);
  const packet=useMemo(()=>assembly?encodeParts(assembly):undefined,[assembly]);
  const custom=scene.model==='custom'&&assembly;
  const [notice,say]=useState('');
  const last=useRef<Touch|null>(null);
  const pause=()=>set(s=>({...s,playing:false}));
  const fg=useSketchForeground(active,pause);
  const running=scene.playing&&fg.ready&&!reduced;
  useIslandActivity(running?'drawing':null,pause);
  useEffect(()=>{
    if(reduced){pause();return;}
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
  if(request!==null)return <ModelRequest session={session} initial={request.text} source={request.source} active={active}
    close={()=>ask(null)} accept={load}/>;
  const [title,description]=scene.model==='custom'?['Your model',
    (assembly?.parts.length===1?'One part · Try “make part one red”.':assembly?.parts.length+' parts · Try “make part one blue”.')]:subjects[scene.model];
  if(!Surface)return <TeachButton label="Back to sketch" onPress={close}/>;
  return <View style={{gap:10}}>
    <View style={row}>
      <TeachButton label="Back to sketch" onPress={close}/>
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
    <View style={{width:'100%',aspectRatio:1,borderRadius:18,overflow:'hidden',backgroundColor:'#101A30'}}
      accessible accessibilityRole="image" accessibilityLabel={title+'. '+description}
      onResponderTerminationRequest={()=>false} onStartShouldSetResponder={()=>true} onResponderGrant={e=>{end();touch(e);}}
      onResponderMove={touch} onResponderRelease={end} onResponderTerminate={end}>
      <Surface pointerEvents="none" style={{width:'100%',height:'100%'}} modelFrame={modelFrame(scene,packet)}/>
    </View>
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
  </View>;
}
