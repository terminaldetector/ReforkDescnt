#version 150

in vec3 Position;
in vec4 Color;
uniform mat4 BodyTransform;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform int NearObject;
out vec3 eyeRay;
out vec4 material;
uniform int WingAxis;
out float hullSlice;

void main() {
    vec4 point = BodyTransform * vec4(Position, 1.0);
    eyeRay = point.xyz;
    vec4 clip = ProjMat * ModelViewMat * point;
    // Long wings can straddle the projection limit at low view distance.
    // Keep near depth and clamp the outboard end to the same plane as the far model.
    clip.z = NearObject != 0 ? min(clip.z, clip.w) : clip.w;
    gl_Position = clip;
    material = Color;
    hullSlice = WingAxis != 0 ? Position.x / 3.0 : Position.y / 2.0;
}
