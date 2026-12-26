// Each saved caption may be 600 UTF-16 code units; each native utterance may be
// only 320. Keep sentence/word boundaries, original word offsets and one owner.
// This adapter never synthesizes progress or translates provider text.
import type {LessonSpeech} from './teachingNarrationCore.ts';
import type {TeachingLanguage,TeachingSpeed} from './teachingPlayback.ts';
type Narrator={speak(text:string,lang:TeachingLanguage,start:()=>void,range:((a:number,b:number)=>void)|undefined,speed:TeachingSpeed):Promise<LessonSpeech>;stop():void;stopAndWait?():Promise<void>};
export function narrationSegments(text:string):{start:number;text:string}[]|null{
  if(typeof text!=='string'||!text.trim()||text.length>600)return null;
  const parts:{start:number;text:string}[]=[];let offset=0;
  while(offset<text.length){
    while(offset<text.length&&/\s/u.test(text[offset]))offset++;
    if(offset>=text.length)break;
    let end=Math.min(text.length,offset+320);
    if(end<text.length&&!/\s/u.test(text[end])){
      const sample=text.slice(offset,end);
      const sentences=[...sample.matchAll(/[.!?।][)\]”"’']?\s+/gu)];
      const cut=sentences.at(-1);
      const wordSpace=sample.search(/\s+\S*$/u);
      if(!cut&&wordSpace<=0)return null; // a >320-unit "word": do not bisect a grapheme
      end=offset+(cut?cut.index!+cut[0].length:wordSpace);
    }
    const line=text.slice(offset,end).trimEnd();
    if(!line.length)return null;
    parts.push({start:offset,text:line});offset=end;
  }
  return parts.length?parts:null;
}
/** Only expand a real native UTF-16 range to whole non-space tokens.
 * Hindi combining marks and surrogate pairs stay intact; a device without
 * range callbacks simply shows an unhighlighted caption. */
export function captionTokenRange(text:string,start:number,end:number):[number,number]|null{
 if(!Number.isInteger(start)||!Number.isInteger(end)||start<0||end<=start||end>text.length||!text.slice(start,end).trim())return null;
 while(start<end&&/\s/u.test(text[start]))start++;
 while(end>start&&/\s/u.test(text[end-1]))end--;
 while(start>0&&!/\s/u.test(text[start-1]))start--;
 while(end<text.length&&!/\s/u.test(text[end]))end++;
 return [start,end];
}
export function createUniversalNarration(getEngine:()=>Narrator|null){
 let generation=0;
 const stop=()=>{++generation;getEngine()?.stop();};
 return {stop,async stopAndWait(){stop();await getEngine()?.stopAndWait?.();},async narrate(caption:string,language:TeachingLanguage,rate:TeachingSpeed,start:()=>void,range?:(a:number,b:number)=>void):Promise<LessonSpeech>{
  stop();const id=generation,engine=getEngine(),pieces=narrationSegments(caption);
  if(!engine||!pieces)return 'unavailable';
  let started=false;
  for(const piece of pieces){
   if(id!==generation||getEngine()!==engine)return 'stopped';
   let result:LessonSpeech;
   try{result=await engine.speak(piece.text,language,()=>{
    if(id===generation&&getEngine()===engine&&!started){started=true;start();}
   },(a,b)=>{if(id===generation&&getEngine()===engine)range?.(piece.start+a,piece.start+b);},rate);}catch{return id===generation?'unavailable':'stopped';}
   if(id!==generation||getEngine()!==engine)return 'stopped';
   if(result!=='done')return result;
  }
  return started?'done':'unavailable';
 }};
}
