// The numeric order is shared with PartMesh.java. Never pass model text to native code.
export const shapes=['box','sphere','cylinder','cone','torus','tube','pyramid','capsule','saddle','elbow'] as const;
export const paints=['blue','red','green','gold','purple','white','gray','cyan'] as const;
type Shape=typeof shapes[number];
type Paint=typeof paints[number];
export type Part=[Shape,Paint,number,number,number,number,number,number,number,number,number];
export type Assembly={parts:Part[];hidden:number[];spread:boolean};

export function buildPrompt(idea:string){
  const text=idea.trim();
  if(!text||text.length>320||/[\u0000-\u001f\u007f\u202a-\u202e\u2066-\u2069]/u.test(text)||
    /(?:bearer\s+|sk-|gh[pousr]_|github_pat_|AIza)[\w.-]{10,}/i.test(text))
    throw Error('Use a short description without credentials.');
  return [
    'Design a recognizable 3D model of the subject using 1 to 18 solid parts. Return ONLY a JSON array of arrays. No markdown or scripts.',
    'Each part is [shape,color,x,y,z,width,height,depth,rotateX,rotateY,rotateZ]. All nine numbers are integers.',
    'Allowed shapes: '+shapes.join(', ')+'. Allowed colors: '+paints.join(', ')+'.',
    'Centers range from -100 to 100. Full dimensions range from 1 to 200. Rotation in degrees from -360 to 360 about local center, applied X then Y then Z.',
    'Y is up, Z toward viewer. Cone and pyramid point up. Cylinder, tube, capsule and torus axes are Y. Torus height is tube thickness. Sphere can be stretched. Use aligned parts and contrasting colors. Place the main body first.',
    'Example: [["cylinder","white",0,0,0,50,100,50,0,0,0],["cone","red",0,70,0,50,40,50,0,0,0]]',
    'Subject: '+JSON.stringify(text),
  ].join('\n');
}

export function parseParts(raw:string):Assembly{
  const invalid=()=>Error('Could not build that model. Try a simpler description.');
  if(typeof raw!=='string'||raw.length>6000)throw invalid();
  let parts:unknown;
  try{parts=JSON.parse(raw);}catch{throw invalid();}
  if(!Array.isArray(parts)||parts.length<1||parts.length>18)throw invalid();
  for(const p of parts){
    if(!Array.isArray(p)||p.length!==11||!shapes.includes(p[0])||!paints.includes(p[1]))throw invalid();
    for(let i=2;i<11;i++){
      const v=p[i];
      if(!Number.isInteger(v)||(i<5?Math.abs(v)>100:i<8?v<1||v>200:Math.abs(v)>360))throw invalid();
    }
  }
  return {parts,hidden:[],spread:false};
}
export function encodeParts(a:Assembly){
  return 'parts;'+a.parts.flatMap(([shape,paint,...values],i)=>{
    if(a.hidden.includes(i))return [];
    if(a.spread)for(let j=3;j<6;j++)values[j]=Math.max(1,Math.round(values[j]*.65));
    return [[shapes.indexOf(shape),paints.indexOf(paint),...values].join(':')];
  }).join(';');
}

export const rocket:Part[]=[
  ['cylinder','white',0,0,0,50,104,50,0,0,0],
  ['cone','red',0,76,0,50,48,50,0,0,0],
  ['tube','blue',0,26,25,24,5,24,90,0,0],
  ['sphere','cyan',0,26,25,18,18,6,0,0,0],
  ['pyramid','red',-26,-33,0,29,66,14,0,0,-12],
  ['pyramid','red',26,-33,0,29,66,14,0,0,12],
  ['cylinder','gray',0,-60,0,33,17,33,0,0,0],
  ['cone','gold',0,-83,0,28,29,28,180,0,0],
];
const telescope:Part[]=[
 ['cylinder','blue',0,46,0,36,134,36,0,0,65],
 ['tube','gray',-61,74,0,44,14,44,0,0,65],
 ['sphere','cyan',-66,77,0,34,6,34,0,0,65],
 ['cylinder','gray',69,14,0,21,20,21,0,0,65],
 ['cylinder','gold',0,10,0,14,36,14,0,0,0],
 ['cylinder','gray',0,-9,0,40,12,40,0,0,0],
 ['cylinder','white',-21,-51,0,8,93,8,0,0,-26],
 ['cylinder','white',21,-51,0,8,93,8,0,0,26],
 ['cylinder','white',0,-51,-19,8,93,8,24,0,0],
];
const size:Partial<Record<Shape,[number,number,number]>>={
  torus:[100,28,100],tube:[80,100,80],capsule:[55,110,55],saddle:[100,65,100],elbow:[100,100,40],
};
export function localParts(input:string):Assembly|null{
  if(input.length>90)return null;
  const text=input.trim().toLowerCase().replace(/[.!?।]+$/u,'');
  if(['show telescope','show a telescope','draw a telescope','दूरबीन दिखाओ','telescope dikhao'].includes(text))
    return parseParts(JSON.stringify(telescope));
  if(['show rocket','show a rocket','draw a rocket','रॉकेट दिखाओ','rocket dikhao'].includes(text))
    return parseParts(JSON.stringify(rocket));
  const m=/^(?:show|draw|build|make) (?:an? )?(?:([a-z]+) )?([a-z]+)$/.exec(text);
  if(!m)return null;
  const shape=shapes.find(x=>x===m[2]),paint=paints.find(x=>x===(m[1]??'blue'));
  if(!shape||!paint)return null;
  return {parts:[[shape,paint,0,0,0,...(size[shape]??[90,90,90] as const),0,0,0]],hidden:[],spread:false};
}
export function editParts(a:Assembly,input:string):Assembly|null{
  const numbers='one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen'.split(' ');
  const text=input.trim().toLowerCase().replace(/[.!?।]+$/u,'').replace(/\bpart ([a-z]+)\b/, (original,word)=>
    numbers.includes(word)?'part '+(numbers.indexOf(word)+1):original);
  if(['explode','spread parts','separate parts','अलग करो'].includes(text))return {...a,spread:true};
  if(['assemble','put it together','जोड़ो'].includes(text))return {...a,spread:false};
  if(text==='show all')return {...a,hidden:[]};
  const m=/^(hide|show|make) (?:the )?([a-z]+|part [1-9][0-9]?)(?: ([a-z]+))?$/.exec(text);
  if(!m)return null;
  const matches=a.parts.map(([kind],i)=>kind===m[2]||'part '+(i+1)===m[2]?i:-1).filter(i=>i>=0);
  if(matches.length!==1)return null;
  const index=matches[0];
  if(m[1]==='make'){
    const paint=paints.find(c=>c===m[3]);
    if(!paint)return null;
    const parts=a.parts.slice();
    const changed:Part=[...parts[index]];
    changed[1]=paint;parts[index]=changed;
    return {...a,parts};
  }
  if(m[3])return null;
  const hidden=a.hidden.filter(i=>i!==index);
  if(m[1]==='hide')hidden.push(index);
  return hidden.length===a.parts.length?null:{...a,hidden};
}
