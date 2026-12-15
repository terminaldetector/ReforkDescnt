#!/usr/bin/env python3
"""Exercise the actual DH/Voxel Horizons shaders on headless desktop GL (Mesa EGL)."""
import ctypes as c
import json
import os
import struct

import verify_hyrender_cell as driver
from verify_hyrender_cell import BUFFER, FLOAT, INT, PTR, SHADERS, TEXTURE, function, generate, require

SIZE = 257
CENTRE = SIZE // 2
GL = c.CDLL("libGL.so.1")


def program():
    result = GL.glCreateProgram()
    for ext, kind in (("vsh", 0x8B31), ("fsh", 0x8B30)):
        obj = GL.glCreateShader(kind)
        text = c.c_char_p((SHADERS / ("horizon_world." + ext)).read_bytes())
        function("glShaderSource", None, INT, INT, PTR, PTR)(obj, 1, c.byref(text), None)
        GL.glCompileShader(obj)
        driver.check(obj, "Shader")
        GL.glAttachShader(result, obj)
    GL.glLinkProgram(result)
    driver.check(result, "Program")
    GL.glUseProgram(result)
    return result


def texture():
    obj = generate(GL.glGenTextures)
    GL.glBindTexture(TEXTURE, obj)
    for parameter in (0x2801, 0x2800):
        GL.glTexParameteri(TEXTURE, parameter, 0x2600)
    return obj


def layer(height, tag=-1, colour=(255, 0, 0, 255)):
    # Same XYZ, UV0, RGBA layout as the mesh. Camera looking vertically down.
    # Nonuniform radial compression, even within one face.
    corners = ((-1.1, -2), (2, -2), (-1.1, 1.3), (-1.1, 1.3), (2, -2), (2, 1.3))
    raw = b"".join(struct.pack("5f4B", x*height, -height, z*height, -1, tag, *colour)
                   for x, z in corners)
    function("glBufferData", None, INT, c.c_size_t, PTR, INT)(BUFFER, len(raw), raw, 0x88E4)
    GL.glDrawArrays(4, 0, 6)


def row():
    pixels = (c.c_ubyte * (SIZE*4))()
    GL.glReadPixels(0, CENTRE, SIZE, 1, 0x1908, 0x1401, pixels)
    require(GL.glGetError() == 0, "GL error")
    return pixels[0::4]


