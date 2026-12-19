import {requireOptionalNativeModule} from 'expo';
import {useEffect,useRef,useState} from 'react';
import {AppState,Platform,Pressable,Text,View} from 'react-native';
import {useArrowTheme} from './arrowTheme';

type Calc={openReview():Promise<string>;readResult(id:string):Promise<string>;stop(id:string):Promise<void>};
const calc=Platform.OS==='android'?requireOptionalNativeModule<Calc>('ArrowCalculatorCheck'):null;
export function IndependentCalculatorTask({active}:{active:boolean}){
  const visible=useRef(active);visible.current=active;
  const {colors}=useArrowTheme();
  const [phase,setPhase]=useState<'idle'|'preview'|'waiting'>('idle'), [message,setMessage]=useState('');
  const ticket=useRef<string|null>(null), busy=useRef(false), epoch=useRef(0);
  function invalidate(){
    ++epoch.current;busy.current=false;const id=ticket.current;ticket.current=null;
    if(id&&calc)void calc.stop(id).catch(()=>{});
  }
  useEffect(()=>{
    const sub=AppState.addEventListener('blur',()=>setPhase(prev=>prev==='preview'?'idle':prev));
    return ()=>{invalidate();sub.remove();};
  },[]);
  useEffect(()=>{if(!active)setPhase(prev=>prev==='preview'?'idle':prev);},[active]);
  const button=(label:string,fn:()=>void)=><Pressable accessibilityRole="button" onPress={fn}
    style={{alignSelf:'flex-start',minHeight:46,justifyContent:'center',backgroundColor:colors.soft,paddingHorizontal:14,borderRadius:10}}>
    <Text style={{color:colors.text,fontWeight:'600'}}>{label}</Text></Pressable>;
  async function open(){
    if(!visible.current||!calc||busy.current||phase!=='preview'||AppState.currentState!=='active')return;
    busy.current=true;const tag=++epoch.current;setPhase('waiting');
    try{
      const id=await calc.openReview();
      if(tag!==epoch.current){void calc.stop(id).catch(()=>{});return;}
      ticket.current=id;setMessage('Return to Arrow after reviewing the keypad result.');
    }catch{if(tag===epoch.current){setPhase('idle');setMessage('The matching practice calculator is not installed or could not be opened. Nothing was verified.');}}
    finally{if(tag===epoch.current)busy.current=false;}
  }
  async function read(){
    const id=ticket.current;if(!visible.current||!id||busy.current||!calc||AppState.currentState!=='active')return;
    busy.current=true;const tag=epoch.current;
    try{
      const state=await calc.readResult(id);if(tag!==epoch.current||!visible.current||AppState.currentState!=='active')return;
      if(state==='pending'){setMessage('Waiting for the separate calculator to return its result.');return;}
      setMessage(state==='verified'?'Verified: the separate practice calculator displayed 125 × 8 = 1000.':
        'No fresh matching displayed result. The task was not verified.');
      ticket.current=null;setPhase('idle');
    }catch{if(tag===epoch.current)setMessage('Could not read a current calculator receipt.');}
    finally{if(tag===epoch.current)busy.current=false;}
  }
  return <View style={{gap:8}}>
    <Text accessibilityRole="header" style={{color:colors.text,fontWeight:'700'}}>Practice calculator handoff</Text>
    <Text style={{color:colors.muted}}>Use the separately installed Arrow Practice Calculator. This check does not operate other calculators or use Arrow’s internal evaluator.</Text>
    {phase==='idle'&&button('Preview 125 × 8 in practice calculator',()=>{
      if(AppState.currentState==='active'){setMessage('');setPhase('preview');}
    })}
    {phase==='preview'&&<>
      <Text style={{color:colors.text}}>Open the separate calculator with only the fixed expression 125 × 8? Review its keypad there before returning the displayed result.</Text>
      {button('Open practice calculator',()=>void open())}
    </>}
    {phase==='waiting'&&button('Verify calculator result',()=>void read())}
    {phase!=='idle'&&button('Cancel calculator task',()=>{invalidate();setPhase('idle');setMessage('Cancelled. Arrow will not accept a late result.');})}
    {!!message&&<Text accessibilityLiveRegion="polite" style={{color:colors.muted}}>{message}</Text>}
  </View>;
}
