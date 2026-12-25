/** Host-only: route real requests through the product's offline composer and use
 * the exact same JSON/mesh/GLB path as the Android renderer. No credentials. */
import {writeFileSync} from 'node:fs';
import {join} from 'node:path';
import {planSceneRequest,decodeScenePlan,proceduralSceneForPrompt} from '../../mobile/src/universalPlanner.ts';
import {drawingExamples} from '../../mobile/src/drawingScene.ts';
import {revolveSketchProfile,sketchToRelief} from '../../mobile/src/sketchRelief.ts';
for(const [index,drawing] of drawingExamples.entries()){
 // Numerical contours from the actual authored diagrams → product scene converter,
 // then native mesh preparation, pixels, object IDs and guarded GLB round-trip.
 const result=sketchToRelief(drawing,96);
 writeFileSync(join(process.argv[2],'UserRelief'+index+'.json'),JSON.stringify(result.scene),{flag:'wx'});
}
const side={version:1,title:'Test outline',elements:[{id:'side',kind:'stroke',color:'teal',
 points:[[.59,.8],[.72,.7],[.67,.45],[.57,.37],[.60,.24]],durationMs:900,startMs:0}]};
writeFileSync(join(process.argv[2],'UserTurnedProfile.json'),JSON.stringify(revolveSketchProfile(side,96,'side')),{flag:'wx'});
const examples={
 TeachingStack:'stack of a large red block, two small blue spheres and a silver cone',
 TeachingRow:'row of a large red block, two small blue spheres and a silver cone',
 TeachingRing:'circle of a large red block, two small blue spheres and a silver cone',

 TurnedVase:'purple tall vase with a narrow neck', GlassGoblet:'gold slender goblet with a flared rim',
 Helicopter:'civilian helicopter', PassengerCar:'passenger car', Motorbike:'motorcycle',
 RoadBike:'bicycle', RobotCamera:'robot carrying a camera', GabledHouse:'house',
 WindTurbine:'wind turbine', Generator:'electric generator', Board:'computer motherboard',
 Water:'water molecule', CameraTripod:'camera on a tripod', Telescope:'telescope',
 Rover:'six-wheeled green rover carrying a telescope and a solar panel',
 MuseumRocket:'museum rocket',
 RailwayBridge:'miniature suspension railway bridge',
 TrussBridge:'pedestrian truss bridge',
 CounterHoist:'counterweighted hoist',
 Elevator:'working elevator',
 Clock:'mechanical clock',
 Cycle:'bicycle gearbox',
 ResearchPod:'ocean research submersible',
 WindGearPump:'wind turbine driving a gearbox driving a water pump',
};
for(const [file,request] of Object.entries(examples)){
 const scene=proceduralSceneForPrompt(request,96);
 if(!scene)throw Error('Offline product rejected acceptance fixture: '+file);
 writeFileSync(join(process.argv[2],file+'.json'),JSON.stringify(scene),{flag:'wx'});
}

// A novel provider-style numeric section; exercise the real decoder, not raw OBJ/glTF.
const key=decodeScenePlan(JSON.stringify({title:'Keycap cross-section',parts:[
 {id:'key',name:'Angled keycap',shape:'extrusion',profile:[[-.5,-.4],[.5,-.4],[.37,.32],[-.22,.48],[-.43,.32]],
  color:'#A9CEE0',p:[0,0,0],s:[2.2,1,1.25],finish:'matte'}]}),planSceneRequest({idea:'Make an angled keycap'}));
if(!key.scene)throw Error('Valid convex profile rejected');
writeFileSync(join(process.argv[2],'ConvexKeycap.json'),JSON.stringify({...key.scene,id:'profileKeycap'}),{flag:'wx'});
