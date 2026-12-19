#!/usr/bin/env python3
"""Diagnose portal spatial camera noise with the actual item fragment block.

Uses a hidden WGL framebuffer, never a Minecraft window or operating-system input.
Writes reference/reconstructed rasters and measured spatial parameter variation.
This isolates the shader; it cannot reproduce Sodium's vertex upload precision.
"""
from portal_cache_checks import include_source, bind_cache
import argparse
import ctypes as C
import importlib.util
import json
import math
from pathlib import Path
import struct
import zlib

ROOT = Path(__file__).resolve().parents[1]
SIZE = 256


def png(path, pixels):
    def chunk(kind, data):
        return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data))
    rows = bytearray()
    for y in reversed(range(SIZE)):
        rows.append(0)
        for x in range(SIZE):
            i = (y * SIZE + x) * 4
            rows.extend(round(max(0, min(1, pixels[i + c])) * 255) for c in range(3))
    path.write_bytes(b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', SIZE, SIZE, 8, 2, 0, 0, 0))
                     + chunk(b'IDAT', zlib.compress(bytes(rows))) + chunk(b'IEND', b''))


def spread(pixels, mask, labels):
    result = {}
    for channel, label in enumerate(labels):
        values = [pixels[i * 4 + channel] for i in mask]
        mean = math.fsum(values) / len(values)
        result[label] = dict(min=min(values), max=max(values), range=max(values)-min(values),
                             mean=mean, stddev=math.sqrt(math.fsum((v-mean)**2 for v in values)/len(values)))
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--report', type=Path, required=True)
    args = parser.parse_args()
    args.report.parent.mkdir(parents=True, exist_ok=True)
    pictures = args.report.parent / 'nexus-portal-spatial'
    pictures.mkdir(exist_ok=True)
    spec = importlib.util.spec_from_file_location('shader_checks', ROOT/'scripts/check-shaders.py')
    checks = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(checks)
    source = (ROOT/'src/main/resources/assets/minecraft/shaders/core/item.fsh').read_text(encoding='utf8')
    begin = source.index('        vec2 uvDx = dFdx(nexusPortalUv)')
    formula = source[begin:source.index('        int anchorQuarter =', begin)]
    include = include_source(ROOT)
    vertex = '''#version 330
    uniform int Fullscreen;
    out vec2 nexusPortalUv;out vec3 nexusViewPosition;
    void main(){
      vec2 points[6]=vec2[](vec2(0,0),vec2(1,0),vec2(1,1),vec2(0,0),vec2(1,1),vec2(0,1));
      vec2 uv=points[gl_VertexID];
      vec3 world=vec3((uv.x-.5)*3.,0.,(uv.y-.5)*3.);
      float y=-3.14159265359,p=.785398163397;
      vec3 turned=vec3(cos(y)*world.x+sin(y)*world.z,world.y,-sin(y)*world.x+cos(y)*world.z);
      vec3 view=vec3(turned.x,cos(p)*turned.y-sin(p)*turned.z,sin(p)*turned.y+cos(p)*turned.z)+vec3(0,-.5,-4);
      nexusViewPosition=view;nexusPortalUv=uv;
      gl_Position=Fullscreen==1?vec4(uv*2.-1.,0.,1.):vec4(1.5*view.x,1.5*view.y,-1.002002*view.z-.2002002,-view.z);
    }'''
    wrapper = '''
    in vec2 nexusPortalUv;in vec3 nexusViewPosition;
    uniform int Reconstruct,Mode,Anchor;uniform sampler2D PortalCache;out vec4 Result;
    void main(){
    ''' + formula + '''
      if(Reconstruct==0){cameraYaw=0.;cameraOrientation=vec3(0.,.707106781187,.707106781187);center=vec3(0,-.5,-4);}
      if(Mode==1){Result=vec4(cameraYaw,length(center),cameraOrientation.xy);return;}
      if(Mode==2){Result=vec4(center,cameraOrientation.z);return;}
      Result=nexus_portal(nexusPortalUv,cameraOrientation,length(center),cameraYaw,1.5/1.428148,Anchor,100.,PortalCache,vec2(0));
    }'''
    context = checks.create_gl_context()
    compiler = checks.ShaderCompiler(context)
    gl = context.functions
    cache = bind_cache(ROOT,gl,checks)
    vao, framebuffer, texture = (C.c_uint() for _ in range(3))
    results = {}
    try:
        gl['glGenVertexArrays'](1, C.byref(vao));gl['glBindVertexArray'](vao.value)
        gl['glGenFramebuffers'](1, C.byref(framebuffer));gl['glBindFramebuffer'](checks.GL_FRAMEBUFFER, framebuffer.value)
        gl['glGenTextures'](1, C.byref(texture));gl['glBindTexture'](checks.GL_TEXTURE_2D, texture.value)
        gl['glTexParameteri'](checks.GL_TEXTURE_2D, checks.GL_TEXTURE_MIN_FILTER, checks.GL_NEAREST)
        gl['glTexParameteri'](checks.GL_TEXTURE_2D, checks.GL_TEXTURE_MAG_FILTER, checks.GL_NEAREST)
        gl['glTexImage2D'](checks.GL_TEXTURE_2D, 0, 0x8814, SIZE, SIZE, 0, checks.GL_RGBA, checks.GL_FLOAT, None)
        gl['glFramebufferTexture2D'](checks.GL_FRAMEBUFFER, checks.GL_COLOR_ATTACHMENT0, checks.GL_TEXTURE_2D, texture.value, 0)
        if gl['glCheckFramebufferStatus'](checks.GL_FRAMEBUFFER) != checks.GL_FRAMEBUFFER_COMPLETE:
            raise RuntimeError('Framebuffer incomplete')
        gl['glViewport'](0, 0, SIZE, SIZE);gl['glReadBuffer'](checks.GL_COLOR_ATTACHMENT0)
        gl['glDisable'](0x0B44);gl['glDisable'](0x0B71)
        for precision in ('native', 'fp32'):
            body = include if precision == 'native' else include.replace('#ifdef GL_ARB_gpu_shader_fp64', '#if 0')
            programs = {}
            for kind in ('visible', 'parameters'):
                instrumented = body if kind == 'visible' else body.replace('    vec2 screen = ',
                    '    return vec4(log(zoom),continuousYaw,rotation,float(iterationLimit));\n    vec2 screen = ')
                program = compiler.check_program('portal spatial '+precision+' '+kind, vertex,
                    '#version 330\n#extension GL_ARB_gpu_shader_fp64 : enable\n'+instrumented+wrapper, keep=True)
                programs[kind] = (program, {k:gl['glGetUniformLocation'](program,k.encode())
                                          for k in ('Fullscreen','Reconstruct','Mode','Anchor')})

            def draw(kind, reconstruct=1, mode=0, anchor=0, fullscreen=0):
                program, locations = programs[kind]
                gl['glUseProgram'](program)
                gl['glUniform1i'](gl['glGetUniformLocation'](program,b'PortalCache'),1)
                for k,v in [('Fullscreen',fullscreen),('Reconstruct',reconstruct),('Mode',mode),('Anchor',anchor)]:
                    gl['glUniform1i'](locations[k],v)
                gl['glClearColor'](0,0,0,0);gl['glClear'](checks.GL_COLOR_BUFFER_BIT)
                gl['glDrawArrays'](checks.GL_TRIANGLES,0,6)
                pixels = (C.c_float*(SIZE*SIZE*4))()
                gl['glReadPixels'](0,0,SIZE,SIZE,checks.GL_RGBA,checks.GL_FLOAT,pixels)
                return pixels

            for anchor in (0,8):
                key = precision+'_anchor_'+str(anchor)
                reconstructed = draw('visible',anchor=anchor)
                reference = draw('visible',reconstruct=0,anchor=anchor)
                full = draw('visible',reconstruct=0,anchor=anchor,fullscreen=1)
                mask = [i for i in range(SIZE*SIZE) if reconstructed[i*4+3]>.5 and reference[i*4+3]>.5]
                # Exclude boundary helper invocations when reporting parameter variance.
                covered=set(mask)
                interior=[i for i in mask if all(i+d in covered for d in (-SIZE,SIZE,-1,1))]
                differences=[abs(reference[i*4]-reconstructed[i*4]) for i in interior]
                for label,pixels in [('derived',reconstructed),('constant_projected',reference),('constant_full',full)]:
                    png(pictures/(key+'_'+label+'.png'),pixels)
                basis = draw('visible',mode=1,anchor=anchor)
                centers = draw('visible',mode=2,anchor=anchor)
                params = draw('parameters',anchor=anchor)
                horizontal=[abs(full[(i+1)*4]-full[i*4]) for i in range(SIZE*SIZE) if i%SIZE<SIZE-1]
                vertical=[abs(full[(i+SIZE)*4]-full[i*4]) for i in range(SIZE*(SIZE-1))]
                results[key]=dict(pixels=len(interior),
                    basis=spread(basis,interior,('yaw','distance','orientation_x','orientation_y')),
                    center=spread(centers,interior,('x','y','z','orientation_z')),
                    fractal_parameters=spread(params,interior,('log_zoom','continuous_yaw','rotation','iteration_limit')),
                    constant_vs_reconstructed=dict(mean_absolute=sum(differences)/len(differences),
                        rms=math.sqrt(sum(d*d for d in differences)/len(differences)),max=max(differences),
                        fraction_difference_over_0_05=sum(d>.05 for d in differences)/len(differences)),
                    constant_full_neighbor_difference=dict(horizontal=sum(horizontal)/len(horizontal),vertical=sum(vertical)/len(vertical)),
                    images=[str(pictures/(key+'_'+label+'.png')) for label in ('derived','constant_projected','constant_full')])
        report=dict(scope='Actual item.fsh derivative reconstruction over perspective plane; actual include; yaw=0 pitch=45 center=(0,-.5,-4) time=100; no Sodium vertex upload emulation',
                    renderer=context.string(checks.GL_RENDERER),formula=formula,results=results)
        args.report.write_text(json.dumps(report,indent=2)+'\n',encoding='utf8')
        print(json.dumps({key:dict(yaw_range=value['basis']['yaw']['range'],distance_range=value['basis']['distance']['range'],
                         log_zoom_range=value['fractal_parameters']['log_zoom']['range'],image_difference=value['constant_vs_reconstructed']) for key,value in results.items()}))
    finally:
        gl['glDeleteTextures'](1,C.byref(cache));gl['glDeleteTextures'](1,C.byref(texture));gl['glDeleteFramebuffers'](1,C.byref(framebuffer))
        gl['glDeleteVertexArrays'](1,C.byref(vao));compiler.close();context.close()


if __name__ == '__main__':
    main()
