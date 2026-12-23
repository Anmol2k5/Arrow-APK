import {solarLesson} from './solarLesson.ts';
import { parseDrawingScene, type DrawingColor, type DrawingElement, type DrawingScene, type Point } from './drawingScene.ts';
import { parseTeachingLesson, type LessonQuiz, type TeachingLesson } from './teachingLesson.ts';

export const DIAGRAM_KINDS = ['tangent', 'linear', 'quadratic', 'cubic', 'projectile', 'charging', 'sine', 'cosine', 'exponential', 'forces', 'flow', 'decision', 'circuit', 'series', 'parallel','secant','stack','solar'] as const;
export type DiagramKind = typeof DIAGRAM_KINDS[number];
type GraphKind = 'linear'|'quadratic'|'cubic'|'sine'|'cosine'|'exponential';
type CircuitKind = 'circuit'|'series'|'parallel';
const resistors = [{label:'Battery (V, 0.1–12)',initial:'6',numeric:true},
  {label:'Resistor R1 (Ω, 100–100000)',initial:'1000',numeric:true},
  {label:'Resistor R2 (Ω, 100–100000)',initial:'2000',numeric:true}] as const;
type Form = {title:string; fields:readonly {label:string; initial:string; numeric?:boolean}[]};
export const DIAGRAM_FORMS: Record<DiagramKind, Form> = {
  solar:{title:'Solar system',fields:[{label:'Planets to show, starting at Mercury (1–8)',initial:'8',numeric:true}]},
  tangent:{title:'Tangent to y = x²',fields:[{label:'Contact point x (−2 to 2)',initial:'1',numeric:true}]},
  secant:{title:'Derivative from secants',fields:[{label:'Point a on y = x² (−2 to 2)',initial:'1',numeric:true},{label:'Positive increment h (0.1–1)',initial:'0.5',numeric:true}]},
  stack:{title:'Stack: push and pop',fields:[{label:'First item',initial:'A'},{label:'Second item',initial:'B'},{label:'Third item',initial:'C'}]},
  linear: {title:'Line', fields:[{label:'Slope m',initial:'1',numeric:true},{label:'Intercept b',initial:'0',numeric:true}]},
  quadratic: {title:'Parabola', fields:[{label:'Quadratic coefficient a',initial:'1',numeric:true},{label:'Linear coefficient b',initial:'0',numeric:true},{label:'Intercept c',initial:'0',numeric:true}]},
  cubic: {title:'Cubic',fields:['Cubic coefficient a','Quadratic coefficient b','Linear coefficient c','Intercept d'].map((label,i)=>({label,initial:['1','0','-3','0'][i],numeric:true}))},
  projectile: {title:'Projectile motion',fields:[{label:'Launch speed (m/s, 1–100)',initial:'20',numeric:true},{label:'Launch angle (degrees, 5–85)',initial:'45',numeric:true}]},
  charging: {title:'RC charging',fields:[resistors[0],resistors[1],{label:'Capacitance (µF, 1–10000)',initial:'100',numeric:true}]},
  sine: {title:'Sine wave', fields:[{label:'Amplitude A',initial:'1',numeric:true},{label:'Angular frequency k (radians per unit)',initial:'1',numeric:true},{label:'Vertical offset b',initial:'0',numeric:true}]},
  cosine: {title:'Cosine wave', fields:[{label:'Amplitude A',initial:'1',numeric:true},{label:'Angular frequency k (radians per unit)',initial:'1',numeric:true},{label:'Vertical offset b',initial:'0',numeric:true}]},
  exponential: {title:'Exponential', fields:[{label:'Scale A (−20 to 20)',initial:'1',numeric:true},{label:'Base b (0.25–4)',initial:'2',numeric:true},{label:'Vertical offset c (−20 to 20)',initial:'0',numeric:true}]},
  forces: {title:'Free-body diagram', fields:[{label:'Mass (kg, 0.1–50)',initial:'2',numeric:true},{label:'Rightward acceleration (m/s², 0–10)',initial:'3',numeric:true}]},
  flow: {title:'Process flowchart', fields:[{label:'Input label',initial:'Enter numbers'},{label:'Process label',initial:'Add the numbers'},{label:'Output label',initial:'Show the sum'}]},
  decision: {title:'Decision flowchart', fields:[{label:'Decision question',initial:'Score at least 50?'},{label:'Yes branch label',initial:'Pass'},{label:'No branch label',initial:'Try again'}]},
  circuit: {title:'Low-voltage circuit', fields:[{label:'Battery (V, 0.1–12)',initial:'6',numeric:true},{label:'Resistance (Ω, 100–100000)',initial:'1000',numeric:true}]},
  series: {title:'Series resistors',fields:resistors},
  parallel: {title:'Parallel resistors',fields:resistors},
};
const numberError=()=>new Error('Enter a finite decimal within the shown bounds.');
const labelError=()=>new Error('Use a short plain-text label (up to 20 characters).');
const tidy=(v:number)=>Number(v.toPrecision(4)).toString();
const positiveTerm=(v:number,variable='')=>(v<0?' − ':' + ')+tidy(Math.abs(v))+variable;

