import { useEffect, useRef, useState } from 'react';
import { StyleSheet, View, type GestureResponderEvent } from 'react-native';
import { appendInk, inkPoint, MAX_INK_LINES, type InkLine } from './teachingInk';
export function TeachingInkOverlay({enabled, lines, color, onCommit}: {
  enabled: boolean; lines: readonly InkLine[]; color: string; onCommit(line: InkLine): void;
}) {
  const [size, measure] = useState({width:0,height:0});
  const [live, display] = useState<InkLine>([]), draft = useRef<InkLine>([]);
  const drawing = useRef(false);
  function cancel() { drawing.current=false; draft.current=[]; display([]); }
  useEffect(() => { if (!enabled) cancel(); },[enabled]);
  function record(e: GestureResponderEvent) {
    const p = inkPoint(e.nativeEvent.locationX, e.nativeEvent.locationY,size.width,size.height);
    const next = appendInk(draft.current,p);
    if (next !== draft.current) { draft.current=next; display(next); }
  }
  return <View pointerEvents={enabled?'auto':'none'} accessible={false} importantForAccessibility="no-hide-descendants"
    style={[StyleSheet.absoluteFill,{overflow:'hidden'}]}
    onLayout={({nativeEvent:{layout:{width,height}}})=>measure({width,height})}
    onStartShouldSetResponder={()=>enabled && lines.length<MAX_INK_LINES}
    onResponderGrant={e=>{drawing.current=true;draft.current=[];record(e);}}
    onResponderMove={e=>{if (drawing.current) record(e);}}
    onResponderTerminationRequest={()=>false}
    onResponderTerminate={cancel}
    onResponderRelease={e=>{if(drawing.current&&enabled){record(e);onCommit(draft.current);}cancel();}}>
    <View pointerEvents="none" style={StyleSheet.absoluteFill}>{[...lines,live].map((line,i)=>line.map((p,j)=>{
      const a=line[Math.max(0,j-1)], ax=a[0]*size.width,ay=a[1]*size.height,bx=p[0]*size.width,by=p[1]*size.height;
      const length=Math.max(3,Math.hypot(bx-ax,by-ay));
      return <View key={i+':'+j} style={{position:'absolute',height:3,width:length,borderRadius:2,backgroundColor:color,
        left:(ax+bx-length)/2,top:(ay+by-3)/2,transform:[{rotate:Math.atan2(by-ay,bx-ax)+'rad'}]}} />;
    }))}</View>
  </View>;
}
