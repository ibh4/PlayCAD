"""Style the cached Menagerie 2F-85 without changing pivots or hierarchy."""
import json,struct
from outline_glb import ROOT,outline
from pathlib import Path
src=Path(__file__).parent/'cache/robotiq_2f85_v4/robotiq_2f85_v4.glb'
raw=src.read_bytes()
n=struct.unpack_from('<I',raw,12)[0]
doc=json.loads(raw[20:20+n])
colors={'base':[.18,.30,.46],'driver':[1,.22,.025],'spring_link':[.018,.46,.75],
        'follower':[.8,.87,.96],'coupler':[.98,.5,.055],'tongue':[.03,.065,.11]}
for node in doc['nodes']:
    if 'mesh' not in node:continue
    part=node['name'].split('__')[-1]
    for prim in doc['meshes'][node['mesh']]['primitives']:
        prim['material']=len(doc['materials'])
        doc['materials'].append(dict(name='Grip_'+part,pbrMetallicRoughness=dict(
            baseColorFactor=colors.get(part,[.34,.45,.56])+[1],metallicFactor=.23,roughnessFactor=.36)))
out=ROOT/'gallery/gripper.glb'
data=json.dumps(doc,separators=(',',':')).encode()
data+=b' '*(-len(data)%4)
out.write_bytes(struct.pack('<4sIII4s',b'glTF',2,len(raw)-n+len(data),len(data),b'JSON')+data+raw[20+n:])
outline(out)
