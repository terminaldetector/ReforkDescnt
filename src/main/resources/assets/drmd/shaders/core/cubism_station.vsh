#version 150

in vec3 Position;
in vec4 Color;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 LocalEye;
out vec3 localPoint;
flat out vec4 material;

void main() {
    localPoint = Position;
    material = Color;
    vec4 clip = ProjMat * ModelViewMat * vec4(Position - LocalEye, 1.0);
    gl_Position = vec4(clip.xy, min(clip.z,clip.w), clip.w);
}