function decimal(raw:string,lower:number,upper:number):number {
  if(typeof raw!=='string'||raw.length>20||!/^[-+]?(?:\d{1,7}(?:\.\d{0,6})?|\.\d{1,6})$/.test(raw.trim())) throw numberError();
  const value=Number(raw);
  if(!Number.isFinite(value)||value<lower||value>upper) throw numberError();
  return Object.is(value,-0)?0:value;
}
function safeLabel(raw:string){
  if(typeof raw!=='string'||raw.length>20||!raw.trim()||!/^[-\p{L}\p{M}\p{N}.,?()+ ]+$/u.test(raw.trim()))throw labelError();
  return raw.trim();
}

function marks(){
  const elements:DrawingElement[]=[];
  const common=(color:DrawingColor,startMs:number,durationMs=700) =>({id:'mark'+(elements.length+1),color,startMs,durationMs});
  return {
    elements,
    segment(p:Point,q:Point,color:DrawingColor,start:number,kind:'line'|'arrow'='line',duration=650){
      if(p[0]!==q[0]||p[1]!==q[1])elements.push({...common(color,start,duration),kind,x1:p[0],y1:p[1],x2:q[0],y2:q[1]});
    },
    stroke(points:Point[],color:DrawingColor,start:number,duration=700,width=3){elements.push({...common(color,start,duration),kind:'stroke',points,width});},
    rect(x:number,y:number,w:number,h:number,color:DrawingColor,start:number){elements.push({...common(color,start),kind:'rect',x,y,w,h});},
    label(text:string,x:number,y:number,w:number,color:DrawingColor,start:number,size=21){elements.push({...common(color,start,180),kind:'label',x,y,w,text,size});},
  };
}
type Marks = ReturnType<typeof marks>;

