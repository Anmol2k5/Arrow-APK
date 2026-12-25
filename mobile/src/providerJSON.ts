/**
 * Strict untrusted provider data boundary. JSON.parse accepts duplicate object
 * keys (last value wins), which can conceal a contradictory proposed action.
 * Scan bounded source without interpreting a command, reject duplicates and
 * deep/oversized shapes, then let the standard parser check complete syntax.
 */
export class ProviderJSONError extends Error {
  constructor(){super('The provider returned invalid structured data.');}
}
type Bounds={chars:number;depth:number;fields:number};
export function parseProviderJSON(raw:string,{chars,depth,fields}:Bounds):unknown {
  const invalid=():never=>{throw new ProviderJSONError();};
  if(!Number.isSafeInteger(chars)||chars<1||chars>100_000||typeof raw!=='string'||raw.length<1||raw.length>chars||
    !Number.isSafeInteger(depth)||depth<1||depth>48||
    !Number.isSafeInteger(fields)||fields<1||fields>12_000)return invalid();
  let properties=0;
  const containers:(Set<string>|null)[]=[];
  try{
    for(let i=0;i<raw.length;i++){
      const c=raw[i];
      if(c==='{'||c==='['){
        if(containers.length===depth)return invalid();
        containers.push(c==='{'?new Set<string>():null);continue;
      }
      if(c==='}'||c===']'){
        if(!containers.length||(containers.pop()===null)!==(c===']'))return invalid();
        continue;
      }
      if(c!=='"')continue;
      const first=i;
      // Skip escaped quotes/backslashes. JSON.parse below validates escapes,
      // control characters, numbers and the full document, not just our scan.
      while(++i<raw.length){
        if(raw[i]==='\\'){i++;continue;}
        if(raw[i]==='"')break;
      }
      if(i>=raw.length)return invalid();
      const keys=containers[containers.length-1];
      if(!keys)continue;
      let after=i+1;while(after<raw.length&&/[ \t\r\n]/.test(raw[after]))after++;
      if(raw[after]!==':')continue;
      const key=JSON.parse(raw.slice(first,i+1)) as string;
      if(keys.has(key)||++properties>fields)return invalid();
      keys.add(key);
    }
    if(containers.length)return invalid();
    return JSON.parse(raw);
  }catch{throw new ProviderJSONError();}
}
