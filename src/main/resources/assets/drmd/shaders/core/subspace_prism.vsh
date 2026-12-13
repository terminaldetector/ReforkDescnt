#version 150
in vec3 Position;
uniform mat4 SkyMatrix;
uniform vec3 RayScale;
out vec3 ray;
void main() {
    ray = Position * RayScale;
    gl_Position = SkyMatrix * vec4(Position,1.0);
}
