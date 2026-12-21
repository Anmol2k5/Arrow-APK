import {agentStep, type AgentStep} from './phoneAgentPlan.ts';
const apps = Object.freeze({
  'com.google.android.youtube': {name:'YouTube', hint:'Find the visible Search control. Review results yourself; opening a result needs its exact visible label.'},
  'com.android.chrome': {name:'Chrome', hint:'Chrome may use an address bar instead of an accessible Search field. If Arrow cannot match Search uniquely, use the browser yourself.'},
  'com.google.android.apps.maps': {name:'Google Maps', hint:'Look for a visible Search field. Directions and navigation are separate from entering a query.'},
  'com.spotify.music': {name:'Spotify', hint:'If music search is not visible, open the app’s Search tab yourself and check that the expected search field is available.'},
  'com.google.android.apps.photos': {name:'Google Photos', hint:'Look for Search. Reviewing search results is separate from selecting, sharing, or deleting photos.'},
});
export function playbookFor(packageName:string) {
  return Object.hasOwn(apps,packageName) ? apps[packageName as keyof typeof apps] : null;
}
export type Shortcut = 'search' | 'search-scroll';
export function readShortcut(raw:string|null):Shortcut|null {
  return raw==='v1:search'?'search':raw==='v1:search-scroll'?'search-scroll':null;
}
export function shortcutFrom(steps:readonly AgentStep[]):Shortcut|null {
  if(steps.length!==1&&steps.length!==2)return null;
  if(agentStep(steps[0])?.verb!=='type')return null;
  if(steps.length===1)return 'search';
  return agentStep(steps[1])?.verb==='forward'?'search-scroll':null;
}
export function previewShortcut(packageName:string, shape:Shortcut, value:string):readonly AgentStep[]|null {
  if(!playbookFor(packageName)||(shape!=='search'&&shape!=='search-scroll'))return null;
  // Deliberately stricter than generic manual entry: no links, identities,
  // credentials, account/payment language, or digit-bearing identifiers.
  const query=value.trim().normalize('NFKC');
  if(!/^[\p{L}\p{M} &'()-]+$/u.test(query)||
    /\b(?:login|account|auth|password|passcode|pin|otp|token|secret|credential|credentials|verification|bank|payment|code|email|phone)\b|पासवर्ड|ओटीपी|भुगतान/iu.test(query))return null;
  const step=agentStep({verb:'type',label:'Search',text:query});
  if(!step)return null;
  const scroll=agentStep({verb:'forward',label:'',text:''})!;
  return Object.freeze(shape==='search'?[step]:[step,scroll]);
}
