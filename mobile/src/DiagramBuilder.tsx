import { useState } from 'react';
import { Text, TextInput, View } from 'react-native';
import { useArrowTheme } from './arrowTheme';
import { DrawingBoard } from './DrawingBoard';
import { drawingDurationMs, type DrawingScene } from './drawingScene';
import { DIAGRAM_FORMS, DIAGRAM_KINDS, generateDiagram, type DiagramKind } from './diagramGeneration';
import { TeachButton } from './TeachingControls';
import { buildSpokenDiagram, hindiDiagram } from './teachingDiagramLocale';
import type { TeachingLesson, LessonLocale } from './teachingLesson';

export function DiagramBuilder({onInsert,buttonLabel='Insert drawing',active=true}:{onInsert(scene:DrawingScene,lesson:TeachingLesson,locale:LessonLocale):void;buttonLabel?:string;active?:boolean}){
  const {colors:c}=useArrowTheme(), [kind,setKind]=useState<DiagramKind>('linear');
  const [values,setValues]=useState(['1','0']),[result,setResult]=useState<ReturnType<typeof generateDiagram>|null>(null),[error,setError]=useState('');
  const [locale,setLocale]=useState<LessonLocale>('en-IN');
  const form=DIAGRAM_FORMS[kind];
  function select(next:DiagramKind){if(!active)return;setKind(next);setLocale('en-IN');setValues(DIAGRAM_FORMS[next].fields.map(f=>f.initial));setResult(null);setError('');}
  return <View style={{gap:8}}>
    <Text accessibilityRole="header" style={{color:c.text,fontWeight:'700'}}>Build a diagram offline</Text>
    <View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}>{DIAGRAM_KINDS.map(k=><TeachButton key={k} label={DIAGRAM_FORMS[k].title} selected={k===kind} disabled={!active} onPress={()=>select(k)} />)}</View>
    {['linear','quadratic','cubic','sine','cosine','exponential'].includes(kind)?<Text style={{color:c.muted}}>Graphs use x from −5 to 5. Coefficients are −20 to 20. Trig frequency is 0 to 3; exponential base is 0.25 to 4.</Text>:null}
    {kind==='projectile'&&<Text style={{color:c.muted}}>Level ground, constant gravity, no air resistance. Height and distance use separate scales.</Text>}
    {hindiDiagram(kind)&&<View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}>
      {(['en-IN','hi-IN'] as const).map(l=><TeachButton key={l} label={l==='hi-IN'?'हिन्दी पाठ':'English lesson'} disabled={!active} selected={l===locale} onPress={()=>{setLocale(l);setResult(null);setError('');}}/>)}
    </View>}
    {form.fields.map((f,i)=><View key={f.label} style={{gap:5}}>
      <Text style={{color:c.text}}>{f.label}</Text>
      <TextInput accessibilityLabel={f.label} editable={active} value={values[i]} onChangeText={x=>{
        setValues(prev=>prev.map((v,j)=>i===j?x:v));setResult(null);setError('');
      }} maxLength={20} autoCorrect={false} keyboardType={f.numeric?'numeric':'default'}
      style={{color:c.text,borderColor:c.border,borderWidth:1,borderRadius:10,minHeight:44,paddingHorizontal:10}}/>
    </View>)}
    <TeachButton label="Preview diagram" disabled={!active} onPress={()=>{if(active)try{setResult(buildSpokenDiagram(kind,values,locale));setError('');}catch(e){setResult(null);setError(e instanceof Error?e.message:'Couldn’t build this diagram.');}}} />
    {!!error&&<Text accessibilityLiveRegion="polite" style={{color:c.error}}>{error}</Text>}
    {result&&<>
      <View style={{aspectRatio:16/9}}><DrawingBoard scene={result.scene} timeMs={drawingDurationMs(result.scene)}/></View>
      <Text style={{color:c.text}}>{result.lesson.steps.at(-1)!.caption}</Text>
      <TeachButton label={buttonLabel} primary disabled={!active} onPress={()=>{if(active)onInsert(result.scene,result.lesson,locale);}}/>
    </>}
  </View>;
}
