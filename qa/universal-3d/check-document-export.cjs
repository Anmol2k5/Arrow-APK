// Independently verify the synthetic native DocumentsUI outputs, never user-selected files.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
async function check(dir,validator){
  function bytes(ext){const filename=path.join(dir,'Arrow-scene.'+ext);assert.ok(fs.statSync(filename).size<=5_000_000);return fs.readFileSync(filename);}
  const scene=JSON.parse(bytes('json').toString('utf8'));
  assert.equal(scene.version,1);assert.equal(scene.title,'Passenger aeroplane');assert.ok(scene.nodes.length>5);
  const added=scene.nodes.filter(n=>n.id==='box-new1');
  assert.equal(added.length,1);assert.equal(added[0].name,'blue box 1');assert.equal(added[0].shape,'box');
  assert.equal(added[0].color.toUpperCase(),'#5B9BFF');
  const glb=bytes('glb');assert.equal(glb.toString('ascii',0,4),'glTF');assert.equal(glb.readUInt32LE(4),2);assert.equal(glb.readUInt32LE(8),glb.length);
  assert.equal(glb.readUInt32LE(16),0x4e4f534a);
  const packet=JSON.parse(glb.toString('utf8',20,20+glb.readUInt32LE(12)));
  assert.equal(packet.scenes[packet.scene].name,scene.title);
  assert.ok(packet.nodes.some(n=>n.name==='box-new1'));
  const mesh=packet.nodes.find(n=>n.name==='#mesh:box-new1');assert.ok(mesh&&packet.meshes[mesh.mesh].primitives.length);
  const data=await validator.validateBytes(new Uint8Array(glb),{format:'glb',maxIssues:30,
    externalResourceFunction:async()=>{throw new Error('no external resources permitted')}});
  assert.equal(data.issues.numErrors,0);assert.equal(data.issues.numWarnings,0);
  console.log('JSON + independently validated GLB contain the synthetic blue-box edit; verifier '+data.validatorVersion+'.');
}
if(require.main===module)check(process.argv[2],require(process.argv[3])).catch(e=>{console.error(e.message);process.exitCode=1;});
module.exports={check};
