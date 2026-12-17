"""Run via Blender 4.2 --background --factory-startup --python tools/render_library.py."""
import bpy as b, math, pathlib, mathutils
V=mathutils.Vector
root=pathlib.Path(__file__).resolve().parents[1]/'app/src/main'
for path in sorted((root/'assets/models').glob('*/*.glb')):
 name=path.stem
 b.ops.wm.read_factory_settings(use_empty=True)
 b.ops.import_scene.gltf(filepath=str(path))
 for mat in b.data.materials:
  if not mat.name.startswith("PlayCAD_Ink"):continue
  mat.use_nodes=True
  nodes=mat.node_tree.nodes;link=mat.node_tree.links.new
  mix=nodes.new("ShaderNodeMixShader")
  link(nodes.new("ShaderNodeNewGeometry").outputs["Backfacing"],mix.inputs[0])
  link(nodes.get("Principled BSDF").outputs[0],mix.inputs[1])
  link(nodes.new("ShaderNodeBsdfTransparent").outputs[0],mix.inputs[2])
  camera=nodes.new("ShaderNodeMixShader")
  link(nodes.new("ShaderNodeLightPath").outputs["Is Camera Ray"],camera.inputs[0])
  link(nodes.new("ShaderNodeBsdfTransparent").outputs[0],camera.inputs[1])
  link(mix.outputs[0],camera.inputs[2])
  link(camera.outputs[0],nodes.get("Material Output").inputs["Surface"])
 sc=b.context.scene
 pts=[o.matrix_world@V(c) for o in sc.objects if o.type=='MESH' for c in o.bound_box]
 lo,hi=[V(f(p[i] for p in pts) for i in range(3)) for f in (min,max)]
 ctr=(lo+hi)/2; size=(hi-lo).length
 print('BOUNDS',name,list(ctr),list(hi-lo),flush=True)
 sc.render.engine='CYCLES';sc.cycles.samples=5;sc.cycles.use_denoising=True
 sc.render.film_transparent=True
 sc.world=b.data.worlds.new('Studio');sc.world.color=(.6,.68,.8)
 for loc,strength in [((2,-3,5),290),((-2,3,3),370),((3,2,0),120)]:
  b.ops.object.light_add(type='AREA',location=ctr+V(loc)*size)
  l=b.context.object;l.data.energy=strength*size**2;l.data.size=size*2
  l.rotation_euler=(ctr-l.location).to_track_quat('-Z','Y').to_euler()
 b.ops.object.camera_add(location=ctr+V((2,-2.8,1.45))*size)
 cam=b.context.object;sc.camera=cam;cam.data.type='ORTHO';cam.data.clip_start=.001
 cam.rotation_euler=(ctr-cam.location).to_track_quat('-Z','Y').to_euler()
 b.context.view_layer.update()
 coords=[cam.matrix_world.inverted()@p for p in pts]
 cam.data.ortho_scale=max(max(p[i] for p in coords)-min(p[i] for p in coords) for i in (0,1))*1.1
 sc.render.resolution_x=sc.render.resolution_y=420
 sc.render.filepath=str(root/'res/drawable-nodpi'/('pc_'+name+'.png'))
 b.ops.render.render(write_still=True)
