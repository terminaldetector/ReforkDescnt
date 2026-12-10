#version 150
uniform sampler2D Sampler0;
in vec2 texCoord0;
out vec4 fragColor;
void main() {
    // The alpha of a completed world buffer is an implementation detail of the scene renderer.
    fragColor = vec4(texture(Sampler0, texCoord0).rgb, 1.0);
}
