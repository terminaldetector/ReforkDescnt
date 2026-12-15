#version 150

in vec3 Position;
in vec4 Color;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 LocalEye;
out vec3 localPoint;
flat out vec4 material;

void main() {
    localPoint = Position;
    material = Color;
    vec4 clip = ProjMat * ModelViewMat * vec4(Position - LocalEye, 1.0);
    // A hard far clamp makes every reflector and its rear frame coplanar.
    // Keep enough 24-bit depth bins for individual braces around the
    // station centre. The vanilla far plane is 4x the loaded range.
    if (ProjMat[2][2] < -1.0 && ProjMat[3][2] < 0.0) {
        float farPlane = ProjMat[3][2] / (ProjMat[2][2] + 1.0);
        float start = 0.375 * farPlane;
        if (clip.w > start) {
            float centre = (ProjMat * ModelViewMat * vec4(-LocalEye, 1.0)).w;
            float t = clamp((clip.w - max(start, centre - 190.0)) / 380.0, 0.0, 1.0);
            float band = -ProjMat[3][2] * (1.0 / start - 1.0 / farPlane);
            clip.z = clip.w * (1.0 - band * (1.0 - t));
        }
    }
    // Tiny equal-depth allowance for the same quantized block face. A face
    // painted entirely with terminal vanilla fog must not punch out the dish.
    gl_Position = vec4(clip.xy, min(clip.z - 0.00000024*clip.w,clip.w), clip.w);
}