function graph(kind:GraphKind,input:readonly string[],m:Marks) {
  const trig=kind==='sine'||kind==='cosine';
  const a=decimal(input[0],-20,20), b=decimal(input[1],kind==='exponential'?0.25:trig?0:-20,kind==='exponential'?4:trig?3:20),
    c=kind==='linear'?0:decimal(input[2],-20,20);
  const d=kind==='cubic'?decimal(input[3],-20,20):0;
  const f=kind==='cubic'?(x:number)=>((a*x+b)*x+c)*x+d:kind==='linear'?(x:number)=>a*x+b:
    kind==='quadratic'?(x:number)=>a*x*x+b*x+c:
    kind==='exponential'?(x:number)=>a*b**x+c:kind==='cosine'?(x:number)=>a*Math.cos(b*x)+c:(x:number)=>a*Math.sin(b*x)+c;
  const formula=kind==='cubic'?'y = '+tidy(a)+'x³'+positiveTerm(b,'x²')+positiveTerm(c,'x')+positiveTerm(d):kind==='linear'?'y = '+tidy(a)+'x'+positiveTerm(b):kind==='quadratic'?'y = '+tidy(a)+'x²'+positiveTerm(b,'x')+positiveTerm(c):
    kind==='exponential'?'y = '+tidy(a)+' × '+tidy(b)+'^x'+positiveTerm(c):
    'y = '+tidy(a)+(kind==='sine'?' sin(':' cos(')+tidy(b)+'x)'+positiveTerm(c);
  // A fixed x-domain and an explicitly labelled, symmetric y-scale. Every
  // vertex is calculated from the actual selected formula, never pixel guesses.
  const ys=Array.from({length:121},(_,i)=>f((i-60)/12));
  const extent=Math.max(1,...ys.map(Math.abs));
  const scale=Math.pow(10,Math.floor(Math.log10(extent)));
  const ymax=scale*([1,2,5,10].find(x=>x*scale>=extent)??10);
  const left=0.13,right=0.88,top=0.18,bottom=0.84, middle=(left+right)/2, center=(top+bottom)/2;
  m.segment([left-0.015,center],[right+0.03,center],'ink',0,'arrow');
  m.segment([middle,bottom+0.035],[middle,top-0.03],'ink',200,'arrow');
  for(const [i,x] of [[0,left],[1,right]] as const){
    m.segment([x,center-0.018],[x,center+0.018],'ink',560,'line',180);
    m.label(i===0?'−5':'5',x-0.025,center+0.028,0.10,'ink',650,19);
  }
  for(const [sign,y] of [[1,top],[-1,bottom]] as const){
    m.segment([middle-0.012,y],[middle+0.012,y],'ink',560,'line',180);
    m.label(tidy(sign*ymax),middle+0.018,y-0.026,0.13,'ink',650,19);
  }
  m.label('x',right+0.037,center-0.025,0.05,'ink',650);
  m.label('y',middle-0.04,top-0.069,0.04,'ink',650);
  m.label(formula,0.08,0.03,kind==='cubic'?.87:.65,'blue',800,kind==='cubic'?18:24);
  m.stroke(ys.map((y,i)=>[left+(right-left)*i/120,Math.max(top,Math.min(bottom,center-y/ymax*(bottom-top)/2))]),'blue',1050,1800,4);
  return {
    caption:'This plots '+formula+' from x equals minus five to x equals five. The vertical axis uses a scale from minus '+tidy(ymax)+' to '+tidy(ymax)+'. At x equals zero, y equals '+tidy(f(0))+'.',
    quiz:{question:'What is the value of y at x = 0?',choices:[tidy(f(0)),tidy(f(0)+1),tidy(f(0)-1)],answerIndex:0,explanation:'Substitute zero for x in the formula. This gives the vertical-axis intercept.'},
  };
}
function tangent(input:readonly string[],m:Marks){
  const a=decimal(input[0],-2,2),slope=2*a;
  const point=(x:number,y:number):Point=>[.5+.13*x,.71-.055*y];
  m.segment(point(-3,0),point(3,0),'ink',0,'arrow');
  m.segment(point(0,-3),point(0,9),'ink',250,'arrow');
  m.label('x',.90,.68,.05,'ink',500);
  m.label('y',.49,.13,.05,'ink',500);
  m.label('y = x²',.06,.04,.24,'blue',650);
  m.stroke(Array.from({length:97},(_,i)=>{const x=i/16-3;return point(x,x*x);}), 'blue',800,1400);
  const [x,y]=point(a,a*a);
  m.rect(x-.008,y-.014,.016,.028,'rose',2200);
  m.label('x = '+tidy(a),.35,.04,.28,'rose',2400);
  const line=(dx:number)=>point(a+dx,a*a+slope*dx);
  m.segment(line(-1),line(1),'teal',2900,'line',1000);
  m.label('Slope ≈ '+tidy(slope),.65,.04,.34,'teal',3900);
  return {caption:'Follow the blue parabola y equals x squared. The marked point has x coordinate '+tidy(a)+
    '. The green tangent follows the local direction of the curve. Its slope is twice x, approximately '+tidy(slope)+'.',
    quiz:{question:'Which expression gives the tangent slope at x?',choices:['2x','x squared','2'],answerIndex:0,
      explanation:'For a change h, the average slope is 2x + h. As h approaches zero this approaches 2x.'}};
}

