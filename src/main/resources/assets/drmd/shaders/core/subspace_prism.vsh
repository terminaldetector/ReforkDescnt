#version 150
in vec3 Position;
uniform mat4 SkyMatrix;
out vec3 ray;
void main() {
    ray = Position;
    gl_Position = SkyMatrix * vec4(Position,1.0);
}
