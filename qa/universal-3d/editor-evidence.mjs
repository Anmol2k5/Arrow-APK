// Uses actual editor -> native scene decoder -> software renderer -> GLB writer/reader.
// Locked host test JAR only, never installed on the Android device.
import assert from 'node:assert/strict';
import {spawnSync} from 'node:child_process';
import {createHash} from 'node:crypto';
import {mkdirSync,mkdtempSync,readFileSync,rmSync,writeFileSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join,resolve} from 'node:path';
import {fileURLToPath} from 'node:url';
import {applySceneCommand,createSceneHistory} from '../../mobile/src/universalEdits.ts';
const root=fileURLToPath(new URL('../../',import.meta.url)),[jarPath,outPath]=process.argv.slice(2);
if(!jarPath||!outPath)throw Error('usage: node qa/universal-3d/editor-evidence.mjs <locked-json.jar> <evidence-directory>');
const jar=resolve(jarPath),out=resolve(outPath);
assert.equal(createHash('sha256').update(readFileSync(jar)).digest('hex'),'dfb7bae2f404cfe0b72b4d23944698cb716b7665171812a0a4d0f5926c0fac79');
const work=mkdtempSync(join(tmpdir(),'arrow-edit-')),p=(id,shape,color,position,scale,extra={})=>({id,name:id,shape,color,position,scale,rotation:[0,0,0],visible:true,opacity:1,...extra});
try{
 mkdirSync(out,{recursive:true}); const src=join(root,'mobile/modules/arrow-drawing-board/android/src'),pkg='java/dev/arrow/apk/drawing';
 let h=createSceneHistory({version:1,id:'sectionedWorkshop',title:'Component inspection',nodes:[
   p('housing','cylinder','#E75536',[0,0,0],[3.3,2,3.3]),p('core','sphere','#35CB96',[.65,0,.65],[.8,.8,.8],{parentId:'housing'}),
   p('marker','box','#448EFF',[2.5,-.5,0],[.7,.7,.7])]});
 const record=name=>writeFileSync(join(work,name+'.json'),JSON.stringify(h.scene));const edit=cmd=>{const r=applySceneCommand(h,cmd);assert.equal(r.kind,'edited',r.message);h=r.history;};
 record('original');edit('cross section housing');record('section');edit('isolate core');record('isolate');edit('exit isolation');edit('restore solid housing');record('restored');
 edit('group housing and marker as Assembly');edit('rotate Assembly 45 degrees around the y axis');record('rotated');edit('undo');record('grouped');
 const files=['UniversalGeometry','UniversalGlb','UniversalAssetGuard','UniversalOrbit','UniversalMotion','UniversalMatrices','UniversalPrepared','UniversalSoftware'].map(n=>join(src,'main',pkg,n+'.java'));
 const run=(cmd,args)=>{const r=spawnSync(cmd,args,{stdio:'inherit'});if(r.error)throw r.error;if(r.status!==0)throw Error(cmd+' failed ('+r.status+')');};
 run('java',['-m','jdk.compiler/com.sun.tools.javac.Main','-source','17','-target','17','-cp',jar,'-d',work,...files,join(src,'test',pkg,'UniversalPixelsSelfTest.java'),join(root,'qa/universal-3d/EditorPixelReceipt.java')]);
 run('java',['-Djava.awt.headless=true','-ea','-cp',work+':'+jar,'dev.arrow.apk.drawing.EditorPixelReceipt',work,out]);
}finally{rmSync(work,{recursive:true,force:true});}
