import { requireOptionalNativeModule } from 'expo';
import { Platform } from 'react-native';
import { cleanMemoryText } from './assistantLocalDataCore';
import { MAX_ORGANIZER_TITLE } from './organizerCore';

export type BuddyOrganizerDraft = Readonly<{kind:'note'|'reminder';title:string;due:string;time:string}>;
type Bridge={addListener?(kind:string,listener:()=>void):{remove():void};hasBuddyOrganizerDraft?():Promise<boolean>;takeBuddyOrganizerDraft?():Promise<unknown>;discardBuddyOrganizerDraft?():Promise<void>};
const native=Platform.OS==='android'?requireOptionalNativeModule<Bridge>('ArrowPhoneGuide'):null;
export function subscribeBuddyOrganizerStop(listener:()=>void){
  try{const subscription=native?.addListener?.('onAssistantEmergencyStop',listener);return ()=>subscription?.remove();}catch{return ()=>{};}
}
// The deep link contains no data and cannot by itself create a draft.
export async function hasBuddyOrganizerDraft(){try{return (await native?.hasBuddyOrganizerDraft?.())===true;}catch{return false;}}
export async function discardBuddyOrganizerDraft(){try{await native?.discardBuddyOrganizerDraft?.();}catch{/* No rights to preserve after a failed consume. */}}
export async function takeBuddyOrganizerDraft():Promise<BuddyOrganizerDraft|null>{
  try{
    const raw=await native?.takeBuddyOrganizerDraft?.();
    if(!raw||typeof raw!=='object')return null;
    const {kind,title,due,time}=raw as Partial<BuddyOrganizerDraft>;
    if(typeof title!=='string'||title.length>MAX_ORGANIZER_TITLE||cleanMemoryText(title)!==title||typeof due!=='string'||typeof time!=='string')return null;
    if(kind==='note'&&due===''&&time==='')return {kind,title,due,time};
    if(kind==='reminder'&&/^\d{4}-\d{2}-\d{2}$/.test(due)&&/^(?:[01]\d|2[0-3]):[0-5]\d$/.test(time))return {kind,title,due,time};
    return null;
  }catch{return null;}
}
