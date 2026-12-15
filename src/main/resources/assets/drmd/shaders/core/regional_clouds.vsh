#version 150
in vec3 Position;
in vec2 UV0;
in vec4 Color;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec4 City;
out vec2 front;
out vec4 light;
out vec3 district;
void main() {
    vec4 clip = ProjMat * ModelViewMat * vec4(Position, 1.0);
    gl_Position = vec4(clip.xy, clip.w, clip.w);
    front = UV0;
    light = Color;
    district = Position + City.xyz;
}
