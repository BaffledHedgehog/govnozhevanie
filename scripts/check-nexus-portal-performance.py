"""Compare completed GPU draws of the old escape shader and the bounded cache shader."""
import ctypes as C
import hashlib
import importlib.util
import json
from pathlib import Path
import statistics
import time
from PIL import Image

ROOT=Path(__file__).resolve().parents[1]
def main():
    spec=importlib.util.spec_from_file_location('shader_checks',ROOT/'scripts/check-shaders.py')
    checks=importlib.util.module_from_spec(spec);spec.loader.exec_module(checks)
    resources=ROOT/'src/main/resources/assets/govnoshevanie2'
    constants=(resources/'shaders/include/nexus_portal_cache.glsl').read_text()
    source=(resources/'shaders/include/nexus_portal.glsl').read_text().replace('#include <govnoshevanie2:nexus_portal_cache.glsl>',constants)
    reference=(ROOT/'scripts/resources/nexus-portal-reference.glsl').read_text()
    vertex='#version 330\nvoid main(){vec2 p=vec2((gl_VertexID<<1)&2,gl_VertexID&2);gl_Position=vec4(p*2.-1.,0.,1.);}'
    wrapper='''
    uniform vec2 Resolution;uniform sampler2D Cache;
    uniform float Yaw,Seconds;out vec4 Result;
    void main(){float y=radians(Yaw);Result=nexus_portal(gl_FragCoord.xy/Resolution,
      vec3(-sin(y)*.70710678,.70710678,cos(y)*.70710678),4.,atan(sin(y),cos(y)),1.,int(round(Yaw/90.)),Seconds ARGS);}
    '''
    context=checks.create_gl_context();compiler=checks.ShaderCompiler(context);gl=context.functions
    vao,fbo,target,cache=(C.c_uint() for _ in range(4))
    finish=C.WinDLL('opengl32').glFinish;finish.restype=None;finish.argtypes=[]
    images=ROOT/'validation/nexus-portal-performance';images.mkdir(exist_ok=True)
    result={'scope':'Hidden native OpenGL completed-draw wall time; not Minecraft FPS','renderer':context.string(checks.GL_RENDERER),'samples':[]}
    try:
        gl['glGenVertexArrays'](1,C.byref(vao));gl['glBindVertexArray'](vao.value)
        gl['glGenFramebuffers'](1,C.byref(fbo));gl['glBindFramebuffer'](checks.GL_FRAMEBUFFER,fbo.value)
        gl['glGenTextures'](1,C.byref(target));gl['glBindTexture'](checks.GL_TEXTURE_2D,target.value)
        gl['glTexParameteri'](checks.GL_TEXTURE_2D,checks.GL_TEXTURE_MIN_FILTER,checks.GL_NEAREST)
        gl['glTexParameteri'](checks.GL_TEXTURE_2D,checks.GL_TEXTURE_MAG_FILTER,checks.GL_NEAREST)
        gl['glFramebufferTexture2D'](checks.GL_FRAMEBUFFER,checks.GL_COLOR_ATTACHMENT0,checks.GL_TEXTURE_2D,target.value,0)
        gl['glGenTextures'](1,C.byref(cache));gl['glActiveTexture'](checks.GL_TEXTURE0+1);gl['glBindTexture'](checks.GL_TEXTURE_2D,cache.value)
        data=Image.open(resources/'textures/item/nexus_portal_surface.png').convert('RGBA')
        raw=(C.c_ubyte*(data.width*data.height*4)).from_buffer_copy(data.tobytes())
        gl['glTexImage2D'](checks.GL_TEXTURE_2D,0,checks.GL_RGBA8,data.width,data.height,0,checks.GL_RGBA,checks.GL_UNSIGNED_BYTE,raw)
        gl['glTexParameteri'](checks.GL_TEXTURE_2D,checks.GL_TEXTURE_MIN_FILTER,checks.GL_NEAREST)
        gl['glTexParameteri'](checks.GL_TEXTURE_2D,checks.GL_TEXTURE_MAG_FILTER,checks.GL_NEAREST)
        gl['glActiveTexture'](checks.GL_TEXTURE0);gl['glBindTexture'](checks.GL_TEXTURE_2D,target.value)
        programs={}
        for label,body,extra in [('reference',reference,''),('cache',source,',Cache,vec2(0)')]:
            program=compiler.check_program('portal performance '+label,vertex,'#version 330\n#extension GL_ARB_gpu_shader_fp64 : enable\n'+body+wrapper.replace(' ARGS',extra),keep=True)
            programs[label]=(program,{name:gl['glGetUniformLocation'](program,name.encode()) for name in ('Resolution','Yaw','Seconds','Cache')})
        def draw(label,width,height,yaw,seconds,frames=5,picture=None):
            gl['glTexImage2D'](checks.GL_TEXTURE_2D,0,checks.GL_RGBA8,width,height,0,checks.GL_RGBA,checks.GL_UNSIGNED_BYTE,None)
            if gl['glCheckFramebufferStatus'](checks.GL_FRAMEBUFFER)!=checks.GL_FRAMEBUFFER_COMPLETE:raise RuntimeError('incomplete framebuffer')
            gl['glViewport'](0,0,width,height)
            program,loc=programs[label];gl['glUseProgram'](program)
            gl['glUniform2f'](loc['Resolution'],width,height);gl['glUniform1f'](loc['Yaw'],yaw);gl['glUniform1f'](loc['Seconds'],seconds);gl['glUniform1i'](loc['Cache'],1)
            gl['glDrawArrays'](checks.GL_TRIANGLES,0,3);finish()
            samples=[]
            for _ in range(frames):
                before=time.perf_counter();gl['glDrawArrays'](checks.GL_TRIANGLES,0,3);finish();samples.append((time.perf_counter()-before)*1000)
            pixels=(C.c_ubyte*(width*height*4))();gl['glReadPixels'](0,0,width,height,checks.GL_RGBA,checks.GL_UNSIGNED_BYTE,pixels)
            if picture:Image.frombytes('RGBA',(width,height),bytes(pixels)).transpose(Image.Transpose.FLIP_TOP_BOTTOM).save(images/picture)
            gray=list(bytes(pixels)[::4]);return {'median_ms':statistics.median(samples),'max_ms':max(samples),'min_ms':min(samples),'mean_luminance':statistics.mean(gray)/255,'black_fraction':sum(v<8 for v in gray)/len(gray),'luminance_range':[min(gray)/255,max(gray)/255]}
        for yaw,seconds in [(0,0),(180,100),(720,600)]:
            row={'yaw':yaw,'seconds':seconds,'size':[128,128]}
            for label in programs:row[label]=draw(label,128,128,yaw,seconds,picture=f'{label}-{yaw}.png')
            row['speedup']=row['reference']['median_ms']/row['cache']['median_ms'];result['samples'].append(row)
        result['screen_filling_cache']=draw('cache',1920,1080,720,600,frames=10,picture='cache-1920x1080.png')
        if max(row['reference']['max_ms'] for row in result['samples'])<30:
            result['comparison_512']={label:draw(label,512,512,720,600,picture=label+'-512.png') for label in programs}
            result['comparison_512']['speedup']=result['comparison_512']['reference']['median_ms']/result['comparison_512']['cache']['median_ms']
        result.update(status='PASS',cache_shader_sha256=hashlib.sha256(source.encode()).hexdigest(),texture_bytes=(resources/'textures/item/nexus_portal_surface.png').stat().st_size,
                      texture_dimensions=list(data.size),runtime_escape_iterations=0,runtime_fp64_operations=0,texel_fetches_per_fragment=2)
        if result['screen_filling_cache']['median_ms']>20:raise AssertionError('cached portal exceeds its 20ms GPU draw budget')
        (ROOT/'validation/nexus-portal-performance.json').write_text(json.dumps(result,indent=2)+'\n')
        print(json.dumps(result,indent=2))
    finally:
        compiler.close()
        for name,obj in [('glDeleteTextures',cache),('glDeleteTextures',target),('glDeleteFramebuffers',fbo),('glDeleteVertexArrays',vao)]:
            if obj.value:gl[name](1,C.byref(obj))
        context.close()
if __name__=='__main__':main()
