#!/usr/bin/env python3
"""Optional Chrome transport check: real local WebRTC, synthetic audio only; no external service or secret."""
import os
import shutil
import subprocess
import tempfile
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

source = (Path(__file__).resolve().parents[2] / 'mobile/modules/arrow-phone-guide/android/src/main/res/raw/arrow_realtime_rtc.js').read_text()
page = '''<!doctype html><meta charset="utf-8"><audio autoplay playsinline></audio><script>''' + source + '''</script><script>
(async()=>{
 const ck=(cond)=>{if(!cond)throw new Error('check failed');};
 const delay=(ms)=>new Promise(r=>setTimeout(r,ms));
 const until=async(cb,ms=9000)=>{let end=Date.now()+ms;while(Date.now()<end){if(await cb())return;await delay(100);}throw new Error('timeout');};
 let peer,ac,tracks=[],authorized=false,asked=0,interrupted=false,ok=false;
 try {
  const capture=navigator.mediaDevices.getUserMedia.bind(navigator.mediaDevices);
  navigator.mediaDevices.getUserMedia=async c=>{ck(authorized&&c.video===false&&c.audio.echoCancellation);asked++;
    const s=await capture(c);tracks.push(...s.getTracks());return s;};
  peer=new RTCPeerConnection({iceServers:[]});
  peer.ondatachannel=e=>{const channel=e.channel;channel.onmessage=e=>{
   const data=JSON.parse(e.data);
   if(data.type==='session.update' && data.session.tool_choice==='none' && data.session.tools.length===0){
    authorized=true;channel.send(JSON.stringify({type:'session.updated',session:data.session}));
   }else if(data.type==='output_audio_buffer.clear'){interrupted=true;}
  };};
  await arrowRtc.start('hi');const offer=arrowRtc.snapshot();ck(offer.phase==='offer'&&asked===0);
  await peer.setRemoteDescription({type:'offer',sdp:offer.offer});
  const tx=peer.getTransceivers().find(t=>t.receiver.track.kind==='audio');ck(tx);
  ac=new AudioContext();await ac.resume();const tone=ac.createOscillator(),sink=ac.createMediaStreamDestination();
  tone.connect(sink);tone.start();tx.direction='sendrecv';await tx.sender.replaceTrack(sink.stream.getAudioTracks()[0]);
  await peer.setLocalDescription(await peer.createAnswer());await until(()=>peer.iceGatheringState==='complete');
  await arrowRtc.answer(peer.localDescription.sdp);await until(()=>arrowRtc.snapshot().phase==='live');
  ck(asked===1);await until(async()=>{let received=false,sent=false;(await peer.getStats()).forEach(s=>{
    if(s.type==='inbound-rtp'&&s.kind==='audio'&&s.bytesReceived>0)received=true;
    if(s.type==='outbound-rtp'&&s.kind==='audio'&&s.bytesSent>0)sent=true;});return received&&sent;});
  arrowRtc.mute(true);ck(tracks.every(t=>!t.enabled));arrowRtc.mute(false);ck(tracks.every(t=>t.enabled));
  arrowRtc.interrupt();await until(()=>interrupted);arrowRtc.stop();ck(tracks.length>0&&tracks.every(t=>t.readyState==='ended'));
  ok=true;
 }catch{}finally{arrowRtc.stop();peer?.close();if(ac)await ac.close().catch(()=>{});await fetch('/'+(ok?'pass':'fail'),{method:'POST',body:''});}
})();
</script>'''
result=[];done=threading.Event()
class Handler(BaseHTTPRequestHandler):
 def do_GET(self):
  if self.path!='/': self.send_error(404);return
  data=page.encode();self.send_response(200);self.send_header('Content-Type','text/html; charset=utf-8');self.send_header('Content-Length',str(len(data)));self.end_headers();self.wfile.write(data)
 def do_POST(self):
  if self.path not in ('/pass','/fail'):self.send_error(404);return
  result.append(self.path=='/pass');self.send_response(204);self.end_headers();done.set()
 def log_message(self,*args):pass
def main():
 executable=os.getenv('CHROME_BIN') or shutil.which('google-chrome') or shutil.which('chromium')
 if not executable:raise SystemExit('Install a supported Chrome locally; no browser downloaded or test skipped.')
 with ThreadingHTTPServer(('127.0.0.1',0),Handler) as server,tempfile.TemporaryDirectory() as profile:
  threading.Thread(target=server.serve_forever,daemon=True).start()
  flags=['--headless','--disable-gpu','--no-first-run','--disable-sync','--disable-component-update','--disable-background-networking',
         '--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE localhost','--use-fake-device-for-media-stream','--use-fake-ui-for-media-stream',
         '--autoplay-policy=no-user-gesture-required',f'--user-data-dir={profile}',f'http://127.0.0.1:{server.server_port}/']
  with subprocess.Popen([executable,*flags],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL) as proc:
   try:
    deadline=time.monotonic()+45
    while not done.wait(.2) and proc.poll() is None and time.monotonic()<deadline:pass
    if result!=[True]:raise SystemExit('Synthetic Chrome WebRTC check failed or browser unavailable.')
   finally:
    proc.terminate()
    try:proc.wait(timeout=5)
    except subprocess.TimeoutExpired:proc.kill()
    server.shutdown()
 print('PASS: two local Chrome peers exchanged audio, policy acknowledgment, mute, interrupt and track teardown.')
if __name__=='__main__': main()
