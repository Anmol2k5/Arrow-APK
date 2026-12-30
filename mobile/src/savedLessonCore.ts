import { parseTeachingLesson, type LessonLocale, type TeachingLesson } from './teachingLesson.ts';

import {parseTeachingBookmark,type TeachingBookmark} from './teachingBookmark.ts';

export const MAX_SAVED_LESSONS=8;
const MAX_BYTES=32*1024;
const MAX_NAME=60;
const origins=['ai','demo','diagram'] as const;
export type LessonOrigin=typeof origins[number];
type Details={name:string;origin:LessonOrigin;locale:LessonLocale;savedAt:number};
type Entry=Details&{lesson:TeachingLesson;version:1|2;bookmark?:TeachingBookmark};
export type LessonRow=(Details&{kind:'lesson';id:number})|{kind:'damaged';id:number;};
export type SavedLessonStore={
  get(id:number):Promise<string|null>;
  put(id:number,raw:string):Promise<void>;
  remove(id:number):Promise<void>;
};
const unavailable=()=>new Error('This saved lesson is unavailable or damaged.');
const label=(name:string)=>{
  if(typeof name!=='string'||name.length>MAX_NAME||!name.trim()||/[\u0000-\u001f\u007f-\u009f\u202a-\u202e\u2066-\u2069\ud800-\udfff]/u.test(name))
    throw Error('Use a visible lesson name, up to 60 characters.');
  return name.trim();
};
const validID=(id:number)=>Number.isInteger(id)&&id>=0&&id<MAX_SAVED_LESSONS;

function unpack(raw:string):Entry {
  if(typeof raw!=='string'||!raw.length||raw.length>MAX_BYTES||new TextEncoder().encode(raw).byteLength>MAX_BYTES)throw unavailable();
  const e=JSON.parse(raw);
  if(!e||typeof e!=='object'||Array.isArray(e)||Object.keys(e).length!==(e.version===2?7:6)||Object.keys(e).some(k=>!['version','name','origin','locale','savedAt','lesson',...(e.version===2?['bookmark']:[])].includes(k))
      ||(e.version!==1&&e.version!==2)||!origins.includes(e.origin)||!['en-IN','hi-IN'].includes(e.locale)
      ||!Number.isSafeInteger(e.savedAt)||e.savedAt<0||e.savedAt>8_640_000_000_000_000)throw unavailable();
  const lesson=parseTeachingLesson(e.lesson);
  return {version:e.version,name:label(e.name),origin:e.origin,locale:e.locale,savedAt:e.savedAt,lesson,
    ...(e.version===2?{bookmark:parseTeachingBookmark(e.bookmark,lesson)}:{})};
}

/** Per-slot atomic saves, no backup keys/index to leave behind on deletion.
 * This serializes bridge calls even when views unmount during an approved save.
 * No network, retained credentials, audio files, markings or task state.
 */
export function savedLessonRepository(storage:SavedLessonStore){
  let serial:Promise<unknown>=Promise.resolve();
  function queued<T>(fn:()=>Promise<T>):Promise<T>{
    const run=serial.then(fn);
    serial=run.catch(()=>{});
    return run;
  }
  return {
    list:()=>queued(async()=>{
      const results:LessonRow[]=[];
      for(let id=0;id<MAX_SAVED_LESSONS;id++){
        const raw=await storage.get(id);
        if(raw===null)continue;
        try{
          const {name,locale,origin,savedAt}=unpack(raw);
          results.push({kind:'lesson',id,name,origin,locale,savedAt});
        }catch{results.push({kind:'damaged',id});}
      }
      return results.sort((a,b)=>(b.kind==='lesson'?b.savedAt:-1)-(a.kind==='lesson'?a.savedAt:-1)||a.id-b.id);
    }),
    save:(name:string,origin:LessonOrigin,locale:LessonLocale,lesson:TeachingLesson,now:number,bookmark?:TeachingBookmark)=>queued(async()=>{
      const raw=JSON.stringify(unpack(JSON.stringify({version:bookmark===undefined?1:2,name:label(name),origin,locale,savedAt:now,lesson:parseTeachingLesson(lesson),bookmark})));
      for(let id=0;id<MAX_SAVED_LESSONS;id++){
        if(await storage.get(id)!==null)continue;
        await storage.put(id,raw);
        return id;
      }
      throw Error('Saved lessons are full. Delete a lesson before saving another.');
    }),
    load:(id:number)=>queued(async()=>{
      if(!validID(id))throw unavailable();
      const raw=await storage.get(id);
      if(raw===null)throw unavailable();
      try{return unpack(raw);}catch{throw unavailable();}
    }),
    rename:(id:number,name:string)=>queued(async()=>{
      const nextName=label(name);
      if(!validID(id))throw unavailable();
      const raw=await storage.get(id);
      if(raw===null)throw unavailable();
      let entry:Entry;
      try{entry=unpack(raw);}catch{throw unavailable();}
      if(entry.name===nextName)return nextName;
      const renamed=JSON.stringify({...entry,name:nextName});
      if(new TextEncoder().encode(renamed).byteLength>MAX_BYTES)throw Error('Use a visible shorter lesson name.');
      await storage.put(id,renamed);
      return nextName;
    }),
    delete:(id:number)=>queued(async()=>{
      if(!validID(id))throw unavailable();
      await storage.remove(id);
    }),
  };
}
