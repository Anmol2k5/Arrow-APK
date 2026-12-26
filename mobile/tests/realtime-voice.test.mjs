import { test } from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';

const js = readFileSync(new URL('../modules/arrow-phone-guide/android/src/main/res/raw/arrow_realtime_rtc.js', import.meta.url),'utf8');
const flush=()=>new Promise(r=>setImmediate(r));
const safeSession={type:'session.updated',session:{tools:[],tool_choice:'none',audio:{input:{turn_detection:{type:'server_vad',interrupt_response:true}}}}};
function mock({deferMic=false}={}){
  const log=[], sent=[];
  let dc, pc, giveMic, micCalls=0;
  const track={kind:'audio',readyState:'live',enabled:true,stop(){this.readyState='ended';log.push('track stopped');}};
  const stream={getTracks:()=>[track],getAudioTracks:()=>[track]};
  const sender={async replaceTrack(t){log.push(t===track?'attached':'invalid track');}};
  const audio={muted:false,srcObject:null,pause(){log.push('pause');},async play(){log.push('play');}};
  const document={querySelector:()=>audio, addEventListener(k,cb){this[k]=cb;}};
  const window={addEventListener(k,cb){this[k]=cb;}};
  const nav={mediaDevices:{async getUserMedia(constraints){micCalls++;assert.equal(constraints.video,false);assert.equal(constraints.audio.echoCancellation,true);
    return deferMic?await new Promise(r=>giveMic=r):stream;}}};
  class PC { constructor() {pc=this;this.connectionState='new';this.iceGatheringState='complete';}
    addTransceiver(kind,o){assert.equal(kind,'audio');assert.equal(o.direction,'sendrecv');return {sender};}
    createDataChannel(name){assert.equal(name,'oai-events');dc={readyState:'open',send(v){sent.push(JSON.parse(v));},close(){log.push('dc closed');}};return dc;}
    async createOffer(){return {type:'offer',sdp:'v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n'};}
    async setLocalDescription(o){this.localDescription=o;}
    async setRemoteDescription(remote){assert.equal(remote.type,'answer');}
    close(){log.push('pc closed');}
  }
  vm.runInNewContext(js,{window,document,navigator:nav,RTCPeerConnection:PC,setTimeout,clearTimeout,MediaStream:class{}});
  return {rtc:window.arrowRtc,log,sent,pc:()=>pc,dc:()=>dc,track,audio,window,document,calls:()=>micCalls,resolve:()=>giveMic?.(stream),
    emit(event){dc.onmessage?.({data:JSON.stringify(event)});}};
}
async function negotiate(m,draft=false){
  await m.rtc.start('auto',draft); const offer=m.rtc.snapshot();assert.equal(offer.phase,'offer');assert.equal(m.rtc.snapshot().offer,undefined);
  assert.equal(m.calls(),0);
  await m.rtc.answer('v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n');m.dc().onopen();
  assert.deepEqual(m.sent[0].session.tools,[]);assert.equal(m.sent[0].session.tool_choice,'none');
  assert.equal(m.rtc.snapshot().phase,'configuring');assert.equal(m.calls(),0);
}
test('real-time audio stays off until the audio-only policy is acknowledged; mute, interrupt, stop are local',async()=>{
 const m=mock();await negotiate(m);m.emit(safeSession);await flush();
 assert.equal(m.calls(),1);assert.equal(m.rtc.snapshot().phase,'live');assert.equal(m.track.enabled,true);
 m.rtc.mute(true);assert.equal(m.track.enabled,false);m.rtc.mute(false);assert.equal(m.track.enabled,true);
 m.emit({type:'response.created',response:{id:'reply1'}});m.rtc.interrupt();
 assert.deepEqual(m.sent.slice(-2).map(v=>v.type),['response.cancel','output_audio_buffer.clear']);
 m.emit({type:'response.function_call_arguments.done',name:'tap',arguments:'{}'});
 assert.equal(m.sent.length,3);m.rtc.stop();assert.equal(m.track.readyState,'ended');assert.ok(m.log.includes('pc closed'));
});
test('an unacknowledged policy, active tools or oversized events cannot open the microphone',async()=>{
 for(const bad of [{type:'session.updated',session:{}},{...safeSession,session:{...safeSession.session,tools:[{type:'function',name:'tap'}]}},
   {type:'session.updated',session:{...safeSession.session,tool_choice:'auto'}}, {...safeSession,session:{...safeSession.session,audio:{input:{turn_detection:{type:'server_vad',interrupt_response:false}}}}}]){
  const m=mock();await negotiate(m);m.emit(bad);await flush();assert.equal(m.calls(),0);assert.equal(m.rtc.snapshot().phase,'failed');
 }
 const m=mock();await negotiate(m);m.dc().onmessage({data:'z'.repeat(131073)});assert.equal(m.calls(),0);assert.equal(m.rtc.snapshot().phase,'failed');
});
test('late microphone callback after Stop never attaches a track',async()=>{
 const m=mock({deferMic:true});await negotiate(m);m.emit(safeSession);await flush();assert.equal(m.rtc.snapshot().phase,'microphone');
 m.rtc.stop();m.resolve();await flush();assert.equal(m.track.readyState,'ended');assert.ok(!m.log.includes('attached'));
});
test('page hiding ends microphone use; replayed acknowledgments do not reopen it',async()=>{
 const m=mock();await negotiate(m);m.emit(safeSession);await flush();m.emit(safeSession);await flush();assert.equal(m.calls(),1);
 m.document.hidden=true;m.document.visibilitychange();assert.equal(m.track.readyState,'ended');assert.equal(m.rtc.snapshot().phase,'stopped');
});
test('reply captions are opt-in, bounded, inert text for this response and disappear at Stop',async()=>{
 const m=mock();await negotiate(m);m.emit(safeSession);await flush();
 m.emit({type:'response.created',response:{id:'reply1'}});
 const delta=(id,text)=>m.emit({type:'response.output_audio_transcript.delta',response_id:id,delta:text});
 delta('reply1','no');assert.equal(m.rtc.snapshot().caption,undefined);
 m.rtc.captions(true);delta('old','ignore');delta('reply1','Hello\u202E');assert.equal(m.rtc.snapshot().caption,'Hello ');
 delta('reply1','z'.repeat(600));assert.equal(m.rtc.snapshot().caption.length,500);
 m.rtc.captions(false);assert.equal(m.rtc.snapshot().caption,undefined);
 m.rtc.stop();assert.equal(m.rtc.snapshot().caption,undefined);
});

