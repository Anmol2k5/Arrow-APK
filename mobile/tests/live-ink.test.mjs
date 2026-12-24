import assert from 'node:assert/strict';
import test from 'node:test';
import { InkStream, parseInk, sunsetInk } from '../src/liveInk.ts';
import { prepareSketchRequest, requestGeneratedSketch } from '../src/SketchCore.ts';
import { streamAssistantChat } from '../src/assistantTransport.ts';
import { compileDrawingScene, drawingDurationMs } from '../src/drawingScene.ts';
import { emptyShelf, readSketchShelf, saveNamedSketch } from '../src/sketchStorageCore.ts';

const line='[0,2,1,2,3,4]', curve='[5,8,0,0,40,100,100,30,0,0]';
const first=' \n{ "draw" : [\r\n'+line;
const raw=first+', \t'+curve+' ] } ';
const review=prepareSketchRequest({liveInk:true,prompt:'Mountain and lake',relay:'https://relay.example',provider:'openai',token:'a'.repeat(40)});
test('complete rows appear before final JSON, one batch per chunk, independent of chunk boundaries',()=>{
  const expected=parseInk(raw);
  for(let i=0;i<=raw.length;i++){
    const stream=new InkStream();
    const before=stream.feed(raw.slice(0,i));
    if(i<first.length)assert.equal(before,null);
    else assert.deepEqual(before.elements[0],expected.elements[0]);
    stream.feed(raw.slice(i));
    assert.deepEqual(stream.finish(),expected);
  }
  const stream=new InkStream();
  assert.equal(stream.feed(raw).elements.length,2);
  const chars=new InkStream();
  assert.deepEqual([...raw].map(c=>chars.feed(c)?.elements.length).filter(Boolean),[1,2]);
});
test('smooth closed curves fit a square, preserve endpoints and match editable export geometry',()=>{
  const scene=parseInk(raw),[a,b]=scene.elements;
  assert.equal(b.startMs,a.durationMs);
  assert.equal(b.width,8);
  assert.equal(b.points.length,16);
  assert.deepEqual(b.points.at(-1),b.points[0]);
  const marks=compileDrawingScene(scene);
  assert.deepEqual(marks[1].paths[0][0],[140,0]);
  for(const [x,y] of marks[1].paths[0])assert(x>=140&&x<=500&&y>=0&&y<=360);
  const demo=parseInk(sunsetInk);
  assert.equal(demo.elements.length,15);
  const saved=saveNamedSketch(emptyShelf(),demo,'Sailboat');
  assert.deepEqual(compileDrawingScene(readSketchShelf(saved.json).items[0].scene),compileDrawingScene(demo));
  assert(drawingDurationMs(demo)>3000);
});
test('ink accepts only one bounded drawing, with strict integers and no extra action fields',()=>{
  for(const bad of ['{}','{"draw":[]}',first,first+']',raw+'{}',raw.replace('}',',"action":"tap"}'),
    raw.replace('}',',"draw":[]}'),raw.replace('draw','x'),raw.replace('draw','draw\u200b'),
    ' '.repeat(8001)+raw,...['[0,1,1,1,1,1]','[6,1,1,2,3,4]','[0,0,1,2,3,4]','[0,9,1,2,3,4]',
      '[0,1,1,2,3]','[0,1,1,2,3,101]','[0,1,-1,2,3,4]','[0,1,1.2,2,3,4]','[0,1,1e1,2,3,4]',
      '[0,1,01,2,3,4]','[0,1,1,2,3,4,]','[0,1,1,2,3,"4"]',Array(33).fill(line).join(',')]
      .map(r=>'{"draw":['+r+']}')])assert.throws(()=>parseInk(bad),/Invalid/);
  const page=(rows,n)=>JSON.stringify({draw:Array(rows).fill([0,1,...Array.from({length:n},(_,i)=>[i,i%2]).flat()])});
  assert.equal(parseInk(page(8,24)).elements.length,8);
  assert.throws(()=>parseInk(page(9,24)));
  assert.throws(()=>parseInk(page(1,25)));
});
test('real NDJSON decoder delivers ink while response is still open, then requires completion',async()=>{
  let done=false;
  const frames=[];
  const transport=options=>streamAssistantChat({...options,fetchImpl:async()=>{
    const events=[{type:'delta',text:first},{type:'delta',text:raw.slice(first.length)},{type:'done'}];
    return {ok:true,status:200,headers:{get:()=> 'application/x-ndjson'},body:{getReader:()=>({
      async read(){
        const event=events.shift();
        if(!event){done=true;return {done:true};}
        return {value:new TextEncoder().encode(JSON.stringify(event)+'\n')};
      },async cancel(){},releaseLock(){},
    })}};
  }});
  const final=await requestGeneratedSketch(review,new AbortController().signal,transport,s=>{
    assert(!done);frames.push(s.elements.length);
  });
  assert(done);assert.deepEqual(frames,[1,2]);assert.deepEqual(final,parseInk(raw));
});
test('canceled, truncated and malformed responses never become usable sketches',async()=>{
  const stop=new AbortController();
  let count=0;
  await assert.rejects(requestGeneratedSketch(review,stop.signal,async({onDelta})=>{
    onDelta(first);stop.abort();onDelta(raw.slice(first.length));return raw;
  },()=>count++),/stopped/);
  assert.equal(count,1);
  for(const tail of ['','],"action":1}',',[]]}'])await assert.rejects(
    requestGeneratedSketch(review,new AbortController().signal,async({onDelta})=>{onDelta(first);return first+tail;},()=>{}));
});
