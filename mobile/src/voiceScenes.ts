import type {Part} from './parts3d';

export type Lesson={title:string;parts:Part[];steps:[string,number[]][]};
const airplane:Lesson={
  title:'Aeroplane',
  parts:[
    ['capsule','white',0,0,0,25,178,25,0,0,90],
    ['sphere','cyan',66,7,0,27,15,22,0,0,-9],
    ['box','blue',-6,-3,40,31,5,86,0,-18,0],
    ['box','blue',-6,-3,-40,31,5,86,0,18,0],
    ['tube','red',3,-13,38,18,31,18,0,0,90],
    ['tube','red',3,-13,-38,18,31,18,0,0,90],
    ['box','blue',-73,4,17,17,4,36,0,-22,0],
    ['box','blue',-73,4,-17,17,4,36,0,22,0],
    ['box','red',-74,20,0,19,34,4,0,0,26],
    ...Array.from({length:7},(_,i):Part=>['sphere','blue',46-i*15,4,0,7,7,26,0,0,0]),
  ],
  steps:[
    ['The wings turn air downward. The resulting upward force is lift.',[2,3]],
    ['The two engines push air backward, producing forward thrust.',[4,5]],
    ['The tail helps keep the plane stable. Its moving surfaces steer the nose up, down and sideways.',[6,7,8]],
  ],
};
const power:Lesson={
  title:'Step-down transformer',
  parts:[
    ['box','gray',-53,0,0,20,112,20,0,0,0],
    ['box','gray',53,0,0,20,112,20,0,0,0],
    ['box','gray',0,66,0,126,20,20,0,0,0],
    ['box','gray',0,-66,0,126,20,20,0,0,0],
    ...Array.from({length:8},(_,i):Part=>['torus','gold',-53,42-i*12,0,51,8,51,0,0,0]),
    ...Array.from({length:4},(_,i):Part=>['torus','blue',53,18-i*12,0,51,8,51,0,0,0]),
  ],
  steps:[
    ['Alternating current in the eight input turns creates a changing magnetic field.',[4,5,6,7,8,9,10,11]],
    ['The iron core guides the changing magnetic flux through both coils. The wires stay electrically separate.',[0,1,2,3]],
    ['The changing flux induces voltage in the output coil. Four turns instead of eight give half the voltage. Ideally, 12 volts AC becomes 6 volts AC.',[12,13,14,15]],
  ],
};
const attention:Lesson={
  title:'Transformer · Self-attention',
  parts:[
    ...[-54,0,54].map((x):Part=>['box','blue',x,-55,0,38,17,36,0,0,0]),
    ['cylinder','gold',-27,-20,0,14,88,14,0,0,-38],
    ['cylinder','gold',0,-20,0,5,70,5,0,0,0],
    ['cylinder','gold',27,-20,0,9,88,9,0,0,38],
    ['box','purple',0,17,0,49,18,42,0,0,0],
    ['cylinder','white',0,41,0,6,32,6,0,0,0],
    ['box','green',0,66,0,55,18,43,0,0,0],
  ],
  steps:[
    ['Read the bottom blocks as “Birds”, “can”, “fly”. Each token starts with a vector that carries information about its meaning and position.',[0,1,2]],
    ['For “fly”, one attention head compares its query with each key. Thicker paths represent larger example weights after softmax.',[3,4,5]],
    ['The head mixes the value vectors using those weights. The result helps represent “fly” in the context of birds.',[6,7,8]],
  ],
};
export function lessonFor(id:string){
  return id==='airplane'?airplane:id==='power'?power:id==='attention'?attention:null;
}
export function highlight(lesson:Lesson,step:number):Part[]{
  const focus=lesson.steps[step]?.[1];
  return lesson.parts.map((p,i)=>focus?.includes(i)?[p[0],'cyan',...p.slice(2)] as Part:p);
}
