// Native sends only these finite codes after a local final utterance. Never evaluate a
// transcript, accept a model response, open another app, or route exports from this lane.
import type {SceneToolRequest,SceneToolSummary} from './universalCapability.ts';
import type {UniversalScene} from './universalScene.ts';
type LocalCommand=Pick<SceneToolRequest,'operation'|'targetObjectId'|'instruction'|'vector'|'finish'|'language'>;
export function translateBuddyCue(cue:string,s:SceneToolSummary,scene:UniversalScene):LocalCommand|string{
 const selected=s.selectedObjectId;
 if(['BLUE','RED','ROTATE','METAL'].includes(cue)){
  if(!selected||!s.components.some(n=>n.id===selected&&n.visible))return 'Select one visible part, then repeat the instruction.';
  if(cue==='ROTATE')return {operation:'rotateObject',targetObjectId:selected,vector:[0,30,0]};
  if(cue==='METAL')return {operation:'changeMaterial',targetObjectId:selected,finish:'alloy'};
  return {operation:'editObject',targetObjectId:selected,instruction:cue==='BLUE'?'make it blue':'make it red'};
 }
 if(cue==='FOCUS_ENGINE'||cue==='FOCUS_LEFT_ENGINE'||cue==='FOCUS_RIGHT_ENGINE'){
  // Use the entire local validated scene, not the intentionally truncated model summary.
  const names=cue==='FOCUS_ENGINE'?['engine','left engine','right engine']:[cue==='FOCUS_LEFT_ENGINE'?'left engine':'right engine'];
  const byId=new Map(scene.nodes.map(n=>[n.id,n]));
  const matches=scene.nodes.filter(n=>{
   if(!names.includes(n.name.toLowerCase())||n.opacity<=0)return false;
   let current:typeof n|undefined=n;
   for(let i=0;i<=16&&current;i++){if(!current.visible)return false;if(!current.parentId)return true;current=byId.get(current.parentId);}
   return false;
  });
  return matches.length===1?{operation:'focusObject',targetObjectId:matches[0].id}:matches.length?'Which engine? Say left engine or right engine.':'No matching visible engine in this scene.';
 }
 switch(cue){
  case 'EXPLODE':return {operation:'explodeScene'};
  case 'ASSEMBLE':return {operation:'assembleScene'};
  case 'UNDO':return {operation:'undo'};
  case 'REDO':return {operation:'redo'};
  case 'ANIMATE':return {operation:'startAnimation'};
  case 'PAUSE':return {operation:'pauseAnimation'};
  case 'LESSON':return {operation:'startLesson'};
  case 'HINDI':return {operation:'startLesson',language:'hi'};
  case 'NEXT':return {operation:'nextLessonStep'};
  case 'PREVIOUS':return {operation:'previousLessonStep'};
  default:return 'Unsupported Buddy scene command.';
 }
}
