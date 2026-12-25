import test from 'node:test';import assert from 'node:assert/strict';
import {projectOpenIntent as parse,findSavedProject as find} from '../src/universalProjectIntent.ts';
import {getUniversalLesson} from '../src/universalLessons.ts';
import {emptyUniversalShelf,saveUniversalProject} from '../src/universalShelf.ts';
test('saved project commands are exact bounded local references rather than generated scene prompts',()=>{
 assert.deepEqual(parse('Open my previous 3D project and highlight its right engine.'),{which:'recent',part:'right engine'});
 assert.deepEqual(parse('load project named Paper clock'),{which:'named',name:'paper clock'});
 assert.deepEqual(parse('mera pichla 3d project kholo aur uska right engine dikhao'),{which:'recent',part:'right engine'});
 assert.deepEqual(parse('मेरा पिछला 3डी मॉडल खोलो'),{which:'recent'});
 for(const bad of ['open previous video','open model named otp 991239','open project named private key','open project named mail@example.org','open project named X and send it','open project named x and highlight its pin','open project named x and delete it','open my previous model and highlight its left engine and share it'])assert.equal(parse(bad),null,bad);
});
test('previous excludes currently open project and recovery draft; ties, duplicate titles and hidden/ambiguous targets do not guess',()=>{
 let shelf=emptyUniversalShelf();shelf.draft=getUniversalLesson('motor');
 assert.equal(find(shelf,{which:'recent'}).status,'missing');
 shelf=saveUniversalProject(shelf,getUniversalLesson('airplane'),'Hangar',5,'project-a');shelf=saveUniversalProject(shelf,getUniversalLesson('solar'),'Orbits',10,'project-b');
 assert.equal(find(shelf,{which:'recent'},'project-b').project.id,'project-a');
 assert.equal(find(shelf,parse('open my previous model and highlight its engine'),'project-b').unresolved,'engine');
 assert.equal(find(shelf,parse('open my previous model and highlight its right engine'),'project-b').partId,'rightEngine');
 const custom=structuredClone(shelf.projects.find(p=>p.id==='project-a').scene);custom.nodes.find(n=>n.id==='rightEngine').visible=false;
 shelf=saveUniversalProject(shelf,custom,'Hangar',10,'project-c');assert.equal(find(shelf,{which:'recent'}).status,'ambiguous');
 assert.equal(find(shelf,{which:'named',name:'hangar'}).status,'ambiguous');assert.equal(find({...shelf,projects:shelf.projects.slice(0,1)},{which:'named',name:'hangar',part:'right engine'}).unresolved,'right engine');
});
