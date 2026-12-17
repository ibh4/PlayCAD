"""Make a teaching index of actual selectable body nodes in the robot GLBs."""
import json
from pathlib import Path

root=Path(__file__).resolve().parents[1]
models=dict(gripper='robotiq_2f85_v4',g1='unitree_g1',spot='boston_dynamics_spot',panda='franka_emika_panda',
            unitree_h1='unitree_h1',anybotics_anymal_c='anybotics_anymal_c',shadow_hand='shadow_hand')
def describe(model,id):
    if model=='gripper':
        if id=='base':return '驱动底座','底座固定左右两组转轴。观察开合时，哪些轴心始终留在原地？'
        side,part=id.split('_',1)
        name,tip={
            'driver':('主动臂','橙色短臂绕固定轴转动，带着外侧金色连杆一起摆动。'),
            'coupler':('外连杆','金色连杆把主动臂的运动传给夹指。注意它上端的圆销怎样移动。'),
            'spring_link':('弹簧连杆','蓝色连杆连接底座和夹指。慢放时，比较它和外侧金色连杆的摆动。'),
            'follower':('夹指','观察两侧深色接触面。空载开合时，夹指一边移动，一边保持彼此平行。')
        }[part]
        return ('左' if side=='left' else '右')+name,tip
    if model=='panda':
        if id.startswith('link'):
            return [
                ('底座','把整条机械臂固定在工作台上。留意最底部的安装孔。'),
                ('肩部一轴','绕底座转动时，后面六段也跟着转。试想夹爪能扫过多大的圆弧？'),
                ('肩部二轴','改变臂杆的俯仰，让末端能够抬高或降低。'),
                ('上臂三轴','改变肘部的朝向。同一个目标，可以从不同方向接近。'),
                ('肘部四轴','像弯曲手肘一样折叠机械臂，改变夹爪离底座的距离。'),
                ('前臂五轴','旋转前臂，带动后面的腕部一起改变朝向。'),
                ('腕部六轴','控制腕部弯折。夹取桌上的物品时，夹爪要从哪个方向接近？'),
                ('腕部七轴','让末端工具绕自身轴线转动，对准物品的边缘。')][int(id[-1])]
        if id=='hand':return '夹爪座','把手腕的姿态传给两根夹指，并为它们提供安装位置。'
        return ('左' if id.startswith('left') else '右')+'夹指','两根夹指相向滑动时夹紧物体，向两侧分开时松手。'
    if model=='shadow_hand':
        t=id[3:]
        if t=='forearm':return '前臂','支撑腕部。手腕转动时，前臂可以保持不动。'
        if t=='palm':return '手掌','手掌把五根手指连到腕部，也是抓握时的支撑面。'
        if t=='wrist':return '手腕','腕部调整整个手掌的朝向，五根手指都会跟着移动。'
        digit=dict(ff='食指',mf='中指',rf='无名指',lf='小指',th='拇指')[t[:2]]
        return digit+dict(knuckle='指根',proximal='近节',middle='中节',distal='指尖',metacarpal='掌骨')[t[2:]],('接触物体时，指尖的位置由前面各个关节共同决定。' if t.endswith('distal') else '靠近掌心的关节稍微弯一点，后面的指节就会带着指尖走过一段弧线。')
    if id in ('base','body','pelvis','torso_link'):
        return dict(base='机身',body='机身',pelvis='骨盆',torso_link='躯干')[id],'连接多组关节。支撑腿把地面的反作用力传到这里，帮助身体保持平衡。'
    t=id.lower().split('_')
    prefix=dict(fl='左前',lf='左前',fr='右前',rf='右前',lh='左后',hl='左后',rh='右后',hr='右后',left='左',right='右').get(t[0],'')
    suffix=''.join(dict(pitch='俯仰',yaw='偏航',roll='滚转').get(x,'') for x in t)
    for keys,label,note in [
        (['hip'],'髋部','连接躯干和腿。转动髋部时，大腿、小腿与脚会一起改变位置。'),
        (['uleg','thigh'],'大腿','前后摆动时带动小腿，决定下一步的落脚范围。'),
        (['knee','lleg','shank'],'膝部' if 'knee' in t else '小腿','弯膝能把脚收向身体，抬脚时就不容易碰到地面。'),
        (['ankle'],'脚踝','调整脚掌相对小腿的角度，让脚底更贴近地面。'),
        (['waist'],'腰部','让上身相对骨盆转动，双脚可以留在原地。'),
        (['shoulder'],'肩部','带动整条手臂运动，能把手送到身体的前方或侧面。'),
        (['elbow'],'手肘','屈肘时，前臂带着手向上臂靠拢。'),
        (['wrist'],'手腕','前臂位置不变时，腕部还能微调手的方向。')]:
        if set(keys)&set(t):
            return prefix+label+suffix,note+dict(俯仰='试想点头的方向。',偏航='像摇头一样左右转向。',滚转='像向一侧歪头一样倾斜。').get(suffix,'')
    raise ValueError(id)
index={}
for model,src in models.items():
    data=json.loads((root/'tools/cache'/src/'assembly.json').read_text())
    index[model]=[dict(id=p['id'],title=info[0],hint=info[1],lo=p['bbox_local_min_gltf'],hi=p['bbox_local_max_gltf'])
                  for p in data['parts'] if p['meshes'] for info in [describe(model,p['id'])]]
print({k:len(v) for k,v in index.items()})
(root/'app/src/main/assets/models/lessons.json').write_text(json.dumps(index,ensure_ascii=False,indent=2))
engine=root/'app/src/main/assets/models/gallery/v8.json'
if engine.exists():
    v8=json.loads(engine.read_text())
    info={'crankshaft':('曲轴','蓝色连杆推着偏心的轴颈，带动曲轴转动。看看各轴颈的朝向有何不同。'),
          'flywheel':('飞轮','飞轮旋转时储存动能，让相邻两次做功之间的转速变化更平缓。'),
          'balancer':('减振器','安装在曲轴前端，帮助减小曲轴的扭转振动。'),
          'housing':('缸体与外壳','缸体为活塞提供运动通道。两排气缸形成 V 字形，这就是 V8 名字的由来。')}
    for i in range(8):
        info['piston'+str(i)]=(f'活塞 {i+1}','橙色活塞沿着气缸往复运动。它到达最高点或最低点时，速度瞬间为零。')
        info['rod'+str(i)]=(f'连杆 {i+1}','小头连接活塞，大头套在曲轴上。两端的运动轨迹不同，连杆因此来回摆动。')
    index['v8']=[dict(p,title=info[p['id']][0],hint=info[p['id']][1]) for p in v8['parts']]
    (root/'app/src/main/assets/models/lessons.json').write_text(json.dumps(index,ensure_ascii=False,indent=2))
