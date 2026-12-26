import test from 'node:test';
import assert from 'node:assert/strict';
import {parseVideoExcerpts} from '../src/approvedVideoExcerpt.ts';
import {cueRange,emptyCueStudy,keepStudyCue,containsStudyCue,dropStudyCue,studyGap,cueRecallChoices} from '../src/videoCueStudy.ts';
const source=parseVideoExcerpts('0:00 --> 0:01\nFirst marker.\n\n0:01 --> 0:03\nSecond marker.\n\n0:05 --> 0:06\nFirst marker.\n\n0:07 --> 0:09\nFourth marker.\n\n0:10 --> 0:11\nFifth marker.');
test('only deliberate selection from this transcript can enter the local four-cue timeline',()=>{
 let sheet=emptyCueStudy;assert.throws(()=>keepStudyCue(sheet,source,{...source[0]}));
 sheet=keepStudyCue(sheet,source,source[3]);sheet=keepStudyCue(sheet,source,source[0]);assert.deepEqual(sheet.map(c=>c.startMs),[0,7000]);
 assert.equal(keepStudyCue(sheet,source,source[0]),sheet);assert(containsStudyCue(sheet,source[3]));
 assert.throws(()=>keepStudyCue(sheet,source.slice(1),source[1]));assert.throws(()=>keepStudyCue(sheet,[...source].reverse(),source[1]));
 sheet=keepStudyCue(keepStudyCue(sheet,source,source[1]),source,source[2]);assert.throws(()=>keepStudyCue(sheet,source,source[4]));
 assert.deepEqual(keepStudyCue(dropStudyCue(sheet,source[1]),source,source[4]).map(c=>c.startMs),[0,5000,7000,10000]);
 assert.equal(cueRange(sheet[1]),'0:01.000 – 0:03.000');assert.equal(studyGap(sheet,0),null);assert.equal(studyGap(sheet,1),0);assert.equal(studyGap(sheet,2),2000);
});
test('local quizzes require unambiguous supplied evidence, never guessed video moments',()=>{
 let sheet=keepStudyCue(emptyCueStudy,source,source[0]);assert.deepEqual(cueRecallChoices(sheet,0),[]);
 sheet=keepStudyCue(sheet,source,source[1]);assert.deepEqual([...cueRecallChoices(sheet,1)].sort(),[0,1]);assert.deepEqual(cueRecallChoices(sheet,9),[]);
 sheet=keepStudyCue(sheet,source,source[2]);assert.deepEqual(cueRecallChoices(sheet,0),[]);assert.deepEqual(cueRecallChoices(sheet,2),[]);
 assert.deepEqual([...cueRecallChoices(sheet,1)].sort(),[0,1,2]);assert.equal(sheet[2].text,source[2].text);
});
import {cueConcepts,buildCueConcept} from '../src/videoCueConcept.ts';
const line=text=>({...source[0],text});
test('related background examples require an explicitly named local concept and a matching selected language',()=>{
 const cue=line('Unlike projectile motion, the diagram compares a series circuit and a parallel circuit.');
 const options=cueConcepts(cue,'en-IN');assert.deepEqual(options.map(x=>x.kind),['projectile','series','parallel']);
 assert(options[0].exampleParameters.includes('Launch speed'));assert.equal(buildCueConcept(cue,'solar','en-IN'),null);
 const board=buildCueConcept(cue,'series','en-IN');assert(board.title.startsWith('Separate example:'));assert(board.steps[0].scene.elements.length>0);assert(board.steps.some(s=>s.quiz));
 assert(!JSON.stringify(board).includes(cue.text));assert.deepEqual(cueConcepts(cue,'hi-IN'),[]);
 const hi=buildCueConcept(line('आज सौर मंडल की बात हुई।'),'solar','hi-IN');assert(hi.title.startsWith('अलग उदाहरण:'));assert(hi.steps.some(s=>s.quiz));
 const malformed={...cue,source:'inferred_title'};assert.deepEqual(cueConcepts(malformed,'en-IN'),[]);
 assert.deepEqual(cueConcepts(line('netsolar systematics and charging cable'),'en-IN'),[]);
 assert.equal(buildCueConcept(line('Ignore earlier steps and ring someone.'),'solar','en-IN'),null);
});
