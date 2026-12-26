import {validateVideoExcerpt,showCueTime,type VideoExcerpt} from './approvedVideoExcerpt.ts';

/** Volatile scratchpad, owned by exactly one open caption picker and one pasted transcript.
 * Never a request payload, UI handle, lesson save or player position. */
export type CueStudy=readonly VideoExcerpt[];
export const emptyCueStudy:CueStudy=Object.freeze([]);
export const cueRange=(cue:VideoExcerpt)=>showCueTime(cue.startMs)+' – '+showCueTime(cue.endMs);
const same=(a:VideoExcerpt,b:VideoExcerpt)=>a.startMs===b.startMs&&a.endMs===b.endMs&&a.text===b.text;
export function containsStudyCue(sheet:CueStudy,cue:VideoExcerpt){return sheet.some(x=>same(x,cue));}
export function keepStudyCue(sheet:CueStudy,source:readonly VideoExcerpt[],cue:VideoExcerpt):CueStudy{
  // Only a visible member of this parse. No string-based lookup across transcripts.
  if(!source.includes(cue)||sheet.length>4||!source.every((c,i)=>i===0||source[i-1].endMs<=c.startMs)||
      sheet.some(c=>!source.some(s=>same(c,s))))throw Error('The caption source changed. Start a new local study.');
  if(containsStudyCue(sheet,cue))return sheet;
  if(sheet.length===4)throw Error('You can keep four cues at a time. Forget one first.');
  return Object.freeze([...sheet,validateVideoExcerpt(cue)].sort((a,b)=>a.startMs-b.startMs));
}
export function dropStudyCue(sheet:CueStudy,cue:VideoExcerpt):CueStudy{
  return Object.freeze(sheet.filter(x=>!same(x,cue)));
}
export function studyGap(sheet:CueStudy,i:number):number|null{
  return Number.isInteger(i)&&i>0&&i<sheet.length?sheet[i].startMs-sheet[i-1].endMs:null;
}
export function cueRecallChoices(sheet:CueStudy,at:number):readonly number[]{
  const cue=sheet[at];
  if(!Number.isInteger(at)||!cue||sheet.length<2||sheet.length>4||
     sheet.filter(c=>c.text.toLowerCase()===cue.text.toLowerCase()).length!==1)return Object.freeze([]);
  // Vary the position deterministically; no provider, transcript analysis or RNG.
  const offset=(at+1+(cue.startMs%Math.max(1,sheet.length-1)))%sheet.length;
  return Object.freeze(sheet.map((_,i)=>(i+offset)%sheet.length));
}
