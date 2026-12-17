// Run with three@0.169.0 in an isolated working directory, from MakerSpace.
// Model & kinematics © 2026 Harry Vellios (MIT), see assets/licenses/v8.txt.
import * as THREE from 'three';
import {GLTFExporter} from 'three/addons/exporters/GLTFExporter.js';
import {mergeGeometries} from 'three/addons/utils/BufferGeometryUtils.js';
import fs from 'node:fs';
import crypto from 'node:crypto';
const src=fs.readFileSync('../references/v8-engine/index.html','utf8');
if(crypto.createHash('sha256').update(src).digest('hex')!=='190a8d47f2543b84e172714d44b3dca6725be76eaba90b34483c699c814d0dbc')throw Error('Unexpected upstream version');
const lines=src.split('\n');
const read=(a,b)=>lines.slice(a-1,b).join('\n');
const body=[read(477,1225),read(1357,1404),
 'TEX.grain=TEX.fineGrain=TEX.brushed=new THREE.Texture();', read(1413,1844),
 read(1854,1856),read(2019,3095),'return {G,R,spec,layout,cylinderKinematics}'].join('\n');
const {G,R,spec,layout,cylinderKinematics}=new Function('THREE','scene','boot',body)(THREE,new THREE.Scene(),()=>{});
console.log(Object.keys(R),layout.rotationSign);
const target='app/src/main/assets/models/gallery/';
const glb=new THREE.Group();glb.name='V8';
const tracks=[['crankshaft',R.crank],['flywheel',R.flywheel],['balancer',R.balancer],
 ...R.pistons.map((p,i)=>['piston'+i,p.group]),...R.rods.map((r,i)=>['rod'+i,r.group])];
const out={parts:[],frames:[]};
function bake(id,groups,colour){
 const parts=new Map(),container=new THREE.Group();container.name=id;
 for(const obj of groups){
  obj.updateWorldMatrix(true,true);
  const inv=obj.matrixWorld.clone().invert();
  obj.traverse(m=>{
    if(!m.isMesh)return;
    const geom=m.geometry.clone().applyMatrix4(new THREE.Matrix4().multiplyMatrices(inv,m.matrixWorld)).scale(.001,.001,.001);
    for(const key of Object.keys(geom.attributes)) if(!['position','normal'].includes(key))geom.deleteAttribute(key);
    if(!geom.index)geom.setIndex([...Array(geom.attributes.position.count).keys()]);
    if(!geom.attributes.normal)geom.computeVertexNormals();
    const key=m.material.color.getHex();
    if(!parts.has(key))parts.set(key,[]);
    parts.get(key).push(geom);
  });
 }
 for(const [key,list] of parts){
   const color=new THREE.Color(key).lerp(new THREE.Color(colour),.58);
   const mesh=new THREE.Mesh(mergeGeometries(list),new THREE.MeshStandardMaterial({color,metalness:.26,roughness:.43}));
   mesh.name=id+'__'+container.children.length;container.add(mesh);
 }
 const box=new THREE.Box3().setFromObject(container);
 out.parts.push({id,lo:box.min.toArray(),hi:box.max.toArray()});
 glb.add(container);
 return container;
}
const moving=tracks.map(([id,g])=>bake(id,[g],id.startsWith('piston')?0xff7c24:id.startsWith('rod')?0x229ade:0x244064));
bake('housing',[G.structure,G.headOdd,G.headEven,G.coverOdd,G.coverEven,G.pan],0x536882);
for(let deg=0;deg<360;deg+=2){
 R.crank.rotation.z=R.balancer.rotation.z=R.flywheel.rotation.z=-layout.rotationSign*deg*Math.PI/180;
 for(const [i,c] of layout.cylinders.entries()){
   const k=cylinderKinematics(spec,layout,c,deg);
   R.pistons[i].group.position.set(k.wristPin.x,k.wristPin.y,c.z);
   R.rods[i].group.position.set(k.journal.x,k.journal.y,c.z);
   R.rods[i].group.rotation.z=Math.atan2(k.journal.x-k.wristPin.x,k.wristPin.y-k.journal.y);
   if(Math.abs(k.rodLen-layout.rodLength)>1e-5)throw Error('Linkage mismatch');
 }
 out.frames.push(tracks.map(([,o],i)=>{
    const p=o.position.clone().multiplyScalar(.001);
    if(deg===0){moving[i].position.copy(p);moving[i].quaternion.copy(o.quaternion);}
    return [...p.toArray(),o.rotation.z];
 }));
}
console.log(new THREE.Box3().setFromObject(glb));
globalThis.FileReader=class {readAsArrayBuffer(blob){blob.arrayBuffer().then(b=>{this.result=b;this.onloadend()})}};
const buffer=await new GLTFExporter().parseAsync(glb,{binary:true,trs:true});
fs.writeFileSync(target+'v8.glb',Buffer.from(buffer));
fs.writeFileSync(target+'v8.json',JSON.stringify(out,(_,x)=>typeof x==='number'?+x.toFixed(7):x));
