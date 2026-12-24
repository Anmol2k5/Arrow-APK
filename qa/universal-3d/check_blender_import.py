"""Optional independent interoperability check, e.g. blender -b -P THIS -- DIR.

Reads only the known Arrow-generated, offline educational GLBs; no downloads,
scripts, export, or third-party assets. Does not validate the Android GPU path.
"""
from pathlib import Path
import sys
import bpy

root = Path(sys.argv[sys.argv.index('--')+1])
files = ['airplane', 'jetEngine', 'power', 'attention', 'solar', 'fourStroke', 'heart', 'motor',
         'parabola','wave','pendulum','refraction','vectors','lattice','molecule','surface']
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
