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

test('v1 library migrates without modifying legacy JSON; future/corrupt schemas never become an empty shelf',()=>{
  const legacy=JSON.stringify({version:1,draft:raw,projects:[{id:'project-1',name:'नाम',updated:0,scene:raw}]});
  const migrated=parseUniversalShelf(legacy);assert.equal(migrated.version,2);assert.equal(migrated.projects[0].name,'नाम');
  assert.equal(JSON.parse(legacy).version,1);assert.equal(JSON.parse(encodeUniversalShelf(migrated)).version,2);
  assert.throws(()=>parseUniversalShelf(legacy.replace('"version":1','"version":3')));
  assert.throws(()=>parseUniversalShelf(legacy.slice(0,-1)));
  assert.throws(()=>parseUniversalShelf(''));assert.equal(parseUniversalShelf(null).projects.length,0);
});
test('selected part, paused/running animation intent, material and recovery metadata round-trip with scene validation',()=>{
  const scene={...raw,nodes:[{...raw.nodes[0],finish:'copper',spin:[0,3,0]}]};
  const editor={selectedId:'box',step:0,speed:.5,playing:true,projection:'orthographic'};
  const shelf=saveUniversalProject(emptyUniversalShelf(),scene,'Motor',1,'project-1',{editor});
  const restored=parseUniversalShelf(encodeUniversalShelf({...shelf,draft:scene,draftEditor:editor}));
  assert.deepEqual(restored.projects[0].editor,editor);assert.deepEqual(restored.draftEditor,editor);
  assert.equal(restored.projects[0].scene.nodes[0].finish,'copper');
  for(const invalid of [{...editor,selectedId:'missing'},{...editor,speed:NaN},{...editor,step:1},
      {...editor,playing:'true'},{...editor,foo:'x'}]) {
    assert.throws(()=>saveUniversalProject(shelf,scene,'Motor',2,'project-1',{editor:invalid}));
    assert.throws(()=>parseUniversalShelf(JSON.stringify({...restored,draftEditor:invalid})));
  }
  assert.throws(()=>encodeUniversalShelf({...restored,draft:null}));
});
test('explicit rename/duplicate retain camera, editor, material and preview; duplicate cannot overwrite or alias the original scene',async()=>{
  const {renameUniversalProject,duplicateUniversalProject}=await import('../src/universalShelf.ts');
  const bookmark={version:1,projection:'perspective',view:[0,0,0,1,1,.6,.2]};
  const editor={selectedId:'box',step:0,speed:1,playing:false,projection:'perspective'};
  const a=saveUniversalProject(emptyUniversalShelf(),raw,'Motor',1,'project-1',{thumbnail:'/9j/AAAA',bookmarks:[bookmark],editor});
  const b=renameUniversalProject(a,'project-1','Engine',2),c=duplicateUniversalProject(b,'project-1','project-2','Engine copy',3);
  assert.deepEqual(c.projects[0].bookmarks,[bookmark]);assert.deepEqual(c.projects[0].editor,editor);
  assert.equal(c.projects[0].thumbnail,'/9j/AAAA');assert.equal(c.projects[1].updated,2);assert.equal(a.projects[0].name,'Motor');
  c.projects[0].scene.nodes[0].position[0]=10;assert.equal(c.projects[1].scene.nodes[0].position[0],0);
  assert.throws(()=>duplicateUniversalProject(b,'project-1','project-1','No',3));assert.throws(()=>renameUniversalProject(b,'project-missing','No',3));
});
test('validated library recovery is read-only and fail-closed even if valid-looking JSON has broken references',async()=>{
  const {readUniversalLibrary}=await import('../src/universalShelf.ts');
  const good=encodeUniversalShelf(saveUniversalProject(emptyUniversalShelf(),raw,'My scene',42,'project-first'));
  const bad=good.replace('"nodes":[','"nodes":"bad","discarded":[');let reads=0;
  const store={load:async()=>bad,loadRecovery:async()=>{reads++;return good;}};
  const r=await readUniversalLibrary(store);assert.equal(r.recovered,true);assert.equal(r.shelf.projects[0].name,'My scene');assert.equal(reads,1);
  const valid=await readUniversalLibrary({...store,load:async()=>good});assert.equal(valid.recovered,false);assert.equal(reads,1);
  await assert.rejects(()=>readUniversalLibrary({...store,loadRecovery:async()=>null}));
  await assert.rejects(()=>readUniversalLibrary({...store,loadRecovery:async()=>bad}));
  assert.deepEqual((await readUniversalLibrary({load:async()=>null,loadRecovery:async()=>null})).shelf.projects,[]);
});
