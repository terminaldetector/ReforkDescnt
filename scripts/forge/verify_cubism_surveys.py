#!/usr/bin/env python3
"""Link Sol's planet shaders. Measure live EarthSurvey updates with GL transform feedback."""
import ctypes as c
import json
import math
import os

import verify_hyrender_cell as driver
from verify_hyrender_cell import BUFFER, FLOAT, INT, PTR, SHADERS, TEXTURE, check, function, generate, require


def link(gl, name, feedback=False):
    program = gl.glCreateProgram()
    for suffix, kind in (("vsh", 0x8B31), ("fsh", 0x8B30)):
        shader = gl.glCreateShader(kind)
        source = c.c_char_p((SHADERS / (name + "." + suffix)).read_bytes())
        function("glShaderSource", None, INT, INT, PTR, PTR)(shader, 1, c.byref(source), None)
        gl.glCompileShader(shader)
        check(shader, "Shader")
        gl.glAttachShader(program, shader)
    if feedback:
        coord = c.c_char_p(b"surfacePoint")
        function("glTransformFeedbackVaryings", None, INT, INT, PTR, INT)(program, 1, c.byref(coord), 0x8C8C)
    gl.glLinkProgram(program)
    check(program, "Program")
    manifest = json.loads((SHADERS / (name + ".json")).read_text())
    for uniform in manifest["uniforms"] + manifest["samplers"]:
        key = uniform["name"]
        require(gl.glGetUniformLocation(program, key.encode()) >= 0, f"{name} missing {key}")
    print(name, "GLSL 150 compile, link and uniform checks passed")
    return program


def run():
    os.environ.update(EGL_PLATFORM="surfaceless", MESA_SHADER_CACHE_DISABLE="true")
    driver.egl = c.CDLL("libEGL.so.1")
    gl = driver.gl = c.CDLL("libGL.so.1")
    driver.context()
    for name in ("cubism_halo", "cubism_station", "horizon_world"):
        link(gl, name)
    program = link(gl, "cubism_planet", feedback=True)
    gl.glUseProgram(program)

    def uniform(name):
        return gl.glGetUniformLocation(program, name.encode())

    gl.glBindVertexArray(generate(gl.glGenVertexArrays))
    gl.glActiveTexture(0x84C0)
    gl.glBindTexture(TEXTURE, generate(gl.glGenTextures))
    for parameter in (0x2800, 0x2801):
        gl.glTexParameteri(TEXTURE, parameter, 0x2600)
    gl.glTexImage2D(TEXTURE, 0, 0x8058, 512, 1200, 0, 0x1908, 0x1401, bytes(512*1200*4))
    gl.glUniform1i(uniform("EarthSurvey"), 0)
    buffer = generate(gl.glGenBuffers)
    gl.glBindBuffer(BUFFER, buffer)
    gl.glBufferData(BUFFER, 12, None, 0x88E1)
    gl.glBindBufferBase(0x8C8E, 0, buffer)
    gl.glEnable(0x8C89)  # GL_RASTERIZER_DISCARD
    for i, radius in enumerate((32000, 64000, 128000, 256000)):
        gl.glUniform2f(uniform("EarthChart"), FLOAT(radius), FLOAT(1 + 6*i))
        for face in range(6):
            axis, sign = face // 2, 1 - 2 * (face % 2)
            tag = 1 + i*6 + face
            x = tag * 1027
            start = (x & 15) * 32
            point = [8., 8., 8.]
            point[axis] = sign * radius
            gl.glVertexAttrib3f(gl.glGetAttribLocation(program, b"Position"), *map(FLOAT, point))
            point[axis] += sign * 512
            gl.glUniform3f(uniform("EarthEye"), *map(FLOAT, point))
            for quarter_height in (-169, 10, None):
                key = bytes((x & 255, 128 + (x >> 8), 0, 128))
                value = 32768 + (quarter_height or 0)
                height = bytes((value & 255, value >> 8, 0, 255 if quarter_height is not None else 0))
                gl.glTexSubImage2D(TEXTURE, 0, start, 42, 1, 1, 0x1908, 0x1401, key)
                gl.glTexSubImage2D(TEXTURE, 0, start, 43, 1, 1, 0x1908, 0x1401, height)
                gl.glBeginTransformFeedback(0)  # GL_POINTS
                gl.glDrawArrays(0, 0, 1)
                gl.glEndTransformFeedback()
                result = (FLOAT * 3)()
                gl.glGetBufferSubData(BUFFER, 0, 12, result)
                require(gl.glGetError() == 0, "OpenGL feedback failed")
                actual = math.sqrt(sum(component**2 for component in result)) - radius
                require(abs(actual - (quarter_height or 0)*.25) < .05,
                        f"radius={radius}, face={face}, quarters={quarter_height}, altitude={actual}")
        print(f"Radius {radius}, six faces, fixed camera, cut -42.25, repair +2.5 and withdrawal passed")


if __name__ == "__main__":
    run()
