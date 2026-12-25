// Translate a narrow camera vocabulary. Unknown text remains a scene edit or a
// clarification; a selected object is never rotated merely by moving the view.
export type SceneCameraAction='left'|'right'|'up'|'down'|'in'|'out'|'front'|'side'|'above';
export function sceneCameraCommand(raw:string,hasPartSelection:boolean):SceneCameraAction|null{
 if(typeof raw!=='string'||raw.length>80)return null;
 const s=raw.normalize('NFKC').trim().toLowerCase().replace(/[.!?।]+$/u,'');
 const named=/^(?:orbit(?: (?:the )?(?:model|view|camera))?|rotate (?:the )?(?:view|camera|model)|turn (?:the )?(?:view|camera)) (left|right|up|down)$/.exec(s);
 if(named)return named[1] as SceneCameraAction;
 if(s==='zoom in'||s==='zoom out')return s==='zoom in'?'in':'out';
 const views:Record<string,SceneCameraAction>={'front view':'front','side view':'side','top view':'above','view from above':'above','baayen ghumao':'left','daayen ghumao':'right','ऊपर से दिखाओ':'above','सामने से दिखाओ':'front','बाएँ से दिखाओ':'left','दाएँ से दिखाओ':'right'};
 if(Object.hasOwn(views,s))return views[s];
 if(!hasPartSelection&&/^(?:rotate it|isko ghumao|इसे घुमाओ)$/u.test(s))return 'right';
 return null;
}
