// An original illustrative laptop. All parts use the same editable scene graph
// as ordinary user-created models; no asset/network dependency or desktop code.
import type {Diagram} from './universalScience.ts';
import type {UniversalShape,Vec3} from './universalScene.ts';
export function buildLaptop(d:Diagram){
 const graphite='#44515E',metal='#A8B9C8',black='#24323D',screen='#6BB8C6',amber='#F0BA64',green='#4CA17E';
 const add=(id:string,name:string,shape:UniversalShape,color:string,position:Vec3,scale:Vec3,parentId?:string,rotation:Vec3=[0,0,0],spin?:Vec3)=>
  d.n(id,name,shape,color,{position,scale,rotation,...(parentId?{parentId}:{}),...(spin?{spin}:{})});
 const base=add('base','Base chassis','box',metal,[0,0,0],[5.8,.12,3.65]);
 const deck=add('keyboardDeck','Removable keyboard deck','box',graphite,[0,.30,0],[5.73,.10,3.57],base);
 const lid=add('lidHinge','Lid hinge','box',black,[0,.48,-1.64],[4.65,.13,.16],base,[-12,0,0]);
 const bezel=add('bezel','Display bezel','box',graphite,[0,1.54,0],[5.66,3.1,.13],lid);
 add('display','Display panel','box',screen,[0,0,.08],[5.35,2.76,.04],bezel);
 add('webcam','Webcam lens','lens',black,[0,1.46,.09],[.09,.04,.09],bezel,[90,0,0]);
 // A schematic on the display keeps the orientation visible when orbiting.
 add('window','Application window','box','#DDEEEF',[-.43,.08,.115],[3.73,1.96,.025],bezel);
 add('titleBar','Title bar','box','#366991',[-.43,.91,.136],[3.72,.24,.022],bezel);
 for(let i=0;i<3;i++)add('line'+i,'Screen line '+(i+1),'box',i===1?screen:metal,[-.73+.14*i,.48-i*.41,.14],[2.57-.3*i,.10,.02],bezel);
 for(let row=0;row<4;row++)for(let col=0;col<10;col++)add('key'+row+'c'+col,'Keyboard row '+(row+1)+' key '+(col+1),'box',black,[-2.25+col*.50,.093,-1.03+row*.36],[.43,.077,.29],deck);
 add('spacebar','Space bar','box',black,[0,.093,.40],[2.22,.077,.25],deck);
 add('touchpad','Touchpad','box',metal,[0,.061,1.09],[1.85,.028,.75],deck);
 const board=add('board','System board','box',green,[0,.095,-.51],[4.48,.055,1.57],base);
 add('cpu','CPU','box',metal,[-.94,.067,-.09],[.71,.07,.64],board);
 const ram=add('ram','RAM module','box','#398369',[.21,.07,.16],[1.07,.04,.58],board);
 for(let i=0;i<4;i++)add('dram'+i,'Memory chip '+(i+1),'box',black,[-.39+i*.255,.045,-.02],[.17,.055,.30],ram);
 add('ssd','Solid-state drive','box','#346EAD',[1.35,.065,.17],[.53,.058,.98],board);
 add('battery','Battery pack','box',black,[0,.13,.98],[4.5,.12,1.13],base);
 const fan=add('fan','Cooling fan rotor','cylinder',black,[-1.83,.16,-.83],[.21,.085,.21],base,[0,0,0],[0,85,0]);
 for(let i=0;i<6;i++){const t=i*Math.PI/3;add('blade'+i,'Cooling blade '+(i+1),'box',metal,[.26*Math.cos(t),0,.26*Math.sin(t)],[.37,.056,.11],fan,[0,-i*60+16,0]);}
 add('power','Status light','sphere',amber,[2.66,.18,1.82],[.075,.045,.035],base);
 d.step('The keyboard and touchpad supply input. Move the hinged lid to see that the display, bezel and webcam belong to one assembly.','कीबोर्ड और टचपैड इनपुट देते हैं। ढक्कन घुमाने पर डिस्प्ले, उसका फ्रेम और वेबकैम एक साथ चलते हैं।',['keyboardDeck','touchpad','lidHinge','display']);
 d.step('Choose Show laptop internals to lift the keyboard deck out of view. The CPU runs instructions using working data in RAM. The SSD retains files when power is off. The arrangement is illustrative.','अंदर देखने के लिए Show laptop internals चुनें। सीपीयू रैम के कार्यशील डेटा से निर्देश चलाता है। बिजली बंद होने पर भी एसएसडी फ़ाइलें रखता है। यह सांकेतिक विन्यास है।',['cpu','ram','ssd']);
 d.step('The battery supplies energy and the fan helps move heat away from working components. Hide the internals again to return to the assembled laptop.','बैटरी ऊर्जा देती है और पंखा घटकों की गर्मी बाहर ले जाने में मदद करता है। पूरा लैपटॉप देखने के लिए ऊपरी आवरण वापस दिखाएँ।',['fan','battery','display']);
}
