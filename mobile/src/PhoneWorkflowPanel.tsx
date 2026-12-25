import { requireOptionalNativeModule } from 'expo';
import { useEffect, useRef, useState } from 'react';
import { AppState, Platform, Pressable, StyleSheet, Text, TextInput, View } from 'react-native';
import { useArrowTheme } from './arrowTheme';
import { ASSISTANT_PROVIDERS, ASSISTANT_PROVIDER_LABELS, type AssistantProvider } from './assistantTransport';
import { parsePhoneWorkflow, describeWorkflowStep, newWorkflow, nextWorkflow, prepareWorkflowRequest, requestPhoneWorkflow,
  type WorkflowRequest, type WorkflowState, type WorkflowEvent } from './phoneWorkflow';
import { isSettingGoal, settingPage, settingTitle, type SettingGoal } from './settingGoals';
import { PHONE_REVIEW_MS, previewToken } from './phoneCommandCore';

type Launch = {
  addListener?(event:'onAssistantEmergencyStop',callback:()=>void):{remove():void};

  draftLocalSearch(goal:string):unknown;
  readBatterySaverState():Promise<unknown>;
  readScreenTimeoutMs():Promise<unknown>;
  previewPublicSearch(kind:'maps_search'|'spotify_search',query:string):Promise<unknown>;
  previewChromeSearch(query:string):Promise<unknown>;
  previewYouTubeSearch(query:string):Promise<unknown>;
  startBluetoothInspection():Promise<string>;
  finishPairingCheck(id:string,verify:boolean):Promise<unknown>;
  pickLaunchApp?():Promise<unknown>;
  previewVoiceLaunch(target:string):Promise<unknown>;
  cancelVoiceLaunch(token:string):Promise<void>;
  confirmVoiceLaunch(token:string):Promise<boolean>;
};
const launch = Platform.OS==='android'?requireOptionalNativeModule<Launch>('ArrowPhoneGuide'):null;
const empty = {goal:'',endpoint:'',token:'',provider:'openai' as AssistantProvider};
const mountedAt = () => AppState.currentState === 'active';

