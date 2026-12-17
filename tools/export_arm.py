"""Blender 4.2 background script. Pass MakeHuman base.obj after --."""
import bpy,bmesh,sys,numpy as np
from pathlib import Path
bpy.ops.wm.read_factory_settings(use_empty=True)
verts=[]; groups={}
for line in open(sys.argv[-1]):
    if line.startswith('v '): verts.append(list(map(float,line.split()[1:4])))
    elif line.startswith('g '): group=groups.setdefault(line.split()[1],[])
    elif line.startswith('f '): group.append([int(v.split('/')[0])-1 for v in line.split()[1:]])
v=np.array(verts)
def joint(name): return v[np.unique(groups['joint-r-'+name])].mean(0)
def unit(t): return t/np.linalg.norm(t)
w=joint('hand')
y=unit(w-joint('elbow'))
z=unit(np.cross(joint('finger-2-1')-joint('finger-5-1'),y))
x=np.cross(y,z)
# Blender Z becomes glTF Y. Keep only the right forearm and fingers.
p=np.einsum('ij,kj->ik',v-w,[x,-z,y])*.1
faces=[f for f in groups['body'] if all(-.235<p[i,2]<.20 and np.linalg.norm(p[i,:2])<.108 for i in f)]
def mat(name,color,metal=0):
    m=bpy.data.materials.new(name);m.diffuse_color=(*color,1);m.metallic=metal;m.roughness=.48
    return m
skin=mat('Warm clay',(.79,.415,.232))
blue=mat('Navy',(.025,.073,.13),.18)
orange=mat('Copper',(1,.21,.025),.23)
steel=mat('Steel',(.43,.58,.68),.5)
for name,hand in [('RightHand',True),('RightArm',False)]:
    mesh=bpy.data.meshes.new(name)
    mesh.from_pydata(p.tolist(),[],faces)
    bm=bmesh.new();bm.from_mesh(mesh)
    bmesh.ops.delete(bm,geom=[v for v in bm.verts if not v.link_faces],context='VERTS')
    bmesh.ops.subdivide_edges(bm,edges=list(bm.edges),cuts=1,use_grid_fill=True,smooth=.32)
    def cut(h,up):
        bmesh.ops.bisect_plane(bm,geom=list(bm.verts)+list(bm.edges)+list(bm.faces),plane_co=(0,0,h),plane_no=(0,0,1),clear_inner=up,clear_outer=not up)
    cut(-.008,hand)
    if not hand:cut(-.175,True)
    bm.to_mesh(mesh);bm.free();mesh.update()
    obj=bpy.data.objects.new(name,mesh);bpy.context.collection.objects.link(obj)
    mesh.materials.append(skin)
    for f in mesh.polygons:f.use_smooth=True
def band(name,h,r,d,m,bevel=.0015):
    bpy.ops.mesh.primitive_cylinder_add(vertices=64,radius=r,depth=d,location=(0,0,h))
    o=bpy.context.object;o.name=name;o.data.materials.append(m)
    b=o.modifiers.new('Edge','BEVEL');b.width=bevel;b.segments=3
    bpy.ops.object.shade_smooth_by_angle()
band('Sleeve',-.164,.046,.073,blue,.005)
band('SleeveRim',-.136,.0466,.005,orange)
band('Wrist',-.015,.034,.032,blue,.003)
band('Latch',-.017,.0346,.006,orange)
band('Socket',-.002,.035,.006,steel)
band('Trim',-.026,.0344,.002,steel,.0005)
# Separate sleeve pivot at the elbow for first-person reach.
# MakeHuman upper arm in its own elbow-local frame. The sleeve covers the shoulder cut.
e=joint('elbow')
axis=unit(e-joint('shoulder'))
side=unit(np.cross(x,axis))
u=np.einsum('ij,kj->ik',v-e,[np.cross(axis,side),-side,axis])*.1
faces=[f for f in groups['body'] if all(-.175<u[i,2]<.06 and np.linalg.norm(u[i,:2])<.073 for i in f)]
u[:,2]*=1.28
mesh=bpy.data.meshes.new('Biceps')
mesh.from_pydata(u.tolist(),[],faces)
bm=bmesh.new();bm.from_mesh(mesh)
bmesh.ops.delete(bm,geom=[v for v in bm.verts if not v.link_faces],context='VERTS')
bmesh.ops.subdivide_edges(bm,edges=list(bm.edges),cuts=1,use_grid_fill=True,smooth=.25)
cut(-.164,True);cut(.006,False)
bm.to_mesh(mesh);bm.free();mesh.update()
upper=bpy.data.objects.new('UpperArm',mesh);bpy.context.collection.objects.link(upper)
mesh.materials.append(skin)
for f in mesh.polygons:f.use_smooth=True
band('UpperSleeve',-.228,.066,.216,blue,.038)
band('SleeveEdge',-.14,.064,.025,blue,.004)
band('ArmStripe',-.144,.065,.008,orange)
band('ArmTrim',-.161,.0664,.003,steel,.001)
bpy.ops.object.select_all(action='DESELECT')
for n in ('UpperArm','UpperSleeve','SleeveEdge','ArmStripe','ArmTrim'):
    bpy.data.objects[n].select_set(True)
bpy.context.view_layer.objects.active=upper
for o in list(bpy.context.selected_objects):
    bpy.context.view_layer.objects.active=o
    for mod in list(o.modifiers):bpy.ops.object.modifier_apply(modifier=mod.name)
bpy.context.view_layer.objects.active=upper
bpy.ops.object.join()
upper.location.z=-.245

bpy.ops.mesh.primitive_uv_sphere_add(segments=48,ring_count=24,radius=.051,location=(0,0,-.245))
elbow=bpy.context.object
elbow.name='Elbow'
elbow.data.materials.append(blue)
bpy.ops.object.shade_smooth()
band('CuffExtension',-.218,.045,.063,blue)
out=Path(__file__).resolve().parents[1]/'app/src/main/assets/models/arm.glb'
bpy.ops.export_scene.gltf(filepath=str(out),export_apply=True,export_format='GLB')
