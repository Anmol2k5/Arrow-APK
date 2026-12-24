// Only the single local working copy, never project history, undo, speech or provider settings.
import { sketchScene } from './sketchEditor.ts';
import type { DrawingScene } from './drawingScene.ts';
export function decodeDraft(raw:string|null):DrawingScene|null {
  if(raw===null)return null;
  if(typeof raw!=='string'||raw.length>110_000)throw Error('The recovery drawing is too large.');
  let s=null;
  try{s=sketchScene(JSON.parse(raw));}catch{}
  if(!s)throw Error('Could not read the recovery drawing.');
  return s;
}
type DraftIO={loadSketchDraft():Promise<string|null>;storeSketchDraft(json:string):Promise<void>;deleteSketchDraft():Promise<void>};
export function draftRepository(io:DraftIO){
  let tail:Promise<unknown>=Promise.resolve();
  function order<T>(op:()=>Promise<T>):Promise<T>{
    const result=tail.then(op,op);tail=result.catch(()=>{});return result;
  }
  return {
    load:()=>order(async()=>decodeDraft(await io.loadSketchDraft())),
    save:(scene:DrawingScene)=>{
      const snapshot=sketchScene(scene);
      if(!snapshot)return Promise.reject(Error('Could not save the recovery drawing.'));
      const json=JSON.stringify(snapshot);
      if(json.length>110_000)return Promise.reject(Error('The recovery drawing is too large.'));
      return order(()=>io.storeSketchDraft(json));
    },
    clear:()=>order(()=>io.deleteSketchDraft()),
  };
}