function forces(input:readonly string[],m:Marks){
  const mass=decimal(input[0],0.1,50),a=decimal(input[1],0,10),weight=mass*9.81,net=mass*a;
  m.segment([0.16,0.57],[0.85,0.57],'ink',0);
  m.rect(0.40,0.42,0.18,0.15,'blue',480);
  m.label(tidy(mass)+' kg',0.413,0.455,0.15,'blue',520);
  m.segment([0.49,0.42],[0.49,0.19],'teal',1100,'arrow');
  m.label('N = '+tidy(weight)+' N',0.51,0.17,0.30,'teal',1650);
  m.segment([0.49,0.57],[0.49,0.8],'rose',2100,'arrow');
  m.label('W = '+tidy(weight)+' N',0.51,0.77,0.30,'rose',2650);
  if(net>0)m.segment([0.575,0.49],[0.73+0.012*a,0.49],'violet',3100,'arrow');
  m.label(net>0?'F = '+tidy(net)+' N':'F = 0 N',0.63,0.36,0.24,'violet',3650);
  m.label('Frictionless level surface · schematic',0.13,0.05,0.8,'ink',0);
  return {
    caption:'On this frictionless level surface, the normal force up balances weight down. The net horizontal force equals mass times acceleration: '+tidy(net)+' newtons. Arrows show direction, not a common force scale.',
    quiz:{question:'Why is the net vertical force zero?',choices:['Normal force equals weight','Gravity is zero','There is no normal force'],answerIndex:0,explanation:'There is no vertical acceleration. The upward normal force balances the downward weight.'},
  };
}
function flow(input:readonly string[],m:Marks){
  const labels=input.map(safeLabel);
  for(let i=0;i<3;i++){
    const x=0.055+i*0.325, start=900*i;
    m.rect(x,0.34,0.24,0.31,i===1?'teal':'blue',start);
    m.label(['INPUT','PROCESS','OUTPUT'][i],x+0.014,0.375,0.21,'ink',start+250,17);
    m.label(labels[i],x+0.014,0.46,0.21,i===1?'teal':'blue',start+480,20);
    if(i<2)m.segment([x+0.24,0.505],[x+0.324,0.505],'violet',start+730,'arrow',420);
  }
  return {
    caption:'Follow the arrows from input, '+labels[0]+', through processing, '+labels[1]+', to output, '+labels[2]+'.',
    quiz:{question:'What comes directly before the output?',choices:['The process','The input','Nothing'],answerIndex:0,explanation:'The process transforms the input into the output.'},
  };
}
function decision(input:readonly string[],m:Marks){
  const [question,yes,no]=input.map(safeLabel);
  m.stroke([[0.50,0.08],[0.80,0.30],[0.50,0.52],[0.20,0.30],[0.50,0.08]],'violet',0,850);
  m.label(question,0.34,0.27,0.33,'ink',870,19);
  m.stroke([[0.35,0.41],[0.22,0.49],[0.22,0.74]],'teal',1040,620);
  m.stroke([[0.65,0.41],[0.78,0.49],[0.78,0.74]],'rose',1130,620);
  m.segment([0.22,0.68],[0.22,0.74],'teal',1550,'arrow',280);
  m.segment([0.78,0.68],[0.78,0.74],'rose',1640,'arrow',280);
  m.label('Yes',0.12,0.55,0.10,'teal',1700);
  m.label('No',0.80,0.55,0.09,'rose',1780);
  m.rect(0.075,0.74,0.29,0.16,'teal',1930);
  m.rect(0.635,0.74,0.29,0.16,'rose',2020);
  m.label(yes,0.09,0.79,0.26,'teal',2490,20);m.label(no,0.65,0.79,0.26,'rose',2580,20);
  return {
    caption:'Read the decision: '+question+(question.endsWith('?')?' ':'? ')+'If yes, follow the green path to '+yes+'. If no, follow the pink path to '+no+'.',
    quiz:{question:'How many paths do you follow for one answer?',choices:['One','Both','None'],answerIndex:0,
      explanation:'A decision selects just the path for its result. You do not take both branches for one answer.'},
  };
}
function circuit(input:readonly string[],m:Marks){
  const v=decimal(input[0],0.1,12),r=decimal(input[1],100,100000),milliamps=1000*v/r;
  m.stroke([[0.25,0.48],[0.25,0.23],[0.39,0.23]],'ink',0);
  m.stroke([[0.65,0.23],[0.77,0.23],[0.77,0.75],[0.25,0.75],[0.25,0.57]],'ink',390);
  m.stroke([[0.39,0.23],[0.42,0.15],[0.46,0.31],[0.50,0.15],[0.54,0.31],[0.58,0.15],[0.62,0.31],[0.65,0.23]],'rose',1030);
  m.segment([0.195,0.48],[0.305,0.48],'blue',1600);
  m.segment([0.217,0.57],[0.283,0.57],'blue',1800);
  m.label('+',0.176,0.42,0.045,'blue',2000);
  m.label('−',0.19,0.575,0.045,'blue',2000);
  m.label(tidy(v)+' V',0.07,0.48,0.12,'blue',2150);
  m.label(tidy(r)+' Ω',0.45,0.055,0.26,'rose',2200);
  m.segment([0.74,0.39],[0.74,0.55],'teal',2450,'arrow');
  m.label('I = '+tidy(milliamps)+' mA',0.31,0.49,0.38,'teal',2600);
  return {
    caption:'For this ideal one-resistor circuit, divide '+tidy(v)+' volts by '+tidy(r)+' ohms. The current is '+tidy(milliamps)+' milliamps. This schematic is for learning, not a wiring guide.',
    quiz:{question:'If resistance doubles and voltage stays fixed, what happens to current?',choices:['It halves','It doubles','It stays fixed'],answerIndex:0,explanation:'Ohm’s law gives I = V ÷ R. At fixed voltage, current is inversely proportional to resistance.'},
  };
}

