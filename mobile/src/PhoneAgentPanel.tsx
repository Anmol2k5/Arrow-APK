import {assistantChatEndpoint, ASSISTANT_PROVIDERS, type AssistantProvider} from './assistantTransport';
import { LearnedRoutes } from './LearnedRoutes';
import * as SecureStore from 'expo-secure-store';
import {browseDraft,navigationDraft, playbookFor, previewShortcut, readShortcut, shortcutFrom, type Shortcut} from './phonePlaybooks';
import { requireOptionalNativeModule } from 'expo';
import { useEffect, useRef, useState } from 'react';
import { AppState, Platform, Pressable, StyleSheet, Text, TextInput, View } from 'react-native';
import { assistantTaskStatus } from './assistantControlStatus';
import { useArrowTheme } from './arrowTheme';
import { PhoneDraftRevision } from './PhoneDraftRevision';
import { PhoneAgentGoalComposer } from './PhoneAgentGoalComposer';
import { pickedApp, type PickedApp } from './phoneCommandCore';
import { AGENT_INPUT_LIMIT, AGENT_REVIEW_MS, AGENT_STEPS, agentLaunch, agentStep, describeStep,
  reviewAgentPlan, type AgentReview, type AgentStep, type AgentMode } from './phoneAgentPlan';

type Status = {available:boolean; connected:boolean; running:boolean; message:string};
type Guide = {
  agentStatus():Promise<Status>;
  systemShortcutStatus():Promise<{allowed:boolean; running:boolean}>;
  openSystemShortcutPermission():Promise<boolean>;
  openAgentSettings():Promise<void>;
  pickLaunchApp():Promise<unknown>;
  startPlannedAgent?(id:string,steps:string,endpoint:string,token:string,provider:string):Promise<boolean>;
  startAgentMode(id:string,stepsJson:string,mode:AgentMode):Promise<boolean>;
  stopAgent():Promise<void>;
  verifiedAgentShortcut?(pkg:string):Promise<unknown>;
  forgetVerifiedAgentShortcut?(pkg:string):Promise<boolean>;
};
const guide = Platform.OS==='android' && Number(Platform.Version)>=33
  ? requireOptionalNativeModule<Guide>('ArrowPhoneGuide') : null;

