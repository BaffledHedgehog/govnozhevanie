"""Shared, bounded loading of the portal's numerical cache in GPU diagnostics."""
import ctypes as C
from PIL import Image

def include_source(root):
    folder=root/'src/main/resources/assets/govnoshevanie2/shaders/include'
    return (folder/'nexus_portal.glsl').read_text(encoding='utf8').replace(
        '#include <govnoshevanie2:nexus_portal_cache.glsl>',(folder/'nexus_portal_cache.glsl').read_text())

def bind_cache(root,gl,checks):
    image=Image.open(root/'src/main/resources/assets/govnoshevanie2/textures/item/nexus_portal_surface.png').convert('RGBA')
    pixels=(C.c_ubyte*(image.width*image.height*4)).from_buffer_copy(image.tobytes())
    texture=C.c_uint();gl['glGenTextures'](1,C.byref(texture))
    gl['glActiveTexture'](checks.GL_TEXTURE0+1);gl['glBindTexture'](checks.GL_TEXTURE_2D,texture.value)
    gl['glTexImage2D'](checks.GL_TEXTURE_2D,0,checks.GL_RGBA8,image.width,image.height,0,checks.GL_RGBA,checks.GL_UNSIGNED_BYTE,pixels)
    gl['glTexParameteri'](checks.GL_TEXTURE_2D,checks.GL_TEXTURE_MIN_FILTER,checks.GL_NEAREST)
    gl['glTexParameteri'](checks.GL_TEXTURE_2D,checks.GL_TEXTURE_MAG_FILTER,checks.GL_NEAREST)
    gl['glActiveTexture'](checks.GL_TEXTURE0)
    return texture
