#version 150

in vec3 Position;
in vec4 Color;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 EarthEye;
out vec2 surfaceXZ;
out vec3 radial;
out vec3 toEye;
out vec3 albedo;

void main() {
    vec3 delta = Position - EarthEye;
    vec4 clip = ProjMat * ModelViewMat * vec4(delta, 1.0);
    gl_Position = vec4(clip.xy, clip.w, clip.w);
    surfaceXZ = Position.xz;
    radial = normalize(Position);
    toEye = -delta;
    albedo = Color.rgb;
}
