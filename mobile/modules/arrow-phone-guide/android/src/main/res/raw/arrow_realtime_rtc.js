// Local packaged script in a dedicated WebView. No networking APIs, native bridge, token or tool dispatch.
// SDP is exchanged by the native Activity with a single fixed OpenAI HTTPS endpoint.
(() => {
  'use strict';
  let phase = 'new', pc, dc, mic, sender, offer = '', awaiting = false, muted = false, played = false;
  const audio = document.querySelector('audio');
  const languages = {auto:'Respond in the language the speaker uses.',en:'Respond in English.',hi:'Respond in Hindi.',mix:'Respond in natural conversational Hindi and English (Hinglish).'};
  let showCaptions=false, caption='', responseId=null;
  let speechActive=false, awaitingFreshTurn=false;
  let draftMode=false, turnItem=null, endedItem=null, lastWords='', partialWords='';
  const seenInput=new Set();
  const validItem=id=>typeof id==='string'&&/^[A-Za-z0-9_-]{1,128}$/.test(id);
  const clearInput=()=>{turnItem=null;endedItem=null;lastWords='';partialWords='';};
  const retired=new Set();
  function retire(id) {
    if(typeof id!=='string'||!id||id.length>256) return;
    retired.add(id); if(retired.size>64) retired.delete(retired.values().next().value);
  }
  function clean(s) {return s.replace(/[\u0000-\u001f\u007f-\u009f\u202a-\u202e\u2066-\u2069]/gu,' ');}
  function release(stream) { for (const t of stream?.getTracks() || []) t.stop(); }
  function close(reason = 'stopped') {
    clearInput();seenInput.clear();draftMode=false;phase = reason; awaiting = false; offer = ''; showCaptions=false; caption=''; responseId=null; speechActive=false; awaitingFreshTurn=false; retired.clear(); audio.pause(); audio.srcObject = null;
    release(mic); mic = null;
    if (dc) { dc.onclose = dc.onerror = dc.onmessage = dc.onopen = null; dc.close(); dc = null; }
    if (pc) { pc.onconnectionstatechange = pc.ontrack = null; pc.close(); pc = null; }
  }
  function fail() { if (phase !== 'stopped') close('failed'); }
  async function activate() {
    if (phase !== 'configuring' || !awaiting) return;
    awaiting = false; phase = 'microphone';
    let source;
    try {
      source = await navigator.mediaDevices.getUserMedia({video:false, audio:{echoCancellation:true, noiseSuppression:true, autoGainControl:true}});
      if (phase !== 'microphone') { release(source); return; }
      const track = source.getAudioTracks()[0];
      if (!track || track.readyState !== 'live') throw Error();
      mic = source;
      await sender.replaceTrack(track);
      if (phase !== 'microphone') return;
      track.enabled = !muted;
      phase = 'live'; audio.muted=true;
      if (audio.srcObject) { await audio.play(); }
    } catch { release(source); if (phase !== 'stopped') fail(); }
  }
  // WebRTC server VAD cancels/truncates the remote response and clears its
  // output buffer. Locally silence any in-flight audio and drop late captions;
  // only a fresh response starting playback can reopen the speaker.
  function discardPlayback() {
    audio.muted=true; played=false; caption=""; retire(responseId); responseId=null;
  }
  function onEvent(event) {
    if (typeof event.data !== 'string' || event.data.length > 131072) { fail(); return; }
    let data; try { data=JSON.parse(event.data); } catch { fail(); return; }
    if (data.type === 'session.updated') {
      const s=data.session;
      if (!s || !Array.isArray(s.tools) || s.tools.length || s.tool_choice !== 'none' ||
          s.audio?.input?.turn_detection?.type !== 'server_vad' ||
          s.audio.input.turn_detection.interrupt_response !== true ||
          (draftMode?s.audio.input.transcription?.model !== 'gpt-4o-mini-transcribe':s.audio.input.transcription!=null)) { fail(); return; }
      void activate();
    } else if (data.type === 'input_audio_buffer.speech_started' && phase==='live' && !muted) {
      speechActive=true; awaitingFreshTurn=true;
      clearInput();
      if(draftMode && validItem(data.item_id) && !seenInput.has(data.item_id)){
        if(seenInput.size>=128){fail();return;} // bounded per session, never evict and revive an old item.
        seenInput.add(data.item_id);turnItem=data.item_id;
      }
      discardPlayback();
    } else if (data.type === 'input_audio_buffer.speech_stopped' && phase==='live' && speechActive) {
      speechActive=false; awaitingFreshTurn=false;
      if(draftMode && turnItem!==null && turnItem===data.item_id)endedItem=turnItem;
      turnItem=null;
    } else if(data.type==='conversation.item.input_audio_transcription.delta' && phase==='live' && draftMode &&
        !muted && validItem(data.item_id) && (data.item_id===turnItem||data.item_id===endedItem) && data.content_index===0){
      if(typeof data.delta==='string')partialWords=clean(partialWords+data.delta).slice(0,400);
    } else if(data.type==='conversation.item.input_audio_transcription.completed' && phase==='live' &&
        draftMode && !muted && endedItem && data.item_id===endedItem && data.content_index===0) {
      endedItem=null;partialWords='';
      const t=data.transcript;
      lastWords=typeof t==='string'&&t.trim()&&t.length<=400&&clean(t)===t?t.trim():'';
    } else if (data.type === 'response.created' && phase==='live') {
      const id=data.response?.id;
      if(typeof id!=='string'||!id||id.length>256||retired.has(id))return;
      // A late response.created (not only a late output buffer) must not reopen
      // interrupted playback. Require the ordered VAD end of a fresh turn.
      if(speechActive||awaitingFreshTurn){retire(id);return;}
      if(responseId===id)return;
      retire(responseId); played=true; caption=''; responseId=id;
      audio.muted=true;
    } else if (data.type === 'output_audio_buffer.started' && phase==='live' &&
        !speechActive && !awaitingFreshTurn && responseId && data.response_id===responseId) {
      audio.muted=false;
    } else if ((data.type==='response.output_audio_transcript.delta' || data.type==='response.output_audio_transcript.done') &&
        showCaptions && phase==='live' && responseId && data.response_id===responseId) {
      if(data.type.endsWith('.delta') && typeof data.delta==='string') caption=(caption+clean(data.delta)).slice(-500);
      if(data.type.endsWith('.done') && typeof data.transcript==='string') caption=clean(data.transcript).slice(-500);
    } else if (data.type === 'response.done' && data.response?.id===responseId) {
      if (data.response?.status==='cancelled') discardPlayback();
      else played = false;
    } else if (data.type === 'error') {
      // An interrupt may race the end of playback. All other protocol errors end the session.
      if (!['response_cancel_not_active', 'output_audio_buffer_empty'].includes(data.error?.code)) fail();
    }
  }
  async function start(language='auto',draft=false) {
    if (phase !== 'new') return;
    phase='offering';draftMode=draft===true;
    const instruction=Object.hasOwn(languages,language)?languages[language]:languages.auto;
    try {
      pc = new RTCPeerConnection({iceServers:[]});
      const connection=pc;
      sender=pc.addTransceiver('audio',{direction:'sendrecv'}).sender; // No mic at negotiation time.
      audio.muted = true;
      pc.ontrack = e => {
        if (e.track.kind !== 'audio' || e.track.readyState === 'ended') return;
        audio.srcObject = new MediaStream([e.track]);
        if (phase === 'live') audio.play().catch(fail);
      };
      pc.onconnectionstatechange = () => {
        if (['failed','closed','disconnected'].includes(connection.connectionState)) fail();
      };
      dc=pc.createDataChannel('oai-events');
      dc.onerror=dc.onclose=fail;
      dc.onmessage=onEvent;
      dc.onopen=()=>{
        if (!pc || phase === 'stopped' || phase === 'failed') return;
        phase = 'configuring'; awaiting=true;
        dc.send(JSON.stringify({type:'session.update',session:{type:'realtime',instructions:'Answer the user with speech only. Cannot operate their device. '+instruction,tools:[],tool_choice:'none',
          audio:{input:{transcription:draftMode?{model:'gpt-4o-mini-transcribe'}:null,turn_detection:{type:'server_vad',create_response:true,interrupt_response:true}}}}}));
      };
      const local=await pc.createOffer(); if (connection !== pc) return;
      await pc.setLocalDescription(local); if (connection !== pc) return;
      // Include gathered local audio candidates in the fixed one-shot SDP exchange.
      if (connection.iceGatheringState !== 'complete') await new Promise(resolve => {
        const done=()=>{clearTimeout(timer);connection.removeEventListener('icegatheringstatechange',changed);resolve();};
        const changed=()=>{if(connection.iceGatheringState==='complete')done();};
        const timer=setTimeout(done,1800);connection.addEventListener('icegatheringstatechange',changed);changed();
      });
      if (connection !== pc) return;
      offer=pc.localDescription.sdp;
      if(!offer.startsWith('v=0') || offer.length>65536) throw Error();
      phase='offer';
    } catch { fail(); }
  }
  function snapshot() { const s={phase}; if(phase==='live'&&draftMode&&lastWords)s.userDraft=lastWords;
    if(phase==='live'&&draftMode&&partialWords)s.inputPreview=partialWords; if(phase==='live'&&showCaptions)s.caption=caption; if (phase==='offer' && offer) { s.offer=offer; offer='';phase='signaling'; } return s; }
  async function answer(sdp) {
    if (phase!=='signaling' || typeof sdp!=='string' || sdp.length>65536) return;
    phase='connecting';
    try { await pc.setRemoteDescription({type:'answer',sdp}); } catch { fail(); }
  }
  function interrupt() {
    if (phase!=='live'||dc?.readyState!=='open') return;
    if (played) dc.send(JSON.stringify({type:'response.cancel'}));
    clearInput();speechActive=false; awaitingFreshTurn=true;
    discardPlayback();
    dc.send(JSON.stringify({type:'output_audio_buffer.clear'}));
  }
  function mute(value) {
    if (phase!=='live') return;
    muted = !!value;clearInput(); for (const t of mic?.getAudioTracks() || []) t.enabled=!muted;
  }
  function captions(enable) { showCaptions=enable===true && phase==='live';caption=''; }
  document.addEventListener('visibilitychange',()=>{if (document.hidden) close();});
  window.addEventListener('pagehide',()=>close());
  window.arrowRtc=Object.freeze({start,snapshot,answer,interrupt,mute,captions,stop:()=>close()});
})();
