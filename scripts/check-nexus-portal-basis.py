#!/usr/bin/env python3
"""GPU test of the actual item.fsh derivative reconstruction on projected horizontal faces."""
import argparse
import ctypes as C
import importlib.util
import json
import math
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]

def main():
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--report',type=Path,required=True);args=parser.parse_args()
    spec=importlib.util.spec_from_file_location('shader_checks',ROOT/'scripts/check-shaders.py');checks=importlib.util.module_from_spec(spec);spec.loader.exec_module(checks)
    model=json.loads((ROOT/'src/main/resources/assets/govnoshevanie2/models/item/nexus_portal_surface.json').read_text(encoding='utf8'))
    down_uv=model['elements'][0]['faces']['down']['uv']
    down_basis=-1 if down_uv[3]>down_uv[1] else 1
    source=(ROOT/'src/main/resources/assets/minecraft/shaders/core/item.fsh').read_text(encoding='utf-8')
    begin=source.index('        vec2 uvDx = dFdx(nexusPortalUv)')
    end=source.index('        int anchorQuarter =',begin)
    formula=source[begin:end]
    if 'float cameraYaw' not in formula:raise RuntimeError('Expected cameraYaw output absent')
    # Native face vertices use UP: U=+X,V=+Z; DOWN: U=+X,V=-Z.
    # Native display view includes its 180-degree item rotation: Rx(pitch)*Ry(yaw). Offset plane center allows pitch-zero
    # derivatives to remain measurable without claiming an edge-on face is visible.
    vertex='''#version 330
    uniform float Yaw,Pitch,Face;
    out vec2 nexusPortalUv;out vec3 nexusViewPosition;
    void main(){
      vec2 points[6]=vec2[](vec2(0,0),vec2(1,0),vec2(1,1),vec2(0,0),vec2(1,1),vec2(0,1));
      vec2 uv=points[gl_VertexID];vec3 world=vec3((uv.x-.5)*3.,0.,Face*(uv.y-.5)*3.);
      float y=radians(Yaw),p=radians(Pitch);
      vec3 turned=vec3(cos(y)*world.x+sin(y)*world.z,world.y,-sin(y)*world.x+cos(y)*world.z);
      vec3 view=vec3(turned.x,cos(p)*turned.y-sin(p)*turned.z,sin(p)*turned.y+cos(p)*turned.z)+vec3(0,-.5,-8);
      nexusViewPosition=view;nexusPortalUv=uv;
      gl_Position=vec4(1.5*view.x,1.5*view.y,-1.002002*view.z-.2002002,-view.z);
    }'''
    fragment='#version 330\nin vec2 nexusPortalUv;in vec3 nexusViewPosition;uniform int Mode;out vec4 Result;void main(){\n'+formula+'\nResult=Mode==0?vec4(cameraYaw,cameraOrientation):vec4(center,1);}'
    context=checks.create_gl_context();compiler=checks.ShaderCompiler(context);gl=context.functions
    vao,framebuffer,texture=(C.c_uint() for _ in range(3));samples=[]
    def wrapped(x):return math.atan2(math.sin(x),math.cos(x))
    try:
        program=compiler.check_program('actual item portal basis',vertex,fragment,keep=True);gl['glUseProgram'](program)
        loc={key:gl['glGetUniformLocation'](program,key.encode()) for key in ('Yaw','Pitch','Face','Mode')}
        gl['glGenVertexArrays'](1,C.byref(vao));gl['glBindVertexArray'](vao.value)
        gl['glGenFramebuffers'](1,C.byref(framebuffer));gl['glBindFramebuffer'](checks.GL_FRAMEBUFFER,framebuffer.value)
        gl['glGenTextures'](1,C.byref(texture));gl['glBindTexture'](checks.GL_TEXTURE_2D,texture.value)
        gl['glTexParameteri'](checks.GL_TEXTURE_2D,checks.GL_TEXTURE_MIN_FILTER,checks.GL_NEAREST);gl['glTexParameteri'](checks.GL_TEXTURE_2D,checks.GL_TEXTURE_MAG_FILTER,checks.GL_NEAREST)
        gl['glTexImage2D'](checks.GL_TEXTURE_2D,0,0x8814,128,128,0,checks.GL_RGBA,checks.GL_FLOAT,None)
        gl['glFramebufferTexture2D'](checks.GL_FRAMEBUFFER,checks.GL_COLOR_ATTACHMENT0,checks.GL_TEXTURE_2D,texture.value,0)
        if gl['glCheckFramebufferStatus'](checks.GL_FRAMEBUFFER)!=checks.GL_FRAMEBUFFER_COMPLETE:raise RuntimeError('Framebuffer incomplete')
        gl['glViewport'](0,0,128,128);gl['glReadBuffer'](checks.GL_COLOR_ATTACHMENT0);gl['glDisable'](0x0B44);gl['glDisable'](0x0B71)
        def draw(yaw,pitch,face,mode):
            for k,v in [('Yaw',yaw),('Pitch',pitch),('Face',face)]:gl['glUniform1f'](loc[k],v)
            gl['glUniform1i'](loc['Mode'],mode);gl['glClearColor'](12345,12345,12345,12345);gl['glClear'](checks.GL_COLOR_BUFFER_BIT);gl['glDrawArrays'](checks.GL_TRIANGLES,0,6)
            pixel=(C.c_float*4)();gl['glReadPixels'](64,58,1,1,checks.GL_RGBA,checks.GL_FLOAT,pixel);return list(pixel)
        for face,name in [(1,'up_uv'),(down_basis,'down_uv')]:
            for pitch in (-89,-5.751,-5.75,-5.749,-.001,0,.001,5.749,5.75,5.751,89):
                for yaw in (-180.001,-180,-179.999,-135,-90.001,-90,-89.999,-45,0,45,89.999,90,90.001,135,179.999,180,180.001):
                    value=draw(yaw,pitch,face,0);center=draw(yaw,pitch,face,1)
                    valid=value[0]!=12345 and all(math.isfinite(x) for x in value+center)
                    error=abs(wrapped(value[0]-math.radians(yaw))) if valid else None
                    opposite=abs(wrapped(value[0]+math.radians(yaw))) if valid else None
                    samples.append(dict(face=name,pitch=pitch,yaw=yaw,value=value,center=center,valid=valid,yaw_error=error,mirrored_yaw_error=opposite,center_error=max(abs(center[i]-expected) for i,expected in enumerate((0,-.5,-8))) if valid else None))
        summaries={}
        for name in ('up_uv','down_uv'):
            rows=[row for row in samples if row['face']==name];valid=[row for row in rows if row['valid']]
            summaries[name]=dict(samples=len(rows),valid=len(valid),max_yaw_error=max(row['yaw_error'] for row in valid),max_mirrored_yaw_error=max(row['mirrored_yaw_error'] for row in valid),max_center_error=max(row['center_error'] for row in valid))
        passed=all(row['valid']==row['samples'] and row['max_yaw_error']<.002 and row['max_center_error']<.002 for row in summaries.values())
        report=dict(status='PASS' if passed else 'FAIL',scope='actual item.fsh derivative block; perspective-projected native UP/DOWN horizontal UV bases',renderer=context.string(checks.GL_RENDERER),formula=formula,summary=summaries,samples=samples)
        args.report.parent.mkdir(parents=True,exist_ok=True);args.report.write_text(json.dumps(report,indent=2)+'\n',encoding='utf-8');print(json.dumps(dict(status=report['status'],summary=summaries)));return 0 if passed else 1
    finally:
        gl['glDeleteTextures'](1,C.byref(texture));gl['glDeleteFramebuffers'](1,C.byref(framebuffer));gl['glDeleteVertexArrays'](1,C.byref(vao));compiler.close();context.close()
if __name__=='__main__':raise SystemExit(main())
