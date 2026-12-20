import { useEffect, useRef, useState } from 'react';
import { AppState, Platform } from 'react-native';

/** Supplies an event-time guard; callers revoke approvals before React paints. */
export function useSketchForeground(active:boolean,revoke:()=>void){
  const enabled=useRef(active), mounted=useRef(false), focused=useRef(false), clear=useRef(revoke);
  const [ready,setReady]=useState(false);
  enabled.current=active;clear.current=revoke;
  useEffect(()=>{
    mounted.current=true;
    function lose(){focused.current=false;clear.current();setReady(false);}
    function show(){focused.current=AppState.currentState==='active';setReady(focused.current);}
    const sub=AppState.addEventListener('change',s=>{if(s==='active')show();else lose();});
    const blur=Platform.OS==='android'?AppState.addEventListener('blur',lose):null;
    const focus=Platform.OS==='android'?AppState.addEventListener('focus',show):null;
    show();
    return ()=>{mounted.current=false;focused.current=false;sub.remove();blur?.remove();focus?.remove();};
  },[]);
  useEffect(()=>{if(!active)clear.current();},[active]);
  return {ready:active&&ready, owns:()=>mounted.current&&enabled.current&&focused.current&&AppState.currentState==='active'};
}
