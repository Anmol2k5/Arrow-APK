"""Optional independent interoperability check, e.g. blender -b -P THIS -- DIR.

Reads only the known Arrow-generated, offline educational GLBs; no downloads,
scripts or export. The optional small, pinned CC0 catalog rig is also checked. Does not validate the Android GPU path.
"""
from pathlib import Path
import sys
import bpy

root = Path(sys.argv[sys.argv.index('--')+1])
files = ['airplane', 'jetEngine', 'power', 'attention', 'solar', 'fourStroke', 'heart', 'motor',
         'parabola','wave','pendulum','refraction','vectors','lattice','molecule','surface',
         'assembly-clock','assembly-hoist-counter','assembly-pedal','assembly-lift-counter',
         'assembly-suspension-rail','assembly-submersible','assembly-truss-deck','assembly-wind-gear-pump']
for scene in files:
    bpy.ops.wm.read_factory_settings(use_empty=True)
    if bpy.ops.import_scene.gltf(filepath=str(root / (scene+'.glb'))) != {'FINISHED'}:
        raise AssertionError('GLB import failed: '+scene)
    meshes = [o for o in bpy.context.scene.objects if o.type == 'MESH']
    if len(meshes) < 5 or not all(o.data.vertices and o.data.polygons for o in meshes):
        raise AssertionError('No real mesh geometry: '+scene)
    if not any(o.data.materials for o in meshes):
        raise AssertionError('No assigned materials: '+scene)
    print('Independent Blender', bpy.app.version_string, scene,
          len(meshes), 'mesh objects;', len(bpy.data.materials), 'materials')

# Check actual bone/weight deformation, not just the presence of animation metadata.
rig_path=Path(__file__).resolve().parents[2]/"mobile/modules/arrow-drawing-board/android/src/main/assets/catalog/joint-animation.gltf"
bpy.ops.wm.read_factory_settings(use_empty=True)
if bpy.ops.import_scene.gltf(filepath=str(rig_path))!={'FINISHED'}:
    raise AssertionError("rig import")
arm=next(o for o in bpy.context.scene.objects if o.type=='ARMATURE')
mesh=next(o for o in bpy.context.scene.objects if o.type=='MESH')
assert len(arm.data.bones)==2 and arm.animation_data.action is not None
def verts_at(frame):
    bpy.context.scene.frame_set(frame)
    obj=mesh.evaluated_get(bpy.context.evaluated_depsgraph_get()); geo=obj.to_mesh()
    try: return [obj.matrix_world@v.co for v in geo.vertices]
    finally: obj.to_mesh_clear()
rest=verts_at(0);bent=verts_at(28)
delta=max((x-y).length for x,y in zip(rest,bent))
assert delta>.1 and any((x-y).length<.001 for x,y in zip(rest,bent))
print("Independent Blender rig: 2 bones; fixed base + deformed tip; max displacement",delta)
