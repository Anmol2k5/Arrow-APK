import {useLayoutEffect,useRef,useState} from 'react';
import {AppState,Platform,Text,TextInput,View} from 'react-native';
import {TeachButton} from './TeachingControls';
import {planNotice} from './plan3d';
import {universalCanvasAvailable} from './UniversalCanvas';
import {useArrowTheme} from './arrowTheme';
import {ASSISTANT_PROVIDERS,ASSISTANT_PROVIDER_LABELS,reviewedProviderNotice,type AssistantProvider} from './assistantTransport';
import {safeSkillGoal,type SkillDraft} from './buddySkillCore';
import {localSkillHandoff,matchOffers,prepareSkillMatch,requestSkillMatch,prepareMatchContext,parseMatchProposal,type MatchReview,type MatchScope,type MatchContext,type SkillAccount} from './skillMatch';
import {useAssistantStopParticipant} from './assistantStop';

type Review=MatchReview|(MatchContext&{account:SkillAccount;handle:string});
const names={'scene.review':'Editable 3D workspace','drawing.review':'Editable sketch','teaching.review':'Interactive lesson','teaching.excerpt':'Supplied subtitle','organizer.find-note':'Local note lookup','skill.match':'Choose skill'} as const;
/** An unseen request can be nominated semantically without a command regex.
 * No screen, history, account or organizer reads. All remote use is optional. */
