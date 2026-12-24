import {useEffect,useRef,useState} from 'react';
import {AccessibilityInfo,Animated,Easing,StyleSheet,View} from 'react-native';
import {useArrowTheme} from './arrowTheme';

/** Home decoration only. Never opens a microphone or infers a speech level. */
export function BuddyPortrait({active,working,running}:{active:boolean;working:boolean;running:boolean}){
  const {colors:c}=useArrowTheme(),[reduce,setReduce]=useState(true);
  const breath=useRef(new Animated.Value(0)).current,blink=useRef(new Animated.Value(1)).current;
  useEffect(()=>{
    let live=true;
    const change=AccessibilityInfo.addEventListener('reduceMotionChanged',setReduce);
    void AccessibilityInfo.isReduceMotionEnabled().then(v=>{if(live)setReduce(v);}).catch(()=>{});
    return ()=>{live=false;change.remove();};
  },[]);
  useEffect(()=>{
    if(!active||reduce)return;
    const timing=(value:Animated.Value,toValue:number,duration:number)=>Animated.timing(value,
        {toValue,duration,easing:Easing.inOut(Easing.sin),isInteraction:false,useNativeDriver:true});
    const breathe=Animated.loop(Animated.sequence([timing(breath,1,working?820:1800),timing(breath,0,working?820:1800)]));
    const eyes=Animated.loop(Animated.sequence([Animated.delay(working?2800:4400),timing(blink,.14,85),timing(blink,1,145)]));
    breathe.start();eyes.start();
    return ()=>{breathe.stop();eyes.stop();breath.setValue(0);blink.setValue(1);};
  },[active,reduce,working,breath,blink]);
  return <View accessible={false} importantForAccessibility="no-hide-descendants" style={[s.halo,{backgroundColor:c.soft}]}>
    <Animated.View style={[s.face,{backgroundColor:running?c.success:c.accent,transform:[
      {translateY:breath.interpolate({inputRange:[0,1],outputRange:[1,-4]})},
      {rotate:working?'3deg':'-7deg'},{scale:breath.interpolate({inputRange:[0,1],outputRange:[1,1.025]})}
    ]}]}>
      {[0,1].map(n=><Animated.View key={n} style={[s.eye,{backgroundColor:running?'white':c.onAccent,transform:[{scaleY:blink}]}]}/>)}
    </Animated.View>
  </View>;
}
const s=StyleSheet.create({
  halo:{width:148,height:148,borderRadius:74,alignItems:'center',justifyContent:'center',marginBottom:4},
  face:{width:100,height:78,borderRadius:35,alignItems:'center',justifyContent:'center',flexDirection:'row',gap:16},
  eye:{width:10,height:24,borderRadius:6},
});