export function PhoneAgentPanel({active,initialSteps,requested,onAppPicked,discoveryModel}:{active:boolean;discoveryModel?:string;initialSteps?:readonly AgentStep[];requested?:boolean;onAppPicked?:()=>void}) {
  const {colors:c}=useArrowTheme();
  const [status,setStatus]=useState<(Status & {overlay:boolean; shortcut:boolean})|null>(null);
  const [open,setOpen]=useState(!!discoveryModel || initialSteps!==undefined || !!requested), [busy,setBusy]=useState(false), [note,setNote]=useState('');
  const [app,setApp]=useState<PickedApp|null>(null), [steps,setSteps]=useState<readonly AgentStep[]>([]);
  const [lastDiscovery,setLastDiscovery]=useState<PickedApp|null>(null);
  const [verb,setVerb]=useState<'tap'|'type'>('tap'), [value,setValue]=useState('');
  const [shortcut,setShortcut]=useState<Shortcut|null>(null), [shortcutQuery,setShortcutQuery]=useState('');
  const [verifiedPattern,setVerifiedPattern]=useState<Shortcut|null>(null);
  const [shortcutBusy,setShortcutBusy]=useState(false), [reviewedStarter,setReviewedStarter]=useState(false);
  const [mode,setMode]=useState<AgentMode>('guide');
  const [review,setReview]=useState<AgentReview|null>(null);
  // A spoken seed becomes an editable plan only after the user picks the first app.
  const seed=useRef(initialSteps?.slice(0,AGENT_STEPS).map(agentStep).filter((x):x is AgentStep=>!!x));
  const current=useRef<AgentReview|null>(null), alive=useRef(true), visible=useRef(active);
  const locked=useRef(false), version=useRef(0), refreshId=useRef(0), focused=useRef(true);
  visible.current=active;
  const latestApp=useRef(app);
  latestApp.current=app;
  const latestSteps=useRef(steps);latestSteps.current=steps;
  const playbook=!discoveryModel && app ? playbookFor(app.packageName) : null;
  const shortcutKey=playbook&&app ? 'phone.playbook.v1.'+app.packageName : null;
  const storageEpoch=useRef(0);
  useEffect(()=>{
    const epoch=++storageEpoch.current;
    setShortcut(null);setVerifiedPattern(null);setShortcutQuery('');setShortcutBusy(false);setReviewedStarter(false);
    if(shortcutKey)void SecureStore.getItemAsync(shortcutKey).then(raw=>{
      if(alive.current&&epoch===storageEpoch.current)setShortcut(readShortcut(raw));
    }).catch(()=>{});
    return ()=>{++storageEpoch.current;};
  },[shortcutKey,app?.id]);
  function foreground(){return alive.current && visible.current && focused.current && AppState.currentState==='active';}
  async function storeStarter(shape:Shortcut|null){
    if(!shortcutKey||shortcutBusy||!foreground()||locked.current||current.current)return;
    const epoch=++storageEpoch.current;
    setShortcutBusy(true);
    try{
      if(shape)await SecureStore.setItemAsync(shortcutKey,'v1:'+shape,{keychainAccessible:SecureStore.WHEN_UNLOCKED_THIS_DEVICE_ONLY});
      else {
        await SecureStore.deleteItemAsync(shortcutKey);
        if (app && guide?.forgetVerifiedAgentShortcut && !await guide.forgetVerifiedAgentShortcut(app.packageName)) throw Error();
        setVerifiedPattern(null);
      }
      if(alive.current&&epoch===storageEpoch.current){
        setShortcut(shape);setNote(shape?'Saved the step pattern only. Enter new words to use it.':'Removed the saved step pattern.');
      }
    }catch{
      if(alive.current&&epoch===storageEpoch.current)setNote('Could not change the local shortcut.');
    }finally{
      if(alive.current&&epoch===storageEpoch.current)setShortcutBusy(false);
    }
  }
  function loadNavigation(browse=false){
    if(!app||steps.length||value.trim()||shortcutQuery.trim()||!foreground()||locked.current||current.current)return;
    const next=browse?browseDraft(app.packageName):navigationDraft(app.packageName);
    if(!next)return;
    cancelReview();setMode('guide');setReviewedStarter(true);setSteps(next);
    setNote('Guide draft ready. Check the labels in your app. You can switch to Assist for individually approved taps.');
  }
  function loadStarter(shape:Shortcut){
    if(!app||steps.length||value.trim()||!foreground()||locked.current||current.current)return;
    const next=previewShortcut(app.packageName,shape,shortcutQuery);
    if(!next){setNote('Enter new, non-sensitive search words without numbers or links.');return;}
    cancelReview();setMode('assist');setReviewedStarter(true);setSteps(next);setShortcutQuery('');
    setNote('Draft only. Review the steps, then approve applicable actions one at a time.');
  }
  const [useAI,setAI]=useState(false),[host,setHost]=useState(''),[key,setKey]=useState('');
  const [provider,setProvider]=useState<AssistantProvider>('openai');
  function cancelReview(){setKey('');setAI(false);current.current=null;setReview(null);}
  function reset(){
    cancelReview();setMode('guide');setApp(null);setSteps([]);setVerb('tap');setValue('');setNote('');
  }
  useEffect(()=>{if(active&&requested)setOpen(true);},[active,requested]);
  async function refresh(){
    if(!guide?.agentStatus || !foreground())return;
    const request=++refreshId.current;
    try{
      const next=await guide.agentStatus();
      if(request!==refreshId.current||!foreground())return;
      if(next.available!==true){cancelReview();setStatus(null);return;}
      const overlay=await guide.systemShortcutStatus();
      if(request!==refreshId.current||!foreground())return;
      if(!next.connected||next.running||!overlay.allowed||overlay.running)cancelReview();
      setStatus({...next,overlay:overlay.allowed,shortcut:overlay.running});
      const chosen=latestApp.current;
      if(!discoveryModel && chosen && playbookFor(chosen.packageName) && guide.verifiedAgentShortcut){
        const learned=await guide.verifiedAgentShortcut(chosen.packageName).catch(()=>null);
        if(request===refreshId.current && foreground() && latestApp.current===chosen)
          setVerifiedPattern(typeof learned==='string' ? readShortcut(learned) : null);
      }
    }catch{
      if(request!==refreshId.current||!foreground())return;
      cancelReview();setStatus(null);
    }
  }
  useEffect(()=>{
    alive.current=true;
    const state=AppState.addEventListener('change',s=>{
      if(s==='active'){void refresh();return;}
      // Android's own picker causes a window blur. A true background also
      // invalidates its result. Neither event may preserve a pending review.
      ++version.current; ++refreshId.current; cancelReview();
    });
    const blur=AppState.addEventListener('blur',()=>{focused.current=false;++refreshId.current;cancelReview();});
    const focus=AppState.addEventListener('focus',()=>{focused.current=true;void refresh();});
    return ()=>{alive.current=false;current.current=null;++version.current;state.remove();blur.remove();focus.remove();};
  },[]);
  useEffect(()=>{
    if(!active){cancelReview();return;}
    void refresh();
    if(open){
      const id=setInterval(()=>void refresh(),1500);
      return ()=>clearInterval(id);
    }
  },[active,open]);
  useEffect(()=>{
    if(!review)return;
    const id=setTimeout(()=>{
      if(current.current===review){cancelReview();setNote('Review expired. Check the app and steps again.');}
    },Math.max(0,review.started+AGENT_REVIEW_MS-performance.now()));
    return ()=>clearTimeout(id);
  },[review]);

  async function run(action:'choose'|'access'|'overlay'|'stop'|'start',ticket?:AgentReview) {
    if(!guide||!foreground()||locked.current)return;
    const launch=ticket&&agentLaunch(ticket,current.current,performance.now());
    if(action==='start'&&(!launch || (discoveryModel && (launch.mode!=='assist' || launch.stepsJson!=='[]'))))return;
    locked.current=true;setBusy(true);cancelReview();setNote('');
    const id=++version.current;
    try{
      if(action==='choose'){
        const picked=pickedApp(await guide.pickLaunchApp());
        if(alive.current&&version.current===id&&picked){
          if(picked.packageName!==app?.packageName)reset();
          if(!app && seed.current){setSteps(seed.current);seed.current=undefined;}
          setApp(picked);onAppPicked?.();
        }
      }else if(action==='overlay'){
        if(!await guide.openSystemShortcutPermission())throw Error();
      }else if(action==='access')await guide.openAgentSettings();
      else if(action==='stop'){await guide.stopAgent();setLastDiscovery(null);setNote('Stop requested. Previously dispatched actions are not undone.');}
      else if(launch){
        if(!discoveryModel && useAI && launch.mode==='assist'){
          if(!await guide.startPlannedAgent?.(launch.id,launch.stepsJson,assistantChatEndpoint(host),key.trim(),provider))throw Error();
        }else if(!await guide.startAgentMode(launch.id,launch.stepsJson,launch.mode))throw Error();
        if(discoveryModel && alive.current && ticket) { setLastDiscovery(ticket.app);setApp(null);setNote('Discovery requested. Opening the app does not verify a navigation result.'); }
      }
    }catch{
      if(alive.current&&id===version.current)setNote(action==='stop'
        ?'Could not confirm Stop. Use Stop on the agent panel or turn the service off in Android Accessibility.'
        :'Could not start that request. Check permissions and choose a supported app again.');
    }finally{
      locked.current=false;
      if(alive.current){setBusy(false);void refresh();}
    }
  }
  function add(kind:AgentStep['verb']){
    if(!foreground()||locked.current||current.current||steps.length>=AGENT_STEPS)return;
    const row=agentStep({verb:kind,label:kind==='tap'?value.trim():kind==='type'?'Search':'',text:kind==='type'?value.trim():''});
    if(!row){setNote('Check the label or search words. Leave out links, private numbers and credentials.');return;}
    setSteps(old=>old.length<AGENT_STEPS?[...old,row]:old);
    setNote('');setValue('');
  }
  function prepare(){
    if(!foreground()||locked.current||current.current||value.trim())return;
    const next=reviewAgentPlan(app,discoveryModel?[]:steps,performance.now(),discoveryModel?'assist':mode);
    if(!next){setNote('Choose the app again and check each step.');return;}
    current.current=next;setReview(next);setNote('');
  }

  if(!active)return null;
  if(!status?.available) return discoveryModel ? <View><Text style={{color:c.muted}}>Selected-app discovery is unavailable until the Overlay build reports its Android service status.</Text><Pressable accessibilityRole="button" onPress={()=>void refresh()}><Text style={{color:c.text}}>Check discovery access</Text></Pressable></View> : null;
  const body={color:c.muted,lineHeight:21}, title={color:c.text,fontWeight:'700' as const,fontSize:17};
  const button=(label:string,onPress:()=>void,primary=false,disabled=false)=>
    <Pressable accessibilityRole="button" accessibilityState={{disabled:busy||disabled}} disabled={busy||disabled}
      onPress={onPress} style={({pressed})=>[s.button,{backgroundColor:primary?c.accent:c.soft,opacity:(busy||disabled||pressed) ? .55 : 1}]}>
      <Text style={{fontWeight:'700',color:primary?c.onAccent:c.navy}}>{label}</Text>
    </Pressable>;
  const ready=status.overlay&&status.connected&&!status.shortcut;
  const progress=assistantTaskStatus(status);
  if(discoveryModel) return <View style={[s.panel,{backgroundColor:c.paper,borderColor:c.border}]}>
    <Text accessibilityRole="header" style={title}>Selected-app discovery</Text>
    <Text style={body}>Model: {discoveryModel}. Choose one app for a local session of up to 3 minutes. This setup never starts Auto mode.</Text>
    {status.running?<>
      <Text accessibilityLiveRegion="polite" style={body}>{[progress?.phase || 'Phone Agent session active',progress?.progress].filter(Boolean).join(' · ')}</Text>
      {lastDiscovery&&<Text style={body}>Last app requested here: {lastDiscovery.label} ({lastDiscovery.packageName})</Text>}
      {button('Stop Phone Agent',()=>void run('stop'),true)}
    </>:!ready?<View style={s.group}>
      {!status.overlay&&button('Allow display over other apps',()=>void run('overlay'))}
      {!status.connected&&button('Open agent accessibility settings',()=>void run('access'))}
      {status.shortcut&&<Text style={body}>Stop the floating shortcut before starting discovery.</Text>}
      {button('Check discovery access',()=>void refresh())}
    </View>:<>
      {app&&<View style={s.group}><Text style={title}>{app.label}</Text><Text selectable style={body}>{app.packageName}</Text></View>}
      {review?<View style={s.group}>
        <Text style={body}>Open {review.app.label} and inspect its visible controls locally. This does not share screen content or approve a tap. In the overlay choose AI navigation, review what the selected provider receives for this goal, then approve or decline each proposed tap.</Text>
        {button('Start reviewed discovery',()=>void run('start',review),true)}
        {button('Cancel discovery review',cancelReview)}
      </View>:<>
        {button(app?'Choose a different app':'Choose app for discovery',()=>void run('choose'))}
        {app&&button('Review selected app',prepare,true)}
      </>}
    </>}
    {!!status.message&&<Text accessibilityLiveRegion="polite" style={body}>Device report: {status.message}</Text>}
    {!!note&&<Text accessibilityLiveRegion="polite" style={body}>{note}</Text>}
  </View>;
  return <View style={[s.panel,{backgroundColor:c.paper,borderColor:c.border}]}>
    <Text accessibilityRole="header" style={title}>Phone Agent</Text>
    {!open&&!status.running?<>{button('Open Phone Agent',()=>setOpen(true),true)}</>:<>
      {!!progress&&(progress.phase||progress.progress)&&
        <Text accessibilityLiveRegion="polite" style={{color:c.text}}>
          {[progress.phase,progress.progress].filter(Boolean).join(' · ')}
        </Text>}
      {!!status.message&&<Text accessibilityLiveRegion="polite" style={{color:c.text}}>{status.message}</Text>}
      {status.running?button('Stop Phone Agent',()=>void run('stop'),true):<>
        <Text style={body}>For up to 3 minutes, Arrow can read visible controls in one app and show a review panel over it. Arrow may suggest opening Search or scrolling based on the current screen. Guide explains. Assist asks before each action. Auto can scroll and search under a reviewed plan. On Android 14+, you can separately approve one local screenshot of that window to locate missing text. Use Stop to cancel future actions.</Text>
        {!ready?<View style={s.group}>
          <Text style={body}>Allow display over other apps and enable the Phone Agent accessibility service. You can turn both off in Android settings. System and sensitive apps are excluded.</Text>
          {!status.overlay&&button('Allow display over other apps',()=>void run('overlay'))}
          {!status.connected&&button('Open agent accessibility settings',()=>void run('access'))}
          {status.shortcut&&<Text style={body}>Stop Arrow Island or the floating shortcut before starting.</Text>}
          {button('Check agent access',()=>void refresh())}
        </View>:<>
          {app&&<View style={s.group}>
            <Text style={title}>{app.label}</Text>
            <Text selectable style={body}>{app.packageName}</Text>
          </View>}
          {!review&&button(app?'Choose another app':'Choose app for agent',()=>void run('choose'))}
          {app&&<>
            {!review&&<View style={s.group}>
              <Text style={title}>Control mode</Text>
              <Text style={body}>{mode==='guide'?'Guide only: Arrow points out the region; you use the app. Tap Start live tutor on a planned step for automatic checks and optional spoken hints. Switching to Assist requires a separate review.':mode==='automatic'?'Auto can scroll, open Search and enter the exact search words in this app. Other taps need approval. Stop or pause from the panel.':'Assist: review each action. With no draft, choose “Find a control on this phone” in the selected app to find a tab or Search without an account. For multiple tabs, say “Open Albums then Library” or choose a tab sequence.'}</Text>
              <View style={s.row}>
                {button('Guide only',()=>setMode('guide'),mode==='guide')}
                {!reviewedStarter&&button('Auto search and scroll',()=>setMode('automatic'),mode==='automatic')}
                {button('Assist with approval',()=>setMode('assist'),mode==='assist')}
              </View>
            </View>}
            {steps.map((step,index)=><View key={index} style={[s.row,{backgroundColor:c.surface}]}>
              <Text style={{color:c.text,flexGrow:1,flexShrink:1}}>{index+1}. {describeStep(step)}</Text>
              {!review&&button('Remove step '+(index+1),()=>{cancelReview();setSteps(old=>old.filter((_,i)=>i!==index));})}
            </View>)}
            {review?<View style={s.group}>
              <Text style={title}>{steps.length?'Review this plan':'Review discovery'}</Text>
              <Text style={body}>Open the app above and inspect its visible controls locally. {review.mode==='guide'?'Guide only: Arrow will not tap, scroll or enter text.':review.mode==='automatic'?'Allow automatic scrolling, including up to three scrolls to find a target per step, opening Search and entering the reviewed words. Other taps require approval. Up to 3 minutes in this app.':'Assist: each action needs a separate approval.'} Search words can reach the app’s servers immediately.</Text>
              {review.mode==='assist' && review.steps.length>0 && !!guide?.startPlannedAgent && <>
                {button(useAI?'Disable AI navigation':'Enable AI navigation for this plan',()=>{setKey('');setAI(!useAI);})}
                {useAI && <>
                  <Text style={body}>When a target is missing, preview the navigation labels before sending them to your relay. You can approve a tap and one follow-up request for new navigation labels if still stuck. Each tap needs approval. No screenshots or search words go to the planner.</Text>
                  <TextInput style={[s.input,{color:c.text}]} value={host} onChangeText={setHost} autoCapitalize="none" placeholderTextColor={c.muted} placeholder="HTTPS relay URL" accessibilityLabel="Navigation relay URL"/>
                  <TextInput style={[s.input,{color:c.text}]} value={key} onChangeText={setKey} secureTextEntry autoCorrect={false} autoCapitalize="none" importantForAutofill="no" placeholderTextColor={c.muted} placeholder="Relay token" accessibilityLabel="Navigation relay token" maxLength={128}/>
                  {button('Planner model provider · '+provider,()=>setProvider(ASSISTANT_PROVIDERS[(ASSISTANT_PROVIDERS.indexOf(provider)+1)%ASSISTANT_PROVIDERS.length]!))}
                </>}
              </>}
              {button(review.mode==='automatic'?'Allow this plan and start Auto':'Open app and inspect controls',()=>void run('start',review),true)}
              {button('Back to editing',cancelReview)}
            </View>:<>
              {!steps.length&&mode==='automatic'&&<Text style={body}>Add a step or draft a goal to enable Auto.</Text>}
              {!steps.length&&mode!=='automatic'&&<Text style={body}>Start with no steps to discover available controls and scroll. Or plan up to {AGENT_STEPS} steps using the exact labels in the app.</Text>}
              {steps.length>0&&!busy&&!value.trim()&&<PhoneDraftRevision key={'revision:'+app.id} app={app.id} steps={steps} onChange={(old,next)=>{
                if(!foreground()||locked.current||current.current||latestApp.current!==app||latestSteps.current!==old)return;
                cancelReview();setMode('guide');setReviewedStarter(true);setSteps(next);
                setNote('Draft revised. Review again; no phone action was taken.');
              }}/>}
              {!!playbook&&<View style={s.group}>
                <Text style={title}>{playbook.name} playbook</Text>
                <Text style={body}>{playbook.hint}</Text>
                {!steps.length&&<>
                  <Text style={body}>Check the English labels before using this route. Labels vary by app version and language.</Text>
                  {button('Draft route · '+playbook.route.join(' → '),()=>loadNavigation(),false,!!value.trim()||!!shortcutQuery.trim())}
                  {button('Browse '+playbook.route.join(' → ')+' then scroll',()=>loadNavigation(true),false,!!value.trim()||!!shortcutQuery.trim())}
                  <Text style={body}>Or search by {playbook.subject}. Avoid private details. Arrow can enter words in an empty Search field. You may need to submit the search yourself.</Text>
                  <TextInput accessibilityLabel="New playbook search words" placeholder={'Enter '+playbook.subject}
                    value={shortcutQuery} onChangeText={setShortcutQuery} maxLength={AGENT_INPUT_LIMIT} autoCorrect={false}
                    importantForAutofill="no" autoComplete="off" placeholderTextColor={c.muted} style={[s.input,{color:c.text,borderColor:c.border}]}/>
                  {button('Draft playbook search',()=>loadStarter('search'),false,!!value.trim()||!shortcutQuery.trim())}
                  {button('Draft search and scroll',()=>loadStarter('search-scroll'),false,!!value.trim()||!shortcutQuery.trim())}
                  {!!verifiedPattern&&button('Draft verified shortcut',()=>loadStarter(verifiedPattern),false,!!value.trim()||!shortcutQuery.trim()||shortcutBusy)}
                  {!verifiedPattern&&!!shortcut&&button('Draft saved shortcut',()=>loadStarter(shortcut),false,!!value.trim()||!shortcutQuery.trim()||shortcutBusy)}
                </>}
                {!!shortcutFrom(steps)&&button('Save step pattern only',()=>void storeStarter(shortcutFrom(steps)),false,shortcutBusy)}
                {(!!shortcut||!!verifiedPattern)&&button('Forget saved shortcut',()=>void storeStarter(null),false,shortcutBusy)}
              </View>}
              {!!playbook&&!busy&&<LearnedRoutes key={'learned:'+app.id} pkg={app.packageName} canDraft={!steps.length&&!value.trim()} onDraft={draft=>{
                if(!foreground()||locked.current||current.current||latestApp.current!==app)return;
                const includesTab=draft.some(step=>step.verb==='tap');
                cancelReview();setMode('assist');setReviewedStarter(includesTab);setSteps(draft);setShortcutQuery('');
                setNote(includesTab?'Review each tab in Assist. Its label is resolved again on the current screen.':
                  'Review the new words and steps. Choose Auto search and scroll to replay with fresh checks, or approve each action in Assist.');
              }}/>}
              {!steps.length&&!value.trim()&&!busy&&<PhoneAgentGoalComposer key={'goal:'+app.id} onDraft={draft=>{
                if(foreground()&&!locked.current&&!current.current){setSteps(draft);setNote('Draft only. Review or remove steps before opening the chosen app.');}
              }}/>}
              {steps.length<AGENT_STEPS&&<>
                <View style={s.row}>
                  {button('Tap a button',()=>{setVerb('tap');setValue('');},verb==='tap')}
                  {button('Enter search words',()=>{setVerb('type');setValue('');},verb==='type')}
                </View>
                <TextInput accessibilityLabel={verb==='tap'?'Exact button label':'Search words'} placeholder={verb==='tap'?'Exact button label':'Search words only'}
                  value={value} onChangeText={setValue} maxLength={AGENT_INPUT_LIMIT} editable={!busy} autoCorrect={false} autoCapitalize="none"
                  importantForAutofill="no" autoComplete="off" placeholderTextColor={c.muted} style={[s.input,{color:c.text,borderColor:c.border}]}/>
                <View style={s.row}>
                  {button(verb==='tap'?'Add tap':'Add search entry',()=>add(verb),false,!value.trim())}
                  {button('Add scroll forward',()=>add('forward'),false,!!value.trim())}
                  {button('Add scroll backward',()=>add('backward'),false,!!value.trim())}
                </View>
              </>}
              {steps.length>0&&<Text style={body}>If a run stopped, remove completed steps and check the app before starting again. Arrow cannot undo previous actions.</Text>}
              {button(steps.length?'Review agent plan':'Review discovery',prepare,true,!!value.trim()||(mode==='automatic'&&!steps.length))}
            </>}
          </>}
        </>}
        {button('Close and clear agent plan',()=>{reset();setOpen(false);})}
      </>}
      {!!note&&<Text accessibilityLiveRegion="polite" style={{color:c.error}}>{note}</Text>}
    </>}
  </View>;
}

const s=StyleSheet.create({
  panel:{borderWidth:1,borderRadius:18,padding:14,gap:10},
  group:{gap:6},
  row:{flexDirection:'row',alignItems:'center',flexWrap:'wrap',gap:8},
  button:{minHeight:48,paddingHorizontal:14,borderRadius:12,justifyContent:'center',alignItems:'center'},
  input:{minHeight:48,paddingHorizontal:12,borderRadius:10,borderWidth:1},
});
