import {useEffect,useRef} from 'react';
import {bindForeground3D,type SceneToolHost} from './universalCapability';
// The registration survives React rerenders but cannot route into stale closures.
export function useUniversalCapabilityBinding(active:boolean,host:SceneToolHost){
 const latest=useRef(host);latest.current=host;
 useEffect(()=>{if(!active)return;
  return bindForeground3D({owns:()=>latest.current.owns(),snapshot:()=>latest.current.snapshot(),
   perform:(r,s)=>latest.current.perform(r,s),cancel:()=>latest.current.cancel()});
 },[active]);
}
