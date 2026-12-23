import {cleanMemoryText,memorySlots,type MemoryCards,type MemorySlot} from './assistantLocalDataCore.ts';
export function parseBackupCards(value:unknown):MemoryCards{
  if(!value||typeof value!=='object'||Array.isArray(value)||!Object.keys(value).length)throw Error('No memory cards to transfer.');
  const out:MemoryCards={};
  for(const [slot,v] of Object.entries(value)){
    if(!memorySlots.includes(slot as MemorySlot)||typeof v!=='string'||v!==cleanMemoryText(v))throw Error('Unsupported memory snapshot.');
    out[slot as MemorySlot]=v;
  }
  return out;
}
export function backupPayload(cards:unknown){
  return JSON.stringify({format:'arrow-cards-v1',cards:parseBackupCards(cards)});
}
export function readBackupPayload(s:string){
  if(s.length>8192)throw Error('Invalid memory snapshot.');
  const value=JSON.parse(s);if(value?.format!=='arrow-cards-v1'||Object.keys(value).length!==2)throw Error('Unsupported memory backup.');
  return parseBackupCards(value.cards);
}
export function validEnvelope(v:unknown):v is string{return typeof v==='string'&&v.length>=40&&v.length<=16384&&v.length%4===0&&/^[A-Za-z0-9+/]+={0,2}$/.test(v);}
export function validRevision(v:unknown):v is string{return typeof v==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(v);}
