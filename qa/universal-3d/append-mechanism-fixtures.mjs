/** Host-only: route real requests through the product's offline composer and use
 * the exact same JSON/mesh/GLB path as the Android renderer. No credentials. */
import {writeFileSync} from 'node:fs';
import {join} from 'node:path';
import {proceduralSceneForPrompt} from '../../mobile/src/universalPlanner.ts';
const examples={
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