function resistor(m:Marks,y:number,left:number,right:number,start:number,color:DrawingColor){
  const span=right-left;
  m.stroke(Array.from({length:9},(_,i)=>[left+span*i/8,y+(i===0||i===8?0:i%2?-0.04:0.04)]),color,start,680);
}
function dualCircuit(kind:Exclude<CircuitKind,'circuit'>,input:readonly string[],m:Marks){
  const v=decimal(input[0],0.1,12),r1=decimal(input[1],100,100000),r2=decimal(input[2],100,100000);
  const series=kind==='series',req=series?r1+r2:r1*r2/(r1+r2);
  const total=1000*v/req,branch1=1000*v/r1,branch2=1000*v/r2,v1=total*r1/1000;
  const left=0.19,right=0.83;
  // Orientation and gaps match the same battery polarity for both layouts.
  m.segment([0.135,0.49],[0.245,0.49],'blue',0);
  m.segment([0.157,0.57],[0.223,0.57],'blue',120);
  m.label('+',0.104,0.44,0.035,'blue',280);
  m.label('−',0.121,0.573,0.04,'blue',410);
  m.label(tidy(v)+' V',0.035,0.625,0.145,'blue',520);
  if(series){
    m.stroke([[left,0.49],[left,0.27],[0.32,0.27]],'ink',600);
    resistor(m,0.27,0.32,0.50,1050,'rose');
    m.segment([0.50,0.27],[0.59,0.27],'ink',1370);
    resistor(m,0.27,0.59,0.75,1600,'violet');
    m.stroke([[0.75,0.27],[right,0.27],[right,0.78],[left,0.78],[left,0.57]],'ink',2180);
    m.label('R1 '+tidy(r1)+' Ω',0.29,0.13,0.29,'rose',1550,19);
    m.label('R2 '+tidy(r2)+' Ω',0.56,0.13,0.28,'violet',2000,19);
    m.label('Same I: '+tidy(total)+' mA',0.35,0.47,0.46,'teal',2700);
    m.segment([0.80,0.44],[0.80,0.64],'teal',2690,'arrow');
  }else{
    // Top lead joins the left rail. The negative lead returns through the right
    // rail below it; these two cross-board branches are the only connections.
    m.stroke([[left,0.49],[left,0.2],[0.32,0.2],[0.32,0.46]],'ink',600);
    m.stroke([[left,0.57],[left,0.76],[right,0.76],[right,0.2]],'ink',740);
    resistor(m,0.20,0.46,0.66,1250,'rose');
    resistor(m,0.46,0.46,0.66,1830,'violet');
    for(const y of [0.20,0.46] as const){
      m.segment([0.32,y],[0.46,y],'ink',1100);
      m.segment([0.66,y],[right,y],'ink',1570);
    }
    m.label('R1 '+tidy(r1)+' Ω · '+tidy(branch1)+' mA',0.37,0.065,0.51,'rose',1600,19);
    m.label('R2 '+tidy(r2)+' Ω · '+tidy(branch2)+' mA',0.37,0.315,0.51,'violet',2350,19);
    m.label('Total '+tidy(total)+' mA',0.35,0.625,0.47,'teal',2700);
  }
  m.label('Equivalent: '+tidy(req)+' Ω',0.30,0.83,0.60,'ink',3000);
  return series?{
    caption:'Resistors in series add to '+tidy(req)+' ohms. Both carry the same '+tidy(total)+' milliamps. The first resistor drops '+tidy(v1)+' volts. This is an ideal circuit schematic, not wiring instructions.',
    quiz:{question:'What is the same through both series resistors?',choices:['Current','Voltage drop regardless of resistance','Resistance'],answerIndex:0,
      explanation:'Series components share one current path. Each voltage drop is that current multiplied by its resistance.'},
  }:{
    caption:'Both parallel branches share '+tidy(v)+' volts. Their currents are '+tidy(branch1)+' and '+tidy(branch2)+' milliamps, for '+tidy(total)+' milliamps total. Equivalent resistance is '+tidy(req)+' ohms. This is an ideal teaching schematic.',
    quiz:{question:'What is the same across both parallel resistors?',choices:['Voltage','Current regardless of resistance','Resistance'],answerIndex:0,
      explanation:'Each resistor is connected across the same nodes. Its branch current is the common voltage divided by its own resistance.'},
  };
}

