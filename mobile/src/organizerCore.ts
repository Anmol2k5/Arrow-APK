/** Optional user-entered organizer data. No OS alarm, background job or model transfer. */
export const organizerKinds=['note','reminder','routine'] as const;
export type OrganizerKind=typeof organizerKinds[number];
export type OrganizerEntry={id:number;kind:OrganizerKind;title:string;due:string|null;doneOn:string|null};
export type Organizer={nextId:number;items:OrganizerEntry[]};
export type OrganizerMutation={kind:'organizer';operation:'enable'|'disable'}|{kind:'organizer_add';entry:Omit<OrganizerEntry,'id'|'doneOn'>}|{kind:'organizer_update';expected:OrganizerEntry;entry:Omit<OrganizerEntry,'id'|'doneOn'>}|{kind:'organizer_done';expected:OrganizerEntry;done:boolean;day:string}|{kind:'organizer_remove';expected:OrganizerEntry};
export const MAX_ORGANIZER_ITEMS=6, MAX_ORGANIZER_TITLE=100;
export const blankOrganizer=():Organizer=>({nextId:1,items:[]});
const shape=(v:unknown,keys:string[])=>v!==null&&typeof v==='object'&&!Array.isArray(v)&&Object.keys(v).length===keys.length&&keys.every(k=>Object.hasOwn(v,k));
export function organizerDay(now:Date=new Date()):string{
 if(!Number.isFinite(now.getTime()))throw Error('Date unavailable.');
 return [now.getFullYear().toString().padStart(4,'0'),String(now.getMonth()+1).padStart(2,'0'),String(now.getDate()).padStart(2,'0')].join('-');
}
function validDay(v:unknown):v is string{
 if(typeof v!=='string'||!/^20\d\d-\d{2}-\d{2}$/.test(v))return false;
 const d=new Date(v+'T12:00:00Z');return Number.isFinite(d.getTime())&&d.toISOString().slice(0,10)===v;
}
function fields(v:unknown,clean:(v:unknown)=>string):Omit<OrganizerEntry,'id'|'doneOn'>{
 if(!shape(v,['kind','title','due']))throw Error('Invalid organizer entry.');
 const x=v as Omit<OrganizerEntry,'id'|'doneOn'>;
 if(!organizerKinds.includes(x.kind)||typeof x.title!=='string'||x.title.length>MAX_ORGANIZER_TITLE||clean(x.title)!==x.title)throw Error('Use a short title without private credentials.');
 if(x.kind==='reminder'?!validDay(x.due):x.due!==null)throw Error('Enter a valid reminder date (YYYY-MM-DD).');
 return {kind:x.kind,title:x.title,due:x.due};
}
export function validateOrganizer(v:unknown,clean:(v:unknown)=>string):Organizer{
 if(!shape(v,['nextId','items']))throw Error('Invalid organizer.');
 const x=v as Organizer;if(!Number.isSafeInteger(x.nextId)||x.nextId<1||!Array.isArray(x.items)||x.items.length>MAX_ORGANIZER_ITEMS)throw Error('Invalid organizer limits.');
 const seen=new Set<number>();const items=x.items.map(item=>{
   if(!shape(item,['id','kind','title','due','doneOn'])||!Number.isSafeInteger(item.id)||item.id<1||item.id>=x.nextId||seen.has(item.id)||
      (item.doneOn!==null&&(!validDay(item.doneOn)||item.kind==='note')))throw Error('Invalid organizer item.');
   seen.add(item.id);return {id:item.id,...fields({kind:item.kind,title:item.title,due:item.due},clean),doneOn:item.doneOn};
 });return {nextId:x.nextId,items};
}
export function editOrganizer(current:Organizer|undefined,op:OrganizerMutation,clean:(v:unknown)=>string,day:string):Organizer|undefined{
 if(op.kind==='organizer'){
   if(op.operation==='enable')return current??blankOrganizer();if(op.operation==='disable')return undefined;throw Error('Choose an organizer setting.');
 }
 if(!current)throw Error('Enable the local organizer first.');
 if(op.kind==='organizer_add'){
   if(current.items.length>=MAX_ORGANIZER_ITEMS||current.nextId>=Number.MAX_SAFE_INTEGER)throw Error('The organizer is full.');
   return {nextId:current.nextId+1,items:[...current.items,{id:current.nextId,...fields(op.entry,clean),doneOn:null}]};
 }
 const item=current.items.find(e=>e.id===op.expected?.id);
 if(!item||JSON.stringify(item)!==JSON.stringify(op.expected))throw Error('This item changed. Open it again.');
 if(op.kind==='organizer_remove')return {...current,items:current.items.filter(e=>e.id!==item.id)};
 let next:OrganizerEntry;
 if(op.kind==='organizer_update'){const edit=fields(op.entry,clean);next={...item,...edit,doneOn:edit.kind===item.kind&&edit.due===item.due?item.doneOn:null};}
 else if(op.kind==='organizer_done'){
   if(item.kind==='note'||typeof op.done!=='boolean'||!validDay(op.day)||op.day!==day)throw Error('The checklist day changed. Refresh first.');
   next={...item,doneOn:op.done?day:null};
 }else throw Error('Choose a supported organizer action.');
 return {...current,items:current.items.map(e=>e.id===item.id?next:e)};
}
export function organizerBrief(organizer:Organizer|undefined,day:string){
 const all=organizer?.items??[];const due=all.filter(e=>e.kind==='reminder'&&!e.doneOn&&e.due!==null&&e.due<=day).sort((a,b)=>a.due!.localeCompare(b.due!));
 const routines=all.filter(e=>e.kind==='routine');return {due,routines,remaining:routines.filter(e=>e.doneOn!==day).length};
}

/** Match local saved notes only; query is ephemeral and never sent to a provider. */
export function searchOrganizerNotes(organizer:Organizer|undefined,query:string):OrganizerEntry[]{
 const terms=query.trim().normalize('NFKC').toLocaleLowerCase().slice(0,MAX_ORGANIZER_TITLE).split(/\s+/u).filter(Boolean);
 return (organizer?.items??[]).filter(e=>e.kind==='note'&&terms.every(t=>e.title.normalize('NFKC').toLocaleLowerCase().includes(t)));
}
