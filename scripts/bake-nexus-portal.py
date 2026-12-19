#!/usr/bin/env python3
"""Bake a deterministic atlas of deep Mandelbrot samples for the portal shader."""

from __future__ import annotations

import argparse
import ctypes as C
import hashlib
import importlib.util
import json
import math
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_OUTPUT = Path("src/main/resources/assets/govnoshevanie2/textures/item/nexus_portal_surface.png")
DEFAULT_REPORT = Path("validation/nexus-portal-cache.json")
GRID = 8
LEVELS = 64
MIN_ZOOM = 240.0
MAX_ZOOM = 1.0e12
CENTER = (-0.743643887037151, 0.13182590420533)

VERTEX = """#version 330
void main(){ vec2 p=vec2((gl_VertexID<<1)&2,gl_VertexID&2); gl_Position=vec4(p*2.-1.,0.,1.); }
"""
FRAGMENT = """#version 330
#extension GL_ARB_gpu_shader_fp64 : require
uniform int uLevel;
uniform float uZoom;
uniform float uTileSize;
out vec4 outColor;
void main() {
    dvec2 c=dvec2(-0.743643887037151lf,0.13182590420533lf)
        +(dvec2(gl_FragCoord.xy)/double(uTileSize)-0.5lf)*4.0lf/double(uZoom);
    dvec2 z=dvec2(0.0lf);
    double orbitTrap=1000.0lf, magnitude2=1.0001lf;
    int limit=int(clamp(128.0+96.0*log2(uZoom/240.0),128.0,4096.0));
    int iteration=0; bool escaped=false;
    for(int i=0;i<4096;i++) {
        magnitude2=dot(z,z);
        if(magnitude2>256.0lf) { iteration=i; escaped=true; break; }
        if(i>=limit) break;
        z=dvec2(z.x*z.x-z.y*z.y,2.0lf*z.x*z.y)+c;
        if(i>8) orbitTrap=min(orbitTrap,abs(z.x+0.13lf)+0.5lf*abs(z.x*z.y));
        iteration=i+1;
    }
    float phase, brightness, amplitude;
    if(!escaped) {
        phase=3.0*log2(max(float(orbitTrap),1e-7)); brightness=0.45; amplitude=0.62;
    } else {
        float smoothIteration=float(iteration)+1.0-log2(max(1.0,log2(max(float(magnitude2),1.0001))));
        phase=6.28318530718*(smoothIteration*0.009);
        amplitude=0.2+0.8*smoothstep(0.0,8.0,float(iteration)); brightness=0.5*amplitude;
    }
    // A circular 127-step palette keeps the numeric PNG compact. Runtime
    // interpolation blends phase vectors, so it never interpolates across wrap.
    float index=floor(fract(phase/6.28318530718)*127.0)+(escaped?0.0:127.0);
    if(escaped&&iteration<8)index=255.0;
    outColor=vec4(index/255.0,0.0,0.0,1.0);
}
"""


