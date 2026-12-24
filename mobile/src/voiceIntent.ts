import { appSearchDraft, phoneCommand, spokenYouTubeDraft, spokenChromeDraft, whatsappDraft } from './phoneCommandCore.ts';
import { agentStep, type AgentStep } from './phoneAgentPlan.ts';

export type VoiceIntent =
  | {kind:'launcher'; draft:string}
  | {kind:'agent'; steps:readonly AgentStep[]}
  | {kind:'media'; entry:'capture'|'pick'|'review'|'front-camera'|'rear-camera'}
  | {kind:'unsupported'};
const scroll=(forward:boolean):VoiceIntent=>({kind:'agent',steps:[
  {verb:forward?'forward':'backward',label:'',text:''},
]});
const localOnly=/(?:^(?:please\s+)?(?:open|launch|start|type|tap|click|scroll|swipe|send|post|share|draft|delete|read (?:this|my)|show (?:this|my)|take (?:a |my )?photo)\b|(?:^|\s)(?:kholo|likho|bhejo|karo|dikhao|खोलो|लिखो|भेजो|करो|दिखाओ|स्क्रॉल)(?=\s|$)|\b(?:is|iss) screen (?:pe|par)\b|इस स्क्रीन)/iu;
// Final local speech only. A classified command is an inert editor draft, never a ticket.
export function phoneIntent(raw:string):VoiceIntent|null {
  const value=raw.trim().normalize('NFC').replace(/[.!?।]+$/u,'').trim();
  if(!value || value.length>700 || /[\p{Cc}\p{Cf}]/u.test(value))return {kind:'unsupported'};
  if(/^(?:open (?:the )?(?:rear|back) camera|(?:rear|back) camera kholo|(?:बैक|रियर) कैमरा खोलो|(?:rear|back) camera se meri photo lo)$/iu.test(value))return {kind:'media',entry:'rear-camera'};
  if(/^(?:front camera se meri photo lo|फ्रंट कैमरा से मेरी फोटो लो|take a selfie)$/iu.test(value))return {kind:'media',entry:'front-camera'};
  if(/^(?:open (?:the )?(?:front|selfie) camera|front camera kholo|selfie camera kholo|फ्रंट कैमरा खोलो|सेल्फी कैमरा खोलो)$/iu.test(value))return {kind:'media',entry:'front-camera'};
  if(/^(?:take (?:a|my) (?:photo|picture)|meri photo lo|मेरी फोटो लो)$/iu.test(value))return {kind:'media',entry:'capture'};
  if(/^(?:choose (?:a|one) photo|pick (?:a|one) photo|photo chuno|फोटो चुनो)$/iu.test(value))return {kind:'media',entry:'pick'};
  if(/^(?:review (?:a |the |my )?photo|prepare (?:a|this) photo (?:for sharing|to share)|ye photo share karne ke liye ready karo|ये फोटो शेयर करने के लिए रेडी करो)$/iu.test(value))return {kind:'media',entry:'review'};
  if(/^(?:scroll (?:down|forward)|(?:neeche|niche|नीचे) (?:scroll karo|स्क्रॉल करो))$/iu.test(value))return scroll(true);
  if(/^(?:scroll (?:up|backward)|(?:upar|ऊपर) (?:scroll karo|स्क्रॉल करो))$/iu.test(value))return scroll(false);
  if(/^(?:describe this screen|what is on (?:this|my) screen|is screen pe kya hai|इस स्क्रीन (?:पे|पर) क्या है)$/iu.test(value))return {kind:'agent',steps:[]};
  const words=/^(?:type (.+) (?:in|into) search|search (?:mein|me|में) (.+?) (?:likho|लिखो))$/iu.exec(value);
  if(words){
    const row=agentStep({verb:'type',label:'Search',text:words[1]??words[2]});
    return row?{kind:'agent',steps:[row]}:{kind:'unsupported'};
  }
  if(phoneCommand(value)||appSearchDraft(value)||spokenYouTubeDraft(value)!==null||spokenChromeDraft(value)!==null||whatsappDraft(value))return {kind:'launcher',draft:value};
  if(/^(?:whatsapp|व्हाट्सएप|व्हाट्सऐप|chrome|क्रोम|search (?:in )?chrome|search youtube)(?: |$)/iu.test(value))return {kind:'unsupported'};
  return localOnly.test(value)?{kind:'unsupported'}:null;
}