test('spoken barge-in silences in-flight playback and drops stale captions until new output',async()=>{
 const m=mock();await negotiate(m);m.emit(safeSession);await flush();m.rtc.captions(true);
 const create=id=>m.emit({type:'response.created',response:{id}});
 const play=id=>m.emit({type:'output_audio_buffer.started',response_id:id});
 const delta=(id,text)=>m.emit({type:'response.output_audio_transcript.delta',response_id:id,delta:text});
 create('old');play('old');delta('old','partial answer');
 assert.equal(m.audio.muted,false);assert.equal(m.rtc.snapshot().caption,'partial answer');
 m.emit({type:'input_audio_buffer.speech_started'});
 assert.equal(m.audio.muted,true);assert.equal(m.rtc.snapshot().caption,'');
 assert.equal(m.track.enabled,true);assert.equal(m.calls(),1);
 assert.equal(m.sent.length,1,'WebRTC server VAD handles cancellation');
 play('old');delta('old','stale');assert.equal(m.audio.muted,true);assert.equal(m.rtc.snapshot().caption,'');
 // A delayed response creation itself is stale, not just output from the old ID.
 create('late');play('late');delta('late','stale');assert.equal(m.audio.muted,true);
 m.emit({type:'input_audio_buffer.speech_stopped'});
 create('late');play('late');assert.equal(m.audio.muted,true);
 create('next');play('old');assert.equal(m.audio.muted,true);
 play('next');delta('next','new answer');assert.equal(m.audio.muted,false);
 assert.equal(m.rtc.snapshot().caption,'new answer');
 m.rtc.mute(true);m.emit({type:'input_audio_buffer.speech_started'});
 assert.equal(m.audio.muted,false,'late VAD cannot interrupt while the mic is muted');
 m.rtc.stop();play('next');assert.equal(m.track.readyState,'ended');assert.equal(m.audio.srcObject,null);
});

