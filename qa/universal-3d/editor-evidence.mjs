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
import {solidMeasure} from '../../mobile/src/universalSolidLesson.ts';
import {answerTeachingQuestion} from '../../mobile/src/universalTeachingQuestions.ts';
import {getUniversalLesson,tuneUniversalLesson} from '../../mobile/src/universalLessons.ts';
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
 edit('make marker wider by 60%');record('dimension');edit('undo');record('dimensionUndo');
 let air=createSceneHistory(getUniversalLesson('airplane'),96);
 const airRecord=(name,history)=>writeFileSync(join(work,'aircraft-'+name+'.json'),JSON.stringify(history.scene));
 airRecord('original',air);const blue=applySceneCommand(air,'paint whole model blue');assert.equal(blue.kind,'edited');airRecord('blue',blue.history);
 const restored=applySceneCommand(blue.history,'undo');assert.equal(restored.kind,'edited');airRecord('undo',restored.history);
 const recordDetail=tag=>writeFileSync(join(work,'detail-'+tag+'.json'),JSON.stringify(air.scene));recordDetail('before');
 const refined=applySceneCommand(air,'make it more realistic');assert.equal(refined.kind,'edited');air=refined.history;
 recordDetail('refined');air=applySceneCommand(air,'undo').history;recordDetail('undo');
 const lesson=getUniversalLesson('power',{primaryTurns:12,secondaryTurns:4,inputVoltage:24}),before=JSON.stringify(lesson);
 writeFileSync(join(work,'lesson-before.json'),before);const q=answerTeachingQuestion(lesson,'what if I double secondary turns?',0);
 assert.match(q.caption,/16 V AC, compared with 8 V AC/);writeFileSync(join(work,'lesson-hypothetical.json'),JSON.stringify(lesson));
 const actual=tuneUniversalLesson(lesson,'set secondary turns to 8');assert.equal(actual.kind,'edited');writeFileSync(join(work,'lesson-applied.json'),JSON.stringify(actual.scene));
 assert.match(answerTeachingQuestion(actual.scene,'what is the output voltage?',0).caption,/= 16 V AC/);
 const shapeChecks=['box','cutBox','cylinder','cutCylinder','cone','sphere','cutSphere','pyramid','gable','extrusion','lathe'].map((shape,index)=>{
   const profile=shape==='extrusion'?[[-.46,-.38],[.43,-.45],[.31,.43],[-.23,.48]]:shape==='lathe'?[[.1,-.5],[.46,-.16],[.19,.48]]:undefined;
   const n=p('measure'+index,shape,'#6689AB',[0,0,0],[2.24,1.37,1.82],profile?{profile}:{});
   const volume=solidMeasure(n)?.volume;assert(Number.isFinite(volume));return {shape,profile,scale:n.scale,volume};
 });
 writeFileSync(join(work,'solid-measures.json'),JSON.stringify(shapeChecks));
 const files=['UniversalGeometry','UniversalGlb','UniversalAssetGuard','UniversalOrbit','UniversalMotion','UniversalMatrices','UniversalPrepared','UniversalSoftware','UniversalCaptureSize','SceneShelfFile'].map(n=>join(src,'main',pkg,n+'.java'));
 const run=(cmd,args)=>{const r=spawnSync(cmd,args,{stdio:'inherit'});if(r.error)throw r.error;if(r.status!==0)throw Error(cmd+' failed ('+r.status+')');};
 run('java',['-m','jdk.compiler/com.sun.tools.javac.Main','-source','17','-target','17','-cp',jar,'-d',work,...files,join(src,'test',pkg,'UniversalPixelsSelfTest.java'),join(root,'qa/universal-3d/EditorPixelReceipt.java'),join(root,'qa/universal-3d/AircraftColorReceipt.java'),join(root,'qa/universal-3d/SolidVolumeReceipt.java'),join(root,'qa/universal-3d/RefinementPixelReceipt.java'),join(root,'qa/universal-3d/TeachingPixelReceipt.java'),join(root,'qa/universal-3d/CaptureBoundsReceipt.java')]);
 run('java',['-Djava.awt.headless=true','-ea','-cp',work+':'+jar,'dev.arrow.apk.drawing.EditorPixelReceipt',work,out]);
 run('java',['-Djava.awt.headless=true','-ea','-cp',work+':'+jar,'dev.arrow.apk.drawing.RefinementPixelReceipt',work,out]);
 run('java',['-Djava.awt.headless=true','-ea','-cp',work+':'+jar,'dev.arrow.apk.drawing.AircraftColorReceipt',work,out]);
 run('java',['-Djava.awt.headless=true','-ea','-cp',work+':'+jar,'dev.arrow.apk.drawing.TeachingPixelReceipt',work,out]);
 run('java',['-ea','-cp',work+':'+jar,'dev.arrow.apk.drawing.SolidVolumeReceipt',work,out]);
 run('java',['-ea','-cp',work+':'+jar,'dev.arrow.apk.drawing.CaptureBoundsReceipt',out]);
}finally{rmSync(work,{recursive:true,force:true});}
