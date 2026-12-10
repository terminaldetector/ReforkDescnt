#version 150

in vec3 Position;
in vec4 Color;
uniform mat4 BodyTransform;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform int NearObject;
out vec3 eyeRay;
out vec4 material;

void main() {
    vec4 point = BodyTransform * vec4(Position, 1.0);
    eyeRay = point.xyz;
    vec4 clip = ProjMat * ModelViewMat * point;
    gl_Position = NearObject != 0 ? clip : vec4(clip.xy, clip.w, clip.w);
    material = Color;
}
