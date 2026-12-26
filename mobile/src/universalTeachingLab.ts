// Original, bounded schematic lessons. Type-only import avoids runtime cycles.
// SI quantities are explicit where meaningful; drawn dimensions are not construction dimensions.
import {buildLaptop} from './universalLaptop.ts';
import type {Diagram} from './universalScience.ts';
import type {Vec3} from './universalScene.ts';
export const labLessonIds=['generator','windTurbine','circuit','water','induction','gears','lever','inclinedPlane','pulley','flightControls','simpleMachines','laptop'] as const;
export type LabLessonId=typeof labLessonIds[number];
export function isLabLesson(id:string):id is LabLessonId{return (labLessonIds as readonly string[]).includes(id);}
export const labEntries:Record<LabLessonId,{aliases:string[];title:[string,string]}>={
 laptop:{aliases:['laptop','notebook computer','portable computer','inside a laptop','laptop computer','लैपटॉप','लैपटाप'],title:['Inside a laptop','लैपटॉप के अंदर']},
 generator:{aliases:['generator','electric generator','ac generator','alternator','vidyut janitra','जनरेटर','विद्युत जनित्र'],title:['AC generator: mechanical to electrical','एसी जनित्र: यांत्रिक से विद्युत ऊर्जा']},
 windTurbine:{aliases:['wind turbine','windmill','pawan turbine','पवन टरबाइन','पवन चक्की'],title:['Wind turbine energy path','पवन टरबाइन में ऊर्जा का मार्ग']},
 circuit:{aliases:['basic circuit','simple circuit','series circuit','electric circuit','electrical circuit','bijli ka circuit','विद्युत परिपथ'],title:['A closed series circuit','बंद श्रेणी परिपथ']},
 water:{aliases:['water molecule','h2o','h₂o','paani ka molecule','पानी का अणु','जल अणु'],title:['Water: bent molecular geometry','जल की कोणीय आणविक संरचना']},
 induction:{aliases:['electromagnetic induction','magnetic induction','faraday law','faradays law','विद्युत चुंबकीय प्रेरण','विद्युतचुंबकीय प्रेरण'],title:['Induction: moving magnet and coil','प्रेरण: गतिशील चुम्बक और कुंडली']},
 gears:{aliases:['gears','meshing gears','pair of gears','gear pair','gear ratio','दो गियर','गियर'],title:['Two meshing gears','दो जुड़े हुए गियर']},
 lever:{aliases:['lever','first class lever','seesaw','सरल मशीन','उत्तोलक','लीवर'],title:['Simple machines: first-class lever','सरल मशीन: प्रथम श्रेणी उत्तोलक']},
 inclinedPlane:{aliases:['inclined plane','ramp','slope','inclined plane simple machine','ढलान','आनत तल'],title:['Simple machines: inclined plane','सरल मशीन: आनत तल']},
 pulley:{aliases:['fixed pulley','simple pulley','pulley','pulley machine','चरखी','स्थिर घिरनी'],title:['Simple machines: fixed pulley','सरल मशीन: स्थिर घिरनी']},
 simpleMachines:{aliases:['simple machines','simple machine','six simple machines','types of simple machines','छह सरल मशीनें','सरल मशीनें'],title:['The six simple machines','छह सरल मशीनें']},
 flightControls:{aliases:['civil aircraft controls','aircraft control surfaces','airplane controls','aircraft lift','aileron','flight controls','विमान के नियंत्रण','विमान की लिफ्ट'],title:['Civil aircraft: lift and control surfaces','यात्री विमान: लिफ्ट और नियंत्रण सतहें']},
};
const teal='#57CFB3',blue='#52A6DA',red='#D96869',gold='#F2BA55',metal='#8497A6',white='#E8EFF5',dark='#364A5D',copper='#CC8759';
export function buildLabLesson(d:Diagram,id:LabLessonId){
 const node=(id:string,name:string,shape:Parameters<Diagram['n']>[2],c:string,p:Vec3,s:Vec3,r:Vec3=[0,0,0],extra:Parameters<Diagram['n']>[4]={})=>d.n(id,name,shape,c,{position:p,scale:s,rotation:r,...extra});
 const bar=(id:string,name:string,c:string,p:Vec3,s:Vec3,parentId?:string)=>node(id,name,'box',c,p,s,[0,0,0],parentId?{parentId}:{});
 const ball=(id:string,name:string,c:string,p:Vec3,r:number)=>node(id,name,'sphere',c,p,[r,r,r]);
 const wire=(id:string,a:Vec3,b:Vec3)=>d.segment(id,'Conductor',a,b,copper,.13);
 switch(id){
 case 'laptop':buildLaptop(d);break;
 case 'water':{
  const half=52.25*Math.PI/180;
  ball('oxygen','Oxygen',red,[0,0,0],1.45);
  for(const [i,sign] of [[1,-1],[2,1]]){
   const p:Vec3=[sign*1.85*Math.sin(half),1.85*Math.cos(half),0];
   ball('h'+i,'Hydrogen '+i,white,p,.9);d.segment('oh'+i,'O–H bond',[0,0,0],p,metal,.25);
  }
  d.path('arc','H–O–H angle',Array.from({length:13},(_,i):Vec3=>{const a=half*(i/6-1);return [.96*Math.sin(a),.96*Math.cos(a),.04];}),gold,.047);
  d.step('Two hydrogen atoms each share a pair of electrons with oxygen. The red and white spheres represent atoms, not their actual surfaces.','दो हाइड्रोजन परमाणु ऑक्सीजन के साथ एक-एक इलेक्ट्रॉन युग्म साझा करते हैं। गोले परमाणुओं के प्रतीक हैं।',['oxygen','oh1','oh2']);
  d.step('Two bonds and two lone pairs surround oxygen. The nuclei form a bent shape with an H–O–H angle of about 104.5°, not a straight line.','ऑक्सीजन के चारों ओर दो बंध और दो एकाकी इलेक्ट्रॉन युग्म हैं। H–O–H कोण लगभग 104.5° है; तीनों नाभिक एक सीध में नहीं हैं।',['h1','arc6','oxygen','h2']);
  d.step('Oxygen attracts shared electrons more strongly. The two O–H bond polarities do not cancel in this bent geometry; the oxygen end is partially negative.','ऑक्सीजन साझा इलेक्ट्रॉनों को अधिक खींचता है। कोणीय आकार में दोनों बंधों की ध्रुवताएँ नहीं कटतीं; ऑक्सीजन वाला सिरा आंशिक ऋणात्मक है।',['oxygen','h1','h2']);break;
 }
 case 'circuit':{
  // Planar loop. The cell's longer plate is the positive terminal at the top left.
  bar('positive','Positive cell plate',red,[-2,.35,0],[.95,.12,.32]);bar('negative','Negative cell plate',blue,[-2,-.35,0],[.52,.12,.32]);
  wire('leftTop',[-2,.35,0],[-2,1.45,0]);wire('topA',[-2,1.45,0],[-.75,1.45,0]);wire('topB',[.75,1.45,0],[2,1.45,0]);wire('right',[2,1.45,0],[2,-1.45,0]);wire('bottom',[2,-1.45,0],[-2,-1.45,0]);wire('leftBottom',[-2,-1.45,0],[-2,-.35,0]);
  bar('resistor','Ideal 6 ohm resistor',gold,[0,1.45,0],[1.5,.42,.45]);
  ball('chargeMarker','Conventional current direction marker',teal,[-2,.35,.26],.28);
  d.step('The positive terminal is the longer plate. The cell drives conventional current around the closed external path toward its negative terminal.','लंबी पट्टी धन सिरा है। सेल बाहर के बंद रास्ते में धन से ऋण सिरे की ओर परंपरागत धारा चलाता है।',['positive','negative','chargeMarker']);
  d.step('For an ideal 3 V cell and a 6 Ω resistor, I = V/R = 0.5 A. The same steady current passes each section of this one-loop circuit.','आदर्श 3 V सेल और 6 Ω प्रतिरोध के लिए I = V/R = 0.5 A है। एकल लूप के हर भाग में स्थिर धारा समान है।',['resistor','topA','bottom']);
  d.step('The resistor transfers electrical energy into heat: P = VI = 1.5 W. The marker indicates direction, not the speed of electrons or energy transfer.','प्रतिरोध विद्युत ऊर्जा को ऊष्मा में बदलता है: P = VI = 1.5 W। बिंदु दिशा दिखाता है, इलेक्ट्रॉन या ऊर्जा की गति नहीं।',['resistor','chargeMarker']);break;
 }
 case 'induction':{
  node('coil','Fixed coil','spring',copper,[0,0,0],[1.9,1.5,1.9],[0,0,-90],{turns:8});
  bar('movingMagnet','Moving bar magnet: north half',red,[-3.35,0,0],[1,.6,.65]);bar('south','South half',blue,[-1,0,0],[1,.6,.65],'movingMagnet');
  node('gauge','Zero-centre meter','cylinder',dark,[0,-2,.0],[2.4,.25,2.4],[90,0,0]);
  node('needle','Induced response pointer pivot','sphere',gold,[0,-2,.22],[.18,.18,.18]);bar('arm','Pointer',gold,[0,.4,0],[.08,.8,.1],'needle');
  wire('leadLeft',[-.75,-.8,0],[-.75,-1.25,0]);wire('leadRight',[.75,-.8,0],[.75,-1.25,0]);
  d.step('Move a magnet toward the stationary coil: the magnetic flux linking its turns changes. The pointer shows a qualitative induced response.','चुम्बक को स्थिर कुंडली की ओर लाने से उसके फेरों से जुड़ा चुंबकीय फ्लक्स बदलता है। सूचक प्रेरित प्रभाव का सांकेतिक मान दिखाता है।',['movingMagnet','coil','needle']);
  d.step('Faraday’s law is ε = −N dΦ/dt. At the turning point the magnet is momentarily still: the rate of flux change and the ideal induced voltage are zero.','फैराडे का नियम ε = −N dΦ/dt है। दिशा बदलने के क्षण में चुम्बक रुकता है, इसलिए फ्लक्स के बदलने की दर और आदर्श प्रेरित वोल्टेज शून्य हैं।',['coil','needle','arm']);
  d.step('Withdraw the magnet and the deflection reverses. The minus sign is Lenz’s law: induced current opposes the change in flux, not the flux itself.','चुम्बक को दूर करने पर सूचक उलटी ओर झुकता है। लेंज़ के नियम के अनुसार धारा फ्लक्स के परिवर्तन का विरोध करती है, स्वयं फ्लक्स का नहीं।',['movingMagnet','needle']);break;
 }
 case 'generator':{
  bar('north','North field pole',red,[-2.45,0,0],[.7,2.3,1.4]);bar('south','South field pole',blue,[2.45,0,0],[.7,2.3,1.4]);
  node('rotor','Mechanical input shaft','cylinder',metal,[0,0,0],[.22,4.2,.22],[0,0,0],{spin:[0,60,0]});
  bar('loopL','Coil side A',copper,[-1.12,0,0],[.12,2,.12],'rotor');bar('loopR','Coil side B',copper,[1.12,0,0],[.12,2,.12],'rotor');
  for(const v of [-1,1])bar(v<0?'loopBottom':'loopTop','End of rotating coil',copper,[0,v,0],[2.36,.12,.12],'rotor');
  for(const v of [1,2])node('ring'+v,'Slip ring '+v,'torus',gold,[0,-1.25-.32*v,0],[.6,.14,.6],[0,0,0],{parentId:'rotor'});
  bar('brush1','Stationary brush A',dark,[.42,-1.57,0],[.3,.13,.15]);bar('brush2','Stationary brush B',dark,[-.42,-1.89,0],[.3,.13,.15]);
  d.arrow('field','Field direction',[-1.9,1.8,0],[1.9,1.8,0],teal);
  d.step('Mechanical work rotates a conducting loop between the field poles. The teal arrow shows the direction of the field across the air gap.','यांत्रिक कार्य कुंडली को चुंबकीय ध्रुवों के बीच घुमाता है। हरा तीर वायु-अंतराल में क्षेत्र की दिशा दिखाता है।',['rotor','north','south','field']);
  d.step('As the loop turns, the angle between its normal and the field changes. The changing flux induces voltage; a closed external circuit would allow current.','कुंडली घूमने से उसके अभिलंब और क्षेत्र का कोण बदलता है। बदलता फ्लक्स वोल्टेज प्रेरित करता है; बाहरी परिपथ बंद हो तो धारा बहती है।',['loopL','loopR','loopTop']);
  d.step('After half a turn the voltage reverses polarity. Two slip rings keep separate connections to the loop ends; they do not rectify the alternating voltage.','आधा चक्कर बाद वोल्टेज की ध्रुवता उलटती है। दो स्लिप रिंग दोनों सिरों का अलग संपर्क बनाए रखती हैं; वे एसी को डीसी नहीं बनातीं।',['ring1','ring2','brush1','brush2']);break;
 }
 case 'windTurbine':{
  bar('foundation','Foundation',dark,[0,-2.5,0],[2.8,.35,2.2]);node('tower','Tower','cone',metal,[0,-.2,0],[.52,4.5,.52]);
  bar('nacelle','Nacelle',white,[0,2.05,0],[2.05,.72,.78]);
  node('hub','Wind rotor hub','sphere',gold,[1.15,2.05,0],[.49,.49,.49],[0,0,0],{spin:[56,0,0]});
  for(let i=0;i<3;i++){const a=i*2*Math.PI/3;node('blade'+i,'Blade '+(i+1),'airfoil',teal,[0,1.09*Math.cos(a),1.09*Math.sin(a)],[.32,2.18,.24],[120*i,0,0],{parentId:'hub'});}
  node('shaft','Rotor shaft','cylinder',copper,[.35,2.05,0],[.13,1.45,.13],[0,0,-90]);node('generatorCase','Generator inside nacelle','cylinder',blue,[-.51,2.05,0],[.57,.75,.57],[0,0,-90]);d.nodes.find(n=>n.id==='nacelle')!.opacity=.28;
  d.arrow('wind','Wind direction',[4,1,0],[2,1,0],blue);
  d.step('Moving air carries kinetic energy. Forces on the three blades turn the rotor and transfer some of that energy into rotation.','चलती हवा में गतिज ऊर्जा होती है। तीनों ब्लेड पर लगने वाले बल रोटर को घुमाकर उस ऊर्जा का कुछ भाग घूर्णन में बदलते हैं।',['wind','blade0','blade1','blade2','hub']);
  d.step('The shaft transfers torque to the generator in the nacelle. This shows a direct-drive energy path, not every turbine’s gearbox arrangement.','शाफ्ट नैसेल में लगे जनित्र तक आघूर्ण पहुँचाता है। यह सीधी-ड्राइव व्यवस्था है; हर टरबाइन में ऐसी ही व्यवस्था नहीं होती।',['shaft','generatorCase','nacelle']);
  d.step('Available wind power is proportional to swept area and to wind speed cubed. Not all incoming wind energy can be extracted.','उपलब्ध पवन शक्ति घिरे क्षेत्रफल और हवा की चाल के घन के समानुपाती है। हवा की सारी ऊर्जा निकाली नहीं जा सकती।',['blade0','hub','wind']);break;
 }
 case 'gears':{
  // Same diameter = same module and tooth count. Native gear mesh is a fixed pattern.
  for(const [i,x,deg] of [[1,-1,42],[2,1,-42]]){
   node('gear'+i,'Equal-size external gear '+i,'gear',i===1?gold:teal,[x,0,0],[2.12,.35,2.12],[90,0,i===1?0:15],{spin:[0,0,deg]});
   node('pin'+i,'Rotation witness mark','sphere',i===1?red:white,[0,0.23,.71],[.21,.21,.21],[0,0,0],{parentId:'gear'+i});
  }
  d.step('The two external gears have the same number of teeth. At the contact, one wheel pushes the next in the opposite rotational direction.','दोनों बाहरी गियर में बराबर दाँत हैं। संपर्क पर एक पहिया दूसरे को विपरीत घूर्णन दिशा में चलाता है।',['gear1','gear2']);
  d.step('The coloured marks turn through equal angles in opposite directions: this is an ideal 1:1 pair. More teeth on the output would reduce its speed.','रंगीन चिह्न बराबर कोण से विपरीत दिशाओं में घूमते हैं: यह आदर्श 1:1 जोड़ी है। निर्गम पर अधिक दाँत हों तो चाल घटेगी।',['pin1','pin2']);
  d.step('For meshing external gears, ω₂/ω₁ = −N₁/N₂, where N is the tooth count. This diagram does not calculate tooth forces or friction.','जुड़े बाहरी गियर में ω₂/ω₁ = −N₁/N₂ है। N दाँतों की संख्या है। यह चित्र घर्षण या दाँतों का बल नहीं निकालता।',['gear1','gear2']);break;
 }
 case 'lever':{
  node('fulcrum','Fixed fulcrum','pyramid',metal,[0,-.72,0],[1.12,1.45,.88]);
  node('pivot','Lever pivot','sphere',copper,[0,0,0],[.28,.28,.28]);bar('beam','Rigid lever beam',teal,[-1,0,0],[6,.18,.55],'pivot');
  bar('load','Load',gold,[1.65,.36,0],[.5,.54,.49],'pivot');
  d.arrow('effort','Applied effort',[-3.3,1.6,0],[-3.3,.48,0],red);
  d.step('The fulcrum is between the effort and the load. Applying a downward effort on the long left arm raises the short right arm.','टेक, प्रयास और भार के बीच है। बाईं लंबी भुजा पर नीचे की ओर प्रयास लगाने से दाईं छोटी भुजा उठती है।',['fulcrum','effort','load']);
  d.step('For an ideal horizontal lever in balance, effort × effort arm = load × load arm. Here the effort arm is twice the load arm.','संतुलित आदर्श क्षैतिज उत्तोलक में प्रयास × प्रयास भुजा = भार × भार भुजा। यहाँ प्रयास भुजा भार भुजा की दुगुनी है।',['beam','pivot','load']);
  d.step('At these positions, balancing a 20 N load takes 10 N of effort. The effort end moves twice as far: the lever trades distance for force, not free energy.','इन स्थानों पर 20 N भार को संतुलित करने के लिए 10 N प्रयास चाहिए। प्रयास वाला सिरा दुगुनी दूरी चलता है; ऊर्जा मुफ्त नहीं मिलती।',['pivot','effort','load']);break;
 }
 case 'inclinedPlane':{
  const a:Vec3=[-2,-1,0],b:Vec3=[2,2,0],angle=Math.atan2(3,4)*180/Math.PI;
  node('ramp','Ramp surface','box',teal,[0,.5,0],[5,.13,1.25],[0,0,angle]);
  d.segment('rise','Vertical rise',[2,-1,0],b,gold,.09);d.segment('run','Horizontal run',a,[2,-1,0],metal,.09);
  node('block','Sliding load','box',blue,[-2.20,-.73,0],[.48,.54,.5],[0,0,angle]);
  d.step('The slope forms a 3–4–5 right triangle. To gain 3 units of height the load travels 5 units along the ramp.','ढलान 3–4–5 समकोण त्रिभुज बनाती है। 3 इकाई ऊँचाई पाने के लिए भार ढलान पर 5 इकाई चलता है।',['ramp','rise','run']);
  d.step('On an ideal frictionless ramp at constant speed, the upward force along the ramp is weight × 3/5. The longer path reduces the force, not the work.','आदर्श घर्षणरहित ढलान पर स्थिर चाल से ऊपर चढ़ाने के लिए ढलान के समानांतर बल भार का 3/5 है। लंबा पथ बल घटाता है, कार्य नहीं।',['block','ramp','rise']);break;
 }
 case 'pulley':{
  bar('support','Fixed overhead support',dark,[0,2,0],[3.5,.18,.9]);bar('hook','Sheave hanger',metal,[0,1.47,-.32],[.18,.99,.18]);
  node('wheel','Sheave','torus',gold,[0,1,0],[1.8,.24,1.8],[90,0,0]);node('pin','Sheave mark','sphere',red,[.65, .19,0],[.16,.16,.16],[0,0,0],{parentId:'wheel'});
  // Fixed lines below the wheel with variable visible lower lengths represented by moving tails.
  d.segment('leftRope','Rope to load',[-.88,1,0],[-.88,-.07,0],copper,.085);d.segment('rightRope','Rope to hand',[.88,1,0],[.88,-.07,0],copper,.085);
  d.path('crown','Rope over sheave',Array.from({length:13},(_,i):Vec3=>[.88*Math.cos(Math.PI*i/12),1+.88*Math.sin(Math.PI*i/12),0]),copper,.085);
  bar('load','Load',teal,[-.88,-.73,0],[.72,.6,.54]);bar('loadTail','Load-side rope tail',copper,[0,.98,0],[.083,1.36,.083],'load');
  bar('handle','Effort handle',red,[.88,-.73,0],[.55,.13,.24]);bar('effortTail','Effort-side rope tail',copper,[0,.85,0],[.083,1.57,.083],'handle');
  d.step('The axle is fixed. Pulling one end of the rope down lifts the load at the other end by the same distance.','धुरी स्थिर है। रस्सी का एक सिरा नीचे खींचने पर दूसरा सिरा और भार उतनी ही दूरी ऊपर जाते हैं।',['support','wheel','handle','load']);
  d.step('Only one rope segment supports the load, so an ideal fixed pulley changes force direction but has mechanical advantage 1. Friction and acceleration are omitted.','भार को रस्सी का एक भाग संभालता है। इसलिए आदर्श स्थिर घिरनी बल की दिशा बदलती है, यांत्रिक लाभ 1 है। घर्षण और त्वरण नहीं दिखाए गए हैं।',['leftRope','loadTail','load']);break;
 }
 case 'simpleMachines':{
  // A 3×2 gallery: each highlighted object shows a different mechanical principle.
  node('leverSupport','Lever fulcrum','pyramid',metal,[-4,1.7,0],[.73,.85,.62]);node('leverBeam','Lever beam','box',teal,[-4,2.25,0],[2.65,.16,.44],[0,0,9]);
  node('wheel','Wheel','cylinder',blue,[0,2,0],[1.76,.24,1.76],[90,0,0],{spin:[0,0,24]});node('axle','Axle','cylinder',gold,[0,0,0],[.38,1.28,.38],[0,0,0],{parentId:'wheel'});
  node('rimMark','Rim mark','sphere',white,[.68,.14,0],[.15,.15,.15],[0,0,0],{parentId:'wheel'});
  node('pulleyWheel','Fixed pulley wheel','torus',gold,[4,2.25,0],[1.43,.25,1.43],[90,0,0]);d.segment('pulleyStrand','Pulley rope',[3.31,2.25,0],[3.31,1.05,0],copper,.08);d.segment('pullEnd','Effort rope',[4.69,2.25,0],[4.69,1.1,0],copper,.08);d.path('wrap','Rope on sheave',Array.from({length:10},(_,i):Vec3=>[4+.69*Math.cos(Math.PI*i/9),2.25+.69*Math.sin(Math.PI*i/9),0]),copper,.08);bar('pulleyWeight','Suspended load',teal,[3.31,.9,0],[.42,.32,.37]);
  node('incline','Inclined ramp','box',blue,[-4,-1.65,0],[2.75,.15,.74],[0,0,26]);bar('rampFoot','Ramp baseline',metal,[-4,-2.29,0],[2.45,.09,.35]);d.segment('rampHeight','Ramp rise',[-2.8,-2.29,0],[-2.8,-1.05,0],metal,.09);
  // The two opposed slopes meet at the thin lower edge; these are faces, not a cutting tool.
  node('wedgeFaceL','Wedge inclined face A','box',gold,[-.26,-1.65,0],[.11,1.55,.71],[0,0,20]);node('wedgeFaceR','Wedge inclined face B','box',gold,[.26,-1.65,0],[.11,1.55,.71],[0,0,-20]);bar('wedgeTop','Wedge broad end',gold,[0,-.92,0],[1.03,.11,.71]);
  node('screwCore','Thread axis','cylinder',metal,[4,-1.65,0],[.59,1.8,.59],[0,0,0],{spin:[0,28,0]});node('screwThread','Helical thread guide','spring',copper,[0,0,0],[1.00,1.5,1.00],[0,0,0],{turns:4,parentId:'screwCore'});bar('screwHead','Screw head',metal,[0,.95,0],[1.15,.21,.55],'screwCore');
  d.step('A lever turns around a fulcrum. A longer effort arm gives a larger torque for the same perpendicular force.','उत्तोलक एक टेक के चारों ओर घूमता है। समान लंबवत बल पर लंबी प्रयास भुजा अधिक आघूर्ण देती है।',['leverSupport','leverBeam']);
  d.step('A wheel and an axle rotate together. An effort applied at the larger radius creates more torque than the same effort at the smaller radius.','पहिया और धुरी साथ घूमते हैं। बड़ी त्रिज्या पर समान प्रयास छोटी त्रिज्या से अधिक आघूर्ण देता है।',['wheel','axle','rimMark']);
  d.step('A fixed pulley changes the direction of the pull. With just one supporting strand its ideal mechanical advantage is one.','स्थिर घिरनी खिंचाव की दिशा बदलती है। भार को थामने वाली केवल एक रस्सी होने पर आदर्श यांत्रिक लाभ एक है।',['pulleyWheel','pulleyStrand','pulleyWeight']);
  d.step('An inclined plane reaches a given height over a longer path. Ignoring friction, the force needed along the ramp is smaller than the lifted weight.','आनत तल लंबा रास्ता लेकर ऊँचाई तक पहुँचाता है। घर्षण न हो तो ढलान पर चढ़ाने के लिए भार से कम बल चाहिए।',['incline','rampHeight','rampFoot']);
  d.step('A moving wedge has inclined faces. Pushing its broad end forward can produce sideways forces on materials touching its faces.','कीलनुमा वेज के तल ढलवाँ हैं। चौड़े सिरे को आगे धकेलने पर इसके तलों के संपर्क में पदार्थों पर बगल की ओर बल लग सकते हैं।',['wedgeFaceL','wedgeFaceR','wedgeTop']);
  d.step('A screw is an inclined plane wrapped around a cylinder. For a single-start thread in a matching nut, one full turn advances by one pitch. The exposed helix here marks the path only.','पेंच में सिलिंडर के चारों ओर लिपटा आनत तल होता है। मिलती चूड़ी में एकल-आरंभ पेंच का एक चक्कर एक पिच आगे बढ़ाता है। यहाँ कुंडली केवल पथ दिखाती है।',['screwCore','screwThread','screwHead']);break;
 }
 case 'flightControls':{
  node('fuselage','Civil aircraft fuselage','fairing',metal,[0,0,0],[6.3,.7,.86]);node('nose','Rounded nose','sphere',white,[2.64,0,0],[1.14,.6,.72]);
  for(const [key,sgn] of [['left',-1],['right',1]] as const){
   bar(key+'Wing',key+' main wing',white,[.1,0,sgn*1.86],[1.65,.13,3.31]);
   node(key+'Aileron',key+' aileron hinge','sphere',gold,[-.74,.0,sgn*2.72],[.13,.13,.13]);
   bar(key+'Tab',key+' aileron',gold,[-.24,0,0],[.48,.12,1.18],key+'Aileron');
   bar(key+'Tail',key+' tailplane',white,[-2.42,.12,sgn*.78],[.74,.11,1.54]);
   node(key+'Elevator',key+' elevator hinge','sphere',teal,[-2.81,.12,sgn*.80],[.12,.12,.12]);
   bar(key+'ElevatorTab',key+' elevator',teal,[-.18,0,0],[.35,.12,1.35],key+'Elevator');
  }
  bar('fin','Fixed vertical fin',metal,[-2.49,.63,0],[.74,1.2,.10]);
  node('rudder','Rudder hinge','sphere',blue,[-2.88,.70,0],[.12,.12,.12]);bar('rudderTab','Rudder',blue,[-.19,0,0],[.36,1,.14],'rudder');
  d.arrow('lift','Lift direction',[.1,.25,1.5],[.1,1.8,1.5],teal);
  d.step('In level flight the wings produce most of the lift. The arrow is the approximate upward lift direction here; lift acts perpendicular to the relative airflow.','समतल उड़ान में मुख्य लिफ्ट पंख देते हैं। यहाँ तीर ऊपर की अनुमानित दिशा दिखाता है; लिफ्ट सापेक्ष वायु प्रवाह पर लंबवत होती है।',['leftWing','rightWing','lift']);
  d.step('The gold ailerons deflect in opposite directions. The difference in wing lift produces roll about the aircraft’s lengthwise axis.','सुनहरे ऐलरॉन विपरीत दिशाओं में मुड़ते हैं। दोनों पंखों की लिफ्ट में अंतर से विमान अपने अनुदैर्ध्य अक्ष पर रोल करता है।',['leftTab','rightTab']);
  d.step('The teal elevators move together and control pitch. The blue rudder swings sideways and controls yaw. Motions are exaggerated, not a flight simulation.','हरे एलिवेटर एक साथ मुड़कर पिच नियंत्रित करते हैं। नीला रडर दाएँ-बाएँ मुड़कर यॉ नियंत्रित करता है। ये बढ़ाकर दिखाए गए संकेत हैं, उड़ान सिमुलेशन नहीं।',['leftElevatorTab','rightElevatorTab','rudderTab']);break;
 }
 }
}
