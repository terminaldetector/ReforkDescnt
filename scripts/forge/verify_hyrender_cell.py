#!/usr/bin/env python3
"""Compare HyRender cell depth with independent CPU intersections on headless Mesa.

Run with Python 3 and the vanilla client JAR path. Requires libEGL and libGL.
This tests GLSL and the atlas convention in isolation from Minecraft's RenderLayer.
"""
import argparse
import ctypes as c
import math
import os
from pathlib import Path
from zipfile import ZipFile

SHADERS = Path(__file__).resolve().parents[2] / "src/main/resources/assets/drmd/shaders/core"
DIM, NEAR, FAR = 65, .05, 100
INT, PTR, FLOAT = c.c_int, c.c_void_p, c.c_float
TEXTURE, BUFFER = 0x0DE1, 0x8892


def function(name, result, *args):
    fn = getattr(egl if name.startswith("egl") else gl, name)
    fn.restype, fn.argtypes = result, args
    return fn


def require(ok, message):
    if not ok:
        raise RuntimeError(message)


def context():
    display = function("eglGetDisplay", PTR, PTR)(None)
    init = function("eglInitialize", INT, PTR, PTR, PTR)
    require(display and init(display, None, None), "Mesa surfaceless EGL unavailable")
    require(function("eglBindAPI", INT, INT)(0x30A2), "OpenGL unavailable")
    # Pbuffer, desktop GL, depth >= 24, red >= 8.
    cfg, count = PTR(), INT()
    choose = function("eglChooseConfig", INT, PTR, PTR, PTR, INT, PTR)
    attrs = (INT * 9)(0x3033, 1, 0x3040, 8, 0x3025, 24, 0x3024, 8, 0x3038)
    require(choose(display, attrs, c.byref(cfg), 1, c.byref(count)) and count.value, "No depth buffer")
    create = function("eglCreateContext", PTR, PTR, PTR, PTR, PTR)
    ctx = create(display, cfg, None, (INT * 5)(0x3098, 3, 0x30FB, 2, 0x3038))
    pbuffer = function("eglCreatePbufferSurface", PTR, PTR, PTR, PTR)
    surface = pbuffer(display, cfg, (INT * 5)(0x3057, DIM, 0x3056, DIM, 0x3038))
    bind = function("eglMakeCurrent", INT, PTR, PTR, PTR, PTR)
    require(ctx and surface and bind(display, surface, surface, ctx), "Cannot bind OpenGL 3.2 context")
    print(function("glGetString", c.c_char_p, INT)(0x1F02).decode())


def check(obj, kind):
    status = INT()
    query = function("glGet" + kind + "iv", None, INT, INT, PTR)
    query(obj, 0x8B81 if kind == "Shader" else 0x8B82, c.byref(status))
    if not status.value:
        log = c.create_string_buffer(8192)
        function("glGet" + kind + "InfoLog", None, INT, INT, PTR, PTR)(obj, len(log), None, log)
        raise RuntimeError(kind + ": " + log.value.decode(errors="replace"))


def link(jar):
    with ZipFile(jar) as client:
        fog = client.read("assets/minecraft/shaders/include/fog.glsl").decode().replace("#version 150", "")
    program = gl.glCreateProgram()
    for suffix, kind in (("vsh", 0x8B31), ("fsh", 0x8B30)):
        shader = gl.glCreateShader(kind)
        source = (SHADERS / ("hyrender_cell." + suffix)).read_text(encoding="utf-8")
        text = c.c_char_p(source.replace("#moj_import <fog.glsl>", fog).encode())
        function("glShaderSource", None, INT, INT, PTR, PTR)(shader, 1, c.byref(text), None)
        gl.glCompileShader(shader)
        check(shader, "Shader")
        gl.glAttachShader(program, shader)
    gl.glLinkProgram(program)
    check(program, "Program")
    return program


def generate(fn):
    obj = INT()
    fn(1, c.byref(obj))
    return obj.value