test('manual interruption waits for a fresh spoken turn and rejects duplicate response creation',async()=>{
 const m=mock();await negotiate(m);m.emit(safeSession);await flush();m.rtc.captions(true);
 const create=id=>m.emit({type:'response.created',response:{id}});
 const play=id=>m.emit({type:'output_audio_buffer.started',response_id:id});
 create('old');play('old');assert.equal(m.audio.muted,false);
 m.rtc.interrupt();
 create('old');create('late');play('old');play('late');assert.equal(m.audio.muted,true);
 m.emit({type:'input_audio_buffer.speech_stopped'}); // late event from an old turn
 create('not-new');play('not-new');assert.equal(m.audio.muted,true);
 m.emit({type:'input_audio_buffer.speech_started'});
 m.emit({type:'input_audio_buffer.speech_stopped'});
 create('not-new');play('not-new');assert.equal(m.audio.muted,true);
 create('fresh');play('fresh');assert.equal(m.audio.muted,false);
 create('fresh');assert.equal(m.audio.muted,false);
 m.rtc.stop();assert.equal(m.track.readyState,'ended');
});

const draftSession={...safeSession,session:{...safeSession.session,audio:{input:{...safeSession.session.audio.input,transcription:{model:'gpt-4o-mini-transcribe'}}}}};
test('phone goal requires exactly the opted-in transcription configuration before mic starts',async()=>{
 for(const [draft,ack] of [[true,safeSession],[false,draftSession]]){
  const m=mock();await negotiate(m,draft);assert.equal(m.sent[0].session.audio.input.transcription?.model,draft?'gpt-4o-mini-transcribe':undefined);
  m.emit(ack);await flush();assert.equal(m.calls(),0);assert.equal(m.rtc.snapshot().phase,'failed');
 }
});
test('only current completed input item can become a draft; output, old items and duplicate completions cannot',async()=>{
 const m=mock();await negotiate(m,true);m.emit(draftSession);await flush();
 const heard=(id,transcript)=>m.emit({type:'conversation.item.input_audio_transcription.completed',item_id:id,content_index:0,transcript});
 const vad=(type,id)=>m.emit({type:'input_audio_buffer.speech_'+type,item_id:id});
 heard('x','old');assert.equal(m.rtc.snapshot().userDraft,undefined);
 vad('started','a');vad('stopped','a');heard('x','Open private');assert.equal(m.rtc.snapshot().userDraft,undefined);
 heard('a','Scroll forward');assert.equal(m.rtc.snapshot().userDraft,'Scroll forward');
 heard('a','Changed');assert.equal(m.rtc.snapshot().userDraft,'Scroll forward');
 m.emit({type:'response.output_audio_transcript.done',response_id:'a',transcript:'tap this'});
 assert.equal(m.rtc.snapshot().userDraft,'Scroll forward');
 vad('started','b');assert.equal(m.rtc.snapshot().userDraft,undefined);
 vad('stopped','b');m.rtc.mute(true);heard('b','Late');assert.equal(m.rtc.snapshot().userDraft,undefined);
 m.rtc.stop();assert.equal(m.rtc.snapshot().userDraft,undefined);
});

test('input preview is item-scoped, bounded and never eligible for a reviewed draft until final',async()=>{
 const m=mock();await negotiate(m,true);m.emit(draftSession);await flush();
 const ev=(type,more={})=>m.emit({type,item_id:'a',content_index:0,...more});
 ev('input_audio_buffer.speech_started');ev('conversation.item.input_audio_transcription.delta',{delta:'a'.repeat(500)});
 assert.equal(m.rtc.snapshot().inputPreview.length,400);assert.equal(m.rtc.snapshot().userDraft,undefined);
 ev('input_audio_buffer.speech_stopped');ev('conversation.item.input_audio_transcription.completed',{transcript:'First tab'});
 assert.equal(m.rtc.snapshot().inputPreview,undefined);assert.equal(m.rtc.snapshot().userDraft,'First tab');
 ev('input_audio_buffer.speech_started');ev('input_audio_buffer.speech_stopped');ev('conversation.item.input_audio_transcription.completed',{transcript:'replayed'});
 assert.equal(m.rtc.snapshot().userDraft,undefined);m.rtc.stop();
});