// The final scene also works as a single editable sketch. Earlier steps
// reveal the setup first, with independent narration and a replayable quiz.
function experiment(kind:'projectile'|'charging'|'secant'|'stack',input:readonly string[]){
  const m=marks(), title=DIAGRAM_FORMS[kind].title;
  const steps:TeachingLesson['steps']=[];
  function step(name:string,caption:string,quiz?:LessonQuiz){
    const scene=parseDrawingScene({version:1,title:name,elements:m.elements});
    if(!scene)throw Error('Check the diagram values.');
    steps.push({scene,caption,...(quiz?{quiz}:{})});
  }
  if(kind==='secant'){
    const a=decimal(input[0],-2,2),h=decimal(input[1],.1,1);
    const p=(x:number,y:number):Point=>[.49+.135*x,.76-.062*y];
    m.segment(p(-3,0),p(3.15,0),'ink',0,'arrow');m.segment(p(0,-1),p(0,9.4),'ink',120,'arrow');
    m.label('y = x²',.06,.02,.32,'blue',0);
    m.stroke(Array.from({length:81},(_,i)=>{const x=-3+6*i/80;return p(x,x*x);}), 'blue',450,1000);
    step('The curve','Follow the curve y equals x squared. We will estimate its slope at x equals '+tidy(a)+'.');
    const sec=2*a+h;
    m.segment(p(a,a*a),p(a+h,(a+h)**2),'rose',1500,'line',900);
    m.label('Secant slope: '+tidy(sec),.05,.84,.44,'rose',2100,18);
    step('Secant slope','From '+tidy(a)+' to '+tidy(a+h)+', the change in y divided by the change in x equals '+tidy(sec)+'. For this parabola the quotient simplifies to 2a + h.');
    const dx=.38;
    m.segment(p(a-dx,a*a-2*a*dx),p(a+dx,a*a+2*a*dx),'teal',2550,'line',980);
    m.label('Tangent slope: '+tidy(2*a),.54,.84,.44,'teal',3400,18);
    step(title,'As h approaches zero, the secant slope approaches 2a. The tangent touches the curve at x equals '+tidy(a)+' and its slope is '+tidy(2*a)+'.',{
      question:'What does the secant slope approach as h tends to zero?',choices:['The height of the graph','The tangent slope','The horizontal coordinate'],answerIndex:1,explanation:'The limit of the difference quotient is the derivative at the chosen point.'});
  }else if(kind==='stack'){
    const values=input.map(safeLabel);
    const layout=()=>{m.stroke([[.10,.15],[.10,.82],[.57,.82],[.57,.15]],'ink',0,450);m.label('STACK',.66,.16,.28,'ink',60,20);};
    const item=(n:number)=>{const y=.64-n*.21;m.rect(.14,y,.39,.14,'blue',500+420*n);m.label(values[n],.16,y+.018,.36,'ink',590+420*n,18);};
    layout();item(0);step('Push the first item','Push '+values[0]+' onto the empty stack. It is now the top.');
    item(1);item(2);m.label('TOP → '+values[2],.62,.40,.35,'teal',1800,18);
    step('Push two more items','Push '+values[1]+', then '+values[2]+'. Each push puts its item above the earlier items.');
    m.elements.length=0;layout();item(0);item(1);m.label('TOP → '+values[1],.62,.4,.35,'teal',1900,18);
    step(title,'Pop removes the most recently pushed item, '+values[2]+'. The new top is '+values[1]+'. This is last in, first out.',{
      question:'Which end does pop remove from?',choices:['The top','The bottom','A random position'],answerIndex:0,explanation:'Push and pop both use the top of the stack.'});
  }else if(kind==='projectile'){
    const speed=decimal(input[0],1,100), angle=decimal(input[1],5,85);
    const radians=angle*Math.PI/180;
    const vx=speed*Math.cos(radians),vy=speed*Math.sin(radians),g=9.81;
    const flight=2*vy/g,range=vx*flight,height=vy*vy/(2*g);
    m.label(tidy(speed)+' m/s at '+tidy(angle)+'°',.06,.04,.4,'ink',0,22);
    m.label('Horizontal '+tidy(vx)+' m/s',.5,.04,.48,'blue',350,19);
    m.label('Vertical '+tidy(vy)+' m/s',.5,.12,.48,'teal',640,19);
    m.segment([.095,.79],[.945,.79],'ink',680,'arrow');
    m.segment([.115,.81],[.115,.23],'ink',770,'arrow');
    m.label('0',.075,.82,.06,'ink',880);
    step('Launch velocity','Split the initial velocity into horizontal and vertical parts. Multiply speed by the cosine of the launch angle for horizontal speed, and by the sine for vertical speed. Assume level ground and no air resistance.');
    // Independently scaled axes keep even very steep or flat flights readable.
    const arc:Point[]=Array.from({length:101},(_,i)=>{
      const t=flight*i/100;
      return [.115+.785*vx*t/range,.79-.46*(vy*t-g*t*t/2)/height];
    });
    m.stroke(arc.slice(0,51),'blue',1150,1000,4);
    m.segment([.5075,.33],[.5075,.79],'teal',2050);
    m.label('Peak '+tidy(height)+' m',.345,.235,.42,'teal',2220);
    step('At the peak','Gravity slows upward motion by 9.81 metres per second each second. At '+tidy(flight/2)+' seconds, vertical speed reaches zero. The projectile is still moving horizontally. The axes use different scales.');
    m.stroke(arc.slice(50),'rose',2400,1000,4);
    m.label('Range '+tidy(range)+' m',.56,.84,.42,'rose',3400);
    m.label('Flight '+tidy(flight)+' s',.145,.84,.38,'blue',3500);
    step(title,'The return to ground takes as long as the rise. Multiply the horizontal speed by '+tidy(flight)+' seconds of flight to get a range of '+tidy(range)+' metres. Height and distance have different scales.',{
      question:'Which component of velocity is zero at the peak?',choices:['Horizontal only','Vertical only','Both components'],answerIndex:1,
      explanation:'Gravity acts vertically. Without air resistance the horizontal velocity stays constant.'});
  }else{
    const v=decimal(input[0],.1,12),r=decimal(input[1],100,100000),c=decimal(input[2],1,10000);
    const tauMs=r*c/1000;
    const time=(ms:number)=>ms<1000?tidy(ms)+' ms':tidy(ms/1000)+' s';
    m.label('Charging a capacitor',.045,.045,.5,'ink',0,22);
    m.label('τ = RC = '+time(tauMs),.56,.045,.4,'teal',150);
    m.segment([.135,.46],[.235,.46],'blue',200);
    m.segment([.16,.54],[.21,.54],'blue',240);
    m.label('+',.085,.395,.05,'blue',260);
    m.label(tidy(v)+' V',.045,.58,.13,'blue',310,18);
    m.stroke([[.185,.46],[.185,.27],[.29,.27]],'ink',350);
    resistor(m,.27,.29,.45,600,'rose');
    m.label(tidy(r)+' Ω',.265,.16,.24,'rose',700,18);
    m.stroke([[.45,.27],[.475,.27],[.475,.46]],'ink',950);
    for(const y of [.46,.54])m.segment([.425,y],[.525,y],'violet',1150);
    m.label(tidy(c)+' µF',.245,.46,.17,'violet',1400,18);
    m.stroke([[.475,.54],[.475,.78],[.185,.78],[.185,.54]],'ink',1550);
    step('Time constant','An ideal source charges an initially empty capacitor through a resistor. Multiply resistance in ohms by capacitance in farads. The time constant is '+time(tauMs)+'.');
    m.segment([.59,.78],[.96,.78],'ink',1850,'arrow');
    m.segment([.59,.78],[.59,.19],'ink',1950,'arrow');
    m.label('Voltage',.63,.15,.31,'ink',2100,18);
    m.label('5τ = '+time(5*tauMs),.705,.81,.28,'ink',2100,18);
    const curve:Point[]=Array.from({length:101},(_,i)=>[.59+.34*i/100,.78-.50*(1-Math.exp(-i/20))]);
    m.stroke(curve,'blue',2350,1750,4);
    m.segment([curve[20][0],.78],curve[20],'teal',3960);
    m.label('τ',.637,.81,.045,'teal',4100,16);
    m.label('63.2% at τ',.698,.57,.27,'teal',4250,17);
    step(title,'Capacitor voltage rises fastest at first. After one time constant it reaches about 63.2 percent, or '+tidy(v*(1-Math.exp(-1)))+' volts. At five time constants it reaches about 99.3 percent of source voltage.',{
      question:'If resistance doubles and capacitance stays fixed, what happens to the time constant?',choices:['It halves','It stays fixed','It doubles'],answerIndex:2,
      explanation:'The time constant is the product of resistance and capacitance. Increasing either slows charging.'});
  }
  const lesson=parseTeachingLesson({version:1,title,steps});
  return {scene:lesson.steps.at(-1)!.scene,lesson};
}