def setup(program):
    def location(get, name):
        loc = get(program, name.encode())
        require(loc >= 0, "Missing shader input " + name)
        return loc

    def uniform(name):
        return location(gl.glGetUniformLocation, name)

    def attribute(name):
        return location(gl.glGetAttribLocation, name)

    gl.glUseProgram(program)
    matrix = function("glUniformMatrix4fv", None, INT, INT, INT, PTR)
    matrix(uniform("ModelViewMat"), 1, 0, (FLOAT * 16)(1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1))
    a, b = -(FAR + NEAR) / (FAR - NEAR), -2 * FAR * NEAR / (FAR - NEAR)
    matrix(uniform("ProjMat"), 1, 0, (FLOAT * 16)(1,0,0,0, 0,1,0,0, 0,0,a,-1, 0,0,b,0))
    gl.glUniform4f(uniform("ColorModulator"), *map(FLOAT, (1, 1, 1, 1)))
    gl.glUniform1f(uniform("FogStart"), FLOAT(FAR))
    gl.glUniform1f(uniform("FogEnd"), FLOAT(FAR + 1))
    for index in range(3):
        gl.glActiveTexture(0x84C0 + index)
        gl.glBindTexture(TEXTURE, generate(gl.glGenTextures))
        for parameter in (0x2801, 0x2800):
            gl.glTexParameteri(TEXTURE, parameter, 0x2600)
        gl.glUniform1i(uniform("Sampler" + str(index)), index)
        if index != 1:
            gl.glTexImage2D(TEXTURE, 0, 0x8058, 16, 16, 0, 0x1908, 0x1401, b"\xff" * 1024)
    gl.glActiveTexture(0x84C1)
    gl.glBindVertexArray(generate(gl.glGenVertexArrays))
    # Nonzero row and column catch accidental atlas coordinate swaps.
    gl.glVertexAttrib4f(attribute("Color"), *map(FLOAT, (5/255, 9/255, 1, 1)))
    gl.glVertexAttrib2f(attribute("UV0"), FLOAT(0), FLOAT(0))
    gl.glVertexAttribI2i(attribute("UV1"), 16, 16)
    gl.glVertexAttribI2i(attribute("UV2"), 240, 240)
    gl.glBindBuffer(BUFFER, generate(gl.glGenBuffers))
    pointer = function("glVertexAttribPointer", None, INT, INT, INT, INT, INT, PTR)
    for name, offset in (("Position", 0), ("Normal", 12)):
        gl.glEnableVertexAttribArray(attribute(name))
        pointer(attribute(name), 3, 0x1406, 0, 24, offset)
    gl.glViewport(0, 0, DIM, DIM)
    gl.glEnable(0x0B71)  # depth test
    gl.glEnable(0x0B44)  # back-face culling
    require(not gl.glGetError(), "OpenGL setup failed")


def render(eye, mask):
    vertices = []
    for axis in range(3):
        for side, winding in enumerate(((0, 1, 3, 0, 3, 2), (0, 3, 1, 0, 2, 3))):
            for i in winding:
                p = [0] * 3
                p[axis], p[(axis+1) % 3], p[(axis+2) % 3] = side, i & 1, i >> 1
                vertices.extend([a-b for a, b in zip(p, eye)] + p)
    data = (FLOAT * len(vertices))(*vertices)
    gl.glBufferData(BUFFER, c.sizeof(data), data, 0x88E4)
    pixels = bytearray(192 * 64 * 4)
    at = (9 * 192 + 5 * 3) * 4
    pixels[at:at+8] = mask.to_bytes(8, "little")
    for i in range(64):
        if (mask >> i) & 1:
            x, y, z = i % 4, i // 16, (i // 4) % 4
            pixels[at+8] |= 1 << ((y//2)*4 + (z//2)*2 + x//2)
    gl.glTexImage2D(TEXTURE, 0, 0x8058, 192, 64, 0, 0x1908, 0x1401, bytes(pixels))
    gl.glClear(0x4100)
    gl.glDrawArrays(4, 0, 36)
    depth = (FLOAT * (DIM * DIM))()
    gl.glReadPixels(0, 0, DIM, DIM, 0x1902, 0x1406, depth)
    require(not gl.glGetError(), "OpenGL draw/readback failed")
    return depth


def reference(eye, x, y, mask):
    # Intersect every occupied microbox independently, without DDA or octants.
    ray = ((2*x+1)/DIM-1, (2*y+1)/DIM-1, -1)
    best = FAR
    for i in range(64):
        if not (mask >> i) & 1:
            continue
        lo, hi = NEAR, FAR
        for origin, direction, cell in zip(eye, ray, (i % 4, i // 16, (i // 4) % 4)):
            edge = cell * .25 - origin
            if direction == 0:
                if edge > 0 or edge + .25 < 0:
                    hi = -1
            else:
                t1, t2 = edge / direction, (edge + .25) / direction
                lo, hi = max(lo, min(t1, t2)), min(hi, max(t1, t2))
        if lo < hi:
            best = min(best, lo)
    return FAR * (1 - NEAR / best) / (FAR - NEAR)


def verify():
    total = 0
    eyes = ((.415,.489,1.13), (.455,.385,.74), (-.825,.267,1.87), (1.15,-.245,2.235), (.557,.334,6.15))
    masks = (0, 1, 1 << 63, 1 << 31, 0x8901FFFF00000000, 0xB18DD02FA3DE440E, 0x154821012200AAEE, 2**64-1)
    for eye in eyes:
        for mask in masks:
            depth = render(eye, mask)
            for y in range(0, DIM, 2):
                for x in range(0, DIM, 2):
                    expected, actual = reference(eye, x, y, mask), depth[y*DIM+x]
                    if not math.isclose(expected, actual, abs_tol=1e-5):
                        raise RuntimeError(f"{eye=} {mask=:#018x} pixel=({x},{y}) {expected=} {actual=}")
                    total += 1
    print(f"HyRender cell: {total} depth comparisons passed (tolerance 1e-5)")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("client_jar", type=Path)
    args = parser.parse_args()
    os.environ.update(EGL_PLATFORM="surfaceless", MESA_SHADER_CACHE_DISABLE="true")
    os.environ.setdefault("MESA_GL_VERSION_OVERRIDE", "3.2")
    os.environ.setdefault("MESA_GLSL_VERSION_OVERRIDE", "150")
    egl, gl = c.CDLL("libEGL.so.1"), c.CDLL("libGL.so.1")
    context()
    setup(link(args.client_jar))
    verify()