def main():
    os.environ.update(EGL_PLATFORM="surfaceless", MESA_SHADER_CACHE_DISABLE="true")
    driver.egl, driver.gl = c.CDLL("libEGL.so.1"), GL
    driver.DIM = SIZE
    driver.context()
    prog = program()

    def loc(name):
        index = GL.glGetUniformLocation(prog, name.encode())
        require(index >= 0, name)
        return index

    def vector(name, *values):
        getattr(GL, f"glUniform{len(values)}f")(loc(name), *map(FLOAT, values))

    for u in json.loads((SHADERS / "horizon_world.json").read_text())["uniforms"]:
        loc(u["name"])
        if u["type"] == "float" and u["count"] <= 4:
            vector(u["name"], *u["values"])
    GL.glBindVertexArray(generate(GL.glGenVertexArrays))
    GL.glBindBuffer(BUFFER, generate(GL.glGenBuffers))
    for name, size, kind, norm, offset in [("Position",3,5126,0,0), ("UV0",2,5126,0,12), ("Color",4,5121,1,20)]:
        attr = GL.glGetAttribLocation(prog, name.encode())
        GL.glEnableVertexAttribArray(attr)
        GL.glVertexAttribPointer(attr, size, kind, norm, 24, PTR(offset))
    GL.glViewport(0, 0, SIZE, SIZE)
    GL.glEnable(2929)
    GL.glDepthFunc(515)
    GL.glEnable(3042)
    GL.glBlendFunc(770, 771)
    GL.glUniform1i(loc("DhTerrainDepth"), 0)
    GL.glUniform1i(loc("HorizonDepth"), 1)
    texture()
    vector("InnerRadius", 12)
    vector("FieldReach", 200)
    vector("FieldOuterRadius", 8192)
    vector("EarthLimb", 0, 0, 1)
    near, far = .05, 256.
    a, b = -(far + near)/(far - near), -2 * far * near/(far - near)
    matrix = function("glUniformMatrix4fv", None, INT, INT, INT, PTR)
    matrix(loc("ModelViewMat"), 1, 0, (FLOAT * 16)(1,0,0,0, 0,0,1,0, 0,-1,0,0, 0,0,0,1))
    matrix(loc("ProjMat"), 1, 0, (FLOAT * 16)(1,0,0,0, 0,1,0,0, 0,0,a,-1, 0,0,b,0))
    upload = function("glTexImage2D", None, INT, INT, INT, INT, INT, INT, INT, INT, PTR)

    def sample(height, dh, tag=-1, unknown=False, native=1., gap=False, horizontal=6144):
        sign = 1 - 2 * clear
        value = clear + sign * 7.5 / (span * dh)
        scan = [value] * SIZE
        if gap:
            scan[CENTRE:] = [clear] * (SIZE-CENTRE)
        raw = struct.pack(f"{SIZE}f", *scan) * SIZE
        upload(TEXTURE, 0, 0x822E, SIZE, SIZE, 0, 6403, 5126, raw)
        vector("DhTarget", SIZE, SIZE, clear)
        vector("DhProjection", (1-clear)*span - 1, 0 if unknown else sign*7.5, 1, 1)
        vector("DhRange", horizontal, 1536, span)
        GL.glClearDepth(c.c_double(native))
        GL.glClear(0x4100)
        layer(height, tag)
        return row()

    for clear in (0, 1):
        for span in (1, 2):
            values = [sample(y, y) for y in (600, 1010, 1100, 1200, 1244.16, 1300, 1400, 1475, 1550)]
            require(all(max(v)-min(v) <= 1 for v in values), "Off-axis drift")
            mid = [v[CENTRE] for v in values]
            print("DH clear", clear, "NDC span", span, "ascending", mid)
            require(mid == sorted(mid) and mid[0] == 0 and 125 <= mid[4] <= 130 and mid[-1] == 255, "Transition")
            require(not any(sample(1500, 1470)), "DH foreground")
            require(not any(sample(1500, 1500, unknown=True)), "Unknown projection")
            require(not any(sample(1500, 1500, tag=-2)), "Catalogue")
            require(not any(sample(1500, 1500, native=.9)), "Native foreground")
            edge = sample(240, 240, gap=True)
            require(edge[CENTRE-30] == 0 < edge[CENTRE-15] < edge[CENTRE-4] < edge[CENTRE] == 255, "Sparse edge")

            coast = sample(240, 240, tag=-.5, gap=True)
            require(120 <= coast[CENTRE-48] <= 135 and coast[CENTRE] == 255, "Coast overlap")
            across = sample(1000, 1000, horizontal=960)
            require(across[CENTRE] == 0 and across[0] == across[-1] == 255, "Horizontal radius")
            require(across[CENTRE:] == sorted(across[CENTRE:]), "Non-monotonic lateral transition")

    # Real D32F target. Both ridges are far past the compressed clip plane.
    GL.glDisable(3042)
    vector("DhTarget", 0, 0, -1)
    GL.glBindFramebuffer(0x8D40, generate(GL.glGenFramebuffers))
    GL.glActiveTexture(0x84C1)
    depth = texture()
    upload(TEXTURE, 0, 0x8CAC, SIZE, SIZE, 0, 6402, 5126, None)
    GL.glFramebufferTexture2D(0x8D40, 0x8D00, TEXTURE, depth, 0)
    GL.glBindTexture(TEXTURE, 0)
    GL.glDrawBuffer(0)
    GL.glReadBuffer(0)
    require(GL.glCheckFramebufferStatus(0x8D40) == 0x8CD5, "Depth target")
    GL.glUniform1i(loc("SurfacePass"), 1)
    GL.glClear(0x100)
    layer(3400)
    layer(3401)
    GL.glBindFramebuffer(0x8D40, 0)
    GL.glBindTexture(TEXTURE, depth)
    GL.glUniform1i(loc("SurfacePass"), 2)
    GL.glClear(0x4100)
    GL.glDepthMask(0)
    layer(3400)
    layer(3401, colour=(0, 255, 0, 255))
    require(min(row()) > 230, "Farther ridge leaked through the closer one")
    print("Nearest ridge retained at 3400 / 3401 blocks")


if __name__ == "__main__":
    main()
