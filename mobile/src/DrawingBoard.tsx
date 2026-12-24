import React, {useMemo,useState} from 'react';
import {Platform, Pressable, StyleSheet, Text, View, type ViewProps} from 'react-native';
import {requireNativeView} from 'expo';
import {compileDrawingScene, drawingDurationMs, parseDrawingScene, type DrawingScene} from './drawingScene';
import {drawingDescription} from './drawingDescription';
import {useArrowTheme} from './arrowTheme';

type NativeProps = ViewProps & {scenePacket?:string;cursorMs?:number;modelFrame?:string;universalScene?:string;universalAsset?:string;universalState?:string;onUniversalPick?:(event:{nativeEvent:{id:string;revision?:number}})=>void;onUniversalStatus?:(event:{nativeEvent:{status:string;revision?:number}})=>void};
export const Surface = Platform.OS==='android' ? requireNativeView<NativeProps>('ArrowDrawingBoard') : null;
export type DrawingBoardProps = {scene:DrawingScene;timeMs:number;aspectRatio?:number};
export function DrawingBoard({scene,timeMs,aspectRatio=16/9}:DrawingBoardProps){
  const valid = useMemo(()=>parseDrawingScene(scene),[scene]);
  const packet = useMemo(()=>valid?JSON.stringify(compileDrawingScene(valid)):'[]',[valid]);
  const end = useMemo(()=>valid?drawingDurationMs(valid):0,[valid]);
  const cursor = Number.isFinite(timeMs)?Math.min(end,Math.max(0,timeMs)):0;
  const ratio = Number.isFinite(aspectRatio)&&aspectRatio>=.5&&aspectRatio<=4 ? aspectRatio : 16/9;
  const label = valid ? drawingDescription(valid,cursor).summary : 'Invalid drawing';
  return <View testID="arrow-drawing-board" accessible accessibilityRole="image" accessibilityLabel={label}
    style={[s.stage,{aspectRatio:ratio}]}>
    {valid && Surface ? <Surface style={StyleSheet.absoluteFill} scenePacket={packet} cursorMs={cursor} pointerEvents="none" />
      : <Text style={s.note}>{valid?'Visual rendering requires the Android app. Use Read drawing for the text version.':'Drawing not available.'}</Text>}
  </View>;
}
/** Mount below (not inside) the aspect-ratio sketch/annotation viewport. */
export function DrawingDescription({scene,timeMs}:Pick<DrawingBoardProps,'scene'|'timeMs'>){
  const {colors}=useArrowTheme();
  const [open,setOpen]=useState(false);
  const valid=useMemo(()=>parseDrawingScene(scene),[scene]);
  const readout=open&&valid?drawingDescription(valid,timeMs):null;
  return <View style={{gap:5}}>
    <Pressable accessibilityRole="button" accessibilityState={{expanded:open}} onPress={()=>setOpen(x=>!x)}
      style={{minHeight:44,alignSelf:'flex-start',justifyContent:'center',paddingHorizontal:8}}>
      <Text style={{color:colors.accent,fontWeight:'600'}}>{open?'Hide drawing text':'Read drawing'}</Text>
    </Pressable>
    {open && (readout?.rows.length?readout.rows.map((r,i)=><Text
      key={r.id} selectable style={{color:colors.text}}>{i+1}. {r.text}</Text>):
      <Text style={{color:colors.muted}}>{valid?'No marks visible at this position.':'No drawing available.'}</Text>)}
  </View>;
}
const s=StyleSheet.create({
  stage:{width:'100%',backgroundColor:'#FFFCF7',borderRadius:12,overflow:'hidden',alignItems:'center',justifyContent:'center'},
  note:{color:'#203047',textAlign:'center',padding:12},
});