export function PhoneWorkflowPanel({active,initialGoal,onClose}:{
  active:boolean;initialGoal?:SettingGoal;onClose?:()=>void;
}) {
  const {colors:c}=useArrowTheme();
  const [open,setOpen]=useState(!!initialGoal), [form,setForm]=useState(empty), [review,setReview]=useState<WorkflowRequest|null>(null);
  const [working,setWorking]=useState(false), [note,setNote]=useState(''), [state,setState]=useState<WorkflowState|null>(()=>
    initialGoal?newWorkflow({title:settingTitle(initialGoal),steps:[initialGoal]},0):null);
  const alive=useRef(true), enabled=useRef(false), focus=useRef(mountedAt()), formNow=useRef(empty), consent=useRef<WorkflowRequest|null>(null);
  const current=useRef<WorkflowState|null>(state), flight=useRef<AbortController|null>(null), revision=useRef(0);
  const returning=useRef<{plan:WorkflowState;started:number;away:boolean}|null>(null);
  const [resume,setResume]=useState(0);
  enabled.current = open && active;
  const foreground = () => alive.current && enabled.current && focus.current && mountedAt();

  function cancelToken(token:string) { try { void launch?.cancelVoiceLaunch?.(token).catch(()=>{}); } catch { /* already gone */ } }
  function update(next:WorkflowState|null, consumed=false) {
    const old=current.current; current.current=next;
    if(next?.phase!=='return')returning.current=null;
    if(old?.observation && old!==next)void launch?.finishPairingCheck(old.observation,false).catch(()=>{});
    if (old?.preview && old!==next && !consumed) cancelToken(old.preview.token);
    if (alive.current) setState(next);
  }
  function change(event:WorkflowEvent) {
    const old=current.current;
    if (!old) return null;
    const next=nextWorkflow(old,event);
    if (old!==next) update(next,event.type==='confirm'&&next.phase==='dispatching');
    return next;
  }
  function revokeRequest() {
    const stop=flight.current; flight.current=null; stop?.abort();
    consent.current=null;
    if (alive.current) {setReview(null);setWorking(false);}
  }
  function wipeInputs() {formNow.current=empty;if(alive.current)setForm(empty);}
  function loseFocus(background=false) {revokeRequest();wipeInputs();change({type:background?'background':'blur'});if(alive.current)setNote('');}
  function stopAll() {revokeRequest();wipeInputs();update(null);if(alive.current)setNote('');}

  useEffect(()=>{
    alive.current=true;
    const stopped=launch?.addListener?.('onAssistantEmergencyStop',()=>{
      stopAll();
      if(alive.current && enabled.current)setNote('Phone workflow stopped. Any action already completed is unchanged.');
    });
    const sub=AppState.addEventListener('change',status=>{
      if(status!=='active')focus.current=false;
      if(status==='background'&&returning.current)returning.current.away=true;
      if (status!=='active') loseFocus(true);
      else setResume(n=>n+1);
    });
    const blur=AppState.addEventListener('blur',()=>{focus.current=false;loseFocus();});
    const gained=AppState.addEventListener('focus',()=>{focus.current=true;setResume(n=>n+1);});
    return ()=>{alive.current=false;stopAll();stopped?.remove();sub.remove();blur.remove();gained.remove();};
  },[]);
  useEffect(()=>{if(!active)loseFocus();},[active]);
  useEffect(()=>{
    if(state?.phase!=='review'||state.at===undefined)return;
    const timer=setTimeout(()=>{if(current.current===state){change({type:'blur'});setNote('Step preview expired. Preview the destination again.');}},
      Math.max(0,state.at+PHONE_REVIEW_MS-performance.now()));
    return ()=>clearTimeout(timer);
  },[state]);

  function edit(patch:Partial<typeof empty>) {
    if (!foreground()) return;
    revokeRequest(); const next={...formNow.current,...patch}; formNow.current=next; setForm(next);setNote('');
  }
  function localSearch() {
    if (!foreground() || current.current || flight.current) return;
    try {
      const step=launch?.draftLocalSearch(formNow.current.goal);
      const plan=parsePhoneWorkflow({version:1,title:'Search an app',steps:[step]});
      revokeRequest();wipeInputs();setNote('');
      update(newWorkflow(plan,++revision.current));
    } catch { setNote('Nothing opened. Try “YouTube par cricket highlights search karo” or “Search Maps for India Gate”. No relay was contacted.'); }
  }
  function prepareRequest() {
    if (!foreground() || flight.current || current.current) return;
    try {const r=prepareWorkflowRequest(formNow.current);consent.current=r;setReview(r);setNote('');}
    catch (e) {setNote(e instanceof Error ? e.message : 'Check the workflow request.');}
  }
  async function send(r:WorkflowRequest) {
    if (!foreground() || flight.current || consent.current!==r || current.current) return;
    consent.current=null;const abort=new AbortController();flight.current=abort;setWorking(true);setNote('');
    try {
      const plan=await requestPhoneWorkflow(r,abort.signal);
      if (foreground()&&flight.current===abort) {
        update(newWorkflow(plan,++revision.current));wipeInputs();
      }
    } catch { if(foreground()&&flight.current===abort)setNote('The selected provider did not return a supported plan, or the relay could not be reached. Nothing ran.'); }
    finally { if(flight.current===abort){flight.current=null;setWorking(false);setReview(null);} }
  }
  async function pick(plan:WorkflowState) {
    if(!foreground() || current.current!==plan || !launch?.pickLaunchApp) return;
    const picking=change({type:'pick',revision:plan.revision});
    if (!picking || picking.phase!=='picking') return;
    let raw: unknown;
    try {raw=await launch.pickLaunchApp();} catch {raw=null;}
    // Return across the chooser's own transient blur. Background, stop, and
    // replacement invalidate this exact object; a selection never auto-opens.
    if(alive.current && mountedAt() && current.current===picking)
      change({type:'chosen',revision:picking.revision,raw});
  }
  const reading=useRef(false);
  async function inspect(plan:WorkflowState) {
    if(!foreground()||current.current!==plan||!launch?.startBluetoothInspection)return;
    const started=change({type:'inspect',revision:plan.revision});
    if(!started||started.phase!=='inspecting')return;
    setNote('');
    let id:string|undefined;
    try{id=await launch.startBluetoothInspection();}catch{
      if(current.current===started)setNote('Check Android 13+ and the optional Bluetooth inspector in Arrow Settings.');
    }
    if(current.current===started)change({type:'started',revision:started.revision,id});
    else if(id)void launch.finishPairingCheck(id,false).catch(()=>{});
  }
  async function verify(plan:WorkflowState) {
    if(!foreground()||reading.current||current.current!==plan||!plan.observation)return;
    reading.current=true;
    const id=plan.observation;
    let position:unknown;
    try{position=await launch?.finishPairingCheck(id,true);}catch{position=null;}
    finally{reading.current=false;}
    if(current.current===plan)change({type:'checked',revision:plan.revision,id,position:foreground()?position:null});
  }
  async function readSetting(plan:WorkflowState) {
    if(!foreground()||current.current!==plan||!launch)return;
    const step=plan.workflow.steps[plan.index];
    if(!isSettingGoal(step))return;
    const reading=change({type:'read_setting',revision:plan.revision});
    if(!reading||reading===plan||reading.phase!=='reading_setting')return;
    let raw:unknown;
    try{
      raw=step.kind==='battery_saver'?await launch.readBatterySaverState():await launch.readScreenTimeoutMs();
    }catch{raw=null;}
    if(current.current===reading&&foreground())change({type:'setting_read',revision:reading.revision,raw});
  }
  // Consent covers a single return reading. A notification blur alone cannot
  // trigger it. Stop, changing steps and an expired handoff disarm it.
  useEffect(()=>{
    const arm=returning.current;
    if(!state||state.phase!=='return'||arm?.plan!==state||!arm.away||!foreground())return;
    const elapsed=Date.now()-arm.started;
    returning.current=null;
    if(elapsed>=0&&elapsed<120000)void readSetting(state);
  },[active,resume,state]);

  async function preview(plan:WorkflowState) {
    if (!foreground() || current.current!==plan || !launch?.previewVoiceLaunch) return;
    const step=plan.workflow.steps[plan.index];
    const target=isSettingGoal(step)?settingPage(step):step?.kind==='open_app'?step.target:step?.kind==='open_chosen_app'?plan.picked?.id:null;
    if(!target&&(!step||!('query' in step)))return;
    const checking=change({type:'prepare',revision:plan.revision});
    if (!checking || checking.phase!=='checking') return;
    setNote('');
    let raw:unknown;
    try {raw=(step.kind==='maps_search'||step.kind==='spotify_search')?await launch.previewPublicSearch(step.kind,step.query):step.kind==='chrome_search'?await launch.previewChromeSearch(step.query):step.kind==='youtube_search'?await launch.previewYouTubeSearch(step.query):await launch.previewVoiceLaunch(target!);} catch {raw=null;}
    if(!foreground() || current.current!==checking) {
      const token=previewToken(raw);if(token)cancelToken(token);return;
    }
    const next=change({type:'resolved',revision:checking.revision,raw,now:performance.now()});
    if(next?.phase!=='review'){const token=previewToken(raw);if(token)cancelToken(token);}
  }
  async function run(plan:WorkflowState) {
    if(!foreground()||current.current!==plan||plan.phase!=='review'||!plan.preview||!launch?.confirmVoiceLaunch)return;
    const token=plan.preview.token;
    const started=change({type:'confirm',revision:plan.revision,now:performance.now()});
    if(!started || started.phase!=='dispatching')return;
    if(isSettingGoal(plan.workflow.steps[plan.index])){
      returning.current={plan:started,started:Date.now(),away:false};
    }
    let accepted=false;
    try {accepted=await launch.confirmVoiceLaunch(token)===true;} catch { /* no automatic retry */ }
    if(current.current===started){
      const next=change({type:'dispatched',revision:started.revision,accepted});
      if(next?.phase==='return'&&returning.current?.plan===started)returning.current.plan=next;
    }
  }

  if(!active||!launch?.previewVoiceLaunch||!launch?.confirmVoiceLaunch||!launch?.cancelVoiceLaunch)return null;
  const tone={color:c.text}, body={color:c.muted,lineHeight:21}, hdr=[s.heading,tone];
  const input=[s.input,{color:c.text,backgroundColor:c.surface,borderColor:c.border}];
  const btn=(label:string,onPress:()=>void,options:{primary?:boolean;disabled?:boolean;selected?:boolean;key?:string}={})=>
    <Pressable key={options.key ?? label} accessibilityRole="button" accessibilityState={{disabled:!!options.disabled,selected:options.selected}}
      onPress={onPress} disabled={options.disabled} style={({pressed})=>[s.button,{backgroundColor:options.primary?c.accent:c.soft,opacity:(pressed||options.disabled) ? .65 : 1}]}>
      <Text style={{color:options.primary?c.onAccent:c.navy,fontWeight:'700',textAlign:'center'}}>{label}</Text>
    </Pressable>;
  const step=state?.workflow.steps[state.index], description=step?describeWorkflowStep(step):null;
  return <View style={[s.card,{borderColor:c.border,backgroundColor:c.paper}]}>
    <Text accessibilityRole="header" style={hdr}>{initialGoal?'Guided setting':'Plan a phone workflow'}</Text>
    {!initialGoal&&<Text style={body}>Try an offline check or ask your AI provider for steps. Review each action before it runs.</Text>}
    {!open?btn('Open phone workflow planner',()=>{if(active&&mountedAt())setOpen(true);},{primary:true}):<>
      {!state&&!review&&<>
        {btn('Try offline battery plan',()=>{
          if(!foreground()||current.current||flight.current)return;
          wipeInputs();setNote('');
          update(newWorkflow(parsePhoneWorkflow({version:1,title:'Save power',steps:[
            {kind:'screen_timeout',seconds:30},{kind:'battery_saver',enabled:true},
          ]}),++revision.current));
        })}
        {btn('Try offline Bluetooth check',()=>{
          if(!foreground()||current.current||flight.current)return;
          wipeInputs(); setNote('');
          update(newWorkflow(parsePhoneWorkflow({version:1,title:'Locate Bluetooth pairing',steps:[{kind:'find_pairing_control'}]}),++revision.current));
        })}
        <TextInput accessibilityLabel="Phone workflow goal" style={input} placeholder="e.g. Calculate 125 × 8, then open the calculator"
          placeholderTextColor={c.muted} value={form.goal} maxLength={420} onChangeText={goal=>edit({goal})}/>
        {btn('Prepare app search on this phone',localSearch,{disabled:!form.goal.trim()||!launch?.draftLocalSearch})}
        <Text style={body}>No account or AI relay needed for a supported YouTube, Chrome, Maps or Spotify search. You review the exact app and words before launch.</Text>
        <TextInput accessibilityLabel="Phone planner relay HTTPS address" style={input} placeholder="https://your-relay" keyboardType="url"
          autoCorrect={false} autoCapitalize="none" placeholderTextColor={c.muted} value={form.endpoint} maxLength={512} onChangeText={endpoint=>edit({endpoint,token:''})}/>
        <TextInput accessibilityLabel="Phone planner relay access token" style={input} placeholder="Relay token (not provider key)"
          secureTextEntry autoCorrect={false} autoCapitalize="none" autoComplete="off" importantForAutofill="no"
          placeholderTextColor={c.muted} value={form.token} maxLength={128} onChangeText={token=>edit({token})}/>
        <View style={s.row}>{ASSISTANT_PROVIDERS.map(provider=>btn(ASSISTANT_PROVIDER_LABELS[provider],()=>edit({provider}),
          {key:provider,selected:form.provider===provider,primary:form.provider===provider}))}</View>
        {btn('Review planner request',prepareRequest,{disabled:!form.goal.trim()||!form.endpoint.trim()||!form.token.trim()})}
      </>}
      {!state&&review&&<>
        <Text selectable style={tone}>To: {ASSISTANT_PROVIDER_LABELS[review.provider]} via {review.endpoint}{'\n'}Relay token: included only for this address</Text>
        <Text style={body}>No app inventory, screenshots, chat history or recordings are included. Exact prompt:</Text>
        <Text selectable style={body}>{review.prompt}</Text>
        {btn(working?'Requesting plan…':'Send reviewed planner request',()=>void send(review),{primary:true,disabled:working})}
        {!working&&btn('Back to edit planner request',()=>edit({}))}
      </>}
      {state&&<>
        <Text accessibilityRole="header" style={hdr}>Proposed workflow: {state.workflow.title}</Text>
        <Text style={body}>Review each proposed step. Only your approval can start it.</Text>
        {state.workflow.steps.map((item,index)=><Text key={index} style={index===state.index?tone:body}>
          {index+1}. {describeWorkflowStep(item).title}{index<state.index?' ✓':''}</Text>)}
        {state.phase==='done'?<Text accessibilityLiveRegion="polite" style={tone}>
          Workflow complete. Verified with Android: {state.observed.filter(x=>x==='verified').length}. Android destinations marked by you: {state.observed.filter(x=>x==='user_confirmed').length}. Completed inside Arrow: {state.observed.filter(x=>x==='local').length}.
        </Text>:description&&<View style={[s.card,{borderColor:c.border,backgroundColor:c.surface}]}>
          <Text accessibilityRole="header" style={hdr}>Step {state.index+1}: {description.title}</Text>
          <Text selectable style={body}>{description.effect}</Text>
          {isSettingGoal(step)&&<>
            {state.phase==='reading_setting'&&<Text accessibilityLiveRegion="polite" style={body}>Checking Android…</Text>}
            {state.phase==='unavailable'&&<Text style={body}>Android did not provide a usable value. Nothing was verified.</Text>}
            {state.phase==='adjust'&&<>
              <Text accessibilityLiveRegion="polite" style={tone}>{state.result}</Text>
              {btn('Preview Settings page',()=>void preview(state),{primary:true})}
            </>}
            {state.phase==='return'&&<Text style={body}>Return from Settings to check your choice. If needed, check the value manually below.</Text>}
            {['ready','adjust','return','unavailable'].includes(state.phase)&&btn(state.phase==='ready'?'Check current setting':'Check setting again',()=>void readSetting(state),{primary:state.phase!=='adjust'})}
          </>}
          {state.phase==='ready'&&!isSettingGoal(step)&&(step?.kind==='find_pairing_control'
            ?btn('Approve one Bluetooth inspection',()=>void inspect(state),{primary:true})
            :step?.kind==='open_app'||(step && 'query' in step)
            ?btn('Preview Android step',()=>void preview(state),{primary:true})
            :step?.kind==='open_chosen_app'?btn('Choose an app for this step',()=>void pick(state),{primary:true,disabled:!launch.pickLaunchApp})
            :btn(step?.kind==='calculate'?'Run local calculation':'Mark note read',()=>{if(foreground()&&current.current===state)change({type:'local',revision:state.revision});},{primary:true}))}
          {state.phase==='inspecting'&&<Text style={body}>Opening Bluetooth Settings…</Text>}
          {state.phase==='evidence'&&btn('Check inspected screen',()=>void verify(state),{primary:true})}
          {state.phase==='verified'&&<>
            <Text accessibilityLiveRegion="polite" style={tone}>{state.result}</Text>
            {btn('Continue after verified check',()=>{if(foreground()&&current.current===state)change({type:'continue',revision:state.revision});},{primary:true})}
          </>}
          {state.phase==='picking'&&<Text accessibilityLiveRegion="polite" style={body}>Waiting for your local app selection…</Text>}
          {state.phase==='chosen'&&state.picked&&<>
            <Text selectable style={tone}>Selected: {state.picked.label} ({state.picked.packageName}). Nothing opened.</Text>
            {btn('Preview chosen app',()=>void preview(state),{primary:true})}
            {btn('Choose a different app for this step',()=>void pick(state))}
          </>}
          {state.phase==='checking'&&<Text accessibilityLiveRegion="polite" style={body}>Finding Android destination…</Text>}
          {state.phase==='review'&&state.preview&&<>
            <Text selectable style={tone}>Exact destination: {state.preview.label} ({state.preview.packageName})</Text>
            {(step && 'query' in step)&&<Text selectable style={tone}>Exact search words: {step.query}</Text>}
            {isSettingGoal(step)&&<Text style={body}>Make the change yourself. On return within two minutes Arrow will read this setting once.</Text>}
            {btn(isSettingGoal(step)?'Open and verify on return':'Approve and open this step',()=>void run(state),{primary:true})}
            {btn('Cancel step preview',()=>{if(current.current===state)change({type:'blur'});})}
          </>}
          {state.phase==='dispatching'&&<Text accessibilityLiveRegion="polite" style={body}>Waiting for Android to accept this one action…</Text>}
          {state.phase==='return'&&!isSettingGoal(step)&&<>
            <Text accessibilityLiveRegion="polite" style={body}>Android accepted the open request. Arrow did not see what appeared. Return here to report what you saw.</Text>
            {btn('I saw the expected screen',()=>{if(foreground()&&current.current===state)change({type:'saw',revision:state.revision});},{primary:true})}
            {btn('It did not open as expected',()=>{if(foreground()&&current.current===state){stopAll();setNote('Workflow stopped; no later step was attempted.');}})}
          </>}
          {state.phase==='retry'&&<><Text accessibilityLiveRegion="polite" style={body}>No verified destination, or the approval expired. Nothing else ran.</Text>
            {btn('Review this step again',()=>{if(foreground()&&current.current===state)change({type:'retry'});})}</>}
          {state.phase==='local_result'&&<><Text accessibilityLiveRegion="polite" selectable style={tone}>Calculated on this phone: {state.result}</Text>
            {btn('Continue after this result',()=>{if(foreground()&&current.current===state)change({type:'continue',revision:state.revision});},{primary:true})}</>}
        </View>}
        {!initialGoal&&btn(state.phase==='done'?'Plan something else':'Stop workflow',stopAll)}
      </>}
      {note!==''&&<Text accessibilityLiveRegion="polite" style={{color:c.error}}>{note}</Text>}
      {btn(initialGoal?(state?.phase==='done'?'Back to phone commands':'Stop and return to commands'):working?'Cancel provider request and close':'Close workflow planner',()=>{enabled.current=false;stopAll();setOpen(false);onClose?.();})}
    </>}
  </View>;
}
const s=StyleSheet.create({
  card:{padding:14,borderRadius:16,borderWidth:1,gap:9},input:{minHeight:48,padding:10,borderRadius:10,borderWidth:1,fontSize:16},
  button:{minHeight:48,padding:10,borderRadius:10,alignItems:'center',justifyContent:'center',alignSelf:'flex-start'},
  row:{flexDirection:'row',flexWrap:'wrap',gap:7},heading:{fontSize:17,fontWeight:'700'},
});
