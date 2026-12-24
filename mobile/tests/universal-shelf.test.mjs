import test from 'node:test';
import assert from 'node:assert/strict';
import {emptyUniversalShelf,parseUniversalShelf,encodeUniversalShelf,saveUniversalProject,removeUniversalProject,importUniversalJson} from '../src/universalShelf.ts';
const raw={version:1,id:'a',title:'Scene',nodes:[{id:'box',name:'Block',shape:'box',color:'#FF0000',position:[0,0,0],rotation:[0,0,0],scale:[1,1,1],visible:true,opacity:1}]};
test('private shelf persists validated scene and draft; opening does not mutate another project',()=>{
  const first=saveUniversalProject(emptyUniversalShelf(),raw,'Original',1,'project-1');
  const second=saveUniversalProject(first,{...raw,title:'Edited'},'Copy',2,'project-2');
  const restored=parseUniversalShelf(encodeUniversalShelf({...second,draft:raw}));
  assert.equal(restored.projects.length,2);assert.equal(restored.projects[0].scene.title,'Edited');
  assert.equal(restored.projects[1].scene.title,'Scene');assert.equal(restored.draft.title,'Scene');
  assert.equal(removeUniversalProject(restored,'project-2').projects.length,1);
  assert.equal(restored.projects.length,2);
});
test('rename replaces only exact project; malformed / oversized / cyclic model rejected without changing current scene',()=>{
  const original=saveUniversalProject(emptyUniversalShelf(),raw,'A',1,'project-1');
  const renamed=saveUniversalProject(original,raw,'B',2,'project-1');
  assert.equal(renamed.projects.length,1);assert.equal(renamed.projects[0].name,'B');assert.equal(original.projects[0].name,'A');
  assert.throws(()=>importUniversalJson(JSON.stringify({...raw,nodes:[{...raw.nodes[0],parentId:'box'}]})));
  assert.throws(()=>parseUniversalShelf(JSON.stringify({...original,projects:[...original.projects,...original.projects]})));
  assert.throws(()=>parseUniversalShelf(' '.repeat(1800000)));
  assert.throws(()=>saveUniversalProject(original,raw,'https://example.com',2,'project-1'));
});
test('bounded saved scene count cannot silently evict user work',()=>{
  let saved=emptyUniversalShelf();
  for(let i=0;i<12;i++)saved=saveUniversalProject(saved,raw,'scene '+i,i,'project-'+i);
  assert.throws(()=>saveUniversalProject(saved,raw,'overflow',13,'project-over'));
  assert.equal(saved.projects.length,12);
});
test('project previews and three numeric camera bookmarks survive local round trip and reject malformed records',()=>{
  const bookmark={version:1,projection:'perspective',view:[0,0,0,1,1,.6,.2]};
  const thumbnail='/9j/AAAA';
  const p=saveUniversalProject(emptyUniversalShelf(),raw,'Model',1,'project-1',{thumbnail,bookmarks:[bookmark]});
  const restored=parseUniversalShelf(encodeUniversalShelf(p));
  assert.deepEqual(restored.projects[0].bookmarks,[bookmark]);
  assert.equal(restored.projects[0].thumbnail,thumbnail);
  assert.equal(saveUniversalProject(restored,raw,'Renamed',2,'project-1').projects[0].thumbnail,thumbnail);
  assert.equal(saveUniversalProject(restored,{...raw,title:'Changed'},'Changed',3,'project-1').projects[0].thumbnail,undefined);
  assert.throws(()=>saveUniversalProject(restored,raw,'Model',2,'project-1',{thumbnail:'https://example.com/1.jpg'}));
  assert.throws(()=>saveUniversalProject(restored,raw,'Model',2,'project-1',{bookmarks:[{...bookmark,view:[0,0,0,1,99,0,0]}]}));
  assert.throws(()=>saveUniversalProject(restored,raw,'Model',2,'project-1',{bookmarks:Array(4).fill(bookmark)}));
  assert.throws(()=>parseUniversalShelf(JSON.stringify({...restored,projects:[{...restored.projects[0],bookmarks:[{...bookmark,projection:'unknown'}]}]})));
});
