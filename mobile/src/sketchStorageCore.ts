import type { DrawingScene } from './drawingScene.ts';
import { nameSketch,sketchScene } from './sketchEditor.ts';
export type SavedSketch={id:number;name:string;scene:DrawingScene};
export type SketchShelf={version:1;nextId:number;items:SavedSketch[]};
export const MAX_SKETCHES=8, MAX_SHELF_CHARS=510_000;
export const emptyShelf=():SketchShelf=>({version:1,nextId:1,items:[]});
export function readSketchShelf(raw:string|null):SketchShelf{
  if(raw===null)return emptyShelf();
  if(!raw||raw.length>MAX_SHELF_CHARS)throw Error('Drawing library is too large.');
  let v;try{v=JSON.parse(raw);}catch{throw Error('Could not read saved drawings.');}
  if(!v||Object.keys(v).length!==3||v.version!==1||!Number.isSafeInteger(v.nextId)||v.nextId<1||!Array.isArray(v.items)||v.items.length>MAX_SKETCHES)
    throw Error('Could not read saved drawings.');
  const seen=new Set<number>();
  const items=v.items.map((entry:SavedSketch)=>{
    if(!entry||Object.keys(entry).length!==3||typeof entry.name!=='string'||nameSketch(entry.name)!==entry.name||!Number.isSafeInteger(entry.id)||entry.id<1||entry.id>=v.nextId||seen.has(entry.id))
      throw Error('Could not read saved drawings.');
    const scene=sketchScene(entry.scene);if(!scene||scene.title!==entry.name)throw Error('Could not read saved drawings.');
    seen.add(entry.id);return {id:entry.id,name:entry.name,scene};
  });
  return {version:1,nextId:v.nextId,items};
}
export function saveNamedSketch(shelf:SketchShelf,scene:DrawingScene,input:string,id?:number){
  const name=nameSketch(input), value=name?sketchScene({...scene,title:name}):null;
  if(!name||!value||!value.elements.length)throw Error('Name the sketch and add a drawing before saving.');
  const i=shelf.items.findIndex(e=>e.id===id);
  if(id!==undefined&&i<0)throw Error('Saved drawing no longer exists.');
  if(i<0&&shelf.items.length>=MAX_SKETCHES)throw Error('Delete a saved drawing before making another copy.');
  const saved:SavedSketch={id:id??shelf.nextId,name,scene:value};
  const next:SketchShelf={version:1,nextId:shelf.nextId+(id===undefined?1:0),items:i<0?[...shelf.items,saved]:shelf.items.map((e,n)=>n===i?saved:e)};
  const json=JSON.stringify(next);readSketchShelf(json);
  return {saved,next,json};
}
export function removeNamedSketch(shelf:SketchShelf,id:number):SketchShelf {
  return {...shelf,items:shelf.items.filter(e=>e.id!==id)};
}
