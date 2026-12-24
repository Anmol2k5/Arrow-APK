import {useEffect,useMemo,useRef} from 'react';
import {createTeachingNarrator} from './teachingNarration';
import {createUniversalNarration} from './universalNarrationCore';

/** Native utterance callbacks drive teaching motion. An effect-owned session is
 * never constructed during speculative render; pause/blur invalidates late events. */
export function useUniversalNarration(){
  const ref=useRef<ReturnType<typeof createTeachingNarrator>|null>(null);
  useEffect(()=>{
    const current=createTeachingNarrator();ref.current=current;
    return ()=>{if(ref.current===current)ref.current=null;current.dispose();};
  },[]);
  return useMemo(()=>createUniversalNarration(()=>ref.current),[]);
}
