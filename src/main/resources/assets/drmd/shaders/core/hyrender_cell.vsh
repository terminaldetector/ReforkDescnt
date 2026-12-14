#version 150

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 CellEye;
uniform sampler2D Sampler2;

flat out vec3 localEye;
flat out vec4 clipEye;
flat out ivec2 page;
flat out vec4 sprite;
flat out vec2 cutOrigin;
flat out vec4 light;
out vec3 ray;
out vec4 clipExit;

void main() {
    // The CPU solves for clip X=Y=W=0 once per view, including projection bob.
    mat4 clip = ProjMat * ModelViewMat;
    // Normal transports a block-local corner in signed normalized bytes.
    // Recover exact quarter coordinates before reconstructing the block origin.
    vec3 corner = round(Normal * 4.0) * 0.25;
    localEye = CellEye - (Position - corner);
    ray = corner - localEye;
    clipEye = clip * vec4(CellEye, 1.0);
    clipExit = clip * vec4(Position, 1.0);
    gl_Position = clipExit;

    page = ivec2(round(Color.rg * 255.0)) * ivec2(3, 1);
    vec2 extent = round(Color.ba * 255.0);
    bool coated = extent.x < 255.0;
    sprite = vec4(UV0, coated ? extent + 1.0 : vec2(UV1));
    cutOrigin = coated ? vec2(UV1) : vec2(-1.0);
    light = texelFetch(Sampler2, UV2 / 16, 0);
}
