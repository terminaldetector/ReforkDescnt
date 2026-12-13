#version 150

in vec3 radial;
in vec3 toEye;
in vec3 albedo;
uniform vec3 EarthSun;
uniform vec4 ColorModulator;
out vec4 fragColor;

void main() {
    vec3 n = normalize(radial);
    float cosine = dot(n, EarthSun);
    float day = smoothstep(-0.16, 0.22, cosine);
    float limb = pow(1.0 - clamp(dot(n, normalize(toEye)), 0.0, 1.0), 3.0);
    vec3 surface = albedo * (0.12 + 0.88 * day * (0.5 + 0.5 * max(0.0, cosine)));
    vec3 air = vec3(0.22, 0.51, 0.93) * limb * (0.12 + 0.65 * day);
    fragColor = vec4(surface + air, 1.0) * ColorModulator;
}
