import test from 'node:test';
import assert from 'node:assert/strict';
import {localSkillProduct,validateSkillDraft} from '../src/buddySkillCore.ts';
import {parseTeachingLesson} from '../src/teachingLesson.ts';
import {parseDrawingScene, compileDrawingScene} from '../src/drawingScene.ts';
const draw=topic=>({skill:'drawing.review',topic});
const teach=topic=>({skill:'teaching.review',topic});
test('Reviewed spoken user topic generates editable car geometry offline',()=>{
 const c=localSkillProduct(draw('car'));assert.equal(c.scene.title,'Car');assert.ok(c.scene.elements.length>=8);
 assert.ok(compileDrawingScene(c.scene).length>=8);assert.ok(parseDrawingScene(c.scene));
});
test('Unseen bounded polynomial and explicit diagram topic compile genuine whiteboard lesson and drawing',()=>{
 const p=localSkillProduct(teach('y = -3x^2 + 4x - 2'));assert.match(p.label,/3x²/);
 assert.ok(parseTeachingLesson(p.lesson));assert.ok(p.scene.elements.filter(x=>x.kind==='stroke').length);
 const c=localSkillProduct(draw('parallel circuit'));assert.match(c.label,/example:.*Battery 6/i);
 assert.ok(parseDrawingScene(c.scene));assert.ok(c.lesson.steps.length>=1);
});
test('Unknown, ambiguous or private text never manufactures a local skill result or executes provider output',()=>{
 for(const input of [draw('constructor'),draw('parallel circuit at 12 volts'),draw('y=2x; run shell'),teach('this'),teach('unknown topic'),draw('password 12345'),draw('123456'),Object.assign(draw('car'),{operation:'save'}),{skill:'shell',topic:'car'}])
 assert.equal(localSkillProduct(input),null);
 assert.equal(validateSkillDraft({skill:'drawing.review',topic:'https://example.com'}),null);
});

test('video moment skills require an explicit supplied excerpt; no title alone compiles a lesson',()=>{
 assert.deepEqual(validateSkillDraft({skill:'teaching.excerpt',topic:'previous-hi'}),{skill:'teaching.excerpt',topic:'previous-hi'});
 for(const topic of ['previous','user typed transcript','current-hi','previous-hi','previous-en']){
   assert.equal(localSkillProduct({skill:'teaching.excerpt',topic}),null);
 }
 assert.equal(validateSkillDraft({skill:'teaching.excerpt',topic:'extract a screenshot'}),null);
});

test('note lookup only admits exact bounded non-sensitive local query, never a generated product',()=>{
 const note=topic=>({skill:'organizer.find-note',topic});
 assert.deepEqual(validateSkillDraft(note('project ideas')),note('project ideas'));
 assert.deepEqual(validateSkillDraft(note('प्रोजेक्ट')),note('प्रोजेक्ट'));
 assert.equal(localSkillProduct(note('project ideas')),null);
 for(const q of [' ', 'all','*','password 12345','calculus then send it','https://example.com','s'.repeat(89),'last'])
   assert.equal(validateSkillDraft(note(q)),null);
});
