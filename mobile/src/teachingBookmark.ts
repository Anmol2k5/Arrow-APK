import {drawingDurationMs} from './drawingScene.ts';
import type {TeachingLesson} from './teachingLesson.ts';
import type {TeachingSpeed} from './teachingPlayback.ts';

/** No audio, identity, marks, quiz answers or permission state. Only a manually saved playhead. */
export type TeachingBookmark={step:number;timeMs:number;speed:TeachingSpeed};
export const stepDuration=(step:TeachingLesson['steps'][number])=>Math.max(1300,drawingDurationMs(step.scene),Math.min(18_000,step.caption.length*55));

export function parseTeachingBookmark(value:unknown,lesson:TeachingLesson):TeachingBookmark {
  const bad=()=>new Error('Invalid lesson playback position.');
  if(!value||typeof value!=='object'||Array.isArray(value))throw bad();
  const v=value as Record<string,unknown>;
  if(Object.keys(v).length!==3||typeof v.step!=='number'||!Number.isInteger(v.step)||v.step<0||v.step>=lesson.steps.length||
     typeof v.timeMs!=='number'||!Number.isSafeInteger(v.timeMs)||v.timeMs<0||v.timeMs>stepDuration(lesson.steps[v.step])||
     (v.speed!==.85&&v.speed!==1&&v.speed!==1.2))throw bad();
  return {step:v.step,timeMs:v.timeMs,speed:v.speed};
}
