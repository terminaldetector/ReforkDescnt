#version 150

in vec3 Position;
in vec4 Color;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 EarthEye;
out vec3 eyeRay;
flat out vec4 material;

void main() {
    eyeRay = Position - EarthEye;
    vec4 clip = ProjMat * ModelViewMat * vec4(eyeRay, 1.0);
    gl_Position = vec4(clip.xy, clip.w, clip.w);
    material = Color;
}
