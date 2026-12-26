// Scene units, degrees, parent translation/rotation only; same Rz Ry Rx convention as UniversalMatrices.
import type {UniversalNode,Vec3} from './universalScene.ts';
type Mat=[number,number,number,number,number,number,number,number,number];
const identity:Mat=[1,0,0,0,1,0,0,0,1],d=Math.PI/180;
const zero:Vec3=[0,0,0];
const zip=(a:Vec3,b:Vec3,op:(a:number,b:number)=>number):Vec3=>a.map((x,i)=>op(x,b[i])) as Vec3;
const sum=(a:Vec3,b:Vec3)=>zip(a,b,(x,y)=>x+y),sub=(a:Vec3,b:Vec3)=>zip(a,b,(x,y)=>x-y);
const times=(a:Vec3,f:number):Vec3=>a.map(x=>x*f) as Vec3;
function rotation(v:Vec3):Mat{
 const [x,y,z]=v.map(n=>n*d),[sx,sy,sz]=[x,y,z].map(Math.sin),[cx,cy,cz]=[x,y,z].map(Math.cos);
 return [cz*cy,cz*sy*sx-sz*cx,cz*sy*cx+sz*sx,sz*cy,sz*sy*sx+cz*cx,sz*sy*cx-cz*sx,-sy,cy*sx,cy*cx];
}
const mv=(m:Mat,v:Vec3):Vec3=>[0,3,6].map(i=>m[i]*v[0]+m[i+1]*v[1]+m[i+2]*v[2]) as Vec3;
const transpose=(m:Mat):Mat=>[m[0],m[3],m[6],m[1],m[4],m[7],m[2],m[5],m[8]];
const mm=(a:Mat,b:Mat)=>a.map((_,i)=>{const j=i-i%3,k=i%3;return a[j]*b[k]+a[j+1]*b[k+3]+a[j+2]*b[k+6];}) as Mat;
const clean=(v:Vec3):Vec3=>v.map(n=>Math.round(n*1e10)/1e10||0) as Vec3;
function euler(m:Mat):Vec3{
 const y=Math.asin(Math.min(1,Math.max(-1,-m[6]))),normal=Math.abs(Math.cos(y))>1e-7;
 return clean([normal?Math.atan2(m[7],m[8])/d:0,y/d,normal?Math.atan2(m[3],m[0])/d:Math.atan2(-m[1],m[4])/d]);
}
export function nodeSpace(nodes:UniversalNode[]){
 const map=new Map(nodes.map(n=>[n.id,n])),cache=new Map<string,{r:Mat;p:Vec3}>();
 function pose(id?:string):{r:Mat;p:Vec3}{
  if(!id)return {r:identity,p:zero};const cached=cache.get(id);if(cached)return cached;
  const n=map.get(id)!;const parent=pose(n.parentId),value={r:mm(parent.r,rotation(n.rotation)),p:sum(parent.p,mv(parent.r,n.position))};cache.set(id,value);return value;
 }
 function under(n:UniversalNode,ids:Set<string>){let p=n.parentId;while(p){if(ids.has(p))return true;p=map.get(p)?.parentId;}return false;}
 return {map,pose,under};
}
/** Transforms materialized scene nodes without changing their stable IDs, grouping or animation tracks. */
export function transformNodes(nodes:UniversalNode[],ids:Set<string>,op:'translate'|'rotate'|'scale',v:Vec3):UniversalNode[]|string{
 const {pose,under}=nodeSpace(nodes);
 const roots=nodes.filter(n=>ids.has(n.id)&&!under(n,ids)),rootSet=new Set(roots.map(n=>n.id));
 const center=times(roots.reduce((p,n)=>sum(p,pose(n.id).p),zero),1/roots.length),rot=rotation(v);
 const uniform=v[0]===v[1]&&v[1]===v[2];
 // A nonuniform scale of a rotated assembly can require shear, not representable in the scene schema.
 if(op==='scale'&&!uniform&&(roots.length>1||nodes.some(n=>under(n,rootSet))))return 'Use a uniform scale for an assembly; non-uniform assembly scaling would distort its rotated members.';
 return nodes.map(n=>{
  if(!rootSet.has(n.id)){
   if(op==='scale'&&under(n,rootSet))return {...n,position:clean(times(n.position,v[0])),scale:clean(times(n.scale,v[0]))};return n;
  }
  const parent=pose(n.parentId),cur=pose(n.id),inv=transpose(parent.r);
  if(op==='translate')return {...n,position:clean(sum(n.position,mv(inv,v)))};
  if(op==='scale')return {...n,position:roots.length===1?n.position:clean(mv(inv,sub(sum(center,times(sub(cur.p,center),v[0])),parent.p))),scale:zip(n.scale,v,(x,y)=>x*y)};
  const newP=roots.length===1?n.position:clean(mv(inv,sub(sum(center,mv(rot,sub(cur.p,center))),parent.p)));
  return {...n,position:newP,rotation:euler(mm(mm(inv,rot),cur.r))};
 });
}
/** Only reveal real authored descendants whose centres fall in the selected envelope. No invented cut sections. */
export function containedParts(nodes:UniversalNode[],id:string):Set<string>{
 const {map,pose,under}=nodeSpace(nodes),n=map.get(id)!,base=pose(id),inv=transpose(base.r),root=new Set([id]),out=new Set<string>();
 for(const c of nodes){if(!under(c,root))continue;
  const local=mv(inv,sub(pose(c.id).p,base.p));
  if(local.every((x,i)=>Math.abs(x)<n.scale[i]/2+1e-8))out.add(c.id);
 }
 return out;
}
