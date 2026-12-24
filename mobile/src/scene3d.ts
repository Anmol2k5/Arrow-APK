export type Model='custom'|'piston'|'water'|'cube'|'spring'|'gears';
export type View3D={model:Model;yaw:number;pitch:number;zoom:number;phase:number;playing:boolean};
export function initial3D(model:Model='piston'):View3D{
  return {model,yaw:-.54,pitch:.32,zoom:1,phase:.9,playing:false};
}
export function orbit(s:View3D,x:number,y:number,scale=1):View3D{
  if(![x,y,scale].every(Number.isFinite)||scale<=0)return s;
  return {...s,yaw:(s.yaw+x)%(2*Math.PI),pitch:Math.max(-1.5,Math.min(1.5,s.pitch+y)),
    zoom:Math.max(.6,Math.min(2.3,s.zoom*scale))};
}
export function mechanism(model:Model){
  return model==='piston'||model==='spring'||model==='gears';
}
export function step3D(s:View3D){
  if(!mechanism(s.model))return s;
  return {...advance3D({...s,playing:true},Math.PI/12),playing:false};
}
export function advance3D(s:View3D,seconds:number){
  if(!s.playing||seconds<=0||!Number.isFinite(seconds))return s;
  // One full cycle of both gear markers takes two turns of the smaller wheel.
  return mechanism(s.model)?{...s,phase:(s.phase+seconds*2)%(4*Math.PI)}:orbit(s,seconds*.75,0);
}
export function modelFrame(s:View3D,parts?:string){
  return [s.model==='custom'?parts:s.model,s.yaw.toFixed(5),s.pitch.toFixed(5),s.zoom.toFixed(5),s.phase.toFixed(5)].join(',');
}
export function speak3D(s:View3D,raw:string):View3D|null{
  if(raw.length>90)return null;
  switch(raw.trim().toLowerCase().replace(/[.!?।]+$/u,'').replace(/ +/g,' ')){
    case 'show piston':case 'show the piston':case 'piston dikhao':case 'पिस्टन दिखाओ':return initial3D();
    case 'show gears':case 'show the gears':case 'gears dikhao':case 'गियर दिखाओ':return initial3D('gears');
    case 'show spring':case 'show a spring':case 'spring dikhao':case 'स्प्रिंग दिखाओ':return initial3D('spring');
    case 'next step':case 'अगला कदम':return mechanism(s.model)?step3D(s):null;
    case 'show cube':case 'show a cube':case 'cube dikhao':case 'घन दिखाओ':return initial3D('cube');
    case 'show water':case 'show water molecule':case 'show a water molecule':case 'पानी का अणु दिखाओ':return initial3D('water');
    case 'zoom in':case 'बड़ा करो':case 'bada karo':return orbit(s,0,0,1.25);
    case 'zoom out':case 'छोटा करो':case 'chhota karo':return orbit(s,0,0,.8);
    case 'rotate left':case 'बाएँ घुमाओ':return orbit(s,-Math.PI/4,0);
    case 'rotate right':case 'दाएँ घुमाओ':return orbit(s,Math.PI/4,0);
    case 'play':case 'animate':case 'चलाओ':return {...s,playing:true};
    case 'stop':case 'pause':case 'रुको':case 'रोको':return {...s,playing:false};
    case 'reset':case 'reset view':case 'रीसेट':return initial3D(s.model);
    default:return null;
  }
}
