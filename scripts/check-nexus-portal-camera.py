#!/usr/bin/env python3
"""Read the actual portal include's camera math on a hidden 1x1 GPU framebuffer.

Instruments a return before fractal work; imports check-shaders without running its main.
This isolates the helper formula, not Minecraft's model/UV camera reconstruction.
"""
import argparse
import ctypes as C
import importlib.util
import json
import math
from pathlib import Path

ROOT=Path(__file__).resolve().parents[1]

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--report',type=Path,required=True)
    args=parser.parse_args()
    spec=importlib.util.spec_from_file_location('shader_checks',ROOT/'scripts/check-shaders.py')
    checks=importlib.util.module_from_spec(spec);spec.loader.exec_module(checks)
    source=(ROOT/'src/main/resources/assets/govnoshevanie2/shaders/include/nexus_portal.glsl').read_text(encoding='utf-8')
    marker='    vec2 screen = '
    if source.count(marker)!=1:raise RuntimeError('Portal instrumentation marker changed')
    instrumented=source.replace(marker,'    return vec4(log(zoom),continuousYaw,rotation,logarithmicZoom);\n'+marker)
    vertex='''#version 330
    void main(){vec2 p=vec2((gl_VertexID<<1)&2,gl_VertexID&2);gl_Position=vec4(p*2.-1.,0.,1.);}
    '''
    wrapper='''
    uniform vec3 Orientation;
    uniform float Yaw, Distance, Focal, Seconds;
    uniform int Anchor, DecodeClock;
    out vec4 Result;
    void main(){Result=nexus_portal(vec2(.5),Orientation,Distance,Yaw,Focal,
        DecodeClock!=0?nexus_portal_time_anchor(Anchor,Seconds):Anchor,Seconds);}
    '''
    context=checks.create_gl_context();compiler=checks.ShaderCompiler(context);gl=context.functions
    vao,framebuffer,texture=(C.c_uint() for _ in range(3))
    reports={}
    try:
        gl['glGenVertexArrays'](1,C.byref(vao));gl['glBindVertexArray'](vao.value)
        gl['glGenFramebuffers'](1,C.byref(framebuffer));gl['glBindFramebuffer'](checks.GL_FRAMEBUFFER,framebuffer.value)
        gl['glGenTextures'](1,C.byref(texture));gl['glBindTexture'](checks.GL_TEXTURE_2D,texture.value)
        gl['glTexParameteri'](checks.GL_TEXTURE_2D,checks.GL_TEXTURE_MIN_FILTER,checks.GL_NEAREST)
        gl['glTexParameteri'](checks.GL_TEXTURE_2D,checks.GL_TEXTURE_MAG_FILTER,checks.GL_NEAREST)
        gl['glTexImage2D'](checks.GL_TEXTURE_2D,0,0x8814,1,1,0,checks.GL_RGBA,checks.GL_FLOAT,None)
        gl['glFramebufferTexture2D'](checks.GL_FRAMEBUFFER,checks.GL_COLOR_ATTACHMENT0,checks.GL_TEXTURE_2D,texture.value,0)
        if gl['glCheckFramebufferStatus'](checks.GL_FRAMEBUFFER)!=checks.GL_FRAMEBUFFER_COMPLETE:
            raise RuntimeError('RGBA32F framebuffer incomplete')
        gl['glViewport'](0,0,1,1);gl['glReadBuffer'](checks.GL_COLOR_ATTACHMENT0)
        for precision in ('native','fp32'):
            include=instrumented if precision=='native' else instrumented.replace('#ifdef GL_ARB_gpu_shader_fp64','#if 0')
            program=compiler.check_program('portal camera '+precision,vertex,
                '#version 330\n#extension GL_ARB_gpu_shader_fp64 : enable\n'+include+wrapper,keep=True)
            gl['glUseProgram'](program)
            locations={name:gl['glGetUniformLocation'](program,name.encode()) for name in
                       ('Orientation','Yaw','Distance','Focal','Seconds','Anchor','DecodeClock')}
            def sample(yaw,pitch=45,distance=4,focal=1,seconds=0,anchor_shift=0,packed=None):
                y,p=math.radians(yaw),math.radians(pitch)
                # The actual item pass now extracts yaw from both horizontal
                # axes, without dividing by pitch or switching angle formulas.
                orientation=(-math.sin(y)*math.cos(p),math.sin(p),math.cos(y)*math.cos(p))
                live_yaw=math.atan2(math.sin(y),math.cos(y))
                gl['glUniform3f'](locations['Orientation'],*orientation)
                for key,value in [('Yaw',live_yaw),('Distance',distance),('Focal',focal),('Seconds',seconds)]:
                    gl['glUniform1f'](locations[key],value)
                gl['glUniform1i'](locations['Anchor'],round(yaw/90)+anchor_shift if packed is None else packed)
                gl['glUniform1i'](locations['DecodeClock'],int(packed is not None))
                gl['glDrawArrays'](checks.GL_TRIANGLES,0,3)
                pixel=(C.c_float*4)();gl['glReadPixels'](0,0,1,1,checks.GL_RGBA,checks.GL_FLOAT,pixel)
                result=list(pixel)
                if not all(math.isfinite(x) for x in result):raise RuntimeError('Nonfinite GPU camera result')
                return result
            sweep=[(yaw,sample(yaw)) for yaw in range(-720,721,5)]
            positive=[row[1][0] for row in sweep if row[0]>=0]
            plateau=sum(abs(b-a)<1e-6 for a,b in zip(positive,positive[1:]))
            backwards=sum(b<a-1e-6 for a,b in zip(positive,positive[1:]))
            continuity=[]
            for boundary in range(-675,676,90):
                left,right=sample(boundary-.001),sample(boundary+.001)
                continuity.append(max(abs(left[i]-right[i]) for i in (0,1)))
            small_steps=[]
            anchor_equivalence=[]
            for pitch in (-89,-45,-5.75,-.001,0,.001,5.75,45,89):
                for yaw in range(-720,721,15):
                    a,b=sample(yaw,pitch=pitch),sample(yaw+.001,pitch=pitch)
                    small_steps.append(max(abs(a[i]-b[i]) for i in (0,1,2)))
                    for shift in (-1,1):
                        stale=sample(yaw,pitch=pitch,anchor_shift=shift)
                        anchor_equivalence.append(max(abs(a[i]-stale[i]) for i in (0,1,2)))
            time_zoom=[sample(0,seconds=t)[0] for t in (0,1,5,15,30)]
            long_time_zoom=[]
            for t in range(0,2401,10):
                cycle=t//1200;seconds=t%1200
                packed=((524288+cycle*64)<<1)|int(seconds>=600)
                long_time_zoom.append(sample(0,seconds=seconds,packed=packed)[0])
            clock_backwards=sum(b<=a for a,b in zip(long_time_zoom,long_time_zoom[1:]))
            before=sample(0,seconds=1199.999,packed=(524288<<1)|1)
            rollover=[]
            for seconds,packed in ((1199.999,(524288+64)<<1),(.001,(524288<<1)|1),(.001,(524288+64)<<1)):
                current=sample(0,seconds=seconds,packed=packed)
                rollover.append(abs(current[0]-before[0]))
            reports[precision]={
                'positive_steps':len(positive)-1,'plateau_steps':plateau,'backward_steps':backwards,
                'max_anchor_boundary_delta':max(continuity),
                'samples':{str(yaw):sample(yaw) for yaw in (-720,-360,-90,0,90,360,720)},
                'distance_log_zoom':[sample(0,distance=d)[0] for d in (1,4,16)],
                'fov_log_zoom':[sample(0,focal=f)[0] for f in (.5,1,2)],
                'time_log_zoom_rotation':[sample(0,seconds=t)[::2] for t in (0,60,120)],
                'pitch_branch_log_zoom':[sample(45,pitch=p)[0] for p in (5.7,5.75,5.8)],
                'max_small_camera_delta':max(small_steps),
                'max_delayed_anchor_delta':max(anchor_equivalence),
                'time_log_zoom_first30_seconds':time_zoom,
                'automatic_zoom_backwards_or_plateaus_over_40_minutes':clock_backwards,
                'max_clock_rollover_log_zoom_delta_with_early_late_metadata':max(rollover),
                'status':'PASS' if plateau==0 and backwards==0 and max(continuity)<.01
                    and max(small_steps)<.002 and max(anchor_equivalence)<.002
                    and max(time_zoom)-min(time_zoom)>.25
                    and clock_backwards==0 and max(rollover)<.002 else 'FAIL',
            }
            # A small real fractal raster catches deep-target/iteration blackouts.
            visible_source=source if precision=='native' else source.replace('#ifdef GL_ARB_gpu_shader_fp64','#if 0')
            visible_wrapper=wrapper.replace('nexus_portal(vec2(.5),','nexus_portal(gl_FragCoord.xy/64.0,')
            visible_program=compiler.check_program('portal visible '+precision,vertex,
                '#version 330\n#extension GL_ARB_gpu_shader_fp64 : enable\n'+visible_source+visible_wrapper,keep=True)
            gl['glUseProgram'](visible_program)
            locations={name:gl['glGetUniformLocation'](visible_program,name.encode()) for name in locations}
            gl['glTexImage2D'](checks.GL_TEXTURE_2D,0,0x8814,64,64,0,checks.GL_RGBA,checks.GL_FLOAT,None)
            gl['glViewport'](0,0,64,64)
            images={}
            for yaw in (0,90,180,360,720):
                sample(yaw)
                pixels=(C.c_float*(64*64*4))()
                gl['glReadPixels'](0,0,64,64,checks.GL_RGBA,checks.GL_FLOAT,pixels)
                luminance=[(pixels[i]+pixels[i+1]+pixels[i+2])/3 for i in range(0,len(pixels),4)]
                images[str(yaw)]={'black_fraction':sum(v<.03 for v in luminance)/len(luminance),
                                  'mean':sum(luminance)/len(luminance),'range':[min(luminance),max(luminance)]}
            reports[precision]['visible_64x64']=images
            diagnostics=visible_source.replace('    vec3 rgb;',
                '    return vec4(escaped?1.:0.,iteration,float(iterationLimit),1.);\n    vec3 rgb;')
            diagnostic_program=compiler.check_program('portal escape '+precision,vertex,
                '#version 330\n#extension GL_ARB_gpu_shader_fp64 : enable\n'+diagnostics+visible_wrapper,keep=True)
            gl['glUseProgram'](diagnostic_program)
            locations={name:gl['glGetUniformLocation'](diagnostic_program,name.encode()) for name in locations}
            for yaw in (0,90,180,360,720):
                sample(yaw)
                pixels=(C.c_float*(64*64*4))()
                gl['glReadPixels'](0,0,64,64,checks.GL_RGBA,checks.GL_FLOAT,pixels)
                images[str(yaw)]['escaped_fraction']=sum(pixels[i]>.5 for i in range(0,len(pixels),4))/(64*64)
                images[str(yaw)]['iteration_limit']=pixels[2]
            if precision=='native':
                # Diagnose the dark intermediate scale without modifying production.
                higher_budget=diagnostics.replace('96.0*log2(zoom/MIN_ZOOM)','192.0*log2(zoom/MIN_ZOOM)')
                high_program=compiler.check_program('portal doubled iteration diagnostic',vertex,
                    '#version 330\n#extension GL_ARB_gpu_shader_fp64 : enable\n'+higher_budget+visible_wrapper,keep=True)
                gl['glUseProgram'](high_program)
                locations={name:gl['glGetUniformLocation'](high_program,name.encode()) for name in locations}
                sample(180)
                pixels=(C.c_float*(64*64*4))()
                gl['glReadPixels'](0,0,64,64,checks.GL_RGBA,checks.GL_FLOAT,pixels)
                reports[precision]['doubled_budget_180']={
                    'escaped_fraction':sum(pixels[i]>.5 for i in range(0,len(pixels),4))/(64*64),
                    'iteration_limit':pixels[2]}
            gl['glTexImage2D'](checks.GL_TEXTURE_2D,0,0x8814,1,1,0,checks.GL_RGBA,checks.GL_FLOAT,None)
            gl['glViewport'](0,0,1,1)
        report={'scope':'actual include GPU camera formula; excludes client model reconstruction',
                'channels':['log_zoom','continuous_yaw','rotation','unclamped_log_zoom'],
                'renderer':context.string(checks.GL_RENDERER),'precision':reports}
        args.report.parent.mkdir(parents=True,exist_ok=True)
        args.report.write_text(json.dumps(report,indent=2)+'\n',encoding='utf-8')
        print(json.dumps({key:{k:v for k,v in row.items() if k in ('status','plateau_steps','backward_steps','max_anchor_boundary_delta')}
                          for key,row in reports.items()}))
        return 0 if all(row['status']=='PASS' for row in reports.values()) else 1
    finally:
        gl['glDeleteTextures'](1,C.byref(texture));gl['glDeleteFramebuffers'](1,C.byref(framebuffer))
        gl['glDeleteVertexArrays'](1,C.byref(vao));compiler.close();context.close()

if __name__=='__main__':raise SystemExit(main())
