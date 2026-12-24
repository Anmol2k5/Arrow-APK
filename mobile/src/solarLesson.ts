// Authored offline schematic. The screen shows order, not distances, positions or relative sizes.
import type {DrawingColor,DrawingElement} from './drawingScene.ts';
import {parseTeachingLesson,type LessonLocale,type TeachingLesson} from './teachingLesson.ts';

const bodies=[
  ['Sun','सूर्य','amber'],['Mercury','बुध','ink'],['Venus','शुक्र','amber'],['Earth','पृथ्वी','blue'],
  ['Mars','मंगल','rose'],['Jupiter','बृहस्पति','amber'],['Saturn','शनि','violet'],['Uranus','अरुण','teal'],['Neptune','वरुण','blue'],
] as const;
export function solarLesson(raw:string,locale:LessonLocale='en-IN'){
  if(typeof raw!=='string'||!/^[1-8]$/.test(raw)||!['en-IN','hi-IN'].includes(locale))throw Error('Choose 1 to 8 planets.');
  const count=Number(raw),hi=locale==='hi-IN',title=hi?'हमारा सौरमंडल':'Our solar system';
  const marks:DrawingElement[]=[],steps:TeachingLesson['steps']=[];
  const scene=(name:string)=>({version:1 as const,title:name,elements:[...marks]});
  const group=(start:number,end:number)=>{
    for(let i=start;i<=end;i++){
      const [en,hindi,color]=bodies[i],id='body'+i;
      // Sun at left; inner planets follow top row, outer planets follow bottom row.
      const col=i===0?0:(i-1)%4+1, x=.06+col*.187,y=i===0?.48:i<=4?.28:.68;
      const w=i===0?.112:i<=4?.042:.065,h=w*16/9,time=i*500;
      const stamp={color:color as DrawingColor,startMs:time,durationMs:430};
      marks.push({...stamp,id,kind:'ellipse',x:x+.044-w/2,y:y-h/2,w,h},
        {id:id+'Name',kind:'label',color:'ink',startMs:time+210,durationMs:250,x:x-.018,y:y+h/2+.018,w:i===0?.14:.17,text:hi?hindi:en,size:16});
    }
  };
  group(0,0);
  steps.push({scene:scene(hi?'हमारा तारा':'Our star'),caption:hi?'सूर्य एक तारा है। इसका गुरुत्वाकर्षण ग्रहों को उनकी कक्षाओं में बनाए रखता है। इस चित्र में आकार और दूरियाँ पैमाने पर नहीं हैं।':'The Sun is a star. Its gravity keeps the planets in orbit. This diagram shows their order, not their sizes or distances to scale.'});
  group(1,Math.min(count,4));
  const names=(a:number,b:number)=>bodies.slice(a,b+1).map(row=>row[hi?1:0]).join(', ');
  steps.push({scene:scene(hi?'भीतरी ग्रह':'The inner planets'),caption:hi?'ऊपर की पंक्ति को बाएँ से दाएँ पढ़ें: '+names(1,Math.min(count,4))+'। ये चट्टानी ग्रह हैं। बुध सूर्य के सबसे निकट है।':'Read the top row from left to right: '+names(1,Math.min(count,4))+'. These are rocky planets. Mercury orbits closest to the Sun.'});
  if(count>4){
    group(5,count);
    steps.push({scene:scene(hi?'बाहरी ग्रह':'The outer planets'),caption:hi?'नीचे की पंक्ति में क्रम आगे बढ़ता है: '+names(5,count)+'। बृहस्पति और शनि गैसीय दानव हैं; अरुण और वरुण हिम दानव हैं।':'Continue along the bottom row: '+names(5,count)+'. Jupiter and Saturn are gas giants; Uranus and Neptune are ice giants.'});
  }
  steps[steps.length-1].quiz=hi?{question:'सूर्य के सबसे निकट कौन सा ग्रह है?',choices:['बुध','पृथ्वी','मंगल'],answerIndex:0,explanation:'बुध की कक्षा सभी ग्रहों में सूर्य के सबसे पास है।'}:{question:'Which planet orbits closest to the Sun?',choices:['Mercury','Earth','Mars'],answerIndex:0,explanation:'Mercury has the smallest orbit of the eight planets.'};
  const lesson=parseTeachingLesson({version:1,title,steps});
  return {lesson,scene:lesson.steps.at(-1)!.scene};
}
