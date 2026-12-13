#version 150

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform sampler2D Sampler2;

flat out vec3 localEye;
flat out vec4 clipEye;
flat out ivec2 page;
flat out vec4 sprite;
flat out vec4 light;
out vec3 ray;
out vec4 clipExit;

void main() {
    // Position is camera relative. Include view bob's residual translation.
    vec3 eye = -transpose(mat3(ModelViewMat)) * ModelViewMat[3].xyz;
    // Normal transports a block-local corner in signed normalized bytes.
    // Recover exact quarter coordinates before reconstructing the block origin.
    vec3 corner = round(Normal * 4.0) * 0.25;
    localEye = eye - (Position - corner);
    ray = corner - localEye;
    clipEye = ProjMat[3];
    clipExit = ProjMat * ModelViewMat * vec4(Position, 1.0);
    gl_Position = clipExit;

    page = ivec2(round(Color.rg * 255.0)) * ivec2(3, 1);
    sprite = vec4(UV0, vec2(UV1));
    light = texelFetch(Sampler2, UV2 / 16, 0);
}
