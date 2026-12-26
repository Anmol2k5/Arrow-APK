// Local-only read requests. Titles/targets are data selectors, never instructions.
// Do not search drafts, files, a user account or the network.
import {publicSceneText} from './universalScene.ts';
import type {SceneProject,SceneShelf} from './universalShelf.ts';
import {resolveSceneTargets} from './universalEdits.ts';
export type ProjectOpen={which:'recent'|'named';name?:string;part?:string};
const key=(s:string)=>s.normalize('NFKC').toLocaleLowerCase('en-US').trim().replace(/\s+/gu,' ');
export function projectOpenIntent(raw:string):ProjectOpen|null{
 if(!publicSceneText(raw,148)||!/^[-\p{L}\p{M}\p{N} .?!।]+$/u.test(raw))return null;
 const text=key(raw).replace(/[.!?।]+$/u,'');
 if(/(?:^| )(?:otp|password|passcode|pin|secret|token|api key|private key|ओटीपी|पासवर्ड|पिन|send|delete|share|upload|call|then|फिर|भेजो|हटाओ)(?: |$)|(?:[0-9०-९][ -]?){5}/u.test(text))return null;
 let base=text,part:string|undefined;
 const both=/^(.+?) (?:and (?:highlight|focus(?: on)?) (?:its |the )?|aur (?:highlight |focus )?(?:uska |uske )?|और (?:उसका |उसके )?)(.+?)$/u.exec(text);
 if(both){base=both[1];part=both[2].replace(/ (?:highlight karo|dikhao|हाइलाइट करो|दिखाओ)$/u,'');if(!part||part.length>48||/(?:^| )(?:and|aur|और)(?: |$)/u.test(part))return null;}
 if(/^(?:(?:open|reopen|load) (?:my |the )?(?:previous|last|latest|most recent) (?:saved )?(?:3d )?(?:project|model)|(?:mera |mera wala )?(?:pichla|pichhla|aakhri) (?:saved )?(?:3d )?(?:project|model) kholo|(?:मेरा )?(?:पिछला|आखिरी) (?:सेव किया हुआ )?(?:3डी |3d )?(?:प्रोजेक्ट|मॉडल) खोलो)$/u.test(base))return {which:'recent',...(part?{part}:{})};
 const n=/^(?:open|load|reopen) (?:my |the )?(?:saved )?(?:3d )?(?:project|model) (?:named|called) (.+)$/u.exec(base);
 return n&&n[1].length<=80&&!/(?:^| )(?:and|aur|और)(?: |$)/u.test(n[1])?{which:'named',name:n[1],...(part?{part}:{})}:null;
}
export type ProjectMatch={status:'match';project:SceneProject;partId?:string;unresolved?:string}|{status:'missing'|'ambiguous'};
export function findSavedProject(shelf:SceneShelf,ask:ProjectOpen,currentProjectId?:string):ProjectMatch{
 let list=shelf.projects;
 if(ask.which==='named')list=list.filter(p=>key(p.name)===key(ask.name??''));
 else{
   // Previous means the most recently saved project other than the open one,
   // not an old revision of the currently active document. Dates tie → abstain.
   list=list.filter(p=>p.id!==currentProjectId);const newest=Math.max(...list.map(p=>p.updated));list=list.filter(p=>p.updated===newest);
 }
 if(list.length!==1)return {status:list.length?'ambiguous':'missing'};
 const project=list[0];
 if(!ask.part)return {status:'match',project};
 const target=resolveSceneTargets(project.scene,ask.part);const node=target.ids.length===1&&!target.ambiguous?project.scene.nodes.find(n=>n.id===target.ids[0]):undefined;
 let displayed=!!node&&node.opacity>0;for(let part=node;part;part=part.parentId?project.scene.nodes.find(n=>n.id===part!.parentId):undefined){if(!part.visible){displayed=false;break;}}
 return displayed&&node?{status:'match',project,partId:node.id}:{status:'match',project,unresolved:ask.part};
}
