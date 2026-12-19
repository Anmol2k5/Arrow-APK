import { requireOptionalNativeModule } from 'expo';
import { AppState, Platform } from 'react-native';
import { lessonSpeechSession, type NativeLessonSpeech } from './teachingNarrationCore';

// Create only while this screen is mounted, and dispose on exit. No engine is
// created, audio played, or mic permission requested before explicit playback.
export function createTeachingNarrator(){
  const module=Platform.OS==='android' && Number(Platform.Version)>=33?
    requireOptionalNativeModule<NativeLessonSpeech>('ArrowLocalAssistantVoice'):null;
  const session=lessonSpeechSession(module,()=>AppState.currentState==='active');
  const listener=AppState.addEventListener('change',state=>{if(state!=='active')session.stop();});
  const blur=Platform.OS==='android'?AppState.addEventListener('blur',session.stop):null;
  return {...session,dispose(){listener.remove();blur?.remove();session.dispose();}};
}