export function BuddySkillMatch({initial,owns,open,close,account}:{initial:string;account?:SkillAccount;owns():boolean;open(d:SkillDraft):void;close():void}){
  const {colors:c}=useArrowTheme(),[goal,sg]=useState(initial),[url,su]=useState(''),[token,st]=useState('');
  const [provider,sp]=useState<AssistantProvider>('openai'),[allowCue,sc]=useState(false),[language,sl]=useState<'en'|'hi'>('en');
  const [show,ss]=useState(false),[review,sr]=useState<Review|null>(null),[offer,so]=useState<SkillDraft|null>(null);
  const [notice,sn]=useState(''),[busy,sb]=useState(false);
  const scope:MatchScope={allowCue,language,scene:universalCanvasAvailable},flight=useRef<AbortController|null>(null);
  const receipt=useRef<{value:Review;time:number}|null>(null),chosen=useRef<{draft:SkillDraft;time:number}|null>(null);
  const owner=useRef<{account:SkillAccount;handle:string}|null>(null);
  const revoked=useRef(false),generation=useRef(0),handed=useRef(false);
  const active=()=>!revoked.current&&!handed.current&&owns()&&AppState.currentState==='active';
  function clear(){generation.current++;const old=owner.current;owner.current=null;if(old)void old.account.cancel(old.handle).catch(()=>{});const a=flight.current;flight.current=null;a?.abort();receipt.current=chosen.current=null;}
  function revoke(){revoked.current=true;clear();sr(null);so(null);sb(false);st('');sn('Review stopped. Nothing will run from this request.');}
  useLayoutEffect(()=>{
    const state=AppState.addEventListener('change',s=>{if(s!=='active')revoke();});
    const blur=Platform.OS==='android'?AppState.addEventListener('blur',revoke):null;
    return()=>{revoked.current=true;clear();state.remove();blur?.remove();};
  },[]);
  useAssistantStopParticipant(true,revoke);
  function change(fn:()=>void){if(!active())return;clear();sr(null);so(null);sb(false);sn('');fn();}
  function preview(d:SkillDraft|null){if(!active())return;if(!d){sn('Edit the subject or choose a different tool.');return;}
    chosen.current={draft:d,time:performance.now()};so(d);}
  async function prepare(){
    if(!active()||flight.current)return;
    clear();const g=generation.current;so(null);sn('');
    try{
      let r:Review;
      if(account){
        const ctx=prepareMatchContext(goal,scope);sb(true);
        const handle=await account.review(account.model,ctx.prompt);
        if(!handle)throw Error('This model is not available for this account right now.');
        if(!active()||g!==generation.current){void account.cancel(handle).catch(()=>{});return;}
        owner.current={account,handle};r={...ctx,account,handle};
      }else r=prepareSkillMatch({goal,url,token,provider,scope});
      receipt.current={value:r,time:performance.now()};sr(r);
    }catch(e){if(active()&&g===generation.current)sn(account?'This model is unavailable, or this public subject cannot be shared. No request was sent.':e instanceof Error?e.message:'Check the settings.');}
    finally{if(active()&&g===generation.current)sb(false);}
  }
  async function send(r:Review){
    const t=receipt.current;if(!active()||!t||t.value!==r||flight.current)return;
    receipt.current=null;
    if(performance.now()-t.time<0||performance.now()-t.time>=30_000){clear();sr(null);sn('Review expired. Nothing sent.');return;}
    const a=new AbortController(),g=++generation.current;flight.current=a;sb(true);sr(null);sn('');
    try{const d='account' in r?parseMatchProposal(await r.account.send(r.handle),r):await requestSkillMatch(r,a.signal);if(active()&&generation.current===g&&flight.current===a){
      if(d)preview(d);else sn('No single suitable tool was identified. Narrow the request or choose locally.');}}
    catch(e){if(active()&&generation.current===g)sn('account' in r && e && typeof e==='object' && 'code' in e ? planNotice(e,false):reviewedProviderNotice(e,'No valid tool suggestion was returned. Choose a tool locally.'));}
    finally{if(active()&&generation.current===g){owner.current=null;flight.current=null;sb(false);st('');}}
  }
  function accept(d:SkillDraft){const t=chosen.current;if(!active()||!t||t.draft!==d)return;
    if(performance.now()-t.time<0||performance.now()-t.time>=30_000){clear();so(null);sn('Suggestion expired. Choose again.');return;}
    handed.current=true;clear();open(d);}
  const input={color:c.text,borderWidth:1,borderColor:c.border,padding:8,minHeight:44};
  return <View style={{gap:8,padding:12}}>
    <Text accessibilityRole="header" style={{color:c.text}}>Choose an Arrow skill</Text>
    {offer?<><Text selectable style={{color:c.text}}>Proposed tool: {names[offer.skill]}{'\n'}Subject: {offer.topic}</Text>
      <TeachButton label="Open this tool for review" primary onPress={()=>accept(offer)}/><TeachButton label="Change the request" onPress={()=>change(()=>{})}/></>:
    review?<><Text selectable style={{color:c.text}}>One request to {'account' in review?'OpenAI via your signed-in session · '+review.account.model:ASSISTANT_PROVIDER_LABELS[review.provider]+' via '+review.endpoint}. No notes, screen or conversation history.</Text>
      <Text selectable style={{color:c.muted}}>{review.prompt}</Text><TeachButton primary label="Send this skill-matching request once" onPress={()=>void send(review)}/>
      <TeachButton label="Edit without sending" onPress={()=>change(()=>{})}/></>:
    busy?<><Text style={{color:c.text}}>Waiting for a suggestion, not executing…</Text><TeachButton label="Cancel suggestion" onPress={()=>change(()=>st(''))}/></>:
    <><Text style={{color:c.muted}}>Edit your words into a subject and choose locally. No tool has run.</Text>
      <TextInput accessibilityLabel="Skill request or subject" style={input} maxLength={110} value={goal} onChangeText={v=>change(()=>sg(v))}/>
      <TeachButton label="Include subtitle picker" selected={allowCue} onPress={()=>change(()=>sc(!allowCue))}/>
      {allowCue&&<TeachButton label={language==='hi'?'Subtitle lesson · Hindi':'Subtitle lesson · English'} onPress={()=>change(()=>sl(language==='hi'?'en':'hi'))}/>}
      {matchOffers(scope,false).map(id=><TeachButton key={id} label={names[id]} disabled={!safeSkillGoal(goal)} onPress={()=>preview(localSkillHandoff(id,goal,scope))}/>)}
      <TeachButton label="Ask a model to suggest a tool" selected={show} onPress={()=>change(()=>ss(!show))}/>
      {show&&<><Text style={{color:c.muted}}>Optional. Only the public request and eligible creative tools are sent after review. Saved notes are local only.</Text>
        {account?<Text style={{color:c.text}}>Selected account model: {account.model}. No relay or additional API key.</Text>:<>
        <TextInput accessibilityLabel="Skill relay HTTPS address" style={input} autoCapitalize="none" autoCorrect={false} maxLength={512} value={url} onChangeText={v=>change(()=>{su(v);st('');})}/>
        <TextInput accessibilityLabel="Skill relay access token" style={input} autoCapitalize="none" secureTextEntry autoComplete="off" importantForAutofill="no" maxLength={128} value={token} onChangeText={v=>change(()=>st(v))}/>
        {ASSISTANT_PROVIDERS.map(p=><TeachButton key={p} label={ASSISTANT_PROVIDER_LABELS[p]} selected={p===provider} onPress={()=>change(()=>sp(p))}/>)}</>}
        <TeachButton label="Review tool suggestion request" disabled={(!account&&(!url||!token))||!safeSkillGoal(goal)} onPress={()=>void prepare()}/></>}
    </>}
    {!!notice&&<Text accessibilityLiveRegion="polite" style={{color:c.muted}}>{notice}</Text>}
    <TeachButton label="Dismiss skill chooser" onPress={()=>{clear();close();}}/>
  </View>;
}
