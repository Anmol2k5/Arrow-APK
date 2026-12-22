import {useState} from 'react';
import {Text,TextInput,View} from 'react-native';
import {useArrowTheme} from './arrowTheme';
import {DrawingBoard} from './DrawingBoard';
import {DRAWING_COLORS,drawingDurationMs,type DrawingColor,type DrawingScene} from './drawingScene';
import {editScene,type Edit} from './sceneEdits';
import {TeachButton} from './TeachingControls';

export function SceneEditor({original,caption,save,cancel}:{original:DrawingScene;caption:string;save:(scene:DrawingScene)=>boolean;cancel:()=>void}){
  const {colors:c}=useArrowTheme();
  const [history,setHistory]=useState([original]),[pos,setPos]=useState(0),[index,select]=useState(0);
  const [label,rename]=useState<string|null>(null);
  const [error,warn]=useState('');
  const scene=history[pos],item=scene.elements[Math.min(index,scene.elements.length-1)];
  const row={flexDirection:'row' as const,flexWrap:'wrap' as const,gap:6};
  function apply(edit:Edit){
    const draft=label===null?scene:editScene(scene,item.id,{text:label},caption);
    const next=draft&&editScene(draft,item.id,edit,caption);
    if(!next){warn('Edit outside drawing limits. Keep objects inside the canvas and labels nonempty.');return;}
    const updated=[...history.slice(0,pos+1),next].slice(-32);
    rename(null);setHistory(updated);setPos(updated.length-1);warn('');
  }
  return <View style={{gap:10}}>
    <Text accessibilityRole="header" style={{color:c.text}}>Edit diagram objects</Text>
    <DrawingBoard scene={scene} timeMs={drawingDurationMs(scene)}/>
    <View style={row}>{scene.elements.map((e,i)=><TeachButton key={e.id} disabled={label!==null} selected={e===item}
      label={e.kind+' · '+e.id} onPress={()=>{select(i);warn('');}}/>)}</View>
    {item.kind==='label'&&<TextInput value={label??item.text} maxLength={160} accessibilityLabel="Diagram label"
      style={{color:c.text,borderColor:c.muted,borderWidth:1,padding:10}} onChangeText={text=>rename(text===item.text?null:text)}/>}
    {label!==null&&<View style={row}>
      <TeachButton label="Update label" onPress={()=>apply({text:label})}/>
      <TeachButton label="Discard label change" onPress={()=>{rename(null);warn('');}}/>
    </View>}
    <View style={row}>{(['left','right','up','down','smaller','larger','remove'] as const).map(edit=>
      <TeachButton key={edit} label={edit} disabled={edit==='remove'&&scene.elements.length===1} onPress={()=>apply(edit)}/>)}</View>
    <View style={row}>{(Object.keys(DRAWING_COLORS) as DrawingColor[]).map(color=>
      <TeachButton key={color} label={color} selected={item.color===color} onPress={()=>apply({color})}/>)}</View>
    <Text style={{color:c.muted}}>{caption}</Text>
    <TeachButton label="Time objects to narration phrases" onPress={()=>apply('sync')}/>
    <Text style={{color:c.muted}}>Retimes this step in drawing order using punctuation. Replay with narration to check timing.</Text>
    {!!error&&<Text accessibilityRole="alert" style={{color:c.error}}>{error}</Text>}
    <View style={row}>
      <TeachButton label="Undo" disabled={!pos||label!==null} onPress={()=>{setPos(pos-1);warn('');}}/>
      <TeachButton label="Redo" disabled={pos===history.length-1||label!==null} onPress={()=>{setPos(pos+1);warn('');}}/>
      <TeachButton label="Apply to copy" disabled={label!==null} primary onPress={()=>{if(!save(scene))warn('Could not apply this lesson. Check drawing and duration limits.');}}/>
      <TeachButton label="Cancel edits" onPress={cancel}/>
    </View>
  </View>;
}