def load_shader_checks():
    spec=importlib.util.spec_from_file_location("nexus_shader_checks",ROOT/"scripts/check-shaders.py")
    module=importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def main() -> None:
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tile-size",type=int,default=448)
    parser.add_argument("--output",type=Path,default=DEFAULT_OUTPUT)
    parser.add_argument("--report",type=Path,default=DEFAULT_REPORT)
    args=parser.parse_args()
    if not 64<=args.tile_size<=512: parser.error("--tile-size must be between 64 and 512")
    if args.tile_size!=448 and args.output==DEFAULT_OUTPUT: parser.error("Update the shader constants before changing the production tile size")
    from PIL import Image

    checks=load_shader_checks(); context=checks.create_gl_context(); compiler=checks.ShaderCompiler(context)
    gl=context.functions
    vao,framebuffer,texture=(C.c_uint() for _ in range(3))
    atlas=Image.new("P",(GRID*args.tile_size,GRID*args.tile_size))
    palette=[];alpha=[]
    for inside in (False,True):
        for i in range(127):
            phase=(i+.5)*math.tau/127
            palette.extend((round((math.cos(phase)*.5+.5)*255),round((math.sin(phase)*.5+.5)*255),115 if inside else 128))
            alpha.append(158 if inside else 255)
    palette.extend((41,197,83,255,0,255));alpha.extend((239,255))
    atlas.putpalette(palette);atlas.info['transparency']=bytes(alpha)
    try:
        program=compiler.check_program("nexus portal cache bake",VERTEX,FRAGMENT,keep=True)
        gl["glGenVertexArrays"](1,C.byref(vao)); gl["glBindVertexArray"](vao.value)
        gl["glGenFramebuffers"](1,C.byref(framebuffer)); gl["glBindFramebuffer"](checks.GL_FRAMEBUFFER,framebuffer.value)
        gl["glGenTextures"](1,C.byref(texture)); gl["glBindTexture"](checks.GL_TEXTURE_2D,texture.value)
        gl["glTexParameteri"](checks.GL_TEXTURE_2D,checks.GL_TEXTURE_MIN_FILTER,checks.GL_NEAREST)
        gl["glTexParameteri"](checks.GL_TEXTURE_2D,checks.GL_TEXTURE_MAG_FILTER,checks.GL_NEAREST)
        gl["glTexImage2D"](checks.GL_TEXTURE_2D,0,checks.GL_RGBA8,args.tile_size,args.tile_size,0,checks.GL_RGBA,checks.GL_UNSIGNED_BYTE,None)
        gl["glFramebufferTexture2D"](checks.GL_FRAMEBUFFER,checks.GL_COLOR_ATTACHMENT0,checks.GL_TEXTURE_2D,texture.value,0)
        if gl["glCheckFramebufferStatus"](checks.GL_FRAMEBUFFER)!=checks.GL_FRAMEBUFFER_COMPLETE:
            raise RuntimeError("RGBA8 cache framebuffer incomplete")
        gl["glDisable"](checks.GL_DITHER); gl["glReadBuffer"](checks.GL_COLOR_ATTACHMENT0)
        gl["glUseProgram"](program)
        loc_level=gl["glGetUniformLocation"](program,b"uLevel"); loc_zoom=gl["glGetUniformLocation"](program,b"uZoom")
        loc_size=gl["glGetUniformLocation"](program,b"uTileSize")
        gl["glUniform1f"](loc_size,float(args.tile_size)); gl["glViewport"](0,0,args.tile_size,args.tile_size)
        pixels=(C.c_ubyte*(args.tile_size*args.tile_size*4))()
        zooms=[]
        for level in range(LEVELS):
            zoom=MIN_ZOOM*(MAX_ZOOM/MIN_ZOOM)**(level/(LEVELS-1)); zooms.append(zoom)
            gl["glUniform1i"](loc_level,level); gl["glUniform1f"](loc_zoom,float(zoom))
            gl["glDrawArrays"](checks.GL_TRIANGLES,0,3)
            gl["glReadPixels"](0,0,args.tile_size,args.tile_size,checks.GL_RGBA,checks.GL_UNSIGNED_BYTE,pixels)
            # The raw GL rows map directly to increasing-down cache UV rows.
            tile=Image.frombytes("RGBA",(args.tile_size,args.tile_size),bytes(pixels))
            indices=tile.getchannel('R')
            if indices.getextrema()[1]==255:raise RuntimeError('Cache palette does not cover early escapes')
            tile=Image.frombytes('P',indices.size,indices.tobytes());tile.putpalette(palette)
            atlas.paste(tile,((level%GRID)*args.tile_size,(level//GRID)*args.tile_size))
        for corner in ((0,0),(atlas.width-1,0),(0,atlas.height-1),(atlas.width-1,atlas.height-1)):
            atlas.putpixel(corner,254)
        args.output.parent.mkdir(parents=True,exist_ok=True); atlas.save(args.output,optimize=False)
        digest=hashlib.sha256(args.output.read_bytes()).hexdigest()
        report={"format":"nexus-portal-cache-v2-phase-palette","output":str(args.output),"sha256":digest,
                "dimensions":list(atlas.size),"tile_size":args.tile_size,"grid":[GRID,GRID],
                "levels":LEVELS,"zoom_min":MIN_ZOOM,"zoom_max":MAX_ZOOM,"center":CENTER,
                "iteration_cap":4096,"marker_corners_rgba":[41,197,83,239],
                "renderer":context.string(checks.GL_RENDERER)}
        args.report.parent.mkdir(parents=True,exist_ok=True)
        args.report.write_text(json.dumps(report,indent=2)+"\n",encoding="utf-8")
    finally:
        compiler.close()
        for name,obj in (("glDeleteTextures",texture),("glDeleteFramebuffers",framebuffer),("glDeleteVertexArrays",vao)):
            if obj.value: gl[name](1,C.byref(obj))
        context.close()


if __name__=="__main__": main()
