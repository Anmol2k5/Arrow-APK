import { useArrowTheme } from './arrowTheme';
import * as SecureStore from 'expo-secure-store';
import { useEffect, useMemo, useRef, useState } from 'react';
import { Alert, AppState, Platform, Pressable, StyleSheet, Text, TextInput, View } from 'react-native';
import { AssistantVoice } from './AssistantVoice';
import { calculateOffline } from './offlineArithmetic';
import { WORKFLOW_KEY, builtInRecipes, opLabel, operations, validRecipe, advanceWorkflow, startWorkflow,
  createWorkflowStore, MAX_INPUT, MAX_STEPS, MAX_WORKFLOWS, WorkflowError, type Entry, type Recipe, type Run, type Shelf } from './localWorkflowCore';

const storage = createWorkflowStore({
  read:()=>SecureStore.getItemAsync(WORKFLOW_KEY),
  write:s=>SecureStore.setItemAsync(WORKFLOW_KEY,s,{keychainAccessible:SecureStore.WHEN_UNLOCKED_THIS_DEVICE_ONLY}),
  erase:()=>SecureStore.deleteItemAsync(WORKFLOW_KEY),
});
type Editor={recipe:Recipe; id?:number; revision?:number};
const copyRecipe=(r:Recipe):Recipe=>({title:r.title,scope:'arrow_only',steps:[...r.steps]});
function Button({title, disabled, onPress}: {title:string; disabled?:boolean; onPress():void}) {
  const {colors}=useArrowTheme(),s=useMemo(()=>makeStyles(colors),[colors]);
  return <Pressable accessibilityRole="button" disabled={disabled} accessibilityState={{disabled:!!disabled}}
    onPress={onPress} style={[s.btn,disabled&&s.dim]}><Text style={s.btnText}>{title}</Text></Pressable>;
}
const explain=(r:Recipe)=>r.steps.map(op=>opLabel[op]).join(' → ');
const message=(e:unknown)=>e instanceof WorkflowError?e.message:'Could not access workflows on this device.';

