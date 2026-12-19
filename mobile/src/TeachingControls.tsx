import { Pressable, Text } from 'react-native';
import { useArrowTheme } from './arrowTheme';
export function TeachButton({label,onPress,disabled=false,primary=false,selected}:{
  label:string;onPress():void;disabled?:boolean;primary?:boolean;selected?:boolean;
}) {
  const {colors:c}=useArrowTheme();
  return <Pressable accessibilityRole="button" accessibilityState={{disabled,selected}}
    disabled={disabled} onPress={onPress} style={({pressed})=>({minHeight:44,borderRadius:12,
      paddingVertical:9,paddingHorizontal:12,justifyContent:'center',
      backgroundColor:primary||selected?c.accent:c.soft,opacity:disabled ? .5 : pressed ? .75 : 1})}>
    <Text style={{fontWeight:'700',color:primary||selected?c.onAccent:c.navy}}>{label}</Text>
  </Pressable>;
}
