"""Offline inverted hull for opaque PlayCAD robot meshes. Run once after GLB conversion."""
import json
from pathlib import Path
import struct
import numpy as np

ROOT = Path(__file__).resolve().parents[1] / 'app/src/main/assets/models'
WIDTH = {'gripper': .00024, 'panda': .006, 'anybotics_anymal_c': .005,
         'go2': .0022, 'spot': .0025, 'shadow_hand': .0015}
NAME = 'PlayCAD_Ink'

def outline(path):
    src = path.read_bytes()
    size = struct.unpack_from('<I',src,12)[0]
    doc = json.loads(src[20:20+size])
    if any(m.get('name') == NAME for m in doc['materials']):
        return
    buf = bytearray(src[28+size:])
    views, access = doc['bufferViews'],doc['accessors']
    def read(idx):
        a=access[idx]
        view=views[a['bufferView']]
        dtype={5126:'<f4',5123:'<u2',5125:'<u4',5121:'u1'}[a['componentType']]
        cols=3 if a['type']=='VEC3' else 1
        assert 'byteStride' not in view
        return np.frombuffer(buf,dtype,count=a['count']*cols,offset=view.get('byteOffset',0)+a.get('byteOffset',0)).reshape(-1,3).copy()
    def append(arr, indices=False):
        buf.extend(bytes(-len(buf)%4))
        views.append(dict(buffer=0,byteOffset=len(buf),byteLength=arr.nbytes,target=34963 if indices else 34962))
        buf.extend(arr.tobytes())
        a=dict(bufferView=len(views)-1,componentType=5126,type='VEC3',count=len(arr))
        if indices:
            a.update(type='SCALAR',count=arr.size,componentType={2:5123,4:5125}[arr.itemsize])
        else:
            a.update(min=arr.min(axis=0).tolist(),max=arr.max(axis=0).tolist())
        access.append(a)
        return len(access)-1
    ink=len(doc['materials'])
    doc['materials'].append(dict(name=NAME,doubleSided=False,pbrMetallicRoughness=dict(
        baseColorFactor=[.012,.035,.075,1],metallicFactor=0,roughnessFactor=1)))
    for mesh in doc['meshes']:
        for part in list(mesh['primitives']):
            att=part['attributes']
            pos=read(att['POSITION'])
            normal=read(att['NORMAL'])
            faces=read(part['indices'])
            # Weld only for normals to avoid cracks at UV/material seams.
            _,groups=np.unique(pos.round(6),axis=0,return_inverse=True)
            groups=groups.ravel()
            avg=np.zeros_like(pos)
            np.add.at(avg,groups,normal)
            normals=avg[groups]
            normals/=np.maximum(np.linalg.norm(normals,axis=1,keepdims=True),1e-7)
            w=min(WIDTH[path.stem],float(np.ptp(pos,axis=0).max())*.04)
            shell=pos+normals*w
            mesh['primitives'].append(dict(material=ink,indices=append(faces[:,::-1],True),
                attributes=dict(POSITION=append(shell),NORMAL=append(-normal))))
    buf.extend(bytes(-len(buf)%4))
    doc['buffers'][0]['byteLength']=len(buf)
    data=json.dumps(doc,separators=(',',':')).encode()
    data+=b' '*(-len(data)%4)
    path.write_bytes(struct.pack('<4sIII4s',b'glTF',2,28+len(data)+len(buf),len(data),b'JSON')+
                     data+struct.pack('<I4s',len(buf),b'BIN\0')+buf)
    print(path.name, len(buf))

if __name__ == '__main__':
    for path in ROOT.glob('*/*.glb'):
        if path.stem in WIDTH:
            outline(path)