/** Bounded offline generator: allowlisted types, decimal fields, no evaluator or remote access. */
export function generateDiagram(kind:DiagramKind,input:readonly string[]):{scene:DrawingScene; lesson:TeachingLesson}{
  if(!DIAGRAM_KINDS.includes(kind)||!Array.isArray(input)||input.length!==DIAGRAM_FORMS[kind].fields.length)throw Error('Choose a diagram and fill its required fields.');
  if(kind==='solar')return solarLesson(input[0]);
  if(kind==='projectile'||kind==='charging'||kind==='secant'||kind==='stack')return experiment(kind,input);
  const m=marks();
  const explanation:{caption:string;quiz:LessonQuiz}=kind==='tangent'?tangent(input,m):kind==='forces'?forces(input,m):kind==='flow'?flow(input,m):kind==='decision'?decision(input,m):
    kind==='circuit'?circuit(input,m):kind==='series'||kind==='parallel'?dualCircuit(kind,input,m):graph(kind,input,m);
  const title=DIAGRAM_FORMS[kind].title,scene=parseDrawingScene({version:1,title,elements:m.elements});
  if(!scene)throw Error('This diagram could not be drawn with those inputs.');
  const lesson=parseTeachingLesson({version:1,title,steps:[{scene,...explanation}]});
  return {scene,lesson};
}
