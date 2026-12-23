import type {DrawingElement} from './drawingScene.ts';
import {parseTeachingLesson,type LessonLocale,type TeachingLesson} from './teachingLesson.ts';

// Upward positive, constant gravitational acceleration. The velocity-time
// triangles and height parabola use the same time scale.
export function motionLesson(locale:LessonLocale){
  const hi=locale==='hi-IN';
  const title=hi?'वेग से ऊँचाई तक':'From velocity to height';
  const steps:TeachingLesson['steps']=[];
  const marks:DrawingElement[]=[];
  const axis={color:'ink',startMs:0,durationMs:520} as const;
  const x=(t:number)=>.12+.19*t;
  function axes(zero:number,name:string){
    marks.length=0;
    marks.push({...axis,id:'time',kind:'arrow',x1:.08,y1:zero,x2:.94,y2:zero},
      {...axis,id:'vertical',kind:'arrow',x1:x(0),y1:.92,x2:x(0),y2:.08},
      {...axis,id:'units',kind:'label',x:.15,y:.025,w:.65,text:name},
      {...axis,id:'seconds',kind:'label',x:.75,y:zero+.025,w:.23,text:'4 s'});
  }
  function add(caption:string){
    steps.push({caption,scene:{title,version:1,elements:[...marks]}});
  }
  axes(.5,'v (m/s) = 20 − 10t');
  marks.push({...axis,id:'rise',kind:'line',color:'blue',startMs:650,durationMs:1600,x1:x(0),y1:.14,x2:x(2),y2:.5},
    {...axis,id:'fall',kind:'line',color:'rose',startMs:2250,durationMs:1600,x1:x(2),y1:.5,x2:x(4),y2:.86});
  add(hi?'गेंद को बीस मीटर प्रति सेकंड से ऊपर फेंकें। हवा का प्रतिरोध छोड़ें और गुरुत्वीय त्वरण दस मीटर प्रति सेकंड वर्ग नीचे मानें। वेग की ढलान ऋण दस है। दो सेकंड पर वेग शून्य है, त्वरण नहीं।':
    'Throw a ball straight up at 20 metres per second. Ignore drag and approximate gravity as 10 metres per second squared downward. Velocity has slope minus ten. At two seconds velocity is zero, but acceleration is still downward.');
  marks.push({...axis,id:'positive',kind:'label',x:.16,y:.36,w:.22,color:'blue',text:'+20 m',startMs:850},
    {...axis,id:'negative',kind:'label',x:.69,y:.65,w:.19,color:'rose',text:'−20 m',startMs:2500});
  add(hi?'वेग का समय के साथ समाकलन विस्थापन है। पहले त्रिभुज का क्षेत्रफल आधा गुणा दो गुणा बीस यानी बीस मीटर है। दूसरा क्षेत्रफल ऋण बीस मीटर है। कुल विस्थापन शून्य है, पर दूरी चालीस मीटर है।':
    'Integrate velocity over time to get displacement. The first triangle has area one half times two seconds times twenty metres per second, or twenty metres. The second contributes minus twenty. Net displacement is zero, while distance travelled is forty metres.');
  axes(.83,'h (m) = 20t − 5t²');
  marks.push({...axis,id:'height',kind:'stroke',color:'teal',startMs:600,durationMs:3200,
    points:Array.from({length:41},(_,i):[number,number]=>{
      const t=i/10;
      return [x(t),.83-.03*(20*t-5*t*t)];
    })},
    {...axis,id:'tangent',kind:'line',color:'violet',x1:.36,y1:.23,x2:.64,y2:.23,startMs:3900},
    {...axis,id:'peak',kind:'label',x:.38,y:.28,w:.35,text:'2 s, 20 m',startMs:4500});
  add(hi?'शुरुआती ऊँचाई शून्य लें। समाकलन से ऊँचाई बीस टी घटा पाँच टी वर्ग है। इसका अवकलज वेग है। दो सेकंड पर स्पर्शरेखा क्षैतिज है और दूसरा अवकलज ऋणात्मक है, इसलिए यहाँ अधिकतम ऊँचाई बीस मीटर है।':
    'Starting at height zero gives height equal to twenty t minus five t squared. Differentiate to recover velocity. At two seconds the tangent is horizontal and the second derivative is negative, so this is a maximum of twenty metres.');
  steps[2].quiz={question:hi?'तीन सेकंड पर वेग कितना है?':'What is the velocity after three seconds?',
    choices:['+10 m/s','−10 m/s','0 m/s'],answerIndex:1,
    explanation:hi?'बीस में से तीस घटाएँ। ऋण चिह्न नीचे की दिशा दिखाता है।':'Twenty minus thirty gives negative ten. The negative sign means downward.'};
  return parseTeachingLesson({version:1,title,steps});
}
