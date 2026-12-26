import {requireOptionalNativeModule} from 'expo';
import {Platform} from 'react-native';
import type {AssistantLocalMutation} from './assistantLocalDataCore';
type Bridge={
  beginBuddyMusicPreference?():Promise<number>;
  applyBuddyLocalPreferences?(ticket:number,music:string,language:string,style:string):Promise<boolean>;
  applyBuddyMusicPreference?(ticket:number, app:string):Promise<boolean>;
  revokeBuddyMusicPreference?():Promise<boolean>;
  revokeBuddyPersonalMemory?():Promise<boolean>;
};
const native=Platform.OS==='android'?requireOptionalNativeModule<Bridge>('ArrowPhoneGuide'):null;
let writers=0,revision=0;
export function changesMusicPreference(m:AssistantLocalMutation|'erase'){
  return m==='erase'||(m.kind==='privacy'&&m.enabled)||(m.kind==='memory'&&!m.enabled)||
    (m.kind==='preferences'&&['musicApp','language','responseStyle'].some(k=>Object.hasOwn(m.patch,k)));
}
/** No derived second disk record. A pending delete/privacy transaction blocks all stale hydrations. */
export function beginMusicChange(forgetSession=false){
  writers++;revision++;let open=true;
  return {async revoke(){
      if(forgetSession&&native?.revokeBuddyPersonalMemory){
        if(!await native.revokeBuddyPersonalMemory())throw Error('Buddy memory revocation unavailable');
      }else if(native?.revokeBuddyMusicPreference && !await native.revokeBuddyMusicPreference())throw Error('Music preference change unavailable');
    },
    end(){if(open){open=false;writers--;revision++;}}};
}
/** Triggered by deliberate local Buddy Start or successful local preference edit only.
 * If the repository or platform is unavailable, Start can continue with no preference. */
export async function hydrateBuddyMusic(foreground:()=>boolean){
  if(!native?.beginBuddyMusicPreference||(!native.applyBuddyLocalPreferences&&!native.applyBuddyMusicPreference)||writers||!foreground())return;
  const generation=revision;
  try{
    const ticket=await native.beginBuddyMusicPreference();
    if(!Number.isSafeInteger(ticket)||writers||generation!==revision||!foreground())return;
    const {repository}=await import('./assistantLocalRepository');
    const state=await repository.load();
    if(writers||generation!==revision||!foreground())return;
    const choice=state.memoryEnabled&&!state.privacyMode?state.preferences.musicApp:undefined;
    const music=choice==='spotify'||choice==='youtube'?choice:'';
    const prefs=state.memoryEnabled&&!state.privacyMode?state.preferences:null;
    if(native.applyBuddyLocalPreferences)
      await native.applyBuddyLocalPreferences(ticket,music,prefs?.language??'',prefs?.responseStyle??'');
    else await native.applyBuddyMusicPreference?.(ticket,music);
  }catch{/* begin() erased the last projection; no guessed default, provider request or action. */}
}
