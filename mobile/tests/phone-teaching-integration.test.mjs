// Cross-feature contract: real reducers, real scene compiler, deterministic Android
// TTS event fixture. No real recognizer, Android audio, or cloud provider is claimed.
import test from 'node:test';
import assert from 'node:assert/strict';
import { nextPhoneSpeechId, stopPhoneSpeech } from '../src/phoneSpeechOwner.ts';
import { lessonSpeechSession } from '../src/teachingNarrationCore.ts';
import { demoTeachingLesson } from '../src/teachingLesson.ts';
import { createTeachingPlayback, teachingDrawingTime } from '../src/teachingPlayback.ts';
import { compileDrawingScene, drawingDurationMs, visibleDrawingPaths } from '../src/drawingScene.ts';

function androidSpeech() {
  const rows = [], stops = [];
  let listener = () => {}, current = 0, removed = 0;
  function stop(id) { stops.push(id); if (current === id) current = 0; }
  return {
    rows, stops, current: () => current, removed: () => removed,
    activate(id) { current = id; },
    addListener(_event,fn) { listener = fn; return { remove() { listener = () => {}; removed++; } }; },
    emit(payload) { listener(payload); },
    speak(caption, language, _rate, _name, id) {
      current = id;
      return new Promise(resolve => rows.push({ caption, language, id, resolve }));
    },
    async stopRequest(id) { stop(id); }, async stopLessonSpeech(id) { stop(id); },
  };
}

test('a delayed Home speech cancellation does not interrupt a newer whiteboard utterance or another Home session', async () => {
  const service = androidSpeech(), narrator = lessonSpeechSession(service, () => true);
  const old = nextPhoneSpeechId(), fresh = nextPhoneSpeechId();
  assert.ok(old > 2_000_000_000 && fresh <= 2_010_000_000 && old !== fresh);
  service.activate(fresh); await stopPhoneSpeech(service, old); assert.equal(service.current(), fresh);
  const reading = narrator.speak('Blue arrow.', 'en-IN', () => {});
  const id = service.rows[0].id; assert.ok(id < 0);
  await stopPhoneSpeech(service, old); assert.equal(service.current(), id);
  await stopPhoneSpeech(service, id); await stopPhoneSpeech(service, 1); await stopPhoneSpeech(service, NaN);
  assert.deepEqual(service.stops,[old,old]); narrator.dispose(); assert.equal(await reading,'stopped');
  assert.equal(service.current(),0); assert.equal(service.removed(),1);
});

test('a real authored diagram waits for its own speech, animates with range events, and can seek without replaying stale cues', async () => {
  const lesson = demoTeachingLesson(), service = androidSpeech(), narrator = lessonSpeechSession(service, () => true);
  const beats = lesson.steps.map(s => ({caption:s.caption, durationMs:drawingDurationMs(s.scene)}));
  let now = 0;
  const play = createTeachingPlayback(beats, narrator, () => {}, () => now);
  play.play(true,'en-IN'); const cue = service.rows[0];
  assert.equal(cue.caption, lesson.steps[0].caption);
  // A Home dictation progress event cannot start teaching playback.
  service.emit({id:nextPhoneSpeechId(),phase:'speaking'}); now += 300; play.tick();
  assert.equal(play.get().status,'startingVoice');
  service.emit({id:cue.id,phase:'speaking',wordStart:0,wordEnd:5});
  now += beats[0].durationMs; play.tick();
  const f = play.get();
  assert.deepEqual(f.word,[0,5]); assert.equal(f.index,0); assert.ok(f.timeMs > 0 && f.timeMs < beats[0].durationMs);
  const nativeMarks = compileDrawingScene(lesson.steps[0].scene);
  const t = teachingDrawingTime(f.timeMs,beats[0].durationMs,drawingDurationMs(lesson.steps[0].scene));
  const mark = nativeMarks.find(m=>'paths' in m);
  const show = visibleDrawingPaths(mark.paths,(t-mark.start)/mark.duration);
  assert.ok(show[0].length >= 2); assert.notDeepEqual(show,mark.paths);
  play.select(1); service.emit({id:cue.id,phase:'speaking',wordStart:6,wordEnd:8}); cue.resolve(true); await Promise.resolve();
  assert.equal(play.get().index,1); assert.equal(play.get().status,'paused'); assert.equal(play.get().word,undefined);
  play.dispose(); narrator.dispose(); assert.equal(service.removed(),1);
});