export function LocalWorkflowShelf({active,canLoad,onLoadDraft}:{active:boolean;canLoad:boolean;onLoadDraft(s:string):void}) {
  const {colors}=useArrowTheme(),s=useMemo(()=>makeStyles(colors),[colors]);
  const [opened,setOpened]=useState(false),[shelf,setShelf]=useState<Shelf|null>(null);
  const [editor,setEditor]=useState<Editor|null>(null),[reviewSave,setReviewSave]=useState(false);
  const [chosen,setChosen]=useState<Recipe|null>(null),[input,setInput]=useState(''),[run,setRun]=useState<Run|null>(null);
  const [voice,setVoice]=useState(false),[busy,setBusy]=useState(false),[error,setError]=useState('');
  const gen=useRef(0),shown=useRef(false),locked=useRef(false),liveRun=useRef<Run|null>(null),currentActive=useRef(active);
  currentActive.current=active;
  const foreground=()=>currentActive.current&&shown.current&&AppState.currentState==='active';
  function resetRun(){liveRun.current=null;setRun(null);setChosen(null);setInput('');setVoice(false);}
  function hide(){gen.current++;shown.current=false;setOpened(false);resetRun();setEditor(null);setReviewSave(false);setError('');setShelf(null);}
  useEffect(()=>{const sub=AppState.addEventListener('change',v=>{if(v!=='active')hide();});
    return ()=>{sub.remove();gen.current++;shown.current=false;liveRun.current=null;};},[]);
  useEffect(()=>{if(!active)hide();},[active]);
  async function persist(op:()=>Promise<Shelf>,done?:()=>void){
    if(!foreground()||locked.current)return;
    const g=gen.current;locked.current=true;setBusy(true);setError('');
    try{if(!await SecureStore.isAvailableAsync())throw new WorkflowError('Encrypted storage is unavailable. Built-ins still work.');
      if(g!==gen.current||!foreground())return;const n=await op();if(g===gen.current&&foreground()){setShelf(n);done?.();}}
    catch(e){if(g===gen.current&&foreground())setError(message(e));}
    finally{locked.current=false;if(foreground())setBusy(false);}
  }
  function open(){if(!currentActive.current||AppState.currentState!=='active')return;
    shown.current=true;setOpened(true);setBusy(locked.current);void persist(storage.load);}
  function prepareRecipe(r:Recipe){if(!foreground())return;resetRun();setEditor(null);setError('');setChosen(copyRecipe(r));}
  function edit(r:Recipe,e?:Entry){if(!foreground())return;resetRun();setError('');setReviewSave(false);
    setEditor({recipe:copyRecipe(r),...(e?{id:e.id,revision:e.revision}:{})});}
  function review(){if(!editor)return;try{const recipe=validRecipe(editor.recipe);setEditor({...editor,recipe});setReviewSave(true);setError('');}
    catch(e){setError(message(e));}}
  function save(){if(!editor||!reviewSave)return;
    const mutation=editor.id&&editor.revision?{kind:'edit' as const,id:editor.id,revision:editor.revision,recipe:editor.recipe}:
      {kind:'create' as const,recipe:editor.recipe};
    void persist(()=>storage.change(mutation),()=>{setEditor(null);setReviewSave(false);});}
  function deleteEntry(e?:Entry){if(!foreground())return;const g=gen.current;
    Alert.alert(e?'Delete this workflow?':'Erase all saved workflows?',e?e.title:'Only your saved workflows are removed. Built-in workflows and prompt skills remain.',
      [{text:'Keep',style:'cancel'},{text:'Delete',style:'destructive',onPress:()=>{if(g!==gen.current)return;
        void persist(e?()=>storage.change({kind:'delete',id:e.id,revision:e.revision}):storage.erase,()=>{setEditor(null);resetRun();});}}]);}
  function start(){if(!chosen||!foreground())return;try{const r=startWorkflow(chosen,input);liveRun.current=r;setRun(r);setVoice(false);setError('');}
    catch(e){setError(message(e));}}
  function next(){if(!foreground()||!run||liveRun.current!==run)return;
    try{const r=advanceWorkflow(run,calculateOffline);liveRun.current=r;setRun(r);setError('');}catch(e){setError(message(e));}}
  function handoff(){if(!foreground()||!run||liveRun.current!==run||run.step!==run.recipe.steps.length||run.result!=='draft'||!canLoad)return;
    const text=run.output;resetRun();onLoadDraft(text);}
  const full=(shelf?.entries.length??0)>=MAX_WORKFLOWS;
  function row(r:Recipe,e?:Entry){return <View key={e?'saved'+e.id:'builtin'+r.title} style={s.card}>
    <Text style={s.h}>{e?.favorite?'★ ':''}{r.title}</Text><Text style={s.body}>{explain(r)}</Text>
    <View style={s.row}><Button title={'Open '+r.title} onPress={()=>prepareRecipe(r)} />
      <Button title={e?'Duplicate':'Use as template'} disabled={busy||!shelf||full} onPress={()=>edit(r)} />
      {e&&<><Button title="Edit steps" disabled={busy} onPress={()=>edit(r,e)} />
        <Button title={e.favorite?'Unfavorite':'Favorite'} disabled={busy} onPress={()=>void persist(()=>storage.change({kind:'favorite',id:e.id,revision:e.revision,on:!e.favorite}))} />
        <Button title="Delete" disabled={busy} onPress={()=>deleteEntry(e)} /></>}</View>
  </View>;}
  return <View style={s.section}><Text accessibilityRole="header" style={s.h}>Step-by-step workflows</Text>
    <Text style={s.body}>Calculate or transform text here, or prepare a draft for Chat. Every step needs your tap. Workflows never open another app or send a message.</Text>
    <Button title={opened?'Close workflows':'Browse workflows'} onPress={opened?hide:open} />
    {opened&&<>
      {!chosen&&!editor&&<>
        <Text style={s.h}>Ready to use</Text>{builtInRecipes.map(r=>row(r))}
        <Text style={s.h}>My workflows</Text><Text style={s.body}>Only names and chosen steps are saved, not task inputs, transcripts or results.</Text>
        <Button title="Create a workflow" disabled={!shelf||busy||full} onPress={()=>edit({title:'',scope:'arrow_only',steps:[]})}/>
        {[...(shelf?.entries??[])].sort((a,b)=>Number(b.favorite)-Number(a.favorite)).map(e=>row(e,e))}
        {!busy&&!shelf&&<Button title="Reload saved workflows" onPress={()=>void persist(storage.load)} />}
        {!busy&&(!!shelf?.entries.length||(!shelf&&!!error))&&<Button title="Erase saved workflows" onPress={()=>deleteEntry()} />}
      </>}
      {editor&&<View style={s.card}><Text style={s.h}>{reviewSave?'Review workflow':'Workflow editor'}</Text>
        <Text style={s.body}>Allowed app: Arrow only. Input is typed or dictated when you run it; no input is saved.</Text>
        {reviewSave?<Text style={s.h}>{editor.recipe.title}</Text>:<TextInput accessibilityLabel="Workflow title" maxLength={60} value={editor.recipe.title} style={s.input}
          onChangeText={title=>setEditor({...editor,recipe:{...editor.recipe,title}})} />}
        <Text style={s.body}>{explain(editor.recipe)||'Choose at least one step.'}</Text>
        {!reviewSave&&<><View style={s.row}>{operations.map(op=><Button key={op} title={'Add '+opLabel[op]} disabled={editor.recipe.steps.length>=MAX_STEPS}
          onPress={()=>setEditor({...editor,recipe:{...editor.recipe,steps:[...editor.recipe.steps,op]}})} />)}</View>
          <Button title="Remove last step" disabled={!editor.recipe.steps.length} onPress={()=>setEditor({...editor,recipe:{...editor.recipe,steps:editor.recipe.steps.slice(0,-1)}})} /></>}
        <View style={s.row}><Button title={reviewSave?'Save reviewed workflow':'Review steps'} disabled={busy} onPress={reviewSave?save:review}/>
          {reviewSave&&<Button title="Edit review" disabled={busy} onPress={()=>setReviewSave(false)} />}
          <Button title="Cancel editing" disabled={busy} onPress={()=>{setEditor(null);setError('');}}/></View></View>}
      {chosen&&<View style={s.card}><Text style={s.h}>{chosen.title}</Text><Text style={s.body}>{explain(chosen)}</Text>
        {!run?<><TextInput value={input} accessibilityLabel="Workflow input" maxLength={MAX_INPUT} multiline
          style={s.input} placeholder="Type the material this workflow should use" placeholderTextColor={colors.muted} autoComplete="off" importantForAutofill="no"
          onChangeText={setInput} />
          {Platform.OS==='android'&&Number(Platform.Version)>=33&&<Button title={voice?'Hide dictation':'Dictate workflow input'}
            onPress={()=>setVoice(!voice)}/>}
          {voice&&<AssistantVoice active={active&&opened&&voice} sessionAllowed={false} reply="" onTranscript={text=>{
            if(foreground()&&!liveRun.current&&text.length<=MAX_INPUT)setInput(text);
            else if(foreground()&&text.length>MAX_INPUT)setError('Dictation was too long. Try a shorter input.');}} />}
          <Button title="Review input and start" onPress={start} disabled={!input.trim()} /></>:
          <><Text accessibilityLiveRegion="polite" style={s.h}>{run.step===run.recipe.steps.length?'Finished':('Step '+(run.step+1)+' of '+run.recipe.steps.length+': '+opLabel[run.recipe.steps[run.step]])}</Text>
          <Text selectable style={s.body}>{run.output}</Text>
          {run.step<run.recipe.steps.length?<Button title={'Apply: '+opLabel[run.recipe.steps[run.step]]} onPress={next}/>:
            run.result==='draft'?<><Text style={s.body}>Review the exact text above. No model has received it. Chat will still ask you to Send.</Text>
              <Button title="Open as editable chat draft" disabled={!canLoad} onPress={handoff}/></>:<Text style={s.body}>Computed locally. Nothing was sent or saved.</Text>}</>}
        <Button title={run&&run.step===run.recipe.steps.length?'Done':'Cancel workflow'} onPress={()=>{resetRun();setError('');}} />
      </View>}
      {!!error&&<Text accessibilityLiveRegion="polite" style={s.error}>{error}</Text>}
    </>}
  </View>;
}
const makeStyles=(c:ReturnType<typeof useArrowTheme>['colors'])=>StyleSheet.create({section:{padding:12,gap:9,borderWidth:1,borderColor:c.border,borderRadius:13,backgroundColor:c.paper},
  card:{padding:10,gap:7,borderWidth:1,borderColor:c.border,borderRadius:12},row:{flexDirection:'row',flexWrap:'wrap',gap:7},
  h:{fontWeight:'700',fontSize:15,color:c.text},body:{fontSize:14,color:c.muted},input:{minHeight:44,padding:10,color:c.text,borderWidth:1,borderRadius:10,borderColor:c.border},
  error:{color:c.error},btn:{minHeight:44,padding:9,borderRadius:10,backgroundColor:c.soft,justifyContent:'center'},btnText:{color:c.navy,fontWeight:'600'},dim:{opacity:0.55}});
