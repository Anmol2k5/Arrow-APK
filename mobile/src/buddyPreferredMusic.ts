import {requireOptionalNativeModule} from 'expo';
import {Platform} from 'react-native';
import type {AssistantLocalMutation} from './assistantLocalDataCore';
type Bridge={
  beginBuddyMusicPreference?():Promise<number>;
  applyBuddyMusicPreference?(ticket:number, app:string):Promise<boolean>;
  revokeBuddyMusicPreference?():Promise<boolean>;
  revokeBuddyPersonalMemory?():Promise<boolean>;
};
const native=Platform.OS==='android'?requireOptionalNativeModule<Bridge>('ArrowPhoneGuide'):null;
let writers=0,revision=0;
export function changesMusicPreference(m:AssistantLocalMutation|'erase'){
  return m==='erase'||(m.kind==='privacy'&&m.enabled)||(m.kind==='memory'&&!m.enabled)||
    (m.kind==='preferences'&&Object.hasOwn(m.patch,'musicApp'));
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
  if(!native?.beginBuddyMusicPreference||!native.applyBuddyMusicPreference||writers||!foreground())return;
  const generation=revision;
  try{
    const ticket=await native.beginBuddyMusicPreference();
    if(!Number.isSafeInteger(ticket)||writers||generation!==revision||!foreground())return;
    const {repository}=await import('./assistantLocalRepository');
    const state=await repository.load();
    if(writers||generation!==revision||!foreground())return;
    const choice=state.memoryEnabled&&!state.privacyMode?state.preferences.musicApp:undefined;
    await native.applyBuddyMusicPreference(ticket,choice==='spotify'||choice==='youtube'?choice:'');
  }catch{/* begin() erased the last projection; no guessed default, provider request or action. */}
}
