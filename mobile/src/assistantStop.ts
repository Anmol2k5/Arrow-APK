import {useLayoutEffect,useRef} from 'react';
import {createAssistantCancellation} from './assistantCancellation';
const cancellation = createAssistantCancellation();
let nativeStop: (()=>Promise<boolean>) | undefined;
/** Native notification is one-way. Receiving it must never ask Android to Stop again. */
export function stopCurrentIslandActivity(){ cancellation.stopAll(); }
export function attachNativeAssistantStop(stop:()=>Promise<boolean>){
  nativeStop=stop;
  return ()=>{if(nativeStop===stop)nativeStop=undefined;};
}
/** A user pressing the Island Stop cancels JS immediately and native participants too. */
export async function requestAssistantEmergencyStop():Promise<boolean>{
  stopCurrentIslandActivity();
  try{return nativeStop ? await nativeStop() : false;}catch{return false;}
}
export function useAssistantStopParticipant(active:boolean,stop:()=>void){
  const latest=useRef(stop);latest.current=stop;
  const owner=useRef({});
  useLayoutEffect(()=>active?cancellation.attach(owner.current,()=>latest.current()):undefined,[active]);
}

