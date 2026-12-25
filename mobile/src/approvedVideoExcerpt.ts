// User-supplied, timed transcript excerpts only. Never a player probe, capture or download.
// The full pasted transcript and playhead are local; the selected individual cue is the only
// value the teaching relay can receive, after its existing exact-text destination review.
export type VideoExcerpt = Readonly<{source:'user_supplied_transcript'; startMs:number; endMs:number; text:string}>;
const maxMs=12*60*60*1000;
const invalid=/[\u0000-\u0008\u000b-\u001f\u007f-\u009f\u202a-\u202e\u2066-\u2069\ud800-\udfff]/u;
const noMarkup=/[<>]|(?:https?:\/\/|www\.)/i;
function fail():never{throw Error('Use non-overlapping plain-text WebVTT or SRT cues, up to 32 cues and 320 characters per cue.');}
export function cueTime(raw:string):number|null{
  const match=/^(?:(\d{1,2}):)?(\d{1,2}):([0-5]\d)(?:[.,](\d{1,3}))?$/.exec(raw.trim());
  if(!match||match[1]&&+match[2]>=60)return null;
  const value=((+(match[1]||0)*60 + +match[2])*60 + +match[3])*1000 + +(match[4]||'').padEnd(3,'0');
  return value<=maxMs?value:null;
}
export const showCueTime=(ms:number)=>{
  const s=Math.floor(ms/1000);const h=Math.floor(s/3600);
  return (h?h+':':'')+(h?String(Math.floor(s%3600/60)).padStart(2,'0'):Math.floor(s/60))+':'+
    String(s%60).padStart(2,'0')+'.'+String(ms%1000).padStart(3,'0');
};
function validText(v:unknown):v is string{return typeof v==='string'&&v.length>0&&v.length<=320&&v.trim()===v&&!invalid.test(v)&&!/[\r\n\t]/.test(v)&&!noMarkup.test(v);}
export function validateVideoExcerpt(v:VideoExcerpt):VideoExcerpt{
  if(!v||Object.keys(v).sort().join(',')!=='endMs,source,startMs,text'||v.source!=='user_supplied_transcript'||
     !Number.isSafeInteger(v.startMs)||!Number.isSafeInteger(v.endMs)||v.startMs<0||v.endMs>maxMs||
     v.startMs>=v.endMs||!validText(v.text))return fail();
  return Object.freeze({source:'user_supplied_transcript',startMs:v.startMs,endMs:v.endMs,text:v.text});
}
export function parseVideoExcerpts(input:string):readonly VideoExcerpt[]{
  if(typeof input!=='string'||input.length===0||input.length>16000)fail();
  const normalized=input.replace(/^\uFEFF/,'').replace(/\r\n/g,'\n').trim();
  if(invalid.test(normalized))fail();
  const blocks=normalized.split(/\n[ \t]*\n+/);if(blocks[0]==='WEBVTT')blocks.shift();
  if(!blocks.length||blocks.length>32)fail();
  const cues:VideoExcerpt[]=[];
  for(const block of blocks){
    const lines=block.split('\n');
    if(/^\d{1,5}$/.test(lines[0]))lines.shift(); // optional SRT index is not timing evidence
    const range=/^([^ ]+) +--> +([^ ]+)$/.exec((lines.shift()||'').trim());
    if(!range||!lines.length)fail();
    const start=cueTime(range[1]),end=cueTime(range[2]);
    if(start===null||end===null||cues.length>0&&start<cues[cues.length-1].endMs)fail();
    const text=lines.map(l=>l.trim()).join(' ');
    cues.push(validateVideoExcerpt({source:'user_supplied_transcript',startMs:start,endMs:end,text}));
  }
  return Object.freeze(cues);
}
export function cueAtTime(cues:readonly VideoExcerpt[],time:number):number{
  return Number.isSafeInteger(time)&&time>=0?cues.findIndex(c=>c.startMs<=time&&time<c.endMs):-1;
}
